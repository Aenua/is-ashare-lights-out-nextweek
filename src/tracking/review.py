"""Weekend objective review, benchmark alpha, path-dependency audit, and anti-overfitting memory loop."""

from __future__ import annotations

import asyncio
import json
import math
import re
from datetime import date, datetime, timedelta, timezone
from typing import Any

from src.data.kline import (
    compute_window_performance_from_bars,
    enrich_bars_turnover,
    fetch_tx_kline_async,
)
from src.data.market_intel import (
    fetch_stock_announcements,
    fetch_stock_news,
)
from src.db import Database, expire_stale_memories_in_conn, now_iso
from src.debate.engine import get_prediction_detail
from src.llm.clients import (
    GeminiClient,
    _match_grounding_url,
    build_clients_from_settings,
    extract_json_object,
)

CN_TZ = timezone(timedelta(hours=8))

_WEEKLY_REVIEW_JSON_BODY = """{
  "bull_score": 0到100整数(V3架构下代表【立论架构师评分】；旧版代表多方评分),
  "bear_score": 0到100整数(V3架构下代表【压力测试官评分】；旧版代表空方评分),
  "judge_score": 0到100整数(V3架构下代表【贝叶斯终裁官评分】；旧版代表裁判评分),
  "review_markdown": "结构化中文复盘报告（Markdown，含：### 一、实盘与超额 Alpha 对照；### 二、周内路径与预案执行核验；### 三、立论与压测混淆矩阵/多空点评；### 四、核心驱动归因与改进）",
  "stress_audit": [
    {
      "pillar_id": "P1",
      "stress_verdict": "SURVIVED | WEAKENED | FALSIFIED",
      "outcome": "TRUE_SURVIVAL | TRUE_KILL | FALSE_KILL | MISSED_BLINDSPOT",
      "note": "32字内实盘检验点评（旧版无压测支柱时返回空数组[]）"
    }
  ],
  "web_verifications": [
    {
      "date": "YYYY-MM-DD",
      "title": "主模型联网核实的周内催化/政策/异动事实标题（未发起联网或无新增外部事实时返回空数组[]）",
      "snippet": "120字内纯硬事实摘要（含具体日期、主体与核心因果）",
      "site": "来源媒体或官方平台名",
      "domain": "来源网站主域名如 sseinfo.com / cls.cn（未知留空）"
    }
  ],
  "memory_audits": [
    {
      "id": 传入的existing_active_memories中的整数id(无旧记忆时返回空数组[]),
      "verdict": "VALIDATED | FALSIFIED | EXPIRED | IRRELEVANT",
      "reason": "25字内客观审计依据（如：本周再次验证止损需留足1.2倍ATR / 减持窗口已结束归档 / 本周实盘证伪该假设）"
    }
  ],
  "lessons": [
    {
      "lesson": "无方向性的盲区核查项或风控带宽校准（40~85字，严禁写某条件下必涨/必跌/必卖结论，须写成：核查项：推演该股时须交叉核对【具体指标/传导机制】，并在【支撑/仓位】上留足缓冲）",
      "category": "情绪周期 | 资金筹码 | 财报事件 | 板块联动 | 风险控制",
      "scope": "STOCK 或 GLOBAL（仅当对全市场通用时写 GLOBAL，否则写 STOCK）",
      "confidence_tier": "STRUCTURAL 或 OBSERVATION",
      "regime_tag": "通用 | 缩量震荡期 | 放量趋势期 | 财报窗口期 | 事件催化期",
      "ttl_days": 30或60(事件/财报窗口期写30，中长期机制核查写60)
    }
  ]
}"""

WEEKLY_REVIEW_SCHEMA_BLOCK = f"严格只输出一个合法 JSON 对象（不要在 JSON 外写多余解释）：\n{_WEEKLY_REVIEW_JSON_BODY}"

WEEKLY_REVIEW_GROUNDED_SCHEMA_BLOCK = (
    "输出格式要求（保留 Google Search 原文溯源链接）：\n"
    "若本次发起了 Google Search 联网查证，请先用 1~3 行极简自然语言简述检索核实到的核心事实与来源媒体（以便系统挂载原文溯源链接），"
    "随后换行在 ```json 代码块中输出以下合法 JSON 对象（未发起联网时可直接输出 JSON 代码块）：\n"
    f"```json\n{_WEEKLY_REVIEW_JSON_BODY}\n```"
)

WEEKLY_REVIEW_SYSTEM = f"""你是【A股量化投研复盘教练】。
本自然周交易已经结束，你将拿到完整的**开卷实盘档案**：
1. 本周初（v1）及周中历次更新（v2/v3…）的决策轨迹、多空一二轮论点与周中快检记录；
2. 本周真实的逐日 OHLCV 走势（`daily_price_tape`）、对标市场指数同期涨跌幅与**超额收益 Alpha**；
3. 机器确定性核算的：**个股 ATR 自适应方向/区间命中结果**（含 v1 初判 vs 终审版各自窗口对照）、**周内路径与止损/压力位触发核验（path_audit）**；
4. 系统已抓取的**本周内新增公告与个股资讯（intraweek_facts）**及精确周时间窗（`week_window`）；
5. 当前处于激活状态的**历史盲区核查清单（existing_active_memories）**。

请你做一次严守实证逻辑、不事后编故事的周末全轨迹复盘：
- **主模型自主联网求证（Google Search）**：当开启联网工具时，请结合 `daily_price_tape` 中的单日异动（如大涨大跌、显著跑赢或跑输对标指数日）及 `week_window` 精确自然周日期区间，若现有 `intraweek_facts` 公告/资讯不足以解释真实异动动因，或需核实本周发生的行业政策、大宗/运价变化、互动平台回复及市场传闻，请直接主动发起多轮 Google Search 定向查证（避开周初推演前的旧闻与软文），并将核实到的硬事实填入 `web_verifications`；
- **Alpha 与 Beta 剥离归因**：结合对标指数涨跌幅、已知周内公告与你自主联网查证到的新事实，区分本周涨跌究竟来自「大盘/板块系统性 Beta」、「周内突发新事件」，还是「周初多空预判的个股基本面/筹码逻辑兑现」；严禁无视周内新事件去强套周初旧论点！
- **实盘路径与预案可交易性核验**：重点结合 `path_audit` 检查周内高低点触发顺序——是否存在「周五收盘虽看对，但周中先跌破支撑位把持仓洗盘打止损」或「冲高触及压力位提供有效兑现窗口」的情况；
- **三态概率校准与压力测试官混淆矩阵审计（V3 推演专属 `stress_audit`）**：当 `prediction.architecture_ver == "stresstest_v3"` 时，结合 `popperian_calibration`（兑现分支 `realized_regime` 与 Brier 分）并逐一检验四支柱压测成色——压测预警成功避险标 `TRUE_KILL`（精准排雷）；压测过度保守误杀真实主线标 `FALSE_KILL`（过度防卫误杀）；支柱通过压测且实盘兑现标 `TRUE_SURVIVAL`（真金火炼）；支柱通过压测却实盘崩塌标 `MISSED_BLINDSPOT`（漏检暗礁）；
- **旧记忆反向证伪淘汰审计（`memory_audits`）**：逐条核查 `existing_active_memories` 在本周实盘中的表现——若本周实盘再次证明该核查项有效则标 `VALIDATED`（系统自动续期）；若本周实盘直接证伪了该经验标 `FALSIFIED`、或该事件/财报窗口已过不再适用标 `EXPIRED`（系统将自动淘汰停用！）；若本周未涉及该场景标 `IRRELEVANT`；
- **去方向结论化的盲区核查项提炼（`lessons`：0~2 条，宁缺毋滥！）**：
  - 严禁把单周偶然走势或日历巧合（如“周三冲高回落”“遇某均线必跌/必涨”）写成方向性结论，防止后续推演产生回音室偏见！
  - 若本周经验已可被 `existing_active_memories` 中的某条旧记忆覆盖（或仅为其子场景/同义改写），只须在 `memory_audits` 中将该旧记忆标为 `VALIDATED`，**严禁在 `lessons` 中重复新开语义近似的条款**（尤其是 `GLOBAL` 全局条款，全库最多只保留最核心的 5 条）！
  - 沉淀内容只允许写成**无方向性的《防漏查指标清单 / 止损带宽校准》**（将仅提供给裁判终审做防漏查核对，不进入首轮多空事实池）；若本周无新的结构性认知盲区，`lessons` **必须输出空数组 `[]`**！

{WEEKLY_REVIEW_SCHEMA_BLOCK}"""

_BARE_DOMAIN_RE = re.compile(r"^[a-z0-9-]+(?:\.[a-z0-9-]+)+$", re.IGNORECASE)
_PROCEDURAL_CATEGORIES = frozenset({"法律意见书", "会议资料", "通知", "股东大会会议资料"})


def _is_procedural_category(cat: str) -> bool:
    c = str(cat or "").strip()
    return any(p in c for p in _PROCEDURAL_CATEGORIES)


def _normalize_fact_core(text: str, stock_name: str = "", code: str = "") -> str:
    """Strip media tags, stock-name prefixes, and robo boilerplate to expose core event semantics."""
    s = str(text or "").strip()
    s = re.sub(r"^【[^】]{1,12}】", "", s).strip()
    s = re.sub(r"^(?:证券日报网讯|人民财讯|21财经|财联社)\s*\d{0,2}月?\d{1,2}日(?:讯|电)?[，,：:\s]*", "", s)
    for token in filter(None, [stock_name.strip(), code.strip()]):
        s = s.replace(token, "")
    s = re.sub(r"\(\d{6}\)|（\d{6}）", "", s)
    s = re.sub(r"(?:在互动平台表示|发布公告称|公告称)", "", s)
    return re.sub(r"[\s\W_]+", "", s.lower())


def _extract_numeric_tokens(text: str, code: str = "") -> frozenset[str]:
    """Extract normalized Arabic numbers (excluding the stock code) so distinct numerical disclosures never collide."""
    cleaned = re.sub(r"(?<=\d)[,，](?=\d)", "", str(text or ""))
    if code:
        cleaned = cleaned.replace(code.strip(), " ")
    return frozenset(re.findall(r"\d+(?:\.\d+)?", cleaned))


def _char_ngrams(norm_text: str, n: int = 4) -> set[str]:
    if len(norm_text) < n:
        return {norm_text} if norm_text else set()
    return {norm_text[i : i + n] for i in range(len(norm_text) - n + 1)}


def _is_near_duplicate_fact(
    title: str,
    snippet: str,
    seen_title_cores: set[str],
    seen_snip_grams: list[Any],
    stock_name: str = "",
    code: str = "",
) -> bool:
    """Collapse identical multi-media reposts without dropping templated disclosures that carry different numbers."""
    t_core = _normalize_fact_core(title, stock_name=stock_name, code=code)[:28]
    if not t_core:
        return True
    if t_core in seen_title_cores:
        return True

    s_nums = _extract_numeric_tokens(f"{title} {snippet}", code=code)
    s_core = _normalize_fact_core(snippet, stock_name=stock_name, code=code)[:110]
    s_grams = _char_ngrams(s_core, 4) if len(s_core) >= 14 else set()
    if len(s_grams) >= 6:
        for prev_entry in seen_snip_grams:
            if isinstance(prev_entry, tuple):
                prev_g, prev_nums = prev_entry
            else:
                prev_g, prev_nums = prev_entry, frozenset()
            # Deterministic numerical guard: different numbers (e.g. Nov 30 142,300 holders vs Dec 10 128,500 holders) are NEVER duplicates!
            if s_nums and prev_nums and s_nums != prev_nums:
                continue
            inter = len(s_grams & prev_g)
            union = len(s_grams | prev_g)
            if union > 0 and (inter / union) >= 0.50:
                return True

    seen_title_cores.add(t_core)
    if len(s_grams) >= 6:
        seen_snip_grams.append((s_grams, s_nums))
    return False


def build_weekly_review_system_prompt(
    prompt_overrides: dict[str, str] | None = None,
    use_google_search: bool = False,
    provider_id: str = "gemini",
) -> str:
    from src.prompts_registry import get_custom_instruction

    schema_blk = WEEKLY_REVIEW_GROUNDED_SCHEMA_BLOCK if use_google_search else WEEKLY_REVIEW_SCHEMA_BLOCK
    custom = get_custom_instruction("weekly_review", prompt_overrides)
    if not custom:
        base_p = WEEKLY_REVIEW_SYSTEM.replace(WEEKLY_REVIEW_SCHEMA_BLOCK, schema_blk) if use_google_search else WEEKLY_REVIEW_SYSTEM
    else:
        base_p = f"""【角色：A股量化投研复盘教练】
{custom}

{schema_blk}"""
    if use_google_search and (provider_id or "gemini").lower() != "gemini":
        base_p = base_p.replace("Google Search", "实时联网搜索工具")
    return base_p


