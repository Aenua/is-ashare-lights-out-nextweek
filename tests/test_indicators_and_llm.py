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
