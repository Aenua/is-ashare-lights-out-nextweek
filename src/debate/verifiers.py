"""Deterministic Environmental Harness verifiers for A-share weekly debate.

Replaces fragile/expensive Cognitive Harness LLM crutches (blocking `fact_sheet` summarization,
same-model `dispute_fact_check` soft auditing, and natural-language square-root math instructions)
with 0ms, 100%-reproducible Python ground-truth verifiers:
1. Remaining-trading-day sqrt(t/5) historical volatility & ATR calibration band;
2. Unstructured risk-tag, pre-ex-rights price & magnitude-outlier scanner;
3. Exact citation ID ([Q/T/C/F/R/M/A/N/W/MEM/G#]) & URL grounding auditor across Bull/Bear claims;
4. Post-verdict price/range/enum consistency guardrails.
"""

from __future__ import annotations

import math
import re
from typing import Any

VALID_LIGHTS_RATINGS = ("吃大肉", "小吃一口", "震荡磨人", "关灯预警", "关灯吃面")
VALID_DIRECTIONS = ("UP", "DOWN", "SIDEWAYS")

_EVIDENCE_ID_RE = re.compile(r"\b(MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+)\b|追证(\d+)|压测新证(\d+)")
_AIM_PRICE_RE = re.compile(r"(?:目标价|成交价)\s*([0-9]+(?:\.[0-9]+)?)\s*元")


def _to_float(val: Any) -> float | None:
    try:
        return None if val is None else float(val)
    except (TypeError, ValueError):
        return None


def compute_ashare_price_limits(
    packet: dict[str, Any],
    time_ctx: dict[str, Any] | None = None,
) -> dict[str, Any] | None:
    """Deterministically resolve A-share board daily price-limit rules (±5% ST / ±10% Main / ±20% STAR & ChiNext / ±30% BSE)
    and compound exact cent-rounded physical ceiling/floor prices over `remaining_trading_days`.
    """
    tc = time_ctx or {}
    rem_days = max(1, min(5, int(tc.get("remaining_trading_days") or 5)))
    market = str(packet.get("market") or "").strip().lower()
    if market == "hk":
        return None

    code = str(packet.get("symbol") or "").strip()
    quote = packet.get("quote") or {}
    tech = packet.get("technicals") or {}
    name = str(packet.get("name") or quote.get("name") or "").strip()

    if "ST" in name.upper():
        limit_ratio = 0.05
        board_label = "ST风险警示板(±5%)"
    elif code.startswith(("688", "689")):
        limit_ratio = 0.20
        board_label = "科创板(±20%)"
    elif code.startswith(("300", "301")):
        limit_ratio = 0.20
        board_label = "创业板(±20%)"
    elif market == "bj" or code.startswith(("8", "43", "83", "87", "920")):
        limit_ratio = 0.30
        board_label = "北交所(±30%)"
    else:
        limit_ratio = 0.10
        board_label = "沪深主板(±10%)"

    last_price = _to_float(quote.get("price")) or _to_float(tech.get("last_close"))
    if not last_price or last_price <= 0:
        return {
            "board_label": board_label,
            "daily_limit_pct": round(limit_ratio * 100.0, 1),
            "limit_ratio": limit_ratio,
            "remaining_trading_days": rem_days,
            "is_intraday_session": False,
            "intraday_chg_pct": None,
            "horizon_min_price": None,
            "horizon_max_price": None,
            "horizon_min_pct": None,
            "horizon_max_pct": None,
        }

    prev_close = _to_float(quote.get("prev_close"))
    raw_qt = "".join(ch for ch in str(quote.get("quote_time") or "") if ch.isdigit())
    quote_date = f"{raw_qt[:4]}-{raw_qt[4:6]}-{raw_qt[6:8]}" if len(raw_qt) >= 8 else ""
    start_date = str(tc.get("start_date") or "").strip()[:10]
    is_intraday = bool(
        prev_close
        and prev_close > 0
        and (
            bool(tc.get("is_intraday"))
            or (quote_date and start_date and quote_date == start_date)
        )
    )

    if is_intraday and prev_close and prev_close > 0:
        max_px = round(prev_close * (1.0 + limit_ratio), 2)
        min_px = round(prev_close * (1.0 - limit_ratio), 2)
        future_days = max(0, rem_days - 1)
        intraday_chg = round(((last_price - prev_close) / prev_close) * 100.0, 2)
    else:
        max_px = round(last_price, 2)
        min_px = round(last_price, 2)
        future_days = rem_days
        intraday_chg = None

    for _ in range(future_days):
        max_px = round(max_px * (1.0 + limit_ratio), 2)
        min_px = max(0.01, round(min_px * (1.0 - limit_ratio), 2))

    max_pct = round(((max_px - last_price) / last_price) * 100.0, 2)
    min_pct = round(((min_px - last_price) / last_price) * 100.0, 2)

    return {
        "board_label": board_label,
        "daily_limit_pct": round(limit_ratio * 100.0, 1),
        "limit_ratio": limit_ratio,
        "remaining_trading_days": rem_days,
        "is_intraday_session": is_intraday,
        "intraday_chg_pct": intraday_chg,
        "horizon_min_price": min_px,
        "horizon_max_price": max_px,
        "horizon_min_pct": min_pct,
        "horizon_max_pct": max_pct,
    }