def resolve_benchmark_for_symbol(symbol: str) -> tuple[str, str]:
    """Map an A-share stock code to its most representative market benchmark index."""
    s = str(symbol or "").strip().lower()
    if s.startswith(("sh", "sz", "bj")) and len(s) >= 8:
        s = s[2:]
    if s.startswith("688"):
        return "sh000688", "科创50"
    if s.startswith(("300", "301")):
        return "sz399006", "创业板指"
    if s.startswith("00"):
        return "sz399001", "深证成指"
    return "sh000001", "上证指数"


def extract_daily_atr_pct(
    pred: dict[str, Any],
    prev_bars: list[dict[str, Any]] | None = None,
) -> float | None:
    """Extract stock-specific daily ATR% from prediction data_packet or trailing daily bars."""
    dp = pred.get("data_packet") or {}
    tech = dp.get("technicals") or {}
    quote = dp.get("quote") or {}
    ws = dp.get("weekly_structure") or {}

    ref_px = 0.0
    for cand in (quote.get("price"), tech.get("last_close")):
        try:
            v = float(cand or 0)
            if v > 0:
                ref_px = v
                break
        except (TypeError, ValueError):
            pass

    try:
        atr14 = float(tech.get("atr14") or 0)
        if atr14 > 0 and ref_px > 0:
            return round((atr14 / ref_px) * 100.0, 3)
    except (TypeError, ValueError):
        pass

    try:
        wk_atr = float(ws.get("weekly_atr_est_pct") or 0)
        if wk_atr > 0:
            return round(wk_atr / math.sqrt(5.0), 3)
    except (TypeError, ValueError):
        pass

    if prev_bars and len(prev_bars) >= 5:
        tail = prev_bars[-15:]
        trs: list[float] = []
        for idx in range(1, len(tail)):
            pc = float(tail[idx - 1].get("close") or 0)
            hi = float(tail[idx].get("high") or 0)
            lo = float(tail[idx].get("low") or 0)
            if pc <= 0 or hi <= 0 or lo <= 0:
                continue
            tr = max(hi - lo, abs(hi - pc), abs(lo - pc))
            trs.append((tr / pc) * 100.0)
        if trs:
            return round(sum(trs) / len(trs), 3)

    return None


def compute_adaptive_hit_thresholds(
    daily_atr_pct: float | None,
    window_days: int | float = 5,
) -> dict[str, float]:
    """Scale noise floor and sideways band to the stock's own volatility and window length."""
    if daily_atr_pct is None or daily_atr_pct <= 0:
        return {
            "daily_atr_pct": 0.0,
            "window_sigma_pct": 0.0,
            "dir_threshold_pct": 0.30,
            "sideways_band_pct": 2.50,
        }
    t = max(0.5, min(5.0, float(window_days or 5)))
    sigma_t = float(daily_atr_pct) * math.sqrt(float(t))
    dir_th = round(max(0.30, min(1.25, 0.18 * sigma_t)), 2)
    sw_band = round(max(1.80, min(5.50, 0.65 * sigma_t)), 2)
    return {
        "daily_atr_pct": round(float(daily_atr_pct), 2),
        "window_sigma_pct": round(sigma_t, 2),
        "dir_threshold_pct": dir_th,
        "sideways_band_pct": sw_band,
    }


def evaluate_objective_hit(
    pred: dict[str, Any],
    actual_pct: float,
    *,
    benchmark_pct: float | None = None,
    daily_atr_pct: float | None = None,
    window_days: int | float = 5,
) -> tuple[int, int]:
    """Deterministically evaluate direction_hit (0/1) and range_hit (0/1) with ATR & Beta calibration."""
    low = pred.get("expected_low_pct")
    high = pred.get("expected_high_pct")
    if low is not None and high is not None:
        lo, hi = min(float(low), float(high)), max(float(low), float(high))
        range_hit = 1 if lo <= actual_pct <= hi else 0
    else:
        range_hit = 0

    th = compute_adaptive_hit_thresholds(daily_atr_pct, window_days=window_days)
    dir_th = th["dir_threshold_pct"]
    sw_band = th["sideways_band_pct"]
    alpha = (actual_pct - float(benchmark_pct)) if benchmark_pct is not None else None

    direction = str(pred.get("expected_direction") or "SIDEWAYS").upper()
    if direction == "UP":
        if benchmark_pct is not None and alpha is not None:
            # Strip fake bull hit when broad market surges >=3.5% but stock barely moves and lags badly
            if benchmark_pct >= 3.5 and actual_pct < max(dir_th, 0.8) and alpha <= -2.5:
                direction_hit = 0
            elif actual_pct > dir_th:
                direction_hit = 1
            # Recognize genuine strong alpha resilience during a broad market selloff (<=-2.0%)
            elif benchmark_pct <= -2.0 and alpha >= 2.0 and actual_pct >= -0.8:
                direction_hit = 1
            else:
                direction_hit = 0
        else:
            direction_hit = 1 if actual_pct > dir_th else 0
    elif direction == "DOWN":
        if benchmark_pct is not None and alpha is not None:
            if benchmark_pct <= -3.5 and actual_pct > -max(dir_th, 0.8) and alpha >= 2.5:
                direction_hit = 0
            elif actual_pct < -dir_th:
                direction_hit = 1
            elif benchmark_pct >= 2.0 and alpha <= -2.0 and actual_pct <= 0.8:
                direction_hit = 1
            else:
                direction_hit = 0
        else:
            direction_hit = 1 if actual_pct < -dir_th else 0
    else:
        # SIDEWAYS hits if return stays within stock's ATR sideways band OR lands inside Judge's calibrated band
        direction_hit = 1 if (abs(actual_pct) <= sw_band or range_hit == 1) else 0
    return direction_hit, range_hit


_REGIME_LABELS: dict[str, str] = {
    "BULL_BREAKOUT": "上行突破分支",
    "BASE_REGIME": "基准运行分支",
    "BEAR_BREAKDOWN": "下行破位分支",
}

_STRESS_OUTCOME_LABELS: dict[str, str] = {
    "TRUE_SURVIVAL": "真金火炼",
    "TRUE_KILL": "精准排雷",
    "FALSE_KILL": "过度防卫误杀",
    "MISSED_BLINDSPOT": "漏检暗礁",
}


def evaluate_popperian_calibration(
    pred: dict[str, Any],
    actual_pct: float,
) -> dict[str, Any] | None:
    """Deterministically evaluate 3-Regime branch realization, multi-class Brier score, and E[R] error for V3 predictions."""
    arb = pred.get("arbiter") if isinstance(pred.get("arbiter"), dict) and pred.get("arbiter") else (pred.get("judge_r2") or {})
    if not isinstance(arb, dict):
        return None
    scenarios = [s for s in (arb.get("scenarios") or []) if isinstance(s, dict)]
    if not scenarios:
        return None

    by_reg: dict[str, dict[str, Any]] = {}
    for s in scenarios:
        rk = str(s.get("regime") or "").strip().upper()
        if rk in _REGIME_LABELS:
            by_reg[rk] = s
    if "BASE_REGIME" not in by_reg:
        return None

    probs: dict[str, float] = {}
    total_p = 0.0
    for rk in ("BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN"):
        raw_p = float((by_reg.get(rk) or {}).get("probability_pct") or 0.0)
        probs[rk] = max(0.0, raw_p)
        total_p += probs[rk]
    if total_p <= 0:
        probs = {"BULL_BREAKOUT": 25.0, "BASE_REGIME": 50.0, "BEAR_BREAKDOWN": 25.0}
        total_p = 100.0
    norm_probs = {rk: probs[rk] / total_p for rk in probs}

    base_s = by_reg["BASE_REGIME"]
    b_down = float(base_s.get("low_pct") if base_s.get("low_pct") is not None else (pred.get("expected_low_pct") or -1.5))
    b_up = float(base_s.get("high_pct") if base_s.get("high_pct") is not None else (pred.get("expected_high_pct") or 1.5))
    if b_down > b_up:
        b_down, b_up = b_up, b_down

    if actual_pct > b_up:
        realized = "BULL_BREAKOUT"
    elif actual_pct < b_down:
        realized = "BEAR_BREAKDOWN"
    else:
        realized = "BASE_REGIME"

    brier = sum((norm_probs[rk] - (1.0 if rk == realized else 0.0)) ** 2 for rk in ("BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN"))
    top_pred = max(norm_probs, key=lambda k: norm_probs[k])
    realized_prob_pct = round(norm_probs[realized] * 100.0, 1)

    if realized == top_pred or realized_prob_pct >= 45.0:
        cal_tag = "HIGH_PROB_HIT"
        cal_lbl = "主剧本精准兑现"
    elif realized_prob_pct >= 20.0:
        cal_tag = "SECONDARY_REGIME_MATERIALIZED"
        cal_lbl = "备选分支兑现"
    else:
        cal_tag = "TAIL_SURPRISE"
        cal_lbl = "低概率尾部意外"

    payoff = arb.get("payoff_ledger") if isinstance(arb.get("payoff_ledger"), dict) else {}
    er_raw = payoff.get("expected_return_pct")
    er_pct = round(float(er_raw), 2) if er_raw is not None else None
    er_err = round(float(actual_pct) - er_pct, 2) if er_pct is not None else None

    return {
        "realized_regime": realized,
        "realized_regime_label": _REGIME_LABELS[realized],
        "realized_branch_prob_pct": realized_prob_pct,
        "top_predicted_regime": top_pred,
        "top_predicted_prob_pct": round(norm_probs[top_pred] * 100.0, 1),
        "boundary_down_pct": round(b_down, 2),
        "boundary_up_pct": round(b_up, 2),
        "brier_score": round(brier, 4),
        "calibration_tag": cal_tag,
        "calibration_label": cal_lbl,
        "expected_return_pct": er_pct,
        "er_error_pct": er_err,
    }


