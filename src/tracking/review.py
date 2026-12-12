"""Weekend objective review, scoreboard analytics, and AI lesson memory loop."""

from __future__ import annotations

import json
import re
from datetime import date, datetime, timedelta, timezone
from typing import Any

from src.data.kline import compute_window_performance_from_bars, fetch_tx_kline_async
from src.db import Database, now_iso
from src.debate.engine import get_prediction_detail
from src.llm.clients import GeminiClient, build_clients_from_settings, extract_json_object

CN_TZ = timezone(timedelta(hours=8))

WEEKLY_REVIEW_SYSTEM = """你是【A股投研复盘教练】。
本自然周交易已经结束，你将拿到：
1. 本周初（v1）及周中历次更新（v2/v3…）的完整决策轨迹（含各版核心结论、多空一二轮论点与周中快检记录）；
2. 本周真实的开/高/低/收盘价与整周涨跌幅，以及每个版本在其自身覆盖交易日窗口内的真实涨跌幅与客观方向/区间命中结果。

请你做一次极其诚实、不甩锅、可沉淀的周末单次全轨迹复盘：
- 分别给多方、空方、裁判打分（0~100分，结合真实走势与论证逻辑质量）；
- 若本周存在多版更新（v1→v2→v3…），必须结合各版本自身的窗口涨跌幅与改判摘要专门点评【周中动态调整轨迹】：每次周中重跑/修正究竟是“关键拐点及时纠偏”，还是“被日内洗盘噪音带偏了方向”；
- 拆解本周真正主导涨跌的核心因子是什么，推演漏掉了什么；
- 提炼 1~3 条**高复用价值的经验教训**，供以后再次推演该股或大A时自动注入记忆库！

严格输出 JSON 对象：
{
  "bull_score": 0到100整数,
  "bear_score": 0到100整数,
  "judge_score": 0到100整数,
  "review_markdown": "结构化中文复盘报告（Markdown，含：一、实盘对照；二、多空裁判与周中版本轨迹点评；三、核心归因；四、下周改进建议）",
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
    low = pred.get("expected_low_pct")
    high = pred.get("expected_high_pct")
    if low is not None and high is not None:
        lo, hi = min(float(low), float(high)), max(float(low), float(high))
        range_hit = 1 if lo <= actual_pct <= hi else 0
    else:
        range_hit = 0

    direction = str(pred.get("expected_direction") or "SIDEWAYS").upper()
    if direction == "UP":
        direction_hit = 1 if actual_pct > 0.3 else 0
    elif direction == "DOWN":
        direction_hit = 1 if actual_pct < -0.3 else 0
    else:
        # SIDEWAYS hits if return stays within ±2.5% OR lands inside the Judge's own calibrated sideways band
        direction_hit = 1 if (abs(actual_pct) <= 2.5 or range_hit == 1) else 0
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
    dp = pred.get("data_packet") or {}
    quote = dp.get("quote") or {}
    try:
        snap_price = float(quote.get("price") or 0)
    except (TypeError, ValueError):
        snap_price = 0.0
    if snap_price <= 0:
        return None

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
                return snap_price
            return None
        except ValueError:
            continue
    return None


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


async def run_weekly_review(
    db: Database,
    prediction_id: int,
    actual_override: dict[str, Any] | None = None,
    gemini_client: GeminiClient | None = None,
    now_dt: datetime | None = None,
) -> dict[str, Any]:
    """Run ONE unified weekend review across the entire natural-week dossier (v1->v2->v3...) and store lessons."""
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

    if gemini_client is None:
        gemini_client, _, _ = build_clients_from_settings(db.get_all_settings())

    v1_time_ctx = (v1_pred.get("data_packet") or {}).get("time_ctx") or {}
    target_days = int(v1_time_ctx.get("remaining_trading_days") or 5)
    week_end_date = resolve_review_week_end_date(v1_pred)

    all_bars: list[dict[str, Any]] | None = None
    if actual_override is not None:
        actual = {
            "status": "ok",
            "actual_open": float(actual_override["actual_open"]),
            "actual_close": float(actual_override["actual_close"]),
            "actual_high": float(actual_override["actual_high"]),
            "actual_low": float(actual_override["actual_low"]),
            "actual_pct": float(actual_override["actual_pct"]),
            "trading_days": int(actual_override.get("trading_days", target_days)),
        }
    else:
        ensure_natural_week_closed(week_end_date, now_dt=now_dt)
        kline_res = await fetch_tx_kline_async(code, period="day", count=60, adjust="qfq")
        if kline_res.get("status") != "ok":
            raise ValueError(kline_res.get("error") or "无法获取本周真实 K 线行情")
        all_bars = kline_res["bars"]
        review_after_date = resolve_review_after_date(v1_pred)
        actual = compute_window_performance_from_bars(
            all_bars,
            after_date=review_after_date,
            until_date=week_end_date,
            max_trading_days=max(1, min(5, target_days)),
            anchor_price=resolve_intraday_anchor_price(v1_pred),
        )
        if actual.get("status") != "ok":
            raise ValueError(actual.get("error") or "无法获取本周真实 K 线行情")

    # Evaluate each version against ITS OWN remaining-week window so midweek revisions are never judged on Monday's move
    per_version_eval: dict[int, dict[str, Any]] = {}
    for vk in full_versions:
        vid = int(vk["id"])
        if all_bars is not None:
            vk_tc = (vk.get("data_packet") or {}).get("time_ctx") or {}
            vk_days = max(1, min(5, int(vk_tc.get("remaining_trading_days") or target_days)))
            vk_perf = compute_window_performance_from_bars(
                all_bars,
                after_date=resolve_review_after_date(vk),
                until_date=week_end_date,
                max_trading_days=vk_days,
                anchor_price=resolve_intraday_anchor_price(vk),
            )
            vk_pct = float(vk_perf["actual_pct"]) if vk_perf.get("status") == "ok" else float(actual["actual_pct"])
            vk_base = vk_perf.get("base_close") if vk_perf.get("status") == "ok" else actual.get("base_close")
        else:
            vk_pct = float(actual["actual_pct"])
            vk_base = actual.get("base_close")
        d_hit, r_hit = evaluate_objective_hit(vk, vk_pct)
        per_version_eval[vid] = {
            "window_actual_pct": vk_pct,
            "base_price": vk_base,
            "direction_hit": d_hit,
            "range_hit": r_hit,
        }

    final_eval = per_version_eval[anchor_pred_id]
    v1_eval = per_version_eval[int(v1_pred["id"])]
    direction_hit, range_hit = final_eval["direction_hit"], final_eval["range_hit"]
    v1_dir_hit, v1_rng_hit = v1_eval["direction_hit"], v1_eval["range_hit"]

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
                "window_direction_hit": bool(ev["direction_hit"]),
                "window_range_hit": bool(ev["range_hit"]),
            }
        )

    review_prompt = json.dumps(
        {
            "stock": f"{name}({code})",
            "week_label": v1_pred["week_label"],
            "iso_week": final_pred.get("iso_week") or v1_pred.get("iso_week") or "",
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
                "lights_rating": final_pred["lights_rating"],
                "expected_direction": final_pred["expected_direction"],
                "expected_low_pct": final_pred["expected_low_pct"],
                "expected_high_pct": final_pred["expected_high_pct"],
                "confidence": final_pred["confidence"],
                "support_price": final_pred["support_price"],
                "resistance_price": final_pred["resistance_price"],
                "invalidation_triggers": final_pred["invalidation_triggers"],
                "bull_r1": final_pred.get("bull_r1"),
                "bear_r1": final_pred.get("bear_r1"),
                "bull_r2": final_pred.get("bull_r2"),
                "bear_r2": final_pred.get("bear_r2"),
                "judge_r2": final_pred.get("judge_r2"),
                "midweek_checks": final_pred.get("midweek_checks"),
            },
            "actual_week_result": {
                **{k: v for k, v in actual.items() if k != "bars"},
                "final_version_window_actual_pct": final_eval["window_actual_pct"],
                "direction_hit": bool(direction_hit),
                "range_hit": bool(range_hit),
                "v1_direction_hit": bool(v1_dir_hit),
                "v1_range_hit": bool(v1_rng_hit),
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
                direction_hit, range_hit, bull_score, bear_score, judge_score,
                review_markdown, lessons_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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
