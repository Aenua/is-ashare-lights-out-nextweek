"""Two-tier mid-week tracking: cheap DeepSeek light check + Gemini 4 Carbon v2 revision."""

from __future__ import annotations

import asyncio
import copy
import json
import re
from datetime import date, datetime, timedelta, timezone
from typing import Any

from src.data.kline import fetch_tx_kline_async
from src.data.market_intel import (
    build_stock_evidence_packet,
    fetch_cls_telegraph,
    fetch_stock_announcements,
    fetch_stock_news,
)
from src.data.quotes import fetch_tencent_quotes
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.debate.engine import (
    TokenTracker,
    _call_json_gemini,
    _is_tier2_provider,
    _safe_float,
    _safe_int,
    get_prediction_detail,
    infer_target_week_context,
)
from src.debate.prompts import SAFETY_RULE, build_position_advice_prompts, format_evidence_text
from src.debate.verifiers import (
    build_deterministic_dossier_audit,
    compute_ashare_price_limits,
    compute_bayesian_base_rate,
    compute_bayesian_payoff_ledger,
    enforce_verdict_guardrails,
    reconcile_verdict_with_payoff,
)
from src.llm.clients import (
    DeepSeekClient,
    GeminiClient,
    GeminiSearchClient,
    _match_grounding_url,
    build_clients_from_settings,
    extract_json_object,
)
from src.portfolio import compute_position

ACTION_SPECS: dict[str, dict[str, str]] = {
    "HOLD_WAIT": {"label": "持仓观望", "tone": "neutral"},
    "EMPTY_WAIT": {"label": "空仓等待", "tone": "neutral"},
    "WATCH_BUY": {"label": "接近支撑 · 观察低吸", "tone": "bull"},
    "PARTIAL_TAKE_PROFIT": {"label": "接近压力 · 分批减仓", "tone": "bear"},
    "DEFENSIVE_TRIM": {"label": "触发风控 · 防守减仓", "tone": "warn"},
    "T1_LOCKED_HOLD": {"label": "T+1 锁仓 · 次日应对", "tone": "warn"},
    "PAUSE_AND_REVISE": {"label": "逻辑生变 · 暂停操作先重推", "tone": "danger"},
}

_LIGHT_CHECK_JSON_BODY = """{
  "severity": "NORMAL | WARNING | BLACK_SWAN",
  "active_regime": "BULL_BREAKOUT | BASE_REGIME | BEAR_BREAKDOWN | UNCONFIRMED_NOISE",
  "pillar_health": [
    {"pillar_id": "P1", "status": "INTACT | CHALLENGED | BROKEN", "note": "28字内客观状态说明（无支柱时写空数组[]）"}
  ],
  "trigger_hit": true或false,
  "recommend_revision": true或false(在承重支柱BROKEN、触发证伪线或突发重大基本面/政策变化时为 true),
  "summary": "100~180字客观结论：结合最新交易日(latest_quote_session_date)开盘/最高/最低/现价/成交额及周内已走完日K线，明确判定当前激活的三态分支与支柱健康度、是否触及带成交额门槛的证伪线（勿含个人持仓成本）",
  "matched_events": ["命中的关键新事件或价位/量能突破说明，没有则写空数组"],
  "web_verifications": [
    {"date": "YYYY-MM-DD", "title": "本次联网求证核实的关键增量事实标题(检索后若确无基准日后新增事实可写空数组[])", "snippet": "120字内纯硬事实摘要", "site": "来源媒体或官方平台", "domain": "来源网站主域名如 sseinfo.com / cls.cn（未知留空）"}
  ],
  "relevant_news_indices": [从 recent_stock_news 中挑出确有实质个股经营/订单/治理价值的整数 index，剔除ETF权重凑数稿与纯资金流播报，无则写空数组[]],
  "relevant_telegraph_indices": [从 recent_cls_telegraph 中挑出对本股主营/上下游/地缘运价或A股重大宏观流动性有实质影响的整数 index，剔除无关科技花边与其他行业电报，无则写空数组[]],
  "action_code": "严格7选1：HOLD_WAIT | EMPTY_WAIT | WATCH_BUY | PARTIAL_TAKE_PROFIT | DEFENSIVE_TRIM | T1_LOCKED_HOLD | PAUSE_AND_REVISE",
  "matched_playbook": "命中的原预案分支名称（如：核心操作思路 / 突破压力位应对 / 跌破支撑风控 / 缩量震荡处理 / 证伪风控暂停）",
  "action_detail": "50~110字可执行纪律提示：结合当前现价与日内高低点所处支撑/压力区间、成交额门槛、原预案对应条款以及用户持仓/T+1可卖股数给出克制应对建议"
}"""

LIGHT_CHECK_SCHEMA_BLOCK = f"严格只输出一个合法 JSON 对象（不要在 JSON 外写多余解释）：\n{_LIGHT_CHECK_JSON_BODY}"

LIGHT_CHECK_GROUNDED_SCHEMA_BLOCK = (
    "输出格式要求（每次巡检必须先调用 Google Search 联网查证并保留原文溯源链接）：\n"
    "请先调用 Google Search 检索基准日（`after_anchor_date`）之后的最新公司动态、互动平台回复或所属行业高频数据/突发通报，"
    "用 1~3 行极简自然语言简述本次检索核实到的核心事实与来源媒体（以便系统挂载原文溯源链接），"
    "随后换行在 ```json 代码块中输出以下合法 JSON 对象：\n"
    f"```json\n{_LIGHT_CHECK_JSON_BODY}\n```"
)

LIGHT_CHECK_SYSTEM = f"""你是 A 股周中轻量巡检员与三态剧本纪律执行官。
你的任务是：
1. 快速核对目标股票的最新股价（含日内开高低收与成交额）、新增公告、个股新闻和财联社快讯，对照原推演的三态 `regime_scenarios` 判定当前盘面激活了哪条轨道（`active_regime`：`BULL_BREAKOUT` / `BASE_REGIME` / `BEAR_BREAKDOWN` / `UNCONFIRMED_NOISE`），并逐一核查原承重支柱 `load_bearing_pillars` 当前处于 `INTACT`（完好）、`CHALLENGED`（受挑战）还是 `BROKEN`（前提已被击穿）；
2. **强制联网求证（Google Search 每次必搜）**：当开启联网工具时，无论用户是否填写备注、盘面是否平静，**每次巡检必须至少发起 1 次 Google Search 定向检索**（若填写了 `user_note` 则优先围绕备注深挖；未填备注则主动检索基准日 `after_anchor_date` 之后该公司的最新互动易/上证e互动回复、突发公告/订单动态，以及核心行业高频指标如运价/大宗报价/海外突发通报/监管新政），严格过滤凑数软文和纯资金流播报，并将核实到的硬事实填入 `web_verifications`；
3. 结合【用户当前真实持仓与 T+1 可卖股数（注意查看 `t1_settlement_phase` 区分盘中实时口径与盘后下一交易日交收后口径，并对照 `shares_at_prediction` 与 `trades_since_prediction` 识别用户在原推演后是否已主动执行减仓防守或加仓动作）】及原推演已锁定的【持仓应对预案（position_advice）】，给出克制的纪律执行对照指南（不另起炉灶发明新策略，仅供研究与纪律对照，不构成投资建议）。
纪律铁律：
- `summary` 字段仅客观描述盘面走势与原推演的偏差，严禁在 `summary` 中写入用户的个人持仓股数或成本价（保持主摘要客观盲测属性）；个人仓位相关提示只允许写在 `action_detail` 中。
- 当 `recommend_revision` 为 true 或 `severity` 为 `BLACK_SWAN`，或原推演评级为 `关灯预警`/`关灯吃面` 时，严禁输出 `WATCH_BUY`（买入/加仓）！
- 当用户当前空仓（`shares == 0`）时，严禁输出卖出/减仓类代码；当可卖股数 `sellable_shares == 0` 且持有仓位（盘中受 A 股 T+1 限制）时，不可建议当日卖出，应选 `T1_LOCKED_HOLD` 或 `HOLD_WAIT`。
{SAFETY_RULE}
{LIGHT_CHECK_SCHEMA_BLOCK}"""


