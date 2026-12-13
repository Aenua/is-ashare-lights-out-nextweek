"""Orchestrator for the full-power 2-round 3-agent A-share weekly debate."""

from __future__ import annotations

import asyncio
import json
import logging
import re
from datetime import date, datetime, timedelta
from typing import Any, Awaitable, Callable

from urllib.parse import urlparse

from src.data.market_intel import (
    _is_etf_robo_news,
    _is_tape_recap_robo_news,
    build_stock_evidence_packet,
)
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.debate.prompts import (
    build_bear_r1_prompts,
    build_bull_r1_prompts,
    build_dispute_fact_check_prompts,
    build_judge_r1_prompts,
    build_judge_r2_verdict_prompts,
    build_position_advice_prompts,
    build_round2_rebuttal_prompts,
    build_shared_dossier_prefix,
)
from src.debate.verifiers import (
    build_deterministic_dossier_audit,
    enforce_verdict_guardrails,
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
    extract_json_object,
)
from src.portfolio import compute_position

logger = logging.getLogger(__name__)

ProgressCallback = Callable[[str, str, dict[str, Any] | None], Awaitable[None]]

DEBATE_STEP_META: dict[str, tuple[int, str]] = {
    "run_started": (4, "启动推演"),
    "data_fetch": (12, "采集45源数据"),
    "bocha_search": (20, "4维增量补盲"),
    "bocha_r1_done": (28, "首轮检索完成"),
    "data_ready": (33, "原始数据就绪"),
    "fact_sheet": (42, "环境确定性校验"),
    "round1_research": (54, "首轮多空调研"),
    "round1_done": (64, "首轮举证完成"),
    "judge_r1": (70, "裁判一审质证"),
    "bocha_followup": (76, "争议焦点追证"),
    "fact_check": (80, "争议事实核查"),
    "judge_r1_done": (84, "进入二轮交锋"),
    "round2_debate": (89, "二轮交叉反击"),
    "round2_done": (93, "交锋结束"),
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
    return {
        "iso_week": extract_iso_week_key(final_label) or iso_week,
        "week_label": final_label,
        "start_date": start_d.isoformat(),
        "end_date": end_d.isoformat(),
        "remaining_trading_days": remaining_days,
        "latest_close_date": close_d.isoformat() if close_d else "",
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
        # Auto-attribute Google Search Grounding fees on direct Gemini calls (e.g. fallback R1 or midweek_revision)
        if ws_reqs > 0 and stage not in {
            "gemini_search_r1",
            "gemini_search_r2",
            "midweek_web_search",
            "review_web_search",
        }:
            self.add_search(ws_reqs, provider="gemini_search")

    def add_search(self, calls: int = 1, provider: str = "bocha") -> None:
        self.search_calls += max(0, int(calls))
        if provider:
            self.search_provider = provider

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
    thinking_budget: int | None = None,
) -> tuple[dict[str, Any], list[dict[str, str]]]:
    gen_kwargs: dict[str, Any] = {
        "system_prompt": system_prompt,
        "user_prompt": user_prompt,
        "temperature": temperature,
        "use_google_search": use_google_search,
        "json_mode": not use_google_search,
    }
    if thinking_budget is not None and isinstance(client, GeminiClient):
        gen_kwargs["thinking_budget"] = thinking_budget
    resp = await client.generate(**gen_kwargs)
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


def _canonical_event_key(title: str, stock_name: str = "", code: str = "") -> str:
    """Strip media names, bracket tags, stock/company prefixes so cross-site reprints of the same announcement match."""
    t = str(title or "").strip()
    # Drop trailing media suffix like "|上海证券报", "- CFi.CN 中财网", "_股票频道_证券之星"
    t = re.split(r"\s*[\|｜\-—_]\s*(?=.{2,24}$)", t)[0]
    t = re.sub(r"^(\[[^\]]{1,16}\]|【[^】]{1,16}】)\s*", "", t)
    t = re.sub(r"\([^)]*\)|（[^）]*）", "", t)
    # Standard A-share announcement titles ("江苏XX股份有限公司关于...公告") anchor cleanly on "关于"
    gy_idx = t.find("关于")
    if 0 < gy_idx <= 20:
        t = t[gy_idx:]
    if stock_name:
        t = t.replace(stock_name, "")
    if code:
        t = t.replace(code, "")
    t = re.sub(r"(股份有限公司|有限公司|股份|集团|披露|公告称)", "", t)
    cleaned = re.sub(r"[\s\W_]+", "", t.lower())
    return cleaned[:20]


def _snippet_fingerprint(snippet: str) -> str:
    s = re.sub(r"[\d.%+-]+", "", (snippet or "").lower())
    return re.sub(r"[\s\W_]+", "", s)[:26]


def _is_web_item_relevant(
    title: str,
    snippet: str,
    stock_name: str,
    code: str,
    industry: str = "",
    allow_industry: bool = False,
) -> bool:
    """Filter out unrelated-stock noise from web search results."""
    haystack = f"{title} {snippet}".lower()
    clean_name = re.sub(r"^(\*?st|s\*st)", "", (stock_name or "").strip(), flags=re.IGNORECASE).strip().lower()
    code_l = (code or "").strip().lower()

    if clean_name and clean_name in haystack:
        return True
    if code_l and code_l in haystack:
        return True
    if allow_industry and industry:
        ind_clean = industry.strip().lower()
        if ind_clean and len(ind_clean) >= 2 and ind_clean in haystack:
            return True
    return False


_WEB_CLICKBAIT_PR_MARKERS = (
    "加微信",
    "免费领牛股",
    "诊股神器",
    "内参资料",
    "点击领取",
    "主力建仓密码",
    "涨停复制",
    "股吧热帖汇总",
    "风险提示：基金有风险",
    "风险提示:基金有风险",
)

_AUTH_PRIMARY_DOMAINS = (
    "cninfo.com.cn",
    "sseinfo.com",
    "sse.com.cn",
    "szse.cn",
    "bse.cn",
    "csrc.gov.cn",
    "gov.cn",
    "hkexnews.hk",
    "sec.gov",
)

_MAINSTREAM_FIN_DOMAINS = (
    "cls.cn",
    "stcn.com",
    "cs.com.cn",
    "cnstock.com",
    "yicai.com",
    "caixin.com",
    "21jingji.com",
    "jiemian.com",
    "wallstreetcn.com",
    "nbd.com.cn",
    "eeo.com.cn",
    "xinhuanet.com",
    "news.cn",
    "people.com.cn",
    "reuters.com",
    "bloomberg.com",
    "ft.com",
    "wsj.com",
    "eastmoney.com",
)

_UGC_SOFT_SUBDOMAINS = (
    "guba.eastmoney.com",
    "caifuhao.eastmoney.com",
    "wap.eastmoney.com/caifuhao",
)


def _is_web_robo_spam(title: str, snippet: str, stock_name: str = "") -> bool:
    """Filter machine-generated tape/capital-flow recaps, ETF constituent soft-articles, and PR clickbait."""
    t = (title or "").strip()
    s = (snippet or "").strip()
    hay = f"{t} {s}"
    if any(m in hay for m in _WEB_CLICKBAIT_PR_MARKERS):
        return True
    if _is_tape_recap_robo_news(t, s):
        return True
    if _is_etf_robo_news(t, s, stock_name=stock_name):
        return True
    return False


def _classify_web_source_tier(url: str, site: str = "") -> tuple[int, str]:
    """Classify web search URLs into source reliability tiers so LLMs discount soft-articles/PR."""
    u = (url or "").strip().lower()
    host = ""
    try:
        host = (urlparse(u).netloc or "").lower().split(":")[0]
    except Exception:
        host = ""
    if any(sub in u for sub in _UGC_SOFT_SUBDOMAINS):
        return 2, "一般网媒/需甄别软文"
    if host and any(host == d or host.endswith("." + d) for d in _AUTH_PRIMARY_DOMAINS):
        return 0, "权威一手"
    if host and any(host == d or host.endswith("." + d) for d in _MAINSTREAM_FIN_DOMAINS):
        return 1, "主流财经"
    site_l = (site or "").strip().lower()
    is_ugc_portal = any(
        k in site_l
        for k in ("股吧", "财富号", "雪球", "自媒体", "百家号", "网易号", "搜狐号", "知乎", "微博", "抖音")
    )
    if any(
        k in site_l
        for k in (
            "巨潮", "上交所", "上海证券交易所", "深交所", "深圳证券交易所", "北交所", "北京证券交易所",
            "证监会", "互动易", "上证e互动", "e互动",
            "海关总署", "发改委", "工信部", "商务部", "财政部", "统计局", "央行", "中国人民银行", "国资委",
            "水利部", "科技部", "交通运输部", "自然资源部", "生态环境部", "国防部", "住建部", "农业农村部",
            "应急管理部", "国家能源局", "国家医保局", "药监局", "外管局", "金融监管总局",
            "工信局", "工业和信息化", "发改局", "科技创新局", "海事局", "气象局",
            "中国政府采购网", "政府采购", "公共资源交易", "全国公共资源",
            "ustr", "美国贸易代表", "sec", "imo", "国际海事组织", "ukmto", "jmic",
            "baltic exchange", "波罗的海交易所", "opec", "eia", "iea", "imf", "美联储",
        )
    ):
        return 0, "权威一手"
    if not is_ugc_portal and any(
        k in site_l
        for k in ("三季报", "半年报", "中报", "一季报", "年报", "季报", "招股书", "官网")
    ):
        return 0, "权威一手"
    if not is_ugc_portal and "公告" in site_l:
        if any(p in site_l for p in ("新浪", "搜狐", "网易", "腾讯", "东方财富", "signal ocean", "天眼查")):
            return 1, "主流财经"
        return 0, "权威一手"
    if any(
        k in site_l
        for k in (
            "财联社", "证券时报", "中国证券报", "上海证券报", "证券日报", "第一财经", "财新",
            "每日经济新闻", "21世纪经济报道", "21财经", "南方财经", "界面新闻", "澎湃",
            "人民日报", "新华社", "新华网", "央视", "经济日报", "经济参考报", "联合早报", "南华早报",
            "路透", "reuters", "彭博", "bloomberg", "wsj", "financial times", "gibson", "clarksons", "克拉克森",
            "signal ocean", "s&p global", "bimco", "百川盈孚", "上海有色", "smm", "我的钢铁", "mysteel",
        )
    ):
        return 1, "主流财经"
    return 2, "一般网媒/需甄别软文"


_BARE_DOMAIN_TITLE_RE = re.compile(r"^[a-z0-9-]+(?:\.[a-z0-9-]+)+$", re.IGNORECASE)


def _web_fact_ngrams(text: str, stock_name: str = "", code: str = "", n: int = 3) -> set[str]:
    s = str(text or "").strip()
    for tok in filter(None, [(stock_name or "").strip(), (code or "").strip()]):
        s = s.replace(tok, "")
    s = re.sub(r"(?:上证e互动|深交所互动易|互动易|在互动平台表示|发布公告称|公告称|明确回应称|回复投资者称|集中澄清)", "", s)
    norm = re.sub(r"[\s\W_]+", "", s.lower())[:140]
    if len(norm) < n:
        return {norm} if norm else set()
    return {norm[i : i + n] for i in range(len(norm) - n + 1)}


def _dedupe_web_items(
    items: list[dict[str, str]],
    seen_urls: set[str],
    seen_titles: set[str],
    dim_label: str = "",
    stock_name: str = "",
    code: str = "",
    industry: str = "",
    allow_industry: bool = False,
    seen_snippets: set[str] | None = None,
    seen_grams: list[tuple[str, set[str]]] | None = None,
) -> list[dict[str, str]]:
    ranked_out: list[tuple[int, dict[str, str]]] = []
    check_rel = bool(stock_name or code)
    snip_set = seen_snippets if seen_snippets is not None else set()
    gram_list = seen_grams if seen_grams is not None else []
    for raw in items or []:
        if not isinstance(raw, dict):
            continue
        title = str(raw.get("title") or "").strip()
        snippet = str(raw.get("snippet") or "").strip()
        url = str(raw.get("url") or "").strip()
        item_date = str(raw.get("date") or "").strip()[:10]
        if not title and not url:
            continue
        if _is_web_robo_spam(title, snippet, stock_name=stock_name):
            continue
        if check_rel and not _is_web_item_relevant(
            title, snippet, stock_name, code, industry=industry, allow_industry=allow_industry
        ):
            continue
        t_key = _normalize_title_key(title)
        ev_key = _canonical_event_key(title, stock_name=stock_name, code=code)
        s_key = _snippet_fingerprint(snippet)
        if (
            (url and url in seen_urls)
            or (t_key and t_key in seen_titles)
            or (len(ev_key) >= 8 and ev_key in seen_titles)
            or (len(s_key) >= 18 and s_key in snip_set)
        ):
            continue
        combined_grams = _web_fact_ngrams(f"{title} {snippet}", stock_name=stock_name, code=code, n=3)
        is_near_dup = False
        if len(combined_grams) >= 10:
            for prev_date, prev_g in gram_list:
                inter = len(combined_grams & prev_g)
                union = len(combined_grams | prev_g)
                smaller = min(len(combined_grams), len(prev_g))
                same_day = bool(item_date and prev_date and item_date == prev_date)
                jaccard_ok = union > 0 and (inter / union) >= (0.24 if same_day else 0.45)
                subset_ok = same_day and smaller > 0 and (inter / smaller) >= 0.36
                if jaccard_ok or subset_ok:
                    is_near_dup = True
                    break
        if is_near_dup:
            continue
        if url:
            seen_urls.add(url)
        if t_key:
            seen_titles.add(t_key)
        if len(ev_key) >= 8:
            seen_titles.add(ev_key)
        if len(s_key) >= 18:
            snip_set.add(s_key)
        if len(combined_grams) >= 10:
            gram_list.append((item_date, combined_grams))
        tier_rank, tier_label = _classify_web_source_tier(url, site=str(raw.get("site") or ""))
        entry = dict(raw)
        entry["source_tier"] = tier_label
        if dim_label:
            entry["dim_label"] = dim_label
        ranked_out.append((tier_rank, entry))
    ranked_out.sort(key=lambda pair: pair[0])
    return [entry for _, entry in ranked_out]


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
    """Combine all Round-1 verified web items into one lossless, tier-sorted list for the shared dossier."""
    tier_order = {"权威一手": 0, "主流财经": 1, "一般网媒/需甄别软文": 2}
    combined: list[dict[str, str]] = []
    seen_keys: set[str] = set()
    for item in list(shared_web or []) + list(bull_web or []) + list(bear_web or []):
        k = (str(item.get("url") or "").strip() or str(item.get("title") or "").strip()).lower()
        if not k or k in seen_keys:
            continue
        seen_keys.add(k)
        combined.append(item)
    combined.sort(key=lambda x: tier_order.get(str(x.get("source_tier") or ""), 2))
    return combined


def _collect_provenance_sources(
    web_items: list[dict[str, str]],
    extra_grounding_sources: list[dict[str, str]] | None = None,
    include_dim_label: bool = False,
) -> list[dict[str, str]]:
    """Build clean source citations, backfilling missing item URLs from grounding chunks while suppressing bare-domain noise cards."""
    out: list[dict[str, str]] = []
    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    gs_pool = list(extra_grounding_sources or [])
    for x in web_items or []:
        u = str(x.get("url") or "").strip()
        if not u and gs_pool:
            matched_u = _match_grounding_url(str(x.get("site") or ""), gs_pool)
            if matched_u:
                u = matched_u
                x["url"] = matched_u
        raw_t = str(x.get("title") or u).strip()
        if not raw_t:
            continue
        tier = f"[{x['source_tier']}] " if x.get("source_tier") else ""
        site = f"（{x['site']}）" if x.get("site") and x["site"] not in raw_t else ""
        label_t = f"{tier}{raw_t}{site}"
        if (u and u in seen_urls) or (label_t in seen_titles):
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
        # Suppress uninformative bare-domain grounding cards (e.g. youtube.com, sohu.com) when structured items already exist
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
    """Run incremental web research (Gemini native Google Search or 4-dimension external search) with anti-spam filtering."""
    yr = str(datetime.now().year)
    focus_short = f" {custom_focus.strip()[:12]}" if custom_focus and custom_focus.strip() else ""
    ind_str = (industry or "").strip().rstrip("ⅠⅡⅢ123") or "行业"

    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    seen_snippets: set[str] = set()
    seen_grams: list[tuple[str, set[str]]] = []
    for ann_t in existing_ann_titles or []:
        ev_k = _canonical_event_key(ann_t, stock_name=stock_name, code=code)
        if len(ev_k) >= 8:
            seen_titles.add(ev_k)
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
        raw_items = g_res.get("items") or []
        for it in raw_items:
            allow_ind = bool(it.get("allow_industry"))
            cleaned_one = _dedupe_web_items(
                [it],
                seen_urls,
                seen_titles,
                dim_label=str(it.get("dim_label") or ""),
                stock_name=stock_name,
                code=code,
                industry=ind_str,
                allow_industry=allow_ind,
                seen_snippets=seen_snippets,
                seen_grams=seen_grams,
            )
            if not cleaned_one and allow_ind:
                # Industry macro/policy items may discuss the sector chain (e.g., C919/航展) without repeating the exact board label
                cleaned_one = _dedupe_web_items(
                    [it],
                    seen_urls,
                    seen_titles,
                    dim_label=str(it.get("dim_label") or ""),
                    stock_name="",
                    code="",
                    seen_snippets=seen_snippets,
                    seen_grams=seen_grams,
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
        ("突发催化订单", "bull", False, f"{stock_name} {yr} 订单 中标{focus_short}".strip()),
        ("反共识与负面", "bear", False, f"{stock_name} {yr} 风险 质疑"),
        ("互动易回复", "shared", False, f"{stock_name} 互动易 董秘 回复"),
        ("行业政策动态", "shared", True, f"{ind_str} {yr} 行业 政策 景气{focus_short}".strip()),
    ]

    raw_lists = await asyncio.gather(
        *(search_client.search(q, count=5) for _, _, _, q in specs),
        return_exceptions=True,
    )
    total_calls = len(specs)

    for (dim_label, bucket, allow_ind, q_str), res in zip(specs, raw_lists):
        if isinstance(res, Exception) or not isinstance(res, list):
            query_logs.append(f"[{dim_label}] `{q_str}` → 异常/0条")
            continue
        raw_cnt = len(res)
        cleaned = _dedupe_web_items(
            res,
            seen_urls,
            seen_titles,
            dim_label=dim_label,
            stock_name=stock_name,
            code=code,
            industry=ind_str,
            allow_industry=allow_ind,
            seen_snippets=seen_snippets,
        )
        dropped = max(0, raw_cnt - len(cleaned))
        query_logs.append(f"[{dim_label}] `{q_str}` → 原始{raw_cnt}/保留{len(cleaned)}(滤除{dropped})")
        if bucket == "bull":
            bull_web.extend(cleaned)
        elif bucket == "bear":
            bear_web.extend(cleaned)
        else:
            shared_web.extend(cleaned)

    if (len(shared_web) + len(bull_web) + len(bear_web)) == 0:
        fb_specs = [
            ("降级补盲-标的", "shared", False, f"{stock_name} {yr} 最新"),
            ("降级补盲-行业", "shared", True, f"{ind_str} {yr} 景气"),
        ]
        fb_lists = await asyncio.gather(
            *(search_client.search(q, count=5) for _, _, _, q in fb_specs),
            return_exceptions=True,
        )
        total_calls += len(fb_specs)
        for (dim_label, _, allow_ind, q_str), res in zip(fb_specs, fb_lists):
            if isinstance(res, Exception) or not isinstance(res, list):
                query_logs.append(f"[{dim_label}] `{q_str}` → 异常/0条")
                continue
            raw_cnt = len(res)
            cleaned = _dedupe_web_items(
                res,
                seen_urls,
                seen_titles,
                dim_label=dim_label,
                stock_name=stock_name,
                code=code,
                industry=ind_str,
                allow_industry=allow_ind,
                seen_snippets=seen_snippets,
            )
            query_logs.append(f"[{dim_label}] `{q_str}` → 原始{raw_cnt}/保留{len(cleaned)}")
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
            if clean_stock and clean_stock not in q and code not in q:
                q = f"{clean_stock} {q}"
            q_final = q[:85].strip()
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

    ind_str = (industry or "").strip().rstrip("ⅠⅡⅢ123")
    if is_gemini_search:
        g_res = await search_client.research_dispute_round2(stock_name=stock_name, code=code, queries=q_specs)
        if tracker is not None:
            for resp in g_res.get("responses") or []:
                tracker.add("gemini_search_r2", resp)
        r2_snips: set[str] = set()
        r2_grams: list[tuple[str, set[str]]] = []
        cleaned: list[dict[str, str]] = []
        for it in g_res.get("items") or []:
            cleaned_one = _dedupe_web_items(
                [it],
                seen_urls,
                seen_titles,
                stock_name=stock_name,
                code=code,
                industry=ind_str,
                allow_industry=True,
                seen_snippets=r2_snips,
                seen_grams=r2_grams,
            )
            if not cleaned_one:
                # Judge R1 targeted follow-ups frequently verify macro/maritime/commodity/sector events
                # (e.g., UKMTO Strait of Hormuz advisories or TC7 freight indices) that omit the A-share stock/board name
                cleaned_one = _dedupe_web_items(
                    [it],
                    seen_urls,
                    seen_titles,
                    stock_name="",
                    code="",
                    seen_snippets=r2_snips,
                    seen_grams=r2_grams,
                )
            cleaned.extend(cleaned_one)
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
        raw_cnt = len(res)
        cleaned = _dedupe_web_items(
            res,
            seen_urls,
            seen_titles,
            dim_label=dim_label,
            stock_name=stock_name,
            code=code,
            industry=ind_str,
            allow_industry=False,
        )
        if not cleaned and raw_cnt > 0 and ind_str:
            cleaned = _dedupe_web_items(
                res,
                seen_urls,
                seen_titles,
                dim_label=dim_label,
                stock_name=stock_name,
                code=code,
                industry=ind_str,
                allow_industry=True,
            )[:2]
        q_logs.append(f"[{dim_label}] `{q_str}` → 原始{raw_cnt}/保留{len(cleaned)}(滤除{max(0, raw_cnt - len(cleaned))})")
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

    # Step 1: Deterministic A-share 45-source packet + optional Bocha parallel search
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
    time_ctx = infer_target_week_context(
        now_dt=datetime.now(),
        latest_close_date=latest_close_date or None,
        explicit_week_label=week_label,
    )
    target_week = time_ctx["week_label"]
    iso_week = time_ctx["iso_week"]

    # Natural-Week Dossier: automatically chain same-week re-runs as v2, v3... under the same root_id!
    root_id: int | None = None
    next_version = 1
    prior_week_context: dict[str, Any] | None = None
    with db.connect() as conn:
        same_week_rows = conn.execute(
            """
            SELECT id, version, parent_id, week_label, lights_rating, expected_direction,
                   expected_low_pct, expected_high_pct, support_price, resistance_price,
                   invalidation_triggers_json, judge_r2_json, created_at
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
                f"SELECT check_time, current_price, severity, trigger_hit, summary, raw_news_json "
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
                pcd["recommend_revision"] = bool(raw_meta.get("recommend_revision"))
                prior_checks.append(pcd)

            def _compact_ver(row_obj: Any) -> dict[str, Any]:
                try:
                    j2_old = json.loads(row_obj["judge_r2_json"] or "{}")
                except Exception:
                    j2_old = {}
                try:
                    trigs = json.loads(row_obj["invalidation_triggers_json"] or "[]")
                except Exception:
                    trigs = []
                return {
                    "version": row_obj["version"],
                    "created_at": str(row_obj["created_at"] or "")[:16],
                    "lights_rating": row_obj["lights_rating"],
                    "expected_direction": row_obj["expected_direction"],
                    "expected_range_pct": [row_obj["expected_low_pct"], row_obj["expected_high_pct"]],
                    "support_price": row_obj["support_price"],
                    "resistance_price": row_obj["resistance_price"],
                    "invalidation_triggers": trigs[:3],
                    "verdict_summary": str(j2_old.get("verdict_summary") or j2_old.get("revision_reason") or "")[:160],
                }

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
    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    search_provider_name = (settings.get("search_provider") or "gemini_search").strip().lower()
    stock_industry = (
        (str(stock_row["industry"] or "").strip() if "industry" in stock_row.keys() else "")
        or str((packet.get("profile") or {}).get("industry") or "").strip()
        or str((packet.get("consensus") or {}).get("industry_board") or "").strip()
    )

    if bocha_client.enabled:
        if isinstance(bocha_client, GeminiSearchClient):
            await emit(
                "bocha_search",
                f"正在通过 Gemini Search ({bocha_client.model} · 3 路并行 Google 降噪探索) 分别深挖个股催化/互动、反共识暗雷与行业海外链...",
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
        bocha_shared, bocha_bull, bocha_bear, seen_urls, seen_titles, r1_calls, r1_qlogs = await _run_round1_web_research(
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
            f"第 1 轮增量检索完成（{r1_calls} 次）：收录 {total_r1_web} 篇（中性 {len(bocha_shared)} / 多方 {len(bocha_bull)} / 空方 {len(bocha_bear)}）{qlog_tail}",
            None,
        )

    # Unify ALL verified Round-1 web evidence into one lossless, tier-sorted shared pool [G1..Gn]
    # so Bull R1, Bear R1, Judge R1, Fact-Check, Bull R2, Bear R2 & Judge R2 see 100% identical external facts!
    all_r1_web = _merge_r1_web_for_shared_dossier(bocha_shared, bocha_bull, bocha_bear)
    r1_grounding = list(getattr(bocha_client, "last_r1_grounding_sources", []) or [])

    failed_sources = [k for k, v in (packet.get("sources_status") or {}).items() if v == "failed"]
    degraded_note = (
        f" ⚠️ 注意：{len(failed_sources)} 项基础数据接口暂不可用（{', '.join(failed_sources[:5])}{' 等' if len(failed_sources) > 5 else ''}），可能正值上游维护"
        if failed_sources
        else ""
    )
    await emit(
        "data_ready",
        f"数据采集完成（{packet['ok_source_count']}/{packet['total_source_count']} 源可用，共 {len(packet['evidence_items'])} 条编号证据；目标周期 {target_week}，最新收盘日 {time_ctx['latest_close_date'] or '--'}）{degraded_note}",
        {
            "ok_source_count": packet["ok_source_count"],
            "total_source_count": packet["total_source_count"],
            "failed_sources": failed_sources,
        },
    )

    # Step 2: 0ms Deterministic Environmental Audit (ablates blocking `fact_sheet` LLM summarization!)
    fact_sheet = build_deterministic_dossier_audit(packet, time_ctx=time_ctx, r1_web_items=all_r1_web)
    vol_summary = ((fact_sheet.get("volatility_anchor") or {}).get("summary_line") or "").strip()
    await emit(
        "fact_sheet",
        f"Python 环境层已完成无损卷宗拼装、√(t/5) 波幅校准与异常扫描（0 Token 损耗 | {vol_summary}）",
        None,
    )

    # Byte-identical lossless dossier prefix shared by ALL blind stages (zero asymmetry + 100% implicit prefix caching!)
    from src.prompts_registry import parse_prompt_overrides

    prompt_overrides = parse_prompt_overrides(settings)
    shared_prefix = build_shared_dossier_prefix(
        packet,
        fact_sheet,
        time_ctx=time_ctx,
        week_label=target_week,
        prior_week_context=prior_week_context,
        r1_web_items=all_r1_web,
    )

    # Step 3: Round 1 Bull & Bear parallel independent research (strictly blind to user position & each other!)
    use_gemini_google = not bocha_client.enabled
    has_r1_web = len(all_r1_web) > 0
    await emit(
        "round1_research",
        "第 1 轮：驱动多方 & 空方基于共享无损卷宗独立举证（对抗隔离 + 反共识推演）..."
        if not use_gemini_google
        else "第 1 轮：驱动多方 & 空方独立调研（对抗隔离 + 兜底联网搜索）...",
        None,
    )
    bull_sys, bull_usr = build_bull_r1_prompts(
        packet,
        fact_sheet,
        target_week,
        custom_focus,
        None,
        allow_google_search=use_gemini_google,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        has_external_web=has_r1_web,
        prompt_overrides=prompt_overrides,
    )
    bear_sys, bear_usr = build_bear_r1_prompts(
        packet,
        fact_sheet,
        target_week,
        custom_focus,
        None,
        allow_google_search=use_gemini_google,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        has_external_web=has_r1_web,
        prompt_overrides=prompt_overrides,
    )

    (bull_r1, bull_sources), (bear_r1, bear_sources) = await asyncio.gather(
        _call_json_gemini(
            gemini_client, "bull_r1", bull_sys, bull_usr, tracker, use_google_search=use_gemini_google, temperature=0.35
        ),
        _call_json_gemini(
            gemini_client, "bear_r1", bear_sys, bear_usr, tracker, use_google_search=use_gemini_google, temperature=0.35
        ),
    )
    shared_r1_provenance = _collect_provenance_sources(all_r1_web, extra_grounding_sources=r1_grounding)
    bull_r1["web_sources"] = bull_sources + shared_r1_provenance
    bear_r1["web_sources"] = bear_sources + shared_r1_provenance
    # Code-level anti-hallucination gate: zero external web hits -> forcibly clear fake search_highlights!
    if not bull_r1["web_sources"] and not has_r1_web:
        bull_r1["search_highlights"] = []
    if not bear_r1["web_sources"] and not has_r1_web:
        bear_r1["search_highlights"] = []

    # 0ms Deterministic Citation & Ex-Rights Verifier
    r1_citation_audit = verify_claims_against_dossier(packet, all_r1_web, bull_r1, bear_r1)
    await emit("round1_done", "第 1 轮多空独立举证与环境层编号对账完成，提交裁判一审质证...", {"bull_r1": bull_r1, "bear_r1": bear_r1})

    # Step 4: Judge R1 Cross-Examination (strictly no premature verdict -> prevents anchoring bias!)
    await emit("judge_r1", "第 1 轮裁判正在结合无损卷宗与环境层对账单核查证据并生成《争议焦点与质证清单》...", None)
    j1_sys, j1_usr = build_judge_r1_prompts(
        packet,
        fact_sheet,
        bull_r1,
        bear_r1,
        target_week,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        citation_audit=r1_citation_audit,
        has_prior_version=prior_week_context is not None,
        prompt_overrides=prompt_overrides,
    )
    judge_r1, _ = await _call_json_gemini(gemini_client, "judge_r1", j1_sys, j1_usr, tracker, use_google_search=False, temperature=0.22)
    judge_r1["env_citation_audit"] = r1_citation_audit

    # Step 4.5: On-demand Round-2 targeted verification searches (0 calls when no external blind spots remain!)
    followup_web: list[dict[str, str]] = []
    if bocha_client.enabled:
        is_gemini_s = isinstance(bocha_client, GeminiSearchClient)
        pending_r2_queries = _extract_dispute_queries(
            packet["name"], code, judge_r1, preserve_natural_query=is_gemini_s
        )
        if not pending_r2_queries:
            await emit("bocha_followup", "首轮 45 源卷宗与增量检索已覆盖核心外部事实，无需额外联网追证（0 次调用）。", None)
        else:
            r2_msg = (
                f"第 2 轮定向追证：通过 Gemini Search ({bocha_client.model}) 启动 {len(pending_r2_queries)} 路并行核查外部事实盲区..."
                if is_gemini_s
                else f"第 2 轮定向追证：按裁判检索词追加 {len(pending_r2_queries)} 次联网核查并过滤杂讯..."
            )
            await emit("bocha_followup", r2_msg, None)
            followup_web, r2_calls, r2_qlogs = await _run_round2_dispute_research(
                bocha_client, packet["name"], code, judge_r1, seen_urls, seen_titles, industry=stock_industry, tracker=tracker
            )
            if r2_calls > 0:
                tracker.add_search(calls=r2_calls, provider=search_provider_name)
            if r2_qlogs:
                await emit("bocha_followup", f"第 2 轮追证明细：{'；'.join(r2_qlogs)}", None)
            r2_grounding = list(getattr(bocha_client, "last_r2_grounding_sources", []) or [])
            if followup_web or r2_grounding:
                judge_r1["followup_web_sources"] = _collect_provenance_sources(
                    followup_web, extra_grounding_sources=r2_grounding, include_dim_label=True
                )

    # Step 4.8: Neutral Dispute Fact-Checker (verifies numerical/semantic fidelity against lossless raw IDs & any R2 facts!)
    await emit("fact_check", f"主推理模型（{gemini_client.model}）正在对照无损卷宗原编号对核心争议做中立事实审计...", None)
    fc_sys, fc_usr = build_dispute_fact_check_prompts(
        packet,
        fact_sheet,
        judge_r1,
        followup_web_items=followup_web,
        time_ctx=time_ctx,
        shared_prefix=shared_prefix,
        citation_audit=r1_citation_audit,
        prompt_overrides=prompt_overrides,
    )
    dispute_fact_check, _ = await _call_json_gemini(
        gemini_client, "dispute_fact_check", fc_sys, fc_usr, tracker, use_google_search=False, temperature=0.15
    )
    judge_r1["dispute_fact_check"] = dispute_fact_check

    # Step 5: Mandatory Round-2 Adversarial Cross-Rebuttal (Bull & Bear confront each other's R1 thesis for the first time!)
    debate_rounds = 2
    fc_count = len(dispute_fact_check.get("dispute_verifications") or [])
    await emit(
        "judge_r1_done",
        f"裁判一审质证清单已下发（补充 {len(followup_web)} 篇追证资料，完成 {fc_count} 项中立争议审计），进入第 2 轮正面交锋...",
        {"judge_r1": judge_r1},
    )
    await emit("round2_debate", "第 2 轮：多方 & 空方首次交叉审视对方论点，围绕裁判质证与中立审计展开正面反击...", None)
    b2_sys, b2_usr = build_round2_rebuttal_prompts(
        "bull", packet, fact_sheet, bull_r1, bear_r1, judge_r1, target_week, followup_web, dispute_fact_check,
        time_ctx=time_ctx, shared_prefix=shared_prefix, citation_audit=r1_citation_audit,
        prompt_overrides=prompt_overrides,
    )
    r2_sys, r2_usr = build_round2_rebuttal_prompts(
        "bear", packet, fact_sheet, bear_r1, bull_r1, judge_r1, target_week, followup_web, dispute_fact_check,
        time_ctx=time_ctx, shared_prefix=shared_prefix, citation_audit=r1_citation_audit,
        prompt_overrides=prompt_overrides,
    )
    (bull_r2, _), (bear_r2, _) = await asyncio.gather(
        _call_json_gemini(gemini_client, "bull_r2", b2_sys, b2_usr, tracker, use_google_search=False, temperature=0.3),
        _call_json_gemini(gemini_client, "bear_r2", r2_sys, r2_usr, tracker, use_google_search=False, temperature=0.3),
    )
    r2_citation_audit = verify_claims_against_dossier(
        packet, all_r1_web, bull_r2, bear_r2, followup_web_items=followup_web
    )
    judge_r1["env_citation_audit_r2"] = r2_citation_audit
    await emit("round2_done", "第 2 轮交锋结束，裁判正在撰写最终盲测裁决书...", {"bull_r2": bull_r2, "bear_r2": bear_r2})

    # Step 6: Judge R2 Final Blind Verdict
    await emit("judge_r2", "裁判终审落槌：计算关灯评级、预期区间、支撑/压力位与证伪线...", None)
    j2_sys, j2_usr = build_judge_r2_verdict_prompts(
        packet, fact_sheet, bull_r1, bear_r1, judge_r1, bull_r2, bear_r2, target_week, followup_web, dispute_fact_check,
        time_ctx=time_ctx, shared_prefix=shared_prefix, has_prior_version=prior_week_context is not None,
        citation_audit=r2_citation_audit, prompt_overrides=prompt_overrides,
    )
    judge_r2, _ = await _call_json_gemini(gemini_client, "judge_r2", j2_sys, j2_usr, tracker, use_google_search=False, temperature=0.2)

    # Post-verdict deterministic price/range/enum hard guardrails
    judge_r2 = enforce_verdict_guardrails(judge_r2, packet, time_ctx=time_ctx)

    # Step 7: Stage B Decoupled Position Strategy Mapper (capped thinking budget for snappy completion)
    await emit("position_advice", "客观裁决已锁定！正在结合您的实际持仓与成本生成个性化应对预案...", None)
    last_price = (packet.get("quote") or {}).get("price") or (packet.get("technicals") or {}).get("last_close")
    pos_snapshot = compute_position(code, [dict(r) for r in trade_rows]).with_market_price(last_price)
    pos_snapshot["market_price"] = last_price
    pa_sys, pa_usr = build_position_advice_prompts(
        packet, judge_r2, pos_snapshot, time_ctx=time_ctx, prompt_overrides=prompt_overrides
    )
    position_advice, _ = await _call_json_gemini(
        gemini_client, "position_advice", pa_sys, pa_usr, tracker, use_google_search=False, temperature=0.2, thinking_budget=1024
    )
    position_advice["position_snapshot"] = pos_snapshot

    # Persist complete prediction record to SQLite
    ts = now_iso()
    token_usage = tracker.summary()
    model_cfg = {
        "gemini_model": gemini_client.model,
        "deepseek_model": deepseek_client.model,
        "cleaning_provider": settings.get("cleaning_provider", "gemini"),
        "cleaning_model": deepseek_client.model,
        "search_provider": search_provider_name,
        "search_model": getattr(bocha_client, "model", ""),
        "google_search": gemini_client.enable_search,
        "bocha_enabled": bocha_client.enabled,
        "custom_focus": custom_focus,
        "debate_rounds": debate_rounds,
        "architecture": "two_round_env_harness_v2",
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
            ) VALUES (?, ?, ?, ?, 'COMPLETED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                code,
                target_week,
                next_version,
                root_id,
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

        root_id = int(row["parent_id"] or row["id"])
        iso_wk = extract_iso_week_key(row["week_label"])
        sibling_rows = conn.execute(
            """
            SELECT id, version, parent_id, week_label, status, lights_rating, expected_direction,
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
                       p.status, p.lights_rating, p.expected_direction, p.expected_low_pct,
                       p.expected_high_pct, p.confidence, p.support_price, p.resistance_price,
                       p.judge_r2_json, p.invalidation_triggers_json, p.created_at,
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
                       p.status, p.lights_rating, p.expected_direction, p.expected_low_pct,
                       p.expected_high_pct, p.confidence, p.support_price, p.resistance_price,
                       p.judge_r2_json, p.invalidation_triggers_json, p.created_at,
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

        d["iso_week"] = extract_iso_week_key(d.get("week_label") or "")
        d["root_id"] = int(d.get("parent_id") or d["id"])
        d["verdict_summary"] = str(j2.get("verdict_summary") or j2.get("revision_reason") or "").strip()
        d["invalidation_triggers"] = [str(x).strip() for x in triggers if str(x).strip()]
        d["key_watch_dates"] = [str(x).strip() for x in watch_dates if str(x).strip()]
        items.append(d)
    return items
