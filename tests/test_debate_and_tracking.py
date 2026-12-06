"""End-to-end tests for 2-round 3-agent debate, blind-test isolation, mid-week tracking, and weekend review."""

from __future__ import annotations

import asyncio
import json
from pathlib import Path
from typing import Any

from fastapi.testclient import TestClient

from src.app.server import create_app
from src.db import Database
from src.debate.engine import get_prediction_detail, list_predictions, run_weekly_debate
from src.llm.clients import BochaSearchClient, DeepSeekClient, GeminiClient, LLMResponse
from src.tracking.midweek import run_midweek_light_check, run_midweek_revision
from src.tracking.review import get_review_scoreboard, run_weekly_review


class MockDeepSeek(DeepSeekClient):
    def __init__(self) -> None:
        super().__init__(api_key="mock-ds")
        self.prompts: list[str] = []

    async def chat(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
        self.prompts.append(user_prompt)
        if "周中轻量巡检" in system_prompt:
            payload = {
                "severity": "WARNING",
                "trigger_hit": True,
                "recommend_revision": True,
                "summary": "现价跌破预设支撑位且出现减持公告，建议触发深度修正。",
                "matched_events": ["跌破支撑位 1480.0", "大股东减持计划"],
            }
        elif "中立争议事实核查员" in system_prompt:
            payload = {
                "overall_verification": "经交叉核验，贵州茅台近5日资金回流数据属实，但上方1550元套牢盘同样客观存在。",
                "dispute_verifications": [
                    {
                        "topic": "量能与抛压",
                        "verified_facts": "一手行情显示现价1513元，近5日温和放量但尚未突破1550压力区。",
                        "bull_claim_status": "部分成立",
                        "bear_claim_status": "支持",
                        "unverified_gaps": "",
                    }
                ],
            }
        else:
            payload = {
                "stock_snapshot": "贵州茅台现价 1513 元，短期多头排列，获利盘 62%。",
                "market_mood": "大A短线情绪温和，板块轮动偏消费。",
                "hard_facts": [
                    {"id": "E1", "tag": "一手数据", "date": "2026-12-06", "summary": "最新价 1513 元", "source_ref": "Q1"}
                ],
                "risk_red_flags": [],
                "missing_data_notes": [],
            }
        return LLMResponse(text=json.dumps(payload, ensure_ascii=False), provider="deepseek", model="deepseek-chat", total_tokens=420)


class MockGemini(GeminiClient):
    def __init__(self) -> None:
        super().__init__(api_key="mock-gm", model="gemini-4-carbon")
        self.blind_prompts: list[tuple[str, str]] = []
        self.google_search_flags: list[bool] = []

    async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
        self.google_search_flags.append(bool(kwargs.get("use_google_search", False)))
        if "个人仓位风控顾问" not in system_prompt and "复盘教练" not in system_prompt:
            self.blind_prompts.append((system_prompt[:40], user_prompt))

        if "多方研究员" in system_prompt and "第1轮" in system_prompt:
            payload = {
                "stance_strength": 7,
                "core_thesis": "估值低位叠加资金回流，下周有望企稳上行",
                "points": [{"title": "主力连续回流", "reasoning": "近5日净流入明显", "evidence_refs": ["E1"], "confidence": 78}],
                "weak_link": "成交量尚未明显放大",
                "search_highlights": ["2026-12-05 渠道批价企稳"],
            }
            sources = [{"title": "渠道调研", "url": "https://example.com/bull"}]
        elif "空方风控官" in system_prompt and "第1轮" in system_prompt:
            payload = {
                "stance_strength": 6,
                "core_thesis": "消费复苏斜率偏慢，上方套牢盘压制反弹高度",
                "points": [{"title": "上方筹码压制", "reasoning": "1550上方套牢盘密集", "evidence_refs": ["E1"], "confidence": 70}],
                "weak_link": "高股息底部承接较强",
                "search_highlights": ["2026-12-05 机构下调板块增速预期"],
            }
            sources = [{"title": "反共识风控", "url": "https://example.com/bear"}]
        elif "第1轮审理" in system_prompt:
            payload = {
                "preliminary_observation": "多方看资金回流，空方看上方套牢盘压制，核心在于量能能否突破。",
                "consensus_facts": ["现价位于1513元附近"],
                "key_disputes": [{"topic": "量能与抛压", "bull_claim": "资金回流", "bear_claim": "解套盘压制", "why_it_matters": "决定突破成败"}],
                "questions_for_bull": ["若缩量如何消化1550压力？"],
                "questions_for_bear": ["若大盘放量普涨空方逻辑如何失效？"],
                "followup_queries": ["贵州茅台 批价 动销", "贵州茅台 渠道 库存"],
                "evidence_audit": "双方均引用了有效证据。",
            }
            sources = []
        elif "第2轮交叉质证" in system_prompt:
            payload = {
                "rebuttals": [{"target_opponent_point": "核心分歧", "counter_argument": "正面回应", "evidence_refs": ["E1"]}],
                "answers_to_judge": [{"question": "裁判问题", "answer": "补充举证"}],
                "concessions": ["承认短期波动风险"],
                "updated_confidence": 72,
                "closing_statement": "维持己方核心判断。",
            }
            sources = []
        elif "最终盲测裁决" in system_prompt:
            payload = {
                "lights_rating": "小吃一口",
                "expected_direction": "UP",
                "expected_low_pct": 1.0,
                "expected_high_pct": 4.5,
                "confidence": 74,
                "support_price": 1480.0,
                "resistance_price": 1565.0,
                "invalidation_triggers": ["放量跌破1480元", "突发负面政策或减持"],
                "bull_score_r2": 80,
                "bear_score_r2": 72,
                "winning_side": "BULL",
                "verdict_summary": "资金回流叠加估值托底，下周震荡偏强，小幅吃肉概率较大。",
                "detailed_rationale": "综合两轮辩论，多方证据更扎实，但仍需关注1565元压力区。",
                "key_watch_dates": ["周三社融数据"],
            }
            sources = []
        elif "个人仓位风控顾问" in system_prompt:
            payload = {
                "position_status": "当前持仓小幅浮盈，具备一定安全垫。",
                "action_summary": "依托1480支撑持有，冲高至1565附近分批止盈。",
                "if_breakout_resistance": "放量站稳1565可保留底仓博弈主升。",
                "if_break_support": "跌破1480且反抽无力建议减仓风控。",
                "if_sideways": "可在1490-1550区间轻仓做T。",
                "risk_control_line": "1480元作为本周止盈/风控观察线。",
            }
            sources = []
        elif "深度修正裁决" in system_prompt:
            payload = {
                "revision_reason": "突发减持且放量跌破1480支撑，下调评级为关灯预警。",
                "v1_audit": "v1低估了突发减持抛压。",
                "lights_rating": "关灯预警",
                "expected_direction": "DOWN",
                "expected_low_pct": -5.0,
                "expected_high_pct": -1.5,
                "confidence": 81,
                "support_price": 1420.0,
                "resistance_price": 1485.0,
                "invalidation_triggers": ["放量反包站回1490元"],
                "verdict_summary": "支撑失守+利空发酵，修正为防御避险。",
                "detailed_rationale": "原看多逻辑已证伪，本周剩余交易日以控回撤为主。",
            }
            sources = [{"title": "公告核实", "url": "https://example.com/rev"}]
        else:
            # Weekly review
            payload = {
                "bull_score": 45,
                "bear_score": 88,
                "judge_score": 82,
                "review_markdown": "### 一、实盘对照\n周中及时修正避免了大幅回撤。",
                "lessons": [
                    {"lesson": "放量跌破预设支撑并伴随减持公告时应果断降级", "category": "风险控制", "scope": "STOCK"},
                    {"lesson": "高位缩量反弹需重点防范上方套牢盘抛压", "category": "资金筹码", "scope": "GLOBAL"},
                ],
            }
            sources = []

        return LLMResponse(
            text=json.dumps(payload, ensure_ascii=False),
            provider="gemini",
            model="gemini-4-carbon",
            total_tokens=1100,
            grounding_sources=sources,
        )


def _mock_packet() -> dict[str, Any]:
    return {
        "symbol": "600519",
        "market": "sh",
        "name": "贵州茅台",
        "as_of": "2026-12-06T02:00:00",
        "quote": {"price": 1513.0, "change_pct": 1.2, "turnover_pct": 0.4},
        "technicals": {"status": "ok", "last_close": 1513.0},
        "chips": {"status": "ok", "profit_ratio_pct": 62.0},
        "sources_status": {"tencent_quote": "ok", "tencent_kline": "ok"},
        "ok_source_count": 2,
        "total_source_count": 2,
        "evidence_items": [{"id": "Q1", "category": "一手行情", "source": "tencent", "date": "2026-12-06", "text": "现价1513元"}],
    }


def test_full_debate_tracking_revision_and_review_loop(tmp_path: Path) -> None:
    app = create_app(db_path=tmp_path / "loop.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db

    # Add stock with distinctive personal holding cost (1388.88) so we can verify blind-test isolation!
    assert (
        client.post(
            "/api/watchlist",
            json={"symbol": "600519", "name": "贵州茅台", "initial_shares": 200, "initial_cost": 1388.88},
        ).status_code
        == 201
    )

    mock_gm = MockGemini()
    mock_ds = MockDeepSeek()
    mock_bocha = BochaSearchClient("")
    steps_seen: list[str] = []

    async def on_prog(step: str, msg: str, data: Any) -> None:
        steps_seen.append(step)

    # 1. Run full 2-round 3-agent debate
    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            on_progress=on_prog,
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v1["version"] == 1
    assert v1["lights_rating"] == "小吃一口"
    assert v1["support_price"] == 1480.0
    assert v1["position_advice"]["position_snapshot"]["shares"] == 200.0
    assert "done" in steps_seen

    # CRITICAL INVARIANT: Verify user's personal cost (1388.88) NEVER leaked into blind Bull/Bear/Judge prompts!
    assert len(mock_gm.blind_prompts) == 6  # bull_r1, bear_r1, judge_r1, bull_r2, bear_r2, judge_r2
    for stage_tag, prompt_text in mock_gm.blind_prompts:
        assert "1388.88" not in prompt_text, f"Position cost leaked into blind stage: {stage_tag}"

    # 2. Mid-week Tier 1 lightweight check (DeepSeek)
    chk = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=mock_ds,
            live_quote_override={"price": 1470.0, "change_pct": -2.8},
            skip_external_fetch=True,
        )
    )
    assert chk["severity"] == "WARNING"
    assert chk["trigger_hit"] is True
    assert chk["recommend_revision"] is True

    # 3. Mid-week Tier 2 deep revision (creates v2 while keeping v1 intact!)
    v2 = asyncio.run(
        run_midweek_revision(
            db=db,
            prediction_id=v1["id"],
            user_note="跌破支撑+突发减持",
            check_id=chk["id"],
            gemini_client=mock_gm,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v2["version"] == 2
    assert v2["parent_id"] == v1["id"]
    assert v2["lights_rating"] == "关灯预警"
    # v1 remains untouched
    v1_reloaded = get_prediction_detail(db, v1["id"])
    assert v1_reloaded["lights_rating"] == "小吃一口"
    preds_list = list_predictions(db, symbol="600519")
    assert len(preds_list) == 2
    assert all(p.get("verdict_summary") for p in preds_list)
    assert all(isinstance(p.get("invalidation_triggers"), list) and len(p["invalidation_triggers"]) > 0 for p in preds_list)

    # 4. Weekend objective review & memory loop
    review = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2["id"],
            actual_override={
                "actual_open": 1510.0,
                "actual_close": 1455.0,
                "actual_high": 1520.0,
                "actual_low": 1448.0,
                "actual_pct": -3.83,
            },
            gemini_client=mock_gm,
        )
    )
    assert review["direction_hit"] is True
    assert review["range_hit"] is True
    assert len(review["lessons"]) == 2

    # 5. Verify per-stock & global scoreboard + memory management endpoints
    sb = client.get("/api/reviews/scoreboard?symbol=600519").json()
    assert sb["stats"]["total_reviews"] == 1
    assert sb["stats"]["direction_hit_rate_pct"] == 100.0
    assert len(sb["memories"]) == 2

    sb_other = client.get("/api/reviews/scoreboard?symbol=000001").json()
    assert sb_other["stats"]["total_reviews"] == 0
    assert len(sb_other["memories"]) == 1  # only the GLOBAL memory applies to 000001

    mem_id = sb["memories"][0]["id"]
    assert client.patch(f"/api/memories/{mem_id}", json={"active": False}).status_code == 200
    assert client.delete(f"/api/memories/{mem_id}").status_code == 200
    assert len(client.get("/api/reviews/scoreboard").json()["memories"]) == 1


