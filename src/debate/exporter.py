"""Full-process Markdown exporter for debate predictions and run logs."""

from __future__ import annotations

import re
from typing import Any

from src.llm.pricing import summarize_token_usage_record


def _safe_filename(name: str) -> str:
    cleaned = re.sub(r'[\\/:*?"<>|\r\n]+', "_", (name or "").strip())
    return cleaned.strip("._ ") or "prediction_report"


def _fmt_num(val: Any, suffix: str = "", digits: int = 2, signed: bool = False) -> str:
    if val is None or val == "":
        return "--"
    try:
        num = float(val)
    except (TypeError, ValueError):
        return str(val)
    sign = "+" if signed and num > 0 else ""
    return f"{sign}{num:.{digits}f}{suffix}"


def _esc_cell(text: Any) -> str:
    return ("" if text is None else str(text)).replace("\n", " ").replace("|", "\\|").strip()


def _render_side_r1(title: str, data: dict[str, Any]) -> list[str]:
    lines = [f"### {title}"]
    if not data:
        lines.append("\n_无记录_\n")
        return lines
    lines.append(f"- **立场力度**：{data.get('stance_strength', '--')}/10")
    if data.get("core_thesis"):
        lines.append(f"- **核心主线**：{data['core_thesis']}")
    if data.get("weak_link"):
        lines.append(f"- **自省短板**：{data['weak_link']}")
    lines.append("")

    points = data.get("points") or []
    if points:
        lines.append("#### 论点与论据")
        for idx, pt in enumerate(points, start=1):
            conf = pt.get("confidence")
            conf_str = f"（置信度 {conf}%）" if conf is not None else ""
            lines.append(f"{idx}. **{pt.get('title') or '核心论点'}**{conf_str}")
            if pt.get("reasoning"):
                lines.append(f"   - **论据**：{pt['reasoning']}")
            refs = pt.get("evidence_refs") or []
            if refs:
                lines.append(f"   - **引用证据**：{', '.join(f'`{r}`' for r in refs)}")
        lines.append("")

    sources = data.get("web_sources") or []
    highlights = data.get("search_highlights") or []
    # Hard anti-hallucination rendering gate: only show web highlights when real external web sources exist
    if sources:
        if highlights:
            lines.append("#### 联网检索亮点")
            for h in highlights:
                lines.append(f"- {h}")
            lines.append("")
        lines.append("#### 引用网页来源")
        for s in sources:
            u = str(s.get("url") or "").strip()
            t = str(s.get("title") or u).strip()
            if u:
                lines.append(f"- [{t}]({u})")
            elif t:
                lines.append(f"- {t}")
        lines.append("")
    else:
        lines.append("- **外部增量联网检索**：_本轮外部增量检索无新增有效资料_")
        lines.append("")
    return lines


def _render_side_r2(title: str, data: dict[str, Any]) -> list[str]:
    lines = [f"### {title}"]
    if not data:
        lines.append("\n_无记录_\n")
        return lines
    lines.append(f"- **二轮信心**：{data.get('updated_confidence', '--')}%")
    if data.get("closing_statement"):
        lines.append(f"- **结辩陈述**：{data['closing_statement']}")
    lines.append("")

    rebuttals = data.get("rebuttals") or []
    if rebuttals:
        lines.append("#### 反驳对方论点")
        for idx, r in enumerate(rebuttals, start=1):
            lines.append(f"{idx}. **针对论点**：{r.get('target_opponent_point') or '--'}")
            lines.append(f"   - **反驳论据**：{r.get('counter_argument') or '--'}")
            refs = r.get("evidence_refs") or []
            if refs:
                lines.append(f"   - **引用证据**：{', '.join(f'`{x}`' for x in refs)}")
        lines.append("")

    answers = data.get("answers_to_judge") or []
    if answers:
        lines.append("#### 回应裁判质证")
        for idx, a in enumerate(answers, start=1):
            lines.append(f"{idx}. **裁判问题**：{a.get('question') or '--'}")
            lines.append(f"   - **举证回应**：{a.get('answer') or '--'}")
        lines.append("")

    concessions = data.get("concessions") or []
    if concessions:
        lines.append("#### 坦承让步")
        for c in concessions:
            lines.append(f"- {c}")
        lines.append("")
    return lines


