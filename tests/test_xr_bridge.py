"""Unit tests for the PICO Spatial XR Python bridge (`src/xr_bridge.py`)."""

from __future__ import annotations

import json
from pathlib import Path

from src.xr_bridge import (
    MAX_SPATIAL_WIDGETS,
    WIDGET_CATALOG_BY_KEY,
    WIDGET_SOURCE_CATALOG,
    _normalize_widget_card,
    call_json,
)


def _rpc(action: str, payload: dict | None = None) -> dict:
    raw = call_json(action, json.dumps(payload or {}, ensure_ascii=False))
    parsed = json.loads(raw)
    assert parsed["ok"] is True, f"RPC {action} failed: {parsed}"
    return parsed["data"]


def test_xr_runtime_init_watchlist_and_t1_ledger(tmp_path: Path) -> None:
    init_res = _rpc(
        "init_runtime",
        {
            "app_data_dir": str(tmp_path),
            "seed_defaults": True,
            "enable_live_quotes": False,
        },
    )
    assert init_res["widget_catalog_count"] == 45

    wl = _rpc("list_watchlist", {"refresh_quotes": False})
    assert len(wl["items"]) == 39
    expected_top_9 = [
        "601975",
        "002414",
        "688522",
        "601890",
        "600372",
        "000519",
        "600764",
        "002389",
        "600506",
    ]
    assert [x["symbol"] for x in wl["items"][:9]] == expected_top_9
    by_sym = {x["symbol"]: x for x in wl["items"]}
    assert by_sym["601975"]["min_lot"] == 100
    assert by_sym["688522"]["min_lot"] == 200
    assert by_sym["688522"]["limit_pct"] == 20
    assert by_sym["601975"]["latest_prediction"] is not None

    # Verify full online report `prediction_detail` payload and version payoff metrics are returned by `get_near_stage_cards`
    near_601975 = _rpc("get_near_stage_cards", {"symbol": "601975"})
    assert near_601975["has_prediction"] is True
    assert near_601975["prediction_detail"]["id"] > 0
    assert len(near_601975["prediction_detail"]["versions"]) >= 1
    assert all(
        v.get("expected_return_pct") is not None and v.get("payoff_asymmetry_ratio") is not None
        for v in near_601975["versions"]
    )

    # Reorder watchlist via long-press drag persistence RPC
    reordered = list(reversed([x["symbol"] for x in wl["items"]]))
    reorder_res = _rpc("reorder_watchlist", {"symbols": reordered})
    assert reorder_res["order"] == reordered
    wl_after = _rpc("list_watchlist", {"refresh_quotes": False})
    assert [x["symbol"] for x in wl_after["items"]] == reordered

    # Add a new stock with initial shares, then buy on the active effective session date (T+1 locked)
    _rpc(
        "add_watchlist",
        {
            "symbol": "002594",
            "name": "比亚迪",
            "initial_shares": 200,
            "initial_cost": 250.0,
            "initial_date": "2026-12-01",
        },
    )
    eff_session_date = _rpc("list_trades", {"symbol": "002594"})["position"]["as_of_date"]
    trade_res = _rpc(
        "record_trade",
        {
            "symbol": "002594",
            "trade_type": "BUY",
            "trade_date": eff_session_date,
            "shares": 100,
            "price": 260.0,
        },
    )
    pos = trade_res["position"]
    assert pos["shares"] == 300.0
    assert pos["sellable_shares"] == 200.0
    assert pos["t1_locked_shares"] == 100.0


