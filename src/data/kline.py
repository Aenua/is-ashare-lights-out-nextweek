"""Tencent前复权 K-line fetcher for A-share stocks and indices."""

from __future__ import annotations

import asyncio
import logging
from datetime import datetime, timedelta
from typing import Any

import httpx

from src.data.symbols import normalize_a_share_symbol

logger = logging.getLogger(__name__)

TX_KLINE_URL = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get"
TX_HK_KLINE_URL = "https://web.ifzq.gtimg.cn/appstock/app/hkfqkline/get"
TX_INTRADAY_5D_URL = "https://web.ifzq.gtimg.cn/appstock/app/day/query"
EM_KLINE_URL = "https://push2his.eastmoney.com/api/qt/stock/kline/get"
EM_DELAY_KLINE_URL = "https://push2delay.eastmoney.com/api/qt/stock/kline/get"
EM_TRENDS_URL = "https://push2his.eastmoney.com/api/qt/stock/trends2/get"
EM_DELAY_TRENDS_URL = "https://push2delay.eastmoney.com/api/qt/stock/trends2/get"
SINA_KLINE_URL = "https://money.finance.sina.com.cn/quotes_service/api/json_v2.php/CN_MarketData.getKLineData"
HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    ),
    "Referer": "https://gu.qq.com/",
}
EM_HEADERS = {
    "User-Agent": HEADERS["User-Agent"],
    "Referer": "https://quote.eastmoney.com/",
}


def _to_tx_code(symbol: str) -> str:
    s = symbol.strip()
    if s.lower().startswith(("sh", "sz", "bj", "hk")):
        return s.lower()
    return normalize_a_share_symbol(s).tx_code


def _to_em_secid(tx_code: str) -> str:
    low = tx_code.lower()
    if low.startswith("hk"):
        return f"116.{tx_code[2:]}"
    prefix = "1" if low.startswith("sh") else "0"
    return f"{prefix}.{tx_code[2:]}"


def parse_em_kline_rows(raw_lines: list[str]) -> list[dict[str, Any]]:
    """Parse Eastmoney kline CSV rows: date,open,close,high,low,vol(lots),amount,amp,pct,chg,turnover_pct."""
    bars: list[dict[str, Any]] = []
    for line in raw_lines:
        if not isinstance(line, str):
            continue
        p = line.split(",")
        if len(p) < 11:
            continue
        try:
            bars.append(
                {
                    "date": p[0].strip(),
                    "open": float(p[1]),
                    "close": float(p[2]),
                    "high": float(p[3]),
                    "low": float(p[4]),
                    "volume": float(p[5]),
                    "amount": float(p[6]),
                    "change_pct": float(p[8]),
                    "turnover_pct": float(p[10]),
                }
            )
        except (TypeError, ValueError):
            continue
    return bars


async def _fetch_em_kline_async(
    tx_code: str,
    period: str,
    count: int,
    adjust: str,
    timeout: float = 6.5,
) -> list[dict[str, Any]]:
    klt_map = {"day": "101", "week": "102", "month": "103"}
    fqt_map = {"none": "0", "": "0", "qfq": "1", "hfq": "2"}
    params = {
        "secid": _to_em_secid(tx_code),
        "klt": klt_map.get(period, "101"),
        "fqt": fqt_map.get(adjust, "1"),
        "lmt": str(max(1, int(count))),
        "end": "20500101",
        "fields1": "f1,f2,f3,f4,f5,f6",
        "fields2": "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61",
    }
    for em_url in (EM_KLINE_URL, EM_DELAY_KLINE_URL):
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=EM_HEADERS) as client:
                resp = await client.get(em_url, params=params)
                resp.raise_for_status()
                payload = resp.json()
            raw_lines = (payload.get("data") or {}).get("klines") or []
            bars = parse_em_kline_rows(raw_lines)
            if bars:
                return bars
        except Exception as exc:
            logger.debug("_fetch_em_kline_async(%s, %s) fallback: %s", tx_code, em_url, exc)
    return []


def enrich_bars_turnover(
    bars: list[dict[str, Any]],
    circ_mv_yi: float | None = None,
    ref_price: float | None = None,
) -> list[dict[str, Any]]:
    """Fill missing `turnover_pct` using circulating shares estimated from live quote."""
    if not bars:
        return bars
    if all(b.get("turnover_pct") is not None for b in bars):
        return bars
    circ_shares = None
    if circ_mv_yi and ref_price and circ_mv_yi > 0 and ref_price > 0:
        circ_shares = (float(circ_mv_yi) * 1e8) / float(ref_price)
    if not circ_shares or circ_shares <= 0:
        return bars
    for b in bars:
        if b.get("turnover_pct") is None and b.get("volume") is not None:
            shares = float(b["volume"]) * 100.0
            b["turnover_pct"] = round((shares / circ_shares) * 100.0, 2)
    return bars


