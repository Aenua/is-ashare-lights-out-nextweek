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
EASTMONEY_ULIST_URLS = (
    "https://push2.eastmoney.com/api/qt/ulist.np/get",
    "https://push2delay.eastmoney.com/api/qt/ulist.np/get",
)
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
    raw_prefix = tx_code[:2].lower()
    market = "bj" if raw_prefix == "nq" else (raw_prefix if raw_prefix in {"sh", "sz", "bj", "hk"} else "")
    if not market and code.isdigit() and (len(code) == 6 or (len(code) == 5 and code.startswith("0"))):
        try:
            market = infer_market(code)
        except ValueError:
            market = ""

    amount_wan = _to_float(parts[37])  # A-share: 万元; HK: raw HKD
    if market == "hk":
        if amount_wan is not None:
            amount_wan = round(amount_wan / 10000.0, 2)
        if volume_lots is not None:
            volume_lots = round(volume_lots / 100.0, 2)
    else:
        # Tencent reports volume in SHARES (instead of LOTS) for STAR Market (688xxx) & some ETFs;
        # self-calibrate against amount_wan / price so volume_lots is always in LOTS (手).
        if volume_lots and volume_lots > 0 and amount_wan and amount_wan > 0 and price and price > 0:
            implied_if_shares = (amount_wan * 10000.0) / volume_lots
            if abs(implied_if_shares - price) < abs((implied_if_shares / 100.0) - price):
                volume_lots = round(volume_lots / 100.0, 2)

    turnover_pct = _to_float(parts[38])
    if market == "hk" and (turnover_pct is None or turnover_pct == 0.0) and len(parts) > 59:
        hk_turn = _to_float(parts[59])
        if hk_turn is not None:
            turnover_pct = hk_turn
    pe_ttm = _to_float(parts[39])
    circ_mv_yi = _to_float(parts[44])  # 亿元 / 亿港元
    total_mv_yi = _to_float(parts[45])  # 亿元 / 亿港元
    pb = _to_float(parts[46]) if len(parts) > 46 else None
    quote_time = parts[30].strip() if len(parts) > 30 else ""

    if (price is None or price <= 0) and prev_close and prev_close > 0:
        price = prev_close
        change = 0.0
        change_pct = 0.0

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


def _em_secid_for_tx_code(tx_code: str) -> str | None:
    low = tx_code.strip().lower()
    if low.startswith("sh") and len(low) == 8:
        return f"1.{low[2:]}"
    if low.startswith(("sz", "bj")) and len(low) == 8:
        return f"0.{low[2:]}"
    if low.startswith("hk") and len(low) == 7:
        return f"116.{low[2:]}"
    return None


def _num_or_none(val: Any) -> float | None:
    if val in (None, "", "-"):
        return None
    try:
        return float(val)
    except (TypeError, ValueError):
        return None


def _fetch_eastmoney_ulist_fallback(missing_tx_codes: list[str], timeout: float = 6.0) -> dict[str, dict[str, Any]]:
    """Fallback batch quote fetcher via Eastmoney `ulist.np/get` (crucial for NEEQ 874660 & HK/BJ backup)."""
    secids: list[str] = []
    tx_by_code: dict[str, str] = {}
    for tc in missing_tx_codes:
        sid = _em_secid_for_tx_code(tc)
        if sid:
            secids.append(sid)
            tx_by_code[tc[2:]] = tc.lower()
    if not secids:
        return {}

    params = {
        "fltt": "2",
        "invt": "2",
        "fields": "f12,f13,f14,f2,f3,f4,f5,f6,f8,f9,f15,f16,f17,f18,f20,f21,f23",
        "secids": ",".join(dict.fromkeys(secids)),
    }
    em_headers = {
        "User-Agent": DEFAULT_HEADERS["User-Agent"],
        "Referer": "https://quote.eastmoney.com/",
    }
    diff_rows: list[dict[str, Any]] = []
    for target_url in EASTMONEY_ULIST_URLS:
        try:
            with httpx.Client(timeout=timeout, trust_env=False, headers=em_headers) as client:
                resp = client.get(target_url, params=params)
                resp.raise_for_status()
                payload = resp.json()
            diff_rows = ((payload.get("data") or {}).get("diff")) or []
            if diff_rows:
                break
        except Exception as exc:
            logger.debug("Eastmoney ulist quote fallback(%s) failed: %s", target_url, exc)

    out: dict[str, dict[str, Any]] = {}
    now_s = datetime.now().isoformat(timespec="seconds")
    for row in diff_rows:
        if not isinstance(row, dict):
            continue
        code = str(row.get("f12") or "").strip()
        if not code:
            continue
        tx_code = tx_by_code.get(code)
        if not tx_code:
            f13 = int(row.get("f13") or 0)
            if f13 == 116:
                tx_code = f"hk{code.zfill(5)}"
            elif f13 == 1:
                tx_code = f"sh{code}"
            else:
                try:
                    tx_code = f"{infer_market(code)}{code}"
                except ValueError:
                    tx_code = f"sz{code}"
        market = tx_code[:2].lower()
        prev_close = _num_or_none(row.get("f18"))
        raw_price = _num_or_none(row.get("f2"))
        if (raw_price is None or raw_price <= 0) and prev_close and prev_close > 0:
            price = prev_close
            change = 0.0
            change_pct = 0.0
        else:
            price = raw_price
            change = _num_or_none(row.get("f4"))
            change_pct = _num_or_none(row.get("f3"))
        raw_amt = _num_or_none(row.get("f6"))
        raw_total_mv = _num_or_none(row.get("f20"))
        raw_circ_mv = _num_or_none(row.get("f21"))
        vol_raw = _num_or_none(row.get("f5"))
        vol_lots = round(vol_raw / 100.0, 2) if (market == "hk" and vol_raw is not None) else vol_raw

        parsed = {
            "symbol": code,
            "tx_code": tx_code,
            "market": market,
            "name": str(row.get("f14") or code).strip(),
            "price": price,
            "prev_close": prev_close,
            "open": _num_or_none(row.get("f17")) or prev_close,
            "high": _num_or_none(row.get("f15")) or price,
            "low": _num_or_none(row.get("f16")) or price,
            "change": change,
            "change_pct": change_pct,
            "volume_lots": vol_lots,
            "amount_wan": round(raw_amt / 10000.0, 2) if raw_amt is not None else None,
            "turnover_pct": _num_or_none(row.get("f8")),
            "pe_ttm": _num_or_none(row.get("f9")),
            "pb": _num_or_none(row.get("f23")),
            "circ_mv_yi": round(raw_circ_mv / 1e8, 2) if raw_circ_mv is not None else None,
            "total_mv_yi": round(raw_total_mv / 1e8, 2) if raw_total_mv is not None else None,
            "quote_time": "",
            "as_of": now_s,
            "source": "eastmoney_ulist",
        }
        out[code] = parsed
        out[tx_code] = parsed
    return out