def build_light_check_system_prompt(
    prompt_overrides: dict[str, str] | None = None,
    use_google_search: bool = False,
) -> str:
    from src.prompts_registry import get_custom_instruction

    schema_blk = LIGHT_CHECK_GROUNDED_SCHEMA_BLOCK if use_google_search else LIGHT_CHECK_SCHEMA_BLOCK
    custom = get_custom_instruction("midweek_check", prompt_overrides)
    if not custom:
        if use_google_search:
            return LIGHT_CHECK_SYSTEM.replace(LIGHT_CHECK_SCHEMA_BLOCK, schema_blk)
        return LIGHT_CHECK_SYSTEM
    return f"""【角色：A股周中轻量巡检员】
{custom}
{SAFETY_RULE}
{schema_blk}"""


def _extract_iso_date_prefix(raw_dt: Any) -> str:
    m = re.search(r"(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})", str(raw_dt or "").strip())
    if not m:
        return ""
    return f"{int(m.group(1)):04d}-{int(m.group(2)):02d}-{int(m.group(3)):02d}"


def _resolve_midweek_after_date(pred: dict[str, Any]) -> str:
    """Resolve strict anchor cutoff `YYYY-MM-DD` so pre-prediction stale announcements/news never leak into midweek checks."""
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    latest_close = _extract_iso_date_prefix(time_ctx.get("latest_close_date"))
    if latest_close:
        return latest_close
    m_wk = re.search(r"(\d{4})-W(\d{1,2})", str(pred.get("week_label") or ""), re.IGNORECASE)
    if m_wk:
        try:
            mon = date.fromisocalendar(int(m_wk.group(1)), int(m_wk.group(2)), 1)
            return (mon - timedelta(days=3)).isoformat()
        except ValueError:
            pass
    return _extract_iso_date_prefix(pred.get("created_at"))


_CN_TZ = timezone(timedelta(hours=8))


def _next_weekday(d: date) -> date:
    nxt = d + timedelta(days=1)
    while nxt.weekday() >= 5:
        nxt += timedelta(days=1)
    return nxt


def _effective_ashare_session_date(now_cn: datetime) -> date:
    d = now_cn.date()
    if d.weekday() >= 5 or now_cn.strftime("%H%M") >= "1500":
        return _next_weekday(d)
    return d


def _extract_raw_quote_date(quote: dict[str, Any] | None) -> str:
    qt = str((quote or {}).get("quote_time") or "").strip()
    digits = "".join(ch for ch in qt if ch.isdigit())
    if len(digits) >= 8:
        return f"{digits[:4]}-{digits[4:6]}-{digits[6:8]}"
    return ""


def _resolve_quote_trade_date(
    quote: dict[str, Any] | None,
    as_of_date: str | None = None,
    now_dt: datetime | None = None,
) -> str:
    """Resolve effective actionable A-share trading date for T+1 sellability.

    During an open weekday session (< 15:00 CST), shares bought on that session date are T+1 locked.
    Once the 15:00 CST close has passed (evening check, next-day pre-open before 09:30, or weekend),
    forward execution guidance targets the NEXT trading session where prior-session buys have settled T+1.
    """
    if as_of_date:
        s = str(as_of_date).strip()[:10]
        if len(s) == 8 and s.isdigit():
            return f"{s[:4]}-{s[4:6]}-{s[6:8]}"
        if len(s) >= 10:
            return s[:10]

    if now_dt is None:
        now_cn = datetime.now(_CN_TZ)
    elif now_dt.tzinfo is not None:
        now_cn = now_dt.astimezone(_CN_TZ)
    else:
        now_cn = now_dt.replace(tzinfo=_CN_TZ)

    raw_q_date = _extract_raw_quote_date(quote)
    qt = str((quote or {}).get("quote_time") or "").strip()
    digits = "".join(ch for ch in qt if ch.isdigit())
    if raw_q_date:
        try:
            quote_d = date.fromisoformat(raw_q_date)
            quote_hhmm = digits[8:12] if len(digits) >= 12 else ""
            now_d = now_cn.date()
            if quote_d == now_d:
                if quote_hhmm >= "1500" or quote_d.weekday() >= 5 or now_cn.strftime("%H%M") >= "1500":
                    return _next_weekday(quote_d).isoformat()
                return quote_d.isoformat()
            if now_d > quote_d:
                return _effective_ashare_session_date(now_cn).isoformat()
            if quote_hhmm >= "1500" or quote_d.weekday() >= 5:
                return _next_weekday(quote_d).isoformat()
            return quote_d.isoformat()
        except ValueError:
            pass
    return _effective_ashare_session_date(now_cn).isoformat()


def compute_t1_position_snapshot(
    db: Database,
    symbol: str,
    curr_price: float | None,
    as_of_date: str | None = None,
    after_anchor_date: str = "",
    pred_created_at: str = "",
) -> dict[str, Any]:
    """Compute real-time A-share position snapshot including T+1 sellable vs locked shares and post-prediction trades."""
    ref_date = _resolve_quote_trade_date(None, as_of_date=as_of_date)
    with db.connect() as conn:
        trade_rows = [
            dict(r)
            for r in conn.execute(
                "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC",
                (symbol,),
            ).fetchall()
        ]
    try:
        pos = compute_position(symbol, trade_rows).with_market_price(_safe_float(curr_price))
    except Exception:
        pos = {
            "symbol": symbol,
            "shares": 0.0,
            "avg_cost": 0.0,
            "diluted_cost": 0.0,
            "cost_basis": 0.0,
            "market_value": 0.0,
            "unrealized_pnl": 0.0,
            "unrealized_pnl_pct": 0.0,
            "realized_pnl": 0.0,
            "total_pnl": 0.0,
            "total_fees": 0.0,
            "trade_count": len(trade_rows),
        }

    total_shares = 0.0
    sellable_shares = 0.0
    today_bought_shares = 0.0
    for r in trade_rows:
        kind = str(r.get("trade_type") or "").upper()
        qty = float(r.get("shares") or 0.0)
        t_date = str(r.get("trade_date") or "").strip()[:10]
        if kind in {"INIT", "BONUS"}:
            total_shares += qty
            sellable_shares += qty
        elif kind == "BUY":
            total_shares += qty
            if t_date >= ref_date:
                today_bought_shares += qty
            else:
                sellable_shares += qty
        elif kind == "SELL":
            total_shares = max(0.0, total_shares - qty)
            sellable_shares = max(0.0, min(total_shares, sellable_shares - qty))

    final_shares = float(pos.get("shares") or 0.0)
    sellable_shares = round(max(0.0, min(final_shares, sellable_shares)), 4)
    t1_locked_shares = round(max(0.0, final_shares - sellable_shares), 4)

    trades_since_pred: list[dict[str, Any]] = []
    if after_anchor_date or pred_created_at:
        for r in trade_rows:
            kind = str(r.get("trade_type") or "").upper()
            if kind == "INIT":
                continue
            t_date = _extract_iso_date_prefix(r.get("trade_date"))
            t_created = str(r.get("created_at") or "").strip()
            is_post_trade_date = bool(after_anchor_date and t_date and t_date > after_anchor_date)
            is_post_logged = bool(pred_created_at and t_created and t_created > pred_created_at)
            if is_post_trade_date or is_post_logged:
                item: dict[str, Any] = {
                    "trade_date": t_date or str(r.get("trade_date") or "").strip()[:10],
                    "trade_type": kind,
                    "shares": round(float(r.get("shares") or 0.0), 4),
                    "price": round(float(r.get("price") or 0.0), 4),
                }
                note_s = str(r.get("note") or "").strip()
                if note_s:
                    item["note"] = note_s[:60]
                trades_since_pred.append(item)

    return {
        **pos,
        "as_of_date": ref_date,
        "sellable_shares": sellable_shares,
        "t1_locked_shares": t1_locked_shares,
        "today_bought_shares": round(today_bought_shares, 4),
        "trades_since_prediction": trades_since_pred,
    }


