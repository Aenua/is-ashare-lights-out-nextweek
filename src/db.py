"""SQLite database schema and connection utilities."""

from __future__ import annotations

import sqlite3
from contextlib import contextmanager
from datetime import datetime
from pathlib import Path
from typing import Iterator

from src.config import DB_PATH, DEFAULT_SETTINGS, ensure_data_dir

SCHEMA_SQL = """
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS watchlist (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL DEFAULT '',
    market TEXT NOT NULL,
    industry TEXT NOT NULL DEFAULT '',
    note TEXT NOT NULL DEFAULT '',
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS trades (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT NOT NULL,
    trade_type TEXT NOT NULL CHECK (trade_type IN ('INIT', 'BUY', 'SELL', 'DIVIDEND', 'BONUS')),
    trade_date TEXT NOT NULL,
    shares REAL NOT NULL DEFAULT 0,
    price REAL NOT NULL DEFAULT 0,
    amount REAL NOT NULL DEFAULT 0,
    fee REAL NOT NULL DEFAULT 0,
    note TEXT NOT NULL DEFAULT '',
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_trades_symbol_date ON trades(symbol, trade_date, id);

CREATE TABLE IF NOT EXISTS predictions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT NOT NULL,
    week_label TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    parent_id INTEGER,
    status TEXT NOT NULL DEFAULT 'COMPLETED',
    architecture_ver TEXT NOT NULL DEFAULT 'mad_v2',
    model_config_json TEXT NOT NULL DEFAULT '{}',
    data_packet_json TEXT NOT NULL DEFAULT '{}',
    thesis_json TEXT NOT NULL DEFAULT '{}',
    stress_test_json TEXT NOT NULL DEFAULT '{}',
    arbiter_json TEXT NOT NULL DEFAULT '{}',
    bull_r1_json TEXT NOT NULL DEFAULT '{}',
    bear_r1_json TEXT NOT NULL DEFAULT '{}',
    judge_r1_json TEXT NOT NULL DEFAULT '{}',
    bull_r2_json TEXT NOT NULL DEFAULT '{}',
    bear_r2_json TEXT NOT NULL DEFAULT '{}',
    judge_r2_json TEXT NOT NULL DEFAULT '{}',
    position_advice_json TEXT NOT NULL DEFAULT '{}',
    lights_rating TEXT NOT NULL DEFAULT '',
    expected_direction TEXT NOT NULL DEFAULT '',
    expected_low_pct REAL,
    expected_high_pct REAL,
    confidence INTEGER,
    support_price REAL,
    resistance_price REAL,
    invalidation_triggers_json TEXT NOT NULL DEFAULT '[]',
    token_usage_json TEXT NOT NULL DEFAULT '{}',
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_predictions_symbol_week ON predictions(symbol, week_label, version);

CREATE TABLE IF NOT EXISTS midweek_checks (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    prediction_id INTEGER NOT NULL,
    symbol TEXT NOT NULL,
    check_time TEXT NOT NULL,
    current_price REAL,
    pct_since_pred REAL,
    trigger_hit INTEGER NOT NULL DEFAULT 0,
    severity TEXT NOT NULL DEFAULT 'NORMAL',
    active_regime TEXT NOT NULL DEFAULT '',
    pillar_health_json TEXT NOT NULL DEFAULT '[]',
    summary TEXT NOT NULL DEFAULT '',
    raw_news_json TEXT NOT NULL DEFAULT '[]',
    revised_prediction_id INTEGER,
    FOREIGN KEY (prediction_id) REFERENCES predictions(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS weekly_reviews (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    prediction_id INTEGER NOT NULL,
    symbol TEXT NOT NULL,
    week_label TEXT NOT NULL,
    actual_open REAL,
    actual_close REAL,
    actual_high REAL,
    actual_low REAL,
    actual_pct REAL,
    direction_hit INTEGER,
    range_hit INTEGER,
    v1_direction_hit INTEGER,
    v1_range_hit INTEGER,
    benchmark_symbol TEXT NOT NULL DEFAULT '',
    benchmark_pct REAL,
    alpha_pct REAL,
    bull_score REAL,
    bear_score REAL,
    judge_score REAL,
    review_markdown TEXT NOT NULL DEFAULT '',
    lessons_json TEXT NOT NULL DEFAULT '[]',
    analytics_json TEXT NOT NULL DEFAULT '{}',
    created_at TEXT NOT NULL,
    FOREIGN KEY (prediction_id) REFERENCES predictions(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS stock_memories (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT,
    source_review_id INTEGER,
    lesson TEXT NOT NULL,
    category TEXT NOT NULL DEFAULT 'GENERAL',
    confidence_tier TEXT NOT NULL DEFAULT 'STRUCTURAL',
    regime_tag TEXT NOT NULL DEFAULT '通用',
    validated_count INTEGER NOT NULL DEFAULT 0,
    contradicted_count INTEGER NOT NULL DEFAULT 0,
    origin_week TEXT NOT NULL DEFAULT '',
    validated_weeks_json TEXT NOT NULL DEFAULT '[]',
    expires_at TEXT NOT NULL DEFAULT '',
    status_note TEXT NOT NULL DEFAULT '',
    active INTEGER NOT NULL DEFAULT 1,
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS app_settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL DEFAULT '',
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS data_cache (
    cache_key TEXT PRIMARY KEY,
    payload_json TEXT NOT NULL,
    fetched_at TEXT NOT NULL,
    expires_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS debate_runs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT NOT NULL,
    stock_name TEXT NOT NULL DEFAULT '',
    custom_focus TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'RUNNING',
    current_step TEXT NOT NULL DEFAULT '',
    progress_pct INTEGER NOT NULL DEFAULT 0,
    prediction_id INTEGER,
    error_message TEXT NOT NULL DEFAULT '',
    error_traceback TEXT NOT NULL DEFAULT '',
    logs_json TEXT NOT NULL DEFAULT '[]',
    started_at TEXT NOT NULL,
    finished_at TEXT NOT NULL DEFAULT ''
);

CREATE INDEX IF NOT EXISTS idx_debate_runs_symbol_id ON debate_runs(symbol, id DESC);

CREATE TABLE IF NOT EXISTS usage_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    op_type TEXT NOT NULL,
    op_label TEXT NOT NULL,
    symbol TEXT NOT NULL DEFAULT '',
    stock_name TEXT NOT NULL DEFAULT '',
    ref_id INTEGER,
    token_usage_json TEXT NOT NULL DEFAULT '{}',
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_usage_events_id_desc ON usage_events(id DESC);
CREATE INDEX IF NOT EXISTS idx_usage_events_ref ON usage_events(op_type, ref_id);

CREATE TABLE IF NOT EXISTS xr_spatial_widgets (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    anchor_uuid TEXT NOT NULL DEFAULT '',
    source_key TEXT NOT NULL,
    bind_mode TEXT NOT NULL DEFAULT 'FOLLOW_FOCUS' CHECK (bind_mode IN ('GLOBAL', 'FOLLOW_FOCUS', 'PINNED')),
    pinned_symbol TEXT NOT NULL DEFAULT '',
    pos_x REAL NOT NULL DEFAULT 0.0,
    pos_y REAL NOT NULL DEFAULT 1.35,
    pos_z REAL NOT NULL DEFAULT -1.45,
    rot_pitch REAL NOT NULL DEFAULT 0.0,
    rot_yaw REAL NOT NULL DEFAULT 0.0,
    rot_roll REAL NOT NULL DEFAULT 0.0,
    scale REAL NOT NULL DEFAULT 1.0,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_xr_widgets_source ON xr_spatial_widgets(source_key);

CREATE TABLE IF NOT EXISTS cloud_sync_map (
    entity_type TEXT NOT NULL,
    local_id INTEGER NOT NULL,
    cloud_uid TEXT NOT NULL,
    synced_rev INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (entity_type, local_id),
    UNIQUE (entity_type, cloud_uid)
);
"""


