"""End-to-end FastAPI tests for Stage 1 desktop backend."""

from pathlib import Path

from fastapi.testclient import TestClient

from src.app.server import create_app


def _make_client(tmp_path: Path) -> TestClient:
    app = create_app(db_path=tmp_path / "test.db", enable_live_quotes=False)
    return TestClient(app)


def test_watchlist_and_trades_lifecycle(tmp_path: Path) -> None:
    client = _make_client(tmp_path)

    # Health check
    assert client.get("/api/health").status_code == 200

    # Add stock with initial position
    res = client.post(
        "/api/watchlist",
        json={
            "symbol": "600519",
            "name": "贵州茅台",
            "initial_shares": 100,
            "initial_cost": 1500.0,
            "note": "核心底仓",
        },
    )
    assert res.status_code == 201
    assert res.json()["market"] == "sh"

    # Duplicate rejected
    dup = client.post("/api/watchlist", json={"symbol": "SH600519", "name": "贵州茅台"})
    assert dup.status_code == 409

    # Record a quick BUY trade (auto fee)
    buy_res = client.post(
        "/api/trades",
        json={
            "symbol": "600519",
            "trade_type": "BUY",
            "trade_date": "2026-12-06",
            "shares": 100,
            "price": 1600.0,
        },
    )
    assert buy_res.status_code == 201
    buy_body = buy_res.json()
    assert buy_body["fee"] > 0
    assert buy_body["position"]["shares"] == 200.0

    # Oversell rejected
    bad_sell = client.post(
        "/api/trades",
        json={
            "symbol": "600519",
            "trade_type": "SELL",
            "trade_date": "2026-12-06",
            "shares": 300,
            "price": 1700.0,
        },
    )
    assert bad_sell.status_code == 400

    # Valid partial SELL
    sell_res = client.post(
        "/api/trades",
        json={
            "symbol": "600519",
            "trade_type": "SELL",
            "trade_date": "2026-12-06",
            "shares": 100,
            "price": 1700.0,
        },
    )
    assert sell_res.status_code == 201
    assert sell_res.json()["position"]["shares"] == 100.0
    assert sell_res.json()["position"]["realized_pnl"] > 0

    # History endpoint
    hist = client.get("/api/trades/600519")
    assert hist.status_code == 200
    assert len(hist.json()["trades"]) == 3

    # Removing stock from watchlist MUST preserve local trades & prediction history
    del_res = client.delete("/api/watchlist/600519")
    assert del_res.status_code == 200
    wl = client.get("/api/watchlist?refresh_quotes=false").json()
    assert wl["summary"]["stock_count"] == 0

    preserved = client.get("/api/trades/600519")
    assert preserved.status_code == 200
    assert len(preserved.json()["trades"]) == 3

    # Re-adding stock restores full existing position automatically
    readd = client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台"})
    assert readd.status_code == 201
    wl2 = client.get("/api/watchlist?refresh_quotes=false").json()
    assert wl2["items"][0]["position"]["shares"] == 100.0


def test_settings_masking_and_preservation(tmp_path: Path) -> None:
    client = _make_client(tmp_path)

    save = client.put(
        "/api/settings",
        json={
            "values": {
                "gemini_api_key": "AIzaSySecretKey1234567890",
                "deepseek_api_key": "sk-deepseek-9876543210",
                "gemini_proxy": "http://127.0.0.1:7890",
            }
        },
    )
    assert save.status_code == 200
    settings = save.json()["settings"]
    assert settings["has_gemini_api_key"] is True
    assert settings["gemini_api_key"] == "AIza****7890"
    assert settings["deepseek_api_key"] == "sk-d****3210"

    # Submitting masked placeholder must NOT overwrite real key in DB
    save2 = client.put(
        "/api/settings",
        json={
            "values": {
                "gemini_api_key": "AIza****7890",
                "gemini_model": "gemini-4-carbon",
            }
        },
    )
    assert save2.status_code == 200
    raw = client.app.state.db.get_all_settings()
    assert raw["gemini_api_key"] == "AIzaSySecretKey1234567890"
    assert raw["gemini_model"] == "gemini-4-carbon"


def test_kline_endpoint_validation(tmp_path: Path) -> None:
    client = _make_client(tmp_path)

    for period in ("day", "week", "month"):
        for adjust in ("qfq", "hfq", "none"):
            r = client.get(f"/api/stocks/002414/kline?period={period}&adjust={adjust}&count=1200")
            assert r.status_code == 200
            body = r.json()
            assert body["symbol"] == "002414"
            assert body["period"] == period
            assert body["adjust"] == adjust
            assert isinstance(body["bars"], list)

    assert client.get("/api/stocks/002414/kline?period=invalid").status_code == 400
    assert client.get("/api/stocks/002414/kline?adjust=bad").status_code == 400


def test_kline_turnover_parsing_and_enrichment() -> None:
    from src.data.kline import enrich_bars_turnover, parse_em_kline_rows

    rows = ["2026-12-04,11.07,10.73,11.15,10.71,727500,790000000.0,3.93,-4.03,-0.45,1.72"]
    parsed = parse_em_kline_rows(rows)
    assert len(parsed) == 1
    assert parsed[0]["turnover_pct"] == 1.72
    assert parsed[0]["change_pct"] == -4.03

    fallback_bars = [{"date": "2026-12-04", "open": 10.0, "close": 10.0, "high": 10.5, "low": 9.8, "volume": 100000.0}]
    enrich_bars_turnover(fallback_bars, circ_mv_yi=100.0, ref_price=10.0)
    # 100,000 lots = 10,000,000 shares; circ_shares = 100e8 / 10 = 1e9 => 1.00%
    assert fallback_bars[0]["turnover_pct"] == 1.0


def test_intraday_endpoint_and_parsers(tmp_path: Path) -> None:
    from src.data.kline import parse_em_5m_rows, parse_em_trends_rows, parse_sina_5m_rows, parse_tx_intraday_days

    client = _make_client(tmp_path)
    r = client.get("/api/stocks/002414/intraday?days=20")
    assert r.status_code == 200
    body = r.json()
    assert body["symbol"] == "002414"
    assert isinstance(body["points_1m"], list)
    assert isinstance(body["points_5m"], list)
    assert client.get("/api/stocks/002414/intraday?days=35").status_code == 422

    em_pts = parse_em_trends_rows(
        [
            "2026-12-03 15:00,11.15,11.18,11.19,11.14,2000,2236000.00,11.050",
            "2026-12-04 09:30,0.00,11.07,11.07,11.07,7775,8606925.00,11.070",
            "2026-12-04 15:00,10.74,10.73,10.74,10.73,5300,5686900.00,10.906",
        ],
        latest_pre_close=11.18,
    )
    assert len(em_pts) == 3
    assert em_pts[1]["prev_close"] == 11.18
    assert em_pts[2]["avg_price"] == 10.906

    tx_pts = parse_tx_intraday_days(
        [
            {"date": "20261204", "prec": "11.18", "data": ["0930 11.07 100 110700.00", "0931 11.10 250 277200.00"]},
            {"date": "20261203", "prec": "10.70", "data": ["0930 10.80 50 54000.00"]},
        ]
    )
    assert len(tx_pts) == 3
    assert tx_pts[0]["date"] == "2026-12-03"
    assert tx_pts[1]["date"] == "2026-12-04"
    assert tx_pts[2]["volume"] == 150.0
    assert tx_pts[2]["prev_close"] == 11.18

    # STAR Market (688xxx): Tencent reports cum_vol in SHARES rather than LOTS;
    # parser must auto-calibrate VWAP avg_price and normalize volume to LOTS, and skip >15:00 fixed-price ticks.
    star_pts = parse_tx_intraday_days(
        [
            {
                "date": "20261204",
                "prec": "16.76",
                "data": [
                    "0930 15.85 30034 476039.00",
                    "0931 15.73 131657 2080928.00",
                    "1505 16.09 150000 2376000.00",
                ],
            }
        ]
    )
    assert len(star_pts) == 2
    assert 15.8 <= star_pts[0]["avg_price"] <= 15.9
    assert 15.7 <= star_pts[1]["avg_price"] <= 15.9
    assert star_pts[0]["volume"] == 300.34
    assert star_pts[1]["volume"] == 1016.23

    em5 = parse_em_5m_rows(
        [
            "2026-12-03 15:00,11.15,11.18,11.19,11.14,2000,2236000.00",
            "2026-12-04 09:35,11.07,11.00,11.10,10.98,1000,1100000.00",
            "2026-12-04 09:40,11.00,11.20,11.22,10.99,1000,1120000.00",
        ],
        max_days=20,
    )
    assert len(em5) == 3
    assert em5[1]["prev_close"] == 11.18
    assert em5[2]["avg_price"] == 11.1  # (1100000 + 1120000) / (2000 * 100)

    sina5 = parse_sina_5m_rows(
        [
            {"day": "2026-12-03 15:00:00", "open": "11.15", "high": "11.19", "low": "11.14", "close": "11.18", "volume": "200000"},
            {"day": "2026-12-04 09:35:00", "open": "11.07", "high": "11.10", "low": "10.98", "close": "11.00", "volume": "100000"},
        ],
        max_days=20,
    )
    assert len(sina5) == 2
    assert sina5[1]["volume"] == 1000.0
    assert sina5[1]["prev_close"] == 11.18


def test_multi_provider_client_factory() -> None:
    from src.llm.clients import (
        BochaSearchClient,
        GeminiClient,
        OpenAICompatReasoningClient,
        SerperSearchClient,
        TavilySearchClient,
        build_clients_from_settings,
    )

    r1, _, s1 = build_clients_from_settings({"reasoning_provider": "gemini", "gemini_model": "gemini-4-neon", "search_provider": "bocha"})
    assert isinstance(r1, GeminiClient)
    assert r1.model == "gemini-4-neon"
    assert isinstance(s1, BochaSearchClient)

    r2, _, s2 = build_clients_from_settings(
        {
            "reasoning_provider": "openai_compat",
            "reasoning_api_key": "sk-test",
            "reasoning_model": "gpt-4o",
            "search_provider": "tavily",
            "search_api_key": "tvly-test",
        }
    )
    assert isinstance(r2, OpenAICompatReasoningClient)
    assert r2.model == "gpt-4o"
    assert isinstance(s2, TavilySearchClient)
    assert s2.enabled is True

    _, _, s3 = build_clients_from_settings({"search_provider": "serper", "search_api_key": "serper-key"})
    assert isinstance(s3, SerperSearchClient)
    assert s3.enabled is True