def parse_tx_kline_rows(raw_rows: list[list[Any]], tx_code: str = "") -> list[dict[str, Any]]:
    bars: list[dict[str, Any]] = []
    low_tx = str(tx_code or "").lower()
    # Tencent fqkline reports STAR Market (sh688/sh689) and HK (hk*) volume in SHARES instead of LOTS (100 shares)
    vol_div = 100.0 if low_tx.startswith(("sh688", "sh689", "hk")) else 1.0
    for row in raw_rows:
        if not isinstance(row, list) or len(row) < 6:
            continue
        try:
            vol_val = float(row[5])
            bars.append(
                {
                    "date": str(row[0]),
                    "open": float(row[1]),
                    "close": float(row[2]),
                    "high": float(row[3]),
                    "low": float(row[4]),
                    "volume": round(vol_val / vol_div, 2) if vol_div > 1.0 else vol_val,
                }
            )
        except (TypeError, ValueError):
            continue
    return bars


async def _fetch_tx_kline_chunk(
    client: httpx.AsyncClient,
    tx_code: str,
    period: str,
    count: int,
    adj_param: str,
    end_date: str = "",
) -> list[dict[str, Any]]:
    is_hk = tx_code.lower().startswith("hk")
    target_url = TX_HK_KLINE_URL if is_hk else TX_KLINE_URL
    eff_adj = (adj_param or "qfq") if is_hk else adj_param
    if eff_adj:
        param = f"{tx_code},{period},,{end_date},{count},{eff_adj}"
    else:
        param = f"{tx_code},{period},,{end_date},{count}"
    resp = await client.get(target_url, params={"param": param})
    resp.raise_for_status()
    payload = resp.json()
    node = (payload.get("data") or {}).get(tx_code) or {}
    if adj_param:
        key_candidates = [f"{adj_param}{period}", period, f"qfq{period}"]
    else:
        key_candidates = [period, f"qfq{period}"]
    raw_rows: list[list[Any]] = []
    for k in key_candidates:
        if k in node and isinstance(node[k], list):
            raw_rows = node[k]
            break
    bars = parse_tx_kline_rows(raw_rows, tx_code=tx_code)
    # NEEQ stocks (e.g. 874660 小鸟科技) are indexed under `nq{code}` on Tencent fqkline
    # Note: Tencent fqkline requires an explicit adjust suffix (e.g. `qfq`) for `nq*` codes or returns empty.
    if not bars and tx_code.lower().startswith("bj") and not tx_code.lower().startswith("bj920"):
        nq_code = "nq" + tx_code[2:]
        eff_nq_adj = adj_param or "qfq"
        nq_param = f"{nq_code},{period},,{end_date},{count},{eff_nq_adj}"
        nq_resp = await client.get(TX_KLINE_URL, params={"param": nq_param})
        nq_resp.raise_for_status()
        nq_node = (nq_resp.json().get("data") or {}).get(nq_code) or {}
        for k in key_candidates:
            if k in nq_node and isinstance(nq_node[k], list):
                bars = parse_tx_kline_rows(nq_node[k], tx_code=nq_code)
                if bars:
                    break
    return bars


