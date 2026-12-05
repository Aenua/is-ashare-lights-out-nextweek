"""Deterministic technical indicators and CYQ chip distribution calculators."""

from __future__ import annotations

import math
from typing import Any


def _sma(values: list[float], period: int) -> float | None:
    if len(values) < period or period <= 0:
        return None
    return sum(values[-period:]) / period


def _ema_series(values: list[float], period: int) -> list[float]:
    if not values:
        return []
    alpha = 2.0 / (period + 1.0)
    out = [values[0]]
    for v in values[1:]:
        out.append(alpha * v + (1.0 - alpha) * out[-1])
    return out


def compute_technical_indicators(bars: list[dict[str, Any]]) -> dict[str, Any]:
    """Compute MA/EMA/MACD/RSI/KDJ/BOLL/ATR/support/resistance from chronological K-line bars."""
    if not bars or len(bars) < 5:
        return {"status": "failed", "error": "K 线数据不足"}

    closes = [float(b["close"]) for b in bars]
    highs = [float(b["high"]) for b in bars]
    lows = [float(b["low"]) for b in bars]
    volumes = [float(b.get("volume") or 0.0) for b in bars]
    last_close = closes[-1]
    last_date = bars[-1]["date"]

    ma5 = _sma(closes, 5)
    ma10 = _sma(closes, 10)
    ma20 = _sma(closes, 20)
    ma60 = _sma(closes, 60)
    ma120 = _sma(closes, 120)

    # MACD (12, 26, 9)
    ema12 = _ema_series(closes, 12)
    ema26 = _ema_series(closes, 26)
    dif_series = [a - b for a, b in zip(ema12, ema26)]
    dea_series = _ema_series(dif_series, 9)
    dif = dif_series[-1]
    dea = dea_series[-1]
    macd_hist = (dif - dea) * 2.0

    # RSI (6, 14)
    def _calc_rsi(period: int) -> float | None:
        if len(closes) <= period:
            return None
        gains: list[float] = []
        losses: list[float] = []
        for i in range(len(closes) - period, len(closes)):
            diff = closes[i] - closes[i - 1]
            gains.append(max(diff, 0.0))
            losses.append(max(-diff, 0.0))
        avg_gain = sum(gains) / period
        avg_loss = sum(losses) / period
        if avg_loss == 0:
            return 100.0
        rs = avg_gain / avg_loss
        return 100.0 - (100.0 / (1.0 + rs))

    rsi6 = _calc_rsi(6)
    rsi14 = _calc_rsi(14)

    # KDJ (9, 3, 3)
    k_val, d_val = 50.0, 50.0
    for i in range(len(closes)):
        start = max(0, i - 8)
        low_n = min(lows[start : i + 1])
        high_n = max(highs[start : i + 1])
        rsv = 50.0 if high_n == low_n else ((closes[i] - low_n) / (high_n - low_n)) * 100.0
        k_val = (2.0 / 3.0) * k_val + (1.0 / 3.0) * rsv
        d_val = (2.0 / 3.0) * d_val + (1.0 / 3.0) * k_val
    j_val = 3.0 * k_val - 2.0 * d_val

    # Bollinger Bands (20, 2)
    boll_mid = ma20
    boll_upper = None
    boll_lower = None
    if ma20 is not None and len(closes) >= 20:
        win = closes[-20:]
        variance = sum((x - ma20) ** 2 for x in win) / 20.0
        std = math.sqrt(variance)
        boll_upper = ma20 + 2.0 * std
        boll_lower = ma20 - 2.0 * std

    # ATR 14
    atr14 = None
    if len(bars) >= 15:
        trs: list[float] = []
        for i in range(len(bars) - 14, len(bars)):
            tr = max(
                highs[i] - lows[i],
                abs(highs[i] - closes[i - 1]),
                abs(lows[i] - closes[i - 1]),
            )
            trs.append(tr)
        atr14 = sum(trs) / 14.0

    # Multi-horizon returns
    def _ret(n: int) -> float | None:
        if len(closes) <= n or closes[-n - 1] <= 0:
            return None
        return round(((last_close - closes[-n - 1]) / closes[-n - 1]) * 100.0, 2)

    vol_ma20 = _sma(volumes, 20)
    vol_ratio_20 = round(volumes[-1] / vol_ma20, 2) if (vol_ma20 and vol_ma20 > 0) else None

    recent_20_high = max(highs[-20:]) if len(highs) >= 20 else max(highs)
    recent_20_low = min(lows[-20:]) if len(lows) >= 20 else min(lows)
    recent_60_high = max(highs[-60:]) if len(highs) >= 60 else max(highs)
    recent_60_low = min(lows[-60:]) if len(lows) >= 60 else min(lows)

    # Trend summary label
    ma_alignment = "震荡交织"
    if ma5 and ma10 and ma20:
        if last_close > ma5 > ma10 > ma20:
            ma_alignment = "短期多头排列"
        elif last_close < ma5 < ma10 < ma20:
            ma_alignment = "短期空头排列"
        elif last_close > ma20:
            ma_alignment = "站上20日线偏强"
        else:
            ma_alignment = "位于20日线下方偏弱"

    def _r(v: float | None, nd: int = 3) -> float | None:
        return round(v, nd) if v is not None else None

    return {
        "status": "ok",
        "as_of_date": last_date,
        "last_close": round(last_close, 3),
        "ma5": _r(ma5),
        "ma10": _r(ma10),
        "ma20": _r(ma20),
        "ma60": _r(ma60),
        "ma120": _r(ma120),
        "ma_alignment": ma_alignment,
        "macd_dif": _r(dif, 4),
        "macd_dea": _r(dea, 4),
        "macd_hist": _r(macd_hist, 4),
        "macd_signal": "金叉多头区" if dif > dea and macd_hist > 0 else ("死叉空头区" if dif < dea else "黏合待选方向"),
        "rsi6": _r(rsi6, 2),
        "rsi14": _r(rsi14, 2),
        "kdj_k": _r(k_val, 2),
        "kdj_d": _r(d_val, 2),
        "kdj_j": _r(j_val, 2),
        "boll_upper": _r(boll_upper),
        "boll_mid": _r(boll_mid),
        "boll_lower": _r(boll_lower),
        "atr14": _r(atr14),
        "ret_5d_pct": _ret(5),
        "ret_20d_pct": _ret(20),
        "ret_60d_pct": _ret(60),
        "vol_ratio_vs_20d": vol_ratio_20,
        "high_20d": round(recent_20_high, 3),
        "low_20d": round(recent_20_low, 3),
        "high_60d": round(recent_60_high, 3),
        "low_60d": round(recent_60_low, 3),
        "drawdown_from_60d_high_pct": round(((last_close - recent_60_high) / recent_60_high) * 100.0, 2)
        if recent_60_high > 0
        else None,
    }


