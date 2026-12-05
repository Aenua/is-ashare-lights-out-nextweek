"""Orchestrator for the full-power 2-round 3-agent A-share weekly debate."""

from __future__ import annotations

import asyncio
import json
import logging
from datetime import date, timedelta
from typing import Any, Awaitable, Callable

from src.data.market_intel import build_stock_evidence_packet
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.debate.prompts import (
    FACT_SHEET_SYSTEM,
    build_bear_r1_prompts,
    build_bull_r1_prompts,
    build_judge_r1_prompts,
    build_judge_r2_verdict_prompts,
    build_position_advice_prompts,
    build_round2_rebuttal_prompts,
    format_evidence_text,
)
from src.llm.clients import (
    BochaSearchClient,
    DeepSeekClient,
    GeminiClient,
    LLMResponse,
    build_clients_from_settings,
    extract_json_object,
)
from src.portfolio import compute_position

logger = logging.getLogger(__name__)

ProgressCallback = Callable[[str, str, dict[str, Any] | None], Awaitable[None]]


def infer_target_week_label(today: date | None = None) -> str:
    """Infer target next trading week label (ISO week).

    On Saturday/Sunday, targets the upcoming Monday's week; on Friday after close or weekday,
    targets the next week (Monday +7d if weekday else next Monday).
    """
    d = today or date.today()
    # Days until next Monday (Mon=0 ... Sun=6)
    days_ahead = (7 - d.weekday()) % 7
    if days_ahead == 0:
        days_ahead = 7
    next_monday = d + timedelta(days=days_ahead)
    iso = next_monday.isocalendar()
    next_friday = next_monday + timedelta(days=4)
    return f"{iso.year}-W{iso.week:02d} ({next_monday.strftime('%m/%d')}-{next_friday.strftime('%m/%d')})"


class TokenTracker:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []

    def add(self, stage: str, resp: LLMResponse) -> None:
        self.calls.append(
            {
                "stage": stage,
                "provider": resp.provider,
                "model": resp.model,
                "prompt_tokens": resp.prompt_tokens,
                "completion_tokens": resp.completion_tokens,
                "total_tokens": resp.total_tokens,
            }
        )

    def summary(self) -> dict[str, Any]:
        by_provider: dict[str, dict[str, int]] = {}
        for c in self.calls:
            p = c["provider"]
            bucket = by_provider.setdefault(p, {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0, "calls": 0})
            bucket["prompt_tokens"] += c["prompt_tokens"]
            bucket["completion_tokens"] += c["completion_tokens"]
            bucket["total_tokens"] += c["total_tokens"]
            bucket["calls"] += 1
        return {
            "total_tokens": sum(c["total_tokens"] for c in self.calls),
            "by_provider": by_provider,
            "calls": self.calls,
        }


async def _call_json_gemini(
    client: GeminiClient,
    stage: str,
    system_prompt: str,
    user_prompt: str,
    tracker: TokenTracker,
    use_google_search: bool = False,
    temperature: float = 0.3,
) -> tuple[dict[str, Any], list[dict[str, str]]]:
    resp = await client.generate(
        system_prompt=system_prompt,
        user_prompt=user_prompt,
        temperature=temperature,
        use_google_search=use_google_search,
        json_mode=not use_google_search,
    )
    tracker.add(stage, resp)
    try:
        parsed = extract_json_object(resp.text)
    except ValueError:
        # One clean retry asking to format as pure JSON
        fix_resp = await client.generate(
            system_prompt="你是严格的 JSON 格式化器。将输入内容无损整理为一个合法 JSON 对象，不加任何解释。",
            user_prompt=resp.text,
            temperature=0.0,
            use_google_search=False,
            json_mode=True,
        )
        tracker.add(f"{stage}_json_fix", fix_resp)
        parsed = extract_json_object(fix_resp.text)
    return parsed, resp.grounding_sources


