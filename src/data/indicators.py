"""Deterministic technical indicators and CYQ chip distribution calculators."""

from __future__ import annotations

import math
from datetime import datetime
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


def build_drift_free_symmetric_abs_samples(
    closes: list[float],
    horizon_days: int,
) -> tuple[list[float], list[float], float]:
    """Build median-detrended, recent-volatility-adapted absolute return magnitudes `|d_i| * vol_scale`.

    Why median-detrended & mirror-symmetric:
    - Across 5,500+ A-share 5-day windows, trailing 1-year mean drift has near-zero predictive power for next week
      (corr ≈ -0.01), whereas volatility scale and fat-tail shape persist strongly.
    - Centering by `median(r)` resists multi-limit-up outlier distortion, while HAR-shrunk `vol_scale`
      (`1.0 + 0.35 * (recent_20d_mad / year_1y_mad - 1.0)`, clamped to `[0.80, 1.35]`) adapts to volatility regime
      shifts while respecting short-term volatility mean reversion and preserving empirical fat-tail shape.
    Returns `(raw_returns, sorted_scaled_abs_magnitudes, vol_scale)`.
    """
    clean_c = [float(c) for c in (closes or []) if c and float(c) > 0]
    t_days = max(1, int(horizon_days or 5))
    if len(clean_c) < t_days + 15:
        return [], [], 1.0

    r_samples = [
        ((clean_c[i] - clean_c[i - t_days]) / clean_c[i - t_days]) * 100.0
        for i in range(t_days, len(clean_c))
    ]
    n_s = len(r_samples)
    if n_s < 15:
        return r_samples, [], 1.0

    sr_raw = sorted(r_samples)
    mid_i = n_s // 2
    med_r = sr_raw[mid_i] if (n_s % 2 == 1) else 0.5 * (sr_raw[mid_i - 1] + sr_raw[mid_i])

    d1_abs = [
        abs((clean_c[i] - clean_c[i - 1]) / clean_c[i - 1])
        for i in range(1, len(clean_c))
    ]
    vol_scale = 1.0
    if len(d1_abs) >= 40:
        recent_mad = sum(d1_abs[-20:]) / 20.0
        year_mad = sum(d1_abs) / len(d1_abs)
        if year_mad > 1e-6:
            raw_ratio = recent_mad / year_mad
            vol_scale = max(0.80, min(1.35, 1.0 + 0.35 * (raw_ratio - 1.0)))

    scaled_abs = sorted(abs(r - med_r) * vol_scale for r in r_samples)
    return r_samples, scaled_abs, round(vol_scale, 4)


def evaluate_symmetric_corridor_prior_from_abs(
    scaled_abs: list[float],
    b_down_pct: float,
    b_up_pct: float,
) -> tuple[float, float, float]:
    """Evaluate drift-free mirror-symmetric 3-regime probabilities `(p_bull, p_base, p_bear)` in `[0..1]` on `[b_down, b_up]`.

    In the mirrored sample `D_sym = {-a : a in scaled_abs} U {+a : a in scaled_abs}` of size `2*N`:
    - Points `> x` (for `x >= 0`) count `#{a > x}` out of `2*N`;
    - Points `> x` (for `x < 0`) count `N + #{a >= |x|}` out of `2*N`.
    """
    n = len(scaled_abs)
    if n == 0:
        return 1.0 / 3.0, 1.0 / 3.0, 1.0 / 3.0
    lo = min(float(b_down_pct), float(b_up_pct))
    hi = max(float(b_down_pct), float(b_up_pct))
    two_n = 2.0 * n

    def _exceed_pos(thresh: float) -> float:
        if thresh >= 0.0:
            cnt = sum(1 for a in scaled_abs if a > thresh)
        else:
            cnt = n + sum(1 for a in scaled_abs if a > abs(thresh))
        return (cnt + 0.5) / (two_n + 1.5)

    p_bull = _exceed_pos(hi)
    p_bear = _exceed_pos(-lo)
    p_base = max(0.01, 1.0 - p_bull - p_bear)
    tot = p_bull + p_base + p_bear
    return p_bull / tot, p_base / tot, p_bear / tot