def now_iso() -> str:
    return datetime.now().isoformat(timespec="seconds")


def expire_stale_memories_in_conn(conn: sqlite3.Connection, today_str: str | None = None) -> int:
    """Auto-archive active memories whose TTL (`expires_at`) has elapsed or are >60d old without re-validation."""
    from datetime import timedelta

    ref_day = (today_str or datetime.now().strftime("%Y-%m-%d"))[:10]
    try:
        cutoff_60d = (datetime.strptime(ref_day, "%Y-%m-%d") - timedelta(days=60)).strftime("%Y-%m-%d")
    except ValueError:
        cutoff_60d = ""

    cur1 = conn.execute(
        """
        UPDATE stock_memories
        SET active = 0,
            status_note = '超过时效半衰期未获复盘再验证，已自动休眠归档'
        WHERE active = 1 AND expires_at != '' AND SUBSTR(expires_at, 1, 10) < ?
        """,
        (ref_day,),
    )
    changed = int(cur1.rowcount or 0)
    if cutoff_60d:
        cur2 = conn.execute(
            """
            UPDATE stock_memories
            SET active = 0,
                status_note = '创建满60日未获复盘再验证，已自动休眠归档'
            WHERE active = 1 AND expires_at = '' AND validated_count = 0
              AND symbol IS NOT NULL AND SUBSTR(created_at, 1, 10) < ?
            """,
            (cutoff_60d,),
        )
        changed += int(cur2.rowcount or 0)
    return changed