def test_verify_and_save_blocks_on_failure_and_saves_on_success(tmp_path: Path, monkeypatch) -> None:
    from src.llm.clients import LLMResponse

    client = _make_client(tmp_path)

    # 1. Missing API keys -> fails verification and must NOT persist invalid model change
    r_fail = client.post(
        "/api/settings/verify-and-save",
        json={"values": {"gemini_model": "gemini-3.8-flash", "gemini_api_key": "", "deepseek_api_key": ""}},
    )
    assert r_fail.status_code == 200
    body_fail = r_fail.json()
    assert body_fail["ok"] is False
    assert body_fail["saved"] is False
    assert body_fail["results"]["gemini"]["ok"] is False
    assert client.app.state.db.get_all_settings()["gemini_model"] == "gemini-4-carbon"

    # 2. All mocked clients succeed -> persists settings and returns saved=True
    class _FakeReasoning:
        api_key = "fake-g"
        model = "gemini-3.8-flash"

        async def generate(self, **kwargs):
            return LLMResponse(text="OK", provider="gemini", model=self.model)

    class _FakeCleaning:
        api_key = "fake-d"
        model = "deepseek-chat"

        async def chat(self, **kwargs):
            return LLMResponse(text="OK", provider="deepseek", model=self.model)

    class _FakeSearch:
        enabled = False

        async def search(self, *args, **kwargs):
            return []

    monkeypatch.setattr("src.app.server.build_clients_from_settings", lambda _s: (_FakeReasoning(), _FakeCleaning(), _FakeSearch()))
    r_ok = client.post(
        "/api/settings/verify-and-save",
        json={"values": {"gemini_model": "gemini-3.8-flash", "gemini_api_key": "AIzaRealKey12345", "deepseek_api_key": "sk-real12345"}},
    )
    assert r_ok.status_code == 200
    body_ok = r_ok.json()
    assert body_ok["ok"] is True
    assert body_ok["saved"] is True
    assert client.app.state.db.get_all_settings()["gemini_model"] == "gemini-3.8-flash"


def test_usage_summary_and_pricing_calculation(tmp_path: Path) -> None:
    import json

    client = _make_client(tmp_path)
    r0 = client.get("/api/usage/summary")
    assert r0.status_code == 200
    assert r0.json()["run_count"] == 0
    assert r0.json()["latest"]["total_cost_cny"] == 0.0

    # Insert a sample prediction with Gemini, DeepSeek & Bocha usage
    usage_payload = {
        "total_tokens": 15000,
        "search": {"calls": 2, "provider": "bocha"},
        "calls": [
            {"stage": "fact_sheet", "provider": "deepseek", "model": "deepseek-chat", "prompt_tokens": 4000, "completion_tokens": 1000, "total_tokens": 5000},
            {"stage": "bull_r1", "provider": "gemini", "model": "gemini-3.8-flash", "prompt_tokens": 6000, "completion_tokens": 4000, "total_tokens": 10000},
        ],
    }
    client.post("/api/watchlist", json={"symbol": "002414", "name": "高德红外"})
    with client.app.state.db.connect() as conn:
        conn.execute(
            """
            INSERT INTO predictions (symbol, week_label, version, token_usage_json, created_at)
            VALUES ('002414', '2026-W50', 1, ?, '2026-12-06T18:40:00')
            """,
            (json.dumps(usage_payload, ensure_ascii=False),),
        )

    r1 = client.get("/api/usage/summary")
    assert r1.status_code == 200
    body = r1.json()
    assert body["run_count"] == 1
    assert body["latest"]["gemini"]["total_tokens"] == 10000
    assert body["latest"]["gemini"]["cost_cny"] > 0
    assert body["latest"]["deepseek"]["total_tokens"] == 5000
    assert body["latest"]["deepseek"]["cost_cny"] > 0
    assert body["latest"]["search"]["calls"] == 2
    assert body["latest"]["search"]["cost_cny"] == 0.072
    assert body["latest"]["total_cost_cny"] > 0.072


def test_remove_watchlist_selective_data_deletion(tmp_path: Path) -> None:
    client = _make_client(tmp_path)
    db = client.app.state.db

    def _seed(sym: str) -> None:
        r = client.post(
            "/api/watchlist",
            json={"symbol": sym, "name": f"测试{sym}", "initial_shares": 100, "initial_cost": 3.4884},
        )
        assert r.status_code == 201
        with db.connect() as conn:
            conn.execute(
                "INSERT INTO predictions (symbol, week_label, version, created_at) VALUES (?, '2026-W50', 1, '2026-12-07T00:00:00')",
                (sym,),
            )
            conn.execute(
                "INSERT INTO debate_runs (symbol, stock_name, status, started_at) VALUES (?, '测试', 'DONE', '2026-12-07T00:00:00')",
                (sym,),
            )
            conn.execute(
                "INSERT INTO stock_memories (symbol, lesson, created_at) VALUES (?, '个股教训', '2026-12-07T00:00:00')",
                (sym,),
            )

    # Also seed one GLOBAL memory (symbol IS NULL) to verify it is NEVER deleted
    with db.connect() as conn:
        conn.execute("INSERT INTO stock_memories (symbol, lesson, created_at) VALUES (NULL, '全局铁律', '2026-12-07T00:00:00')")

    # Case 1: default (keep both trades & debates)
    _seed("002414")
    d1 = client.delete("/api/watchlist/002414").json()
    assert d1["deleted_trades"] == 0 and d1["deleted_predictions"] == 0
    with db.connect() as conn:
        assert conn.execute("SELECT COUNT(*) FROM trades WHERE symbol = '002414'").fetchone()[0] == 1
        assert conn.execute("SELECT COUNT(*) FROM predictions WHERE symbol = '002414'").fetchone()[0] == 1

    # Case 2: delete_trades=true only
    _seed("600519")
    d2 = client.delete("/api/watchlist/600519?delete_trades=true&delete_debates=false").json()
    assert d2["deleted_trades"] == 1 and d2["deleted_predictions"] == 0
    with db.connect() as conn:
        assert conn.execute("SELECT COUNT(*) FROM trades WHERE symbol = '600519'").fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM predictions WHERE symbol = '600519'").fetchone()[0] == 1

    # Case 3: delete_debates=true only (trades kept, global memory kept)
    _seed("000001")
    d3 = client.delete("/api/watchlist/000001?delete_trades=false&delete_debates=true").json()
    assert d3["deleted_trades"] == 0
    assert d3["deleted_predictions"] == 1 and d3["deleted_runs"] == 1 and d3["deleted_memories"] == 1
    with db.connect() as conn:
        assert conn.execute("SELECT COUNT(*) FROM trades WHERE symbol = '000001'").fetchone()[0] == 1
        assert conn.execute("SELECT COUNT(*) FROM predictions WHERE symbol = '000001'").fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM debate_runs WHERE symbol = '000001'").fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM stock_memories WHERE symbol IS NULL").fetchone()[0] == 1

    # Case 4: delete both trades & debates
    _seed("300750")
    d4 = client.delete("/api/watchlist/300750?delete_trades=true&delete_debates=true").json()
    assert d4["deleted_trades"] == 1 and d4["deleted_predictions"] == 1 and d4["deleted_runs"] == 1
    with db.connect() as conn:
        assert conn.execute("SELECT COUNT(*) FROM trades WHERE symbol = '300750'").fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM predictions WHERE symbol = '300750'").fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM stock_memories WHERE symbol IS NULL").fetchone()[0] == 1


def test_watchlist_reorder_persistence(tmp_path: Path) -> None:
    client = _make_client(tmp_path)
    for sym, name in (("601975", "招商南油"), ("002414", "高德红外"), ("688522", "纳睿雷达")):
        assert client.post("/api/watchlist", json={"symbol": sym, "name": name}).status_code == 201

    # Initial order follows insertion sort_order
    wl0 = [x["symbol"] for x in client.get("/api/watchlist?refresh_quotes=false").json()["items"]]
    assert wl0 == ["601975", "002414", "688522"]

    # Reorder via PUT /api/watchlist/reorder
    r = client.put("/api/watchlist/reorder", json={"symbols": ["688522", "601975", "002414"]})
    assert r.status_code == 200
    assert r.json()["order"] == ["688522", "601975", "002414"]

    wl1 = [x["symbol"] for x in client.get("/api/watchlist?refresh_quotes=false").json()["items"]]
    assert wl1 == ["688522", "601975", "002414"]

    # Newly added stock appends cleanly at the end without disrupting custom order
    assert client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台"}).status_code == 201
    wl2 = [x["symbol"] for x in client.get("/api/watchlist?refresh_quotes=false").json()["items"]]
    assert wl2 == ["688522", "601975", "002414", "600519"]


