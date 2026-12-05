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

    # Delete stock cascades trades
    del_res = client.delete("/api/watchlist/600519")
    assert del_res.status_code == 200
    wl = client.get("/api/watchlist?refresh_quotes=false").json()
    assert wl["summary"]["stock_count"] == 0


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