async def _fetch_sina_kline_async(
    tx_code: str,
    period: str,
    count: int,
    timeout: float = 8.0,
) -> list[dict[str, Any]]:
    """3rd-tier backup K-line fetcher via Sina Finance when both Eastmoney and Tencent hiccup."""
    scale_map = {"day": "240", "week": "1200", "month": "7200"}
    scale = scale_map.get(period, "240")
    params = {
        "symbol": tx_code,
        "scale": scale,
        "ma": "no",
        "datalen": str(min(max(1, int(count)), 1023)),
    }
    try:
        async with httpx.AsyncClient(
            timeout=timeout,
            trust_env=False,
            headers={**HEADERS, "Referer": "https://finance.sina.com.cn/"},
        ) as client:
            resp = await client.get(SINA_KLINE_URL, params=params)
            resp.raise_for_status()
            rows = resp.json()
        if not isinstance(rows, list):
            return []
        bars: list[dict[str, Any]] = []
        for r in rows:
            if not isinstance(r, dict):
                continue
            dt_s = str(r.get("day") or "")[:10]
            if not dt_s:
                continue
            try:
                # Sina returns volume in shares; convert to lots (÷100) to match Eastmoney/Tencent bars
                vol_lots = round(float(r.get("volume") or 0.0) / 100.0, 2)
                bars.append(
                    {
                        "date": dt_s,
                        "open": float(r["open"]),
                        "close": float(r["close"]),
                        "high": float(r["high"]),
                        "low": float(r["low"]),
                        "volume": vol_lots,
                    }
                )
            except (KeyError, TypeError, ValueError):
                continue
        return bars
    except Exception as exc:
        logger.debug("_fetch_sina_kline_async(%s) failed: %s", tx_code, exc)
        return []


async def _fetch_tx_live_spot_bar(tx_code: str, timeout: float = 4.5) -> dict[str, Any] | None:
    """Fetch today's real-time/post-close OHLC bar from Tencent quote when fqkline lags after 15:00 close."""
    try:
        async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=HEADERS) as client:
            resp = await client.get(f"https://qt.gtimg.cn/q={tx_code}")
            resp.raise_for_status()
            raw_txt = resp.content.decode("gbk", errors="ignore")
        if "~" not in raw_txt:
            return None
        parts = raw_txt.split("~")
        if len(parts) < 35:
            return None
        raw_ts = parts[30].strip()
        digits = "".join(ch for ch in raw_ts if ch.isdigit())
        if len(digits) < 8:
            return None
        date_str = f"{digits[:4]}-{digits[4:6]}-{digits[6:8]}"
        close_px = float(parts[3] or 0)
        open_px = float(parts[5] or 0)
        high_px = float(parts[33] or 0)
        low_px = float(parts[34] or 0)
        if close_px <= 0 or open_px <= 0:
            return None
        bar: dict[str, Any] = {
            "date": date_str,
            "open": open_px,
            "close": close_px,
            "high": high_px if high_px > 0 else max(open_px, close_px),
            "low": low_px if low_px > 0 else min(open_px, close_px),
            "volume": float(parts[6] or 0),
        }
        try:
            bar["change_pct"] = float(parts[32])
        except (TypeError, ValueError):
            pass
        return bar
    except Exception as exc:
        logger.debug("_fetch_tx_live_spot_bar(%s) skipped: %s", tx_code, exc)
        return None


async def _maybe_stitch_today_spot_bar(
    bars: list[dict[str, Any]],
    tx_code: str,
    period: str,
) -> list[dict[str, Any]]:
    """Append today's live post-open/post-close spot bar if daily K-line lags by 1~3 calendar days (e.g. indices at 15:05)."""
    if period != "day" or not bars:
        return bars
    last_d_str = str(bars[-1].get("date") or "")[:10]
    try:
        last_d = datetime.strptime(last_d_str, "%Y-%m-%d").date()
    except ValueError:
        return bars
    now_dt = datetime.now()
    gap_days = (now_dt.date() - last_d).days
    if gap_days < 1 or gap_days > 4:
        return bars
    spot = await _fetch_tx_live_spot_bar(tx_code)
    if spot and spot["date"] > last_d_str:
        return [*bars, spot]
    return bars


