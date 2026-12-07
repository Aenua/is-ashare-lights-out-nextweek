"""Two-tier mid-week tracking: cheap DeepSeek light check + Gemini 4 Carbon v2 revision."""

from __future__ import annotations

import asyncio
import json
from datetime import datetime
from typing import Any

from src.data.market_intel import (
    _filter_telegraph_for_stock,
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
    build_clients_from_settings,
    extract_json_object,
)
from src.portfolio import compute_position

LIGHT_CHECK_SYSTEM = f"""你是 A 股周中轻量巡检员。
你的任务是快速核对目标股票的最新股价、新增公告、个股新闻和财联社快讯，判断本周初的推演结论是否依然有效、是否触发了证伪条件或黑天鹅事件。
{SAFETY_RULE}
严格输出 JSON 对象：
{{
  "severity": "NORMAL | WARNING | BLACK_SWAN",
  "trigger_hit": true或false,
  "recommend_revision": true或false(仅在触发证伪线或突发重大基本面/政策变化时为 true),
  "summary": "100~180字简洁结论：当前走势与预期偏差、是否需要警惕或修正",
  "matched_events": ["命中的关键新事件或价位突破说明，没有则写空数组"]
}}"""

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
) -> dict[str, Any]:
    """Tier 1 lightweight check using Python + DeepSeek."""
    pred = get_prediction_detail(db, prediction_id)
    code = pred["symbol"]
    name = pred["stock_name"]
    norm = normalize_a_share_symbol(code)

    if deepseek_client is None:
        _, deepseek_client, _ = build_clients_from_settings(db.get_all_settings())

    if live_quote_override is not None:
        quote = live_quote_override
    elif skip_external_fetch:
        quote = (pred.get("data_packet") or {}).get("quote")
    else:
        quotes = await asyncio.to_thread(fetch_tencent_quotes, [norm.tx_code], 6.0)
        quote = quotes.get(code)

    if skip_external_fetch:
        ann_items, news_items, cls_items = [], [], []
    else:
        ann_res, news_res, cls_res = await asyncio.gather(
            fetch_stock_announcements(code, limit=6),
            fetch_stock_news(code, name, limit=6),
            fetch_cls_telegraph(limit=10),
        )
        ann_items = ann_res.get("items") or []
        news_items = news_res.get("items") or []
        stock_ind = str(((pred.get("data_packet") or {}).get("profile") or {}).get("industry") or "")
        cls_items = _filter_telegraph_for_stock(
            cls_res.get("items") or [],
            stock_name=name,
            stock_keywords=[stock_ind] if stock_ind else [],
            max_items=6,
        )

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
        },
        ensure_ascii=False,
    )

    resp = await deepseek_client.chat(
        system_prompt=LIGHT_CHECK_SYSTEM,
        user_prompt=user_prompt,
        temperature=0.15,
        json_mode=True,
    )
    parsed = extract_json_object(resp.text)

    severity = str(parsed.get("severity") or "NORMAL").upper()
    if severity not in {"NORMAL", "WARNING", "BLACK_SWAN"}:
        severity = "NORMAL"
    trigger_hit = 1 if (parsed.get("trigger_hit") or (price_alerts and severity != "NORMAL")) else 0
    summary = str(parsed.get("summary") or "")
    ts = now_iso()

    raw_news_payload = {
        "price_alerts": price_alerts,
        "matched_events": parsed.get("matched_events") or [],
        "recommend_revision": bool(parsed.get("recommend_revision")),
        "user_note": user_note,
        "tokens": resp.total_tokens,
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
        "recommend_revision": bool(parsed.get("recommend_revision")),
        "summary": summary,
        "price_alerts": price_alerts,
        "matched_events": parsed.get("matched_events") or [],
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

    tracker = TokenTracker()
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
    pa_sys, pa_usr = build_position_advice_prompts(packet, revised_verdict, pos_snapshot, time_ctx=time_ctx)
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

    return get_prediction_detail(db, new_pred_id)