def _build_disciplined_action_guide(
    parsed: dict[str, Any],
    *,
    severity: str,
    recommend_revision: bool,
    pred: dict[str, Any],
    pos_snap: dict[str, Any],
    curr_price: float | None,
) -> dict[str, Any]:
    """Normalize LLM action output and enforce hard A-share T+1 & risk-control guardrails."""
    raw_ag = parsed.get("action_guide") if isinstance(parsed.get("action_guide"), dict) else {}
    code = str(raw_ag.get("code") or parsed.get("action_code") or "").strip().upper()
    matched_pb = str(raw_ag.get("matched_playbook") or parsed.get("matched_playbook") or "").strip()
    detail = str(raw_ag.get("detail") or parsed.get("action_detail") or "").strip()

    shares = float(pos_snap.get("shares") or 0.0)
    sellable = float(pos_snap.get("sellable_shares") or 0.0)
    t1_locked = float(pos_snap.get("t1_locked_shares") or 0.0)
    support = _safe_float(pred.get("support_price"))
    resistance = _safe_float(pred.get("resistance_price"))
    cp = _safe_float(curr_price)
    pa = pred.get("position_advice") if isinstance(pred.get("position_advice"), dict) else {}

    rating = str(pred.get("lights_rating") or "")
    direction = str(pred.get("expected_direction") or "").upper()
    is_bearish_pred = ("关灯" in rating) or (direction == "DOWN")
    high_risk = recommend_revision or (severity == "BLACK_SWAN")

    near_or_below_sup = bool(cp is not None and support is not None and support > 0 and cp <= support * 1.012)
    broke_sup = bool(cp is not None and support is not None and cp <= support)
    near_or_above_res = bool(cp is not None and resistance is not None and resistance > 0 and cp >= resistance * 0.988)

    # 1. Deterministic baseline inference when model/mock omits action_code
    if code not in ACTION_SPECS:
        if high_risk:
            if shares <= 0:
                code = "PAUSE_AND_REVISE"
            elif sellable <= 0:
                code = "T1_LOCKED_HOLD"
            elif broke_sup or severity == "BLACK_SWAN":
                code = "DEFENSIVE_TRIM"
            else:
                code = "PAUSE_AND_REVISE"
        elif shares <= 0:
            code = "WATCH_BUY" if (near_or_below_sup and not is_bearish_pred and severity == "NORMAL") else "EMPTY_WAIT"
        else:
            if broke_sup and severity != "NORMAL":
                code = "DEFENSIVE_TRIM" if sellable > 0 else "T1_LOCKED_HOLD"
            elif near_or_above_res:
                code = "PARTIAL_TAKE_PROFIT" if sellable > 0 else "T1_LOCKED_HOLD"
            elif near_or_below_sup and not is_bearish_pred and severity == "NORMAL":
                code = "WATCH_BUY"
            else:
                code = "HOLD_WAIT"

    t1_override_applied = False

    # 2. Hard Guardrail: Broken thesis / high-risk check NEVER recommends buying
    if high_risk and code == "WATCH_BUY":
        if shares <= 0:
            code = "PAUSE_AND_REVISE"
        elif sellable <= 0:
            code = "T1_LOCKED_HOLD"
            t1_override_applied = True
        else:
            code = "DEFENSIVE_TRIM" if (broke_sup or severity == "BLACK_SWAN") else "PAUSE_AND_REVISE"
        detail = ""

    # 3. Hard Guardrail: Bearish original verdict NEVER recommends dip-buying in light check
    if is_bearish_pred and code == "WATCH_BUY":
        code = "EMPTY_WAIT" if shares <= 0 else ("DEFENSIVE_TRIM" if (broke_sup and sellable > 0) else "HOLD_WAIT")
        detail = ""

    # 4. Hard Guardrail: Empty position (0 shares) cannot hold/sell/trim/T+1-lock
    if shares <= 0 and code in {"HOLD_WAIT", "PARTIAL_TAKE_PROFIT", "DEFENSIVE_TRIM", "T1_LOCKED_HOLD"}:
        code = "PAUSE_AND_REVISE" if high_risk else "EMPTY_WAIT"
        detail = ""

    # 5. Hard Guardrail: Held position (>0 shares) cannot be EMPTY_WAIT, and T+1 lock blocks same-day selling
    if shares > 0:
        if code == "EMPTY_WAIT":
            code = "PAUSE_AND_REVISE" if high_risk else "HOLD_WAIT"
            detail = ""
        if sellable <= 0 and code in {"PARTIAL_TAKE_PROFIT", "DEFENSIVE_TRIM"}:
            code = "T1_LOCKED_HOLD"
            t1_override_applied = True

    # 6. Fallback playbook label & detail grounded in original `position_advice`
    default_pb_map = {
        "HOLD_WAIT": ("缩量震荡处理", pa.get("if_sideways") or pa.get("action_summary") or "现价处于预设区间内，未触发关键突破或证伪，建议按原预案耐心持仓观察，减少盘中无效折腾。"),
        "EMPTY_WAIT": ("核心操作思路", pa.get("action_summary") or "当前空仓且未进入高性价比击球区，建议保持观望，等待回踩关键支撑或方向明朗。"),
        "WATCH_BUY": ("核心操作思路", pa.get("action_summary") or "原推演逻辑未破，现价回靠预设支撑观察区且无新增利空，可按原预案观察承接力度择机分批低吸，严控单次仓位。"),
        "PARTIAL_TAKE_PROFIT": ("突破压力位应对", pa.get("if_breakout_resistance") or pa.get("action_summary") or "现价已接近或突破预设压力区，可结合可卖仓位按原预案分批止盈兑现或留底仓观察放量持续性。"),
        "DEFENSIVE_TRIM": ("跌破支撑风控", pa.get("if_break_support") or pa.get("risk_control_line") or "盘中已触及支撑/风控预警条件，建议按原预案优先减仓防守、控制回撤，切勿逆势盲目摊平。"),
        "T1_LOCKED_HOLD": ("T+1 锁仓风控", pa.get("risk_control_line") or pa.get("if_break_support") or "今日新买入仓位受 A 股 T+1 限制当日可卖为 0 股，今日暂停追高或盲目补仓，重点盯防次日开盘承接后再按预案执行。"),
        "PAUSE_AND_REVISE": ("证伪风控暂停", pa.get("if_break_support") or "盘中出现证伪信号或重大异动，原推演前提可能已变；严禁盲目加仓抄底，建议暂停新建仓并先更新本周深度推演。"),
    }
    def_pb, def_detail = default_pb_map[code]
    if not matched_pb:
        matched_pb = def_pb
    if t1_override_applied:
        matched_pb = "T+1 锁仓风控"
        t1_note = f"当前持仓 {shares:g} 股均为今日买入（受 A 股 T+1 限制今日可卖 0 股），当日无法执行减仓；请勿盲目补仓摊平，重点盯防次日开盘承接并按风控线应对。"
        detail = t1_note if not detail else f"{t1_note}（原预案参考：{detail}）"
    elif not detail:
        detail = str(def_detail).strip()

    spec = ACTION_SPECS[code]
    return {
        "code": code,
        "label": spec["label"],
        "tone": spec["tone"],
        "matched_playbook": matched_pb,
        "detail": detail,
        "position_basis": {
            "shares": round(shares, 4),
            "sellable_shares": round(sellable, 4),
            "t1_locked_shares": round(t1_locked, 4),
            "avg_cost": round(float(pos_snap.get("avg_cost") or 0.0), 4),
            "unrealized_pnl_pct": round(float(pos_snap.get("unrealized_pnl_pct") or 0.0), 2),
        },
    }

_REVISION_JSON_BODY = """{
  "revision_reason": "一句话说明为何维持或修正前序版本裁决",
  "v1_audit": "对比前序版本哪些支柱经受住检验、哪些被新事实打破",
  "arbiter_narrative": "180~260字修正理由与本周剩余交易日节奏预判",
  "scenarios": [
    {"regime": "BULL_BREAKOUT", "probability_pct": 22, "low_pct": 1.6, "high_pct": 4.2, "trigger_condition": "放量突破确认门槛", "scenario_prose": "剩余交易日突破演化"},
    {"regime": "BASE_REGIME", "probability_pct": 52, "low_pct": -1.6, "high_pct": 1.6, "trigger_condition": "区间运行常态条件", "scenario_prose": "剩余交易日拉锯演化"},
    {"regime": "BEAR_BREAKDOWN", "probability_pct": 26, "low_pct": -4.2, "high_pct": -1.6, "trigger_condition": "破位止损风控门槛", "scenario_prose": "剩余交易日回撤演化"}
  ],
  "lights_rating": "吃大肉 | 小吃一口 | 震荡磨人 | 关灯预警 | 关灯吃面",
  "expected_direction": "UP | DOWN | SIDEWAYS",
  "expected_low_pct": 数字,
  "expected_high_pct": 数字,
  "confidence": 0到100整数,
  "support_price": 数字,
  "resistance_price": 数字,
  "invalidation_triggers": ["更新后的证伪条件1", "更新后的证伪条件2"],
  "verdict_summary": "一句话修正后终审结论",
  "detailed_rationale": "180~260字修正理由与本周剩余交易日节奏预判"
}"""

