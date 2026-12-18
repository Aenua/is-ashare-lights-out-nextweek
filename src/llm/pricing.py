"""Model token & search cost estimator (CNY) for the topbar cost widget."""
from __future__ import annotations

from datetime import datetime, timedelta, timezone
import json
from typing import Any

USD_TO_CNY = 7.25
_CN_TZ = timezone(timedelta(hours=8))
_PST_TZ = timezone(timedelta(hours=-8))

# Official Google AI Studio / Gemini API monthly free search allowance for Gemini 3 / Gemini 4 ($14/1,000 after 5,000/mo)
GEMINI_SEARCH_MONTHLY_FREE_CALLS = 5000

# (input_cny_per_1m, output_cny_per_1m) — ordered from most specific to most general
MODEL_PRICING_CNY_PER_1M: list[tuple[str, tuple[float, float]]] = [
    # Gemini 4 family (Dec 2026 standard paid-tier rates, unified 1M context window; output includes thinking tokens)
    ("gemini-4-neon", (3.00 * USD_TO_CNY, 15.00 * USD_TO_CNY)),
    ("neon", (3.00 * USD_TO_CNY, 15.00 * USD_TO_CNY)),
    ("gemini-4-hydrogen", (3.00 * USD_TO_CNY, 15.00 * USD_TO_CNY)),
    ("hydrogen", (3.00 * USD_TO_CNY, 15.00 * USD_TO_CNY)),
    ("gemini-4-carbon", (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    ("carbon", (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    ("gemini-4-argon", (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    ("argon", (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    ("gemini-4", (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    # Gemini 3 / 2.5 / 2.0 Flash & Flash-Lite tiers
    ("3.1-flash-lite", (0.25 * USD_TO_CNY, 1.50 * USD_TO_CNY)),
    ("flash-lite", (0.10 * USD_TO_CNY, 0.40 * USD_TO_CNY)),
    ("3.8-flash", (0.75 * USD_TO_CNY, 3.75 * USD_TO_CNY)),
    ("3-flash", (0.75 * USD_TO_CNY, 3.75 * USD_TO_CNY)),
    ("2.5-flash", (0.30 * USD_TO_CNY, 2.50 * USD_TO_CNY)),
    ("2.0-flash", (0.10 * USD_TO_CNY, 0.40 * USD_TO_CNY)),
    ("flash", (0.30 * USD_TO_CNY, 2.50 * USD_TO_CNY)),
    # Gemini 3.1 / 3 / 2.5 Pro tiers (>200k surcharge handled in get_token_unit_prices_cny)
    ("3.1-pro", (2.00 * USD_TO_CNY, 12.00 * USD_TO_CNY)),
    ("3-pro", (2.00 * USD_TO_CNY, 12.00 * USD_TO_CNY)),
    ("2.5-pro", (1.25 * USD_TO_CNY, 10.00 * USD_TO_CNY)),
    # Default Gemini flagship fallback -> Gemini 4 Carbon
    ("gemini", (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    # DeepSeek official pricing (V4 series + legacy R1/V3)
    ("deepseek-v4-pro", (1.32 * USD_TO_CNY, 3.96 * USD_TO_CNY)),
    ("deepseek-flash", (0.30 * USD_TO_CNY, 1.20 * USD_TO_CNY)),
    ("deepseek-reasoner", (4.0, 16.0)),
    ("deepseek-r1", (4.0, 16.0)),
    ("deepseek", (2.0, 8.0)),
    # OpenAI / ChatGPT (GPT-6 / GPT-5 / o-series / GPT-4o)
    ("gpt-6.3-astra", (5.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)),
    ("gpt-6.2-sol", (2.50 * USD_TO_CNY, 10.00 * USD_TO_CNY)),
    ("gpt-6.1-terra", (0.60 * USD_TO_CNY, 2.40 * USD_TO_CNY)),
    ("gpt-6-luna", (0.15 * USD_TO_CNY, 0.60 * USD_TO_CNY)),
    ("gpt-5", (2.50 * USD_TO_CNY, 10.00 * USD_TO_CNY)),
    ("o3", (2.00 * USD_TO_CNY, 8.00 * USD_TO_CNY)),
    ("o4-mini", (1.10 * USD_TO_CNY, 4.40 * USD_TO_CNY)),
    ("gpt-4o-mini", (0.15 * USD_TO_CNY, 0.60 * USD_TO_CNY)),
    ("gpt-4o", (2.50 * USD_TO_CNY, 10.0 * USD_TO_CNY)),
    ("chatgpt", (2.50 * USD_TO_CNY, 10.0 * USD_TO_CNY)),
    # Anthropic Claude (Claude 5 / Claude 4.x)
    ("claude-fable", (10.00 * USD_TO_CNY, 50.00 * USD_TO_CNY)),
    ("claude-opus-5", (5.00 * USD_TO_CNY, 25.00 * USD_TO_CNY)),
    ("claude-opus", (5.00 * USD_TO_CNY, 25.00 * USD_TO_CNY)),
    ("claude-sonnet", (3.00 * USD_TO_CNY, 15.00 * USD_TO_CNY)),
    ("claude-haiku", (0.80 * USD_TO_CNY, 4.00 * USD_TO_CNY)),
    ("claude", (3.00 * USD_TO_CNY, 15.0 * USD_TO_CNY)),
    # Alibaba Qwen / DashScope (CNY per 1M)
    ("qwen4-max", (2.4, 9.6)),
    ("qwen3.8-max", (2.4, 9.6)),
    ("qwen-max", (2.4, 9.6)),
    ("qwen3.7-plus", (0.8, 2.0)),
    ("qwen-plus", (0.8, 2.0)),
    ("qwen3.7-flash", (0.3, 0.6)),
    ("qwen3.5-flash", (0.3, 0.6)),
    ("qwen-turbo", (0.3, 0.6)),
    ("qwen", (0.8, 2.0)),
    # ByteDance Volcengine / Doubao Seed (CNY per 1M)
    ("doubao-seed-2-1-pro", (0.8, 2.0)),
    ("doubao-seed-evolving", (0.8, 2.0)),
    ("doubao-seed-2-1-turbo", (0.3, 0.6)),
    ("doubao-seed-2-1-lite", (0.2, 0.5)),
    ("doubao", (0.8, 2.0)),
    ("volcengine", (0.8, 2.0)),
    # Moonshot Kimi (CNY per 1M)
    ("kimi-k3.1-pro-highspeed", (4.0, 16.0)),
    ("kimi-k3.1-pro", (4.0, 16.0)),
    ("kimi-k2-thinking", (4.0, 16.0)),
    ("kimi-k3", (2.0, 8.0)),
    ("kimi", (2.0, 8.0)),
    ("moonshot", (2.0, 8.0)),
    # Zhipu GLM (CNY per 1M)
    ("glm-5.4", (5.0, 15.0)),
    ("glm-5.3-flash", (0.5, 1.5)),
    ("glm-5.3", (4.0, 12.0)),
    ("glm-4-plus", (5.0, 15.0)),
    ("glm-4-flash", (0.1, 0.1)),
    ("glm", (2.0, 6.0)),
]

SEARCH_COST_CNY_PER_CALL: dict[str, float] = {
    "gemini_search": round(0.014 * USD_TO_CNY, 4),  # Gemini 3/4 Google Search Grounding: 每月前 5000 次免费，超额 $14/1000 次
    "chatgpt_search": round(0.010 * USD_TO_CNY, 4),  # OpenAI Web Search ~$10/1000 次
    "claude_search": round(0.010 * USD_TO_CNY, 4),   # Anthropic Web Search $10/1000 次
    "deepseek_search": 0.020,
    "qwen_search": 0.020,
    "volcengine_search": 0.020,
    "kimi_search": 0.030,
    "glm_search": 0.030,
    "native_search": 0.020,
    "bocha": 0.036,   # 博查官方约 0.036 元/次
    "tavily": 0.058,  # Tavily 约 $0.008/次
    "serper": 0.007,  # Serper 约 $0.001/次
}


def get_token_unit_prices_cny(
    model: str,
    provider: str = "",
    prompt_tokens: int = 0,
) -> tuple[float, float]:
    """Return (input_cny_per_1m, output_cny_per_1m) for a model/provider.

    Gemini 4 family uses a unified 1M-token context window rate without >200k surcharges;
    Gemini 2.5 Pro and 3 / 3.1 Pro apply their official >200k long-context tier rates.
    """
    key = f"{model} {provider}".lower()
    for pattern, prices in MODEL_PRICING_CNY_PER_1M:
        if pattern in key:
            if pattern in {"3.1-pro", "3-pro"} and int(prompt_tokens) > 200_000:
                return (4.00 * USD_TO_CNY, 18.00 * USD_TO_CNY)
            if pattern == "2.5-pro" and int(prompt_tokens) > 200_000:
                return (2.50 * USD_TO_CNY, 15.00 * USD_TO_CNY)
            return prices
    if provider.lower() == "deepseek":
        return (2.0, 8.0)
    return (4.00 * USD_TO_CNY, 20.00 * USD_TO_CNY)


def _get_cache_input_discount_ratio(model: str, provider: str = "") -> float:
    """Return cached input price ratio relative to standard input rate.

    Gemini 4 Carbon ($0.20 vs $4.00) & Gemini 4 Neon ($0.15 vs $3.00) = 5%;
    Gemini 2.5 / 3 family = 10%; DeepSeek / others = 25%.
    """
    key = f"{model} {provider}".lower()
    if any(k in key for k in ("gemini-4", "carbon", "argon", "neon")):
        return 0.05
    is_gemini = any(k in key for k in ("gemini", "flash"))
    if is_gemini and "1.5" not in key and "2.0" not in key:
        if not model.strip() and provider.strip().lower() == "gemini":
            return 0.05
        return 0.10
    return 0.25


def estimate_llm_cost_cny(
    prompt_tokens: int,
    completion_tokens: int,
    model: str = "",
    provider: str = "",
    cached_tokens: int = 0,
) -> float:
    pt = max(0, int(prompt_tokens))
    ct = max(0, int(completion_tokens))
    in_price, out_price = get_token_unit_prices_cny(model, provider, prompt_tokens=pt)
    cached = min(pt, max(0, int(cached_tokens)))
    uncached = pt - cached
    cache_ratio = _get_cache_input_discount_ratio(model, provider)
    cost = ((uncached + cached * cache_ratio) / 1_000_000.0) * in_price + (ct / 1_000_000.0) * out_price
    return round(cost, 5)


def estimate_search_cost_cny(
    calls: int,
    provider: str = "bocha",
    free_allowance: int = 0,
) -> float:
    prov = (provider or "bocha").lower()
    unit = SEARCH_COST_CNY_PER_CALL.get(prov, 0.036)
    billable_calls = max(0, max(0, int(calls)) - max(0, int(free_allowance)))
    return round(billable_calls * unit, 5)


def _resolve_pst_billing_month(raw_created_at: Any) -> str:
    """Convert Asia/Shanghai ISO timestamp to US Pacific (`America/Los_Angeles` PST UTC-8) `YYYY-MM` billing month."""
    s = str(raw_created_at or "").strip()[:19].replace(" ", "T")
    if len(s) >= 10:
        try:
            dt = datetime.fromisoformat(s)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=_CN_TZ)
            return dt.astimezone(_PST_TZ).strftime("%Y-%m")
        except ValueError:
            return s[:7]
    return "default"


_CLEANING_STAGES = {
    "fact_sheet",
    "fact_sheet_json_fix",
    "dossier_curation",
    "r2_web_curation",
    "midweek_light_check",
    "midweek_web_search",
    "review_web_search",
    "gemini_search_r1",
    "gemini_search_r2",
}

_OP_TYPE_DEFAULT_LABELS = {
    "DEBATE": "推演",
    "CHECK": "快检",
    "REVIEW": "复盘",
    "REVISE": "修正",
}


def summarize_token_usage_record(
    token_usage: dict[str, Any] | str | None,
    *,
    gemini_search_free_remaining: int | None = None,
) -> dict[str, Any]:
    """Summarize one operation's `token_usage_json` into reasoning / cleaning / search buckets (with cache & thinking stats)."""
    if isinstance(token_usage, str):
        try:
            data = json.loads(token_usage) if token_usage else {}
        except json.JSONDecodeError:
            data = {}
    elif isinstance(token_usage, dict):
        data = token_usage
    else:
        data = {}

    reasoning = {
        "prompt_tokens": 0,
        "completion_tokens": 0,
        "total_tokens": 0,
        "cached_tokens": 0,
        "thoughts_tokens": 0,
        "calls": 0,
        "cost_cny": 0.0,
        "model": "",
    }
    cleaning = {
        "prompt_tokens": 0,
        "completion_tokens": 0,
        "total_tokens": 0,
        "cached_tokens": 0,
        "thoughts_tokens": 0,
        "calls": 0,
        "cost_cny": 0.0,
        "model": "",
    }
    search = {"calls": 0, "cost_cny": 0.0, "provider": "bocha"}

    reasoning_models: list[str] = []
    cleaning_models: list[str] = []
    calls = data.get("calls") or []
    for c in calls:
        if not isinstance(c, dict):
            continue
        stage = str(c.get("stage") or "").lower()
        prov = str(c.get("provider") or "").lower()
        model = str(c.get("model") or "").strip()
        pt = int(c.get("prompt_tokens") or 0)
        ct = int(c.get("completion_tokens") or 0)
        tt = int(c.get("total_tokens") or (pt + ct))
        cached = int(c.get("cached_tokens") or 0)
        thoughts = int(c.get("thoughts_tokens") or 0)
        cost = estimate_llm_cost_cny(pt, ct, model=model, provider=prov, cached_tokens=cached)

        if stage in _CLEANING_STAGES or (not stage and prov == "deepseek"):
            target = cleaning
            seen_list = cleaning_models
        else:
            target = reasoning
            seen_list = reasoning_models
        target["prompt_tokens"] += pt
        target["completion_tokens"] += ct
        target["total_tokens"] += tt
        target["cached_tokens"] += cached
        target["thoughts_tokens"] += thoughts
        target["calls"] += 1
        target["cost_cny"] = round(target["cost_cny"] + cost, 5)
        if model and model not in seen_list:
            seen_list.append(model)
            target["model"] = " + ".join(seen_list)

    # Fallback if a record only has `by_provider` without detailed `calls`
    if not calls and isinstance(data.get("by_provider"), dict):
        for prov, bucket in data["by_provider"].items():
            if not isinstance(bucket, dict):
                continue
            pt = int(bucket.get("prompt_tokens") or 0)
            ct = int(bucket.get("completion_tokens") or 0)
            tt = int(bucket.get("total_tokens") or (pt + ct))
            cached = int(bucket.get("cached_tokens") or 0)
            thoughts = int(bucket.get("thoughts_tokens") or 0)
            cnt = int(bucket.get("calls") or 0)
            cost = estimate_llm_cost_cny(pt, ct, model="", provider=str(prov), cached_tokens=cached)
            target = cleaning if str(prov).lower() == "deepseek" else reasoning
            target["prompt_tokens"] += pt
            target["completion_tokens"] += ct
            target["total_tokens"] += tt
            target["cached_tokens"] += cached
            target["thoughts_tokens"] += thoughts
            target["calls"] += cnt
            target["cost_cny"] = round(target["cost_cny"] + cost, 5)

    search_info = data.get("search")
    if isinstance(search_info, dict):
        by_s_prov = search_info.get("by_provider")
        if isinstance(by_s_prov, dict) and by_s_prov:
            total_s_calls = 0
            total_s_cost = 0.0
            dom_prov = str(search_info.get("provider") or "gemini_search").lower()
            dom_cnt = -1
            for sp_raw, cnt_raw in by_s_prov.items():
                sp = str(sp_raw or "bocha").lower()
                sc = max(0, int(cnt_raw or 0))
                if sc <= 0:
                    continue
                total_s_calls += sc
                if sc > dom_cnt:
                    dom_cnt = sc
                    dom_prov = sp
                free_rem = (
                    (
                        GEMINI_SEARCH_MONTHLY_FREE_CALLS
                        if gemini_search_free_remaining is None
                        else max(0, int(gemini_search_free_remaining))
                    )
                    if sp == "gemini_search"
                    else 0
                )
                total_s_cost += estimate_search_cost_cny(sc, sp, free_allowance=free_rem)
            search["calls"] = total_s_calls
            search["provider"] = dom_prov
            search["by_provider"] = {str(k).lower(): int(v) for k, v in by_s_prov.items() if int(v or 0) > 0}
            search["cost_cny"] = round(total_s_cost, 5)
        else:
            s_calls = int(search_info.get("calls") or 0)
            s_prov = str(search_info.get("provider") or "bocha").lower()
            search["calls"] = s_calls
            search["provider"] = s_prov
            if s_calls > 0:
                search["by_provider"] = {s_prov: s_calls}
            free_rem = (
                (
                    GEMINI_SEARCH_MONTHLY_FREE_CALLS
                    if gemini_search_free_remaining is None
                    else max(0, int(gemini_search_free_remaining))
                )
                if s_prov == "gemini_search"
                else 0
            )
            search["cost_cny"] = estimate_search_cost_cny(s_calls, s_prov, free_allowance=free_rem)

    total_tokens = reasoning["total_tokens"] + cleaning["total_tokens"]
    total_cached = reasoning["cached_tokens"] + cleaning["cached_tokens"]
    total_thoughts = reasoning["thoughts_tokens"] + cleaning["thoughts_tokens"]
    total_cost = round(reasoning["cost_cny"] + cleaning["cost_cny"] + search["cost_cny"], 5)
    return {
        "gemini": reasoning,
        "deepseek": cleaning,
        "search": search,
        "total_tokens": total_tokens,
        "cached_tokens": total_cached,
        "thoughts_tokens": total_thoughts,
        "total_cost_cny": total_cost,
        "total_cost_usd": round(total_cost / USD_TO_CNY, 4),
    }


def aggregate_usage_summaries(rows: list[dict[str, Any]]) -> dict[str, Any]:
    """Compute `latest` (most recent operation delta), `total` (cumulative across all operations), and `recent_events`."""
    empty_one = summarize_token_usage_record({})
    op_counts: dict[str, int] = {"DEBATE": 0, "CHECK": 0, "REVIEW": 0, "REVISE": 0}
    if not rows:
        return {
            "run_count": 0,
            "op_counts": op_counts,
            "latest": {
                **empty_one,
                "event_id": 0,
                "op_type": "",
                "op_label": "",
                "symbol": "",
                "stock_name": "",
                "created_at": "",
            },
            "total": {**empty_one},
            "recent_events": [],
        }

    # Evaluate chronologically (oldest -> newest) so Gemini Search's 5,000/month PST free quota is tracked accurately
    monthly_free_rem: dict[str, int] = {}
    summarized_by_idx: list[dict[str, Any]] = [empty_one] * len(rows)
    for rev_idx in range(len(rows) - 1, -1, -1):
        r = rows[rev_idx]
        pst_month = _resolve_pst_billing_month(r.get("created_at"))
        rem_before = monthly_free_rem.get(pst_month, GEMINI_SEARCH_MONTHLY_FREE_CALLS)
        s_rec = summarize_token_usage_record(r.get("token_usage_json"), gemini_search_free_remaining=rem_before)
        gm_s_calls = int((s_rec["search"].get("by_provider") or {}).get("gemini_search") or 0)
        if gm_s_calls > 0:
            monthly_free_rem[pst_month] = max(0, rem_before - gm_s_calls)
        summarized_by_idx[rev_idx] = s_rec

    latest_row = rows[0]
    latest_op_type = str(latest_row.get("op_type") or "DEBATE").upper()
    latest_op_label = str(latest_row.get("op_label") or _OP_TYPE_DEFAULT_LABELS.get(latest_op_type, "推演"))
    latest_sum = dict(summarized_by_idx[0])
    latest_sum["event_id"] = int(latest_row.get("id") or 0)
    latest_sum["op_type"] = latest_op_type
    latest_sum["op_label"] = latest_op_label
    latest_sum["symbol"] = latest_row.get("symbol", "")
    latest_sum["stock_name"] = latest_row.get("stock_name", "")
    latest_sum["created_at"] = latest_row.get("created_at", "")

    tot_g = {
        "prompt_tokens": 0,
        "completion_tokens": 0,
        "total_tokens": 0,
        "cached_tokens": 0,
        "thoughts_tokens": 0,
        "calls": 0,
        "cost_cny": 0.0,
        "model": latest_sum["gemini"]["model"],
    }
    tot_d = {
        "prompt_tokens": 0,
        "completion_tokens": 0,
        "total_tokens": 0,
        "cached_tokens": 0,
        "thoughts_tokens": 0,
        "calls": 0,
        "cost_cny": 0.0,
        "model": latest_sum["deepseek"]["model"],
    }
    tot_s = {"calls": 0, "cost_cny": 0.0, "provider": latest_sum["search"]["provider"]}
    recent_events: list[dict[str, Any]] = []

    for idx, r in enumerate(rows):
        op_t = str(r.get("op_type") or "DEBATE").upper()
        op_l = str(r.get("op_label") or _OP_TYPE_DEFAULT_LABELS.get(op_t, "推演"))
        op_counts[op_t] = op_counts.get(op_t, 0) + 1

        s = summarized_by_idx[idx]
        for dst, src in ((tot_g, s["gemini"]), (tot_d, s["deepseek"])):
            dst["prompt_tokens"] += src["prompt_tokens"]
            dst["completion_tokens"] += src["completion_tokens"]
            dst["total_tokens"] += src["total_tokens"]
            dst["cached_tokens"] += src.get("cached_tokens", 0)
            dst["thoughts_tokens"] += src.get("thoughts_tokens", 0)
            dst["calls"] += src["calls"]
            dst["cost_cny"] = round(dst["cost_cny"] + src["cost_cny"], 5)
            if not dst["model"] and src["model"]:
                dst["model"] = src["model"]
        tot_s["calls"] += s["search"]["calls"]
        tot_s["cost_cny"] = round(tot_s["cost_cny"] + s["search"]["cost_cny"], 5)

        if idx < 8:
            recent_events.append(
                {
                    "event_id": int(r.get("id") or 0),
                    "op_type": op_t,
                    "op_label": op_l,
                    "symbol": r.get("symbol", ""),
                    "stock_name": r.get("stock_name", "") or r.get("symbol", ""),
                    "total_cost_cny": s["total_cost_cny"],
                    "total_cost_usd": s["total_cost_usd"],
                    "total_tokens": s["total_tokens"],
                    "search_calls": s["search"]["calls"],
                    "created_at": r.get("created_at", ""),
                }
            )

    tot_cost_cny = round(tot_g["cost_cny"] + tot_d["cost_cny"] + tot_s["cost_cny"], 5)
    return {
        "run_count": len(rows),
        "op_counts": op_counts,
        "latest": latest_sum,
        "total": {
            "gemini": tot_g,
            "deepseek": tot_d,
            "search": tot_s,
            "total_tokens": tot_g["total_tokens"] + tot_d["total_tokens"],
            "cached_tokens": tot_g["cached_tokens"] + tot_d["cached_tokens"],
            "thoughts_tokens": tot_g["thoughts_tokens"] + tot_d["thoughts_tokens"],
            "total_cost_cny": tot_cost_cny,
            "total_cost_usd": round(tot_cost_cny / USD_TO_CNY, 4),
        },
        "recent_events": recent_events,
    }