def test_usage_ledger_tracks_debate_check_review_and_preserves_sunk_cost(tmp_path: Path) -> None:
    import asyncio
    import json

    from src.llm.clients import LLMResponse
    from src.llm.pricing import estimate_llm_cost_cny
    from src.tracking.midweek import run_midweek_light_check
    from src.tracking.review import run_weekly_review

    client = _make_client(tmp_path)
    db = client.app.state.db
    client.post("/api/watchlist", json={"symbol": "601975", "name": "招商南油"})

    # 1. Verify Gemini 4 unified 1M pricing + 95% implicit cache discount ($0.20 vs $4.00) AND Gemini 2.5/3.1 Pro >200k tier
    c_uncached = estimate_llm_cost_cny(100_000, 10_000, model="gemini-4-carbon", provider="gemini", cached_tokens=0)
    c_cached = estimate_llm_cost_cny(100_000, 10_000, model="gemini-4-carbon", provider="gemini", cached_tokens=80_000)
    c_unified_250k = estimate_llm_cost_cny(250_000, 10_000, model="gemini-4-carbon", provider="gemini", cached_tokens=0)
    c_25pro_100k = estimate_llm_cost_cny(100_000, 10_000, model="gemini-2.5-pro", provider="gemini", cached_tokens=0)
    c_25pro_250k = estimate_llm_cost_cny(250_000, 10_000, model="gemini-2.5-pro", provider="gemini", cached_tokens=0)
    assert c_cached < c_uncached
    assert round(c_uncached, 4) == round((0.40 + 0.20) * 7.25, 4)
    assert round(c_unified_250k, 4) == round((1.00 + 0.20) * 7.25, 4)
    assert c_25pro_250k > c_25pro_100k * 2.5

    # 2. Seed a Debate prediction (推演)
    debate_usage = {
        "total_tokens": 52000,
        "cached_tokens": 20000,
        "thoughts_tokens": 6000,
        "search": {"calls": 3, "provider": "gemini_search"},
        "calls": [
            {
                "stage": "judge_r2",
                "provider": "gemini",
                "model": "gemini-4-carbon",
                "prompt_tokens": 40000,
                "completion_tokens": 12000,
                "total_tokens": 52000,
                "cached_tokens": 20000,
                "thoughts_tokens": 6000,
            }
        ],
    }
    with db.connect() as conn:
        cur = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, lights_rating, expected_direction,
                expected_low_pct, expected_high_pct, support_price, resistance_price,
                data_packet_json, judge_r2_json, token_usage_json, created_at
            ) VALUES (
                '601975', '2026-W50 (12/07-12/11)', 1, '小吃一口', 'UP',
                -1.0, 4.0, 3.35, 3.62, ?, ?, ?, '2026-12-06T20:00:00'
            )
            """,
            (
                json.dumps({"quote": {"price": 3.45}, "technicals": {"last_close": 3.45, "atr14_pct": 2.4}}),
                json.dumps({"verdict_summary": "运价支撑"}),
                json.dumps(debate_usage),
            ),
        )
        pred_id = int(cur.lastrowid)

    s1 = client.get("/api/usage/summary").json()
    assert s1["run_count"] == 1
    assert s1["latest"]["op_type"] == "DEBATE"
    assert s1["latest"]["op_label"] == "推演"
    assert s1["latest"]["stock_name"] == "招商南油"
    debate_cost = s1["latest"]["total_cost_cny"]
    assert debate_cost > 0.75
    assert s1["total"]["total_cost_cny"] == debate_cost

    # 3. Run Midweek Light Check (快检) -> must update `latest` to 快检 delta & increment `total`
    class _FakeLightCheckLLM:
        model = "gemini-4-neon"

        async def chat(self, **kwargs):
            return LLMResponse(
                text=json.dumps({"severity": "NORMAL", "trigger_hit": False, "recommend_revision": False, "summary": "运行平稳"}),
                provider="gemini",
                model=self.model,
                prompt_tokens=8000,
                completion_tokens=1200,
                total_tokens=9200,
                thoughts_tokens=400,
            )

    asyncio.run(
        run_midweek_light_check(
            db,
            pred_id,
            deepseek_client=_FakeLightCheckLLM(),
            live_quote_override={"price": 3.48, "change_pct": 0.87},
            skip_external_fetch=True,
        )
    )
    s2 = client.get("/api/usage/summary").json()
    assert s2["run_count"] == 2
    assert s2["latest"]["op_type"] == "CHECK"
    assert s2["latest"]["op_label"] == "快检"
    check_cost = s2["latest"]["total_cost_cny"]
    assert 0 < check_cost < debate_cost
    assert round(s2["total"]["total_cost_cny"], 5) == round(debate_cost + check_cost, 5)

    # 4. Run Weekly Review (复盘) -> must update `latest` to 复盘 delta & increment `total`
    class _FakeReviewGemini:
        model = "gemini-4-carbon"

        async def generate(self, **kwargs):
            return LLMResponse(
                text=json.dumps(
                    {
                        "bull_score": 78,
                        "bear_score": 62,
                        "judge_score": 80,
                        "review_markdown": "### 归因小结\n符合预期。",
                        "lessons": [],
                        "memory_audits": [],
                    }
                ),
                provider="gemini",
                model=self.model,
                prompt_tokens=14000,
                completion_tokens=3000,
                total_tokens=17000,
                thoughts_tokens=1000,
            )

    asyncio.run(
        run_weekly_review(
            db,
            pred_id,
            actual_override={
                "actual_open": 3.45,
                "actual_close": 3.55,
                "actual_high": 3.60,
                "actual_low": 3.42,
                "actual_pct": 2.90,
                "benchmark_pct": 0.80,
            },
            gemini_client=_FakeReviewGemini(),
            skip_fact_fetch=True,
        )
    )
    s3 = client.get("/api/usage/summary").json()
    assert s3["run_count"] == 3
    assert s3["op_counts"]["DEBATE"] == 1
    assert s3["op_counts"]["CHECK"] == 1
    assert s3["op_counts"]["REVIEW"] == 1
    assert s3["latest"]["op_type"] == "REVIEW"
    assert s3["latest"]["op_label"] == "复盘"
    review_cost = s3["latest"]["total_cost_cny"]
    assert review_cost > check_cost
    expected_cum = round(debate_cost + check_cost + review_cost, 5)
    assert round(s3["total"]["total_cost_cny"], 5) == expected_cum

    # 5. Deleting the prediction record must NOT erase historical sunk API spend from cumulative ledger!
    assert client.delete(f"/api/predictions/{pred_id}").status_code == 200
    s4 = client.get("/api/usage/summary").json()
    assert s4["run_count"] == 3
    assert round(s4["total"]["total_cost_cny"], 5) == expected_cum


def test_direct_main_model_google_search_in_midweek_and_weekly_review(tmp_path: Path, monkeypatch) -> None:
    import asyncio
    import json
    from datetime import datetime, timedelta, timezone

    from src.llm.clients import GeminiClient, LLMResponse
    from src.tracking.midweek import run_midweek_light_check
    from src.tracking.review import run_weekly_review

    client = _make_client(tmp_path)
    db = client.app.state.db
    client.post("/api/watchlist", json={"symbol": "601975", "name": "招商南油"})

    with db.connect() as conn:
        cur = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, lights_rating, expected_direction,
                expected_low_pct, expected_high_pct, support_price, resistance_price,
                data_packet_json, judge_r2_json, created_at
            ) VALUES (
                '601975', '2026-W50 (12/07-12/11)', 1, '小吃一口', 'UP',
                -1.0, 4.0, 3.35, 3.62, ?, ?, '2026-12-06T20:00:00'
            )
            """,
            (
                json.dumps(
                    {
                        "quote": {"price": 3.45},
                        "technicals": {"last_close": 3.45, "as_of_date": "2026-12-04", "atr14_pct": 2.4},
                        "time_ctx": {"latest_close_date": "2026-12-04", "end_date": "2026-12-11", "remaining_trading_days": 5},
                    }
                ),
                json.dumps({"verdict_summary": "成品油运价回升"}),
            ),
        )
        pred_id = int(cur.lastrowid)

    # Stub domestic Eastmoney/K-line fetchers so no live external HTTP runs during test
    async def _empty_feed(*args, **kwargs):
        return {"status": "ok", "items": []}

    async def _fake_kline(code: str, **kwargs):
        bars = [
            {"date": "2026-12-04", "open": 3.42, "high": 3.47, "low": 3.40, "close": 3.45, "change_pct": 0.5, "turnover_pct": 1.4},
            {"date": "2026-12-07", "open": 3.45, "high": 3.50, "low": 3.43, "close": 3.48, "change_pct": 0.87, "turnover_pct": 1.6},
            {"date": "2026-12-08", "open": 3.48, "high": 3.65, "low": 3.47, "close": 3.61, "change_pct": 3.74, "turnover_pct": 3.2},
            {"date": "2026-12-09", "open": 3.61, "high": 3.63, "low": 3.55, "close": 3.58, "change_pct": -0.83, "turnover_pct": 2.0},
            {"date": "2026-12-10", "open": 3.58, "high": 3.62, "low": 3.56, "close": 3.60, "change_pct": 0.56, "turnover_pct": 1.8},
            {"date": "2026-12-11", "open": 3.60, "high": 3.64, "low": 3.57, "close": 3.62, "change_pct": 0.56, "turnover_pct": 1.9},
        ]
        return {"status": "ok", "bars": bars}

    monkeypatch.setattr("src.tracking.midweek.fetch_stock_announcements", _empty_feed)
    monkeypatch.setattr("src.tracking.midweek.fetch_stock_news", _empty_feed)
    monkeypatch.setattr("src.tracking.midweek.fetch_cls_telegraph", _empty_feed)
    monkeypatch.setattr("src.tracking.review.fetch_stock_announcements", _empty_feed)
    monkeypatch.setattr("src.tracking.review.fetch_stock_news", _empty_feed)
    monkeypatch.setattr("src.tracking.review.fetch_tx_kline_async", _fake_kline)

    class _GroundedGeminiStub(GeminiClient):
        def __init__(self, model_id: str) -> None:
            super().__init__(api_key="fake-key", model=model_id, enable_search=True)
            self.calls: list[dict] = []

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs):
            self.calls.append(kwargs)
            if "周中轻量巡检" in system_prompt:
                body = {
                    "severity": "NORMAL",
                    "trigger_hit": False,
                    "recommend_revision": False,
                    "summary": "成品油运价指数BCTI周二跳涨，走势符合原判。",
                    "matched_events": ["BCTI指数单日上涨6%"],
                    "web_verifications": [
                        {"date": "2026-12-08", "title": "太平洋MR成品油运价跳涨", "snippet": "新加坡航线日租金回升至2.4万美元", "site": "财联社"}
                    ],
                    "action_code": "EMPTY_WAIT",
                }
                return LLMResponse(
                    text=json.dumps(body, ensure_ascii=False),
                    provider="gemini",
                    model=self.model,
                    prompt_tokens=9000,
                    completion_tokens=1500,
                    total_tokens=10500,
                    tool_prompt_tokens=3000,
                    web_search_requests=1,
                    grounding_sources=[{"title": "cls.cn - 成品油运价", "url": "https://www.cls.cn/detail/12345"}],
                )
            body = {
                "bull_score": 84,
                "bear_score": 55,
                "judge_score": 85,
                "review_markdown": "### 一、实盘与超额 Alpha 对照\n周二MR运价跳涨驱动放量突破。",
                "web_verifications": [
                    {"date": "2026-12-08", "title": "12月8日BCTI运价指数大涨驱动航运板块异动", "snippet": "与12月8日放量+3.74%大阳线完全对应", "site": "证券时报"}
                ],
                "memory_audits": [],
                "lessons": [],
            }
            return LLMResponse(
                text=json.dumps(body, ensure_ascii=False),
                provider="gemini",
                model=self.model,
                prompt_tokens=22000,
                completion_tokens=4000,
                total_tokens=26000,
                tool_prompt_tokens=5000,
                web_search_requests=1,
                grounding_sources=[{"title": "stcn.com - 航运景气", "url": "https://www.stcn.com/article/999"}],
            )

    # A) Mid-week check uses direct Google Search on GeminiClient
    mw_stub = _GroundedGeminiStub("gemini-4-neon")
    mw_res = asyncio.run(
        run_midweek_light_check(
            db,
            pred_id,
            user_note="核实今天运价传闻",
            deepseek_client=mw_stub,
            live_quote_override={"price": 3.58, "change_pct": 3.77},
            skip_external_fetch=False,
        )
    )
    assert len(mw_stub.calls) == 1
    assert mw_stub.calls[0]["use_google_search"] is True
    assert any("太平洋MR成品油运价跳涨" in m["title"] and m["url"] == "https://www.cls.cn/detail/12345" for m in mw_res["materials"])

    # B) Weekend review uses direct Google Search on main model (`gemini-4-carbon`) after computing daily_price_tape
    rv_stub = _GroundedGeminiStub("gemini-4-carbon")
    cn_tz = timezone(timedelta(hours=8))
    rv_res = asyncio.run(
        run_weekly_review(
            db,
            pred_id,
            gemini_client=rv_stub,
            now_dt=datetime(2026, 12, 12, 10, 0, tzinfo=cn_tz),
            skip_fact_fetch=False,
        )
    )
    assert len(rv_stub.calls) == 1
    assert rv_stub.calls[0]["use_google_search"] is True
    facts = rv_res["analytics"]["intraweek_facts"]
    assert any(
        f["kind"] == "主模型联网求证"
        and "12月8日BCTI运价指数大涨" in f["title"]
        and f["url"] == "https://www.stcn.com/article/999"
        for f in facts
    )
    # Usage ledger recorded both grounded search fees accurately
    usage_sum = client.get("/api/usage/summary").json()
    assert usage_sum["latest"]["op_type"] == "REVIEW"
    assert usage_sum["latest"]["search"]["calls"] == 1
    assert usage_sum["latest"]["search"]["provider"] == "gemini_search"
    assert usage_sum["total"]["search"]["calls"] == 2


