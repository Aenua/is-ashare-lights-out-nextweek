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
from datetime import datetime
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
        timeout: float = 180.0,
        thinking_budget: int | None = None,
    ) -> LLMResponse:
        if not self.api_key:
            raise ValueError("尚未配置 Gemini API Key，请前往「模型与费率设置」填写。")

        url = f"{self.API_BASE}/models/{self.model}:generateContent"
        gen_cfg: dict[str, Any] = {"temperature": temperature}
        if thinking_budget is not None:
            gen_cfg["thinkingConfig"] = {"thinkingBudget": int(thinking_budget)}
        body: dict[str, Any] = {
            "systemInstruction": {"parts": [{"text": system_prompt}]},
            "contents": [{"role": "user", "parts": [{"text": user_prompt}]}],
            "generationConfig": gen_cfg,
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

        # Extract real web grounding citations & search query executions if Google Search was used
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
        payload = {
            "model": self.model,
            "system_prompt": system_prompt,
            "user_prompt": user_prompt,
            "temperature": temperature,
            "use_google_search": bool(use_google_search and self.enable_search),
            "json_mode": bool(json_mode),
            "thinking_budget": thinking_budget,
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


class GeminiSearchClient:
    """Anti-advertorial Google Search client powered by Gemini native `google_search` Grounding (e.g., Gemini 4 Neon)."""

    def __init__(
        self,
        api_key: str = "",
        model: str = "gemini-4-neon",
        proxy: str = "",
        client_override: GeminiClient | None = None,
    ) -> None:
        self.model = (model or "gemini-4-neon").strip()
        self.proxy = (proxy or "").strip()
        if client_override is not None:
            self.client = client_override
            self.api_key = (client_override.api_key or "").strip()
        else:
            self.api_key = (api_key or "").strip()
            self.client = GeminiClient(
                api_key=self.api_key,
                model=self.model,
                proxy=self.proxy,
                enable_search=True,
            )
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
        return bool(self.api_key)

    def _parse_items(
        self,
        resp: LLMResponse,
        default_bucket: str = "shared",
        limit: int = 6,
    ) -> list[dict[str, str]]:
        try:
            parsed = extract_json_object(resp.text)
        except Exception as exc:
            logger.warning("GeminiSearchClient JSON parse failed: %s", _format_exc(exc))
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
                    "site": site or domain or "Google检索",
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
            f"当前日期：{today_str}。请使用 Google Search 检索主题：`{query}`。\n"
            f"{window_clause}，严格过滤软文和资金流复读机，"
            f"返回最多 {count} 条硬事实 JSON。"
        )
        try:
            resp = await self.client.generate(
                system_prompt=_GEMINI_SEARCH_SYSTEM,
                user_prompt=user_prompt,
                temperature=0.15,
                use_google_search=True,
                json_mode=False,
                timeout=timeout,
            )
            parsed = self._parse_items(resp, default_bucket="shared", limit=count)
            if parsed and resp.web_search_requests == 0:
                resp.web_search_requests = 1
            self.collected_responses.append(resp)
            return parsed
        except Exception as exc:
            logger.warning("Gemini search failed for %r: %s", query, _format_exc(exc))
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
        """Run 3 parallel Google Search grounded calls (Catalysts/e-Interactive, Dedicated Bear Risk Digging, Industry/Global Chain)."""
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

        p_bull = (
            f"当前日期：{today_str}。检索标的：{stock_name}（A股代码 {code}，行业参考：{ind_str}）。{focus_note}{known_block}\n\n"
            "你的专职视角：【公司催化、互动平台与自由深挖】。\n"
            "请结合上方已知底牌，先自主判断当前最影响该公司估值的核心催化主线，通过 Google Search 自由多轮检索并顺藤摸瓜核查：\n"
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
            "请结合该公司核心业务与题材，自主锁定最直接左右其基本面与市场情绪的 1~2 个细分行业高频核心变量，通过 Google Search（含英文/海外权威财经源）深挖：\n"
            "- 核心产品/原材料/运价等现货高频报价变动、行业招投标/展会大单/库存周期拐点；\n"
            "- 部委最新政策、海外龙头同行最新财报指引或全球供应链突发变动。\n"
            "严禁收录盘面涨跌复盘、ETF 软文与泛泛的券商观感，返回最多 4 条最硬事实 JSON。"
        )

        specs = [
            ("催化/互动与自由深挖", "bull", 5, p_bull),
            ("反共识负面与暗雷深挖", "bear", 4, p_bear),
            ("行业景气与海外产业链", "shared", 4, p_ind),
        ]
        results = await asyncio.gather(
            *(
                self.client.generate(
                    system_prompt=_GEMINI_SEARCH_SYSTEM,
                    user_prompt=up,
                    temperature=0.2,
                    use_google_search=True,
                    json_mode=False,
                    timeout=timeout,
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
                logs.append(f"[{dim_label}] Gemini Search 异常: {_format_exc(res)[:80]}")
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
            logs.append(f"[{dim_label}] Gemini Search({self.model}) → 提炼{len(parsed_items)}条(溯源{len(res.grounding_sources)}站)")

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
        """Run 1 dedicated parallel Gemini Google Search call per Judge R1 dispute query (up to 3 parallel calls)."""
        self.last_r2_grounding_sources = []
        active_queries = list(queries or [])[:3]
        if not self.enabled or not active_queries:
            return {"items": [], "grounding_sources": [], "responses": [], "logs": [], "calls": 0}
        today_str = datetime.now().strftime("%Y-%m-%d")

        def _build_q_prompt(lbl: str, q_str: str) -> str:
            return (
                f"当前日期：{today_str}。标的：{stock_name}（A股代码 {code}）。\n"
                f"【裁判一审单一核心争议专项核查】\n"
                f"待查证问题：[{lbl}] {q_str}\n"
                "请你把全部搜索精力聚焦在这一项核心争议上，通过 Google Search 自主延展多轮中英文关键词"
                "（优先查证交易所公告、上证e互动/深交所互动易、主流财经深度报道或海外产业链数据），给出最硬的客观核查事实。\n"
                "严守反软文底线，返回最多 3 条最直接解答该争议的硬事实 JSON（无确凿证据则返回 []；bucket 一律标为 'shared'）。"
            )

        results = await asyncio.gather(
            *(
                self.client.generate(
                    system_prompt=_GEMINI_SEARCH_SYSTEM,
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
                logs.append(f"[{lbl}] Gemini Search 异常: {_format_exc(res)[:80]}")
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
            logs.append(f"[{lbl}] Gemini Search({self.model}) `{q_str[:28]}` → 提炼{len(items)}条(溯源{len(res.grounding_sources)}站)")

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
        """Verify Gemini Google Search grounding connectivity quickly."""
        if not self.enabled:
            return {"ok": False, "model": self.model, "message": "未配置 Gemini Search API Key"}
        try:
            resp = await self.client.generate(
                system_prompt="简短核验",
                user_prompt="请使用 Google Search 确认上证综合指数的代码，仅回复：000001",
                temperature=0.0,
                use_google_search=True,
                json_mode=False,
                timeout=timeout,
                thinking_budget=256,
            )
            return {
                "ok": True,
                "model": self.model,
                "message": f"Gemini Search ({self.model}) 正常（溯源 {len(resp.grounding_sources)} 站）",
            }
        except Exception as exc:
            msg = str(exc)
            if "(429)" in msg or "RESOURCE_EXHAUSTED" in msg:
                msg = f"Gemini Search 模型（{self.model}）配额不足 (429)：{msg}"
            return {"ok": False, "model": self.model, "message": msg}


def build_clients_from_settings(
    settings: dict[str, str],
    cloud_transport: Any = None,
) -> tuple[
    GeminiClient | OpenAICompatReasoningClient,
    GeminiClient | DeepSeekClient,
    GeminiSearchClient | BochaSearchClient | TavilySearchClient | SerperSearchClient,
]:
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

    search_provider = (settings.get("search_provider") or "gemini_search").strip().lower()
    if search_provider == "gemini_search":
        search_api_key = (
            (settings.get("search_gemini_api_key") or "").strip()
            or (settings.get("cleaning_gemini_api_key") or "").strip()
            or (settings.get("gemini_api_key") or "").strip()
        )
        search_model = (
            (settings.get("search_gemini_model") or "").strip()
            or (settings.get("cleaning_gemini_model") or "").strip()
            or "gemini-4-neon"
        )
        search_client: GeminiSearchClient | BochaSearchClient | TavilySearchClient | SerperSearchClient = GeminiSearchClient(
            api_key=search_api_key,
            model=search_model,
            proxy=settings.get("gemini_proxy", ""),
        )
    elif search_provider == "tavily":
        search_client = TavilySearchClient(api_key=settings.get("search_api_key", ""))
    elif search_provider == "serper":
        search_client = SerperSearchClient(api_key=settings.get("search_api_key", ""))
    else:
        search_client = BochaSearchClient(api_key=settings.get("bocha_api_key", ""))

    return reasoning_client, cleaning_client, search_client