def evaluate_path_execution(
    pred: dict[str, Any],
    window_bars: list[dict[str, Any]],
    base_close: float | None,
) -> dict[str, Any]:
    """Audit intra-week price path against support/resistance playbooks to catch stop-loss whipsaws."""
    if not window_bars or not base_close or base_close <= 0:
        return {
            "code": "NO_BARS",
            "label": "逐日路径未载入",
            "summary": "无逐日 K 线明细，仅按期末收盘点对点核验",
            "stop_whipsaw_risk": False,
        }

    sup = float(pred["support_price"]) if pred.get("support_price") is not None else None
    res = float(pred["resistance_price"]) if pred.get("resistance_price") is not None else None
    direction = str(pred.get("expected_direction") or "SIDEWAYS").upper()

    high_bar = max(window_bars, key=lambda b: float(b.get("high") or 0))
    low_bar = min(window_bars, key=lambda b: float(b.get("low") or 1e12))
    max_high = float(high_bar["high"])
    min_low = float(low_bar["low"])
    final_close = float(window_bars[-1]["close"])

    max_runup_pct = round(((max_high - base_close) / base_close) * 100.0, 2)
    max_drawdown_pct = round(((min_low - base_close) / base_close) * 100.0, 2)

    first_break_sup_date = ""
    close_broke_sup = False
    first_touch_res_date = ""
    for idx, b in enumerate(window_bars):
        b_low = float(b.get("low") or 0)
        b_high = float(b.get("high") or 0)
        b_close = float(b.get("close") or 0)
        b_date = str(b.get("date") or f"D{idx + 1}")
        if sup and sup > 0:
            if not first_break_sup_date and b_low < sup:
                first_break_sup_date = b_date
            if b_close < sup:
                close_broke_sup = True
        if res and res > 0 and not first_touch_res_date and b_high >= res:
            first_touch_res_date = b_date

    sup_breach_pct = round(((min_low - sup) / sup) * 100.0, 2) if (sup and sup > 0 and min_low < sup) else 0.0
    recovered_above_sup = bool(sup and final_close >= sup)

    # Detect classic stop-loss whipsaw: bullish/sideways plan pierced support meaningfully (>0.8% or close < sup)
    # before rebounding above support by Friday close.
    whipsaw = bool(
        direction in {"UP", "SIDEWAYS"}
        and first_break_sup_date
        and (sup_breach_pct <= -0.8 or close_broke_sup)
        and recovered_above_sup
    )

    if whipsaw:
        code = "STOPPED_OUT_WHIPSAW"
        label = "先破支撑后拉回 · 洗盘打损警示"
        summary = (
            f"{first_break_sup_date} 盘中最低下探 ¥{min_low:.2f}（跌穿支撑位 ¥{sup:.2f} 达 {sup_breach_pct:.2f}%），"
            f"随后反抽收于 ¥{final_close:.2f}；期末价格虽回升，但实盘按破位止损纪律易被中途震出局，支撑安全垫偏窄。"
        )
    elif first_break_sup_date and sup and final_close < sup:
        code = "SUPPORT_BROKEN"
        label = "跌破支撑位 · 风控防线触发"
        summary = (
            f"{first_break_sup_date} 失守支撑位 ¥{sup:.2f}，周内最低 ¥{min_low:.2f}（最大回撤 {max_drawdown_pct:+.2f}%），"
            f"收官 ¥{final_close:.2f} 未能收复支撑，破位防守预案被实质触发。"
        )
    elif first_touch_res_date and res and final_close >= res:
        code = "RESISTANCE_BREAKOUT"
        label = "突破压力位并站稳"
        summary = (
            f"{first_touch_res_date} 触及压力位 ¥{res:.2f}，周内最高 ¥{max_high:.2f}（最大上冲 {max_runup_pct:+.2f}%），"
            f"收官 ¥{final_close:.2f} 站稳压力位上方。"
        )
    elif first_touch_res_date and res and final_close < res:
        code = "RESISTANCE_REJECTED"
        label = "冲高触压回落 · 兑现窗口有效"
        summary = (
            f"{first_touch_res_date} 上探触及压力位 ¥{res:.2f}（最高 ¥{max_high:.2f}，上冲 {max_runup_pct:+.2f}%），"
            f"其后回落收于 ¥{final_close:.2f}，压力位高抛兑现预案有效。"
        )
    elif sup and sup > 0 and min_low >= sup and ((min_low - sup) / sup) <= 0.015:
        code = "SUPPORT_HELD"
        label = "回踩支撑有效承接"
        summary = (
            f"{low_bar.get('date')} 最低回踩 ¥{min_low:.2f}，在预设支撑位 ¥{sup:.2f} 上方获有效承接，收于 ¥{final_close:.2f}。"
        )
    elif sup and sup > 0 and min_low < sup and recovered_above_sup:
        code = "SUPPORT_HELD"
        label = "日内微幅刺穿支撑 · 收盘有效收回"
        summary = (
            f"{first_break_sup_date or low_bar.get('date')} 盘中微幅刺穿支撑位 ¥{sup:.2f}（最低 ¥{min_low:.2f}，偏离 {sup_breach_pct:+.2f}%），"
            f"未达破位止损阈值且收盘有效收回至 ¥{final_close:.2f}。"
        )
    else:
        code = "CLEAN_CORRIDOR"
        label = "预设走廊内平稳运行"
        corridor_txt = (
            f"[¥{sup:.2f}, ¥{res:.2f}]" if (sup and res) else "预期波动走廊"
        )
        summary = (
            f"全周高低点 ¥{min_low:.2f} ~ ¥{max_high:.2f}（上冲 {max_runup_pct:+.2f}% / 回撤 {max_drawdown_pct:+.2f}%）"
            f"全程处于 {corridor_txt} 内，未触发破位止损。"
        )

    return {
        "code": code,
        "label": label,
        "summary": summary,
        "stop_whipsaw_risk": whipsaw,
        "max_runup_pct": max_runup_pct,
        "max_runup_date": str(high_bar.get("date") or ""),
        "max_drawdown_pct": max_drawdown_pct,
        "max_drawdown_date": str(low_bar.get("date") or ""),
        "first_break_support_date": first_break_sup_date,
        "support_breach_pct": sup_breach_pct,
        "first_touch_resistance_date": first_touch_res_date,
    }


def classify_revision_value_add(
    has_revisions: bool,
    v1_dir_hit: int,
    v1_rng_hit: int,
    final_dir_hit: int,
    final_rng_hit: int,
) -> dict[str, Any]:
    """Quantify whether midweek revisions genuinely improved accuracy over the initial v1 thesis."""
    if not has_revisions:
        return {"code": "SINGLE_V1", "label": "单版初判到底", "net_gain": 0}

    v1_pts = int(bool(v1_dir_hit)) * 2 + int(bool(v1_rng_hit))
    final_pts = int(bool(final_dir_hit)) * 2 + int(bool(final_rng_hit))
    if final_pts > v1_pts:
        return {"code": "POSITIVE_FIX", "label": "周中及时纠偏（正向增益）", "net_gain": 1}
    if final_pts < v1_pts:
        return {"code": "NEGATIVE_NOISE", "label": "周中改判负优化（被盘中噪音带偏）", "net_gain": -1}
    if final_dir_hit:
        return {"code": "MAINTAINED_HIT", "label": "周中更新维持正确方向", "net_gain": 0}
    return {"code": "STILL_MISSED", "label": "周中修正仍未命中", "net_gain": 0}


async def collect_intraweek_facts(
    code: str,
    name: str,
    after_date: str,
    until_date: str | None,
    search_client: Any = None,
    run_web_search: bool = True,
) -> list[dict[str, Any]]:
    """Fetch objective intra-week announcements, stock news, and optional fallback web catalysts."""
    tasks: list[Any] = [
        fetch_stock_announcements(code, limit=12),
        fetch_stock_news(code, name=name, limit=12),
    ]
    do_web = bool(run_web_search and search_client is not None and getattr(search_client, "enabled", False))
    if do_web:
        span = f"{after_date}~{until_date}" if (after_date and until_date) else (until_date or after_date or "")[:10]
        q = f"{name} {code} {span} 本周公告 盘中异动 行业催化".strip()

        async def _call_fallback_web() -> list[dict[str, Any]]:
            try:
                return await search_client.search(
                    q, count=5, freshness="oneWeek", timeout=120.0, after_date=after_date, until_date=until_date or ""
                )
            except TypeError:
                return await search_client.search(q, count=5, freshness="oneWeek")

        tasks.append(_call_fallback_web())

    results = await asyncio.gather(*tasks, return_exceptions=True)
    ann_res = results[0] if len(results) > 0 and isinstance(results[0], dict) else {}
    news_res = results[1] if len(results) > 1 and isinstance(results[1], dict) else {}
    web_res = results[2] if len(results) > 2 and isinstance(results[2], list) else []

    facts: list[dict[str, Any]] = []
    seen_title_cores: set[str] = set()
    seen_snip_grams: list[set[str]] = []

    def _norm_iso_date(dt_str: str) -> str:
        raw = str(dt_str or "").strip()
        if not raw:
            return ""
        m = re.search(r"(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})", raw)
        if not m:
            return ""
        return f"{int(m.group(1)):04d}-{int(m.group(2)):02d}-{int(m.group(3)):02d}"

    def _in_week(dt_str: str) -> bool:
        d = _norm_iso_date(dt_str)
        if not d:
            return True
        if after_date and d <= after_date:
            return False
        if until_date and d > until_date:
            return False
        return True

    def _push(kind: str, title: str, snippet: str, dt_s: str, url: str = "", source: str = "", risk: bool = False) -> bool:
        t = str(title or "").strip()
        s = str(snippet or "").strip()
        if not t:
            return False
        if _is_near_duplicate_fact(
            t,
            "" if kind == "公司公告" else s,
            seen_title_cores,
            seen_snip_grams,
            stock_name=name,
            code=code,
        ):
            return False
        facts.append(
            {
                "kind": kind,
                "title": t,
                "snippet": s[:220],
                "date": str(dt_s or "").strip()[:16],
                "url": str(url or "").strip(),
                "source": str(source or kind).strip(),
                "is_risk_flag": bool(risk),
            }
        )
        return True

    # Separate quota for announcements (max 4 items, sorting structured exchange categories rather than title regexes)
    in_week_anns = [
        a for a in (ann_res.get("items") or []) if isinstance(a, dict) and _in_week(str(a.get("date") or "")[:10])
    ]
    in_week_anns.sort(key=lambda a: (1 if _is_procedural_category(a.get("category") or "") else 0))
    ann_added = 0
    for a in in_week_anns:
        a_title = str(a.get("title") or "")
        a_cat = str(a.get("category") or "")
        if _is_procedural_category(a_cat) and ann_added >= 2:
            continue
        if ann_added >= 4:
            continue
        dt_s = str(a.get("date") or "")[:10]
        if _push(
            "公司公告",
            a_title,
            a_cat or "交易所正式披露公告",
            dt_s,
            source="东方财富公告",
            risk=bool(a.get("is_risk_flag")),
        ):
            ann_added += 1

    # Independent quota for stock news (up to 6 distinct items; semantic attribution handled directly by weekly_review LLM)
    news_added = 0
    for n in (news_res.get("items") or []):
        dt_s = str(n.get("date") or n.get("time") or "")
        n_title = str(n.get("title") or "")
        n_snip = str(n.get("content") or n.get("snippet") or "")
        if _in_week(dt_s):
            if _push(
                "周内资讯",
                n_title,
                n_snip,
                dt_s,
                url=n.get("url") or "",
                source=n.get("media") or n.get("source") or "个股资讯",
            ):
                news_added += 1
                if news_added >= 6:
                    break

    web_added = 0
    for w in web_res:
        if not isinstance(w, dict):
            continue
        w_dt = str(w.get("date") or "")
        w_title = str(w.get("title") or "")
        w_snip = str(w.get("snippet") or "")
        if not _in_week(w_dt):
            continue
        if _push(
            "联网核验",
            w_title,
            w_snip,
            w_dt,
            url=w.get("url") or "",
            source=w.get("site") or "联网检索",
        ):
            web_added += 1
            if web_added >= 5:
                break

    return facts


def _extract_intraday_session_date(pred: dict[str, Any]) -> str | None:
    """Return Beijing `YYYY-MM-DD` if `pred` was generated on a weekday during `09:30 <= t < 15:00`."""
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    ts_candidates = [
        str(time_ctx.get("generated_at") or "").strip(),
        str(dp.get("as_of") or "").strip(),
        str(pred.get("created_at") or "").strip(),
    ]
    for raw in ts_candidates:
        if not raw:
            continue
        try:
            dt = datetime.fromisoformat(raw.replace(" ", "T").replace("Z", "+00:00"))
            if dt.tzinfo is not None:
                dt = dt.astimezone(CN_TZ)
            mins = dt.hour * 60 + dt.minute
            if dt.weekday() < 5 and (9 * 60 + 30) <= mins < (15 * 60):
                return dt.date().isoformat()
            return None
        except ValueError:
            continue
    return None


def resolve_intraday_generation_info(pred: dict[str, Any]) -> tuple[float, str] | None:
    """Return `(snapshot_price, session_date_iso)` if `pred` was generated mid-session (09:30~15:00 weekday)."""
    session_date = _extract_intraday_session_date(pred)
    if not session_date:
        return None
    dp = pred.get("data_packet") or {}
    quote = dp.get("quote") or {}
    try:
        snap_price = float(quote.get("price") or 0)
    except (TypeError, ValueError):
        snap_price = 0.0
    if snap_price <= 0:
        return None
    return snap_price, session_date


def sanitize_bars_for_intraday_pred(
    window_bars: list[dict[str, Any]],
    pred: dict[str, Any],
) -> list[dict[str, Any]]:
    """Strip pre-prediction morning extremes from day-0 daily bar when `pred` was generated mid-session."""
    if not window_bars:
        return window_bars
    info = resolve_intraday_generation_info(pred)
    if not info:
        return window_bars
    snap_price, gen_date = info
    b0 = window_bars[0]
    if str(b0.get("date") or "")[:10] != gen_date:
        return window_bars
    b0_close = float(b0.get("close") or snap_price)
    cleaned_b0 = {
        **b0,
        "open": snap_price,
        "high": max(snap_price, b0_close),
        "low": min(snap_price, b0_close),
    }
    return [cleaned_b0, *window_bars[1:]]


def _enrich_daily_bars_change_and_turnover(
    bars: list[dict[str, Any]],
    *preds: dict[str, Any],
) -> None:
    """Populate missing `change_pct` and `turnover_pct` in-place when K-line falls back to Tencent/Sina."""
    if not bars:
        return
    for idx in range(1, len(bars)):
        if bars[idx].get("change_pct") is None:
            try:
                prev_c = float(bars[idx - 1].get("close") or 0)
                curr_c = float(bars[idx].get("close") or 0)
                if prev_c > 0 and curr_c > 0:
                    bars[idx]["change_pct"] = round(((curr_c - prev_c) / prev_c) * 100.0, 2)
            except (TypeError, ValueError):
                pass

    circ_mv_yi: float | None = None
    ref_price: float | None = None
    for p in preds:
        dp = (p or {}).get("data_packet") or {}
        q = dp.get("quote") or {}
        try:
            mv = float(q.get("circ_mv_yi") or 0)
            px = float(q.get("price") or q.get("pre_close") or 0)
            if mv > 0 and px > 0:
                circ_mv_yi, ref_price = mv, px
                break
        except (TypeError, ValueError):
            continue
    enrich_bars_turnover(bars, circ_mv_yi=circ_mv_yi, ref_price=ref_price)


