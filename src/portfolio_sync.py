"""Account-bound Watchlist, T+1 Holdings (`trades`), and Deliberation Lifecycle cloud synchronization.

Synchronizes across Windows Desktop, Multi-User Web (`server.py`), and PICO OS 6 Spatial XR (`xr_bridge.py`):
- Watchlist (`watchlist`) & T+1 Trade Ledger (`trades`)
- Weekly Deliberations & Revisions (`predictions` + completed `debate_runs` process logs)
- Mid-Week Patrols (`midweek_checks`)
- Weekend Brier Reviews (`weekly_reviews`) & Empirical Miss Cards (`stock_memories`)
"""

from __future__ import annotations

import hashlib
import json
import logging
import sqlite3
import threading
import time
from typing import Any

import httpx

from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso

logger = logging.getLogger(__name__)

_PULL_CHECK_LOCK = threading.Lock()
_LAST_PULL_CHECK_AT: dict[str, float] = {}
_LAST_DELIB_CHECK_AT: dict[str, float] = {}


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


# ==============================================================================
# 1. Watchlist & T+1 Holdings Snapshot Export / Import
# ==============================================================================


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


# ==============================================================================
# 2. Deliberation Lifecycle (`predictions`, `midweek_checks`, `weekly_reviews`, `stock_memories`)
# ==============================================================================


def _make_cloud_uid(prefix: str, fingerprint: str) -> str:
    digest = hashlib.sha256(fingerprint.encode("utf-8")).hexdigest()[:24]
    return f"{prefix}_{digest}"


def _get_or_assign_cloud_uid_in_conn(
    conn: sqlite3.Connection,
    entity_type: str,
    local_id: int,
    prefix: str,
    fingerprint: str,
) -> str:
    row = conn.execute(
        "SELECT cloud_uid FROM cloud_sync_map WHERE entity_type = ? AND local_id = ?",
        (entity_type, int(local_id)),
    ).fetchone()
    if row and row["cloud_uid"]:
        return str(row["cloud_uid"])

    candidate = _make_cloud_uid(prefix, fingerprint)
    clash = conn.execute(
        "SELECT local_id FROM cloud_sync_map WHERE entity_type = ? AND cloud_uid = ?",
        (entity_type, candidate),
    ).fetchone()
    if clash and int(clash["local_id"]) != int(local_id):
        candidate = _make_cloud_uid(prefix, f"{fingerprint}|lid:{local_id}")

    conn.execute(
        """
        INSERT INTO cloud_sync_map (entity_type, local_id, cloud_uid, synced_rev)
        VALUES (?, ?, ?, 0)
        ON CONFLICT(entity_type, local_id) DO UPDATE SET cloud_uid = excluded.cloud_uid
        """,
        (entity_type, int(local_id), candidate),
    )
    return candidate


def _lookup_cloud_uid_in_conn(conn: sqlite3.Connection, entity_type: str, local_id: int | None) -> str:
    if not local_id:
        return ""
    row = conn.execute(
        "SELECT cloud_uid FROM cloud_sync_map WHERE entity_type = ? AND local_id = ?",
        (entity_type, int(local_id)),
    ).fetchone()
    return str(row["cloud_uid"]) if row and row["cloud_uid"] else ""


def _lookup_local_id_in_conn(conn: sqlite3.Connection, entity_type: str, cloud_uid: str | None) -> int | None:
    cuid = str(cloud_uid or "").strip()
    if not cuid:
        return None
    row = conn.execute(
        "SELECT local_id FROM cloud_sync_map WHERE entity_type = ? AND cloud_uid = ?",
        (entity_type, cuid),
    ).fetchone()
    return int(row["local_id"]) if row else None


def get_xr_showcase_only_prediction_ids(db: Database) -> set[int]:
    """Return XR pre-seeded public showcase prediction IDs that are NOT mapped as personal account deliberations."""
    raw = (db.get_all_settings().get("xr_synced_remote_pred_ids_json") or "").strip()
    if not raw:
        return set()
    try:
        seeded_ids = {int(x) for x in json.loads(raw)}
    except Exception:
        return set()
    if not seeded_ids:
        return set()
    with db.connect() as conn:
        mapped = {
            int(r["local_id"])
            for r in conn.execute(
                "SELECT local_id FROM cloud_sync_map WHERE entity_type = 'prediction'"
            ).fetchall()
        }
    return seeded_ids - mapped


def purge_xr_showcase_predictions(db: Database) -> int:
    """Remove pre-seeded public showcase predictions from XR when switching into a logged-in personal account."""
    showcase_ids = sorted(get_xr_showcase_only_prediction_ids(db))
    if not showcase_ids:
        return 0
    ph = ",".join("?" for _ in showcase_ids)
    with db.connect() as conn:
        rv_ids = [
            int(r["id"])
            for r in conn.execute(
                f"SELECT id FROM weekly_reviews WHERE prediction_id IN ({ph})",
                showcase_ids,
            ).fetchall()
        ]
        if rv_ids:
            r_ph = ",".join("?" for _ in rv_ids)
            conn.execute(f"DELETE FROM stock_memories WHERE source_review_id IN ({r_ph})", rv_ids)
            conn.execute(f"DELETE FROM weekly_reviews WHERE id IN ({r_ph})", rv_ids)
        conn.execute(f"DELETE FROM midweek_checks WHERE prediction_id IN ({ph})", showcase_ids)
        conn.execute(f"DELETE FROM debate_runs WHERE prediction_id IN ({ph})", showcase_ids)
        deleted = conn.execute(f"DELETE FROM predictions WHERE id IN ({ph})", showcase_ids).rowcount
    return int(deleted or 0)