async def fetch_tx_kline_async(
    symbol: str,
    period: str = "day",
    count: int = 260,
    adjust: str = "qfq",
    timeout: float = 10.0,
) -> dict[str, Any]:
    """Fetch A-share K-line bars with 3-tier failover: Eastmoney -> Tencent -> Sina."""
    tx_code = _to_tx_code(symbol)
    norm_period = period if period in {"day", "week", "month"} else "day"
    norm_adjust = adjust if adjust in {"qfq", "hfq", "none", ""} else "qfq"
    adj_param = "" if norm_adjust in {"none", ""} else norm_adjust

    # 1. Try Eastmoney first (provides exact per-bar turnover_pct, change_pct, amount in 1 request)
    em_bars = await _fetch_em_kline_async(tx_code, norm_period, count, norm_adjust, timeout=min(timeout, 6.5))
    if em_bars:
        if norm_adjust in {"none", ""}:
            em_bars = await _maybe_stitch_today_spot_bar(em_bars, tx_code, norm_period)
        return {
            "status": "ok",
            "source": "eastmoney_kline",
            "tx_code": tx_code,
            "period": norm_period,
            "adjust": norm_adjust or "none",
            "bars": em_bars[-max(1, int(count)):],
            "as_of": datetime.now().isoformat(timespec="seconds"),
        }

    # 2. Fallback to Tencent fqkline (supports multi-chunk stitching for >640 bars, with 1 retry on transient error)
    tx_err = ""
    for attempt in range(2):
        try:
            merged: dict[str, dict[str, Any]] = {}
            max_per_req = 640
            target_count = max(1, int(count))

            async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=HEADERS) as client:
                chunk = await _fetch_tx_kline_chunk(
                    client, tx_code, norm_period, min(target_count, max_per_req), adj_param
                )
                for b in chunk:
                    merged[b["date"]] = b

                # If caller asks for >640 bars (e.g. 1200 daily bars ~ 5 years), fetch earlier chunk(s)
                attempts = 0
                while len(merged) < target_count and chunk and attempts < 2:
                    attempts += 1
                    earliest = min(b["date"] for b in chunk)
                    try:
                        prev_end = (datetime.strptime(earliest, "%Y-%m-%d") - timedelta(days=1)).strftime("%Y-%m-%d")
                    except ValueError:
                        break
                    remaining = min(target_count - len(merged) + 20, max_per_req)
                    older = await _fetch_tx_kline_chunk(
                        client, tx_code, norm_period, remaining, adj_param, end_date=prev_end
                    )
                    if not older:
                        break
                    added = 0
                    for b in older:
                        if b["date"] not in merged:
                            merged[b["date"]] = b
                            added += 1
                    if added == 0:
                        break
                    chunk = older

            bars = [merged[d] for d in sorted(merged.keys())][-target_count:]
            if bars:
                if norm_adjust in {"none", ""}:
                    bars = (await _maybe_stitch_today_spot_bar(bars, tx_code, norm_period))[-target_count:]
                return {
                    "status": "ok",
                    "source": "tencent_kline",
                    "tx_code": tx_code,
                    "period": norm_period,
                    "adjust": norm_adjust or "none",
                    "bars": bars,
                    "as_of": datetime.now().isoformat(timespec="seconds"),
                }
            tx_err = "K线返回为空"
        except Exception as exc:
            tx_err = str(exc)
            if attempt == 0:
                await asyncio.sleep(0.6)

    # 3. 3rd-tier backup: Sina K-line so midnight maintenance on EM+Tencent never kills technicals/chips
    sina_bars = await _fetch_sina_kline_async(tx_code, norm_period, count, timeout=min(timeout, 8.0))
    if sina_bars:
        if norm_adjust in {"none", ""}:
            sina_bars = await _maybe_stitch_today_spot_bar(sina_bars, tx_code, norm_period)
        return {
            "status": "ok",
            "source": "sina_kline",
            "tx_code": tx_code,
            "period": norm_period,
            "adjust": norm_adjust or "none",
            "bars": sina_bars[-max(1, int(count)):],
            "as_of": datetime.now().isoformat(timespec="seconds"),
        }

    logger.warning("fetch_tx_kline_async(%s) failed across EM/Tencent/Sina: %s", symbol, tx_err)
    return {"status": "failed", "source": "tencent_kline", "bars": [], "error": tx_err or "K线返回为空"}


def compute_window_performance_from_bars(
    bars: list[dict[str, Any]],
    after_date: str,
    until_date: str | None = None,
    max_trading_days: int = 5,
    anchor_price: float | None = None,
) -> dict[str, Any]:
    """Compute actual OHLC & percentage return for trading days in `(after_date, until_date]`."""
    prev_bars = [b for b in bars if b["date"] <= after_date]
    next_bars = [
        b
        for b in bars
        if b["date"] > after_date and (not until_date or b["date"] <= until_date)
    ][: max(1, int(max_trading_days))]
    if not next_bars:
        return {
            "status": "failed",
            "error": f"{after_date} 之后暂无已收盘交易日 K 线数据（可能尚未开盘或未满交易日）",
        }

    if anchor_price is not None and float(anchor_price) > 0:
        base_close = float(anchor_price)
    else:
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


