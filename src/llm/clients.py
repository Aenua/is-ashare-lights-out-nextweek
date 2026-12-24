"""Async clients for all 8 supported LLM families and full-chain web search.

Tier-1 recommended providers:
  1. Gemini (Google AI Studio + native Google Search Grounding)
  2. ChatGPT (OpenAI Responses + native `web_search` tool & Chat Completions)
  3. Claude (Anthropic Messages + native `web_search_20250305` server tool)

Tier-2 "More" providers (not recommended due to Harness Debt / synthesis ceiling):
  4. DeepSeek (`deepseek_web_search` server tool + OpenAI-compatible chat)
  5. 千问 Qwen (Alibaba DashScope `enable_search` agent search)
  6. 火山引擎 Volcengine (Volcano Ark `/responses` `web_search` + Bot/Chat API)
  7. Kimi (Moonshot Formula `moonshot/web-search:latest` & `$web_search` tool loop)
  8. GLM (Zhipu BigModel v4 `web_search` Search Pro)
"""

from __future__ import annotations

import asyncio
import html
import json
import logging
import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any
from urllib.parse import urlparse

import httpx

from src.config import PROVIDER_BY_ID, resolve_active_provider_id, resolve_stress_tester_provider_id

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


_DEFAULT_POST_WITH_RETRY = _post_with_retry


def _normalize_proxy(proxy: str | None) -> str:
    """Accept `host:port` as shorthand for `http://host:port`; strip all whitespace."""
    p = "".join(str(proxy or "").split())
    if p and "://" not in p:
        p = f"http://{p}"
    return p