class Database:
    """Thin SQLite wrapper supporting custom DB paths for testing."""

    def __init__(self, db_path: Path | None = None) -> None:
        self.db_path = ensure_data_dir(db_path or DB_PATH)
        self.init_schema()

    @contextmanager
    def connect(self) -> Iterator[sqlite3.Connection]:
        conn = sqlite3.connect(str(self.db_path))
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys = ON;")
        try:
            yield conn
            conn.commit()
        except Exception:
            conn.rollback()
            raise
        finally:
            conn.close()

    def init_schema(self) -> None:
        with self.connect() as conn:
            conn.executescript(SCHEMA_SQL)
            ts = now_iso()
            for key, default_val in DEFAULT_SETTINGS.items():
                conn.execute(
                    "INSERT OR IGNORE INTO app_settings (key, value, updated_at) VALUES (?, ?, ?)",
                    (key, default_val, ts),
                )
            # Upgrade retired default model IDs seeded by earlier versions automatically
            stale_model_migrations: list[tuple[str, tuple[str, ...], str]] = [
                ("gemini_model", ("gemini-2.5-pro", "gemini-3.1-pro-preview", "gemini-3.8-flash", "gemini-4-argon"), "gemini-4-carbon"),
                ("cleaning_gemini_model", ("gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-4-argon"), "gemini-4-neon"),
                ("search_gemini_model", ("gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-4-argon"), "gemini-4-neon"),
                ("chatgpt_model", ("gpt-5.2", "o3", "gpt-4o", "gpt-4o-mini", "gpt-6-luna"), "gpt-6.3-astra"),
                ("chatgpt_fast_model", ("gpt-5.2", "o3", "gpt-4o", "gpt-4o-mini", "gpt-6-luna"), "gpt-6.1-terra"),
                ("claude_model", ("claude-opus-4-6", "claude-sonnet-4-6", "claude-haiku-5-5", "claude-haiku-4-5"), "claude-opus-5-5"),
                ("claude_fast_model", ("claude-haiku-5-5", "claude-haiku-4-5", "claude-opus-4-6", "claude-sonnet-4-6"), "claude-sonnet-5-5"),
                ("deepseek_reasoning_model", ("deepseek-flash", "deepseek-chat", "deepseek-reasoner"), "deepseek-v4-pro"),
                ("deepseek_fast_model", ("deepseek-flash", "deepseek-chat", "deepseek-reasoner"), "deepseek-v4-pro"),
                ("deepseek_model", ("deepseek-flash", "deepseek-chat", "deepseek-reasoner"), "deepseek-v4-pro"),
                ("qwen_model", ("qwen3.8-max", "qwen3.7-plus", "qwen3.7-flash", "qwen3.5-flash", "qwen-max-latest", "qwen-plus-latest", "qwen-turbo-latest"), "qwen4-max"),
                ("qwen_fast_model", ("qwen3.8-max", "qwen3.7-plus", "qwen3.7-flash", "qwen3.5-flash", "qwen-max-latest", "qwen-plus-latest", "qwen-turbo-latest"), "qwen4-max"),
                ("volcengine_model", ("doubao-seed-2-1-turbo-260628", "doubao-seed-2-1-lite-260915", "doubao-seed-evolving"), "doubao-seed-2-1-pro-260915"),
                ("volcengine_fast_model", ("doubao-seed-2-1-turbo-260628", "doubao-seed-2-1-lite-260915", "doubao-seed-evolving"), "doubao-seed-2-1-pro-260915"),
                ("kimi_model", ("kimi-k3", "kimi-k3.1-pro-highspeed", "kimi-k2-thinking", "kimi-k2-turbo-preview", "moonshot-v1-128k", "moonshot-v1-32k"), "kimi-k3.1-pro"),
                ("kimi_fast_model", ("kimi-k3", "kimi-k3.1-pro-highspeed", "kimi-k2-thinking", "kimi-k2-turbo-preview", "moonshot-v1-128k", "moonshot-v1-32k"), "kimi-k3.1-pro"),
                ("glm_model", ("glm-5.3", "glm-5.3-flash", "glm-5.3-flashx", "glm-4-plus", "glm-4-air", "glm-4-flash"), "glm-5.4"),
                ("glm_fast_model", ("glm-5.3", "glm-5.3-flash", "glm-5.3-flashx", "glm-4-plus", "glm-4-air", "glm-4-flash"), "glm-5.4"),
            ]
            for setting_key, old_vals, target_val in stale_model_migrations:
                placeholders = ",".join("?" for _ in old_vals)
                conn.execute(
                    f"UPDATE app_settings SET value = ?, updated_at = ? WHERE key = ? AND value IN ({placeholders})",
                    (target_val, ts, setting_key, *old_vals),
                )
        self._migrate_decouple_watchlist_fk()
        self._migrate_watchlist_sort_order()
        self._migrate_weekly_reviews_v2()
        self._migrate_stresstest_v3()
        self._migrate_zero_debt_review_v32()
        self._migrate_single_model_per_provider_v33()
        self.sync_unlogged_predictions_to_usage_events()

    def _migrate_single_model_per_provider_v33(self) -> None:
        """One-time migration clearing legacy split fast-model defaults so each provider uses its single chosen model."""
        ts = now_iso()
        with self.connect() as conn:
            done_row = conn.execute(
                "SELECT value FROM app_settings WHERE key = 'migrated_single_model_per_provider_v33'"
            ).fetchone()
            if done_row and str(done_row["value"]) == "1":
                return
            for k in ("cleaning_gemini_model", "search_gemini_model", "chatgpt_fast_model", "claude_fast_model"):
                conn.execute(
                    "UPDATE app_settings SET value = '', updated_at = ? WHERE key = ?",
                    (ts, k),
                )
            conn.execute(
                """
                INSERT INTO app_settings (key, value, updated_at)
                VALUES ('migrated_single_model_per_provider_v33', '1', ?)
                ON CONFLICT(key) DO UPDATE SET value = '1', updated_at = excluded.updated_at
                """,
                (ts,),
            )

    def _migrate_zero_debt_review_v32(self) -> None:
        """Upgrade review & memory tables to V3.2 Zero-Harness-Debt schema and archive legacy V2 dogmatic memories once."""
        ts = now_iso()
        with self.connect() as conn:
            rv_cols = {row["name"] for row in conn.execute("PRAGMA table_info(weekly_reviews)").fetchall()}
            if "horizon_tier" not in rv_cols:
                conn.execute("ALTER TABLE weekly_reviews ADD COLUMN horizon_tier TEXT NOT NULL DEFAULT 'FULL_WEEK'")

            mem_cols = {row["name"] for row in conn.execute("PRAGMA table_info(stock_memories)").fetchall()}
            if "memory_kind" not in mem_cols:
                conn.execute("ALTER TABLE stock_memories ADD COLUMN memory_kind TEXT NOT NULL DEFAULT 'LEGACY_CHECKLIST'")

            done_row = conn.execute(
                "SELECT value FROM app_settings WHERE key = 'migrated_zero_debt_review_v32'"
            ).fetchone()
            if not done_row or str(done_row["value"]) != "1":
                conn.execute(
                    """
                    UPDATE stock_memories
                    SET active = 0,
                        status_note = 'V3.2 零债务升级归档：淘汰旧版主观教条记忆，切换至个股实证错题档案[H#]'
                    WHERE active = 1 AND memory_kind != 'EMPIRICAL_MISS'
                    """
                )
                conn.execute(
                    """
                    INSERT INTO app_settings (key, value, updated_at)
                    VALUES ('migrated_zero_debt_review_v32', '1', ?)
                    ON CONFLICT(key) DO UPDATE SET value = '1', updated_at = excluded.updated_at
                    """,
                    (ts,),
                )

    def _migrate_stresstest_v3(self) -> None:
        """Non-destructively add StressTest-Bayesian-V3 dual-track columns while keeping all legacy MAD-v2 rows intact."""
        with self.connect() as conn:
            pred_cols = {row["name"] for row in conn.execute("PRAGMA table_info(predictions)").fetchall()}
            for col_name, col_def in (
                ("architecture_ver", "TEXT NOT NULL DEFAULT 'mad_v2'"),
                ("thesis_json", "TEXT NOT NULL DEFAULT '{}'"),
                ("stress_test_json", "TEXT NOT NULL DEFAULT '{}'"),
                ("arbiter_json", "TEXT NOT NULL DEFAULT '{}'"),
            ):
                if col_name not in pred_cols:
                    conn.execute(f"ALTER TABLE predictions ADD COLUMN {col_name} {col_def}")

            mw_cols = {row["name"] for row in conn.execute("PRAGMA table_info(midweek_checks)").fetchall()}
            for col_name, col_def in (
                ("active_regime", "TEXT NOT NULL DEFAULT ''"),
                ("pillar_health_json", "TEXT NOT NULL DEFAULT '[]'"),
            ):
                if col_name not in mw_cols:
                    conn.execute(f"ALTER TABLE midweek_checks ADD COLUMN {col_name} {col_def}")

    def _migrate_weekly_reviews_v2(self) -> None:
        """Non-destructively add benchmark alpha, v1 hit, path analytics, and memory tier columns."""
        with self.connect() as conn:
            rv_cols = {row["name"] for row in conn.execute("PRAGMA table_info(weekly_reviews)").fetchall()}
            rv_additions = [
                ("v1_direction_hit", "INTEGER"),
                ("v1_range_hit", "INTEGER"),
                ("benchmark_symbol", "TEXT NOT NULL DEFAULT ''"),
                ("benchmark_pct", "REAL"),
                ("alpha_pct", "REAL"),
                ("analytics_json", "TEXT NOT NULL DEFAULT '{}'"),
            ]
            for col_name, col_def in rv_additions:
                if col_name not in rv_cols:
                    conn.execute(f"ALTER TABLE weekly_reviews ADD COLUMN {col_name} {col_def}")

            mem_cols = {row["name"] for row in conn.execute("PRAGMA table_info(stock_memories)").fetchall()}
            mem_additions = [
                ("confidence_tier", "TEXT NOT NULL DEFAULT 'STRUCTURAL'"),
                ("regime_tag", "TEXT NOT NULL DEFAULT '通用'"),
                ("validated_count", "INTEGER NOT NULL DEFAULT 0"),
                ("contradicted_count", "INTEGER NOT NULL DEFAULT 0"),
                ("origin_week", "TEXT NOT NULL DEFAULT ''"),
                ("validated_weeks_json", "TEXT NOT NULL DEFAULT '[]'"),
                ("expires_at", "TEXT NOT NULL DEFAULT ''"),
                ("status_note", "TEXT NOT NULL DEFAULT ''"),
            ]
            for col_name, col_def in mem_additions:
                if col_name not in mem_cols:
                    conn.execute(f"ALTER TABLE stock_memories ADD COLUMN {col_name} {col_def}")

            # Backfill missing `expires_at` / `origin_week` and repair same-week cross-stock validation inflation
            from datetime import timedelta
            import re

            mem_rows = conn.execute(
                """
                SELECT m.id, m.source_review_id, m.regime_tag, m.validated_count,
                       m.origin_week, m.validated_weeks_json, m.expires_at, m.created_at,
                       wr.week_label AS src_week_label
                FROM stock_memories m
                LEFT JOIN weekly_reviews wr ON wr.id = m.source_review_id
                """
            ).fetchall()
            distinct_rv_weeks = {
                m_wk.group(1)
                for r_wk in conn.execute("SELECT week_label FROM weekly_reviews").fetchall()
                for m_wk in [re.search(r"(\d{4}-W\d{2})", str(r_wk["week_label"] or ""))]
                if m_wk
            }
            for mr in mem_rows:
                new_exp = str(mr["expires_at"] or "").strip()
                if not new_exp:
                    created_d_str = str(mr["created_at"] or "")[:10]
                    ttl_d = 30 if str(mr["regime_tag"] or "") in {"财报窗口期", "事件催化期"} else 60
                    try:
                        base_d = datetime.strptime(created_d_str, "%Y-%m-%d").date()
                    except ValueError:
                        base_d = datetime.now().date()
                    new_exp = (base_d + timedelta(days=ttl_d)).isoformat()

                orig_wk = str(mr["origin_week"] or "").strip()
                if not orig_wk and mr["src_week_label"]:
                    m_iso = re.search(r"(\d{4}-W\d{2})", str(mr["src_week_label"]))
                    if m_iso:
                        orig_wk = m_iso.group(1)

                val_cnt = int(mr["validated_count"] or 0)
                val_wks_raw = str(mr["validated_weeks_json"] or "[]").strip()
                # If a memory was born in week W and no reviews from any week != W exist yet,
                # any non-zero validated_count was purely same-week cross-stock echo -> reset to 0!
                if orig_wk and val_cnt > 0 and val_wks_raw in {"", "[]"}:
                    other_weeks = sorted(w for w in distinct_rv_weeks if w != orig_wk)
                    if not other_weeks:
                        val_cnt = 0
                        val_wks_raw = "[]"

                if (
                    new_exp != str(mr["expires_at"] or "")
                    or orig_wk != str(mr["origin_week"] or "")
                    or val_cnt != int(mr["validated_count"] or 0)
                ):
                    conn.execute(
                        """
                        UPDATE stock_memories
                        SET expires_at = ?, origin_week = ?, validated_count = ?, validated_weeks_json = ?
                        WHERE id = ?
                        """,
                        (new_exp, orig_wk, val_cnt, val_wks_raw or "[]", int(mr["id"])),
                    )

    def _migrate_watchlist_sort_order(self) -> None:
        """Add persistent sort_order column to existing watchlist tables, preserving current display order."""
        with self.connect() as conn:
            cols = {row["name"] for row in conn.execute("PRAGMA table_info(watchlist)").fetchall()}
            if "sort_order" not in cols:
                conn.execute("ALTER TABLE watchlist ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0")
                rows = conn.execute(
                    "SELECT id FROM watchlist ORDER BY updated_at DESC, id DESC"
                ).fetchall()
                for idx, row in enumerate(rows, start=1):
                    conn.execute("UPDATE watchlist SET sort_order = ? WHERE id = ?", (idx, row["id"]))

    def _migrate_decouple_watchlist_fk(self) -> None:
        """Preserve local trades & prediction history when removing a stock from watchlist."""
        conn = sqlite3.connect(str(self.db_path), isolation_level=None)
        conn.row_factory = sqlite3.Row
        try:
            trades_row = conn.execute(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='trades'"
            ).fetchone()
            preds_row = conn.execute(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='predictions'"
            ).fetchone()
            need_trades = "REFERENCES watchlist" in str(trades_row["sql"] if trades_row else "")
            need_preds = "REFERENCES watchlist" in str(preds_row["sql"] if preds_row else "")
            if not need_trades and not need_preds:
                return

            conn.execute("PRAGMA foreign_keys = OFF;")
            conn.execute("BEGIN IMMEDIATE;")
            if need_trades:
                conn.execute(
                    """
                    CREATE TABLE trades_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        symbol TEXT NOT NULL,
                        trade_type TEXT NOT NULL CHECK (trade_type IN ('INIT', 'BUY', 'SELL', 'DIVIDEND', 'BONUS')),
                        trade_date TEXT NOT NULL,
                        shares REAL NOT NULL DEFAULT 0,
                        price REAL NOT NULL DEFAULT 0,
                        amount REAL NOT NULL DEFAULT 0,
                        fee REAL NOT NULL DEFAULT 0,
                        note TEXT NOT NULL DEFAULT '',
                        created_at TEXT NOT NULL
                    )
                    """
                )
                conn.execute("INSERT INTO trades_new SELECT * FROM trades")
                conn.execute("DROP TABLE trades")
                conn.execute("ALTER TABLE trades_new RENAME TO trades")
                conn.execute("CREATE INDEX IF NOT EXISTS idx_trades_symbol_date ON trades(symbol, trade_date, id)")

            if need_preds:
                conn.execute(
                    """
                    CREATE TABLE predictions_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        symbol TEXT NOT NULL,
                        week_label TEXT NOT NULL,
                        version INTEGER NOT NULL DEFAULT 1,
                        parent_id INTEGER,
                        status TEXT NOT NULL DEFAULT 'COMPLETED',
                        model_config_json TEXT NOT NULL DEFAULT '{}',
                        data_packet_json TEXT NOT NULL DEFAULT '{}',
                        bull_r1_json TEXT NOT NULL DEFAULT '{}',
                        bear_r1_json TEXT NOT NULL DEFAULT '{}',
                        judge_r1_json TEXT NOT NULL DEFAULT '{}',
                        bull_r2_json TEXT NOT NULL DEFAULT '{}',
                        bear_r2_json TEXT NOT NULL DEFAULT '{}',
                        judge_r2_json TEXT NOT NULL DEFAULT '{}',
                        position_advice_json TEXT NOT NULL DEFAULT '{}',
                        lights_rating TEXT NOT NULL DEFAULT '',
                        expected_direction TEXT NOT NULL DEFAULT '',
                        expected_low_pct REAL,
                        expected_high_pct REAL,
                        confidence INTEGER,
                        support_price REAL,
                        resistance_price REAL,
                        invalidation_triggers_json TEXT NOT NULL DEFAULT '[]',
                        token_usage_json TEXT NOT NULL DEFAULT '{}',
                        created_at TEXT NOT NULL
                    )
                    """
                )
                conn.execute("INSERT INTO predictions_new SELECT * FROM predictions")
                conn.execute("DROP TABLE predictions")
                conn.execute("ALTER TABLE predictions_new RENAME TO predictions")
                conn.execute("CREATE INDEX IF NOT EXISTS idx_predictions_symbol_week ON predictions(symbol, week_label, version)")

            conn.execute("COMMIT;")
        except Exception:
            try:
                conn.execute("ROLLBACK;")
            except Exception:
                pass
            raise
        finally:
            conn.execute("PRAGMA foreign_keys = ON;")
            conn.close()

    def get_all_settings(self) -> dict[str, str]:
        with self.connect() as conn:
            rows = conn.execute("SELECT key, value FROM app_settings").fetchall()
        merged = dict(DEFAULT_SETTINGS)
        for row in rows:
            merged[row["key"]] = row["value"]
        return merged

    def update_settings(self, updates: dict[str, str]) -> dict[str, str]:
        ts = now_iso()
        with self.connect() as conn:
            for key, val in updates.items():
                if key not in DEFAULT_SETTINGS:
                    continue
                conn.execute(
                    """
                    INSERT INTO app_settings (key, value, updated_at)
                    VALUES (?, ?, ?)
                    ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
                    """,
                    (key, str(val), ts),
                )
        return self.get_all_settings()

    def record_usage_event(
        self,
        *,
        op_type: str,
        op_label: str,
        symbol: str,
        stock_name: str = "",
        ref_id: int | None = None,
        token_usage: dict | str | None = None,
        created_at: str | None = None,
    ) -> int:
        """Append one operation's token & search usage into the persistent `usage_events` ledger."""
        import json

        if isinstance(token_usage, str):
            raw_json = token_usage.strip() or "{}"
        elif isinstance(token_usage, dict):
            raw_json = json.dumps(token_usage, ensure_ascii=False)
        else:
            raw_json = "{}"

        ts = (created_at or "").strip() or now_iso()
        clean_sym = (symbol or "").strip()
        clean_name = (stock_name or "").strip()

        with self.connect() as conn:
            if not clean_name and clean_sym:
                w_row = conn.execute("SELECT name FROM watchlist WHERE symbol = ?", (clean_sym,)).fetchone()
                clean_name = (w_row["name"] if w_row and w_row["name"] else "") or clean_sym
            if ref_id is not None and op_type in {"DEBATE", "REVISE"}:
                existing = conn.execute(
                    "SELECT id FROM usage_events WHERE op_type IN ('DEBATE', 'REVISE') AND ref_id = ? LIMIT 1",
                    (int(ref_id),),
                ).fetchone()
                if existing:
                    conn.execute(
                        """
                        UPDATE usage_events
                        SET op_type = ?, op_label = ?, symbol = ?, stock_name = ?, token_usage_json = ?, created_at = ?
                        WHERE id = ?
                        """,
                        (op_type, op_label, clean_sym, clean_name, raw_json, ts, int(existing["id"])),
                    )
                    return int(existing["id"])

            cur = conn.execute(
                """
                INSERT INTO usage_events (op_type, op_label, symbol, stock_name, ref_id, token_usage_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (op_type, op_label, clean_sym, clean_name, ref_id, raw_json, ts),
            )
            return int(cur.lastrowid)

    def sync_unlogged_predictions_to_usage_events(self) -> int:
        """Backfill historical or directly-inserted `predictions` rows into `usage_events` without duplicating."""
        with self.connect() as conn:
            max_row = conn.execute(
                "SELECT COALESCE(MAX(ref_id), 0) AS max_ref FROM usage_events WHERE op_type IN ('DEBATE', 'REVISE') AND ref_id IS NOT NULL"
            ).fetchone()
            max_ref_id = int(max_row["max_ref"] if max_row else 0)
            rows = conn.execute(
                """
                SELECT p.id, p.symbol, COALESCE(w.name, p.symbol) AS stock_name,
                       p.version, p.status, p.token_usage_json, p.created_at
                FROM predictions p
                LEFT JOIN watchlist w ON p.symbol = w.symbol
                WHERE p.id > ?
                  AND p.token_usage_json IS NOT NULL
                  AND TRIM(p.token_usage_json) NOT IN ('', '{}')
                ORDER BY p.id ASC
                """,
                (max_ref_id,),
            ).fetchall()
            inserted = 0
            for r in rows:
                is_rev = str(r["status"] or "").upper() == "REVISED"
                op_type = "REVISE" if is_rev else "DEBATE"
                op_label = "修正" if is_rev else "推演"
                conn.execute(
                    """
                    INSERT INTO usage_events (op_type, op_label, symbol, stock_name, ref_id, token_usage_json, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        op_type,
                        op_label,
                        r["symbol"] or "",
                        r["stock_name"] or r["symbol"] or "",
                        int(r["id"]),
                        r["token_usage_json"] or "{}",
                        r["created_at"] or now_iso(),
                    ),
                )
                inserted += 1
            return inserted
