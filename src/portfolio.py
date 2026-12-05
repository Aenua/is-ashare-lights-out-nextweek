"""Deterministic A-share portfolio and trade ledger calculation engine."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Iterable, Mapping, Any


@dataclass(frozen=True)
class FeeConfig:
    commission_rate: float = 0.00025  # 万 2.5
    min_commission: float = 5.0       # 最低 5 元
    stamp_duty_rate: float = 0.0005   # 卖出印花税万 5
    transfer_fee_rate: float = 0.00001  # 过户费十万分之 1


@dataclass
class PositionSummary:
    symbol: str
    shares: float
    avg_cost: float           # 持仓均价（买入加权平均，清仓归 0）
    diluted_cost: float       # 摊薄成本（计入做 T 盈亏与分红，可能为负表示已回本赚出利润）
    cost_basis: float         # 当前剩余仓位按持仓均价计的成本
    realized_pnl: float       # 累计已实现盈亏（含卖出价差与现金分红，已扣手续费）
    total_fees: float         # 累计交易费用
    total_buy_amount: float   # 累计买入/期初投入金额（含费）
    total_sell_amount: float  # 累计卖出净回收金额（扣费后）
    total_dividends: float    # 累计现金分红净额
    trade_count: int

    def with_market_price(self, last_price: float | None) -> dict[str, Any]:
        market_value = round(self.shares * last_price, 2) if (last_price is not None and self.shares > 0) else 0.0
        unrealized_pnl = round(market_value - self.cost_basis, 2) if (last_price is not None and self.shares > 0) else 0.0
        unrealized_pnl_pct = (
            round((unrealized_pnl / self.cost_basis) * 100, 2)
            if (last_price is not None and self.shares > 0 and self.cost_basis > 0)
            else 0.0
        )
        total_pnl = round(self.realized_pnl + unrealized_pnl, 2)
        return {
            "symbol": self.symbol,
            "shares": round(self.shares, 4),
            "avg_cost": round(self.avg_cost, 4),
            "diluted_cost": round(self.diluted_cost, 4),
            "cost_basis": round(self.cost_basis, 2),
            "market_value": market_value,
            "unrealized_pnl": unrealized_pnl,
            "unrealized_pnl_pct": unrealized_pnl_pct,
            "realized_pnl": round(self.realized_pnl, 2),
            "total_pnl": total_pnl,
            "total_fees": round(self.total_fees, 2),
            "trade_count": self.trade_count,
        }


def estimate_a_share_fee(
    trade_type: str,
    amount: float,
    fee_config: FeeConfig | None = None,
) -> float:
    """Estimate standard A-share transaction fee for BUY / SELL."""
    cfg = fee_config or FeeConfig()
    kind = trade_type.upper()
    if kind not in {"BUY", "SELL"} or amount <= 0:
        return 0.0
    commission = max(amount * cfg.commission_rate, cfg.min_commission)
    transfer_fee = amount * cfg.transfer_fee_rate
    stamp_duty = amount * cfg.stamp_duty_rate if kind == "SELL" else 0.0
    return round(commission + transfer_fee + stamp_duty, 2)


def compute_position(symbol: str, trades: Iterable[Mapping[str, Any]]) -> PositionSummary:
    """Replay chronological trade events to compute exact A-share position state.

    Raises ValueError if a SELL exceeds currently held shares.
    """
    shares = 0.0
    avg_cost = 0.0
    realized_pnl = 0.0
    total_fees = 0.0
    total_buy_amount = 0.0
    total_sell_amount = 0.0
    total_dividends = 0.0
    trade_count = 0

    for row in trades:
        trade_count += 1
        kind = str(row["trade_type"]).upper()
        qty = float(row.get("shares") or 0.0)
        price = float(row.get("price") or 0.0)
        amount = float(row.get("amount") or (qty * price))
        fee = float(row.get("fee") or 0.0)
        total_fees += fee

        if kind in {"INIT", "BUY"}:
            if qty <= 0:
                raise ValueError(f"{kind} 交易股数必须大于 0")
            if price < 0 or amount < 0:
                raise ValueError(f"{kind} 交易价格或金额不能为负")
            gross_cost = amount + fee
            new_total_cost = shares * avg_cost + gross_cost
            shares += qty
            avg_cost = new_total_cost / shares if shares > 0 else 0.0
            total_buy_amount += gross_cost

        elif kind == "SELL":
            if qty <= 0:
                raise ValueError("卖出股数必须大于 0")
            if qty > shares + 1e-6:
                raise ValueError(f"卖出股数 ({qty:g}) 超过当前持仓 ({shares:g})")
            net_proceeds = amount - fee
            sold_cost = qty * avg_cost
            realized_pnl += net_proceeds - sold_cost
            total_sell_amount += net_proceeds
            shares = max(0.0, shares - qty)
            if shares <= 1e-6:
                shares = 0.0
                avg_cost = 0.0

        elif kind == "DIVIDEND":
            net_div = amount - fee
            realized_pnl += net_div
            total_dividends += net_div

        elif kind == "BONUS":
            if qty <= 0:
                raise ValueError("送转股数必须大于 0")
            existing_cost = shares * avg_cost
            shares += qty
            avg_cost = existing_cost / shares if shares > 0 else 0.0

        else:
            raise ValueError(f"不支持的交易类型: {kind}")

    cost_basis = shares * avg_cost
    if shares > 0:
        net_cash_out = total_buy_amount - total_sell_amount - total_dividends
        diluted_cost = net_cash_out / shares
    else:
        diluted_cost = 0.0

    return PositionSummary(
        symbol=symbol,
        shares=shares,
        avg_cost=avg_cost,
        diluted_cost=diluted_cost,
        cost_basis=cost_basis,
        realized_pnl=realized_pnl,
        total_fees=total_fees,
        total_buy_amount=total_buy_amount,
        total_sell_amount=total_sell_amount,
        total_dividends=total_dividends,
        trade_count=trade_count,
    )