@dataclass
class LLMResponse:
    text: str
    provider: str
    model: str
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    cached_tokens: int = 0
    thoughts_tokens: int = 0
    tool_prompt_tokens: int = 0
    web_search_requests: int = 0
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
    provider_id = "gemini"
    provider_label = "Gemini"
    supports_native_search = True

    def __init__(
        self,
        api_key: str,
        model: str = "gemini-4-carbon",
        proxy: str = "",
        enable_search: bool = True,
        base_url: str = "",
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.model = (model or "gemini-4-carbon").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search
        self.base_url = (base_url or self.API_BASE).strip().rstrip("/") or self.API_BASE

    def _client_kwargs(self, timeout: float) -> dict[str, Any]:
        if self.proxy:
            return {"timeout": timeout, "proxy": self.proxy, "trust_env": False}
        # Allow system proxy if user didn't specify a custom Gemini proxy
        return {"timeout": timeout, "trust_env": True}

    async def _generate_sse(
        self,
        *,
        body: dict[str, Any],
        use_google_search: bool,
        timeout: float,
    ) -> LLMResponse:
        """Stream via `:streamGenerateContent?alt=sse` so 20k+ uncapped thought chains never hit socket ReadTimeout."""
        url = f"{self.base_url}/models/{self.model}:streamGenerateContent"
        gen_cfg = body.get("generationConfig") or {}
        if isinstance(gen_cfg.get("thinkingConfig"), dict):
            gen_cfg["thinkingConfig"] = {**gen_cfg["thinkingConfig"], "includeThoughts": True}

        answer_chunks: list[str] = []
        grounding_sources: list[dict[str, str]] = []
        seen_urls: set[str] = set()
        web_queries: list[str] = []
        usage: dict[str, Any] = {}

        last_err: Exception | None = None
        for attempt in range(1, 3):
            answer_chunks.clear()
            grounding_sources.clear()
            seen_urls.clear()
            web_queries.clear()
            usage = {}
            raw_lines: list[str] = []
            try:
                async with httpx.AsyncClient(**self._client_kwargs(timeout)) as http_cli:
                    async with http_cli.stream(
                        "POST",
                        url,
                        params={"key": self.api_key, "alt": "sse"},
                        json=body,
                    ) as resp:
                        if resp.status_code in {404, 405} and attempt == 1:
                            # Custom proxy doesn't implement :streamGenerateContent -> fall back to standard POST
                            return await self._generate_standard_post(
                                body=body, use_google_search=use_google_search, timeout=max(timeout, 240.0)
                            )
                        if resp.status_code == 400 and attempt == 1 and "thinkingConfig" in gen_cfg:
                            err_txt = (await resp.aread()).decode("utf-8", errors="ignore")
                            if "thinking" in err_txt.lower():
                                gen_cfg["thinkingConfig"] = {"thinkingBudget": 16384}
                                continue
                            raise RuntimeError(f"Gemini API 错误 (400): {err_txt[:360]}")
                        if resp.status_code in _RETRYABLE_STATUS_CODES and attempt < 2:
                            await asyncio.sleep(3.0)
                            continue
                        if resp.status_code >= 400:
                            err_txt = (await resp.aread()).decode("utf-8", errors="ignore")
                            raise RuntimeError(f"Gemini API 错误 ({resp.status_code}): {err_txt[:360]}")

                        saw_sse_event = False
                        async for line in resp.aiter_lines():
                            raw_lines.append(line)
                            if not line.startswith("data: "):
                                continue
                            payload_str = line[6:].strip()
                            if not payload_str or payload_str == "[DONE]":
                                continue
                            saw_sse_event = True
                            self._consume_gemini_chunk(
                                json.loads(payload_str),
                                answer_chunks=answer_chunks,
                                grounding_sources=grounding_sources,
                                seen_urls=seen_urls,
                                web_queries=web_queries,
                                usage_holder=usage,
                            )

                        # Compatibility if a mock transport or proxy returned a single plain JSON payload
                        if not saw_sse_event and raw_lines:
                            joined = "\n".join(raw_lines).strip()
                            if joined.startswith("{"):
                                self._consume_gemini_chunk(
                                    json.loads(joined),
                                    answer_chunks=answer_chunks,
                                    grounding_sources=grounding_sources,
                                    seen_urls=seen_urls,
                                    web_queries=web_queries,
                                    usage_holder=usage,
                                )
                break
            except (httpx.TimeoutException, httpx.TransportError) as exc:
                last_err = exc
                if attempt < 2:
                    await asyncio.sleep(2.5)
                    continue
                raise RuntimeError(f"Gemini SSE 网络/超时错误: {_format_exc(exc)}") from exc
        else:
            if last_err:
                raise RuntimeError(f"Gemini SSE 请求失败: {_format_exc(last_err)}") from last_err

        raw_pt = int(usage.get("promptTokenCount") or 0)
        tool_pt = int(usage.get("toolUsePromptTokenCount") or 0)
        prompt_t = raw_pt + tool_pt
        thoughts_t = int(usage.get("thoughtsTokenCount") or 0)
        cand_t = int(usage.get("candidatesTokenCount") or 0) + thoughts_t
        total_t = int(usage.get("totalTokenCount") or (prompt_t + cand_t))
        cached_t = int(usage.get("cachedContentTokenCount") or 0)
        ws_reqs = 1 if (use_google_search and (web_queries or grounding_sources)) else 0
        return LLMResponse(
            text="".join(answer_chunks).strip(),
            provider="gemini",
            model=self.model,
            prompt_tokens=prompt_t,
            completion_tokens=cand_t,
            total_tokens=total_t,
            cached_tokens=cached_t,
            thoughts_tokens=thoughts_t,
            tool_prompt_tokens=tool_pt,
            web_search_requests=ws_reqs,
            grounding_sources=grounding_sources,
        )

    @staticmethod
    def _consume_gemini_chunk(
        obj: dict[str, Any],
        *,
        answer_chunks: list[str],
        grounding_sources: list[dict[str, str]],
        seen_urls: set[str],
        web_queries: list[str],
        usage_holder: dict[str, Any],
    ) -> None:
        if isinstance(obj.get("usageMetadata"), dict):
            usage_holder.update(obj["usageMetadata"])
        cands = obj.get("candidates") or []
        if not cands:
            return
        cand = cands[0]
        parts = ((cand.get("content") or {}).get("parts")) or []
        non_thought = [p for p in parts if "text" in p and not p.get("thought")]
        for p in non_thought:
            answer_chunks.append(str(p.get("text") or ""))
        gm = cand.get("groundingMetadata") or {}
        for q in gm.get("webSearchQueries") or []:
            qs = str(q).strip()
            if qs and qs not in web_queries:
                web_queries.append(qs)
        for chunk in gm.get("groundingChunks") or []:
            web = chunk.get("web") or {}
            uri = str(web.get("uri") or "").strip()
            title = str(web.get("title") or "").strip()
            if uri and uri not in seen_urls:
                seen_urls.add(uri)
                grounding_sources.append({"title": title or uri, "url": uri})

    async def _generate_standard_post(
        self,
        *,
        body: dict[str, Any],
        use_google_search: bool,
        timeout: float,
    ) -> LLMResponse:
        url = f"{self.base_url}/models/{self.model}:generateContent"
        gen_cfg = body.get("generationConfig") or {}
        if isinstance(gen_cfg.get("thinkingConfig"), dict):
            gen_cfg["thinkingConfig"].pop("includeThoughts", None)
        resp = await _post_with_retry(
            url,
            client_kwargs=self._client_kwargs(timeout),
            params={"key": self.api_key},
            json_body=body,
            provider_label="Gemini API",
            max_attempts=3,
        )
        if resp.status_code == 400 and "thinkingConfig" in gen_cfg and "thinking" in resp.text.lower():
            if gen_cfg["thinkingConfig"].get("thinkingBudget") == -1:
                gen_cfg["thinkingConfig"] = {"thinkingBudget": 16384}
            else:
                gen_cfg.pop("thinkingConfig", None)
            resp = await _post_with_retry(
                url,
                client_kwargs=self._client_kwargs(timeout),
                params={"key": self.api_key},
                json_body=body,
                provider_label="Gemini API",
                max_attempts=2,
            )
        if resp.status_code >= 400:
            raise RuntimeError(f"Gemini API 错误 ({resp.status_code}): {resp.text[:360]}")
        data = resp.json()

        candidates = data.get("candidates") or []
        if not candidates:
            raise RuntimeError(f"Gemini 未返回候选内容：{json.dumps(data, ensure_ascii=False)[:300]}")

        cand = candidates[0]
        parts = ((cand.get("content") or {}).get("parts")) or []
        answer_parts = [p for p in parts if "text" in p and not p.get("thought")]
        if not answer_parts:
            answer_parts = [p for p in parts if "text" in p]
        text = "\n".join(str(p.get("text") or "") for p in answer_parts).strip()

        grounding_sources: list[dict[str, str]] = []
        gm = cand.get("groundingMetadata") or {}
        web_search_queries = [
            str(q).strip() for q in (gm.get("webSearchQueries") or []) if str(q).strip()
        ]
        seen_urls: set[str] = set()
        for chunk in gm.get("groundingChunks") or []:
            web = chunk.get("web") or {}
            uri = str(web.get("uri") or "").strip()
            title = str(web.get("title") or "").strip()
            if uri and uri not in seen_urls:
                seen_urls.add(uri)
                grounding_sources.append({"title": title or uri, "url": uri})

        usage = data.get("usageMetadata") or {}
        raw_prompt_t = int(usage.get("promptTokenCount") or 0)
        tool_prompt_t = int(usage.get("toolUsePromptTokenCount") or 0)
        prompt_t = raw_prompt_t + tool_prompt_t
        thoughts_t = int(usage.get("thoughtsTokenCount") or 0)
        cand_t = int(usage.get("candidatesTokenCount") or 0) + thoughts_t
        total_t = int(usage.get("totalTokenCount") or (prompt_t + cand_t))
        cached_t = int(usage.get("cachedContentTokenCount") or 0)
        ws_reqs = 1 if (use_google_search and (web_search_queries or grounding_sources)) else 0

        return LLMResponse(
            text=text,
            provider="gemini",
            model=self.model,
            prompt_tokens=prompt_t,
            completion_tokens=cand_t,
            total_tokens=total_t,
            cached_tokens=cached_t,
            thoughts_tokens=thoughts_t,
            tool_prompt_tokens=tool_prompt_t,
            web_search_requests=ws_reqs,
            grounding_sources=grounding_sources,
        )

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
        stream_sse: bool = False,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 Gemini API Key，请前往「模型和费用」填写。")

        gen_cfg: dict[str, Any] = {"temperature": temperature}
        if thinking_budget is not None:
            gen_cfg["thinkingConfig"] = {"thinkingBudget": int(thinking_budget)}
        body: dict[str, Any] = {
            "systemInstruction": {"parts": [{"text": system_prompt}]},
            "contents": [{"role": "user", "parts": [{"text": user_prompt}]}],
            "generationConfig": gen_cfg,
        }
        if use_google_search and self.enable_search:
            body["tools"] = [{"google_search": {}}]
        elif json_mode:
            body["generationConfig"]["responseMimeType"] = "application/json"

        use_sse = (stream_sse or thinking_budget == -1) and (_post_with_retry is _DEFAULT_POST_WITH_RETRY)
        if use_sse:
            return await self._generate_sse(body=body, use_google_search=use_google_search, timeout=timeout)
        return await self._generate_standard_post(body=body, use_google_search=use_google_search, timeout=timeout)

    async def chat(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.2,
        json_mode: bool = False,
        timeout: float = 150.0,
        thinking_budget: int | None = 1024,
    ) -> LLMResponse:
        """Drop-in cleaning/light-check interface compatible with DeepSeekClient.chat().

        Caps thinking_budget (default 1024) on Gemini thinking models so structured JSON
        cleaning/fast-checks complete in ~10-20s instead of over-thinking into ReadTimeout.
        """
        return await self.generate(
            system_prompt=system_prompt,
            user_prompt=user_prompt,
            temperature=temperature,
            use_google_search=False,
            json_mode=json_mode,
            timeout=timeout,
            thinking_budget=thinking_budget,
        )


_DEFAULT_CLOUD_TRANSPORT: Any = None


class CloudGatewayGeminiClient(GeminiClient):
    """Metered official Lights-Out Cloud gateway client (zero local VPN/foreign-card setup required)."""

    def __init__(
        self,
        cloud_base_url: str,
        auth_token: str,
        model: str = "gemini-4-carbon",
        enable_search: bool = True,
        transport: Any = None,
    ) -> None:
        tok = (auth_token or "").strip()
        super().__init__(api_key=tok, model=model, proxy="", enable_search=enable_search)
        self.cloud_base_url = (cloud_base_url or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
        self.auth_token = tok
        self.transport = transport if transport is not None else _DEFAULT_CLOUD_TRANSPORT
        self.last_balance_credits: int | None = None

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.auth_token:
            raise ValueError("尚未登录官方云算力账号，请点击右上角「⚙ 设置」注册或登录。")
        url = f"{self.cloud_base_url}/v1/llm/generate"
        # Protect cloud gateway's 235s reverse-proxy wall: map uncapped -1 with search to generous 16384 budget
        eff_tb = 16384 if (thinking_budget == -1 and use_google_search) else thinking_budget
        payload = {
            "model": self.model,
            "system_prompt": system_prompt,
            "user_prompt": user_prompt,
            "temperature": temperature,
            "use_google_search": bool(use_google_search and self.enable_search),
            "json_mode": bool(json_mode),
            "thinking_budget": eff_tb,
            "timeout": min(235.0, max(15.0, float(timeout))),
        }
        client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
        if self.transport is not None:
            client_kwargs["transport"] = self.transport

        async with httpx.AsyncClient(**client_kwargs) as client:
            resp = await client.post(
                url,
                headers={"Authorization": f"Bearer {self.auth_token}"},
                json=payload,
            )

        if resp.status_code >= 400:
            try:
                detail = (resp.json() or {}).get("detail") or resp.text[:240]
            except Exception:
                detail = resp.text[:240]
            raise ValueError(str(detail))

        data = resp.json()
        if data.get("balance_credits") is not None:
            try:
                self.last_balance_credits = int(data["balance_credits"])
            except (TypeError, ValueError):
                pass
        return LLMResponse(
            text=str(data.get("text") or ""),
            provider="gemini",
            model=str(data.get("model") or self.model),
            prompt_tokens=int(data.get("prompt_tokens") or 0),
            completion_tokens=int(data.get("completion_tokens") or 0),
            total_tokens=int(data.get("total_tokens") or 0),
            cached_tokens=int(data.get("cached_tokens") or 0),
            thoughts_tokens=int(data.get("thoughts_tokens") or 0),
            tool_prompt_tokens=int(data.get("tool_prompt_tokens") or 0),
            web_search_requests=int(data.get("web_search_requests") or 0),
            grounding_sources=list(data.get("grounding_sources") or []),
        )


_MOONSHOT_FORMULA_TOOLS_CACHE: dict[str, list[dict[str, Any]]] = {}


def _is_fatal_auth_or_model_error(status_code: int, body_text: str) -> bool:
    """Return True when an HTTP error indicates bad API key, quota exhaustion, or non-existent model (must NEVER be masked)."""
    if status_code in {401, 403, 429}:
        return True
    low = (body_text or "").lower()
    fatal_phrases = (
        "invalid_api_key",
        "incorrect api key",
        "authentication",
        "unauthorized",
        "permission",
        "insufficient_quota",
        "insufficient balance",
        "resource_exhausted",
        "arrears",
        "account_overdue",
        "model_not_found",
        "model not exist",
        "does not exist or you do not have access",
        "invalidendpointormodel.notfound",
    )
    return any(p in low for p in fatal_phrases)


def _dedupe_grounding_sources(
    raw_sources: list[dict[str, str]],
    fallback_text: str = "",
) -> list[dict[str, str]]:
    """Deduplicate structured web citations and extract inline markdown URLs if vendor omitted metadata."""
    out: list[dict[str, str]] = []
    seen: set[str] = set()
    for item in raw_sources or []:
        if not isinstance(item, dict):
            continue
        u = str(item.get("url") or item.get("link") or "").strip()
        if not u or not u.startswith(("http://", "https://")) or u in seen:
            continue
        seen.add(u)
        t = str(item.get("title") or "").strip()
        if not t:
            t = urlparse(u).netloc.lstrip("www.") or u
        out.append({"title": t, "url": u})
    if not out and fallback_text:
        for m in re.finditer(r"\[([^\]]{2,80})\]\((https?://[^\s\)]+)\)", fallback_text):
            t, u = m.group(1).strip(), m.group(2).strip().rstrip(".,;)")
            if u and u not in seen:
                seen.add(u)
                out.append({"title": t or urlparse(u).netloc, "url": u})
    return out


def _extract_concise_search_query(user_prompt: str) -> str:
    """Extract a crisp search keyword string from a structured research prompt for builtin fallback search."""
    raw = (user_prompt or "").strip()
    m_topic = re.search(r"检索主题：`([^`]{2,80})`", raw)
    if m_topic:
        return m_topic.group(1).strip()
    m_dispute = re.search(r"待查证问题：\[[^\]]*\]\s*([^\n]{3,90})", raw)
    m_stock = re.search(r"标的：([^\n（(]{2,20})[（(](?:A股代码\s*)?([0-9A-Za-z]{5,8})", raw)
    if m_dispute:
        q = m_dispute.group(1).strip()
        if m_stock and m_stock.group(1).strip() not in q:
            return f"{m_stock.group(1).strip()} {q}"[:80]
        return q[:80]
    if m_stock:
        sname, scode = m_stock.group(1).strip(), m_stock.group(2).strip()
        if "反共识负面" in raw:
            return f"{sname} {scode} 风险 问询 减持 质疑"
        if "行业高频景气" in raw:
            m_ind = re.search(r"检索行业：([^\n（(]{2,20})", raw)
            ind = m_ind.group(1).strip() if m_ind else sname
            return f"{ind} {sname} 行业 价格 政策 财报"
        return f"{sname} {scode} 订单 互动易 公告 最新动态"
    first_line = raw.splitlines()[0] if raw else ""
    return re.sub(r"[{}[\]\"'`]+", " ", first_line).strip()[:72] or "A股 上证指数 最新公告"


async def _fetch_builtin_web_snippets(
    query: str,
    count: int = 6,
    timeout: float = 8.0,
) -> list[dict[str, str]]:
    """Zero-key live financial + general web search fallback (Eastmoney News Search + Bing RSS)."""
    q = (query or "").strip()[:88]
    if not q:
        return []

    async def _search_bing_rss() -> list[dict[str, str]]:
        try:
            headers = {
                "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
                "Accept": "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8",
            }
            async with httpx.AsyncClient(timeout=timeout, trust_env=True, follow_redirects=True, headers=headers) as cli:
                resp = await cli.get("https://cn.bing.com/search", params={"q": q, "format": "rss"})
            if resp.status_code >= 400 or "<item>" not in resp.text:
                return []
            root = ET.fromstring(resp.text)
            rows: list[dict[str, str]] = []
            for item in root.findall(".//item")[:count]:
                title = html.unescape((item.findtext("title") or "").strip())
                link = (item.findtext("link") or "").strip()
                desc = re.sub(r"<[^>]+>", "", html.unescape((item.findtext("description") or "").strip()))
                pub = (item.findtext("pubDate") or "").strip()
                if title and link.startswith(("http://", "https://")):
                    dom = urlparse(link).netloc.lstrip("www.")
                    rows.append(
                        {
                            "title": title[:90],
                            "snippet": desc[:240],
                            "url": link,
                            "date": pub[:16],
                            "site": dom or "Bing检索",
                        }
                    )
            return rows
        except Exception:
            return []

    async def _search_eastmoney_news() -> list[dict[str, str]]:
        try:
            cb = "jQuery3510"
            param_obj = {
                "uid": "",
                "keyword": q[:36],
                "type": ["cmsArticleWebOld"],
                "client": "web",
                "clientType": "web",
                "clientVersion": "curr",
                "param": {
                    "cmsArticleWebOld": {
                        "searchScope": "default",
                        "sort": "default",
                        "pageIndex": 1,
                        "pageSize": count,
                        "preTag": "",
                        "postTag": "",
                    }
                },
            }
            headers = {
                "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
                "Referer": "https://so.eastmoney.com/",
            }
            async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=headers) as cli:
                resp = await cli.get(
                    "https://search-api-web.eastmoney.com/search/jsonp",
                    params={"cb": cb, "param": json.dumps(param_obj, ensure_ascii=False)},
                )
            txt = resp.text.strip()
            l_idx, r_idx = txt.find("("), txt.rfind(")")
            if l_idx == -1 or r_idx <= l_idx:
                return []
            payload = json.loads(txt[l_idx + 1 : r_idx])
            articles = ((payload.get("result") or {}).get("cmsArticleWebOld")) or []
            rows: list[dict[str, str]] = []
            for a in articles[:count]:
                title = re.sub(r"<[^>]+>", "", str(a.get("title") or "")).strip()
                content = re.sub(r"<[^>]+>", "", str(a.get("content") or "")).strip()
                url = str(a.get("url") or "").strip()
                if title and url.startswith(("http://", "https://")):
                    rows.append(
                        {
                            "title": title[:90],
                            "snippet": content[:240],
                            "url": url,
                            "date": str(a.get("date") or "")[:10],
                            "site": str(a.get("mediaName") or "东方财富").strip(),
                        }
                    )
            return rows
        except Exception:
            return []

    em_rows, bing_rows = await asyncio.gather(_search_eastmoney_news(), _search_bing_rss())
    merged: list[dict[str, str]] = []
    seen_u: set[str] = set()
    for r in list(em_rows) + list(bing_rows):
        u = r.get("url") or ""
        if u and u not in seen_u:
            seen_u.add(u)
            merged.append(r)
            if len(merged) >= count:
                break
    return merged


def _parse_responses_api_payload(data: dict[str, Any]) -> tuple[str, list[dict[str, str]], int, dict[str, int]]:
    """Parse OpenAI / Volcano Ark `/responses` JSON output, extracting text, `url_citation` annotations & usage."""
    text_chunks: list[str] = []
    raw_citations: list[dict[str, str]] = []
    ws_calls = 0

    for item in data.get("output") or []:
        if not isinstance(item, dict):
            continue
        itype = str(item.get("type") or "")
        if "web_search" in itype:
            ws_calls += 1
        if itype == "message" or item.get("role") == "assistant":
            for part in item.get("content") or []:
                if not isinstance(part, dict):
                    continue
                if part.get("type") in {"output_text", "text"} or "text" in part:
                    t_val = str(part.get("text") or "").strip()
                    if t_val:
                        text_chunks.append(t_val)
                for ann in part.get("annotations") or []:
                    if isinstance(ann, dict):
                        u = str(ann.get("url") or (ann.get("url_citation") or {}).get("url") or "").strip()
                        t = str(ann.get("title") or (ann.get("url_citation") or {}).get("title") or "").strip()
                        if u:
                            raw_citations.append({"title": t, "url": u})
    if not text_chunks and data.get("output_text"):
        text_chunks.append(str(data.get("output_text") or "").strip())
    for ref in data.get("references") or []:
        if isinstance(ref, dict) and ref.get("url"):
            raw_citations.append({"title": str(ref.get("title") or ref.get("site_name") or ""), "url": str(ref["url"])})

    full_text = "\n".join(x for x in text_chunks if x).strip()
    sources = _dedupe_grounding_sources(raw_citations, fallback_text=full_text)
    if sources and ws_calls == 0:
        ws_calls = 1

    usage = data.get("usage") or {}
    in_t = int(usage.get("input_tokens") or usage.get("prompt_tokens") or 0)
    out_t = int(usage.get("output_tokens") or usage.get("completion_tokens") or 0)
    tot_t = int(usage.get("total_tokens") or (in_t + out_t))
    cached_t = int(
        ((usage.get("input_tokens_details") or {}).get("cached_tokens"))
        or ((usage.get("prompt_tokens_details") or {}).get("cached_tokens"))
        or 0
    )
    thoughts_t = int(
        ((usage.get("output_tokens_details") or {}).get("reasoning_tokens"))
        or ((usage.get("completion_tokens_details") or {}).get("reasoning_tokens"))
        or 0
    )
    return full_text, sources, ws_calls, {
        "prompt_tokens": in_t,
        "completion_tokens": out_t,
        "total_tokens": tot_t,
        "cached_tokens": cached_t,
        "thoughts_tokens": thoughts_t,
    }


class _BaseOpenAIChatMixin:
    """Shared resilient OpenAI-compatible chat helper with parameter auto-adaptation & live search fallback."""

    api_key: str
    base_url: str
    model: str
    proxy: str
    enable_search: bool
    provider_id: str
    provider_label: str
    default_trust_env: bool = False
    supports_native_search: bool = True

    def _client_kwargs(self, timeout: float) -> dict[str, Any]:
        if getattr(self, "proxy", ""):
            return {"timeout": timeout, "proxy": self.proxy, "trust_env": False}
        return {"timeout": timeout, "trust_env": self.default_trust_env}

    def _headers(self) -> dict[str, str]:
        return {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }

    async def _chat_completions_raw(
        self,
        messages: list[dict[str, Any]],
        *,
        temperature: float | None = 0.2,
        json_mode: bool = False,
        extra_body: dict[str, Any] | None = None,
        timeout: float = 150.0,
        endpoint_path: str = "/chat/completions",
    ) -> dict[str, Any]:
        if not self.api_key:
            raise ValueError(f"尚未配置 {self.provider_label} API Key，请前往「模型和费用」填写。")

        url = f"{self.base_url}{endpoint_path}"
        body: dict[str, Any] = {
            "model": self.model,
            "messages": messages,
        }
        # OpenAI o1/o3/o4 reasoning models reject explicit `temperature != 1`
        m_low = self.model.lower()
        if temperature is not None and not m_low.startswith(("o1", "o3", "o4")):
            body["temperature"] = temperature
        if json_mode:
            body["response_format"] = {"type": "json_object"}
        if extra_body:
            body.update(extra_body)

        resp = await _post_with_retry(
            url,
            client_kwargs=self._client_kwargs(timeout),
            headers=self._headers(),
            json_body=body,
            provider_label=f"{self.provider_label} API",
            max_attempts=3,
        )
        # Auto-adapt if a thinking/reasoning model rejects `temperature` or `response_format`
        if resp.status_code == 400 and not _is_fatal_auth_or_model_error(resp.status_code, resp.text):
            err_l = resp.text.lower()
            retried = False
            if "temperature" in err_l and "temperature" in body:
                # Kimi thinking models require temperature=1.0; OpenAI o-series require omitting temperature
                if self.provider_id == "kimi":
                    body["temperature"] = 1.0
                else:
                    body.pop("temperature", None)
                retried = True
            if ("response_format" in err_l or "json_object" in err_l) and "response_format" in body:
                body.pop("response_format", None)
                retried = True
            if retried:
                resp = await _post_with_retry(
                    url,
                    client_kwargs=self._client_kwargs(timeout),
                    headers=self._headers(),
                    json_body=body,
                    provider_label=f"{self.provider_label} API",
                    max_attempts=2,
                )
        if resp.status_code >= 400:
            raise RuntimeError(f"{self.provider_label} API 错误 ({resp.status_code}): {resp.text[:360]}")
        return resp.json()

    def _build_llm_response_from_chat_data(
        self,
        data: dict[str, Any],
        *,
        extra_sources: list[dict[str, str]] | None = None,
        web_search_requests: int = 0,
    ) -> LLMResponse:
        choices = data.get("choices") or []
        msg = (choices[0].get("message") or {}) if choices else {}
        text = str(msg.get("content") or "").strip()

        raw_sources: list[dict[str, str]] = list(extra_sources or [])
        for ann in msg.get("annotations") or []:
            if isinstance(ann, dict):
                uc = ann.get("url_citation") if isinstance(ann.get("url_citation"), dict) else ann
                if uc.get("url"):
                    raw_sources.append({"title": str(uc.get("title") or ""), "url": str(uc["url"])})
        for ws in data.get("web_search") or msg.get("web_search") or []:
            if isinstance(ws, dict) and (ws.get("link") or ws.get("url")):
                raw_sources.append(
                    {"title": str(ws.get("title") or ws.get("media") or ""), "url": str(ws.get("link") or ws.get("url"))}
                )
        for sr in ((data.get("search_info") or {}).get("search_results")) or []:
            if isinstance(sr, dict) and sr.get("url"):
                raw_sources.append(
                    {"title": str(sr.get("title") or sr.get("site_name") or ""), "url": str(sr["url"])}
                )
        for ref in data.get("references") or msg.get("references") or []:
            if isinstance(ref, dict) and ref.get("url"):
                raw_sources.append(
                    {"title": str(ref.get("title") or ref.get("site_name") or ""), "url": str(ref["url"])}
                )

        sources = _dedupe_grounding_sources(raw_sources, fallback_text=text if web_search_requests > 0 else "")
        usage = data.get("usage") or {}
        pt = int(usage.get("prompt_tokens") or usage.get("input_tokens") or 0)
        ct = int(usage.get("completion_tokens") or usage.get("output_tokens") or 0)
        tt = int(usage.get("total_tokens") or (pt + ct))
        cached_t = int(
            usage.get("prompt_cache_hit_tokens")
            or ((usage.get("prompt_tokens_details") or {}).get("cached_tokens"))
            or 0
        )
        thoughts_t = int(((usage.get("completion_tokens_details") or {}).get("reasoning_tokens")) or 0)
        ws_cnt = web_search_requests or (1 if sources else 0)
        return LLMResponse(
            text=text,
            provider=self.provider_id,
            model=self.model,
            prompt_tokens=pt,
            completion_tokens=ct,
            total_tokens=tt,
            cached_tokens=cached_t,
            thoughts_tokens=thoughts_t,
            web_search_requests=ws_cnt,
            grounding_sources=sources,
        )

    async def _generate_with_builtin_search_fallback(
        self,
        system_prompt: str,
        user_prompt: str,
        *,
        temperature: float = 0.25,
        json_mode: bool = False,
        timeout: float = 150.0,
        endpoint_path: str = "/chat/completions",
    ) -> LLMResponse:
        q = _extract_concise_search_query(user_prompt)
        snippets = await _fetch_builtin_web_snippets(q, count=6)
        sources = [{"title": s.get("title") or s.get("site") or s["url"], "url": s["url"]} for s in snippets if s.get("url")]
        if snippets:
            ctx_lines = "\n".join(
                f"- [{i + 1}] ({s.get('date', '')} | {s.get('site', '')}) {s.get('title', '')} — {s.get('snippet', '')} URL: {s.get('url', '')}"
                for i, s in enumerate(snippets)
            )
            enriched_user = f"{user_prompt}\n\n【实时联网检索结果（供核查引用，严禁编造列表外URL）】\n{ctx_lines}"
        else:
            enriched_user = user_prompt
        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": enriched_user},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
            endpoint_path=endpoint_path,
        )
        return self._build_llm_response_from_chat_data(
            data,
            extra_sources=sources,
            web_search_requests=1 if snippets else 0,
        )

    async def chat(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.2,
        json_mode: bool = False,
        timeout: float = 150.0,
        thinking_budget: int | None = 1024,
    ) -> LLMResponse:
        return await self.generate(  # type: ignore[attr-defined]
            system_prompt=system_prompt,
            user_prompt=user_prompt,
            temperature=temperature,
            use_google_search=False,
            json_mode=json_mode,
            timeout=timeout,
            thinking_budget=thinking_budget,
        )


