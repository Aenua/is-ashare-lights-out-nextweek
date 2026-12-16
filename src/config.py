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

UNRECOMMENDED_MODELS_WARNING = (
    "不建议：系统锚定顶级模型推理上限，为收敛 Harness Debt 采用高自主推演架构；"
    "本页模型信息整合与抗幻觉能力受限，实测胜率极低，不建议使用。"
)

PROVIDER_CATALOG: list[dict[str, Any]] = [
    {
        "id": "gemini",
        "name": "Gemini",
        "vendor": "Google",
        "tier": "primary",
        "tagline": "Google AI Studio · 原生 Google Search 实时降噪溯源",
        "api_key_field": "gemini_api_key",
        "reasoning_model_field": "gemini_model",
        "fast_model_field": "cleaning_gemini_model",
        "base_url_field": "gemini_base_url",
        "proxy_field": "gemini_proxy",
        "enable_search_field": "gemini_enable_search",
        "default_base_url": "https://generativelanguage.googleapis.com/v1beta",
        "key_placeholder": "输入 Google AI Studio API Key (AIza...)",
        "search_provider_id": "gemini_search",
        "search_label": "Google Search 原生降噪溯源",
        "reasoning_models": [
            {"id": "gemini-4-carbon", "label": "Gemini 4 Carbon（旗舰推理 · 推荐）"},
            {"id": "gemini-4-neon", "label": "Gemini 4 Neon（高速均衡）"},
            {"id": "gemini-4-argon", "label": "Gemini 4 Argon"},
            {"id": "gemini-3.8-flash", "label": "Gemini 3.8 Flash"},
            {"id": "gemini-3.1-pro-preview", "label": "Gemini 3.1 Pro Preview"},
        ],
        "fast_models": [
            {"id": "gemini-4-neon", "label": "Gemini 4 Neon（轻量检索 · 推荐）"},
            {"id": "gemini-3.8-flash", "label": "Gemini 3.8 Flash"},
            {"id": "gemini-4-carbon", "label": "Gemini 4 Carbon"},
            {"id": "gemini-2.5-flash", "label": "Gemini 2.5 Flash"},
            {"id": "gemini-2.5-flash-lite", "label": "Gemini 2.5 Flash Lite"},
        ],
    },
    {
        "id": "chatgpt",
        "name": "ChatGPT",
        "vendor": "OpenAI",
        "tier": "primary",
        "tagline": "OpenAI Responses · 原生 Web Search 深度检索与引文溯源",
        "api_key_field": "chatgpt_api_key",
        "reasoning_model_field": "chatgpt_model",
        "fast_model_field": "chatgpt_fast_model",
        "base_url_field": "chatgpt_base_url",
        "proxy_field": "chatgpt_proxy",
        "enable_search_field": "chatgpt_enable_search",
        "default_base_url": "https://api.openai.com/v1",
        "key_placeholder": "输入 OpenAI API Key (sk-...)",
        "search_provider_id": "chatgpt_search",
        "search_label": "OpenAI Web Search 原生检索",
        "reasoning_models": [
            {"id": "gpt-6.3-astra", "label": "GPT-6.3 Astra（旗舰深度推理 · 推荐）"},
            {"id": "gpt-6.2-sol", "label": "GPT-6.2 Sol（均衡主力）"},
            {"id": "gpt-6.1-terra", "label": "GPT-6.1 Terra（高速高性价比）"},
            {"id": "gpt-5.2", "label": "GPT-5.2"},
            {"id": "o3", "label": "OpenAI o3"},
            {"id": "gpt-4o", "label": "GPT-4o"},
        ],
        "fast_models": [
            {"id": "gpt-6.1-terra", "label": "GPT-6.1 Terra（轻量检索 · 推荐）"},
            {"id": "gpt-6-luna", "label": "GPT-6 Luna（极速轻量）"},
            {"id": "gpt-6.2-sol", "label": "GPT-6.2 Sol"},
            {"id": "gpt-4o-mini", "label": "GPT-4o mini"},
            {"id": "gpt-4o", "label": "GPT-4o"},
        ],
    },
    {
        "id": "claude",
        "name": "Claude",
        "vendor": "Anthropic",
        "tier": "primary",
        "tagline": "Anthropic Messages · 原生 Web Search 服务端检索与精准引文",
        "api_key_field": "claude_api_key",
        "reasoning_model_field": "claude_model",
        "fast_model_field": "claude_fast_model",
        "base_url_field": "claude_base_url",
        "proxy_field": "claude_proxy",
        "enable_search_field": "claude_enable_search",
        "default_base_url": "https://api.anthropic.com/v1",
        "key_placeholder": "输入 Anthropic API Key (sk-ant-...)",
        "search_provider_id": "claude_search",
        "search_label": "Claude Web Search 原生检索",
        "reasoning_models": [
            {"id": "claude-opus-5-5", "label": "Claude Opus 5.5（旗舰深度推理 · 推荐）"},
            {"id": "claude-fable-5-2", "label": "Claude Fable 5.2（超长链路研判）"},
            {"id": "claude-sonnet-5-5", "label": "Claude Sonnet 5.5（均衡主力）"},
            {"id": "claude-opus-4-6", "label": "Claude Opus 4.6"},
            {"id": "claude-sonnet-4-6", "label": "Claude Sonnet 4.6"},
        ],
        "fast_models": [
            {"id": "claude-haiku-5-5", "label": "Claude Haiku 5.5（轻量检索 · 推荐）"},
            {"id": "claude-sonnet-5-5", "label": "Claude Sonnet 5.5"},
            {"id": "claude-haiku-4-5", "label": "Claude Haiku 4.5"},
        ],
    },
    {
        "id": "deepseek",
        "name": "DeepSeek",
        "vendor": "深度求索",
        "tier": "more",
        "tagline": "DeepSeek 官方直连 · 支持 deepseek_web_search 原生联网检索",
        "api_key_field": "deepseek_api_key",
        "reasoning_model_field": "deepseek_reasoning_model",
        "fast_model_field": "deepseek_fast_model",
        "base_url_field": "deepseek_base_url",
        "proxy_field": "deepseek_proxy",
        "enable_search_field": "deepseek_enable_search",
        "default_base_url": "https://api.deepseek.com/v1",
        "key_placeholder": "输入 DeepSeek API Key (sk-...)",
        "search_provider_id": "deepseek_search",
        "search_label": "DeepSeek 原生联网检索",
        "reasoning_models": [
            {"id": "deepseek-v4-pro", "label": "deepseek-v4-pro（V4 深度推理）"},
            {"id": "deepseek-flash", "label": "deepseek-flash（V4.1 Flash 统一思考）"},
            {"id": "deepseek-reasoner", "label": "deepseek-reasoner（兼容网关 R1）"},
            {"id": "deepseek-chat", "label": "deepseek-chat（兼容网关 V3）"},
        ],
        "fast_models": [
            {"id": "deepseek-flash", "label": "deepseek-flash（轻量与原生搜索）"},
            {"id": "deepseek-v4-pro", "label": "deepseek-v4-pro"},
            {"id": "deepseek-chat", "label": "deepseek-chat（兼容网关 V3）"},
        ],
    },
    {
        "id": "qwen",
        "name": "千问",
        "vendor": "阿里云百炼",
        "tier": "more",
        "tagline": "阿里云 DashScope · 原生 enable_search Agent 联网搜索",
        "api_key_field": "qwen_api_key",
        "reasoning_model_field": "qwen_model",
        "fast_model_field": "qwen_fast_model",
        "base_url_field": "qwen_base_url",
        "proxy_field": "qwen_proxy",
        "enable_search_field": "qwen_enable_search",
        "default_base_url": "https://dashscope.aliyuncs.com/compatible-mode/v1",
        "key_placeholder": "输入阿里云百炼 DashScope API Key (sk-...)",
        "search_provider_id": "qwen_search",
        "search_label": "通义千问原生联网检索",
        "reasoning_models": [
            {"id": "qwen3.8-max", "label": "qwen3.8-max（旗舰 1M 上下文）"},
            {"id": "qwen3.7-plus", "label": "qwen3.7-plus（均衡思考）"},
            {"id": "qwen-max-latest", "label": "qwen-max-latest"},
            {"id": "qwen-plus-latest", "label": "qwen-plus-latest"},
        ],
        "fast_models": [
            {"id": "qwen3.7-flash", "label": "qwen3.7-flash（高速检索与清洗）"},
            {"id": "qwen3.7-plus", "label": "qwen3.7-plus"},
            {"id": "qwen3.5-flash", "label": "qwen3.5-flash"},
            {"id": "qwen-turbo-latest", "label": "qwen-turbo-latest"},
        ],
    },
    {
        "id": "volcengine",
        "name": "火山引擎",
        "vendor": "火山方舟",
        "tier": "more",
        "tagline": "火山方舟 Doubao Seed · 支持 Responses web_search 联网组件与 ep-接入点",
        "api_key_field": "volcengine_api_key",
        "reasoning_model_field": "volcengine_model",
        "fast_model_field": "volcengine_fast_model",
        "base_url_field": "volcengine_base_url",
        "proxy_field": "volcengine_proxy",
        "enable_search_field": "volcengine_enable_search",
        "default_base_url": "https://ark.cn-beijing.volces.com/api/v3",
        "key_placeholder": "输入火山方舟 ARK API Key",
        "search_provider_id": "volcengine_search",
        "search_label": "火山方舟原生联网检索",
        "reasoning_models": [
            {"id": "doubao-seed-2-1-pro-260915", "label": "doubao-seed-2-1-pro-260915（深度思考）"},
            {"id": "doubao-seed-evolving", "label": "doubao-seed-evolving（动态演进版）"},
            {"id": "doubao-seed-2-1-turbo-260628", "label": "doubao-seed-2-1-turbo-260628"},
        ],
        "fast_models": [
            {"id": "doubao-seed-2-1-turbo-260628", "label": "doubao-seed-2-1-turbo-260628（高速检索）"},
            {"id": "doubao-seed-2-1-lite-260915", "label": "doubao-seed-2-1-lite-260915（极速轻量）"},
            {"id": "doubao-seed-2-1-pro-260915", "label": "doubao-seed-2-1-pro-260915"},
        ],
    },
    {
        "id": "kimi",
        "name": "Kimi",
        "vendor": "月之暗面",
        "tier": "more",
        "tagline": "Moonshot AI · 原生 Formula web-search 与 $web_search 多轮检索",
        "api_key_field": "kimi_api_key",
        "reasoning_model_field": "kimi_model",
        "fast_model_field": "kimi_fast_model",
        "base_url_field": "kimi_base_url",
        "proxy_field": "kimi_proxy",
        "enable_search_field": "kimi_enable_search",
        "default_base_url": "https://api.moonshot.cn/v1",
        "key_placeholder": "输入 Moonshot Kimi API Key (sk-...)",
        "search_provider_id": "kimi_search",
        "search_label": "Kimi 原生全网检索",
        "reasoning_models": [
            {"id": "kimi-k3.1-pro", "label": "kimi-k3.1-pro（K3.1 深度推理）"},
            {"id": "kimi-k3", "label": "kimi-k3"},
            {"id": "kimi-k2-thinking", "label": "kimi-k2-thinking"},
            {"id": "kimi-k2-turbo-preview", "label": "kimi-k2-turbo-preview"},
            {"id": "moonshot-v1-128k", "label": "moonshot-v1-128k"},
        ],
        "fast_models": [
            {"id": "kimi-k3", "label": "kimi-k3（轻量检索与清洗）"},
            {"id": "kimi-k3.1-pro", "label": "kimi-k3.1-pro"},
            {"id": "kimi-k2-turbo-preview", "label": "kimi-k2-turbo-preview"},
            {"id": "moonshot-v1-32k", "label": "moonshot-v1-32k"},
        ],
    },
    {
        "id": "glm",
        "name": "GLM",
        "vendor": "智谱清言",
        "tier": "more",
        "tagline": "智谱 BigModel v4 · 原生 Search Pro 实时网页检索与溯源",
        "api_key_field": "glm_api_key",
        "reasoning_model_field": "glm_model",
        "fast_model_field": "glm_fast_model",
        "base_url_field": "glm_base_url",
        "proxy_field": "glm_proxy",
        "enable_search_field": "glm_enable_search",
        "default_base_url": "https://open.bigmodel.cn/api/paas/v4",
        "key_placeholder": "输入智谱开放平台 API Key",
        "search_provider_id": "glm_search",
        "search_label": "智谱 GLM 原生联网检索",
        "reasoning_models": [
            {"id": "glm-5.4", "label": "glm-5.4（GLM-5 旗舰推理）"},
            {"id": "glm-5.3", "label": "glm-5.3（长链路 Agent 思考）"},
            {"id": "glm-4-plus", "label": "glm-4-plus"},
            {"id": "glm-4-air", "label": "glm-4-air"},
        ],
        "fast_models": [
            {"id": "glm-5.3-flash", "label": "glm-5.3-flash（高速检索与清洗）"},
            {"id": "glm-5.3-flashx", "label": "glm-5.3-flashx"},
            {"id": "glm-4-flash", "label": "glm-4-flash"},
            {"id": "glm-5.4", "label": "glm-5.4"},
        ],
    },
]

