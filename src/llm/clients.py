"""Async clients for Google AI Studio Gemini, DeepSeek, and optional Bocha Search.

Uses pure `httpx` so Gemini can use an isolated proxy without ever affecting
direct domestic A-share / DeepSeek / Bocha HTTP calls.
"""

from __future__ import annotations

import json
import logging
import re
from dataclasses import dataclass, field
from typing import Any

import httpx

logger = logging.getLogger(__name__)


@dataclass
class LLMResponse:
    text: str
    provider: str
    model: str
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    grounding_sources: list[dict[str, str]] = field(default_factory=list)


def extract_json_object(text: str) -> dict[str, Any]:
    """Robustly extract a JSON object from LLM text (handles markdown code fences)."""
    raw = (text or "").strip()
    if not raw:
        raise ValueError("模型返回为空，无法解析 JSON")

    # 1. Direct parse
    try:
        parsed = json.loads(raw)
        if isinstance(parsed, dict):
            return parsed
    except json.JSONDecodeError:
        pass

    # 2. Markdown ```json ... ``` block
    fenced = re.findall(r"```(?:json)?\s*([\s\S]*?)```", raw, flags=re.IGNORECASE)
    for block in fenced:
        try:
            parsed = json.loads(block.strip())
            if isinstance(parsed, dict):
                return parsed
        except json.JSONDecodeError:
            continue

    # 3. Outer-most { ... }
    first = raw.find("{")
    last = raw.rfind("}")
    if first != -1 and last > first:
        try:
            parsed = json.loads(raw[first : last + 1])
            if isinstance(parsed, dict):
                return parsed
        except json.JSONDecodeError:
            pass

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

        async with httpx.AsyncClient(timeout=timeout, trust_env=False) as client:
            resp = await client.post(url, headers=headers, json=body)
            if resp.status_code >= 400:
                raise RuntimeError(f"DeepSeek API 错误 ({resp.status_code}): {resp.text[:300]}")
            data = resp.json()

        choices = data.get("choices") or []
        text = ((choices[0].get("message") or {}).get("content") or "") if choices else ""
        usage = data.get("usage") or {}
        return LLMResponse(
            text=text,
            provider="deepseek",
            model=self.model,
            prompt_tokens=int(usage.get("prompt_tokens") or 0),
            completion_tokens=int(usage.get("completion_tokens") or 0),
            total_tokens=int(usage.get("total_tokens") or 0),
        )


class GeminiClient:
    """Async Google AI Studio official REST client with native Google Search Grounding."""

    API_BASE = "https://generativelanguage.googleapis.com/v1beta"

    def __init__(
        self,
        api_key: str,
        model: str = "gemini-2.5-pro",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.model = (model or "gemini-2.5-pro").strip()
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

        async with httpx.AsyncClient(**self._client_kwargs(timeout)) as client:
            resp = await client.post(url, params={"key": self.api_key}, json=body)
            if resp.status_code >= 400:
                raise RuntimeError(f"Gemini API 错误 ({resp.status_code}): {resp.text[:360]}")
            data = resp.json()

        candidates = data.get("candidates") or []
        if not candidates:
            raise RuntimeError(f"Gemini 未返回候选内容：{json.dumps(data, ensure_ascii=False)[:300]}")

        cand = candidates[0]
        parts = ((cand.get("content") or {}).get("parts")) or []
        text = "\n".join(str(p.get("text") or "") for p in parts if "text" in p).strip()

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

        return LLMResponse(
            text=text,
            provider="gemini",
            model=self.model,
            prompt_tokens=prompt_t,
            completion_tokens=cand_t,
            total_tokens=total_t,
            grounding_sources=grounding_sources,
        )


class BochaSearchClient:
    """Optional Chinese web search booster via Bocha AI (open.bochaai.com)."""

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


def build_clients_from_settings(settings: dict[str, str]) -> tuple[GeminiClient, DeepSeekClient, BochaSearchClient]:
    gemini = GeminiClient(
        api_key=settings.get("gemini_api_key", ""),
        model=settings.get("gemini_model", "gemini-2.5-pro"),
        proxy=settings.get("gemini_proxy", ""),
        enable_search=str(settings.get("gemini_enable_search", "true")).lower() == "true",
    )
    deepseek = DeepSeekClient(
        api_key=settings.get("deepseek_api_key", ""),
        base_url=settings.get("deepseek_base_url", "https://api.deepseek.com/v1"),
        model=settings.get("deepseek_model", "deepseek-chat"),
    )
    bocha = BochaSearchClient(api_key=settings.get("bocha_api_key", ""))
    return gemini, deepseek, bocha