class OpenAIProviderClient(_BaseOpenAIChatMixin):
    """First-party ChatGPT / OpenAI client with native Responses API `web_search` tool & Chat Completions."""

    provider_id = "chatgpt"
    provider_label = "ChatGPT"
    default_trust_env = True

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://api.openai.com/v1",
        model: str = "gpt-6.3-astra",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://api.openai.com/v1").strip().rstrip("/")
        self.model = (model or "gpt-6.3-astra").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    async def _post_responses_with_sse_keepalive(
        self,
        resp_url: str,
        r_body: dict[str, Any],
        timeout: float,
    ) -> tuple[int, str, dict[str, Any] | None]:
        """Stream OpenAI `/responses` over SSE when `thinking_budget == -1` to prevent idle gateway 504 timeouts.
        Falls back transparently if an upstream mock or relay returns plain JSON instead of `text/event-stream`.
        """
        stream_body = {**r_body, "stream": True}
        stream_headers = {**self._headers(), "Accept": "text/event-stream"}
        try:
            async with httpx.AsyncClient(**self._client_kwargs(timeout)) as client:
                async with client.stream("POST", resp_url, headers=stream_headers, json=stream_body) as resp:
                    status = resp.status_code
                    ctype = (resp.headers.get("content-type") or "").lower()
                    if status >= 400 or "event-stream" not in ctype:
                        raw_bytes = await resp.aread()
                        raw_txt = raw_bytes.decode("utf-8", errors="ignore")
                        if status < 400:
                            try:
                                return status, raw_txt, json.loads(raw_txt)
                            except Exception:
                                return status, raw_txt, None
                        return status, raw_txt, None

                    completed_obj: dict[str, Any] | None = None
                    delta_chunks: list[str] = []
                    async for raw_line in resp.aiter_lines():
                        line = (raw_line or "").strip()
                        if not line or not line.startswith("data:"):
                            continue
                        data_str = line[5:].strip()
                        if not data_str or data_str == "[DONE]":
                            continue
                        try:
                            ev = json.loads(data_str)
                        except Exception:
                            continue
                        if not isinstance(ev, dict):
                            continue
                        ev_type = str(ev.get("type") or "")
                        if ev_type == "response.completed" and isinstance(ev.get("response"), dict):
                            completed_obj = ev["response"]
                        elif ev_type == "response.output_text.delta" and ev.get("delta"):
                            delta_chunks.append(str(ev["delta"]))
                    if completed_obj is not None:
                        return 200, "", completed_obj
                    if delta_chunks:
                        return 200, "", {"output_text": "".join(delta_chunks), "usage": {}}
        except httpx.HTTPError as exc:
            logger.warning("ChatGPT SSE keepalive stream interrupted (%s), falling back to standard POST.", exc)
        return 0, "", None

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 ChatGPT API Key，请前往「模型和费用」填写。")

        if use_google_search and self.enable_search:
            resp_url = f"{self.base_url}/responses"
            r_body: dict[str, Any] = {
                "model": self.model,
                "instructions": system_prompt,
                "input": user_prompt,
                "tools": [{"type": "web_search"}],
            }
            if thinking_budget == -1:
                # OpenAI `/responses` rejects `temperature` whenever `reasoning` is enabled; omit `temperature` up front!
                r_body["reasoning"] = {"effort": "high"}
            elif not self.model.lower().startswith(("o1", "o3", "o4")):
                r_body["temperature"] = temperature

            parsed_json: dict[str, Any] | None = None
            status_code = 0
            err_text = ""
            if thinking_budget == -1:
                status_code, err_text, parsed_json = await self._post_responses_with_sse_keepalive(
                    resp_url, r_body, timeout
                )

            if parsed_json is None and (status_code == 0 or (status_code == 400 and "stream" in err_text.lower())):
                resp = await _post_with_retry(
                    resp_url,
                    client_kwargs=self._client_kwargs(timeout),
                    headers=self._headers(),
                    json_body=r_body,
                    provider_label="ChatGPT Responses API",
                    max_attempts=2,
                )
                status_code = resp.status_code
                err_text = resp.text
                if status_code < 400:
                    parsed_json = resp.json()

            # Stepwise parameter compatibility retry: NEVER drop `reasoning.effort="high"` just because `temperature` failed!
            for _ in range(2):
                if parsed_json is not None or status_code != 400:
                    break
                err_low = err_text.lower()
                changed = False
                if "temperature" in err_low and "temperature" in r_body:
                    r_body.pop("temperature", None)
                    changed = True
                elif "reasoning" in err_low and "reasoning" in r_body:
                    r_body.pop("reasoning", None)
                    changed = True
                if not changed:
                    break
                resp = await _post_with_retry(
                    resp_url,
                    client_kwargs=self._client_kwargs(timeout),
                    headers=self._headers(),
                    json_body=r_body,
                    provider_label="ChatGPT Responses API",
                    max_attempts=2,
                )
                status_code = resp.status_code
                err_text = resp.text
                if status_code < 400:
                    parsed_json = resp.json()

            if parsed_json is not None:
                text, sources, ws_calls, u = _parse_responses_api_payload(parsed_json)
                return LLMResponse(
                    text=text,
                    provider=self.provider_id,
                    model=self.model,
                    prompt_tokens=u["prompt_tokens"],
                    completion_tokens=u["completion_tokens"],
                    total_tokens=u["total_tokens"],
                    cached_tokens=u["cached_tokens"],
                    thoughts_tokens=u["thoughts_tokens"],
                    web_search_requests=max(1, ws_calls),
                    grounding_sources=sources,
                )
            if _is_fatal_auth_or_model_error(status_code, err_text):
                raise RuntimeError(f"ChatGPT API 错误 ({status_code}): {err_text[:360]}")
            logger.info("ChatGPT /responses web_search unavailable (%s), falling back to chat + builtin search.", status_code)
            return await self._generate_with_builtin_search_fallback(
                system_prompt, user_prompt, temperature=temperature, json_mode=json_mode, timeout=timeout
            )

        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
        )
        return self._build_llm_response_from_chat_data(data)


