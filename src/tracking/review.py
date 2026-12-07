"""Weekend objective review, scoreboard analytics, and AI lesson memory loop."""

from __future__ import annotations

import json
from datetime import datetime, timedelta
from typing import Any

from src.data.kline import fetch_actual_week_performance
from src.db import Database, now_iso
from src.debate.engine import get_prediction_detail
from src.llm.clients import GeminiClient, build_clients_from_settings, extract_json_object

WEEKLY_REVIEW_SYSTEM = """你是【A股投研复盘教练（Gemini 4 Carbon）】。
本周交易已经结束，你将拿到：
1. 本周初（及如有周中 v2 修正）的多方、空方、裁判推演记录；
2. 本周真实的开/高/低/收盘价与真实涨跌幅，以及客观方向/区间命中结果。

请你做一次极其诚实、不甩锅、可沉淀的周末复盘：
- 分别给多方、空方、裁判打分（0~100分，结合真实走势与论证逻辑质量）；
- 拆解本周真正主导涨跌的核心因子是什么，推演漏掉了什么；
- 提炼 1~3 条**高复用价值的经验教训**，供以后再次推演该股或大A时自动注入记忆库！

严格输出 JSON 对象：
{
  "bull_score": 0到100整数,
  "bear_score": 0到100整数,
  "judge_score": 0到100整数,
  "review_markdown": "结构化中文复盘报告（Markdown，含：一、实盘对照；二、多空裁判表现点评；三、核心归因；四、下周改进建议）",
  "lessons": [
    {
      "lesson": "一条精炼可执行的经验教训（40~80字）",
      "category": "情绪周期 | 资金筹码 | 财报事件 | 板块联动 | 风险控制",
      "scope": "STOCK 或 GLOBAL（仅当对全市场通用时写 GLOBAL，否则写 STOCK）"
    }
  ]
}"""


def evaluate_objective_hit(pred: dict[str, Any], actual_pct: float) -> tuple[int, int]:
    """Deterministically evaluate direction_hit (0/1) and range_hit (0/1)."""
    direction = str(pred.get("expected_direction") or "SIDEWAYS").upper()
    if direction == "UP":
        direction_hit = 1 if actual_pct > 0.3 else 0
    elif direction == "DOWN":
        direction_hit = 1 if actual_pct < -0.3 else 0
    else:
        direction_hit = 1 if abs(actual_pct) <= 2.5 else 0

    low = pred.get("expected_low_pct")
    high = pred.get("expected_high_pct")
    if low is not None and high is not None:
        lo, hi = min(float(low), float(high)), max(float(low), float(high))
        range_hit = 1 if lo <= actual_pct <= hi else 0
    else:
        range_hit = 0
    return direction_hit, range_hit


def resolve_review_after_date(pred: dict[str, Any]) -> str:
    """Resolve the exact anchor `after_date` so Monday pre-open predictions NEVER skip Monday's K-line."""
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    latest_close = str(time_ctx.get("latest_close_date") or "").strip()
    if len(latest_close) >= 10:
        return latest_close[:10]

    tech_date = str((dp.get("technicals") or {}).get("as_of_date") or "").strip()
    if len(tech_date) >= 10:
        return tech_date[:10]

    created_raw = str(pred.get("created_at") or "").strip()
    try:
        dt = datetime.fromisoformat(created_raw.replace("Z", "+00:00"))
        # Pre-open weekday predictions (e.g. Monday 03:30) target THAT day's session -> roll anchor back 1 day
        if dt.weekday() < 5 and (dt.hour * 60 + dt.minute) < (9 * 60 + 30):
            return (dt.date() - timedelta(days=1)).isoformat()
        return dt.date().isoformat()
    except ValueError:
        return created_raw[:10]