def resolve_review_after_date(pred: dict[str, Any]) -> str:
    """Resolve exact `after_date` so pre-open AND mid-session (09:30~15:00) predictions include that day's close."""
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    start_date = str(time_ctx.get("start_date") or "").strip()[:10]
    intraday_date = _extract_intraday_session_date(pred)
    latest_close = str(time_ctx.get("latest_close_date") or "").strip()
    if len(latest_close) >= 10:
        lc_iso = latest_close[:10]
        # During trading hours (09:30~15:00), Tencent K-line already emits today's partial bar (`latest_close == start_date`).
        # Rolling `after_date` to `start_date - 1` ensures today's afternoon close is included in `(after_date, until_date]`!
        if len(start_date) == 10 and lc_iso >= start_date:
            try:
                return (date.fromisoformat(start_date) - timedelta(days=1)).isoformat()
            except ValueError:
                pass
        if intraday_date and lc_iso >= intraday_date:
            try:
                return (date.fromisoformat(intraday_date) - timedelta(days=1)).isoformat()
            except ValueError:
                pass
        return lc_iso

    tech_date = str((dp.get("technicals") or {}).get("as_of_date") or "").strip()
    if len(tech_date) >= 10:
        td_iso = tech_date[:10]
        anchor_same_day = start_date if (len(start_date) == 10 and td_iso >= start_date) else (
            intraday_date if (intraday_date and td_iso >= intraday_date) else ""
        )
        if anchor_same_day:
            try:
                return (date.fromisoformat(anchor_same_day) - timedelta(days=1)).isoformat()
            except ValueError:
                pass
        return td_iso

    created_raw = str(pred.get("created_at") or "").strip()
    try:
        dt = datetime.fromisoformat(created_raw.replace(" ", "T").replace("Z", "+00:00"))
        if dt.tzinfo is not None:
            dt = dt.astimezone(CN_TZ)
        # Pre-open (<09:30) and mid-session (<15:00) weekday predictions target THAT day's session close -> roll back 1 day
        if dt.weekday() < 5 and (dt.hour * 60 + dt.minute) < (15 * 60):
            return (dt.date() - timedelta(days=1)).isoformat()
        return dt.date().isoformat()
    except ValueError:
        return created_raw[:10]


def resolve_review_week_end_date(pred: dict[str, Any]) -> str | None:
    """Resolve the natural-week Friday `end_date` (YYYY-MM-DD) for bounding K-lines and close checks."""
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    end_raw = str(time_ctx.get("end_date") or "").strip()
    if len(end_raw) >= 10:
        try:
            date.fromisoformat(end_raw[:10])
            return end_raw[:10]
        except ValueError:
            pass

    wk_text = str(pred.get("iso_week") or pred.get("week_label") or "").strip()
    m = re.search(r"(\d{4})-W(\d{1,2})", wk_text, re.IGNORECASE)
    if m:
        try:
            return date.fromisocalendar(int(m.group(1)), int(m.group(2)), 5).isoformat()
        except ValueError:
            pass

    after_str = resolve_review_after_date(pred)
    if len(after_str) >= 10:
        try:
            ad = date.fromisoformat(after_str[:10])
            next_d = ad + timedelta(days=1)
            while next_d.weekday() >= 5:
                next_d += timedelta(days=1)
            return (next_d + timedelta(days=4 - next_d.weekday())).isoformat()
        except ValueError:
            pass
    return None


def resolve_intraday_anchor_price(pred: dict[str, Any]) -> float | None:
    """If a prediction was generated mid-session (09:30~15:00 on a weekday), use its live snapshot price as base."""
    info = resolve_intraday_generation_info(pred)
    return info[0] if info else None


def ensure_natural_week_closed(week_end_date: str | None, now_dt: datetime | None = None) -> None:
    """Block premature final weekend review before Friday 15:00 Beijing market close."""
    if not week_end_date:
        return
    try:
        end_d = date.fromisoformat(week_end_date[:10])
    except ValueError:
        return

    now_cn = now_dt or datetime.now(CN_TZ)
    if now_cn.tzinfo is not None:
        now_cn = now_cn.astimezone(CN_TZ)

    if now_cn.date() < end_d:
        raise ValueError(
            f"本周交易尚未结束（收官日 {end_d.isoformat()}），请于周五 15:00 收盘后再执行周末复盘；盘中跟踪请使用「周中快检」"
        )
    if now_cn.date() == end_d and (now_cn.hour * 60 + now_cn.minute) < (15 * 60):
        raise ValueError(
            f"今日（{end_d.isoformat()}）尚未收盘，请于 15:00 收盘后再执行周末复盘；盘中跟踪请使用「周中快检」"
        )


def _compute_ttl_expiry_date(ref_date_str: str | None, ttl_days: int) -> str:
    base_str = (ref_date_str or datetime.now(CN_TZ).strftime("%Y-%m-%d"))[:10]
    try:
        base_d = date.fromisoformat(base_str)
    except ValueError:
        base_d = datetime.now(CN_TZ).date()
    clamped = max(14, min(120, int(ttl_days or 60)))
    return (base_d + timedelta(days=clamped)).isoformat()


def _normalize_and_filter_lessons(raw_lessons: Any, ref_date_str: str | None = None) -> list[dict[str, Any]]:
    """Sanitize LLM checklist items, cap at 2, compute TTL expiry, and quarantine directional/calendar dogma."""
    if not isinstance(raw_lessons, list):
        return []
    valid_regimes = {"通用", "缩量震荡期", "放量趋势期", "财报窗口期", "事件催化期"}
    curated: list[dict[str, Any]] = []
    seen_norms: set[str] = set()
    for item in raw_lessons:
        if not isinstance(item, dict):
            continue
        txt = str(item.get("lesson") or "").strip()
        if len(txt) < 8:
            continue
        norm = re.sub(r"[\s\W_]+", "", txt.lower())[:28]
        if norm in seen_norms:
            continue
        seen_norms.add(norm)

        scope = "GLOBAL" if str(item.get("scope") or "STOCK").strip().upper() == "GLOBAL" else "STOCK"
        category = str(item.get("category") or "GENERAL").strip() or "GENERAL"
        tier_raw = str(item.get("confidence_tier") or "STRUCTURAL").strip().upper()
        tier = "OBSERVATION" if tier_raw == "OBSERVATION" else "STRUCTURAL"
        regime = str(item.get("regime_tag") or "通用").strip()
        if regime not in valid_regimes:
            regime = "通用"

        default_ttl = 30 if regime in {"财报窗口期", "事件催化期"} else 60
        try:
            ttl_days = int(item.get("ttl_days") or default_ttl)
        except (TypeError, ValueError):
            ttl_days = default_ttl

        curated.append(
            {
                "lesson": txt,
                "category": category,
                "scope": scope,
                "confidence_tier": tier,
                "regime_tag": regime,
                "ttl_days": max(14, min(120, ttl_days)),
                "expires_at": _compute_ttl_expiry_date(ref_date_str, ttl_days),
            }
        )
        if len(curated) >= 2:
            break
    return curated


