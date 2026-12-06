"""Orchestrator for the full-power 2-round 3-agent A-share weekly debate."""

from __future__ import annotations

import asyncio
import json
import logging
import re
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

DEBATE_STEP_META: dict[str, tuple[int, str]] = {
    "run_started": (4, "启动推演"),
    "data_fetch": (12, "采集17源数据"),
    "bocha_search": (20, "6维深度检索"),
    "bocha_r1_done": (28, "首轮检索完成"),
    "data_ready": (33, "原始数据就绪"),
    "fact_sheet": (42, "事实清洗压缩"),
    "round1_research": (54, "首轮多空调研"),
    "round1_done": (64, "首轮举证完成"),
    "judge_r1": (72, "裁判一审质证"),
    "bocha_followup": (78, "争议焦点追证"),
    "judge_r1_done": (82, "进入二轮交锋"),
    "round2_debate": (88, "二轮交叉反击"),
    "round2_done": (92, "交锋结束"),
    "judge_r2": (95, "裁判终审裁决"),
    "position_advice": (98, "生成持仓预案"),
    "done": (100, "推演完成"),
}


def step_progress_info(step: str) -> tuple[int, str]:
    return DEBATE_STEP_META.get(step, (50, step or "推演中"))


def create_debate_run(db: Database, symbol: str, custom_focus: str = "") -> int:
    norm = normalize_a_share_symbol(symbol).code
    ts = now_iso()
    with db.connect() as conn:
        row = conn.execute("SELECT name FROM watchlist WHERE symbol = ?", (norm,)).fetchone()
        stock_name = (row["name"] if row else "") or norm
        initial_logs = [{"ts": ts, "step": "run_started", "label": "启动推演", "pct": 4, "message": f"启动 {stock_name}({norm}) 推演任务"}]
        cur = conn.execute(
            """
            INSERT INTO debate_runs (
                symbol, stock_name, custom_focus, status, current_step,
                progress_pct, logs_json, started_at
            ) VALUES (?, ?, ?, 'RUNNING', 'run_started', 4, ?, ?)
            """,
            (norm, stock_name, (custom_focus or "").strip(), json.dumps(initial_logs, ensure_ascii=False), ts),
        )
        return int(cur.lastrowid)


def append_debate_run_log(db: Database, run_id: int, step: str, message: str) -> tuple[int, str]:
    pct, label = step_progress_info(step)
    ts = now_iso()
    with db.connect() as conn:
        row = conn.execute("SELECT logs_json, progress_pct FROM debate_runs WHERE id = ?", (run_id,)).fetchone()
        if not row:
            return pct, label
        try:
            logs = json.loads(row["logs_json"] or "[]")
            if not isinstance(logs, list):
                logs = []
        except Exception:
            logs = []
        next_pct = max(int(row["progress_pct"] or 0), pct)
        logs.append({"ts": ts, "step": step, "label": label, "pct": next_pct, "message": message})
        conn.execute(
            "UPDATE debate_runs SET current_step = ?, progress_pct = ?, logs_json = ? WHERE id = ?",
            (step, next_pct, json.dumps(logs, ensure_ascii=False), run_id),
        )
        return next_pct, label


def finish_debate_run(
    db: Database,
    run_id: int,
    *,
    status: str,
    prediction_id: int | None = None,
    error_message: str = "",
    error_traceback: str = "",
) -> None:
    ts = now_iso()
    with db.connect() as conn:
        row = conn.execute("SELECT logs_json, progress_pct FROM debate_runs WHERE id = ?", (run_id,)).fetchone()
        if not row:
            return
        try:
            logs = json.loads(row["logs_json"] or "[]")
            if not isinstance(logs, list):
                logs = []
        except Exception:
            logs = []
        final_pct = 100 if status == "COMPLETED" else int(row["progress_pct"] or 0)
        if status == "FAILED":
            logs.append({"ts": ts, "step": "error", "label": "推演中断", "pct": final_pct, "message": error_message or "未知错误"})
        conn.execute(
            """
            UPDATE debate_runs
            SET status = ?, progress_pct = ?, prediction_id = COALESCE(?, prediction_id),
                error_message = ?, error_traceback = ?, logs_json = ?, finished_at = ?
            WHERE id = ?
            """,
            (status, final_pct, prediction_id, error_message, error_traceback, json.dumps(logs, ensure_ascii=False), ts, run_id),
        )