def export_local_deliberation_upserts(
    db: Database,
    *,
    symbol: str | None = None,
    prediction_id: int | None = None,
    include_global_memories: bool = True,
    exclude_prediction_ids: set[int] | None = None,
    only_unsynced: bool = False,
) -> list[dict[str, Any]]:
    """Serialize local deliberations (predictions, checks, reviews, memories) into cloud upsert envelopes."""
    excl = set(exclude_prediction_ids or set())
    norm_sym = ""
    if symbol:
        norm_sym, _ = _safe_normalize_symbol(symbol)

    upserts: list[dict[str, Any]] = []
    with db.connect() as conn:
        synced_map: dict[tuple[str, int], int] = {}
        if only_unsynced:
            for r in conn.execute("SELECT entity_type, local_id, synced_rev FROM cloud_sync_map").fetchall():
                synced_map[(str(r["entity_type"]), int(r["local_id"]))] = int(r["synced_rev"] or 0)

        # Resolve target symbol from prediction_id if scoped to a single dossier
        if prediction_id is not None and not norm_sym:
            p_row = conn.execute("SELECT symbol FROM predictions WHERE id = ?", (int(prediction_id),)).fetchone()
            if p_row:
                norm_sym = str(p_row["symbol"] or "")

        if norm_sym:
            pred_rows = conn.execute(
                """
                SELECT * FROM predictions
                WHERE symbol = ?
                ORDER BY CASE WHEN parent_id IS NULL THEN 0 ELSE 1 END ASC, version ASC, id ASC
                """,
                (norm_sym,),
            ).fetchall()
        else:
            pred_rows = conn.execute(
                """
                SELECT * FROM predictions
                ORDER BY CASE WHEN parent_id IS NULL THEN 0 ELSE 1 END ASC, version ASC, id ASC
                """
            ).fetchall()

        included_pred_ids: list[int] = []
        excluded_review_ids: set[int] = set()
        if excl:
            ex_ph = ",".join("?" for _ in excl)
            excluded_review_ids = {
                int(r["id"])
                for r in conn.execute(
                    f"SELECT id FROM weekly_reviews WHERE prediction_id IN ({ex_ph})",
                    list(excl),
                ).fetchall()
            }

        # 1. Predictions (+ attached completed `debate_runs` log)
        for pr in pred_rows:
            pid = int(pr["id"])
            if pid in excl:
                continue
            p_uid = _get_or_assign_cloud_uid_in_conn(
                conn,
                "prediction",
                pid,
                "pred",
                f"pred|{pr['symbol']}|{pr['week_label']}|{pr['version']}|{pr['created_at']}",
            )
            included_pred_ids.append(pid)
            if only_unsynced and synced_map.get(("prediction", pid), 0) > 0:
                continue

            parent_uid = _lookup_cloud_uid_in_conn(conn, "prediction", pr["parent_id"])
            run_row = conn.execute(
                """
                SELECT stock_name, custom_focus, status, current_step, progress_pct, logs_json, started_at, finished_at
                FROM debate_runs
                WHERE prediction_id = ? AND status = 'COMPLETED'
                ORDER BY id DESC LIMIT 1
                """,
                (pid,),
            ).fetchone()

            payload: dict[str, Any] = {
                "symbol": str(pr["symbol"]),
                "week_label": str(pr["week_label"] or ""),
                "version": int(pr["version"] or 1),
                "parent_uid": parent_uid,
                "status": str(pr["status"] or "COMPLETED"),
                "architecture_ver": str(pr["architecture_ver"] or "stresstest_v3"),
                "model_config_json": str(pr["model_config_json"] or "{}"),
                "data_packet_json": str(pr["data_packet_json"] or "{}"),
                "thesis_json": str(pr["thesis_json"] or "{}"),
                "stress_test_json": str(pr["stress_test_json"] or "{}"),
                "arbiter_json": str(pr["arbiter_json"] or "{}"),
                "bull_r1_json": str(pr["bull_r1_json"] or "{}"),
                "bear_r1_json": str(pr["bear_r1_json"] or "{}"),
                "judge_r1_json": str(pr["judge_r1_json"] or "{}"),
                "bull_r2_json": str(pr["bull_r2_json"] or "{}"),
                "bear_r2_json": str(pr["bear_r2_json"] or "{}"),
                "judge_r2_json": str(pr["judge_r2_json"] or "{}"),
                "position_advice_json": str(pr["position_advice_json"] or "{}"),
                "lights_rating": str(pr["lights_rating"] or ""),
                "expected_direction": str(pr["expected_direction"] or ""),
                "expected_low_pct": pr["expected_low_pct"],
                "expected_high_pct": pr["expected_high_pct"],
                "confidence": pr["confidence"],
                "support_price": pr["support_price"],
                "resistance_price": pr["resistance_price"],
                "invalidation_triggers_json": str(pr["invalidation_triggers_json"] or "[]"),
                "token_usage_json": str(pr["token_usage_json"] or "{}"),
                "created_at": str(pr["created_at"] or ""),
                "run_log": dict(run_row) if run_row else None,
            }
            upserts.append(
                {
                    "entity_type": "prediction",
                    "cloud_uid": p_uid,
                    "symbol": str(pr["symbol"]),
                    "payload": payload,
                }
            )

        # 2. Mid-week checks & 3. Weekly reviews for included predictions
        if included_pred_ids:
            p_ph = ",".join("?" for _ in included_pred_ids)
            chk_rows = conn.execute(
                f"SELECT * FROM midweek_checks WHERE prediction_id IN ({p_ph}) ORDER BY id ASC",
                included_pred_ids,
            ).fetchall()
            for mc in chk_rows:
                cid = int(mc["id"])
                pred_uid = _lookup_cloud_uid_in_conn(conn, "prediction", mc["prediction_id"])
                if not pred_uid:
                    continue
                c_uid = _get_or_assign_cloud_uid_in_conn(
                    conn,
                    "midweek_check",
                    cid,
                    "chk",
                    f"chk|{pred_uid}|{mc['symbol']}|{mc['check_time']}",
                )
                if only_unsynced and synced_map.get(("midweek_check", cid), 0) > 0:
                    continue
                rev_pred_uid = _lookup_cloud_uid_in_conn(conn, "prediction", mc["revised_prediction_id"])
                upserts.append(
                    {
                        "entity_type": "midweek_check",
                        "cloud_uid": c_uid,
                        "symbol": str(mc["symbol"]),
                        "payload": {
                            "prediction_uid": pred_uid,
                            "revised_prediction_uid": rev_pred_uid,
                            "symbol": str(mc["symbol"]),
                            "check_time": str(mc["check_time"] or ""),
                            "current_price": mc["current_price"],
                            "pct_since_pred": mc["pct_since_pred"],
                            "trigger_hit": int(mc["trigger_hit"] or 0),
                            "severity": str(mc["severity"] or "NORMAL"),
                            "active_regime": str(mc["active_regime"] or ""),
                            "pillar_health_json": str(mc["pillar_health_json"] or "[]"),
                            "summary": str(mc["summary"] or ""),
                            "raw_news_json": (
                                "{}"
                                if str(mc["raw_news_json"] or "").strip() in {"", "[]"}
                                else str(mc["raw_news_json"])
                            ),
                            "created_at": str(mc["check_time"] or ""),
                        },
                    }
                )

            rev_rows = conn.execute(
                f"SELECT * FROM weekly_reviews WHERE prediction_id IN ({p_ph}) ORDER BY id ASC",
                included_pred_ids,
            ).fetchall()
            for rv in rev_rows:
                rid = int(rv["id"])
                pred_uid = _lookup_cloud_uid_in_conn(conn, "prediction", rv["prediction_id"])
                if not pred_uid:
                    continue
                r_uid = _get_or_assign_cloud_uid_in_conn(
                    conn,
                    "weekly_review",
                    rid,
                    "rev",
                    f"rev|{pred_uid}|{rv['symbol']}|{rv['week_label']}",
                )
                if only_unsynced and synced_map.get(("weekly_review", rid), 0) > 0:
                    continue
                rv_dict = dict(rv)
                upserts.append(
                    {
                        "entity_type": "weekly_review",
                        "cloud_uid": r_uid,
                        "symbol": str(rv["symbol"]),
                        "payload": {
                            "prediction_uid": pred_uid,
                            "symbol": str(rv["symbol"]),
                            "week_label": str(rv["week_label"] or ""),
                            "actual_open": rv["actual_open"],
                            "actual_close": rv["actual_close"],
                            "actual_high": rv["actual_high"],
                            "actual_low": rv["actual_low"],
                            "actual_pct": rv["actual_pct"],
                            "direction_hit": rv["direction_hit"],
                            "range_hit": rv["range_hit"],
                            "v1_direction_hit": rv_dict.get("v1_direction_hit"),
                            "v1_range_hit": rv_dict.get("v1_range_hit"),
                            "benchmark_symbol": str(rv_dict.get("benchmark_symbol") or ""),
                            "benchmark_pct": rv_dict.get("benchmark_pct"),
                            "alpha_pct": rv_dict.get("alpha_pct"),
                            "bull_score": rv["bull_score"],
                            "bear_score": rv["bear_score"],
                            "judge_score": rv["judge_score"],
                            "review_markdown": str(rv["review_markdown"] or ""),
                            "lessons_json": str(rv["lessons_json"] or "[]"),
                            "analytics_json": str(rv_dict.get("analytics_json") or "{}"),
                            "horizon_tier": str(rv_dict.get("horizon_tier") or "FULL_WEEK"),
                            "created_at": str(rv["created_at"] or ""),
                        },
                    }
                )

        # 4. Stock memories (symbol-specific + optional global memories)
        if norm_sym:
            if include_global_memories:
                mem_rows = conn.execute(
                    "SELECT * FROM stock_memories WHERE symbol = ? OR symbol IS NULL ORDER BY id ASC",
                    (norm_sym,),
                ).fetchall()
            else:
                mem_rows = conn.execute(
                    "SELECT * FROM stock_memories WHERE symbol = ? ORDER BY id ASC",
                    (norm_sym,),
                ).fetchall()
        else:
            mem_rows = conn.execute("SELECT * FROM stock_memories ORDER BY id ASC").fetchall()

        for mem in mem_rows:
            mid = int(mem["id"])
            if mem["source_review_id"] and int(mem["source_review_id"]) in excluded_review_ids:
                continue
            mem_dict = dict(mem)
            # Skip retired pre-V3.2 dogmatic archived memories when syncing
            if str(mem_dict.get("memory_kind") or "") == "LEGACY_CHECKLIST" and not int(mem["active"] or 0):
                continue
            m_sym = str(mem["symbol"]) if mem["symbol"] else ""
            m_uid = _get_or_assign_cloud_uid_in_conn(
                conn,
                "stock_memory",
                mid,
                "mem",
                f"mem|{m_sym or 'GLOBAL'}|{mem_dict.get('origin_week') or ''}|{mem['category']}|{str(mem['lesson'])[:160]}",
            )
            if only_unsynced and synced_map.get(("stock_memory", mid), 0) > 0:
                continue
            src_rev_uid = _lookup_cloud_uid_in_conn(conn, "weekly_review", mem["source_review_id"])
            upserts.append(
                {
                    "entity_type": "stock_memory",
                    "cloud_uid": m_uid,
                    "symbol": m_sym,
                    "payload": {
                        "source_review_uid": src_rev_uid,
                        "symbol": m_sym or None,
                        "lesson": str(mem["lesson"] or ""),
                        "category": str(mem["category"] or "GENERAL"),
                        "confidence_tier": str(mem_dict.get("confidence_tier") or "STRUCTURAL"),
                        "regime_tag": str(mem_dict.get("regime_tag") or "通用"),
                        "validated_count": int(mem_dict.get("validated_count") or 0),
                        "contradicted_count": int(mem_dict.get("contradicted_count") or 0),
                        "origin_week": str(mem_dict.get("origin_week") or ""),
                        "validated_weeks_json": str(mem_dict.get("validated_weeks_json") or "[]"),
                        "expires_at": str(mem_dict.get("expires_at") or ""),
                        "status_note": str(mem_dict.get("status_note") or ""),
                        "memory_kind": str(mem_dict.get("memory_kind") or "EMPIRICAL_MISS"),
                        "active": int(mem["active"] or 0),
                        "created_at": str(mem["created_at"] or ""),
                    },
                }
            )

    return upserts