async def run_weekly_review(
    db: Database,
    prediction_id: int,
    actual_override: dict[str, Any] | None = None,
    gemini_client: GeminiClient | None = None,
    search_client: Any = None,
    now_dt: datetime | None = None,
    skip_fact_fetch: bool = False,
) -> dict[str, Any]:
    """Run ONE unified weekend review across the entire natural-week dossier with Alpha, ATR, Path, and Fact grounding."""
    clicked_pred = get_prediction_detail(db, prediction_id)
    code = clicked_pred["symbol"]
    name = clicked_pred["stock_name"]
    versions = clicked_pred.get("versions") or []
    dossier_ids = [int(v["id"]) for v in versions] or [prediction_id]

    full_versions = [
        clicked_pred if vid == prediction_id else get_prediction_detail(db, vid)
        for vid in dossier_ids
    ]
    v1_pred = full_versions[0]
    final_pred = full_versions[-1]
    anchor_pred_id = int(final_pred["id"])

    from src.prompts_registry import parse_prompt_overrides

    all_settings = db.get_all_settings()
    prompt_overrides = parse_prompt_overrides(all_settings)
    search_provider_name = (all_settings.get("search_provider") or "gemini_search").strip().lower()
    from src.debate.engine import TokenTracker

    tracker = TokenTracker(search_provider=search_provider_name)
    if gemini_client is None:
        gemini_client, _, built_search = build_clients_from_settings(all_settings)
        if search_client is None:
            search_client = built_search

    v1_time_ctx = (v1_pred.get("data_packet") or {}).get("time_ctx") or {}
    target_days = int(v1_time_ctx.get("remaining_trading_days") or 5)
    week_end_date = resolve_review_week_end_date(v1_pred)
    review_after_date = resolve_review_after_date(v1_pred)
    bench_code, bench_name = resolve_benchmark_for_symbol(code)

    use_main_google_search = (
        bool(isinstance(gemini_client, GeminiClient) or getattr(gemini_client, "supports_native_search", False))
        and bool(getattr(gemini_client, "enable_search", False))
        and not skip_fact_fetch
        and actual_override is None
    )
    is_native_llm_search = search_provider_name == "gemini_search" or search_provider_name == "native_search" or search_provider_name.endswith("_search")
    use_fallback_pre_search = (
        not skip_fact_fetch
        and search_client is not None
        and getattr(search_client, "enabled", False)
        and (not use_main_google_search or not is_native_llm_search)
    )
    all_bars: list[dict[str, Any]] | None = None
    bench_bars: list[dict[str, Any]] | None = None
    intraweek_facts: list[dict[str, Any]] = []
    benchmark_pct: float | None = None

    if actual_override is not None:
        actual = {
            "status": "ok",
            "actual_open": float(actual_override["actual_open"]),
            "actual_close": float(actual_override["actual_close"]),
            "actual_high": float(actual_override["actual_high"]),
            "actual_low": float(actual_override["actual_low"]),
            "actual_pct": float(actual_override["actual_pct"]),
            "trading_days": int(actual_override.get("trading_days", target_days)),
            "base_close": float(actual_override.get("base_close") or actual_override["actual_open"]),
            "bars": actual_override.get("bars") or [],
        }
        if actual_override.get("benchmark_pct") is not None:
            benchmark_pct = float(actual_override["benchmark_pct"])
    else:
        ensure_natural_week_closed(week_end_date, now_dt=now_dt)
        fetch_coros: list[Any] = [
            fetch_tx_kline_async(code, period="day", count=60, adjust="qfq"),
            fetch_tx_kline_async(bench_code, period="day", count=60, adjust="none"),
        ]
        if not skip_fact_fetch:
            fetch_coros.append(
                collect_intraweek_facts(
                    code=code,
                    name=name,
                    after_date=review_after_date,
                    until_date=week_end_date,
                    search_client=search_client,
                    run_web_search=use_fallback_pre_search,
                )
            )
        gathered = await asyncio.gather(*fetch_coros, return_exceptions=True)
        kline_res = gathered[0] if isinstance(gathered[0], dict) else {"status": "failed"}
        if kline_res.get("status") != "ok":
            raise ValueError(kline_res.get("error") or "无法获取本周真实 K 线行情")
        all_bars = kline_res["bars"]
        _enrich_daily_bars_change_and_turnover(all_bars, final_pred, v1_pred)

        bench_res = gathered[1] if len(gathered) > 1 and isinstance(gathered[1], dict) else {"status": "failed"}
        if bench_res.get("status") == "ok" and bench_res.get("bars"):
            bench_bars = bench_res["bars"]

        if len(gathered) > 2 and isinstance(gathered[2], list):
            intraweek_facts = gathered[2]
        if use_fallback_pre_search:
            if hasattr(search_client, "drain_responses"):
                for sr in search_client.drain_responses():
                    tracker.add("review_web_search", sr)
                    billed = (
                        int(getattr(sr, "web_search_requests", 0) or 0)
                        if (sr.prompt_tokens > 0 or getattr(sr, "web_search_requests", 0))
                        else 1
                    )
                    if billed > 0:
                        tracker.add_search(billed, provider=getattr(search_client, "search_provider_id", "gemini_search"))
            elif len(gathered) > 2 and isinstance(gathered[2], list):
                tracker.add_search(1, provider=search_provider_name)

        actual = compute_window_performance_from_bars(
            all_bars,
            after_date=review_after_date,
            until_date=week_end_date,
            max_trading_days=max(1, min(5, target_days)),
            anchor_price=resolve_intraday_anchor_price(v1_pred),
        )
        if actual.get("status") != "ok":
            raise ValueError(actual.get("error") or "无法获取本周真实 K 线行情")

        if bench_bars:
            bench_perf = compute_window_performance_from_bars(
                bench_bars,
                after_date=review_after_date,
                until_date=week_end_date,
                max_trading_days=max(1, min(5, target_days)),
            )
            if bench_perf.get("status") == "ok":
                benchmark_pct = float(bench_perf["actual_pct"])

    alpha_pct = round(float(actual["actual_pct"]) - benchmark_pct, 2) if benchmark_pct is not None else None
    prev_bars_for_atr = [b for b in (all_bars or []) if b["date"] <= review_after_date]
    daily_atr_pct = extract_daily_atr_pct(v1_pred, prev_bars=prev_bars_for_atr)
    week_thresholds = compute_adaptive_hit_thresholds(daily_atr_pct, window_days=int(actual.get("trading_days") or target_days))

    # Evaluate each version against ITS OWN remaining-week window, ATR volatility scale, and matching benchmark window
    per_version_eval: dict[int, dict[str, Any]] = {}
    for vk in full_versions:
        vid = int(vk["id"])
        vk_tc = (vk.get("data_packet") or {}).get("time_ctx") or {}
        vk_days = max(1, min(5, int(vk_tc.get("remaining_trading_days") or target_days)))
        vk_after = resolve_review_after_date(vk)
        vk_bench_pct = benchmark_pct
        vk_bars: list[dict[str, Any]] = actual.get("bars") or []

        vk_intraday = resolve_intraday_generation_info(vk)
        if all_bars is not None:
            vk_perf = compute_window_performance_from_bars(
                all_bars,
                after_date=vk_after,
                until_date=week_end_date,
                max_trading_days=vk_days,
                anchor_price=vk_intraday[0] if vk_intraday else None,
            )
            if vk_perf.get("status") == "ok":
                vk_pct = float(vk_perf["actual_pct"])
                vk_base = vk_perf.get("base_close")
                vk_bars = vk_perf.get("bars") or []
                vk_days_real: int | float = int(vk_perf.get("trading_days") or vk_days)
                if vk_intraday and vk_bars and str(vk_bars[0].get("date") or "")[:10] == vk_intraday[1]:
                    vk_days_real = max(0.5, float(vk_days_real) - 0.5)
            else:
                vk_pct = float(actual["actual_pct"])
                vk_base = actual.get("base_close")
                vk_days_real = int(actual.get("trading_days") or vk_days)

            if bench_bars:
                b_perf_k = compute_window_performance_from_bars(
                    bench_bars,
                    after_date=vk_after,
                    until_date=week_end_date,
                    max_trading_days=vk_days,
                )
                if b_perf_k.get("status") == "ok":
                    vk_bench_pct = float(b_perf_k["actual_pct"])
        else:
            vk_pct = float(actual["actual_pct"])
            vk_base = actual.get("base_close")
            vk_days_real = int(actual.get("trading_days") or vk_days)

        vk_atr = extract_daily_atr_pct(vk, prev_bars=prev_bars_for_atr) or daily_atr_pct
        d_hit, r_hit = evaluate_objective_hit(
            vk,
            vk_pct,
            benchmark_pct=vk_bench_pct,
            daily_atr_pct=vk_atr,
            window_days=vk_days_real,
        )
        vk_bars_for_path = sanitize_bars_for_intraday_pred(vk_bars, vk)
        vk_path = evaluate_path_execution(vk, vk_bars_for_path, vk_base)
        vk_cal = evaluate_popperian_calibration(vk, vk_pct)
        per_version_eval[vid] = {
            "window_actual_pct": vk_pct,
            "window_benchmark_pct": vk_bench_pct,
            "window_alpha_pct": round(vk_pct - vk_bench_pct, 2) if vk_bench_pct is not None else None,
            "base_price": vk_base,
            "direction_hit": d_hit,
            "range_hit": r_hit,
            "path_audit": vk_path,
            "popperian_calibration": vk_cal,
        }

    final_eval = per_version_eval[anchor_pred_id]
    v1_eval = per_version_eval[int(v1_pred["id"])]
    direction_hit, range_hit = final_eval["direction_hit"], final_eval["range_hit"]
    v1_dir_hit, v1_rng_hit = v1_eval["direction_hit"], v1_eval["range_hit"]
    revision_outcome = classify_revision_value_add(
        has_revisions=len(full_versions) > 1,
        v1_dir_hit=v1_dir_hit,
        v1_rng_hit=v1_rng_hit,
        final_dir_hit=direction_hit,
        final_rng_hit=range_hit,
    )
    week_path_audit = final_eval["path_audit"]

    daily_tape = [
        {
            "date": b.get("date"),
            "open": b.get("open"),
            "high": b.get("high"),
            "low": b.get("low"),
            "close": b.get("close"),
            "change_pct": b.get("change_pct"),
            "turnover_pct": b.get("turnover_pct"),
        }
        for b in (actual.get("bars") or [])
    ]

    trajectory = []
    for vk in full_versions:
        vid = int(vk["id"])
        ev = per_version_eval[vid]
        j2_k = vk.get("judge_r2") or {}
        trajectory.append(
            {
                "version": vk.get("version"),
                "created_at": str(vk.get("created_at") or "")[:16],
                "week_label": vk.get("week_label"),
                "lights_rating": vk.get("lights_rating"),
                "expected_direction": vk.get("expected_direction"),
                "expected_range_pct": [vk.get("expected_low_pct"), vk.get("expected_high_pct")],
                "support_price": vk.get("support_price"),
                "resistance_price": vk.get("resistance_price"),
                "confidence": vk.get("confidence"),
                "verdict_summary": str(j2_k.get("verdict_summary") or j2_k.get("revision_reason") or "").strip(),
                "window_base_price": ev["base_price"],
                "window_actual_pct": ev["window_actual_pct"],
                "window_benchmark_pct": ev["window_benchmark_pct"],
                "window_alpha_pct": ev["window_alpha_pct"],
                "window_direction_hit": bool(ev["direction_hit"]),
                "window_range_hit": bool(ev["range_hit"]),
                "path_verdict": ev["path_audit"]["label"],
                "popperian_calibration": ev.get("popperian_calibration"),
            }
        )

    # Load pre-existing active memories (excluding ones created by an earlier review of THIS same week)
    # so the review coach can falsify/retire bad priors or validate & extend enduring checklist rules!
    ref_day_for_ttl = (week_end_date or (now_dt.strftime("%Y-%m-%d") if now_dt else now_iso()[:10]))[:10]
    with db.connect() as conn:
        expire_stale_memories_in_conn(conn, today_str=ref_day_for_ttl)
        ph_dos = ",".join("?" for _ in dossier_ids)
        same_week_rv_ids = [
            int(r["id"])
            for r in conn.execute(
                f"SELECT id FROM weekly_reviews WHERE prediction_id IN ({ph_dos})", dossier_ids
            ).fetchall()
        ]
        existing_mem_rows = conn.execute(
            """
            SELECT id, symbol, source_review_id, category, regime_tag, lesson,
                   validated_count, contradicted_count, expires_at, created_at
            FROM stock_memories
            WHERE active = 1 AND (symbol = ? OR symbol IS NULL)
            ORDER BY validated_count DESC, id DESC LIMIT 10
            """,
            (code,),
        ).fetchall()
    existing_active_memories = [
        {
            "id": int(m["id"]),
            "scope": "STOCK" if m["symbol"] else "GLOBAL",
            "category": m["category"],
            "regime_tag": m["regime_tag"] or "通用",
            "lesson": m["lesson"],
            "validated_count": int(m["validated_count"] or 0),
            "created_at": str(m["created_at"] or "")[:10],
        }
        for m in existing_mem_rows
        if int(m["source_review_id"] or 0) not in same_week_rv_ids
    ]

    review_prompt = json.dumps(
        {
            "stock": f"{name}({code})",
            "week_label": v1_pred["week_label"],
            "iso_week": final_pred.get("iso_week") or v1_pred.get("iso_week") or "",
            "week_window": {
                "after_date": review_after_date,
                "until_date": week_end_date or "",
            },
            "benchmark": {
                "symbol": bench_code,
                "name": bench_name,
                "benchmark_pct": benchmark_pct,
                "excess_alpha_pct": alpha_pct,
            },
            "atr_volatility_thresholds": week_thresholds,
            "daily_price_tape": daily_tape,
            "path_audit": week_path_audit,
            "revision_value_add": revision_outcome,
            "intraweek_facts": intraweek_facts,
            "existing_active_memories": existing_active_memories,
            "version_trajectory": trajectory,
            "v1_initial_anchor": {
                "version": v1_pred["version"],
                "lights_rating": v1_pred["lights_rating"],
                "expected_direction": v1_pred["expected_direction"],
                "expected_range_pct": [v1_pred["expected_low_pct"], v1_pred["expected_high_pct"]],
                "v1_window_actual_pct": v1_eval["window_actual_pct"],
                "v1_direction_hit": bool(v1_dir_hit),
                "v1_range_hit": bool(v1_rng_hit),
            },
            "prediction": {
                "version": final_pred["version"],
                "architecture_ver": final_pred.get("architecture_ver") or "mad_v2",
                "lights_rating": final_pred["lights_rating"],
                "expected_direction": final_pred["expected_direction"],
                "expected_low_pct": final_pred["expected_low_pct"],
                "expected_high_pct": final_pred["expected_high_pct"],
                "confidence": final_pred["confidence"],
                "support_price": final_pred["support_price"],
                "resistance_price": final_pred["resistance_price"],
                "invalidation_triggers": final_pred["invalidation_triggers"],
                "thesis": final_pred.get("thesis"),
                "stress_test": final_pred.get("stress_test"),
                "arbiter": final_pred.get("arbiter"),
                "bull_r1": final_pred.get("bull_r1"),
                "bear_r1": final_pred.get("bear_r1"),
                "bull_r2": final_pred.get("bull_r2"),
                "bear_r2": final_pred.get("bear_r2"),
                "judge_r2": final_pred.get("judge_r2"),
                "midweek_checks": final_pred.get("midweek_checks"),
            },
            "popperian_calibration": final_eval.get("popperian_calibration"),
            "actual_week_result": {
                **{k: v for k, v in actual.items() if k != "bars"},
                "benchmark_name": bench_name,
                "benchmark_pct": benchmark_pct,
                "alpha_pct": alpha_pct,
                "final_version_window_actual_pct": final_eval["window_actual_pct"],
                "direction_hit": bool(direction_hit),
                "range_hit": bool(range_hit),
                "v1_direction_hit": bool(v1_dir_hit),
                "v1_range_hit": bool(v1_rng_hit),
            },
        },
        ensure_ascii=False,
    )

    rev_sys_prompt = build_weekly_review_system_prompt(
        prompt_overrides,
        use_google_search=use_main_google_search,
        provider_id=str(getattr(gemini_client, "provider_id", "gemini") or "gemini"),
    )
    resp = await gemini_client.generate(
        system_prompt=rev_sys_prompt,
        user_prompt=review_prompt,
        temperature=0.2,
        use_google_search=use_main_google_search,
        json_mode=not use_main_google_search,
    )
    tracker.add("weekly_review", resp)
    try:
        parsed = extract_json_object(resp.text)
    except ValueError:
        fix_resp = await gemini_client.generate(
            system_prompt="你是严格的 JSON 格式化器。将输入内容无损整理为一个合法 JSON 对象，不加任何解释。",
            user_prompt=resp.text,
            temperature=0.0,
            use_google_search=False,
            json_mode=True,
        )
        tracker.add("weekly_review_json_fix", fix_resp)
        parsed = extract_json_object(fix_resp.text)

    # Merge main-model Google Search verifications & real grounding URLs into intraweek_facts for UI transparency
    resp_gs = getattr(resp, "grounding_sources", []) or []
    seen_wv_title_cores: set[str] = {
        _normalize_fact_core(str(f.get("title") or ""), stock_name=name, code=code)[:28]
        for f in intraweek_facts
        if isinstance(f, dict) and f.get("title")
    } - {""}
    seen_wv_snip_grams: list[Any] = [
        (
            _char_ngrams(_normalize_fact_core(str(f.get("snippet") or ""), stock_name=name, code=code)[:110], 4),
            _extract_numeric_tokens(f"{f.get('title') or ''} {f.get('snippet') or ''}", code=code),
        )
        for f in intraweek_facts
        if isinstance(f, dict) and f.get("kind") != "公司公告" and len(str(f.get("snippet") or "")) >= 14
    ]
    used_gs_urls = {str(f.get("url") or "").strip() for f in intraweek_facts if isinstance(f, dict) and f.get("url")}
    assigned_wv_gs_urls: set[str] = set(used_gs_urls)

    def _wv_date_in_window(dt_str: str) -> bool:
        m_dt = re.search(r"(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})", str(dt_str or ""))
        if not m_dt:
            return True
        d_iso = f"{int(m_dt.group(1)):04d}-{int(m_dt.group(2)):02d}-{int(m_dt.group(3)):02d}"
        if review_after_date and d_iso <= review_after_date:
            return False
        if week_end_date and d_iso > week_end_date:
            return False
        return True

    added_wv_count = 0
    for wv in (parsed.get("web_verifications") or [])[:6]:
        if not isinstance(wv, dict):
            continue
        t = str(wv.get("title") or "").strip()
        w_snip = str(wv.get("snippet") or "").strip()
        w_dt = str(wv.get("date") or "").strip()[:16]
        if not t or not _wv_date_in_window(w_dt):
            continue
        if _is_near_duplicate_fact(
            t, w_snip, seen_wv_title_cores, seen_wv_snip_grams, stock_name=name, code=code
        ):
            continue
        w_site = str(wv.get("site") or "Google Search").strip()
        w_dom = str(wv.get("domain") or "").strip()
        w_url = str(wv.get("url") or "").strip()
        if not w_url or not w_url.startswith(("http://", "https://")):
            w_url = _match_grounding_url(w_site, resp_gs, domain=w_dom, prefer_unused=assigned_wv_gs_urls)
        if w_url:
            used_gs_urls.add(w_url)
        intraweek_facts.append(
            {
                "kind": "主模型联网求证",
                "title": t,
                "snippet": w_snip[:220],
                "date": w_dt,
                "url": w_url,
                "source": w_site,
                "is_risk_flag": False,
            }
        )
        added_wv_count += 1

    # Only fall back to grounding source cards if the model ran Google Search without populating `web_verifications`
    # (prevents dumping empty bare-domain rows like `sina.com.cn` / `163.com` under structured verifications!)
    if added_wv_count == 0:
        for gs in resp_gs[:4]:
            if not isinstance(gs, dict):
                continue
            g_url = str(gs.get("url") or "").strip()
            g_title = str(gs.get("title") or "").strip()
            if not g_url or g_url in used_gs_urls:
                continue
            used_gs_urls.add(g_url)
            intraweek_facts.append(
                {
                    "kind": "主模型联网求证",
                    "title": f"Google 联网检索来源（{g_title}）" if g_title else g_url,
                    "snippet": "",
                    "date": "",
                    "url": g_url,
                    "source": g_title or "Google Search",
                    "is_risk_flag": False,
                }
            )

    raw_bull_s = parsed.get("thesis_score") if parsed.get("thesis_score") is not None else parsed.get("bull_score")
    raw_bear_s = parsed.get("stress_score") if parsed.get("stress_score") is not None else parsed.get("bear_score")
    raw_judge_s = parsed.get("arbiter_score") if parsed.get("arbiter_score") is not None else parsed.get("judge_score")
    bull_score = float(raw_bull_s if raw_bull_s is not None else 50)
    bear_score = float(raw_bear_s if raw_bear_s is not None else 50)
    judge_score = float(raw_judge_s if raw_judge_s is not None else (75 if direction_hit else 40))

    stress_audit: list[dict[str, str]] = []
    if isinstance(parsed.get("stress_audit"), list):
        for sa in parsed["stress_audit"][:6]:
            if not isinstance(sa, dict):
                continue
            pid = str(sa.get("pillar_id") or "").strip().upper()
            if not pid:
                continue
            sv = str(sa.get("stress_verdict") or "SURVIVED").strip().upper()
            if sv not in {"SURVIVED", "WEAKENED", "FALSIFIED"}:
                sv = "WEAKENED"
            oc = str(sa.get("outcome") or "TRUE_SURVIVAL").strip().upper()
            if oc not in _STRESS_OUTCOME_LABELS:
                oc = "TRUE_SURVIVAL" if sv == "SURVIVED" else "TRUE_KILL"
            stress_audit.append(
                {
                    "pillar_id": pid,
                    "stress_verdict": sv,
                    "outcome": oc,
                    "outcome_label": _STRESS_OUTCOME_LABELS[oc],
                    "note": str(sa.get("note") or "").strip()[:100],
                }
            )
    review_md = str(parsed.get("review_markdown") or "")
    lessons = _normalize_and_filter_lessons(parsed.get("lessons"), ref_date_str=ref_day_for_ttl)
    ts = now_iso()
    wk_raw = str(final_pred.get("iso_week") or v1_pred.get("iso_week") or v1_pred["week_label"])
    m_wk_iso = re.search(r"(\d{4}-W\d{1,2})", wk_raw, re.IGNORECASE)
    wk_iso = f"{m_wk_iso.group(1)[:6]}{int(m_wk_iso.group(1)[6:]):02d}" if m_wk_iso else wk_raw[:8]
    wk_short = wk_iso or wk_raw[:8]

    existing_mem_by_id = {m["id"]: m for m in existing_active_memories}
    raw_audits = parsed.get("memory_audits") if isinstance(parsed.get("memory_audits"), list) else []
    applied_memory_audits: list[dict[str, Any]] = []
    seen_audit_ids: set[int] = set()
    for aud in raw_audits:
        if not isinstance(aud, dict):
            continue
        try:
            mid = int(aud.get("id"))
        except (TypeError, ValueError):
            continue
        if mid not in existing_mem_by_id or mid in seen_audit_ids:
            continue
        verdict = str(aud.get("verdict") or "IRRELEVANT").strip().upper()
        if verdict not in {"VALIDATED", "FALSIFIED", "EXPIRED", "IRRELEVANT"}:
            verdict = "IRRELEVANT"
        reason = str(aud.get("reason") or "").strip()[:80]
        seen_audit_ids.add(mid)
        applied_memory_audits.append(
            {
                "id": mid,
                "lesson": existing_mem_by_id[mid]["lesson"],
                "category": existing_mem_by_id[mid]["category"],
                "scope": existing_mem_by_id[mid]["scope"],
                "verdict": verdict,
                "reason": reason,
            }
        )

    per_version_eval_list = []
    for vk in full_versions:
        vid = int(vk["id"])
        ev = per_version_eval[vid]
        j2_k = vk.get("judge_r2") or {}
        per_version_eval_list.append(
            {
                "id": vid,
                "version": vk.get("version"),
                "architecture_ver": vk.get("architecture_ver") or "mad_v2",
                "created_at": str(vk.get("created_at") or "")[:16],
                "lights_rating": vk.get("lights_rating"),
                "expected_direction": vk.get("expected_direction"),
                "expected_low_pct": vk.get("expected_low_pct"),
                "expected_high_pct": vk.get("expected_high_pct"),
                "support_price": vk.get("support_price"),
                "resistance_price": vk.get("resistance_price"),
                "confidence": vk.get("confidence"),
                "verdict_summary": str(j2_k.get("verdict_summary") or j2_k.get("revision_reason") or "").strip(),
                "base_price": ev["base_price"],
                "window_actual_pct": ev["window_actual_pct"],
                "window_benchmark_pct": ev["window_benchmark_pct"],
                "window_alpha_pct": ev["window_alpha_pct"],
                "direction_hit": bool(ev["direction_hit"]),
                "range_hit": bool(ev["range_hit"]),
                "path_audit": ev["path_audit"],
                "popperian_calibration": ev.get("popperian_calibration"),
            }
        )

    final_arch_ver = str(final_pred.get("architecture_ver") or "mad_v2")
    analytics_payload = {
        "architecture_ver": final_arch_ver,
        "role_scores": {
            "architecture_ver": final_arch_ver,
            "thesis_score": bull_score,
            "stress_score": bear_score,
            "arbiter_score": judge_score,
        },
        "popperian_calibration": final_eval.get("popperian_calibration"),
        "v1_popperian_calibration": v1_eval.get("popperian_calibration"),
        "stress_audit": stress_audit,
        "benchmark_symbol": bench_code,
        "benchmark_name": bench_name,
        "benchmark_pct": benchmark_pct,
        "alpha_pct": alpha_pct,
        "atr_thresholds": week_thresholds,
        "path_audit": week_path_audit,
        "revision_outcome": revision_outcome,
        "v1_window_actual_pct": v1_eval["window_actual_pct"],
        "v1_direction_hit": bool(v1_dir_hit),
        "v1_range_hit": bool(v1_rng_hit),
        "final_version": final_pred.get("version"),
        "final_window_actual_pct": final_eval["window_actual_pct"],
        "per_version_eval": per_version_eval_list,
        "memory_audits": applied_memory_audits,
        "daily_tape": daily_tape,
        "intraweek_facts": intraweek_facts,
        "token_usage": tracker.summary(),
    }

    with db.connect() as conn:
        # Apply closed-loop falsification / re-validation updates to pre-existing memories!
        extended_expiry = _compute_ttl_expiry_date(ref_day_for_ttl, 60)

        def _apply_week_deduped_validation(mem_id: int, note_txt: str, same_week_note: str, new_exp_str: str) -> None:
            row_v = conn.execute(
                "SELECT origin_week, validated_weeks_json, validated_count FROM stock_memories WHERE id = ?",
                (mem_id,),
            ).fetchone()
            if not row_v:
                return
            orig_wk = str(row_v["origin_week"] or "").strip()
            if wk_iso and orig_wk and wk_iso == orig_wk:
                # Same natural week (cross-stock echo or review re-run): NEVER inflate out-of-sample validated_count!
                conn.execute(
                    "UPDATE stock_memories SET expires_at = ?, status_note = ? WHERE id = ?",
                    (new_exp_str, same_week_note, mem_id),
                )
                return
            try:
                val_weeks = json.loads(row_v["validated_weeks_json"] or "[]")
                if not isinstance(val_weeks, list):
                    val_weeks = []
            except ValueError:
                val_weeks = []
            cur_cnt = int(row_v["validated_count"] or 0)
            if wk_iso and wk_iso not in val_weeks:
                val_weeks.append(wk_iso)
                new_cnt = max(len(val_weeks), cur_cnt + 1)
            else:
                new_cnt = max(len(val_weeks), cur_cnt)
            conn.execute(
                """
                UPDATE stock_memories
                SET validated_count = ?,
                    validated_weeks_json = ?,
                    expires_at = ?,
                    status_note = ?
                WHERE id = ?
                """,
                (new_cnt, json.dumps(val_weeks, ensure_ascii=False), new_exp_str, note_txt, mem_id),
            )

        for aud in applied_memory_audits:
            mid = aud["id"]
            v_code = aud["verdict"]
            r_txt = aud["reason"]
            if v_code == "VALIDATED":
                note = f"{wk_short} 实盘跨周再验证有效" + (f"：{r_txt}" if r_txt else "")
                same_wk_note = f"{wk_short} 同周跨标的印证（待跨周样本确认）" + (f"：{r_txt}" if r_txt else "")
                _apply_week_deduped_validation(mid, note, same_wk_note, extended_expiry)
            elif v_code in {"FALSIFIED", "EXPIRED"}:
                row_m = conn.execute(
                    "SELECT symbol, validated_count, contradicted_count FROM stock_memories WHERE id = ?",
                    (mid,),
                ).fetchone()
                if row_m:
                    new_contra = int(row_m["contradicted_count"] or 0) + 1
                    is_global = row_m["symbol"] is None
                    # Stock-specific falsified/expired rules retire immediately; global rules retire once contradictions exceed validations
                    should_retire = (not is_global) or (
                        v_code == "FALSIFIED" and new_contra > int(row_m["validated_count"] or 0)
                    )
                    tag_lbl = "证伪淘汰" if v_code == "FALSIFIED" else "时效期满归档"
                    note = f"{wk_short} 复盘{tag_lbl}" + (f"：{r_txt}" if r_txt else "")
                    conn.execute(
                        """
                        UPDATE stock_memories
                        SET contradicted_count = ?,
                            active = ?,
                            status_note = ?
                        WHERE id = ?
                        """,
                        (new_contra, 0 if should_retire else 1, note, mid),
                    )
        # Enforce 1 unified review per natural-week dossier (replace any previous review in this version chain)
        ph = ",".join("?" for _ in dossier_ids)
        old_rv_rows = conn.execute(
            f"SELECT id FROM weekly_reviews WHERE prediction_id IN ({ph})", dossier_ids
        ).fetchall()
        old_rv_ids = [int(r["id"]) for r in old_rv_rows]
        if old_rv_ids:
            rv_ph = ",".join("?" for _ in old_rv_ids)
            conn.execute(f"DELETE FROM stock_memories WHERE source_review_id IN ({rv_ph})", old_rv_ids)
            conn.execute(f"DELETE FROM weekly_reviews WHERE id IN ({rv_ph})", old_rv_ids)

        cur = conn.execute(
            """
            INSERT INTO weekly_reviews (
                prediction_id, symbol, week_label,
                actual_open, actual_close, actual_high, actual_low, actual_pct,
                direction_hit, range_hit, v1_direction_hit, v1_range_hit,
                benchmark_symbol, benchmark_pct, alpha_pct,
                bull_score, bear_score, judge_score,
                review_markdown, lessons_json, analytics_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                anchor_pred_id,
                code,
                v1_pred["week_label"],
                actual["actual_open"],
                actual["actual_close"],
                actual["actual_high"],
                actual["actual_low"],
                actual["actual_pct"],
                direction_hit,
                range_hit,
                v1_dir_hit,
                v1_rng_hit,
                bench_code,
                benchmark_pct,
                alpha_pct,
                bull_score,
                bear_score,
                judge_score,
                review_md,
                json.dumps(lessons, ensure_ascii=False),
                json.dumps(analytics_payload, ensure_ascii=False),
                ts,
            ),
        )
        review_id = int(cur.lastrowid)

        for item in lessons:
            scope = item["scope"]
            mem_symbol = None if scope == "GLOBAL" else code
            tier = item["confidence_tier"]
            is_active = 1 if tier == "STRUCTURAL" else 0
            norm_new = re.sub(r"[\s\W_]+", "", item["lesson"].lower())[:24]

            # Deduplicate near-identical existing lessons for the same stock/scope:
            # if an active identical checklist rule already exists, bump its validation & extend TTL instead of duplicating!
            existing_rows = conn.execute(
                "SELECT id, lesson, active, validated_count FROM stock_memories WHERE COALESCE(symbol, '') = COALESCE(?, '') AND category = ?",
                (mem_symbol, item["category"]),
            ).fetchall()
            merged_into_existing = False
            for ex in existing_rows:
                norm_ex = re.sub(r"[\s\W_]+", "", str(ex["lesson"] or "").lower())[:24]
                if norm_ex and norm_ex == norm_new:
                    if int(ex["active"] or 0) == 1 and is_active == 1:
                        _apply_week_deduped_validation(
                            int(ex["id"]),
                            f"{wk_short} 同类核查项跨周复现验证",
                            f"{wk_short} 同周同类核查项合并（不重复计数）",
                            item["expires_at"],
                        )
                        merged_into_existing = True
                        break
                    else:
                        conn.execute("UPDATE stock_memories SET active = 0 WHERE id = ?", (ex["id"],))

            if merged_into_existing:
                continue

            conn.execute(
                """
                INSERT INTO stock_memories (
                    symbol, source_review_id, lesson, category, confidence_tier,
                    regime_tag, origin_week, validated_weeks_json, expires_at, status_note, active, created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    mem_symbol,
                    review_id,
                    item["lesson"],
                    item["category"],
                    tier,
                    item["regime_tag"],
                    wk_iso,
                    "[]",
                    item["expires_at"],
                    "" if is_active else "单周样本观察，默认休眠待多次验证后手动启用",
                    is_active,
                    ts,
                ),
            )

        # Rolling active memory cap per stock (max 6) and global (max 5), preferring multi-validated rules
        active_stock_mems = conn.execute(
            "SELECT id FROM stock_memories WHERE symbol = ? AND active = 1 ORDER BY validated_count DESC, id DESC",
            (code,),
        ).fetchall()
        if len(active_stock_mems) > 6:
            stale_ids = [int(r["id"]) for r in active_stock_mems[6:]]
            st_ph = ",".join("?" for _ in stale_ids)
            conn.execute(
                f"UPDATE stock_memories SET active = 0, status_note = '超出单股6条激活上限，自动滚动归档' WHERE id IN ({st_ph})",
                stale_ids,
            )

        active_global_mems = conn.execute(
            "SELECT id FROM stock_memories WHERE symbol IS NULL AND active = 1 ORDER BY validated_count DESC, id DESC"
        ).fetchall()
        if len(active_global_mems) > 5:
            stale_g_ids = [int(r["id"]) for r in active_global_mems[5:]]
            stg_ph = ",".join("?" for _ in stale_g_ids)
            conn.execute(
                f"UPDATE stock_memories SET active = 0, status_note = '超出全局5条激活上限，自动滚动归档' WHERE id IN ({stg_ph})",
                stale_g_ids,
            )

    db.record_usage_event(
        op_type="REVIEW",
        op_label="复盘",
        symbol=code,
        stock_name=name,
        ref_id=review_id,
        token_usage=analytics_payload["token_usage"],
        created_at=ts,
    )

    return {
        "id": review_id,
        "prediction_id": anchor_pred_id,
        "symbol": code,
        "stock_name": name,
        "week_label": v1_pred["week_label"],
        "actual_open": actual["actual_open"],
        "actual_close": actual["actual_close"],
        "actual_high": actual["actual_high"],
        "actual_low": actual["actual_low"],
        "actual_pct": actual["actual_pct"],
        "direction_hit": bool(direction_hit),
        "range_hit": bool(range_hit),
        "v1_direction_hit": bool(v1_dir_hit),
        "v1_range_hit": bool(v1_rng_hit),
        "benchmark_symbol": bench_code,
        "benchmark_pct": benchmark_pct,
        "alpha_pct": alpha_pct,
        "bull_score": bull_score,
        "bear_score": bear_score,
        "judge_score": judge_score,
        "review_markdown": review_md,
        "lessons": lessons,
        "analytics": analytics_payload,
        "created_at": ts,
    }