def compute_chip_distribution(
    bars: list[dict[str, Any]],
    bins: int = 80,
    lookback: int = 120,
) -> dict[str, Any]:
    """Approximate CYQ chip distribution using turnover-decayed triangular volume allocation."""
    if not bars or len(bars) < 20:
        return {"status": "failed", "error": "K 线不足以估算筹码分布"}

    window = bars[-lookback:]
    min_price = min(float(b["low"]) for b in window)
    max_price = max(float(b["high"]) for b in window)
    if max_price <= min_price:
        return {"status": "failed", "error": "价格区间无效"}

    step = (max_price - min_price) / bins
    grid = [min_price + (i + 0.5) * step for i in range(bins)]
    chips = [0.0] * bins

    avg_vol = sum(float(b.get("volume") or 0.0) for b in window) / len(window)
    for b in window:
        low = float(b["low"])
        high = float(b["high"])
        close = float(b["close"])
        vol = float(b.get("volume") or 0.0)
        if vol <= 0:
            continue
        # Estimate daily decay factor (capped between 1% and 20% daily turnover proxy)
        rel_turn = (vol / avg_vol) * 0.03 if avg_vol > 0 else 0.03
        decay = min(0.20, max(0.01, rel_turn))
        chips = [c * (1.0 - decay) for c in chips]

        typical = (high + low + 2.0 * close) / 4.0
        span = max(high - low, step)
        weights = []
        w_sum = 0.0
        for p in grid:
            if p < low - step or p > high + step:
                weights.append(0.0)
            else:
                w = max(0.05, 1.0 - abs(p - typical) / span)
                weights.append(w)
                w_sum += w
        if w_sum > 0:
            for i, w in enumerate(weights):
                if w > 0:
                    chips[i] += decay * (w / w_sum)

    total_chips = sum(chips)
    if total_chips <= 0:
        return {"status": "failed", "error": "筹码总量计算异常"}

    norm = [c / total_chips for c in chips]
    last_close = float(window[-1]["close"])

    profit_ratio = sum(w for p, w in zip(grid, norm) if p <= last_close)
    avg_cost = sum(p * w for p, w in zip(grid, norm))

    def _percentile(q: float) -> float:
        acc = 0.0
        for p, w in zip(grid, norm):
            acc += w
            if acc >= q:
                return p
        return grid[-1]

    cost_05 = _percentile(0.05)
    cost_95 = _percentile(0.95)
    concentration_90 = ((cost_95 - cost_05) / (cost_95 + cost_05)) * 100.0 if (cost_95 + cost_05) > 0 else 0.0

    if profit_ratio >= 0.85:
        chip_signal = "高度获利盘（警惕获利了结抛压，但也可能强势锁仓）"
    elif profit_ratio <= 0.15:
        chip_signal = "深度套牢区（上方套牢盘沉重，反弹易遇解套抛压）"
    elif concentration_90 <= 12.0:
        chip_signal = "筹码高度集中（即将变盘，关注放量突破方向）"
    else:
        chip_signal = "筹码相对分散（区间震荡换手格局）"

    return {
        "status": "ok",
        "profit_ratio_pct": round(profit_ratio * 100.0, 2),
        "avg_cost": round(avg_cost, 3),
        "cost_90_low": round(cost_05, 3),
        "cost_90_high": round(cost_95, 3),
        "concentration_90_pct": round(concentration_90, 2),
        "price_vs_avg_cost_pct": round(((last_close - avg_cost) / avg_cost) * 100.0, 2) if avg_cost > 0 else 0.0,
        "chip_signal": chip_signal,
    }
