"""Model token & search cost estimator (CNY) for the topbar cost widget."""
from __future__ import annotations

import json
from typing import Any

USD_TO_CNY = 7.25

# (input_cny_per_1m, output_cny_per_1m)
MODEL_PRICING_CNY_PER_1M: list[tuple[str, tuple[float, float]]] = [
    # Gemini Flash Lite
    ("flash-lite", (0.075 * USD_TO_CNY, 0.30 * USD_TO_CNY)),
    # Gemini Flash / Neon lightweight tier (4 Neon / 3.8 / 2.5 / 2.0)
    ("neon", (0.15 * USD_TO_CNY, 0.60 * USD_TO_CNY)),
    ("flash", (0.15 * USD_TO_CNY, 0.60 * USD_TO_CNY)),
    # Gemini Pro / Gemini 4 flagship family (Carbon / Argon / 3.1-pro / 2.5-pro)
    ("gemini", (1.25 * USD_TO_CNY, 10.0 * USD_TO_CNY)),
    # DeepSeek official RMB pricing
    ("deepseek-reasoner", (4.0, 16.0)),
    ("deepseek-r1", (4.0, 16.0)),
    ("deepseek", (2.0, 8.0)),
    # Common OpenAI-compat models
    ("gpt-4o-mini", (0.15 * USD_TO_CNY, 0.60 * USD_TO_CNY)),
    ("gpt-4o", (2.50 * USD_TO_CNY, 10.0 * USD_TO_CNY)),
    ("claude", (3.00 * USD_TO_CNY, 15.0 * USD_TO_CNY)),
]

SEARCH_COST_CNY_PER_CALL: dict[str, float] = {
    "gemini_search": 0.25,  # Google Search Grounding 约 $35/1000 次（约 0.25 元/次）
    "bocha": 0.036,   # 博查官方约 0.036 元/次
    "tavily": 0.058,  # Tavily 约 $0.008/次
    "serper": 0.007,  # Serper 约 $0.001/次
}


def get_token_unit_prices_cny(model: str, provider: str = "") -> tuple[float, float]:
    """Return (input_cny_per_1m, output_cny_per_1m) for a model/provider."""
    key = f"{model} {provider}".lower()
    for pattern, prices in MODEL_PRICING_CNY_PER_1M:
        if pattern in key:
            return prices
    if provider.lower() == "deepseek":
        return (2.0, 8.0)
    return (1.25 * USD_TO_CNY, 10.0 * USD_TO_CNY)


def estimate_llm_cost_cny(
    prompt_tokens: int,
    completion_tokens: int,
    model: str = "",
    provider: str = "",
    cached_tokens: int = 0,
) -> float:
    in_price, out_price = get_token_unit_prices_cny(model, provider)
    pt = max(0, int(prompt_tokens))
    ct = max(0, int(completion_tokens))
    cached = min(pt, max(0, int(cached_tokens)))
    uncached = pt - cached
    # Prefix cache hits are billed at ~25% of standard input token price
    cost = ((uncached + cached * 0.25) / 1_000_000.0) * in_price + (ct / 1_000_000.0) * out_price
    return round(cost, 5)


def estimate_search_cost_cny(calls: int, provider: str = "bocha") -> float:
    unit = SEARCH_COST_CNY_PER_CALL.get((provider or "bocha").lower(), 0.036)
    return round(max(0, int(calls)) * unit, 5)


_CLEANING_STAGES = {
    "fact_sheet",
    "fact_sheet_json_fix",
    "midweek_light_check",
    "gemini_search_r1",
    "gemini_search_r2",
}