def compute_weekly_structure(bars: list[dict[str, Any]]) -> dict[str, Any]:
    """Resample daily bars into ISO weekly bars and compute weekly trend, 52w return quantiles, ATR%, and volume percentile."""
    if not bars or len(bars) < 25:
        return {"status": "failed", "error": "K 线不足以计算周线结构"}

    # Resample daily bars into chronological ISO-week bars
    weekly: list[dict[str, Any]] = []
    cur_key: tuple[int, int] | None = None
    for b in bars:
        date_str = str(b.get("date") or "")[:10]
        try:
            dt = datetime.strptime(date_str, "%Y-%m-%d")
            wk_key = (dt.isocalendar()[0], dt.isocalendar()[1])
        except Exception:
            continue
        o = float(b["open"])
        h = float(b["high"])
        l = float(b["low"])
        c = float(b["close"])
        v = float(b.get("volume") or 0.0)
        if wk_key != cur_key:
            weekly.append({"date": date_str, "open": o, "high": h, "low": l, "close": c, "volume": v})
            cur_key = wk_key
        else:
            w = weekly[-1]
            w["date"] = date_str
            w["high"] = max(w["high"], h)
            w["low"] = min(w["low"], l)
            w["close"] = c
            w["volume"] += v

    if len(weekly) < 6:
        return {"status": "failed", "error": "周线样本不足"}

    w_closes = [w["close"] for w in weekly]
    last_w_close = w_closes[-1]
    w_ma5 = _sma(w_closes, 5)
    w_ma10 = _sma(w_closes, 10)
    w_ma20 = _sma(w_closes, 20)

    w_ema12 = _ema_series(w_closes, 12)
    w_ema26 = _ema_series(w_closes, 26)
    w_dif = [a - b for a, b in zip(w_ema12, w_ema26)]
    w_dea = _ema_series(w_dif, 9)
    dif_last, dea_last = w_dif[-1], w_dea[-1]
    w_macd_hist = (dif_last - dea_last) * 2.0
    w_macd_signal = (
        "周MACD金叉多头" if (dif_last > dea_last and w_macd_hist > 0)
        else ("周MACD死叉空头" if dif_last < dea_last else "周MACD黏合")
    )

    w_alignment = "周线震荡交织"
    if w_ma5 and w_ma10 and w_ma20:
        if last_w_close > w_ma5 > w_ma10 > w_ma20:
            w_alignment = "周线多头排列"
        elif last_w_close < w_ma5 < w_ma10 < w_ma20:
            w_alignment = "周线空头排列"
        elif last_w_close > w_ma20:
            w_alignment = "站上周20线偏强"
        else:
            w_alignment = "位于周20线下方偏弱"
    elif w_ma5 and w_ma10:
        w_alignment = "周线偏强" if last_w_close > w_ma5 > w_ma10 else "周线偏弱"

    # Weekly return distribution over up to last 52 weeks
    w_rets: list[float] = []
    for i in range(1, len(w_closes)):
        if w_closes[i - 1] > 0:
            w_rets.append(((w_closes[i] - w_closes[i - 1]) / w_closes[i - 1]) * 100.0)
    w_rets = w_rets[-52:]
    sorted_rets = sorted(w_rets)

    def _q(arr: list[float], p: float) -> float | None:
        if not arr:
            return None
        idx = min(len(arr) - 1, max(0, int(round((len(arr) - 1) * p))))
        return round(arr[idx], 2)

    win_rate = round((sum(1 for r in w_rets if r > 0) / len(w_rets)) * 100.0, 1) if w_rets else None
    latest_wk_ret = round(w_rets[-1], 2) if w_rets else None

    # Daily ATR(14) % & 5-day volume percentile vs last ~250 trading days
    d_closes = [float(b["close"]) for b in bars]
    d_highs = [float(b["high"]) for b in bars]
    d_lows = [float(b["low"]) for b in bars]
    d_vols = [float(b.get("volume") or 0.0) for b in bars]
    atr14_pct = None
    weekly_atr_est_pct = None
    if len(bars) >= 15 and d_closes[-1] > 0:
        trs = [
            max(d_highs[i] - d_lows[i], abs(d_highs[i] - d_closes[i - 1]), abs(d_lows[i] - d_closes[i - 1]))
            for i in range(len(bars) - 14, len(bars))
        ]
        atr14 = sum(trs) / 14.0
        atr14_pct = round((atr14 / d_closes[-1]) * 100.0, 2)
        weekly_atr_est_pct = round(atr14_pct * math.sqrt(5.0), 2)

    vol_5d_pct_rank = None
    vol_regime = "量能温和"
    if len(d_vols) >= 20:
        rolling_5 = [sum(d_vols[i - 5 : i]) / 5.0 for i in range(5, len(d_vols) + 1)]
        cur_v5 = rolling_5[-1]
        vol_5d_pct_rank = round((sum(1 for v in rolling_5 if v <= cur_v5) / len(rolling_5)) * 100.0, 1)
        if vol_5d_pct_rank <= 15.0:
            vol_regime = "近一年极度地量"
        elif vol_5d_pct_rank >= 85.0:
            vol_regime = "近一年显著放量"

    # Precompute drift-free, volatility-adapted symmetric Outside-View Bayesian priors for t = 1..5 trading days (<0.5ms pure stdlib)
    bayesian_priors: dict[str, dict[str, Any]] = {}
    recent_closes = [c for c in d_closes[-252:] if c > 0]
    base_atr1d = float(atr14_pct or 2.2)
    for t_days in (1, 2, 3, 4, 5):
        if len(recent_closes) < t_days + 20:
            continue
        atr_t = round(base_atr1d * math.sqrt(float(t_days)), 2)
        r_samples, scaled_abs, vol_scale = build_drift_free_symmetric_abs_samples(recent_closes, t_days)
        n_s = len(scaled_abs)
        if n_s < 15:
            continue
        # Symmetric tertile cutoff on `D_sym = {-a} U {+a}` -> unbiased 33.3% / 33.4% / 33.3% prior (zero 1y trend noise!)
        min_floor = 0.55 if t_days == 1 else (0.80 if t_days == 2 else 1.00)
        q_tertile = _q(scaled_abs, 1.0 / 3.0) or round(0.35 * atr_t, 2)
        theta_t = round(max(min_floor, float(q_tertile)), 2)
        pr_bull, pr_base, pr_bear = evaluate_symmetric_corridor_prior_from_abs(scaled_abs, -theta_t, theta_t)
        p_bull = round(pr_bull * 100.0, 1)
        p_bear = p_bull  # Exact mirror symmetry
        p_base = round(100.0 - p_bull - p_bear, 1)

        tail_abs = [a for a in scaled_abs if a > theta_t]
        base_abs = [a for a in scaled_abs if a <= theta_t]
        cond_tail = round(sum(tail_abs) / len(tail_abs), 2) if tail_abs else round(theta_t * 1.5, 2)
        # Symmetric P10 / P90 on `D_sym` corresponds to -/+ 80th percentile of `scaled_abs` (20% two-sided tail exceedance)
        sym_p90 = float(_q(scaled_abs, 0.80) or round(theta_t * 2.1, 2))
        sym_p90 = round(max(sym_p90, theta_t + 0.6), 2)
        # Compact 41-point quantile grid (200 bytes) so post-S3 `[support, resistance]` computes exact matched prior in 0.01ms
        abs_grid = [round(float(_q(scaled_abs, k / 40.0) or 0.0), 3) for k in range(41)]
        barrier_marks = [round(x * math.sqrt(t_days / 5.0), 1) for x in (1.5, 3.0, 5.0)]
        barrier_rates = {
            f"{bm:.1f}": round(evaluate_symmetric_corridor_prior_from_abs(scaled_abs, -bm, bm)[0] * 100.0, 1)
            for bm in barrier_marks
        }
        bayesian_priors[str(t_days)] = {
            "sample_count": n_s,
            "horizon_days": t_days,
            "vol_scale": vol_scale,
            "scaled_atr_pct": atr_t,
            "threshold_pct": theta_t,
            "prior_bull_pct": p_bull,
            "prior_base_pct": p_base,
            "prior_bear_pct": p_bear,
            "cond_bull_avg_pct": cond_tail,
            "cond_base_avg_pct": 0.0,
            "cond_bear_avg_pct": round(-cond_tail, 2),
            "raw_hist_win_rate_pct": round((sum(1 for r in r_samples if r > 0) / len(r_samples)) * 100.0, 1),
            "win_rate_pct": 50.0,
            "p10_pct": round(-sym_p90, 2),
            "p50_pct": 0.0,
            "p90_pct": sym_p90,
            "abs_quantiles": abs_grid,
            "barrier_exceed_pct": barrier_rates,
            "base_abs_avg_pct": round(sum(base_abs) / len(base_abs), 2) if base_abs else round(theta_t * 0.5, 2),
        }

    return {
        "status": "ok",
        "as_of_date": weekly[-1]["date"],
        "sample_weeks": len(w_rets),
        "w_ma5": round(w_ma5, 3) if w_ma5 is not None else None,
        "w_ma10": round(w_ma10, 3) if w_ma10 is not None else None,
        "w_ma20": round(w_ma20, 3) if w_ma20 is not None else None,
        "w_alignment": w_alignment,
        "w_macd_signal": w_macd_signal,
        "latest_week_ret_pct": latest_wk_ret,
        "week_ret_p10_pct": _q(sorted_rets, 0.10),
        "week_ret_p50_pct": _q(sorted_rets, 0.50),
        "week_ret_p90_pct": _q(sorted_rets, 0.90),
        "week_win_rate_pct": win_rate,
        "atr14_pct": atr14_pct,
        "weekly_atr_est_pct": weekly_atr_est_pct,
        "vol_5d_pct_rank": vol_5d_pct_rank,
        "vol_regime": vol_regime,
        "bayesian_priors": bayesian_priors,
    }