async def _call_json_deepseek(
    client: DeepSeekClient,
    stage: str,
    system_prompt: str,
    user_prompt: str,
    tracker: TokenTracker,
    temperature: float = 0.15,
) -> dict[str, Any]:
    resp = await client.chat(
        system_prompt=system_prompt,
        user_prompt=user_prompt,
        temperature=temperature,
        json_mode=True,
    )
    tracker.add(stage, resp)
    return extract_json_object(resp.text)


async def run_weekly_debate(
    db: Database,
    symbol: str,
    custom_focus: str = "",
    week_label: str = "",
    on_progress: ProgressCallback | None = None,
    gemini_client: GeminiClient | None = None,
    deepseek_client: DeepSeekClient | None = None,
    bocha_client: BochaSearchClient | None = None,
    preloaded_packet: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Execute full 2-round 3-agent debate + decoupled position strategy and save to SQLite."""
    norm = normalize_a_share_symbol(symbol)
    code = norm.code
    target_week = week_label.strip() or infer_target_week_label()

    async def emit(step: str, message: str, payload: dict[str, Any] | None = None) -> None:
        if on_progress:
            await on_progress(step, message, payload)

    settings = db.get_all_settings()
    if gemini_client is None or deepseek_client is None or bocha_client is None:
        g_cli, d_cli, b_cli = build_clients_from_settings(settings)
        gemini_client = gemini_client or g_cli
        deepseek_client = deepseek_client or d_cli
        bocha_client = bocha_client or b_cli

    # Ensure stock exists in watchlist and load user's current position (kept strictly isolated until Stage B!)
    with db.connect() as conn:
        stock_row = conn.execute("SELECT * FROM watchlist WHERE symbol = ?", (code,)).fetchone()
        if not stock_row:
            raise ValueError(f"请先将 {code} 加入自选股再启动推演")
        stock_name = stock_row["name"] or code
        trade_rows = conn.execute(
            "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC",
            (code,),
        ).fetchall()

    tracker = TokenTracker()

    # Step 1: Deterministic A-share 17-source packet + optional Bocha parallel search
    await emit("data_fetch", f"正在并发拉取 {stock_name}({code}) 17 项 A 股行情、资金、筹码、情绪与公告数据...", None)
    if preloaded_packet is not None:
        packet = preloaded_packet
    else:
        packet = await build_stock_evidence_packet(code, stock_name=stock_name, db=db, use_cache=True)

    bocha_bull: list[dict[str, str]] = []
    bocha_bear: list[dict[str, str]] = []
    if bocha_client.enabled:
        await emit("bocha_search", "已检测到博查中文搜索 Key，正在并行检索多空对抗中文线索...", None)
        bocha_bull, bocha_bear = await asyncio.gather(
            bocha_client.search(f"{packet['name']} {code} 订单 业绩 超预期 政策 利好 景气度", count=5),
            bocha_client.search(f"{packet['name']} {code} 减持 解禁 风险 利空 质疑 业绩下滑 竞争", count=5),
        )

    await emit(
        "data_ready",
        f"数据采集完成（{packet['ok_source_count']}/{packet['total_source_count']} 源可用，共 {len(packet['evidence_items'])} 条编号证据）",
        {"ok_source_count": packet["ok_source_count"], "total_source_count": packet["total_source_count"]},
    )

    # Step 2: DeepSeek cleans & compresses raw evidence into neutral Fact Sheet
    await emit("fact_sheet", "DeepSeek 正在清洗压缩多源资讯与公告，生成中立《事实资料包》...", None)
    raw_ev_text = format_evidence_text(packet)
    fact_sheet = await _call_json_deepseek(
        deepseek_client,
        stage="fact_sheet",
        system_prompt=FACT_SHEET_SYSTEM,
        user_prompt=f"请清洗以下 {packet['name']}({code}) 的原始多源数据，生成中立《事实资料包》：\n\n{raw_ev_text}",
        tracker=tracker,
    )

    # Step 3: Round 1 Bull & Bear parallel independent research (strictly blind to user position & each other!)
    await emit("round1_research", "第 1 轮：Gemini 4 Carbon 驱动多方 & 空方独立联网调研（信息隔离 + 反共识检索）...", None)
    bull_sys, bull_usr = build_bull_r1_prompts(packet, fact_sheet, target_week, custom_focus, bocha_bull)
    bear_sys, bear_usr = build_bear_r1_prompts(packet, fact_sheet, target_week, custom_focus, bocha_bear)

    (bull_r1, bull_sources), (bear_r1, bear_sources) = await asyncio.gather(
        _call_json_gemini(gemini_client, "bull_r1", bull_sys, bull_usr, tracker, use_google_search=True, temperature=0.35),
        _call_json_gemini(gemini_client, "bear_r1", bear_sys, bear_usr, tracker, use_google_search=True, temperature=0.35),
    )
    bull_r1["web_sources"] = bull_sources + [{"title": x["title"], "url": x["url"]} for x in bocha_bull if x.get("url")]
    bear_r1["web_sources"] = bear_sources + [{"title": x["title"], "url": x["url"]} for x in bocha_bear if x.get("url")]

    await emit("round1_done", "第 1 轮多空独立举证完成，提交裁判一审质证...", {"bull_r1": bull_r1, "bear_r1": bear_r1})

    # Step 4: Round 1 Judge cross-examination (NO early verdict!)
    await emit("judge_r1", "第 1 轮裁判正在核查证据并生成《争议焦点与质证清单》（本轮不提前站队）...", None)
    j1_sys, j1_usr = build_judge_r1_prompts(packet, fact_sheet, bull_r1, bear_r1, target_week)
    judge_r1, _ = await _call_json_gemini(gemini_client, "judge_r1", j1_sys, j1_usr, tracker, use_google_search=False, temperature=0.25)

    await emit("judge_r1_done", "裁判一审质证清单已下发，进入第 2 轮交叉辩论...", {"judge_r1": judge_r1})

    # Step 5: Round 2 Bull & Bear parallel rebuttal
    await emit("round2_debate", "第 2 轮：多方 & 空方针对争议焦点与裁判质证展开交叉反击...", None)
    b2_sys, b2_usr = build_round2_rebuttal_prompts("bull", packet, fact_sheet, bull_r1, bear_r1, judge_r1, target_week)
    r2_sys, r2_usr = build_round2_rebuttal_prompts("bear", packet, fact_sheet, bear_r1, bull_r1, judge_r1, target_week)

    (bull_r2, _), (bear_r2, _) = await asyncio.gather(
        _call_json_gemini(gemini_client, "bull_r2", b2_sys, b2_usr, tracker, use_google_search=False, temperature=0.3),
        _call_json_gemini(gemini_client, "bear_r2", r2_sys, r2_usr, tracker, use_google_search=False, temperature=0.3),
    )
    await emit("round2_done", "第 2 轮交锋结束，裁判正在撰写最终盲测裁决书...", {"bull_r2": bull_r2, "bear_r2": bear_r2})

    # Step 6: Round 2 Judge final blind market verdict
    await emit("judge_r2", "裁判终审落槌：计算关灯评级、预期区间、支撑/压力位与证伪线...", None)
    j2_sys, j2_usr = build_judge_r2_verdict_prompts(
        packet, fact_sheet, bull_r1, bear_r1, judge_r1, bull_r2, bear_r2, target_week
    )
    judge_r2, _ = await _call_json_gemini(gemini_client, "judge_r2", j2_sys, j2_usr, tracker, use_google_search=False, temperature=0.2)

    # Step 7: Stage B Decoupled Position Strategy Mapper (NOW introduce user's real position & cost!)
    await emit("position_advice", "客观裁决已锁定！正在结合您的实际持仓与成本生成个性化应对预案...", None)
    last_price = (packet.get("quote") or {}).get("price") or (packet.get("technicals") or {}).get("last_close")
    pos_snapshot = compute_position(code, [dict(r) for r in trade_rows]).with_market_price(last_price)
    pa_sys, pa_usr = build_position_advice_prompts(packet, judge_r2, pos_snapshot)
    position_advice, _ = await _call_json_gemini(
        gemini_client, "position_advice", pa_sys, pa_usr, tracker, use_google_search=False, temperature=0.2
    )
    position_advice["position_snapshot"] = pos_snapshot

    # Persist complete prediction record to SQLite
    ts = now_iso()
    token_usage = tracker.summary()
    model_cfg = {
        "gemini_model": gemini_client.model,
        "deepseek_model": deepseek_client.model,
        "google_search": gemini_client.enable_search,
        "bocha_enabled": bocha_client.enabled,
        "custom_focus": custom_focus,
    }

    stored_packet = {
        "symbol": packet["symbol"],
        "name": packet["name"],
        "as_of": packet["as_of"],
        "quote": packet.get("quote"),
        "technicals": packet.get("technicals"),
        "chips": packet.get("chips"),
        "sources_status": packet.get("sources_status"),
        "ok_source_count": packet.get("ok_source_count"),
        "total_source_count": packet.get("total_source_count"),
        "evidence_items": packet.get("evidence_items"),
        "fact_sheet": fact_sheet,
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
            ) VALUES (?, ?, 1, NULL, 'COMPLETED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                code,
                target_week,
                json.dumps(model_cfg, ensure_ascii=False),
                json.dumps(stored_packet, ensure_ascii=False),
                json.dumps(bull_r1, ensure_ascii=False),
                json.dumps(bear_r1, ensure_ascii=False),
                json.dumps(judge_r1, ensure_ascii=False),
                json.dumps(bull_r2, ensure_ascii=False),
                json.dumps(bear_r2, ensure_ascii=False),
                json.dumps(judge_r2, ensure_ascii=False),
                json.dumps(position_advice, ensure_ascii=False),
                str(judge_r2.get("lights_rating") or "震荡磨人"),
                str(judge_r2.get("expected_direction") or "SIDEWAYS"),
                _safe_float(judge_r2.get("expected_low_pct")),
                _safe_float(judge_r2.get("expected_high_pct")),
                _safe_int(judge_r2.get("confidence")),
                _safe_float(judge_r2.get("support_price")),
                _safe_float(judge_r2.get("resistance_price")),
                json.dumps(judge_r2.get("invalidation_triggers") or [], ensure_ascii=False),
                json.dumps(token_usage, ensure_ascii=False),
                ts,
            ),
        )
        prediction_id = int(cur.lastrowid)

    record = get_prediction_detail(db, prediction_id)
    await emit("done", "本周推演已全部完成并存档！", {"prediction_id": prediction_id, "prediction": record})
    return record


def _safe_float(val: Any) -> float | None:
    try:
        return None if val is None else float(val)
    except (TypeError, ValueError):
        return None


def _safe_int(val: Any) -> int | None:
    try:
        return None if val is None else int(round(float(val)))
    except (TypeError, ValueError):
        return None


def _deserialize_prediction_row(row: Any) -> dict[str, Any]:
    d = dict(row)
    json_fields = [
        ("model_config_json", "model_config"),
        ("data_packet_json", "data_packet"),
        ("bull_r1_json", "bull_r1"),
        ("bear_r1_json", "bear_r1"),
        ("judge_r1_json", "judge_r1"),
        ("bull_r2_json", "bull_r2"),
        ("bear_r2_json", "bear_r2"),
        ("judge_r2_json", "judge_r2"),
        ("position_advice_json", "position_advice"),
        ("invalidation_triggers_json", "invalidation_triggers"),
        ("token_usage_json", "token_usage"),
    ]
    out = {
        "id": d["id"],
        "symbol": d["symbol"],
        "week_label": d["week_label"],
        "version": d["version"],
        "parent_id": d["parent_id"],
        "status": d["status"],
        "lights_rating": d["lights_rating"],
        "expected_direction": d["expected_direction"],
        "expected_low_pct": d["expected_low_pct"],
        "expected_high_pct": d["expected_high_pct"],
        "confidence": d["confidence"],
        "support_price": d["support_price"],
        "resistance_price": d["resistance_price"],
        "created_at": d["created_at"],
    }
    for raw_k, clean_k in json_fields:
        try:
            out[clean_k] = json.loads(d.get(raw_k) or "{}")
        except Exception:
            out[clean_k] = {} if not clean_k.endswith("triggers") else []
    return out


def get_prediction_detail(db: Database, prediction_id: int) -> dict[str, Any]:
    with db.connect() as conn:
        row = conn.execute(
            """
            SELECT p.*, w.name AS stock_name
            FROM predictions p
            LEFT JOIN watchlist w ON w.symbol = p.symbol
            WHERE p.id = ?
            """,
            (prediction_id,),
        ).fetchone()
        if not row:
            raise KeyError(f"未找到推演记录 #{prediction_id}")
        checks = conn.execute(
            "SELECT * FROM midweek_checks WHERE prediction_id = ? ORDER BY id DESC",
            (prediction_id,),
        ).fetchall()
        review = conn.execute(
            "SELECT * FROM weekly_reviews WHERE prediction_id = ? ORDER BY id DESC LIMIT 1",
            (prediction_id,),
        ).fetchone()

    item = _deserialize_prediction_row(row)
    item["stock_name"] = row["stock_name"] or item["symbol"]
    item["midweek_checks"] = [dict(c) for c in checks]
    if review:
        rv = dict(review)
        try:
            rv["lessons"] = json.loads(rv.get("lessons_json") or "[]")
        except Exception:
            rv["lessons"] = []
        item["weekly_review"] = rv
    else:
        item["weekly_review"] = None
    return item


def list_predictions(db: Database, symbol: str | None = None, limit: int = 30) -> list[dict[str, Any]]:
    with db.connect() as conn:
        if symbol:
            norm = normalize_a_share_symbol(symbol).code
            rows = conn.execute(
                """
                SELECT p.id, p.symbol, w.name AS stock_name, p.week_label, p.version, p.parent_id,
                       p.status, p.lights_rating, p.expected_direction, p.expected_low_pct,
                       p.expected_high_pct, p.confidence, p.support_price, p.resistance_price,
                       p.created_at,
                       (SELECT COUNT(*) FROM midweek_checks mc WHERE mc.prediction_id = p.id) AS check_count,
                       (SELECT COUNT(*) FROM weekly_reviews wr WHERE wr.prediction_id = p.id) AS review_count
                FROM predictions p
                LEFT JOIN watchlist w ON w.symbol = p.symbol
                WHERE p.symbol = ?
                ORDER BY p.id DESC LIMIT ?
                """,
                (norm, limit),
            ).fetchall()
        else:
            rows = conn.execute(
                """
                SELECT p.id, p.symbol, w.name AS stock_name, p.week_label, p.version, p.parent_id,
                       p.status, p.lights_rating, p.expected_direction, p.expected_low_pct,
                       p.expected_high_pct, p.confidence, p.support_price, p.resistance_price,
                       p.created_at,
                       (SELECT COUNT(*) FROM midweek_checks mc WHERE mc.prediction_id = p.id) AS check_count,
                       (SELECT COUNT(*) FROM weekly_reviews wr WHERE wr.prediction_id = p.id) AS review_count
                FROM predictions p
                LEFT JOIN watchlist w ON w.symbol = p.symbol
                ORDER BY p.id DESC LIMIT ?
                """,
                (limit,),
            ).fetchall()
    return [dict(r) for r in rows]
