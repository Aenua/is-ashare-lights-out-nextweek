"""FastAPI local backend for 《大A下周关灯吗？》 desktop client (Full Stages 1-4)."""

from __future__ import annotations

import asyncio
import base64
from contextvars import ContextVar
import json
import os
import platform
import re
import secrets
import threading
import time
from datetime import date
from pathlib import Path
from typing import Any, AsyncIterator

from urllib.parse import quote

import httpx
from fastapi import FastAPI, HTTPException, Query, Request, Response
from fastapi.responses import FileResponse, JSONResponse, PlainTextResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

from src.config import (
    DEFAULT_SETTINGS,
    PROVIDER_BY_ID,
    PROVIDER_CATALOG,
    SECRET_SETTING_KEYS,
    STATIC_DIR,
    UNRECOMMENDED_MODELS_WARNING,
    resolve_active_provider_id,
    resolve_stress_tester_provider_id,
    sanitize_settings_for_client,
)
from src.data.kline import enrich_bars_turnover, fetch_intraday_async, fetch_tx_kline_async
from src.data.market_intel import (
    build_stock_evidence_packet,
    fetch_stock_announcements,
    fetch_stock_news,
)
from src.data.quotes import fetch_tencent_quotes, search_a_share_stocks
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, now_iso
from src.debate.exporter import render_prediction_markdown, render_run_log_markdown
from src.debate.engine import (
    append_debate_run_log,
    create_debate_run,
    finish_debate_run,
    get_debate_run,
    get_prediction_detail,
    list_debate_runs,
    list_predictions,
    run_weekly_debate,
)
from src.llm.clients import (
    GeminiSearchClient,
    build_clients_from_settings,
    build_stress_tester_client_from_settings,
)
from src.llm.pricing import aggregate_usage_summaries
from src.portfolio import FeeConfig, compute_position, estimate_a_share_fee
from src.portfolio_sync import (
    apply_cloud_deliberation_changes,
    apply_cloud_portfolio_snapshot,
    clear_local_personal_portfolio,
    collect_memory_delete_tombstone,
    collect_prediction_delete_tombstones,
    collect_symbol_deliberation_tombstones,
    export_local_deliberation_upserts,
    export_local_portfolio_snapshot,
    export_single_memory_upsert,
    pull_cloud_deliberations_if_updated_sync,
    pull_cloud_portfolio_if_updated_async,
    pull_cloud_portfolio_if_updated_sync,
    push_local_deliberations_to_cloud_async,
    push_local_deliberations_to_cloud_sync,
    push_local_portfolio_to_cloud_sync,
    sync_portfolio_on_login_async,
)
from src.tracking.midweek import run_midweek_light_check, run_midweek_revision
from src.tracking.review import get_review_scoreboard, run_weekly_review


class WatchlistCreateRequest(BaseModel):
    symbol: str = Field(..., description="6位 A 股代码，如 600519")
    name: str = Field(default="", description="股票名称，留空则自动联网获取")
    industry: str = Field(default="")
    note: str = Field(default="")
    initial_shares: float = Field(default=0, ge=0, description="期初持仓股数")
    initial_cost: float = Field(default=0, ge=0, description="期初持仓成本价")
    initial_date: str = Field(default="", description="期初日期 YYYY-MM-DD")


class WatchlistUpdateRequest(BaseModel):
    name: str | None = None
    industry: str | None = None
    note: str | None = None


class WatchlistReorderRequest(BaseModel):
    symbols: list[str] = Field(default_factory=list, description="按新顺序排列的 A 股代码列表")


class TradeCreateRequest(BaseModel):
    symbol: str
    trade_type: str = Field(..., pattern="^(INIT|BUY|SELL|DIVIDEND|BONUS)$")
    trade_date: str = Field(default="")
    shares: float = Field(default=0, ge=0)
    price: float = Field(default=0, ge=0)
    amount: float | None = Field(default=None, ge=0)
    fee: float | None = Field(default=None, ge=0)
    note: str = Field(default="")


class SettingsUpdateRequest(BaseModel):
    values: dict[str, Any]
    verify_provider_id: str | None = None


class DebateStartRequest(BaseModel):
    symbol: str
    custom_focus: str = Field(default="")
    week_label: str = Field(default="")


class MidweekActionRequest(BaseModel):
    user_note: str = Field(default="")
    check_id: int | None = None


class ReviewRunRequest(BaseModel):
    actual_open: float | None = None
    actual_close: float | None = None
    actual_high: float | None = None
    actual_low: float | None = None
    actual_pct: float | None = None


class MemoryToggleRequest(BaseModel):
    active: bool


class PromptsUpdateRequest(BaseModel):
    overrides: dict[str, str] = Field(default_factory=dict)


class PromptResetRequest(BaseModel):
    key: str | None = None


class CloudAuthRequest(BaseModel):
    email: str
    password: str
    cloud_base_url: str | None = None
    client_meta: dict[str, Any] | None = None


class CloudLogoutRequest(BaseModel):
    keep_local_data: bool = False


LO_WEB_TOKEN_COOKIE = "lo_cloud_token"
LO_WEB_GUEST_COOKIE = "lo_guest_sid"
_GUEST_SID_RE = re.compile(r"^[a-f0-9]{24,64}$")


def _get_fee_config(settings: dict[str, str]) -> FeeConfig:
    def _flt(k: str, fallback: float) -> float:
        try:
            return float(settings.get(k, fallback))
        except (TypeError, ValueError):
            return fallback

    return FeeConfig(
        commission_rate=_flt("default_commission_rate", 0.00025),
        min_commission=_flt("min_commission", 5.0),
        stamp_duty_rate=_flt("stamp_duty_rate", 0.0005),
        transfer_fee_rate=_flt("transfer_fee_rate", 0.00001),
    )


