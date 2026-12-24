"""Account-bound Watchlist & T+1 Holdings (`trades`) cloud synchronization helpers.

Shared across Windows Desktop, Multi-User Web (`server.py`), and PICO OS 6 Spatial XR (`xr_bridge.py`).
"""

from __future__ import annotations

import logging
import threading
import time
from typing import Any

import httpx

from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso

logger = logging.getLogger(__name__)

_PULL_CHECK_LOCK = threading.Lock()
_LAST_PULL_CHECK_AT: dict[str, float] = {}


def _safe_normalize_symbol(raw_symbol: str, raw_market: str = "") -> tuple[str, str]:
    sym_s = str(raw_symbol or "").strip()
    if not sym_s:
        return "", ""
    try:
        norm = normalize_a_share_symbol(sym_s)
        return norm.code, norm.market
    except Exception:
        mkt = str(raw_market or "").strip().upper()
        if not mkt:
            mkt = "SH" if sym_s.startswith("6") else ("BJ" if sym_s.startswith(("4", "8", "9")) else "SZ")
        return sym_s[:20], mkt[:16]


def export_local_portfolio_snapshot(db: Database) -> dict[str, list[dict[str, Any]]]:
    """Export ordered local `watchlist` and `trades` rows for cloud synchronization."""
    with db.connect() as conn:
        wl_rows = conn.execute(
            """
            SELECT symbol, name, market, industry, note, sort_order, created_at, updated_at
            FROM watchlist
            ORDER BY sort_order ASC, id ASC
            """
        ).fetchall()
        tr_rows = conn.execute(
            """
            SELECT id, symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at
            FROM trades
            ORDER BY trade_date ASC, id ASC
            """
        ).fetchall()
    return {
        "watchlist": [dict(r) for r in wl_rows],
        "trades": [dict(r) for r in tr_rows],
    }


def apply_cloud_portfolio_snapshot(
    db: Database,
    watchlist: list[dict[str, Any]] | None,
    trades: list[dict[str, Any]] | None,
    revision: int,
) -> dict[str, int]:
    """Atomically overwrite local `watchlist` and `trades` with the authoritative cloud snapshot."""
    ts = now_iso()
    valid_trade_types = {"INIT", "BUY", "SELL", "DIVIDEND", "BONUS"}

    clean_wl: list[tuple[Any, ...]] = []
    seen_syms: set[str] = set()
    for idx, item in enumerate(watchlist or [], start=1):
        if not isinstance(item, dict):
            continue
        code, mkt = _safe_normalize_symbol(str(item.get("symbol") or ""), str(item.get("market") or ""))
        if not code or code in seen_syms:
            continue
        seen_syms.add(code)
        clean_wl.append(
            (
                code,
                str(item.get("name") or code).strip(),
                mkt,
                str(item.get("industry") or "").strip(),
                str(item.get("note") or "").strip(),
                int(item.get("sort_order") or idx),
                str(item.get("created_at") or ts).strip() or ts,
                str(item.get("updated_at") or ts).strip() or ts,
            )
        )

    clean_tr: list[tuple[Any, ...]] = []
    for tr in (trades or []):
        if not isinstance(tr, dict):
            continue
        code, _ = _safe_normalize_symbol(str(tr.get("symbol") or ""))
        t_type = str(tr.get("trade_type") or "").strip().upper()
        if not code or t_type not in valid_trade_types:
            continue
        t_date = str(tr.get("trade_date") or "").strip() or ts[:10]
        try:
            shares = max(0.0, float(tr.get("shares") or 0.0))
            price = max(0.0, float(tr.get("price") or 0.0))
            amount = max(0.0, float(tr.get("amount") or 0.0))
            fee = max(0.0, float(tr.get("fee") or 0.0))
        except (TypeError, ValueError):
            continue
        clean_tr.append(
            (
                code,
                t_type,
                t_date,
                shares,
                price,
                amount,
                fee,
                str(tr.get("note") or "").strip(),
                str(tr.get("created_at") or ts).strip() or ts,
            )
        )

    with db.connect() as conn:
        conn.execute("DELETE FROM trades")
        conn.execute("DELETE FROM watchlist")
        for row in clean_wl:
            conn.execute(
                """
                INSERT INTO watchlist (symbol, name, market, industry, note, sort_order, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                row,
            )
        for row in clean_tr:
            conn.execute(
                """
                INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                row,
            )

    db.update_settings(
        {
            "cloud_portfolio_revision": str(max(0, int(revision))),
            "local_portfolio_dirty": "1" if (clean_wl or clean_tr or int(revision) > 0) else "",
        }
    )
    with _PULL_CHECK_LOCK:
        _LAST_PULL_CHECK_AT[str(db.db_path)] = time.monotonic()

    return {
        "watchlist_count": len(clean_wl),
        "trade_count": len(clean_tr),
        "revision": max(0, int(revision)),
    }