def get_review_scoreboard(db: Database, symbol: str | None = None, today_str: str | None = None) -> dict[str, Any]:
    with db.connect() as conn:
        expire_stale_memories_in_conn(conn, today_str=today_str)
        if symbol:
            reviews = conn.execute(
                """
                SELECT wr.*, w.name AS stock_name, p.architecture_ver, p.lights_rating, p.expected_direction,
                       p.expected_low_pct, p.expected_high_pct, p.version
                FROM weekly_reviews wr
                LEFT JOIN watchlist w ON w.symbol = wr.symbol
                LEFT JOIN predictions p ON p.id = wr.prediction_id
                WHERE wr.symbol = ?
                ORDER BY wr.id DESC LIMIT 50
                """,
                (symbol,),
            ).fetchall()
            memories = conn.execute(
                """
                SELECT m.*, w.name AS stock_name
                FROM stock_memories m
                LEFT JOIN watchlist w ON w.symbol = m.symbol
                WHERE m.symbol = ? OR m.symbol IS NULL
                ORDER BY m.active DESC, m.validated_count DESC, m.id DESC LIMIT 60
                """,
                (symbol,),
            ).fetchall()
        else:
            reviews = conn.execute(
                """
                SELECT wr.*, w.name AS stock_name, p.architecture_ver, p.lights_rating, p.expected_direction,
                       p.expected_low_pct, p.expected_high_pct, p.version
                FROM weekly_reviews wr
                LEFT JOIN watchlist w ON w.symbol = wr.symbol
                LEFT JOIN predictions p ON p.id = wr.prediction_id
                ORDER BY wr.id DESC LIMIT 50
                """
            ).fetchall()
            memories = conn.execute(
                """
                SELECT m.*, w.name AS stock_name
                FROM stock_memories m
                LEFT JOIN watchlist w ON w.symbol = m.symbol
                ORDER BY m.active DESC, m.validated_count DESC, m.id DESC LIMIT 60
                """
            ).fetchall()

    review_list = []
    for r in reviews:
        d = dict(r)
        try:
            d["lessons"] = json.loads(d.get("lessons_json") or "[]")
        except Exception:
            d["lessons"] = []
        try:
            d["analytics"] = json.loads(d.get("analytics_json") or "{}")
        except Exception:
            d["analytics"] = {}
        review_list.append(d)

    total = len(review_list)
    if total > 0:
        dir_hit_rate = round(sum(1 for r in review_list if r["direction_hit"]) / total * 100.0, 1)
        range_hit_rate = round(sum(1 for r in review_list if r["range_hit"]) / total * 100.0, 1)
        # Separate un-gamed v1 full-week hit rates from post-revision final hit rates
        v1_dir_hits = sum(
            1
            for r in review_list
            if (r["v1_direction_hit"] if r.get("v1_direction_hit") is not None else r["direction_hit"])
        )
        v1_rng_hits = sum(
            1
            for r in review_list
            if (r["v1_range_hit"] if r.get("v1_range_hit") is not None else r["range_hit"])
        )
        v1_dir_hit_rate = round(v1_dir_hits / total * 100.0, 1)
        v1_range_hit_rate = round(v1_rng_hits / total * 100.0, 1)

        alphas = [float(r["alpha_pct"]) for r in review_list if r.get("alpha_pct") is not None]
        avg_alpha_pct = round(sum(alphas) / len(alphas), 2) if alphas else None

        revised_weeks = 0
        positive_revisions = 0
        negative_revisions = 0
        for r in review_list:
            ro = (r.get("analytics") or {}).get("revision_outcome") or {}
            code = ro.get("code") or ""
            if code and code != "SINGLE_V1":
                revised_weeks += 1
                if code == "POSITIVE_FIX":
                    positive_revisions += 1
                elif code == "NEGATIVE_NOISE":
                    negative_revisions += 1

        avg_bull = round(sum(float(r["bull_score"] or 0) for r in review_list) / total, 1)
        avg_bear = round(sum(float(r["bear_score"] or 0) for r in review_list) / total, 1)
        avg_judge = round(sum(float(r["judge_score"] or 0) for r in review_list) / total, 1)
        brier_vals = [
            float(cal["brier_score"])
            for r in review_list
            for cal in [((r.get("analytics") or {}).get("popperian_calibration"))]
            if isinstance(cal, dict) and cal.get("brier_score") is not None
        ]
        avg_brier_score = round(sum(brier_vals) / len(brier_vals), 3) if brier_vals else None
        calibrated_reviews_count = len(brier_vals)
    else:
        dir_hit_rate = range_hit_rate = v1_dir_hit_rate = v1_range_hit_rate = 0.0
        avg_bull = avg_bear = avg_judge = 0.0
        avg_alpha_pct = None
        avg_brier_score = None
        calibrated_reviews_count = 0
        revised_weeks = positive_revisions = negative_revisions = 0

    return {
        "stats": {
            "total_reviews": total,
            "direction_hit_rate_pct": dir_hit_rate,
            "range_hit_rate_pct": range_hit_rate,
            "v1_direction_hit_rate_pct": v1_dir_hit_rate,
            "v1_range_hit_rate_pct": v1_range_hit_rate,
            "avg_alpha_pct": avg_alpha_pct,
            "avg_brier_score": avg_brier_score,
            "calibrated_reviews_count": calibrated_reviews_count,
            "revised_weeks": revised_weeks,
            "positive_revisions": positive_revisions,
            "negative_revisions": negative_revisions,
            "avg_bull_score": avg_bull,
            "avg_bear_score": avg_bear,
            "avg_judge_score": avg_judge,
        },
        "reviews": review_list,
        "memories": [dict(m) for m in memories],
    }