def test_weekly_review_audit_6_fixes(tmp_path, monkeypatch):
    """Regression suite covering all 6 audit fixes on real review edge cases."""
    import asyncio
    import json
    from datetime import datetime, timedelta, timezone
    from src.data.kline import enrich_bars_turnover, parse_tx_kline_rows
    from src.llm.clients import GeminiClient, LLMResponse
    from src.tracking.review import (
        collect_intraweek_facts,
        evaluate_path_execution,
        resolve_review_after_date,
        run_weekly_review,
    )

    # STAR Market (sh688xxx) Tencent fqkline reports volume in shares -> normalized to lots so turnover_pct is ~4.13%, not 413%!
    star_bars = parse_tx_kline_rows([["2026-12-11", "15.390", "15.390", "15.400", "15.020", "7117483.000"]], tx_code="sh688522")
    assert star_bars[0]["volume"] == 71174.83
    enrich_bars_turnover(star_bars, circ_mv_yi=26.5, ref_price=15.39)
    assert 3.5 < star_bars[0]["turnover_pct"] < 4.8

    # Fix 2: Minor <0.8% intraday support pierce that closes back above support must NOT claim "全程处于 [sup, res] 内"
    pierce_audit = evaluate_path_execution(
        {"expected_direction": "SIDEWAYS", "support_price": 7.68, "resistance_price": 8.05},
        [{"date": "2026-12-10", "open": 7.72, "high": 7.82, "low": 7.64, "close": 7.72}],
        base_close=7.75,
    )
    assert pierce_audit["code"] == "SUPPORT_HELD"
    assert "微幅刺穿支撑" in pierce_audit["label"]
    assert "全程处于" not in pierce_audit["summary"]

    # Fix 4: `collect_intraweek_facts` filters stale Oct/Nov items, post-close weekend items, and ETF weight fluff
    async def _fake_ann_empty(code: str, limit: int = 12):
        return {"status": "ok", "items": []}

    async def _fake_news_mixed(code: str, name: str = "", limit: int = 12):
        return {
            "status": "ok",
            "items": [
                {"date": "2026-12-10", "title": "国证军工指数ETF前十大权重股含002414高德红外", "content": "权重股列表汇总"},
                {"date": "2026-12-10", "title": "高德红外签订重大某型号红外装备采购合同", "content": "合同金额2.6亿元"},
            ],
        }

    class _DummyWebSearch:
        enabled = True

        async def search(self, query: str, count: int = 5, **kwargs):
            return [
                {"date": "2026-10-16", "title": "10月旧闻：高德红外三季报前瞻", "snippet": "旧闻不应混入W50", "site": "证券时报"},
                {"date": "2026-12-12", "title": "周六盘后复盘：本周红外板块回顾", "snippet": "超过周五收盘不应计入周内催化", "site": "东方财富"},
                {"date": "2026-12-11", "title": "12月11日午后商业航天红外载荷订单催化拉升", "snippet": "周五午后异动真因", "site": "财联社"},
            ]

    monkeypatch.setattr("src.tracking.review.fetch_stock_announcements", _fake_ann_empty)
    monkeypatch.setattr("src.tracking.review.fetch_stock_news", _fake_news_mixed)
    filtered_facts = asyncio.run(
        collect_intraweek_facts(
            code="002414",
            name="高德红外",
            after_date="2026-12-08",
            until_date="2026-12-11",
            search_client=_DummyWebSearch(),
            run_web_search=True,
        )
    )
    fact_titles = [f["title"] for f in filtered_facts]
    assert "高德红外签订重大某型号红外装备采购合同" in fact_titles
    assert "12月11日午后商业航天红外载荷订单催化拉升" in fact_titles
    # Deterministic date-window bounds exclude Oct stale news & Saturday post-close recaps without regex keyword cropping
    assert not any("10月旧闻" in t or "周六盘后" in t for t in fact_titles)

    # Fix 1, 3, 5, 6: Friday midday v3 window/path isolation, daily_tape change_pct/turnover_pct enrichment,
    # and cross-stock same-week vs next-week memory `validated_count` deduplication!
    client = _make_client(tmp_path)
    client.post("/api/watchlist", json={"symbol": "002414", "name": "高德红外"})
    db = client.app.state.db
    cn_tz = timezone(timedelta(hours=8))

    with db.connect() as conn:
        # Insert v1 (Tuesday post-close 2026-12-08 21:00, base close 10.75, UP)
        v1_dp = {
            "quote": {"name": "高德红外", "price": 10.75, "pre_close": 10.60, "circ_mv_yi": 380.0},
            "technicals": {"atr14": 0.36, "last_close": 10.75, "as_of_date": "2026-12-08"},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50（周内剩余3日）",
                "start_date": "2026-12-09",
                "end_date": "2026-12-11",
                "latest_close_date": "2026-12-08",
                "remaining_trading_days": 3,
                "generated_at": "2026-12-08T21:00:00+08:00",
            },
        }
        cur1 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price, invalidation_triggers_json,
                data_packet_json, judge_r2_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                "002414", "2026-W50（周内剩余3日）", 1, None,
                "GREEN", "UP", -1.5, 4.5, 68, 10.45, 11.20, "[]",
                json.dumps(v1_dp, ensure_ascii=False),
                json.dumps({"verdict_summary": "周二盘后看多"}, ensure_ascii=False),
                "2026-12-08T21:00:00+08:00",
            ),
        )
        v1_id = int(cur1.lastrowid)

        # Insert v3 (Friday midday 2026-12-11 12:41:48, live price=10.21, latest_close_date=="2026-12-11" partial bar, DOWN)
        v3_dp = {
            "quote": {"name": "高德红外", "price": 10.21, "pre_close": 10.42, "circ_mv_yi": 361.0},
            "technicals": {"atr14": 0.36, "last_close": 10.21, "as_of_date": "2026-12-11"},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50（周内剩余1日）",
                "start_date": "2026-12-11",
                "end_date": "2026-12-11",
                "latest_close_date": "2026-12-11",
                "remaining_trading_days": 1,
                "generated_at": "2026-12-11T12:41:48+08:00",
            },
        }
        cur3 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price, invalidation_triggers_json,
                data_packet_json, judge_r2_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                "002414", "2026-W50（周内剩余1日）", 3, v1_id,
                "RED", "DOWN", -3.0, -0.5, 65, 9.95, 10.39, "[]",
                json.dumps(v3_dp, ensure_ascii=False),
                json.dumps({"verdict_summary": "周五午间追空"}, ensure_ascii=False),
                "2026-12-11T12:41:48+08:00",
            ),
        )
        v3_id = int(cur3.lastrowid)

        # Also insert a GLOBAL memory born in THIS SAME week `2026-W50` from another stock's review
        cur_g = conn.execute(
            """
            INSERT INTO stock_memories (
                symbol, source_review_id, lesson, category, confidence_tier,
                regime_tag, origin_week, validated_weeks_json, expires_at, status_note, active, created_at
            ) VALUES (NULL, NULL, '核查项：盘中跌破均线须核对午后买盘承接与换手衰减，止损留足1.2倍ATR缓冲', '风险控制',
                      'STRUCTURAL', '缩量震荡期', '2026-W50', '[]', '2027-02-09', '', 1, '2026-12-11T16:00:00+08:00')
            """
        )
        global_mem_id = int(cur_g.lastrowid)

    assert resolve_review_after_date({"data_packet": v3_dp, "created_at": "2026-12-11T12:41:48+08:00"}) == "2026-12-10"

    # Raw Tencent-style bars WITHOUT `change_pct` or `turnover_pct`; Friday morning high was 10.45 (>= v3 resistance 10.39)
    # BEFORE v3 was generated at 12:41 @ 10.21, and Friday afternoon rebounded to close at 10.32 (+1.08% vs 10.21)!
    async def _fake_tx_kline(sym: str, period: str = "day", count: int = 60, adjust: str = "qfq"):
        if sym.startswith("sz399"):
            return {
                "status": "ok",
                "bars": [
                    {"date": "2026-12-08", "open": 10400.0, "high": 10450.0, "low": 10350.0, "close": 10400.0, "volume": 1e7},
                    {"date": "2026-12-09", "open": 10400.0, "high": 10420.0, "low": 10280.0, "close": 10320.0, "volume": 1e7},
                    {"date": "2026-12-10", "open": 10320.0, "high": 10350.0, "low": 10250.0, "close": 10280.0, "volume": 1e7},
                    {"date": "2026-12-11", "open": 10280.0, "high": 10360.0, "low": 10220.0, "close": 10330.0, "volume": 1e7},
                ],
            }
        return {
            "status": "ok",
            "bars": [
                {"date": "2026-12-08", "open": 10.60, "high": 10.80, "low": 10.55, "close": 10.75, "volume": 420000},
                {"date": "2026-12-09", "open": 10.74, "high": 10.76, "low": 10.40, "close": 10.48, "volume": 510000},
                {"date": "2026-12-10", "open": 10.46, "high": 10.52, "low": 10.35, "close": 10.42, "volume": 380000},
                {"date": "2026-12-11", "open": 10.42, "high": 10.45, "low": 10.18, "close": 10.32, "volume": 460000},
            ],
        }

    monkeypatch.setattr("src.tracking.review.fetch_tx_kline_async", _fake_tx_kline)

    class _AuditStub(GeminiClient):
        def __init__(self):
            super().__init__(api_key="test-key", model="gemini-4-carbon", enable_search=True)

        async def generate(self, **kwargs):
            body = {
                "bull_score": 52,
                "bear_score": 60,
                "judge_score": 45,
                "review_markdown": "### 一、实盘与超额 Alpha 对照\n周五午间追空被午后反抽证伪。",
                "web_verifications": [
                    {"date": "2026-11-24", "title": "11月旧研报不应写入", "snippet": "跨月旧闻", "site": "研报"},
                    {"date": "2026-12-11", "title": "12月11日午后军工板块回流带动反抽", "snippet": "午后反弹+1.08%", "site": "财联社"},
                ],
                "attribution_bucket": "ENDOGENOUS_THESIS",
                "falsified_causal_card": {
                    "failed_assumption": "周二看多假设主力连续吸筹托底 10.45 元",
                    "empirical_reality": "12/09-12/11 连续三日放量跌破支撑收跌 -4.00%，短期资金兑现抛压未消化",
                    "category": "资金筹码",
                },
            }
            return LLMResponse(
                text=json.dumps(body, ensure_ascii=False),
                provider="gemini",
                model=self.model,
                prompt_tokens=15000,
                completion_tokens=2000,
                total_tokens=17000,
            )

    rv = asyncio.run(
        run_weekly_review(
            db,
            v3_id,
            gemini_client=_AuditStub(),
            now_dt=datetime(2026, 12, 12, 11, 0, tzinfo=cn_tz),
            skip_fact_fetch=True,
        )
    )
    an = rv["analytics"]

    # 1. Primary truth is anchored on v1 (v1_id), while Friday midday v3 is STILL isolated in per_version_eval!
    assert rv["prediction_id"] == v1_id
    assert rv["horizon_tier"] == "SHORT_WINDOW"  # 3-day remaining window (<4d)
    assert rv["v1_direction_hit"] is False
    assert rv["direction_hit"] is False
    per_v = {item["version"]: item for item in an["per_version_eval"]}
    assert per_v[1]["base_price"] == 10.75
    assert per_v[1]["window_actual_pct"] == -4.0
    assert per_v[3]["base_price"] == 10.21
    assert per_v[3]["window_actual_pct"] == 1.08
    assert per_v[3]["direction_hit"] is False
    # Morning pre-prediction 10.45 high & Wednesday 10.76 high must NOT contaminate v3's post-12:41 path audit!
    assert per_v[3]["path_audit"]["first_touch_resistance_date"] == ""

    # 2. daily_tape has non-null change_pct and turnover_pct on every bar!
    assert len(an["daily_tape"]) == 3
    for bar in an["daily_tape"]:
        assert bar["change_pct"] is not None
        assert bar["turnover_pct"] is not None and bar["turnover_pct"] > 0

    # 3. Main-model `web_verifications` out-of-window item (`2026-11-24`) was filtered out!
    wv_titles = [f["title"] for f in an["intraweek_facts"]]
    assert "12月11日午后军工板块回流带动反抽" in wv_titles
    assert "11月旧研报不应写入" not in wv_titles

    # 4. V3.2 abolishes LLM `memory_audits` voting on GLOBAL memories, writes 1 stock-specific EMPIRICAL_MISS card
    #    on v1's 3-day miss (-4.0%), and blocks writing any card on W51 when v1 hits (-0.39% inside SIDEWAYS [-2%, +2%])!
    with db.connect() as conn:
        mem_row = conn.execute("SELECT validated_count FROM stock_memories WHERE id = ?", (global_mem_id,)).fetchone()
        assert int(mem_row["validated_count"]) == 0
        emp_rows = conn.execute(
            "SELECT id, origin_week FROM stock_memories WHERE symbol = '002414' AND memory_kind = 'EMPIRICAL_MISS' AND active = 1"
        ).fetchall()
        assert len(emp_rows) == 1
        assert emp_rows[0]["origin_week"] == "2026-W50"

    with db.connect() as conn:
        w51_dp = {
            **v1_dp,
            "time_ctx": {
                "iso_week": "2026-W51",
                "week_label": "2026-W51",
                "start_date": "2026-12-14",
                "end_date": "2026-12-18",
                "latest_close_date": "2026-12-11",
                "remaining_trading_days": 5,
            },
        }
        cur_w51 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price, invalidation_triggers_json,
                data_packet_json, created_at
            ) VALUES ('002414', '2026-W51', 1, NULL,
                      'YELLOW', 'SIDEWAYS', -2.0, 2.0, 60, 10.0, 10.6, '[]', ?, '2026-12-13T20:00:00+08:00')
            """,
            (json.dumps(w51_dp, ensure_ascii=False),),
        )
        w51_id = int(cur_w51.lastrowid)

    for _ in range(2):
        rv_w51 = asyncio.run(
            run_weekly_review(
                db,
                w51_id,
                actual_override={
                    "actual_open": 10.30,
                    "actual_close": 10.28,
                    "actual_high": 10.48,
                    "actual_low": 10.12,
                    "actual_pct": -0.39,
                    "trading_days": 5,
                    "base_close": 10.32,
                },
                gemini_client=_AuditStub(),
                now_dt=datetime(2026, 12, 19, 10, 0, tzinfo=cn_tz),
                skip_fact_fetch=True,
            )
        )
        assert rv_w51["direction_hit"] is True
        assert rv_w51["range_hit"] is True
        assert rv_w51["lessons"] == []  # 3-Gate physical lock blocks empirical miss card on a hit week!

    with db.connect() as conn:
        emp_rows_after = conn.execute(
            "SELECT id, origin_week FROM stock_memories WHERE symbol = '002414' AND memory_kind = 'EMPIRICAL_MISS' AND active = 1"
        ).fetchall()
        assert len(emp_rows_after) == 1


def test_review_fact_declutter_grounding_stem_and_global_memory_cap(tmp_path, monkeypatch):
    """Verify bare-domain suppression, stem URL matching, procedural announcement/repost dedupe, and global memory cap."""
    import asyncio
    import json
    from datetime import datetime, timedelta, timezone
    from src.llm.clients import GeminiClient, LLMResponse, _match_grounding_url
    from src.tracking.review import collect_intraweek_facts, run_weekly_review

    # 1. Domain stem & portal hint matching (`市场快讯 / SatoABC` -> `satoabc.com`, `国际金融报` -> `ifnews.com`)
    gs = [
        {"title": "satoabc.com", "url": "https://satoabc.com/flash/1"},
        {"title": "ifnews.com", "url": "https://www.ifnews.com/news/2"},
        {"title": "sina.cn", "url": "https://sina.cn/detail/3"},
    ]
    assert _match_grounding_url("市场快讯 / SatoABC", gs) == "https://satoabc.com/flash/1"
    assert _match_grounding_url("证券时报 / 国际金融报", gs) == "https://www.ifnews.com/news/2"

    # 2. Procedural announcement flood cap + morning roundup filter + 4x identical CVD repost dedupe
    async def _fake_ann_flood(code: str, limit: int = 12):
        return {
            "status": "ok",
            "items": [
                {"date": "2026-12-09", "title": "中航机载:购买董责险公告", "category": "其他"},
                {"date": "2026-12-09", "title": "中航机载:第四次临时股东会会议资料", "category": "会议资料"},
                {"date": "2026-12-09", "title": "中航机载:关于召开临时股东会的通知", "category": "通知"},
                {"date": "2026-12-09", "title": "中航机载:股东会开设网络投票提示服务的公告", "category": "其他"},
                {"date": "2026-12-10", "title": "中航机载:通商律师事务所关于差异化分红之法律意见书", "category": "法律意见书"},
                {"date": "2026-12-10", "title": "中航机载:2026年前三季度权益分派实施公告", "category": "分配方案"},
                {"date": "2026-12-09", "title": "中航机载:2027年度日常关联交易预计情况的公告", "category": "关联交易"},
            ],
        }

    async def _fake_news_reposts(code: str, name: str = "", limit: int = 12):
        return {
            "status": "ok",
            "items": [
                {
                    "date": "2026-12-10 08:14",
                    "title": "盘前必读丨美联储宣布加息25个基点；中无人机拟签37亿元销售合同",
                    "content": "润泽科技：拟理财 　 *ST亿晶：风险 　 同飞股份：拟投资 　 中兵红箭",
                },
                {
                    "date": "2026-12-09 19:32",
                    "title": "12月9日晚间沪深上市公司重大事项公告最新快递",
                    "content": "中兵红箭(000519)12月9日在互动平台表示，公司正在推进CVD晶体材料生产线建设，目前尚未形成招标所需相应产能。",
                },
                {
                    "date": "2026-12-09 18:03",
                    "title": "【答疑室】中兵红箭：正在推进CVD晶体材料生产线建设",
                    "content": "中兵红箭12月9日在互动平台表示，公司正在推进CVD晶体材料生产线建设，目前尚未形成招标所需相应产能。",
                },
                {
                    "date": "2026-12-09 15:51",
                    "title": "中兵红箭：正在推进CVD晶体材料生产线建设",
                    "content": "中兵红箭(000519)12月9日在互动平台表示，公司正在推进CVD晶体材料生产线建设，目前尚未形成招标所需相应产能。",
                },
                {
                    "date": "2026-12-11 12:00",
                    "title": "中兵红箭：金刚石散热片尚未形成芯片封装领域典型应用案例",
                    "content": "公司金刚石散热片产品尚未形成AI算力散热及芯片封装典型应用案例，收入未达披露标准。",
                },
            ],
        }

    monkeypatch.setattr("src.tracking.review.fetch_stock_announcements", _fake_ann_flood)
    monkeypatch.setattr("src.tracking.review.fetch_stock_news", _fake_news_reposts)
    facts = asyncio.run(
        collect_intraweek_facts(code="000519", name="中兵红箭", after_date="2026-12-08", until_date="2026-12-11", run_web_search=False)
    )
    ann_facts = [f for f in facts if f["kind"] == "公司公告"]
    news_facts = [f for f in facts if f["kind"] == "周内资讯"]
    # Substantive announcements prioritized via structured exchange categories & capped so news is NOT starved!
    assert len(ann_facts) <= 4
    assert any("权益分派实施公告" in f["title"] for f in ann_facts)
    assert any("日常关联交易预计" in f["title"] for f in ann_facts)
    # 3 identical CVD reposts collapsed into 1 without hardcoded title-prefix regex cropping!
    assert len(news_facts) == 3
    assert sum(1 for f in news_facts if "CVD晶体材料" in (f["title"] + f["snippet"])) == 1

    # 3. Bare-domain grounding rows suppressed when `web_verifications` exist, AND global active memories capped at 5
    client = _make_client(tmp_path)
    client.post("/api/watchlist", json={"symbol": "000519", "name": "中兵红箭"})
    db = client.app.state.db
    cn_tz = timezone(timedelta(hours=8))
    with db.connect() as conn:
        for i in range(5):
            conn.execute(
                """
                INSERT INTO stock_memories (
                    symbol, lesson, category, confidence_tier, regime_tag,
                    origin_week, validated_count, expires_at, active, created_at
                ) VALUES (NULL, ?, '风险控制', 'STRUCTURAL', '通用', '2026-W48', ?, '2027-02-15', 1, '2026-12-01T10:00:00')
                """,
                (f"核查项：全局历史风控规则编号第{i + 1}条测试样本防越界", 2 if i < 2 else 0),
            )
        dp = {
            "quote": {"name": "中兵红箭", "price": 12.16, "circ_mv_yi": 170.0},
            "technicals": {"atr14": 0.45, "last_close": 12.16, "as_of_date": "2026-12-08"},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50",
                "start_date": "2026-12-09",
                "end_date": "2026-12-11",
                "latest_close_date": "2026-12-08",
                "remaining_trading_days": 3,
            },
        }
        cur_p = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, lights_rating, expected_direction,
                expected_low_pct, expected_high_pct, confidence, support_price, resistance_price,
                invalidation_triggers_json, data_packet_json, created_at
            ) VALUES ('000519', '2026-W50', 1, 'RED', 'DOWN', -4.0, 1.5, 70, 12.04, 12.50, '[]', ?, '2026-12-08T20:00:00+08:00')
            """,
            (json.dumps(dp, ensure_ascii=False),),
        )
        pred_id = int(cur_p.lastrowid)

    class _GroundingStub(GeminiClient):
        def __init__(self):
            super().__init__(api_key="k", model="gemini-4-carbon", enable_search=True)

        async def generate(self, **kwargs):
            body = {
                "bull_score": 80,
                "bear_score": 72,
                "judge_score": 70,
                "review_markdown": "### 一、实盘与超额 Alpha 对照\n培育钻石异动对冲。",
                "web_verifications": [
                    {"date": "2026-12-10", "title": "培育钻石板块异动走高", "snippet": "沃尔德涨超6%", "site": "市场快讯 / SatoABC"}
                ],
                "memory_audits": [],
                "lessons": [
                    {
                        "lesson": "核查项：盘中未收盘截面作为基准价时须核对已实现波幅占ATR比例与量比留足回归缓冲",
                        "category": "风险控制",
                        "scope": "GLOBAL",
                        "confidence_tier": "STRUCTURAL",
                        "regime_tag": "缩量震荡期",
                        "ttl_days": 60,
                    }
                ],
            }
            return LLMResponse(
                text=json.dumps(body, ensure_ascii=False),
                provider="gemini",
                model=self.model,
                prompt_tokens=10000,
                completion_tokens=1500,
                total_tokens=11500,
                web_search_requests=1,
                grounding_sources=[
                    {"title": "satoabc.com", "url": "https://satoabc.com/flash/99"},
                    {"title": "sina.com.cn", "url": "https://finance.sina.com.cn/other"},
                    {"title": "163.com", "url": "https://www.163.com/other"},
                ],
            )

    rv = asyncio.run(
        run_weekly_review(
            db,
            pred_id,
            actual_override={
                "actual_open": 12.40,
                "actual_close": 12.25,
                "actual_high": 12.45,
                "actual_low": 12.08,
                "actual_pct": 0.74,
                "trading_days": 3,
                "base_close": 12.16,
            },
            gemini_client=_GroundingStub(),
            now_dt=datetime(2026, 12, 13, 0, 20, tzinfo=cn_tz),
            skip_fact_fetch=True,
        )
    )
    wv_facts = rv["analytics"]["intraweek_facts"]
    assert len(wv_facts) == 1
    assert wv_facts[0]["url"] == "https://satoabc.com/flash/99"
    assert not any(f["title"] in {"sina.com.cn", "163.com"} for f in wv_facts)

    with db.connect() as conn:
        active_globals = conn.execute("SELECT id FROM stock_memories WHERE symbol IS NULL AND active = 1").fetchall()
        assert len(active_globals) == 5