def test_deep_web_research_6_plus_2_and_dedupe(tmp_path: Path) -> None:
    class MockBocha(BochaSearchClient):
        def __init__(self) -> None:
            super().__init__(api_key="mock-bocha")
            self.queries: list[str] = []

        async def search(self, query: str, count: int = 6, freshness: str = "oneWeek", timeout: float = 12.0):
            self.queries.append(query)
            idx = len(self.queries)
            return [
                # Unrelated-stock noise MUST be filtered out by relevance gate!
                {"title": "大位科技主力资金净买入1.11亿元", "snippet": "与当前标的完全无关的杂讯文章", "url": f"https://noise.example.com/{idx}", "date": "2026-12-06", "site": "杂讯网"},
                # Duplicate URL across calls to verify deduplication works
                {"title": "贵州茅台重复转发文章标题测试", "snippet": "同一条贵州茅台新闻被多次转发", "url": "https://dup.example.com/same", "date": "2026-12-05", "site": "财经A"},
                {"title": f"独特线索_{idx}_{query[:10]}", "snippet": f"贵州茅台第{idx}次搜索独有干货", "url": f"https://u.example.com/{idx}", "date": "2026-12-06", "site": "财经B"},
            ]

    app = create_app(db_path=tmp_path / "deep.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台", "industry": "白酒"})

    mock_ds = MockDeepSeek()
    mock_gm = MockGemini()
    mock_bocha = MockBocha()

    pred = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            custom_focus="批价与动销",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )

    # 4 Round-1 incremental dimensions + 2 Round-2 dispute follow-ups = 6 searches total
    assert len(mock_bocha.queries) == 6
    assert pred["token_usage"]["search"]["calls"] == 6
    # Judge R1's concise followup_queries were used for Round-2 searches
    assert mock_bocha.queries[4] == "贵州茅台 批价 动销"
    assert mock_bocha.queries[5] == "贵州茅台 渠道 库存"
    # When Bocha is enabled, Gemini does NOT run redundant unfiltered Google Search
    assert all(flag is False for flag in mock_gm.google_search_flags)

    # Neutral shared web items (2 dims: 互动易回复 + 行业政策动态) reached DeepSeek fact sheet cleaner
    assert "独特线索_3_" in mock_ds.prompts[0]
    assert "独特线索_4_" in mock_ds.prompts[0]
    # Unrelated-stock noise ("大位科技") was strictly filtered out!
    assert "大位科技" not in mock_ds.prompts[0]
    assert all("大位科技" not in (s.get("title") or "") for s in (pred["judge_r1"].get("followup_web_sources") or []))
    # Duplicate URL only appears once across all web extracts
    assert mock_ds.prompts[0].count("https://dup.example.com/same") <= 1

    # Step 4.6 DeepSeek neutral dispute fact-checker ran with full raw evidence index and persisted into judge_r1
    assert len(mock_ds.prompts) >= 2
    assert "原始编号证据全量索引" in mock_ds.prompts[1]
    assert "[Q1]" in mock_ds.prompts[1]
    fc = pred["judge_r1"].get("dispute_fact_check") or {}
    assert len(fc.get("dispute_verifications") or []) == 1
    assert fc["dispute_verifications"][0]["bear_claim_status"] == "支持"

    # Round-2 follow-up evidence + neutral fact-check injected into Round-2 prompts & Judge R2
    assert len(pred["judge_r1"].get("followup_web_sources") or []) == 2
    assert sum(1 for _, u in mock_gm.blind_prompts if "第2轮针对裁判争议焦点的追加查证资料" in u) == 2
    assert sum(1 for _, u in mock_gm.blind_prompts if "中立争议事实核查结论" in u) == 3
    assert any("第2轮针对争议焦点的追加核查证据" in u for _, u in mock_gm.blind_prompts)


