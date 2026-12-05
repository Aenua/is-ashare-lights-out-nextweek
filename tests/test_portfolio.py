"""Unit tests for deterministic A-share portfolio ledger calculations."""

import pytest

from src.portfolio import FeeConfig, compute_position, estimate_a_share_fee


def test_fee_estimation_buy_and_sell() -> None:
    cfg = FeeConfig(commission_rate=0.00025, min_commission=5.0, stamp_duty_rate=0.0005, transfer_fee_rate=0.00001)
    # 10,000 RMB buy: min commission 5.0 + transfer 0.1 = 5.10
    assert estimate_a_share_fee("BUY", 10000, cfg) == 5.10
    # 100,000 RMB sell: comm 25 + stamp 50 + transfer 1 = 76.00
    assert estimate_a_share_fee("SELL", 100000, cfg) == 76.00
    assert estimate_a_share_fee("INIT", 100000, cfg) == 0.0


def test_init_buy_sell_do_t_and_dividend() -> None:
    trades = [
        {"trade_type": "INIT", "shares": 1000, "price": 10.0, "amount": 10000.0, "fee": 0.0},
        {"trade_type": "BUY", "shares": 1000, "price": 12.0, "amount": 12000.0, "fee": 10.0},
        # After buy: 2000 shares, total cost = 22010 -> avg_cost = 11.005
        {"trade_type": "SELL", "shares": 1000, "price": 15.0, "amount": 15000.0, "fee": 15.0},
        # Sold 1000: net proceeds = 14985, cost = 11005 -> realized = +3980
        # Remaining 1000 shares: avg_cost stays 11.005, diluted_cost = (22010 - 14985) / 1000 = 7.025
        {"trade_type": "DIVIDEND", "shares": 0, "price": 0, "amount": 500.0, "fee": 50.0},
        # Net dividend = +450 -> realized = 4430, diluted_cost = (22010 - 14985 - 450) / 1000 = 6.575
    ]
    pos = compute_position("600519", trades)
    assert pos.shares == pytest.approx(1000.0)
    assert pos.avg_cost == pytest.approx(11.005)
    assert pos.realized_pnl == pytest.approx(4430.0)
    assert pos.diluted_cost == pytest.approx(6.575)

    snap = pos.with_market_price(14.0)
    assert snap["market_value"] == 14000.0
    assert snap["unrealized_pnl"] == 2995.0
    assert snap["total_pnl"] == 7425.0


def test_bonus_shares_and_full_liquidation() -> None:
    trades = [
        {"trade_type": "BUY", "shares": 1000, "price": 20.0, "amount": 20000.0, "fee": 0.0},
        {"trade_type": "BONUS", "shares": 1000, "price": 0.0, "amount": 0.0, "fee": 0.0},
        {"trade_type": "SELL", "shares": 2000, "price": 12.0, "amount": 24000.0, "fee": 20.0},
    ]
    pos = compute_position("000001", trades)
    assert pos.shares == 0.0
    assert pos.avg_cost == 0.0
    assert pos.diluted_cost == 0.0
    assert pos.realized_pnl == pytest.approx(3980.0)


def test_oversell_raises_value_error() -> None:
    trades = [
        {"trade_type": "BUY", "shares": 500, "price": 10.0, "amount": 5000.0, "fee": 5.0},
        {"trade_type": "SELL", "shares": 600, "price": 11.0, "amount": 6600.0, "fee": 10.0},
    ]
    with pytest.raises(ValueError, match="超过当前持仓"):
        compute_position("300750", trades)