def _deserialize_debate_run(row: Any) -> dict[str, Any]:
    d = dict(row)
    try:
        logs = json.loads(d.pop("logs_json", "[]") or "[]")
        if not isinstance(logs, list):
            logs = []
    except Exception:
        logs = []
    d["logs"] = logs
    _, label = step_progress_info(d.get("current_step") or "")
    d["step_label"] = "推演中断" if d.get("status") == "FAILED" else label
    return d


def list_debate_runs(db: Database, symbol: str | None = None, limit: int = 15) -> list[dict[str, Any]]:
    with db.connect() as conn:
        if symbol:
            norm = normalize_a_share_symbol(symbol).code
            rows = conn.execute(
                "SELECT * FROM debate_runs WHERE symbol = ? ORDER BY id DESC LIMIT ?",
                (norm, limit),
            ).fetchall()
        else:
            rows = conn.execute(
                "SELECT * FROM debate_runs ORDER BY id DESC LIMIT ?",
                (limit,),
            ).fetchall()
    return [_deserialize_debate_run(r) for r in rows]


def get_debate_run(db: Database, run_id: int) -> dict[str, Any]:
    with db.connect() as conn:
        row = conn.execute("SELECT * FROM debate_runs WHERE id = ?", (run_id,)).fetchone()
    if not row:
        raise KeyError(f"未找到推演运行日志 #{run_id}")
    return _deserialize_debate_run(row)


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
        self.search_calls: int = 0
        self.search_provider: str = "bocha"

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

    def add_search(self, calls: int = 1, provider: str = "bocha") -> None:
        self.search_calls += max(0, int(calls))
        if provider:
            self.search_provider = provider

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
            "search": {"calls": self.search_calls, "provider": self.search_provider},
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


def _normalize_title_key(title: str) -> str:
    cleaned = re.sub(r"[\s\W_]+", "", (title or "").lower())
    return cleaned[:24]


def _dedupe_web_items(
    items: list[dict[str, str]],
    seen_urls: set[str],
    seen_titles: set[str],
    dim_label: str = "",
) -> list[dict[str, str]]:
    out: list[dict[str, str]] = []
    for raw in items or []:
        if not isinstance(raw, dict):
            continue
        title = str(raw.get("title") or "").strip()
        url = str(raw.get("url") or "").strip()
        if not title and not url:
            continue
        t_key = _normalize_title_key(title)
        if (url and url in seen_urls) or (t_key and t_key in seen_titles):
            continue
        if url:
            seen_urls.add(url)
        if t_key:
            seen_titles.add(t_key)
        entry = dict(raw)
        if dim_label:
            entry["dim_label"] = dim_label
        out.append(entry)
    return out