async def fetch_actual_week_performance(
    symbol: str,
    after_date: str,
    max_trading_days: int = 5,
    until_date: str | None = None,
    anchor_price: float | None = None,
) -> dict[str, Any]:
    """Fetch daily K-lines and compute actual OHLC & percentage return for a natural week window."""
    res = await fetch_tx_kline_async(symbol, period="day", count=60, adjust="qfq")
    if res["status"] != "ok":
        return {"status": "failed", "error": res.get("error", "无法获取 K 线")}

    return compute_window_performance_from_bars(
        res["bars"],
        after_date=after_date,
        until_date=until_date,
        max_trading_days=max_trading_days,
        anchor_price=anchor_price,
    )


def parse_em_trends_rows(
    raw_lines: list[str],
    latest_pre_close: float | None = None,
) -> list[dict[str, Any]]:
    """Parse Eastmoney trends2 rows: 'YYYY-MM-DD HH:MM,open,price,high,low,vol_lots,amount,avg_price'."""
    points: list[dict[str, Any]] = []
    for line in raw_lines:
        if not isinstance(line, str):
            continue
        p = line.split(",")
        if len(p) < 8:
            continue
        dt_str = p[0].strip()
        parts_dt = dt_str.split(" ")
        date_str = parts_dt[0]
        time_str = parts_dt[1] if len(parts_dt) > 1 else ""
        try:
            price = float(p[2])
            if price <= 0:
                continue
            vol_lots = float(p[5])
            amount = float(p[6])
            avg_price = float(p[7]) if float(p[7]) > 0 else price
            points.append(
                {
                    "datetime": dt_str,
                    "date": date_str,
                    "time": time_str,
                    "price": price,
                    "avg_price": round(avg_price, 3),
                    "volume": vol_lots,
                    "amount": amount,
                }
            )
        except (TypeError, ValueError):
            continue

    if not points:
        return []

    # Attach exact per-day prev_close using previous trading day's final price
    dates_order: list[str] = []
    last_close_by_date: dict[str, float] = {}
    first_price_by_date: dict[str, float] = {}
    for pt in points:
        d = pt["date"]
        if d not in first_price_by_date:
            dates_order.append(d)
            first_price_by_date[d] = pt["price"]
        last_close_by_date[d] = pt["price"]

    prev_close_by_date: dict[str, float] = {}
    for idx, d in enumerate(dates_order):
        if idx == len(dates_order) - 1 and latest_pre_close and latest_pre_close > 0:
            prev_close_by_date[d] = float(latest_pre_close)
        elif idx > 0:
            prev_close_by_date[d] = last_close_by_date[dates_order[idx - 1]]
        elif latest_pre_close and latest_pre_close > 0 and len(dates_order) == 1:
            prev_close_by_date[d] = float(latest_pre_close)
        else:
            prev_close_by_date[d] = first_price_by_date[d]

    for pt in points:
        pt["prev_close"] = round(prev_close_by_date[pt["date"]], 3)
    return points


def parse_tx_intraday_days(raw_days: list[dict[str, Any]], tx_code: str = "") -> list[dict[str, Any]]:
    """Parse Tencent `app/day/query` multi-day intraday data into chronological minute points."""
    max_hhmm = "1610" if str(tx_code or "").lower().startswith("hk") else "1500"
    sorted_days = sorted(
        [d for d in raw_days if isinstance(d, dict) and d.get("date")],
        key=lambda x: str(x.get("date")),
    )
    points: list[dict[str, Any]] = []
    for day_obj in sorted_days:
        raw_date = str(day_obj.get("date", "")).strip()
        if len(raw_date) == 8 and raw_date.isdigit():
            date_str = f"{raw_date[:4]}-{raw_date[4:6]}-{raw_date[6:8]}"
        else:
            date_str = raw_date
        try:
            prec = float(day_obj.get("prec") or 0)
        except (TypeError, ValueError):
            prec = 0.0

        prev_cum_vol = 0.0
        prev_cum_amt = 0.0
        vol_divisor: float | None = None  # 100.0 if Tencent reports LOTS, 1.0 if SHARES (e.g. STAR 688xxx)
        for row in day_obj.get("data") or []:
            if not isinstance(row, str):
                continue
            parts = row.split()
            if len(parts) < 3:
                continue
            hhmm = parts[0].strip()
            if len(hhmm) == 4 and hhmm.isdigit():
                # Keep continuous-auction trading minutes (A-share 09:30~15:00 skipping 15:05 STAR fixed-price, HKEX up to 16:00)
                if hhmm < "0930" or hhmm > max_hhmm:
                    continue
                time_str = f"{hhmm[:2]}:{hhmm[2:]}"
            else:
                time_str = hhmm
            try:
                price = float(parts[1])
                cum_vol = float(parts[2])
                cum_amt = float(parts[3]) if len(parts) >= 4 else 0.0
            except (TypeError, ValueError):
                continue
            if price <= 0:
                continue
            if vol_divisor is None and cum_vol > 0 and cum_amt > 0:
                raw_ratio = cum_amt / cum_vol
                vol_divisor = 1.0 if abs(raw_ratio - price) < abs((raw_ratio / 100.0) - price) else 100.0
            bar_vol = max(0.0, cum_vol - prev_cum_vol)
            bar_amt = max(0.0, cum_amt - prev_cum_amt)
            prev_cum_vol = cum_vol
            prev_cum_amt = cum_amt
            div = vol_divisor if vol_divisor is not None else 100.0
            avg_price = (cum_amt / (cum_vol * div)) if cum_vol > 0 and cum_amt > 0 else price
            # Normalize bar volume to LOTS (手) so 1m and 5m bars share one consistent unit
            bar_vol_lots = (bar_vol / 100.0) if div == 1.0 else bar_vol
            points.append(
                {
                    "datetime": f"{date_str} {time_str}",
                    "date": date_str,
                    "time": time_str,
                    "price": price,
                    "avg_price": round(avg_price, 3),
                    "volume": round(bar_vol_lots, 2),
                    "amount": round(bar_amt, 2),
                    "prev_close": round(prec if prec > 0 else price, 3),
                }
            )
    return points