def test_desktop_cloud_compute_auth_and_gateway_routing(tmp_path):
    """Verify desktop client cloud login/register, zero-burn settings save, and CloudGatewayGeminiClient routing."""
    import asyncio
    import httpx
    from src.llm.clients import CloudGatewayGeminiClient, GeminiSearchClient, build_clients_from_settings

    def _mock_cloud_handler(request: httpx.Request) -> httpx.Response:
        path = request.url.path
        if path.endswith("/v1/auth/register") or path.endswith("/v1/auth/login"):
            return httpx.Response(
                200,
                json={
                    "token": "jwt-cloud-tok-123",
                    "user": {"id": 9, "email": "alpha@example.com", "balance_credits": 5200},
                },
            )
        if path.endswith("/v1/auth/me"):
            return httpx.Response(
                200,
                json={
                    "user": {"id": 9, "email": "alpha@example.com", "balance_credits": 5200},
                    "store_url": "https://stop-dreaming.com/lights-pay/?checkout_token=ck123",
                    "ledger": [],
                },
            )
        if path.endswith("/v1/llm/generate"):
            assert request.headers.get("Authorization") == "Bearer jwt-cloud-tok-123"
            return httpx.Response(
                200,
                json={
                    "text": '{"ok": true}',
                    "provider": "gemini",
                    "model": "gemini-4-carbon",
                    "prompt_tokens": 1200,
                    "completion_tokens": 400,
                    "total_tokens": 1600,
                    "web_search_requests": 1,
                    "grounding_sources": [{"title": "cls.cn", "url": "https://www.cls.cn/a"}],
                    "charged_credits": 72,
                    "balance_credits": 5128,
                },
            )
        return httpx.Response(404, json={"detail": "not found"})

    transport = httpx.MockTransport(_mock_cloud_handler)
    client = _make_client(tmp_path)
    client.app.state.cloud_http_transport = transport

    reg = client.post(
        "/api/cloud/register",
        json={"email": "alpha@example.com", "password": "secret123", "cloud_base_url": "https://stop-dreaming.com/lights-pay"},
    )
    assert reg.status_code == 200
    assert reg.json()["user"]["balance_credits"] == 5200
    assert "checkout_token=" in reg.json()["store_url"]
    assert reg.json()["settings"]["compute_mode"] == "cloud"
    assert reg.json()["settings"]["has_cloud_auth_token"] is True

    # Saving settings in `cloud` mode verifies via `/v1/auth/me` without burning credits
    save_res = client.post("/api/settings/verify-and-save", json={"values": {"compute_mode": "cloud"}})
    assert save_res.status_code == 200
    assert save_res.json()["ok"] is True

    # `build_clients_from_settings` routes all 3 roles through CloudGatewayGeminiClient
    raw_settings = client.app.state.db.get_all_settings()
    r_cli, f_cli, s_cli = build_clients_from_settings(raw_settings, cloud_transport=transport)
    assert isinstance(r_cli, CloudGatewayGeminiClient)
    assert isinstance(f_cli, CloudGatewayGeminiClient)
    assert isinstance(s_cli, GeminiSearchClient) and s_cli.enabled is True

    llm_res = asyncio.run(r_cli.generate(system_prompt="s", user_prompt="u", use_google_search=True))
    assert llm_res.web_search_requests == 1
    assert r_cli.last_balance_credits == 5128


