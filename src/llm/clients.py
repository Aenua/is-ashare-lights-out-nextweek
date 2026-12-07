"""Async clients for Google AI Studio Gemini, DeepSeek, and optional Bocha Search.

Uses pure `httpx` so Gemini can use an isolated proxy without ever affecting
direct domestic A-share / DeepSeek / Bocha HTTP calls.
"""

from __future__ import annotations

import asyncio
import json
import logging
import re
from dataclasses import dataclass, field
from typing import Any

import httpx

logger = logging.getLogger(__name__)

_RETRYABLE_STATUS_CODES = {408, 429, 500, 502, 503, 504}


def _format_exc(exc: Exception) -> str:
    msg = str(exc).strip()
    return f"{type(exc).__name__}: {msg}" if msg else type(exc).__name__


async def _post_with_retry(
    url: str,
    *,
    client_kwargs: dict[str, Any],
    headers: dict[str, str] | None = None,
    params: dict[str, Any] | None = None,
    json_body: dict[str, Any],
    provider_label: str,
    max_attempts: int = 3,
) -> httpx.Response:
    last_err: Exception | None = None
    for attempt in range(1, max_attempts + 1):
        try:
            async with httpx.AsyncClient(**client_kwargs) as client:
                resp = await client.post(url, headers=headers, params=params, json=json_body)
            if resp.status_code in _RETRYABLE_STATUS_CODES and attempt < max_attempts:
                wait_s = (5.0 * attempt) if resp.status_code == 429 else (2.0 * attempt)
                logger.warning(
                    "%s returned HTTP %s (attempt %d/%d), retrying in %.1fs...",
                    provider_label,
                    resp.status_code,
                    attempt,
                    max_attempts,
                    wait_s,
                )
                await asyncio.sleep(wait_s)
                continue
            return resp
        except (httpx.TimeoutException, httpx.TransportError) as exc:
            last_err = exc
            if attempt < max_attempts:
                wait_s = 2.5 * attempt
                logger.warning(
                    "%s transport error %s (attempt %d/%d), retrying in %.1fs...",
                    provider_label,
                    _format_exc(exc),
                    attempt,
                    max_attempts,
                    wait_s,
                )
                await asyncio.sleep(wait_s)
                continue
            raise RuntimeError(f"{provider_label} 网络/超时错误（已重试 {max_attempts} 次）: {_format_exc(exc)}") from exc
    raise RuntimeError(f"{provider_label} 请求失败: {_format_exc(last_err) if last_err else 'unknown'}")


@dataclass
class LLMResponse:
    text: str
    provider: str
    model: str
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    cached_tokens: int = 0
    grounding_sources: list[dict[str, str]] = field(default_factory=list)


def extract_json_object(text: str) -> dict[str, Any]:
    """Robustly extract a JSON object from LLM text (handles fences, <think>, and <ds_safety>)."""
    raw = (text or "").strip()
    if not raw:
        raise ValueError("模型返回为空，无法解析 JSON")

    # Strip DeepSeek safety annotations and reasoning <think> blocks if present
    raw = re.sub(r"<ds_safety>[\s\S]*$", "", raw, flags=re.IGNORECASE).strip()
    raw = re.sub(r"<think>[\s\S]*?</think>", "", raw, flags=re.IGNORECASE).strip()
    if not raw:
        raise ValueError("模型返回仅包含安全/思考标签，无法解析 JSON")

    def _try_loads(candidate: str) -> dict[str, Any] | None:
        s = candidate.strip()
        if not s:
            return None
        try:
            parsed = json.loads(s)
            if isinstance(parsed, dict):
                return parsed
        except json.JSONDecodeError:
            pass
        # Fallback: remove trailing commas before } or ]
        cleaned = re.sub(r",\s*([}\]])", r"\1", s)
        if cleaned != s:
            try:
                parsed = json.loads(cleaned)
                if isinstance(parsed, dict):
                    return parsed
            except json.JSONDecodeError:
                pass
        return None

    # 1. Direct parse
    direct = _try_loads(raw)
    if direct is not None:
        return direct

    # 2. Markdown ```json ... ``` block (prefer last fenced block if multiple)
    fenced = re.findall(r"```(?:json)?\s*([\s\S]*?)```", raw, flags=re.IGNORECASE)
    for block in reversed(fenced):
        res = _try_loads(block)
        if res is not None:
            return res

    # 3. Outer-most { ... }
    first = raw.find("{")
    last = raw.rfind("}")
    if first != -1 and last > first:
        res = _try_loads(raw[first : last + 1])
        if res is not None:
            return res

    raise ValueError(f"无法从模型输出中提取有效 JSON 对象：{raw[:240]}")


