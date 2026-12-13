"""Two-tier mid-week tracking: cheap DeepSeek light check + Gemini 4 Carbon v2 revision."""

from __future__ import annotations

import asyncio
import json
from datetime import datetime
from typing import Any

from src.data.market_intel import (
    build_stock_evidence_packet,
    fetch_cls_telegraph,
    fetch_stock_announcements,
    fetch_stock_news,
)
from src.data.quotes import fetch_tencent_quotes
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.debate.engine import TokenTracker, _safe_float, _safe_int, get_prediction_detail, infer_target_week_context
from src.debate.prompts import SAFETY_RULE, build_position_advice_prompts, format_evidence_text
from src.llm.clients import (
    DeepSeekClient,
    GeminiClient,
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
  "trigger_hit": true或false,
  "recommend_revision": true或false(仅在触发证伪线或突发重大基本面/政策变化时为 true),
  "summary": "100~180字客观结论：当前走势与预期偏差、是否需要警惕或修正（勿含个人持仓成本）",
  "matched_events": ["命中的关键新事件或价位突破说明，没有则写空数组"],
  "web_verifications": [
    {"date": "YYYY-MM-DD", "title": "联网求证核实的关键增量事实标题(无新增联网核实可写空数组)", "snippet": "120字内纯硬事实摘要", "site": "来源媒体或官方平台", "domain": "来源网站主域名如 sseinfo.com / cls.cn（未知留空）"}
  ],
  "action_code": "严格7选1：HOLD_WAIT | EMPTY_WAIT | WATCH_BUY | PARTIAL_TAKE_PROFIT | DEFENSIVE_TRIM | T1_LOCKED_HOLD | PAUSE_AND_REVISE",
  "matched_playbook": "命中的原预案分支名称（如：核心操作思路 / 突破压力位应对 / 跌破支撑风控 / 缩量震荡处理 / 证伪风控暂停）",
  "action_detail": "50~110字可执行纪律提示：结合当前现价所处支撑/压力区间、原预案对应条款以及用户持仓/T+1可卖股数给出克制应对建议"
}"""

LIGHT_CHECK_SCHEMA_BLOCK = f"严格只输出一个合法 JSON 对象（不要在 JSON 外写多余解释）：\n{_LIGHT_CHECK_JSON_BODY}"

LIGHT_CHECK_GROUNDED_SCHEMA_BLOCK = (
    "输出格式要求（保留 Google Search 原文溯源链接）：\n"
    "若本次发起了 Google Search 联网查证，请先用 1~3 行极简自然语言简述检索核实到的核心事实与来源媒体（以便系统挂载原文溯源链接），"
    "随后换行在 ```json 代码块中输出以下合法 JSON 对象（未发起联网时可直接输出 JSON 代码块）：\n"
    f"```json\n{_LIGHT_CHECK_JSON_BODY}\n```"
)

LIGHT_CHECK_SYSTEM = f"""你是 A 股周中轻量巡检员与原预案纪律执行官。
你的任务是：
1. 快速核对目标股票的最新股价、新增公告、个股新闻和财联社快讯，判断本周初的推演结论是否依然有效、是否触发了证伪条件或黑天鹅事件；
2. **自主联网求证（Google Search）**：当开启联网工具时，若用户填写了盘中关注备注（`user_note`）、盘面出现显著异动（`price_alerts`）或需核实原推演 `created_at` 之后的新增催化/传闻/行业政策与互动平台回复，请直接主动发起多轮 Google Search 定向查证（严格过滤软文和资金流播报），并将核实到的硬事实填入 `web_verifications`；
3. 结合【用户当前真实持仓与 T+1 可卖股数】及原推演已锁定的【持仓应对预案（position_advice）】，给出克制的纪律执行对照指南（不另起炉灶发明新策略，仅供研究与纪律对照，不构成投资建议）。
纪律铁律：
- `summary` 字段仅客观描述盘面走势与原推演的偏差，严禁在 `summary` 中写入用户的个人持仓股数或成本价（保持主摘要客观盲测属性）；个人仓位相关提示只允许写在 `action_detail` 中。
- 当 `recommend_revision` 为 true 或 `severity` 为 `BLACK_SWAN`，或原推演评级为 `关灯预警`/`关灯吃面` 时，严禁输出 `WATCH_BUY`（买入/加仓）！
- 当用户当前空仓（`shares == 0`）时，严禁输出卖出/减仓类代码；当今日可卖股数 `sellable_shares == 0` 且持有仓位（受 A 股 T+1 限制）时，不可建议当日卖出，应选 `T1_LOCKED_HOLD` 或 `HOLD_WAIT`。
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


