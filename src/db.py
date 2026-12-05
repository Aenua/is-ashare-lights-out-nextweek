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
    created_at TEXT NOT NULL,
    FOREIGN KEY (symbol) REFERENCES watchlist(symbol) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_trades_symbol_date ON trades(symbol, trade_date, id);

CREATE TABLE IF NOT EXISTS predictions (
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
    created_at TEXT NOT NULL,
    FOREIGN KEY (symbol) REFERENCES watchlist(symbol) ON DELETE CASCADE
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
    bull_score REAL,
    bear_score REAL,
    judge_score REAL,
    review_markdown TEXT NOT NULL DEFAULT '',
    lessons_json TEXT NOT NULL DEFAULT '[]',
    created_at TEXT NOT NULL,
    FOREIGN KEY (prediction_id) REFERENCES predictions(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS stock_memories (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT,
    source_review_id INTEGER,
    lesson TEXT NOT NULL,
    category TEXT NOT NULL DEFAULT 'GENERAL',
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
"""


def now_iso() -> str:
    return datetime.now().isoformat(timespec="seconds")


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