class DeepSeekClient:
    """Async OpenAI-compatible client for DeepSeek (always direct, no Gemini proxy)."""

    def __init__(self, api_key: str, base_url: str = "https://api.deepseek.com/v1", model: str = "deepseek-chat") -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://api.deepseek.com/v1").rstrip("/")
        self.model = (model or "deepseek-chat").strip()

    async def chat(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.2,
        json_mode: bool = False,
        timeout: float = 90.0,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 DeepSeek API Key，请前往「模型与费率设置」填写。")

        url = f"{self.base_url}/chat/completions"
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        body: dict[str, Any] = {
            "model": self.model,
            "temperature": temperature,
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
        }
        if json_mode:
            body["response_format"] = {"type": "json_object"}

        resp = await _post_with_retry(
            url,
            client_kwargs={"timeout": timeout, "trust_env": False},
            headers=headers,
            json_body=body,
            provider_label="DeepSeek API",
            max_attempts=3,
        )
        if resp.status_code >= 400:
            raise RuntimeError(f"DeepSeek API 错误 ({resp.status_code}): {resp.text[:300]}")
        data = resp.json()

        choices = data.get("choices") or []
        text = ((choices[0].get("message") or {}).get("content") or "") if choices else ""
        usage = data.get("usage") or {}
        cached_t = int(
            usage.get("prompt_cache_hit_tokens")
            or (usage.get("prompt_tokens_details") or {}).get("cached_tokens")
            or 0
        )
        return LLMResponse(
            text=text,
            provider="deepseek",
            model=self.model,
            prompt_tokens=int(usage.get("prompt_tokens") or 0),
            completion_tokens=int(usage.get("completion_tokens") or 0),
            total_tokens=int(usage.get("total_tokens") or 0),
            cached_tokens=cached_t,
        )


class GeminiClient:
    """Async Google AI Studio official REST client with native Google Search Grounding."""

    API_BASE = "https://generativelanguage.googleapis.com/v1beta"

    def __init__(
        self,
        api_key: str,
        model: str = "gemini-4-carbon",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.model = (model or "gemini-4-carbon").strip()
        self.proxy = (proxy or "").strip()
        self.enable_search = enable_search

    def _client_kwargs(self, timeout: float) -> dict[str, Any]:
        if self.proxy:
            return {"timeout": timeout, "proxy": self.proxy, "trust_env": False}
        # Allow system proxy if user didn't specify a custom Gemini proxy
        return {"timeout": timeout, "trust_env": True}

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 150.0,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 Gemini API Key，请前往「模型与费率设置」填写。")

        url = f"{self.API_BASE}/models/{self.model}:generateContent"
        body: dict[str, Any] = {
            "systemInstruction": {"parts": [{"text": system_prompt}]},
            "contents": [{"role": "user", "parts": [{"text": user_prompt}]}],
            "generationConfig": {"temperature": temperature},
        }
        # Note: Google Search grounding cannot always be combined with responseMimeType="application/json"
        # on all Gemini models, so only enable responseMimeType when search tool is off.
        if use_google_search and self.enable_search:
            body["tools"] = [{"google_search": {}}]
        elif json_mode:
            body["generationConfig"]["responseMimeType"] = "application/json"

        resp = await _post_with_retry(
            url,
            client_kwargs=self._client_kwargs(timeout),
            params={"key": self.api_key},
            json_body=body,
            provider_label="Gemini API",
            max_attempts=3,
        )
        if resp.status_code >= 400:
            raise RuntimeError(f"Gemini API 错误 ({resp.status_code}): {resp.text[:360]}")
        data = resp.json()

        candidates = data.get("candidates") or []
        if not candidates:
            raise RuntimeError(f"Gemini 未返回候选内容：{json.dumps(data, ensure_ascii=False)[:300]}")

        cand = candidates[0]
        parts = ((cand.get("content") or {}).get("parts")) or []
        # Filter out Gemini thinking-model internal `thought: true` parts so JSON parsing stays clean
        answer_parts = [p for p in parts if "text" in p and not p.get("thought")]
        if not answer_parts:
            answer_parts = [p for p in parts if "text" in p]
        text = "\n".join(str(p.get("text") or "") for p in answer_parts).strip()

        # Extract real web grounding citations if Google Search was used
        grounding_sources: list[dict[str, str]] = []
        gm = cand.get("groundingMetadata") or {}
        seen_urls: set[str] = set()
        for chunk in gm.get("groundingChunks") or []:
            web = chunk.get("web") or {}
            uri = str(web.get("uri") or "").strip()
            title = str(web.get("title") or "").strip()
            if uri and uri not in seen_urls:
                seen_urls.add(uri)
                grounding_sources.append({"title": title or uri, "url": uri})

        usage = data.get("usageMetadata") or {}
        prompt_t = int(usage.get("promptTokenCount") or 0)
        cand_t = int(usage.get("candidatesTokenCount") or 0) + int(usage.get("thoughtsTokenCount") or 0)
        total_t = int(usage.get("totalTokenCount") or (prompt_t + cand_t))
        cached_t = int(usage.get("cachedContentTokenCount") or 0)

        return LLMResponse(
            text=text,
            provider="gemini",
            model=self.model,
            prompt_tokens=prompt_t,
            completion_tokens=cand_t,
            total_tokens=total_t,
            cached_tokens=cached_t,
            grounding_sources=grounding_sources,
        )

    async def chat(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.2,
        json_mode: bool = False,
        timeout: float = 90.0,
    ) -> LLMResponse:
        """Drop-in cleaning/light-check interface compatible with DeepSeekClient.chat()."""
        return await self.generate(
            system_prompt=system_prompt,
            user_prompt=user_prompt,
            temperature=temperature,
            use_google_search=False,
            json_mode=json_mode,
            timeout=timeout,
        )


class OpenAICompatReasoningClient:
    """Async OpenAI-compatible reasoning client (GPT / Claude proxy / DeepSeek-R1 / Qwen / etc.)."""

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://api.openai.com/v1",
        model: str = "gpt-4o",
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://api.openai.com/v1").rstrip("/")
        self.model = (model or "gpt-4o").strip()

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 150.0,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置推理模型 API Key，请前往「模型和费用」填写。")

        url = f"{self.base_url}/chat/completions"
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        body: dict[str, Any] = {
            "model": self.model,
            "temperature": temperature,
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
        }
        if json_mode:
            body["response_format"] = {"type": "json_object"}

        resp = await _post_with_retry(
            url,
            client_kwargs={"timeout": timeout, "trust_env": True},
            headers=headers,
            json_body=body,
            provider_label="推理模型 API",
            max_attempts=3,
        )
        if resp.status_code >= 400:
            raise RuntimeError(f"推理模型 API 错误 ({resp.status_code}): {resp.text[:360]}")
        data = resp.json()

        choices = data.get("choices") or []
        text = ((choices[0].get("message") or {}).get("content") or "") if choices else ""
        usage = data.get("usage") or {}
        return LLMResponse(
            text=str(text).strip(),
            provider="openai_compat",
            model=self.model,
            prompt_tokens=int(usage.get("prompt_tokens") or 0),
            completion_tokens=int(usage.get("completion_tokens") or 0),
            total_tokens=int(usage.get("total_tokens") or 0),
        )


class BochaSearchClient:
    """Chinese web search via Bocha AI (open.bochaai.com)."""

    API_URL = "https://api.bochaai.com/v1/web-search"

    def __init__(self, api_key: str = "") -> None:
        self.api_key = (api_key or "").strip()

    @property
    def enabled(self) -> bool:
        return bool(self.api_key)

    async def search(self, query: str, count: int = 6, freshness: str = "oneWeek", timeout: float = 12.0) -> list[dict[str, str]]:
        if not self.enabled:
            return []
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        body = {
            "query": query,
            "freshness": freshness,
            "summary": True,
            "count": count,
        }
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=False) as client:
                resp = await client.post(self.API_URL, headers=headers, json=body)
                resp.raise_for_status()
                data = resp.json()
            pages = (((data.get("data") or {}).get("webPages")) or {}).get("value") or []
            return [
                {
                    "title": str(p.get("name") or "").strip(),
                    "snippet": str(p.get("summary") or p.get("snippet") or "").strip()[:260],
                    "url": str(p.get("url") or "").strip(),
                    "date": str(p.get("datePublished") or "")[:10],
                    "site": str(p.get("siteName") or "").strip(),
                }
                for p in pages[:count]
            ]
        except Exception as exc:
            logger.warning("Bocha search failed for %r: %s", query, exc)
            return []


class TavilySearchClient:
    """Web search client for Tavily AI Search (api.tavily.com)."""

    API_URL = "https://api.tavily.com/search"

    def __init__(self, api_key: str = "") -> None:
        self.api_key = (api_key or "").strip()

    @property
    def enabled(self) -> bool:
        return bool(self.api_key)

    async def search(self, query: str, count: int = 6, freshness: str = "oneWeek", timeout: float = 12.0) -> list[dict[str, str]]:
        if not self.enabled:
            return []
        body = {
            "api_key": self.api_key,
            "query": query,
            "max_results": count,
            "search_depth": "basic",
        }
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=True) as client:
                resp = await client.post(self.API_URL, json=body)
                resp.raise_for_status()
                data = resp.json()
            rows = data.get("results") or []
            return [
                {
                    "title": str(r.get("title") or "").strip(),
                    "snippet": str(r.get("content") or "").strip()[:260],
                    "url": str(r.get("url") or "").strip(),
                    "date": str(r.get("published_date") or "")[:10],
                    "site": "",
                }
                for r in rows[:count]
            ]
        except Exception as exc:
            logger.warning("Tavily search failed for %r: %s", query, exc)
            return []