def collect_prediction_delete_tombstones(db: Database, prediction_id: int) -> list[dict[str, Any]]:
    """Collect cloud tombstones before deleting a single prediction version locally."""
    from src.debate.engine import extract_iso_week_key

    pid = int(prediction_id)
    deletes: list[dict[str, Any]] = []
    with db.connect() as conn:
        row = conn.execute(
            "SELECT id, symbol, parent_id, week_label FROM predictions WHERE id = ?",
            (pid,),
        ).fetchone()
        if not row:
            return []
        sym = str(row["symbol"])
        p_uid = _lookup_cloud_uid_in_conn(conn, "prediction", pid)
        if p_uid:
            deletes.append({"entity_type": "prediction", "cloud_uid": p_uid, "symbol": sym})
            conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = 'prediction' AND local_id = ?", (pid,))

        chk_ids = [
            int(r["id"])
            for r in conn.execute("SELECT id FROM midweek_checks WHERE prediction_id = ?", (pid,)).fetchall()
        ]
        for cid in chk_ids:
            c_uid = _lookup_cloud_uid_in_conn(conn, "midweek_check", cid)
            if c_uid:
                deletes.append({"entity_type": "midweek_check", "cloud_uid": c_uid, "symbol": sym})
                conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = 'midweek_check' AND local_id = ?", (cid,))

        root_id = int(row["parent_id"] or row["id"])
        iso_wk = extract_iso_week_key(row["week_label"] or "")
        survivors = conn.execute(
            """
            SELECT id FROM predictions
            WHERE symbol = ? AND id != ?
              AND (id = ? OR parent_id = ? OR week_label LIKE ?)
            """,
            (sym, pid, root_id, root_id, f"{iso_wk}%"),
        ).fetchall()
        if not survivors:
            rv_ids = [
                int(r["id"])
                for r in conn.execute("SELECT id FROM weekly_reviews WHERE prediction_id = ?", (pid,)).fetchall()
            ]
            for rid in rv_ids:
                r_uid = _lookup_cloud_uid_in_conn(conn, "weekly_review", rid)
                if r_uid:
                    deletes.append({"entity_type": "weekly_review", "cloud_uid": r_uid, "symbol": sym})
                    conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = 'weekly_review' AND local_id = ?", (rid,))
                mem_ids = [
                    int(m["id"])
                    for m in conn.execute("SELECT id FROM stock_memories WHERE source_review_id = ?", (rid,)).fetchall()
                ]
                for mid in mem_ids:
                    m_uid = _lookup_cloud_uid_in_conn(conn, "stock_memory", mid)
                    if m_uid:
                        deletes.append({"entity_type": "stock_memory", "cloud_uid": m_uid, "symbol": sym})
                        conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = 'stock_memory' AND local_id = ?", (mid,))
    return deletes


def collect_symbol_deliberation_tombstones(db: Database, symbol: str) -> list[dict[str, Any]]:
    """Collect cloud tombstones before deleting all deliberations of `symbol` (`delete_debates=True`)."""
    norm_sym, _ = _safe_normalize_symbol(symbol)
    if not norm_sym:
        return []
    deletes: list[dict[str, Any]] = []
    with db.connect() as conn:
        for etype, tbl in (
            ("prediction", "predictions"),
            ("midweek_check", "midweek_checks"),
            ("weekly_review", "weekly_reviews"),
            ("stock_memory", "stock_memories"),
        ):
            ids = [
                int(r["id"])
                for r in conn.execute(f"SELECT id FROM {tbl} WHERE symbol = ?", (norm_sym,)).fetchall()
            ]
            for lid in ids:
                cuid = _lookup_cloud_uid_in_conn(conn, etype, lid)
                if cuid:
                    deletes.append({"entity_type": etype, "cloud_uid": cuid, "symbol": norm_sym})
                    conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = ? AND local_id = ?", (etype, lid))
    return deletes


def collect_memory_delete_tombstone(db: Database, memory_id: int) -> list[dict[str, Any]]:
    """Collect cloud tombstone before deleting a single `stock_memories` record."""
    mid = int(memory_id)
    with db.connect() as conn:
        row = conn.execute("SELECT id, symbol FROM stock_memories WHERE id = ?", (mid,)).fetchone()
        if not row:
            return []
        cuid = _lookup_cloud_uid_in_conn(conn, "stock_memory", mid)
        if not cuid:
            return []
        conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = 'stock_memory' AND local_id = ?", (mid,))
        return [{"entity_type": "stock_memory", "cloud_uid": cuid, "symbol": str(row["symbol"] or "")}]


def export_single_memory_upsert(db: Database, memory_id: int) -> list[dict[str, Any]]:
    """Export a single updated `stock_memories` row (e.g. after toggling active/inactive)."""
    mid = int(memory_id)
    with db.connect() as conn:
        mem = conn.execute("SELECT * FROM stock_memories WHERE id = ?", (mid,)).fetchone()
        if not mem:
            return []
        mem_dict = dict(mem)
        m_sym = str(mem["symbol"]) if mem["symbol"] else ""
        m_uid = _get_or_assign_cloud_uid_in_conn(
            conn,
            "stock_memory",
            mid,
            "mem",
            f"mem|{m_sym or 'GLOBAL'}|{mem_dict.get('origin_week') or ''}|{mem['category']}|{str(mem['lesson'])[:160]}",
        )
        src_rev_uid = _lookup_cloud_uid_in_conn(conn, "weekly_review", mem["source_review_id"])
        return [
            {
                "entity_type": "stock_memory",
                "cloud_uid": m_uid,
                "symbol": m_sym,
                "payload": {
                    "source_review_uid": src_rev_uid,
                    "symbol": m_sym or None,
                    "lesson": str(mem["lesson"] or ""),
                    "category": str(mem["category"] or "GENERAL"),
                    "confidence_tier": str(mem_dict.get("confidence_tier") or "STRUCTURAL"),
                    "regime_tag": str(mem_dict.get("regime_tag") or "通用"),
                    "validated_count": int(mem_dict.get("validated_count") or 0),
                    "contradicted_count": int(mem_dict.get("contradicted_count") or 0),
                    "origin_week": str(mem_dict.get("origin_week") or ""),
                    "validated_weeks_json": str(mem_dict.get("validated_weeks_json") or "[]"),
                    "expires_at": str(mem_dict.get("expires_at") or ""),
                    "status_note": str(mem_dict.get("status_note") or ""),
                    "memory_kind": str(mem_dict.get("memory_kind") or "EMPIRICAL_MISS"),
                    "active": int(mem["active"] or 0),
                    "created_at": str(mem["created_at"] or ""),
                },
            }
        ]