REVISION_SYSTEM = f"""你是【周中深度修正终裁官（Mid-Week Bayesian Revision Arbiter）】，正在处理周中异动或支柱破损后的【深度修正裁决（v2+）】。
你将看到：原始推演结论 + 最新实时数据与新增事件（你可以启用联网搜索核实突发事件）。
要求：
1. 客观评估原版本核心支柱与三态分支是否已被证伪；不要为了面子死守原判，也不要被盘中未放量噪音吓倒。
2. 依然严格盲测（忽略用户持仓成本），针对本周剩余交易日重新给出无缝衔接的三态概率剧本（概率和为 100）与刚性可验证裁决。
{SAFETY_RULE}
严格在 ```json ``` 代码块中输出 JSON 对象：
```json
{_REVISION_JSON_BODY}
```"""


def build_revision_system_prompt(prompt_overrides: dict[str, str] | None = None) -> str:
    from src.prompts_registry import get_custom_instruction

    custom = get_custom_instruction("midweek_revision", prompt_overrides)
    if not custom:
        return REVISION_SYSTEM
    return f"""【角色：周中深度修正终裁官】
{custom}
{SAFETY_RULE}
严格在 ```json ``` 代码块中输出 JSON 对象：
```json
{_REVISION_JSON_BODY}
```"""


