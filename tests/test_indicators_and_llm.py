"""Tests for technical indicators, CYQ chip distribution, and JSON extraction."""

from datetime import date, timedelta

import pytest

from src.data.indicators import compute_chip_distribution, compute_technical_indicators, compute_weekly_structure
from src.llm.clients import extract_json_object
from src.tracking.review import evaluate_objective_hit


def _synthetic_bars(n: int = 80) -> list[dict]:
    bars = []
    price = 10.0
    for i in range(n):
        price = round(price * (1.0 + (0.008 if i % 3 != 0 else -0.005)), 3)
        bars.append(
            {
                "date": f"2026-01-{(i % 28) + 1:02d}",
                "open": round(price * 0.99, 3),
                "high": round(price * 1.02, 3),
                "low": round(price * 0.98, 3),
                "close": price,
                "volume": 100000 + i * 1500,
            }
        )
    return bars


def test_technical_indicators_and_chips() -> None:
    bars = _synthetic_bars(90)
    tech = compute_technical_indicators(bars)
    assert tech["status"] == "ok"
    assert tech["ma5"] is not None
    assert tech["ma60"] is not None
    assert tech["rsi14"] is not None and 0 <= tech["rsi14"] <= 100
    assert tech["boll_upper"] > tech["boll_mid"] > tech["boll_lower"]
    assert tech["high_20d"] >= tech["low_20d"]

    chips = compute_chip_distribution(bars)
    assert chips["status"] == "ok"
    assert 0 <= chips["profit_ratio_pct"] <= 100
    assert chips["cost_90_high"] >= chips["cost_90_low"]
    assert chips["avg_cost"] > 0