def _attach_daily_vwap_and_prev_close(
    points: list[dict[str, Any]],
    latest_pre_close: float | None = None,
) -> list[dict[str, Any]]:
    """Compute per-day cumulative VWAP (`avg_price`) if missing and attach exact per-day `prev_close`."""
    if not points:
        return []

    dates_order: list[str] = []
    last_close_by_date: dict[str, float] = {}
    first_price_by_date: dict[str, float] = {}
    cum_vol_by_date: dict[str, float] = {}
    cum_amt_by_date: dict[str, float] = {}

    for pt in points:
        d = pt["date"]
        price = float(pt["price"])
        vol_lots = float(pt.get("volume") or 0.0)
        amt = float(pt.get("amount") or (vol_lots * 100.0 * price))
        if d not in first_price_by_date:
            dates_order.append(d)
            first_price_by_date[d] = price
            cum_vol_by_date[d] = 0.0
            cum_amt_by_date[d] = 0.0
        cum_vol_by_date[d] += vol_lots
        cum_amt_by_date[d] += amt
        if pt.get("avg_price") is None:
            if cum_vol_by_date[d] > 0 and cum_amt_by_date[d] > 0:
                raw_vwap = cum_amt_by_date[d] / cum_vol_by_date[d]
                div = 1.0 if abs(raw_vwap - price) < abs((raw_vwap / 100.0) - price) else 100.0
                pt["avg_price"] = round(raw_vwap / div, 3)
            else:
                pt["avg_price"] = round(price, 3)
        pt["amount"] = round(amt, 2)
        last_close_by_date[d] = price

    prev_close_by_date: dict[str, float] = {}
    for idx, d in enumerate(dates_order):
        if idx == len(dates_order) - 1 and latest_pre_close and latest_pre_close > 0:
            prev_close_by_date[d] = float(latest_pre_close)
        elif idx > 0:
            prev_close_by_date[d] = last_close_by_date[dates_order[idx - 1]]
        elif latest_pre_close and latest_pre_close > 0 and len(dates_order) == 1:
            prev_close_by_date[d] = float(latest_pre_close)
        else:
            prev_close_by_date[d] = first_price_by_date[d]

    for pt in points:
        pt["prev_close"] = round(prev_close_by_date[pt["date"]], 3)
    return points