def apply_cloud_deliberation_changes(
    db: Database,
    items: list[dict[str, Any]] | None,
    revision: int,
) -> dict[str, int]:
    """Apply incremental cloud deliberation upserts & tombstones with relational ID remapping."""
    ts = now_iso()
    raw_items = [it for it in (items or []) if isinstance(it, dict) and it.get("cloud_uid")]
    deletes = [it for it in raw_items if it.get("deleted")]
    upserts = [it for it in raw_items if not it.get("deleted")]

    pred_upserts = sorted(
        [it for it in upserts if it.get("entity_type") == "prediction"],
        key=lambda it: (
            0 if not (it.get("payload") or {}).get("parent_uid") else 1,
            int((it.get("payload") or {}).get("version") or 1),
            str((it.get("payload") or {}).get("created_at") or ""),
        ),
    )
    chk_upserts = [it for it in upserts if it.get("entity_type") == "midweek_check"]
    rev_upserts = [it for it in upserts if it.get("entity_type") == "weekly_review"]
    mem_upserts = [it for it in upserts if it.get("entity_type") == "stock_memory"]

    applied_upserts = 0
    applied_deletes = 0

    with db.connect() as conn:
        # 1. Process tombstones in child -> parent order
        del_order = {"stock_memory": 0, "weekly_review": 1, "midweek_check": 2, "prediction": 3}
        for dit in sorted(deletes, key=lambda x: del_order.get(str(x.get("entity_type")), 9)):
            etype = str(dit.get("entity_type") or "")
            cuid = str(dit.get("cloud_uid") or "")
            lid = _lookup_local_id_in_conn(conn, etype, cuid)
            if lid is not None:
                if etype == "prediction":
                    conn.execute("DELETE FROM midweek_checks WHERE prediction_id = ?", (lid,))
                    conn.execute("UPDATE midweek_checks SET revised_prediction_id = NULL WHERE revised_prediction_id = ?", (lid,))
                    conn.execute("DELETE FROM weekly_reviews WHERE prediction_id = ?", (lid,))
                    conn.execute("DELETE FROM debate_runs WHERE prediction_id = ?", (lid,))
                    conn.execute("UPDATE predictions SET parent_id = NULL WHERE parent_id = ?", (lid,))
                    conn.execute("DELETE FROM predictions WHERE id = ?", (lid,))
                elif etype == "midweek_check":
                    conn.execute("DELETE FROM midweek_checks WHERE id = ?", (lid,))
                elif etype == "weekly_review":
                    conn.execute("DELETE FROM weekly_reviews WHERE id = ?", (lid,))
                elif etype == "stock_memory":
                    conn.execute("DELETE FROM stock_memories WHERE id = ?", (lid,))
                conn.execute("DELETE FROM cloud_sync_map WHERE entity_type = ? AND cloud_uid = ?", (etype, cuid))
                applied_deletes += 1

        # 2. Upsert predictions (`v1` root before `v2` child)
        for it in pred_upserts:
            cuid = str(it["cloud_uid"])
            p = it.get("payload") or {}
            sym, _ = _safe_normalize_symbol(str(p.get("symbol") or it.get("symbol") or ""))
            if not sym:
                continue
            item_rev = int(it.get("updated_rev") or revision or 1)
            parent_lid = _lookup_local_id_in_conn(conn, "prediction", p.get("parent_uid"))
            lid = _lookup_local_id_in_conn(conn, "prediction", cuid)
            if lid is not None:
                exists = conn.execute("SELECT id FROM predictions WHERE id = ?", (lid,)).fetchone()
                if not exists:
                    lid = None

            if lid is None:
                match = conn.execute(
                    """
                    SELECT id FROM predictions
                    WHERE symbol = ? AND week_label = ? AND version = ? AND created_at = ?
                    LIMIT 1
                    """,
                    (
                        sym,
                        str(p.get("week_label") or ""),
                        int(p.get("version") or 1),
                        str(p.get("created_at") or ""),
                    ),
                ).fetchone()
                if match:
                    lid = int(match["id"])

            vals = (
                sym,
                str(p.get("week_label") or ""),
                int(p.get("version") or 1),
                parent_lid,
                str(p.get("status") or "COMPLETED"),
                str(p.get("architecture_ver") or "stresstest_v3"),
                str(p.get("model_config_json") or "{}"),
                str(p.get("data_packet_json") or "{}"),
                str(p.get("thesis_json") or "{}"),
                str(p.get("stress_test_json") or "{}"),
                str(p.get("arbiter_json") or "{}"),
                str(p.get("bull_r1_json") or "{}"),
                str(p.get("bear_r1_json") or "{}"),
                str(p.get("judge_r1_json") or "{}"),
                str(p.get("bull_r2_json") or "{}"),
                str(p.get("bear_r2_json") or "{}"),
                str(p.get("judge_r2_json") or "{}"),
                str(p.get("position_advice_json") or "{}"),
                str(p.get("lights_rating") or ""),
                str(p.get("expected_direction") or ""),
                p.get("expected_low_pct"),
                p.get("expected_high_pct"),
                p.get("confidence"),
                p.get("support_price"),
                p.get("resistance_price"),
                str(p.get("invalidation_triggers_json") or "[]"),
                str(p.get("token_usage_json") or "{}"),
                str(p.get("created_at") or ts),
            )
            if lid is not None:
                conn.execute(
                    """
                    UPDATE predictions SET
                        symbol = ?, week_label = ?, version = ?, parent_id = ?, status = ?,
                        architecture_ver = ?, model_config_json = ?, data_packet_json = ?,
                        thesis_json = ?, stress_test_json = ?, arbiter_json = ?,
                        bull_r1_json = ?, bear_r1_json = ?, judge_r1_json = ?,
                        bull_r2_json = ?, bear_r2_json = ?, judge_r2_json = ?,
                        position_advice_json = ?, lights_rating = ?, expected_direction = ?,
                        expected_low_pct = ?, expected_high_pct = ?, confidence = ?,
                        support_price = ?, resistance_price = ?, invalidation_triggers_json = ?,
                        token_usage_json = ?, created_at = ?
                    WHERE id = ?
                    """,
                    (*vals, lid),
                )
            else:
                cur = conn.execute(
                    """
                    INSERT INTO predictions (
                        symbol, week_label, version, parent_id, status,
                        architecture_ver, model_config_json, data_packet_json,
                        thesis_json, stress_test_json, arbiter_json,
                        bull_r1_json, bear_r1_json, judge_r1_json,
                        bull_r2_json, bear_r2_json, judge_r2_json,
                        position_advice_json, lights_rating, expected_direction,
                        expected_low_pct, expected_high_pct, confidence,
                        support_price, resistance_price, invalidation_triggers_json,
                        token_usage_json, created_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    vals,
                )
                lid = int(cur.lastrowid)

            conn.execute(
                """
                INSERT INTO cloud_sync_map (entity_type, local_id, cloud_uid, synced_rev)
                VALUES ('prediction', ?, ?, ?)
                ON CONFLICT(entity_type, local_id) DO UPDATE SET
                    cloud_uid = excluded.cloud_uid,
                    synced_rev = excluded.synced_rev
                """,
                (lid, cuid, item_rev),
            )

            run_log = p.get("run_log")
            if isinstance(run_log, dict) and run_log.get("logs_json"):
                has_run = conn.execute(
                    "SELECT id FROM debate_runs WHERE prediction_id = ? LIMIT 1",
                    (lid,),
                ).fetchone()
                if not has_run:
                    conn.execute(
                        """
                        INSERT INTO debate_runs (
                            symbol, stock_name, custom_focus, status, current_step, progress_pct,
                            prediction_id, error_message, error_traceback, logs_json, started_at, finished_at
                        ) VALUES (?, ?, ?, 'COMPLETED', 'done', 100, ?, '', '', ?, ?, ?)
                        """,
                        (
                            sym,
                            str(run_log.get("stock_name") or ""),
                            str(run_log.get("custom_focus") or ""),
                            lid,
                            str(run_log.get("logs_json") or "[]"),
                            str(run_log.get("started_at") or p.get("created_at") or ts),
                            str(run_log.get("finished_at") or p.get("created_at") or ts),
                        ),
                    )
            applied_upserts += 1

        # 3. Upsert midweek_checks
        for it in chk_upserts:
            cuid = str(it["cloud_uid"])
            p = it.get("payload") or {}
            pred_lid = _lookup_local_id_in_conn(conn, "prediction", p.get("prediction_uid"))
            if pred_lid is None:
                continue
            rev_pred_lid = _lookup_local_id_in_conn(conn, "prediction", p.get("revised_prediction_uid"))
            sym, _ = _safe_normalize_symbol(str(p.get("symbol") or it.get("symbol") or ""))
            item_rev = int(it.get("updated_rev") or revision or 1)
            lid = _lookup_local_id_in_conn(conn, "midweek_check", cuid)
            if lid is not None and not conn.execute("SELECT id FROM midweek_checks WHERE id = ?", (lid,)).fetchone():
                lid = None
            if lid is None:
                match = conn.execute(
                    "SELECT id FROM midweek_checks WHERE prediction_id = ? AND check_time = ? LIMIT 1",
                    (pred_lid, str(p.get("check_time") or "")),
                ).fetchone()
                if match:
                    lid = int(match["id"])

            vals = (
                pred_lid,
                sym,
                str(p.get("check_time") or ts),
                p.get("current_price"),
                p.get("pct_since_pred"),
                int(p.get("trigger_hit") or 0),
                str(p.get("severity") or "NORMAL"),
                str(p.get("active_regime") or ""),
                str(p.get("pillar_health_json") or "[]"),
                str(p.get("summary") or ""),
                (
                    "{}"
                    if str(p.get("raw_news_json") or "").strip() in {"", "[]"}
                    else str(p.get("raw_news_json"))
                ),
                rev_pred_lid,
            )
            if lid is not None:
                conn.execute(
                    """
                    UPDATE midweek_checks SET
                        prediction_id = ?, symbol = ?, check_time = ?, current_price = ?,
                        pct_since_pred = ?, trigger_hit = ?, severity = ?, active_regime = ?,
                        pillar_health_json = ?, summary = ?, raw_news_json = ?, revised_prediction_id = ?
                    WHERE id = ?
                    """,
                    (*vals, lid),
                )
            else:
                cur = conn.execute(
                    """
                    INSERT INTO midweek_checks (
                        prediction_id, symbol, check_time, current_price,
                        pct_since_pred, trigger_hit, severity, active_regime,
                        pillar_health_json, summary, raw_news_json, revised_prediction_id
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    vals,
                )
                lid = int(cur.lastrowid)

            conn.execute(
                """
                INSERT INTO cloud_sync_map (entity_type, local_id, cloud_uid, synced_rev)
                VALUES ('midweek_check', ?, ?, ?)
                ON CONFLICT(entity_type, local_id) DO UPDATE SET
                    cloud_uid = excluded.cloud_uid,
                    synced_rev = excluded.synced_rev
                """,
                (lid, cuid, item_rev),
            )
            applied_upserts += 1

        # 4. Upsert weekly_reviews
        rv_cols = {r["name"] for r in conn.execute("PRAGMA table_info(weekly_reviews)").fetchall()}
        has_horizon_col = "horizon_tier" in rv_cols
        for it in rev_upserts:
            cuid = str(it["cloud_uid"])
            p = it.get("payload") or {}
            pred_lid = _lookup_local_id_in_conn(conn, "prediction", p.get("prediction_uid"))
            if pred_lid is None:
                continue
            sym, _ = _safe_normalize_symbol(str(p.get("symbol") or it.get("symbol") or ""))
            item_rev = int(it.get("updated_rev") or revision or 1)
            lid = _lookup_local_id_in_conn(conn, "weekly_review", cuid)
            if lid is not None and not conn.execute("SELECT id FROM weekly_reviews WHERE id = ?", (lid,)).fetchone():
                lid = None
            if lid is None:
                match = conn.execute(
                    "SELECT id FROM weekly_reviews WHERE prediction_id = ? LIMIT 1",
                    (pred_lid,),
                ).fetchone()
                if match:
                    lid = int(match["id"])

            base_vals = (
                pred_lid,
                sym,
                str(p.get("week_label") or ""),
                p.get("actual_open"),
                p.get("actual_close"),
                p.get("actual_high"),
                p.get("actual_low"),
                p.get("actual_pct"),
                p.get("direction_hit"),
                p.get("range_hit"),
                p.get("v1_direction_hit"),
                p.get("v1_range_hit"),
                str(p.get("benchmark_symbol") or ""),
                p.get("benchmark_pct"),
                p.get("alpha_pct"),
                p.get("bull_score"),
                p.get("bear_score"),
                p.get("judge_score"),
                str(p.get("review_markdown") or ""),
                str(p.get("lessons_json") or "[]"),
                str(p.get("analytics_json") or "{}"),
                str(p.get("created_at") or ts),
            )
            if lid is not None:
                if has_horizon_col:
                    conn.execute(
                        """
                        UPDATE weekly_reviews SET
                            prediction_id = ?, symbol = ?, week_label = ?,
                            actual_open = ?, actual_close = ?, actual_high = ?, actual_low = ?, actual_pct = ?,
                            direction_hit = ?, range_hit = ?, v1_direction_hit = ?, v1_range_hit = ?,
                            benchmark_symbol = ?, benchmark_pct = ?, alpha_pct = ?,
                            bull_score = ?, bear_score = ?, judge_score = ?,
                            review_markdown = ?, lessons_json = ?, analytics_json = ?, created_at = ?,
                            horizon_tier = ?
                        WHERE id = ?
                        """,
                        (*base_vals, str(p.get("horizon_tier") or "FULL_WEEK"), lid),
                    )
                else:
                    conn.execute(
                        """
                        UPDATE weekly_reviews SET
                            prediction_id = ?, symbol = ?, week_label = ?,
                            actual_open = ?, actual_close = ?, actual_high = ?, actual_low = ?, actual_pct = ?,
                            direction_hit = ?, range_hit = ?, v1_direction_hit = ?, v1_range_hit = ?,
                            benchmark_symbol = ?, benchmark_pct = ?, alpha_pct = ?,
                            bull_score = ?, bear_score = ?, judge_score = ?,
                            review_markdown = ?, lessons_json = ?, analytics_json = ?, created_at = ?
                        WHERE id = ?
                        """,
                        (*base_vals, lid),
                    )
            else:
                if has_horizon_col:
                    cur = conn.execute(
                        """
                        INSERT INTO weekly_reviews (
                            prediction_id, symbol, week_label,
                            actual_open, actual_close, actual_high, actual_low, actual_pct,
                            direction_hit, range_hit, v1_direction_hit, v1_range_hit,
                            benchmark_symbol, benchmark_pct, alpha_pct,
                            bull_score, bear_score, judge_score,
                            review_markdown, lessons_json, analytics_json, created_at, horizon_tier
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        (*base_vals, str(p.get("horizon_tier") or "FULL_WEEK")),
                    )
                else:
                    cur = conn.execute(
                        """
                        INSERT INTO weekly_reviews (
                            prediction_id, symbol, week_label,
                            actual_open, actual_close, actual_high, actual_low, actual_pct,
                            direction_hit, range_hit, v1_direction_hit, v1_range_hit,
                            benchmark_symbol, benchmark_pct, alpha_pct,
                            bull_score, bear_score, judge_score,
                            review_markdown, lessons_json, analytics_json, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        base_vals,
                    )
                lid = int(cur.lastrowid)

            conn.execute(
                """
                INSERT INTO cloud_sync_map (entity_type, local_id, cloud_uid, synced_rev)
                VALUES ('weekly_review', ?, ?, ?)
                ON CONFLICT(entity_type, local_id) DO UPDATE SET
                    cloud_uid = excluded.cloud_uid,
                    synced_rev = excluded.synced_rev
                """,
                (lid, cuid, item_rev),
            )
            applied_upserts += 1

        # 5. Upsert stock_memories
        mem_cols = {r["name"] for r in conn.execute("PRAGMA table_info(stock_memories)").fetchall()}
        has_mem_kind = "memory_kind" in mem_cols
        for it in mem_upserts:
            cuid = str(it["cloud_uid"])
            p = it.get("payload") or {}
            raw_sym = p.get("symbol")
            m_sym: str | None = None
            if raw_sym:
                norm_c, _ = _safe_normalize_symbol(str(raw_sym))
                m_sym = norm_c or None
            src_rev_lid = _lookup_local_id_in_conn(conn, "weekly_review", p.get("source_review_uid"))
            item_rev = int(it.get("updated_rev") or revision or 1)
            lid = _lookup_local_id_in_conn(conn, "stock_memory", cuid)
            if lid is not None and not conn.execute("SELECT id FROM stock_memories WHERE id = ?", (lid,)).fetchone():
                lid = None
            if lid is None:
                match = conn.execute(
                    """
                    SELECT id FROM stock_memories
                    WHERE COALESCE(symbol, '') = COALESCE(?, '') AND lesson = ?
                    LIMIT 1
                    """,
                    (m_sym, str(p.get("lesson") or "")),
                ).fetchone()
                if match:
                    lid = int(match["id"])

            base_m_vals = (
                m_sym,
                src_rev_lid,
                str(p.get("lesson") or ""),
                str(p.get("category") or "GENERAL"),
                str(p.get("confidence_tier") or "STRUCTURAL"),
                str(p.get("regime_tag") or "通用"),
                int(p.get("validated_count") or 0),
                int(p.get("contradicted_count") or 0),
                str(p.get("origin_week") or ""),
                str(p.get("validated_weeks_json") or "[]"),
                str(p.get("expires_at") or ""),
                str(p.get("status_note") or ""),
                int(p.get("active") if p.get("active") is not None else 1),
                str(p.get("created_at") or ts),
            )
            if lid is not None:
                if has_mem_kind:
                    conn.execute(
                        """
                        UPDATE stock_memories SET
                            symbol = ?, source_review_id = ?, lesson = ?, category = ?,
                            confidence_tier = ?, regime_tag = ?, validated_count = ?, contradicted_count = ?,
                            origin_week = ?, validated_weeks_json = ?, expires_at = ?, status_note = ?,
                            active = ?, created_at = ?, memory_kind = ?
                        WHERE id = ?
                        """,
                        (*base_m_vals, str(p.get("memory_kind") or "EMPIRICAL_MISS"), lid),
                    )
                else:
                    conn.execute(
                        """
                        UPDATE stock_memories SET
                            symbol = ?, source_review_id = ?, lesson = ?, category = ?,
                            confidence_tier = ?, regime_tag = ?, validated_count = ?, contradicted_count = ?,
                            origin_week = ?, validated_weeks_json = ?, expires_at = ?, status_note = ?,
                            active = ?, created_at = ?
                        WHERE id = ?
                        """,
                        (*base_m_vals, lid),
                    )
            else:
                if has_mem_kind:
                    cur = conn.execute(
                        """
                        INSERT INTO stock_memories (
                            symbol, source_review_id, lesson, category,
                            confidence_tier, regime_tag, validated_count, contradicted_count,
                            origin_week, validated_weeks_json, expires_at, status_note,
                            active, created_at, memory_kind
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        (*base_m_vals, str(p.get("memory_kind") or "EMPIRICAL_MISS")),
                    )
                else:
                    cur = conn.execute(
                        """
                        INSERT INTO stock_memories (
                            symbol, source_review_id, lesson, category,
                            confidence_tier, regime_tag, validated_count, contradicted_count,
                            origin_week, validated_weeks_json, expires_at, status_note,
                            active, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        base_m_vals,
                    )
                lid = int(cur.lastrowid)

            conn.execute(
                """
                INSERT INTO cloud_sync_map (entity_type, local_id, cloud_uid, synced_rev)
                VALUES ('stock_memory', ?, ?, ?)
                ON CONFLICT(entity_type, local_id) DO UPDATE SET
                    cloud_uid = excluded.cloud_uid,
                    synced_rev = excluded.synced_rev
                """,
                (lid, cuid, item_rev),
            )
            applied_upserts += 1

    db.sync_unlogged_predictions_to_usage_events()
    db.update_settings({"cloud_deliberation_revision": str(max(0, int(revision)))})
    with _PULL_CHECK_LOCK:
        _LAST_DELIB_CHECK_AT[str(db.db_path)] = time.monotonic()

    return {
        "applied_upserts": applied_upserts,
        "applied_deletes": applied_deletes,
        "revision": max(0, int(revision)),
    }


def _mark_upserts_synced(db: Database, upserts: list[dict[str, Any]], revision: int) -> None:
    if not upserts or revision <= 0:
        return
    with db.connect() as conn:
        for it in upserts:
            etype = str(it.get("entity_type") or "")
            cuid = str(it.get("cloud_uid") or "")
            if etype and cuid:
                conn.execute(
                    "UPDATE cloud_sync_map SET synced_rev = ? WHERE entity_type = ? AND cloud_uid = ?",
                    (int(revision), etype, cuid),
                )


def clear_local_personal_portfolio(
    db: Database,
    *,
    seed_watchlist: list[dict[str, Any]] | None = None,
    clear_deliberations: bool = True,
    restore_xr_seed_bundle: dict[str, Any] | None = None,
) -> dict[str, int]:
    """Clear personal `watchlist`, `trades`, and deliberations on privacy logout, optionally re-seeding guest showcase."""
    ts = now_iso()
    seeded = 0
    seen: set[str] = set()
    seeded_pred_ids: list[int] = []

    with db.connect() as conn:
        conn.execute("DELETE FROM trades")
        conn.execute("DELETE FROM watchlist")
        if clear_deliberations:
            conn.execute("DELETE FROM midweek_checks")
            conn.execute("DELETE FROM weekly_reviews")
            conn.execute("DELETE FROM stock_memories")
            conn.execute("DELETE FROM debate_runs")
            conn.execute("DELETE FROM predictions")
            conn.execute("DELETE FROM usage_events")
            conn.execute("DELETE FROM cloud_sync_map")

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

        if clear_deliberations and isinstance(restore_xr_seed_bundle, dict):
            from src.xr_bridge import _bump_sqlite_sequences_in_conn, _upsert_remote_prediction_bundle_in_conn

            for pred in restore_xr_seed_bundle.get("predictions") or []:
                if isinstance(pred, dict) and pred.get("id"):
                    _upsert_remote_prediction_bundle_in_conn(conn, pred, checks=None, review=None)
                    seeded_pred_ids.append(int(pred["id"]))
            for mc in restore_xr_seed_bundle.get("midweek_checks") or []:
                if isinstance(mc, dict) and mc.get("prediction_id"):
                    _upsert_remote_prediction_bundle_in_conn(
                        conn,
                        {"id": int(mc["prediction_id"]), "symbol": str(mc.get("symbol") or "000000")},
                        checks=[mc],
                        review=None,
                    )
            for rv in restore_xr_seed_bundle.get("weekly_reviews") or []:
                if isinstance(rv, dict) and rv.get("prediction_id"):
                    _upsert_remote_prediction_bundle_in_conn(
                        conn,
                        {"id": int(rv["prediction_id"]), "symbol": str(rv.get("symbol") or "000000")},
                        checks=None,
                        review=rv,
                    )
            _bump_sqlite_sequences_in_conn(conn)

    settings_updates = {
        "cloud_portfolio_revision": "0",
        "cloud_deliberation_revision": "0",
        "local_portfolio_dirty": "",
        "last_bound_user_id": "",
    }
    if seeded_pred_ids:
        settings_updates["xr_synced_remote_pred_ids_json"] = json.dumps(sorted(set(seeded_pred_ids)))
    db.update_settings(settings_updates)
    with _PULL_CHECK_LOCK:
        _LAST_PULL_CHECK_AT.pop(str(db.db_path), None)
        _LAST_DELIB_CHECK_AT.pop(str(db.db_path), None)
    return {"watchlist_count": seeded, "trade_count": 0, "seeded_predictions": len(seeded_pred_ids)}


# ==============================================================================
# 3. Cloud HTTP Push / Pull Orchestrators (Sync & Async)
# ==============================================================================


def _resolve_cloud_credentials(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
) -> tuple[str, str, int, int]:
    settings = db.get_all_settings()
    tok = (token if token is not None else settings.get("cloud_auth_token") or "").strip()
    base = (
        base_url
        or settings.get("cloud_base_url")
        or "https://stop-dreaming.com/lights-pay"
    ).strip().rstrip("/")
    try:
        p_rev = int(settings.get("cloud_portfolio_revision") or 0)
    except (TypeError, ValueError):
        p_rev = 0
    try:
        d_rev = int(settings.get("cloud_deliberation_revision") or 0)
    except (TypeError, ValueError):
        d_rev = 0
    return base, tok, max(0, p_rev), max(0, d_rev)


async def push_local_deliberations_to_cloud_async(
    db: Database,
    *,
    symbol: str | None = None,
    prediction_id: int | None = None,
    upserts_override: list[dict[str, Any]] | None = None,
    deletes: list[dict[str, Any]] | None = None,
    exclude_prediction_ids: set[int] | None = None,
    only_unsynced: bool = False,
    base_url: str | None = None,
    token: str | None = None,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 20.0,
) -> dict[str, Any] | None:
    """Push new/updated/deleted deliberation dossiers to `POST /v1/deliberations/push` if logged in."""
    base, tok, _, local_d_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return None

    upserts = (
        upserts_override
        if upserts_override is not None
        else export_local_deliberation_upserts(
            db,
            symbol=symbol,
            prediction_id=prediction_id,
            exclude_prediction_ids=exclude_prediction_ids,
            only_unsynced=only_unsynced,
        )
    )
    del_list = list(deletes or [])
    if not upserts and not del_list:
        return {"revision": local_d_rev, "applied_upserts": 0, "applied_deletes": 0}

    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)
    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        async with httpx.AsyncClient(**client_kwargs) as client:
            resp = await client.post(
                f"{base}/v1/deliberations/push",
                headers=headers,
                json={"upserts": upserts, "deletes": del_list},
            )
        if resp.status_code >= 400:
            logger.warning("Deliberations async push HTTP %s: %s", resp.status_code, resp.text[:200])
            return None
        data = resp.json() if resp.content else {}
        new_rev = int(data.get("revision") or 0)
        _mark_upserts_synced(db, upserts, new_rev)
        # Only fast-forward local `cloud_deliberation_revision` if we were already caught up (`new_rev == local_d_rev + 1`)
        if new_rev > 0 and (local_d_rev == 0 or new_rev == local_d_rev + 1):
            db.update_settings({"cloud_deliberation_revision": str(new_rev)})
        with _PULL_CHECK_LOCK:
            _LAST_DELIB_CHECK_AT[str(db.db_path)] = time.monotonic()
        return data
    except Exception as exc:
        logger.warning("Deliberations async push failed: %s", exc)
        return None


def push_local_deliberations_to_cloud_sync(
    db: Database,
    *,
    symbol: str | None = None,
    prediction_id: int | None = None,
    upserts_override: list[dict[str, Any]] | None = None,
    deletes: list[dict[str, Any]] | None = None,
    exclude_prediction_ids: set[int] | None = None,
    only_unsynced: bool = False,
    base_url: str | None = None,
    token: str | None = None,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 15.0,
) -> dict[str, Any] | None:
    """Synchronous variant of `push_local_deliberations_to_cloud_async`."""
    base, tok, _, local_d_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return None

    upserts = (
        upserts_override
        if upserts_override is not None
        else export_local_deliberation_upserts(
            db,
            symbol=symbol,
            prediction_id=prediction_id,
            exclude_prediction_ids=exclude_prediction_ids,
            only_unsynced=only_unsynced,
        )
    )
    del_list = list(deletes or [])
    if not upserts and not del_list:
        return {"revision": local_d_rev, "applied_upserts": 0, "applied_deletes": 0}

    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)
    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        with httpx.Client(**client_kwargs) as client:
            resp = client.post(
                f"{base}/v1/deliberations/push",
                headers=headers,
                json={"upserts": upserts, "deletes": del_list},
            )
        if resp.status_code >= 400:
            logger.warning("Deliberations sync push HTTP %s: %s", resp.status_code, resp.text[:200])
            return None
        data = resp.json() if resp.content else {}
        new_rev = int(data.get("revision") or 0)
        _mark_upserts_synced(db, upserts, new_rev)
        if new_rev > 0 and (local_d_rev == 0 or new_rev == local_d_rev + 1):
            db.update_settings({"cloud_deliberation_revision": str(new_rev)})
        with _PULL_CHECK_LOCK:
            _LAST_DELIB_CHECK_AT[str(db.db_path)] = time.monotonic()
        return data
    except Exception as exc:
        logger.warning("Deliberations sync push failed: %s", exc)
        return None


async def pull_cloud_deliberations_if_updated_async(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
    since_revision_override: int | None = None,
    force: bool = False,
    min_interval_sec: float = 2.5,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 15.0,
) -> bool:
    """Pull incremental deliberation deltas from `GET /v1/deliberations/changes`."""
    base, tok, _, local_d_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return False

    since_rev = since_revision_override if since_revision_override is not None else local_d_rev
    db_key = str(db.db_path)
    now_m = time.monotonic()
    if not force:
        with _PULL_CHECK_LOCK:
            last_m = _LAST_DELIB_CHECK_AT.get(db_key, 0.0)
            if (now_m - last_m) < min_interval_sec:
                return False
            _LAST_DELIB_CHECK_AT[db_key] = now_m
    else:
        with _PULL_CHECK_LOCK:
            _LAST_DELIB_CHECK_AT[db_key] = now_m

    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)
    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        async with httpx.AsyncClient(**client_kwargs) as client:
            resp = await client.get(
                f"{base}/v1/deliberations/changes",
                params={"since_revision": since_rev},
                headers=headers,
            )
        if resp.status_code >= 400:
            return False
        data = resp.json() if resp.content else {}
        if data.get("not_modified"):
            return False
        rev = int(data.get("revision") or 0)
        applied = apply_cloud_deliberation_changes(db, data.get("items") or [], rev)
        return bool(applied["applied_upserts"] > 0 or applied["applied_deletes"] > 0)
    except Exception as exc:
        logger.debug("Deliberations async pull skipped: %s", exc)
        return False