async def _run_round1_web_research(
    search_client: Any,
    stock_name: str,
    code: str,
    industry: str,
    custom_focus: str,
) -> tuple[list[dict[str, str]], list[dict[str, str]], list[dict[str, str]], set[str], set[str], int]:
    """Run 6-dimension parallel Chinese web research and deduplicate across all dimensions."""
    focus_tail = f" {custom_focus.strip()[:24]}" if custom_focus and custom_focus.strip() else ""
    ind_str = industry.strip() if industry and industry.strip() else "行业"

    specs = [
        ("利好催化", "bull", f"{stock_name} {code} 订单 合同 业绩 超预期 涨价 放量 利好{focus_tail}"),
        ("风险排雷", "bear", f"{stock_name} {code} 减持 解禁 问询函 诉讼 风险 利空 业绩下滑 质疑"),
        ("研报预期", "shared", f"{stock_name} {code} 券商 研报 评级 目标价 盈利预测 业绩点评"),
        ("互动易调研", "shared", f"{stock_name} {code} 机构调研 互动易 董秘 产能 在手订单 客户"),
        ("行业政策", "shared", f"{stock_name} {ind_str} 政策 产业链 景气度 龙头 竞争{focus_tail}"),
        ("资金舆情", "shared", f"{stock_name} {code} 龙虎榜 机构席位 游资 主力资金 题材 情绪"),
    ]

    raw_lists = await asyncio.gather(
        *(search_client.search(q, count=5) for _, _, q in specs),
        return_exceptions=True,
    )

    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    shared_web: list[dict[str, str]] = []
    bull_web: list[dict[str, str]] = []
    bear_web: list[dict[str, str]] = []

    for (dim_label, bucket, _), res in zip(specs, raw_lists):
        if isinstance(res, Exception) or not isinstance(res, list):
            continue
        cleaned = _dedupe_web_items(res, seen_urls, seen_titles, dim_label=dim_label)
        if bucket == "bull":
            bull_web.extend(cleaned)
        elif bucket == "bear":
            bear_web.extend(cleaned)
        else:
            shared_web.extend(cleaned)

    return shared_web, bull_web, bear_web, seen_urls, seen_titles, len(specs)


def _extract_dispute_queries(stock_name: str, code: str, judge_r1: dict[str, Any]) -> list[tuple[str, str]]:
    """Build up to 2 targeted verification queries from Judge Round-1 key disputes."""
    queries: list[tuple[str, str]] = []
    disputes = judge_r1.get("key_disputes") or []
    for d in disputes[:2]:
        if isinstance(d, dict):
            topic = str(d.get("topic") or "").strip()
            if topic:
                short_topic = topic[:28]
                queries.append((f"争议核查:{short_topic[:10]}", f"{stock_name} {code} {short_topic} 最新进展 数据"))

    if len(queries) < 2:
        fallback_qs = list(judge_r1.get("questions_for_bull") or []) + list(judge_r1.get("questions_for_bear") or [])
        for q in fallback_qs:
            if len(queries) >= 2:
                break
            q_txt = str(q or "").strip()[:28]
            if q_txt:
                queries.append(("争议核查", f"{stock_name} {code} {q_txt}"))

    return queries[:2]


