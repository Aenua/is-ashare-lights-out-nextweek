"""Fast domestic A-share live quotes (Tencent) and stock search (Eastmoney).

Domestic endpoints explicitly disable system proxy inheritance (`trust_env=False`)
so a local proxy configured for Google Gemini never breaks A-share data fetching.
"""

from __future__ import annotations

import logging
from datetime import datetime
from typing import Any

import httpx

from src.data.symbols import infer_market, normalize_a_share_symbol

logger = logging.getLogger(__name__)

TENCENT_QUOTE_URL = "https://qt.gtimg.cn/q={codes}"
EASTMONEY_SEARCH_URL = "https://searchapi.eastmoney.com/api/suggest/get"

DEFAULT_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    ),
    "Referer": "https://gu.qq.com/",
}


def _to_float(val: str) -> float | None:
    try:
        v = val.strip()
        if not v:
            return None
        return float(v)
    except (ValueError, AttributeError):
        return None


def parse_tencent_quote_line(line: str) -> dict[str, Any] | None:
    """Parse one `v_sh600519="..."` line returned by Tencent qt.gtimg.cn."""
    if "=" not in line or '"' not in line:
        return None
    left, right = line.split("=", 1)
    tx_code = left.strip().removeprefix("v_")
    raw_payload = right.strip().strip(";").strip('"')
    if not raw_payload:
        return None
    parts = raw_payload.split("~")
    if len(parts) < 46:
        return None

    code = parts[2].strip()
    name = parts[1].strip()
    price = _to_float(parts[3])
    prev_close = _to_float(parts[4])
    open_price = _to_float(parts[5])
    volume_lots = _to_float(parts[6])
    change = _to_float(parts[31])
    change_pct = _to_float(parts[32])
    high = _to_float(parts[33])
    low = _to_float(parts[34])
    amount_wan = _to_float(parts[37])  # 万元
    # Tencent reports volume in SHARES (instead of LOTS) for STAR Market (688xxx) & some ETFs;
    # self-calibrate against amount_wan / price so volume_lots is always in LOTS (手).
    if volume_lots and volume_lots > 0 and amount_wan and amount_wan > 0 and price and price > 0:
        implied_if_shares = (amount_wan * 10000.0) / volume_lots
        if abs(implied_if_shares - price) < abs((implied_if_shares / 100.0) - price):
            volume_lots = round(volume_lots / 100.0, 2)
    turnover_pct = _to_float(parts[38])
    pe_ttm = _to_float(parts[39])
    circ_mv_yi = _to_float(parts[44])  # 亿元
    total_mv_yi = _to_float(parts[45])  # 亿元
    pb = _to_float(parts[46]) if len(parts) > 46 else None
    quote_time = parts[30].strip() if len(parts) > 30 else ""

    market = tx_code[:2].lower() if tx_code[:2].lower() in {"sh", "sz", "bj"} else ""
    if not market and len(code) == 6 and code.isdigit():
        try:
            market = infer_market(code)
        except ValueError:
            market = ""

    return {
        "symbol": code,
        "tx_code": tx_code,
        "market": market,
        "name": name,
        "price": price,
        "prev_close": prev_close,
        "open": open_price,
        "high": high,
        "low": low,
        "change": change,
        "change_pct": change_pct,
        "volume_lots": volume_lots,
        "amount_wan": amount_wan,
        "turnover_pct": turnover_pct,
        "pe_ttm": pe_ttm,
        "pb": pb,
        "circ_mv_yi": circ_mv_yi,
        "total_mv_yi": total_mv_yi,
        "quote_time": quote_time,
        "as_of": datetime.now().isoformat(timespec="seconds"),
        "source": "tencent",
    }


def fetch_tencent_quotes(symbols: list[str], timeout: float = 8.0) -> dict[str, dict[str, Any]]:
    """Fetch batch real-time quotes from Tencent for A-share symbols or prefixed index codes."""
    if not symbols:
        return {}

    tx_codes: list[str] = []
    for raw in symbols:
        s = raw.strip()
        if not s:
            continue
        if s.lower().startswith(("sh", "sz", "bj", "us", "hk")):
            tx_codes.append(s)
        else:
            tx_codes.append(normalize_a_share_symbol(s).tx_code)

    if not tx_codes:
        return {}

    url = TENCENT_QUOTE_URL.format(codes=",".join(tx_codes))
    results: dict[str, dict[str, Any]] = {}
    try:
        with httpx.Client(timeout=timeout, trust_env=False, headers=DEFAULT_HEADERS) as client:
            resp = client.get(url)
            resp.raise_for_status()
            text = resp.content.decode("gbk", errors="replace")
        for line in text.splitlines():
            parsed = parse_tencent_quote_line(line)
            if parsed:
                results[parsed["symbol"]] = parsed
                results[parsed["tx_code"]] = parsed
    except Exception as exc:
        logger.warning("Tencent quote fetch failed: %s", exc)
    return results


def search_a_share_stocks(query: str, limit: int = 8, timeout: float = 6.0) -> list[dict[str, Any]]:
    """Search A-share stocks by code, Chinese name, or pinyin via Eastmoney suggest API."""
    q = (query or "").strip()
    if not q:
        return []
    params = {
        "input": q,
        "type": "14",
        "token": "D43BF722C8E33BDC906FB84D85E326E8",
        "count": str(max(1, min(limit, 20))),
    }
    try:
        with httpx.Client(timeout=timeout, trust_env=False, headers=DEFAULT_HEADERS) as client:
            resp = client.get(EASTMONEY_SEARCH_URL, params=params)
            resp.raise_for_status()
            data = resp.json()
    except Exception as exc:
        logger.warning("Eastmoney stock search failed: %s", exc)
        return []

    rows = (data.get("QuotationCodeTable") or {}).get("Data") or []
    matches: list[dict[str, Any]] = []
    for item in rows:
        code = str(item.get("Code") or "").strip()
        name = str(item.get("Name") or "").strip()
        sec_type = str(item.get("SecurityTypeName") or "").strip()
        if len(code) != 6 or not code.isdigit():
            continue
        if sec_type and not any(tag in sec_type for tag in ("A", "沪", "深", "京", "创业", "科创", "ETF")):
            continue
        try:
            market = infer_market(code)
        except ValueError:
            continue
        matches.append(
            {
                "symbol": code,
                "name": name,
                "market": market,
                "security_type": sec_type,
            }
        )
    return matches