def summarize_token_usage_record(token_usage: dict[str, Any] | str | None) -> dict[str, Any]:
    """Summarize one prediction's `token_usage_json` into reasoning / cleaning / search buckets (with cache stats)."""
    if isinstance(token_usage, str):
        try:
            data = json.loads(token_usage) if token_usage else {}
        except json.JSONDecodeError:
            data = {}
    elif isinstance(token_usage, dict):
        data = token_usage
    else:
        data = {}

    reasoning = {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0, "cached_tokens": 0, "calls": 0, "cost_cny": 0.0, "model": ""}
    cleaning = {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0, "cached_tokens": 0, "calls": 0, "cost_cny": 0.0, "model": ""}
    search = {"calls": 0, "cost_cny": 0.0, "provider": "bocha"}

    calls = data.get("calls") or []
    for c in calls:
        if not isinstance(c, dict):
            continue
        stage = str(c.get("stage") or "").lower()
        prov = str(c.get("provider") or "").lower()
        model = str(c.get("model") or "")
        pt = int(c.get("prompt_tokens") or 0)
        ct = int(c.get("completion_tokens") or 0)
        tt = int(c.get("total_tokens") or (pt + ct))
        cached = int(c.get("cached_tokens") or 0)
        cost = estimate_llm_cost_cny(pt, ct, model=model, provider=prov, cached_tokens=cached)

        if stage in _CLEANING_STAGES or prov == "deepseek":
            target = cleaning
        else:
            target = reasoning
        target["prompt_tokens"] += pt
        target["completion_tokens"] += ct
        target["total_tokens"] += tt
        target["cached_tokens"] += cached
        target["calls"] += 1
        target["cost_cny"] = round(target["cost_cny"] + cost, 5)
        if model:
            target["model"] = model

    # Fallback if a record only has `by_provider` without detailed `calls`
    if not calls and isinstance(data.get("by_provider"), dict):
        for prov, bucket in data["by_provider"].items():
            if not isinstance(bucket, dict):
                continue
            pt = int(bucket.get("prompt_tokens") or 0)
            ct = int(bucket.get("completion_tokens") or 0)
            tt = int(bucket.get("total_tokens") or (pt + ct))
            cached = int(bucket.get("cached_tokens") or 0)
            cnt = int(bucket.get("calls") or 0)
            cost = estimate_llm_cost_cny(pt, ct, model="", provider=str(prov), cached_tokens=cached)
            target = cleaning if str(prov).lower() == "deepseek" else reasoning
            target["prompt_tokens"] += pt
            target["completion_tokens"] += ct
            target["total_tokens"] += tt
            target["cached_tokens"] += cached
            target["calls"] += cnt
            target["cost_cny"] = round(target["cost_cny"] + cost, 5)

    search_info = data.get("search")
    if isinstance(search_info, dict):
        s_calls = int(search_info.get("calls") or 0)
        s_prov = str(search_info.get("provider") or "bocha").lower()
        search["calls"] = s_calls
        search["provider"] = s_prov
        search["cost_cny"] = estimate_search_cost_cny(s_calls, s_prov)

    total_tokens = reasoning["total_tokens"] + cleaning["total_tokens"]
    total_cached = reasoning["cached_tokens"] + cleaning["cached_tokens"]
    total_cost = round(reasoning["cost_cny"] + cleaning["cost_cny"] + search["cost_cny"], 5)
    return {
        "gemini": reasoning,
        "deepseek": cleaning,
        "search": search,
        "total_tokens": total_tokens,
        "cached_tokens": total_cached,
        "total_cost_cny": total_cost,
    }


def aggregate_usage_summaries(rows: list[dict[str, Any]]) -> dict[str, Any]:
    """Compute both `latest` (most recent run) and `total` (cumulative across all runs)."""
    empty_one = summarize_token_usage_record({})
    if not rows:
        return {
            "run_count": 0,
            "latest": {**empty_one, "symbol": "", "stock_name": "", "created_at": ""},
            "total": {**empty_one},
        }

    latest_row = rows[0]
    latest_sum = summarize_token_usage_record(latest_row.get("token_usage_json"))
    latest_sum["symbol"] = latest_row.get("symbol", "")
    latest_sum["stock_name"] = latest_row.get("stock_name", "")
    latest_sum["created_at"] = latest_row.get("created_at", "")

    tot_g = {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0, "cached_tokens": 0, "calls": 0, "cost_cny": 0.0, "model": latest_sum["gemini"]["model"]}
    tot_d = {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0, "cached_tokens": 0, "calls": 0, "cost_cny": 0.0, "model": latest_sum["deepseek"]["model"]}
    tot_s = {"calls": 0, "cost_cny": 0.0, "provider": latest_sum["search"]["provider"]}

    for r in rows:
        s = summarize_token_usage_record(r.get("token_usage_json"))
        for dst, src in ((tot_g, s["gemini"]), (tot_d, s["deepseek"])):
            dst["prompt_tokens"] += src["prompt_tokens"]
            dst["completion_tokens"] += src["completion_tokens"]
            dst["total_tokens"] += src["total_tokens"]
            dst["cached_tokens"] += src.get("cached_tokens", 0)
            dst["calls"] += src["calls"]
            dst["cost_cny"] = round(dst["cost_cny"] + src["cost_cny"], 5)
            if not dst["model"] and src["model"]:
                dst["model"] = src["model"]
        tot_s["calls"] += s["search"]["calls"]
        tot_s["cost_cny"] = round(tot_s["cost_cny"] + s["search"]["cost_cny"], 5)

    return {
        "run_count": len(rows),
        "latest": latest_sum,
        "total": {
            "gemini": tot_g,
            "deepseek": tot_d,
            "search": tot_s,
            "total_tokens": tot_g["total_tokens"] + tot_d["total_tokens"],
            "cached_tokens": tot_g["cached_tokens"] + tot_d["cached_tokens"],
            "total_cost_cny": round(tot_g["cost_cny"] + tot_d["cost_cny"] + tot_s["cost_cny"], 5),
        },
    }