def test_decoupled_provider_save_heterogeneous_connectivity_and_multi_model_pricing(tmp_path, monkeypatch):
    """Verify:
    1) Single-model per provider routing (unified model governs reasoning, cleaning & search when split fast model is blank);
    2) Scoped `verify_provider_id` saves a 2nd provider's API key (ChatGPT) WITHOUT overwriting active Primary (Gemini);
    3) Heterogeneous role routing (`reasoning_provider=gemini`, `stress_tester_provider=chatgpt`) pings BOTH Gemini AND ChatGPT,
       blocking save when ChatGPT key is invalid and succeeding when both respond;
    4) Multi-model cost summary preserves both `gemini-4-carbon + gpt-6.3-astra` in the displayed model label.
    """
    from src.llm.clients import LLMResponse, build_clients_from_settings
    from src.llm.pricing import summarize_token_usage_record

    # 1. Single-model per provider routing
    r_cli, c_cli, s_cli = build_clients_from_settings(
        {
            "reasoning_provider": "gemini",
            "gemini_api_key": "AIza-single-key",
            "gemini_model": "gemini-4-carbon",
            "cleaning_gemini_model": "",
            "search_gemini_model": "",
        }
    )
    assert r_cli.model == "gemini-4-carbon"
    assert c_cli.model == "gemini-4-carbon"
    assert s_cli.model == "gemini-4-carbon"

    # 2. Scoped `verify_provider_id='chatgpt'` saves ChatGPT credentials without hijacking active Gemini primary
    client = _make_client(tmp_path)
    client.put(
        "/api/settings",
        json={
            "values": {
                "compute_mode": "byok",
                "reasoning_provider": "gemini",
                "cleaning_provider": "gemini",
                "search_provider": "gemini_search",
                "gemini_api_key": "AIza-valid-gemini",
                "gemini_model": "gemini-4-carbon",
            }
        },
    )

    class _StubCli:
        def __init__(self, pid: str, key: str, model: str, fail: bool = False):
            self.provider_id = pid
            self.provider_label = "ChatGPT" if pid == "chatgpt" else "Gemini"
            self.api_key = key
            self.model = model
            self.base_url = "https://example.test"
            self.enable_search = False
            self._fail = fail

        async def generate(self, **kwargs):
            if self._fail:
                raise RuntimeError("ChatGPT API 错误 (401): invalid_api_key")
            return LLMResponse(text="OK", provider=self.provider_id, model=self.model)

    class _DisabledSearch:
        enabled = False

    def _fake_build(s: dict):
        pid = s.get("reasoning_provider", "gemini")
        if pid == "chatgpt":
            k = s.get("chatgpt_api_key", "")
            c = _StubCli("chatgpt", k, s.get("chatgpt_model", "gpt-6.3-astra"), fail=(k == "sk-bad"))
            return c, c, _DisabledSearch()
        k = s.get("gemini_api_key", "")
        c = _StubCli("gemini", k, s.get("gemini_model", "gemini-4-carbon"))
        return c, c, _DisabledSearch()

    def _fake_stress(s: dict, primary):
        sp = s.get("stress_tester_provider", "same")
        if sp == "chatgpt":
            k = s.get("chatgpt_api_key", "")
            return _StubCli("chatgpt", k, s.get("chatgpt_model", "gpt-6.3-astra"), fail=(k == "sk-bad")), "chatgpt", True
        return primary, "gemini", False

    monkeypatch.setattr("src.app.server.build_clients_from_settings", _fake_build)
    monkeypatch.setattr("src.app.server.build_stress_tester_client_from_settings", _fake_stress)

    r_chat_save = client.post(
        "/api/settings/verify-and-save",
        json={
            "values": {
                "chatgpt_api_key": "sk-good-openai-key",
                "chatgpt_model": "gpt-6.3-astra",
                "chatgpt_fast_model": "gpt-6.3-astra",
            },
            "verify_provider_id": "chatgpt",
        },
    )
    assert r_chat_save.status_code == 200
    assert r_chat_save.json()["ok"] is True and r_chat_save.json()["saved"] is True
    cur_s = client.app.state.db.get_all_settings()
    assert cur_s["reasoning_provider"] == "gemini"  # Primary stayed Gemini!
    assert cur_s["chatgpt_api_key"] == "sk-good-openai-key"

    # 3. Heterogeneous role assignment pings BOTH Gemini and ChatGPT (blocks bad ChatGPT key, allows valid pair)
    r_bad_role = client.post(
        "/api/settings/verify-and-save",
        json={
            "values": {
                "reasoning_provider": "gemini",
                "stress_tester_provider": "chatgpt",
                "chatgpt_api_key": "sk-bad",
            }
        },
    )
    assert r_bad_role.json()["ok"] is False
    assert r_bad_role.json()["saved"] is False
    assert r_bad_role.json()["results"]["stress_tester"]["ok"] is False

    r_good_role = client.post(
        "/api/settings/verify-and-save",
        json={
            "values": {
                "reasoning_provider": "gemini",
                "stress_tester_provider": "chatgpt",
            }
        },
    )
    assert r_good_role.json()["ok"] is True and r_good_role.json()["saved"] is True
    assert r_good_role.json()["results"]["stress_tester"]["ok"] is True
    assert r_good_role.json()["settings"]["resolved_stress_provider"] == "chatgpt"

    # 4. Multi-model cost label joins distinct reasoning models cleanly
    sum_hetero = summarize_token_usage_record(
        {
            "calls": [
                {"stage": "thesis_architect", "provider": "gemini", "model": "gemini-4-carbon", "prompt_tokens": 20000, "completion_tokens": 2000},
                {"stage": "stress_tester", "provider": "chatgpt", "model": "gpt-6.3-astra", "prompt_tokens": 22000, "completion_tokens": 3000},
                {"stage": "regime_arbiter", "provider": "gemini", "model": "gemini-4-carbon", "prompt_tokens": 24000, "completion_tokens": 2000},
            ],
            "search": {"calls": 4, "provider": "gemini_search", "by_provider": {"gemini_search": 3, "chatgpt_search": 1}},
        }
    )
    assert sum_hetero["gemini"]["model"] == "gemini-4-carbon + gpt-6.3-astra"
    assert sum_hetero["total_cost_cny"] > 0