def test_extract_json_object_handles_ds_safety_and_think_tags() -> None:
    from src.llm.clients import extract_json_object

    noisy = '<think>内部推理 {不应该匹配}</think>\n```json\n{"ok": true, "items": [1, 2,],}\n```\n<ds_safety>[用户未成年]否\n[判定]{安全}</ds_safety>'
    parsed = extract_json_object(noisy)
    assert parsed["ok"] is True
    assert parsed["items"] == [1, 2]


def test_gemini_client_filters_thought_parts_and_retries_429(monkeypatch) -> None:
    import httpx
    from src.llm import clients as llm_clients

    calls = {"n": 0}

    async def fake_post_with_retry(url, **kwargs):
        calls["n"] += 1
        return httpx.Response(
            200,
            json={
                "candidates": [
                    {
                        "content": {
                            "parts": [
                                {"thought": True, "text": "内部思考 {无效json"},
                                {"text": '{"lights_rating": "震荡磨人"}'},
                            ]
                        }
                    }
                ],
                "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 5, "totalTokenCount": 15},
            },
        )

    monkeypatch.setattr(llm_clients, "_post_with_retry", fake_post_with_retry)
    gm = llm_clients.GeminiClient(api_key="test-key", model="gemini-4-carbon")
    resp = asyncio.run(gm.generate(system_prompt="sys", user_prompt="usr"))
    assert calls["n"] == 1
    assert resp.text == '{"lights_rating": "震荡磨人"}'


