"""FastAPI local backend for 《大A下周关灯吗？》 desktop client."""

from __future__ import annotations

from datetime import date
from pathlib import Path
from typing import Any

from fastapi import FastAPI, HTTPException, Query
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

from src.config import (
    DEFAULT_SETTINGS,
    SECRET_SETTING_KEYS,
    STATIC_DIR,
    sanitize_settings_for_client,
)
from src.data.quotes import fetch_tencent_quotes, search_a_share_stocks
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.portfolio import FeeConfig, compute_position, estimate_a_share_fee


class WatchlistCreateRequest(BaseModel):
    symbol: str = Field(..., description="6位 A 股代码，如 600519")
    name: str = Field(default="", description="股票名称，留空则自动联网获取")
    industry: str = Field(default="")
    note: str = Field(default="")
    initial_shares: float = Field(default=0, ge=0, description="期初持仓股数")
    initial_cost: float = Field(default=0, ge=0, description="期初持仓成本价")
    initial_date: str = Field(default="", description="期初日期 YYYY-MM-DD")


class WatchlistUpdateRequest(BaseModel):
    name: str | None = None
    industry: str | None = None
    note: str | None = None


class TradeCreateRequest(BaseModel):
    symbol: str
    trade_type: str = Field(..., pattern="^(INIT|BUY|SELL|DIVIDEND|BONUS)$")
    trade_date: str = Field(default="")
    shares: float = Field(default=0, ge=0)
    price: float = Field(default=0, ge=0)
    amount: float | None = Field(default=None, ge=0)
    fee: float | None = Field(default=None, ge=0)
    note: str = Field(default="")


class SettingsUpdateRequest(BaseModel):
    values: dict[str, Any]


def _get_fee_config(settings: dict[str, str]) -> FeeConfig:
    def _flt(k: str, fallback: float) -> float:
        try:
            return float(settings.get(k, fallback))
        except (TypeError, ValueError):
            return fallback

    return FeeConfig(
        commission_rate=_flt("default_commission_rate", 0.00025),
        min_commission=_flt("min_commission", 5.0),
        stamp_duty_rate=_flt("stamp_duty_rate", 0.0005),
        transfer_fee_rate=_flt("transfer_fee_rate", 0.00001),
    )