def _build_fake_cloud_transport():
    import json
    import httpx

    state = {
        "next_uid": 1,
        "users_by_email": {},
        "users_by_token": {},
        "portfolios": {},
        "deliberations": {},
    }

    def _handler(request: httpx.Request) -> httpx.Response:
        path = request.url.path
        if path.startswith("/lights-pay/"):
            path = path[len("/lights-pay"):]
        method = request.method.upper()
        body = json.loads(request.content.decode("utf-8")) if request.content else {}
        auth = request.headers.get("Authorization", "")
        tok = auth[7:].strip() if auth.lower().startswith("bearer ") else ""

        if method == "POST" and path == "/v1/auth/register":
            email = str(body.get("email") or "").strip().lower()
            if email in state["users_by_email"]:
                return httpx.Response(400, json={"detail": "该邮箱已注册"})
            uid = state["next_uid"]
            state["next_uid"] += 1
            user = {"id": uid, "email": email, "password": body.get("password"), "balance_credits": 0}
            token = f"tok-user-{uid}"
            state["users_by_email"][email] = user
            state["users_by_token"][token] = user
            state["portfolios"][uid] = {"initialized": False, "revision": 0, "watchlist": [], "trades": []}
            state["deliberations"][uid] = {"revision": 0, "items": {}}
            return httpx.Response(200, json={"token": token, "user": user})

        if method == "POST" and path == "/v1/auth/login":
            email = str(body.get("email") or "").strip().lower()
            user = state["users_by_email"].get(email)
            if not user or user["password"] != body.get("password"):
                return httpx.Response(401, json={"detail": "邮箱或密码错误"})
            token = f"tok-user-{user['id']}"
            state["users_by_token"][token] = user
            state["deliberations"].setdefault(user["id"], {"revision": 0, "items": {}})
            return httpx.Response(200, json={"token": token, "user": user})

        user = state["users_by_token"].get(tok)
        if not user:
            return httpx.Response(401, json={"detail": "未登录"})
        uid = user["id"]
        port = state["portfolios"][uid]
        delib = state["deliberations"].setdefault(uid, {"revision": 0, "items": {}})

        if method == "GET" and path == "/v1/auth/me":
            return httpx.Response(
                200,
                json={"user": user, "store_url": "https://stop-dreaming.com/lights-pay", "ledger": []},
            )

        if method == "POST" and path == "/v1/portfolio/bind-or-pull":
            if port["initialized"]:
                return httpx.Response(200, json={**port, "sync_action": "pulled_from_cloud"})
            wl = list(body.get("local_watchlist") or [])
            tr = list(body.get("local_trades") or [])
            if body.get("can_seed_cloud", True) and (wl or tr):
                port["initialized"] = True
                port["revision"] = 1
                port["watchlist"] = wl
                port["trades"] = tr
                return httpx.Response(200, json={**port, "sync_action": "bound_local_to_cloud"})
            return httpx.Response(200, json={**port, "sync_action": "empty_uninitialized"})

        if method == "GET" and path == "/v1/portfolio":
            known = request.url.params.get("known_revision")
            if not port["initialized"]:
                return httpx.Response(200, json={**port, "deliberation_revision": delib["revision"]})
            if known is not None and int(known) == port["revision"]:
                return httpx.Response(
                    200,
                    json={
                        "not_modified": True,
                        "initialized": True,
                        "revision": port["revision"],
                        "deliberation_revision": delib["revision"],
                    },
                )
            return httpx.Response(200, json={**port, "deliberation_revision": delib["revision"]})

        if method == "PUT" and path == "/v1/portfolio":
            port["initialized"] = True
            port["revision"] += 1
            port["watchlist"] = list(body.get("watchlist") or [])
            port["trades"] = list(body.get("trades") or [])
            return httpx.Response(200, json=port)

        if method == "POST" and path == "/v1/deliberations/push":
            ups = list(body.get("upserts") or [])
            dels = list(body.get("deletes") or [])
            if not ups and not dels:
                return httpx.Response(200, json={"revision": delib["revision"], "applied_upserts": 0, "applied_deletes": 0})
            delib["revision"] += 1
            rev = delib["revision"]
            for u in ups:
                key = (u["entity_type"], u["cloud_uid"])
                delib["items"][key] = {
                    "entity_type": u["entity_type"],
                    "cloud_uid": u["cloud_uid"],
                    "symbol": u.get("symbol") or "",
                    "deleted": False,
                    "updated_rev": rev,
                    "payload": u.get("payload") or {},
                }
            for d in dels:
                key = (d["entity_type"], d["cloud_uid"])
                delib["items"][key] = {
                    "entity_type": d["entity_type"],
                    "cloud_uid": d["cloud_uid"],
                    "symbol": d.get("symbol") or "",
                    "deleted": True,
                    "updated_rev": rev,
                    "payload": {},
                }
            return httpx.Response(200, json={"revision": rev, "applied_upserts": len(ups), "applied_deletes": len(dels)})

        if method == "GET" and path == "/v1/deliberations/changes":
            since = int(request.url.params.get("since_revision") or 0)
            if since >= delib["revision"]:
                return httpx.Response(200, json={"not_modified": True, "revision": delib["revision"], "items": []})
            out_items = [
                v
                for v in delib["items"].values()
                if (since == 0 and not v["deleted"]) or (since > 0 and v["updated_rev"] > since)
            ]
            out_items.sort(key=lambda x: x["updated_rev"])
            return httpx.Response(200, json={"not_modified": False, "revision": delib["revision"], "items": out_items})

        return httpx.Response(404, json={"detail": f"Unhandled {method} {path}"})

    return httpx.MockTransport(_handler), state