def _render_stresstest_v3_markdown(prediction: dict[str, Any]) -> tuple[str, str]:
    """Render a magazine-grade StressTest-Bayesian-V3 prediction report into Markdown."""
    symbol = str(prediction.get("symbol") or "").strip()
    stock_name = str(prediction.get("stock_name") or symbol).strip()
    week_label = str(prediction.get("week_label") or "").strip()
    week_short = week_label.split(" ")[0] if week_label else "report"
    version = prediction.get("version") or 1
    created_at = str(prediction.get("created_at") or "").replace("T", " ")

    thesis = prediction.get("thesis") or {}
    stress = prediction.get("stress_test") or {}
    arb = prediction.get("arbiter") or prediction.get("judge_r2") or {}
    pa = prediction.get("position_advice") or {}
    dp = prediction.get("data_packet") or {}
    fs = dp.get("fact_sheet") or {}
    mcfg = prediction.get("model_config") or {}
    triggers = prediction.get("invalidation_triggers") or arb.get("invalidation_triggers") or []
    checks = prediction.get("midweek_checks") or []
    rev = prediction.get("weekly_review")
    run_logs = prediction.get("run_logs") or []
    token_usage = prediction.get("token_usage") or {}
    usage_cost = summarize_token_usage_record(token_usage)

    payoff = arb.get("payoff_ledger") if isinstance(arb.get("payoff_ledger"), dict) else {}
    b_prior = (arb.get("bayesian_prior") or dp.get("bayesian_prior") or {})
    survival = stress.get("survival") if isinstance(stress.get("survival"), dict) else {}
    surv_pct = survival.get("weighted_survival_pct", arb.get("pillar_survival_pct"))

    range_str = (
        f"{_fmt_num(prediction.get('expected_low_pct'), '%', signed=True)} ~ "
        f"{_fmt_num(prediction.get('expected_high_pct'), '%', signed=True)}"
    )
    stress_model_lbl = mcfg.get("stress_tester_model") or stress.get("stress_model") or mcfg.get("gemini_model") or "--"
    hetero_tag = "（异构双模交叉监督）" if mcfg.get("is_heterogeneous_stress") or stress.get("is_heterogeneous") else ""

    lines: list[str] = [
        f"# {stock_name} ({symbol}) 周度压测与贝叶斯三态赔率研报",
        "",
        "| 项目 | 内容 |",
        "| --- | --- |",
        f"| 标的 | {_esc_cell(stock_name)} (`{_esc_cell(symbol)}`) |",
        f"| 推演周期 / 版本 | {_esc_cell(week_label or '--')} · `v{version}` (`StressTest-Bayesian-V3`) |",
        f"| 生成时间 | {_esc_cell(created_at or '--')} |",
        f"| 终裁评级（严格盲测） | **{_esc_cell(prediction.get('lights_rating') or '--')}**（主方向：`{_esc_cell(prediction.get('expected_direction') or '--')}` · 置信度 {_esc_cell(prediction.get('confidence'))}%） |",
        f"| 数学期望 E[R] / 赔率比 | **{_fmt_num(payoff.get('expected_return_pct'), '%', signed=True)}** · **{_fmt_num(payoff.get('payoff_asymmetry_ratio'), 'x')}**（上行弹性 {_fmt_num(payoff.get('weighted_upside_pct'), '%', signed=True)} / 下行敞口 -{_fmt_num(payoff.get('weighted_downside_pct'), '%')}） |",
        f"| 基准运行带 / 支撑与压力 | {range_str} · 支撑 **¥{_fmt_num(prediction.get('support_price'))}** / 压力 **¥{_fmt_num(prediction.get('resistance_price'))}** |",
        f"| 立论支柱压测存活率 | {_fmt_num(surv_pct, '%', digits=1)} |",
        f"| 关注焦点 | {_esc_cell(mcfg.get('custom_focus') or '无特别指定')} |",
        f"| 模型配置 | 主推理：`{_esc_cell(mcfg.get('gemini_model') or '--')}` · 压力测试官：`{_esc_cell(stress_model_lbl)}`{hetero_tag} · 清洗：`{_esc_cell(mcfg.get('cleaning_model') or mcfg.get('deepseek_model') or '--')}` · 搜索：{usage_cost['search']['calls']} 次 |",
        (
            f"| Token 与费用核算 | 总计 {usage_cost['total_tokens']:,} tokens"
            + (f"（含深度思考 {int(token_usage.get('thoughts_tokens') or 0):,} tokens）" if token_usage.get("thoughts_tokens") else "")
            + (f"（前缀缓存命中 {usage_cost['cached_tokens']:,} tokens）" if usage_cost.get("cached_tokens") else "")
            + f" · 约 ¥{usage_cost['total_cost_cny']:.4f} |"
        ),
        "",
    ]

    cn_nums = ["一", "二", "三", "四", "五", "六", "七", "八"]
    sec_num = 0

    def _sec(title: str) -> str:
        nonlocal sec_num
        sec_num += 1
        lbl = cn_nums[sec_num - 1] if sec_num <= len(cn_nums) else str(sec_num)
        return f"## {lbl}、{title}"

    # Section 1: Arbiter Verdict, 3-Regime Scenarios, Payoff & Position Advice
    lines.append(_sec("头版终裁、三态概率剧本与持仓预案"))
    lines.append("")
    summary = arb.get("verdict_summary") or arb.get("revision_reason") or "--"
    lines.append(f"> **头版定调**：{summary}")
    lines.append("")
    if arb.get("arbiter_narrative"):
        lines.append(str(arb["arbiter_narrative"]).strip())
        lines.append("")
    if arb.get("bayesian_shift_reason"):
        lines.append(f"- **贝叶斯基准率更新逻辑**：{arb['bayesian_shift_reason']}")
    if arb.get("prior_version_audit"):
        lines.append(f"- **同周前序版本演进审计**：{arb['prior_version_audit']}")
    watch_dates = arb.get("key_watch_dates") or []
    if watch_dates:
        lines.append(f"- **关键观察窗口**：{'；'.join(str(x) for x in watch_dates)}")
    guard_notes = arb.get("env_guardrail_notes") or []
    if guard_notes:
        lines.append(f"- **Python 环境层精算校准**：{'；'.join(str(x) for x in guard_notes)}")
    lines.append("")

    hi = payoff.get("human_interpretations") if isinstance(payoff.get("human_interpretations"), dict) else {}
    if hi:
        lines.append("### 概率与赔率通俗解读")
        if hi.get("er"):
            lines.append(f"- **数学期望解读**：{hi['er']}")
        if hi.get("asymmetry"):
            lines.append(f"- **盈亏赔率解读**：{hi['asymmetry']}")
        if hi.get("bayesian"):
            lines.append(f"- **基准率锚对比**：{hi['bayesian']}")
        lines.append("")

    scenarios = arb.get("scenarios") or []
    if scenarios:
        regime_names = {
            "BULL_BREAKOUT": "🚀 上行突破 (BULL_BREAKOUT)",
            "BASE_REGIME": "⚖️ 基准运行 (BASE_REGIME)",
            "BEAR_BREAKDOWN": "🛡️ 下行破位 (BEAR_BREAKDOWN)",
        }
        lines.append("### 三态连续概率与盘口触发剧本树")
        lines.append("")
        lines.append("| 情景分支 | 后验概率 (较基准率) | 预期涨跌幅带 | 对应价格区间 | 盘口触发信号 | 盘面演化推演 |")
        lines.append("| --- | --- | --- | --- | --- | --- |")
        for s in scenarios:
            if not isinstance(s, dict):
                continue
            rk = str(s.get("regime") or "").upper()
            r_lbl = regime_names.get(rk, rk)
            p_str = f"**{_fmt_num(s.get('probability_pct'), '%', digits=1)}**"
            if s.get("prior_delta_pct") is not None:
                p_str += f" ({_fmt_num(s.get('prior_delta_pct'), '%', digits=1, signed=True)})"
            band_str = f"{_fmt_num(s.get('low_pct'), '%', signed=True)} ~ {_fmt_num(s.get('high_pct'), '%', signed=True)}"
            pb = s.get("price_band") if isinstance(s.get("price_band"), list) and len(s.get("price_band")) == 2 else None
            px_str = f"¥{_fmt_num(pb[0])} ~ ¥{_fmt_num(pb[1])}" if pb else "--"
            lines.append(
                f"| {_esc_cell(r_lbl)} | {p_str} | {band_str} | {px_str} | "
                f"{_esc_cell(s.get('trigger_condition'))} | {_esc_cell(s.get('scenario_prose'))} |"
            )
        lines.append("")

    if triggers:
        lines.append("### 核心证伪红线")
        for idx, t in enumerate(triggers, start=1):
            lines.append(f"{idx}. {t}")
        lines.append("")

    v_pts = arb.get("verdict_points") or []
    if v_pts:
        lines.append("### 终裁核心采信要点")
        for idx, pt in enumerate(v_pts, start=1):
            if not isinstance(pt, dict):
                continue
            p_title = str(pt.get("title") or "核心裁定").strip()
            p_reason = str(pt.get("reasoning") or "").strip()
            p_refs = [str(r).strip() for r in (pt.get("evidence_refs") or []) if str(r).strip()]
            ref_tail = f"（证据：{', '.join(f'`{r}`' for r in p_refs)}）" if p_refs else ""
            lines.append(f"{idx}. **{p_title}**：{p_reason}{ref_tail}")
        lines.append("")

    if pa:
        lines.append("### 个性化 T+1 持仓应对预案（客观终裁锁定后解耦映射）")
        snap = pa.get("position_snapshot") or {}
        if snap:
            mkt_price = (
                snap.get("market_price")
                if snap.get("market_price") is not None
                else (dp.get("quote") or {}).get("price") or (dp.get("technicals") or {}).get("last_close")
            )
            avg_c = snap.get("avg_cost")
            avg_c_str = _fmt_num(avg_c, digits=4)
            if avg_c_str.endswith("0") and avg_c_str != "--":
                avg_c_str = _fmt_num(avg_c, digits=3)
            lines.append(
                f"- **推演时持仓快照**：持仓 {snap.get('shares', 0)} 股 · 均价 ¥{avg_c_str} · "
                f"现价 ¥{_fmt_num(mkt_price)} · 浮动盈亏 ¥{_fmt_num(snap.get('unrealized_pnl'), signed=True)}"
            )
        if pa.get("position_status"):
            lines.append(f"- **持仓状态评估**：{pa['position_status']}")
        if pa.get("action_summary"):
            lines.append(f"- **核心操作思路**：**{pa['action_summary']}**")
        if pa.get("if_breakout_resistance"):
            lines.append(f"- **若放量突破压力位**：{pa['if_breakout_resistance']}")
        if pa.get("if_break_support"):
            lines.append(f"- **若跌破支撑 / 证伪线**：{pa['if_break_support']}")
        if pa.get("if_sideways"):
            lines.append(f"- **若区间缩量震荡**：{pa['if_sideways']}")
        if pa.get("risk_control_line"):
            lines.append(f"- **风控纪律底线**：{pa['risk_control_line']}")
        lines.append("")

    # Section 2: Step 1 Thesis Architect
    lines.append(_sec("节点 2：全景因果立论与四根承重支柱"))
    lines.append("")
    if thesis:
        lines.append(
            f"- **初判主方向**：`{thesis.get('primary_direction') or '--'}` · **先验把握度**：{thesis.get('prior_confidence', '--')}%"
        )
        if thesis.get("core_hypothesis"):
            lines.append(f"- **核心立论主线**：**{thesis['core_hypothesis']}**")
        if thesis.get("raw_data_sanity_check"):
            lines.append(f"- **数据与除权口径核对**：{thesis['raw_data_sanity_check']}")
        lines.append("")
        if thesis.get("thesis_narrative"):
            lines.append(f"> {str(thesis['thesis_narrative']).strip()}")
            lines.append("")
        for idx, p in enumerate(thesis.get("pillars") or [], start=1):
            if not isinstance(p, dict):
                continue
            pid = p.get("id") or f"P{idx}"
            refs = p.get("evidence_refs") or []
            ref_str = f"（溯源：{', '.join(f'`{r}`' for r in refs)}）" if refs else ""
            raw_w = p.get("weight")
            try:
                wf = float(raw_w)
                w_disp: Any = int(round(wf * 100.0)) if (0.0 < wf <= 1.0) else int(round(wf))
            except (TypeError, ValueError):
                w_disp = raw_w if raw_w is not None else "--"
            lines.append(f"#### `{pid}` {p.get('title') or '承重支柱'}（权重 {w_disp}%）")
            if p.get("causal_chain"):
                lines.append(f"- **因果传导**：{p['causal_chain']}{ref_str}")
            if p.get("falsifiable_premise"):
                lines.append(f"- **可证伪成立前提（压测靶点）**：{p['falsifiable_premise']}")
            lines.append("")
    else:
        lines.append("_无全景立论记录_\n")

    # Section 3: Step 2 Stress Tester
    lines.append(_sec("节点 3：无上限满血极限压力测试"))
    lines.append("")
    if stress:
        if stress.get("stress_headline"):
            lines.append(f"- **压测核心定论**：**{stress['stress_headline']}**")
        if survival:
            cnt = survival.get("counts") or {}
            lines.append(
                f"- **支柱加权存活率**：**{_fmt_num(survival.get('weighted_survival_pct'), '%', digits=1)}** "
                f"（✓ 压测通过 {cnt.get('SURVIVED', 0)} / ⚠ 承压预警 {cnt.get('WEAKENED', 0)} / ✗ 压测未过 {cnt.get('FALSIFIED', 0)}）"
                f" — {survival.get('human_interpretation') or ''}"
            )
        if stress.get("fallback_note"):
            lines.append(f"- **通道容错说明**：{stress['fallback_note']}")
        lines.append("")
        if stress.get("stress_narrative"):
            lines.append(f"> {str(stress['stress_narrative']).strip()}")
            lines.append("")

        stamp_map = {"SURVIVED": "✓ 压测通过", "WEAKENED": "⚠ 承压预警", "FALSIFIED": "✗ 压测未过"}
        audits = stress.get("pillar_audits") or []
        if audits:
            lines.append("### 四支柱逐项压测盖章")
            lines.append("")
            for a in audits:
                if not isinstance(a, dict):
                    continue
                vd = str(a.get("verdict") or "WEAKENED").upper()
                st_lbl = stamp_map.get(vd, vd)
                c_refs = a.get("counter_evidence_refs") or []
                ref_tail = f"（核验依据：{', '.join(f'`{r}`' for r in c_refs)}）" if c_refs else ""
                lines.append(
                    f"- **`{a.get('pillar_id') or '--'}` {a.get('target_claim') or ''}** — **{st_lbl}** "
                    f"_[{a.get('audit_dimension') or '综合压测'}]_：{a.get('stress_finding') or '--'}{ref_tail}"
                )
            lines.append("")

        tail_risks = stress.get("unpriced_tail_risks") or []
        if tail_risks:
            lines.append("### 场外未定价暗礁与反转变量")
            for idx, tr in enumerate(tail_risks, start=1):
                if not isinstance(tr, dict):
                    continue
                t_refs = tr.get("evidence_refs") or []
                ref_tail = f"（依据：{', '.join(f'`{r}`' for r in t_refs)}）" if t_refs else ""
                lines.append(f"{idx}. **{tr.get('title') or '潜在暗礁'}**：{tr.get('impact_prose') or '--'}{ref_tail}")
            lines.append("")

        v_web = stress.get("v_web_items") or dp.get("v_web_items") or []
        if v_web:
            v_span = "`[V1]`" if len(v_web) == 1 else f"`[V1]~[V{len(v_web)}]`"
            lines.append(f"### 压力测试官实时联网反证核验（{v_span}）")
            for idx, vw in enumerate(v_web, start=1):
                if not isinstance(vw, dict):
                    continue
                vid = vw.get("id") or f"V{idx}"
                vt = str(vw.get("title") or "").strip()
                vu = str(vw.get("url") or "").strip()
                vsnip = str(vw.get("snippet") or "").strip()
                vdt = f" ({vw['date']})" if vw.get("date") else ""
                vsite = f" _(来源: {vw['site']})_" if vw.get("site") else ""
                t_md = f"[{vt}]({vu})" if (vt and vu) else (vt or vu)
                b_md = f"{t_md} — {vsnip}" if (t_md and vsnip) else (t_md or vsnip)
                lines.append(f"- **`[{vid}]`**{vdt} {b_md}{vsite}")
            lines.append("")
    else:
        lines.append("_无压力测试记录_\n")

    # Section 4: Data Packet, Bayesian Base Rate & Raw Dossier
    lines.append(_sec("节点 1：45 源无损卷宗、贝叶斯基准率锚与首轮情报"))
    lines.append("")
    lines.append(
        f"- **采集时点**：{dp.get('as_of') or '--'} · **数据源健康度**："
        f"{dp.get('ok_source_count', '--')}/{dp.get('total_source_count', '--')}"
    )
    if b_prior:
        lines.append(
            f"- **Python 零 Token 贝叶斯外部视角基准率锚**（{b_prior.get('source_mode') or '--'} · 阈值 ±{_fmt_num(b_prior.get('threshold_pct'), '%')}）："
            f"历史同周期上行突破 **{_fmt_num(b_prior.get('prior_bull_pct'), '%', digits=1)}** / "
            f"基准震荡 **{_fmt_num(b_prior.get('prior_base_pct'), '%', digits=1)}** / "
            f"下行破位 **{_fmt_num(b_prior.get('prior_bear_pct'), '%', digits=1)}** "
            f"（历史胜率 {_fmt_num(b_prior.get('win_rate_pct'), '%', digits=1)} · 静态期望 {_fmt_num(b_prior.get('historical_ev_pct'), '%', signed=True)}）"
        )
    quote = dp.get("quote") or {}
    if quote:
        lines.append(
            f"- **行情快照**：现价 ¥{_fmt_num(quote.get('price'))} · 涨跌幅 {_fmt_num(quote.get('change_pct'), '%', signed=True)} · "
            f"换手率 {_fmt_num(quote.get('turnover_pct'), '%')}"
        )
    chips = dp.get("chips") or {}
    if chips.get("status") == "ok":
        lines.append(
            f"- **筹码分布（CYQ）**：获利盘 {_fmt_num(chips.get('profit_ratio_pct'), '%')} · "
            f"平均成本 ¥{_fmt_num(chips.get('avg_cost'))} · 90%集中度 {_fmt_num(chips.get('concentration_90_pct'), '%')}"
        )
    lines.append("")

    if fs:
        vol_a = fs.get("volatility_anchor") if isinstance(fs.get("volatility_anchor"), dict) else {}
        if vol_a.get("summary_line"):
            lines.append(f"- **客观波幅校准锚点**：{vol_a['summary_line']}")
        red_flags = fs.get("risk_red_flags") or []
        if red_flags:
            lines.append(f"- **硬风险提示**：{'；'.join(str(x) for x in red_flags)}")
        anomalies = fs.get("anomaly_warnings") or []
        if anomalies:
            lines.append(f"- **数值异常/除权口径提醒**：{'；'.join(str(x) for x in anomalies)}")
        lines.append("")

    ev_items = dp.get("evidence_items") or []
    if ev_items:
        src_cnt = dp.get("total_source_count") or 45
        lines.append(f"### {src_cnt} 源编号一手证据（共 {len(ev_items)} 条）")
        lines.append("")
        for ev in ev_items:
            dt = f" ({ev['date']})" if ev.get("date") else ""
            lines.append(f"- **`[{ev.get('id')}]` [{ev.get('category')}]**{dt} {ev.get('text')} _(来源: {ev.get('source')})_")
        lines.append("")

    r1_web = dp.get("r1_web_items") or []
    if r1_web:
        g_span = "`[G1]`" if len(r1_web) == 1 else f"`[G1]~[G{len(r1_web)}]`"
        lines.append(f"### 首轮联网增量情报底稿（{g_span}，共 {len(r1_web)} 条）")
        lines.append("")
        for idx, item in enumerate(r1_web, start=1):
            dim = f" [{item['dim_label']}]" if item.get("dim_label") else ""
            dt = f" ({item['date']})" if item.get("date") else ""
            title = str(item.get("title") or "").strip()
            snippet = str(item.get("snippet") or "").strip()
            site = str(item.get("site") or "").strip()
            url = str(item.get("url") or "").strip()
            title_md = f"[{title}]({url})" if (title and url) else (title or url)
            src_tail = f" _(来源: {site})_" if site else ""
            body_md = f"{title_md} — {snippet}" if (title_md and snippet) else (title_md or snippet)
            lines.append(f"- **`[G{idx}]`{dim}**{dt} {body_md}{src_tail}")
        lines.append("")

    # Section 5 (optional): Mid-week Checks & Weekend Review
    if checks or rev:
        lines.append(_sec("周中分支巡检与周末概率校准复盘"))
        lines.append("")
        if checks:
            lines.append("### 周中分支巡检记录")
            for idx, c in enumerate(checks, start=1):
                reg_tag = f" · 激活分支：`{c['active_regime']}`" if c.get("active_regime") else ""
                lines.append(
                    f"{idx}. **[{c.get('severity')}]** {c.get('check_time')} · 现价 ¥{_fmt_num(c.get('current_price'))} "
                    f"({_fmt_num(c.get('pct_since_pred'), '%', signed=True)}){reg_tag} — {c.get('summary')}"
                )
                ph_list = c.get("pillar_health") or []
                if ph_list:
                    ph_txt = "；".join(
                        f"`{p.get('pillar_id')}` {p.get('status')}" + (f"({p.get('note')})" if p.get("note") else "")
                        for p in ph_list
                        if isinstance(p, dict)
                    )
                    if ph_txt:
                        lines.append(f"   - **承重支柱健康度**：{ph_txt}")
                ag = c.get("action_guide") if isinstance(c.get("action_guide"), dict) else None
                if ag and ag.get("label"):
                    pb_tag = f" · 对照：{ag['matched_playbook']}" if ag.get("matched_playbook") else ""
                    lines.append(f"   - **纪律操作指南**（`{ag['label']}`{pb_tag}）：{ag.get('detail') or '--'}")
            lines.append("")
        if rev:
            lines.append("### 周末客观概率校准复盘")
            an = rev.get("analytics") if isinstance(rev.get("analytics"), dict) else {}
            is_v32 = str(an.get("review_engine_ver") or "") == "zero_debt_v32"
            pcal = an.get("popperian_calibration") if isinstance(an.get("popperian_calibration"), dict) else {}
            cgeom = an.get("corridor_geometry") if isinstance(an.get("corridor_geometry"), dict) else {}
            cal_tail = ""
            if pcal:
                db_tail = ""
                if pcal.get("delta_brier") is not None and pcal.get("prior_brier_score") is not None:
                    db_tail = (
                        f"（同走廊基准 {_fmt_num(pcal.get('prior_brier_score'), digits=3)}，"
                        f"ΔBrier {_fmt_num(pcal.get('delta_brier'), digits=3, signed=True)} · {pcal.get('skill_label') or ''}）"
                    )
                cal_tail = (
                    f" · 兑现分支：`{pcal.get('realized_regime_label') or pcal.get('realized_regime')}` "
                    f"(先验赋权 {_fmt_num(pcal.get('realized_branch_prob_pct'), '%', digits=1)}) "
                    f"· Brier 校准分：**{_fmt_num(pcal.get('brier_score'), digits=3)}**{db_tail}"
                )
            lines.append(
                f"- **实盘涨跌幅（v1 锚定）**：{_fmt_num(rev.get('actual_pct'), '%', signed=True)} · "
                f"超额 Alpha：{_fmt_num(rev.get('alpha_pct'), '%', signed=True)} · "
                f"方向命中：{'是' if rev.get('direction_hit') else '否'} · "
                f"区间命中：{'是' if rev.get('range_hit') else '否'}{cal_tail}"
            )
            if is_v32:
                geom_tail = (
                    f" · 走廊几何核验：{cgeom.get('label')} ({cgeom.get('width_ratio')}x 历史波幅)"
                    if cgeom.get("label") and cgeom.get("width_ratio") is not None
                    else (f" · 走廊几何核验：{cgeom.get('label')}" if cgeom.get("label") else "")
                )
                lines.append(
                    f"- **归因分类**：{an.get('attribution_label') or an.get('attribution_bucket') or '--'}{geom_tail}"
                )
            else:
                lines.append(
                    f"- **角色评分**：立论 {rev.get('bull_score', '--')} / 压测 {rev.get('bear_score', '--')} / 终裁 {rev.get('judge_score', '--')}"
                )
            stress_aud = an.get("stress_audit") if isinstance(an.get("stress_audit"), list) else []
            if stress_aud:
                sa_txt = "；".join(
                    f"`{sa.get('pillar_id')}` [{sa.get('outcome_label') or sa.get('outcome')}] {sa.get('note') or ''}".strip()
                    for sa in stress_aud
                    if isinstance(sa, dict)
                )
                if sa_txt:
                    lines.append(f"- **压测混淆矩阵归因**：{sa_txt}")
            lines.append("")
            if rev.get("review_markdown"):
                lines.append(str(rev["review_markdown"]).strip())
                lines.append("")
            lessons = rev.get("lessons") or []
            if lessons:
                lines.append("#### 新增个股错题实证卡 [H#]" if is_v32 else "#### 沉淀防漏查核查项")
                for ls in lessons:
                    lines.append(f"- [{ls.get('scope', 'STOCK')} / {ls.get('category', 'GENERAL')}] {ls.get('lesson')}")
                lines.append("")

    # Final section: Run Logs & Token Usage
    lines.append(_sec("完整运行日志与 Token 消耗明细"))
    lines.append("")
    if run_logs:
        lines.append("### 推演执行日志")
        lines.append("")
        lines.append("| 时间 | 进度 | 步骤 | 日志内容 |")
        lines.append("| --- | --- | --- | --- |")
        for lg in run_logs:
            ts = str(lg.get("ts") or "").replace("T", " ")
            pct = f"{lg.get('pct')}%" if lg.get("pct") is not None else "--"
            lines.append(
                f"| {_esc_cell(ts)} | {pct} | {_esc_cell(lg.get('label') or lg.get('step'))} | {_esc_cell(lg.get('message'))} |"
            )
        lines.append("")
    else:
        lines.append("_该条记录未关联分步执行日志。_")
        lines.append("")

    calls = token_usage.get("calls") or []
    if calls:
        lines.append("### 模型调用 Token 明细")
        lines.append("")
        lines.append("| 阶段 | 提供商 | 模型 | 输入 Token | 输出 Token | 思考 Token | 总计 Token |")
        lines.append("| --- | --- | --- | ---: | ---: | ---: | ---: |")
        for c in calls:
            lines.append(
                f"| `{_esc_cell(c.get('stage'))}` | {_esc_cell(c.get('provider'))} | `{_esc_cell(c.get('model'))}` | "
                f"{int(c.get('prompt_tokens') or 0):,} | {int(c.get('completion_tokens') or 0):,} | "
                f"{int(c.get('thoughts_tokens') or 0):,} | {int(c.get('total_tokens') or 0):,} |"
            )
        lines.append("")

    filename = _safe_filename(f"{stock_name}_{symbol}_{week_short}_v{version}") + ".md"
    return filename, "\n".join(lines).strip() + "\n"