def parse_em_5m_rows(raw_lines: list[str], max_days: int = 20) -> list[dict[str, Any]]:
    """Parse Eastmoney 5-minute K-line rows into intraday points with daily VWAP & prev_close."""
    points: list[dict[str, Any]] = []
    for line in raw_lines:
        if not isinstance(line, str):
            continue
        p = line.split(",")
        if len(p) < 7:
            continue
        dt_str = p[0].strip()
        dt_parts = dt_str.split(" ")
        date_str = dt_parts[0]
        time_str = dt_parts[1] if len(dt_parts) > 1 else ""
        try:
            price = float(p[2])
            if price <= 0:
                continue
            vol_lots = float(p[5])
            amount = float(p[6])
            points.append(
                {
                    "datetime": dt_str,
                    "date": date_str,
                    "time": time_str,
                    "price": price,
                    "avg_price": None,
                    "volume": vol_lots,
                    "amount": amount,
                }
            )
        except (TypeError, ValueError):
            continue

    if not points:
        return []

    unique_days = list(dict.fromkeys(pt["date"] for pt in points))
    # Keep +1 extra earlier day temporarily so day 1 gets accurate prev_close, then trim to max_days
    keep_extra = set(unique_days[-(max_days + 1):])
    points = [pt for pt in points if pt["date"] in keep_extra]
    points = _attach_daily_vwap_and_prev_close(points)

    final_days = list(dict.fromkeys(pt["date"] for pt in points))[-max_days:]
    final_set = set(final_days)
    return [pt for pt in points if pt["date"] in final_set]


def parse_sina_5m_rows(raw_rows: list[dict[str, Any]], max_days: int = 20) -> list[dict[str, Any]]:
    """Parse Sina 5-minute JSON rows into intraday points with daily VWAP & prev_close."""
    points: list[dict[str, Any]] = []
    for row in raw_rows:
        if not isinstance(row, dict) or not row.get("day"):
            continue
        dt_full = str(row["day"]).strip()
        dt_str = dt_full[:16]
        dt_parts = dt_str.split(" ")
        date_str = dt_parts[0]
        time_str = dt_parts[1] if len(dt_parts) > 1 else ""
        try:
            price = float(row["close"])
            if price <= 0:
                continue
            # Sina volume is in shares; convert to lots (100 shares) to match Eastmoney/Tencent
            vol_lots = float(row.get("volume") or 0.0) / 100.0
            points.append(
                {
                    "datetime": dt_str,
                    "date": date_str,
                    "time": time_str,
                    "price": price,
                    "avg_price": None,
                    "volume": round(vol_lots, 2),
                    "amount": None,
                }
            )
        except (TypeError, ValueError):
            continue

    if not points:
        return []

    unique_days = list(dict.fromkeys(pt["date"] for pt in points))
    keep_extra = set(unique_days[-(max_days + 1):])
    points = [pt for pt in points if pt["date"] in keep_extra]
    points = _attach_daily_vwap_and_prev_close(points)

    final_days = list(dict.fromkeys(pt["date"] for pt in points))[-max_days:]
    final_set = set(final_days)
    return [pt for pt in points if pt["date"] in final_set]


async def _fetch_intraday_1m_async(tx_code: str, timeout: float = 8.0) -> tuple[list[dict[str, Any]], str]:
    """Fetch recent 5 trading days of 1-minute intraday data (Eastmoney primary, Tencent fallback)."""
    params = {
        "fields1": "f1,f2,f3,f4,f5,f6,f7,f8,f9,f10,f11,f12,f13",
        "fields2": "f51,f52,f53,f54,f55,f56,f57,f58",
        "ndays": "5",
        "secid": _to_em_secid(tx_code),
    }
    for em_url in (EM_TRENDS_URL, EM_DELAY_TRENDS_URL):
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=EM_HEADERS) as client:
                resp = await client.get(em_url, params=params)
                resp.raise_for_status()
                payload = resp.json()
            data_node = payload.get("data") or {}
            raw_trends = data_node.get("trends") or []
            pre_close = data_node.get("preClose")
            points = parse_em_trends_rows(raw_trends, latest_pre_close=float(pre_close) if pre_close else None)
            if points:
                return points, "eastmoney_intraday_1m"
        except Exception as exc:
            logger.debug("Eastmoney 1m intraday(%s, %s) fallback: %s", tx_code, em_url, exc)

    try:
        async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=HEADERS) as client:
            resp = await client.get(TX_INTRADAY_5D_URL, params={"code": tx_code})
            resp.raise_for_status()
            payload = resp.json()
            node = (payload.get("data") or {}).get(tx_code) or {}
            points = parse_tx_intraday_days(node.get("data") or [], tx_code=tx_code)
            if not points and tx_code.lower().startswith("bj") and not tx_code.lower().startswith("bj920"):
                nq_code = "nq" + tx_code[2:]
                nq_resp = await client.get(TX_INTRADAY_5D_URL, params={"code": nq_code})
                nq_resp.raise_for_status()
                nq_payload = nq_resp.json()
                nq_node = (nq_payload.get("data") or {}).get(nq_code) or {}
                points = parse_tx_intraday_days(nq_node.get("data") or [], tx_code=nq_code)
        if points:
            return points, "tencent_intraday_1m"
    except Exception as exc:
        logger.warning("_fetch_intraday_1m_async(%s) failed: %s", tx_code, exc)

    return [], "unavailable"