def create_app(
    db_path: Path | None = None,
    enable_live_quotes: bool = True,
    multi_user_web: bool | None = None,
) -> FastAPI:
    app = FastAPI(title="大A下周关灯吗？", version="1.0.0")
    is_multi_user_web = (
        bool(multi_user_web)
        if multi_user_web is not None
        else (os.getenv("LIGHTS_OUT_MULTI_USER_WEB", "").strip().lower() in {"1", "true", "yes"})
    )
    public_db = Database(db_path=db_path)
    app.state.db = public_db
    app.state.multi_user_web = is_multi_user_web
    app.state.enable_live_quotes = enable_live_quotes
    active_debate_tasks: dict[Any, asyncio.Task[None]] = {}
    app.state.active_debate_tasks = active_debate_tasks

    _session_db_var: ContextVar[Database | None] = ContextVar("lo_session_db", default=None)
    _session_guest_ro_var: ContextVar[bool] = ContextVar("lo_session_guest_ro", default=False)
    _db_pool_lock = threading.Lock()
    _user_dbs: dict[int, Database] = {}
    _guest_dbs: dict[str, Database] = {}
    _token_session_cache: dict[str, tuple[float, dict[str, Any]]] = {}

    def _get_user_db(user_id: int) -> Database:
        uid = int(user_id)
        with _db_pool_lock:
            cached = _user_dbs.get(uid)
            if cached is not None:
                return cached
            u_path = public_db.db_path.parent / "users" / f"user_{uid}.db"
            inst = Database(db_path=u_path)
            _user_dbs[uid] = inst
            return inst

    def _guest_db_path(guest_sid: str) -> Path:
        return public_db.db_path.parent / "guests" / f"guest_{guest_sid}.db"

    def _get_guest_db(guest_sid: str) -> Database:
        with _db_pool_lock:
            cached = _guest_dbs.get(guest_sid)
            if cached is not None:
                return cached
            inst = Database(db_path=_guest_db_path(guest_sid))
            _guest_dbs[guest_sid] = inst
            return inst

    def _cur_db() -> Database:
        return _session_db_var.get() or public_db

    def _is_guest_ro() -> bool:
        return bool(is_multi_user_web and _session_guest_ro_var.get())

    def _require_writable_db() -> Database:
        if _is_guest_ro():
            raise HTTPException(
                status_code=401,
                detail="请先注册或登录账号，自选股与持仓将自动绑定您的账户",
                headers={"X-Auth-Required": "cloud_account"},
            )
        return _cur_db()

    class _SessionDbProxy:
        """Delegates `db.*` calls dynamically to the request's isolated `Database` instance."""

        @property
        def db_path(self) -> Path:
            return _cur_db().db_path

        def connect(self):
            return _cur_db().connect()

        def get_all_settings(self) -> dict[str, str]:
            return _cur_db().get_all_settings()

        def update_settings(self, updates: dict[str, str]) -> dict[str, str]:
            return _cur_db().update_settings(updates)

        def record_usage_event(self, **kwargs: Any) -> int:
            return _cur_db().record_usage_event(**kwargs)

        def sync_unlogged_predictions_to_usage_events(self) -> int:
            return _cur_db().sync_unlogged_predictions_to_usage_events()

    db: Any = _SessionDbProxy()

    # Clean up any orphaned RUNNING debate_runs left behind by a prior hard crash or service restart
    with public_db.connect() as conn:
        conn.execute(
            """
            UPDATE debate_runs
            SET status = 'FAILED',
                error_message = COALESCE(NULLIF(error_message, ''), '服务重启，前序未完成推演已中止'),
                finished_at = COALESCE(finished_at, ?)
            WHERE status = 'RUNNING'
            """,
            (now_iso(),),
        )

    if STATIC_DIR.exists():
        app.mount("/static", StaticFiles(directory=str(STATIC_DIR)), name="static")

    @app.middleware("http")
    async def no_cache_and_session_middleware(request: Request, call_next):
        target_db: Database = public_db
        guest_ro = False
        clear_stale_token_cookie = False

        if is_multi_user_web and request.url.path.startswith("/api/") and request.url.path != "/api/health":
            tok = (request.cookies.get(LO_WEB_TOKEN_COOKIE) or "").strip()
            if not tok:
                auth_hdr = (request.headers.get("Authorization") or "").strip()
                if auth_hdr.lower().startswith("bearer "):
                    tok = auth_hdr[7:].strip()

            authed_user: dict[str, Any] | None = None
            if tok:
                now_m = time.monotonic()
                cached_entry = _token_session_cache.get(tok)
                if cached_entry and cached_entry[0] > now_m:
                    authed_user = cached_entry[1]
                else:
                    default_base = (
                        os.getenv("CLOUD_BASE_URL")
                        or public_db.get_all_settings().get("cloud_base_url")
                        or "https://stop-dreaming.com/lights-pay"
                    ).strip().rstrip("/")
                    try:
                        me_data = await _cloud_http_request("GET", "/v1/auth/me", base_url=default_base, token=tok)
                        u_obj = me_data.get("user")
                        if isinstance(u_obj, dict) and u_obj.get("id"):
                            authed_user = u_obj
                            _token_session_cache[tok] = (now_m + 90.0, u_obj)
                    except HTTPException as exc:
                        if exc.status_code == 401:
                            _token_session_cache.pop(tok, None)
                            clear_stale_token_cookie = True

            if authed_user and authed_user.get("id"):
                uid = int(authed_user["id"])
                target_db = _get_user_db(uid)
                u_settings = target_db.get_all_settings()
                u_email = str(authed_user.get("email") or "")
                u_bal = str(int(authed_user.get("balance_credits") or 0))
                if (
                    u_settings.get("cloud_auth_token") != tok
                    or u_settings.get("cloud_user_id") != str(uid)
                    or u_settings.get("cloud_user_email") != u_email
                ):
                    target_db.update_settings(
                        {
                            "cloud_auth_token": tok,
                            "cloud_user_id": str(uid),
                            "last_bound_user_id": str(uid),
                            "cloud_user_email": u_email,
                            "cloud_balance_credits": u_bal,
                        }
                    )
                guest_ro = False
            else:
                guest_sid = (request.cookies.get(LO_WEB_GUEST_COOKIE) or "").strip()
                if _GUEST_SID_RE.match(guest_sid) and _guest_db_path(guest_sid).is_file():
                    target_db = _get_guest_db(guest_sid)
                    guest_ro = False
                else:
                    target_db = public_db
                    guest_ro = True

        tok_db = _session_db_var.set(target_db)
        tok_ro = _session_guest_ro_var.set(guest_ro)
        try:
            response = await call_next(request)
        finally:
            _session_db_var.reset(tok_db)
            _session_guest_ro_var.reset(tok_ro)

        if clear_stale_token_cookie:
            response.delete_cookie(LO_WEB_TOKEN_COOKIE, path="/")
        if (
            request.url.path == "/"
            or request.url.path.startswith("/static/")
            or (is_multi_user_web and request.url.path.startswith("/api/"))
        ):
            response.headers["Cache-Control"] = "no-store, no-cache, must-revalidate, max-age=0"
            response.headers["Pragma"] = "no-cache"
        return response

    @app.get("/")
    def serve_index() -> FileResponse:
        index_file = STATIC_DIR / "index.html"
        if not index_file.exists():
            raise HTTPException(status_code=404, detail="前端页面尚未初始化")
        return FileResponse(str(index_file))

    @app.get("/api/health")
    def health() -> dict[str, Any]:
        return {
            "status": "ok",
            "app": "is-ashare-lights-out-nextweek",
            "version": "1.0.0",
            "time": now_iso(),
        }

    # ---------- Market & Search ----------

    @app.get("/api/market/indices")
    def market_indices() -> dict[str, Any]:
        index_specs = [
            ("sh000001", "上证", "CN"),
            ("sh000300", "沪深300", "CN"),
            ("sz399001", "深成指", "CN"),
            ("sz399006", "创业板", "CN"),
            ("usDJI", "道指", "US"),
            ("usIXIC", "纳指", "US"),
            ("hkHSI", "恒生", "HK"),
            ("hkHSTECH", "恒生科技", "HK"),
        ]
        if not app.state.enable_live_quotes:
            return {"indices": []}
        codes = [c for c, _, _ in index_specs]
        quotes = fetch_tencent_quotes(codes)
        items = []
        for code, short_name, region in index_specs:
            q = quotes.get(code)
            if q:
                items.append({**q, "short_name": short_name, "region": region})
        return {"indices": items}

    @app.get("/api/market/data-health")
    async def market_data_health(fresh: bool = Query(default=False)) -> dict[str, Any]:
        """Lightweight primary + backup upstream data-source health probe."""
        if not app.state.enable_live_quotes:
            return {
                "status": "ok",
                "fallback_active": False,
                "fallback_note": "",
                "checked_at": now_iso(),
                "degraded_modules": [],
                "message": "",
                "checks": [],
            }

        cache_key = "market_data_health"
        if not fresh:
            cached = _mem_get(cache_key)
            if cached is not None:
                return cached

        import httpx
        from src.data.market_intel import EM_HEADERS

        async def _probe_flow_and_breadth() -> dict[str, Any]:
            # Probe CLS stock fund-flow primary + Eastmoney sector push2 concurrently
            cls_ff_ok = False
            em_board_ok = False
            last_err = ""

            async def _check_cls_ff() -> bool:
                try:
                    async with httpx.AsyncClient(timeout=4.5, trust_env=False) as client:
                        r = await client.get(
                            "https://x-quote.cls.cn/quote/stock/fundflow",
                            params={"secu_code": "sh600519", "app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                            headers={"User-Agent": EM_HEADERS["User-Agent"], "Referer": "https://www.cls.cn/"},
                        )
                        return r.status_code == 200 and isinstance((r.json() or {}).get("data"), dict)
                except Exception:
                    return False

            async def _check_em_board() -> tuple[bool, str]:
                err = ""
                for u in (
                    "https://push2.eastmoney.com/api/qt/stock/get?fltt=2&invt=2&secid=90.BK0815&fields=f57,f170",
                    "https://push2delay.eastmoney.com/api/qt/stock/get?fltt=2&invt=2&secid=90.BK0815&fields=f57,f170",
                ):
                    try:
                        async with httpx.AsyncClient(timeout=4.5, trust_env=False, follow_redirects=True, headers=EM_HEADERS) as client:
                            resp = await client.get(u)
                            if resp.status_code == 200 and (resp.json().get("data") is not None):
                                return True, ""
                            err = f"HTTP {resp.status_code}"
                    except Exception as exc:
                        err = type(exc).__name__
                return False, err

            cls_ff_ok, (em_board_ok, last_err) = await asyncio.gather(_check_cls_ff(), _check_em_board())
            if cls_ff_ok and em_board_ok:
                return {
                    "id": "flow_breadth",
                    "name": "资金流与板块广度",
                    "impact": "个股资金流、板块资金流、两市广度、昨日涨停情绪",
                    "ok": True,
                    "mode": "ok",
                    "detail": "财联社个股零和资金流主源与东财板块源正常",
                }

            # Check sector & breadth failover (CLS emotion + Sina sector MoneyFlow)
            cls_ok = False
            sina_ok = False
            try:
                async with httpx.AsyncClient(timeout=4.5, trust_env=False) as client:
                    r_cls, r_sina = await asyncio.gather(
                        client.get(
                            "https://x-quote.cls.cn/v2/quote/a/stock/emotion",
                            params={"app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                            headers={"User-Agent": EM_HEADERS["User-Agent"], "Referer": "https://www.cls.cn/"},
                        ),
                        client.get(
                            "https://vip.stock.finance.sina.com.cn/quotes_service/api/json_v2.php/MoneyFlow.ssl_bkzj_bk",
                            params={"page": "1", "num": "3", "sort": "netamount", "asc": "0", "fenlei": "0"},
                            headers={"User-Agent": EM_HEADERS["User-Agent"], "Referer": "https://finance.sina.com.cn/"},
                        ),
                        return_exceptions=True,
                    )
                    if not isinstance(r_cls, Exception) and r_cls.status_code == 200 and (r_cls.json().get("data") is not None):
                        cls_ok = True
                    if not isinstance(r_sina, Exception) and r_sina.status_code == 200 and isinstance(r_sina.json(), list):
                        sina_ok = True
            except Exception:
                pass

            if cls_ff_ok and cls_ok and sina_ok:
                return {
                    "id": "flow_breadth",
                    "name": "资金流与板块广度",
                    "impact": "个股资金流、板块资金流、两市广度、昨日涨停情绪",
                    "ok": True,
                    "mode": "fallback",
                    "detail": f"财联社个股资金流主源正常；东财板块源维护({last_err})，板块与广度已自动切换备用源",
                }
            if (not cls_ff_ok) and em_board_ok:
                return {
                    "id": "flow_breadth",
                    "name": "资金流与板块广度",
                    "impact": "个股资金流、板块资金流、两市广度、昨日涨停情绪",
                    "ok": True,
                    "mode": "fallback",
                    "detail": "财联社个股资金流波动，已自动切换东财同口径零和备源",
                }
            return {
                "id": "flow_breadth",
                "name": "资金流与板块广度",
                "impact": "个股资金流、板块资金流、两市广度、昨日涨停情绪",
                "ok": False,
                "mode": "failed",
                "detail": f"主备源均暂不可用({last_err or '连接异常'})",
            }

        async def _probe_em_datacenter() -> dict[str, Any]:
            url = "https://datacenter-web.eastmoney.com/api/data/v1/get"
            params = {
                "reportName": "RPT_DMSK_FN_BALANCE",
                "columns": "SECURITY_CODE",
                "pageSize": "1",
                "pageNumber": "1",
            }
            try:
                async with httpx.AsyncClient(timeout=4.5, trust_env=False, headers=EM_HEADERS) as client:
                    resp = await client.get(url, params=params)
                    ok = resp.status_code == 200 and bool((resp.json().get("result") or {}).get("data"))
                    return {
                        "id": "em_datacenter",
                        "name": "财报与估值数据",
                        "impact": "财报指标、合同负债、股东户数、大宗交易、两融",
                        "ok": ok,
                        "mode": "ok" if ok else "failed",
                        "detail": "正常" if ok else f"HTTP {resp.status_code}",
                    }
            except Exception as exc:
                return {
                    "id": "em_datacenter",
                    "name": "财报与估值数据",
                    "impact": "财报指标、合同负债、股东户数、大宗交易、两融",
                    "ok": False,
                    "mode": "failed",
                    "detail": type(exc).__name__,
                }

        async def _probe_tencent() -> dict[str, Any]:
            try:
                quotes = await asyncio.to_thread(fetch_tencent_quotes, ["sh000001"], 4.5)
                ok = bool(quotes.get("sh000001"))
                return {
                    "id": "tencent",
                    "name": "行情与 K 线数据",
                    "impact": "实时股价、日/周/月 K 线、技术指标、筹码分布",
                    "ok": ok,
                    "mode": "ok" if ok else "failed",
                    "detail": "正常" if ok else "返回为空",
                }
            except Exception as exc:
                return {
                    "id": "tencent",
                    "name": "行情与 K 线数据",
                    "impact": "实时股价、日/周/月 K 线、技术指标、筹码分布",
                    "ok": False,
                    "mode": "failed",
                    "detail": type(exc).__name__,
                }

        checks = list(await asyncio.gather(_probe_flow_and_breadth(), _probe_em_datacenter(), _probe_tencent()))
        failed = [c for c in checks if not c["ok"]]
        fallbacks = [c for c in checks if c.get("mode") == "fallback"]
        degraded_modules = [f"{c['name']}（{c['detail']}）" for c in failed]
        fallback_note = "；".join(c["detail"] for c in fallbacks)
        if failed:
            names = "、".join(c["name"] for c in failed)
            msg = f"{names} 暂不可用，继续推演将缺失对应维度数据。"
        else:
            msg = ""

        payload = {
            "status": "degraded" if failed else "ok",
            "fallback_active": len(fallbacks) > 0,
            "fallback_note": fallback_note,
            "checked_at": now_iso(),
            "degraded_modules": degraded_modules,
            "message": msg,
            "checks": checks,
        }
        _mem_set(cache_key, payload, ttl_sec=45.0)
        return payload

    @app.get("/api/stocks/search")
    def stock_search(q: str = Query(..., min_length=1)) -> dict[str, Any]:
        if not app.state.enable_live_quotes:
            return {"items": []}
        return {"items": search_a_share_stocks(q)}

    _mem_cache: dict[str, tuple[float, dict[str, Any]]] = {}

    def _mem_get(key: str) -> dict[str, Any] | None:
        hit = _mem_cache.get(key)
        if not hit:
            return None
        expires_at, val = hit
        if time.monotonic() >= expires_at:
            _mem_cache.pop(key, None)
            return None
        return val

    def _mem_set(key: str, val: dict[str, Any], ttl_sec: float) -> None:
        if len(_mem_cache) > 256:
            now_m = time.monotonic()
            for k in [k for k, (exp, _) in _mem_cache.items() if exp <= now_m]:
                _mem_cache.pop(k, None)
        _mem_cache[key] = (time.monotonic() + ttl_sec, val)

    @app.get("/api/stocks/{symbol}/overview")
    async def stock_overview(
        symbol: str,
        count: int = Query(default=260, ge=20, le=1500),
        period: str = Query(default="day"),
        adjust: str = Query(default="qfq"),
        fresh: bool = Query(default=False),
    ) -> dict[str, Any]:
        """Fast overview payload for the detail pane: quote, K-line bars, news & announcements."""
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        if period not in {"day", "week", "month"}:
            raise HTTPException(status_code=400, detail="period 仅支持 day / week / month")
        if adjust not in {"qfq", "hfq", "none"}:
            raise HTTPException(status_code=400, detail="adjust 仅支持 qfq / hfq / none")

        with db.connect() as conn:
            row = conn.execute("SELECT * FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
        stock_name = row["name"] if row else ""

        if not app.state.enable_live_quotes:
            return {
                "symbol": norm.code,
                "market": norm.market,
                "name": stock_name or norm.code,
                "quote": None,
                "period": period,
                "adjust": adjust,
                "source": "tencent_kline",
                "as_of": None,
                "bars": [],
                "news": [],
                "announcements": [],
            }

        cache_key = f"ov:{norm.code}:{period}:{adjust}:{count}"
        if not fresh:
            cached = _mem_get(cache_key)
            if cached is not None:
                return cached

        # Run all 4 external fetches truly concurrently (avoid serial wait on quote!)
        quotes, kline_res, news_res, ann_res = await asyncio.gather(
            asyncio.to_thread(fetch_tencent_quotes, [norm.tx_code], 6.0),
            fetch_tx_kline_async(norm.tx_code, period=period, count=count, adjust=adjust),
            fetch_stock_news(norm.code, stock_name or norm.code, limit=6),
            fetch_stock_announcements(norm.code, limit=6),
        )
        quote = quotes.get(norm.code)
        resolved_name = stock_name or (quote.get("name") if quote else "") or norm.code
        bars = kline_res.get("bars") or []
        if quote:
            enrich_bars_turnover(bars, quote.get("circ_mv_yi"), quote.get("price"))
        high_52w = max((b["high"] for b in bars[-250:]), default=None) if bars else None
        low_52w = min((b["low"] for b in bars[-250:]), default=None) if bars else None

        result = {
            "symbol": norm.code,
            "market": norm.market,
            "name": resolved_name,
            "quote": quote,
            "high_52w": high_52w,
            "low_52w": low_52w,
            "period": period,
            "adjust": adjust,
            "source": kline_res.get("source", "tencent_kline"),
            "as_of": kline_res.get("as_of"),
            "bars": bars,
            "news": news_res.get("items") or [],
            "announcements": ann_res.get("items") or [],
        }
        _mem_set(cache_key, result, ttl_sec=120.0)
        return result

    @app.get("/api/stocks/{symbol}/kline")
    async def stock_kline(
        symbol: str,
        period: str = Query(default="day"),
        adjust: str = Query(default="qfq"),
        count: int = Query(default=1200, ge=20, le=1500),
        fresh: bool = Query(default=False),
    ) -> dict[str, Any]:
        """Dedicated K-line endpoint supporting day/week/month and qfq/hfq/none."""
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        if period not in {"day", "week", "month"}:
            raise HTTPException(status_code=400, detail="period 仅支持 day / week / month")
        if adjust not in {"qfq", "hfq", "none"}:
            raise HTTPException(status_code=400, detail="adjust 仅支持 qfq / hfq / none")

        if not app.state.enable_live_quotes:
            return {
                "symbol": norm.code,
                "period": period,
                "adjust": adjust,
                "source": "tencent_kline",
                "as_of": None,
                "bars": [],
            }

        cache_key = f"kl:{norm.code}:{period}:{adjust}:{count}"
        if not fresh:
            cached = _mem_get(cache_key)
            if cached is not None:
                return cached

        res = await fetch_tx_kline_async(norm.tx_code, period=period, count=count, adjust=adjust)
        bars = res.get("bars") or []
        if bars and any(b.get("turnover_pct") is None for b in bars):
            quotes = await asyncio.to_thread(fetch_tencent_quotes, [norm.tx_code], 5.0)
            q = quotes.get(norm.code)
            if q:
                enrich_bars_turnover(bars, q.get("circ_mv_yi"), q.get("price"))
        result = {
            "symbol": norm.code,
            "period": period,
            "adjust": adjust,
            "source": res.get("source", "tencent_kline"),
            "as_of": res.get("as_of"),
            "status": res.get("status", "ok"),
            "error": res.get("error"),
            "bars": bars,
        }
        if bars:
            _mem_set(cache_key, result, ttl_sec=120.0)
        return result

    def _build_local_stock_bundle(sym_code: str, target_db: Database | None = None) -> dict[str, Any]:
        eff_db = target_db or _cur_db()
        preds = list_predictions(eff_db, symbol=sym_code, limit=30)
        sb = get_review_scoreboard(eff_db, symbol=sym_code)
        runs = [] if _is_guest_ro() else list_debate_runs(eff_db, symbol=sym_code, limit=10)
        return {
            "predictions": preds,
            "scoreboard": sb,
            "runs": runs,
        }

    @app.get("/api/stocks/{symbol}/local-bundle")
    def stock_local_bundle(symbol: str) -> dict[str, Any]:
        """Single-roundtrip local SQLite bundle (predictions + scoreboard + runs) for instant stock switching."""
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        if not _is_guest_ro():
            pull_cloud_deliberations_if_updated_sync(
                _cur_db(),
                min_interval_sec=2.5,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
        return {"symbol": norm.code, **_build_local_stock_bundle(norm.code)}

    @app.get("/api/stocks/{symbol}/quote")
    def stock_live_quote(symbol: str) -> dict[str, Any]:
        """Lightweight Level-1 real-time snapshot for 3-second trading-hours chart ticking."""
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        if not app.state.enable_live_quotes:
            return {"symbol": norm.code, "quote": None, "as_of": now_iso()}
        quotes = fetch_tencent_quotes([norm.code])
        return {"symbol": norm.code, "quote": quotes.get(norm.code), "as_of": now_iso()}

    @app.get("/api/stocks/{symbol}/intraday")
    async def stock_intraday(
        symbol: str,
        days: int = Query(default=30, ge=1, le=30),
        fresh: bool = Query(default=False),
    ) -> dict[str, Any]:
        """Fetch hybrid intraday trend data (recent 5d at 1-min + up to 30d at 5-min)."""
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        if not app.state.enable_live_quotes:
            return {
                "symbol": norm.code,
                "days": 0,
                "dates": [],
                "dates_1m": [],
                "pre_close": None,
                "points": [],
                "points_1m": [],
                "points_5m": [],
                "source": "intraday",
                "as_of": None,
                "status": "ok",
            }

        cache_key = f"id:{norm.code}:{days}"
        if not fresh:
            cached = _mem_get(cache_key)
            if cached is not None:
                return cached

        res = await fetch_intraday_async(norm.tx_code, days=days)
        result = {
            "symbol": norm.code,
            "days": res.get("days", 0),
            "dates": res.get("dates") or [],
            "dates_1m": res.get("dates_1m") or [],
            "pre_close": res.get("pre_close"),
            "points": res.get("points") or [],
            "points_1m": res.get("points_1m") or [],
            "points_5m": res.get("points_5m") or [],
            "source": res.get("source", "intraday"),
            "as_of": res.get("as_of"),
            "status": res.get("status", "ok"),
            "error": res.get("error"),
        }
        if result["points_1m"] or result["points_5m"] or result["points"]:
            _mem_set(cache_key, result, ttl_sec=25.0)
        return result

    @app.get("/api/data/packet/{symbol}")
    async def preview_evidence_packet(symbol: str, fresh: bool = False) -> dict[str, Any]:
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        with db.connect() as conn:
            row = conn.execute("SELECT name FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
        name = row["name"] if row else ""
        return await build_stock_evidence_packet(norm.code, stock_name=name, db=db, use_cache=not fresh)

    # ---------- Watchlist & Portfolio ----------

    @app.get("/api/watchlist")
    def list_watchlist(refresh_quotes: bool = True) -> dict[str, Any]:
        cur_db = _cur_db()
        guest_ro = _is_guest_ro()
        if not guest_ro:
            pull_cloud_portfolio_if_updated_sync(
                cur_db,
                min_interval_sec=2.0 if refresh_quotes else 10.0,
                transport=getattr(app.state, "cloud_http_transport", None),
            )

        with cur_db.connect() as conn:
            stocks = conn.execute(
                "SELECT * FROM watchlist ORDER BY sort_order ASC, id ASC"
            ).fetchall()
            all_trades = (
                []
                if guest_ro
                else conn.execute(
                    "SELECT * FROM trades ORDER BY trade_date ASC, id ASC"
                ).fetchall()
            )
            latest_preds = conn.execute(
                """
                SELECT p.id, p.symbol, p.week_label, p.version, p.lights_rating,
                       p.expected_direction, p.expected_low_pct, p.expected_high_pct,
                       p.confidence, p.created_at
                FROM predictions p
                INNER JOIN (
                    SELECT symbol, MAX(id) AS max_id FROM predictions GROUP BY symbol
                ) latest ON p.id = latest.max_id
                """
            ).fetchall()

        trades_by_symbol: dict[str, list[dict[str, Any]]] = {}
        for row in all_trades:
            trades_by_symbol.setdefault(row["symbol"], []).append(dict(row))

        pred_by_symbol = {row["symbol"]: dict(row) for row in latest_preds}

        symbols = [row["symbol"] for row in stocks]
        quotes = (
            fetch_tencent_quotes(symbols)
            if (refresh_quotes and app.state.enable_live_quotes and symbols)
            else {}
        )

        items: list[dict[str, Any]] = []
        total_market_value = 0.0
        total_cost_basis = 0.0
        total_unrealized_pnl = 0.0
        total_realized_pnl = 0.0
        total_day_pnl = 0.0

        for row in stocks:
            sym = row["symbol"]
            quote = quotes.get(sym)
            last_price = quote.get("price") if quote else None
            stock_name = row["name"] or (quote.get("name") if quote else "")
            if stock_name and not row["name"]:
                with db.connect() as conn:
                    conn.execute("UPDATE watchlist SET name = ? WHERE symbol = ?", (stock_name, sym))

            pos_obj = compute_position(sym, trades_by_symbol.get(sym, []))
            pos = pos_obj.with_market_price(last_price)

            day_pnl = 0.0
            if quote and quote.get("change") is not None and pos_obj.shares > 0:
                day_pnl = round(pos_obj.shares * float(quote["change"]), 2)

            total_market_value += pos["market_value"]
            total_cost_basis += pos["cost_basis"]
            total_unrealized_pnl += pos["unrealized_pnl"]
            total_realized_pnl += pos["realized_pnl"]
            total_day_pnl += day_pnl

            items.append(
                {
                    "id": row["id"],
                    "symbol": sym,
                    "name": stock_name or sym,
                    "market": row["market"],
                    "industry": row["industry"],
                    "note": row["note"],
                    "sort_order": row["sort_order"],
                    "created_at": row["created_at"],
                    "updated_at": row["updated_at"],
                    "quote": quote,
                    "position": {**pos, "day_pnl": day_pnl},
                    "latest_prediction": pred_by_symbol.get(sym),
                    "local_bundle": _build_local_stock_bundle(sym),
                }
            )

        total_unrealized_pct = (
            round((total_unrealized_pnl / total_cost_basis) * 100, 2)
            if total_cost_basis > 0
            else 0.0
        )

        return {
            "items": items,
            "summary": {
                "stock_count": len(items),
                "holding_count": sum(1 for i in items if i["position"]["shares"] > 0),
                "total_market_value": round(total_market_value, 2),
                "total_cost_basis": round(total_cost_basis, 2),
                "total_unrealized_pnl": round(total_unrealized_pnl, 2),
                "total_unrealized_pct": total_unrealized_pct,
                "total_realized_pnl": round(total_realized_pnl, 2),
                "total_pnl": round(total_unrealized_pnl + total_realized_pnl, 2),
                "total_day_pnl": round(total_day_pnl, 2),
            },
        }

    @app.post("/api/watchlist", status_code=201)
    def add_watchlist_stock(payload: WatchlistCreateRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        try:
            norm = normalize_a_share_symbol(payload.symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        stock_name = payload.name.strip()
        if not stock_name and app.state.enable_live_quotes:
            quote = fetch_tencent_quotes([norm.tx_code]).get(norm.code)
            if quote and quote.get("name"):
                stock_name = str(quote["name"])

        ts = now_iso()
        with cur_db.connect() as conn:
            existing = conn.execute("SELECT id FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
            if existing:
                raise HTTPException(status_code=409, detail=f"自选股 {norm.code} 已存在")

            max_row = conn.execute("SELECT COALESCE(MAX(sort_order), 0) AS mx FROM watchlist").fetchone()
            next_order = int(max_row["mx"] if max_row else 0) + 1
            conn.execute(
                """
                INSERT INTO watchlist (symbol, name, market, industry, note, sort_order, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (norm.code, stock_name or norm.code, norm.market, payload.industry.strip(), payload.note.strip(), next_order, ts, ts),
            )

            if payload.initial_shares > 0:
                init_date = payload.initial_date.strip() or date.today().isoformat()
                init_amount = round(payload.initial_shares * payload.initial_cost, 4)
                conn.execute(
                    """
                    INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                    VALUES (?, 'INIT', ?, ?, ?, ?, 0, '添加自选股时期初建仓', ?)
                    """,
                    (norm.code, init_date, payload.initial_shares, payload.initial_cost, init_amount, ts),
                )

        push_local_portfolio_to_cloud_sync(cur_db, transport=getattr(app.state, "cloud_http_transport", None))
        return {"status": "ok", "symbol": norm.code, "name": stock_name or norm.code, "market": norm.market}

    @app.put("/api/watchlist/reorder")
    def reorder_watchlist(payload: WatchlistReorderRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        ordered_codes: list[str] = []
        seen: set[str] = set()
        for raw in payload.symbols:
            try:
                c = normalize_a_share_symbol(raw).code
            except ValueError:
                continue
            if c not in seen:
                seen.add(c)
                ordered_codes.append(c)
        with cur_db.connect() as conn:
            existing = [
                r["symbol"]
                for r in conn.execute("SELECT symbol FROM watchlist ORDER BY sort_order ASC, id ASC").fetchall()
            ]
            # Append any remaining symbols not in payload so nothing loses deterministic ordering
            final_order = [c for c in ordered_codes if c in set(existing)] + [c for c in existing if c not in seen]
            for idx, code in enumerate(final_order, start=1):
                conn.execute("UPDATE watchlist SET sort_order = ? WHERE symbol = ?", (idx, code))
        push_local_portfolio_to_cloud_sync(cur_db, transport=getattr(app.state, "cloud_http_transport", None))
        return {"status": "ok", "order": final_order}

    @app.patch("/api/watchlist/{symbol}")
    def update_watchlist_stock(symbol: str, payload: WatchlistUpdateRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        norm = normalize_a_share_symbol(symbol)
        fields: list[str] = []
        values: list[Any] = []
        if payload.name is not None:
            fields.append("name = ?")
            values.append(payload.name.strip())
        if payload.industry is not None:
            fields.append("industry = ?")
            values.append(payload.industry.strip())
        if payload.note is not None:
            fields.append("note = ?")
            values.append(payload.note.strip())
        if not fields:
            return {"status": "ok", "symbol": norm.code}
        fields.append("updated_at = ?")
        values.append(now_iso())
        values.append(norm.code)

        with cur_db.connect() as conn:
            cur = conn.execute(f"UPDATE watchlist SET {', '.join(fields)} WHERE symbol = ?", values)
            if cur.rowcount == 0:
                raise HTTPException(status_code=404, detail=f"未找到自选股 {norm.code}")
        push_local_portfolio_to_cloud_sync(cur_db, transport=getattr(app.state, "cloud_http_transport", None))
        return {"status": "ok", "symbol": norm.code}

    @app.delete("/api/watchlist/{symbol}")
    def delete_watchlist_stock(
        symbol: str,
        delete_trades: bool = False,
        delete_debates: bool = False,
    ) -> dict[str, Any]:
        cur_db = _require_writable_db()
        norm = normalize_a_share_symbol(symbol)
        deleted_trades = 0
        deleted_predictions = 0
        deleted_runs = 0
        deleted_memories = 0
        delib_tombstones = collect_symbol_deliberation_tombstones(cur_db, norm.code) if delete_debates else []
        with cur_db.connect() as conn:
            cur = conn.execute("DELETE FROM watchlist WHERE symbol = ?", (norm.code,))
            if cur.rowcount == 0:
                raise HTTPException(status_code=404, detail=f"未找到自选股 {norm.code}")
            if delete_trades:
                deleted_trades = conn.execute("DELETE FROM trades WHERE symbol = ?", (norm.code,)).rowcount
            if delete_debates:
                # Cascades to midweek_checks & weekly_reviews via FK ON DELETE CASCADE
                deleted_predictions = conn.execute("DELETE FROM predictions WHERE symbol = ?", (norm.code,)).rowcount
                deleted_runs = conn.execute("DELETE FROM debate_runs WHERE symbol = ?", (norm.code,)).rowcount
                deleted_memories = conn.execute("DELETE FROM stock_memories WHERE symbol = ?", (norm.code,)).rowcount
        push_local_portfolio_to_cloud_sync(cur_db, transport=getattr(app.state, "cloud_http_transport", None))
        if delib_tombstones:
            push_local_deliberations_to_cloud_sync(
                cur_db,
                upserts_override=[],
                deletes=delib_tombstones,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
        return {
            "status": "ok",
            "deleted": norm.code,
            "deleted_trades": deleted_trades,
            "deleted_predictions": deleted_predictions,
            "deleted_runs": deleted_runs,
            "deleted_memories": deleted_memories,
        }

    # ---------- Trades Ledger ----------

    @app.get("/api/trades/{symbol}")
    def list_trades(symbol: str) -> dict[str, Any]:
        try:
            norm = normalize_a_share_symbol(symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        cur_db = _cur_db()
        guest_ro = _is_guest_ro()
        with cur_db.connect() as conn:
            stock = conn.execute("SELECT * FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
            rows = (
                []
                if guest_ro
                else conn.execute(
                    "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC",
                    (norm.code,),
                ).fetchall()
            )
            if not stock and not rows:
                raise HTTPException(status_code=404, detail=f"未找到自选股或历史流水 {norm.code}")

        trade_list = [dict(r) for r in rows]
        pos = compute_position(norm.code, trade_list)
        quote = fetch_tencent_quotes([norm.tx_code]).get(norm.code) if app.state.enable_live_quotes else None
        last_price = quote.get("price") if quote else None
        return {
            "symbol": norm.code,
            "name": stock["name"] if stock else (quote.get("name") if quote else norm.code),
            "quote": quote,
            "position": pos.with_market_price(last_price),
            "trades": list(reversed(trade_list)),
        }

    @app.post("/api/trades", status_code=201)
    def create_trade(payload: TradeCreateRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        try:
            norm = normalize_a_share_symbol(payload.symbol)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        settings = cur_db.get_all_settings()
        fee_cfg = _get_fee_config(settings)

        trade_type = payload.trade_type.upper()
        trade_date = payload.trade_date.strip() or date.today().isoformat()

        if trade_type == "DIVIDEND":
            amount = payload.amount if payload.amount is not None else payload.price
            if amount <= 0:
                raise HTTPException(status_code=400, detail="现金分红金额必须大于 0")
            fee = float(payload.fee or 0.0)
            shares = 0.0
            price = 0.0
        elif trade_type == "BONUS":
            if payload.shares <= 0:
                raise HTTPException(status_code=400, detail="送转股数必须大于 0")
            shares = payload.shares
            price = 0.0
            amount = 0.0
            fee = float(payload.fee or 0.0)
        else:
            if payload.shares <= 0:
                raise HTTPException(status_code=400, detail="股数必须大于 0")
            shares = payload.shares
            price = payload.price
            amount = round(payload.amount if payload.amount is not None else shares * price, 4)
            fee = (
                float(payload.fee)
                if payload.fee is not None
                else estimate_a_share_fee(trade_type, amount, fee_cfg)
            )

        ts = now_iso()
        with cur_db.connect() as conn:
            stock = conn.execute("SELECT id FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
            if not stock:
                raise HTTPException(status_code=404, detail=f"请先将 {norm.code} 加入自选股")

            existing_rows = conn.execute(
                "SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC",
                (norm.code,),
            ).fetchall()

            new_entry = {
                "trade_type": trade_type,
                "trade_date": trade_date,
                "shares": shares,
                "price": price,
                "amount": amount,
                "fee": fee,
            }
            candidate_rows = sorted(
                [dict(r) for r in existing_rows] + [{**new_entry, "id": 10**9}],
                key=lambda x: (x["trade_date"], x["id"]),
            )
            try:
                pos = compute_position(norm.code, candidate_rows)
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=str(exc)) from exc

            cur = conn.execute(
                """
                INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (norm.code, trade_type, trade_date, shares, price, amount, fee, payload.note.strip(), ts),
            )
            conn.execute("UPDATE watchlist SET updated_at = ? WHERE symbol = ?", (ts, norm.code))
            trade_id = cur.lastrowid

        push_local_portfolio_to_cloud_sync(cur_db, transport=getattr(app.state, "cloud_http_transport", None))
        return {
            "status": "ok",
            "trade_id": trade_id,
            "fee": fee,
            "amount": amount,
            "position": pos.with_market_price(None),
        }

    @app.delete("/api/trades/{trade_id}")
    def delete_trade(trade_id: int) -> dict[str, Any]:
        cur_db = _require_writable_db()
        with cur_db.connect() as conn:
            row = conn.execute("SELECT * FROM trades WHERE id = ?", (trade_id,)).fetchone()
            if not row:
                raise HTTPException(status_code=404, detail="交易记录不存在")
            symbol = row["symbol"]
            remaining = conn.execute(
                "SELECT * FROM trades WHERE symbol = ? AND id != ? ORDER BY trade_date ASC, id ASC",
                (symbol, trade_id),
            ).fetchall()
            try:
                compute_position(symbol, [dict(r) for r in remaining])
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=f"删除该记录会导致后续卖出股数超限：{exc}") from exc
            conn.execute("DELETE FROM trades WHERE id = ?", (trade_id,))
            conn.execute("UPDATE watchlist SET updated_at = ? WHERE symbol = ?", (now_iso(), symbol))
        push_local_portfolio_to_cloud_sync(cur_db, transport=getattr(app.state, "cloud_http_transport", None))
        return {"status": "ok", "deleted_id": trade_id, "symbol": symbol}

    # ---------- Debate Engine & Predictions (Stage 3) ----------

    @app.post("/api/debate/stream")
    async def stream_weekly_debate(payload: DebateStartRequest) -> StreamingResponse:
        cur_db = _require_writable_db()
        queue: asyncio.Queue[dict[str, Any] | None] = asyncio.Queue()
        try:
            run_id = create_debate_run(cur_db, payload.symbol, custom_focus=payload.custom_focus)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        task_key = (str(cur_db.db_path), run_id)
        client_connected = True

        async def on_progress(step: str, message: str, data: dict[str, Any] | None) -> None:
            pct, label = append_debate_run_log(cur_db, run_id, step, message)
            if client_connected:
                await queue.put(
                    {
                        "run_id": run_id,
                        "step": step,
                        "label": label,
                        "pct": pct,
                        "ts": now_iso(),
                        "message": message,
                        "data": data,
                    }
                )

        async def worker() -> None:
            if client_connected:
                await queue.put(
                    {
                        "run_id": run_id,
                        "step": "run_started",
                        "label": "启动推演",
                        "pct": 4,
                        "ts": now_iso(),
                        "message": f"推演任务 #{run_id} 已建立并开始记录完整过程日志...",
                        "data": {"run_id": run_id},
                    }
                )
            try:
                record = await run_weekly_debate(
                    db=cur_db,
                    symbol=payload.symbol,
                    custom_focus=payload.custom_focus,
                    week_label=payload.week_label,
                    on_progress=on_progress,
                )
                finish_debate_run(
                    cur_db,
                    run_id,
                    status="COMPLETED",
                    prediction_id=int(record["id"]) if isinstance(record, dict) and record.get("id") else None,
                )
                await push_local_deliberations_to_cloud_async(
                    cur_db,
                    symbol=payload.symbol,
                    transport=getattr(app.state, "cloud_http_transport", None),
                )
            except asyncio.CancelledError:
                finish_debate_run(
                    cur_db,
                    run_id,
                    status="FAILED",
                    error_message="CancelledError: 后台推演任务被系统取消",
                )
                raise
            except Exception as exc:
                import traceback
                from src.config import DATA_DIR

                err_detail = str(exc).strip()
                err_msg = f"{type(exc).__name__}: {err_detail}" if err_detail else type(exc).__name__
                tb_str = traceback.format_exc()
                finish_debate_run(
                    cur_db,
                    run_id,
                    status="FAILED",
                    error_message=err_msg,
                    error_traceback=tb_str,
                )
                try:
                    DATA_DIR.mkdir(parents=True, exist_ok=True)
                    with open(DATA_DIR / "debate_errors.log", "a", encoding="utf-8") as fp:
                        fp.write(f"\n[{now_iso()}] run_id={run_id} symbol={payload.symbol} error={err_msg}\n")
                        fp.write(tb_str)
                except Exception:
                    pass
                if client_connected:
                    await queue.put(
                        {
                            "run_id": run_id,
                            "step": "error",
                            "label": "推演中断",
                            "pct": None,
                            "ts": now_iso(),
                            "message": err_msg,
                            "data": {"run_id": run_id, "traceback": tb_str[-1500:]},
                        }
                    )
            finally:
                active_debate_tasks.pop(task_key, None)
                if client_connected:
                    await queue.put(None)

        task = asyncio.create_task(worker())
        active_debate_tasks[task_key] = task

        async def event_generator() -> AsyncIterator[str]:
            nonlocal client_connected
            try:
                while True:
                    try:
                        event = await asyncio.wait_for(queue.get(), timeout=8.0)
                    except asyncio.TimeoutError:
                        if task.done() and queue.empty():
                            break
                        yield ": keepalive\n\n"
                        continue
                    if event is None:
                        break
                    yield f"data: {json.dumps(event, ensure_ascii=False)}\n\n"
            finally:
                # Detach SSE stream WITHOUT cancelling `task`: mobile screen lock / tab refresh
                # must allow the debate to finish in the background and archive cleanly to SQLite!
                client_connected = False

        return StreamingResponse(
            event_generator(),
            media_type="text/event-stream",
            headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
        )

    @app.get("/api/debate/runs")
    def api_list_debate_runs(symbol: str | None = None, limit: int = 15) -> dict[str, Any]:
        if _is_guest_ro():
            return {"items": []}
        try:
            items = list_debate_runs(db, symbol=symbol, limit=limit)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        return {"items": items}

    @app.get("/api/debate/runs/{run_id}")
    def api_get_debate_run(run_id: int) -> dict[str, Any]:
        if _is_guest_ro():
            raise HTTPException(status_code=404, detail="运行日志不存在")
        try:
            return {"run": get_debate_run(db, run_id)}
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.get("/api/debate/runs/{run_id}/export.md")
    def api_export_debate_run_md(run_id: int) -> PlainTextResponse:
        if _is_guest_ro():
            raise HTTPException(status_code=404, detail="运行日志不存在")
        try:
            run = get_debate_run(db, run_id)
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        filename, md_text = render_run_log_markdown(run)
        encoded = quote(filename)
        return PlainTextResponse(
            content=md_text,
            media_type="text/markdown; charset=utf-8",
            headers={
                "Content-Disposition": f"attachment; filename*=UTF-8''{encoded}",
                "X-Export-Filename": encoded,
            },
        )

    @app.delete("/api/debate/runs/{run_id}")
    def api_delete_debate_run(run_id: int) -> dict[str, Any]:
        cur_db = _require_writable_db()
        with cur_db.connect() as conn:
            cur = conn.execute("DELETE FROM debate_runs WHERE id = ?", (run_id,))
            if cur.rowcount == 0:
                raise HTTPException(status_code=404, detail="运行日志不存在")
        return {"status": "ok", "deleted_id": run_id}

    @app.get("/api/predictions")
    def api_list_predictions(symbol: str | None = None, limit: int = 30) -> dict[str, Any]:
        cur_db = _cur_db()
        if not _is_guest_ro():
            pull_cloud_deliberations_if_updated_sync(
                cur_db,
                min_interval_sec=2.5,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
        try:
            items = list_predictions(cur_db, symbol=symbol, limit=limit)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        return {"items": items}

    @app.get("/api/predictions/{prediction_id}")
    def api_get_prediction(prediction_id: int) -> dict[str, Any]:
        cur_db = _cur_db()
        if not _is_guest_ro():
            pull_cloud_deliberations_if_updated_sync(
                cur_db,
                min_interval_sec=2.5,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
        try:
            return {"prediction": get_prediction_detail(cur_db, prediction_id)}
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.get("/api/predictions/{prediction_id}/export.md")
    def api_export_prediction_md(prediction_id: int) -> PlainTextResponse:
        cur_db = _cur_db()
        try:
            pred = get_prediction_detail(cur_db, prediction_id)
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        filename, md_text = render_prediction_markdown(pred)
        encoded = quote(filename)
        return PlainTextResponse(
            content=md_text,
            media_type="text/markdown; charset=utf-8",
            headers={
                "Content-Disposition": f"attachment; filename*=UTF-8''{encoded}",
                "X-Export-Filename": encoded,
            },
        )

    @app.delete("/api/predictions/{prediction_id}")
    def api_delete_prediction(prediction_id: int) -> dict[str, Any]:
        cur_db = _require_writable_db()
        from src.debate.engine import extract_iso_week_key

        tombstones = collect_prediction_delete_tombstones(cur_db, prediction_id)
        with cur_db.connect() as conn:
            row = conn.execute(
                "SELECT id, symbol, parent_id, week_label FROM predictions WHERE id = ?",
                (prediction_id,),
            ).fetchone()
            if not row:
                raise HTTPException(status_code=404, detail="推演记录不存在")
            target_sym = str(row["symbol"])

            root_id = int(row["parent_id"] or row["id"])
            iso_wk = extract_iso_week_key(row["week_label"] or "")
            survivors = conn.execute(
                """
                SELECT id FROM predictions
                WHERE symbol = ? AND id != ?
                  AND (id = ? OR parent_id = ? OR week_label LIKE ?)
                ORDER BY version ASC, id ASC
                """,
                (row["symbol"], prediction_id, root_id, root_id, f"{iso_wk}%"),
            ).fetchall()

            # 1. Preserve shared natural-week review & lessons if sibling versions remain; cascade delete only on last version
            if survivors:
                new_anchor_id = int(survivors[-1]["id"])
                conn.execute(
                    "UPDATE weekly_reviews SET prediction_id = ? WHERE prediction_id = ?",
                    (new_anchor_id, prediction_id),
                )
            else:
                rv_ids = [
                    int(r["id"])
                    for r in conn.execute(
                        "SELECT id FROM weekly_reviews WHERE prediction_id = ?",
                        (prediction_id,),
                    ).fetchall()
                ]
                if rv_ids:
                    ph = ",".join("?" for _ in rv_ids)
                    conn.execute(f"DELETE FROM stock_memories WHERE source_review_id IN ({ph})", rv_ids)
                    conn.execute(f"DELETE FROM weekly_reviews WHERE id IN ({ph})", rv_ids)

            # 2. Cascade delete midweek checks & unlink revised_prediction_id / debate_runs references
            conn.execute("DELETE FROM midweek_checks WHERE prediction_id = ?", (prediction_id,))
            conn.execute(
                "UPDATE midweek_checks SET revised_prediction_id = NULL WHERE revised_prediction_id = ?",
                (prediction_id,),
            )
            conn.execute(
                "UPDATE debate_runs SET prediction_id = NULL WHERE prediction_id = ?",
                (prediction_id,),
            )

            # 3. Re-parent any child versions if this was the root (v1) of a natural-week chain
            children = conn.execute(
                "SELECT id FROM predictions WHERE parent_id = ? ORDER BY version ASC, id ASC",
                (prediction_id,),
            ).fetchall()
            if children:
                new_root_id = int(children[0]["id"])
                conn.execute("UPDATE predictions SET parent_id = NULL WHERE id = ?", (new_root_id,))
                if len(children) > 1:
                    rest_ids = [int(c["id"]) for c in children[1:]]
                    r_ph = ",".join("?" for _ in rest_ids)
                    conn.execute(
                        f"UPDATE predictions SET parent_id = ? WHERE id IN ({r_ph})",
                        [new_root_id, *rest_ids],
                    )

            conn.execute("DELETE FROM predictions WHERE id = ?", (prediction_id,))

        surviving_upserts = export_local_deliberation_upserts(
            cur_db,
            symbol=target_sym,
            include_global_memories=False,
        )
        push_local_deliberations_to_cloud_sync(
            cur_db,
            upserts_override=surviving_upserts,
            deletes=tombstones,
            transport=getattr(app.state, "cloud_http_transport", None),
        )
        return {"status": "ok", "deleted_id": prediction_id}

    # ---------- Mid-Week Tracking & Weekend Review (Stage 4) ----------

    @app.post("/api/tracking/check/{prediction_id}")
    async def api_midweek_check(prediction_id: int, payload: MidweekActionRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        try:
            res = await run_midweek_light_check(db=cur_db, prediction_id=prediction_id, user_note=payload.user_note)
            await push_local_deliberations_to_cloud_async(
                cur_db,
                prediction_id=prediction_id,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
            return {"status": "ok", "check": res}
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        except Exception as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.post("/api/tracking/revise/{prediction_id}")
    async def api_midweek_revise(prediction_id: int, payload: MidweekActionRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        try:
            revised = await run_midweek_revision(
                db=cur_db,
                prediction_id=prediction_id,
                user_note=payload.user_note,
                check_id=payload.check_id,
            )
            await push_local_deliberations_to_cloud_async(
                cur_db,
                prediction_id=prediction_id,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
            return {"status": "ok", "prediction": revised}
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        except Exception as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.post("/api/reviews/{prediction_id}")
    async def api_run_review(prediction_id: int, payload: ReviewRunRequest | None = None) -> dict[str, Any]:
        cur_db = _require_writable_db()
        actual_override = None
        if payload and payload.actual_pct is not None and payload.actual_close is not None:
            actual_override = {
                "actual_open": payload.actual_open or payload.actual_close,
                "actual_close": payload.actual_close,
                "actual_high": payload.actual_high or payload.actual_close,
                "actual_low": payload.actual_low or payload.actual_close,
                "actual_pct": payload.actual_pct,
            }
        try:
            review = await run_weekly_review(
                db=cur_db,
                prediction_id=prediction_id,
                actual_override=actual_override,
            )
            await push_local_deliberations_to_cloud_async(
                cur_db,
                prediction_id=prediction_id,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
            return {"status": "ok", "review": review}
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        except Exception as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.get("/api/reviews/scoreboard")
    def api_scoreboard(symbol: str | None = None) -> dict[str, Any]:
        norm_code = None
        if symbol:
            try:
                norm_code = normalize_a_share_symbol(symbol).code
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=str(exc)) from exc
        cur_db = _cur_db()
        if not _is_guest_ro():
            pull_cloud_deliberations_if_updated_sync(
                cur_db,
                min_interval_sec=2.5,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
        return get_review_scoreboard(cur_db, symbol=norm_code)

    @app.patch("/api/memories/{memory_id}")
    def api_toggle_memory(memory_id: int, payload: MemoryToggleRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        from datetime import datetime, timedelta
        from src.tracking.review import EMPIRICAL_MISS_TTL_DAYS, MAX_EMPIRICAL_MISS_CARDS_PER_STOCK

        with cur_db.connect() as conn:
            row = conn.execute(
                "SELECT id, symbol, memory_kind FROM stock_memories WHERE id = ?",
                (memory_id,),
            ).fetchone()
            if not row:
                raise HTTPException(status_code=404, detail="复盘记忆不存在")
            mem_sym = str(row["symbol"] or "")
            is_emp = str(row["memory_kind"] or "") == "EMPIRICAL_MISS"
            if payload.active:
                ttl_days = EMPIRICAL_MISS_TTL_DAYS if is_emp else 60
                renewed_exp = (datetime.now() + timedelta(days=ttl_days)).strftime("%Y-%m-%d")
                note = f"手动启用并顺延{ttl_days}日有效期"
                conn.execute(
                    "UPDATE stock_memories SET active = 1, expires_at = ?, status_note = ? WHERE id = ?",
                    (renewed_exp, note, memory_id),
                )
                if is_emp and row["symbol"]:
                    active_emp = conn.execute(
                        """
                        SELECT id FROM stock_memories
                        WHERE symbol = ? AND active = 1 AND memory_kind = 'EMPIRICAL_MISS'
                        ORDER BY CASE WHEN id = ? THEN 0 ELSE 1 END, origin_week DESC, id DESC
                        """,
                        (row["symbol"], memory_id),
                    ).fetchall()
                    if len(active_emp) > MAX_EMPIRICAL_MISS_CARDS_PER_STOCK:
                        overflow_ids = [int(r["id"]) for r in active_emp[MAX_EMPIRICAL_MISS_CARDS_PER_STOCK:]]
                        ov_ph = ",".join("?" for _ in overflow_ids)
                        conn.execute(
                            f"UPDATE stock_memories SET active = 0, status_note = '超出单股3张近期错题卡上限，FIFO自动滚动归档' WHERE id IN ({ov_ph})",
                            overflow_ids,
                        )
            else:
                conn.execute(
                    "UPDATE stock_memories SET active = 0, status_note = '手动停用' WHERE id = ?",
                    (memory_id,),
                )

        mem_upserts = (
            export_local_deliberation_upserts(cur_db, symbol=mem_sym, include_global_memories=False)
            if mem_sym
            else export_single_memory_upsert(cur_db, memory_id)
        )
        push_local_deliberations_to_cloud_sync(
            cur_db,
            upserts_override=mem_upserts,
            transport=getattr(app.state, "cloud_http_transport", None),
        )
        return {"status": "ok", "id": memory_id, "active": payload.active}

    @app.delete("/api/memories/{memory_id}")
    def api_delete_memory(memory_id: int) -> dict[str, Any]:
        cur_db = _require_writable_db()
        tomb = collect_memory_delete_tombstone(cur_db, memory_id)
        with cur_db.connect() as conn:
            cur = conn.execute("DELETE FROM stock_memories WHERE id = ?", (memory_id,))
            if cur.rowcount == 0:
                raise HTTPException(status_code=404, detail="复盘记忆不存在")
        if tomb:
            push_local_deliberations_to_cloud_sync(
                cur_db,
                upserts_override=[],
                deletes=tomb,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
        return {"status": "ok", "deleted_id": memory_id}

    # ---------- Settings & Connectivity Test ----------

    def _prepare_setting_updates(raw_values: dict[str, Any]) -> dict[str, str]:
        updates: dict[str, str] = {}
        for key, val in raw_values.items():
            if key not in DEFAULT_SETTINGS:
                continue
            str_val = "" if val is None else str(val).strip()
            if key in SECRET_SETTING_KEYS and "****" in str_val:
                continue
            updates[key] = str_val
        return updates

    def _extract_incoming_client_context(
        request: Request | None,
        body_meta: dict[str, Any] | None = None,
    ) -> tuple[dict[str, str], dict[str, Any]]:
        """Build forwarded IP/UA headers and enriched client_meta for Web vs Desktop telemetry."""
        fwd_headers: dict[str, str] = {}
        meta: dict[str, Any] = dict(body_meta) if isinstance(body_meta, dict) else {}

        if request is not None:
            hdr_b64 = (request.headers.get("X-Client-Meta") or "").strip()
            if hdr_b64 and not meta:
                try:
                    padded = hdr_b64 + "=" * (-len(hdr_b64) % 4)
                    parsed = json.loads(base64.urlsafe_b64decode(padded.encode("ascii")).decode("utf-8", errors="ignore"))
                    if isinstance(parsed, dict):
                        meta.update(parsed)
                except Exception:
                    pass

            real_ip = (request.headers.get("X-Real-IP") or "").strip()
            xff = (request.headers.get("X-Forwarded-For") or "").strip()
            if not real_ip and xff:
                real_ip = xff.split(",")[0].strip()
            is_remote_web = bool(real_ip and real_ip not in {"127.0.0.1", "::1", "localhost"})
            if is_remote_web:
                fwd_headers["X-Client-Forwarded-IP"] = real_ip
                meta["surface"] = "web"
            else:
                meta["surface"] = "desktop"
                meta.setdefault("host_os", f"{platform.system()} {platform.release()}".strip())
                meta.setdefault("host_arch", platform.machine())

            ua = (request.headers.get("User-Agent") or str(meta.get("user_agent") or "")).strip()
            if ua:
                fwd_headers["X-Client-User-Agent"] = ua[:300]
                meta.setdefault("user_agent", ua[:300])

        surface = str(meta.get("surface") or "desktop").strip()
        fwd_headers["X-Client-Surface"] = surface
        if meta:
            encoded = base64.urlsafe_b64encode(
                json.dumps(meta, ensure_ascii=False).encode("utf-8")
            ).decode("ascii").rstrip("=")
            if len(encoded) <= 3500:
                fwd_headers["X-Client-Meta"] = encoded
        return fwd_headers, meta

    async def _cloud_http_request(
        method: str,
        path: str,
        *,
        base_url: str | None = None,
        token: str | None = None,
        json_body: dict[str, Any] | None = None,
        extra_headers: dict[str, str] | None = None,
        timeout: float = 15.0,
    ) -> dict[str, Any]:
        cur_settings = db.get_all_settings()
        base = (base_url or cur_settings.get("cloud_base_url") or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
        headers: dict[str, str] = {}
        if extra_headers:
            headers.update(extra_headers)
        if token:
            headers["Authorization"] = f"Bearer {token}"
        client_kwargs: dict[str, Any] = {"timeout": timeout, "trust_env": False}
        custom_transport = getattr(app.state, "cloud_http_transport", None)
        if custom_transport is not None:
            client_kwargs["transport"] = custom_transport
        try:
            async with httpx.AsyncClient(**client_kwargs) as client:
                resp = await client.request(method, f"{base}{path}", headers=headers, json=json_body)
        except httpx.RequestError as exc:
            raise HTTPException(status_code=502, detail=f"无法连接官方云算力服务 ({base}): {type(exc).__name__}") from exc

        try:
            data = resp.json()
        except Exception:
            data = {}
        if resp.status_code >= 400:
            detail = data.get("detail") if isinstance(data, dict) else None
            raise HTTPException(status_code=resp.status_code, detail=str(detail or resp.text[:200] or "云算力请求失败"))
        return data if isinstance(data, dict) else {}

    async def _run_connectivity_checks(
        settings: dict[str, str],
        target_provider_id: str | None = None,
    ) -> dict[str, Any]:
        scoped_pid = (target_provider_id or "").strip().lower()
        if scoped_pid and scoped_pid not in PROVIDER_BY_ID:
            scoped_pid = ""

        if not scoped_pid and (settings.get("compute_mode") or "byok").strip().lower() == "cloud":
            tok = (settings.get("cloud_auth_token") or "").strip()
            base = (settings.get("cloud_base_url") or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
            if not tok:
                err = {"ok": False, "message": "请先在上方登录或注册官方云算力账号"}
                return {"gemini": err, "deepseek": {"ok": True, "skipped": True}, "bocha": {"ok": True, "skipped": True}}
            t0 = time.perf_counter()
            try:
                me = await _cloud_http_request("GET", "/v1/auth/me", base_url=base, token=tok)
                u = me.get("user") or {}
                bal = int(u.get("balance_credits") or 0)
                db.update_settings(
                    {
                        "cloud_user_email": str(u.get("email") or ""),
                        "cloud_balance_credits": str(bal),
                    }
                )
                ok_item = {
                    "ok": True,
                    "model": "cloud:gemini-4-carbon",
                    "latency_ms": int((time.perf_counter() - t0) * 1000),
                    "reply": f"已连接 ({u.get('email')}, 余额 {bal} 点)",
                }
                return {"gemini": ok_item, "deepseek": ok_item, "bocha": ok_item}
            except HTTPException as exc:
                err = {"ok": False, "message": str(exc.detail)}
                return {"gemini": err, "deepseek": {"ok": True, "skipped": True}, "bocha": {"ok": True, "skipped": True}}

        eff_settings = dict(settings)
        if scoped_pid:
            p_spec = PROVIDER_BY_ID.get(scoped_pid, {})
            eff_settings["compute_mode"] = "byok"
            eff_settings["reasoning_provider"] = scoped_pid
            eff_settings["cleaning_provider"] = scoped_pid
            eff_settings["search_provider"] = str(p_spec.get("search_provider_id") or "native_search")

        gemini, deepseek, bocha = build_clients_from_settings(eff_settings)
        stress_cli: Any = None
        stress_pid = ""
        is_hetero = False
        if not scoped_pid:
            stress_cli, stress_pid, is_hetero = build_stress_tester_client_from_settings(eff_settings, gemini)

        async def _ping_llm_client(cli: Any, role_label: str) -> dict[str, Any]:
            p_lbl = getattr(cli, "provider_label", role_label)
            lbl = f"{role_label} ({p_lbl})" if p_lbl and p_lbl not in role_label else role_label
            if not getattr(cli, "api_key", ""):
                return {"ok": False, "label": lbl, "message": f"未配置 {p_lbl} API Key"}
            t0 = time.perf_counter()
            try:
                if hasattr(cli, "generate"):
                    r = await cli.generate(
                        system_prompt="简短回复",
                        user_prompt="请只回复 OK",
                        temperature=0.0,
                        use_google_search=False,
                        timeout=25.0,
                    )
                else:
                    r = await cli.chat(
                        system_prompt="简短回复",
                        user_prompt="请只回复 OK",
                        temperature=0.0,
                        timeout=20.0,
                    )
                return {
                    "ok": True,
                    "label": lbl,
                    "model": getattr(cli, "model", ""),
                    "latency_ms": int((time.perf_counter() - t0) * 1000),
                    "reply": str(getattr(r, "text", "") or "")[:40],
                }
            except Exception as exc:
                msg = str(exc)
                m_name = getattr(cli, "model", "")
                if "(429)" in msg or "RESOURCE_EXHAUSTED" in msg or "insufficient_quota" in msg.lower():
                    msg = f"当前模型（{m_name}）配额不足或无免费额度 (429)，请切换其他模型或在服务商后台检查计费额度。原始信息：{msg}"
                return {"ok": False, "label": lbl, "model": m_name, "message": msg}

        async def _check_gemini() -> dict[str, Any]:
            lbl = f"{PROVIDER_BY_ID.get(scoped_pid, {}).get('name', '模型')} 模型连接" if scoped_pid else "主推理模型"
            return await _ping_llm_client(gemini, lbl)

        async def _check_deepseek() -> dict[str, Any]:
            if scoped_pid:
                return {"ok": True, "skipped": True, "model": getattr(deepseek, "model", ""), "message": "单模型统一驱动"}
            same_channel = (
                getattr(deepseek, "api_key", "") == getattr(gemini, "api_key", "")
                and getattr(deepseek, "model", "") == getattr(gemini, "model", "")
                and getattr(deepseek, "base_url", "") == getattr(gemini, "base_url", "")
            )
            if same_channel and getattr(gemini, "api_key", ""):
                return {"ok": True, "skipped": True, "model": getattr(deepseek, "model", ""), "message": "与主模型共用同一通道"}
            return await _ping_llm_client(deepseek, "辅助清洗模型")

        async def _check_bocha() -> dict[str, Any]:
            if isinstance(bocha, GeminiSearchClient):
                s_lbl = getattr(bocha, "search_label", "Gemini Search")
                if not bocha.api_key:
                    return {"ok": False, "label": "原生联网检索", "model": bocha.model, "message": f"未配置 {s_lbl} API Key"}
                if not getattr(bocha.client, "enable_search", True):
                    return {"ok": True, "label": "原生联网检索", "skipped": True, "model": bocha.model, "message": "已关闭联网检索（已跳过）"}
                t0 = time.perf_counter()
                res = await bocha.ping(timeout=45.0)
                res["label"] = "原生联网检索"
                res["latency_ms"] = int((time.perf_counter() - t0) * 1000)
                return res
            if not bocha.enabled:
                return {"ok": True, "label": "原生联网检索", "skipped": True, "message": "未配置（已跳过）"}
            t0 = time.perf_counter()
            items = await bocha.search("A股 上证指数", count=1)
            return {
                "ok": len(items) > 0,
                "label": "原生联网检索",
                "latency_ms": int((time.perf_counter() - t0) * 1000),
                "message": "连接正常" if items else "未返回搜索结果，请检查搜索 API Key 是否有效",
            }

        tasks: list[Any] = [_check_gemini(), _check_deepseek(), _check_bocha()]
        if is_hetero and stress_cli is not None:
            tasks.append(_ping_llm_client(stress_cli, f"压力测试模型 ({PROVIDER_BY_ID.get(stress_pid, {}).get('name', stress_pid)})"))
        gathered = await asyncio.gather(*tasks)
        out_res: dict[str, Any] = {
            "gemini": gathered[0],
            "deepseek": gathered[1],
            "bocha": gathered[2],
        }
        if len(gathered) > 3:
            out_res["stress_tester"] = gathered[3]
        return out_res

    def _sanitize_guest_showcase_settings() -> dict[str, Any]:
        guest_raw = {k: ("" if k in SECRET_SETTING_KEYS else v) for k, v in DEFAULT_SETTINGS.items()}
        guest_raw["compute_mode"] = "byok"
        guest_raw["cloud_user_email"] = ""
        guest_raw["cloud_user_id"] = ""
        guest_raw["cloud_balance_credits"] = "0"
        out = sanitize_settings_for_client(guest_raw)
        out["web_multi_user"] = True
        out["web_guest_readonly"] = True
        return out

    @app.get("/api/settings")
    def get_settings() -> dict[str, Any]:
        if _is_guest_ro():
            client_settings = _sanitize_guest_showcase_settings()
        else:
            client_settings = sanitize_settings_for_client(_cur_db().get_all_settings())
            client_settings["web_multi_user"] = is_multi_user_web
            client_settings["web_guest_readonly"] = False
        return {
            "settings": client_settings,
            "providers": PROVIDER_CATALOG,
            "unrecommended_warning": UNRECOMMENDED_MODELS_WARNING,
        }

    @app.put("/api/settings")
    def put_settings(payload: SettingsUpdateRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        updates = _prepare_setting_updates(payload.values)
        updated = cur_db.update_settings(updates)
        client_settings = sanitize_settings_for_client(updated)
        client_settings["web_multi_user"] = is_multi_user_web
        client_settings["web_guest_readonly"] = False
        return {
            "status": "ok",
            "settings": client_settings,
            "providers": PROVIDER_CATALOG,
            "unrecommended_warning": UNRECOMMENDED_MODELS_WARNING,
        }

    @app.post("/api/settings/test")
    async def test_api_connections() -> dict[str, Any]:
        cur_db = _require_writable_db()
        settings = cur_db.get_all_settings()
        return await _run_connectivity_checks(settings)

    @app.post("/api/settings/verify-and-save")
    async def verify_and_save_settings(payload: SettingsUpdateRequest) -> dict[str, Any]:
        """Verify connectivity on candidate settings first; persist only if all required checks pass."""
        cur_db = _require_writable_db()
        updates = _prepare_setting_updates(payload.values)
        candidate = dict(cur_db.get_all_settings())
        candidate.update(updates)
        results = await _run_connectivity_checks(candidate, target_provider_id=payload.verify_provider_id)
        check_keys = ["gemini", "deepseek", "bocha"]
        if "stress_tester" in results:
            check_keys.append("stress_tester")
        all_ok = all(bool((results.get(k) or {}).get("ok")) for k in check_keys)
        if not all_ok:
            return {
                "ok": False,
                "saved": False,
                "results": results,
            }
        updated = cur_db.update_settings(updates)
        client_settings = sanitize_settings_for_client(updated)
        client_settings["web_multi_user"] = is_multi_user_web
        client_settings["web_guest_readonly"] = False
        return {
            "ok": True,
            "saved": True,
            "settings": client_settings,
            "results": results,
        }

    async def _finish_cloud_auth(
        auth_path: str,
        payload: CloudAuthRequest,
        request: Request,
    ) -> Response:
        cur_before = _cur_db()
        was_guest_ro = _is_guest_ro()
        base_fallback = (
            os.getenv("CLOUD_BASE_URL")
            or (public_db.get_all_settings().get("cloud_base_url") if was_guest_ro else cur_before.get_all_settings().get("cloud_base_url"))
            or "https://stop-dreaming.com/lights-pay"
        )
        base = (payload.cloud_base_url or base_fallback).strip().rstrip("/")
        fwd_headers, enriched_meta = _extract_incoming_client_context(request, payload.client_meta)
        data = await _cloud_http_request(
            "POST",
            auth_path,
            base_url=base,
            json_body={"email": payload.email, "password": payload.password, "client_meta": enriched_meta},
            extra_headers=fwd_headers,
        )
        user = data.get("user") or {}
        tok = str(data.get("token") or "")
        uid = int(user.get("id") or 0)
        bal = int(user.get("balance_credits") or 0)

        if is_multi_user_web and uid > 0:
            target_db = _get_user_db(uid)
            # If this browser previously kept a local guest copy for the same user (or unassigned), carry it in when user_db is empty
            if not was_guest_ro and cur_before is not public_db and cur_before is not target_db:
                g_settings = cur_before.get_all_settings()
                g_bound = (g_settings.get("last_bound_user_id") or "").strip()
                t_snap = export_local_portfolio_snapshot(target_db)
                if (
                    g_settings.get("local_portfolio_dirty") == "1"
                    and g_bound in {"", str(uid)}
                    and not t_snap["watchlist"]
                    and not t_snap["trades"]
                ):
                    g_snap = export_local_portfolio_snapshot(cur_before)
                    apply_cloud_portfolio_snapshot(target_db, g_snap["watchlist"], g_snap["trades"], 0)
                    g_delibs = export_local_deliberation_upserts(cur_before)
                    if g_delibs:
                        apply_cloud_deliberation_changes(target_db, g_delibs, 0)
                    target_db.update_settings({"local_portfolio_dirty": "1"})
            t_settings = target_db.get_all_settings()
            t_snap_now = export_local_portfolio_snapshot(target_db)
            can_seed = bool(
                t_settings.get("local_portfolio_dirty") == "1"
                or t_snap_now["watchlist"]
                or t_snap_now["trades"]
            )
        else:
            target_db = public_db
            cur_s0 = target_db.get_all_settings()
            prev_bound = (cur_s0.get("last_bound_user_id") or "").strip()
            can_seed = prev_bound in {"", str(uid)}

        sync_res = await sync_portfolio_on_login_async(
            target_db,
            base_url=base,
            token=tok,
            user_id=uid or "",
            can_seed_cloud=can_seed,
            extra_headers=fwd_headers,
            transport=getattr(app.state, "cloud_http_transport", None),
        )

        cur_s = target_db.get_all_settings()
        has_byok = bool((cur_s.get("gemini_api_key") or "").strip() or (cur_s.get("reasoning_api_key") or "").strip())
        next_mode = "cloud" if (bal > 0 or not has_byok) else (cur_s.get("compute_mode") or "byok")
        updated = target_db.update_settings(
            {
                "compute_mode": next_mode,
                "cloud_base_url": base,
                "cloud_auth_token": tok,
                "cloud_user_id": str(uid) if uid else "",
                "last_bound_user_id": str(uid) if uid else "",
                "cloud_user_email": str(user.get("email") or payload.email.strip().lower()),
                "cloud_balance_credits": str(bal),
            }
        )
        me = await _cloud_http_request("GET", "/v1/auth/me", base_url=base, token=tok, extra_headers=fwd_headers)
        final_user = me.get("user") or user
        if is_multi_user_web and tok and isinstance(final_user, dict) and final_user.get("id"):
            _token_session_cache[tok] = (time.monotonic() + 90.0, final_user)

        client_settings = sanitize_settings_for_client(updated)
        client_settings["web_multi_user"] = is_multi_user_web
        client_settings["web_guest_readonly"] = False

        body = {
            "status": "ok",
            "user": final_user,
            "store_url": me.get("store_url") or base,
            "portfolio_sync": sync_res,
            "settings": client_settings,
        }
        resp = JSONResponse(content=body)
        if is_multi_user_web and tok:
            is_https = (request.headers.get("X-Forwarded-Proto") or request.url.scheme or "").lower() == "https"
            resp.set_cookie(
                key=LO_WEB_TOKEN_COOKIE,
                value=tok,
                max_age=30 * 86400,
                httponly=True,
                samesite="lax",
                secure=is_https,
                path="/",
            )
            resp.delete_cookie(LO_WEB_GUEST_COOKIE, path="/")
        return resp

    @app.post("/api/cloud/register")
    async def api_cloud_register(payload: CloudAuthRequest, request: Request) -> Response:
        return await _finish_cloud_auth("/v1/auth/register", payload, request)

    @app.post("/api/cloud/login")
    async def api_cloud_login(payload: CloudAuthRequest, request: Request) -> Response:
        return await _finish_cloud_auth("/v1/auth/login", payload, request)

    @app.get("/api/cloud/me")
    async def api_cloud_me(request: Request) -> dict[str, Any]:
        if _is_guest_ro():
            default_base = (
                os.getenv("CLOUD_BASE_URL")
                or public_db.get_all_settings().get("cloud_base_url")
                or "https://stop-dreaming.com/lights-pay"
            ).strip().rstrip("/")
            return {"logged_in": False, "store_url": default_base}
        cur_db = _cur_db()
        cur = cur_db.get_all_settings()
        tok = (cur.get("cloud_auth_token") or "").strip()
        base = (cur.get("cloud_base_url") or "https://stop-dreaming.com/lights-pay").strip().rstrip("/")
        if not tok:
            return {"logged_in": False, "store_url": base}
        fwd_headers, _ = _extract_incoming_client_context(request)
        try:
            me = await _cloud_http_request("GET", "/v1/auth/me", base_url=base, token=tok, extra_headers=fwd_headers)
            user = me.get("user") or {}
            cur_db.update_settings(
                {
                    "cloud_user_email": str(user.get("email") or ""),
                    "cloud_user_id": str(user.get("id") or cur.get("cloud_user_id") or ""),
                    "cloud_balance_credits": str(int(user.get("balance_credits") or 0)),
                }
            )
            synced = await pull_cloud_portfolio_if_updated_async(
                cur_db,
                base_url=base,
                token=tok,
                force=True,
                extra_headers=fwd_headers,
                transport=getattr(app.state, "cloud_http_transport", None),
            )
            return {
                "logged_in": True,
                "user": user,
                "store_url": me.get("store_url") or base,
                "ledger": me.get("ledger") or [],
                "portfolio_synced": synced,
            }
        except HTTPException as exc:
            if exc.status_code == 401:
                cur_db.update_settings({"cloud_auth_token": "", "cloud_balance_credits": "0"})
                return {"logged_in": False, "store_url": base}
            raise

    @app.post("/api/cloud/logout")
    def api_cloud_logout(
        request: Request,
        payload: CloudLogoutRequest | None = None,
    ) -> Response:
        keep_local = bool(payload.keep_local_data) if payload is not None else False
        cur_db = _cur_db()

        if is_multi_user_web:
            old_tok = (request.cookies.get(LO_WEB_TOKEN_COOKIE) or "").strip()
            if old_tok:
                _token_session_cache.pop(old_tok, None)

            if keep_local and not _is_guest_ro():
                snap = export_local_portfolio_snapshot(cur_db)
                delib_snap = export_local_deliberation_upserts(cur_db)
                prev_uid = (cur_db.get_all_settings().get("cloud_user_id") or "").strip()
                guest_sid = secrets.token_hex(16)
                g_db = _get_guest_db(guest_sid)
                apply_cloud_portfolio_snapshot(g_db, snap["watchlist"], snap["trades"], 0)
                if delib_snap:
                    apply_cloud_deliberation_changes(g_db, delib_snap, 0)
                    with g_db.connect() as gconn:
                        gconn.execute("UPDATE cloud_sync_map SET synced_rev = 0")
                g_updated = g_db.update_settings(
                    {
                        "compute_mode": "byok",
                        "cloud_auth_token": "",
                        "cloud_user_email": "",
                        "cloud_user_id": "",
                        "cloud_balance_credits": "0",
                        "cloud_portfolio_revision": "0",
                        "cloud_deliberation_revision": "0",
                        "local_portfolio_dirty": "1" if (snap["watchlist"] or snap["trades"] or delib_snap) else "",
                        "last_bound_user_id": prev_uid,
                    }
                )
                client_settings = sanitize_settings_for_client(g_updated)
                client_settings["web_multi_user"] = True
                client_settings["web_guest_readonly"] = False
                resp = JSONResponse(
                    content={"status": "ok", "kept_local_data": True, "settings": client_settings}
                )
                is_https = (request.headers.get("X-Forwarded-Proto") or request.url.scheme or "").lower() == "https"
                resp.delete_cookie(LO_WEB_TOKEN_COOKIE, path="/")
                resp.set_cookie(
                    key=LO_WEB_GUEST_COOKIE,
                    value=guest_sid,
                    max_age=30 * 86400,
                    httponly=True,
                    samesite="lax",
                    secure=is_https,
                    path="/",
                )
                return resp

            resp = JSONResponse(
                content={
                    "status": "ok",
                    "kept_local_data": False,
                    "settings": _sanitize_guest_showcase_settings(),
                }
            )
            resp.delete_cookie(LO_WEB_TOKEN_COOKIE, path="/")
            resp.delete_cookie(LO_WEB_GUEST_COOKIE, path="/")
            return resp

        if not keep_local:
            clear_local_personal_portfolio(cur_db)
        updated = cur_db.update_settings(
            {
                "compute_mode": "byok",
                "cloud_auth_token": "",
                "cloud_user_email": "",
                "cloud_user_id": "",
                "cloud_balance_credits": "0",
                "cloud_portfolio_revision": "0",
                "cloud_deliberation_revision": "0",
            }
        )
        client_settings = sanitize_settings_for_client(updated)
        client_settings["web_multi_user"] = False
        client_settings["web_guest_readonly"] = False
        return JSONResponse(
            content={"status": "ok", "kept_local_data": keep_local, "settings": client_settings}
        )

    @app.get("/api/usage/summary")
    def get_usage_summary() -> dict[str, Any]:
        """Return latest-operation delta and cumulative token & CNY cost breakdown across all operations."""
        if _is_guest_ro():
            summary = aggregate_usage_summaries([])
            summary["compute_mode"] = "byok"
            summary["cloud_account"] = {"logged_in": False, "email": "", "balance_credits": 0}
            summary["active_providers"] = {
                "provider_id": "gemini",
                "provider_name": "Gemini",
                "reasoning": "gemini",
                "stress_tester": "gemini",
                "stress_tester_name": "Gemini",
                "cleaning": "gemini",
                "search": "gemini_search",
            }
            return summary

        cur_db = _cur_db()
        cur_db.sync_unlogged_predictions_to_usage_events()
        with cur_db.connect() as conn:
            rows = conn.execute(
                """
                SELECT u.id, u.op_type, u.op_label, u.symbol,
                       COALESCE(NULLIF(u.stock_name, ''), w.name, u.symbol) AS stock_name,
                       u.ref_id, u.token_usage_json, u.created_at
                FROM usage_events u
                LEFT JOIN watchlist w ON u.symbol = w.symbol
                ORDER BY u.id DESC
                """
            ).fetchall()
        summary = aggregate_usage_summaries([dict(r) for r in rows])
        settings = cur_db.get_all_settings()
        summary["compute_mode"] = (settings.get("compute_mode") or "byok").strip().lower()
        summary["cloud_account"] = {
            "logged_in": bool((settings.get("cloud_auth_token") or "").strip()),
            "email": settings.get("cloud_user_email") or "",
            "balance_credits": int(settings.get("cloud_balance_credits") or 0),
        }
        active_pid = resolve_active_provider_id(settings)
        active_spec = PROVIDER_BY_ID.get(active_pid, {})
        stress_pid = resolve_stress_tester_provider_id(settings)
        stress_spec = PROVIDER_BY_ID.get(stress_pid, {})
        summary["active_providers"] = {
            "provider_id": active_pid,
            "provider_name": active_spec.get("name", "Gemini"),
            "reasoning": settings.get("reasoning_provider", "gemini"),
            "stress_tester": stress_pid,
            "stress_tester_name": stress_spec.get("name", active_spec.get("name", "Gemini")),
            "cleaning": settings.get("cleaning_provider", active_pid),
            "search": settings.get("search_provider", active_spec.get("search_provider_id", "gemini_search")),
        }
        return summary

    @app.get("/api/prompts")
    def api_get_prompts() -> dict[str, Any]:
        from src.prompts_registry import serialize_prompts_for_client

        return serialize_prompts_for_client(public_db if _is_guest_ro() else _cur_db())

    @app.put("/api/prompts")
    def api_save_prompts(payload: PromptsUpdateRequest) -> dict[str, Any]:
        cur_db = _require_writable_db()
        from src.prompts_registry import save_prompt_overrides_to_db

        return save_prompt_overrides_to_db(cur_db, payload.overrides)

    @app.post("/api/prompts/reset")
    def api_reset_prompts(payload: PromptResetRequest | None = None) -> dict[str, Any]:
        cur_db = _require_writable_db()
        from src.prompts_registry import reset_prompt_overrides_in_db

        return reset_prompt_overrides_in_db(cur_db, key=payload.key if payload else None)

    return app