async def run_midweek_light_check(
    db: Database,
    prediction_id: int,
    user_note: str = "",
    deepseek_client: DeepSeekClient | None = None,
    live_quote_override: dict[str, Any] | None = None,
    skip_external_fetch: bool = False,
    as_of_date: str | None = None,
) -> dict[str, Any]:
    """Tier 1 lightweight check using Python + DeepSeek."""
    pred = get_prediction_detail(db, prediction_id)
    code = pred["symbol"]
    name = pred["stock_name"]
    norm = normalize_a_share_symbol(code)

    all_settings = db.get_all_settings()
    from src.prompts_registry import parse_prompt_overrides

    prompt_overrides = parse_prompt_overrides(all_settings)
    search_provider_name = (all_settings.get("search_provider") or "gemini_search").strip().lower()
    tracker = TokenTracker(search_provider=search_provider_name)
    search_client: Any = None
    if deepseek_client is None:
        _, deepseek_client, search_client = build_clients_from_settings(all_settings)
        # `build_clients_from_settings` sets `cleaning_client.enable_search = False` for offline JSON cleaning stages;
        # when Gemini Search is the active search provider, enable native Google Search on a shallow patrol clone
        # so midweek patrol runs in 1 context-aware call instead of a redundant 2-call blind pre-search!
        if (
            isinstance(deepseek_client, GeminiClient)
            and not getattr(deepseek_client, "enable_search", False)
            and isinstance(search_client, GeminiSearchClient)
            and getattr(search_client, "enabled", False)
            and str(all_settings.get("gemini_enable_search", "true")).lower() == "true"
        ):
            patrol_cli = copy.copy(deepseek_client)
            patrol_cli.enable_search = True
            deepseek_client = patrol_cli

    if live_quote_override is not None:
        quote = live_quote_override
    elif skip_external_fetch:
        quote = (pred.get("data_packet") or {}).get("quote")
    else:
        quotes = await asyncio.to_thread(fetch_tencent_quotes, [norm.tx_code], 6.0)
        quote = quotes.get(code)

    after_anchor_date = _resolve_midweek_after_date(pred)
    dp_meta = pred.get("data_packet") or {}
    pred_is_intraday = bool((dp_meta.get("time_ctx") or {}).get("is_intraday"))
    pred_as_of_norm = str(dp_meta.get("as_of") or pred.get("created_at") or "").strip().replace("T", " ")[:19]
    known_ann_titles = {
        str(ev.get("text") or "").split("] ", 1)[-1].strip()
        for ev in (dp_meta.get("evidence_items") or [])
        if isinstance(ev, dict) and ev.get("source") == "em_announcements"
    } - {""}
    known_news_titles = {
        str(ev.get("text") or "").split(" — ", 1)[0].strip()
        for ev in (dp_meta.get("evidence_items") or [])
        if isinstance(ev, dict) and ev.get("source") == "em_stock_news"
    } - {""}
    use_direct_gemini_search = (
        isinstance(deepseek_client, GeminiClient)
        and bool(getattr(deepseek_client, "enable_search", False))
        and not skip_external_fetch
        and (
            search_provider_name == "gemini_search"
            or search_client is None
            or not getattr(search_client, "enabled", False)
        )
    )

    web_items: list[dict[str, Any]] = []
    intraweek_bars: list[dict[str, Any]] = []
    if skip_external_fetch:
        ann_items, news_items, cls_items = [], [], []
    else:
        async def _fetch_mw_web() -> list[dict[str, Any]]:
            # When using GeminiClient directly with native Google Search enabled, skip separate blind pre-search
            # so the patrol model searches directly with full awareness of invalidation_triggers, price_alerts & user_note!
            if use_direct_gemini_search:
                return []
            if search_client is None or not getattr(search_client, "enabled", False):
                return []
            mw_q = f"{name} {code} {(user_note or '').strip() or '最新公告 异动 消息'}".strip()
            try:
                if hasattr(search_client, "search"):
                    try:
                        rows = await search_client.search(
                            mw_q, count=5, timeout=90.0, after_date=after_anchor_date
                        )
                    except TypeError:
                        rows = await search_client.search(mw_q, count=5, timeout=90.0)
                    if hasattr(search_client, "drain_responses"):
                        for sr in search_client.drain_responses():
                            tracker.add("midweek_web_search", sr)
                            billed = (
                                int(getattr(sr, "web_search_requests", 0) or 0)
                                if (sr.prompt_tokens > 0 or getattr(sr, "web_search_requests", 0))
                                else 1
                            )
                            if billed > 0:
                                tracker.add_search(billed, provider=getattr(search_client, "search_provider_id", "gemini_search"))
                    else:
                        tracker.add_search(1, provider=search_provider_name)
                    return rows if isinstance(rows, list) else []
                if hasattr(search_client, "research_dispute_round2"):
                    res = await search_client.research_dispute_round2(
                        stock_name=name,
                        code=code,
                        queries=[("周中快检", mw_q)],
                        timeout=90.0,
                    )
                    for sr in res.get("responses") or []:
                        tracker.add("midweek_web_search", sr)
                    if int(res.get("calls") or 0) > 0:
                        tracker.add_search(int(res["calls"]), provider=getattr(search_client, "search_provider_id", "gemini_search"))
                    items = list(res.get("items") or [])
                    if not items:
                        for gs in (res.get("grounding_sources") or [])[:4]:
                            items.append(
                                {
                                    "title": gs.get("title") or gs.get("url") or "联网溯源",
                                    "url": gs.get("url") or "",
                                    "snippet": "",
                                    "site": "Google检索",
                                    "date": "",
                                }
                            )
                    return items
            except Exception:
                return []
            return []

        async def _fetch_mw_klines() -> dict[str, Any]:
            try:
                return await fetch_tx_kline_async(norm.tx_code, period="day", count=10, adjust="qfq")
            except Exception:
                return {"status": "failed", "bars": []}

        ann_res, news_res, cls_res, web_res, kline_res = await asyncio.gather(
            fetch_stock_announcements(code, limit=8),
            fetch_stock_news(code, name, limit=10),
            fetch_cls_telegraph(limit=10),
            _fetch_mw_web(),
            _fetch_mw_klines(),
        )

        def _is_post_anchor(dt_val: Any) -> bool:
            raw_s = str(dt_val or "").strip().replace("T", " ")
            d = _extract_iso_date_prefix(raw_s)
            if not d or not after_anchor_date:
                return True
            if d > after_anchor_date:
                return True
            if pred_is_intraday and d == after_anchor_date:
                # If timestamp includes HH:MM, require strictly after the intraday packet capture timestamp
                m_hm = re.search(r"\d{4}[-/年]\d{1,2}[-/月]\d{1,2}[日\s]+(\d{2}:\d{2}(?::\d{2})?)", raw_s)
                if m_hm and len(pred_as_of_norm) >= 16:
                    hm = m_hm.group(1)
                    cmp_ts = f"{d} {hm}"
                    return cmp_ts > pred_as_of_norm[: len(cmp_ts)]
                return True
            return False

        ann_items = [
            a
            for a in (ann_res.get("items") or [])
            if isinstance(a, dict)
            and _is_post_anchor(a.get("date"))
            and str(a.get("title") or "").strip() not in known_ann_titles
        ][:6]
        news_items = [
            n
            for n in (news_res.get("items") or [])
            if isinstance(n, dict)
            and _is_post_anchor(n.get("date") or n.get("time"))
            and (not pred_is_intraday or str(n.get("title") or "").strip() not in known_news_titles)
        ][:6]
        cls_items = [
            c
            for c in (cls_res.get("items") or [])
            if isinstance(c, dict) and _is_post_anchor(c.get("time") or c.get("date"))
        ][:10]
        web_items = [
            w
            for w in (web_res or [])
            if isinstance(w, dict) and _is_post_anchor(w.get("date"))
        ][:5]
        for b in (kline_res.get("bars") or []):
            if isinstance(b, dict):
                b_dt = _extract_iso_date_prefix(b.get("date"))
                is_new_bar = (b_dt >= after_anchor_date) if pred_is_intraday else (b_dt > after_anchor_date)
                if b_dt and (not after_anchor_date or is_new_bar):
                    amt_raw = _safe_float(b.get("amount"))
                    intraweek_bars.append(
                        {
                            "date": b_dt,
                            "open": _safe_float(b.get("open")),
                            "high": _safe_float(b.get("high")),
                            "low": _safe_float(b.get("low")),
                            "close": _safe_float(b.get("close")),
                            "change_pct": _safe_float(b.get("change_pct")),
                            "turnover_pct": _safe_float(b.get("turnover_pct")),
                            "amount_yi": round(amt_raw / 1e8, 2) if (amt_raw and amt_raw > 1e6) else amt_raw,
                        }
                    )

    base_price = ((pred.get("data_packet") or {}).get("quote") or {}).get("price") or (
        (pred.get("data_packet") or {}).get("technicals") or {}
    ).get("last_close")
    curr_price = (quote or {}).get("price")
    today_open = _safe_float((quote or {}).get("open"))
    today_high = _safe_float((quote or {}).get("high"))
    today_low = _safe_float((quote or {}).get("low"))
    today_amount_wan = _safe_float((quote or {}).get("amount_wan"))
    today_amount_yi = round(today_amount_wan / 10000.0, 2) if today_amount_wan is not None else None
    today_turnover_pct = _safe_float((quote or {}).get("turnover_pct"))
    pct_since_pred = (
        round(((float(curr_price) - float(base_price)) / float(base_price)) * 100.0, 2)
        if (curr_price and base_price and float(base_price) > 0)
        else None
    )

    support = pred.get("support_price")
    resistance = pred.get("resistance_price")
    price_alerts: list[str] = []
    if curr_price is not None and support is not None:
        if float(curr_price) <= float(support):
            price_alerts.append(f"现价 {curr_price} 已触及/跌破预设支撑位 {support}")
        elif today_low is not None and today_low <= float(support):
            price_alerts.append(f"盘中最低价 {today_low} 曾下探触及/刺穿预设支撑位 {support}（现价 {curr_price} 已收回）")
    if curr_price is not None and resistance is not None:
        if float(curr_price) >= float(resistance):
            price_alerts.append(f"现价 {curr_price} 已突破预设压力位 {resistance}")
        elif today_high is not None and today_high >= float(resistance):
            price_alerts.append(f"盘中最高价 {today_high} 曾上探触及/突破预设压力位 {resistance}（现价 {curr_price} 回落）")
    if quote and quote.get("change_pct") is not None and abs(float(quote["change_pct"])) >= 5.0:
        price_alerts.append(f"当日大幅波动 {quote['change_pct']}%")

    raw_quote_date = _extract_raw_quote_date(quote)
    resolved_trade_date = _resolve_quote_trade_date(quote, as_of_date=as_of_date)
    is_post_close_rollover = bool(not as_of_date and raw_quote_date and resolved_trade_date > raw_quote_date)
    ref_price_for_pos = curr_price if curr_price is not None else base_price
    pos_snap = compute_t1_position_snapshot(
        db,
        code,
        ref_price_for_pos,
        as_of_date=resolved_trade_date,
        after_anchor_date=after_anchor_date,
        pred_created_at=str(pred.get("created_at") or "").strip(),
    )

    raw_pa = pred.get("position_advice") if isinstance(pred.get("position_advice"), dict) else {}
    orig_pos_snap = raw_pa.get("position_snapshot") if isinstance(raw_pa.get("position_snapshot"), dict) else {}
    trades_since_pred = pos_snap.get("trades_since_prediction") or []
    if "shares" in orig_pos_snap and orig_pos_snap.get("shares") is not None:
        shares_at_pred = round(float(orig_pos_snap.get("shares") or 0.0), 4)
    else:
        calc_delta = sum(
            (
                float(t.get("shares") or 0.0)
                if t.get("trade_type") in {"BUY", "BONUS"}
                else (-float(t.get("shares") or 0.0) if t.get("trade_type") == "SELL" else 0.0)
            )
            for t in trades_since_pred
        )
        shares_at_pred = round(max(0.0, float(pos_snap["shares"]) - calc_delta), 4)
    net_shares_delta = round(float(pos_snap["shares"]) - shares_at_pred, 4)
    orig_playbook = {
        k: raw_pa.get(k)
        for k in (
            "position_status",
            "action_summary",
            "if_breakout_resistance",
            "if_break_support",
            "if_sideways",
            "risk_control_line",
        )
        if raw_pa.get(k)
    }

    is_v3_pred = str(pred.get("architecture_ver") or "") == "stresstest_v3"
    arb_obj = (
        (pred.get("arbiter") or pred.get("judge_r2") or {})
        if isinstance(pred.get("arbiter") or pred.get("judge_r2"), dict)
        else {}
    )
    orig_pred_ctx: dict[str, Any] = {
        "version": pred["version"],
        "architecture_ver": pred.get("architecture_ver") or "mad_v2",
        "created_at": pred["created_at"],
        "lights_rating": pred["lights_rating"],
        "expected_direction": pred["expected_direction"],
        "expected_range_pct": [pred["expected_low_pct"], pred["expected_high_pct"]],
        "support_price": support,
        "resistance_price": resistance,
        "invalidation_triggers": pred["invalidation_triggers"],
        "verdict_summary": arb_obj.get("verdict_summary", ""),
    }
    load_bearing_ids: set[str] = set()
    if is_v3_pred:
        if isinstance(arb_obj.get("scenarios"), list) and arb_obj["scenarios"]:
            orig_pred_ctx["regime_scenarios"] = arb_obj["scenarios"]
        thesis_obj = pred.get("thesis") if isinstance(pred.get("thesis"), dict) else {}
        stress_obj = pred.get("stress_test") if isinstance(pred.get("stress_test"), dict) else {}
        audit_by_id = {
            str(a.get("pillar_id") or "").strip().upper(): str(a.get("verdict") or "WEAKENED").strip().upper()
            for a in (stress_obj.get("pillar_audits") or [])
            if isinstance(a, dict) and a.get("pillar_id")
        }
        pillars_ctx = []
        for idx_p, p_it in enumerate(thesis_obj.get("pillars") or [], start=1):
            if not isinstance(p_it, dict):
                continue
            pid = str(p_it.get("id") or f"P{idx_p}").strip().upper()
            st_v = audit_by_id.get(pid, "SURVIVED")
            if st_v in {"SURVIVED", "WEAKENED"}:
                load_bearing_ids.add(pid)
            pillars_ctx.append(
                {
                    "pillar_id": pid,
                    "title": p_it.get("title"),
                    "weight": p_it.get("weight"),
                    "stress_verdict": st_v,
                    "falsifiable_premise": p_it.get("falsifiable_premise"),
                }
            )
        if pillars_ctx:
            orig_pred_ctx["load_bearing_pillars"] = pillars_ctx

    user_prompt = json.dumps(
        {
            "stock": f"{name}({code})",
            "week_label": pred["week_label"],
            "original_prediction": orig_pred_ctx,
            "original_position_advice": orig_playbook,
            "user_position": {
                "as_of_date": pos_snap["as_of_date"],
                "t1_settlement_phase": (
                    f"上一交易日({raw_quote_date})已收盘，以下可卖股数按下一交易日({pos_snap['as_of_date']})开盘 T+1 交收后口径计算"
                    if is_post_close_rollover
                    else f"按当前交易日({pos_snap['as_of_date']})盘中 T+1 口径计算"
                ),
                "shares": pos_snap["shares"],
                "sellable_shares": pos_snap["sellable_shares"],
                "t1_locked_shares": pos_snap["t1_locked_shares"],
                "shares_at_prediction": shares_at_pred,
                "net_shares_change_since_prediction": net_shares_delta,
                "trades_since_prediction": trades_since_pred,
                "avg_cost": pos_snap["avg_cost"],
                "unrealized_pnl": pos_snap["unrealized_pnl"],
                "unrealized_pnl_pct": pos_snap["unrealized_pnl_pct"],
            },
            "search_mandate": (
                f"本次巡检必须至少发起 1 次 Google Search 联网检索，核实 {(pred_as_of_norm + ' 盘中推演') if pred_is_intraday else (after_anchor_date or '原推演')} 之后 {name}({code}) 的最新公司动态、互动平台回复或所属行业高频指标/海外通报（若 user_note 非空则优先围绕备注检索），切勿跳过联网检索。"
                if use_direct_gemini_search
                else ""
            ),
            "current_state": {
                "after_anchor_date": after_anchor_date,
                "latest_quote_session_date": raw_quote_date,
                "base_price_at_pred": base_price,
                "current_price": curr_price,
                "today_open": today_open,
                "today_high": today_high,
                "today_low": today_low,
                "pct_since_pred": pct_since_pred,
                "today_change_pct": (quote or {}).get("change_pct"),
                "today_amount_yi": today_amount_yi,
                "today_amount_wan": today_amount_wan,
                "today_turnover_pct": today_turnover_pct,
                "quote_time": (quote or {}).get("quote_time") or "",
                "intraweek_daily_bars": intraweek_bars,
                "price_alerts": price_alerts,
                "user_note": user_note,
            },
            "recent_announcements": ann_items[:6],
            "recent_stock_news": [
                {"index": idx, **n} for idx, n in enumerate(news_items[:6])
            ],
            "recent_cls_telegraph": [
                {"index": idx, **c} for idx, c in enumerate(cls_items[:10])
            ],
            "recent_web_search": web_items[:5],
        },
        ensure_ascii=False,
    )

    sys_prompt = build_light_check_system_prompt(prompt_overrides, use_google_search=use_direct_gemini_search)
    if use_direct_gemini_search:
        resp = await deepseek_client.generate(
            system_prompt=sys_prompt,
            user_prompt=user_prompt,
            temperature=0.15,
            use_google_search=True,
            json_mode=False,
            timeout=150.0,
            thinking_budget=2048,
        )
        tracker.add("midweek_light_check", resp)
        try:
            parsed = extract_json_object(resp.text)
        except ValueError:
            fix_resp = await deepseek_client.generate(
                system_prompt="你是严格的 JSON 格式化器。将输入内容无损整理为一个合法 JSON 对象，不加任何解释。",
                user_prompt=resp.text,
                temperature=0.0,
                use_google_search=False,
                json_mode=True,
                timeout=60.0,
                thinking_budget=256,
            )
            tracker.add("midweek_light_check", fix_resp)
            parsed = extract_json_object(fix_resp.text)
        # Deterministic guarantee: if direct Gemini call unexpectedly skipped `google_search` (`web_search_requests == 0`),
        # execute 1 guaranteed search via `search_client` so every midweek check always verifies fresh external intel.
        if (
            not (getattr(resp, "grounding_sources", None) or [])
            and int(getattr(resp, "web_search_requests", 0) or 0) == 0
            and search_client is not None
            and getattr(search_client, "enabled", False)
            and hasattr(search_client, "search")
        ):
            fb_q = f"{name} {code} {(user_note or '').strip() or '最新动态 行业高频数据 互动平台'}".strip()
            try:
                try:
                    fb_rows = await search_client.search(
                        fb_q, count=4, timeout=75.0, after_date=after_anchor_date
                    )
                except TypeError:
                    fb_rows = await search_client.search(fb_q, count=4, timeout=75.0)
                if hasattr(search_client, "drain_responses"):
                    for sr in search_client.drain_responses():
                        tracker.add("midweek_web_search", sr)
                        billed = (
                            int(getattr(sr, "web_search_requests", 0) or 0)
                            if (sr.prompt_tokens > 0 or getattr(sr, "web_search_requests", 0))
                            else 1
                        )
                        if billed > 0:
                            tracker.add_search(billed, provider="gemini_search")
                else:
                    tracker.add_search(1, provider=search_provider_name)
                if isinstance(fb_rows, list):
                    web_items = [
                        w
                        for w in fb_rows
                        if isinstance(w, dict)
                        and (
                            not _extract_iso_date_prefix(w.get("date"))
                            or not after_anchor_date
                            or (
                                _extract_iso_date_prefix(w.get("date")) >= after_anchor_date
                                if pred_is_intraday
                                else _extract_iso_date_prefix(w.get("date")) > after_anchor_date
                            )
                        )
                    ][:5]
            except Exception:
                pass
    else:
        resp = await deepseek_client.chat(
            system_prompt=sys_prompt,
            user_prompt=user_prompt,
            temperature=0.15,
            json_mode=True,
        )
        tracker.add("midweek_light_check", resp)
        parsed = extract_json_object(resp.text)

    severity = str(parsed.get("severity") or "NORMAL").upper()
    if severity not in {"NORMAL", "WARNING", "BLACK_SWAN"}:
        severity = "NORMAL"

    raw_regime = str(parsed.get("active_regime") or "").strip().upper()
    valid_regimes = {"BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN", "UNCONFIRMED_NOISE"}
    if raw_regime in valid_regimes:
        active_regime = raw_regime
    elif curr_price is not None and support is not None and float(curr_price) < float(support):
        active_regime = "BEAR_BREAKDOWN"
    elif curr_price is not None and resistance is not None and float(curr_price) >= float(resistance):
        active_regime = "BULL_BREAKOUT"
    else:
        active_regime = "BASE_REGIME"

    pillar_health: list[dict[str, str]] = []
    raw_ph = parsed.get("pillar_health")
    if isinstance(raw_ph, list):
        for ph_it in raw_ph[:6]:
            if not isinstance(ph_it, dict):
                continue
            pid = str(ph_it.get("pillar_id") or "").strip().upper()
            pst = str(ph_it.get("status") or "INTACT").strip().upper()
            if not pid:
                continue
            if pst not in {"INTACT", "CHALLENGED", "BROKEN"}:
                pst = "CHALLENGED"
            pillar_health.append(
                {
                    "pillar_id": pid,
                    "status": pst,
                    "note": str(ph_it.get("note") or "").strip()[:80],
                }
            )

    recommend_revision = bool(parsed.get("recommend_revision"))
    trigger_hit = 1 if (parsed.get("trigger_hit") or (price_alerts and severity != "NORMAL")) else 0
    broken_load_bearing = any(
        ph_it["status"] == "BROKEN" and (not load_bearing_ids or ph_it["pillar_id"] in load_bearing_ids)
        for ph_it in pillar_health
    )
    if broken_load_bearing:
        recommend_revision = True
        trigger_hit = 1
        if severity == "NORMAL":
            severity = "WARNING"
    summary = str(parsed.get("summary") or "")
    action_guide = _build_disciplined_action_guide(
        parsed,
        severity=severity,
        recommend_revision=recommend_revision,
        pred=pred,
        pos_snap=pos_snap,
        curr_price=_safe_float(curr_price),
    )
    ts = now_iso()

    materials: list[dict[str, str]] = []
    seen_mat_urls: set[str] = set()
    title_to_mat_idx: dict[str, int] = {}

    def _norm_mat_title(raw_t: str) -> str:
        return re.sub(r"[\s\W_]+", "", str(raw_t or "").lower())[:48]

    def _push_material(kind: str, title: str, snippet: str = "", url: str = "", date_s: str = "", source_s: str = "") -> None:
        t = str(title or "").strip()
        s = str(snippet or "").strip()
        u = str(url or "").strip()
        if not t and not s:
            return
        display_t = t or s[:48]
        t_key = f"{kind}::{_norm_mat_title(display_t)}"
        if t_key in title_to_mat_idx:
            existing = materials[title_to_mat_idx[t_key]]
            # Always upgrade an existing URL-less duplicate with the real clickable URL & richer snippet!
            if u and not existing.get("url"):
                existing["url"] = u
                seen_mat_urls.add(u)
            if len(s) > len(existing.get("snippet") or ""):
                existing["snippet"] = s[:240]
            return
        if u and u in seen_mat_urls and "vertexaisearch.cloud.google.com/grounding" not in u.lower():
            return
        if u:
            seen_mat_urls.add(u)
        title_to_mat_idx[t_key] = len(materials)
        materials.append(
            {
                "kind": kind,
                "title": display_t,
                "snippet": s[:240],
                "url": u,
                "date": str(date_s or "").strip()[:16],
                "source": str(source_s or "").strip(),
            }
        )

    def _pick_valid_indices(raw_indices: Any, total: int, fallback_all: bool = False) -> list[int]:
        if not isinstance(raw_indices, list):
            return list(range(min(4, total))) if fallback_all else []
        out_i: list[int] = []
        for v in raw_indices:
            try:
                iv = int(v)
            except (TypeError, ValueError):
                continue
            if 0 <= iv < total and iv not in out_i:
                out_i.append(iv)
        return out_i

    resp_gs = getattr(resp, "grounding_sources", []) or []
    assigned_mw_gs_urls: set[str] = set()
    added_wv = 0
    # Push pre-searched `web_items` (which already carry verified URLs) BEFORE model `web_verifications`,
    # and only read `web_verifications` when direct Google Search ran or `web_items` was empty
    for w in web_items[:5]:
        if isinstance(w, dict):
            _push_material(
                "联网检索",
                w.get("title") or "",
                w.get("snippet") or "",
                w.get("url") or "",
                w.get("date") or "",
                w.get("site") or "联网检索",
            )
    for wv in (parsed.get("web_verifications") or [])[:6]:
        if isinstance(wv, dict) and str(wv.get("title") or "").strip():
            w_site = str(wv.get("site") or "Google Search").strip()
            w_dom = str(wv.get("domain") or "").strip()
            w_url = str(wv.get("url") or "").strip()
            if not w_url or not w_url.startswith(("http://", "https://")):
                w_url = _match_grounding_url(w_site, resp_gs, domain=w_dom, prefer_unused=assigned_mw_gs_urls)
            _push_material(
                "联网检索",
                wv.get("title") or "",
                wv.get("snippet") or "",
                w_url,
                wv.get("date") or "",
                w_site,
            )
            added_wv += 1
    # Only surface raw grounding chunks as fallback when the model performed grounded search without structured `web_verifications`
    if added_wv == 0 and not web_items:
        for gs in resp_gs[:4]:
            if isinstance(gs, dict) and str(gs.get("url") or "").strip():
                g_dom = str(gs.get("title") or "Google Search").strip()
                _push_material("联网检索", f"Google 联网检索来源（{g_dom}）", "", gs.get("url") or "", "", g_dom)
    for a in ann_items[:4]:
        if isinstance(a, dict):
            _push_material("公司公告", a.get("title") or "", a.get("category") or "", "", a.get("date") or "", "交易所公告")

    kept_news_idx = _pick_valid_indices(parsed.get("relevant_news_indices"), len(news_items[:6]), fallback_all=True)
    for ni in kept_news_idx[:4]:
        n = news_items[ni]
        if isinstance(n, dict):
            _push_material(
                "个股资讯",
                n.get("title") or "",
                n.get("snippet") or "",
                n.get("url") or "",
                n.get("date") or "",
                n.get("source") or "财经资讯",
            )

    # Strictly display ONLY telegraphs explicitly selected by the patrol LLM (`relevant_telegraph_indices`),
    # preventing unrelated rolling flashes (e.g. GPT demos, unrelated sectors) from cluttering the UI!
    kept_tel_idx = _pick_valid_indices(parsed.get("relevant_telegraph_indices"), len(cls_items[:10]), fallback_all=False)
    for ci in kept_tel_idx[:4]:
        c_it = cls_items[ci]
        if isinstance(c_it, dict):
            _push_material(
                "财联社电报",
                c_it.get("title") or (c_it.get("content") or "")[:42],
                c_it.get("content") or "",
                "",
                c_it.get("time") or c_it.get("date") or "",
                "财联社",
            )

    token_usage = tracker.summary()
    raw_news_payload = {
        "price_alerts": price_alerts,
        "matched_events": parsed.get("matched_events") or [],
        "recommend_revision": recommend_revision,
        "active_regime": active_regime,
        "pillar_health": pillar_health,
        "action_guide": action_guide,
        "materials": materials,
        "user_note": user_note,
        "tokens": token_usage["total_tokens"],
        "token_usage": token_usage,
    }

    with db.connect() as conn:
        cur = conn.execute(
            """
            INSERT INTO midweek_checks (
                prediction_id, symbol, check_time, current_price, pct_since_pred,
                trigger_hit, severity, active_regime, pillar_health_json,
                summary, raw_news_json, revised_prediction_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)
            """,
            (
                prediction_id,
                code,
                ts,
                _safe_float(curr_price),
                pct_since_pred,
                trigger_hit,
                severity,
                active_regime,
                json.dumps(pillar_health, ensure_ascii=False),
                summary,
                json.dumps(raw_news_payload, ensure_ascii=False),
            ),
        )
        check_id = int(cur.lastrowid)

    db.record_usage_event(
        op_type="CHECK",
        op_label="快检",
        symbol=code,
        stock_name=name,
        ref_id=check_id,
        token_usage=token_usage,
        created_at=ts,
    )

    return {
        "id": check_id,
        "prediction_id": prediction_id,
        "symbol": code,
        "model": getattr(deepseek_client, "model", ""),
        "check_time": ts,
        "current_price": curr_price,
        "pct_since_pred": pct_since_pred,
        "trigger_hit": bool(trigger_hit),
        "severity": severity,
        "active_regime": active_regime,
        "pillar_health": pillar_health,
        "recommend_revision": recommend_revision,
        "summary": summary,
        "price_alerts": price_alerts,
        "matched_events": parsed.get("matched_events") or [],
        "action_guide": action_guide,
        "materials": materials,
        "user_note": user_note,
        "token_usage": token_usage,
    }