PROVIDER_BY_ID: dict[str, dict[str, Any]] = {p["id"]: p for p in PROVIDER_CATALOG}

SECRET_SETTING_KEYS = {
    "gemini_api_key",
    "cleaning_gemini_api_key",
    "search_gemini_api_key",
    "chatgpt_api_key",
    "claude_api_key",
    "deepseek_api_key",
    "qwen_api_key",
    "volcengine_api_key",
    "kimi_api_key",
    "glm_api_key",
    "reasoning_api_key",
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
    # 1. Gemini
    "gemini_api_key": os.getenv("GEMINI_API_KEY", ""),
    "gemini_model": os.getenv("GEMINI_MODEL", "gemini-4-carbon"),
    "gemini_base_url": os.getenv("GEMINI_BASE_URL", "https://generativelanguage.googleapis.com/v1beta"),
    "gemini_proxy": os.getenv("GEMINI_PROXY", ""),
    "gemini_enable_search": os.getenv("GEMINI_ENABLE_SEARCH", "true"),
    # 2. ChatGPT (OpenAI)
    "chatgpt_api_key": os.getenv("CHATGPT_API_KEY", os.getenv("OPENAI_API_KEY", "")),
    "chatgpt_model": os.getenv("CHATGPT_MODEL", "gpt-6.3-astra"),
    "chatgpt_fast_model": os.getenv("CHATGPT_FAST_MODEL", "gpt-6.1-terra"),
    "chatgpt_base_url": os.getenv("CHATGPT_BASE_URL", "https://api.openai.com/v1"),
    "chatgpt_proxy": os.getenv("CHATGPT_PROXY", ""),
    "chatgpt_enable_search": os.getenv("CHATGPT_ENABLE_SEARCH", "true"),
    # 3. Claude (Anthropic)
    "claude_api_key": os.getenv("CLAUDE_API_KEY", os.getenv("ANTHROPIC_API_KEY", "")),
    "claude_model": os.getenv("CLAUDE_MODEL", "claude-opus-5-5"),
    "claude_fast_model": os.getenv("CLAUDE_FAST_MODEL", "claude-haiku-5-5"),
    "claude_base_url": os.getenv("CLAUDE_BASE_URL", "https://api.anthropic.com/v1"),
    "claude_proxy": os.getenv("CLAUDE_PROXY", ""),
    "claude_enable_search": os.getenv("CLAUDE_ENABLE_SEARCH", "true"),
    # 4. DeepSeek
    "deepseek_api_key": os.getenv("DEEPSEEK_API_KEY", ""),
    "deepseek_reasoning_model": os.getenv("DEEPSEEK_REASONING_MODEL", "deepseek-v4-pro"),
    "deepseek_fast_model": os.getenv("DEEPSEEK_FAST_MODEL", "deepseek-flash"),
    "deepseek_base_url": os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1"),
    "deepseek_model": os.getenv("DEEPSEEK_MODEL", "deepseek-chat"),
    "deepseek_proxy": os.getenv("DEEPSEEK_PROXY", ""),
    "deepseek_enable_search": os.getenv("DEEPSEEK_ENABLE_SEARCH", "true"),
    # 5. 千问 (Qwen / DashScope)
    "qwen_api_key": os.getenv("QWEN_API_KEY", os.getenv("DASHSCOPE_API_KEY", "")),
    "qwen_model": os.getenv("QWEN_MODEL", "qwen3.8-max"),
    "qwen_fast_model": os.getenv("QWEN_FAST_MODEL", "qwen3.7-flash"),
    "qwen_base_url": os.getenv("QWEN_BASE_URL", "https://dashscope.aliyuncs.com/compatible-mode/v1"),
    "qwen_proxy": os.getenv("QWEN_PROXY", ""),
    "qwen_enable_search": os.getenv("QWEN_ENABLE_SEARCH", "true"),
    # 6. 火山引擎 (Volcengine Ark)
    "volcengine_api_key": os.getenv("VOLCENGINE_API_KEY", os.getenv("ARK_API_KEY", "")),
    "volcengine_model": os.getenv("VOLCENGINE_MODEL", "doubao-seed-2-1-pro-260915"),
    "volcengine_fast_model": os.getenv("VOLCENGINE_FAST_MODEL", "doubao-seed-2-1-turbo-260628"),
    "volcengine_base_url": os.getenv("VOLCENGINE_BASE_URL", "https://ark.cn-beijing.volces.com/api/v3"),
    "volcengine_proxy": os.getenv("VOLCENGINE_PROXY", ""),
    "volcengine_enable_search": os.getenv("VOLCENGINE_ENABLE_SEARCH", "true"),
    # 7. Kimi (Moonshot AI)
    "kimi_api_key": os.getenv("KIMI_API_KEY", os.getenv("MOONSHOT_API_KEY", "")),
    "kimi_model": os.getenv("KIMI_MODEL", "kimi-k3.1-pro"),
    "kimi_fast_model": os.getenv("KIMI_FAST_MODEL", "kimi-k3"),
    "kimi_base_url": os.getenv("KIMI_BASE_URL", "https://api.moonshot.cn/v1"),
    "kimi_proxy": os.getenv("KIMI_PROXY", ""),
    "kimi_enable_search": os.getenv("KIMI_ENABLE_SEARCH", "true"),
    # 8. GLM (Zhipu BigModel)
    "glm_api_key": os.getenv("GLM_API_KEY", os.getenv("ZHIPU_API_KEY", "")),
    "glm_model": os.getenv("GLM_MODEL", "glm-5.4"),
    "glm_fast_model": os.getenv("GLM_FAST_MODEL", "glm-5.3-flash"),
    "glm_base_url": os.getenv("GLM_BASE_URL", "https://open.bigmodel.cn/api/paas/v4"),
    "glm_proxy": os.getenv("GLM_PROXY", ""),
    "glm_enable_search": os.getenv("GLM_ENABLE_SEARCH", "true"),
    # Legacy / advanced overrides kept for backward compatibility
    "reasoning_api_key": os.getenv("REASONING_API_KEY", ""),
    "reasoning_base_url": os.getenv("REASONING_BASE_URL", "https://api.openai.com/v1"),
    "reasoning_model": os.getenv("REASONING_MODEL", "gpt-4o"),
    "cleaning_provider": os.getenv("CLEANING_PROVIDER", "gemini"),
    "cleaning_gemini_api_key": os.getenv("CLEANING_GEMINI_API_KEY", ""),
    "cleaning_gemini_model": os.getenv("CLEANING_GEMINI_MODEL", "gemini-4-neon"),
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


def resolve_active_provider_id(raw: dict[str, Any]) -> str:
    """Resolve canonical provider ID among the 8 supported providers (`gemini`..`glm`)."""
    r_prov = str(raw.get("reasoning_provider") or "gemini").strip().lower()
    if r_prov in PROVIDER_BY_ID:
        return r_prov
    if r_prov == "openai_compat":
        hint = f"{raw.get('reasoning_base_url', '')} {raw.get('reasoning_model', '')}".lower()
        if "anthropic" in hint or "claude" in hint:
            return "claude"
        if "deepseek" in hint:
            return "deepseek"
        if "dashscope" in hint or "qwen" in hint:
            return "qwen"
        if "volces" in hint or "doubao" in hint or "ark." in hint:
            return "volcengine"
        if "moonshot" in hint or "kimi" in hint:
            return "kimi"
        if "bigmodel" in hint or "glm" in hint or "zhipu" in hint:
            return "glm"
        return "chatgpt"
    return "gemini"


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
    result["resolved_provider"] = resolve_active_provider_id(raw)
    return result
