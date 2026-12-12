"""Application paths and persistent settings helpers."""

from __future__ import annotations

import os
from pathlib import Path
from typing import Any

from dotenv import load_dotenv

PROJECT_ROOT = Path(__file__).resolve().parent.parent
load_dotenv(PROJECT_ROOT / ".env", override=False)

DATA_DIR = Path(os.getenv("APP_DATA_DIR") or (PROJECT_ROOT / "data"))
DB_PATH = Path(os.getenv("APP_DB_PATH") or (DATA_DIR / "app.db"))
STATIC_DIR = PROJECT_ROOT / "src" / "app" / "static"

SECRET_SETTING_KEYS = {
    "gemini_api_key",
    "cleaning_gemini_api_key",
    "search_gemini_api_key",
    "reasoning_api_key",
    "deepseek_api_key",
    "bocha_api_key",
    "search_api_key",
    "cloud_auth_token",
}

DEFAULT_SETTINGS: dict[str, str] = {
    "compute_mode": os.getenv("COMPUTE_MODE", "byok"),
    "cloud_base_url": os.getenv("CLOUD_BASE_URL", "https://stop-dreaming.com/lights-pay"),
    "cloud_auth_token": os.getenv("CLOUD_AUTH_TOKEN", ""),
    "cloud_user_email": os.getenv("CLOUD_USER_EMAIL", ""),
    "cloud_balance_credits": "0",
    "reasoning_provider": os.getenv("REASONING_PROVIDER", "gemini"),
    "gemini_api_key": os.getenv("GEMINI_API_KEY", ""),
    "gemini_model": os.getenv("GEMINI_MODEL", "gemini-4-carbon"),
    "gemini_proxy": os.getenv("GEMINI_PROXY", ""),
    "gemini_enable_search": os.getenv("GEMINI_ENABLE_SEARCH", "true"),
    "reasoning_api_key": os.getenv("REASONING_API_KEY", ""),
    "reasoning_base_url": os.getenv("REASONING_BASE_URL", "https://api.openai.com/v1"),
    "reasoning_model": os.getenv("REASONING_MODEL", "gpt-4o"),
    "cleaning_provider": os.getenv("CLEANING_PROVIDER", "gemini"),
    "cleaning_gemini_api_key": os.getenv("CLEANING_GEMINI_API_KEY", ""),
    "cleaning_gemini_model": os.getenv("CLEANING_GEMINI_MODEL", "gemini-4-neon"),
    "deepseek_api_key": os.getenv("DEEPSEEK_API_KEY", ""),
    "deepseek_base_url": os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1"),
    "deepseek_model": os.getenv("DEEPSEEK_MODEL", "deepseek-chat"),
    "search_provider": os.getenv("SEARCH_PROVIDER", "gemini_search"),
    "search_gemini_api_key": os.getenv("SEARCH_GEMINI_API_KEY", ""),
    "search_gemini_model": os.getenv("SEARCH_GEMINI_MODEL", "gemini-4-neon"),
    "bocha_api_key": os.getenv("BOCHA_API_KEY", ""),
    "search_api_key": os.getenv("SEARCH_API_KEY", ""),
    "default_commission_rate": os.getenv("DEFAULT_COMMISSION_RATE", "0.00025"),
    "min_commission": os.getenv("MIN_COMMISSION", "5.0"),
    "stamp_duty_rate": os.getenv("STAMP_DUTY_RATE", "0.0005"),
    "transfer_fee_rate": os.getenv("TRANSFER_FEE_RATE", "0.00001"),
}


def ensure_data_dir(db_path: Path | None = None) -> Path:
    target = db_path or DB_PATH
    target.parent.mkdir(parents=True, exist_ok=True)
    return target


def mask_secret(value: str) -> str:
    value = (value or "").strip()
    if not value:
        return ""
    if len(value) <= 8:
        return "*" * len(value)
    return f"{value[:4]}****{value[-4:]}"


def sanitize_settings_for_client(raw: dict[str, str]) -> dict[str, Any]:
    """Return settings safe for UI rendering (secrets masked + presence booleans)."""
    result: dict[str, Any] = {}
    for key, default_val in DEFAULT_SETTINGS.items():
        val = raw.get(key, default_val)
        if key in SECRET_SETTING_KEYS:
            result[key] = mask_secret(val)
            result[f"has_{key}"] = bool((val or "").strip())
        else:
            result[key] = val
    return result
