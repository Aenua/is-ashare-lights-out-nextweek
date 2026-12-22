"""Orchestrator for the StressTest-Bayesian-V3 4-step A-share weekly reasoning engine."""

from __future__ import annotations

import asyncio
import inspect
import json
import logging
import re
from datetime import date, datetime, timedelta
from typing import Any, Awaitable, Callable

from urllib.parse import urlparse

from src.config import PROVIDER_BY_ID
from src.data.market_intel import build_stock_evidence_packet
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.debate.prompts import (
    build_bear_r1_prompts,
    build_bull_r1_prompts,
    build_dispute_fact_check_prompts,
    build_judge_r1_prompts,
    build_judge_r2_verdict_prompts,
    build_position_advice_prompts,
    build_regime_arbiter_prompts,
    build_round2_rebuttal_prompts,
    build_shared_dossier_prefix,
    build_stress_tester_prompts,
    build_thesis_architect_prompts,
)
from src.debate.verifiers import (
    audit_stage_citations,
    build_deterministic_dossier_audit,
    compute_ashare_price_limits,
    compute_bayesian_base_rate,
    compute_bayesian_payoff_ledger,
    compute_pillar_stress_survival,
    enforce_verdict_guardrails,
    normalize_pillar_weights,
    reconcile_verdict_with_payoff,
    verify_claims_against_dossier,
)
from src.llm.clients import (
    BochaSearchClient,
    DeepSeekClient,
    GeminiClient,
    GeminiSearchClient,
    LLMResponse,
    _match_grounding_url,
    build_clients_from_settings,
    build_stress_tester_client_from_settings,
    extract_json_object,
)
from src.portfolio import compute_position

logger = logging.getLogger(__name__)

ProgressCallback = Callable[[str, str, dict[str, Any] | None], Awaitable[None]]