def test_debate_run_logs_persistence_and_api(tmp_path: Path) -> None:
    from src.debate.engine import append_debate_run_log, create_debate_run, finish_debate_run

    app = create_app(db_path=tmp_path / "runs.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "002414", "name": "高德红外"})

    run_id = create_debate_run(db, "002414", custom_focus="订单进展")
    pct, label = append_debate_run_log(db, run_id, "round1_research", "首轮多空调研中...")
    assert pct == 54 and label == "首轮多空调研"

    finish_debate_run(
        db,
        run_id,
        status="FAILED",
        error_message="RuntimeError: 429 rate limit",
        error_traceback="Traceback...",
    )

    list_res = client.get("/api/debate/runs?symbol=002414")
    assert list_res.status_code == 200
    items = list_res.json()["items"]
    assert len(items) == 1
    assert items[0]["status"] == "FAILED"
    assert items[0]["progress_pct"] == 54
    assert len(items[0]["logs"]) == 3

    detail_res = client.get(f"/api/debate/runs/{run_id}")
    assert detail_res.status_code == 200
    assert "429 rate limit" in detail_res.json()["run"]["error_message"]

    md_run = client.get(f"/api/debate/runs/{run_id}/export.md")
    assert md_run.status_code == 200
    assert "高德红外 (002414) 推演运行日志" in md_run.text
    assert "429 rate limit" in md_run.text
    assert "Traceback..." in md_run.text

    assert client.delete(f"/api/debate/runs/{run_id}").status_code == 200
    assert client.get("/api/debate/runs?symbol=002414").json()["items"] == []


def test_export_full_prediction_markdown_includes_packet_to_logs(tmp_path: Path) -> None:
    from src.debate.engine import append_debate_run_log, create_debate_run, finish_debate_run

    app = create_app(db_path=tmp_path / "export.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台", "initial_shares": 100, "initial_cost": 1450.0})

    run_id = create_debate_run(db, "600519", custom_focus="批价与量能")
    append_debate_run_log(db, run_id, "fact_sheet", "DeepSeek 清洗完成")
    pred = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            custom_focus="批价与量能",
            gemini_client=MockGemini(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=_mock_packet(),
        )
    )
    finish_debate_run(db, run_id, status="COMPLETED", prediction_id=pred["id"])

    resp = client.get(f"/api/predictions/{pred['id']}/export.md")
    assert resp.status_code == 200
    assert "text/markdown" in resp.headers["content-type"]
    assert resp.headers.get("x-export-filename")
    md = resp.text
    assert "# 贵州茅台 (600519) 周度行情推演全过程报告" in md
    assert "## 一、终审裁决与持仓应对预案" in md
    assert "## 二、原始资料包与事实清洗" in md
    assert "DeepSeek 清洗后《中立事实资料包》" in md
    assert "源编号一手证据" in md
    assert "## 三、第 1 轮：多空独立调研" in md
    assert "## 四、裁判一审质证与第 2 轮定向查证" in md
    assert "## 五、第 2 轮：交叉反驳与结辩" in md
    assert "## 七、完整运行日志与 Token 消耗明细" in md
    assert "DeepSeek 清洗完成" in md
    assert "模型调用 Token 明细" in md