class ClaudeProviderClient(_BaseOpenAIChatMixin):
    """First-party Anthropic Claude Messages API client with native `web_search_20250305` server tool."""

    provider_id = "claude"
    provider_label = "Claude"
    default_trust_env = True

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://api.anthropic.com/v1",
        model: str = "claude-opus-5-5",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        raw_base = (base_url or "https://api.anthropic.com/v1").strip().rstrip("/")
        if raw_base == "https://api.anthropic.com":
            raw_base = "https://api.anthropic.com/v1"
        self.base_url = raw_base
        self.model = (model or "claude-opus-5-5").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    def _anthropic_headers(self) -> dict[str, str]:
        return {
            "x-api-key": self.api_key,
            "anthropic-version": "2023-06-01",
            "Content-Type": "application/json",
        }

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 Claude API Key，请前往「模型和费用」填写。")

        url = f"{self.base_url}/messages"
        do_search = bool(use_google_search and self.enable_search)
        body: dict[str, Any] = {
            "model": self.model,
            "max_tokens": 16000 if thinking_budget == -1 else 8192,
            "temperature": temperature,
            "system": system_prompt,
            "messages": [{"role": "user", "content": user_prompt}],
        }
        if do_search:
            body["tools"] = [{"type": "web_search_20250305", "name": "web_search", "max_uses": 5}]

        resp = await _post_with_retry(
            url,
            client_kwargs=self._client_kwargs(timeout),
            headers=self._anthropic_headers(),
            json_body=body,
            provider_label="Claude Messages API",
            max_attempts=3,
        )

        # Compatibility fallback if user configured an OpenAI-format Claude relay URL
        if resp.status_code in {404, 405} and not _is_fatal_auth_or_model_error(resp.status_code, resp.text):
            if do_search:
                return await self._generate_with_builtin_search_fallback(
                    system_prompt, user_prompt, temperature=temperature, json_mode=json_mode, timeout=timeout
                )
            data_oa = await self._chat_completions_raw(
                [{"role": "system", "content": system_prompt}, {"role": "user", "content": user_prompt}],
                temperature=temperature,
                json_mode=json_mode,
                timeout=timeout,
            )
            return self._build_llm_response_from_chat_data(data_oa)

        # Fallback if a third-party Anthropic proxy doesn't support `web_search_20250305`
        if do_search and resp.status_code in {400, 422} and not _is_fatal_auth_or_model_error(resp.status_code, resp.text):
            q = _extract_concise_search_query(user_prompt)
            snippets = await _fetch_builtin_web_snippets(q, count=6)
            fb_sources = [{"title": s.get("title") or s["url"], "url": s["url"]} for s in snippets if s.get("url")]
            if snippets:
                ctx_lines = "\n".join(
                    f"- [{i + 1}] ({s.get('date', '')} | {s.get('site', '')}) {s.get('title', '')} — {s.get('snippet', '')} URL: {s.get('url', '')}"
                    for i, s in enumerate(snippets)
                )
                body.pop("tools", None)
                body["messages"] = [
                    {
                        "role": "user",
                        "content": f"{user_prompt}\n\n【实时联网检索结果（供核查引用）】\n{ctx_lines}",
                    }
                ]
                resp = await _post_with_retry(
                    url,
                    client_kwargs=self._client_kwargs(timeout),
                    headers=self._anthropic_headers(),
                    json_body=body,
                    provider_label="Claude Messages API",
                    max_attempts=2,
                )
                if resp.status_code < 400:
                    parsed_r = self._parse_anthropic_response(resp.json(), do_search=True)
                    parsed_r.grounding_sources = _dedupe_grounding_sources(fb_sources + parsed_r.grounding_sources)
                    parsed_r.web_search_requests = max(1, parsed_r.web_search_requests)
                    return parsed_r

        if resp.status_code >= 400:
            raise RuntimeError(f"Claude API 错误 ({resp.status_code}): {resp.text[:360]}")
        return self._parse_anthropic_response(resp.json(), do_search=do_search)

    def _parse_anthropic_response(self, data: dict[str, Any], *, do_search: bool) -> LLMResponse:
        text_parts: list[str] = []
        raw_citations: list[dict[str, str]] = []
        for block in data.get("content") or []:
            if not isinstance(block, dict):
                continue
            btype = block.get("type")
            if btype == "text":
                t_str = str(block.get("text") or "").strip()
                if t_str:
                    text_parts.append(t_str)
                for cit in block.get("citations") or []:
                    if isinstance(cit, dict) and cit.get("url"):
                        raw_citations.append({"title": str(cit.get("title") or ""), "url": str(cit["url"])})
            elif btype == "web_search_tool_result":
                t_content = block.get("content")
                if isinstance(t_content, list):
                    for sr in t_content:
                        if isinstance(sr, dict) and sr.get("url"):
                            raw_citations.append({"title": str(sr.get("title") or ""), "url": str(sr["url"])})

        full_text = "\n".join(text_parts).strip()
        sources = _dedupe_grounding_sources(raw_citations, fallback_text=full_text if do_search else "")
        usage = data.get("usage") or {}
        cache_read = int(usage.get("cache_read_input_tokens") or 0)
        cache_create = int(usage.get("cache_creation_input_tokens") or 0)
        in_t = int(usage.get("input_tokens") or 0) + cache_read + cache_create
        out_t = int(usage.get("output_tokens") or 0)
        srv_tools = usage.get("server_tool_use") if isinstance(usage.get("server_tool_use"), dict) else {}
        ws_reqs = int(srv_tools.get("web_search_requests") or (1 if (do_search and sources) else 0))
        return LLMResponse(
            text=full_text,
            provider=self.provider_id,
            model=self.model,
            prompt_tokens=in_t,
            completion_tokens=out_t,
            total_tokens=in_t + out_t,
            cached_tokens=cache_read,
            web_search_requests=ws_reqs,
            grounding_sources=sources,
        )


class DeepSeekProviderClient(_BaseOpenAIChatMixin, DeepSeekClient):
    """Unified DeepSeek client supporting V4 native `deepseek_web_search` server tool & reasoning/cleaning."""

    provider_id = "deepseek"
    provider_label = "DeepSeek"
    default_trust_env = False

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://api.deepseek.com/v1",
        model: str = "deepseek-v4-pro",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        super().__init__(api_key=api_key, base_url=base_url, model=model)
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 DeepSeek API Key，请前往「模型和费用」填写。")

        if use_google_search and self.enable_search:
            url = f"{self.base_url}/chat/completions"
            body: dict[str, Any] = {
                "model": self.model,
                "temperature": temperature,
                "tools": [{"type": "deepseek_web_search"}],
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
            }
            resp = await _post_with_retry(
                url,
                client_kwargs=self._client_kwargs(timeout),
                headers=self._headers(),
                json_body=body,
                provider_label="DeepSeek API",
                max_attempts=2,
            )
            if resp.status_code < 400:
                return self._build_llm_response_from_chat_data(resp.json(), web_search_requests=1)
            if _is_fatal_auth_or_model_error(resp.status_code, resp.text):
                raise RuntimeError(f"DeepSeek API 错误 ({resp.status_code}): {resp.text[:360]}")
            return await self._generate_with_builtin_search_fallback(
                system_prompt, user_prompt, temperature=temperature, json_mode=json_mode, timeout=timeout
            )

        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
        )
        return self._build_llm_response_from_chat_data(data)


class QwenProviderClient(_BaseOpenAIChatMixin):
    """Alibaba Cloud DashScope Qwen client with native `enable_search` & `search_options` grounding."""

    provider_id = "qwen"
    provider_label = "千问"
    default_trust_env = False

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model: str = "qwen3.8-max",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://dashscope.aliyuncs.com/compatible-mode/v1").strip().rstrip("/")
        self.model = (model or "qwen3.8-max").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置千问 API Key，请前往「模型和费用」填写。")

        if use_google_search and self.enable_search:
            url = f"{self.base_url}/chat/completions"
            for search_opts in (
                {"forced_search": True, "enable_source": True, "search_strategy": "agent"},
                {"forced_search": True, "enable_source": True},
            ):
                body: dict[str, Any] = {
                    "model": self.model,
                    "temperature": temperature,
                    "enable_search": True,
                    "search_options": search_opts,
                    "messages": [
                        {"role": "system", "content": system_prompt},
                        {"role": "user", "content": user_prompt},
                    ],
                }
                resp = await _post_with_retry(
                    url,
                    client_kwargs=self._client_kwargs(timeout),
                    headers=self._headers(),
                    json_body=body,
                    provider_label="千问 DashScope API",
                    max_attempts=2,
                )
                if resp.status_code < 400:
                    return self._build_llm_response_from_chat_data(resp.json(), web_search_requests=1)
                if _is_fatal_auth_or_model_error(resp.status_code, resp.text):
                    raise RuntimeError(f"千问 API 错误 ({resp.status_code}): {resp.text[:360]}")
            return await self._generate_with_builtin_search_fallback(
                system_prompt, user_prompt, temperature=temperature, json_mode=json_mode, timeout=timeout
            )

        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
        )
        return self._build_llm_response_from_chat_data(data)