DEBATE_STEP_META: dict[str, tuple[int, str]] = {
    "run_started": (4, "启动推演"),
    "data_fetch": (12, "采集45源数据"),
    "bocha_search": (20, "多路增量补盲"),
    "bocha_r1_done": (28, "首轮检索完成"),
    "data_ready": (33, "原始数据就绪"),
    "fact_sheet": (38, "环境确定性校验"),
    "bayesian_prior": (42, "贝叶斯基准率锚"),
    "thesis_start": (50, "全景因果立论"),
    "thesis_done": (62, "立论支柱锁定"),
    "stress_start": (68, "满血极限压测"),
    "stress_done": (82, "压测盖章完成"),
    "arbiter_start": (88, "贝叶斯三态终裁"),
    "arbiter_done": (94, "赔率精算完成"),
    # Legacy mad_v2 step keys preserved for historical run logs
    "round1_research": (54, "首轮多空调研"),
    "round1_done": (64, "首轮举证完成"),
    "judge_r1": (70, "裁判一审质证"),
    "bocha_followup": (76, "争议焦点追证"),
    "fact_check": (80, "争议事实核查"),
    "judge_r1_done": (84, "进入二轮交锋"),
    "round2_debate": (89, "二轮交叉反击"),
    "round2_done": (93, "交锋结束"),
    "judge_r2": (95, "裁判终审裁决"),
    "position_advice": (97, "生成持仓预案"),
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


def _next_weekday(d: date) -> date:
    cur = d + timedelta(days=1)
    while cur.weekday() >= 5:
        cur += timedelta(days=1)
    return cur


def _add_trading_weekdays(start: date, steps: int) -> date:
    cur = start
    rem = max(0, int(steps))
    while rem > 0:
        cur += timedelta(days=1)
        if cur.weekday() < 5:
            rem -= 1
    return cur


def extract_iso_week_key(week_label: str) -> str:
    """Extract canonical ISO week key like '2026-W50' from any week_label string."""
    m = re.search(r"(\d{4}-W\d{2})", str(week_label or ""))
    return m.group(1) if m else str(week_label or "").strip()[:16]


def infer_target_week_context(
    now_dt: datetime | None = None,
    latest_close_date: str | None = None,
    explicit_week_label: str = "",
) -> dict[str, Any]:
    """Infer exact A-share NATURAL-WEEK target window ending on Friday (Mon–Fri).

    Natural-week rules:
    - Friday >= 15:00, Saturday, Sunday, or Monday < 09:30 -> full Mon–Fri (5 trading days) of upcoming week.
    - Monday >= 15:00 through Friday < 15:00 (including Thursday evening & Friday pre-open!) ->
      remaining trading days of THIS natural week ending THIS Friday (1..4 trading days).
    """
    now = now_dt or datetime.now()
    today = now.date()
    mins = now.hour * 60 + now.minute

    close_d: date | None = None
    if latest_close_date and len(str(latest_close_date).strip()) >= 10:
        try:
            close_d = date.fromisoformat(str(latest_close_date).strip()[:10])
        except ValueError:
            close_d = None

    if close_d is not None:
        if today > close_d:
            # Weekend, Monday pre-open (close_d = Fri), or next morning pre-open (e.g. Tue 00:26 or Fri 08:30)
            start_d = _next_weekday(close_d)
            if today.weekday() < 5 and today > start_d:
                start_d = today if mins < 15 * 60 else _next_weekday(today)
        elif today == close_d:
            # Same-day data present: before 15:00 covers today; after 15:00 starts next trading day (Thu 16:00 -> Fri; Fri 16:00 -> next Mon)
            start_d = today if mins < 15 * 60 else _next_weekday(today)
        else:
            start_d = _next_weekday(close_d)
    else:
        if today.weekday() >= 5:
            start_d = _next_weekday(today)
        elif today.weekday() == 4 and mins >= 15 * 60:
            start_d = _next_weekday(today)
        elif mins < 15 * 60:
            start_d = today
        else:
            start_d = _next_weekday(today)

    if close_d is not None and start_d < close_d:
        start_d = _next_weekday(close_d)

    # Always anchor end_d to Friday of `start_d`'s natural trading week!
    end_d = start_d + timedelta(days=4 - start_d.weekday())
    remaining_days = max(1, (end_d - start_d).days + 1)
    iso = start_d.isocalendar()
    iso_week = f"{iso.year}-W{iso.week:02d}"
    if remaining_days == 5:
        inferred_label = f"{iso_week} ({start_d.strftime('%m/%d')}-{end_d.strftime('%m/%d')})"
    elif remaining_days == 1:
        inferred_label = f"{iso_week} ({start_d.strftime('%m/%d')} 周五收官1日)"
    else:
        inferred_label = f"{iso_week} ({start_d.strftime('%m/%d')}-{end_d.strftime('%m/%d')} 本周剩余{remaining_days}日)"

    final_label = explicit_week_label.strip() or inferred_label
    is_intraday_bar = bool(
        close_d is not None
        and close_d == today
        and today.weekday() < 5
        and (9 * 60 + 15) <= mins < (15 * 60)
    )
    return {
        "iso_week": extract_iso_week_key(final_label) or iso_week,
        "week_label": final_label,
        "start_date": start_d.isoformat(),
        "end_date": end_d.isoformat(),
        "remaining_trading_days": remaining_days,
        "latest_close_date": close_d.isoformat() if close_d else "",
        "is_intraday": is_intraday_bar,
        "generated_at": now.isoformat(timespec="seconds").replace("T", " "),
    }


def infer_target_week_label(
    today: date | datetime | None = None,
    latest_close_date: str | None = None,
) -> str:
    """Infer target next 5-trading-day week label (ISO week), honoring market open/close cutoff."""
    if isinstance(today, datetime):
        now_dt = today
    elif isinstance(today, date):
        now_dt = datetime(today.year, today.month, today.day, 8, 0, 0)
    else:
        now_dt = datetime.now()
    return infer_target_week_context(now_dt=now_dt, latest_close_date=latest_close_date)["week_label"]


class TokenTracker:
    def __init__(self, search_provider: str = "gemini_search") -> None:
        self.calls: list[dict[str, Any]] = []
        self.search_calls: int = 0
        self.search_provider: str = (search_provider or "gemini_search").strip().lower()
        self.search_by_provider: dict[str, int] = {}

    def add(self, stage: str, resp: LLMResponse) -> None:
        thoughts_t = int(getattr(resp, "thoughts_tokens", 0) or 0)
        tool_pt = int(getattr(resp, "tool_prompt_tokens", 0) or 0)
        ws_reqs = int(getattr(resp, "web_search_requests", 0) or 0)
        self.calls.append(
            {
                "stage": stage,
                "provider": resp.provider,
                "model": resp.model,
                "prompt_tokens": resp.prompt_tokens,
                "completion_tokens": resp.completion_tokens,
                "total_tokens": resp.total_tokens,
                "cached_tokens": int(getattr(resp, "cached_tokens", 0) or 0),
                "thoughts_tokens": thoughts_t,
                "tool_prompt_tokens": tool_pt,
            }
        )
        # Auto-attribute native web-search fees on direct LLM calls (e.g. Step 2 stress_tester or midweek_revision)
        if ws_reqs > 0 and stage not in {
            "gemini_search_r1",
            "gemini_search_r2",
            "midweek_web_search",
            "review_web_search",
        }:
            prov_key = str(resp.provider or "gemini").strip().lower()
            sp_id = "gemini_search" if prov_key == "gemini" else f"{prov_key}_search"
            self.add_search(ws_reqs, provider=sp_id)

    def add_search(self, calls: int = 1, provider: str = "bocha") -> None:
        n = max(0, int(calls))
        self.search_calls += n
        if provider:
            p_norm = str(provider).strip().lower()
            self.search_provider = p_norm
            if n > 0:
                self.search_by_provider[p_norm] = self.search_by_provider.get(p_norm, 0) + n

    def summary(self) -> dict[str, Any]:
        by_provider: dict[str, dict[str, int]] = {}
        for c in self.calls:
            p = c["provider"]
            bucket = by_provider.setdefault(
                p,
                {
                    "prompt_tokens": 0,
                    "completion_tokens": 0,
                    "total_tokens": 0,
                    "cached_tokens": 0,
                    "thoughts_tokens": 0,
                    "calls": 0,
                },
            )
            bucket["prompt_tokens"] += c["prompt_tokens"]
            bucket["completion_tokens"] += c["completion_tokens"]
            bucket["total_tokens"] += c["total_tokens"]
            bucket["cached_tokens"] += c.get("cached_tokens", 0)
            bucket["thoughts_tokens"] += c.get("thoughts_tokens", 0)
            bucket["calls"] += 1
        return {
            "total_tokens": sum(c["total_tokens"] for c in self.calls),
            "cached_tokens": sum(c.get("cached_tokens", 0) for c in self.calls),
            "thoughts_tokens": sum(c.get("thoughts_tokens", 0) for c in self.calls),
            "by_provider": by_provider,
            "search": {
                "calls": self.search_calls,
                "provider": self.search_provider,
                "by_provider": dict(self.search_by_provider),
            },
            "calls": self.calls,
        }


def _client_accepts_kwarg(fn: Any, kw: str) -> bool:
    try:
        sig = inspect.signature(fn)
    except (TypeError, ValueError):
        return False
    for p in sig.parameters.values():
        if p.kind == inspect.Parameter.VAR_KEYWORD or p.name == kw:
            return True
    return False


def _is_tier2_provider(provider_id: str) -> bool:
    pid = str(provider_id or "").strip().lower()
    if pid in {"deepseek", "openai_compat"}:
        return True
    return str(PROVIDER_BY_ID.get(pid, {}).get("tier") or "") == "more"


async def _call_json_gemini(
    client: Any,
    stage: str,
    system_prompt: str,
    user_prompt: str,
    tracker: TokenTracker,
    use_google_search: bool = False,
    temperature: float = 0.3,
    thinking_budget: int | None = None,
    json_mode: bool | None = None,
    timeout: float | None = None,
    allow_search_degrade: bool = False,
) -> tuple[dict[str, Any], list[dict[str, str]]]:
    eff_json_mode = (not use_google_search) if json_mode is None else bool(json_mode)
    gen_kwargs: dict[str, Any] = {
        "system_prompt": system_prompt,
        "user_prompt": user_prompt,
        "temperature": temperature,
        "use_google_search": use_google_search,
        "json_mode": eff_json_mode,
    }
    if thinking_budget is not None and _client_accepts_kwarg(client.generate, "thinking_budget"):
        gen_kwargs["thinking_budget"] = thinking_budget
    if timeout is not None and _client_accepts_kwarg(client.generate, "timeout"):
        gen_kwargs["timeout"] = timeout

    try:
        resp = await client.generate(**gen_kwargs)
    except Exception as exc:
        if allow_search_degrade and use_google_search:
            msg = str(exc)
            if not any(code in msg for code in ("(401)", "(403)", "(429)")):
                logger.warning("Stage %s live search failed on %s; retrying pure dossier mode: %s", stage, getattr(client, "model", ""), exc)
                fallback_kwargs = dict(gen_kwargs)
                fallback_kwargs["use_google_search"] = False
                resp = await client.generate(**fallback_kwargs)
            else:
                raise
        else:
            raise

    tracker.add(stage, resp)
    try:
        parsed = extract_json_object(resp.text)
    except ValueError:
        fix_kwargs: dict[str, Any] = {
            "system_prompt": "你是严格的 JSON 格式化器。将输入内容无损整理为一个合法 JSON 对象，不加任何解释。",
            "user_prompt": resp.text,
            "temperature": 0.0,
            "use_google_search": False,
            "json_mode": True,
        }
        if _client_accepts_kwarg(client.generate, "thinking_budget"):
            fix_kwargs["thinking_budget"] = 512
        fix_resp = await client.generate(**fix_kwargs)
        tracker.add(f"{stage}_json_fix", fix_resp)
        parsed = extract_json_object(fix_resp.text)
    return parsed, resp.grounding_sources


def _normalize_title_key(title: str) -> str:
    return re.sub(r"[\s\W_]+", "", (title or "").lower())


_BARE_DOMAIN_TITLE_RE = re.compile(r"^[a-z0-9-]+(?:\.[a-z0-9-]+)+$", re.IGNORECASE)


def _is_grounding_redirect_url(url: str) -> bool:
    return "vertexaisearch.cloud.google.com/grounding" in (url or "").lower()


def _dedupe_web_items(
    items: list[dict[str, str]],
    seen_urls: set[str],
    seen_titles: set[str],
    dim_label: str = "",
) -> list[dict[str, str]]:
    """Pure exact-URL / exact-title structural deduplication.

    Zero keyword cropping and zero static media-tier stickers: semantic relevance,
    event deduplication, and source authority evaluation belong 100% to the LLM.
    Note: One Google Search grounding page (e.g. an official `sseinfo.com` Q&A list)
    can legitimately yield multiple distinct facts with different titles, so backfilled
    grounding redirect URIs never drop a distinct-titled fact.
    """
    out: list[dict[str, str]] = []
    for raw in items or []:
        if not isinstance(raw, dict):
            continue
        title = str(raw.get("title") or "").strip()
        url = str(raw.get("url") or "").strip()
        if not title and not url:
            continue
        t_key = _normalize_title_key(title)
        is_grounding_u = _is_grounding_redirect_url(url)
        if t_key and t_key in seen_titles:
            continue
        if url and not (is_grounding_u and t_key) and url in seen_urls:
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


_DOSSIER_CURATOR_SYSTEM = (
    "你是 A 股投研卷宗的非结构化语义去重与相关性甄别助手。\n"
    "【铁律：只输出保留项的整数下标 JSON，严禁改写或摘要任何原文！】\n"
    "请结合该公司的真实主营业务、核心题材与已知官方公告，对以下三组原始候选条目做纯粹的语义筛选：\n"
    "1. `keep_news`（从候选个股资讯 N 中挑出 0~8 条）：保留有实质经营/订单/产品/行业/治理信息的新闻；剔除①与已知官方公告内容完全重复的媒体转述通稿、②纯复述当日涨跌幅/主力资金流/融资融券的机器盘口快报、③仅在多股名单或 ETF 十大权重股里顺带一提本股的凑数稿。\n"
    "2. `keep_telegraph`（从候选财联社 7x24 电报 W 中挑出 0~6 条）：保留①影响 A 股整体风险偏好与流动性的重大宏观/央行/监管/汇率/外盘电报，以及②对该公司的真实主营业务、上下游原材料、运价/产品价格或关联赛道有实质传导的电报；剔除与该公司商业逻辑无关的气象灾害、地方交通、体育娱乐或其他无关个股快讯。\n"
    "3. `keep_web`（从联网检索 G 中剔除重复与垃圾）：**凡属独立的外部增量事实（包括未直接点名本股但影响其定价的海外产业链、海事/地缘、大宗原料、部委政策、竞品财报等）一律保留**！仅剔除：①与其他 G 条目或已知官方公告语义重复的同一事件（保留信息最完整/出处最权威的那一条）、②无具体事实的纯吹票广告或资金流复读机、③关键词搜索引擎误召回的与本标的及行业完全无关的其他个股杂讯。\n"
    "严格只输出合法 JSON 对象：{\"keep_news\": [整数下标...], \"keep_telegraph\": [整数下标...], \"keep_web\": [整数下标...]}"
)


async def curate_unstructured_dossier(
    cleaning_client: Any,
    packet: dict[str, Any],
    r1_web_items: list[dict[str, str]],
    tracker: TokenTracker | None = None,
    stage_name: str = "dossier_curation",
    custom_focus: str = "",
    prompt_overrides: dict[str, str] | None = None,
) -> list[dict[str, str]]:
    """Semantically curate [N] news, [W] telegraph, and [G] web items by index using the fast LLM (zero text rewrite)."""
    from src.prompts_registry import get_custom_instruction

    raw_news = list(packet.get("raw_stock_news") or [])
    raw_tels = list(packet.get("raw_telegraph") or [])
    web_list = list(r1_web_items or [])

    if not cleaning_client or not getattr(cleaning_client, "api_key", ""):
        return web_list
    if not raw_news and not raw_tels and not web_list:
        return web_list

    ev_items = list(packet.get("evidence_items") or [])
    base_evs = [ev for ev in ev_items if ev.get("category") not in {"个股资讯", "财联社电报"}]
    ann_lines = [
        f"- ({ev.get('date', '')}) {ev.get('text', '')}"
        for ev in base_evs
        if ev.get("source") == "em_announcements"
    ]
    biz_lines = [
        str(ev.get("text") or "")[:200]
        for ev in base_evs
        if ev.get("source") in {"em_stock_info", "em_main_business", "em_core_themes"}
    ]
    profile_biz = str((packet.get("profile") or {}).get("main_business") or "").strip()[:160]
    if profile_biz and not any(profile_biz[:24] in ln for ln in biz_lines):
        biz_lines.insert(0, f"主营：{profile_biz}")

    prompt_parts = [
        f"标的：{packet.get('name', '')} ({packet.get('symbol', '')})",
        "公司主营与题材：\n" + ("\n".join(biz_lines) if biz_lines else "无"),
        "已知官方公告（勿在资讯/检索中重复保留同一公告转述）：\n" + ("\n".join(ann_lines) if ann_lines else "无"),
    ]
    if custom_focus and custom_focus.strip():
        prompt_parts.append(f"用户特别关注点（与此相关的资讯/电报/检索须优先保留）：{custom_focus.strip()[:100]}")
    if raw_news:
        prompt_parts.append(
            "候选个股资讯 N：\n"
            + "\n".join(
                f"[{i}] ({n.get('date', '')} | {n.get('source', '')}) {n.get('title', '')} — {str(n.get('snippet', ''))[:220]}"
                for i, n in enumerate(raw_news)
            )
        )
    if raw_tels:
        prompt_parts.append(
            "候选 7x24 电报 W：\n"
            + "\n".join(
                f"[{i}] ({t.get('time', '')}) {t.get('title', '')} {str(t.get('content', ''))[:220]}".strip()
                for i, t in enumerate(raw_tels)
            )
        )
    if web_list:
        prompt_parts.append(
            "候选联网检索 G：\n"
            + "\n".join(
                f"[{i}] ({w.get('date', '')} | {w.get('site', '')}) {w.get('title', '')} — {str(w.get('snippet', ''))[:220]}"
                for i, w in enumerate(web_list)
            )
        )

    chat_kwargs: dict[str, Any] = {"timeout": 45.0}
    if isinstance(cleaning_client, GeminiClient):
        chat_kwargs["thinking_budget"] = 512

    custom_cur = get_custom_instruction("dossier_curation", prompt_overrides)
    cur_sys = (
        f"{custom_cur}\n严格只输出合法 JSON 对象：{{\"keep_news\": [整数下标...], \"keep_telegraph\": [整数下标...], \"keep_web\": [整数下标...]}}"
        if custom_cur
        else _DOSSIER_CURATOR_SYSTEM
    )
    try:
        resp = await cleaning_client.chat(
            system_prompt=cur_sys,
            user_prompt="\n\n".join(prompt_parts),
            temperature=0.0,
            json_mode=True,
            **chat_kwargs,
        )
        if tracker is not None:
            tracker.add(stage_name, resp)
        parsed = extract_json_object(resp.text)
    except Exception as exc:
        logger.warning("LLM dossier curation skipped cleanly (using raw items): %s", exc)
        return web_list

    if not isinstance(parsed, dict) or not any(k in parsed for k in ("keep_news", "keep_telegraph", "keep_web")):
        return web_list

    def _pick_indices(raw_idx: Any, total: int, cap: int) -> list[int] | None:
        if not isinstance(raw_idx, list):
            return None
        picked: list[int] = []
        seen_i: set[int] = set()
        for val in raw_idx:
            try:
                idx = int(val)
            except (TypeError, ValueError):
                continue
            if 0 <= idx < total and idx not in seen_i:
                seen_i.add(idx)
                picked.append(idx)
                if len(picked) >= cap:
                    break
        return picked

    n_idx = _pick_indices(parsed.get("keep_news"), len(raw_news), 8)
    w_idx = _pick_indices(parsed.get("keep_telegraph"), len(raw_tels), 6)
    g_idx = _pick_indices(parsed.get("keep_web"), len(web_list), max(len(web_list), 1))

    if raw_news or raw_tels:
        selected_news = [raw_news[i] for i in n_idx] if n_idx is not None else raw_news[:8]
        selected_tels = [raw_tels[i] for i in w_idx] if w_idx is not None else raw_tels[:6]
        rebuilt = list(base_evs)
        next_eid = len(rebuilt)
        for n in selected_news:
            next_eid += 1
            rebuilt.append(
                {
                    "id": f"N{next_eid}",
                    "category": "个股资讯",
                    "source": n.get("source") or "东财资讯",
                    "date": n.get("date") or "",
                    "text": f"{n.get('title', '')} — {n.get('snippet', '')}",
                }
            )
        for t in selected_tels:
            next_eid += 1
            rebuilt.append(
                {
                    "id": f"W{next_eid}",
                    "category": "财联社电报",
                    "source": "cls_telegraph",
                    "date": t.get("time") or "",
                    "text": f"{t.get('title', '')} {t.get('content', '')}".strip(),
                }
            )
        packet["evidence_items"] = rebuilt

    if g_idx is not None and web_list:
        return [web_list[i] for i in g_idx]
    return web_list


def _build_packet_search_context(packet: dict[str, Any]) -> str:
    """Distill a compact (~300 char) known-facts brief from the 45-source packet so Neon avoids duplicate searches and probes real anomalies."""
    lines: list[str] = []
    ev_items = packet.get("evidence_items") or []
    profile = packet.get("profile") or {}
    main_biz = str(profile.get("main_business") or "").strip()[:70]
    if main_biz:
        lines.append(f"主营：{main_biz}")
    for ev in ev_items:
        src = ev.get("source")
        if src == "em_core_themes":
            lines.append(f"核心题材：{str(ev.get('text') or '')[:90]}")
            break
    for src, lbl, lim in (
        ("em_financials", "最新财报", 110),
        ("em_balance_sheet", "资产负债", 110),
        ("em_valuation_history", "估值分位", 80),
    ):
        for ev in ev_items:
            if ev.get("source") == src:
                lines.append(f"{lbl}：{str(ev.get('text') or '')[:lim]}")
                break
    ann_titles = [
        f"({ev.get('date', '')}) {str(ev.get('text') or '')[:46]}"
        for ev in ev_items
        if ev.get("source") == "em_announcements"
    ][:5]
    if ann_titles:
        lines.append("已拉取公告（勿重搜）：" + "；".join(ann_titles))
    return "\n".join(lines)[:620]


def _merge_r1_web_for_shared_dossier(
    shared_web: list[dict[str, str]],
    bull_web: list[dict[str, str]],
    bear_web: list[dict[str, str]],
) -> list[dict[str, str]]:
    """Combine all Round-1 external web items into one lossless list for the shared dossier."""
    combined: list[dict[str, str]] = []
    seen_keys: set[str] = set()
    for item in list(shared_web or []) + list(bull_web or []) + list(bear_web or []):
        u = str(item.get("url") or "").strip()
        t_norm = _normalize_title_key(str(item.get("title") or ""))
        if _is_grounding_redirect_url(u) and t_norm:
            k = f"{u.lower()}::{t_norm}"
        else:
            k = (u or t_norm).lower()
        if not k or k in seen_keys:
            continue
        seen_keys.add(k)
        combined.append(item)
    return combined


def _collect_provenance_sources(
    web_items: list[dict[str, str]],
    extra_grounding_sources: list[dict[str, str]] | None = None,
    include_dim_label: bool = False,
) -> list[dict[str, str]]:
    """Build clean source citations, backfilling missing item URLs from grounding chunks while suppressing bare-domain noise cards."""
    out: list[dict[str, str]] = []
    seen_urls: set[str] = set()
    assigned_gs_urls: set[str] = set()
    seen_titles: set[str] = set()
    gs_pool = list(extra_grounding_sources or [])
    for x in web_items or []:
        u = str(x.get("url") or "").strip()
        if u:
            assigned_gs_urls.add(u)
        if not u and gs_pool:
            matched_u = _match_grounding_url(
                str(x.get("site") or ""),
                gs_pool,
                domain=str(x.get("domain") or ""),
                prefer_unused=assigned_gs_urls,
            )
            if matched_u:
                u = matched_u
                x["url"] = matched_u
        raw_t = str(x.get("title") or u).strip()
        if not raw_t:
            continue
        tier = f"[{x['source_tier']}] " if x.get("source_tier") else ""
        site = f"（{x['site']}）" if x.get("site") and x["site"] not in raw_t else ""
        label_t = f"{tier}{raw_t}{site}"
        is_grounding_u = _is_grounding_redirect_url(u)
        if label_t in seen_titles or (u and not is_grounding_u and u in seen_urls):
            continue
        if u:
            seen_urls.add(u)
        seen_titles.add(label_t)
        rec = {"title": label_t, "url": u, "site": str(x.get("site") or "")}
        if include_dim_label:
            rec["dim_label"] = str(x.get("dim_label") or "争议核查")
        out.append(rec)
    has_structured = len(out) > 0
    seen_bare_domains: set[str] = set()
    for gs in gs_pool:
        u = str(gs.get("url") or "").strip()
        t = str(gs.get("title") or u).strip()
        if not u or u in seen_urls:
            continue
        is_bare_domain = bool(_BARE_DOMAIN_TITLE_RE.match(t)) or t == u
        if has_structured and is_bare_domain:
            continue
        if is_bare_domain:
            dom_k = t.lower()
            if dom_k in seen_bare_domains:
                continue
            seen_bare_domains.add(dom_k)
        seen_urls.add(u)
        rec = {"title": f"[Google溯源] {t}", "url": u}
        if include_dim_label:
            rec["dim_label"] = "溯源原文"
        out.append(rec)
    return out


async def _run_round1_web_research(
    search_client: Any,
    stock_name: str,
    code: str,
    industry: str,
    custom_focus: str,
    existing_ann_titles: list[str] | None = None,
    tracker: TokenTracker | None = None,
    known_context: str = "",
) -> tuple[list[dict[str, str]], list[dict[str, str]], list[dict[str, str]], set[str], set[str], int, list[str]]:
    """Run incremental web research without post-LLM keyword cropping or static media-tier stickers."""
    yr = str(datetime.now().year)
    focus_short = f" {custom_focus.strip()[:12]}" if custom_focus and custom_focus.strip() else ""
    ind_str = (industry or "").strip().rstrip("ⅠⅡⅢ123") or "行业"

    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    for ann_t in existing_ann_titles or []:
        ak = _normalize_title_key(ann_t)
        if ak:
            seen_titles.add(ak)
    shared_web: list[dict[str, str]] = []
    bull_web: list[dict[str, str]] = []
    bear_web: list[dict[str, str]] = []
    query_logs: list[str] = []

    if isinstance(search_client, GeminiSearchClient):
        g_res = await search_client.research_stock_round1(
            stock_name=stock_name,
            code=code,
            industry=ind_str,
            custom_focus=custom_focus,
            known_context=known_context,
        )
        if tracker is not None:
            for resp in g_res.get("responses") or []:
                tracker.add("gemini_search_r1", resp)
        for it in g_res.get("items") or []:
            cleaned_one = _dedupe_web_items(
                [it],
                seen_urls,
                seen_titles,
                dim_label=str(it.get("dim_label") or ""),
            )
            for c_it in cleaned_one:
                bucket = str(c_it.get("bucket") or "shared").lower()
                if bucket == "bull":
                    bull_web.append(c_it)
                elif bucket == "bear":
                    bear_web.append(c_it)
                else:
                    shared_web.append(c_it)
        query_logs.extend(g_res.get("logs") or [])
        return shared_web, bull_web, bear_web, seen_urls, seen_titles, int(g_res.get("calls") or 0), query_logs

    specs = [
        ("突发催化订单", "bull", f"{stock_name} {yr} 订单 中标{focus_short}".strip()),
        ("反共识与负面", "bear", f"{stock_name} {yr} 风险 质疑"),
        ("互动易回复", "shared", f"{stock_name} 互动易 董秘 回复"),
        ("行业政策动态", "shared", f"{ind_str} {yr} 行业 政策 景气{focus_short}".strip()),
    ]

    raw_lists = await asyncio.gather(
        *(search_client.search(q, count=5) for _, _, q in specs),
        return_exceptions=True,
    )
    total_calls = len(specs)

    for (dim_label, bucket, q_str), res in zip(specs, raw_lists):
        if isinstance(res, Exception) or not isinstance(res, list):
            query_logs.append(f"[{dim_label}] `{q_str}` → 异常/0条")
            continue
        raw_cnt = len(res)
        cleaned = _dedupe_web_items(res, seen_urls, seen_titles, dim_label=dim_label)
        query_logs.append(f"[{dim_label}] `{q_str}` → 原始{raw_cnt}/保留{len(cleaned)}")
        if bucket == "bull":
            bull_web.extend(cleaned)
        elif bucket == "bear":
            bear_web.extend(cleaned)
        else:
            shared_web.extend(cleaned)

    if (len(shared_web) + len(bull_web) + len(bear_web)) == 0:
        fb_specs = [
            ("降级补盲-标的", f"{stock_name} {yr} 最新"),
            ("降级补盲-行业", f"{ind_str} {yr} 景气"),
        ]
        fb_lists = await asyncio.gather(
            *(search_client.search(q, count=5) for _, q in fb_specs),
            return_exceptions=True,
        )
        total_calls += len(fb_specs)
        for (dim_label, q_str), res in zip(fb_specs, fb_lists):
            if isinstance(res, Exception) or not isinstance(res, list):
                query_logs.append(f"[{dim_label}] `{q_str}` → 异常/0条")
                continue
            cleaned = _dedupe_web_items(res, seen_urls, seen_titles, dim_label=dim_label)
            query_logs.append(f"[{dim_label}] `{q_str}` → 原始{len(res)}/保留{len(cleaned)}")
            shared_web.extend(cleaned)

    return shared_web, bull_web, bear_web, seen_urls, seen_titles, total_calls, query_logs


def _extract_dispute_queries(
    stock_name: str,
    code: str,
    judge_r1: dict[str, Any],
    preserve_natural_query: bool = False,
) -> list[tuple[str, str]]:
    """Build 0~3 verification queries from Judge R1's `followup_queries` (full natural questions for Gemini Search, concise keywords for Bocha)."""
    queries: list[tuple[str, str]] = []
    seen_q: set[str] = set()
    clean_stock = (stock_name or code).strip()

    def _add_query(label: str, raw_q: str) -> None:
        if preserve_natural_query:
            q = re.sub(r"[\r\n\t]+", " ", str(raw_q or "")).strip()
            q = re.sub(r"\s+", " ", q)
            if not q:
                return
            # Preserve Judge R1's exact natural verification question (macro/maritime/supply-chain queries must NOT be polluted
            # by forcibly prepending the Chinese stock name, as `research_dispute_round2` already passes the stock context separately)
            q_final = q[:110].strip()
        else:
            q = re.sub(r"[，。！？；：、“”‘’\"'（）()【】\[\]]+", " ", str(raw_q or "")).strip()
            q = re.sub(r"\s+", " ", q)
            if not q:
                return
            if clean_stock and clean_stock not in q and code not in q:
                q = f"{clean_stock} {q}"
            tokens = q.split(" ")[:4]
            q_final = " ".join(tokens)[:34].strip()
        if q_final and q_final.lower() not in seen_q:
            seen_q.add(q_final.lower())
            queries.append((label, q_final))

    # 1. Preferred: structured concise queries authored directly by Judge R1.
    # If Judge R1 explicitly returned an empty list `[]`, respect it (no factual blind spots -> skip R2 search!).
    if "followup_queries" in judge_r1 and isinstance(judge_r1.get("followup_queries"), list):
        raw_fq = judge_r1["followup_queries"]
        for q_item in raw_fq:
            if len(queries) >= 3:
                break
            q_str = str(q_item or "").strip()
            if q_str:
                short_lbl = q_str.replace(clean_stock, "").strip()[:10] or "争议核查"
                _add_query(f"争议核查:{short_lbl}", q_str)
        return queries[:3]

    # 2. Legacy fallback (only when Judge R1 omitted `followup_queries` entirely)
    if len(queries) < 2:
        disputes = judge_r1.get("key_disputes") or []
        for d in disputes:
            if len(queries) >= 2:
                break
            if isinstance(d, dict):
                topic = str(d.get("topic") or "").strip()
                if topic:
                    short_topic = re.sub(r"[，。：:与和及的vsVS]+", " ", topic).strip()[:16]
                    _add_query(f"争议核查:{short_topic[:10]}", f"{clean_stock} {short_topic}")

    if len(queries) < 2:
        fallback_qs = list(judge_r1.get("questions_for_bull") or []) + list(judge_r1.get("questions_for_bear") or [])
        for q in fallback_qs:
            if len(queries) >= 2:
                break
            q_txt = str(q or "").strip()[:16]
            if q_txt:
                _add_query("争议核查", f"{clean_stock} {q_txt}")

    return queries[:2]


async def _run_round2_dispute_research(
    search_client: Any,
    stock_name: str,
    code: str,
    judge_r1: dict[str, Any],
    seen_urls: set[str],
    seen_titles: set[str],
    industry: str = "",
    tracker: TokenTracker | None = None,
) -> tuple[list[dict[str, str]], int, list[str]]:
    """Run targeted, relevance-filtered verification searches driven by Round-1 Judge disputes."""
    is_gemini_search = isinstance(search_client, GeminiSearchClient)
    q_specs = _extract_dispute_queries(stock_name, code, judge_r1, preserve_natural_query=is_gemini_search)
    if not q_specs:
        return [], 0, []

    if is_gemini_search:
        g_res = await search_client.research_dispute_round2(stock_name=stock_name, code=code, queries=q_specs)
        if tracker is not None:
            for resp in g_res.get("responses") or []:
                tracker.add("gemini_search_r2", resp)
        cleaned = _dedupe_web_items(g_res.get("items") or [], seen_urls, seen_titles)
        return cleaned[:8], int(g_res.get("calls") or 0), list(g_res.get("logs") or [])

    raw_lists = await asyncio.gather(
        *(search_client.search(q, count=4) for _, q in q_specs),
        return_exceptions=True,
    )
    followup: list[dict[str, str]] = []
    q_logs: list[str] = []
    for (dim_label, q_str), res in zip(q_specs, raw_lists):
        if isinstance(res, Exception) or not isinstance(res, list):
            q_logs.append(f"[{dim_label}] `{q_str}` → 异常/0条")
            continue
        cleaned = _dedupe_web_items(res, seen_urls, seen_titles, dim_label=dim_label)
        q_logs.append(f"[{dim_label}] `{q_str}` → 原始{len(res)}/保留{len(cleaned)}")
        followup.extend(cleaned)
    return followup[:6], len(q_specs), q_logs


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


def _build_stress_v_web_items(
    stress_data: dict[str, Any],
    extra_grounding_sources: list[dict[str, str]] | None,
) -> list[dict[str, str]]:
    """Pair Step 2 `web_verifications` with real grounding chunks into `[V1..Vk]` items (zero bare-domain noise)."""
    gs_pool = [g for g in (extra_grounding_sources or []) if isinstance(g, dict) and str(g.get("url") or "").strip()]
    raw_verifs = [v for v in (stress_data.get("web_verifications") or []) if isinstance(v, dict)]
    v_items: list[dict[str, str]] = []
    assigned_urls: set[str] = set()
    seen_titles: set[str] = set()

    for v in raw_verifs:
        title = str(v.get("title") or "").strip()
        if not title or "未执行外部搜索" in title or "留空" in title:
            continue
        u = str(v.get("url") or "").strip()
        site = str(v.get("site") or "").strip()
        domain = str(v.get("domain") or "").strip()
        if not u and gs_pool:
            matched_u = _match_grounding_url(site, gs_pool, domain=domain, prefer_unused=assigned_urls)
            if matched_u:
                u = matched_u
        if not u and not gs_pool:
            # Anti-hallucination gate: drop ungrounded claims when zero live web search occurred
            continue
        t_key = _normalize_title_key(title)
        if t_key and t_key in seen_titles:
            continue
        if t_key:
            seen_titles.add(t_key)
        if u:
            assigned_urls.add(u)
        v_items.append(
            {
                "id": f"V{len(v_items) + 1}",
                "title": title,
                "site": site,
                "domain": domain,
                "date": str(v.get("date") or "").strip(),
                "snippet": str(v.get("key_fact") or v.get("snippet") or "").strip(),
                "url": u,
                "dim_label": "压测核查",
            }
        )

    # Deterministic 1-to-1 fallback when structured verifications and remaining grounding chunks align
    unlinked = [it for it in v_items if not it.get("url")]
    unused_gs = [
        g for g in gs_pool
        if str(g.get("url") or "").strip() and str(g.get("url") or "").strip() not in assigned_urls
    ]
    if unlinked and len(unlinked) == len(unused_gs):
        for it, gs in zip(unlinked, unused_gs):
            u_gs = str(gs.get("url") or "").strip()
            it["url"] = u_gs
            assigned_urls.add(u_gs)

    has_structured = len(v_items) > 0
    seen_bare_domains: set[str] = set()
    for gs in gs_pool:
        u = str(gs.get("url") or "").strip()
        t = str(gs.get("title") or u).strip()
        if not u or u in assigned_urls:
            continue
        is_bare_domain = bool(_BARE_DOMAIN_TITLE_RE.match(t)) or t == u
        if has_structured and is_bare_domain:
            continue
        if is_bare_domain:
            dom_k = t.lower()
            if dom_k in seen_bare_domains:
                continue
            seen_bare_domains.add(dom_k)
        t_key = _normalize_title_key(t)
        if t_key and t_key in seen_titles and not _is_grounding_redirect_url(u):
            continue
        if t_key:
            seen_titles.add(t_key)
        assigned_urls.add(u)
        v_items.append(
            {
                "id": f"V{len(v_items) + 1}",
                "title": t,
                "site": "",
                "domain": "",
                "date": "",
                "snippet": "压测阶段实时联网溯源原文",
                "url": u,
                "dim_label": "压测溯源",
            }
        )
    return v_items


async def run_weekly_debate(
    db: Database,
    symbol: str,
    custom_focus: str = "",
    week_label: str = "",
    on_progress: ProgressCallback | None = None,
    gemini_client: Any | None = None,
    deepseek_client: DeepSeekClient | None = None,
    bocha_client: BochaSearchClient | None = None,
    preloaded_packet: dict[str, Any] | None = None,
    stress_client: Any | None = None,
) -> dict[str, Any]:
    """Execute the 4-step StressTest-Bayesian-V3 reasoning pipeline + decoupled position strategy and persist to SQLite."""
    norm = normalize_a_share_symbol(symbol)
    code = norm.code

    async def emit(step: str, message: str, payload: dict[str, Any] | None = None) -> None:
        if on_progress:
            await on_progress(step, message, payload)

    settings = db.get_all_settings()
    if gemini_client is None or deepseek_client is None or bocha_client is None:
        g_cli, d_cli, b_cli = build_clients_from_settings(settings)
        gemini_client = gemini_client or g_cli
        deepseek_client = deepseek_client or d_cli
        bocha_client = bocha_client or b_cli

    primary_pid = str(getattr(gemini_client, "provider_id", settings.get("reasoning_provider", "gemini")) or "gemini").strip().lower()
    primary_is_tier2 = _is_tier2_provider(primary_pid)

    if stress_client is not None:
        stress_pid = str(getattr(stress_client, "provider_id", primary_pid) or primary_pid).strip().lower()
        is_heterogeneous = stress_client is not gemini_client
    else:
        stress_client, stress_pid, is_heterogeneous = build_stress_tester_client_from_settings(settings, gemini_client)
    stress_is_tier2 = _is_tier2_provider(stress_pid)

    # Ensure stock exists in watchlist and load user's current position (kept strictly isolated until Step 4!)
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

    # Step 0: Deterministic A-share 45-source packet + Round-1 3-channel orthogonal search
    await emit("data_fetch", f"正在并发拉取 {stock_name}({code}) 45 项一手宏观、风格基差、估值分位、调研问答、财报风控与筹码数据...", None)
    if preloaded_packet is not None:
        packet = preloaded_packet
    else:
        packet = await build_stock_evidence_packet(code, stock_name=stock_name, db=db, use_cache=True)

    latest_close_date = (
        str((packet.get("technicals") or {}).get("as_of_date") or "").strip()
        or str((packet.get("quote") or {}).get("quote_time") or "")[:8]
    )
    if len(latest_close_date) == 8 and latest_close_date.isdigit():
        latest_close_date = f"{latest_close_date[:4]}-{latest_close_date[4:6]}-{latest_close_date[6:8]}"
    ref_now = datetime.now()
    if preloaded_packet is not None and packet.get("as_of"):
        try:
            parsed_as_of = datetime.fromisoformat(str(packet["as_of"]).strip().replace("Z", "+00:00"))
            ref_now = parsed_as_of.replace(tzinfo=None) if parsed_as_of.tzinfo else parsed_as_of
        except ValueError:
            pass
    time_ctx = infer_target_week_context(
        now_dt=ref_now,
        latest_close_date=latest_close_date or None,
        explicit_week_label=week_label,
    )
    target_week = time_ctx["week_label"]
    iso_week = time_ctx["iso_week"]

    # Temporal Leakage Guard & Preloaded Packet Empirical Miss Sync:
    # Never inject [H#] falsification cards originating from the target week or future weeks (`origin_week >= iso_week`).
    packet = dict(packet)
    ev_list = list(packet.get("evidence_items") or [])
    mem_list = list(packet.get("review_checklist") or [])
    if not packet.get("empirical_miss_loaded"):
        from src.db import expire_stale_memories_in_conn

        with db.connect() as conn:
            expire_stale_memories_in_conn(conn)
            emp_rows = conn.execute(
                """
                SELECT id, symbol, category, lesson, confidence_tier, memory_kind, regime_tag,
                       origin_week, validated_count, expires_at, created_at
                FROM stock_memories
                WHERE active = 1 AND symbol = ? AND memory_kind = 'EMPIRICAL_MISS'
                ORDER BY origin_week DESC, id DESC LIMIT 3
                """,
                (code,),
            ).fetchall()
            next_eid = len(ev_list)
            for mr in emp_rows:
                md = dict(mr)
                orig_wk = str(md.get("origin_week") or "").strip()
                if iso_week and orig_wk and orig_wk >= iso_week:
                    continue
                lesson_txt = str(md.get("lesson") or "").strip()
                if not lesson_txt:
                    continue
                next_eid += 1
                ev_list.append(
                    {
                        "id": f"H{next_eid}",
                        "category": "历史实盘证伪档案",
                        "source": "empirical_miss_ledger",
                        "date": orig_wk or str(md.get("created_at") or "")[:10],
                        "text": lesson_txt,
                        "origin_week": orig_wk,
                        "memory_id": md.get("id"),
                    }
                )
                mem_list.append(md)
    if iso_week:
        ev_list = [
            ev
            for ev in ev_list
            if not (
                ev.get("source") == "empirical_miss_ledger"
                and str(ev.get("origin_week") or "").strip()
                and str(ev.get("origin_week") or "").strip() >= iso_week
            )
        ]
        mem_list = [
            m
            for m in mem_list
            if not (
                isinstance(m, dict)
                and str(m.get("origin_week") or "").strip()
                and str(m.get("origin_week") or "").strip() >= iso_week
            )
        ]
    packet["evidence_items"] = ev_list
    packet["review_checklist"] = mem_list
    packet["applied_memory_ids"] = [
        int(m["id"]) for m in mem_list if isinstance(m, dict) and m.get("id") is not None
    ]

    # Natural-Week Dossier: automatically chain same-week re-runs as v2, v3... under the same root_id!
    root_id: int | None = None
    next_version = 1
    prior_week_context: dict[str, Any] | None = None
    with db.connect() as conn:
        same_week_rows = conn.execute(
            """
            SELECT id, version, parent_id, week_label, architecture_ver, lights_rating, expected_direction,
                   expected_low_pct, expected_high_pct, support_price, resistance_price,
                   invalidation_triggers_json, judge_r2_json, arbiter_json, stress_test_json, created_at
            FROM predictions
            WHERE symbol = ? AND week_label LIKE ?
            ORDER BY version ASC, id ASC
            """,
            (code, f"{iso_week}%"),
        ).fetchall()
        if same_week_rows:
            first_r = same_week_rows[0]
            latest_r = same_week_rows[-1]
            root_id = int(first_r["parent_id"] or first_r["id"])
            next_version = max(int(r["version"] or 1) for r in same_week_rows) + 1
            same_ids = [int(r["id"]) for r in same_week_rows]
            placeholders = ",".join("?" for _ in same_ids)
            prior_checks_raw = conn.execute(
                f"SELECT check_time, current_price, severity, trigger_hit, active_regime, pillar_health_json, summary, raw_news_json "
                f"FROM midweek_checks WHERE prediction_id IN ({placeholders}) ORDER BY id DESC LIMIT 5",
                same_ids,
            ).fetchall()
            prior_checks = []
            for pc in prior_checks_raw:
                pcd = dict(pc)
                raw_meta = {}
                try:
                    raw_meta = json.loads(pcd.pop("raw_news_json", "") or "{}")
                except Exception:
                    raw_meta = {}
                try:
                    pcd["pillar_health"] = json.loads(pcd.pop("pillar_health_json", "") or "[]")
                except Exception:
                    pcd["pillar_health"] = []
                pcd["recommend_revision"] = bool(raw_meta.get("recommend_revision"))
                prior_checks.append(pcd)

            def _compact_ver(row_obj: Any) -> dict[str, Any]:
                try:
                    j2_old = json.loads(row_obj["arbiter_json"] or row_obj["judge_r2_json"] or "{}")
                except Exception:
                    j2_old = {}
                try:
                    st_old = json.loads(row_obj["stress_test_json"] or "{}")
                except Exception:
                    st_old = {}
                try:
                    trigs = json.loads(row_obj["invalidation_triggers_json"] or "[]")
                except Exception:
                    trigs = []
                comp: dict[str, Any] = {
                    "version": row_obj["version"],
                    "architecture_ver": row_obj["architecture_ver"] or "mad_v2",
                    "created_at": str(row_obj["created_at"] or "")[:16],
                    "lights_rating": row_obj["lights_rating"],
                    "expected_direction": row_obj["expected_direction"],
                    "expected_range_pct": [row_obj["expected_low_pct"], row_obj["expected_high_pct"]],
                    "support_price": row_obj["support_price"],
                    "resistance_price": row_obj["resistance_price"],
                    "invalidation_triggers": trigs[:3],
                    "verdict_summary": str(j2_old.get("verdict_summary") or j2_old.get("revision_reason") or "")[:160],
                }
                if isinstance(j2_old.get("scenarios"), list) and j2_old["scenarios"]:
                    comp["scenarios"] = [
                        {
                            "regime": s.get("regime"),
                            "probability_pct": s.get("probability_pct"),
                            "range_pct": [s.get("low_pct"), s.get("high_pct")],
                            "trigger_condition": str(s.get("trigger_condition") or "")[:60],
                        }
                        for s in j2_old["scenarios"][:3]
                        if isinstance(s, dict)
                    ]
                surv_pct = ((st_old.get("survival") or {}).get("weighted_survival_pct"))
                if surv_pct is not None:
                    comp["pillar_survival_pct"] = surv_pct
                return comp

            prior_week_context = {
                "iso_week": iso_week,
                "previous_version_count": len(same_week_rows),
                "v1_anchor": _compact_ver(first_r),
                "latest_prior": _compact_ver(latest_r) if latest_r["id"] != first_r["id"] else None,
                "midweek_checks": prior_checks,
            }

    bocha_shared: list[dict[str, str]] = []
    bocha_bull: list[dict[str, str]] = []
    bocha_bear: list[dict[str, str]] = []
    search_provider_name = (
        getattr(bocha_client, "search_provider_id", "")
        or (settings.get("search_provider") or "gemini_search")
    ).strip().lower()
    stock_industry = (
        (str(stock_row["industry"] or "").strip() if "industry" in stock_row.keys() else "")
        or str((packet.get("profile") or {}).get("industry") or "").strip()
        or str((packet.get("consensus") or {}).get("industry_board") or "").strip()
    )

    if bocha_client.enabled:
        if isinstance(bocha_client, GeminiSearchClient):
            s_lbl = getattr(bocha_client, "search_label", "Gemini Search")
            await emit(
                "bocha_search",
                f"正在通过 {s_lbl} ({bocha_client.model} · 3 路并行降噪探索) 分别深挖个股催化/互动、反共识暗雷与行业海外链...",
                None,
            )
        else:
            await emit("bocha_search", "正在并行开展 4 维度增量补盲检索（突发订单/反共识负面/互动易回复/行业政策）...", None)
        existing_ann_titles = [
            str(it.get("text") or "")
            for it in (packet.get("evidence_items") or [])
            if it.get("source") == "em_announcements"
        ]
        known_search_ctx = _build_packet_search_context(packet)
        bocha_shared, bocha_bull, bocha_bear, _, _, r1_calls, r1_qlogs = await _run_round1_web_research(
            bocha_client,
            packet["name"],
            code,
            stock_industry,
            custom_focus,
            existing_ann_titles=existing_ann_titles,
            tracker=tracker,
            known_context=known_search_ctx,
        )
        tracker.add_search(calls=r1_calls, provider=search_provider_name)
        total_r1_web = len(bocha_shared) + len(bocha_bull) + len(bocha_bear)
        qlog_tail = f" | 明细：{'；'.join(r1_qlogs)}" if r1_qlogs else ""
        await emit(
            "bocha_r1_done",
            f"首轮增量检索完成（{r1_calls} 次）：收录 {total_r1_web} 篇（中性 {len(bocha_shared)} / 催化 {len(bocha_bull)} / 风控 {len(bocha_bear)}）{qlog_tail}",
            None,
        )

    from src.prompts_registry import parse_prompt_overrides

    prompt_overrides = parse_prompt_overrides(settings)

    # Unify ALL verified Round-1 web evidence into one lossless shared pool [G1..Gn] and curate by index
    all_r1_web = _merge_r1_web_for_shared_dossier(bocha_shared, bocha_bull, bocha_bear)
    r1_grounding = list(getattr(bocha_client, "last_r1_grounding_sources", []) or [])
    if all_r1_web and r1_grounding:
        _collect_provenance_sources(all_r1_web, extra_grounding_sources=r1_grounding)
    if (packet.get("raw_stock_news") or packet.get("raw_telegraph") or all_r1_web) and getattr(deepseek_client, "api_key", ""):
        await emit("bocha_r1_done", f"正在通过轻量模型 ({deepseek_client.model}) 对资讯/电报/检索做无损下标去重策展...", None)
    all_r1_web = await curate_unstructured_dossier(
        deepseek_client, packet, all_r1_web, tracker=tracker, custom_focus=custom_focus, prompt_overrides=prompt_overrides
    )
    shared_r1_provenance = _collect_provenance_sources(all_r1_web, extra_grounding_sources=r1_grounding)

    failed_sources = [k for k, v in (packet.get("sources_status") or {}).items() if v == "failed"]
    degraded_note = (
        f" ⚠️ 注意：{len(failed_sources)} 项基础数据接口暂不可用（{', '.join(failed_sources[:5])}{' 等' if len(failed_sources) > 5 else ''}），可能正值上游维护"
        if failed_sources
        else ""
    )
    close_anchor_lbl = (
        f"盘中实时截面 {time_ctx['latest_close_date']}"
        if time_ctx.get("is_intraday")
        else f"最新收盘日 {time_ctx['latest_close_date'] or '--'}"
    )
    await emit(
        "data_ready",
        f"数据采集完成（{packet['ok_source_count']}/{packet['total_source_count']} 源可用，共 {len(packet['evidence_items'])} 条编号证据；目标周期 {target_week}，{close_anchor_lbl}）{degraded_note}",
        {
            "ok_source_count": packet["ok_source_count"],
            "total_source_count": packet["total_source_count"],
            "failed_sources": failed_sources,
        },
    )

    # Deterministic Environmental Audit + 0-Token Python Bayesian Base-Rate Anchor
    fact_sheet = build_deterministic_dossier_audit(packet, time_ctx=time_ctx, r1_web_items=all_r1_web)
    vol_summary = ((fact_sheet.get("volatility_anchor") or {}).get("summary_line") or "").strip()
    await emit(
        "fact_sheet",
        f"Python 环境层已完成无损卷宗拼装、√(t/5) 波幅校准与异常扫描（0 Token 损耗 | {vol_summary}）",
        None,
    )

    from src.tracking.review import build_stock_calibration_telemetry

    bayesian_prior = compute_bayesian_base_rate(packet, time_ctx=time_ctx)
    calibration_telemetry = build_stock_calibration_telemetry(db, code, target_iso_week=iso_week)
    if calibration_telemetry.get("prompt_block"):
        bayesian_prior["prompt_block"] = (
            f"{bayesian_prior.get('prompt_block', '').rstrip()}\n\n{calibration_telemetry['prompt_block']}"
        ).strip()
    bayesian_prior["calibration_telemetry"] = {
        k: v for k, v in calibration_telemetry.items() if k != "prompt_block"
    }
    bayesian_prior_meta = {k: v for k, v in bayesian_prior.items() if k != "prompt_block"}
    await emit(
        "bayesian_prior",
        f"零Token贝叶斯统计基准率已锚定（{bayesian_prior['source_mode']} · 阈值 ±{bayesian_prior['threshold_pct']:.2f}%）："
        f"上行 {bayesian_prior['prior_bull_pct']:.1f}% / 基准 {bayesian_prior['prior_base_pct']:.1f}% / 下行 {bayesian_prior['prior_bear_pct']:.1f}%",
        {"bayesian_prior": bayesian_prior_meta},
    )

    # Byte-identical lossless dossier prefix shared across Steps 1-3 (zero asymmetry + implicit prefix caching!)
    shared_prefix = build_shared_dossier_prefix(
        packet,
        fact_sheet,
        time_ctx=time_ctx,
        week_label=target_week,
        prior_week_context=prior_week_context,
        r1_web_items=all_r1_web,
    )

    # -------------------------------------------------------------------------
    # STEP 1: 全景因果立论架构师 (thesis_architect, thinking_budget=8192, blind)
    # -------------------------------------------------------------------------
    use_fallback_r1_search = not bocha_client.enabled and bool(getattr(gemini_client, "enable_search", False))
    await emit(
        "thesis_start",
        f"节点 2 [全景立论]：主推理模型 ({gemini_client.model}) 正在综合 45 源卷宗与 {len(all_r1_web)} 篇增量情报构建 4 根可证伪承重支柱...",
        None,
    )
    s1_sys, s1_usr = build_thesis_architect_prompts(
        packet,
        fact_sheet,
        target_week,
        custom_focus=custom_focus,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        r1_web_count=len(all_r1_web),
        prompt_overrides=prompt_overrides,
    )
    thesis_data, s1_extra_sources = await _call_json_gemini(
        gemini_client,
        "thesis_architect",
        s1_sys,
        s1_usr,
        tracker,
        use_google_search=use_fallback_r1_search,
        temperature=0.25,
        thinking_budget=8192,
        json_mode=False,
        allow_search_degrade=primary_is_tier2,
    )
    if isinstance(thesis_data.get("pillars"), list):
        normalize_pillar_weights(thesis_data["pillars"])
    s1_cit = audit_stage_citations(
        [p.get("evidence_refs") or [] for p in (thesis_data.get("pillars") or []) if isinstance(p, dict)],
        packet,
        r1_web_items=all_r1_web,
    )
    thesis_data["citation_audit"] = s1_cit
    thesis_data["web_sources"] = list(s1_extra_sources or []) + shared_r1_provenance
    await emit(
        "thesis_done",
        f"全景立论锁定：初判方向 {thesis_data.get('primary_direction', 'SIDEWAYS')}（先验把握度 {thesis_data.get('prior_confidence', '--')}%），"
        f"已移交极限压力测试官逐项核验...",
        {"thesis": thesis_data},
    )

    # -------------------------------------------------------------------------
    # STEP 2: 满血极限压力测试官 (stress_tester, thinking_budget=-1 uncapped + live search)
    # -------------------------------------------------------------------------
    active_stress_cli = stress_client
    active_stress_pid = stress_pid
    active_stress_tier2 = stress_is_tier2
    hetero_fallback_note = ""

    stress_allow_search = bool(getattr(active_stress_cli, "enable_search", True))
    collab_badge = (
        f"异构双模交叉压测：{active_stress_cli.model} 审计 {gemini_client.model}"
        if is_heterogeneous
        else f"无上限满血深度压测：{active_stress_cli.model}"
    )
    await emit(
        "stress_start",
        f"节点 3 [极限压测]：启动压力测试官（{collab_badge} · SSE 流式保活 + 按需联网反证）...",
        None,
    )
    s2_sys, s2_usr = build_stress_tester_prompts(
        packet,
        fact_sheet,
        thesis_data,
        target_week,
        thesis_cit_audit=s1_cit,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        allow_live_search=stress_allow_search,
        is_tier2_model=active_stress_tier2,
        prompt_overrides=prompt_overrides,
    )
    try:
        stress_data, s2_extra_gs = await _call_json_gemini(
            active_stress_cli,
            "stress_tester",
            s2_sys,
            s2_usr,
            tracker,
            use_google_search=stress_allow_search,
            temperature=0.2,
            thinking_budget=-1,
            json_mode=False,
            timeout=360.0,
            allow_search_degrade=active_stress_tier2,
        )
    except Exception as exc:
        if not is_heterogeneous:
            raise
        hetero_fallback_note = f"异构压测通道 ({active_stress_cli.model}) 暂不可用，已自动无缝回退至主模型 ({gemini_client.model}) 完成满血压测"
        logger.warning("%s: %s", hetero_fallback_note, exc)
        await emit("stress_start", f"⚠️ {hetero_fallback_note}...", None)
        active_stress_cli = gemini_client
        active_stress_pid = primary_pid
        active_stress_tier2 = primary_is_tier2
        is_heterogeneous = False
        fb_allow_search = bool(getattr(gemini_client, "enable_search", True))
        s2_sys, s2_usr = build_stress_tester_prompts(
            packet,
            fact_sheet,
            thesis_data,
            target_week,
            thesis_cit_audit=s1_cit,
            time_ctx=time_ctx,
            shared_prefix=shared_prefix,
            allow_live_search=fb_allow_search,
            is_tier2_model=active_stress_tier2,
            prompt_overrides=prompt_overrides,
        )
        stress_data, s2_extra_gs = await _call_json_gemini(
            gemini_client,
            "stress_tester",
            s2_sys,
            s2_usr,
            tracker,
            use_google_search=fb_allow_search,
            temperature=0.2,
            thinking_budget=-1,
            json_mode=False,
            timeout=360.0,
            allow_search_degrade=active_stress_tier2,
        )

    v_web_items = _build_stress_v_web_items(stress_data, s2_extra_gs)
    s2_refs = [
        a.get("counter_evidence_refs") or []
        for a in (stress_data.get("pillar_audits") or [])
        if isinstance(a, dict)
    ] + [
        tr.get("evidence_refs") or []
        for tr in (stress_data.get("unpriced_tail_risks") or [])
        if isinstance(tr, dict)
    ]
    s2_cit = audit_stage_citations(s2_refs, packet, r1_web_items=all_r1_web, v_web_items=v_web_items)

    # TIER-02 Guardrail #3: Evidence-Required Falsification Gate (prevents ungrounded kills by second-tier models)
    if active_stress_tier2:
        verified_set = set(s2_cit.get("verified_ids") or [])
        for a in stress_data.get("pillar_audits") or []:
            if not isinstance(a, dict):
                continue
            if str(a.get("verdict") or "").strip().upper() == "FALSIFIED":
                one_audit = audit_stage_citations([a.get("counter_evidence_refs") or []], packet, r1_web_items=all_r1_web, v_web_items=v_web_items)
                if not (set(one_audit.get("verified_ids") or []) & verified_set):
                    a["verdict"] = "WEAKENED"
                    a["stress_finding"] = (
                        str(a.get("stress_finding") or "").rstrip()
                        + "（环境层保护：未检出有效卷宗/检索引用编号，已由压测未过校准为承压预警）"
                    )

    survival = compute_pillar_stress_survival(
        thesis_data.get("pillars") or [],
        stress_data.get("pillar_audits") or [],
        primary_direction=str(thesis_data.get("primary_direction") or "SIDEWAYS"),
    )
    stress_data["v_web_items"] = v_web_items
    stress_data["web_sources"] = _collect_provenance_sources(v_web_items, extra_grounding_sources=s2_extra_gs, include_dim_label=True)
    stress_data["citation_audit"] = s2_cit
    stress_data["survival"] = survival
    stress_data["stress_provider"] = active_stress_pid
    stress_data["stress_model"] = getattr(active_stress_cli, "model", "")
    stress_data["is_heterogeneous"] = is_heterogeneous
    if hetero_fallback_note:
        stress_data["fallback_note"] = hetero_fallback_note

    cnt = survival["counts"]
    await emit(
        "stress_done",
        f"极限压测完成：加权存活率 {survival['weighted_survival_pct']}% "
        f"（✓通过 {cnt['SURVIVED']} / ⚠承压 {cnt['WEAKENED']} / ✗未过 {cnt['FALSIFIED']}，新增核验 {len(v_web_items)} 条），提交贝叶斯终裁...",
        {"stress_test": stress_data},
    )

    # -------------------------------------------------------------------------
    # STEP 3: 贝叶斯三态情景与赔率终裁官 (regime_arbiter, thinking_budget=8192, blind)
    # -------------------------------------------------------------------------
    await emit(
        "arbiter_start",
        f"节点 4 [贝叶斯终裁]：正在结合压测存活率与历史统计基准率裁定三态概率剧本、期望收益 E[R] 与赔率比...",
        None,
    )
    s3_sys, s3_usr = build_regime_arbiter_prompts(
        packet,
        fact_sheet,
        thesis_data,
        stress_data,
        survival,
        bayesian_prior,
        target_week,
        v_web_items=v_web_items,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        has_prior_version=prior_week_context is not None,
        prompt_overrides=prompt_overrides,
    )
    arbiter_raw, _ = await _call_json_gemini(
        gemini_client,
        "regime_arbiter",
        s3_sys,
        s3_usr,
        tracker,
        use_google_search=False,
        temperature=0.15,
        thinking_budget=8192,
        json_mode=False,
    )

    # Deterministic price/range/enum hard guardrails + MECE 3-Regime Bayesian Payoff Ledger
    last_price = _safe_float((packet.get("quote") or {}).get("price") or (packet.get("technicals") or {}).get("last_close"))
    price_limits = compute_ashare_price_limits(packet, time_ctx=time_ctx)
    arbiter_checked = enforce_verdict_guardrails(arbiter_raw, packet, time_ctx=time_ctx)
    payoff_ledger = compute_bayesian_payoff_ledger(
        arbiter_checked.get("scenarios") or [],
        bayesian_prior,
        last_price,
        support_price=_safe_float(arbiter_checked.get("support_price")),
        resistance_price=_safe_float(arbiter_checked.get("resistance_price")),
        is_tier2_model=primary_is_tier2,
        price_limits=price_limits,
    )
    arbiter_checked["scenarios"] = payoff_ledger["scenarios"]
    arbiter_data = reconcile_verdict_with_payoff(
        arbiter_checked,
        payoff_ledger,
        last_price,
        scaled_atr_pct=float(bayesian_prior.get("scaled_atr_pct") or 3.5),
    )
    arbiter_data["payoff_ledger"] = {k: v for k, v in payoff_ledger.items() if k != "scenarios"}
    arbiter_data["bayesian_prior"] = bayesian_prior_meta
    arbiter_data["pillar_survival_pct"] = survival["weighted_survival_pct"]
    arbiter_data["citation_audit"] = audit_stage_citations(
        [pt.get("evidence_refs") or [] for pt in (arbiter_data.get("verdict_points") or []) if isinstance(pt, dict)],
        packet,
        r1_web_items=all_r1_web,
        v_web_items=v_web_items,
    )

    await emit(
        "arbiter_done",
        f"终裁落槌：{arbiter_data['lights_rating']}（期望收益 E[R] {payoff_ledger['expected_return_pct']:+.2f}% · 赔率比 {payoff_ledger['payoff_asymmetry_ratio']:.2f}x），进入持仓预案映射...",
        {"arbiter": arbiter_data},
    )

    # -------------------------------------------------------------------------
    # STEP 4: 隔离仓位与 T+1 行动预案 (position_advice, thinking_budget=1024)
    # -------------------------------------------------------------------------
    await emit("position_advice", "客观裁决已锁定！正在结合您的实际持仓与成本生成个性化 T+1 应对预案...", None)
    pos_snapshot = compute_position(code, [dict(r) for r in trade_rows]).with_market_price(last_price)
    pos_snapshot["market_price"] = last_price
    pa_sys, pa_usr = build_position_advice_prompts(
        packet, arbiter_data, pos_snapshot, time_ctx=time_ctx, prompt_overrides=prompt_overrides
    )
    position_advice, _ = await _call_json_gemini(
        gemini_client,
        "position_advice",
        pa_sys,
        pa_usr,
        tracker,
        use_google_search=False,
        temperature=0.2,
        thinking_budget=1024,
    )
    position_advice["position_snapshot"] = pos_snapshot

    # Dual-track compatibility mirrors for legacy consumers & PICO XR bridge
    compat_bull_r1 = {
        "architecture_ver": "stresstest_v3",
        "stance_strength": max(1, min(10, int(round(float(thesis_data.get("prior_confidence") or 60) / 10.0)))),
        "core_thesis": str(thesis_data.get("core_hypothesis") or ""),
        "thesis_narrative": str(thesis_data.get("thesis_narrative") or ""),
        "primary_direction": str(thesis_data.get("primary_direction") or "SIDEWAYS"),
        "points": [
            {
                "id": str(p.get("id") or f"P{idx}"),
                "title": str(p.get("title") or ""),
                "weight": p.get("weight", 25),
                "reasoning": str(p.get("causal_chain") or ""),
                "falsifiable_premise": str(p.get("falsifiable_premise") or ""),
                "evidence_refs": list(p.get("evidence_refs") or []),
                "confidence": _safe_int(thesis_data.get("prior_confidence")) or 65,
            }
            for idx, p in enumerate(thesis_data.get("pillars") or [], start=1)
            if isinstance(p, dict)
        ],
        "weak_link": "；".join(
            str(p.get("falsifiable_premise") or "")
            for p in (thesis_data.get("pillars") or [])[:2]
            if isinstance(p, dict) and p.get("falsifiable_premise")
        )[:180],
        "web_sources": shared_r1_provenance,
    }
    compat_bear_r1 = {
        "architecture_ver": "stresstest_v3",
        "stance_strength": max(1, min(10, int(round((100.0 - float(survival.get("weighted_survival_pct") or 50.0)) / 10.0)))),
        "core_thesis": str(stress_data.get("stress_headline") or ""),
        "stress_narrative": str(stress_data.get("stress_narrative") or ""),
        "points": [
            {
                "pillar_id": str(a.get("pillar_id") or ""),
                "title": f"[{a.get('verdict', 'WEAKENED')}] {a.get('target_claim') or a.get('pillar_id') or ''}".strip(),
                "verdict": str(a.get("verdict") or "WEAKENED"),
                "audit_dimension": str(a.get("audit_dimension") or ""),
                "reasoning": str(a.get("stress_finding") or ""),
                "evidence_refs": list(a.get("counter_evidence_refs") or []),
            }
            for a in (stress_data.get("pillar_audits") or [])
            if isinstance(a, dict)
        ],
        "unpriced_tail_risks": list(stress_data.get("unpriced_tail_risks") or []),
        "weak_link": str(survival.get("human_interpretation") or ""),
        "web_sources": list(stress_data.get("web_sources") or []),
    }
    compat_judge_r1 = {
        "architecture_ver": "stresstest_v3",
        "preliminary_observation": str(survival.get("human_interpretation") or ""),
        "pillar_survival": survival,
        "bayesian_prior": bayesian_prior_meta,
        "env_citation_audit": s1_cit,
        "env_citation_audit_stress": s2_cit,
        "followup_web_sources": list(stress_data.get("web_sources") or []),
    }

    ts = now_iso()
    token_usage = tracker.summary()
    model_cfg = {
        "reasoning_provider": primary_pid,
        "gemini_model": gemini_client.model,
        "stress_tester_provider": active_stress_pid,
        "stress_tester_model": getattr(active_stress_cli, "model", gemini_client.model),
        "is_heterogeneous_stress": is_heterogeneous,
        "deepseek_model": deepseek_client.model,
        "cleaning_provider": getattr(deepseek_client, "provider_id", settings.get("cleaning_provider", "gemini")),
        "cleaning_model": deepseek_client.model,
        "search_provider": search_provider_name,
        "search_model": getattr(bocha_client, "model", ""),
        "google_search": bool(getattr(gemini_client, "enable_search", False)),
        "bocha_enabled": bocha_client.enabled,
        "custom_focus": custom_focus,
        "debate_rounds": 1,
        "architecture": "stresstest_bayesian_v3",
        "architecture_ver": "stresstest_v3",
    }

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
        "r1_web_items": all_r1_web,
        "v_web_items": v_web_items,
        "fact_sheet": fact_sheet,
        "bayesian_prior": bayesian_prior_meta,
    }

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
            ) VALUES (?, ?, ?, ?, 'COMPLETED', 'stresstest_v3', ?, ?, ?, ?, ?, ?, ?, ?, '{}', '{}', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                code,
                target_week,
                next_version,
                root_id,
                json.dumps(thesis_data, ensure_ascii=False),
                json.dumps(stress_data, ensure_ascii=False),
                json.dumps(arbiter_data, ensure_ascii=False),
                json.dumps(model_cfg, ensure_ascii=False),
                json.dumps(stored_packet, ensure_ascii=False),
                json.dumps(compat_bull_r1, ensure_ascii=False),
                json.dumps(compat_bear_r1, ensure_ascii=False),
                json.dumps(compat_judge_r1, ensure_ascii=False),
                json.dumps(arbiter_data, ensure_ascii=False),
                json.dumps(position_advice, ensure_ascii=False),
                str(arbiter_data.get("lights_rating") or "震荡磨人"),
                str(arbiter_data.get("expected_direction") or "SIDEWAYS"),
                _safe_float(arbiter_data.get("expected_low_pct")),
                _safe_float(arbiter_data.get("expected_high_pct")),
                _safe_int(arbiter_data.get("confidence")),
                _safe_float(arbiter_data.get("support_price")),
                _safe_float(arbiter_data.get("resistance_price")),
                json.dumps(arbiter_data.get("invalidation_triggers") or [], ensure_ascii=False),
                json.dumps(token_usage, ensure_ascii=False),
                ts,
            ),
        )
        prediction_id = int(cur.lastrowid)

    db.record_usage_event(
        op_type="DEBATE",
        op_label="推演",
        symbol=code,
        stock_name=packet["name"],
        ref_id=prediction_id,
        token_usage=token_usage,
        created_at=ts,
    )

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
        ("thesis_json", "thesis"),
        ("stress_test_json", "stress_test"),
        ("arbiter_json", "arbiter"),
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
        "architecture_ver": str(d.get("architecture_ver") or "mad_v2"),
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

        root_id = int(row["parent_id"] or row["id"])
        iso_wk = extract_iso_week_key(row["week_label"])
        sibling_rows = conn.execute(
            """
            SELECT id, version, parent_id, week_label, status, architecture_ver, lights_rating, expected_direction,
                   expected_low_pct, expected_high_pct, confidence, support_price, resistance_price, created_at
            FROM predictions
            WHERE symbol = ? AND (id = ? OR parent_id = ? OR week_label LIKE ?)
            ORDER BY version ASC, id ASC
            """,
            (row["symbol"], root_id, root_id, f"{iso_wk}%"),
        ).fetchall()
        dossier_ids = [int(r["id"]) for r in sibling_rows] or [prediction_id]
        ph = ",".join("?" for _ in dossier_ids)

        checks = conn.execute(
            f"SELECT * FROM midweek_checks WHERE prediction_id IN ({ph}) ORDER BY id DESC",
            dossier_ids,
        ).fetchall()
        review = conn.execute(
            f"SELECT * FROM weekly_reviews WHERE prediction_id IN ({ph}) ORDER BY id DESC LIMIT 1",
            dossier_ids,
        ).fetchone()
        run_row = conn.execute(
            "SELECT * FROM debate_runs WHERE prediction_id = ? ORDER BY id DESC LIMIT 1",
            (prediction_id,),
        ).fetchone()

    item = _deserialize_prediction_row(row)
    item["stock_name"] = row["stock_name"] or item["symbol"]
    item["iso_week"] = iso_wk
    item["root_id"] = root_id
    item["versions"] = [dict(r) for r in sibling_rows]
    hydrated_checks: list[dict[str, Any]] = []
    for c in checks:
        cd = dict(c)
        try:
            meta = json.loads(cd.get("raw_news_json") or "{}")
        except Exception:
            meta = {}
        try:
            ph_list = json.loads(cd.get("pillar_health_json") or "[]")
            if not isinstance(ph_list, list):
                ph_list = []
        except Exception:
            ph_list = []
        if not ph_list and isinstance(meta.get("pillar_health"), list):
            ph_list = meta["pillar_health"]
        cd["active_regime"] = str(cd.get("active_regime") or meta.get("active_regime") or "").strip()
        cd["pillar_health"] = ph_list
        cd["recommend_revision"] = bool(meta.get("recommend_revision"))
        cd["matched_events"] = meta.get("matched_events") or []
        cd["price_alerts"] = meta.get("price_alerts") or []
        cd["action_guide"] = meta.get("action_guide") if isinstance(meta.get("action_guide"), dict) else None
        cd["materials"] = meta.get("materials") if isinstance(meta.get("materials"), list) else []
        cd["user_note"] = str(meta.get("user_note") or "")
        hydrated_checks.append(cd)
    item["midweek_checks"] = hydrated_checks
    item["run_logs"] = _deserialize_debate_run(run_row)["logs"] if run_row else []
    if review:
        rv = dict(review)
        try:
            rv["lessons"] = json.loads(rv.get("lessons_json") or "[]")
        except Exception:
            rv["lessons"] = []
        try:
            rv["analytics"] = json.loads(rv.get("analytics_json") or "{}")
        except Exception:
            rv["analytics"] = {}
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
                       p.status, p.architecture_ver, p.lights_rating, p.expected_direction, p.expected_low_pct,
                       p.expected_high_pct, p.confidence, p.support_price, p.resistance_price,
                       p.arbiter_json, p.judge_r2_json, p.invalidation_triggers_json, p.created_at,
                       (SELECT COUNT(*) FROM midweek_checks mc WHERE mc.prediction_id = p.id) AS check_count,
                       (
                         SELECT COUNT(*)
                         FROM weekly_reviews wr
                         JOIN predictions p2 ON p2.id = wr.prediction_id
                         WHERE p2.symbol = p.symbol
                           AND (
                             p2.id = COALESCE(p.parent_id, p.id)
                             OR p2.parent_id = COALESCE(p.parent_id, p.id)
                             OR SUBSTR(p2.week_label, 1, 8) = SUBSTR(p.week_label, 1, 8)
                           )
                       ) AS review_count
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
                       p.status, p.architecture_ver, p.lights_rating, p.expected_direction, p.expected_low_pct,
                       p.expected_high_pct, p.confidence, p.support_price, p.resistance_price,
                       p.arbiter_json, p.judge_r2_json, p.invalidation_triggers_json, p.created_at,
                       (SELECT COUNT(*) FROM midweek_checks mc WHERE mc.prediction_id = p.id) AS check_count,
                       (
                         SELECT COUNT(*)
                         FROM weekly_reviews wr
                         JOIN predictions p2 ON p2.id = wr.prediction_id
                         WHERE p2.symbol = p.symbol
                           AND (
                             p2.id = COALESCE(p.parent_id, p.id)
                             OR p2.parent_id = COALESCE(p.parent_id, p.id)
                             OR SUBSTR(p2.week_label, 1, 8) = SUBSTR(p.week_label, 1, 8)
                           )
                       ) AS review_count
                FROM predictions p
                LEFT JOIN watchlist w ON w.symbol = p.symbol
                ORDER BY p.id DESC LIMIT ?
                """,
                (limit,),
            ).fetchall()

    items: list[dict[str, Any]] = []
    for r in rows:
        d = dict(r)
        raw_arb = d.pop("arbiter_json", "") or ""
        raw_j2 = d.pop("judge_r2_json", "") or "{}"
        raw_trig = d.pop("invalidation_triggers_json", "") or "[]"
        try:
            j2 = json.loads(raw_arb) if (raw_arb and raw_arb != "{}") else json.loads(raw_j2)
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
        payoff = j2.get("payoff_ledger") if isinstance(j2.get("payoff_ledger"), dict) else {}

        d["architecture_ver"] = str(d.get("architecture_ver") or "mad_v2")
        d["iso_week"] = extract_iso_week_key(d.get("week_label") or "")
        d["root_id"] = int(d.get("parent_id") or d["id"])
        d["verdict_summary"] = str(j2.get("verdict_summary") or j2.get("revision_reason") or "").strip()
        d["expected_return_pct"] = _safe_float(payoff.get("expected_return_pct"))
        d["payoff_asymmetry_ratio"] = _safe_float(payoff.get("payoff_asymmetry_ratio"))
        d["invalidation_triggers"] = [str(x).strip() for x in triggers if str(x).strip()]
        d["key_watch_dates"] = [str(x).strip() for x in watch_dates if str(x).strip()]
        items.append(d)
    return items