def pull_cloud_deliberations_if_updated_sync(
    db: Database,
    *,
    base_url: str | None = None,
    token: str | None = None,
    since_revision_override: int | None = None,
    force: bool = False,
    min_interval_sec: float = 2.5,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 12.0,
) -> bool:
    """Synchronous variant of `pull_cloud_deliberations_if_updated_async`."""
    base, tok, _, local_d_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
    if not tok:
        return False

    since_rev = since_revision_override if since_revision_override is not None else local_d_rev
    db_key = str(db.db_path)
    now_m = time.monotonic()
    if not force:
        with _PULL_CHECK_LOCK:
            last_m = _LAST_DELIB_CHECK_AT.get(db_key, 0.0)
            if (now_m - last_m) < min_interval_sec:
                return False
            _LAST_DELIB_CHECK_AT[db_key] = now_m
    else:
        with _PULL_CHECK_LOCK:
            _LAST_DELIB_CHECK_AT[db_key] = now_m

    headers: dict[str, str] = {"Authorization": f"Bearer {tok}"}
    if extra_headers:
        headers.update(extra_headers)
    client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
    if transport is not None:
        client_kwargs["transport"] = transport

    try:
        with httpx.Client(**client_kwargs) as client:
            resp = client.get(
                f"{base}/v1/deliberations/changes",
                params={"since_revision": since_rev},
                headers=headers,
            )
        if resp.status_code >= 400:
            return False
        data = resp.json() if resp.content else {}
        if data.get("not_modified"):
            return False
        rev = int(data.get("revision") or 0)
        applied = apply_cloud_deliberation_changes(db, data.get("items") or [], rev)
        return bool(applied["applied_upserts"] > 0 or applied["applied_deletes"] > 0)
    except Exception as exc:
        logger.debug("Deliberations sync pull skipped: %s", exc)
        return False