class VolcengineProviderClient(_BaseOpenAIChatMixin):
    """Volcano Ark (火山引擎方舟 / 豆包) client with native `/responses` `web_search` & Bot/Chat API support."""

    provider_id = "volcengine"
    provider_label = "豆包"
    default_trust_env = False

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://ark.cn-beijing.volces.com/api/v3",
        model: str = "doubao-seed-2-1-pro-260915",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://ark.cn-beijing.volces.com/api/v3").strip().rstrip("/")
        self.model = (model or "doubao-seed-2-1-pro-260915").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    def _chat_endpoint_path(self) -> str:
        return "/bots/chat/completions" if self.model.lower().startswith("bot-") else "/chat/completions"

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置火山引擎 API Key，请前往「模型和费用」填写。")

        ep_path = self._chat_endpoint_path()
        if use_google_search and self.enable_search:
            if ep_path == "/bots/chat/completions":
                data = await self._chat_completions_raw(
                    [{"role": "system", "content": system_prompt}, {"role": "user", "content": user_prompt}],
                    temperature=temperature,
                    json_mode=False,
                    timeout=timeout,
                    endpoint_path=ep_path,
                )
                return self._build_llm_response_from_chat_data(data, web_search_requests=1)

            resp_url = f"{self.base_url}/responses"
            r_body: dict[str, Any] = {
                "model": self.model,
                "tools": [{"type": "web_search"}],
                "input": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
            }
            resp = await _post_with_retry(
                resp_url,
                client_kwargs=self._client_kwargs(timeout),
                headers=self._headers(),
                json_body=r_body,
                provider_label="火山方舟 Responses API",
                max_attempts=2,
            )
            if resp.status_code < 400:
                text, sources, ws_calls, u = _parse_responses_api_payload(resp.json())
                return LLMResponse(
                    text=text,
                    provider=self.provider_id,
                    model=self.model,
                    prompt_tokens=u["prompt_tokens"],
                    completion_tokens=u["completion_tokens"],
                    total_tokens=u["total_tokens"],
                    cached_tokens=u["cached_tokens"],
                    thoughts_tokens=u["thoughts_tokens"],
                    web_search_requests=max(1, ws_calls),
                    grounding_sources=sources,
                )
            if _is_fatal_auth_or_model_error(resp.status_code, resp.text):
                raise RuntimeError(f"火山引擎 API 错误 ({resp.status_code}): {resp.text[:360]}")
            logger.info("Volcano Ark web_search plugin unavailable (%s), falling back to builtin live search.", resp.status_code)
            return await self._generate_with_builtin_search_fallback(
                system_prompt,
                user_prompt,
                temperature=temperature,
                json_mode=json_mode,
                timeout=timeout,
                endpoint_path=ep_path,
            )

        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
            endpoint_path=ep_path,
        )
        return self._build_llm_response_from_chat_data(data)


class KimiProviderClient(_BaseOpenAIChatMixin):
    """Moonshot Kimi client supporting both Formula `moonshot/web-search:latest` & builtin `$web_search` tool loops."""

    provider_id = "kimi"
    provider_label = "Kimi"
    default_trust_env = False
    FORMULA_URI = "moonshot/web-search:latest"

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://api.moonshot.cn/v1",
        model: str = "kimi-k3.1-pro",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://api.moonshot.cn/v1").strip().rstrip("/")
        self.model = (model or "kimi-k3.1-pro").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    async def _fetch_formula_tools(self, timeout: float = 15.0) -> list[dict[str, Any]]:
        cached = _MOONSHOT_FORMULA_TOOLS_CACHE.get(self.base_url)
        if cached:
            return cached
        url = f"{self.base_url}/formulas/{self.FORMULA_URI}/tools"
        async with httpx.AsyncClient(**self._client_kwargs(timeout)) as cli:
            resp = await cli.get(url, headers=self._headers())
        if resp.status_code >= 400:
            return []
        tools = (resp.json() or {}).get("tools") or []
        if isinstance(tools, list) and tools:
            _MOONSHOT_FORMULA_TOOLS_CACHE[self.base_url] = tools
            return tools
        return []

    async def _execute_formula_fiber(self, fn_name: str, raw_args: str, timeout: float = 30.0) -> tuple[str, list[dict[str, str]]]:
        url = f"{self.base_url}/formulas/{self.FORMULA_URI}/fibers"
        try:
            parsed_args = json.loads(raw_args) if raw_args else {}
        except Exception:
            parsed_args = {}
        payload: dict[str, Any] = {"name": fn_name, "arguments": raw_args if isinstance(raw_args, str) else json.dumps(parsed_args)}
        async with httpx.AsyncClient(**self._client_kwargs(timeout)) as cli:
            resp = await cli.post(url, headers=self._headers(), json=payload)
            if resp.status_code == 400 and isinstance(parsed_args, dict):
                resp = await cli.post(url, headers=self._headers(), json={"arguments": parsed_args})
        if resp.status_code >= 400:
            raise RuntimeError(f"Kimi Formula Fiber 错误 ({resp.status_code}): {resp.text[:200]}")
        data = resp.json() or {}
        ctx = data.get("context") or {}
        out_str = str(ctx.get("output") or ctx.get("encrypted_output") or json.dumps(ctx, ensure_ascii=False))
        found_urls: list[dict[str, str]] = []
        for m in re.finditer(r"https?://[^\s\"'<>\\\]]+", out_str):
            u = m.group(0).rstrip(".,;)")
            found_urls.append({"title": urlparse(u).netloc.lstrip("www."), "url": u})
        return out_str, found_urls

    async def _run_kimi_tool_search_loop(
        self,
        system_prompt: str,
        user_prompt: str,
        *,
        tools: list[dict[str, Any]],
        use_formula_fiber: bool,
        temperature: float,
        timeout: float,
    ) -> LLMResponse:
        messages: list[dict[str, Any]] = [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ]
        tot_pt = tot_ct = tot_tt = tot_cached = ws_reqs = 0
        collected_sources: list[dict[str, str]] = []
        final_text = ""

        for _ in range(4):
            data = await self._chat_completions_raw(
                messages,
                temperature=temperature,
                json_mode=False,
                extra_body={"tools": tools},
                timeout=timeout,
            )
            usage = data.get("usage") or {}
            pt = int(usage.get("prompt_tokens") or 0)
            ct = int(usage.get("completion_tokens") or 0)
            tot_pt += pt
            tot_ct += ct
            tot_tt += int(usage.get("total_tokens") or (pt + ct))
            tot_cached += int(usage.get("cached_tokens") or (usage.get("prompt_tokens_details") or {}).get("cached_tokens") or 0)

            choices = data.get("choices") or []
            msg = (choices[0].get("message") or {}) if choices else {}
            tool_calls = msg.get("tool_calls") or []
            if not tool_calls:
                final_text = str(msg.get("content") or "").strip()
                break

            messages.append(msg)
            for tc in tool_calls:
                fn = tc.get("function") or {}
                fn_name = str(fn.get("name") or "$web_search")
                raw_args = str(fn.get("arguments") or "{}")
                call_id = str(tc.get("id") or fn_name)
                ws_reqs += 1
                if use_formula_fiber:
                    tool_out, urls = await self._execute_formula_fiber(fn_name, raw_args, timeout=min(35.0, timeout))
                    collected_sources.extend(urls)
                else:
                    tool_out = raw_args
                messages.append({"role": "tool", "tool_call_id": call_id, "name": fn_name, "content": tool_out})

        sources = _dedupe_grounding_sources(collected_sources, fallback_text=final_text)
        return LLMResponse(
            text=final_text,
            provider=self.provider_id,
            model=self.model,
            prompt_tokens=tot_pt,
            completion_tokens=tot_ct,
            total_tokens=tot_tt,
            cached_tokens=tot_cached,
            web_search_requests=max(1, ws_reqs) if (ws_reqs or sources) else 0,
            grounding_sources=sources,
        )

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 Kimi API Key，请前往「模型和费用」填写。")

        if use_google_search and self.enable_search:
            try:
                formula_tools = await self._fetch_formula_tools()
                if formula_tools:
                    return await self._run_kimi_tool_search_loop(
                        system_prompt,
                        user_prompt,
                        tools=formula_tools,
                        use_formula_fiber=True,
                        temperature=temperature,
                        timeout=timeout,
                    )
                legacy_tools = [{"type": "builtin_function", "function": {"name": "$web_search"}}]
                return await self._run_kimi_tool_search_loop(
                    system_prompt,
                    user_prompt,
                    tools=legacy_tools,
                    use_formula_fiber=False,
                    temperature=temperature,
                    timeout=timeout,
                )
            except Exception as exc:
                msg = str(exc)
                if any(code in msg for code in ("(401)", "(403)", "(429)")) or _is_fatal_auth_or_model_error(0, msg):
                    raise
                logger.info("Kimi native web search unavailable (%s), falling back to builtin live search.", _format_exc(exc))
                return await self._generate_with_builtin_search_fallback(
                    system_prompt, user_prompt, temperature=temperature, json_mode=json_mode, timeout=timeout
                )

        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
        )
        return self._build_llm_response_from_chat_data(data)


class GLMProviderClient(_BaseOpenAIChatMixin):
    """Zhipu AI BigModel v4 (智谱 GLM) client with native `web_search` Search Pro tool & citations."""

    provider_id = "glm"
    provider_label = "智谱"
    default_trust_env = False

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://open.bigmodel.cn/api/paas/v4",
        model: str = "glm-5.4",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://open.bigmodel.cn/api/paas/v4").strip().rstrip("/")
        self.model = (model or "glm-5.4").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 GLM API Key，请前往「模型和费用」填写。")

        if use_google_search and self.enable_search:
            url = f"{self.base_url}/chat/completions"
            for engine_name in ("search_pro", "search_std"):
                body: dict[str, Any] = {
                    "model": self.model,
                    "temperature": max(0.01, float(temperature)),
                    "tools": [
                        {
                            "type": "web_search",
                            "web_search": {
                                "enable": True,
                                "search_engine": engine_name,
                                "search_result": True,
                            },
                        }
                    ],
                    "messages": [
                        {"role": "system", "content": system_prompt},
                        {"role": "user", "content": user_prompt},
                    ],
                }
                resp = await _post_with_retry(
                    url,
                    client_kwargs=self._client_kwargs(timeout),
                    headers=self._headers(),
                    json_body=body,
                    provider_label="智谱 GLM API",
                    max_attempts=2,
                )
                if resp.status_code < 400:
                    return self._build_llm_response_from_chat_data(resp.json(), web_search_requests=1)
                if _is_fatal_auth_or_model_error(resp.status_code, resp.text):
                    raise RuntimeError(f"GLM API 错误 ({resp.status_code}): {resp.text[:360]}")
            return await self._generate_with_builtin_search_fallback(
                system_prompt, user_prompt, temperature=max(0.01, float(temperature)), json_mode=json_mode, timeout=timeout
            )

        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=max(0.01, float(temperature)),
            json_mode=json_mode,
            timeout=timeout,
        )
        return self._build_llm_response_from_chat_data(data)