async def run_weekly_review(
    db: Database,
    prediction_id: int,
    actual_override: dict[str, Any] | None = None,
    gemini_client: GeminiClient | None = None,
) -> dict[str, Any]:
    """Run weekend review against actual trading week performance and store lessons into stock_memories."""
    pred = get_prediction_detail(db, prediction_id)
    code = pred["symbol"]
    name = pred["stock_name"]

    if gemini_client is None:
        gemini_client, _, _ = build_clients_from_settings(db.get_all_settings())

    if actual_override is not None:
        actual = {
            "status": "ok",
            "actual_open": float(actual_override["actual_open"]),
            "actual_close": float(actual_override["actual_close"]),
            "actual_high": float(actual_override["actual_high"]),
            "actual_low": float(actual_override["actual_low"]),
            "actual_pct": float(actual_override["actual_pct"]),
            "trading_days": int(actual_override.get("trading_days", 5)),
        }
    else:
        review_after_date = resolve_review_after_date(pred)
        actual = await fetch_actual_week_performance(code, after_date=review_after_date, max_trading_days=5)
        if actual.get("status") != "ok":
            raise ValueError(actual.get("error") or "无法获取本周真实 K 线行情")

    direction_hit, range_hit = evaluate_objective_hit(pred, actual["actual_pct"])

    review_prompt = json.dumps(
        {
            "stock": f"{name}({code})",
            "week_label": pred["week_label"],
            "prediction": {
                "version": pred["version"],
                "lights_rating": pred["lights_rating"],
                "expected_direction": pred["expected_direction"],
                "expected_low_pct": pred["expected_low_pct"],
                "expected_high_pct": pred["expected_high_pct"],
                "confidence": pred["confidence"],
                "support_price": pred["support_price"],
                "resistance_price": pred["resistance_price"],
                "invalidation_triggers": pred["invalidation_triggers"],
                "bull_r1": pred.get("bull_r1"),
                "bear_r1": pred.get("bear_r1"),
                "judge_r2": pred.get("judge_r2"),
                "midweek_checks": pred.get("midweek_checks"),
            },
            "actual_week_result": {
                **{k: v for k, v in actual.items() if k != "bars"},
                "direction_hit": bool(direction_hit),
                "range_hit": bool(range_hit),
            },
        },
        ensure_ascii=False,
    )

    resp = await gemini_client.generate(
        system_prompt=WEEKLY_REVIEW_SYSTEM,
        user_prompt=review_prompt,
        temperature=0.25,
        use_google_search=False,
        json_mode=True,
    )
    parsed = extract_json_object(resp.text)

    bull_score = float(parsed.get("bull_score") or 50)
    bear_score = float(parsed.get("bear_score") or 50)
    judge_score = float(parsed.get("judge_score") or (75 if direction_hit else 40))
    review_md = str(parsed.get("review_markdown") or "")
    lessons = parsed.get("lessons") or []
    ts = now_iso()

    with db.connect() as conn:
        cur = conn.execute(
            """
            INSERT INTO weekly_reviews (
                prediction_id, symbol, week_label,
                actual_open, actual_close, actual_high, actual_low, actual_pct,
                direction_hit, range_hit, bull_score, bear_score, judge_score,
                review_markdown, lessons_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                prediction_id,
                code,
                pred["week_label"],
                actual["actual_open"],
                actual["actual_close"],
                actual["actual_high"],
                actual["actual_low"],
                actual["actual_pct"],
                direction_hit,
                range_hit,
                bull_score,
                bear_score,
                judge_score,
                review_md,
                json.dumps(lessons, ensure_ascii=False),
                ts,
            ),
        )
        review_id = int(cur.lastrowid)

        for item in lessons:
            if not isinstance(item, dict) or not str(item.get("lesson") or "").strip():
                continue
            scope = str(item.get("scope") or "STOCK").upper()
            mem_symbol = None if scope == "GLOBAL" else code
            conn.execute(
                """
                INSERT INTO stock_memories (symbol, source_review_id, lesson, category, active, created_at)
                VALUES (?, ?, ?, ?, 1, ?)
                """,
                (
                    mem_symbol,
                    review_id,
                    str(item["lesson"]).strip(),
                    str(item.get("category") or "GENERAL").strip(),
                    ts,
                ),
            )

    return {
        "id": review_id,
        "prediction_id": prediction_id,
        "symbol": code,
        "stock_name": name,
        "week_label": pred["week_label"],
        "actual_open": actual["actual_open"],
        "actual_close": actual["actual_close"],
        "actual_high": actual["actual_high"],
        "actual_low": actual["actual_low"],
        "actual_pct": actual["actual_pct"],
        "direction_hit": bool(direction_hit),
        "range_hit": bool(range_hit),
        "bull_score": bull_score,
        "bear_score": bear_score,
        "judge_score": judge_score,
        "review_markdown": review_md,
        "lessons": lessons,
        "created_at": ts,
    }


def get_review_scoreboard(db: Database, symbol: str | None = None) -> dict[str, Any]:
    with db.connect() as conn:
        if symbol:
            reviews = conn.execute(
                """
                SELECT wr.*, w.name AS stock_name, p.lights_rating, p.expected_direction,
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
                ORDER BY m.active DESC, m.id DESC LIMIT 60
                """,
                (symbol,),
            ).fetchall()
        else:
            reviews = conn.execute(
                """
                SELECT wr.*, w.name AS stock_name, p.lights_rating, p.expected_direction,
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
                ORDER BY m.active DESC, m.id DESC LIMIT 60
                """
            ).fetchall()

    review_list = []
    for r in reviews:
        d = dict(r)
        try:
            d["lessons"] = json.loads(d.get("lessons_json") or "[]")
        except Exception:
            d["lessons"] = []
        review_list.append(d)

    total = len(review_list)
    if total > 0:
        dir_hit_rate = round(sum(1 for r in review_list if r["direction_hit"]) / total * 100.0, 1)
        range_hit_rate = round(sum(1 for r in review_list if r["range_hit"]) / total * 100.0, 1)
        avg_bull = round(sum(float(r["bull_score"] or 0) for r in review_list) / total, 1)
        avg_bear = round(sum(float(r["bear_score"] or 0) for r in review_list) / total, 1)
        avg_judge = round(sum(float(r["judge_score"] or 0) for r in review_list) / total, 1)
    else:
        dir_hit_rate = range_hit_rate = avg_bull = avg_bear = avg_judge = 0.0

    return {
        "stats": {
            "total_reviews": total,
            "direction_hit_rate_pct": dir_hit_rate,
            "range_hit_rate_pct": range_hit_rate,
            "avg_bull_score": avg_bull,
            "avg_bear_score": avg_bear,
            "avg_judge_score": avg_judge,
        },
        "reviews": review_list,
        "memories": [dict(m) for m in memories],
    }