class SerperSearchClient:
    """Web search client for Serper Google Search API (google.serper.dev)."""

    API_URL = "https://google.serper.dev/search"

    def __init__(self, api_key: str = "") -> None:
        self.api_key = (api_key or "").strip()

    @property
    def enabled(self) -> bool:
        return bool(self.api_key)

    async def search(self, query: str, count: int = 6, freshness: str = "oneWeek", timeout: float = 12.0) -> list[dict[str, str]]:
        if not self.enabled:
            return []
        headers = {
            "X-API-KEY": self.api_key,
            "Content-Type": "application/json",
        }
        body = {"q": query, "num": count, "hl": "zh-cn"}
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=True) as client:
                resp = await client.post(self.API_URL, headers=headers, json=body)
                resp.raise_for_status()
                data = resp.json()
            rows = data.get("organic") or []
            return [
                {
                    "title": str(r.get("title") or "").strip(),
                    "snippet": str(r.get("snippet") or "").strip()[:260],
                    "url": str(r.get("link") or "").strip(),
                    "date": str(r.get("date") or "")[:10],
                    "site": "",
                }
                for r in rows[:count]
            ]
        except Exception as exc:
            logger.warning("Serper search failed for %r: %s", query, exc)
            return []


def build_clients_from_settings(
    settings: dict[str, str],
) -> tuple[
    GeminiClient | OpenAICompatReasoningClient,
    GeminiClient | DeepSeekClient,
    BochaSearchClient | TavilySearchClient | SerperSearchClient,
]:
    reasoning_provider = (settings.get("reasoning_provider") or "gemini").strip().lower()
    if reasoning_provider == "openai_compat":
        reasoning_client: GeminiClient | OpenAICompatReasoningClient = OpenAICompatReasoningClient(
            api_key=settings.get("reasoning_api_key", ""),
            base_url=settings.get("reasoning_base_url", "https://api.openai.com/v1"),
            model=settings.get("reasoning_model", "gpt-4o"),
        )
    else:
        reasoning_client = GeminiClient(
            api_key=settings.get("gemini_api_key", ""),
            model=settings.get("gemini_model", "gemini-4-carbon"),
            proxy=settings.get("gemini_proxy", ""),
            enable_search=str(settings.get("gemini_enable_search", "true")).lower() == "true",
        )

    cleaning_provider = (settings.get("cleaning_provider") or "gemini").strip().lower()
    if cleaning_provider == "gemini":
        cleaning_api_key = (settings.get("cleaning_gemini_api_key") or "").strip() or (
            settings.get("gemini_api_key") or ""
        ).strip()
        cleaning_client: GeminiClient | DeepSeekClient = GeminiClient(
            api_key=cleaning_api_key,
            model=(settings.get("cleaning_gemini_model") or "gemini-4-neon").strip(),
            proxy=settings.get("gemini_proxy", ""),
            enable_search=False,
        )
    else:
        cleaning_client = DeepSeekClient(
            api_key=settings.get("deepseek_api_key", ""),
            base_url=settings.get("deepseek_base_url", "https://api.deepseek.com/v1"),
            model=settings.get("deepseek_model", "deepseek-chat"),
        )

    search_provider = (settings.get("search_provider") or "bocha").strip().lower()
    if search_provider == "tavily":
        search_client: BochaSearchClient | TavilySearchClient | SerperSearchClient = TavilySearchClient(
            api_key=settings.get("search_api_key", "")
        )
    elif search_provider == "serper":
        search_client = SerperSearchClient(api_key=settings.get("search_api_key", ""))
    else:
        search_client = BochaSearchClient(api_key=settings.get("bocha_api_key", ""))

    return reasoning_client, cleaning_client, search_client