class OpenAICompatReasoningClient(_BaseOpenAIChatMixin):
    """Async OpenAI-compatible reasoning client (legacy compatibility wrapper)."""

    provider_id = "openai_compat"
    provider_label = "推理模型"
    default_trust_env = True

    def __init__(
        self,
        api_key: str,
        base_url: str = "https://api.openai.com/v1",
        model: str = "gpt-4o",
        proxy: str = "",
        enable_search: bool = True,
    ) -> None:
        self.api_key = (api_key or "").strip()
        self.base_url = (base_url or "https://api.openai.com/v1").rstrip("/")
        self.model = (model or "gpt-4o").strip()
        self.proxy = _normalize_proxy(proxy)
        self.enable_search = enable_search

    async def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        temperature: float = 0.35,
        use_google_search: bool = False,
        json_mode: bool = False,
        timeout: float = 150.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置推理模型 API Key，请前往「模型和费用」填写。")
        if use_google_search and self.enable_search:
            return await self._generate_with_builtin_search_fallback(
                system_prompt, user_prompt, temperature=temperature, json_mode=json_mode, timeout=timeout
            )
        data = await self._chat_completions_raw(
            [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            temperature=temperature,
            json_mode=json_mode,
            timeout=timeout,
        )
        return self._build_llm_response_from_chat_data(data)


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


_SITE_DOMAIN_HINTS: tuple[tuple[tuple[str, ...], tuple[str, ...]], ...] = (
    (("上证e互动", "e互动", "上交所", "上海证券交易所"), ("sseinfo.com", "sse.com.cn")),
    (("互动易", "深交所", "深圳证券交易所", "巨潮"), ("cninfo.com.cn", "szse.cn")),
    (("北交所", "北京证券交易所"), ("bse.cn",)),
    (("财联社",), ("cls.cn",)),
    (("证券时报",), ("stcn.com",)),
    (("中国证券报", "中证网", "中证报"), ("cs.com.cn",)),
    (("上海证券报", "上证报"), ("cnstock.com",)),
    (("证券日报",), ("zqrb.cn",)),
    (("第一财经",), ("yicai.com",)),
    (("财新",), ("caixin.com",)),
    (("每日经济新闻",), ("nbd.com.cn",)),
    (("界面新闻", "界面"), ("jiemian.com",)),
    (("人民日报", "人民网"), ("people.com.cn", "peopleapp.com")),
    (("新华社", "新华网"), ("xinhuanet.com", "news.cn")),
    (("东方财富", "东财"), ("eastmoney.com",)),
    (("新浪",), ("sina.com.cn", "sina.cn")),
    (("搜狐",), ("sohu.com",)),
    (("网易",), ("163.com",)),
    (("腾讯",), ("qq.com",)),
    (("国际金融报",), ("ifnews.com",)),
    (("21世纪", "21财经", "南方财经"), ("21jingji.com", "sfccn.com")),
    (("证券之星",), ("stockstar.com",)),
    (("同花顺",), ("10jqka.com.cn",)),
    (("雪球",), ("xueqiu.com",)),
    (("经济参考报",), ("jjckb.cn",)),
    (("水利部",), ("mwr.gov.cn",)),
    (("工信部", "工业和信息化"), ("miit.gov.cn", "gdii.gd.gov.cn", "zhuhai.gov.cn")),
    (("商务部",), ("mofcom.gov.cn",)),
    (("中国政府采购网", "政府采购"), ("ccgp.gov.cn",)),
    (("天眼查",), ("tianyancha.com",)),
    (("格隆汇",), ("gelonghui.com",)),
    (("国际船舶网",), ("eworldship.com",)),
    (("百川盈孚",), ("baiinfo.com",)),
    (("ukmto",), ("ukmto.org",)),
    (("路透", "reuters"), ("reuters.com",)),
    (("彭博", "bloomberg"), ("bloomberg.com",)),
)

_GEMINI_SEARCH_SYSTEM = (
    "你是极度严谨且具备独立投研洞察力的 A 股增量情报检索员。必须使用 Google Search 自主检索目标标的与产业链的关键可验证硬事实。\n"
    "【严底线——反软文洁癖（绝对禁止违反）】：\n"
    "1. 严禁收录盘面资金流复读机（主力资金净买入/净卖出、融资净买入、龙虎榜快报、站上均线等）；\n"
    "2. 严禁收录 ETF 成分股通稿（前十大权重股、布局行业轮动等）；\n"
    "3. 严禁收录无具体日期、无具体数字、无权威主体的情绪吹票软文、公关通稿、自媒体股评或主观目标价鼓吹；\n"
    "4. 宁可返回空数组 []，绝不凑数或编造数字。\n"
    "【宽探索——自主定题与顺藤摸瓜（鼓励深度发散）】：\n"
    "1. 先自主判断当下真正决定该股定价的 1~2 个核心博弈变量（不同行业差异极大：如军工看资产注入/航展/交付，航运看运价/红海，半导体看海外算力/管制，消费看批价/库存），据此自由设计多轮搜索关键词并顺藤摸瓜深挖；\n"
    "2. 时间窗以近 14~30 天最新进展为优先，但若存在仍在持续发酵的重大中期变量（如近 90 天内的并购重组/资产注入/大客户认证/产能落地/行业周期拐点），允许破格收录并清晰标明日期；\n"
    "3. 鼓励跨界联想与海外交叉验证（如控股集团/子公司动向、上证e互动/深交所互动易回复、海外竞品财报、国际大宗/运价与外媒权威报道）。\n"
    "【输出格式要求（保留 Google Search 原文溯源）】：\n"
    "先用 2~4 行极简自然语言逐条简述检索核实到的核心事实与来源媒体（以便系统挂载 Google Search 原文溯源链接），随后换行在 ```json 代码块中输出合法 JSON 对象：\n"
    "```json\n"
    '{"items": [{"title": "简明事实标题(25字内)", "date": "YYYY-MM-DD", "site": "来源媒体或官方平台名", '
    '"domain": "来源网站主域名如 sseinfo.com / ccgp.gov.cn / ukmto.org（未知留空）", '
    '"snippet": "150字内纯硬事实摘要(含具体日期/主体/核心数字与因果背景)", "url": "若确知真实原文URL则填否则留空字符串", '
    '"bucket": "bull|bear|shared"}]}\n'
    "```"
)


def _match_grounding_source(
    site: str,
    grounding_sources: list[dict[str, str]],
    domain: str = "",
    prefer_unused: set[str] | None = None,
) -> tuple[str, str]:
    """Match an item's domain or media name to a real Gemini grounding chunk `(url, matched_domain)`.

    When `prefer_unused` is provided and multiple chunks belong to the same domain (e.g. two
    distinct replies on `sseinfo.com` or `cls.cn`), assigns unused chunk URIs first before
    reusing an already-assigned URI.
    """
    if not grounding_sources:
        return "", ""
    candidates: list[tuple[str, str]] = []
    seen_cands: set[str] = set()

    def _add_cand(g_url: str, g_title: str) -> None:
        if g_url and g_url not in seen_cands:
            seen_cands.add(g_url)
            clean_t = g_title.strip().lower().lstrip("www.")
            inferred_dom = clean_t if ("." in clean_t and " " not in clean_t and not clean_t.startswith("http")) else ""
            candidates.append((g_url, inferred_dom))

    dom_l = (domain or "").strip().lower().lstrip("www.")
    if dom_l and "." in dom_l:
        for gs in grounding_sources:
            g_title_raw = str(gs.get("title") or "").strip()
            g_title = g_title_raw.lower().lstrip("www.")
            g_url = str(gs.get("url") or "").strip()
            if g_url and (dom_l == g_title or dom_l in g_title or (g_title and g_title in dom_l) or dom_l in g_url.lower()):
                _add_cand(g_url, g_title_raw)

    site_l = (site or "").strip().lower()
    if site_l:
        for kws, domains in _SITE_DOMAIN_HINTS:
            if any(k in site_l for k in kws):
                for gs in grounding_sources:
                    g_title_raw = str(gs.get("title") or "").strip()
                    g_title = g_title_raw.lower()
                    g_url = str(gs.get("url") or "").strip()
                    if g_url and any(d in g_title for d in domains):
                        _add_cand(g_url, g_title_raw)
        for gs in grounding_sources:
            g_title_raw = str(gs.get("title") or "").strip()
            g_title = g_title_raw.lower()
            g_url = str(gs.get("url") or "").strip()
            if not g_url or not g_title:
                continue
            if g_title in site_l or site_l in g_title:
                _add_cand(g_url, g_title_raw)
                continue
            g_stem = g_title.split(".")[0].strip()
            if len(g_stem) >= 3 and g_stem not in {"www", "news", "finance", "stock", "wap", "app"} and g_stem in site_l:
                _add_cand(g_url, g_title_raw)

    if not candidates:
        return "", ""
    if prefer_unused is not None:
        for c_url, c_dom in candidates:
            if c_url not in prefer_unused:
                prefer_unused.add(c_url)
                return c_url, c_dom
    return candidates[0]


def _match_grounding_url(
    site: str,
    grounding_sources: list[dict[str, str]],
    domain: str = "",
    prefer_unused: set[str] | None = None,
) -> str:
    """Match an item's domain or media name to a real Gemini grounding chunk URI without fabricating mismatched URLs."""
    url, _ = _match_grounding_source(site, grounding_sources, domain=domain, prefer_unused=prefer_unused)
    return url


def _build_grounded_search_system_prompt(provider_id: str) -> str:
    if (provider_id or "gemini").lower() == "gemini":
        return _GEMINI_SEARCH_SYSTEM
    return _GEMINI_SEARCH_SYSTEM.replace("Google Search", "实时联网搜索工具")


class GeminiSearchClient:
    """Anti-advertorial native web-search client supporting Gemini Google Search AND all 7 non-Gemini native search providers."""

    def __init__(
        self,
        api_key: str = "",
        model: str = "gemini-4-neon",
        proxy: str = "",
        client_override: Any | None = None,
        provider_id: str = "",
        search_label: str = "",
        base_url: str = "",
    ) -> None:
        self.model = (model or "gemini-4-neon").strip()
        self.proxy = _normalize_proxy(proxy)
        if client_override is not None:
            self.client = client_override
            self.api_key = (getattr(client_override, "api_key", "") or "").strip()
            inferred_pid = getattr(client_override, "provider_id", "gemini") or "gemini"
        else:
            self.api_key = (api_key or "").strip()
            self.client = GeminiClient(
                api_key=self.api_key,
                model=self.model,
                proxy=self.proxy,
                enable_search=True,
                base_url=base_url,
            )
            inferred_pid = "gemini"
        self.provider_id = (provider_id or inferred_pid or "gemini").strip().lower()
        spec = PROVIDER_BY_ID.get(self.provider_id, {})
        self.search_provider_id = str(spec.get("search_provider_id") or f"{self.provider_id}_search")
        self.search_label = (
            search_label
            or ("Gemini Search" if self.provider_id == "gemini" else str(spec.get("search_label") or f"{self.provider_id} Search"))
        )
        self._tool_phrase = "Google Search" if self.provider_id == "gemini" else "实时联网搜索"
        self._default_site_label = "Google检索" if self.provider_id == "gemini" else "联网检索"
        self.last_r1_grounding_sources: list[dict[str, str]] = []
        self.last_r2_grounding_sources: list[dict[str, str]] = []
        self.collected_responses: list[LLMResponse] = []

    def drain_responses(self) -> list[LLMResponse]:
        """Return and clear LLM responses accumulated via `.search()` calls."""
        items = list(self.collected_responses)
        self.collected_responses.clear()
        return items

    @property
    def enabled(self) -> bool:
        return bool(self.api_key and getattr(self.client, "enable_search", True))

    def _parse_items(
        self,
        resp: LLMResponse,
        default_bucket: str = "shared",
        limit: int = 6,
    ) -> list[dict[str, str]]:
        try:
            parsed = extract_json_object(resp.text)
        except Exception as exc:
            logger.warning("%s JSON parse failed: %s", self.search_label, _format_exc(exc))
            return []
        raw_items = parsed.get("items")
        if not isinstance(raw_items, list):
            return []
        out: list[dict[str, str]] = []
        used_chunk_urls: set[str] = set()
        for it in raw_items:
            if not isinstance(it, dict):
                continue
            title = str(it.get("title") or "").strip()
            snippet = str(it.get("snippet") or "").strip()[:260]
            if not title or not snippet:
                continue
            site = str(it.get("site") or "").strip()
            domain = str(it.get("domain") or "").strip()
            url = str(it.get("url") or "").strip()
            if not url or not url.startswith(("http://", "https://")):
                url, matched_dom = _match_grounding_source(
                    site, resp.grounding_sources, domain=domain, prefer_unused=used_chunk_urls
                )
                if not domain and matched_dom:
                    domain = matched_dom
            bucket = str(it.get("bucket") or default_bucket).strip().lower()
            if bucket not in {"bull", "bear", "shared"}:
                bucket = default_bucket
            out.append(
                {
                    "title": title,
                    "snippet": snippet,
                    "url": url,
                    "date": str(it.get("date") or "").strip()[:10],
                    "site": site or domain or self._default_site_label,
                    "domain": domain,
                    "bucket": bucket,
                }
            )
            if len(out) >= limit:
                break
        return out

    async def search(
        self,
        query: str,
        count: int = 5,
        freshness: str = "oneWeek",
        timeout: float = 180.0,
        after_date: str = "",
        until_date: str = "",
    ) -> list[dict[str, str]]:
        if not self.enabled:
            return []
        today_str = datetime.now().strftime("%Y-%m-%d")
        if after_date and until_date:
            window_clause = f"请严格聚焦检索 `{after_date}` 至 `{until_date}` 期间发生的增量事实（避开 `{after_date}` 之前的已知旧闻）"
        elif after_date:
            window_clause = f"请严格聚焦检索 `{after_date}` 之后最新发生的增量事实（避开此前的旧闻）"
        else:
            window_clause = "请优先检索近 14~30 天内的最新权威来源与官方互动平台硬事实"
        user_prompt = (
            f"当前日期：{today_str}。请使用 {self._tool_phrase} 检索主题：`{query}`。\n"
            f"{window_clause}，严格过滤软文和资金流复读机，"
            f"返回最多 {count} 条硬事实 JSON。"
        )
        try:
            resp = await self.client.generate(
                system_prompt=_build_grounded_search_system_prompt(self.provider_id),
                user_prompt=user_prompt,
                temperature=0.15,
                use_google_search=True,
                json_mode=False,
                timeout=timeout,
                thinking_budget=1024,
            )
            parsed = self._parse_items(resp, default_bucket="shared", limit=count)
            if parsed and resp.web_search_requests == 0:
                resp.web_search_requests = 1
            self.collected_responses.append(resp)
            return parsed
        except Exception as exc:
            logger.warning("%s failed for %r: %s", self.search_label, query, _format_exc(exc))
            return []

    async def research_stock_round1(
        self,
        stock_name: str,
        code: str,
        industry: str = "",
        custom_focus: str = "",
        known_context: str = "",
        timeout: float = 180.0,
    ) -> dict[str, Any]:
        """Run 3 parallel grounded web research calls (Catalysts/e-Interactive, Bear Risk Digging, Industry/Global Chain)."""
        self.last_r1_grounding_sources = []
        if not self.enabled:
            return {"items": [], "grounding_sources": [], "responses": [], "logs": [], "calls": 0}
        today_str = datetime.now().strftime("%Y-%m-%d")
        ind_str = (industry or "").strip().rstrip("ⅠⅡⅢ123") or "所属行业"
        focus_note = f"\n用户特别关注点：{custom_focus.strip()[:60]}" if custom_focus and custom_focus.strip() else ""
        known_block = (
            f"\n\n【系统已掌握的45源官方底牌与最新公告（以下已有公告切勿重复检索，请顺着核心题材与财报疑点深挖公告之外的新增量！）】\n"
            f"{known_context.strip()}"
            if known_context and known_context.strip()
            else ""
        )
        tp = self._tool_phrase

        p_bull = (
            f"当前日期：{today_str}。检索标的：{stock_name}（A股代码 {code}，行业参考：{ind_str}）。{focus_note}{known_block}\n\n"
            "你的专职视角：【公司催化、互动平台与自由深挖】。\n"
            f"请结合上方已知底牌，先自主判断当前最影响该公司估值的核心催化主线，通过 {tp} 自由多轮检索并顺藤摸瓜核查：\n"
            "- 核心催化（bucket='bull'）：重大订单/中标、产品交付/涨价、产能落地、大客户突破、控股集团/子公司资本运作或资产注入等；\n"
            "- 官方互动与战略进展（bucket='shared'）：上证e互动 / 深交所互动易最新董秘回复、重要业务澄清（避开已列出的重复公告）。\n"
            "严守反软文底线，返回最多 5 条最具增量的硬事实 JSON（无硬事实则返回 []）。"
        )
        p_bear = (
            f"当前日期：{today_str}。检索标的：{stock_name}（A股代码 {code}，行业参考：{ind_str}）。{focus_note}{known_block}\n\n"
            "你的专职视角：【反共识负面与潜在暗雷深挖】（所有结果 bucket 一律标为 'bear'）。\n"
            "A 股常规搜索天然充斥唱多稿，请你刻意避开正面通稿，优先顺着上方财报/负债/估值疑点深挖可能证伪多头逻辑的硬伤与暗雷：\n"
            "- 客户砍单/交付延迟、产品降价/价格战、毛利率或应收回款承压背后的真实原因、核心竞品抢单/技术替代；\n"
            "- 监管问询/处罚、诉讼纠纷、股东减持/治理风险、买方或深度财经媒体的客观质疑、海外制裁/关税冲击。\n"
            "注意：严禁把普通盘面下跌复盘当成负面；若该公司近期确无实质负面硬伤，请诚实返回空数组 []，最多返回 4 条硬事实 JSON。"
        )
        p_ind = (
            f"当前日期：{today_str}。检索行业：{ind_str}（关联标的：{stock_name} {code}）。{focus_note}{known_block}\n\n"
            "你的专职视角：【行业高频景气、政策与海外产业链映射】（所有结果 bucket 一律标为 'shared'）。\n"
            f"请结合该公司核心业务与题材，自主锁定最直接左右其基本面与市场情绪的 1~2 个细分行业高频核心变量，通过 {tp}（含英文/海外权威财经源）深挖：\n"
            "- 核心产品/原材料/运价等现货高频报价变动、行业招投标/展会大单/库存周期拐点；\n"
            "- 部委最新政策、海外龙头同行最新财报指引或全球供应链突发变动。\n"
            "严禁收录盘面涨跌复盘、ETF 软文与泛泛的券商观感，返回最多 4 条最硬事实 JSON。"
        )

        specs = [
            ("催化/互动与自由深挖", "bull", 5, p_bull),
            ("反共识负面与暗雷深挖", "bear", 4, p_bear),
            ("行业景气与海外产业链", "shared", 4, p_ind),
        ]
        sys_p = _build_grounded_search_system_prompt(self.provider_id)
        results = await asyncio.gather(
            *(
                self.client.generate(
                    system_prompt=sys_p,
                    user_prompt=up,
                    temperature=0.2,
                    use_google_search=True,
                    json_mode=False,
                    timeout=timeout,
                    thinking_budget=1024,
                )
                for _, _, _, up in specs
            ),
            return_exceptions=True,
        )

        all_items: list[dict[str, str]] = []
        grounding_sources: list[dict[str, str]] = []
        responses: list[LLMResponse] = []
        logs: list[str] = []
        seen_gs: set[str] = set()

        for (dim_label, def_bucket, lim, _), res in zip(specs, results):
            if isinstance(res, Exception):
                logs.append(f"[{dim_label}] {self.search_label} 异常: {_format_exc(res)[:80]}")
                continue
            responses.append(res)
            for gs in res.grounding_sources:
                u = str(gs.get("url") or "").strip()
                if u and u not in seen_gs:
                    seen_gs.add(u)
                    grounding_sources.append(gs)
            parsed_items = self._parse_items(res, default_bucket=def_bucket, limit=lim)
            if parsed_items and res.web_search_requests == 0:
                res.web_search_requests = 1
            for it in parsed_items:
                it["dim_label"] = dim_label
                if def_bucket == "bear":
                    it["bucket"] = "bear"
                elif def_bucket == "shared":
                    it["bucket"] = "shared"
                it["allow_industry"] = dim_label.startswith("行业")
            all_items.extend(parsed_items)
            logs.append(f"[{dim_label}] {self.search_label}({self.model}) → 提炼{len(parsed_items)}条(溯源{len(res.grounding_sources)}站)")

        self.last_r1_grounding_sources = grounding_sources
        billed_calls = (
            sum(r.web_search_requests for r in responses)
            if any(r.prompt_tokens > 0 or r.web_search_requests > 0 for r in responses)
            else len(responses)
        )
        return {
            "items": all_items,
            "grounding_sources": grounding_sources,
            "responses": responses,
            "logs": logs,
            "calls": billed_calls,
        }

    async def research_dispute_round2(
        self,
        stock_name: str,
        code: str,
        queries: list[tuple[str, str]],
        timeout: float = 180.0,
    ) -> dict[str, Any]:
        """Run 1 dedicated parallel native web-search call per Judge R1 dispute query (up to 3 parallel calls)."""
        self.last_r2_grounding_sources = []
        active_queries = list(queries or [])[:3]
        if not self.enabled or not active_queries:
            return {"items": [], "grounding_sources": [], "responses": [], "logs": [], "calls": 0}
        today_str = datetime.now().strftime("%Y-%m-%d")
        tp = self._tool_phrase

        def _build_q_prompt(lbl: str, q_str: str) -> str:
            return (
                f"当前日期：{today_str}。标的：{stock_name}（A股代码 {code}）。\n"
                f"【裁判一审单一核心争议专项核查】\n"
                f"待查证问题：[{lbl}] {q_str}\n"
                f"请你把全部搜索精力聚焦在这一项核心争议上，通过 {tp} 自主延展多轮中英文关键词"
                "（优先查证交易所公告、上证e互动/深交所互动易、主流财经深度报道或海外产业链数据），给出最硬的客观核查事实。\n"
                "严守反软文底线，返回最多 3 条最直接解答该争议的硬事实 JSON（无确凿证据则返回 []；bucket 一律标为 'shared'）。"
            )

        sys_p = _build_grounded_search_system_prompt(self.provider_id)
        results = await asyncio.gather(
            *(
                self.client.generate(
                    system_prompt=sys_p,
                    user_prompt=_build_q_prompt(lbl, q_str),
                    temperature=0.1,
                    use_google_search=True,
                    json_mode=False,
                    timeout=timeout,
                )
                for lbl, q_str in active_queries
            ),
            return_exceptions=True,
        )

        all_items: list[dict[str, str]] = []
        grounding_sources: list[dict[str, str]] = []
        responses: list[LLMResponse] = []
        logs: list[str] = []
        seen_gs: set[str] = set()

        for (lbl, q_str), res in zip(active_queries, results):
            if isinstance(res, Exception):
                logs.append(f"[{lbl}] {self.search_label} 异常: {_format_exc(res)[:80]}")
                continue
            responses.append(res)
            for gs in res.grounding_sources:
                u = str(gs.get("url") or "").strip()
                if u and u not in seen_gs:
                    seen_gs.add(u)
                    grounding_sources.append(gs)
            items = self._parse_items(res, default_bucket="shared", limit=3)
            if items and res.web_search_requests == 0:
                res.web_search_requests = 1
            for it in items:
                it["dim_label"] = lbl
            all_items.extend(items)
            logs.append(f"[{lbl}] {self.search_label}({self.model}) `{q_str[:28]}` → 提炼{len(items)}条(溯源{len(res.grounding_sources)}站)")

        self.last_r2_grounding_sources = grounding_sources
        billed_calls = (
            sum(r.web_search_requests for r in responses)
            if any(r.prompt_tokens > 0 or r.web_search_requests > 0 for r in responses)
            else len(responses)
        )
        return {
            "items": all_items,
            "grounding_sources": grounding_sources,
            "responses": responses,
            "logs": logs,
            "calls": billed_calls,
        }

    async def ping(self, timeout: float = 45.0) -> dict[str, Any]:
        """Verify native web-search grounding connectivity quickly."""
        if not self.enabled:
            return {"ok": False, "model": self.model, "message": f"未配置 {self.search_label} API Key"}
        try:
            gen_kwargs: dict[str, Any] = {
                "system_prompt": "简短核验",
                "user_prompt": f"请使用 {self._tool_phrase} 确认上证综合指数的代码，仅回复：000001",
                "temperature": 0.0,
                "use_google_search": True,
                "json_mode": False,
                "timeout": timeout,
            }
            if isinstance(self.client, GeminiClient):
                gen_kwargs["thinking_budget"] = 256
            resp = await self.client.generate(**gen_kwargs)
            return {
                "ok": True,
                "model": self.model,
                "message": f"{self.search_label} ({self.model}) 正常（溯源 {len(resp.grounding_sources)} 站）",
            }
        except Exception as exc:
            msg = str(exc)
            if "(429)" in msg or "RESOURCE_EXHAUSTED" in msg or "insufficient_quota" in msg.lower():
                msg = f"{self.search_label} 模型（{self.model}）配额不足 (429)：{msg}"
            return {"ok": False, "model": self.model, "message": msg}


NativeLLMSearchClient = GeminiSearchClient


def _instantiate_provider_llm(
    provider_id: str,
    settings: dict[str, str],
    *,
    role: str,
    enable_search: bool,
) -> Any:
    """Build one of the 8 first-party LLM provider clients for `role` ('reasoning' | 'fast' | 'search')."""
    pid = (provider_id or "gemini").strip().lower()
    if pid == "gemini":
        primary_gm = (settings.get("gemini_model") or "gemini-4-carbon").strip()
        if role == "reasoning":
            key = (settings.get("gemini_api_key") or "").strip()
            model = primary_gm
        elif role == "fast":
            key = (settings.get("cleaning_gemini_api_key") or settings.get("gemini_api_key") or "").strip()
            model = (settings.get("cleaning_gemini_model") or "").strip() or primary_gm
        else:
            key = (
                (settings.get("search_gemini_api_key") or "").strip()
                or (settings.get("cleaning_gemini_api_key") or "").strip()
                or (settings.get("gemini_api_key") or "").strip()
            )
            model = (
                (settings.get("search_gemini_model") or "").strip()
                or (settings.get("cleaning_gemini_model") or "").strip()
                or primary_gm
            )
        return GeminiClient(
            api_key=key,
            model=model,
            proxy=settings.get("gemini_proxy", ""),
            enable_search=enable_search,
            base_url=settings.get("gemini_base_url", ""),
        )

    if pid == "chatgpt":
        key = (settings.get("chatgpt_api_key") or settings.get("reasoning_api_key") or "").strip()
        model = (
            (settings.get("chatgpt_model") or "gpt-6.3-astra").strip()
            if role == "reasoning"
            else (settings.get("chatgpt_fast_model") or settings.get("chatgpt_model") or "gpt-6.1-terra").strip()
        )
        return OpenAIProviderClient(
            api_key=key,
            base_url=settings.get("chatgpt_base_url", "https://api.openai.com/v1"),
            model=model,
            proxy=settings.get("chatgpt_proxy", ""),
            enable_search=enable_search,
        )

    if pid == "claude":
        key = (settings.get("claude_api_key") or "").strip()
        model = (
            (settings.get("claude_model") or "claude-opus-5-5").strip()
            if role == "reasoning"
            else (settings.get("claude_fast_model") or settings.get("claude_model") or "claude-sonnet-5-5").strip()
        )
        return ClaudeProviderClient(
            api_key=key,
            base_url=settings.get("claude_base_url", "https://api.anthropic.com/v1"),
            model=model,
            proxy=settings.get("claude_proxy", ""),
            enable_search=enable_search,
        )

    if pid == "deepseek":
        key = (settings.get("deepseek_api_key") or "").strip()
        if role == "reasoning":
            model = (settings.get("deepseek_reasoning_model") or settings.get("deepseek_model") or "deepseek-v4-pro").strip()
        else:
            model = (settings.get("deepseek_fast_model") or settings.get("deepseek_model") or "deepseek-v4-pro").strip()
        return DeepSeekProviderClient(
            api_key=key,
            base_url=settings.get("deepseek_base_url", "https://api.deepseek.com/v1"),
            model=model,
            proxy=settings.get("deepseek_proxy", ""),
            enable_search=enable_search,
        )

    if pid == "qwen":
        key = (settings.get("qwen_api_key") or "").strip()
        model = (
            (settings.get("qwen_model") or "qwen4-max").strip()
            if role == "reasoning"
            else (settings.get("qwen_fast_model") or settings.get("qwen_model") or "qwen4-max").strip()
        )
        return QwenProviderClient(
            api_key=key,
            base_url=settings.get("qwen_base_url", "https://dashscope.aliyuncs.com/compatible-mode/v1"),
            model=model,
            proxy=settings.get("qwen_proxy", ""),
            enable_search=enable_search,
        )

    if pid == "volcengine":
        key = (settings.get("volcengine_api_key") or "").strip()
        model = (
            (settings.get("volcengine_model") or "doubao-seed-2-1-pro-260915").strip()
            if role == "reasoning"
            else (settings.get("volcengine_fast_model") or settings.get("volcengine_model") or "doubao-seed-2-1-pro-260915").strip()
        )
        return VolcengineProviderClient(
            api_key=key,
            base_url=settings.get("volcengine_base_url", "https://ark.cn-beijing.volces.com/api/v3"),
            model=model,
            proxy=settings.get("volcengine_proxy", ""),
            enable_search=enable_search,
        )

    if pid == "kimi":
        key = (settings.get("kimi_api_key") or "").strip()
        model = (
            (settings.get("kimi_model") or "kimi-k3.1-pro").strip()
            if role == "reasoning"
            else (settings.get("kimi_fast_model") or settings.get("kimi_model") or "kimi-k3.1-pro").strip()
        )
        return KimiProviderClient(
            api_key=key,
            base_url=settings.get("kimi_base_url", "https://api.moonshot.cn/v1"),
            model=model,
            proxy=settings.get("kimi_proxy", ""),
            enable_search=enable_search,
        )

    if pid == "glm":
        key = (settings.get("glm_api_key") or "").strip()
        model = (
            (settings.get("glm_model") or "glm-5.4").strip()
            if role == "reasoning"
            else (settings.get("glm_fast_model") or settings.get("glm_model") or "glm-5.4").strip()
        )
        return GLMProviderClient(
            api_key=key,
            base_url=settings.get("glm_base_url", "https://open.bigmodel.cn/api/paas/v4"),
            model=model,
            proxy=settings.get("glm_proxy", ""),
            enable_search=enable_search,
        )

    raise ValueError(f"未知模型服务商: {pid}")


def _is_provider_search_enabled(provider_id: str, settings: dict[str, str]) -> bool:
    spec = PROVIDER_BY_ID.get(provider_id)
    if not spec:
        return True
    field_name = spec["enable_search_field"]
    return str(settings.get(field_name, "true")).strip().lower() != "false"


def build_clients_from_settings(
    settings: dict[str, str],
    cloud_transport: Any = None,
) -> tuple[Any, Any, Any]:
    compute_mode = (settings.get("compute_mode") or "byok").strip().lower()
    if compute_mode == "cloud":
        cloud_base = (settings.get("cloud_base_url") or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
        cloud_token = (settings.get("cloud_auth_token") or "").strip()
        r_model = (settings.get("gemini_model") or "gemini-4-carbon").strip()
        f_model = (settings.get("cleaning_gemini_model") or "gemini-4-neon").strip()
        cloud_reasoning = CloudGatewayGeminiClient(
            cloud_base_url=cloud_base,
            auth_token=cloud_token,
            model=r_model,
            enable_search=True,
            transport=cloud_transport,
        )
        cloud_fast = CloudGatewayGeminiClient(
            cloud_base_url=cloud_base,
            auth_token=cloud_token,
            model=f_model,
            enable_search=False,
            transport=cloud_transport,
        )
        cloud_search_llm = CloudGatewayGeminiClient(
            cloud_base_url=cloud_base,
            auth_token=cloud_token,
            model=f_model,
            enable_search=True,
            transport=cloud_transport,
        )
        return (
            cloud_reasoning,
            cloud_fast,
            GeminiSearchClient(model=f_model, client_override=cloud_search_llm),
        )

    r_prov = (settings.get("reasoning_provider") or "gemini").strip().lower()
    if r_prov == "openai_compat":
        reasoning_client: Any = OpenAICompatReasoningClient(
            api_key=settings.get("reasoning_api_key", ""),
            base_url=settings.get("reasoning_base_url", "https://api.openai.com/v1"),
            model=settings.get("reasoning_model", "gpt-4o"),
        )
    elif r_prov in PROVIDER_BY_ID:
        reasoning_client = _instantiate_provider_llm(
            r_prov,
            settings,
            role="reasoning",
            enable_search=_is_provider_search_enabled(r_prov, settings),
        )
    else:
        r_prov = "gemini"
        reasoning_client = _instantiate_provider_llm(
            "gemini",
            settings,
            role="reasoning",
            enable_search=_is_provider_search_enabled("gemini", settings),
        )

    raw_c_prov = (settings.get("cleaning_provider") or "").strip().lower()
    has_gemini_clean_key = bool(
        (settings.get("cleaning_gemini_api_key") or settings.get("gemini_api_key") or "").strip()
    )
    if r_prov in PROVIDER_BY_ID and r_prov != "gemini" and (
        not raw_c_prov or raw_c_prov == r_prov or (raw_c_prov == "gemini" and not has_gemini_clean_key)
    ):
        cleaning_client: Any = _instantiate_provider_llm(r_prov, settings, role="fast", enable_search=False)
    elif raw_c_prov in PROVIDER_BY_ID and raw_c_prov not in {"gemini", "deepseek"}:
        cleaning_client = _instantiate_provider_llm(raw_c_prov, settings, role="fast", enable_search=False)
    elif (raw_c_prov or "gemini") == "gemini":
        cleaning_client = _instantiate_provider_llm("gemini", settings, role="fast", enable_search=False)
    else:
        # Legacy `cleaning_provider = "deepseek"` or `"openai_compat"` uses `deepseek_model` directly
        cleaning_client = DeepSeekProviderClient(
            api_key=settings.get("deepseek_api_key", ""),
            base_url=settings.get("deepseek_base_url", "https://api.deepseek.com/v1"),
            model=(settings.get("deepseek_model") or "deepseek-chat").strip(),
            proxy=settings.get("deepseek_proxy", ""),
            enable_search=False,
        )

    raw_s_prov = (settings.get("search_provider") or "gemini_search").strip().lower()
    if raw_s_prov == "bocha":
        search_client: Any = BochaSearchClient(api_key=settings.get("bocha_api_key", ""))
    elif raw_s_prov == "tavily":
        search_client = TavilySearchClient(api_key=settings.get("search_api_key", ""))
    elif raw_s_prov == "serper":
        search_client = SerperSearchClient(api_key=settings.get("search_api_key", ""))
    elif raw_s_prov in {"disabled", "off", "none"}:
        search_client = BochaSearchClient(api_key="")
    else:
        if raw_s_prov.endswith("_search") and raw_s_prov != "native_search" and raw_s_prov[:-7] in PROVIDER_BY_ID:
            cand_pid = raw_s_prov[:-7]
            if cand_pid == "gemini" and r_prov in PROVIDER_BY_ID and r_prov != "gemini":
                target_pid = r_prov
            else:
                target_pid = cand_pid
        else:
            target_pid = r_prov if r_prov in PROVIDER_BY_ID else "gemini"

        search_enabled = _is_provider_search_enabled(target_pid, settings)
        search_llm = _instantiate_provider_llm(target_pid, settings, role="search", enable_search=search_enabled)
        spec = PROVIDER_BY_ID.get(target_pid, {})
        search_client = GeminiSearchClient(
            model=search_llm.model,
            client_override=search_llm,
            provider_id=target_pid,
            search_label=str(spec.get("search_label") or ""),
        )

    return reasoning_client, cleaning_client, search_client


def build_stress_tester_client_from_settings(
    settings: dict[str, str],
    primary_client: Any,
) -> tuple[Any, str, bool]:
    """Build Step 2 Stress-Tester client (same flagship by default, or configured heterogeneous provider in BYOK)."""
    compute_mode = (settings.get("compute_mode") or "byok").strip().lower()
    active_pid = resolve_active_provider_id(settings)
    if compute_mode == "cloud":
        return primary_client, "gemini", False

    stress_pid = resolve_stress_tester_provider_id(settings)
    if not stress_pid or stress_pid == active_pid or stress_pid not in PROVIDER_BY_ID:
        return primary_client, active_pid, False

    try:
        stress_cli = _instantiate_provider_llm(
            stress_pid,
            settings,
            role="reasoning",
            enable_search=_is_provider_search_enabled(stress_pid, settings),
        )
        if not getattr(stress_cli, "api_key", ""):
            return primary_client, active_pid, False
        return stress_cli, stress_pid, True
    except Exception:
        return primary_client, active_pid, False