async def run_midweek_revision(
    db: Database,
    prediction_id: int,
    user_note: str = "",
    check_id: int | None = None,
    gemini_client: GeminiClient | None = None,
    preloaded_packet: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Tier 2 deep revision (creates v2+ preserving original v1 untouched)."""
    orig = get_prediction_detail(db, prediction_id)
    code = orig["symbol"]
    name = orig["stock_name"]
    root_id = orig["parent_id"] or orig["id"]

    settings = db.get_all_settings()
    if gemini_client is None:
        gemini_client, _, _ = build_clients_from_settings(settings)

    packet = (
        preloaded_packet
        if preloaded_packet is not None
        else await build_stock_evidence_packet(code, stock_name=name, db=db, use_cache=False)
    )

    latest_close_date = (
        str((packet.get("technicals") or {}).get("as_of_date") or "").strip()
        or str((packet.get("quote") or {}).get("quote_time") or "")[:8]
    )
    if len(latest_close_date) == 8 and latest_close_date.isdigit():
        latest_close_date = f"{latest_close_date[:4]}-{latest_close_date[4:6]}-{latest_close_date[6:8]}"
    time_ctx = infer_target_week_context(
        now_dt=datetime.now(),
        latest_close_date=latest_close_date or None,
        explicit_week_label=str(orig.get("week_label") or ""),
    )
    iso_week = time_ctx["iso_week"]

    # Temporal Leakage Guard: strip any [H#] falsification cards originating from >= iso_week
    if iso_week:
        packet = dict(packet)
        packet["evidence_items"] = [
            ev
            for ev in (packet.get("evidence_items") or [])
            if not (
                isinstance(ev, dict)
                and ev.get("source") == "empirical_miss_ledger"
                and str(ev.get("origin_week") or "").strip()
                and str(ev.get("origin_week") or "").strip() >= iso_week
            )
        ]

    from src.prompts_registry import parse_prompt_overrides
    from src.tracking.review import build_stock_calibration_telemetry

    rev_overrides = parse_prompt_overrides(settings)
    search_prov_rev = (settings.get("search_provider") or "gemini_search").strip().lower()
    tracker = TokenTracker(search_provider=search_prov_rev)
    orig_arb = orig.get("arbiter") or orig.get("judge_r2") or {}
    calibration_telemetry = build_stock_calibration_telemetry(db, code, target_iso_week=iso_week)
    telem_tail = f"\n\n{calibration_telemetry['prompt_block']}" if calibration_telemetry.get("prompt_block") else ""
    rev_user = (
        f"标的：{name}({code})，周期：{orig['week_label']}\n"
        f"用户触发修正备注：{user_note or '周中动态复评'}\n\n"
        f"【原始 v{orig['version']} 推演结论】\n"
        f"{json.dumps({'architecture_ver': orig.get('architecture_ver') or 'mad_v2', 'lights_rating': orig['lights_rating'], 'expected_direction': orig['expected_direction'], 'expected_low_pct': orig['expected_low_pct'], 'expected_high_pct': orig['expected_high_pct'], 'support_price': orig['support_price'], 'resistance_price': orig['resistance_price'], 'invalidation_triggers': orig['invalidation_triggers'], 'thesis': orig.get('thesis') or {}, 'stress_test': orig.get('stress_test') or {}, 'arbiter': orig_arb}, ensure_ascii=False)}\n\n"
        f"【最新多源事实证据】\n{format_evidence_text(packet)}{telem_tail}"
    )

    primary_pid = str(getattr(gemini_client, "provider_id", settings.get("reasoning_provider", "gemini")) or "gemini").strip().lower()
    rev_is_tier2 = _is_tier2_provider(primary_pid)
    rev_use_search = bool(getattr(gemini_client, "enable_search", True))
    revised_verdict, rev_web_sources = await _call_json_gemini(
        gemini_client,
        "midweek_revision",
        build_revision_system_prompt(rev_overrides),
        rev_user,
        tracker,
        use_google_search=rev_use_search,
        temperature=0.15,
        thinking_budget=8192,
        json_mode=False,
        allow_search_degrade=rev_is_tier2,
    )
    revised_verdict["web_sources"] = rev_web_sources

    # Decoupled position advice refresh
    with db.connect() as conn:
        trade_rows = conn.execute(
            "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC", (code,)
        ).fetchall()
        max_ver_row = conn.execute(
            "SELECT MAX(version) AS mv FROM predictions WHERE id = ? OR parent_id = ?",
            (root_id, root_id),
        ).fetchone()
    next_version = int((max_ver_row["mv"] if max_ver_row and max_ver_row["mv"] else orig["version"]) + 1)

    last_price = _safe_float((packet.get("quote") or {}).get("price") or (packet.get("technicals") or {}).get("last_close"))
    had_explicit_scenarios = bool(isinstance(revised_verdict.get("scenarios"), list) and revised_verdict.get("scenarios"))
    price_limits = compute_ashare_price_limits(packet, time_ctx=time_ctx)
    revised_verdict = enforce_verdict_guardrails(revised_verdict, packet, time_ctx=time_ctx)
    bayesian_prior = compute_bayesian_base_rate(packet, time_ctx=time_ctx)
    bayesian_prior["calibration_telemetry"] = {
        k: v for k, v in calibration_telemetry.items() if k != "prompt_block"
    }
    bayesian_prior_meta = {k: v for k, v in bayesian_prior.items() if k != "prompt_block"}
    payoff_ledger = compute_bayesian_payoff_ledger(
        revised_verdict.get("scenarios") or [],
        bayesian_prior,
        last_price,
        support_price=_safe_float(revised_verdict.get("support_price")),
        resistance_price=_safe_float(revised_verdict.get("resistance_price")),
        is_tier2_model=rev_is_tier2,
        price_limits=price_limits,
    )
    revised_verdict["scenarios"] = payoff_ledger["scenarios"]
    if had_explicit_scenarios:
        revised_verdict = reconcile_verdict_with_payoff(
            revised_verdict,
            payoff_ledger,
            last_price,
            scaled_atr_pct=float(bayesian_prior.get("scaled_atr_pct") or 3.5),
        )
    revised_verdict["payoff_ledger"] = {k: v for k, v in payoff_ledger.items() if k != "scenarios"}
    revised_verdict["bayesian_prior"] = bayesian_prior_meta
    if not revised_verdict.get("arbiter_narrative") and revised_verdict.get("detailed_rationale"):
        revised_verdict["arbiter_narrative"] = revised_verdict["detailed_rationale"]

    pos_snapshot = compute_position(code, [dict(r) for r in trade_rows]).with_market_price(last_price)
    pos_snapshot["market_price"] = last_price
    pa_sys, pa_usr = build_position_advice_prompts(
        packet, revised_verdict, pos_snapshot, time_ctx=time_ctx, prompt_overrides=rev_overrides
    )
    position_advice, _ = await _call_json_gemini(
        gemini_client,
        "midweek_position_advice",
        pa_sys,
        pa_usr,
        tracker,
        use_google_search=False,
        temperature=0.2,
        thinking_budget=1024,
        json_mode=True,
    )
    position_advice["position_snapshot"] = pos_snapshot

    orig_dp = orig.get("data_packet") if isinstance(orig.get("data_packet"), dict) else {}
    orig_r1_web = orig_dp.get("r1_web_items") if isinstance(orig_dp.get("r1_web_items"), list) else []
    orig_v_web = orig_dp.get("v_web_items") if isinstance(orig_dp.get("v_web_items"), list) else []
    fact_sheet = build_deterministic_dossier_audit(packet, time_ctx=time_ctx, r1_web_items=orig_r1_web)

    ts = now_iso()
    stored_packet = {
        "symbol": packet["symbol"],
        "name": packet["name"],
        "as_of": packet["as_of"],
        "time_ctx": time_ctx,
        "quote": packet.get("quote"),
        "technicals": packet.get("technicals"),
        "chips": packet.get("chips"),
        "sources_status": packet.get("sources_status"),
        "ok_source_count": packet.get("ok_source_count"),
        "total_source_count": packet.get("total_source_count"),
        "evidence_items": packet.get("evidence_items"),
        "r1_web_items": orig_r1_web,
        "v_web_items": orig_v_web,
        "fact_sheet": fact_sheet,
        "bayesian_prior": bayesian_prior_meta,
        "revision_note": user_note,
    }

    rev_arch_ver = "stresstest_v3" if (orig.get("architecture_ver") == "stresstest_v3" or had_explicit_scenarios) else str(orig.get("architecture_ver") or "mad_v2")
    with db.connect() as conn:
        cur = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                architecture_ver, thesis_json, stress_test_json, arbiter_json,
                model_config_json, data_packet_json,
                bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                invalidation_triggers_json, token_usage_json, created_at
            ) VALUES (?, ?, ?, ?, 'REVISED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                code,
                orig["week_label"],
                next_version,
                root_id,
                rev_arch_ver,
                json.dumps(orig.get("thesis") or {}, ensure_ascii=False),
                json.dumps(orig.get("stress_test") or {}, ensure_ascii=False),
                json.dumps(revised_verdict, ensure_ascii=False),
                json.dumps({"gemini_model": gemini_client.model, "revised_from": prediction_id, "user_note": user_note, "architecture_ver": rev_arch_ver}, ensure_ascii=False),
                json.dumps(stored_packet, ensure_ascii=False),
                json.dumps(orig.get("bull_r1") or {}, ensure_ascii=False),
                json.dumps(orig.get("bear_r1") or {}, ensure_ascii=False),
                json.dumps(orig.get("judge_r1") or {}, ensure_ascii=False),
                json.dumps(orig.get("bull_r2") or {}, ensure_ascii=False),
                json.dumps(orig.get("bear_r2") or {}, ensure_ascii=False),
                json.dumps(revised_verdict, ensure_ascii=False),
                json.dumps(position_advice, ensure_ascii=False),
                str(revised_verdict.get("lights_rating") or orig["lights_rating"]),
                str(revised_verdict.get("expected_direction") or orig["expected_direction"]),
                _safe_float(revised_verdict.get("expected_low_pct")),
                _safe_float(revised_verdict.get("expected_high_pct")),
                _safe_int(revised_verdict.get("confidence")),
                _safe_float(revised_verdict.get("support_price")),
                _safe_float(revised_verdict.get("resistance_price")),
                json.dumps(revised_verdict.get("invalidation_triggers") or [], ensure_ascii=False),
                json.dumps(tracker.summary(), ensure_ascii=False),
                ts,
            ),
        )
        new_pred_id = int(cur.lastrowid)
        if check_id is not None:
            conn.execute(
                "UPDATE midweek_checks SET revised_prediction_id = ? WHERE id = ?",
                (new_pred_id, check_id),
            )

    db.record_usage_event(
        op_type="REVISE",
        op_label="修正",
        symbol=code,
        stock_name=name,
        ref_id=new_pred_id,
        token_usage=tracker.summary(),
        created_at=ts,
    )

    return get_prediction_detail(db, new_pred_id)