def compute_volatility_calibration(
    packet: dict[str, Any],
    time_ctx: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Deterministically compute remaining-day sqrt(t/5) volatility & price reference bands."""
    tc = time_ctx or {}
    rem_days = max(1, min(5, int(tc.get("remaining_trading_days") or 5)))
    scale = math.sqrt(rem_days / 5.0)

    quote = packet.get("quote") or {}
    tech = packet.get("technicals") or {}
    ws = packet.get("weekly_structure") or packet.get("weekly_stats") or {}

    last_price = _to_float(quote.get("price")) or _to_float(tech.get("last_close"))

    weekly_atr_pct = _to_float(ws.get("weekly_atr_est_pct"))
    p10 = _to_float(ws.get("week_ret_p10_pct"))
    p50 = _to_float(ws.get("week_ret_p50_pct"))
    p90 = _to_float(ws.get("week_ret_p90_pct"))

    # Fallback: parse from calc_weekly_structure evidence text or daily ATR14 if dict not attached
    if weekly_atr_pct is None:
        for ev in packet.get("evidence_items") or []:
            if ev.get("source") == "calc_weekly_structure":
                txt = str(ev.get("text") or "")
                m_atr = re.search(r"周自然波幅\s*±([0-9.]+)%", txt)
                if m_atr:
                    weekly_atr_pct = _to_float(m_atr.group(1))
                m_p = re.search(r"P10=([+-]?[0-9.]+)%\s*/\s*中位=([+-]?[0-9.]+)%\s*/\s*P90=([+-]?[0-9.]+)%", txt)
                if m_p:
                    p10 = _to_float(m_p.group(1))
                    p50 = _to_float(m_p.group(2))
                    p90 = _to_float(m_p.group(3))
                break

    if weekly_atr_pct is None:
        atr14 = _to_float(tech.get("atr14"))
        if atr14 is not None and last_price and last_price > 0:
            weekly_atr_pct = round((atr14 / last_price) * 100.0 * math.sqrt(5.0), 2)

    scaled_atr_pct = round(weekly_atr_pct * scale, 2) if weekly_atr_pct is not None else None
    pre_priors = ws.get("bayesian_priors") if isinstance(ws.get("bayesian_priors"), dict) else {}
    emp_hit = pre_priors.get(str(rem_days)) or pre_priors.get(rem_days)
    if isinstance(emp_hit, dict) and emp_hit.get("p10_pct") is not None and emp_hit.get("p90_pct") is not None:
        scaled_p10 = round(float(emp_hit["p10_pct"]), 2)
        scaled_p50 = round(float(emp_hit.get("p50_pct") or 0.0), 2)
        scaled_p90 = round(float(emp_hit["p90_pct"]), 2)
    else:
        scaled_p10 = round(p10 * scale, 2) if p10 is not None else None
        scaled_p50 = round(p50 * scale, 2) if p50 is not None else None
        scaled_p90 = round(p90 * scale, 2) if p90 is not None else None

    price_limits = compute_ashare_price_limits(packet, time_ctx=tc)

    atr_low_price = (
        round(last_price * (1.0 - scaled_atr_pct / 100.0), 2)
        if (last_price and scaled_atr_pct is not None)
        else None
    )
    atr_high_price = (
        round(last_price * (1.0 + scaled_atr_pct / 100.0), 2)
        if (last_price and scaled_atr_pct is not None)
        else None
    )
    if price_limits and price_limits.get("horizon_min_price") and atr_low_price is not None:
        atr_low_price = max(float(price_limits["horizon_min_price"]), atr_low_price)
    if price_limits and price_limits.get("horizon_max_price") and atr_high_price is not None:
        atr_high_price = min(float(price_limits["horizon_max_price"]), atr_high_price)

    parts = [f"覆盖交易日={rem_days}日（波幅缩放系数 √({rem_days}/5)={scale:.3f}）"]
    if last_price:
        intra_s = ""
        if price_limits and price_limits.get("is_intraday_session") and price_limits.get("intraday_chg_pct") is not None:
            intra_s = f"（盘中已走 {price_limits['intraday_chg_pct']:+.2f}%）"
        parts.append(f"基准现价={last_price:.2f}元{intra_s}")
    if scaled_atr_pct is not None:
        price_band_s = f"（对应现价客观波动带 [{atr_low_price:.2f}, {atr_high_price:.2f}] 元）" if atr_low_price and atr_high_price else ""
        parts.append(f"ATR折算{rem_days}日自然波幅=±{scaled_atr_pct:.2f}%{price_band_s}")
    if price_limits and price_limits.get("horizon_min_price") and price_limits.get("horizon_max_price") and (rem_days <= 2 or price_limits.get("is_intraday_session")):
        parts.append(
            f"{price_limits['board_label']}物理涨跌停极值=[{price_limits['horizon_min_price']:.2f}, {price_limits['horizon_max_price']:.2f}]元"
            f"({price_limits['horizon_min_pct']:+.2f}%~{price_limits['horizon_max_pct']:+.2f}%)"
        )
    if scaled_p10 is not None and scaled_p90 is not None:
        p50_s = f" / 中位 {scaled_p50:+.2f}%" if scaled_p50 is not None else ""
        parts.append(f"近1年历史周涨跌折算{rem_days}日分位带=[P10 {scaled_p10:+.2f}%{p50_s} / P90 {scaled_p90:+.2f}%]")

    return {
        "remaining_trading_days": rem_days,
        "sqrt_scale": round(scale, 4),
        "reference_price": last_price,
        "weekly_atr_pct": weekly_atr_pct,
        "scaled_atr_pct": scaled_atr_pct,
        "atr_price_band": [atr_low_price, atr_high_price] if (atr_low_price and atr_high_price) else None,
        "scaled_p10_pct": scaled_p10,
        "scaled_p50_pct": scaled_p50,
        "scaled_p90_pct": scaled_p90,
        "price_limits": price_limits,
        "summary_line": "；".join(parts),
    }


def build_deterministic_dossier_audit(
    packet: dict[str, Any],
    time_ctx: dict[str, Any] | None = None,
    r1_web_items: list[dict[str, str]] | None = None,
) -> dict[str, Any]:
    """0ms Python Environmental Audit replacing the blocking `fact_sheet` LLM summarization stage."""
    vol_anchor = compute_volatility_calibration(packet, time_ctx=time_ctx)
    quote = packet.get("quote") or {}
    tech = packet.get("technicals") or {}
    chips = packet.get("chips") or {}
    last_price = vol_anchor["reference_price"]

    snap_parts: list[str] = []
    if last_price is not None:
        chg = quote.get("change_pct")
        chg_s = f"({float(chg):+.2f}%)" if chg is not None else ""
        snap_parts.append(f"现价 {last_price}{chg_s} 元")
    if tech.get("ma_alignment"):
        snap_parts.append(f"日线{tech['ma_alignment']}")
    if chips.get("profit_ratio_pct") is not None:
        snap_parts.append(f"获利盘 {chips['profit_ratio_pct']}%")
    snap_parts.append(vol_anchor["summary_line"])

    anomaly_warnings: list[str] = []

    for ev in packet.get("evidence_items") or []:
        ev_id = str(ev.get("id") or "")
        txt = str(ev.get("text") or "")

        if "除权前未复权价" in txt:
            anomaly_warnings.append(f"[{ev_id}] 含除权前历史未复权价格，引用时须以折算复权价为准，禁止直接按未复权原值测算空间")

        if last_price and last_price > 0 and "除权前未复权价" not in txt:
            for m in _AIM_PRICE_RE.finditer(txt):
                val = _to_float(m.group(1))
                if val and (val > last_price * 2.4 or val < last_price * 0.42):
                    anomaly_warnings.append(
                        f"[{ev_id}] 提及价格 {val} 元偏离当前现价({last_price}元)逾1倍，疑似旧除权口径或极端值，禁止盲目当作短期目标价"
                    )

    for idx, w in enumerate(r1_web_items or [], start=1):
        w_txt = f"{w.get('title', '')} {w.get('snippet', '')}"
        if last_price and last_price > 0:
            for m in _AIM_PRICE_RE.finditer(w_txt):
                val = _to_float(m.group(1))
                if val and (val > last_price * 2.4 or val < last_price * 0.42):
                    anomaly_warnings.append(
                        f"[G{idx}] 外部网文提及价格 {val} 元与现价({last_price}元)跨度极大，注意甄别除权口径或软文夸大"
                    )

    failed_sources = [k for k, v in (packet.get("sources_status") or {}).items() if v == "failed"]
    missing_notes = (
        [f"以下 {len(failed_sources)} 项数据源本次拉取未返回，禁止脑补对应指标：{', '.join(failed_sources)}"]
        if failed_sources
        else []
    )

    return {
        "mode": "deterministic_env_audit",
        "stock_snapshot": "；".join(snap_parts),
        "market_mood": "",
        "volatility_anchor": vol_anchor,
        "hard_facts": [],
        "risk_red_flags": [],
        "anomaly_warnings": anomaly_warnings[:8],
        "missing_data_notes": missing_notes,
    }


def _audit_side_points(
    points: list[dict[str, Any]],
    valid_ids: set[str],
    ex_rights_ids: set[str],
    valid_urls: set[str],
    valid_titles: list[str] | None = None,
) -> dict[str, Any]:
    verified_ids: list[str] = []
    unverified_refs: list[str] = []
    ex_rights_hits: list[str] = []
    norm_titles = [t.strip().lower() for t in (valid_titles or []) if len(t.strip()) >= 4]

    for pt in points or []:
        if not isinstance(pt, dict):
            continue
        refs = pt.get("evidence_refs") or []
        for raw_ref in refs:
            r_str = str(raw_ref or "").strip()
            if not r_str:
                continue
            matched_ids: list[str] = []
            for m in _EVIDENCE_ID_RE.finditer(r_str):
                cid = (
                    m.group(1)
                    or (f"追证{m.group(2)}" if m.group(2) else "")
                    or (f"V{m.group(3)}" if m.group(3) else "")
                )
                if cid:
                    matched_ids.append(cid)
            if matched_ids:
                for cid in matched_ids:
                    if cid in valid_ids:
                        if cid not in verified_ids:
                            verified_ids.append(cid)
                        if cid in ex_rights_ids and cid not in ex_rights_hits:
                            ex_rights_hits.append(cid)
                    else:
                        if cid not in unverified_refs:
                            unverified_refs.append(cid)
            elif r_str.startswith(("http://", "https://")):
                if r_str in valid_urls:
                    tag = f"URL:{r_str[:36]}"
                    if tag not in verified_ids:
                        verified_ids.append(tag)
                elif r_str[:60] not in unverified_refs:
                    unverified_refs.append(r_str[:60])
            else:
                r_low = r_str.lower()
                matched_title = len(r_low) >= 6 and any(r_low in t or t in r_low for t in norm_titles)
                if matched_title:
                    tag = f"标题:{r_str[:24]}"
                    if tag not in verified_ids:
                        verified_ids.append(tag)
                else:
                    flag = f"无编号文本:{r_str[:32]}"
                    if flag not in unverified_refs:
                        unverified_refs.append(flag)

    return {
        "verified_ids": verified_ids,
        "unverified_refs": unverified_refs,
        "ex_rights_hits": ex_rights_hits,
    }


def verify_claims_against_dossier(
    packet: dict[str, Any],
    r1_web_items: list[dict[str, str]] | None,
    bull_data: dict[str, Any],
    bear_data: dict[str, Any],
    followup_web_items: list[dict[str, str]] | None = None,
) -> dict[str, Any]:
    """Deterministically verify Bull & Bear cited evidence IDs against the lossless dossier in <1ms."""
    valid_ids: set[str] = set()
    ex_rights_ids: set[str] = set()
    valid_urls: set[str] = set()
    valid_titles: list[str] = []

    for ev in packet.get("evidence_items") or []:
        eid = str(ev.get("id") or "").strip()
        if eid:
            valid_ids.add(eid)
            if "除权前未复权价" in str(ev.get("text") or ""):
                ex_rights_ids.add(eid)

    for idx, w in enumerate(r1_web_items or [], start=1):
        valid_ids.add(f"G{idx}")
        valid_ids.add(f"WEB{idx}")
        u = str(w.get("url") or "").strip()
        if u:
            valid_urls.add(u)
        t = str(w.get("title") or "").strip()
        if t:
            valid_titles.append(t)

    for idx, fw in enumerate(followup_web_items or [], start=1):
        valid_ids.add(f"追证{idx}")
        u = str(fw.get("url") or "").strip()
        if u:
            valid_urls.add(u)
        t = str(fw.get("title") or "").strip()
        if t:
            valid_titles.append(t)

    for s in (bull_data.get("web_sources") or []) + (bear_data.get("web_sources") or []):
        u = str((s or {}).get("url") or "").strip()
        if u:
            valid_urls.add(u)
        t = str((s or {}).get("title") or "").strip()
        if t:
            valid_titles.append(t)

    bull_pts = bull_data.get("points") or bull_data.get("rebuttals") or []
    bear_pts = bear_data.get("points") or bear_data.get("rebuttals") or []

    bull_audit = _audit_side_points(bull_pts, valid_ids, ex_rights_ids, valid_urls, valid_titles=valid_titles)
    bear_audit = _audit_side_points(bear_pts, valid_ids, ex_rights_ids, valid_urls, valid_titles=valid_titles)

    lines = [
        "【Python 环境层确定性证据对账单（仅核验编号/URL真实存在，原编号内的具体数值与因果仍须核对卷宗原文）】",
        f"- 多方已命中真实卷宗编号 ({len(bull_audit['verified_ids'])})：{', '.join(bull_audit['verified_ids']) or '无标准编号引用'}"
        + (
            f"；⚠️ 查无此编号/无编号自由引用：{', '.join(bull_audit['unverified_refs'])}（须严审降权或剔除！）"
            if bull_audit["unverified_refs"]
            else "（无伪造编号）"
        ),
        f"- 空方已命中真实卷宗编号 ({len(bear_audit['verified_ids'])})：{', '.join(bear_audit['verified_ids']) or '无标准编号引用'}"
        + (
            f"；⚠️ 查无此编号/无编号自由引用：{', '.join(bear_audit['unverified_refs'])}（须严审降权或剔除！）"
            if bear_audit["unverified_refs"]
            else "（无伪造编号）"
        ),
    ]
    ex_hits = sorted(set(bull_audit["ex_rights_hits"] + bear_audit["ex_rights_hits"]))
    if ex_hits:
        lines.append(f"- ⚠️ 除权口径警示：双方引用了含[除权前未复权价]的条目 ({', '.join(ex_hits)})，核验空间时严禁使用除权前原价！")

    return {
        "bull_verified_ids": bull_audit["verified_ids"],
        "bull_unverified_refs": bull_audit["unverified_refs"],
        "bear_verified_ids": bear_audit["verified_ids"],
        "bear_unverified_refs": bear_audit["unverified_refs"],
        "ex_rights_cited_ids": ex_hits,
        "prompt_block": "\n".join(lines),
    }


def enforce_verdict_guardrails(
    verdict: dict[str, Any],
    packet: dict[str, Any],
    time_ctx: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Post-generation deterministic verifier ensuring price/range/enum invariants on final Judge verdict."""
    out = dict(verdict or {})
    notes: list[str] = []

    # 1. Rating & Direction canonicalization
    rating = str(out.get("lights_rating") or "").strip()
    if rating not in VALID_LIGHTS_RATINGS:
        out["lights_rating"] = "震荡磨人"
        notes.append(f"非标评级 `{rating}` 已归一为 `震荡磨人`")

    direction = str(out.get("expected_direction") or "").strip().upper()
    if direction not in VALID_DIRECTIONS:
        r_now = out["lights_rating"]
        out["expected_direction"] = "UP" if "肉" in r_now or "吃" in r_now and "关灯" not in r_now else ("DOWN" if "关灯" in r_now else "SIDEWAYS")
        notes.append(f"非标方向 `{direction}` 已按评级对齐为 `{out['expected_direction']}`")
    else:
        out["expected_direction"] = direction

    # 2. Confidence 0..100 clamp
    conf = _to_float(out.get("confidence"))
    if conf is not None:
        out["confidence"] = max(0, min(100, int(round(conf))))

    # 3. Expected range ordering (low <= high) + A-share physical exchange price-limit clamping
    price_limits = compute_ashare_price_limits(packet, time_ctx=time_ctx)
    lim_min_pct = _to_float((price_limits or {}).get("horizon_min_pct"))
    lim_max_pct = _to_float((price_limits or {}).get("horizon_max_pct"))
    lim_min_px = _to_float((price_limits or {}).get("horizon_min_price"))
    lim_max_px = _to_float((price_limits or {}).get("horizon_max_price"))
    board_lbl = str((price_limits or {}).get("board_label") or "A股涨跌停")

    low_pct = _to_float(out.get("expected_low_pct"))
    high_pct = _to_float(out.get("expected_high_pct"))
    if low_pct is not None and high_pct is not None:
        if low_pct > high_pct:
            low_pct, high_pct = high_pct, low_pct
            notes.append("预期区间上下沿倒挂已自动修正")
        if lim_min_pct is not None and low_pct < lim_min_pct:
            notes.append(f"预期下沿 {low_pct:+.2f}% 超出{board_lbl}物理跌停极值，已收敛至 {lim_min_pct:+.2f}%")
            low_pct = lim_min_pct
        if lim_max_pct is not None and high_pct > lim_max_pct:
            notes.append(f"预期上沿 {high_pct:+.2f}% 超出{board_lbl}物理涨停极值，已收敛至 {lim_max_pct:+.2f}%")
            high_pct = lim_max_pct
        if low_pct > high_pct:
            low_pct, high_pct = min(low_pct, high_pct), max(low_pct, high_pct)
        out["expected_low_pct"], out["expected_high_pct"] = round(low_pct, 2), round(high_pct, 2)

    # 4. Support <= Resistance & physical exchange limit ceiling/floor sanity
    sup = _to_float(out.get("support_price"))
    res = _to_float(out.get("resistance_price"))
    if sup is not None and res is not None and sup > 0 and res > 0:
        if sup > res:
            sup, res = res, sup
            notes.append("支撑位高于压力位已自动交换修正")
        if lim_min_px is not None and sup < lim_min_px:
            notes.append(f"支撑位 ¥{sup:.2f} 低于{board_lbl}物理跌停价，已收敛至 ¥{lim_min_px:.2f}")
            sup = lim_min_px
        if lim_max_px is not None and res > lim_max_px:
            notes.append(f"压力位 ¥{res:.2f} 高于{board_lbl}物理涨停价，已收敛至 ¥{lim_max_px:.2f}")
            res = lim_max_px
        if sup > res:
            sup, res = min(sup, res), max(sup, res)
        out["support_price"] = round(sup, 2)
        out["resistance_price"] = round(res, 2)

    if notes:
        out["env_guardrail_notes"] = notes
    return out


# ==============================================================================
# StressTest-Bayesian-V3 Deterministic Verifiers (<1ms Pure Python 3.12 Stdlib)
# ==============================================================================


def compute_bayesian_base_rate(
    packet: dict[str, Any],
    time_ctx: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Compute drift-free, volatility-adapted Outside-View symmetric empirical base-rate priors for remaining trading days.

    Eliminates non-predictive trailing 1-year mean drift noise (corr ≈ -0.01 out-of-sample) while preserving empirical
    A-share fat tails, recent volatility regime adaptation, and compact quantile sketches for post-S3 matched-boundary closure.
    """
    vol_cal = compute_volatility_calibration(packet, time_ctx=time_ctx)
    rem_days = max(1, min(5, int(vol_cal["remaining_trading_days"] or 5)))
    scaled_atr = float(vol_cal["scaled_atr_pct"] or round(2.2 * math.sqrt(float(rem_days)), 2))
    min_floor = 0.55 if rem_days == 1 else (0.80 if rem_days <= 2 else 1.00)
    theta_pct = round(max(min_floor, 0.35 * scaled_atr), 2)

    ws = packet.get("weekly_structure") or packet.get("weekly_stats") or {}
    pre_map = ws.get("bayesian_priors") if isinstance(ws.get("bayesian_priors"), dict) else {}
    hit = pre_map.get(str(rem_days)) or pre_map.get(rem_days)

    abs_quantiles: list[float] = []
    barrier_rates: dict[str, float] = {}
    vol_scale = 1.0

    if isinstance(hit, dict) and hit.get("sample_count"):
        n = int(hit["sample_count"])
        theta_pct = float(hit.get("threshold_pct") or theta_pct)
        p_bull = float(hit["prior_bull_pct"])
        p_base = float(hit["prior_base_pct"])
        p_bear = float(hit["prior_bear_pct"])
        cond_bull_avg = float(hit.get("cond_bull_avg_pct") or round(theta_pct * 1.5, 2))
        cond_base_avg = 0.0
        cond_bear_avg = float(hit.get("cond_bear_avg_pct") or round(-cond_bull_avg, 2))
        raw_win_rate = float(
            hit.get("raw_hist_win_rate_pct")
            if hit.get("raw_hist_win_rate_pct") is not None
            else (hit.get("win_rate_pct") or 50.0)
        )
        p10 = float(hit.get("p10_pct") if hit.get("p10_pct") is not None else round(-scaled_atr * 1.15, 2))
        p50 = 0.0
        p90 = float(hit.get("p90_pct") if hit.get("p90_pct") is not None else round(scaled_atr * 1.15, 2))
        vol_scale = float(hit.get("vol_scale") or 1.0)
        if isinstance(hit.get("abs_quantiles"), list):
            abs_quantiles = [float(x) for x in hit["abs_quantiles"] if x is not None]
        if isinstance(hit.get("barrier_exceed_pct"), dict):
            barrier_rates = {str(k): float(v) for k, v in hit["barrier_exceed_pct"].items() if v is not None}
        source_mode = f"去趋势自适应镜像{rem_days}日经验分布(N={n})"
    else:
        raw_win_rate = float(_to_float(ws.get("week_win_rate_pct")) or 50.0)
        raw_p10 = vol_cal.get("scaled_p10_pct")
        raw_p90 = vol_cal.get("scaled_p90_pct")
        if raw_p10 is not None and raw_p90 is not None:
            sym_tail = round(max(theta_pct + 0.8, 0.5 * (abs(float(raw_p10)) + abs(float(raw_p90)))), 2)
        else:
            sym_tail = round(max(theta_pct + 0.8, scaled_atr * 1.15), 2)
        p10 = round(-sym_tail, 2)
        p50 = 0.0
        p90 = round(sym_tail, 2)
        p_bull = 33.3
        p_bear = 33.3
        p_base = 33.4
        n = int(_to_float(ws.get("sample_weeks")) or 52)
        cond_bull_avg = round((2.0 * theta_pct + sym_tail) / 3.0, 2)
        cond_base_avg = 0.0
        cond_bear_avg = round(-cond_bull_avg, 2)
        source_mode = f"对称波动率折算先验(N={n}周)"

    ruler_line = ""
    if barrier_rates:
        ruler_seg = " ｜ ".join(f"距现价 ±{k}% 单侧越界率 {v:.1f}%" for k, v in barrier_rates.items())
        ruler_line = f"- 单侧距离越界经验标尺（设定非对称支撑/压力参考）：{ruler_seg}\n"

    prompt_block = (
        f"【Python 零Token贝叶斯外部视角基准率锚（Outside-View Symmetric Prior · {source_mode}）】\n"
        f"- 对称三分位波动分界：±{theta_pct:.2f}%（基于中位数去趋势与近期波动率校准系数 {vol_scale:.2f}x，已剔除过去一年无预测力的涨跌趋势漂移）\n"
        f"- 无方向中性起点先验：上行突破(>+{theta_pct:.2f}%) = {p_bull:.1f}% [尾部经验均幅 {cond_bull_avg:+.2f}%] ｜ "
        f"基准震荡([-{theta_pct:.2f}%, +{theta_pct:.2f}%]) = {p_base:.1f}% ｜ "
        f"下行破位(<-{theta_pct:.2f}%) = {p_bear:.1f}% [尾部经验均幅 {cond_bear_avg:+.2f}%]\n"
        f"{ruler_line}"
        f"- 对称厚尾外沿参考：[P10 {p10:+.2f}% / 中位 0.00% / P90 {p90:+.2f}%]（历史原始胜率 {raw_win_rate:.1f}% 仅供背景参考，不计入方向先验）\n"
        f"- 贝叶斯更新纪律：中心对称起点恒为无方向偏见的 33.3% / 33.4% / 33.3%（若你选定的支撑/压力距现价不对称，离现价更近的一侧天然更容易被随机波动触及，请对照越界标尺校准）；"
        f"相对中性基准的每一点方向性概率倾斜，都必须由通过 Step 2 极限压测的硬核增量证据或反方向未定价暗礁换取，无增量硬证据则保持中性对称！"
    )
    out_prior: dict[str, Any] = {
        "source_mode": source_mode,
        "sample_count": n,
        "horizon_days": rem_days,
        "vol_scale": vol_scale,
        "scaled_atr_pct": scaled_atr,
        "threshold_pct": theta_pct,
        "prior_bull_pct": p_bull,
        "prior_base_pct": p_base,
        "prior_bear_pct": p_bear,
        "cond_bull_avg_pct": cond_bull_avg,
        "cond_base_avg_pct": cond_base_avg,
        "cond_bear_avg_pct": cond_bear_avg,
        "win_rate_pct": 50.0,
        "raw_hist_win_rate_pct": raw_win_rate,
        "p10_pct": p10,
        "p50_pct": p50,
        "p90_pct": p90,
        "historical_ev_pct": 0.0,
        "prompt_block": prompt_block,
    }
    if abs_quantiles:
        out_prior["abs_quantiles"] = abs_quantiles
    if barrier_rates:
        out_prior["barrier_exceed_pct"] = barrier_rates
    return out_prior


def audit_stage_citations(
    refs_groups: list[list[Any]],
    packet: dict[str, Any],
    r1_web_items: list[dict[str, str]] | None = None,
    v_web_items: list[dict[str, str]] | None = None,
) -> dict[str, Any]:
    """<1ms deterministic citation & ex-rights auditor for Step 1 Pillars and Step 2 Stress-Test findings."""
    valid_ids: set[str] = set()
    ex_rights_ids: set[str] = set()
    valid_urls: set[str] = set()

    for ev in packet.get("evidence_items") or []:
        eid = str(ev.get("id") or "").strip()
        if eid:
            valid_ids.add(eid)
            if "除权前未复权价" in str(ev.get("text") or ""):
                ex_rights_ids.add(eid)

    for idx, w in enumerate(r1_web_items or [], start=1):
        valid_ids.add(f"G{idx}")
        valid_ids.add(f"WEB{idx}")
        if w.get("url"):
            valid_urls.add(str(w["url"]).strip())

    for idx, vw in enumerate(v_web_items or [], start=1):
        valid_ids.add(f"V{idx}")
        valid_ids.add(f"压测新证{idx}")
        if vw.get("url"):
            valid_urls.add(str(vw["url"]).strip())

    verified: list[str] = []
    unverified: list[str] = []
    ex_hits: list[str] = []

    for refs in refs_groups or []:
        for raw_ref in refs or []:
            r_str = str(raw_ref or "").strip()
            if not r_str:
                continue
            matched: list[str] = []
            for m in _EVIDENCE_ID_RE.finditer(r_str):
                cid = (
                    m.group(1)
                    or (f"追证{m.group(2)}" if m.group(2) else "")
                    or (f"V{m.group(3)}" if m.group(3) else "")
                )
                if cid:
                    matched.append(cid)
            if matched:
                for cid in matched:
                    if cid in valid_ids:
                        if cid not in verified:
                            verified.append(cid)
                        if cid in ex_rights_ids and cid not in ex_hits:
                            ex_hits.append(cid)
                    elif cid not in unverified:
                        unverified.append(cid)
            elif r_str.startswith(("http://", "https://")):
                if r_str in valid_urls:
                    tag = f"URL:{r_str[:36]}"
                    if tag not in verified:
                        verified.append(tag)
                elif r_str[:60] not in unverified:
                    unverified.append(r_str[:60])
            else:
                flag = f"无编号:{r_str[:28]}"
                if flag not in unverified:
                    unverified.append(flag)

    return {
        "verified_ids": verified,
        "unverified_refs": unverified,
        "ex_rights_hits": ex_hits,
    }


def normalize_pillar_weights(pillars: list[dict[str, Any]]) -> list[int]:
    """Normalize pillar weights in-place to clean integer percentages summing to 100.

    Handles both 0..100 integer weights (e.g. [35, 25, 20, 20]) and 0..1 fractional weights
    (e.g. [0.35, 0.25, 0.20, 0.20]) without collapsing fractional inputs to equal weights.
    """
    valid_dicts = [p for p in (pillars or []) if isinstance(p, dict)]
    n = len(valid_dicts)
    if n == 0:
        return []

    raw_vals: list[float] = []
    for p in valid_dicts:
        v = _to_float(p.get("weight"))
        raw_vals.append(float(v) if (v is not None and v > 0) else 0.0)

    pos_vals = [v for v in raw_vals if v > 0]
    if not pos_vals:
        raw_vals = [100.0 / n] * n
    else:
        pos_sum = sum(pos_vals)
        is_fractional = pos_sum <= 1.5 and all(v <= 1.0 for v in pos_vals)
        scale = 100.0 if is_fractional else 1.0
        fallback = (pos_sum * scale) / len(pos_vals)
        raw_vals = [(v * scale if v > 0 else fallback) for v in raw_vals]

    total_raw = sum(raw_vals)
    if total_raw <= 0:
        scaled = [100.0 / n] * n
    else:
        scaled = [(v / total_raw) * 100.0 for v in raw_vals]

    ints = [max(1, int(round(x))) for x in scaled]
    diff = 100 - sum(ints)
    if diff != 0:
        order = sorted(range(n), key=lambda i: scaled[i], reverse=(diff > 0))
        idx_ptr = 0
        while diff != 0 and idx_ptr < n * 4:
            target_i = order[idx_ptr % n]
            if diff > 0:
                ints[target_i] += 1
                diff -= 1
            elif ints[target_i] > 1:
                ints[target_i] -= 1
                diff += 1
            idx_ptr += 1

    for p, w_int in zip(valid_dicts, ints):
        p["weight"] = w_int
    return ints


def compute_pillar_stress_survival(
    pillars: list[dict[str, Any]],
    audits: list[dict[str, Any]],
    primary_direction: str = "SIDEWAYS",
) -> dict[str, Any]:
    """<1ms deterministic computation of weighted causal pillar survival under Step 2 Stress Test."""
    audit_by_id: dict[str, dict[str, Any]] = {}
    for a in audits or []:
        if isinstance(a, dict) and a.get("pillar_id"):
            audit_by_id[str(a["pillar_id"]).strip().upper()] = a

    norm_weights = normalize_pillar_weights(pillars)
    weight_iter = iter(norm_weights)

    status_mult = {"SURVIVED": 1.0, "WEAKENED": 0.5, "FALSIFIED": 0.0}
    stamp_map = {
        "SURVIVED": "✓ 压测通过",
        "WEAKENED": "⚠ 承压预警",
        "FALSIFIED": "✗ 压测未过",
    }
    total_w = 0.0
    survived_w = 0.0
    counts = {"SURVIVED": 0, "WEAKENED": 0, "FALSIFIED": 0}
    merged_rows: list[dict[str, Any]] = []

    for idx, p in enumerate(pillars or [], start=1):
        if not isinstance(p, dict):
            continue
        pid = str(p.get("id") or f"P{idx}").strip().upper()
        w = float(next(weight_iter, 25))
        a = audit_by_id.get(pid) or (audits[idx - 1] if idx - 1 < len(audits or []) else {})
        st = str((a or {}).get("verdict") or "WEAKENED").strip().upper()
        if st not in status_mult:
            st = "WEAKENED"
        counts[st] += 1
        total_w += w
        survived_w += w * status_mult[st]
        merged_rows.append(
            {
                "pillar_id": pid,
                "title": str(p.get("title") or ""),
                "weight": round(w, 1),
                "verdict": st,
                "stamp": stamp_map[st],
                "survival_factor": status_mult[st],
            }
        )

    p_dir = str(primary_direction or "SIDEWAYS").strip().upper()
    dir_noun = "看多进攻主线" if p_dir in {"UP", "BULLISH"} else ("看空防守主线" if p_dir in {"DOWN", "BEARISH"} else "区间制衡主线")
    survival_pct = round((survived_w / total_w) * 100.0, 1) if total_w > 0 else 50.0
    if survival_pct >= 72.0:
        human_note = f"{dir_noun}高达 {survival_pct}% 权重通过极限压测，核心论据扎实，在终裁定价中占主导权重"
    elif survival_pct >= 45.0:
        human_note = f"{dir_noun}加权存活率 {survival_pct}%（主体尚存但局部承压），多空存在真实拉锯，须严守盘口触发信号"
    else:
        human_note = f"{dir_noun}在极限压测中大幅折损（存活率仅 {survival_pct}%），原前提脆弱，终裁须果断纠偏或回归统计基准率"

    return {
        "weighted_survival_pct": survival_pct,
        "counts": counts,
        "pillar_breakdown": merged_rows,
        "human_interpretation": human_note,
        "prompt_summary": (
            f"【Python 环境层支柱压测存活率核算】加权存活率 = {survival_pct}% "
            f"（✓压测通过 {counts['SURVIVED']} 项 / ⚠承压预警 {counts['WEAKENED']} 项 / ✗压测未过 {counts['FALSIFIED']} 项）"
            f" -> {human_note}"
        ),
    }


def _piecewise_branch_pos_neg_moments(regime: str, lo: float, hi: float) -> tuple[float, float, float]:
    """Compute `(centroid_pct, expected_positive_pct, expected_negative_pct)` for a single MECE regime branch.

    - `BULL_BREAKOUT` `[b_up, bull_high]`: triangular density peaking at inner boundary `lo = b_up` (`centroid = (2*lo + hi)/3`);
    - `BEAR_BREAKDOWN` `[bear_low, b_down]`: triangular density peaking at inner boundary `hi = b_down` (`centroid = (lo + 2*hi)/3`);
    - `BASE_REGIME` `[b_down, b_up]`: when `lo < 0 < hi`, mode-at-zero `Triangular(lo, 0, hi)` (`E[X^+] = hi^2/(3*(hi-lo))`,
      `E[X^-] = lo^2/(3*(hi-lo))`, `centroid = (lo + hi)/3`), eliminating both `+c` half-corridor Omega compression AND
      the uniform geometric-midpoint drift illusion when spot sits close to support or resistance.
    """
    if lo > hi:
        lo, hi = hi, lo
    span = hi - lo
    if span <= 1e-6:
        val = 0.5 * (lo + hi)
        return round(val, 2), max(0.0, val), abs(min(0.0, val))

    if regime == "BULL_BREAKOUT":
        if lo >= 0.0:
            mu = (2.0 * lo + hi) / 3.0
            return round(mu, 2), mu, 0.0
        if hi <= 0.0:
            mu = (2.0 * lo + hi) / 3.0
            return round(mu, 2), 0.0, abs(mu)
        pos = (hi ** 3) / (3.0 * (span ** 2))
        mu = (2.0 * lo + hi) / 3.0
        neg = max(0.0, pos - mu)
        return round(mu, 2), pos, neg

    if regime == "BEAR_BREAKDOWN":
        if hi <= 0.0:
            mu = (lo + 2.0 * hi) / 3.0
            return round(mu, 2), 0.0, abs(mu)
        if lo >= 0.0:
            mu = (lo + 2.0 * hi) / 3.0
            return round(mu, 2), mu, 0.0
        neg = (abs(lo) ** 3) / (3.0 * (span ** 2))
        mu = (lo + 2.0 * hi) / 3.0
        pos = max(0.0, mu + neg)
        return round(mu, 2), pos, neg

    # BASE_REGIME
    if lo < 0.0 < hi:
        pos = (hi ** 2) / (3.0 * span)
        neg = (lo ** 2) / (3.0 * span)
        mu = pos - neg  # Exact identity: (hi + lo) / 3.0
        return round(mu, 2), pos, neg
    mu = 0.5 * (lo + hi)
    return round(mu, 2), max(0.0, mu), abs(min(0.0, mu))


def compute_bayesian_payoff_ledger(
    scenarios: list[dict[str, Any]],
    bayesian_prior: dict[str, Any],
    last_price: float | None,
    *,
    support_price: float | None = None,
    resistance_price: float | None = None,
    is_tier2_model: bool = False,
    price_limits: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """<1ms deterministic probability simplex normalizer, matched-boundary prior alignment, Tier-2 Empirical Bayes
    shrinkage, P10/P90 tail floor + board-aware physical A-share price-limit clamping, and piecewise-triangular
    Omega Ratio (`E[R^+] / E[R^-]`) & `E[R]` calculator.
    """
    from src.data.indicators import evaluate_symmetric_corridor_prior_from_abs

    canonical_order = ["BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN"]
    fallback_prior_map = {
        "BULL_BREAKOUT": float(bayesian_prior.get("prior_bull_pct") if bayesian_prior.get("prior_bull_pct") is not None else 33.3),
        "BASE_REGIME": float(bayesian_prior.get("prior_base_pct") if bayesian_prior.get("prior_base_pct") is not None else 33.4),
        "BEAR_BREAKDOWN": float(bayesian_prior.get("prior_bear_pct") if bayesian_prior.get("prior_bear_pct") is not None else 33.3),
    }
    by_key: dict[str, dict[str, Any]] = {}
    for s in scenarios or []:
        if not isinstance(s, dict):
            continue
        k = str(s.get("regime") or "").strip().upper()
        by_key[k] = dict(s)

    cleaned: list[dict[str, Any]] = []
    raw_prob_sum = 0.0
    scaled_atr = float(bayesian_prior.get("scaled_atr_pct") or 4.0)
    daily_lim_pct = float((price_limits or {}).get("daily_limit_pct") or 10.0)
    board_scale = max(0.5, daily_lim_pct / 10.0)
    max_abs_clamp = max(round(9.5 * board_scale, 2), round(2.85 * scaled_atr, 2))
    lim_min_pct = _to_float((price_limits or {}).get("horizon_min_pct"))
    lim_max_pct = _to_float((price_limits or {}).get("horizon_max_pct"))
    lim_min_px = _to_float((price_limits or {}).get("horizon_min_price"))
    lim_max_px = _to_float((price_limits or {}).get("horizon_max_price"))

    for idx, k in enumerate(canonical_order):
        item = by_key.get(k)
        if not item and idx < len(scenarios or []) and isinstance(scenarios[idx], dict):
            item = dict(scenarios[idx])
            item["regime"] = k
        if not item:
            def_lo, def_hi = (1.5, 4.5) if k == "BULL_BREAKOUT" else ((-1.5, 1.5) if k == "BASE_REGIME" else (-4.5, -1.5))
            item = {"regime": k, "probability_pct": fallback_prior_map[k], "low_pct": def_lo, "high_pct": def_hi}
        p = max(1.0, float(_to_float(item.get("probability_pct")) or fallback_prior_map[k]))
        lo = float(_to_float(item.get("low_pct")) or 0.0)
        hi = float(_to_float(item.get("high_pct")) or 0.0)
        if lo > hi:
            lo, hi = hi, lo
        if is_tier2_model:
            lo = max(-max_abs_clamp, min(max_abs_clamp, lo))
            hi = max(-max_abs_clamp, min(max_abs_clamp, hi))
        if lim_min_pct is not None:
            lo = max(lim_min_pct, lo)
            hi = max(lim_min_pct, hi)
        if lim_max_pct is not None:
            lo = min(lim_max_pct, lo)
            hi = min(lim_max_pct, hi)
        item["probability_pct"] = p
        item["low_pct"] = round(lo, 2)
        item["high_pct"] = round(hi, 2)
        raw_prob_sum += p
        cleaned.append(item)

    bull_it, base_it, bear_it = cleaned[0], cleaned[1], cleaned[2]
    lp = _to_float(last_price)
    sp = _to_float(support_price)
    rp = _to_float(resistance_price)
    if sp is not None and lim_min_px is not None:
        sp = max(lim_min_px, sp)
    if rp is not None and lim_max_px is not None:
        rp = min(lim_max_px, rp)
    has_valid_sr = lp is not None and lp > 0 and sp is not None and rp is not None and 0 < sp < lp < rp

    if has_valid_sr:
        b_down = round(((float(sp) - float(lp)) / float(lp)) * 100.0, 2)
        b_up = round(((float(rp) - float(lp)) / float(lp)) * 100.0, 2)
    else:
        b_down = round((bear_it["high_pct"] + base_it["low_pct"]) / 2.0, 2)
        b_up = round((base_it["high_pct"] + bull_it["low_pct"]) / 2.0, 2)
        if b_down >= b_up:
            b_down = round(min(base_it["low_pct"], -0.8), 2)
            b_up = round(max(base_it["high_pct"], 0.8), 2)

    if lim_min_pct is not None:
        b_down = max(lim_min_pct, b_down)
    if lim_max_pct is not None:
        b_up = min(lim_max_pct, b_up)
    if b_down > b_up:
        b_down = b_up

    # Align prior probabilities to the EXACT `[b_down, b_up]` corridor when quantile sketch is available
    prior_map = dict(fallback_prior_map)
    abs_grid = bayesian_prior.get("abs_quantiles")
    if isinstance(abs_grid, list) and len(abs_grid) >= 11:
        clean_grid = [float(x) for x in abs_grid if x is not None]
        if clean_grid:
            mb_bull, _, mb_bear = evaluate_symmetric_corridor_prior_from_abs(clean_grid, b_down, b_up)
            m_bull_pct = round(mb_bull * 100.0, 1)
            m_bear_pct = round(mb_bear * 100.0, 1)
            m_base_pct = round(max(1.0, 100.0 - m_bull_pct - m_bear_pct), 1)
            prior_map = {
                "BULL_BREAKOUT": m_bull_pct,
                "BASE_REGIME": m_base_pct,
                "BEAR_BREAKDOWN": m_bear_pct,
            }

    for item in cleaned:
        item["llm_raw_prob_pct"] = (
            round((item["probability_pct"] / raw_prob_sum) * 100.0, 1)
            if raw_prob_sum > 0
            else prior_map[item["regime"]]
        )
        if is_tier2_model:
            item["probability_pct"] = round(0.80 * item["llm_raw_prob_pct"] + 0.20 * prior_map[item["regime"]], 1)
        else:
            item["probability_pct"] = item["llm_raw_prob_pct"]

    diff = round(100.0 - sum(x["probability_pct"] for x in cleaned), 1)
    if cleaned and abs(diff) > 0:
        top_item = max(cleaned, key=lambda x: x["probability_pct"])
        top_item["probability_pct"] = round(top_item["probability_pct"] + diff, 1)

    # Safeguard #4: Apply symmetric empirical P10 / P90 tail floors FIRST, then enforce exchange physical price limits LAST!
    prior_p10 = _to_float(bayesian_prior.get("p10_pct"))
    prior_p90 = _to_float(bayesian_prior.get("p90_pct"))

    bear_low = round(min(bear_it["low_pct"], b_down - 0.6), 2)
    if prior_p10 is not None:
        eff_p10 = max(-max_abs_clamp, float(prior_p10)) if is_tier2_model else float(prior_p10)
        bear_low = round(min(bear_low, eff_p10), 2)
    if lim_min_pct is not None:
        bear_low = max(lim_min_pct, bear_low)
    if bear_low > b_down:
        bear_low = b_down

    bull_high = round(max(bull_it["high_pct"], b_up + 0.6), 2)
    if prior_p90 is not None:
        eff_p90 = min(max_abs_clamp, float(prior_p90)) if is_tier2_model else float(prior_p90)
        bull_high = round(max(bull_high, eff_p90), 2)
    if lim_max_pct is not None:
        bull_high = min(lim_max_pct, bull_high)
    if bull_high < b_up:
        bull_high = b_up

    bear_it["low_pct"] = bear_low
    bear_it["high_pct"] = b_down
    base_it["low_pct"] = b_down
    base_it["high_pct"] = b_up
    bull_it["low_pct"] = b_up
    bull_it["high_pct"] = bull_high

    e_pos_total = 0.0
    e_neg_total = 0.0
    for item in cleaned:
        lo, hi = item["low_pct"], item["high_pct"]
        mu_i, pos_i, neg_i = _piecewise_branch_pos_neg_moments(item["regime"], lo, hi)
        item["mid_pct"] = mu_i
        item["prior_pct"] = prior_map[item["regime"]]
        item["prior_delta_pct"] = round(item["probability_pct"] - prior_map[item["regime"]], 1)
        w = item["probability_pct"] / 100.0
        e_pos_total += w * pos_i
        e_neg_total += w * neg_i
        if lp and lp > 0:
            p_lo = (
                round(float(sp), 2)
                if (has_valid_sr and item["regime"] == "BASE_REGIME")
                else (round(float(rp), 2) if (has_valid_sr and item["regime"] == "BULL_BREAKOUT") else round(lp * (1.0 + lo / 100.0), 2))
            )
            p_hi = (
                round(float(rp), 2)
                if (has_valid_sr and item["regime"] == "BASE_REGIME")
                else (round(float(sp), 2) if (has_valid_sr and item["regime"] == "BEAR_BREAKDOWN") else round(lp * (1.0 + hi / 100.0), 2))
            )
            if lim_min_px is not None:
                p_lo = max(lim_min_px, p_lo)
                p_hi = max(lim_min_px, p_hi)
            if lim_max_px is not None:
                p_lo = min(lim_max_px, p_lo)
                p_hi = min(lim_max_px, p_hi)
            item["price_band"] = [round(p_lo, 2), round(p_hi, 2)]

    er = round(e_pos_total - e_neg_total, 2)
    w_up = round(e_pos_total, 2)
    w_dn = round(e_neg_total, 2)
    payoff_ratio = round(e_pos_total / max(0.08, e_neg_total), 2)

    if er >= 1.20:
        er_human = f"三态概率加权期望收益 {er:+.2f}%，整体数学期望显著为正，多头胜率赔率占优"
    elif er >= 0.30:
        er_human = f"三态概率加权期望收益 {er:+.2f}%，呈温和正期望，适合依托下沿支撑低吸而不宜追高"
    elif er > -0.35:
        er_human = f"三态概率加权期望收益 {er:+.2f}%（接近零和博弈），多空力量大体平衡，以区间磨盘为主"
    elif er > -1.20:
        er_human = f"三态概率加权期望收益 {er:+.2f}%，数学期望偏负，短线冲高宜控仓防守"
    else:
        er_human = f"三态概率加权期望收益 {er:+.2f}%，下行风险敞口明显压制上行收益，防守避险优先"

    if payoff_ratio >= 1.65:
        asym_human = f"赔率比 {payoff_ratio:.2f}x · 正向期望显著大于负向回撤敞口，盈亏性价比优异"
    elif payoff_ratio >= 1.18:
        asym_human = f"赔率比 {payoff_ratio:.2f}x · 上行空间略占优，但尚需盘口放量信号确认方可加码"
    elif payoff_ratio >= 0.85:
        asym_human = f"赔率比 {payoff_ratio:.2f}x · 上下空间基本对等，追涨性价比一般，重在卡位买点"
    else:
        asym_human = f"赔率比 {payoff_ratio:.2f}x · 负向回撤敞口大于上方赚头（赔率倒挂），严控仓位防回撤"

    bull_d = bull_it["prior_delta_pct"]
    bear_d = bear_it["prior_delta_pct"]
    bayes_human = (
        f"对比同边界去趋势经验基准率（上行 {prior_map['BULL_BREAKOUT']:.0f}% / 基准 {prior_map['BASE_REGIME']:.0f}% / 下行 {prior_map['BEAR_BREAKDOWN']:.0f}%），"
        f"终裁将上行概率调整 {bull_d:+.1f}%、下行概率调整 {bear_d:+.1f}%"
        + ("（已启用 TIER-02 贝叶斯方差收敛保护）" if is_tier2_model else "")
    )

    return {
        "scenarios": cleaned,
        "boundary_down_pct": b_down,
        "boundary_up_pct": b_up,
        "expected_return_pct": er,
        "weighted_upside_pct": w_up,
        "weighted_downside_pct": w_dn,
        "payoff_asymmetry_ratio": payoff_ratio,
        "matched_prior_pct": prior_map,
        "tier2_shrinkage_applied": is_tier2_model,
        "human_interpretations": {
            "er": er_human,
            "asymmetry": asym_human,
            "bayesian": bayes_human,
        },
    }


def reconcile_verdict_with_payoff(
    verdict: dict[str, Any],
    payoff: dict[str, Any],
    last_price: float | None,
    scaled_atr_pct: float = 3.5,
) -> dict[str, Any]:
    """Align support/resistance, core range, and symmetric 5-tier rating skew with the contiguous MECE 3-Regime Payoff Tree."""
    out = dict(verdict)
    notes = list(out.get("env_guardrail_notes") or [])
    er = float(payoff["expected_return_pct"])
    pr = float(payoff["payoff_asymmetry_ratio"])
    b_dn = float(payoff["boundary_down_pct"])
    b_up = float(payoff["boundary_up_pct"])
    sc_map = {
        str(s.get("regime") or "").upper(): float(s.get("probability_pct") or 0.0)
        for s in (payoff.get("scenarios") or verdict.get("scenarios") or [])
        if isinstance(s, dict)
    }
    p_bull = sc_map.get("BULL_BREAKOUT", 0.0)
    p_bear = sc_map.get("BEAR_BREAKDOWN", 0.0)

    # Probability-weighted E[R] across 3 branches scales sub-linearly with ATR_t; cap at 1.05% so high-ATR stocks
    # do not suffer middle-mode collapse when E[R] and payoff asymmetry clearly tilt bullish or bearish.
    skew_er_thresh = min(1.05, max(0.35, round(0.14 * float(scaled_atr_pct or 3.5), 2)))

    lp = _to_float(last_price)
    if lp and lp > 0:
        b_sup = round(lp * (1.0 + b_dn / 100.0), 2)
        b_res = round(lp * (1.0 + b_up / 100.0), 2)
        cur_sup = _to_float(out.get("support_price"))
        cur_res = _to_float(out.get("resistance_price"))
        if not cur_sup or cur_sup >= lp:
            out["support_price"] = b_sup
        if not cur_res or cur_res <= lp:
            out["resistance_price"] = b_res
    if (verdict.get("scenarios") or out.get("expected_low_pct") is None or out.get("expected_high_pct") is None) and (lp and lp > 0):
        out["expected_low_pct"] = b_dn
        out["expected_high_pct"] = b_up

    rating = out.get("lights_rating")
    if rating == "吃大肉" and (er < 0.80 or pr < 1.35 or p_bull < p_bear):
        out["lights_rating"] = "小吃一口" if (er >= 0.22 and pr >= 1.12 and p_bull >= p_bear) else "震荡磨人"
        notes.append(f"期望收益({er:+.2f}%)/赔率比({pr:.2f}x)不足以支撑`吃大肉`，已审慎校准为`{out['lights_rating']}`")
    elif rating == "小吃一口" and (er < 0.05 or pr < 1.02 or p_bear > p_bull + 6.0):
        out["lights_rating"] = "震荡磨人"
        notes.append(f"数学期望({er:+.2f}%)/赔率比({pr:.2f}x)未形成正期望优势，已从`小吃一口`校准为`震荡磨人`")
    elif rating == "关灯吃面" and (er > -0.80 or pr > 0.74 or p_bear < p_bull):
        out["lights_rating"] = "关灯预警" if (er <= -0.22 and pr <= 0.89 and p_bear >= p_bull) else "震荡磨人"
        notes.append(f"期望收益({er:+.2f}%)/赔率比({pr:.2f}x)未达极端单边看空，已从`关灯吃面`校准为`{out['lights_rating']}`")
    elif rating == "关灯预警" and (er > -0.05 or pr > 0.98 or p_bull > p_bear + 6.0):
        out["lights_rating"] = "震荡磨人"
        notes.append(f"数学期望({er:+.2f}%)/赔率比({pr:.2f}x)未呈负向风险敞口，已从`关灯预警`校准为`震荡磨人`")
    elif rating == "震荡磨人":
        if p_bear > p_bull and (
            (er <= -skew_er_thresh and pr <= 0.72)
            or (er <= -round(skew_er_thresh * 0.80, 2) and pr <= 0.58 and p_bear >= p_bull + 8.0)
        ):
            out["lights_rating"] = "关灯预警"
            out["expected_direction"] = "DOWN"
            notes.append(
                f"三态加权数学期望({er:+.2f}%)显著为负且赔率比({pr:.2f}x)倒挂，左尾回撤风险大于上行弹性，已由`震荡磨人`校准为`关灯预警`"
            )
        elif p_bull > p_bear and (
            (er >= skew_er_thresh and pr >= 1.38)
            or (er >= round(skew_er_thresh * 0.80, 2) and pr >= 1.72 and p_bull >= p_bear + 8.0)
        ):
            out["lights_rating"] = "小吃一口"
            out["expected_direction"] = "UP"
            notes.append(
                f"三态加权数学期望({er:+.2f}%)显著为正且赔率比({pr:.2f}x)右尾占优，已由`震荡磨人`校准为`小吃一口`"
            )

    r_final = out.get("lights_rating")
    if r_final in {"吃大肉", "小吃一口"}:
        out["expected_direction"] = "UP"
    elif r_final in {"关灯吃面", "关灯预警"}:
        out["expected_direction"] = "DOWN"
    elif r_final == "震荡磨人":
        out["expected_direction"] = "SIDEWAYS"

    if notes:
        out["env_guardrail_notes"] = notes
    return out