def _resolve_quote_trade_date(quote: dict[str, Any] | None, as_of_date: str | None = None) -> str:
    if as_of_date:
        s = str(as_of_date).strip()[:10]
        if len(s) == 8 and s.isdigit():
            return f"{s[:4]}-{s[4:6]}-{s[6:8]}"
        if len(s) >= 10:
            return s[:10]
    qt = str((quote or {}).get("quote_time") or "").strip()
    digits = "".join(ch for ch in qt if ch.isdigit())
    if len(digits) >= 8:
        return f"{digits[:4]}-{digits[4:6]}-{digits[6:8]}"
    return datetime.now().strftime("%Y-%m-%d")


def compute_t1_position_snapshot(
    db: Database,
    symbol: str,
    curr_price: float | None,
    as_of_date: str | None = None,
) -> dict[str, Any]:
    """Compute real-time A-share position snapshot including T+1 sellable vs locked shares."""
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
            if t_date == ref_date:
                today_bought_shares += qty
            else:
                sellable_shares += qty
        elif kind == "SELL":
            total_shares = max(0.0, total_shares - qty)
            sellable_shares = max(0.0, min(total_shares, sellable_shares - qty))

    final_shares = float(pos.get("shares") or 0.0)
    sellable_shares = round(max(0.0, min(final_shares, sellable_shares)), 4)
    t1_locked_shares = round(max(0.0, final_shares - sellable_shares), 4)
    return {
        **pos,
        "as_of_date": ref_date,
        "sellable_shares": sellable_shares,
        "t1_locked_shares": t1_locked_shares,
        "today_bought_shares": round(today_bought_shares, 4),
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

REVISION_SYSTEM = f"""你是【独立投研裁判（Judge）】，正在处理周中异动/黑天鹅后的【深度修正裁决（v2）】。
你将看到：原始 v1 推演结论 + 最新实时数据与新增事件（你可以启用联网搜索核实突发事件）。
要求：
1. 客观评估原 v1 核心逻辑是否已被证伪；不要为了面子死守原判，也不要被盘中短期噪音吓倒。
2. 依然严格盲测（忽略用户持仓成本），先输出新的刚性可验证裁决。
{SAFETY_RULE}
严格输出 JSON 对象：
{{
  "revision_reason": "一句话说明为何维持或修正 v1 裁决",
  "v1_audit": "对比 v1 哪些判断对了、哪些被新事实打破",
  "lights_rating": "吃大肉 | 小吃一口 | 震荡磨人 | 关灯预警 | 关灯吃面",
  "expected_direction": "UP | DOWN | SIDEWAYS",
  "expected_low_pct": 数字,
  "expected_high_pct": 数字,
  "confidence": 0到100整数,
  "support_price": 数字,
  "resistance_price": 数字,
  "invalidation_triggers": ["更新后的证伪条件1", "更新后的证伪条件2"],
  "verdict_summary": "一句话修正后终审结论",
  "detailed_rationale": "200~350字修正理由与本周剩余交易日节奏预判"
}}"""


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

    if live_quote_override is not None:
        quote = live_quote_override
    elif skip_external_fetch:
        quote = (pred.get("data_packet") or {}).get("quote")
    else:
        quotes = await asyncio.to_thread(fetch_tencent_quotes, [norm.tx_code], 6.0)
        quote = quotes.get(code)

    pred_created_date = str(pred.get("created_at") or "")[:10]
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
                            mw_q, count=5, timeout=90.0, after_date=pred_created_date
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
                                tracker.add_search(billed, provider="gemini_search")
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
                        tracker.add_search(int(res["calls"]), provider="gemini_search")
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

        ann_res, news_res, cls_res, web_res = await asyncio.gather(
            fetch_stock_announcements(code, limit=6),
            fetch_stock_news(code, name, limit=6),
            fetch_cls_telegraph(limit=10),
            _fetch_mw_web(),
        )
        ann_items = ann_res.get("items") or []
        news_items = news_res.get("items") or []
        # Pass raw latest telegraph flashes directly to the LLM (`midweek_check`) for semantic relevance matching
        cls_items = list(cls_res.get("items") or [])[:10]
        web_items = web_res or []

    base_price = ((pred.get("data_packet") or {}).get("quote") or {}).get("price") or (
        (pred.get("data_packet") or {}).get("technicals") or {}
    ).get("last_close")
    curr_price = (quote or {}).get("price")
    pct_since_pred = (
        round(((float(curr_price) - float(base_price)) / float(base_price)) * 100.0, 2)
        if (curr_price and base_price and float(base_price) > 0)
        else None
    )

    support = pred.get("support_price")
    resistance = pred.get("resistance_price")
    price_alerts: list[str] = []
    if curr_price is not None and support is not None and float(curr_price) <= float(support):
        price_alerts.append(f"现价 {curr_price} 已触及/跌破预设支撑位 {support}")
    if curr_price is not None and resistance is not None and float(curr_price) >= float(resistance):
        price_alerts.append(f"现价 {curr_price} 已突破预设压力位 {resistance}")
    if quote and quote.get("change_pct") is not None and abs(float(quote["change_pct"])) >= 5.0:
        price_alerts.append(f"当日大幅波动 {quote['change_pct']}%")

    resolved_trade_date = _resolve_quote_trade_date(quote, as_of_date=as_of_date)
    ref_price_for_pos = curr_price if curr_price is not None else base_price
    pos_snap = compute_t1_position_snapshot(db, code, ref_price_for_pos, as_of_date=resolved_trade_date)

    raw_pa = pred.get("position_advice") if isinstance(pred.get("position_advice"), dict) else {}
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

    user_prompt = json.dumps(
        {
            "stock": f"{name}({code})",
            "week_label": pred["week_label"],
            "original_prediction": {
                "version": pred["version"],
                "created_at": pred["created_at"],
                "lights_rating": pred["lights_rating"],
                "expected_direction": pred["expected_direction"],
                "expected_range_pct": [pred["expected_low_pct"], pred["expected_high_pct"]],
                "support_price": support,
                "resistance_price": resistance,
                "invalidation_triggers": pred["invalidation_triggers"],
                "verdict_summary": (pred.get("judge_r2") or {}).get("verdict_summary", ""),
            },
            "original_position_advice": orig_playbook,
            "user_position": {
                "as_of_date": pos_snap["as_of_date"],
                "shares": pos_snap["shares"],
                "sellable_shares_today": pos_snap["sellable_shares"],
                "t1_locked_shares_today": pos_snap["t1_locked_shares"],
                "avg_cost": pos_snap["avg_cost"],
                "unrealized_pnl": pos_snap["unrealized_pnl"],
                "unrealized_pnl_pct": pos_snap["unrealized_pnl_pct"],
            },
            "current_state": {
                "base_price_at_pred": base_price,
                "current_price": curr_price,
                "pct_since_pred": pct_since_pred,
                "today_change_pct": (quote or {}).get("change_pct"),
                "price_alerts": price_alerts,
                "user_note": user_note,
            },
            "recent_announcements": ann_items[:6],
            "recent_stock_news": news_items[:6],
            "recent_cls_telegraph": cls_items[:6],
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
    recommend_revision = bool(parsed.get("recommend_revision"))
    trigger_hit = 1 if (parsed.get("trigger_hit") or (price_alerts and severity != "NORMAL")) else 0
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
    seen_mat_keys: set[str] = set()

    def _push_material(kind: str, title: str, snippet: str = "", url: str = "", date_s: str = "", source_s: str = "") -> None:
        t = str(title or "").strip()
        s = str(snippet or "").strip()
        if not t and not s:
            return
        dedupe_k = f"{kind}::{(url or t)[:80]}"
        if dedupe_k in seen_mat_keys:
            return
        seen_mat_keys.add(dedupe_k)
        materials.append(
            {
                "kind": kind,
                "title": t or s[:48],
                "snippet": s[:240],
                "url": str(url or "").strip(),
                "date": str(date_s or "").strip()[:16],
                "source": str(source_s or "").strip(),
            }
        )

    resp_gs = getattr(resp, "grounding_sources", []) or []
    assigned_mw_gs_urls: set[str] = set()
    added_wv = 0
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
    # Only surface raw grounding chunks as fallback when the model performed grounded search without structured `web_verifications`
    if added_wv == 0:
        for gs in resp_gs[:4]:
            if isinstance(gs, dict) and str(gs.get("url") or "").strip():
                g_dom = str(gs.get("title") or "Google Search").strip()
                _push_material("联网检索", f"Google 联网检索来源（{g_dom}）", "", gs.get("url") or "", "", g_dom)
    for a in ann_items[:4]:
        if isinstance(a, dict):
            _push_material("公司公告", a.get("title") or "", a.get("category") or "", "", a.get("date") or "", "交易所公告")
    for n in news_items[:4]:
        if isinstance(n, dict):
            _push_material(
                "个股资讯",
                n.get("title") or "",
                n.get("snippet") or "",
                n.get("url") or "",
                n.get("date") or "",
                n.get("source") or "财经资讯",
            )
    for c_it in cls_items[:4]:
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
                trigger_hit, severity, summary, raw_news_json, revised_prediction_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)
            """,
            (
                prediction_id,
                code,
                ts,
                _safe_float(curr_price),
                pct_since_pred,
                trigger_hit,
                severity,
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
        "recommend_revision": recommend_revision,
        "summary": summary,
        "price_alerts": price_alerts,
        "matched_events": parsed.get("matched_events") or [],
        "action_guide": action_guide,
        "materials": materials,
        "user_note": user_note,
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

    search_prov_rev = (settings.get("search_provider") or "gemini_search").strip().lower()
    tracker = TokenTracker(search_provider=search_prov_rev)
    rev_user = (
        f"标的：{name}({code})，周期：{orig['week_label']}\n"
        f"用户触发修正备注：{user_note or '周中动态复评'}\n\n"
        f"【原始 v{orig['version']} 推演结论】\n"
        f"{json.dumps({'lights_rating': orig['lights_rating'], 'expected_direction': orig['expected_direction'], 'expected_low_pct': orig['expected_low_pct'], 'expected_high_pct': orig['expected_high_pct'], 'support_price': orig['support_price'], 'resistance_price': orig['resistance_price'], 'invalidation_triggers': orig['invalidation_triggers'], 'judge_r2': orig['judge_r2']}, ensure_ascii=False)}\n\n"
        f"【最新多源事实证据】\n{format_evidence_text(packet)}"
    )

    resp = await gemini_client.generate(
        system_prompt=REVISION_SYSTEM,
        user_prompt=rev_user,
        temperature=0.25,
        use_google_search=True,
        json_mode=False,
    )
    tracker.add("midweek_revision", resp)
    revised_verdict = extract_json_object(resp.text)
    revised_verdict["web_sources"] = resp.grounding_sources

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

    last_price = (packet.get("quote") or {}).get("price") or (packet.get("technicals") or {}).get("last_close")
    pos_snapshot = compute_position(code, [dict(r) for r in trade_rows]).with_market_price(last_price)
    pos_snapshot["market_price"] = last_price
    from src.prompts_registry import parse_prompt_overrides

    rev_overrides = parse_prompt_overrides(db.get_all_settings())
    pa_sys, pa_usr = build_position_advice_prompts(
        packet, revised_verdict, pos_snapshot, time_ctx=time_ctx, prompt_overrides=rev_overrides
    )
    pa_resp = await gemini_client.generate(
        system_prompt=pa_sys,
        user_prompt=pa_usr,
        temperature=0.2,
        use_google_search=False,
        json_mode=True,
    )
    tracker.add("midweek_position_advice", pa_resp)
    position_advice = extract_json_object(pa_resp.text)
    position_advice["position_snapshot"] = pos_snapshot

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
        "revision_note": user_note,
    }

    with db.connect() as conn:
        cur = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                model_config_json, data_packet_json,
                bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                invalidation_triggers_json, token_usage_json, created_at
            ) VALUES (?, ?, ?, ?, 'REVISED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                code,
                orig["week_label"],
                next_version,
                root_id,
                json.dumps({"gemini_model": gemini_client.model, "revised_from": prediction_id, "user_note": user_note}, ensure_ascii=False),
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
