"""Tencent前复权 K-line fetcher for A-share stocks and indices."""

from __future__ import annotations

import logging
from datetime import datetime
from typing import Any

import httpx

from src.data.symbols import normalize_a_share_symbol

logger = logging.getLogger(__name__)

TX_KLINE_URL = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get"
HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    ),
    "Referer": "https://gu.qq.com/",
}


def _to_tx_code(symbol: str) -> str:
    s = symbol.strip()
    if s.lower().startswith(("sh", "sz", "bj")):
        return s.lower()
    return normalize_a_share_symbol(s).tx_code


def parse_tx_kline_rows(raw_rows: list[list[Any]]) -> list[dict[str, Any]]:
    bars: list[dict[str, Any]] = []
    for row in raw_rows:
        if not isinstance(row, list) or len(row) < 6:
            continue
        try:
            bars.append(
                {
                    "date": str(row[0]),
                    "open": float(row[1]),
                    "close": float(row[2]),
                    "high": float(row[3]),
                    "low": float(row[4]),
                    "volume": float(row[5]),
                }
            )
        except (TypeError, ValueError):
            continue
    return bars


async def fetch_tx_kline_async(
    symbol: str,
    period: str = "day",
    count: int = 260,
    adjust: str = "qfq",
    timeout: float = 10.0,
) -> dict[str, Any]:
    """Fetch A-share K-line bars from Tencent (`period`: day/week/month)."""
    tx_code = _to_tx_code(symbol)
    adj_param = adjust if period in {"day", "week", "month"} else ""
    param = f"{tx_code},{period},,,{count},{adj_param}" if adj_param else f"{tx_code},{period},,,{count}"
    try:
        async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=HEADERS) as client:
            resp = await client.get(TX_KLINE_URL, params={"param": param})
            resp.raise_for_status()
            payload = resp.json()
        node = (payload.get("data") or {}).get(tx_code) or {}
        key_candidates = [f"{adj_param}{period}", period, f"qfq{period}"]
        raw_rows: list[list[Any]] = []
        for k in key_candidates:
            if k in node and isinstance(node[k], list):
                raw_rows = node[k]
                break
        bars = parse_tx_kline_rows(raw_rows)
        if not bars:
            return {"status": "failed", "source": "tencent_kline", "bars": [], "error": "K线返回为空"}
        return {
            "status": "ok",
            "source": "tencent_kline",
            "tx_code": tx_code,
            "period": period,
            "adjust": adjust,
            "bars": bars,
            "as_of": datetime.now().isoformat(timespec="seconds"),
        }
    except Exception as exc:
        logger.warning("fetch_tx_kline_async(%s) failed: %s", symbol, exc)
        return {"status": "failed", "source": "tencent_kline", "bars": [], "error": str(exc)}


async def fetch_actual_week_performance(
    symbol: str,
    after_date: str,
    max_trading_days: int = 5,
) -> dict[str, Any]:
    """Compute actual OHLC & percentage return for up to 5 trading days after `after_date`."""
    res = await fetch_tx_kline_async(symbol, period="day", count=60, adjust="qfq")
    if res["status"] != "ok":
        return {"status": "failed", "error": res.get("error", "无法获取 K 线")}

    bars = res["bars"]
    prev_bars = [b for b in bars if b["date"] <= after_date]
    next_bars = [b for b in bars if b["date"] > after_date][:max_trading_days]
    if not next_bars:
        return {
            "status": "failed",
            "error": f"{after_date} 之后暂无已收盘交易日 K 线数据（可能尚未开盘或未满交易日）",
        }

    base_close = prev_bars[-1]["close"] if prev_bars else next_bars[0]["open"]
    actual_open = next_bars[0]["open"]
    actual_close = next_bars[-1]["close"]
    actual_high = max(b["high"] for b in next_bars)
    actual_low = min(b["low"] for b in next_bars)
    actual_pct = round(((actual_close - base_close) / base_close) * 100, 2) if base_close > 0 else 0.0

    return {
        "status": "ok",
        "trading_days": len(next_bars),
        "start_date": next_bars[0]["date"],
        "end_date": next_bars[-1]["date"],
        "base_close": round(base_close, 3),
        "actual_open": round(actual_open, 3),
        "actual_close": round(actual_close, 3),
        "actual_high": round(actual_high, 3),
        "actual_low": round(actual_low, 3),
        "actual_pct": actual_pct,
        "bars": next_bars,
    }