def clear_local_personal_portfolio(
    db: Database,
    *,
    seed_watchlist: list[dict[str, Any]] | None = None,
) -> dict[str, int]:
    """Clear personal `watchlist` & `trades`, optionally re-seeding guest showcase stocks (without trades)."""
    ts = now_iso()
    seeded = 0
    seen: set[str] = set()
    with db.connect() as conn:
        conn.execute("DELETE FROM trades")
        conn.execute("DELETE FROM watchlist")
        for idx, item in enumerate(seed_watchlist or [], start=1):
            if not isinstance(item, dict):
                continue
            code, mkt = _safe_normalize_symbol(str(item.get("symbol") or ""), str(item.get("market") or ""))
            if not code or code in seen:
                continue
            seen.add(code)
            conn.execute(
                """
                INSERT INTO watchlist (symbol, name, market, industry, note, sort_order, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    code,
                    str(item.get("name") or code).strip(),
                    mkt,
                    str(item.get("industry") or "").strip(),
                    str(item.get("note") or "").strip(),
                    int(item.get("sort_order") or idx),
                    ts,
                    ts,
                ),
            )
            seeded += 1

    db.update_settings(
        {
            "cloud_portfolio_revision": "0",
            "local_portfolio_dirty": "",
            "last_bound_user_id": "",
        }
    )
    with _PULL_CHECK_LOCK:
        _LAST_PULL_CHECK_AT.pop(str(db.db_path), None)
    return {"watchlist_count": seeded, "trade_count": 0}


def _resolve_cloud_credentials(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
) -> tuple[str, str, int]:
    settings = db.get_all_settings()
    tok = (token if token is not None else settings.get("cloud_auth_token") or "").strip()
    base = (
        base_url
        or settings.get("cloud_base_url")
        or "https://stop-dreaming.com/lights-pay"
    ).strip().rstrip("/")
    try:
        rev = int(settings.get("cloud_portfolio_revision") or 0)
    except (TypeError, ValueError):
        rev = 0
    return base, tok, max(0, rev)


async def sync_portfolio_on_login_async(
    db: Database,
    *,
    base_url: str,
    token: str,
    user_id: int | str = "",
    can_seed_cloud: bool = True,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 15.0,
) -> dict[str, Any]:
    """Bind local stocks/holdings to a newly-registered account or pull authoritative cloud portfolio on login."""
    clean_base = (base_url or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
    clean_tok = (token or "").strip()
    if not clean_tok:
        return {"sync_action": "skipped", "initialized": False, "revision": 0}

    snap = export_local_portfolio_snapshot(db) if can_seed_cloud else {"watchlist": [], "trades": []}
    headers: dict[str, str] = {"Authorization": f"Bearer {clean_tok}"}
    if extra_headers:
        headers.update(extra_headers)

    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        async with httpx.AsyncClient(**client_kwargs) as client:
            resp = await client.post(
                f"{clean_base}/v1/portfolio/bind-or-pull",
                headers=headers,
                json={
                    "local_watchlist": snap["watchlist"],
                    "local_trades": snap["trades"],
                    "can_seed_cloud": bool(can_seed_cloud),
                },
            )
        if resp.status_code >= 400:
            logger.warning("Portfolio bind-or-pull returned HTTP %s: %s", resp.status_code, resp.text[:200])
            return {"sync_action": "error", "status_code": resp.status_code}
        data = resp.json() if resp.content else {}
    except Exception as exc:
        logger.warning("Portfolio bind-or-pull failed: %s", exc)
        return {"sync_action": "error", "error": str(exc)}

    action = str(data.get("sync_action") or "")
    rev = int(data.get("revision") or 0)
    uid_str = str(user_id or "").strip()

    if action == "pulled_from_cloud":
        applied = apply_cloud_portfolio_snapshot(
            db,
            data.get("watchlist") or [],
            data.get("trades") or [],
            rev,
        )
        if uid_str:
            db.update_settings({"cloud_user_id": uid_str, "last_bound_user_id": uid_str})
        return {"sync_action": action, **applied}

    if action == "bound_local_to_cloud":
        updates = {
            "cloud_portfolio_revision": str(max(1, rev)),
            "local_portfolio_dirty": "1",
        }
        if uid_str:
            updates["cloud_user_id"] = uid_str
            updates["last_bound_user_id"] = uid_str
        db.update_settings(updates)
        with _PULL_CHECK_LOCK:
            _LAST_PULL_CHECK_AT[str(db.db_path)] = time.monotonic()
        return {
            "sync_action": action,
            "watchlist_count": len(snap["watchlist"]),
            "trade_count": len(snap["trades"]),
            "revision": max(1, rev),
        }

    # `empty_uninitialized`: brand-new account with no personal stocks seeded yet.
    # If local held untouched demo/showcase seed (`can_seed_cloud=False`), clear it so user gets a clean personal slate.
    if not can_seed_cloud:
        clear_local_personal_portfolio(db)
    updates = {"cloud_portfolio_revision": "0"}
    if uid_str:
        updates["cloud_user_id"] = uid_str
        updates["last_bound_user_id"] = uid_str
    db.update_settings(updates)
    with _PULL_CHECK_LOCK:
        _LAST_PULL_CHECK_AT[str(db.db_path)] = time.monotonic()
    return {"sync_action": "empty_uninitialized", "watchlist_count": 0, "trade_count": 0, "revision": 0}


async def push_local_portfolio_to_cloud_async(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 10.0,
) -> dict[str, Any] | None:
    """Mark local portfolio user-modified and push full snapshot to `PUT /v1/portfolio` if logged in."""
    db.update_settings({"local_portfolio_dirty": "1"})
    base, tok, _ = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return None

    snap = export_local_portfolio_snapshot(db)
    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)

    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        async with httpx.AsyncClient(**client_kwargs) as client:
            resp = await client.put(f"{base}/v1/portfolio", headers=headers, json=snap)
        if resp.status_code >= 400:
            logger.warning("Portfolio push HTTP %s: %s", resp.status_code, resp.text[:200])
            return None
        data = resp.json() if resp.content else {}
        rev = int(data.get("revision") or 0)
        if rev > 0:
            db.update_settings({"cloud_portfolio_revision": str(rev)})
        with _PULL_CHECK_LOCK:
            _LAST_PULL_CHECK_AT[str(db.db_path)] = time.monotonic()
        return data
    except Exception as exc:
        logger.warning("Portfolio push failed: %s", exc)
        return None


def push_local_portfolio_to_cloud_sync(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 8.0,
) -> dict[str, Any] | None:
    """Synchronous variant of `push_local_portfolio_to_cloud_async` for sync endpoints and XR actions."""
    db.update_settings({"local_portfolio_dirty": "1"})
    base, tok, _ = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return None

    snap = export_local_portfolio_snapshot(db)
    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)

    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        with httpx.Client(**client_kwargs) as client:
            resp = client.put(f"{base}/v1/portfolio", headers=headers, json=snap)
        if resp.status_code >= 400:
            logger.warning("Portfolio sync push HTTP %s: %s", resp.status_code, resp.text[:200])
            return None
        data = resp.json() if resp.content else {}
        rev = int(data.get("revision") or 0)
        if rev > 0:
            db.update_settings({"cloud_portfolio_revision": str(rev)})
        with _PULL_CHECK_LOCK:
            _LAST_PULL_CHECK_AT[str(db.db_path)] = time.monotonic()
        return data
    except Exception as exc:
        logger.warning("Portfolio sync push failed: %s", exc)
        return None


def pull_cloud_portfolio_if_updated_sync(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
    force: bool = False,
    min_interval_sec: float = 3.0,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 6.0,
) -> bool:
    """Check `GET /v1/portfolio?known_revision=...` and apply delta if modified on another device."""
    base, tok, known_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return False

    db_key = str(db.db_path)
    now_m = time.monotonic()
    if not force:
        with _PULL_CHECK_LOCK:
            last_m = _LAST_PULL_CHECK_AT.get(db_key, 0.0)
            if (now_m - last_m) < min_interval_sec:
                return False
            _LAST_PULL_CHECK_AT[db_key] = now_m
    else:
        with _PULL_CHECK_LOCK:
            _LAST_PULL_CHECK_AT[db_key] = now_m

    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)

    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        with httpx.Client(**client_kwargs) as client:
            resp = client.get(
                f"{base}/v1/portfolio",
                params={"known_revision": known_rev},
                headers=headers,
            )
        if resp.status_code >= 400:
            return False
        data = resp.json() if resp.content else {}
        if data.get("not_modified") or not data.get("initialized"):
            return False
        rev = int(data.get("revision") or 0)
        apply_cloud_portfolio_snapshot(
            db,
            data.get("watchlist") or [],
            data.get("trades") or [],
            rev,
        )
        return True
    except Exception as exc:
        logger.debug("Portfolio pull check skipped: %s", exc)
        return False


async def pull_cloud_portfolio_if_updated_async(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
    force: bool = False,
    min_interval_sec: float = 3.0,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 8.0,
) -> bool:
    """Async variant of `pull_cloud_portfolio_if_updated_sync`."""
    base, tok, known_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return False

    db_key = str(db.db_path)
    now_m = time.monotonic()
    if not force:
        with _PULL_CHECK_LOCK:
            last_m = _LAST_PULL_CHECK_AT.get(db_key, 0.0)
            if (now_m - last_m) < min_interval_sec:
                return False
            _LAST_PULL_CHECK_AT[db_key] = now_m
    else:
        with _PULL_CHECK_LOCK:
            _LAST_PULL_CHECK_AT[db_key] = now_m

    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)

    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        async with httpx.AsyncClient(**client_kwargs) as client:
            resp = await client.get(
                f"{base}/v1/portfolio",
                params={"known_revision": known_rev},
                headers=headers,
            )
        if resp.status_code >= 400:
            return False
        data = resp.json() if resp.content else {}
        if data.get("not_modified") or not data.get("initialized"):
            return False
        rev = int(data.get("revision") or 0)
        apply_cloud_portfolio_snapshot(
            db,
            data.get("watchlist") or [],
            data.get("trades") or [],
            rev,
        )
        return True
    except Exception as exc:
        logger.debug("Portfolio async pull check skipped: %s", exc)
        return False