def create_app(db_path: Path | None = None, enable_live_quotes: bool = True) -> FastAPI:
    app = FastAPI(title="大A下周关灯吗？", version="0.1.0")
    db = Database(db_path=db_path)
    app.state.db = db
    app.state.enable_live_quotes = enable_live_quotes

    if STATIC_DIR.exists():
        app.mount("/static", StaticFiles(directory=str(STATIC_DIR)), name="static")

    @app.get("/")
    def serve_index() -> FileResponse:
        index_file = STATIC_DIR / "index.html"
        if not index_file.exists():
            raise HTTPException(status_code=404, detail="前端页面尚未初始化")
        return FileResponse(str(index_file))

    @app.get("/api/health")
    def health() -> dict[str, Any]:
        return {
            "status": "ok",
            "app": "is-ashare-lights-out-nextweek",
            "stage": "Stage 1 - Desktop Client & Portfolio Ledger",
            "time": now_iso(),
        }

    # ---------- Market & Search ----------

    @app.get("/api/market/indices")
    def market_indices() -> dict[str, Any]:
        codes = ["sh000001", "sz399001", "sz399006", "sh000300", "sh000688"]
        if not app.state.enable_live_quotes:
            return {"indices": []}
        quotes = fetch_tencent_quotes(codes)
        items = [quotes[c] for c in codes if c in quotes]
        return {"indices": items}

    @app.get("/api/stocks/search")
    def stock_search(q: str = Query(..., min_length=1)) -> dict[str, Any]:
        if not app.state.enable_live_quotes:
            return {"items": []}
        return {"items": search_a_share_stocks(q)}

    # ---------- Watchlist & Portfolio ----------

    @app.get("/api/watchlist")
    def list_watchlist(refresh_quotes: bool = True) -> dict[str, Any]:
        with db.connect() as conn:
            stocks = conn.execute(
                "SELECT * FROM watchlist ORDER BY updated_at DESC, id DESC"
            ).fetchall()
            all_trades = conn.execute(
                "SELECT * FROM trades ORDER BY trade_date ASC, id ASC"
            ).fetchall()

        trades_by_symbol: dict[str, list[dict[str, Any]]] = {}
        for row in all_trades:
            sym = row["symbol"]
            trades_by_symbol.setdefault(sym, []).append(dict(row))

        symbols = [row["symbol"] for row in stocks]
        quotes = (
            fetch_tencent_quotes(symbols)
            if (refresh_quotes and app.state.enable_live_quotes and symbols)
            else {}
        )

        items: list[dict[str, Any]] = []
        total_market_value = 0.0
        total_cost_basis = 0.0
        total_unrealized_pnl = 0.0
        total_realized_pnl = 0.0
        total_day_pnl = 0.0

        for row in stocks:
            sym = row["symbol"]
            quote = quotes.get(sym)
            last_price = quote.get("price") if quote else None
            # Auto-fill stock name if missing and quote returned one
            stock_name = row["name"] or (quote.get("name") if quote else "")
            if stock_name and not row["name"]:
                with db.connect() as conn:
                    conn.execute(
                        "UPDATE watchlist SET name = ? WHERE symbol = ?",
                        (stock_name, sym),
                    )

            pos_obj = compute_position(sym, trades_by_symbol.get(sym, []))
            pos = pos_obj.with_market_price(last_price)

            day_pnl = 0.0
            if quote and quote.get("change") is not None and pos_obj.shares > 0:
                day_pnl = round(pos_obj.shares * float(quote["change"]), 2)

            total_market_value += pos["market_value"]
            total_cost_basis += pos["cost_basis"]
            total_unrealized_pnl += pos["unrealized_pnl"]
            total_realized_pnl += pos["realized_pnl"]
            total_day_pnl += day_pnl

            items.append(
                {
                    "id": row["id"],
                    "symbol": sym,
                    "name": stock_name or sym,
                    "market": row["market"],
                    "industry": row["industry"],
                    "note": row["note"],
                    "created_at": row["created_at"],
                    "updated_at": row["updated_at"],
                    "quote": quote,
                    "position": {**pos, "day_pnl": day_pnl},
                    "latest_prediction": None,
                }
            )

        total_unrealized_pct = (
            round((total_unrealized_pnl / total_cost_basis) * 100, 2)
            if total_cost_basis > 0
            else 0.0
        )

        return {
            "items": items,
            "summary": {
                "stock_count": len(items),
                "holding_count": sum(1 for i in items if i["position"]["shares"] > 0),
                "total_market_value": round(total_market_value, 2),
                "total_cost_basis": round(total_cost_basis, 2),
                "total_unrealized_pnl": round(total_unrealized_pnl, 2),
                "total_unrealized_pct": total_unrealized_pct,
                "total_realized_pnl": round(total_realized_pnl, 2),
                "total_pnl": round(total_unrealized_pnl + total_realized_pnl, 2),
                "total_day_pnl": round(total_day_pnl, 2),
            },
        }

    @app.post("/api/watchlist", status_code=201)
    def add_watchlist_stock(payload: WatchlistCreateRequest) -> dict[str, Any]:
        try:
            norm = normalize_a_share_symbol(payload.symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        stock_name = payload.name.strip()
        if not stock_name and app.state.enable_live_quotes:
            quote = fetch_tencent_quotes([norm.tx_code]).get(norm.code)
            if quote and quote.get("name"):
                stock_name = str(quote["name"])

        ts = now_iso()
        with db.connect() as conn:
            existing = conn.execute(
                "SELECT id FROM watchlist WHERE symbol = ?", (norm.code,)
            ).fetchone()
            if existing:
                raise HTTPException(status_code=409, detail=f"自选股 {norm.code} 已存在")

            conn.execute(
                """
                INSERT INTO watchlist (symbol, name, market, industry, note, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (norm.code, stock_name or norm.code, norm.market, payload.industry.strip(), payload.note.strip(), ts, ts),
            )

            if payload.initial_shares > 0:
                init_date = payload.initial_date.strip() or date.today().isoformat()
                init_amount = round(payload.initial_shares * payload.initial_cost, 2)
                conn.execute(
                    """
                    INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                    VALUES (?, 'INIT', ?, ?, ?, ?, 0, '添加自选股时期初建仓', ?)
                    """,
                    (norm.code, init_date, payload.initial_shares, payload.initial_cost, init_amount, ts),
                )

        return {"status": "ok", "symbol": norm.code, "name": stock_name or norm.code, "market": norm.market}

    @app.patch("/api/watchlist/{symbol}")
    def update_watchlist_stock(symbol: str, payload: WatchlistUpdateRequest) -> dict[str, Any]:
        norm = normalize_a_share_symbol(symbol)
        fields: list[str] = []
        values: list[Any] = []
        if payload.name is not None:
            fields.append("name = ?")
            values.append(payload.name.strip())
        if payload.industry is not None:
            fields.append("industry = ?")
            values.append(payload.industry.strip())
        if payload.note is not None:
            fields.append("note = ?")
            values.append(payload.note.strip())
        if not fields:
            return {"status": "ok", "symbol": norm.code}
        fields.append("updated_at = ?")
        values.append(now_iso())
        values.append(norm.code)

        with db.connect() as conn:
            cur = conn.execute(
                f"UPDATE watchlist SET {', '.join(fields)} WHERE symbol = ?",
                values,
            )
            if cur.rowcount == 0:
                raise HTTPException(status_code=404, detail=f"未找到自选股 {norm.code}")
        return {"status": "ok", "symbol": norm.code}

    @app.delete("/api/watchlist/{symbol}")
    def delete_watchlist_stock(symbol: str) -> dict[str, Any]:
        norm = normalize_a_share_symbol(symbol)
        with db.connect() as conn:
            cur = conn.execute("DELETE FROM watchlist WHERE symbol = ?", (norm.code,))
            if cur.rowcount == 0:
                raise HTTPException(status_code=404, detail=f"未找到自选股 {norm.code}")
        return {"status": "ok", "deleted": norm.code}

    # ---------- Trades Ledger ----------

    @app.get("/api/trades/{symbol}")
    def list_trades(symbol: str) -> dict[str, Any]:
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        with db.connect() as conn:
            stock = conn.execute("SELECT * FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
            if not stock:
                raise HTTPException(status_code=404, detail=f"未找到自选股 {norm.code}")
            rows = conn.execute(
                "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC",
                (norm.code,),
            ).fetchall()

        trade_list = [dict(r) for r in rows]
        pos = compute_position(norm.code, trade_list)
        quote = fetch_tencent_quotes([norm.tx_code]).get(norm.code) if app.state.enable_live_quotes else None
        last_price = quote.get("price") if quote else None
        return {
            "symbol": norm.code,
            "name": stock["name"],
            "quote": quote,
            "position": pos.with_market_price(last_price),
            "trades": list(reversed(trade_list)),  # newest first for UI
        }

    @app.post("/api/trades", status_code=201)
    def create_trade(payload: TradeCreateRequest) -> dict[str, Any]:
        try:
            norm = normalize_a_share_symbol(payload.symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        settings = db.get_all_settings()
        fee_cfg = _get_fee_config(settings)

        trade_type = payload.trade_type.upper()
        trade_date = payload.trade_date.strip() or date.today().isoformat()

        if trade_type == "DIVIDEND":
            amount = payload.amount if payload.amount is not None else payload.price
            if amount <= 0:
                raise HTTPException(status_code=400, detail="现金分红金额必须大于 0")
            fee = float(payload.fee or 0.0)
            shares = 0.0
            price = 0.0
        elif trade_type == "BONUS":
            if payload.shares <= 0:
                raise HTTPException(status_code=400, detail="送转股数必须大于 0")
            shares = payload.shares
            price = 0.0
            amount = 0.0
            fee = float(payload.fee or 0.0)
        else:
            if payload.shares <= 0:
                raise HTTPException(status_code=400, detail="股数必须大于 0")
            shares = payload.shares
            price = payload.price
            amount = round(payload.amount if payload.amount is not None else shares * price, 2)
            fee = (
                float(payload.fee)
                if payload.fee is not None
                else estimate_a_share_fee(trade_type, amount, fee_cfg)
            )

        ts = now_iso()
        with db.connect() as conn:
            stock = conn.execute("SELECT id FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
            if not stock:
                raise HTTPException(status_code=404, detail=f"请先将 {norm.code} 加入自选股")

            existing_rows = conn.execute(
                "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC",
                (norm.code,),
            ).fetchall()

            new_entry = {
                "trade_type": trade_type,
                "trade_date": trade_date,
                "shares": shares,
                "price": price,
                "amount": amount,
                "fee": fee,
            }
            # Validate chronological consistency before saving
            candidate_rows = sorted(
                [dict(r) for r in existing_rows] + [{**new_entry, "id": 10**9}],
                key=lambda x: (x["trade_date"], x["id"]),
            )
            try:
                pos = compute_position(norm.code, candidate_rows)
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=str(exc)) from exc

            cur = conn.execute(
                """
                INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (norm.code, trade_type, trade_date, shares, price, amount, fee, payload.note.strip(), ts),
            )
            conn.execute("UPDATE watchlist SET updated_at = ? WHERE symbol = ?", (ts, norm.code))
            trade_id = cur.lastrowid

        return {
            "status": "ok",
            "trade_id": trade_id,
            "fee": fee,
            "amount": amount,
            "position": pos.with_market_price(None),
        }

    @app.delete("/api/trades/{trade_id}")
    def delete_trade(trade_id: int) -> dict[str, Any]:
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM trades WHERE id = ?", (trade_id,)).fetchone()
            if not row:
                raise HTTPException(status_code=404, detail="交易记录不存在")
            symbol = row["symbol"]
            remaining = conn.execute(
                "SELECT * FROM trades WHERE symbol = ? AND id != ? ORDER BY trade_date ASC, id ASC",
                (symbol, trade_id),
            ).fetchall()
            try:
                compute_position(symbol, [dict(r) for r in remaining])
            except ValueError as exc:
                raise HTTPException(
                    status_code=400,
                    detail=f"删除该记录会导致后续卖出股数超限：{exc}",
                ) from exc
            conn.execute("DELETE FROM trades WHERE id = ?", (trade_id,))
            conn.execute("UPDATE watchlist SET updated_at = ? WHERE symbol = ?", (now_iso(), symbol))
        return {"status": "ok", "deleted_id": trade_id, "symbol": symbol}

    # ---------- Settings ----------

    @app.get("/api/settings")
    def get_settings() -> dict[str, Any]:
        return {"settings": sanitize_settings_for_client(db.get_all_settings())}

    @app.put("/api/settings")
    def put_settings(payload: SettingsUpdateRequest) -> dict[str, Any]:
        updates: dict[str, str] = {}
        for key, val in payload.values.items():
            if key not in DEFAULT_SETTINGS:
                continue
            str_val = "" if val is None else str(val).strip()
            # Keep existing secret untouched if client submitted masked placeholder
            if key in SECRET_SETTING_KEYS and "****" in str_val:
                continue
            updates[key] = str_val
        updated = db.update_settings(updates)
        return {"status": "ok", "settings": sanitize_settings_for_client(updated)}

    return app