async def sync_portfolio_on_login_async(
    db: Database,
    *,
    base_url: str,
    token: str,
    user_id: int | str = "",
    can_seed_cloud: bool = True,
    can_seed_deliberations: bool | None = None,
    purge_xr_showcase: bool = False,
    extra_headers: dict[str, str] | None = None,
    transport: Any = None,
    timeout: float = 20.0,
) -> dict[str, Any]:
    """Bind/pull Watchlist, Holdings (`trades`), and full Deliberation history on login or registration."""
    clean_base = (base_url or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
    clean_tok = (token or "").strip()
    if not clean_tok:
        return {"sync_action": "skipped", "initialized": False, "revision": 0}

    uid_str = str(user_id or "").strip()
    prev_bound = (db.get_all_settings().get("last_bound_user_id") or "").strip()
    allow_seed_delib = (
        bool(can_seed_deliberations)
        if can_seed_deliberations is not None
        else (prev_bound in {"", uid_str})
    )

    # Capture any XR showcase prediction IDs BEFORE purging them so personal BYOK debates are uploaded while showcase seeds are excluded
    xr_showcase_excl = get_xr_showcase_only_prediction_ids(db) if purge_xr_showcase else set()

    # If switching from User A's kept local copy into User B's account, wipe User A's local personal deliberations first
    if prev_bound and uid_str and prev_bound != uid_str:
        clear_local_personal_portfolio(db, clear_deliberations=True)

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

    if action == "pulled_from_cloud":
        applied = apply_cloud_portfolio_snapshot(
            db,
            data.get("watchlist") or [],
            data.get("trades") or [],
            rev,
        )
        out_res: dict[str, Any] = {"sync_action": action, **applied}
    elif action == "bound_local_to_cloud":
        db.update_settings(
            {
                "cloud_portfolio_revision": str(max(1, rev)),
                "local_portfolio_dirty": "1",
            }
        )
        out_res = {
            "sync_action": action,
            "watchlist_count": len(snap["watchlist"]),
            "trade_count": len(snap["trades"]),
            "revision": max(1, rev),
        }
    else:
        # `empty_uninitialized`: clear untouched showcase watchlist/trades, keeping personal BYOK deliberations if any
        if not can_seed_cloud:
            clear_local_personal_portfolio(db, clear_deliberations=False)
        db.update_settings({"cloud_portfolio_revision": "0"})
        out_res = {"sync_action": "empty_uninitialized", "watchlist_count": 0, "trade_count": 0, "revision": 0}

    # --- Synchronize Deliberations (Predictions, Mid-Week Checks, Weekend Reviews, Memories) ---
    if purge_xr_showcase:
        purge_xr_showcase_predictions(db)

    if allow_seed_delib:
        unsynced_upserts = export_local_deliberation_upserts(
            db,
            exclude_prediction_ids=xr_showcase_excl,
            only_unsynced=True,
        )
        if unsynced_upserts:
            await push_local_deliberations_to_cloud_async(
                db,
                upserts_override=unsynced_upserts,
                base_url=clean_base,
                token=clean_tok,
                extra_headers=extra_headers,
                transport=transport,
            )

    # Full pull (`since_revision=0`) ensures every prediction/check/review from all other devices is present locally
    await pull_cloud_deliberations_if_updated_async(
        db,
        base_url=clean_base,
        token=clean_tok,
        since_revision_override=0,
        force=True,
        extra_headers=extra_headers,
        transport=transport,
    )

    with db.connect() as conn:
        total_preds = int(conn.execute("SELECT COUNT(*) FROM predictions").fetchone()[0])
    out_res["prediction_count"] = total_preds

    if uid_str:
        db.update_settings({"cloud_user_id": uid_str, "last_bound_user_id": uid_str})
    with _PULL_CHECK_LOCK:
        _LAST_PULL_CHECK_AT[str(db.db_path)] = time.monotonic()
        _LAST_DELIB_CHECK_AT[str(db.db_path)] = time.monotonic()
    return out_res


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
    base, tok, _, _ = _resolve_cloud_credentials(db, base_url=base_url, token=token)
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
    base, tok, _, _ = _resolve_cloud_credentials(db, base_url=base_url, token=token)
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
    """Check `GET /v1/portfolio?known_revision=...` and apply portfolio + piggybacked deliberation deltas."""
    base, tok, known_rev, local_d_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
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

    changed = False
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
        if not data.get("not_modified") and data.get("initialized"):
            rev = int(data.get("revision") or 0)
            apply_cloud_portfolio_snapshot(
                db,
                data.get("watchlist") or [],
                data.get("trades") or [],
                rev,
            )
            changed = True

        remote_d_rev = data.get("deliberation_revision")
        if remote_d_rev is None or int(remote_d_rev) > local_d_rev:
            if pull_cloud_deliberations_if_updated_sync(
                db,
                base_url=base,
                token=tok,
                force=True,
                extra_headers=extra_headers,
                transport=transport,
            ):
                changed = True
        return changed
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
    """Async variant of `pull_cloud_portfolio_if_updated_sync` (also pulls piggybacked deliberation deltas)."""
    base, tok, known_rev, local_d_rev = _resolve_cloud_credentials(db, base_url=base_url, token=token)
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

    changed = False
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
        if not data.get("not_modified") and data.get("initialized"):
            rev = int(data.get("revision") or 0)
            apply_cloud_portfolio_snapshot(
                db,
                data.get("watchlist") or [],
                data.get("trades") or [],
                rev,
            )
            changed = True

        remote_d_rev = data.get("deliberation_revision")
        if remote_d_rev is None or int(remote_d_rev) > local_d_rev:
            if await pull_cloud_deliberations_if_updated_async(
                db,
                base_url=base,
                token=tok,
                force=True,
                extra_headers=extra_headers,
                transport=transport,
            ):
                changed = True
        return changed
    except Exception as exc:
        logger.debug("Portfolio async pull check skipped: %s", exc)
        return False