async def repair_existing_reviews_deterministic(db: Database) -> dict[str, Any]:
    """Recompute deterministic K-line windows, per-version hits/paths, daily_tape, and intraweek_facts filters in-place."""
    search_provider_name = (db.get_all_settings().get("search_provider") or "gemini_search").strip().lower()
    with db.connect() as conn:
        rows = conn.execute("SELECT id, prediction_id, symbol, analytics_json FROM weekly_reviews ORDER BY id ASC").fetchall()

    repaired: list[dict[str, Any]] = []
    for row in rows:
        rv_id = int(row["id"])
        pred_id = int(row["prediction_id"])
        try:
            clicked_pred = get_prediction_detail(db, pred_id)
        except Exception:
            continue
        code = clicked_pred["symbol"]
        name = clicked_pred["stock_name"]
        versions = clicked_pred.get("versions") or []
        dossier_ids = [int(v["id"]) for v in versions] or [pred_id]
        full_versions = [
            clicked_pred if vid == pred_id else get_prediction_detail(db, vid)
            for vid in dossier_ids
        ]
        v1_pred = full_versions[0]
        final_pred = full_versions[-1]
        anchor_pred_id = int(final_pred["id"])

        v1_time_ctx = (v1_pred.get("data_packet") or {}).get("time_ctx") or {}
        target_days = int(v1_time_ctx.get("remaining_trading_days") or 5)
        week_end_date = resolve_review_week_end_date(v1_pred)
        review_after_date = resolve_review_after_date(v1_pred)
        bench_code, bench_name = resolve_benchmark_for_symbol(code)

        kline_res, bench_res = await asyncio.gather(
            fetch_tx_kline_async(code, period="day", count=60, adjust="qfq"),
            fetch_tx_kline_async(bench_code, period="day", count=60, adjust="none"),
        )
        if kline_res.get("status") != "ok" or not kline_res.get("bars"):
            continue
        all_bars = kline_res["bars"]
        _enrich_daily_bars_change_and_turnover(all_bars, final_pred, v1_pred)
        bench_bars = bench_res.get("bars") if bench_res.get("status") == "ok" else None

        actual = compute_window_performance_from_bars(
            all_bars,
            after_date=review_after_date,
            until_date=week_end_date,
            max_trading_days=max(1, min(5, target_days)),
            anchor_price=resolve_intraday_anchor_price(v1_pred),
        )
        if actual.get("status") != "ok":
            continue

        benchmark_pct: float | None = None
        if bench_bars:
            bench_perf = compute_window_performance_from_bars(
                bench_bars,
                after_date=review_after_date,
                until_date=week_end_date,
                max_trading_days=max(1, min(5, target_days)),
            )
            if bench_perf.get("status") == "ok":
                benchmark_pct = float(bench_perf["actual_pct"])

        alpha_pct = round(float(actual["actual_pct"]) - benchmark_pct, 2) if benchmark_pct is not None else None
        prev_bars_for_atr = [b for b in all_bars if b["date"] <= review_after_date]
        daily_atr_pct = extract_daily_atr_pct(v1_pred, prev_bars=prev_bars_for_atr)
        week_thresholds = compute_adaptive_hit_thresholds(
            daily_atr_pct, window_days=int(actual.get("trading_days") or target_days)
        )

        per_version_eval: dict[int, dict[str, Any]] = {}
        for vk in full_versions:
            vid = int(vk["id"])
            vk_tc = (vk.get("data_packet") or {}).get("time_ctx") or {}
            vk_days = max(1, min(5, int(vk_tc.get("remaining_trading_days") or target_days)))
            vk_after = resolve_review_after_date(vk)
            vk_bench_pct = benchmark_pct
            vk_intraday = resolve_intraday_generation_info(vk)
            vk_perf = compute_window_performance_from_bars(
                all_bars,
                after_date=vk_after,
                until_date=week_end_date,
                max_trading_days=vk_days,
                anchor_price=vk_intraday[0] if vk_intraday else None,
            )
            if vk_perf.get("status") == "ok":
                vk_pct = float(vk_perf["actual_pct"])
                vk_base = vk_perf.get("base_close")
                vk_bars = vk_perf.get("bars") or []
                vk_days_real: int | float = int(vk_perf.get("trading_days") or vk_days)
                if vk_intraday and vk_bars and str(vk_bars[0].get("date") or "")[:10] == vk_intraday[1]:
                    vk_days_real = max(0.5, float(vk_days_real) - 0.5)
            else:
                vk_pct = float(actual["actual_pct"])
                vk_base = actual.get("base_close")
                vk_bars = actual.get("bars") or []
                vk_days_real = int(actual.get("trading_days") or vk_days)

            if bench_bars:
                b_perf_k = compute_window_performance_from_bars(
                    bench_bars,
                    after_date=vk_after,
                    until_date=week_end_date,
                    max_trading_days=vk_days,
                )
                if b_perf_k.get("status") == "ok":
                    vk_bench_pct = float(b_perf_k["actual_pct"])

            vk_atr = extract_daily_atr_pct(vk, prev_bars=prev_bars_for_atr) or daily_atr_pct
            d_hit, r_hit = evaluate_objective_hit(
                vk,
                vk_pct,
                benchmark_pct=vk_bench_pct,
                daily_atr_pct=vk_atr,
                window_days=vk_days_real,
            )
            vk_bars_for_path = sanitize_bars_for_intraday_pred(vk_bars, vk)
            vk_path = evaluate_path_execution(vk, vk_bars_for_path, vk_base)
            vk_cal = evaluate_popperian_calibration(vk, vk_pct)
            per_version_eval[vid] = {
                "window_actual_pct": vk_pct,
                "window_benchmark_pct": vk_bench_pct,
                "window_alpha_pct": round(vk_pct - vk_bench_pct, 2) if vk_bench_pct is not None else None,
                "base_price": vk_base,
                "direction_hit": d_hit,
                "range_hit": r_hit,
                "path_audit": vk_path,
                "popperian_calibration": vk_cal,
            }

        final_eval = per_version_eval[anchor_pred_id]
        v1_eval = per_version_eval[int(v1_pred["id"])]
        direction_hit, range_hit = final_eval["direction_hit"], final_eval["range_hit"]
        v1_dir_hit, v1_rng_hit = v1_eval["direction_hit"], v1_eval["range_hit"]
        revision_outcome = classify_revision_value_add(
            has_revisions=len(full_versions) > 1,
            v1_dir_hit=v1_dir_hit,
            v1_rng_hit=v1_rng_hit,
            final_dir_hit=direction_hit,
            final_rng_hit=range_hit,
        )

        daily_tape = [
            {
                "date": b.get("date"),
                "open": b.get("open"),
                "high": b.get("high"),
                "low": b.get("low"),
                "close": b.get("close"),
                "change_pct": b.get("change_pct"),
                "turnover_pct": b.get("turnover_pct"),
            }
            for b in (actual.get("bars") or [])
        ]

        per_version_eval_list = []
        for vk in full_versions:
            vid = int(vk["id"])
            ev = per_version_eval[vid]
            j2_k = vk.get("judge_r2") or {}
            per_version_eval_list.append(
                {
                    "id": vid,
                    "version": vk.get("version"),
                    "architecture_ver": vk.get("architecture_ver") or "mad_v2",
                    "created_at": str(vk.get("created_at") or "")[:16],
                    "lights_rating": vk.get("lights_rating"),
                    "expected_direction": vk.get("expected_direction"),
                    "expected_low_pct": vk.get("expected_low_pct"),
                    "expected_high_pct": vk.get("expected_high_pct"),
                    "support_price": vk.get("support_price"),
                    "resistance_price": vk.get("resistance_price"),
                    "confidence": vk.get("confidence"),
                    "verdict_summary": str(j2_k.get("verdict_summary") or j2_k.get("revision_reason") or "").strip(),
                    "base_price": ev["base_price"],
                    "window_actual_pct": ev["window_actual_pct"],
                    "window_benchmark_pct": ev["window_benchmark_pct"],
                    "window_alpha_pct": ev["window_alpha_pct"],
                    "direction_hit": bool(ev["direction_hit"]),
                    "range_hit": bool(ev["range_hit"]),
                    "path_audit": ev["path_audit"],
                    "popperian_calibration": ev.get("popperian_calibration"),
                }
            )

        try:
            old_an = json.loads(row["analytics_json"] or "{}")
        except ValueError:
            old_an = {}

        # Filter existing `intraweek_facts`: recover bare-domain grounding URLs onto structured items, drop empty domain cards,
        # cap procedural announcements, and deduplicate multi-media reposts / morning digests!
        raw_old_facts = [f for f in (old_an.get("intraweek_facts") or []) if isinstance(f, dict)]
        recovered_gs = [
            {"title": str(f.get("title") or "").strip(), "url": str(f.get("url") or "").strip()}
            for f in raw_old_facts
            if f.get("url") and not str(f.get("snippet") or "").strip() and _BARE_DOMAIN_RE.match(str(f.get("title") or "").strip())
        ]
        has_structured_wv = any(
            f.get("kind") == "主模型联网求证" and str(f.get("snippet") or "").strip()
            for f in raw_old_facts
        )
        # Reorder announcements in existing facts so substantive filings take precedence over procedural attachments
        old_anns = [f for f in raw_old_facts if f.get("kind") == "公司公告"]
        old_others = [f for f in raw_old_facts if f.get("kind") != "公司公告"]
        old_anns.sort(
            key=lambda a: (0 if a.get("is_risk_flag") else (2 if _is_procedural_announcement(a.get("title") or "") else 1))
        )
        cleaned_facts: list[dict[str, Any]] = []
        rep_title_cores: set[str] = set()
        rep_snip_grams: list[set[str]] = []
        rep_ann_cnt = 0
        for f in [*old_anns, *old_others]:
            f_kind = str(f.get("kind") or "")
            f_title = str(f.get("title") or "").strip()
            f_snip = str(f.get("snippet") or "").strip()
            if not f_title:
                continue
            if has_structured_wv and not f_snip and _BARE_DOMAIN_RE.match(f_title):
                continue
            m_dt = re.search(r"(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})", str(f.get("date") or ""))
            if m_dt:
                d_iso = f"{int(m_dt.group(1)):04d}-{int(m_dt.group(2)):02d}-{int(m_dt.group(3)):02d}"
                if (review_after_date and d_iso <= review_after_date) or (week_end_date and d_iso > week_end_date):
                    continue
            if f_kind == "公司公告":
                if rep_ann_cnt >= 4:
                    continue
            if _is_near_duplicate_fact(
                f_title,
                "" if f_kind == "公司公告" else f_snip,
                rep_title_cores,
                rep_snip_grams,
                stock_name=name,
                code=code,
            ):
                continue
            f_copy = dict(f)
            if f_kind == "主模型联网求证" and not str(f_copy.get("url") or "").strip() and recovered_gs:
                matched_u = _match_grounding_url(str(f_copy.get("source") or ""), recovered_gs)
                if matched_u:
                    f_copy["url"] = matched_u
            cleaned_facts.append(f_copy)
            if f_kind == "公司公告":
                rep_ann_cnt += 1

        tok = old_an.get("token_usage") if isinstance(old_an.get("token_usage"), dict) else {}
        if isinstance(tok.get("search"), dict) and tok["search"].get("provider") == "bocha" and not tok["search"].get("calls"):
            tok["search"]["provider"] = search_provider_name

        new_an = {
            **old_an,
            "architecture_ver": final_pred.get("architecture_ver") or "mad_v2",
            "popperian_calibration": final_eval.get("popperian_calibration"),
            "v1_popperian_calibration": v1_eval.get("popperian_calibration"),
            "benchmark_symbol": bench_code,
            "benchmark_name": bench_name,
            "benchmark_pct": benchmark_pct,
            "alpha_pct": alpha_pct,
            "atr_thresholds": week_thresholds,
            "path_audit": final_eval["path_audit"],
            "revision_outcome": revision_outcome,
            "v1_window_actual_pct": v1_eval["window_actual_pct"],
            "v1_direction_hit": bool(v1_dir_hit),
            "v1_range_hit": bool(v1_rng_hit),
            "final_version": final_pred.get("version"),
            "final_window_actual_pct": final_eval["window_actual_pct"],
            "per_version_eval": per_version_eval_list,
            "daily_tape": daily_tape,
            "intraweek_facts": cleaned_facts,
            "token_usage": tok,
        }

        with db.connect() as conn:
            conn.execute(
                """
                UPDATE weekly_reviews
                SET prediction_id = ?,
                    actual_open = ?, actual_close = ?, actual_high = ?, actual_low = ?, actual_pct = ?,
                    direction_hit = ?, range_hit = ?, v1_direction_hit = ?, v1_range_hit = ?,
                    benchmark_symbol = ?, benchmark_pct = ?, alpha_pct = ?, analytics_json = ?
                WHERE id = ?
                """,
                (
                    anchor_pred_id,
                    actual["actual_open"],
                    actual["actual_close"],
                    actual["actual_high"],
                    actual["actual_low"],
                    actual["actual_pct"],
                    direction_hit,
                    range_hit,
                    v1_dir_hit,
                    v1_rng_hit,
                    bench_code,
                    benchmark_pct,
                    alpha_pct,
                    json.dumps(new_an, ensure_ascii=False),
                    rv_id,
                ),
            )
        repaired.append(
            {
                "review_id": rv_id,
                "symbol": code,
                "actual_pct": actual["actual_pct"],
                "final_window_pct": final_eval["window_actual_pct"],
                "direction_hit": bool(direction_hit),
                "range_hit": bool(range_hit),
                "facts_after_clean": len(cleaned_facts),
                "tape_bars": len(daily_tape),
            }
        )
    return {"repaired_count": len(repaired), "items": repaired}