def test_cloud_account_portfolio_sync_desktop_and_multi_user_web(tmp_path: Path) -> None:
    transport, cloud_state = _build_fake_cloud_transport()

    # --- A. Desktop Device 1: curate watchlist + holding before registering -> auto-binds on register ---
    desktop1_app = create_app(db_path=tmp_path / "desktop1.db", enable_live_quotes=False, multi_user_web=False)
    desktop1_app.state.cloud_http_transport = transport
    d1 = TestClient(desktop1_app)

    assert d1.post(
        "/api/watchlist",
        json={"symbol": "600519", "name": "贵州茅台", "initial_shares": 100, "initial_cost": 1500.0},
    ).status_code == 201

    reg_res = d1.post("/api/cloud/register", json={"email": "investor@example.com", "password": "secret123"})
    assert reg_res.status_code == 200
    assert reg_res.json()["portfolio_sync"]["sync_action"] == "bound_local_to_cloud"
    assert cloud_state["portfolios"][1]["revision"] == 1
    assert len(cloud_state["portfolios"][1]["watchlist"]) == 1
    assert len(cloud_state["portfolios"][1]["trades"]) == 1

    # Adding a 2nd stock while logged in pushes immediately to cloud (revision -> 2)
    assert d1.post("/api/watchlist", json={"symbol": "300750", "name": "宁德时代"}).status_code == 201
    assert cloud_state["portfolios"][1]["revision"] == 2
    assert [w["symbol"] for w in cloud_state["portfolios"][1]["watchlist"]] == ["600519", "300750"]

    # --- B. Multi-User Web Server: public showcase isolation + multi-browser independent login ---
    web_app = create_app(db_path=tmp_path / "server" / "app.db", enable_live_quotes=False, multi_user_web=True)
    web_app.state.cloud_http_transport = transport
    # Seed public showcase DB with 1 showcase stock and a server-side secret API key that MUST NEVER leak to guests
    web_app.state.db.update_settings({"gemini_api_key": "AIzaServerPrivateKey999999"})
    with web_app.state.db.connect() as conn:
        conn.execute(
            """
            INSERT INTO watchlist (symbol, name, market, industry, note, sort_order, created_at, updated_at)
            VALUES ('601975', '招商南油', 'sh', '航运', '', 1, '2026-12-20', '2026-12-20')
            """
        )

    guest_browser = TestClient(web_app)
    g_wl = guest_browser.get("/api/watchlist?refresh_quotes=false").json()
    assert [it["symbol"] for it in g_wl["items"]] == ["601975"]
    g_settings = guest_browser.get("/api/settings").json()["settings"]
    assert g_settings["web_guest_readonly"] is True
    assert g_settings["has_gemini_api_key"] is False  # Never leaks server BYOK key!
    # Guest write blocked with X-Auth-Required header
    g_add = guest_browser.post("/api/watchlist", json={"symbol": "000001", "name": "平安银行"})
    assert g_add.status_code == 401
    assert g_add.headers.get("X-Auth-Required") == "cloud_account"

    # Browser A logs into `investor@example.com` on Web -> automatically pulls 600519 (100 shares) & 300750!
    browser_a = TestClient(web_app)
    login_a = browser_a.post("/api/cloud/login", json={"email": "investor@example.com", "password": "secret123"})
    assert login_a.status_code == 200
    assert login_a.json()["portfolio_sync"]["sync_action"] == "pulled_from_cloud"
    wl_a = browser_a.get("/api/watchlist?refresh_quotes=false").json()
    assert [it["symbol"] for it in wl_a["items"]] == ["600519", "300750"]
    assert wl_a["items"][0]["position"]["shares"] == 100.0

    # Browser B registers a different account `other@example.com` on Web -> completely isolated, does NOT inherit 601975 showcase or User A's stocks!
    browser_b = TestClient(web_app)
    reg_b = browser_b.post("/api/cloud/register", json={"email": "other@example.com", "password": "secret456"})
    assert reg_b.status_code == 200
    wl_b = browser_b.get("/api/watchlist?refresh_quotes=false").json()
    assert wl_b["items"] == []

    # Browser A adds 002594 on Web -> Desktop 1 refreshes `/api/watchlist` and automatically pulls 002594!
    assert browser_a.post("/api/watchlist", json={"symbol": "002594", "name": "比亚迪"}).status_code == 201
    from src.portfolio_sync import pull_cloud_portfolio_if_updated_sync

    assert pull_cloud_portfolio_if_updated_sync(desktop1_app.state.db, force=True, transport=transport) is True
    wl_d1 = d1.get("/api/watchlist?refresh_quotes=false").json()
    assert [it["symbol"] for it in wl_d1["items"]] == ["600519", "300750", "002594"]

    # --- C. User-selectable Logout choices (`keep_local_data=True` vs `keep_local_data=False`) ---
    # 1) Logout keeping local copy on Desktop 1
    out_keep = d1.post("/api/cloud/logout", json={"keep_local_data": True})
    assert out_keep.status_code == 200
    assert len(d1.get("/api/watchlist?refresh_quotes=false").json()["items"]) == 3

    # Re-login then logout clearing local personal data on Desktop 1
    assert d1.post("/api/cloud/login", json={"email": "investor@example.com", "password": "secret123"}).status_code == 200
    out_clear = d1.post("/api/cloud/logout", json={"keep_local_data": False})
    assert out_clear.status_code == 200
    assert d1.get("/api/watchlist?refresh_quotes=false").json()["items"] == []

    # Re-login restores all 3 stocks + 100-share holding from cloud!
    assert d1.post("/api/cloud/login", json={"email": "investor@example.com", "password": "secret123"}).status_code == 200
    restored = d1.get("/api/watchlist?refresh_quotes=false").json()
    assert [it["symbol"] for it in restored["items"]] == ["600519", "300750", "002594"]
    assert restored["items"][0]["position"]["shares"] == 100.0

    # 2) On Web Browser A: logout with `keep_local_data=False` returns to public showcase (601975) without hurting Guest Browser or cloud data
    web_out_clear = browser_a.post("/api/cloud/logout", json={"keep_local_data": False})
    assert web_out_clear.status_code == 200
    assert [it["symbol"] for it in browser_a.get("/api/watchlist?refresh_quotes=false").json()["items"]] == ["601975"]


def test_cloud_account_deliberations_lifecycle_sync_across_devices(tmp_path: Path) -> None:
    import json
    from src.portfolio_sync import pull_cloud_portfolio_if_updated_sync

    transport, cloud_state = _build_fake_cloud_transport()

    # 1. Desktop 1 has a full deliberation chain (`v1` + `v2` revision + midweek check + weekend review + empirical memory + run log)
    d1_app = create_app(db_path=tmp_path / "d1_delib.db", enable_live_quotes=False, multi_user_web=False)
    d1_app.state.cloud_http_transport = transport
    d1 = TestClient(d1_app)

    assert d1.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台"}).status_code == 201
    with d1_app.state.db.connect() as conn:
        c1 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status, architecture_ver,
                thesis_json, stress_test_json, arbiter_json, position_advice_json,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price, invalidation_triggers_json, created_at
            ) VALUES (?, ?, 1, NULL, 'REVISED', 'stresstest_v3', ?, ?, ?, ?, '小吃一口', 'UP', -1.2, 4.5, 76, 1480.0, 1565.0, '["跌破1470"]', '2026-12-20T20:00:00')
            """,
            (
                "600519",
                "2026-W52 (12/21~12/25)",
                json.dumps({"executive_summary": "春节备货主线"}, ensure_ascii=False),
                json.dumps({"overall_fragility_verdict": "中等韧性"}, ensure_ascii=False),
                json.dumps({"verdict_summary": "赔率占优", "payoff_ledger": {"expected_return_pct": 1.65, "omega_ratio": 1.92}}, ensure_ascii=False),
                json.dumps({"core_strategy": "分批低吸"}, ensure_ascii=False),
            ),
        )
        v1_id = int(c1.lastrowid)
        c2 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status, architecture_ver,
                arbiter_json, lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price, invalidation_triggers_json, created_at
            ) VALUES (?, ?, 2, ?, 'COMPLETED', 'stresstest_v3', ?, '震荡磨人', 'NEUTRAL', -2.0, 2.0, 68, 1465.0, 1535.0, '["放量破位"]', '2026-12-23T15:10:00')
            """,
            (
                "600519",
                "2026-W52 (12/21~12/25)",
                v1_id,
                json.dumps({"verdict_summary": "周中转入震荡防守", "payoff_ledger": {"expected_return_pct": 0.12, "omega_ratio": 1.05}}, ensure_ascii=False),
            ),
        )
        v2_id = int(c2.lastrowid)
        conn.execute(
            """
            INSERT INTO debate_runs (symbol, stock_name, custom_focus, status, current_step, progress_pct, prediction_id, logs_json, started_at, finished_at)
            VALUES ('600519', '贵州茅台', '批价', 'COMPLETED', 'done', 100, ?, '[{"step":"done","msg":"ok"}]', '2026-12-20T19:58:00', '2026-12-20T20:00:00')
            """,
            (v1_id,),
        )
        conn.execute(
            """
            INSERT INTO midweek_checks (prediction_id, symbol, check_time, current_price, pct_since_pred, trigger_hit, severity, active_regime, summary, revised_prediction_id)
            VALUES (?, '600519', '2026-12-23T15:05:00', 1475.0, -1.8, 1, 'WARNING', 'BASE', '触及支撑下沿已触发修正', ?)
            """,
            (v1_id, v2_id),
        )
        cr = conn.execute(
            """
            INSERT INTO weekly_reviews (prediction_id, symbol, week_label, actual_open, actual_close, actual_high, actual_low, actual_pct, direction_hit, range_hit, v1_direction_hit, v1_range_hit, judge_score, review_markdown, created_at)
            VALUES (?, '600519', '2026-W52 (12/21~12/25)', 1500.0, 1495.0, 1520.0, 1472.0, -0.33, 0, 1, 0, 1, 78.0, '区间命中但方向偏平', '2026-12-25T16:00:00')
            """,
            (v1_id,),
        )
        rev_id = int(cr.lastrowid)
        conn.execute(
            """
            INSERT INTO stock_memories (symbol, source_review_id, lesson, category, confidence_tier, origin_week, memory_kind, active, created_at)
            VALUES ('600519', ?, '节前批价传导存在一周滞后', 'FLOW', 'STRUCTURAL', '2026-W52', 'EMPIRICAL_MISS', 1, '2026-12-25T16:00:00')
            """,
            (rev_id,),
        )

    # Registering on Desktop 1 binds both watchlist AND all 5 deliberation records to the server!
    reg = d1.post("/api/cloud/register", json={"email": "delib@example.com", "password": "password123"})
    assert reg.status_code == 200
    assert reg.json()["portfolio_sync"]["prediction_count"] == 2
    assert cloud_state["deliberations"][1]["revision"] == 1
    assert len(cloud_state["deliberations"][1]["items"]) == 5

    # 2. Web Server Browser logs into `delib@example.com` -> receives full `v1 -> v2` chain, check, review, memory & scoreboard!
    web_app = create_app(db_path=tmp_path / "web_srv" / "public.db", enable_live_quotes=False, multi_user_web=True)
    web_app.state.cloud_http_transport = transport
    web_browser = TestClient(web_app)
    assert web_browser.post("/api/cloud/login", json={"email": "delib@example.com", "password": "password123"}).status_code == 200

    web_preds = web_browser.get("/api/predictions?symbol=600519").json()["items"]
    assert len(web_preds) == 2
    by_ver = {p["version"]: p for p in web_preds}
    assert by_ver[2]["parent_id"] == by_ver[1]["id"]
    assert by_ver[1]["lights_rating"] == "小吃一口"
    assert by_ver[2]["lights_rating"] == "震荡磨人"

    detail_v1 = web_browser.get(f"/api/predictions/{by_ver[1]['id']}").json()["prediction"]
    assert len(detail_v1["versions"]) == 2
    assert len(detail_v1["midweek_checks"]) == 1
    assert detail_v1["midweek_checks"][0]["revised_prediction_id"] == by_ver[2]["id"]
    assert detail_v1["weekly_review"]["judge_score"] == 78.0
    assert len(detail_v1["run_logs"]) == 1

    sb = web_browser.get("/api/reviews/scoreboard?symbol=600519").json()
    assert sb["stats"]["total_reviews"] == 1
    assert len(sb["memories"]) == 1
    assert "批价传导" in sb["memories"][0]["lesson"]

    # 3. Deleting `v2` on Web Browser propagates tombstone to Desktop 1 on next refresh!
    assert web_browser.delete(f"/api/predictions/{by_ver[2]['id']}").status_code == 200
    assert pull_cloud_portfolio_if_updated_sync(d1_app.state.db, force=True, transport=transport) is True
    d1_preds_after = d1.get("/api/predictions?symbol=600519").json()["items"]
    assert [p["version"] for p in d1_preds_after] == [1]