def fetch_tencent_quotes(symbols: list[str], timeout: float = 8.0) -> dict[str, dict[str, Any]]:
    """Fetch batch real-time quotes from Tencent with Eastmoney ulist fallback for NEEQ/HK."""
    if not symbols:
        return {}

    tx_codes: list[str] = []
    for raw in symbols:
        s = raw.strip()
        if not s:
            continue
        low = s.lower()
        if low.startswith(("sh", "sz", "bj", "nq")):
            tc = low
        elif low.startswith(("us", "hk")):
            # Tencent qt.gtimg.cn is case-sensitive for US/HK index symbols (e.g. usDJI, usIXIC, hkHSI, hkHSTECH)
            tc = low[:2] + s[2:]
        else:
            tc = normalize_a_share_symbol(s).tx_code
        tx_codes.append(tc)
        # NEEQ stocks (43xxxx / 83xxxx / 87xxxx) use `nq` prefix on Tencent qt.gtimg.cn
        if tc.startswith("bj") and not tc.startswith("bj920"):
            tx_codes.append("nq" + tc[2:])

    if not tx_codes:
        return {}

    dedup_tx = list(dict.fromkeys(tx_codes))
    results: dict[str, dict[str, Any]] = {}
    try:
        with httpx.Client(timeout=timeout, trust_env=False, headers=DEFAULT_HEADERS) as client:
            for start_idx in range(0, len(dedup_tx), 50):
                batch_codes = dedup_tx[start_idx : start_idx + 50]
                url = TENCENT_QUOTE_URL.format(codes=",".join(batch_codes))
                resp = client.get(url)
                resp.raise_for_status()
                text = resp.content.decode("gbk", errors="replace")
                for line in text.splitlines():
                    parsed = parse_tencent_quote_line(line)
                    if parsed:
                        results[parsed["symbol"]] = parsed
                        results[parsed["tx_code"]] = parsed
                        results[parsed["tx_code"].lower()] = parsed
                        if parsed["tx_code"].lower().startswith("nq"):
                            results["bj" + parsed["symbol"]] = parsed
    except Exception as exc:
        logger.warning("Tencent quote fetch failed: %s", exc)

    missing_tx = [
        tc for tc in tx_codes
        if tc.lower() not in results or (
            results[tc.lower()].get("price") in (None, 0.0)
            and results[tc.lower()].get("prev_close") in (None, 0.0)
        )
    ]
    if missing_tx:
        em_fallback = _fetch_eastmoney_ulist_fallback(missing_tx, timeout=min(timeout, 6.0))
        results.update(em_fallback)
    return results


def search_a_share_stocks(query: str, limit: int = 8, timeout: float = 6.0) -> list[dict[str, Any]]:
    """Search A-share, NEEQ, and HKEX stocks by code, Chinese name, or pinyin via Eastmoney suggest API."""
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
        is_valid_len = (len(code) == 6 and code.isdigit()) or (len(code) == 5 and code.startswith("0") and code.isdigit())
        if not is_valid_len:
            continue
        if sec_type and not any(tag in sec_type for tag in ("A", "沪", "深", "京", "三板", "港", "创业", "科创", "ETF")):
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