def render_prediction_markdown(prediction: dict[str, Any]) -> tuple[str, str]:
    """Render a complete prediction record (dual-mode: StressTest-Bayesian-V3 or legacy mad_v2) into Markdown."""
    if str(prediction.get("architecture_ver") or "") == "stresstest_v3":
        return _render_stresstest_v3_markdown(prediction)
    symbol = str(prediction.get("symbol") or "").strip()
    stock_name = str(prediction.get("stock_name") or symbol).strip()
    week_label = str(prediction.get("week_label") or "").strip()
    week_short = week_label.split(" ")[0] if week_label else "report"
    version = prediction.get("version") or 1
    created_at = str(prediction.get("created_at") or "").replace("T", " ")

    j1 = prediction.get("judge_r1") or {}
    j2 = prediction.get("judge_r2") or {}
    pa = prediction.get("position_advice") or {}
    dp = prediction.get("data_packet") or {}
    fs = dp.get("fact_sheet") or {}
    mcfg = prediction.get("model_config") or {}
    triggers = prediction.get("invalidation_triggers") or []
    checks = prediction.get("midweek_checks") or []
    rev = prediction.get("weekly_review")
    run_logs = prediction.get("run_logs") or []
    token_usage = prediction.get("token_usage") or {}
    usage_cost = summarize_token_usage_record(token_usage)

    range_str = (
        f"{_fmt_num(prediction.get('expected_low_pct'), '%', signed=True)} ~ "
        f"{_fmt_num(prediction.get('expected_high_pct'), '%', signed=True)}"
    )

    lines: list[str] = [
        f"# {stock_name} ({symbol}) 周度行情推演全过程报告",
        "",
        "| 项目 | 内容 |",
        "| --- | --- |",
        f"| 标的 | {_esc_cell(stock_name)} (`{_esc_cell(symbol)}`) |",
        f"| 推演周期 / 版本 | {_esc_cell(week_label or '--')} · `v{version}` |",
        f"| 生成时间 | {_esc_cell(created_at or '--')} |",
        f"| 推演结果（盲测） | **{_esc_cell(prediction.get('lights_rating') or '--')}**（方向：`{_esc_cell(prediction.get('expected_direction') or '--')}`） |",
        f"| 置信度 | {_esc_cell(prediction.get('confidence'))}% |",
        f"| 预估涨跌幅区间 | {range_str} |",
        f"| 支撑位 / 压力位 | ¥{_fmt_num(prediction.get('support_price'))} / ¥{_fmt_num(prediction.get('resistance_price'))} |",
        f"| 关注焦点 | {_esc_cell(mcfg.get('custom_focus') or '无特别指定')} |",
        f"| 模型配置 | 推理：`{_esc_cell(mcfg.get('gemini_model') or '--')}` · 清洗：`{_esc_cell(mcfg.get('cleaning_model') or mcfg.get('deepseek_model') or '--')}` · 搜索调用：{usage_cost['search']['calls']} 次 |",
        (
            f"| 预估 Token 与费用 | 总计 {usage_cost['total_tokens']:,} tokens"
            + (f"（前缀缓存命中 {usage_cost['cached_tokens']:,} tokens）" if usage_cost.get("cached_tokens") else "")
            + f" · 约 ¥{usage_cost['total_cost_cny']:.4f} |"
        ),
        "",
    ]

    cn_nums = ["一", "二", "三", "四", "五", "六", "七", "八"]
    sec_num = 0

    def _sec(title: str) -> str:
        nonlocal sec_num
        sec_num += 1
        lbl = cn_nums[sec_num - 1] if sec_num <= len(cn_nums) else str(sec_num)
        return f"## {lbl}、{title}"

    # 1. Final Verdict & Position Advice
    lines.append(_sec("终审裁决与持仓应对预案"))
    lines.append("")
    summary = j2.get("verdict_summary") or j2.get("revision_reason") or "--"
    lines.append(f"> **核心结论**：{summary}")
    lines.append("")
    if j2.get("prior_version_audit"):
        lines.append(f"- **较本周前序版本逻辑审计**：{j2['prior_version_audit']}")
    if j2.get("bull_score_r2") is not None or j2.get("bear_score_r2") is not None:
        lines.append(
            f"- **二轮辩论评分**：多方 {j2.get('bull_score_r2', '--')} 分 vs 空方 {j2.get('bear_score_r2', '--')} 分"
            f"（胜出方：`{j2.get('winning_side') or '--'}`）"
        )
    watch_dates = j2.get("key_watch_dates") or []
    if watch_dates:
        lines.append(f"- **关键观察节点**：{'；'.join(str(x) for x in watch_dates)}")
    lines.append("")

    if triggers:
        lines.append("### 核心证伪红线")
        for idx, t in enumerate(triggers, start=1):
            lines.append(f"{idx}. {t}")
        lines.append("")

    v_pts = j2.get("verdict_points") or []
    if v_pts:
        lines.append("### 裁判终审核心论点")
        for idx, pt in enumerate(v_pts, start=1):
            if not isinstance(pt, dict):
                continue
            p_title = str(pt.get("title") or "核心裁定").strip()
            p_reason = str(pt.get("reasoning") or "").strip()
            p_refs = [str(r).strip() for r in (pt.get("evidence_refs") or []) if str(r).strip()]
            ref_tail = f"（证据：{', '.join(f'`{r}`' for r in p_refs)}）" if p_refs else ""
            lines.append(f"{idx}. **{p_title}**：{p_reason}{ref_tail}")
        lines.append("")

    if j2.get("detailed_rationale"):
        lines.append("### 裁判终审裁决书（严格盲测）")
        lines.append("")
        lines.append(str(j2["detailed_rationale"]).strip())
        lines.append("")

    if pa:
        lines.append("### 个性化持仓应对预案（解耦生成）")
        snap = pa.get("position_snapshot") or {}
        if snap:
            mkt_price = (
                snap.get("market_price")
                if snap.get("market_price") is not None
                else (dp.get("quote") or {}).get("price") or (dp.get("technicals") or {}).get("last_close")
            )
            avg_c = snap.get("avg_cost")
            avg_c_str = _fmt_num(avg_c, digits=4)
            if avg_c_str.endswith("0") and avg_c_str != "--":
                avg_c_str = _fmt_num(avg_c, digits=3)
            lines.append(
                f"- **推演时持仓快照**：持仓 {snap.get('shares', 0)} 股 · 均价 ¥{avg_c_str} · "
                f"现价 ¥{_fmt_num(mkt_price)} · 浮动盈亏 ¥{_fmt_num(snap.get('unrealized_pnl'), signed=True)}"
            )
        if pa.get("position_status"):
            lines.append(f"- **持仓状态评估**：{pa['position_status']}")
        if pa.get("action_summary"):
            lines.append(f"- **核心操作思路**：**{pa['action_summary']}**")
        if pa.get("if_breakout_resistance"):
            lines.append(f"- **若突破压力位**：{pa['if_breakout_resistance']}")
        if pa.get("if_break_support"):
            lines.append(f"- **若跌破支撑 / 证伪线**：{pa['if_break_support']}")
        if pa.get("if_sideways"):
            lines.append(f"- **若缩量震荡**：{pa['if_sideways']}")
        if pa.get("risk_control_line"):
            lines.append(f"- **风控纪律线**：{pa['risk_control_line']}")
        lines.append("")

    # 2. Data Packet & Cleaned Fact Sheet
    lines.append(_sec("原始资料包与非结构化风控提要"))
    lines.append("")
    lines.append(
        f"- **采集时点**：{dp.get('as_of') or '--'} · **数据源健康度**："
        f"{dp.get('ok_source_count', '--')}/{dp.get('total_source_count', '--')}"
    )
    src_status = dp.get("sources_status") or {}
    if src_status:
        ok_list = [k for k, v in src_status.items() if v == "ok"]
        fail_list = [f"{k}({v})" for k, v in src_status.items() if v != "ok"]
        lines.append(f"- **正常数据源 ({len(ok_list)})**：{', '.join(f'`{k}`' for k in ok_list) or '--'}")
        if fail_list:
            lines.append(f"- **异常/缺失数据源 ({len(fail_list)})**：{', '.join(f'`{k}`' for k in fail_list)}")

    quote = dp.get("quote") or {}
    if quote:
        lines.append(
            f"- **行情快照**：现价 ¥{_fmt_num(quote.get('price'))} · 涨跌幅 {_fmt_num(quote.get('change_pct'), '%', signed=True)} · "
            f"换手率 {_fmt_num(quote.get('turnover_pct'), '%')}"
        )
    chips = dp.get("chips") or {}
    if chips.get("status") == "ok":
        lines.append(
            f"- **筹码分布（CYQ）**：获利盘 {_fmt_num(chips.get('profit_ratio_pct'), '%')} · "
            f"平均成本 ¥{_fmt_num(chips.get('avg_cost'))} · 90%集中度 {_fmt_num(chips.get('concentration_90_pct'), '%')}"
        )
    lines.append("")

    if fs:
        lines.append("### 环境层确定性风控与波幅校准摘要")
        vol_a = fs.get("volatility_anchor") if isinstance(fs.get("volatility_anchor"), dict) else {}
        if vol_a.get("summary_line"):
            lines.append(f"- **客观波幅校准锚点**：{vol_a['summary_line']}")
        if fs.get("stock_snapshot"):
            lines.append(f"- **个股快照**：{fs['stock_snapshot']}")
        if fs.get("market_mood"):
            lines.append(f"- **大盘情绪**：{fs['market_mood']}")
        red_flags = fs.get("risk_red_flags") or []
        if red_flags:
            lines.append(f"- **硬风险提示**：{'；'.join(str(x) for x in red_flags)}")
        anomalies = fs.get("anomaly_warnings") or []
        if anomalies:
            lines.append(f"- **数值异常/除权口径提醒**：{'；'.join(str(x) for x in anomalies)}")
        missing_notes = fs.get("missing_data_notes") or []
        if missing_notes:
            lines.append(f"- **数据缺失说明**：{'；'.join(str(x) for x in missing_notes)}")
        lines.append("")

        hard_facts = fs.get("hard_facts") or []
        if hard_facts:
            lines.append("| 编号 | 维度 | 日期 | 事实摘要 | 原证据 |")
            lines.append("| --- | --- | --- | --- | --- |")
            for hf in hard_facts:
                lines.append(
                    f"| `{_esc_cell(hf.get('id'))}` | {_esc_cell(hf.get('tag'))} | "
                    f"{_esc_cell(hf.get('date'))} | {_esc_cell(hf.get('summary'))} | "
                    f"`{_esc_cell(hf.get('source_ref'))}` |"
                )
            lines.append("")

    ev_items = dp.get("evidence_items") or []
    if ev_items:
        src_cnt = dp.get("total_source_count") or 45
        lines.append(f"### {src_cnt} 源编号一手证据（共 {len(ev_items)} 条）")
        lines.append("")
        for ev in ev_items:
            dt = f" ({ev['date']})" if ev.get("date") else ""
            lines.append(f"- **`[{ev.get('id')}]` [{ev.get('category')}]**{dt} {ev.get('text')} _(来源: {ev.get('source')})_")
        lines.append("")

    r1_web = dp.get("r1_web_items") or []
    if r1_web:
        lines.append(f"### 第 1 轮联网增量情报底稿（`[G1]~[G{len(r1_web)}]`，共 {len(r1_web)} 条）")
        lines.append("")
        for idx, item in enumerate(r1_web, start=1):
            tier = f"[{item['source_tier']}] " if item.get("source_tier") else ""
            dim = f"[{item['dim_label']}] " if item.get("dim_label") else ""
            dt = f" ({item['date']})" if item.get("date") else ""
            title = str(item.get("title") or "").strip()
            snippet = str(item.get("snippet") or "").strip()
            site = str(item.get("site") or "").strip()
            url = str(item.get("url") or "").strip()
            title_md = f"[{title}]({url})" if (title and url) else (title or url)
            src_tail = f" _(来源: {site})_" if site else ""
            body_md = f"{title_md} — {snippet}" if (title_md and snippet) else (title_md or snippet)
            lines.append(f"- **`[G{idx}]` {tier}{dim}**{dt} {body_md}{src_tail}")
        lines.append("")

    # 3. Round 1 Bull & Bear
    lines.append(_sec("第 1 轮：多空独立调研（信息隔离）"))
    lines.append("")
    lines.extend(_render_side_r1("多方第 1 轮（看多催化）", prediction.get("bull_r1") or {}))
    lines.extend(_render_side_r1("空方第 1 轮（反共识风控）", prediction.get("bear_r1") or {}))

    # 4. Round 1 Judge Cross-Examination + Round 2 Follow-up Search
    lines.append(_sec("裁判一审质证与第 2 轮定向查证"))
    lines.append("")
    if j1.get("preliminary_observation"):
        lines.append(f"- **庭审摘要**：{j1['preliminary_observation']}")
    if j1.get("evidence_audit"):
        lines.append(f"- **证据核查**：{j1['evidence_audit']}")
    consensus = j1.get("consensus_facts") or []
    if consensus:
        lines.append(f"- **双方共识事实**：{'；'.join(str(x) for x in consensus)}")
    lines.append("")

    disputes = j1.get("key_disputes") or []
    if disputes:
        lines.append("### 核心争议焦点")
        for idx, d in enumerate(disputes, start=1):
            lines.append(f"{idx}. **{d.get('topic') or '争议焦点'}**")
            if d.get("bull_claim"):
                lines.append(f"   - 多方主张：{d['bull_claim']}")
            if d.get("bear_claim"):
                lines.append(f"   - 空方主张：{d['bear_claim']}")
            if d.get("why_it_matters"):
                lines.append(f"   - 关键影响：{d['why_it_matters']}")
        lines.append("")

    q_bull = j1.get("questions_for_bull") or []
    q_bear = j1.get("questions_for_bear") or []
    if q_bull or q_bear:
        lines.append("### 裁判质证清单")
        if q_bull:
            lines.append("- **质证多方**：")
            for idx, q in enumerate(q_bull, start=1):
                lines.append(f"  {idx}. {q}")
        if q_bear:
            lines.append("- **质证空方**：")
            for idx, q in enumerate(q_bear, start=1):
                lines.append(f"  {idx}. {q}")
        lines.append("")

    followup = j1.get("followup_web_sources") or []
    if followup:
        lines.append("### 第 2 轮争议焦点追加查证资料")
        for s in followup:
            dim = f"[{s['dim_label']}] " if s.get("dim_label") else ""
            u = str(s.get("url") or "").strip()
            t = str(s.get("title") or u).strip()
            lines.append(f"- {dim}[{t}]({u})" if u else f"- {dim}{t}")
        lines.append("")

    env_cit = j1.get("env_citation_audit") or {}
    if env_cit:
        lines.append("### Python 环境层确定性证据对账")
        lines.append(
            f"- **多方命中真实编号 ({len(env_cit.get('bull_verified_ids') or [])})**："
            f"{', '.join(f'`{x}`' for x in (env_cit.get('bull_verified_ids') or [])) or '无'}"
            + (
                f" · ⚠️ 未命中：`{', '.join(env_cit['bull_unverified_refs'])}`"
                if env_cit.get("bull_unverified_refs")
                else ""
            )
        )
        lines.append(
            f"- **空方命中真实编号 ({len(env_cit.get('bear_verified_ids') or [])})**："
            f"{', '.join(f'`{x}`' for x in (env_cit.get('bear_verified_ids') or [])) or '无'}"
            + (
                f" · ⚠️ 未命中：`{', '.join(env_cit['bear_unverified_refs'])}`"
                if env_cit.get("bear_unverified_refs")
                else ""
            )
        )
        lines.append("")

    fc = j1.get("dispute_fact_check") or {}
    if fc:
        lines.append("### 中立争议事实审计核查")
        if fc.get("overall_verification"):
            lines.append(f"- **核查总览**：{fc['overall_verification']}")
        verifs = fc.get("dispute_verifications") or []
        for idx, v in enumerate(verifs, start=1):
            lines.append(
                f"{idx}. **{v.get('topic') or '争议核验'}**（多方：`{v.get('bull_claim_status') or '--'}` · 空方：`{v.get('bear_claim_status') or '--'}`）"
            )
            if v.get("verified_facts"):
                lines.append(f"   - **核实事实**：{v['verified_facts']}")
            if v.get("unverified_gaps"):
                lines.append(f"   - **信息缺口**：{v['unverified_gaps']}")
        lines.append("")

    # 5. Round 2 Rebuttals (only rendered when Round 2 actually executed!)
    bull_r2 = prediction.get("bull_r2") or {}
    bear_r2 = prediction.get("bear_r2") or {}
    has_r2 = bool(
        bull_r2.get("rebuttals")
        or bull_r2.get("closing_statement")
        or bear_r2.get("rebuttals")
        or bear_r2.get("closing_statement")
    )
    if has_r2:
        lines.append(_sec("第 2 轮：交叉反驳与结辩"))
        lines.append("")
        lines.extend(_render_side_r2("多方第 2 轮反击", bull_r2))
        lines.extend(_render_side_r2("空方第 2 轮反击", bear_r2))
    else:
        lines.append("- **自适应单轮直裁**：_首轮无损卷宗与增量检索已完整覆盖核心事实（无新增外部追证资料），自动消融无信息增量的二轮复述。_")
        lines.append("")

    # Optional Mid-week Checks & Weekend Review (dynamic section numbering avoids skipping!)
    if checks or rev:
        lines.append(_sec("周中追踪与周末复盘"))
        lines.append("")
        if checks:
            lines.append("### 周中检查记录")
            for idx, c in enumerate(checks, start=1):
                lines.append(
                    f"{idx}. **[{c.get('severity')}]** {c.get('check_time')} · 现价 ¥{_fmt_num(c.get('current_price'))} "
                    f"({_fmt_num(c.get('pct_since_pred'), '%', signed=True)}) — {c.get('summary')}"
                )
                ag = c.get("action_guide") if isinstance(c.get("action_guide"), dict) else None
                if ag and ag.get("label"):
                    pb_tag = f" · 对照：{ag['matched_playbook']}" if ag.get("matched_playbook") else ""
                    lines.append(f"   - **纪律操作指南**（`{ag['label']}`{pb_tag}）：{ag.get('detail') or '--'}")
            lines.append("")
        if rev:
            lines.append("### 周末客观复盘")
            lines.append(
                f"- **实盘涨跌幅**：{_fmt_num(rev.get('actual_pct'), '%', signed=True)} · "
                f"方向命中：{'是' if rev.get('direction_hit') else '否'} · "
                f"区间命中：{'是' if rev.get('range_hit') else '否'}"
            )
            lines.append(
                f"- **角色评分**：多方 {rev.get('bull_score', '--')} / 空方 {rev.get('bear_score', '--')} / 裁判 {rev.get('judge_score', '--')}"
            )
            lines.append("")
            if rev.get("review_markdown"):
                lines.append(str(rev["review_markdown"]).strip())
                lines.append("")
            lessons = rev.get("lessons") or []
            if lessons:
                lines.append("#### 沉淀经验记忆")
                for ls in lessons:
                    lines.append(f"- [{ls.get('scope', 'STOCK')} / {ls.get('category', 'GENERAL')}] {ls.get('lesson')}")
                lines.append("")

    # Final section: Process Logs & Token Usage Calls (dynamic numbering: 六 when no review yet, 七 when review exists)
    lines.append(_sec("完整运行日志与 Token 消耗明细"))
    lines.append("")
    if run_logs:
        lines.append("### 推演执行日志")
        lines.append("")
        lines.append("| 时间 | 进度 | 步骤 | 日志内容 |")
        lines.append("| --- | --- | --- | --- |")
        for lg in run_logs:
            ts = str(lg.get("ts") or "").replace("T", " ")
            pct = f"{lg.get('pct')}%" if lg.get("pct") is not None else "--"
            lines.append(
                f"| {_esc_cell(ts)} | {pct} | {_esc_cell(lg.get('label') or lg.get('step'))} | {_esc_cell(lg.get('message'))} |"
            )
        lines.append("")
    else:
        lines.append("_该条记录未关联分步执行日志（可能为日志持久化启用前的历史推演）。_")
        lines.append("")

    calls = token_usage.get("calls") or []
    if calls:
        lines.append("### 模型调用 Token 明细")
        lines.append("")
        lines.append("| 阶段 | 提供商 | 模型 | 输入 Token | 输出 Token | 总计 Token |")
        lines.append("| --- | --- | --- | ---: | ---: | ---: |")
        for c in calls:
            lines.append(
                f"| `{_esc_cell(c.get('stage'))}` | {_esc_cell(c.get('provider'))} | `{_esc_cell(c.get('model'))}` | "
                f"{int(c.get('prompt_tokens') or 0):,} | {int(c.get('completion_tokens') or 0):,} | {int(c.get('total_tokens') or 0):,} |"
            )
        lines.append("")

    filename = _safe_filename(f"{stock_name}_{symbol}_{week_short}_v{version}") + ".md"
    return filename, "\n".join(lines).strip() + "\n"