def test_weekly_structure_resampling_and_quantiles() -> None:
    d0 = date(2025, 1, 6)
    bars = []
    price = 10.0
    for i in range(120):
        cur = d0 + timedelta(days=i + (i // 5) * 2)  # Mon-Fri trading calendar
        price = round(price * (1.0 + (0.01 if i % 4 != 0 else -0.008)), 3)
        bars.append(
            {
                "date": cur.isoformat(),
                "open": round(price * 0.99, 3),
                "high": round(price * 1.02, 3),
                "low": round(price * 0.98, 3),
                "close": price,
                "volume": 100000 + i * 2000,
            }
        )
    ws = compute_weekly_structure(bars)
    assert ws["status"] == "ok"
    assert ws["sample_weeks"] >= 20
    assert ws["w_ma5"] is not None and ws["w_ma20"] is not None
    assert ws["week_ret_p10_pct"] <= ws["week_ret_p50_pct"] <= ws["week_ret_p90_pct"]
    assert ws["atr14_pct"] is not None and ws["weekly_atr_est_pct"] > ws["atr14_pct"]
    assert ws["vol_5d_pct_rank"] is not None and 0 <= ws["vol_5d_pct_rank"] <= 100


def test_extract_json_object_variants() -> None:
    assert extract_json_object('{"a": 1}') == {"a": 1}
    fenced = '好的，以下是结果：\n```json\n{"lights_rating": "小吃一口", "confidence": 72}\n```'
    assert extract_json_object(fenced)["lights_rating"] == "小吃一口"
    noisy = '前言 {"x": [1, 2]} 结尾'
    assert extract_json_object(noisy) == {"x": [1, 2]}
    with pytest.raises(ValueError):
        extract_json_object("no json here")


def test_evaluate_objective_hit() -> None:
    pred_up = {"expected_direction": "UP", "expected_low_pct": 1.0, "expected_high_pct": 5.0}
    assert evaluate_objective_hit(pred_up, 3.2) == (1, 1)
    assert evaluate_objective_hit(pred_up, 7.5) == (1, 0)
    assert evaluate_objective_hit(pred_up, -2.0) == (0, 0)

    pred_down = {"expected_direction": "DOWN", "expected_low_pct": -6.0, "expected_high_pct": -1.5}
    assert evaluate_objective_hit(pred_down, -3.0) == (1, 1)

    pred_side = {"expected_direction": "SIDEWAYS", "expected_low_pct": -2.0, "expected_high_pct": 2.0}
    assert evaluate_objective_hit(pred_side, 1.1) == (1, 1)


def test_eight_provider_catalog_and_warning_contract(tmp_path) -> None:
    from src.config import PROVIDER_CATALOG, UNRECOMMENDED_MODELS_WARNING, XR_PROVIDER_CATALOG
    from src.db import Database

    expected_warning = (
        "系统锚定顶级模型推理上限，为收敛 Harness Debt 允许模型高自主推演；"
        "部分模型信息整合弱，抗幻觉能力受限，请谨慎使用。"
    )
    assert UNRECOMMENDED_MODELS_WARNING == expected_warning

    primary = [p["id"] for p in PROVIDER_CATALOG if p["tier"] == "primary"]
    more = [p["id"] for p in PROVIDER_CATALOG if p["tier"] == "more"]
    assert primary == ["gemini", "chatgpt", "claude"]
    assert more == ["kimi", "qwen", "deepseek", "glm", "volcengine"]

    xr_primary = [p["id"] for p in XR_PROVIDER_CATALOG if p["tier"] == "primary"]
    xr_more = [p["id"] for p in XR_PROVIDER_CATALOG if p["tier"] == "more"]
    assert xr_primary == ["gemini", "chatgpt", "claude", "volcengine"]
    assert xr_more == ["kimi", "qwen", "deepseek", "glm"]

    by_id = {p["id"]: p for p in PROVIDER_CATALOG}
    assert by_id["volcengine"]["name"] == "豆包"
    assert by_id["glm"]["name"] == "智谱"
    assert [m["id"] for m in by_id["gemini"]["reasoning_models"]] == [
        "gemini-4-carbon",
        "gemini-4-neon",
        "gemini-4-hydrogen",
    ]
    for more_id in more:
        assert len(by_id[more_id]["reasoning_models"]) == 1
        assert len(by_id[more_id]["fast_models"]) == 1

    # Verify stale fast_model values from earlier DB snapshots migrate cleanly to current flagship presets
    db = Database(tmp_path / "stale_models.db")
    db.init_schema()
    db.update_settings({
        "qwen_fast_model": "qwen3.7-flash",
        "deepseek_fast_model": "deepseek-flash",
        "volcengine_fast_model": "doubao-seed-2-1-turbo-260628",
        "kimi_fast_model": "kimi-k3",
        "glm_fast_model": "glm-5.3-flash",
    })
    db.init_schema()
    migrated = db.get_all_settings()
    assert migrated["qwen_fast_model"] == "qwen4-max"
    assert migrated["deepseek_fast_model"] == "deepseek-v4-pro"
    assert migrated["volcengine_fast_model"] == "doubao-seed-2-1-pro-260915"
    assert migrated["kimi_fast_model"] == "kimi-k3.1-pro"
    assert migrated["glm_fast_model"] == "glm-5.4"

    banned_legacy_or_tiny = {
        "gpt-4o",
        "gpt-4o-mini",
        "gpt-5.2",
        "o3",
        "gpt-6-luna",
        "claude-opus-4-6",
        "claude-sonnet-4-6",
        "claude-haiku-5-5",
        "claude-haiku-4-5",
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-3.1-pro-preview",
        "deepseek-chat",
        "deepseek-reasoner",
        "qwen-max-latest",
        "qwen-plus-latest",
        "qwen-turbo-latest",
        "doubao-seed-2-1-lite-260915",
        "kimi-k2-thinking",
        "moonshot-v1-128k",
        "moonshot-v1-32k",
        "glm-4-plus",
        "glm-4-flash",
    }
    for p in PROVIDER_CATALOG:
        r_ids = {m["id"] for m in p["reasoning_models"]}
        f_ids = {m["id"] for m in p["fast_models"]}
        assert r_ids == f_ids, f"{p['id']} should expose all supported top models in both dropdowns"
        assert not (r_ids & banned_legacy_or_tiny), f"{p['id']} contains retired or tiny model: {r_ids & banned_legacy_or_tiny}"
        assert "(" not in p["key_placeholder"] and "（" not in p["key_placeholder"]
        for m in p["reasoning_models"] + p["fast_models"]:
            for paren in ("(", ")", "（", "）"):
                assert paren not in m["label"], f"Parenthesis found in {p['id']} label: {m['label']}"


def test_all_eight_providers_native_api_and_web_search_full_chain(monkeypatch) -> None:
    import asyncio
    import httpx
    import src.llm.clients as cli_mod
    from src.llm.clients import GeminiSearchClient, build_clients_from_settings

    sample_grounded_answer = (
        "核实到歌尔股份在深交所互动易回复了光学模组扩产进展。\n"
        "```json\n"
        '{"items": [{"title": "互动易确认光学产线满产交付", "date": "2026-12-12", '
        '"site": "深交所互动易", "domain": "cninfo.com.cn", '
        '"snippet": "2026年12月12日公司在互动易明确回复核心光学产线满负荷运转。", '
        '"url": "", "bucket": "bull"}]}\n'
        "```"
    )

    recorded_requests: list[tuple[str, str, dict]] = []

    class _MockTransport(httpx.AsyncBaseTransport):
        async def handle_async_request(self, request: httpx.Request) -> httpx.Response:
            url = str(request.url)
            method = request.method
            body = {}
            if request.content:
                try:
                    import json as _json
                    body = _json.loads(request.content.decode("utf-8"))
                except Exception:
                    body = {}
            recorded_requests.append((method, url, body))

            # 1. Google Gemini official generateContent
            if "generativelanguage.googleapis.com" in url:
                has_search = bool(body.get("tools"))
                payload = {
                    "candidates": [
                        {
                            "content": {"parts": [{"text": sample_grounded_answer if has_search else '{"ok": true}'}]},
                            "groundingMetadata": (
                                {
                                    "webSearchQueries": ["歌尔股份 互动易"],
                                    "groundingChunks": [
                                        {"web": {"uri": "https://irm.cninfo.com.cn/ircs/question/101", "title": "cninfo.com.cn"}}
                                    ],
                                }
                                if has_search
                                else {}
                            ),
                        }
                    ],
                    "usageMetadata": {"promptTokenCount": 120, "candidatesTokenCount": 60, "totalTokenCount": 180},
                }
                return httpx.Response(200, json=payload)

            # 2. OpenAI ChatGPT Responses API (`web_search`) & Chat Completions
            if "api.openai.com" in url:
                if url.endswith("/responses"):
                    assert {"type": "web_search"} in (body.get("tools") or [])
                    return httpx.Response(
                        200,
                        json={
                            "output": [
                                {"type": "web_search_call", "status": "completed"},
                                {
                                    "type": "message",
                                    "role": "assistant",
                                    "content": [
                                        {
                                            "type": "output_text",
                                            "text": sample_grounded_answer,
                                            "annotations": [
                                                {
                                                    "type": "url_citation",
                                                    "url": "https://www.cninfo.com.cn/new/disclosure/detail?id=202",
                                                    "title": "巨潮资讯网互动易",
                                                }
                                            ],
                                        }
                                    ],
                                },
                            ],
                            "usage": {"input_tokens": 150, "output_tokens": 80, "total_tokens": 230},
                        },
                    )
                return httpx.Response(
                    200,
                    json={
                        "choices": [{"message": {"content": '{"ok": true}'}}],
                        "usage": {"prompt_tokens": 50, "completion_tokens": 15, "total_tokens": 65},
                    },
                )

            # 3. Anthropic Claude Messages API (`web_search_20250305`)
            if "api.anthropic.com" in url:
                assert request.headers.get("x-api-key") == "sk-ant-test"
                tools = body.get("tools") or []
                has_ws = any(t.get("type") == "web_search_20250305" for t in tools)
                return httpx.Response(
                    200,
                    json={
                        "content": [
                            {
                                "type": "text",
                                "text": sample_grounded_answer if has_ws else '{"ok": true}',
                                "citations": (
                                    [{"url": "https://www.cninfo.com.cn/claude-ref", "title": "深交所互动易"}] if has_ws else []
                                ),
                            }
                        ],
                        "usage": {
                            "input_tokens": 140,
                            "output_tokens": 70,
                            "server_tool_use": {"web_search_requests": 2 if has_ws else 0},
                        },
                    },
                )

            # 4. DeepSeek official API (`deepseek_web_search`)
            if "api.deepseek.com" in url:
                has_ds_ws = any(t.get("type") == "deepseek_web_search" for t in (body.get("tools") or []))
                return httpx.Response(
                    200,
                    json={
                        "choices": [
                            {
                                "message": {
                                    "content": sample_grounded_answer if has_ds_ws else '{"ok": true}',
                                    "annotations": (
                                        [{"url_citation": {"url": "https://www.cninfo.com.cn/ds-ref", "title": "cninfo.com.cn"}}]
                                        if has_ds_ws
                                        else []
                                    ),
                                }
                            }
                        ],
                        "usage": {"prompt_tokens": 100, "completion_tokens": 50, "total_tokens": 150},
                    },
                )

            # 5. Alibaba DashScope Qwen (`enable_search` + `search_info.search_results`)
            if "dashscope.aliyuncs.com" in url:
                has_qs = bool(body.get("enable_search"))
                return httpx.Response(
                    200,
                    json={
                        "choices": [{"message": {"content": sample_grounded_answer if has_qs else '{"ok": true}'}}],
                        "search_info": (
                            {"search_results": [{"title": "互动易回复", "url": "https://www.cninfo.com.cn/qwen-ref", "site_name": "深交所"}]}
                            if has_qs
                            else {}
                        ),
                        "usage": {"prompt_tokens": 110, "completion_tokens": 55, "total_tokens": 165},
                    },
                )

            # 6. Volcengine Ark (`/api/v3/responses` `web_search` & `/api/v3/chat/completions`)
            if "ark.cn-beijing.volces.com" in url:
                if url.endswith("/responses"):
                    assert {"type": "web_search"} in (body.get("tools") or [])
                    return httpx.Response(
                        200,
                        json={
                            "output": [
                                {
                                    "type": "message",
                                    "role": "assistant",
                                    "content": [
                                        {
                                            "type": "output_text",
                                            "text": sample_grounded_answer,
                                            "annotations": [{"url": "https://www.cninfo.com.cn/ark-ref", "title": "cninfo.com.cn"}],
                                        }
                                    ],
                                }
                            ],
                            "usage": {"input_tokens": 130, "output_tokens": 60, "total_tokens": 190},
                        },
                    )
                return httpx.Response(
                    200,
                    json={
                        "choices": [{"message": {"content": '{"ok": true}'}}],
                        "usage": {"prompt_tokens": 45, "completion_tokens": 15, "total_tokens": 60},
                    },
                )

            # 7. Moonshot Kimi Formula API (`formulas/moonshot/web-search:latest/tools` -> `tool_calls` -> `fibers`)
            if "api.moonshot.cn" in url:
                if "/formulas/moonshot/web-search:latest/tools" in url:
                    return httpx.Response(
                        200,
                        json={
                            "tools": [
                                {
                                    "type": "function",
                                    "function": {"name": "web_search", "parameters": {"type": "object"}},
                                }
                            ]
                        },
                    )
                if "/formulas/moonshot/web-search:latest/fibers" in url:
                    return httpx.Response(
                        200,
                        json={
                            "status": "succeeded",
                            "context": {"output": "核实链接 https://www.cninfo.com.cn/kimi-ref 满产交付"},
                        },
                    )
                msgs = body.get("messages") or []
                has_tool_reply = any(m.get("role") == "tool" for m in msgs)
                if body.get("tools") and not has_tool_reply:
                    return httpx.Response(
                        200,
                        json={
                            "choices": [
                                {
                                    "finish_reason": "tool_calls",
                                    "message": {
                                        "role": "assistant",
                                        "content": "",
                                        "tool_calls": [
                                            {
                                                "id": "call_kimi_1",
                                                "type": "function",
                                                "function": {"name": "web_search", "arguments": '{"query": "歌尔股份 互动易"}'},
                                            }
                                        ],
                                    },
                                }
                            ],
                            "usage": {"prompt_tokens": 80, "completion_tokens": 20, "total_tokens": 100},
                        },
                    )
                return httpx.Response(
                    200,
                    json={
                        "choices": [{"message": {"content": sample_grounded_answer if has_tool_reply else '{"ok": true}'}}],
                        "usage": {"prompt_tokens": 90, "completion_tokens": 45, "total_tokens": 135},
                    },
                )

            # 8. Zhipu GLM BigModel v4 (`tools=[{"type": "web_search", ...}]` + `web_search` response array)
            if "open.bigmodel.cn" in url:
                has_glm_ws = any(t.get("type") == "web_search" for t in (body.get("tools") or []))
                return httpx.Response(
                    200,
                    json={
                        "choices": [{"message": {"content": sample_grounded_answer if has_glm_ws else '{"ok": true}'}}],
                        "web_search": (
                            [{"title": "互动易产线确认", "link": "https://www.cninfo.com.cn/glm-ref", "media": "深交所互动易"}]
                            if has_glm_ws
                            else []
                        ),
                        "usage": {"prompt_tokens": 115, "completion_tokens": 58, "total_tokens": 173},
                    },
                )

            return httpx.Response(404, text=f"Unhandled mock URL: {url}")

    real_async_client = httpx.AsyncClient
    mock_transport = _MockTransport()

    def _patched_async_client(*args, **kwargs):
        kwargs.pop("proxy", None)
        kwargs["transport"] = mock_transport
        return real_async_client(*args, **kwargs)

    monkeypatch.setattr(cli_mod.httpx, "AsyncClient", _patched_async_client)

    provider_test_Matrix = [
        ("gemini", {"gemini_api_key": "AIza-test"}, "cninfo.com.cn"),
        ("chatgpt", {"chatgpt_api_key": "sk-openai-test"}, "/new/disclosure/detail?id=202"),
        ("claude", {"claude_api_key": "sk-ant-test"}, "/claude-ref"),
        ("deepseek", {"deepseek_api_key": "sk-ds-test"}, "/ds-ref"),
        ("qwen", {"qwen_api_key": "sk-qwen-test"}, "/qwen-ref"),
        ("volcengine", {"volcengine_api_key": "ark-test-key"}, "/ark-ref"),
        ("kimi", {"kimi_api_key": "sk-kimi-test"}, "/kimi-ref"),
        ("glm", {"glm_api_key": "glm-test-key"}, "/glm-ref"),
    ]

    async def _exercise_all() -> None:
        for pid, key_dict, expected_url_fragment in provider_test_Matrix:
            settings = {
                "compute_mode": "byok",
                "reasoning_provider": pid,
                "cleaning_provider": pid,
                "search_provider": "native_search",
                **key_dict,
            }
            r_cli, c_cli, s_cli = build_clients_from_settings(settings)
            assert isinstance(s_cli, GeminiSearchClient)
            assert s_cli.provider_id == pid
            assert s_cli.enabled is True

            # 1) Main reasoning JSON generation
            r_out = await r_cli.generate("系统", "请返回JSON", use_google_search=False, json_mode=True)
            assert extract_json_object(r_out.text) == {"ok": True}

            # 2) Fast cleaning JSON chat
            c_out = await c_cli.chat("系统", "请返回JSON", json_mode=True)
            assert extract_json_object(c_out.text) == {"ok": True}

            # 3) Full 3-way parallel Round-1 grounded web research + real URL citation backfill!
            r1 = await s_cli.research_stock_round1("歌尔股份", "002241", industry="消费电子")
            assert r1["calls"] >= 3
            assert len(r1["items"]) == 3
            assert all(expected_url_fragment in it["url"] for it in r1["items"]), (
                f"Provider {pid} failed URL citation backfill: {r1['items']}"
            )

            # 4) Search connectivity ping
            ping = await s_cli.ping()
            assert ping["ok"] is True, f"Provider {pid} ping failed: {ping}"

    asyncio.run(_exercise_all())