async def _fetch_intraday_5m_async(
    tx_code: str,
    days: int = 30,
    timeout: float = 8.0,
) -> tuple[list[dict[str, Any]], str]:
    """Fetch up to 30 trading days of 5-minute intraday data (Eastmoney primary, Sina fallback)."""
    max_days = max(5, min(30, int(days)))
    lmt = (max_days + 2) * 48

    params_5m = {
        "secid": _to_em_secid(tx_code),
        "klt": "5",
        "fqt": "1",
        "lmt": str(lmt),
        "end": "20500101",
        "fields1": "f1,f2,f3,f4,f5,f6",
        "fields2": "f51,f52,f53,f54,f55,f56,f57,f58",
    }
    for em_url in (EM_KLINE_URL, EM_DELAY_KLINE_URL):
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=EM_HEADERS) as client:
                resp = await client.get(em_url, params=params_5m)
                resp.raise_for_status()
                payload = resp.json()
            klines = (payload.get("data") or {}).get("klines") or []
            points = parse_em_5m_rows(klines, max_days=max_days)
            if points:
                return points, "eastmoney_intraday_5m"
        except Exception as exc:
            logger.debug("Eastmoney 5m intraday(%s, %s) fallback: %s", tx_code, em_url, exc)

    try:
        sina_headers = {"User-Agent": HEADERS["User-Agent"], "Referer": "https://finance.sina.com.cn/"}
        params = {"symbol": tx_code, "scale": "5", "ma": "no", "datalen": str(min(1023, lmt))}
        async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=sina_headers) as client:
            resp = await client.get(SINA_KLINE_URL, params=params)
            resp.raise_for_status()
            raw_rows = resp.json() or []
        if isinstance(raw_rows, list):
            points = parse_sina_5m_rows(raw_rows, max_days=max_days)
            if points:
                return points, "sina_intraday_5m"
    except Exception as exc:
        logger.warning("_fetch_intraday_5m_async(%s) failed: %s", tx_code, exc)

    return [], "unavailable"


async def fetch_intraday_async(
    symbol: str,
    days: int = 30,
    timeout: float = 8.0,
) -> dict[str, Any]:
    """
    Hybrid intraday fetcher (Option B):
      - `points_1m`: recent 5 trading days at 1-minute resolution
      - `points_5m`: up to 30 trading days at 5-minute resolution
    """
    tx_code = _to_tx_code(symbol)
    target_days = max(1, min(30, int(days)))

    if target_days <= 5:
        pts_1m, src_1m = await _fetch_intraday_1m_async(tx_code, timeout=timeout)
        pts_5m, src_5m = [], "skipped"
    else:
        (pts_1m, src_1m), (pts_5m, src_5m) = await asyncio.gather(
            _fetch_intraday_1m_async(tx_code, timeout=timeout),
            _fetch_intraday_5m_async(tx_code, days=target_days, timeout=timeout),
        )

    if not pts_1m and not pts_5m:
        return {
            "status": "failed",
            "source": "intraday",
            "tx_code": tx_code,
            "days": 0,
            "dates": [],
            "dates_1m": [],
            "pre_close": None,
            "points": [],
            "points_1m": [],
            "points_5m": [],
            "error": "暂时无法获取分时数据",
        }

    dates_1m = list(dict.fromkeys(pt["date"] for pt in pts_1m))
    dates_5m = list(dict.fromkeys(pt["date"] for pt in pts_5m))
    all_dates = dates_5m if len(dates_5m) >= len(dates_1m) else dates_1m
    pre_close = (pts_1m[-1]["prev_close"] if pts_1m else pts_5m[-1]["prev_close"])
    sources = [s for s in (src_1m, src_5m) if s not in ("unavailable", "skipped")]

    return {
        "status": "ok",
        "source": "+".join(sources) if sources else "intraday",
        "tx_code": tx_code,
        "days": len(all_dates),
        "dates": all_dates,
        "dates_1m": dates_1m,
        "pre_close": pre_close,
        "points": pts_1m or pts_5m,
        "points_1m": pts_1m,
        "points_5m": pts_5m,
        "as_of": datetime.now().isoformat(timespec="seconds"),
    }