def render_run_log_markdown(run: dict[str, Any]) -> tuple[str, str]:
    """Render a standalone debate_runs record (e.g. failed/in-progress run) into Markdown."""
    symbol = str(run.get("symbol") or "").strip()
    stock_name = str(run.get("stock_name") or symbol).strip()
    run_id = run.get("id") or 0
    lines = [
        f"# {stock_name} ({symbol}) 推演运行日志 #{run_id}",
        "",
        f"- **状态**：`{run.get('status') or '--'}`",
        f"- **进度**：{run.get('progress_pct', 0)}% ({run.get('step_label') or run.get('current_step') or '--'})",
        f"- **启动时间**：{str(run.get('started_at') or '').replace('T', ' ')}",
        f"- **结束时间**：{str(run.get('finished_at') or '--').replace('T', ' ')}",
        f"- **关注焦点**：{run.get('custom_focus') or '无'}",
        "",
        "## 执行日志",
        "",
        "| 时间 | 进度 | 步骤 | 日志内容 |",
        "| --- | --- | --- | --- |",
    ]
    for lg in run.get("logs") or []:
        ts = str(lg.get("ts") or "").replace("T", " ")
        pct = f"{lg.get('pct')}%" if lg.get("pct") is not None else "--"
        lines.append(
            f"| {_esc_cell(ts)} | {pct} | {_esc_cell(lg.get('label') or lg.get('step'))} | {_esc_cell(lg.get('message'))} |"
        )
    if run.get("error_message"):
        lines.extend(["", "## 报错信息", "", f"> {run['error_message']}", ""])
    if run.get("error_traceback"):
        lines.extend(["### 异常堆栈", "", "```text", str(run["error_traceback"]).strip(), "```", ""])

    filename = _safe_filename(f"{stock_name}_{symbol}_run_{run_id}_log") + ".md"
    return filename, "\n".join(lines).strip() + "\n"