async def _run_round2_dispute_research(
    search_client: Any,
    stock_name: str,
    code: str,
    judge_r1: dict[str, Any],
    seen_urls: set[str],
    seen_titles: set[str],
) -> tuple[list[dict[str, str]], int]:
    """Run up to 2 targeted verification searches driven by Round-1 Judge disputes."""
    q_specs = _extract_dispute_queries(stock_name, code, judge_r1)
    if not q_specs:
        return [], 0

    raw_lists = await asyncio.gather(
        *(search_client.search(q, count=4) for _, q in q_specs),
        return_exceptions=True,
    )
    followup: list[dict[str, str]] = []
    for (dim_label, _), res in zip(q_specs, raw_lists):
        if isinstance(res, Exception) or not isinstance(res, list):
            continue
        followup.extend(_dedupe_web_items(res, seen_urls, seen_titles, dim_label=dim_label))
    return followup, len(q_specs)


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

    bocha_shared: list[dict[str, str]] = []
    bocha_bull: list[dict[str, str]] = []
    bocha_bear: list[dict[str, str]] = []
    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    search_provider_name = db.get_all_settings().get("search_provider", "bocha") if db else "bocha"
    stock_industry = str(stock_row["industry"] or "") if "industry" in stock_row.keys() else ""

    if bocha_client.enabled:
        await emit("bocha_search", "正在并行开展 6 维度中文深度检索（利好/排雷/研报/互动易/行业/资金）...", None)
        bocha_shared, bocha_bull, bocha_bear, seen_urls, seen_titles, r1_calls = await _run_round1_web_research(
            bocha_client, packet["name"], code, stock_industry, custom_focus
        )
        tracker.add_search(calls=r1_calls, provider=search_provider_name)
        total_r1_web = len(bocha_shared) + len(bocha_bull) + len(bocha_bear)
        await emit(
            "bocha_r1_done",
            f"第 1 轮 6 维度检索完成：共去重收录 {total_r1_web} 篇最新中文资料（中性共享 {len(bocha_shared)} / 多方 {len(bocha_bull)} / 空方 {len(bocha_bear)}）",
            None,
        )

    await emit(
        "data_ready",
        f"数据采集完成（{packet['ok_source_count']}/{packet['total_source_count']} 源可用，共 {len(packet['evidence_items'])} 条编号证据）",
        {"ok_source_count": packet["ok_source_count"], "total_source_count": packet["total_source_count"]},
    )

    # Step 2: DeepSeek cleans & compresses raw evidence + 4 neutral web research dimensions into neutral Fact Sheet
    await emit("fact_sheet", "DeepSeek 正在清洗压缩 17 源一手数据与研报/互动易/行业/资金资料，生成中立《事实资料包》...", None)
    raw_ev_text = format_evidence_text(packet, extra_web_items=bocha_shared)
    fact_sheet = await _call_json_deepseek(
        deepseek_client,
        stage="fact_sheet",
        system_prompt=FACT_SHEET_SYSTEM,
        user_prompt=f"请清洗以下 {packet['name']}({code}) 的原始多源数据，生成中立《事实资料包》：\n\n{raw_ev_text}",
        tracker=tracker,
    )

    # Step 3: Round 1 Bull & Bear parallel independent research (strictly blind to user position & each other!)
    await emit("round1_research", "第 1 轮：驱动多方 & 空方独立调研（信息隔离 + 反共识检索）...", None)
    bull_sys, bull_usr = build_bull_r1_prompts(packet, fact_sheet, target_week, custom_focus, bocha_bull)
    bear_sys, bear_usr = build_bear_r1_prompts(packet, fact_sheet, target_week, custom_focus, bocha_bear)

    (bull_r1, bull_sources), (bear_r1, bear_sources) = await asyncio.gather(
        _call_json_gemini(gemini_client, "bull_r1", bull_sys, bull_usr, tracker, use_google_search=True, temperature=0.35),
        _call_json_gemini(gemini_client, "bear_r1", bear_sys, bear_usr, tracker, use_google_search=True, temperature=0.35),
    )
    bull_r1["web_sources"] = bull_sources + [
        {"title": x["title"], "url": x["url"]} for x in (bocha_bull + bocha_shared) if x.get("url")
    ]
    bear_r1["web_sources"] = bear_sources + [
        {"title": x["title"], "url": x["url"]} for x in (bocha_bear + bocha_shared) if x.get("url")
    ]

    await emit("round1_done", "第 1 轮多空独立举证完成，提交裁判一审质证...", {"bull_r1": bull_r1, "bear_r1": bear_r1})

    # Step 4: Round 1 Judge cross-examination (NO early verdict!)
    await emit("judge_r1", "第 1 轮裁判正在核查证据并生成《争议焦点与质证清单》（本轮不提前站队）...", None)
    j1_sys, j1_usr = build_judge_r1_prompts(packet, fact_sheet, bull_r1, bear_r1, target_week)
    judge_r1, _ = await _call_json_gemini(gemini_client, "judge_r1", j1_sys, j1_usr, tracker, use_google_search=False, temperature=0.25)

    # Step 4.5: Round 2 targeted verification searches driven by Judge's core disputes (up to 2 queries)
    followup_web: list[dict[str, str]] = []
    if bocha_client.enabled:
        await emit("bocha_followup", "第 2 轮定向查证：根据裁判《争议焦点》追加 2 次精准联网核查...", None)
        followup_web, r2_calls = await _run_round2_dispute_research(
            bocha_client, packet["name"], code, judge_r1, seen_urls, seen_titles
        )
        if r2_calls > 0:
            tracker.add_search(calls=r2_calls, provider=search_provider_name)
        if followup_web:
            judge_r1["followup_web_sources"] = [
                {"title": x["title"], "url": x["url"], "dim_label": x.get("dim_label", "争议核查")}
                for x in followup_web
                if x.get("url")
            ]

    await emit(
        "judge_r1_done",
        f"裁判一审质证清单已下发{f'（已补充 {len(followup_web)} 篇争议焦点核查资料）' if followup_web else ''}，进入第 2 轮交叉辩论...",
        {"judge_r1": judge_r1},
    )

    # Step 5: Round 2 Bull & Bear parallel rebuttal (with Round-2 dispute verification evidence)
    await emit("round2_debate", "第 2 轮：多方 & 空方针对争议焦点、裁判质证与追加核查资料展开交叉反击...", None)
    b2_sys, b2_usr = build_round2_rebuttal_prompts("bull", packet, fact_sheet, bull_r1, bear_r1, judge_r1, target_week, followup_web)
    r2_sys, r2_usr = build_round2_rebuttal_prompts("bear", packet, fact_sheet, bear_r1, bull_r1, judge_r1, target_week, followup_web)

    (bull_r2, _), (bear_r2, _) = await asyncio.gather(
        _call_json_gemini(gemini_client, "bull_r2", b2_sys, b2_usr, tracker, use_google_search=False, temperature=0.3),
        _call_json_gemini(gemini_client, "bear_r2", r2_sys, r2_usr, tracker, use_google_search=False, temperature=0.3),
    )
    await emit("round2_done", "第 2 轮交锋结束，裁判正在撰写最终盲测裁决书...", {"bull_r2": bull_r2, "bear_r2": bear_r2})

    # Step 6: Round 2 Judge final blind market verdict
    await emit("judge_r2", "裁判终审落槌：计算关灯评级、预期区间、支撑/压力位与证伪线...", None)
    j2_sys, j2_usr = build_judge_r2_verdict_prompts(
        packet, fact_sheet, bull_r1, bear_r1, judge_r1, bull_r2, bear_r2, target_week, followup_web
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
        run_row = conn.execute(
            "SELECT * FROM debate_runs WHERE prediction_id = ? ORDER BY id DESC LIMIT 1",
            (prediction_id,),
        ).fetchone()

    item = _deserialize_prediction_row(row)
    item["stock_name"] = row["stock_name"] or item["symbol"]
    item["midweek_checks"] = [dict(c) for c in checks]
    item["run_logs"] = _deserialize_debate_run(run_row)["logs"] if run_row else []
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
                       p.judge_r2_json, p.invalidation_triggers_json, p.created_at,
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
                       p.judge_r2_json, p.invalidation_triggers_json, p.created_at,
                       (SELECT COUNT(*) FROM midweek_checks mc WHERE mc.prediction_id = p.id) AS check_count,
                       (SELECT COUNT(*) FROM weekly_reviews wr WHERE wr.prediction_id = p.id) AS review_count
                FROM predictions p
                LEFT JOIN watchlist w ON w.symbol = p.symbol
                ORDER BY p.id DESC LIMIT ?
                """,
                (limit,),
            ).fetchall()

    items: list[dict[str, Any]] = []
    for r in rows:
        d = dict(r)
        raw_j2 = d.pop("judge_r2_json", "") or "{}"
        raw_trig = d.pop("invalidation_triggers_json", "") or "[]"
        try:
            j2 = json.loads(raw_j2)
        except Exception:
            j2 = {}
        try:
            triggers = json.loads(raw_trig)
            if not isinstance(triggers, list):
                triggers = []
        except Exception:
            triggers = []
        if not triggers and isinstance(j2.get("invalidation_triggers"), list):
            triggers = j2.get("invalidation_triggers") or []
        watch_dates = j2.get("key_watch_dates") if isinstance(j2.get("key_watch_dates"), list) else []

        d["verdict_summary"] = str(j2.get("verdict_summary") or j2.get("revision_reason") or "").strip()
        d["invalidation_triggers"] = [str(x).strip() for x in triggers if str(x).strip()]
        d["key_watch_dates"] = [str(x).strip() for x in watch_dates if str(x).strip()]
        items.append(d)
    return items