def test_xr_multi_stock_panels_and_near_stage_5_cards(tmp_path: Path) -> None:
    _rpc(
        "init_runtime",
        {
            "app_data_dir": str(tmp_path),
            "seed_defaults": True,
            "enable_live_quotes": False,
        },
    )

    panels_res = _rpc("get_multi_stock_panels", {"symbols": ["600519", "300750"], "period": "day"})
    assert len(panels_res["panels"]) == 2
    assert [p["symbol"] for p in panels_res["panels"]] == ["600519", "300750"]

    # Unpredicted stock returns 5 placeholder stage cards
    empty_stage = _rpc("get_near_stage_cards", {"symbol": "600519"})
    assert empty_stage["has_prediction"] is False
    assert [c["key"] for c in empty_stage["cards"]] == [
        "BULL",
        "BEAR",
        "VERDICT",
        "PLAYBOOK_T1",
        "REVIEW",
    ]

    # Insert a completed prediction and verify all 5 near-ground cards hydrate cleanly
    from src.xr_bridge import _RUNTIME

    db = _RUNTIME.require_db()
    with db.connect() as conn:
        conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, status,
                bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json, lights_rating, expected_direction,
                expected_low_pct, expected_high_pct, confidence,
                support_price, resistance_price, invalidation_triggers_json, created_at
            ) VALUES (?, ?, 1, 'COMPLETED', ?, ?, ?, ?, ?, ?, ?, ?, 'UP', -1.5, 4.8, 76, 1480.0, 1590.0, ?, '2026-12-14T20:00:00')
            """,
            (
                "600519",
                "2026-W51 (12/14~12/18)",
                json.dumps({"core_thesis": "批价企稳叠加春节备货催化", "confidence": 78}),
                json.dumps({"core_thesis": "商务需求恢复斜率仍待验证", "confidence": 64}),
                json.dumps({"key_disputes": [{"topic": "批价库存"}]}),
                json.dumps({"final_summary": "渠道库存良性，看多支撑明确", "confidence": 80}),
                json.dumps({"final_summary": "宏观消费弹性受限", "confidence": 62}),
                json.dumps({"lights_rating": "小吃一口", "verdict_summary": "下有估值底，上看备货脉冲"}),
                json.dumps({"core_strategy": "回踩1490附近分批低吸"}),
                "小吃一口",
                json.dumps(["放量跌破1465元"]),
            ),
        )

    stage = _rpc("get_near_stage_cards", {"symbol": "600519"})
    assert stage["has_prediction"] is True
    assert stage["lights_rating"] == "小吃一口"
    cards_by_key = {c["key"]: c for c in stage["cards"]}
    assert cards_by_key["VERDICT"]["tone"] == "bull"
    assert "1480" in cards_by_key["VERDICT"]["subline"]
    assert "渠道库存良性" in cards_by_key["BULL"]["headline"]


def test_xr_45_sources_catalog_normalizer_and_spatial_anchors(tmp_path: Path) -> None:
    _rpc(
        "init_runtime",
        {
            "app_data_dir": str(tmp_path),
            "seed_defaults": True,
            "enable_live_quotes": False,
        },
    )

    cat = _rpc("list_widget_catalog")
    assert len(cat["items"]) == 45
    assert len(WIDGET_SOURCE_CATALOG) == 45
    valid_templates = {"METRIC_TICKER", "FLOW_BAR", "TIMELINE_FEED", "TABLE_RANK", "RISK_RADAR", "MINI_CHART"}

    # Every single one of the 45 sources must normalize cleanly on both ok & failed payloads
    for key, spec in WIDGET_CATALOG_BY_KEY.items():
        assert spec["template"] in valid_templates
        ok_card = _normalize_widget_card(key, {"status": "ok"}, symbol="600519", stock_name="贵州茅台")
        fail_card = _normalize_widget_card(key, {"status": "failed", "error": "模拟超时"}, symbol="600519", stock_name="贵州茅台")
        assert ok_card["source_key"] == key
        assert fail_card["status"] == "failed"

    # Create GLOBAL, FOLLOW_FOCUS, and PINNED spatial widgets and persist WorldAnchor pose
    w1 = _rpc("create_spatial_widget", {"source_key": "cls_telegraph", "anchor_uuid": "uuid-wall-1"})["widget"]
    assert w1["bind_mode"] == "GLOBAL"
    assert w1["anchor_uuid"] == "uuid-wall-1"

    w2 = _rpc("create_spatial_widget", {"source_key": "em_fund_flow", "bind_mode": "FOLLOW_FOCUS"})["widget"]
    assert w2["bind_mode"] == "FOLLOW_FOCUS"

    w3 = _rpc(
        "create_spatial_widget",
        {"source_key": "em_lhb_desks", "bind_mode": "PINNED", "pinned_symbol": "300750"},
    )["widget"]
    assert w3["pinned_symbol"] == "300750"

    updated = _rpc(
        "update_spatial_widget_pose",
        {"id": w2["id"], "anchor_uuid": "uuid-desk-2", "pos_x": -0.65, "pos_y": 1.2, "pos_z": -1.35, "rot_yaw": 18.5},
    )["widget"]
    assert updated["anchor_uuid"] == "uuid-desk-2"
    assert updated["pos_x"] == -0.65
    assert updated["rot_yaw"] == 18.5

    batch = _rpc("fetch_widgets_batch", {"focus_symbol": "600519"})
    assert len(batch["items"]) == 3
    targets = {x["id"]: x["card"]["target_label"] for x in batch["items"]}
    assert targets[w1["id"]] == "全市场"
    assert "600519" in targets[w2["id"]]
    assert "300750" in targets[w3["id"]]

    # Enforce MAX_SPATIAL_WIDGETS cap
    for idx in range(MAX_SPATIAL_WIDGETS - 3):
        _rpc("create_spatial_widget", {"source_key": "benchmarks"})
    over_raw = json.loads(call_json("create_spatial_widget", json.dumps({"source_key": "benchmarks"})))
    assert over_raw["ok"] is False
    assert str(MAX_SPATIAL_WIDGETS) in over_raw["error"]


def test_xr_eight_providers_settings_and_verify_and_save(tmp_path: Path, monkeypatch) -> None:
    from src.config import UNRECOMMENDED_MODELS_WARNING
    from src.llm.clients import GeminiSearchClient, LLMResponse

    _rpc(
        "init_runtime",
        {
            "app_data_dir": str(tmp_path),
            "seed_defaults": True,
            "enable_live_quotes": False,
        },
    )

    gs = _rpc("get_settings")
    providers = gs["providers"]
    assert [p["id"] for p in providers if p["tier"] == "primary"] == ["gemini", "chatgpt", "claude"]
    assert [p["id"] for p in providers if p["tier"] == "more"] == ["kimi", "qwen", "deepseek", "glm", "volcengine"]
    assert gs["unrecommended_warning"] == UNRECOMMENDED_MODELS_WARNING

    # Missing key blocks verify_and_save_settings without corrupting DB
    fail_res = _rpc(
        "verify_and_save_settings",
        {
            "verify": True,
            "values": {
                "reasoning_provider": "claude",
                "cleaning_provider": "claude",
                "claude_api_key": "",
                "claude_model": "claude-opus-5-5",
            },
        },
    )
    assert fail_res["ok"] is False
    assert fail_res["saved"] is False
    assert _rpc("get_settings")["settings"]["resolved_provider"] == "gemini"

    # Mock healthy Claude + Web Search clients and verify single-key save activates Claude end-to-end
    class _FakeClaude:
        api_key = "sk-ant-real-123456"
        model = "claude-opus-5-5"
        provider_id = "claude"
        provider_label = "Claude"
        enable_search = True

        async def generate(self, **kwargs):
            return LLMResponse(
                text="000001",
                provider="claude",
                model=self.model,
                web_search_requests=1 if kwargs.get("use_google_search") else 0,
                grounding_sources=[{"title": "sse.com.cn", "url": "https://www.sse.com.cn"}],
            )

        async def chat(self, **kwargs):
            return LLMResponse(text="OK", provider="claude", model="claude-haiku-5-5")

    fake_c = _FakeClaude()
    fake_s = GeminiSearchClient(model="claude-haiku-5-5", client_override=fake_c, provider_id="claude")
    monkeypatch.setattr("src.xr_bridge.build_clients_from_settings", lambda _s: (fake_c, fake_c, fake_s))

    ok_res = _rpc(
        "verify_and_save_settings",
        {
            "verify": True,
            "values": {
                "compute_mode": "byok",
                "reasoning_provider": "claude",
                "cleaning_provider": "claude",
                "search_provider": "claude_search",
                "claude_api_key": "sk-ant-real-123456",
                "claude_model": "claude-opus-5-5",
                "claude_fast_model": "claude-haiku-5-5",
            },
        },
    )
    assert ok_res["ok"] is True
    assert ok_res["saved"] is True
    assert ok_res["settings"]["resolved_provider"] == "claude"
    assert ok_res["settings"]["has_claude_api_key"] is True
    assert "****" in ok_res["settings"]["claude_api_key"]

    usage = _rpc("get_usage_summary")
    assert usage["active_providers"]["provider_id"] == "claude"
    assert usage["active_providers"]["provider_name"] == "Claude"


def test_xr_cloud_account_portfolio_sync_and_logout_choices(tmp_path: Path) -> None:
    from src.xr_bridge import _RUNTIME
    from tests.test_api import _build_fake_cloud_transport

    transport, cloud_state = _build_fake_cloud_transport()
    _RUNTIME.cloud_http_transport = transport
    try:
        # Pre-register an account on cloud with 2 personal stocks + 300-share holding
        cloud_state["users_by_email"]["xruser@example.com"] = {
            "id": 1,
            "email": "xruser@example.com",
            "password": "password123",
            "balance_credits": 500,
        }
        cloud_state["users_by_token"]["tok-user-1"] = cloud_state["users_by_email"]["xruser@example.com"]
        cloud_state["portfolios"][1] = {
            "initialized": True,
            "revision": 1,
            "watchlist": [
                {"symbol": "600519", "name": "贵州茅台", "market": "sh", "sort_order": 1},
                {"symbol": "300750", "name": "宁德时代", "market": "sz", "sort_order": 2},
            ],
            "trades": [
                {
                    "symbol": "600519",
                    "trade_type": "INIT",
                    "trade_date": "2026-12-01",
                    "shares": 300,
                    "price": 1510.0,
                    "amount": 453000.0,
                    "fee": 0.0,
                }
            ],
        }
        cloud_state["deliberations"][1] = {
            "revision": 1,
            "items": {
                ("prediction", "pred_600519_cloud_v1"): {
                    "entity_type": "prediction",
                    "cloud_uid": "pred_600519_cloud_v1",
                    "symbol": "600519",
                    "deleted": False,
                    "updated_rev": 1,
                    "payload": {
                        "symbol": "600519",
                        "week_label": "2026-W52 (12/21~12/25)",
                        "version": 1,
                        "parent_uid": "",
                        "status": "COMPLETED",
                        "architecture_ver": "stresstest_v3",
                        "arbiter_json": json.dumps(
                            {
                                "verdict_summary": "云端推演看多",
                                "payoff_ledger": {"expected_return_pct": 2.1, "omega_ratio": 2.35},
                            },
                            ensure_ascii=False,
                        ),
                        "lights_rating": "小吃一口",
                        "expected_direction": "UP",
                        "expected_low_pct": -1.0,
                        "expected_high_pct": 4.8,
                        "confidence": 79,
                        "support_price": 1485.0,
                        "resistance_price": 1575.0,
                        "invalidation_triggers_json": '["跌破1480"]',
                        "created_at": "2026-12-21T20:00:00",
                    },
                }
            },
        }

        # 1. XR boots with 39 pre-seeded default showcase stocks + 13 pre-seeded showcase predictions
        _rpc("init_runtime", {"app_data_dir": str(tmp_path), "seed_defaults": True, "enable_live_quotes": False})
        assert len(_rpc("list_watchlist", {"refresh_quotes": False})["items"]) == 39

        # 2. Logging into `xruser@example.com` overwrites pre-seeded stocks AND syncs the cloud 600519 prediction (without polluting cloud with 601975 showcase!)
        login_res = _rpc("cloud_login", {"email": "xruser@example.com", "password": "password123"})
        assert login_res["portfolio_sync"]["sync_action"] == "pulled_from_cloud"
        assert login_res["portfolio_sync"]["prediction_count"] == 1
        assert len(cloud_state["deliberations"][1]["items"]) == 1  # Zero showcase predictions leaked to cloud!

        wl = _rpc("list_watchlist", {"refresh_quotes": False})
        assert [x["symbol"] for x in wl["items"]] == ["600519", "300750"]
        assert wl["items"][0]["position"]["shares"] == 300.0
        assert wl["items"][0]["latest_prediction"]["lights_rating"] == "小吃一口"

        stage_600519 = _rpc("get_near_stage_cards", {"symbol": "600519"})
        assert stage_600519["has_prediction"] is True
        assert stage_600519["lights_rating"] == "小吃一口"

        # 3. Adding a stock on XR immediately pushes to cloud (revision -> 2)
        _rpc("add_watchlist", {"symbol": "002594", "name": "比亚迪"})
        assert cloud_state["portfolios"][1]["revision"] == 2
        assert [w["symbol"] for w in cloud_state["portfolios"][1]["watchlist"]] == ["600519", "300750", "002594"]

        # 4. Logout choice A (`keep_local_data=True`): keeps the 3 stocks AND synced 600519 prediction locally on headset
        _rpc("cloud_logout", {"keep_local_data": True})
        assert [x["symbol"] for x in _rpc("list_watchlist", {"refresh_quotes": False})["items"]] == ["600519", "300750", "002594"]
        assert _rpc("get_near_stage_cards", {"symbol": "600519"})["has_prediction"] is True

        # 5. Re-login then Logout choice B (`keep_local_data=False`): clears personal data & restores default showcase watchlist + showcase predictions!
        _rpc("cloud_login", {"email": "xruser@example.com", "password": "password123"})
        _rpc("cloud_logout", {"keep_local_data": False})
        after_clear = _rpc("list_watchlist", {"refresh_quotes": False})
        assert len(after_clear["items"]) == 39
        assert after_clear["summary"]["holding_count"] == 0
        assert _rpc("get_near_stage_cards", {"symbol": "600519"})["has_prediction"] is False
        assert _rpc("get_near_stage_cards", {"symbol": "601975"})["has_prediction"] is True
    finally:
        _RUNTIME.cloud_http_transport = None
