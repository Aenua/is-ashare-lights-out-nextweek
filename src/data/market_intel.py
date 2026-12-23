"""Stage 2 A-share multi-source market intelligence engine.

Implements 15+ core free endpoints inspired by 数据接口.md with:
- Async concurrency
- Local SQLite TTL caching (shared market-wide data cached across stocks)
- Explicit `status: ok | partial | failed` (never fabricating 0 for missing data)
- `trust_env=False` so Gemini proxy never interferes with domestic endpoints
"""

from __future__ import annotations

import asyncio
import json
import logging
import re
import weakref
from datetime import datetime, timedelta
from typing import Any

import httpx

from src.data.indicators import compute_chip_distribution, compute_technical_indicators, compute_weekly_structure
from src.data.kline import fetch_tx_kline_async
from src.data.quotes import DEFAULT_HEADERS, fetch_tencent_quotes
from src.data.symbols import normalize_a_share_symbol
from src.db import Database

logger = logging.getLogger(__name__)

EM_HEADERS = {
    "User-Agent": DEFAULT_HEADERS["User-Agent"],
    "Referer": "https://quote.eastmoney.com/",
}


def _em_secid(code: str, market: str) -> str:
    if market == "hk":
        return f"116.{code}"
    return f"1.{code}" if market == "sh" else f"0.{code}"


_PUSH2_SEMAPHORES: "weakref.WeakKeyDictionary[asyncio.AbstractEventLoop, asyncio.Semaphore]" = weakref.WeakKeyDictionary()
_EM_API_SEMAPHORES: "weakref.WeakKeyDictionary[asyncio.AbstractEventLoop, asyncio.Semaphore]" = weakref.WeakKeyDictionary()
_MARKET_CTX_LOCKS: "weakref.WeakKeyDictionary[asyncio.AbstractEventLoop, asyncio.Lock]" = weakref.WeakKeyDictionary()


def _get_push2_semaphore() -> asyncio.Semaphore:
    loop = asyncio.get_running_loop()
    sem = _PUSH2_SEMAPHORES.get(loop)
    if sem is None:
        sem = asyncio.Semaphore(3)
        _PUSH2_SEMAPHORES[loop] = sem
    return sem


def _get_em_api_semaphore() -> asyncio.Semaphore:
    loop = asyncio.get_running_loop()
    sem = _EM_API_SEMAPHORES.get(loop)
    if sem is None:
        sem = asyncio.Semaphore(8)
        _EM_API_SEMAPHORES[loop] = sem
    return sem


def _get_market_ctx_lock() -> asyncio.Lock:
    loop = asyncio.get_running_loop()
    lock = _MARKET_CTX_LOCKS.get(loop)
    if lock is None:
        lock = asyncio.Lock()
        _MARKET_CTX_LOCKS[loop] = lock
    return lock


async def _get_json(url: str, params: dict[str, Any] | None = None, headers: dict[str, str] | None = None, timeout: float = 10.0) -> Any:
    is_push2 = any(
        host in url
        for host in (
            "push2.eastmoney.com/",
            "push2delay.eastmoney.com/",
            "push2his.eastmoney.com/",
            "push2ex.eastmoney.com/",
        )
    )
    is_em_api = (not is_push2) and ("eastmoney.com/" in url)
    if "push2.eastmoney.com/" in url:
        delay_url = url.replace("push2.eastmoney.com/", "push2delay.eastmoney.com/", 1)
        attempts = [url, delay_url, delay_url]
    elif "push2delay.eastmoney.com/" in url:
        primary_url = url.replace("push2delay.eastmoney.com/", "push2.eastmoney.com/", 1)
        attempts = [url, primary_url, url]
    elif is_push2 or is_em_api:
        attempts = [url, url, url]
    else:
        attempts = [url, url]

    last_exc: Exception | None = None
    for idx, target_url in enumerate(attempts):
        try:
            if is_push2:
                async with _get_push2_semaphore():
                    async with httpx.AsyncClient(
                        timeout=timeout,
                        trust_env=False,
                        follow_redirects=True,
                        headers=headers or EM_HEADERS,
                    ) as client:
                        resp = await client.get(target_url, params=params)
                        resp.raise_for_status()
                        return resp.json()
            elif is_em_api:
                async with _get_em_api_semaphore():
                    async with httpx.AsyncClient(
                        timeout=timeout,
                        trust_env=False,
                        follow_redirects=True,
                        headers=headers or EM_HEADERS,
                    ) as client:
                        resp = await client.get(target_url, params=params)
                        resp.raise_for_status()
                        return resp.json()
            else:
                async with httpx.AsyncClient(
                    timeout=timeout,
                    trust_env=False,
                    follow_redirects=True,
                    headers=headers or EM_HEADERS,
                ) as client:
                    resp = await client.get(target_url, params=params)
                    resp.raise_for_status()
                    return resp.json()
        except httpx.HTTPStatusError as exc:
            last_exc = exc
            # Do not retry client 4xx errors (e.g., 404 retired endpoints)
            if exc.response is not None and 400 <= exc.response.status_code < 500:
                raise
        except (httpx.HTTPError, ValueError) as exc:
            last_exc = exc
        if idx + 1 < len(attempts):
            await asyncio.sleep(0.32 * (idx + 1))

    assert last_exc is not None
    raise last_exc


async def _get_sina_hq_text(url: str, timeout: float = 8.0) -> str:
    headers = {**DEFAULT_HEADERS, "Referer": "https://finance.sina.com.cn/"}
    last_exc: Exception | None = None
    for idx in range(2):
        try:
            async with httpx.AsyncClient(timeout=timeout, trust_env=False, headers=headers) as client:
                resp = await client.get(url)
                resp.raise_for_status()
                return resp.content.decode("gbk", errors="replace")
        except httpx.HTTPError as exc:
            last_exc = exc
        if idx == 0:
            await asyncio.sleep(0.35)
    assert last_exc is not None
    raise last_exc


def _cache_get(db: Database | None, key: str) -> dict[str, Any] | None:
    if db is None:
        return None
    now = datetime.now().isoformat(timespec="seconds")
    with db.connect() as conn:
        row = conn.execute(
            "SELECT payload_json, expires_at FROM data_cache WHERE cache_key = ?",
            (key,),
        ).fetchone()
    if not row or row["expires_at"] < now:
        return None
    try:
        return json.loads(row["payload_json"])
    except Exception:
        return None


def _cache_set(db: Database | None, key: str, payload: dict[str, Any], ttl_seconds: int) -> None:
    if db is None:
        return
    now = datetime.now()
    expires = now + timedelta(seconds=ttl_seconds)
    with db.connect() as conn:
        conn.execute(
            """
            INSERT INTO data_cache (cache_key, payload_json, fetched_at, expires_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(cache_key) DO UPDATE SET
                payload_json = excluded.payload_json,
                fetched_at = excluded.fetched_at,
                expires_at = excluded.expires_at
            """,
            (key, json.dumps(payload, ensure_ascii=False), now.isoformat(timespec="seconds"), expires.isoformat(timespec="seconds")),
        )


# ==============================================================================
# 1. Market-Wide Shared Endpoints (A-share indices, A50/FX, Breadth, Limit-up, Boards, CLS)
# ==============================================================================


async def fetch_global_benchmarks() -> dict[str, Any]:
    codes = ["sh000001", "sz399001", "sz399006", "sh000300", "sh000688", "hkHSI", "hkHSTECH", "usDJI", "usIXIC"]
    try:
        quotes = await asyncio.to_thread(fetch_tencent_quotes, codes, 8.0)
        items = [
            {
                "code": c,
                "name": quotes[c]["name"],
                "price": quotes[c]["price"],
                "change_pct": quotes[c]["change_pct"],
            }
            for c in codes
            if c in quotes
        ]
        if not items:
            return {"status": "failed", "source": "tx_quotes_batch", "error": "未获取到基准指数"}
        return {"status": "ok", "source": "tx_quotes_batch", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "tx_quotes_batch", "error": str(exc)}


async def fetch_a50_and_fx() -> dict[str, Any]:
    """Fetch FTSE China A50 futures & USD/CNY exchange rate via Sina."""
    url = "https://hq.sinajs.cn/list=hf_CHA50CFD,fx_susdcny,fx_susdcnh"
    try:
        text = await _get_sina_hq_text(url, timeout=8.0)
        result: dict[str, Any] = {}
        for line in text.splitlines():
            if '="' not in line:
                continue
            key_part, rest = line.split('="', 1)
            parts = rest.rstrip('";').split(",")
            if "CHA50CFD" in key_part and len(parts) >= 8:
                price = float(parts[0]) if parts[0] else None
                prev = float(parts[7]) if parts[7] else None
                pct = round(((price - prev) / prev) * 100, 2) if (price and prev) else None
                result["a50"] = {"price": price, "prev_close": prev, "change_pct": pct}
            elif "susdcny" in key_part.lower() and len(parts) >= 9:
                px = float(parts[1]) if parts[1] else None
                prev_fx = float(parts[3]) if parts[3] else None
                fx_pct = round(((px - prev_fx) / prev_fx) * 100.0, 2) if (px and prev_fx) else None
                result["usdcny"] = {"price": px, "prev_close": prev_fx, "change_pct": fx_pct, "time": parts[0]}
            elif "susdcnh" in key_part.lower() and len(parts) >= 9:
                px = float(parts[1]) if parts[1] else None
                prev_fx = float(parts[3]) if parts[3] else None
                fx_pct = round(((px - prev_fx) / prev_fx) * 100.0, 2) if (px and prev_fx) else None
                result["usdcnh"] = {"price": px, "prev_close": prev_fx, "change_pct": fx_pct, "time": parts[0]}
        if not result:
            return {"status": "failed", "source": "sina_a50_fx", "error": "A50/汇率返回为空"}
        return {"status": "ok", "source": "sina_a50_fx", "data": result}
    except Exception as exc:
        return {"status": "failed", "source": "sina_a50_fx", "error": str(exc)}


async def fetch_market_breadth_and_emotion() -> dict[str, Any]:
    """Fetch A-share limit-up / broken-board / limit-down pools & yesterday limit-up performance (BK0815)."""
    # Roll back pre-open (<09:30) weekdays and weekends to the latest completed A-share session
    d = datetime.now()
    if d.weekday() < 5 and (d.hour * 60 + d.minute) < (9 * 60 + 30):
        d -= timedelta(days=1)
    while d.weekday() >= 5:
        d -= timedelta(days=1)
    target_date_str = d.strftime("%Y%m%d")
    pools: dict[str, Any] = {}
    errors: list[str] = []

    async def _fetch_pool(endpoint: str, label: str) -> list[dict[str, Any]]:
        url = f"https://push2ex.eastmoney.com/{endpoint}"
        params = {
            "ut": "7eea3edcaed734bea9cbfc24409ed989",
            "dpt": "wz.ztzt",
            "Pageindex": "0",
            "pagesize": "150",
            "sort": "fbt:asc",
            "date": target_date_str,
        }
        try:
            data = await _get_json(url, params=params, timeout=8.0)
            return ((data.get("data") or {}).get("pool")) or []
        except Exception as exc:
            errors.append(f"{label}:{exc}")
            return []

    async def _fetch_yzt_board_pct() -> float | None:
        """Fetch yesterday limit-up avg change % via Eastmoney BK0815, auto-fallback to CLS emotion API."""
        url = "https://push2.eastmoney.com/api/qt/stock/get"
        params = {"fltt": "2", "invt": "2", "secid": "90.BK0815", "fields": "f57,f58,f43,f170"}
        try:
            data = await _get_json(url, params=params, timeout=6.0)
            val = (data.get("data") or {}).get("f170")
            if val not in (None, "-", ""):
                return round(float(val), 2)
        except Exception:
            pass
        # Automatic fallback: Cailianpress official A-share emotion endpoint (`performance` = yesterday limit-up avg %)
        try:
            cls_data = await _get_json(
                "https://x-quote.cls.cn/v2/quote/a/stock/emotion",
                params={"app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                headers={**DEFAULT_HEADERS, "Referer": "https://www.cls.cn/"},
                timeout=6.0,
            )
            perf = str(((cls_data.get("data") or {}).get("performance")) or "").replace("%", "").strip()
            if perf:
                return round(float(perf), 2)
        except Exception as exc:
            errors.append(f"昨日涨停板块:{exc}")
        return None

    zt, zb, dt, yzt_avg_pct = await asyncio.gather(
        _fetch_pool("getTopicZTPool", "涨停池"),
        _fetch_pool("getTopicZBPool", "炸板池"),
        _fetch_pool("getTopicDTPool", "跌停池"),
        _fetch_yzt_board_pct(),
    )

    zt_count = len(zt)
    zb_count = len(zb)
    dt_count = len(dt)
    bomb_rate = round((zb_count / (zt_count + zb_count)) * 100.0, 1) if (zt_count + zb_count) > 0 else None
    max_boards = max((int(item.get("lbc") or 1) for item in zt), default=0)

    # Hot themes from limit-up industries
    theme_counts: dict[str, int] = {}
    for item in zt:
        ind = str(item.get("hybk") or "").strip()
        if ind:
            theme_counts[ind] = theme_counts.get(ind, 0) + 1
    top_themes = sorted(theme_counts.items(), key=lambda x: x[1], reverse=True)[:8]

    pools = {
        "session_date": f"{target_date_str[:4]}-{target_date_str[4:6]}-{target_date_str[6:8]}",
        "limit_up_count": zt_count,
        "broken_board_count": zb_count,
        "limit_down_count": dt_count,
        "bomb_rate_pct": bomb_rate,
        "max_consecutive_boards": max_boards,
        "yesterday_limit_up_avg_pct": yzt_avg_pct,
        "top_limit_up_industries": [{"industry": k, "count": v} for k, v in top_themes],
    }

    if zt_count == 0 and zb_count == 0 and dt_count == 0 and errors:
        # Automatic fallback: Cailianpress official A-share short-line emotion snapshot
        try:
            cls_data = await _get_json(
                "https://x-quote.cls.cn/v2/quote/a/stock/emotion",
                params={"app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                headers={**DEFAULT_HEADERS, "Referer": "https://www.cls.cn/"},
                timeout=6.0,
            )
            cd = cls_data.get("data") or {}
            dis = cd.get("up_down_dis") or {}
            zt_fb = int(cd.get("up_ratio_num") or dis.get("up_num") or 0)
            zb_fb = int(cd.get("up_open_num") or 0)
            dt_fb = int(dis.get("down_num") or 0)
            if zt_fb > 0 or zb_fb > 0 or dt_fb > 0:
                bomb_fb = round((zb_fb / (zt_fb + zb_fb)) * 100.0, 1) if (zt_fb + zb_fb) > 0 else None
                perf_s = str(cd.get("performance") or "").replace("%", "").strip()
                yzt_fb = yzt_avg_pct if yzt_avg_pct is not None else (round(float(perf_s), 2) if perf_s else None)
                row2 = ((cd.get("limit_up_board") or {}).get("row2")) or []
                max_b_fb = 0
                for tier_idx, raw_cnt in enumerate(row2, start=1):
                    try:
                        if int(raw_cnt or 0) > 0:
                            max_b_fb = max(max_b_fb, tier_idx)
                    except (TypeError, ValueError):
                        pass
                return {
                    "status": "ok",
                    "source": "cls_shortline_emotion",
                    "data": {
                        "session_date": f"{target_date_str[:4]}-{target_date_str[4:6]}-{target_date_str[6:8]}",
                        "limit_up_count": zt_fb,
                        "broken_board_count": zb_fb,
                        "limit_down_count": dt_fb,
                        "bomb_rate_pct": bomb_fb,
                        "max_consecutive_boards": max_b_fb or (1 if zt_fb > 0 else 0),
                        "yesterday_limit_up_avg_pct": yzt_fb,
                        "top_limit_up_industries": [],
                    },
                    "errors": [],
                }
        except Exception as cls_exc:
            errors.append(f"CLS备用源:{cls_exc}")
        return {"status": "failed", "source": "em_shortline_emotion", "error": "; ".join(errors)}
    return {
        "status": "partial" if errors else "ok",
        "source": "em_shortline_emotion",
        "data": pools,
        "errors": errors,
    }


async def fetch_board_fund_flow() -> dict[str, Any]:
    """Fetch ALL Eastmoney industry sectors (all ~496 L1/L2/L3 boards) with exact 1d & 5d net main fund flow."""
    url = "https://push2.eastmoney.com/api/qt/clist/get"
    base_params = {
        "pz": "100",
        "po": "1",
        "np": "1",
        "fltt": "2",
        "invt": "2",
        "fid": "f62",
        "fs": "m:90+t:2",
        "fields": "f12,f14,f3,f62,f184,f109,f164",
    }

    async def _fetch_page(pn: int) -> dict[str, Any]:
        try:
            return await _get_json(url, params={**base_params, "pn": str(pn)}, timeout=8.0)
        except Exception:
            return {}

    try:
        # Fetch all 5 pages concurrently (~496 industry boards total) so mid-ranked sectors are NEVER missed
        pages = await asyncio.gather(*(_fetch_page(p) for p in range(1, 6)))
        total_boards = 0
        all_rows: list[dict[str, Any]] = []
        seen_codes: set[str] = set()
        for pg in pages:
            d = pg.get("data") or {}
            if not total_boards and d.get("total"):
                total_boards = int(d["total"])
            for row in d.get("diff") or []:
                code_b = str(row.get("f12") or "").strip()
                if not code_b or code_b in seen_codes or row.get("f62") in (None, "-"):
                    continue
                seen_codes.add(code_b)
                all_rows.append(
                    {
                        "code": code_b,
                        "name": str(row.get("f14") or "").strip(),
                        "change_pct": row.get("f3"),
                        "main_net_yi": round(float(row["f62"]) / 1e8, 2),
                        "main_ratio_pct": row.get("f184"),
                        "change_5d_pct": row.get("f109"),
                        "main_net_5d_yi": round(float(row["f164"]) / 1e8, 2) if row.get("f164") not in (None, "-") else None,
                    }
                )
        if not all_rows:
            # Automatic fallback: CLS industry plates + Sina industry fund flow when Eastmoney push2 is under maintenance
            cls_headers = {**DEFAULT_HEADERS, "Referer": "https://www.cls.cn/"}
            sina_headers = {**DEFAULT_HEADERS, "Referer": "https://finance.sina.com.cn/"}

            async def _fetch_cls_ind(pg_num: int) -> list[dict[str, Any]]:
                try:
                    d = await _get_json(
                        "https://x-quote.cls.cn/web_quote/plate/plate_list",
                        params={
                            "app": "CailianpressWeb",
                            "os": "web",
                            "page": str(pg_num),
                            "rever": "1",
                            "sv": "7.7.5",
                            "type": "industry",
                            "way": "main_fund_diff",
                        },
                        headers=cls_headers,
                        timeout=6.0,
                    )
                    return ((d.get("data") or {}).get("plate_data")) or []
                except Exception:
                    return []

            async def _fetch_sina_ind() -> list[dict[str, Any]]:
                try:
                    d = await _get_json(
                        "https://vip.stock.finance.sina.com.cn/quotes_service/api/json_v2.php/MoneyFlow.ssl_bkzj_bk",
                        params={"page": "1", "num": "120", "sort": "netamount", "asc": "0", "fenlei": "0"},
                        headers=sina_headers,
                        timeout=6.0,
                    )
                    return d if isinstance(d, list) else []
                except Exception:
                    return []

            cls_pages = await asyncio.gather(*(_fetch_cls_ind(p) for p in range(1, 5)), _fetch_sina_ind())
            sina_rows = cls_pages[-1]
            seen_names_fb: set[str] = set()
            for pg_rows in cls_pages[:-1]:
                for row in pg_rows:
                    raw_nm = str(row.get("secu_name") or "").strip()
                    nm = raw_nm[:-2] if raw_nm.endswith("行业") and len(raw_nm) > 3 else raw_nm
                    if not nm or nm in seen_names_fb or row.get("main_fund_diff") is None:
                        continue
                    seen_names_fb.add(nm)
                    chg = row.get("change")
                    all_rows.append(
                        {
                            "code": str(row.get("secu_code") or nm),
                            "name": nm,
                            "change_pct": round(float(chg) * 100.0, 2) if chg not in (None, "") else None,
                            "main_net_yi": round(float(row["main_fund_diff"]) / 1e8, 2),
                            "main_ratio_pct": None,
                            "change_5d_pct": None,
                            "main_net_5d_yi": None,
                        }
                    )
            for row in sina_rows:
                raw_nm = str(row.get("name") or "").strip()
                nm = raw_nm[:-2] if raw_nm.endswith("行业") and len(raw_nm) > 3 else raw_nm
                if not nm or nm in seen_names_fb or row.get("netamount") in (None, ""):
                    continue
                seen_names_fb.add(nm)
                chg = row.get("avg_changeratio")
                rat = row.get("ratioamount")
                all_rows.append(
                    {
                        "code": str(row.get("category") or nm),
                        "name": nm,
                        "change_pct": round(float(chg) * 100.0, 2) if chg not in (None, "") else None,
                        "main_net_yi": round(float(row["netamount"]) / 1e8, 2),
                        "main_ratio_pct": round(float(rat) * 100.0, 2) if rat not in (None, "") else None,
                        "change_5d_pct": None,
                        "main_net_5d_yi": None,
                    }
                )
            if not all_rows:
                return {"status": "failed", "source": "em_board_fund_flow", "error": "板块资金流主备源均返回为空"}
            source_used = "cls_sina_board_fund_flow"
        else:
            source_used = "em_board_fund_flow"
        # Sort deterministically by 1d net flow descending and assign exact rank 1..N
        all_rows.sort(key=lambda x: x["main_net_yi"], reverse=True)
        for idx, b in enumerate(all_rows, start=1):
            b["rank"] = idx
        return {
            "status": "ok",
            "source": source_used,
            "total_boards": total_boards or len(all_rows),
            "top_inflow": all_rows[:8],
            "top_outflow": list(reversed(all_rows[-8:])),
            "all_boards": all_rows,
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_board_fund_flow", "error": str(exc)}


_CONCEPT_SKIP_WORDS = (
    "昨日", "百元", "破净", "破发", "破增发", "高股息", "含可转债", "标准普尔", "标普", "富时罗素", "富时", "MSCI",
    "沪股通", "深股通", "融资融券", "转融券", "基金重仓", "基金减仓", "基金增仓", "机构重仓", "证金持股", "央视50",
    "HS300", "上证", "深证", "深成", "中证", "创业板", "科创", "板块", "预盈", "预增", "预减",
    "大盘股", "中盘股", "小盘股", "微盘股", "低价股", "高价股", "超跌", "高市盈率", "低市盈率",
    "风格", "回购", "首亏", "扭亏", "续亏", "近期新高", "近期新低", "中报", "三季报", "一季报", "年报", "股权激励",
    "百日", "趋势股", "参股", "AB股", "AH股", "注册制", "次新", "ST", "退市",
)


def _is_pseudo_concept_name(name: str) -> bool:
    """Return True if an Eastmoney concept label is actually an index/style/statistical meta-tag rather than a theme."""
    nm = (name or "").strip()
    return not nm or any(skip in nm for skip in _CONCEPT_SKIP_WORDS)


async def fetch_concept_fund_flow() -> dict[str, Any]:
    """Fetch Eastmoney hot concept theme 1d & 5d net main fund flow ranking (both top inflow & top outflow)."""
    url = "https://push2.eastmoney.com/api/qt/clist/get"
    base_params = {
        "pn": "1",
        "pz": "120",
        "np": "1",
        "fltt": "2",
        "invt": "2",
        "fid": "f62",
        "fs": "m:90+t:3",
        "fields": "f12,f14,f3,f62,f109,f164",
    }

    def _parse(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
        out = []
        for row in rows:
            name = str(row.get("f14") or "").strip()
            if _is_pseudo_concept_name(name) or row.get("f62") in (None, "-"):
                continue
            out.append(
                {
                    "name": name,
                    "change_pct": row.get("f3"),
                    "main_net_yi": round(float(row["f62"]) / 1e8, 2),
                    "change_5d_pct": row.get("f109"),
                    "main_net_5d_yi": round(float(row["f164"]) / 1e8, 2) if row.get("f164") not in (None, "-") else None,
                }
            )
        return out

    try:
        in_data, out_data = await asyncio.gather(
            _get_json(url, params={**base_params, "po": "1"}, timeout=6.0),
            _get_json(url, params={**base_params, "po": "0"}, timeout=6.0),
        )
        in_rows = _parse(((in_data.get("data") or {}).get("diff")) or [])
        out_rows = _parse(((out_data.get("data") or {}).get("diff")) or [])
        if in_rows or out_rows:
            return {
                "status": "ok",
                "source": "em_concept_fund_flow",
                "top_inflow": in_rows[:6],
                "top_outflow": out_rows[:5],
            }
    except Exception:
        pass

    # Automatic fallback: CLS concept plates sorted by main_fund_diff (inflow & outflow)
    try:
        cls_headers = {**DEFAULT_HEADERS, "Referer": "https://www.cls.cn/"}
        cls_in, cls_out = await asyncio.gather(
            _get_json(
                "https://x-quote.cls.cn/web_quote/plate/plate_list",
                params={"app": "CailianpressWeb", "os": "web", "page": "1", "rever": "1", "sv": "7.7.5", "type": "concept", "way": "main_fund_diff"},
                headers=cls_headers,
                timeout=6.0,
            ),
            _get_json(
                "https://x-quote.cls.cn/web_quote/plate/plate_list",
                params={"app": "CailianpressWeb", "os": "web", "page": "1", "rever": "0", "sv": "7.7.5", "type": "concept", "way": "main_fund_diff"},
                headers=cls_headers,
                timeout=6.0,
            ),
        )

        def _parse_cls(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
            out = []
            for r in rows:
                nm = str(r.get("secu_name") or "").strip()
                if _is_pseudo_concept_name(nm) or r.get("main_fund_diff") is None:
                    continue
                chg = r.get("change")
                out.append(
                    {
                        "name": nm,
                        "change_pct": round(float(chg) * 100.0, 2) if chg not in (None, "") else None,
                        "main_net_yi": round(float(r["main_fund_diff"]) / 1e8, 2),
                        "change_5d_pct": None,
                        "main_net_5d_yi": None,
                    }
                )
            return out

        in_rows = _parse_cls(((cls_in.get("data") or {}).get("plate_data")) or [])
        out_rows = _parse_cls(((cls_out.get("data") or {}).get("plate_data")) or [])
        if not in_rows and not out_rows:
            return {"status": "failed", "source": "em_concept_fund_flow", "error": "概念板块资金流主备源均为空"}
        return {
            "status": "ok",
            "source": "cls_concept_fund_flow",
            "top_inflow": in_rows[:6],
            "top_outflow": out_rows[:5],
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_concept_fund_flow", "error": str(exc)}


async def fetch_style_indices() -> dict[str, Any]:
    """Fetch size-style benchmark indices (SSE50, CSI300, CSI500, CSI1000, CNI2000, BSE50) via Tencent primary + EM fallback."""
    tx_specs = [
        ("sh000016", "000016", "上证50"),
        ("sh000300", "000300", "沪深300"),
        ("sh000905", "000905", "中证500"),
        ("sh000852", "000852", "中证1000"),
        ("sz399303", "399303", "国证2000"),
        ("bj899050", "899050", "北证50"),
    ]
    items: list[dict[str, Any]] = []
    by_code: dict[str, dict[str, Any]] = {}
    source_used = "tx_style_indices"

    try:
        quotes = await asyncio.to_thread(fetch_tencent_quotes, [c for c, _, _ in tx_specs], 6.0)
        for tx_c, pure_c, fallback_nm in tx_specs:
            q = quotes.get(tx_c) or quotes.get(pure_c)
            if not q:
                continue
            item = {
                "code": pure_c,
                "name": str(q.get("name") or fallback_nm),
                "price": float(q["price"]) if q.get("price") is not None else None,
                "change_pct": float(q["change_pct"]) if q.get("change_pct") is not None else None,
                "amount_yi": round(float(q["amount_wan"]) / 1e4, 1) if q.get("amount_wan") is not None else None,
            }
            items.append(item)
            by_code[pure_c] = item
    except Exception:
        items = []

    if not items:
        source_used = "em_style_indices"
        url = "https://push2.eastmoney.com/api/qt/ulist.np/get"
        params = {
            "fltt": "2",
            "fields": "f12,f14,f2,f3,f6",
            "secids": "1.000016,1.000300,1.000905,1.000852,0.399303,0.899050",
        }
        try:
            data = await _get_json(url, params=params, timeout=6.0)
            diff = ((data.get("data") or {}).get("diff")) or []
            for r in diff:
                code_i = str(r.get("f12") or "")
                item = {
                    "code": code_i,
                    "name": str(r.get("f14") or ""),
                    "price": float(r["f2"]) if r.get("f2") not in (None, "-", "") else None,
                    "change_pct": float(r["f3"]) if r.get("f3") not in (None, "-", "") else None,
                    "amount_yi": round(float(r["f6"]) / 1e8, 1) if r.get("f6") not in (None, "-", "") else None,
                }
                items.append(item)
                by_code[code_i] = item
        except Exception as exc:
            return {"status": "failed", "source": "em_style_indices", "error": str(exc)}

    if not items:
        return {"status": "failed", "source": source_used, "error": "大小盘风格指数为空"}
    sz50 = (by_code.get("000016") or {}).get("change_pct")
    zz1000 = (by_code.get("000852") or {}).get("change_pct")
    spread = round(zz1000 - sz50, 2) if (sz50 is not None and zz1000 is not None) else None
    style_label = "大小盘均衡"
    if spread is not None:
        if spread >= 1.0:
            style_label = "中小盘明显占优"
        elif spread <= -1.0:
            style_label = "大盘权重明显占优"
    return {
        "status": "ok",
        "source": source_used,
        "items": items,
        "by_code": by_code,
        "small_minus_large_pct": spread,
        "style_label": style_label,
    }


async def fetch_index_futures_basis(style_res: dict[str, Any] | None = None) -> dict[str, Any]:
    """Fetch China index futures continuous contracts (IF/IH/IC/IM) and compute basis vs spot indices."""
    url = "https://hq.sinajs.cn/list=CFF_RE_IF0,CFF_RE_IH0,CFF_RE_IC0,CFF_RE_IM0"
    headers = {**DEFAULT_HEADERS, "Referer": "https://finance.sina.com.cn/"}
    spot_map = {
        "IF0": ("沪深300(IF)", "000300"),
        "IH0": ("上证50(IH)", "000016"),
        "IC0": ("中证500(IC)", "000905"),
        "IM0": ("中证1000(IM)", "000852"),
    }
    by_spot = (style_res or {}).get("by_code") or {}
    try:
        text = await _get_sina_hq_text(url, timeout=8.0)
        items = []
        for line in text.splitlines():
            if '="' not in line:
                continue
            key_part, rest = line.split('="', 1)
            body = rest.rstrip('";')
            if not body:
                continue
            parts = body.split(",")
            tag = key_part.split("CFF_RE_")[-1]
            if tag not in spot_map or len(parts) < 15:
                continue
            fut_price = float(parts[3]) if parts[3] else None
            prev_settle = float(parts[14]) if parts[14] else (float(parts[13]) if parts[13] else None)
            fut_pct = round(((fut_price - prev_settle) / prev_settle) * 100.0, 2) if (fut_price and prev_settle) else None
            label, spot_code = spot_map[tag]
            spot_price = (by_spot.get(spot_code) or {}).get("price")
            basis_pts = round(fut_price - spot_price, 2) if (fut_price and spot_price) else None
            basis_pct = round(((fut_price - spot_price) / spot_price) * 100.0, 2) if (fut_price and spot_price) else None
            items.append(
                {
                    "contract": tag,
                    "label": label,
                    "futures_price": round(fut_price, 2) if fut_price else None,
                    "futures_chg_pct": fut_pct,
                    "spot_price": round(spot_price, 2) if spot_price else None,
                    "basis_pts": basis_pts,
                    "basis_pct": basis_pct,
                }
            )
        if not items:
            return {"status": "failed", "source": "sina_index_futures", "error": "股指期货主力合约返回为空"}
        return {"status": "ok", "source": "sina_index_futures", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "sina_index_futures", "error": str(exc)}


async def fetch_market_margin_total() -> dict[str, Any]:
    """Fetch A-share market-wide total margin balance and 1d/3d/5d/10d net leverage inflow."""
    res = await fetch_datacenter_report(
        report_name="RPTA_RZRQ_LSHJ",
        filter_expr="",
        sort_col="dim_date",
        sort_type=-1,
        page_size=3,
        source_name="em_market_margin_total",
        columns="DIM_DATE,RZYE,RZYEZB,RZJME,RZJME3D,RZJME5D,RZJME10D,RQYE,RZRQYE",
    )
    if res["status"] != "ok" or not res["rows"]:
        return {"status": "failed", "source": "em_market_margin_total", "error": res.get("error") or "两市两融汇总为空"}
    r0 = res["rows"][0]

    def _yi(k: str) -> float | None:
        v = r0.get(k)
        return round(float(v) / 1e8, 2) if v not in (None, "") else None

    return {
        "status": "ok",
        "source": "em_market_margin_total",
        "data": {
            "date": str(r0.get("DIM_DATE") or "")[:10],
            "rz_balance_yi": _yi("RZYE"),
            "rz_ratio_circ_pct": round(float(r0["RZYEZB"]), 2) if r0.get("RZYEZB") is not None else None,
            "rz_net_1d_yi": _yi("RZJME"),
            "rz_net_3d_yi": _yi("RZJME3D"),
            "rz_net_5d_yi": _yi("RZJME5D"),
            "rz_net_10d_yi": _yi("RZJME10D"),
            "rq_balance_yi": _yi("RQYE"),
        },
    }


async def fetch_macro_rates_and_pmi() -> dict[str, Any]:
    """Fetch China/US 10Y treasury yields + official China PMI & CPI."""
    yield_res, pmi_res, cpi_res = await asyncio.gather(
        fetch_datacenter_report(
            report_name="RPTA_WEB_TREASURYYIELD",
            filter_expr="",
            sort_col="SOLAR_DATE",
            sort_type=-1,
            page_size=2,
            source_name="em_treasury_yield",
            columns="SOLAR_DATE,EMM00166466,EMG00001310",
        ),
        fetch_datacenter_report(
            report_name="RPT_ECONOMY_PMI",
            filter_expr="",
            sort_col="REPORT_DATE",
            sort_type=-1,
            page_size=2,
            source_name="em_china_pmi",
            columns="REPORT_DATE,MAKE_INDEX,NMAKE_INDEX",
        ),
        fetch_datacenter_report(
            report_name="RPT_ECONOMY_CPI",
            filter_expr="",
            sort_col="REPORT_DATE",
            sort_type=-1,
            page_size=2,
            source_name="em_china_cpi",
            columns="REPORT_DATE,NATIONAL_SAME,NATIONAL_SEQUENTIAL",
        ),
    )
    if yield_res["status"] != "ok" and pmi_res["status"] != "ok" and cpi_res["status"] != "ok":
        return {"status": "failed", "source": "em_macro_rates_pmi", "error": "宏观利率与PMI获取失败"}

    out: dict[str, Any] = {}
    if yield_res.get("rows"):
        y0 = yield_res["rows"][0]
        cn10 = round(float(y0["EMM00166466"]), 3) if y0.get("EMM00166466") is not None else None
        us10 = round(float(y0["EMG00001310"]), 3) if y0.get("EMG00001310") is not None else None
        out["rates_date"] = str(y0.get("SOLAR_DATE") or "")[:10]
        out["cn_10y_pct"] = cn10
        out["us_10y_pct"] = us10
        out["cn_us_spread_bp"] = int(round((cn10 - us10) * 100)) if (cn10 is not None and us10 is not None) else None
    if pmi_res.get("rows"):
        p0 = pmi_res["rows"][0]
        out["pmi_month"] = str(p0.get("REPORT_DATE") or "")[:7]
        out["mfg_pmi"] = round(float(p0["MAKE_INDEX"]), 1) if p0.get("MAKE_INDEX") is not None else None
        out["non_mfg_pmi"] = round(float(p0["NMAKE_INDEX"]), 1) if p0.get("NMAKE_INDEX") is not None else None
    if cpi_res.get("rows"):
        c0 = cpi_res["rows"][0]
        out["cpi_month"] = str(c0.get("REPORT_DATE") or "")[:7]
        out["cpi_yoy_pct"] = round(float(c0["NATIONAL_SAME"]), 2) if c0.get("NATIONAL_SAME") is not None else None
    return {"status": "ok", "source": "em_macro_rates_pmi", "data": out}


async def fetch_cls_telegraph(limit: int = 20) -> dict[str, Any]:
    """Fetch 7x24 A-share & global market flash news (Eastmoney 7x24 fast news)."""
    url = "https://np-weblist.eastmoney.com/comm/web/getFastNewsList"
    params = {
        "client": "web",
        "biz": "web_724",
        "fastColumn": "102",
        "sortEnd": "",
        "pageSize": str(limit),
        "req_trace": "1",
    }
    try:
        data = await _get_json(url, params=params, headers=EM_HEADERS, timeout=8.0)
        rows = ((data.get("data") or {}).get("fastNewsList")) or []
        items = []
        for r in rows[:limit]:
            title = (r.get("title") or "").strip()
            content = (r.get("summary") or "").strip()[:260]
            if not title and not content:
                continue
            items.append(
                {
                    "time": str(r.get("showTime") or "")[:16],
                    "level": str(r.get("pinglun_Num") or ""),
                    "title": title,
                    "content": content,
                }
            )
        if not items:
            return {"status": "failed", "source": "em_global_news", "error": "7x24 快讯返回为空"}
        return {"status": "ok", "source": "em_global_news", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "em_global_news", "error": str(exc)}


async def fetch_market_breadth_turnover() -> dict[str, Any]:
    """Fetch A-share market-wide turnover (SH+SZ) & advance/decline breadth via Eastmoney push2."""
    url = "https://push2.eastmoney.com/api/qt/ulist.np/get"
    params = {
        "fltt": "2",
        "fields": "f12,f14,f2,f3,f6,f104,f105,f106",
        "secids": "1.000001,0.399001,0.399006,1.000688",
    }
    try:
        data = await _get_json(url, params=params, timeout=8.0)
        diff = ((data.get("data") or {}).get("diff")) or []
        by_code = {str(r.get("f12")): r for r in diff}
        sh = by_code.get("000001") or {}
        sz = by_code.get("399001") or {}
        cyb = by_code.get("399006") or {}
        kc = by_code.get("000688") or {}

        def _f(obj: dict[str, Any], key: str) -> float:
            v = obj.get(key)
            return float(v) if v not in (None, "-", "") else 0.0

        def _i(obj: dict[str, Any], key: str) -> int:
            v = obj.get(key)
            return int(float(v)) if v not in (None, "-", "") else 0

        sh_amt_yi = round(_f(sh, "f6") / 1e8, 1)
        sz_amt_yi = round(_f(sz, "f6") / 1e8, 1)
        total_amt_yi = round(sh_amt_yi + sz_amt_yi, 1)
        up_count = _i(sh, "f104") + _i(sz, "f104")
        down_count = _i(sh, "f105") + _i(sz, "f105")
        flat_count = _i(sh, "f106") + _i(sz, "f106")
        total_stocks = up_count + down_count + flat_count
        if total_amt_yi > 0 or total_stocks > 0:
            return {
                "status": "ok",
                "source": "em_market_breadth",
                "data": {
                    "total_amount_yi": total_amt_yi,
                    "sh_amount_yi": sh_amt_yi,
                    "sz_amount_yi": sz_amt_yi,
                    "up_count": up_count,
                    "down_count": down_count,
                    "flat_count": flat_count,
                    "up_ratio_pct": round((up_count / total_stocks) * 100.0, 1) if total_stocks > 0 else None,
                    "cyb_up": _i(cyb, "f104"),
                    "cyb_down": _i(cyb, "f105"),
                    "cyb_amount_yi": round(_f(cyb, "f6") / 1e8, 1),
                    "kc50_up": _i(kc, "f104"),
                    "kc50_down": _i(kc, "f105"),
                },
            }
    except Exception:
        pass

    # Automatic fallback: Tencent turnover + CLS full-market breadth & board up/down counts
    try:
        cls_headers = {**DEFAULT_HEADERS, "Referer": "https://www.cls.cn/"}
        tx_q, cls_emo, cls_home = await asyncio.gather(
            asyncio.to_thread(fetch_tencent_quotes, ["sh000001", "sz399001", "sz399006"], 6.0),
            _get_json(
                "https://x-quote.cls.cn/v2/quote/a/stock/emotion",
                params={"app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                headers=cls_headers,
                timeout=6.0,
            ),
            _get_json(
                "https://x-quote.cls.cn/quote/index/home",
                params={"app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                headers=cls_headers,
                timeout=6.0,
            ),
        )
        sh_amt_yi = round(float((tx_q.get("sh000001") or {}).get("amount_wan") or 0.0) / 1e4, 1)
        sz_amt_yi = round(float((tx_q.get("sz399001") or {}).get("amount_wan") or 0.0) / 1e4, 1)
        cyb_amt_yi = round(float((tx_q.get("sz399006") or {}).get("amount_wan") or 0.0) / 1e4, 1)
        total_amt_yi = round(sh_amt_yi + sz_amt_yi, 1)

        dis = ((cls_emo.get("data") or {}).get("up_down_dis")) or {}
        up_count = int(dis.get("rise_num") or 0)
        down_count = int(dis.get("fall_num") or 0)
        flat_count = int(dis.get("flat_num") or 0)
        total_stocks = up_count + down_count + flat_count

        home_map = {str(x.get("secu_code") or ""): x for x in ((cls_home.get("data") or {}).get("index_quote") or [])}
        cyb_h = home_map.get("sz399006") or {}
        kc_h = home_map.get("sh000688") or {}
        if total_amt_yi <= 0 and total_stocks == 0:
            return {"status": "failed", "source": "em_market_breadth", "error": "两市成交额与涨跌家数主备源均为空"}
        return {
            "status": "ok",
            "source": "cls_tx_market_breadth",
            "data": {
                "total_amount_yi": total_amt_yi,
                "sh_amount_yi": sh_amt_yi,
                "sz_amount_yi": sz_amt_yi,
                "up_count": up_count,
                "down_count": down_count,
                "flat_count": flat_count,
                "up_ratio_pct": round((up_count / total_stocks) * 100.0, 1) if total_stocks > 0 else None,
                "cyb_up": int(cyb_h.get("up_num") or 0),
                "cyb_down": int(cyb_h.get("down_num") or 0),
                "cyb_amount_yi": cyb_amt_yi,
                "kc50_up": int(kc_h.get("up_num") or 0),
                "kc50_down": int(kc_h.get("down_num") or 0),
            },
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_market_breadth", "error": str(exc)}


async def fetch_global_macro_commodities() -> dict[str, Any]:
    """Fetch global macro barometers (Gold, WTI Crude, LME Copper, Philadelphia SOX, DXY) via Sina."""
    url = "https://hq.sinajs.cn/list=hf_GC,hf_CL,hf_CAD,gb_sox,DINIW"
    try:
        text = await _get_sina_hq_text(url, timeout=8.0)
        items: list[dict[str, Any]] = []
        for line in text.splitlines():
            if '="' not in line:
                continue
            key_part, rest = line.split('="', 1)
            body = rest.rstrip('";')
            if not body:
                continue
            parts = body.split(",")
            if any(tag in key_part for tag in ("hf_GC", "hf_CL", "hf_CAD")) and len(parts) >= 14:
                price = float(parts[0]) if parts[0] else None
                prev = float(parts[7]) if parts[7] else None
                pct = round(((price - prev) / prev) * 100.0, 2) if (price is not None and prev) else None
                items.append({"code": key_part.split("hq_str_")[-1], "name": parts[13] or key_part, "price": round(price, 2) if price is not None else None, "change_pct": pct})
            elif "gb_sox" in key_part and len(parts) >= 3:
                price = float(parts[1]) if parts[1] else None
                pct = float(parts[2]) if parts[2] else None
                items.append({"code": "gb_sox", "name": "费城半导体(SOX)", "price": round(price, 2) if price is not None else None, "change_pct": round(pct, 2) if pct is not None else None})
            elif "DINIW" in key_part and len(parts) >= 10:
                price = float(parts[1]) if parts[1] else None
                prev = float(parts[3]) if parts[3] else None
                pct = round(((price - prev) / prev) * 100.0, 2) if (price is not None and prev) else None
                items.append({"code": "DINIW", "name": "美元指数(DXY)", "price": round(price, 2) if price is not None else None, "change_pct": pct})
        if not items:
            return {"status": "failed", "source": "sina_global_macro", "error": "全球商品与宏观风向标为空"}
        return {"status": "ok", "source": "sina_global_macro", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "sina_global_macro", "error": str(exc)}


async def fetch_market_context(db: Database | None = None, use_cache: bool = True) -> dict[str, Any]:
    """Fetch or return cached market-wide A-share context shared across watchlist stocks.

    Uses a loop-scoped singleflight lock to prevent thundering-herd connection storms during
    multi-stock batches, and selectively heals any failed sub-source without poisoning the 10-minute cache.
    """
    cache_key = "market_context_v5"
    sub_fetchers: dict[str, Any] = {
        "benchmarks": fetch_global_benchmarks,
        "a50_and_fx": fetch_a50_and_fx,
        "market_breadth": fetch_market_breadth_turnover,
        "global_macro": fetch_global_macro_commodities,
        "shortline_emotion": fetch_market_breadth_and_emotion,
        "board_fund_flow": fetch_board_fund_flow,
        "concept_fund_flow": fetch_concept_fund_flow,
        "style_indices": fetch_style_indices,
        "market_margin_total": fetch_market_margin_total,
        "macro_rates_pmi": fetch_macro_rates_and_pmi,
        "cls_telegraph": lambda: fetch_cls_telegraph(limit=20),
    }

    async with _get_market_ctx_lock():
        if use_cache:
            cached = _cache_get(db, cache_key)
            if cached:
                failed_keys = [
                    k for k in (*sub_fetchers.keys(), "index_futures_basis")
                    if (cached.get(k) or {}).get("status") == "failed"
                ]
                if not failed_keys:
                    return {**cached, "cached": True}
                # Selectively heal only transient failed sub-sources instead of serving poisoned failures
                healed = dict(cached)
                reg_failed = [k for k in failed_keys if k in sub_fetchers]
                if reg_failed:
                    repairs = await asyncio.gather(*(sub_fetchers[k]() for k in reg_failed))
                    for k, val in zip(reg_failed, repairs):
                        if (val or {}).get("status") in {"ok", "partial"}:
                            healed[k] = val
                if "index_futures_basis" in failed_keys or "style_indices" in reg_failed:
                    fb_val = await fetch_index_futures_basis(healed.get("style_indices"))
                    if (fb_val or {}).get("status") in {"ok", "partial"}:
                        healed["index_futures_basis"] = fb_val
                still_failed = any(
                    (healed.get(k) or {}).get("status") == "failed"
                    for k in (*sub_fetchers.keys(), "index_futures_basis")
                )
                _cache_set(db, cache_key, healed, ttl_seconds=45 if still_failed else 600)
                return {**healed, "cached": True}

        (
            benchmarks,
            a50_fx,
            breadth,
            global_macro,
            emotion,
            boards,
            concepts,
            style_indices,
            margin_total,
            macro_rates,
            telegraph,
        ) = await asyncio.gather(
            fetch_global_benchmarks(),
            fetch_a50_and_fx(),
            fetch_market_breadth_turnover(),
            fetch_global_macro_commodities(),
            fetch_market_breadth_and_emotion(),
            fetch_board_fund_flow(),
            fetch_concept_fund_flow(),
            fetch_style_indices(),
            fetch_market_margin_total(),
            fetch_macro_rates_and_pmi(),
            fetch_cls_telegraph(limit=20),
        )
        futures_basis = await fetch_index_futures_basis(style_indices)
        payload = {
            "as_of": datetime.now().isoformat(timespec="seconds"),
            "benchmarks": benchmarks,
            "a50_and_fx": a50_fx,
            "market_breadth": breadth,
            "global_macro": global_macro,
            "shortline_emotion": emotion,
            "board_fund_flow": boards,
            "concept_fund_flow": concepts,
            "style_indices": style_indices,
            "index_futures_basis": futures_basis,
            "market_margin_total": margin_total,
            "macro_rates_pmi": macro_rates,
            "cls_telegraph": telegraph,
            "cached": False,
        }
        has_failed = any(
            (payload.get(k) or {}).get("status") == "failed"
            for k in (*sub_fetchers.keys(), "index_futures_basis")
        )
        _cache_set(db, cache_key, payload, ttl_seconds=45 if has_failed else 600)
        return payload


# ==============================================================================
# 2. Stock-Specific Endpoints (Fund Flow, Margin, Lockup, Announcements, News, LHB, Earnings)
# ==============================================================================


async def _fetch_em_stock_fund_flow_fallback(code: str, market: str, days: int = 15) -> dict[str, Any]:
    """Same-methodology zero-sum fallback (Eastmoney order-attribution) for BSE (`bj`), pre-open reset, or CLS outage."""
    url = "https://push2his.eastmoney.com/api/qt/stock/fflow/daykline/get"
    params = {
        "lmt": str(days),
        "klt": "101",
        "fields1": "f1,f2,f3,f7",
        "fields2": "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61,f62,f63,f64,f65",
        "secid": _em_secid(code, market),
    }
    data = await _get_json(url, params=params, timeout=8.0)
    klines = ((data.get("data") or {}).get("klines")) or []
    rows = []
    for line in klines:
        p = str(line).split(",")
        if len(p) >= 13:
            rows.append(
                {
                    "date": p[0],
                    "main_net_wan": round(float(p[1]) / 1e4, 1),
                    "small_net_wan": round(float(p[2]) / 1e4, 1),
                    "medium_net_wan": round(float(p[3]) / 1e4, 1),
                    "large_net_wan": round(float(p[4]) / 1e4, 1),
                    "super_net_wan": round(float(p[5]) / 1e4, 1),
                    "main_ratio_pct": float(p[6]),
                    "close": float(p[11]),
                    "change_pct": float(p[12]),
                }
            )
    if not rows:
        raise ValueError("东财个股资金流返回为空")
    net_3d = round(sum(r["main_net_wan"] for r in rows[-3:]), 1)
    net_5d = round(sum(r["main_net_wan"] for r in rows[-5:]), 1)
    net_10d = round(sum(r["main_net_wan"] for r in rows[-10:]), 1)
    return {
        "status": "ok",
        "source": "em_fund_flow",
        "summary": {
            "main_net_3d_wan": net_3d,
            "main_net_5d_wan": net_5d,
            "main_net_10d_wan": net_10d,
            "main_net_20d_wan": None,
            "latest_day": rows[-1],
        },
        "recent_days": rows[-10:],
    }


async def fetch_stock_fund_flow(
    code: str,
    market: str,
    days: int = 15,
    quote: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Fetch zero-sum institutional/retail stock fund flow.

    Primary (Option A+): Cailianpress (`x-quote.cls.cn/quote/stock/fundflow`), strict zero-sum
    order-attribution (`主力 = 超大单 + 大单`, `主力 + 中单 + 小单 ≡ 0`) accessible reliably
    from both domestic and overseas servers.
    Fallback (strictly same zero-sum methodology, NEVER Sina tick-direction): Eastmoney `fflow/daykline`,
    triggered only for BSE (`bj`) symbols, pre-open zero-turnover reset windows, or CLS 5xx/network outage.
    """
    cls_err = ""
    if market in {"sh", "sz"}:
        try:
            cls_resp = await _get_json(
                "https://x-quote.cls.cn/quote/stock/fundflow",
                params={"secu_code": f"{market}{code}", "app": "CailianpressWeb", "os": "web", "sv": "7.7.5"},
                headers={**DEFAULT_HEADERS, "Referer": "https://www.cls.cn/"},
                timeout=8.0,
            )
            cd = cls_resp.get("data") if isinstance(cls_resp, dict) and cls_resp.get("code") == 200 else None
            if isinstance(cd, dict):
                raw_dt = str(cd.get("date") or "").strip()
                if len(raw_dt) == 8 and raw_dt.isdigit():
                    dt_iso = f"{raw_dt[:4]}-{raw_dt[4:6]}-{raw_dt[6:8]}"
                else:
                    dt_iso = raw_dt[:10]
                if dt_iso:
                    raw_mt = cd.get("min_time")
                    tm_str = ""
                    if raw_mt is not None and str(raw_mt).isdigit():
                        mt_val = int(raw_mt)
                        tm_str = f"{mt_val // 100:02d}:{mt_val % 100:02d}"

                    main_in_raw = float(cd.get("main_fund_in") or 0.0)
                    main_out_raw = float(cd.get("main_fund_out") or 0.0)
                    med_raw = float(cd.get("medium_fund_diff") or 0.0)
                    sml_raw = float(cd.get("little_fund_diff") or 0.0)
                    zero_today = (main_in_raw == 0.0 and main_out_raw == 0.0 and med_raw == 0.0 and sml_raw == 0.0)

                    # During 09:00~09:29 pre-open reset or full-day suspension, prefer completed prior daily bars if EM is reachable
                    if zero_today:
                        try:
                            return await _fetch_em_stock_fund_flow_fallback(code, market, days=days)
                        except Exception:
                            pass

                    main_in_wan = round(main_in_raw / 1e4, 1)
                    main_out_wan = round(main_out_raw / 1e4, 1)
                    main_1d_wan = round(float(cd.get("main_fund_diff") or 0.0) / 1e4, 1)
                    super_1d_wan = round(float(cd.get("super_fund_diff") or 0.0) / 1e4, 1)
                    large_1d_wan = round(float(cd.get("large_fund_diff") or 0.0) / 1e4, 1)
                    medium_1d_wan = round(med_raw / 1e4, 1)
                    small_1d_wan = round(sml_raw / 1e4, 1)

                    main_3d_wan = round(float(cd.get("main_fund_3") or 0.0) / 1e4, 1)
                    main_5d_wan = round(float(cd.get("main_fund_5") or 0.0) / 1e4, 1)
                    main_10d_wan = round(float(cd.get("main_fund_10") or 0.0) / 1e4, 1)
                    main_20d_wan = round(float(cd.get("main_fund_20") or 0.0) / 1e4, 1)

                    if zero_today and all(v == 0.0 for v in (main_3d_wan, main_5d_wan, main_10d_wan, main_20d_wan)):
                        cls_err = "个股资金流当日及多日累计全为0（停牌或无数据）"
                    else:
                        main_ratio_pct: float | None = None
                        if not zero_today and isinstance(quote, dict):
                            q_amt_wan = float(quote.get("amount_wan") or 0.0)
                            q_dt_raw = str(quote.get("quote_time") or "").strip()[:8]
                            if q_amt_wan > 0 and (not q_dt_raw or q_dt_raw == raw_dt):
                                main_ratio_pct = round((main_1d_wan / q_amt_wan) * 100.0, 2)

                        prev_2_3d_wan = round(main_3d_wan - main_1d_wan, 1)
                        prev_4_5d_wan = round(main_5d_wan - main_3d_wan, 1)
                        prev_6_10d_wan = round(main_10d_wan - main_5d_wan, 1)
                        prev_11_20d_wan = round(main_20d_wan - main_10d_wan, 1)

                        latest_day = {
                            "date": dt_iso,
                            "time": tm_str,
                            "main_in_wan": main_in_wan,
                            "main_out_wan": main_out_wan,
                            "main_net_wan": main_1d_wan,
                            "super_net_wan": super_1d_wan,
                            "large_net_wan": large_1d_wan,
                            "medium_net_wan": medium_1d_wan,
                            "small_net_wan": small_1d_wan,
                            "main_ratio_pct": main_ratio_pct,
                            "zero_turnover_window": zero_today,
                            "close": float((quote or {}).get("price") or 0.0),
                            "change_pct": float((quote or {}).get("change_pct") or 0.0),
                        }
                        period_bars = [
                            {"label": "盘前/停牌" if zero_today else dt_iso[5:], "value": main_1d_wan},
                            {"label": "前2~3日", "value": prev_2_3d_wan},
                            {"label": "前4~5日", "value": prev_4_5d_wan},
                            {"label": "近5日合", "value": main_5d_wan},
                            {"label": "近10日合", "value": main_10d_wan},
                        ]
                        return {
                            "status": "ok",
                            "source": "cls_fund_flow",
                            "summary": {
                                "main_net_3d_wan": main_3d_wan,
                                "main_net_5d_wan": main_5d_wan,
                                "main_net_10d_wan": main_10d_wan,
                                "main_net_20d_wan": main_20d_wan,
                                "latest_day": latest_day,
                                "ladder": {
                                    "prev_2_3d_wan": prev_2_3d_wan,
                                    "prev_4_5d_wan": prev_4_5d_wan,
                                    "prev_6_10d_wan": prev_6_10d_wan,
                                    "prev_11_20d_wan": prev_11_20d_wan,
                                },
                            },
                            "recent_days": [latest_day],
                            "period_bars": period_bars,
                        }
                else:
                    cls_err = "财联社个股资金流日期为空"
            else:
                cls_err = f"财联社返回非200业务码: {(cls_resp or {}).get('code') if isinstance(cls_resp, dict) else 'invalid'}"
        except Exception as exc:
            cls_err = str(exc)

    # Strict same-methodology fallback (Eastmoney zero-sum order attribution; Sina tick-direction removed)
    try:
        return await _fetch_em_stock_fund_flow_fallback(code, market, days=days)
    except Exception as em_exc:
        err_msg = f"CLS({cls_err}); EM({em_exc})" if cls_err else str(em_exc)
        return {"status": "failed", "source": "cls_fund_flow", "error": err_msg}


async def fetch_stock_profile_em(code: str, market: str) -> dict[str, Any]:
    url = "https://push2.eastmoney.com/api/qt/stock/get"
    params = {
        "secid": _em_secid(code, market),
        "fields": "f57,f58,f84,f85,f116,f117,f127,f128,f162,f167,f173,f183,f184,f185,f186,f187",
    }
    try:
        data = await _get_json(url, params=params, timeout=8.0)
        d = data.get("data") or {}
        if not d:
            return {"status": "failed", "source": "em_stock_info", "error": "个股概况返回为空"}
        return {
            "status": "ok",
            "source": "em_stock_info",
            "data": {
                "name": d.get("f58"),
                "industry": d.get("f127"),
                "region": d.get("f128"),
                "total_mv_yi": round(float(d["f116"]) / 1e8, 2) if d.get("f116") not in (None, "-") else None,
                "circ_mv_yi": round(float(d["f117"]) / 1e8, 2) if d.get("f117") not in (None, "-") else None,
                "pe_ttm": round(float(d["f162"]) / 100.0, 2) if d.get("f162") not in (None, "-") else None,
                "pb": round(float(d["f167"]) / 100.0, 2) if d.get("f167") not in (None, "-") else None,
                "roe_pct": d.get("f173"),
                "gross_margin_pct": d.get("f186"),
                "net_margin_pct": d.get("f187"),
                "revenue_yoy_pct": d.get("f184"),
                "net_profit_yoy_pct": d.get("f185"),
            },
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_stock_info", "error": str(exc)}


async def fetch_datacenter_report(
    report_name: str,
    filter_expr: str,
    sort_col: str,
    sort_type: int | str = -1,
    page_size: int = 10,
    source_name: str = "em_datacenter",
    columns: str = "ALL",
) -> dict[str, Any]:
    url = "https://datacenter-web.eastmoney.com/api/data/v1/get"
    params = {
        "reportName": report_name,
        "columns": columns,
        "sortColumns": sort_col,
        "sortTypes": str(sort_type),
        "pageNumber": "1",
        "pageSize": str(page_size),
    }
    if filter_expr:
        params["filter"] = filter_expr
    try:
        data = await _get_json(url, params=params, timeout=9.0)
        rows = ((data.get("result") or {}).get("data")) or []
        return {"status": "ok", "source": source_name, "rows": rows}
    except Exception as exc:
        return {"status": "failed", "source": source_name, "rows": [], "error": str(exc)}


async def fetch_stock_lockup_expiry(code: str) -> dict[str, Any]:
    res = await fetch_datacenter_report(
        report_name="RPT_LIFT_STAGE",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="FREE_DATE",
        sort_type=-1,
        page_size=8,
        source_name="em_lockup_expiry",
    )
    if res["status"] != "ok":
        return res
    today = datetime.now().strftime("%Y-%m-%d")
    cutoff = (datetime.now() + timedelta(days=90)).strftime("%Y-%m-%d")
    upcoming = []
    for r in res["rows"]:
        fdate = str(r.get("FREE_DATE") or "")[:10]
        if today <= fdate <= cutoff:
            upcoming.append(
                {
                    "free_date": fdate,
                    "free_shares_wan": round(float(r.get("FREE_SHARES") or 0) / 1e4, 2),
                    "free_ratio_pct": r.get("TOTAL_RATIO"),
                    "share_type": r.get("FREE_SHARES_TYPE"),
                }
            )
    return {
        "status": "ok",
        "source": "em_lockup_expiry",
        "upcoming_90d": upcoming,
        "has_upcoming_lockup": len(upcoming) > 0,
    }


async def fetch_stock_margin(code: str) -> dict[str, Any]:
    res = await fetch_datacenter_report(
        report_name="RPTA_WEB_RZRQ_GGMX",
        filter_expr=f'(SCODE="{code}")',
        sort_col="DATE",
        sort_type=-1,
        page_size=6,
        source_name="em_margin_trading",
    )
    if res["status"] != "ok":
        return res
    items = [
        {
            "date": str(r.get("DATE") or "")[:10],
            "rz_balance_yi": round(float(r["RZYE"]) / 1e8, 2) if r.get("RZYE") else None,
            "rz_net_buy_wan": round(float(r["RZJME"]) / 1e4, 1) if r.get("RZJME") is not None else None,
            "rq_balance_wan": round(float(r["RQYE"]) / 1e4, 1) if r.get("RQYE") is not None else None,
        }
        for r in res["rows"]
    ]
    return {"status": "ok", "source": "em_margin_trading", "recent_days": items}


async def fetch_stock_dragon_tiger(code: str) -> dict[str, Any]:
    res = await fetch_datacenter_report(
        report_name="RPT_DAILYBILLBOARD_DETAILSNEW",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="TRADE_DATE",
        sort_type=-1,
        page_size=5,
        source_name="em_dragon_tiger",
    )
    if res["status"] != "ok":
        return res
    cutoff = (datetime.now() - timedelta(days=45)).strftime("%Y-%m-%d")
    items = []
    for r in res["rows"]:
        tdate = str(r.get("TRADE_DATE") or "")[:10]
        if tdate >= cutoff:
            items.append(
                {
                    "date": tdate,
                    "reason": r.get("EXPLANATION"),
                    "change_pct": r.get("CHANGE_RATE"),
                    "net_buy_wan": round(float(r["BILLBOARD_NET_AMT"]) / 1e4, 1) if r.get("BILLBOARD_NET_AMT") else None,
                }
            )
    return {"status": "ok", "source": "em_dragon_tiger", "recent_45d": items}


async def fetch_stock_earnings_forecast(code: str) -> dict[str, Any]:
    res = await fetch_datacenter_report(
        report_name="RPT_PUBLIC_OP_NEWPREDICT",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="NOTICE_DATE",
        sort_type=-1,
        page_size=3,
        source_name="earnings_forecast",
    )
    if res["status"] != "ok":
        return res
    items = [
        {
            "notice_date": str(r.get("NOTICE_DATE") or "")[:10],
            "report_date": str(r.get("REPORT_DATE") or "")[:10],
            "predict_type": r.get("PREDICT_TYPE"),
            "predict_content": (r.get("PREDICT_CONTENT") or "")[:200],
            "change_ratio_low": r.get("ADD_AMP_LOWER"),
            "change_ratio_high": r.get("ADD_AMP_UPPER"),
        }
        for r in res["rows"]
    ]
    return {"status": "ok", "source": "earnings_forecast", "items": items}


async def fetch_stock_announcements(code: str, limit: int = 12) -> dict[str, Any]:
    url = "https://np-anotice-stock.eastmoney.com/api/security/ann"
    params = {
        "sr": "-1",
        "page_size": str(limit),
        "page_index": "1",
        "ann_type": "A",
        "client_source": "web",
        "stock_list": code,
        "f_node": "0",
        "s_node": "0",
    }
    try:
        data = await _get_json(url, params=params, timeout=8.0)
        rows = ((data.get("data") or {}).get("list")) or []
        items = []
        seen_ann: set[tuple[str, str]] = set()
        for r in rows:
            title = str(r.get("title") or "").strip()
            dt_s = str(r.get("notice_date") or "")[:10]
            norm_t = re.sub(r"[\s\W_]+", "", title.lower())[:28]
            if not title or (dt_s, norm_t) in seen_ann:
                continue
            seen_ann.add((dt_s, norm_t))
            cols = [c.get("column_name", "") for c in (r.get("columns") or []) if isinstance(c, dict)]
            items.append(
                {
                    "date": dt_s,
                    "title": title,
                    "category": "/".join(filter(None, cols)),
                    "is_risk_flag": False,
                }
            )
            if len(items) >= limit:
                break
        return {"status": "ok", "source": "em_announcements", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "em_announcements", "items": [], "error": str(exc)}


def _months_since(date_str: str, ref_dt: datetime | None = None) -> float | None:
    """Return approximate age in months between YYYY-MM-DD date_str and ref_dt (default now)."""
    raw = str(date_str or "").strip()
    if not raw:
        return None
    m = re.match(r"^(\d{4})[-/]?(\d{2})[-/]?(\d{2})", raw)
    if not m:
        return None
    try:
        dt = datetime(int(m.group(1)), int(m.group(2)), int(m.group(3)))
    except ValueError:
        return None
    now = ref_dt or datetime.now()
    return (now - dt).days / 30.4375


def _format_dividend_item(x: dict[str, Any]) -> str:
    ex_d = x.get("ex_date") or "待定"
    y_pct = x.get("yield_pct")
    if y_pct is not None and str(y_pct).strip() != "":
        return f"{x['report_date']}期 {x['plan']}(除权日{ex_d}, 股息率{y_pct}%)"
    return f"{x['report_date']}期 {x['plan']}(除权日{ex_d})"


def _format_insider_evidence(
    items: list[dict[str, Any]],
    split_events: list[dict[str, Any]],
    ref_dt: datetime | None = None,
) -> tuple[str, str]:
    """Format insider-trade evidence, folding records older than 18 months into one concise staleness line."""
    if not items:
        return "近期无披露的高管增减持记录。", ""
    recent = [
        x for x in items
        if (_months_since(x.get("date", ""), ref_dt=ref_dt) or 0.0) <= 18.0
    ]
    if not recent:
        latest_date = str(items[0].get("date") or "--")
        return f"近18个月无新披露高管增减持记录（历史最近一次为 {latest_date}）。", ""
    desc = "；".join(
        f"{x['date']} {x['position']}{x['person']} {x['change_shares_wan']:+.2f}万股"
        f"(均价{x['avg_price']}元{_annotate_pre_ex_rights_price(x.get('avg_price'), x.get('date', ''), split_events)}, "
        f"约{x['change_amount_wan']}万, {x['reason']})"
        for x in recent[:4]
    )
    return f"近期披露高管持股变动：{desc}", str(recent[0].get("date") or "")


def _format_pledge_evidence(pl: dict[str, Any], ref_dt: datetime | None = None) -> str:
    risk_tag = "【高质押警惕】" if (pl.get("pledge_ratio_pct") or 0) >= 30 else "质押风险可控"
    age_m = _months_since(pl.get("date", ""), ref_dt=ref_dt)
    stale_note = "，数据时效较早，近18个月无新增质押披露" if (age_m is not None and age_m > 18.0) else ""
    return (
        f"截至 {pl['date']} 股份质押比例 {pl['pledge_ratio_pct']}%"
        f"（质押笔数 {pl['pledge_deal_num']} 笔，{risk_tag}{stale_note}）。"
    )


def _format_forecast_evidence(f0: dict[str, Any], ref_dt: datetime | None = None) -> tuple[str, str]:
    age_m = _months_since(f0.get("notice_date", ""), ref_dt=ref_dt)
    if age_m is not None and age_m > 15.0:
        return (
            f"近15个月无新披露业绩预告（历史最近一期为 {f0['notice_date']} 公告的 {f0['report_date']} 期，已折叠）。",
            "",
        )
    return (
        f"{f0['notice_date']} 公告({f0['report_date']}期) {f0['predict_type']}：{f0['predict_content']}",
        str(f0.get("notice_date") or ""),
    )


def _format_survey_qa_evidence(qa0: dict[str, Any], ref_dt: datetime | None = None) -> tuple[str, str]:
    age_m = _months_since(qa0.get("date", ""), ref_dt=ref_dt)
    if age_m is not None and age_m > 12.0:
        return (
            f"近12个月无新披露管理层调研问答纪要（历史最近一期为 {qa0['date']}，已折叠以防旧财年经营口径与当期混淆）。",
            "",
        )
    return (
        f"{qa0['date']}（{qa0['audience'] or '投资者调研/业绩说明会'}）核心问答摘录：{qa0['qa_digest']}",
        str(qa0.get("date") or ""),
    )


def _extract_raw_stock_news(rows: list[dict[str, Any]], limit: int = 15) -> list[dict[str, Any]]:
    """Strip HTML highlight tags and exact duplicate titles; semantic relevance & anti-spam curation is delegated to the LLM."""
    out: list[dict[str, Any]] = []
    seen_titles: set[str] = set()
    for r in rows or []:
        title = re.sub(r"\s+", " ", str(r.get("title") or "").replace("<em>", "").replace("</em>", "")).strip()
        content = re.sub(r"\s+", " ", str(r.get("content") or r.get("snippet") or "").replace("<em>", "").replace("</em>", "")).strip()[:240]
        dt_s = str(r.get("date") or "")[:16]
        if not title:
            continue
        t_key = re.sub(r"[\s\W_]+", "", title.lower())
        if t_key and t_key in seen_titles:
            continue
        if t_key:
            seen_titles.add(t_key)
        out.append(
            {
                "date": dt_s,
                "source": r.get("mediaName") or r.get("source") or "东财资讯",
                "title": title,
                "snippet": content,
                "url": r.get("url") or "",
            }
        )
        if len(out) >= limit:
            break
    return out


async def fetch_stock_news(code: str, name: str = "", limit: int = 15) -> dict[str, Any]:
    """Fetch recent stock news via Eastmoney search/news API (lossless raw candidates for LLM curation)."""
    keyword = name.strip() or code
    url = "https://search-api-web.eastmoney.com/search/jsonp"
    fetch_size = max(limit * 2, 24)
    inner = {
        "uid": "",
        "keyword": keyword,
        "type": ["cmsArticleWebOld"],
        "client": "web",
        "clientType": "web",
        "clientVersion": "curr",
        "param": {
            "cmsArticleWebOld": {
                "searchScope": "default",
                "sort": "time",
                "pageIndex": 1,
                "pageSize": fetch_size,
                "preTag": "",
                "postTag": "",
            }
        },
    }
    last_exc: Exception | None = None
    for idx in range(3):
        try:
            async with _get_em_api_semaphore():
                async with httpx.AsyncClient(timeout=8.0, trust_env=False, headers=EM_HEADERS) as client:
                    resp = await client.get(url, params={"cb": "cb", "param": json.dumps(inner, ensure_ascii=False)})
                    resp.raise_for_status()
                    text = resp.text.strip()
            if text.startswith("cb(") and text.endswith(")"):
                text = text[3:-1]
            data = json.loads(text)
            rows = ((data.get("result") or {}).get("cmsArticleWebOld")) or []
            items = _extract_raw_stock_news(rows, limit=limit)
            return {"status": "ok", "source": "em_stock_news", "items": items}
        except Exception as exc:
            last_exc = exc
        if idx < 2:
            await asyncio.sleep(0.32 * (idx + 1))
    return {"status": "failed", "source": "em_stock_news", "items": [], "error": str(last_exc)}


async def fetch_stock_financials_f10(code: str) -> dict[str, Any]:
    """Fetch latest 4 quarterly/annual official financial KPIs including operating cash flow & single-quarter QoQ/YoY."""
    res = await fetch_datacenter_report(
        report_name="RPT_F10_FINANCE_MAINFINADATA",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="REPORT_DATE",
        sort_type=-1,
        page_size=4,
        source_name="em_financials",
    )
    if res["status"] != "ok":
        return res
    periods = []
    for r in res["rows"]:
        def _yi(k: str) -> float | None:
            v = r.get(k)
            return round(float(v) / 1e8, 2) if v not in (None, "") else None

        def _pct(k: str) -> float | None:
            v = r.get(k)
            return round(float(v), 2) if v not in (None, "") else None

        periods.append(
            {
                "report_name": str(r.get("REPORT_DATE_NAME") or str(r.get("REPORT_DATE") or "")[:10]),
                "notice_date": str(r.get("NOTICE_DATE") or "")[:10],
                "revenue_yi": _yi("TOTALOPERATEREVE"),
                "revenue_yoy_pct": _pct("TOTALOPERATEREVETZ"),
                "net_profit_yi": _yi("PARENTNETPROFIT"),
                "net_profit_yoy_pct": _pct("PARENTNETPROFITTZ"),
                "deduct_profit_yi": _yi("KCFJCXSYJLR"),
                "deduct_profit_yoy_pct": _pct("KCFJCXSYJLRTZ"),
                "q_rev_yoy_pct": _pct("DJD_TOI_YOY"),
                "q_profit_yoy_pct": _pct("DJD_DPNP_YOY"),
                "q_profit_qoq_pct": _pct("DJD_DPNP_QOQ"),
                "ocf_yi": _yi("NETCASH_OPERATE_PK"),
                "ocf_yoy_pct": _pct("MGJYXJJETZ"),
                "ocf_to_profit": _pct("NCO_NETPROFIT"),
                "gross_margin_pct": _pct("XSMLL"),
                "roe_pct": _pct("ROEJQ"),
                "debt_ratio_pct": _pct("ZCFZL"),
                "ar_days": _pct("YSZKZZTS"),
            }
        )
    return {"status": "ok", "source": "em_financials", "periods": periods}


async def fetch_stock_holder_num(code: str) -> dict[str, Any]:
    """Fetch official shareholder count trend (key chip concentration indicator)."""
    res = await fetch_datacenter_report(
        report_name="RPT_HOLDERNUM_DET",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="END_DATE",
        sort_type=-1,
        page_size=4,
        source_name="em_holder_num",
    )
    if res["status"] != "ok":
        return res
    items = []
    for r in res["rows"]:
        items.append(
            {
                "end_date": str(r.get("END_DATE") or "")[:10],
                "holder_num": int(r["HOLDER_NUM"]) if r.get("HOLDER_NUM") else None,
                "pre_holder_num": int(r["PRE_HOLDER_NUM"]) if r.get("PRE_HOLDER_NUM") else None,
                "change_num": int(r["HOLDER_NUM_CHANGE"]) if r.get("HOLDER_NUM_CHANGE") is not None else None,
                "change_pct": round(float(r["HOLDER_NUM_RATIO"]), 2) if r.get("HOLDER_NUM_RATIO") is not None else None,
                "avg_hold_shares": round(float(r["AVG_HOLD_NUM"]), 0) if r.get("AVG_HOLD_NUM") else None,
            }
        )
    return {"status": "ok", "source": "em_holder_num", "items": items}


async def fetch_stock_core_themes(code: str) -> dict[str, Any]:
    """Fetch official F10 core themes & selection reasons."""
    res = await fetch_datacenter_report(
        report_name="RPT_F10_CORETHEME_BOARDTYPE",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="BOARD_RANK",
        sort_type=1,
        page_size=6,
        source_name="em_core_themes",
    )
    if res["status"] != "ok":
        return res
    items = [
        {
            "board_name": str(r.get("BOARD_NAME") or "").strip(),
            "reason": str(r.get("SELECTED_BOARD_REASON") or "").strip()[:180],
            "is_precise": bool(r.get("IS_PRECISE")),
        }
        for r in res["rows"]
        if str(r.get("BOARD_NAME") or "").strip()
    ]
    return {"status": "ok", "source": "em_core_themes", "items": items}


async def fetch_stock_insider_trades(code: str) -> dict[str, Any]:
    """Fetch official executive/insider share increase/decrease records with exact dates & prices."""
    res = await fetch_datacenter_report(
        report_name="RPT_EXECUTIVE_HOLD_DETAILS",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="CHANGE_DATE",
        sort_type=-1,
        page_size=6,
        source_name="em_insider_trades",
    )
    if res["status"] != "ok":
        return res
    items = []
    for r in res["rows"]:
        chg = r.get("CHANGE_SHARES")
        amt = r.get("CHANGE_AMOUNT")
        items.append(
            {
                "date": str(r.get("CHANGE_DATE") or "")[:10],
                "person": str(r.get("PERSON_NAME") or "").strip(),
                "position": str(r.get("POSITION_NAME") or "").strip(),
                "change_shares_wan": round(float(chg) / 1e4, 2) if chg is not None else None,
                "avg_price": round(float(r["AVERAGE_PRICE"]), 2) if r.get("AVERAGE_PRICE") else None,
                "change_amount_wan": round(float(amt) / 1e4, 1) if amt is not None else None,
                "reason": str(r.get("CHANGE_REASON") or "").strip(),
            }
        )
    return {"status": "ok", "source": "em_insider_trades", "items": items}


async def fetch_stock_block_trades(code: str) -> dict[str, Any]:
    """Fetch official block trade (大宗交易) records with discount/premium & buyer/seller desks."""
    res = await fetch_datacenter_report(
        report_name="RPT_DATA_BLOCKTRADE",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="TRADE_DATE",
        sort_type=-1,
        page_size=5,
        source_name="em_block_trades",
    )
    if res["status"] != "ok":
        return res
    items = []
    for r in res["rows"]:
        prem = r.get("PREMIUM_RATIO")
        amt = r.get("DEAL_AMT")
        items.append(
            {
                "date": str(r.get("TRADE_DATE") or "")[:10],
                "price": round(float(r["DEAL_PRICE"]), 2) if r.get("DEAL_PRICE") else None,
                "premium_pct": round(float(prem) * 100.0, 2) if prem is not None else None,
                "amount_wan": round(float(amt) / 1e4, 1) if amt is not None else None,
                "buyer": str(r.get("BUYER_NAME") or "").strip(),
                "seller": str(r.get("SELLER_NAME") or "").strip(),
            }
        )
    return {"status": "ok", "source": "em_block_trades", "items": items}


async def fetch_stock_pledge(code: str) -> dict[str, Any]:
    """Fetch CSDC weekly official share pledge ratio (股权质押)."""
    res = await fetch_datacenter_report(
        report_name="RPT_CSDC_LIST",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="TRADE_DATE",
        sort_type=-1,
        page_size=2,
        source_name="em_pledge",
    )
    if res["status"] != "ok":
        return res
    if not res["rows"]:
        return {"status": "ok", "source": "em_pledge", "latest": None}
    r0 = res["rows"][0]
    return {
        "status": "ok",
        "source": "em_pledge",
        "latest": {
            "date": str(r0.get("TRADE_DATE") or "")[:10],
            "pledge_ratio_pct": round(float(r0["PLEDGE_RATIO"]), 2) if r0.get("PLEDGE_RATIO") is not None else None,
            "pledge_deal_num": int(r0["PLEDGE_DEAL_NUM"]) if r0.get("PLEDGE_DEAL_NUM") is not None else None,
            "industry": str(r0.get("INDUSTRY") or "").strip(),
        },
    }


async def fetch_stock_org_consensus(code: str) -> dict[str, Any]:
    """Fetch official institutional surveys + broker consensus EPS/ratings."""
    survey_res, pred_res = await asyncio.gather(
        fetch_datacenter_report(
            report_name="RPT_ORG_SURVEYNEW",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="NOTICE_DATE",
            sort_type=-1,
            page_size=4,
            source_name="em_org_survey",
        ),
        fetch_datacenter_report(
            report_name="RPT_WEB_RESPREDICT",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="SECURITY_CODE",
            sort_type=-1,
            page_size=1,
            source_name="em_consensus_rating",
        ),
    )
    if survey_res["status"] != "ok" and pred_res["status"] != "ok":
        return {"status": "failed", "source": "em_org_consensus", "error": survey_res.get("error") or pred_res.get("error")}

    # Deduplicate same-day same-event institutional survey rows (RPT_ORG_SURVEYNEW often splits per attendee)
    surveys_map: dict[tuple[str, str], dict[str, Any]] = {}
    surveys_order: list[tuple[str, str]] = []
    for r in (survey_res.get("rows") or []):
        s_date = str(r.get("RECEIVE_START_DATE") or r.get("NOTICE_DATE") or "")[:10]
        s_way = str(r.get("RECEIVE_WAY_EXPLAIN") or "").strip()
        s_cnt = int(r["SUM"]) if r.get("SUM") else (int(r["NUM"]) if r.get("NUM") else None)
        s_key = (s_date, s_way)
        if s_key not in surveys_map:
            surveys_order.append(s_key)
            surveys_map[s_key] = {
                "date": s_date,
                "way": s_way,
                "org_count": s_cnt,
                "target": str(r.get("RECEIVE_OBJECT") or "").strip()[:60],
            }
        elif s_cnt is not None and (surveys_map[s_key]["org_count"] is None or s_cnt > surveys_map[s_key]["org_count"]):
            surveys_map[s_key]["org_count"] = s_cnt
    surveys = [surveys_map[k] for k in surveys_order]

    consensus: dict[str, Any] = {}
    p_rows = pred_res.get("rows") or []
    if p_rows:
        p0 = p_rows[0]
        eps_series = []
        for idx in (1, 2, 3, 4):
            yr = p0.get(f"YEAR{idx}")
            mk = p0.get(f"YEAR_MARK{idx}") or ""
            ep = p0.get(f"EPS{idx}")
            if yr and ep is not None:
                eps_series.append(f"{yr}{mk}:{round(float(ep), 2)}")
        consensus = {
            "industry_board": str(p0.get("INDUSTRY_BOARD") or "").strip(),
            "concepts": str(p0.get("CONCEPTINDEX_BOARD") or "").strip()[:140],
            "rating_org_num": p0.get("RATING_ORG_NUM"),
            "rating_buy_num": p0.get("RATING_BUY_NUM"),
            "rating_add_num": p0.get("RATING_ADD_NUM"),
            "rating_neutral_num": p0.get("RATING_NEUTRAL_NUM"),
            "eps_forecast": eps_series,
        }

    return {"status": "ok", "source": "em_org_consensus", "surveys": surveys, "consensus": consensus}


def _em_f10_code(code: str, market: str) -> str:
    return f"{market.upper()}{code}"


async def fetch_stock_valuation_history(code: str) -> dict[str, Any]:
    """Fetch ~2 years (500 trading days) of daily PE/PB/PS and compute exact historical percentiles."""
    res = await fetch_datacenter_report(
        report_name="RPT_VALUEANALYSIS_DET",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="TRADE_DATE",
        sort_type=-1,
        page_size=500,
        source_name="em_valuation_hist",
        columns="TRADE_DATE,PE_TTM,PB_MRQ,PS_TTM",
    )
    if res["status"] != "ok":
        return res
    rows = res["rows"]
    if not rows:
        return {"status": "ok", "source": "em_valuation_hist", "data": None}

    latest = rows[0]

    def _stats(field: str, positive_only: bool = False) -> dict[str, Any] | None:
        cur_raw = latest.get(field)
        if cur_raw in (None, ""):
            return None
        cur = float(cur_raw)
        vals = [
            float(r[field])
            for r in rows
            if r.get(field) not in (None, "") and (not positive_only or float(r[field]) > 0)
        ]
        if not vals:
            return {"current": round(cur, 2), "pct_rank": None, "sample_days": 0}
        if positive_only and cur <= 0:
            return {"current": round(cur, 2), "pct_rank": None, "sample_days": len(vals), "note": "当前为负"}
        vals_sorted = sorted(vals)
        below = sum(1 for v in vals_sorted if v <= cur)
        pct = round((below / len(vals_sorted)) * 100.0, 1)
        med = vals_sorted[len(vals_sorted) // 2]
        return {
            "current": round(cur, 2),
            "pct_rank": pct,
            "min": round(vals_sorted[0], 2),
            "median": round(med, 2),
            "max": round(vals_sorted[-1], 2),
            "sample_days": len(vals_sorted),
        }

    return {
        "status": "ok",
        "source": "em_valuation_hist",
        "data": {
            "as_of": str(latest.get("TRADE_DATE") or "")[:10],
            "start_date": str(rows[-1].get("TRADE_DATE") or "")[:10],
            "total_days": len(rows),
            "pe_ttm": _stats("PE_TTM", positive_only=True),
            "pb_mrq": _stats("PB_MRQ", positive_only=True),
            "ps_ttm": _stats("PS_TTM", positive_only=True),
        },
    }


async def fetch_stock_peer_comparison(code: str, market: str) -> dict[str, Any]:
    """Fetch F10 industry valuation comparison (median/avg/peers) & excess return vs CSI300."""
    url = "https://emweb.securities.eastmoney.com/PC_HSF10/IndustryAnalysis/PageAjax"
    headers = {**EM_HEADERS, "Referer": "https://emweb.securities.eastmoney.com/"}
    try:
        data = await _get_json(url, params={"code": _em_f10_code(code, market)}, headers=headers, timeout=9.0)
        gzbj = data.get("gzbj") or []
        scbx = data.get("scbx") or []

        def _r2(v: Any) -> float | None:
            return round(float(v), 2) if v not in (None, "", "-") else None

        ind_median = None
        ind_avg = None
        self_row = None
        peers: list[dict[str, Any]] = []
        for row in gzbj:
            sec = str(row.get("CORRE_SECURITY_CODE") or "")
            name = str(row.get("CORRE_SECURITY_NAME") or "")
            item = {
                "code": sec,
                "name": name,
                "pe_ttm": _r2(row.get("PE_TTM")),
                "pb_mrq": _r2(row.get("PB_MRQ")),
                "ps_ttm": _r2(row.get("PS_TTM")),
                "peg": _r2(row.get("PEG")),
            }
            if name == "行业中值":
                ind_median = item
            elif name == "行业平均":
                ind_avg = item
            elif sec == code:
                self_row = item
            else:
                peers.append(item)

        time_labels = {1: "近1月", 2: "近3月", 3: "近6月", 4: "近1年"}
        vs_hs300 = []
        for row in scbx:
            tt = row.get("TIME_TYPE")
            if tt in time_labels and row.get("CHANGERATE") is not None and row.get("HS300_CHANGERATE") is not None:
                stk_r = round(float(row["CHANGERATE"]), 2)
                idx_r = round(float(row["HS300_CHANGERATE"]), 2)
                vs_hs300.append(
                    {
                        "period": time_labels[tt],
                        "stock_pct": stk_r,
                        "hs300_pct": idx_r,
                        "excess_pct": round(stk_r - idx_r, 2),
                    }
                )

        top_peers = peers[:4]
        if top_peers:
            try:
                peer_code_map: dict[str, str] = {}
                for p_it in top_peers:
                    raw_sc = str(p_it.get("code") or "").strip()
                    if len(raw_sc) == 6 and raw_sc.isdigit():
                        peer_code_map[raw_sc] = normalize_a_share_symbol(raw_sc).tx_code
                if peer_code_map:
                    peer_quotes = await asyncio.wait_for(
                        asyncio.to_thread(fetch_tencent_quotes, list(peer_code_map.values()), 2.2),
                        timeout=2.5,
                    )
                    for p_it in top_peers:
                        raw_sc = str(p_it.get("code") or "").strip()
                        pq = peer_quotes.get(raw_sc) or peer_quotes.get(peer_code_map.get(raw_sc, ""))
                        if pq and pq.get("change_pct") is not None:
                            p_it["change_pct"] = float(pq["change_pct"])
            except Exception:
                pass

        return {
            "status": "ok",
            "source": "em_peer_compare",
            "data": {
                "self": self_row,
                "industry_median": ind_median,
                "industry_avg": ind_avg,
                "top_peers": top_peers[:3],
                "vs_hs300": vs_hs300,
            },
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_peer_compare", "error": str(exc)}


async def fetch_stock_lhb_desks(code: str) -> dict[str, Any]:
    """Fetch Dragon-Tiger List top-5 buy & sell broker/institution desk details."""
    buy_res, sell_res = await asyncio.gather(
        fetch_datacenter_report(
            report_name="RPT_BILLBOARD_DAILYDETAILSBUY",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="TRADE_DATE",
            sort_type=-1,
            page_size=10,
            source_name="em_lhb_buy",
            columns="TRADE_DATE,OPERATEDEPT_NAME,BUY,SELL,NET,EXPLANATION",
        ),
        fetch_datacenter_report(
            report_name="RPT_BILLBOARD_DAILYDETAILSSELL",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="TRADE_DATE",
            sort_type=-1,
            page_size=10,
            source_name="em_lhb_sell",
            columns="TRADE_DATE,OPERATEDEPT_NAME,BUY,SELL,NET,EXPLANATION",
        ),
    )
    if buy_res["status"] != "ok" and sell_res["status"] != "ok":
        return {"status": "failed", "source": "em_lhb_desks", "error": buy_res.get("error") or sell_res.get("error")}

    buy_rows = buy_res.get("rows") or []
    sell_rows = sell_res.get("rows") or []
    if not buy_rows and not sell_rows:
        return {"status": "ok", "source": "em_lhb_desks", "latest": None}

    latest_date = str((buy_rows[0] if buy_rows else sell_rows[0]).get("TRADE_DATE") or "")[:10]
    cutoff = (datetime.now() - timedelta(days=90)).strftime("%Y-%m-%d")

    def _clean(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
        out = []
        seen = set()
        for r in rows:
            if str(r.get("TRADE_DATE") or "")[:10] != latest_date:
                continue
            dept = str(r.get("OPERATEDEPT_NAME") or "").strip()
            buy_w = round(float(r.get("BUY") or 0) / 1e4, 1)
            sell_w = round(float(r.get("SELL") or 0) / 1e4, 1)
            net_w = round(float(r.get("NET") or 0) / 1e4, 1)
            sig = (dept, buy_w, sell_w)
            if sig in seen:
                continue
            seen.add(sig)
            out.append({"dept": dept, "buy_wan": buy_w, "sell_wan": sell_w, "net_wan": net_w})
        return out[:5]

    buys = _clean(buy_rows)
    sells = _clean(sell_rows)
    inst_buy_cnt = sum(1 for x in buys if "机构专用" in x["dept"])
    inst_sell_cnt = sum(1 for x in sells if "机构专用" in x["dept"])
    inst_net_wan = round(
        sum(x["net_wan"] for x in buys if "机构专用" in x["dept"])
        + sum(x["net_wan"] for x in sells if "机构专用" in x["dept"]),
        1,
    )
    north_net_wan = round(
        sum(x["net_wan"] for x in buys if ("深股通" in x["dept"] or "沪股通" in x["dept"]))
        + sum(x["net_wan"] for x in sells if ("深股通" in x["dept"] or "沪股通" in x["dept"])),
        1,
    )
    return {
        "status": "ok",
        "source": "em_lhb_desks",
        "latest": {
            "date": latest_date,
            "is_recent_90d": latest_date >= cutoff,
            "reason": str((buy_rows[0] if buy_rows else sell_rows[0]).get("EXPLANATION") or "").strip(),
            "inst_buy_count": inst_buy_cnt,
            "inst_sell_count": inst_sell_cnt,
            "inst_net_wan": inst_net_wan,
            "north_net_wan": north_net_wan,
            "top_buys": buys[:3],
            "top_sells": sells[:3],
        },
    }


async def fetch_stock_balance_sheet(code: str) -> dict[str, Any]:
    """Fetch key balance sheet risk & leading indicators (cash, AR, inventory, contract liabilities, goodwill, debt)."""
    res = await fetch_datacenter_report(
        report_name="RPT_DMSK_FN_BALANCE",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="REPORT_DATE",
        sort_type=-1,
        page_size=2,
        source_name="em_balance_sheet",
    )
    if res["status"] != "ok":
        return res
    rows = res["rows"]
    if not rows:
        return {"status": "ok", "source": "em_balance_sheet", "latest": None}

    r0 = rows[0]
    report_date = str(r0.get("REPORT_DATE") or "")[:10]

    # Enrich with Eastmoney F10 zcfzbAjaxNew (RPT_DMSK_FN_BALANCE omits CAS-14 CONTRACT_LIAB & often SHORT_LOAN)
    f10_row: dict[str, Any] = {}
    if report_date:
        try:
            norm = normalize_a_share_symbol(code)
            f10_code = f"{norm.market.upper()}{norm.code}"
            f10_data = await _get_json(
                "https://emweb.securities.eastmoney.com/PC_HSF10/NewFinanceAnalysis/zcfzbAjaxNew",
                params={
                    "companyType": "4",
                    "reportDateType": "0",
                    "reportType": "1",
                    "dates": report_date,
                    "code": f10_code,
                },
                headers={**EM_HEADERS, "Referer": "https://emweb.securities.eastmoney.com/"},
                timeout=8.0,
            )
            f10_rows = f10_data.get("data") or []
            if f10_rows and isinstance(f10_rows[0], dict):
                f10_row = f10_rows[0]
        except Exception as exc:
            logger.debug("F10 zcfzbAjaxNew enrich skipped for %s: %s", code, exc)

    def _yi(k: str, row: dict[str, Any] = r0) -> float | None:
        v = row.get(k)
        return round(float(v) / 1e8, 2) if v not in (None, "") else None

    def _r2(k: str, row: dict[str, Any] = r0) -> float | None:
        v = row.get(k)
        return round(float(v), 2) if v not in (None, "") else None

    goodwill_yi = _yi("GOODWILL", f10_row) if f10_row.get("GOODWILL") not in (None, "") else _yi("GOODWILL")
    equity_yi = _yi("TOTAL_EQUITY") or _yi("TOTAL_EQUITY", f10_row)
    goodwill_ratio = round((goodwill_yi / equity_yi) * 100.0, 1) if (goodwill_yi and equity_yi and equity_yi > 0) else None

    contract_yi = (
        _yi("CONTRACT_LIAB", f10_row)
        if f10_row.get("CONTRACT_LIAB") not in (None, "")
        else (_yi("CONTRACT_LIAB") if r0.get("CONTRACT_LIAB") not in (None, "") else _yi("ADVANCE_RECEIVABLES"))
    )
    contract_yoy = (
        _r2("CONTRACT_LIAB_YOY", f10_row)
        if f10_row.get("CONTRACT_LIAB_YOY") not in (None, "")
        else (_r2("CONTRACT_LIAB_RATIO") if r0.get("CONTRACT_LIAB_RATIO") not in (None, "") else _r2("ADVANCE_RECEIVABLES_RATIO"))
    )
    short_loan_yi = (
        _yi("SHORT_LOAN", f10_row) if f10_row.get("SHORT_LOAN") not in (None, "") else _yi("SHORT_LOAN")
    )
    short_loan_yoy = (
        _r2("SHORT_LOAN_YOY", f10_row) if f10_row.get("SHORT_LOAN_YOY") not in (None, "") else _r2("SHORT_LOAN_RATIO")
    )

    return {
        "status": "ok",
        "source": "em_balance_sheet",
        "latest": {
            "report_date": report_date,
            "notice_date": str(r0.get("NOTICE_DATE") or "")[:10],
            "cash_yi": _yi("MONETARYFUNDS"),
            "cash_yoy_pct": _r2("MONETARYFUNDS_RATIO"),
            "ar_yi": _yi("ACCOUNTS_RECE"),
            "ar_yoy_pct": _r2("ACCOUNTS_RECE_RATIO"),
            "inventory_yi": _yi("INVENTORY"),
            "inventory_yoy_pct": _r2("INVENTORY_RATIO"),
            "contract_liab_yi": contract_yi,
            "contract_liab_yoy_pct": contract_yoy,
            "goodwill_yi": goodwill_yi,
            "goodwill_to_equity_pct": goodwill_ratio,
            "short_loan_yi": short_loan_yi,
            "short_loan_yoy_pct": short_loan_yoy,
            "total_equity_yi": equity_yi,
            "total_assets_yi": _yi("TOTAL_ASSETS"),
        },
    }


async def fetch_stock_f10_ops_and_calendar(code: str, market: str) -> dict[str, Any]:
    """Fetch F10 OperationsRequired (broker report abstracts + target price + major events calendar) and earnings appointment."""
    ops_url = "https://emweb.securities.eastmoney.com/PC_HSF10/OperationsRequired/PageAjax"
    headers = {**EM_HEADERS, "Referer": "https://emweb.securities.eastmoney.com/"}

    async def _fetch_ops() -> dict[str, Any]:
        try:
            data = await _get_json(ops_url, params={"code": _em_f10_code(code, market)}, headers=headers, timeout=9.0)
            return {"status": "ok", "data": data}
        except Exception as exc:
            return {"status": "failed", "error": str(exc)}

    ops_res, appoin_res = await asyncio.gather(
        _fetch_ops(),
        fetch_datacenter_report(
            report_name="RPT_PUBLIC_BS_APPOIN",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="REPORT_DATE",
            sort_type=-1,
            page_size=2,
            source_name="em_earnings_calendar",
        ),
    )

    reports: list[dict[str, Any]] = []
    events: list[dict[str, Any]] = []
    stock_boards: list[dict[str, str]] = []
    if ops_res["status"] == "ok":
        d = ops_res["data"]
        for b in (d.get("ssbk") or [])[:8]:
            b_code_raw = str(b.get("BOARD_CODE") or "").strip()
            b_name = str(b.get("BOARD_NAME") or "").strip()
            if not b_code_raw or not b_name or b_name.endswith("板块"):
                continue
            bk_code = b_code_raw if b_code_raw.startswith("BK") else f"BK{b_code_raw.zfill(4)}"
            stock_boards.append({"code": bk_code, "name": b_name})
        seen_rep_keys: set[tuple[str, str]] = set()
        for r in (d.get("ybzy") or [])[:8]:
            org_nm = str(r.get("source") or "").strip()
            rep_title = str(r.get("title") or "").strip()
            norm_rep_t = re.sub(r"[\s\W_]+", "", rep_title.lower())[:28]
            rep_key = (org_nm.lower(), norm_rep_t)
            if norm_rep_t and rep_key in seen_rep_keys:
                continue
            if norm_rep_t:
                seen_rep_keys.add(rep_key)
            raw_content = str(r.get("content") or "").replace("\u3000", " ").replace("\r", " ").replace("\n", " ").strip()
            reports.append(
                {
                    "date": str(r.get("publish_time") or "")[:10],
                    "org": org_nm,
                    "rating": str(r.get("s_rating_name") or r.get("em_rating_name") or "").strip(),
                    "aim_price": str(r.get("aim_price") or "").strip(),
                    "title": rep_title,
                    "summary": raw_content[:260],
                }
            )
            if len(reports) >= 3:
                break
        dstx_groups = (d.get("dstx") or {}).get("data") or []
        for grp in dstx_groups:
            items_in_grp = grp if isinstance(grp, list) else [grp]
            for ev in items_in_grp:
                if not isinstance(ev, dict):
                    continue
                ev_type = str(ev.get("EVENT_TYPE") or "").strip()
                if ev_type in {"融资融券", "大宗交易", "龙虎榜", "股东户数"}:
                    continue
                content = str(ev.get("LEVEL1_CONTENT") or "").strip()
                if content:
                    events.append(
                        {
                            "date": str(ev.get("NOTICE_DATE") or "")[:10],
                            "type": ev_type,
                            "content": content[:140],
                        }
                    )

    earnings_cal = None
    if appoin_res["status"] == "ok" and appoin_res["rows"]:
        a0 = appoin_res["rows"][0]
        earnings_cal = {
            "report_name": str(a0.get("REPORT_TYPE_NAME") or "").strip(),
            "appoint_date": str(a0.get("APPOINT_PUBLISH_DATE") or a0.get("FIRST_APPOINT_DATE") or "")[:10],
            "actual_date": str(a0.get("ACTUAL_PUBLISH_DATE") or "")[:10],
            "is_published": str(a0.get("IS_PUBLISH") or "") == "1",
        }

    return {
        "broker_reports": {
            "status": "ok" if ops_res["status"] == "ok" else "failed",
            "source": "em_broker_reports",
            "items": reports[:3],
            "error": ops_res.get("error"),
        },
        "major_events": {
            "status": "ok" if (ops_res["status"] == "ok" or appoin_res["status"] == "ok") else "failed",
            "source": "em_major_events",
            "events": events[:5],
            "earnings_calendar": earnings_cal,
            "stock_boards": stock_boards[:5],
            "error": ops_res.get("error") or appoin_res.get("error"),
        },
    }


async def fetch_stock_major_holder_plan(code: str) -> dict[str, Any]:
    """Fetch 5%+ major shareholder increase/decrease announcements."""
    res = await fetch_datacenter_report(
        report_name="RPT_SHARE_HOLDER_INCREASE",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="NOTICE_DATE",
        sort_type=-1,
        page_size=5,
        source_name="em_major_holder_plan",
    )
    if res["status"] != "ok":
        return res
    cutoff = (datetime.now() - timedelta(days=365)).strftime("%Y-%m-%d")
    items = []
    for r in res["rows"]:
        nd = str(r.get("NOTICE_DATE") or "")[:10]
        items.append(
            {
                "notice_date": nd,
                "holder": str(r.get("HOLDER_NAME") or "").strip()[:36],
                "direction": str(r.get("DIRECTION") or "").strip(),
                "change_shares_wan": round(float(r.get("CHANGE_NUM") or 0), 2),
                "change_ratio_pct": round(float(r.get("CHANGE_RATE") or 0), 2) if r.get("CHANGE_RATE") is not None else None,
                "after_ratio_pct": round(float(r.get("AFTER_CHANGE_RATE") or 0), 2) if r.get("AFTER_CHANGE_RATE") is not None else None,
                "is_recent_1y": nd >= cutoff,
            }
        )
    return {"status": "ok", "source": "em_major_holder_plan", "items": items}


async def fetch_stock_top_holders_and_inst(code: str) -> dict[str, Any]:
    """Fetch Top 10 tradable shareholders changes & institutional holdings summary."""
    fh_res, org_res = await asyncio.gather(
        fetch_datacenter_report(
            report_name="RPT_F10_EH_FREEHOLDERS",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="END_DATE,HOLDER_RANK",
            sort_type="-1,1",
            page_size=10,
            source_name="em_freeholders",
            columns="END_DATE,REPORT_DATE_NAME,HOLDER_RANK,HOLDER_NAME,FREE_HOLDNUM_RATIO,HOLD_NUM_CHANGE,HOLDER_TYPE",
        ),
        fetch_datacenter_report(
            report_name="RPT_MAIN_ORGHOLD",
            filter_expr=f'(SECURITY_CODE="{code}")',
            sort_col="REPORT_DATE",
            sort_type=-1,
            page_size=8,
            source_name="em_orghold",
            columns="REPORT_DATE,ORG_TYPE,ORG_TYPE_NAME,HOULD_NUM,FREESHARES_RATIO,HOLDCHA,HOLDCHA_RATIO",
        ),
    )
    if fh_res["status"] != "ok" and org_res["status"] != "ok":
        return {"status": "failed", "source": "em_top_holders_inst", "error": fh_res.get("error") or org_res.get("error")}

    fh_rows = fh_res.get("rows") or []
    fh_latest_date = str(fh_rows[0].get("END_DATE") or "")[:10] if fh_rows else ""
    fh_report_name = str(fh_rows[0].get("REPORT_DATE_NAME") or fh_latest_date) if fh_rows else ""
    top_holders = [
        {
            "rank": r.get("HOLDER_RANK"),
            "name": str(r.get("HOLDER_NAME") or "").strip()[:32],
            "ratio_pct": round(float(r.get("FREE_HOLDNUM_RATIO") or 0), 2),
            "change": str(r.get("HOLD_NUM_CHANGE") or "不变").strip(),
        }
        for r in fh_rows
        if str(r.get("END_DATE") or "")[:10] == fh_latest_date
    ]

    org_rows = org_res.get("rows") or []
    org_latest_date = str(org_rows[0].get("REPORT_DATE") or "")[:10] if org_rows else ""
    inst_breakdown = [
        {
            "type": str(r.get("ORG_TYPE_NAME") or "").strip(),
            "count": int(r["HOULD_NUM"]) if r.get("HOULD_NUM") is not None else 0,
            "free_ratio_pct": round(float(r.get("FREESHARES_RATIO") or 0), 2),
            "action": str(r.get("HOLDCHA") or "").strip(),
            "change_pct": round(float(r["HOLDCHA_RATIO"]), 1) if r.get("HOLDCHA_RATIO") is not None else None,
        }
        for r in org_rows
        if str(r.get("REPORT_DATE") or "")[:10] == org_latest_date
    ]

    return {
        "status": "ok",
        "source": "em_top_holders_inst",
        "report_name": fh_report_name or org_latest_date,
        "end_date": fh_latest_date or org_latest_date,
        "top_holders": top_holders,
        "inst_breakdown": inst_breakdown,
    }


async def fetch_stock_main_business(code: str) -> dict[str, Any]:
    """Fetch revenue & gross margin breakdown by product/industry segment."""
    res = await fetch_datacenter_report(
        report_name="RPT_F10_FN_MAINOP",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="REPORT_DATE,MAINOP_TYPE,MAIN_BUSINESS_INCOME",
        sort_type="-1,1,-1",
        page_size=15,
        source_name="em_main_business",
        columns="REPORT_DATE,REPORT_NAME,MAINOP_TYPE,ITEM_NAME,MAIN_BUSINESS_INCOME,MBI_RATIO,GROSS_RPOFIT_RATIO",
    )
    if res["status"] != "ok":
        return res
    rows = res["rows"]
    if not rows:
        return {"status": "ok", "source": "em_main_business", "report_name": "", "items": []}

    latest_date = str(rows[0].get("REPORT_DATE") or "")[:10]
    latest_name = str(rows[0].get("REPORT_NAME") or latest_date)
    same_period = [r for r in rows if str(r.get("REPORT_DATE") or "")[:10] == latest_date]
    # Prefer by-product breakdown (MAINOP_TYPE == "2"), fallback to by-industry ("1")
    by_prod = [r for r in same_period if str(r.get("MAINOP_TYPE") or "") == "2"]
    chosen = by_prod if by_prod else [r for r in same_period if str(r.get("MAINOP_TYPE") or "") == "1"]
    chosen.sort(key=lambda x: float(x.get("MAIN_BUSINESS_INCOME") or 0), reverse=True)

    items = [
        {
            "name": str(r.get("ITEM_NAME") or "").strip()[:30],
            "income_yi": round(float(r.get("MAIN_BUSINESS_INCOME") or 0) / 1e8, 2),
            "ratio_pct": round(float(r.get("MBI_RATIO") or 0) * 100.0, 1),
            "gross_margin_pct": round(float(r["GROSS_RPOFIT_RATIO"]) * 100.0, 1) if r.get("GROSS_RPOFIT_RATIO") is not None else None,
        }
        for r in chosen[:4]
    ]
    return {"status": "ok", "source": "em_main_business", "report_date": latest_date, "report_name": latest_name, "items": items}


async def fetch_stock_dividend(code: str) -> dict[str, Any]:
    """Fetch recent cash dividend & ex-dividend records."""
    res = await fetch_datacenter_report(
        report_name="RPT_SHAREBONUS_DET",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="REPORT_DATE",
        sort_type=-1,
        page_size=3,
        source_name="em_dividend",
        columns="REPORT_DATE,IMPL_PLAN_PROFILE,EX_DIVIDEND_DATE,ASSIGN_PROGRESS,DIVIDENT_RATIO",
    )
    if res["status"] != "ok":
        return res
    items = [
        {
            "report_date": str(r.get("REPORT_DATE") or "")[:10],
            "plan": str(r.get("IMPL_PLAN_PROFILE") or "").strip(),
            "ex_date": str(r.get("EX_DIVIDEND_DATE") or "")[:10],
            "progress": str(r.get("ASSIGN_PROGRESS") or "").strip(),
            "yield_pct": round(float(r["DIVIDENT_RATIO"]) * 100.0, 2) if r.get("DIVIDENT_RATIO") is not None else None,
        }
        for r in res["rows"]
    ]
    return {"status": "ok", "source": "em_dividend", "items": items}


def _truncate_survey_qa_semantically(raw: str, max_chars: int = 2000) -> str:
    """Keep complete numbered Q&A blocks up to `max_chars` without ever cutting a question mid-sentence."""
    text = re.sub(r"\r\n?", "\n", raw or "").strip()
    text = re.sub(
        r"(尊敬的投资者，?您好[!！。,.，]*|您好[!！。,.，]*|谢谢(您的)?(关注|提问)[!！。,.，]*|感谢(您的)?(关注|提问)[!！。,.，]*)",
        "",
        text,
    )
    text = re.sub(r"[ \t\u3000]+", " ", text)
    text = re.sub(r"\n{2,}", "\n", text).strip()
    if len(text) <= max_chars:
        return text.replace("\n", " ")

    # Split at numbered Q&A boundaries (e.g. "1、", "2.", "Q1:", "问题1:", "1.问题:")
    blocks = [
        b.strip().replace("\n", " ")
        for b in re.split(r"(?=(?:^|\n)\s*(?:[0-9]{1,2}\s*[、.．:：]|Q\s*[0-9]{1,2}\s*[:：.]?|问(?:题)?\s*[0-9]{1,2}\s*[:：.]))", text)
        if b.strip()
    ]
    if len(blocks) <= 1:
        # Fallback: cut cleanly at the last Chinese/English sentence terminator before max_chars
        window = text.replace("\n", " ")[:max_chars]
        last_stop = max(window.rfind("。"), window.rfind("！"), window.rfind("？"), window.rfind(";"))
        if last_stop >= int(max_chars * 0.55):
            return window[: last_stop + 1] + "（后文略）"
        return window + "…"

    kept: list[str] = []
    used = 0
    for idx, blk in enumerate(blocks):
        if kept and used + len(blk) + 1 > max_chars:
            omitted = len(blocks) - idx
            kept.append(f"（以下尚有 {omitted} 组问答略）")
            break
        kept.append(blk)
        used += len(blk) + 1
    return " ".join(kept)


async def fetch_stock_survey_qa(code: str) -> dict[str, Any]:
    """Fetch official management Q&A transcript from recent earnings briefings / institutional surveys."""
    res = await fetch_datacenter_report(
        report_name="RPT_ORG_SURVEY",
        filter_expr=f'(SECURITY_CODE="{code}")',
        sort_col="NOTICE_DATE",
        sort_type=-1,
        page_size=2,
        source_name="em_survey_qa",
        columns="NOTICE_DATE,RECEIVE_START_DATE,RECEIVE_OBJECT,CONTENT",
    )
    if res["status"] != "ok":
        return res
    items = []
    for r in res["rows"]:
        raw = str(r.get("CONTENT") or "").strip()
        if not raw:
            continue
        digest = _truncate_survey_qa_semantically(raw, max_chars=2000)
        if len(digest) < 20:
            continue
        items.append(
            {
                "date": str(r.get("RECEIVE_START_DATE") or r.get("NOTICE_DATE") or "")[:10],
                "audience": str(r.get("RECEIVE_OBJECT") or "").strip()[:50],
                "qa_digest": digest,
            }
        )
        break  # Keep the latest rich transcript so context stays focused
    return {"status": "ok", "source": "em_survey_qa", "items": items}


async def fetch_stock_profit_revision(code: str, market: str) -> dict[str, Any]:
    """Fetch analyst consensus EPS revision momentum (current vs prior month) & 3Y revenue/profit/ROE forecast."""
    url = "https://emweb.securities.eastmoney.com/PC_HSF10/ProfitForecast/PageAjax"
    headers = {**EM_HEADERS, "Referer": "https://emweb.securities.eastmoney.com/"}
    try:
        data = await _get_json(url, params={"code": _em_f10_code(code, market)}, headers=headers, timeout=9.0)
        yctj = data.get("yctj_list") or []
        pjtj = data.get("pjtj") or []

        forecasts = []
        for row in yctj:
            if str(row.get("YEAR_MARK") or "") != "E":
                continue
            eps_cur = float(row["EPS"]) if row.get("EPS") not in (None, "") else None
            eps_prev = float(row["EPS_LASTMONTHS"]) if row.get("EPS_LASTMONTHS") not in (None, "") else None
            rev_pct = None
            if eps_cur is not None and eps_prev is not None and abs(eps_prev) > 1e-6:
                rev_pct = round(((eps_cur - eps_prev) / abs(eps_prev)) * 100.0, 2)
            forecasts.append(
                {
                    "year": row.get("YEAR"),
                    "eps": round(eps_cur, 3) if eps_cur is not None else None,
                    "eps_last_month": round(eps_prev, 3) if eps_prev is not None else None,
                    "eps_revision_pct": rev_pct,
                    "revenue_yi": round(float(row["TOTAL_OPERATE_INCOME"]) / 1e8, 2) if row.get("TOTAL_OPERATE_INCOME") not in (None, "") else None,
                    "net_profit_yi": round(float(row["PARENT_NETPROFIT"]) / 1e8, 2) if row.get("PARENT_NETPROFIT") not in (None, "") else None,
                    "roe_pct": round(float(row["ROE"]), 2) if row.get("ROE") not in (None, "") else None,
                }
            )
        rating_3m = None
        for r in pjtj:
            if str(r.get("DATE_TYPE") or "") in {"3月内", "6月内", "1月内"} and r.get("RATING_ORG_NUM"):
                rating_3m = {
                    "window": r.get("DATE_TYPE"),
                    "compre_rating": r.get("COMPRE_RATING"),
                    "org_num": r.get("RATING_ORG_NUM"),
                }
                if r.get("DATE_TYPE") == "3月内":
                    break
        return {
            "status": "ok",
            "source": "em_profit_revision",
            "forecasts": forecasts[:3],
            "rating_summary": rating_3m,
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_profit_revision", "error": str(exc)}


async def fetch_stock_convertible_bond(code: str) -> dict[str, Any]:
    """Fetch convertible bond linkage (conversion premium, scale, redemption/put trigger prices) if any."""
    res = await fetch_datacenter_report(
        report_name="RPT_BOND_CB_LIST",
        filter_expr=f'(CONVERT_STOCK_CODE="{code}")',
        sort_col="LISTING_DATE",
        sort_type=-1,
        page_size=3,
        source_name="em_convertible_bond",
        columns="SECURITY_CODE,SECURITY_NAME_ABBR,TRANSFER_PRICE,TRANSFER_VALUE,TRANSFER_PREMIUM_RATIO,ACTUAL_ISSUE_SCALE,REDEEM_TRIG_PRICE,RESALE_TRIG_PRICE,LISTING_DATE,DELIST_DATE",
    )
    if res["status"] != "ok":
        return res
    today = datetime.now().strftime("%Y-%m-%d")
    active = []
    for r in res["rows"]:
        delist = str(r.get("DELIST_DATE") or "")[:10]
        if delist and delist < today:
            continue
        active.append(
            {
                "bond_code": str(r.get("SECURITY_CODE") or ""),
                "bond_name": str(r.get("SECURITY_NAME_ABBR") or ""),
                "transfer_price": round(float(r["TRANSFER_PRICE"]), 2) if r.get("TRANSFER_PRICE") not in (None, "") else None,
                "transfer_value": round(float(r["TRANSFER_VALUE"]), 2) if r.get("TRANSFER_VALUE") not in (None, "") else None,
                "premium_pct": round(float(r["TRANSFER_PREMIUM_RATIO"]), 2) if r.get("TRANSFER_PREMIUM_RATIO") not in (None, "") else None,
                "issue_scale_yi": round(float(r["ACTUAL_ISSUE_SCALE"]), 2) if r.get("ACTUAL_ISSUE_SCALE") not in (None, "") else None,
                "redeem_trig_price": round(float(r["REDEEM_TRIG_PRICE"]), 2) if r.get("REDEEM_TRIG_PRICE") not in (None, "") else None,
                "resale_trig_price": round(float(r["RESALE_TRIG_PRICE"]), 2) if r.get("RESALE_TRIG_PRICE") not in (None, "") else None,
            }
        )
    return {"status": "ok", "source": "em_convertible_bond", "items": active}


def _extract_stock_split_events(div_items: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Extract stock bonus/transfer (送股/转增) ex-rights events from recent dividend records."""
    cutoff = (datetime.now() - timedelta(days=760)).strftime("%Y-%m-%d")
    events: list[dict[str, Any]] = []
    for item in div_items or []:
        ex_date = str(item.get("ex_date") or "").strip()[:10]
        plan = str(item.get("plan") or "")
        if not ex_date or ex_date < cutoff or not plan:
            continue
        bonus = 0.0
        transfer = 0.0
        m_b = re.search(r"送\s*([\d.]+)", plan)
        m_t = re.search(r"转\s*([\d.]+)", plan)
        if m_b:
            bonus = float(m_b.group(1))
        if m_t:
            transfer = float(m_t.group(1))
        if bonus + transfer <= 0:
            continue
        factor = 1.0 + (bonus + transfer) / 10.0
        lbl_parts = []
        if bonus > 0:
            lbl_parts.append(f"10送{bonus:g}")
        if transfer > 0:
            lbl_parts.append(f"10转{transfer:g}")
        events.append({"ex_date": ex_date, "factor": factor, "label": "/".join(lbl_parts)})
    events.sort(key=lambda x: x["ex_date"], reverse=True)
    return events


def _annotate_pre_ex_rights_price(
    raw_price: Any,
    event_date: str,
    split_events: list[dict[str, Any]],
) -> str:
    """Return an explicit pre-ex-rights warning tag if `event_date` predates a stock split/bonus ex-date."""
    if not split_events or not event_date or len(event_date) < 10:
        return ""
    try:
        p = float(raw_price)
        if p <= 0:
            return ""
    except (TypeError, ValueError):
        return ""
    applicable = [ev for ev in split_events if event_date[:10] < ev["ex_date"]]
    if not applicable:
        return ""
    combined_factor = 1.0
    labels = []
    for ev in applicable:
        combined_factor *= ev["factor"]
        labels.append(f"{ev['ex_date']} {ev['label']}")
    adj = round(p / combined_factor, 2)
    return f" [除权前未复权价，按{'/'.join(labels)}折算现口径≈{adj}元]"


def _match_stock_comparison_boards(
    all_boards: list[dict[str, Any]],
    stock_boards: list[dict[str, Any]] | None = None,
    profile_industry: str = "",
    consensus_industry: str = "",
    core_themes: list[dict[str, Any]] | None = None,
    max_boards: int = 4,
) -> list[dict[str, Any]]:
    """Match 2-4 exact comparison industry sectors (L1 + L2/L3 sub-sectors) without loose substring hijacking."""
    by_code = {str(b.get("code") or ""): b for b in all_boards if b.get("code")}
    by_name = {str(b.get("name") or ""): b for b in all_boards if b.get("name")}
    matched: list[dict[str, Any]] = []
    seen_names: set[str] = set()

    def _push(b_obj: dict[str, Any] | None) -> None:
        if not b_obj:
            return
        nm = str(b_obj.get("name") or "")
        if nm and nm not in seen_names:
            seen_names.add(nm)
            matched.append(b_obj)

    # 1. Exact BK-code match from F10 ssbk (e.g. 国防军工/军工电子Ⅱ/军工电子Ⅲ, 交通运输/航运港口/航运)
    for sb in stock_boards or []:
        _push(by_code.get(str(sb.get("code") or "")) or by_name.get(str(sb.get("name") or "")))
    # 2. Exact name match from profile.industry & consensus.industry_board (NO loose short-substring hijacking!)
    for cand in (profile_industry, consensus_industry):
        c = str(cand or "").strip()
        if not c:
            continue
        c_clean = c.rstrip("ⅠⅡⅢ123")
        _push(by_name.get(c) or by_name.get(c_clean))
    # 3. Supplement with exact industry match from core themes if fewer than max_boards
    if len(matched) < max_boards:
        for th in (core_themes or [])[:8]:
            _push(by_name.get(str(th.get("board_name") or "").strip()))
            if len(matched) >= max_boards:
                break
    return matched[:max_boards]


# ==============================================================================
# 3. Master Evidence Packet Assembler (Zero Position Leakage!)
# ==============================================================================


async def build_stock_evidence_packet(
    symbol: str,
    stock_name: str = "",
    db: Database | None = None,
    use_cache: bool = True,
) -> dict[str, Any]:
    """Gather all 15+ A-share sources concurrently into a structured, evidence-ID-tagged packet."""
    norm = normalize_a_share_symbol(symbol)
    code, market = norm.code, norm.market

    # Fetch live quote first (fast) if name is missing
    quotes = await asyncio.to_thread(fetch_tencent_quotes, [norm.tx_code], 6.0)
    quote = quotes.get(code)
    resolved_name = stock_name or (quote.get("name") if quote else "") or code

    (
        market_ctx,
        kline_res,
        profile_res,
        fund_flow_res,
        margin_res,
        lockup_res,
        ann_res,
        news_res,
        lhb_res,
        forecast_res,
        fin_res,
        holder_res,
        themes_res,
        insider_res,
        block_res,
        pledge_res,
        org_res,
        val_hist_res,
        peer_res,
        lhb_desks_res,
        bal_res,
        ops_cal_res,
        major_plan_res,
        top_holders_res,
        main_biz_res,
        div_res,
        survey_qa_res,
        profit_rev_res,
        cb_bond_res,
    ) = await asyncio.gather(
        fetch_market_context(db=db, use_cache=use_cache),
        fetch_tx_kline_async(norm.tx_code, period="day", count=260, adjust="qfq"),
        fetch_stock_profile_em(code, market),
        fetch_stock_fund_flow(code, market, days=15, quote=quote),
        fetch_stock_margin(code),
        fetch_stock_lockup_expiry(code),
        fetch_stock_announcements(code, limit=12),
        fetch_stock_news(code, resolved_name, limit=12),
        fetch_stock_dragon_tiger(code),
        fetch_stock_earnings_forecast(code),
        fetch_stock_financials_f10(code),
        fetch_stock_holder_num(code),
        fetch_stock_core_themes(code),
        fetch_stock_insider_trades(code),
        fetch_stock_block_trades(code),
        fetch_stock_pledge(code),
        fetch_stock_org_consensus(code),
        fetch_stock_valuation_history(code),
        fetch_stock_peer_comparison(code, market),
        fetch_stock_lhb_desks(code),
        fetch_stock_balance_sheet(code),
        fetch_stock_f10_ops_and_calendar(code, market),
        fetch_stock_major_holder_plan(code),
        fetch_stock_top_holders_and_inst(code),
        fetch_stock_main_business(code),
        fetch_stock_dividend(code),
        fetch_stock_survey_qa(code),
        fetch_stock_profit_revision(code, market),
        fetch_stock_convertible_bond(code),
    )
    broker_rep_res = ops_cal_res["broker_reports"]
    major_events_res = ops_cal_res["major_events"]

    # Automatic F10 fallback for `em_stock_info` when Eastmoney push2 is under maintenance
    if profile_res.get("status") != "ok":
        fin0 = (fin_res.get("periods") or [None])[0] if fin_res.get("status") == "ok" else None
        ind_fb = (
            str((org_res.get("consensus") or {}).get("industry_board") or "").strip()
            or (str((major_events_res.get("stock_boards") or [{}])[0].get("name") or "").strip() if major_events_res.get("stock_boards") else "")
            or (str((themes_res.get("items") or [{}])[0].get("board_name") or "").strip() if themes_res.get("items") else "")
        )
        if fin0 or ind_fb:
            net_m = (fin0 or {}).get("net_margin_pct")
            if net_m is None and fin0 and fin0.get("net_profit_yi") is not None and fin0.get("revenue_yi"):
                try:
                    net_m = round((float(fin0["net_profit_yi"]) / float(fin0["revenue_yi"])) * 100.0, 2)
                except (TypeError, ValueError, ZeroDivisionError):
                    net_m = None
            profile_res = {
                "status": "ok",
                "source": "em_stock_info_f10_fallback",
                "data": {
                    "name": resolved_name,
                    "industry": ind_fb or "--",
                    "region": "--",
                    "total_mv_yi": (quote or {}).get("total_mv_yi"),
                    "circ_mv_yi": (quote or {}).get("circ_mv_yi"),
                    "pe_ttm": (quote or {}).get("pe_ttm"),
                    "pb": (quote or {}).get("pb"),
                    "roe_pct": (fin0 or {}).get("roe_pct"),
                    "gross_margin_pct": (fin0 or {}).get("gross_margin_pct"),
                    "net_margin_pct": net_m if net_m is not None else "--",
                    "revenue_yoy_pct": (fin0 or {}).get("revenue_yoy_pct"),
                    "net_profit_yoy_pct": (fin0 or {}).get("net_profit_yoy_pct"),
                },
            }

    bars = kline_res.get("bars") or []
    technicals = compute_technical_indicators(bars) if bars else {"status": "failed", "error": kline_res.get("error")}
    chips = compute_chip_distribution(bars) if bars else {"status": "failed", "error": kline_res.get("error")}
    weekly_struct = compute_weekly_structure(bars) if bars else {"status": "failed", "error": kline_res.get("error")}

    # Load active stock-specific EMPIRICAL_MISS falsification cards (FIFO <= 3, 90d auto-expiry, zero GLOBAL dogmas)
    memories: list[dict[str, Any]] = []
    if db is not None:
        from src.db import expire_stale_memories_in_conn

        with db.connect() as conn:
            expire_stale_memories_in_conn(conn)
            rows = conn.execute(
                """
                SELECT id, symbol, category, lesson, confidence_tier, memory_kind, regime_tag,
                       origin_week, validated_count, expires_at, created_at
                FROM stock_memories
                WHERE active = 1 AND symbol = ? AND memory_kind = 'EMPIRICAL_MISS'
                ORDER BY origin_week DESC, id DESC LIMIT 3
                """,
                (code,),
            ).fetchall()
            memories = [dict(r) for r in rows]

    # Build numbered evidence index for strict citation by Thesis/Stress/Arbiter
    evidence_items: list[dict[str, Any]] = []
    eid = 0

    def _add_ev(
        tag: str,
        category: str,
        text: str,
        source: str,
        date_str: str = "",
        extra: dict[str, Any] | None = None,
    ) -> None:
        nonlocal eid
        eid += 1
        item: dict[str, Any] = {
            "id": f"{tag}{eid}",
            "category": category,
            "source": source,
            "date": date_str,
            "text": text,
        }
        if extra:
            item.update(extra)
        evidence_items.append(item)

    if quote:
        _add_ev(
            "Q",
            "一手行情",
            f"{resolved_name}({code}) 最新价 {quote.get('price')} 元，今日涨跌幅 {quote.get('change_pct')}%，"
            f"换手率 {quote.get('turnover_pct')}%，成交额 {quote.get('amount_wan')} 万元，"
            f"PE(TTM)={quote.get('pe_ttm')}，PB={quote.get('pb')}，流通市值 {quote.get('circ_mv_yi')} 亿元。",
            "tencent_quote",
            quote.get("quote_time", ""),
        )
    if profile_res.get("status") == "ok":
        d = profile_res["data"]
        reg_val = str(d.get("region") or "").strip()
        reg_suffix = f"（{reg_val}）" if reg_val and reg_val not in {"--", "-", "None"} else ""
        _add_ev(
            "F",
            "基本面概况",
            f"所属行业 {d.get('industry')}{reg_suffix}，ROE={d.get('roe_pct')}%，"
            f"毛利率={d.get('gross_margin_pct')}%，净利率={d.get('net_margin_pct')}%，"
            f"营收同比={d.get('revenue_yoy_pct')}%，净利润同比={d.get('net_profit_yoy_pct')}%。",
            "em_stock_info",
        )
    if technicals.get("status") == "ok":
        _add_ev(
            "T",
            "技术指标",
            f"均线状态：{technicals['ma_alignment']}（MA5={technicals['ma5']}, MA10={technicals['ma10']}, "
            f"MA20={technicals['ma20']}, MA60={technicals['ma60']}）；MACD={technicals['macd_signal']} "
            f"(DIF={technicals['macd_dif']}, DEA={technicals['macd_dea']})；RSI14={technicals['rsi14']}；"
            f"KDJ(K={technicals['kdj_k']},D={technicals['kdj_d']},J={technicals['kdj_j']})；"
            f"近5日/20日/60日涨跌={technicals['ret_5d_pct']}% / {technicals['ret_20d_pct']}% / {technicals['ret_60d_pct']}%；"
            f"20日区间=[{technicals['low_20d']}, {technicals['high_20d']}]，60日高点回撤={technicals['drawdown_from_60d_high_pct']}%，"
            f"量比(vs20日)={technicals['vol_ratio_vs_20d']}。",
            "calc_technicals",
            technicals.get("as_of_date", ""),
        )
    if chips.get("status") == "ok":
        _add_ev(
            "T",
            "筹码分布",
            f"估算获利盘比例 {chips['profit_ratio_pct']}%，市场平均成本 {chips['avg_cost']} 元"
            f"（现价偏离 {chips['price_vs_avg_cost_pct']}%），90%筹码区间 [{chips['cost_90_low']}, {chips['cost_90_high']}]，"
            f"集中度 {chips['concentration_90_pct']}%；结论：{chips['chip_signal']}。",
            "calc_cyq",
        )
    if weekly_struct.get("status") == "ok":
        ws = weekly_struct
        _add_ev(
            "T",
            "周线结构与波动统计",
            f"周线状态：{ws['w_alignment']}（周MA5={ws['w_ma5']}, 周MA10={ws['w_ma10']}, 周MA20={ws['w_ma20']}；{ws['w_macd_signal']}）；"
            f"最近一周涨跌 {ws['latest_week_ret_pct']}%；近{ws['sample_weeks']}周涨跌幅分布：P10={ws['week_ret_p10_pct']}% / 中位={ws['week_ret_p50_pct']}% / P90={ws['week_ret_p90_pct']}%（周胜率 {ws['week_win_rate_pct']}%）；"
            f"日ATR14={ws['atr14_pct']}%（推算周自然波幅 ±{ws['weekly_atr_est_pct']}%）；近5日量能处近一年 {ws['vol_5d_pct_rank']}% 分位（{ws['vol_regime']}）。",
            "calc_weekly_structure",
            ws.get("as_of_date", ""),
        )
    if fund_flow_res.get("status") == "ok":
        s = fund_flow_res["summary"]
        ff_src = str(fund_flow_res.get("source") or "cls_fund_flow")
        ld = s["latest_day"]
        if ff_src == "cls_fund_flow":
            ladder = s.get("ladder") or {}
            header_txt = (
                f"近3日主力净流入 {s.get('main_net_3d_wan', 0.0):+.1f} 万元，"
                f"近5日主力净流入 {s['main_net_5d_wan']:+.1f} 万元，"
                f"近10日主力净流入 {s['main_net_10d_wan']:+.1f} 万元，"
                f"近20日主力净流入 {s.get('main_net_20d_wan', 0.0):+.1f} 万元；"
            )
            if ld.get("zero_turnover_window"):
                detail_txt = f"当日({ld['date']})处于盘前未成交或停牌窗口（无当日分档成交），请以多日累计主力净额为准。"
            else:
                dt_lbl = f"{ld['date']} {ld.get('time') or ''}".strip()
                ratio_part = f"占成交额 {ld['main_ratio_pct']:+.2f}%，" if ld.get("main_ratio_pct") is not None else ""
                detail_txt = (
                    f"最新交易日({dt_lbl})主力净流入 {ld['main_net_wan']:+.1f} 万元"
                    f"（{ratio_part}主力买 {ld.get('main_in_wan', 0.0):.1f}万 / 卖 {ld.get('main_out_wan', 0.0):.1f}万；"
                    f"零和四档拆解：超大单 {ld.get('super_net_wan', 0.0):+.1f}万 / 大单 {ld.get('large_net_wan', 0.0):+.1f}万 / "
                    f"中单 {ld.get('medium_net_wan', 0.0):+.1f}万 / 小单 {ld.get('small_net_wan', 0.0):+.1f}万）；"
                    f"分段阶梯还原：当日 {ld['main_net_wan']:+.0f}万 → 前2~3日合计 {ladder.get('prev_2_3d_wan', 0.0):+.0f}万 → "
                    f"前4~5日合计 {ladder.get('prev_4_5d_wan', 0.0):+.0f}万 → 前6~10日合计 {ladder.get('prev_6_10d_wan', 0.0):+.0f}万。"
                )
            _add_ev("C", "个股资金流", header_txt + detail_txt, ff_src, ld["date"])
        else:
            recent5 = (fund_flow_res.get("recent_days") or [])[-5:]
            daily_str = "；".join(
                f"{d['date'][5:]}主力{d.get('main_net_wan', 0):+.0f}万(超大单{d.get('super_net_wan', 0):+.0f}/小单{d.get('small_net_wan', 0):+.0f})"
                for d in recent5
            )
            _add_ev(
                "C",
                "个股资金流",
                f"【东财同口径零和备源】近5日主力净流入 {s['main_net_5d_wan']} 万元，近10日主力净流入 {s['main_net_10d_wan']} 万元；"
                f"最近一日({ld['date']})主力净流入 {ld['main_net_wan']} 万元（占比 {ld.get('main_ratio_pct')}%）。"
                + (f"近5日逐日明细：{daily_str}。" if daily_str else ""),
                ff_src,
                ld["date"],
            )
    if margin_res.get("status") == "ok" and margin_res.get("recent_days"):
        m_days = margin_res["recent_days"]
        latest_m = m_days[0]
        trend_txt = ""
        if len(m_days) >= 2 and latest_m.get("rz_balance_yi") is not None and m_days[-1].get("rz_balance_yi") is not None:
            diff_yi = round(latest_m["rz_balance_yi"] - m_days[-1]["rz_balance_yi"], 2)
            trend_txt = f"；近{len(m_days)}日融资余额变化 {diff_yi:+.2f} 亿元（{m_days[-1]['date']} 为 {m_days[-1]['rz_balance_yi']} 亿元）"
        _add_ev(
            "C",
            "融资融券",
            f"最新两融({latest_m['date']})：融资余额 {latest_m['rz_balance_yi']} 亿元，"
            f"当日融资净买入 {latest_m['rz_net_buy_wan']} 万元，融券余额 {latest_m['rq_balance_wan']} 万元{trend_txt}。",
            "em_margin_trading",
            latest_m["date"],
        )
    if fin_res.get("status") == "ok" and fin_res.get("periods"):
        p0 = fin_res["periods"][0]
        q_str = ""
        if p0.get("q_profit_yoy_pct") is not None or p0.get("q_profit_qoq_pct") is not None:
            q_str = f"；单季净利同比 {p0.get('q_profit_yoy_pct')}% / 环比 {p0.get('q_profit_qoq_pct')}%"
        _add_ev(
            "F",
            "多期财报与现金流",
            f"{p0['report_name']}（公告日{p0['notice_date']}）：营收 {p0['revenue_yi']} 亿（同比 {p0['revenue_yoy_pct']}%），"
            f"归母净利 {p0['net_profit_yi']} 亿（同比 {p0['net_profit_yoy_pct']}%），扣非净利 {p0['deduct_profit_yi']} 亿（同比 {p0['deduct_profit_yoy_pct']}%）"
            f"{q_str}；经营性现金流净额 {p0['ocf_yi']} 亿（同比 {p0['ocf_yoy_pct']}%，净现比 {p0['ocf_to_profit']}）；"
            f"毛利率 {p0['gross_margin_pct']}%，ROE {p0['roe_pct']}%，资产负债率 {p0['debt_ratio_pct']}%，应收账款周转 {p0['ar_days']} 天。",
            "em_financials",
            p0.get("notice_date", ""),
        )
        if len(fin_res["periods"]) > 1:
            hist_str = " | ".join(
                f"{x['report_name']}:营收{x['revenue_yi']}亿({x['revenue_yoy_pct']}%) 净利{x['net_profit_yi']}亿({x['net_profit_yoy_pct']}%) 现金流{x['ocf_yi']}亿"
                for x in fin_res["periods"][1:4]
            )
            _add_ev("F", "历史财报趋势", hist_str, "em_financials")
    if holder_res.get("status") == "ok" and holder_res.get("items"):
        h0 = holder_res["items"][0]
        hist_h = " → ".join(f"{x['end_date']}:{x['holder_num']}户({x['change_pct']}%)" for x in reversed(holder_res["items"][:3]))
        _add_ev(
            "C",
            "股东户数变化",
            f"最新截止 {h0['end_date']} 股东户数 {h0['holder_num']} 户（较上期 {h0['change_num']:+d} 户 / {h0['change_pct']:+.2f}%，"
            f"户均持股 {h0['avg_hold_shares']} 股）；近3期趋势：{hist_h}。",
            "em_holder_num",
            h0["end_date"],
        )
    if themes_res.get("status") == "ok" and themes_res.get("items"):
        t_names = "、".join(x["board_name"] for x in themes_res["items"][:6])
        reasons = "；".join(f"[{x['board_name']}] {x['reason']}" for x in themes_res["items"][:2] if x.get("reason"))
        _add_ev(
            "F",
            "官方核心题材",
            f"核心归属板块：{t_names}。" + (f"入选要点：{reasons}" if reasons else ""),
            "em_core_themes",
        )
    split_events = _extract_stock_split_events(div_res.get("items") or []) if div_res.get("status") == "ok" else []

    if insider_res.get("status") == "ok":
        ins_text, ins_date = _format_insider_evidence(insider_res.get("items") or [], split_events)
        _add_ev("R", "高管增减持明细", ins_text, "em_insider_trades", ins_date)
    if block_res.get("status") == "ok" and block_res.get("items"):
        desc = "；".join(
            f"{x['date']} 成交价{x['price']}元{_annotate_pre_ex_rights_price(x.get('price'), x.get('date', ''), split_events)}"
            f"(折溢价{x['premium_pct']:+.2f}%, {x['amount_wan']}万, 买方:{x['buyer']})"
            for x in block_res["items"][:4]
        )
        _add_ev("C", "大宗交易", f"近期大宗交易记录：{desc}", "em_block_trades", block_res["items"][0]["date"])
    if pledge_res.get("status") == "ok" and pledge_res.get("latest"):
        pl = pledge_res["latest"]
        _add_ev(
            "R",
            "股权质押",
            _format_pledge_evidence(pl),
            "em_pledge",
            pl["date"],
        )
    if org_res.get("status") == "ok":
        cons = org_res.get("consensus") or {}
        survs = org_res.get("surveys") or []
        parts_o = []
        if cons:
            eps_s = " / ".join(cons.get("eps_forecast") or [])
            parts_o.append(
                f"二级行业 {cons.get('industry_board') or '--'}；机构评级统计：覆盖{cons.get('rating_org_num') or 0}家"
                f"(买入{cons.get('rating_buy_num') or 0}/增持{cons.get('rating_add_num') or 0}/中性{cons.get('rating_neutral_num') or 0})"
                + (f"；一致EPS预测：{eps_s}" if eps_s else "")
            )
        if survs:
            sv_str = "；".join(f"{x['date']}({x['way']}, 接待{x['org_count'] or '--'}家)" for x in survs[:3])
            parts_o.append(f"近期调研：{sv_str}")
        if parts_o:
            _add_ev("F", "机构调研与一致预期", "；".join(parts_o) + "。", "em_org_consensus")
    if lockup_res.get("status") == "ok":
        if lockup_res["has_upcoming_lockup"]:
            desc = "; ".join(
                f"{u['free_date']} 解禁 {u['free_shares_wan']}万股(占总股本{u['free_ratio_pct']}%, {u['share_type']})"
                for u in lockup_res["upcoming_90d"]
            )
            _add_ev("R", "风险雷区-限售解禁", f"未来90天存在限售解禁：{desc}", "em_lockup_expiry")
        else:
            _add_ev("R", "风险排查-限售解禁", "未来90天暂无限售解禁排期。", "em_lockup_expiry")
    if lhb_res.get("status") == "ok" and lhb_res.get("recent_45d"):
        desc = "; ".join(
            f"{x['date']}({x['reason']}, 涨跌{x['change_pct']}%, 龙虎榜净买{x['net_buy_wan']}万)"
            for x in lhb_res["recent_45d"][:3]
        )
        _add_ev("C", "龙虎榜", f"近45日上榜记录：{desc}", "em_dragon_tiger")
    if forecast_res.get("status") == "ok" and forecast_res.get("items"):
        f0 = forecast_res["items"][0]
        fc_text, fc_date = _format_forecast_evidence(f0)
        _add_ev(
            "F",
            "业绩预告",
            fc_text,
            "earnings_forecast",
            fc_date,
        )
    if val_hist_res.get("status") == "ok" and val_hist_res.get("data"):
        vh = val_hist_res["data"]
        v_parts = []
        for label, key in (("PE(TTM)", "pe_ttm"), ("PB(MRQ)", "pb_mrq"), ("PS(TTM)", "ps_ttm")):
            st = vh.get(key)
            if not st:
                continue
            if st.get("pct_rank") is not None:
                v_parts.append(
                    f"{label}={st['current']}（近{vh['total_days']}交易日 {st['pct_rank']}% 分位，区间[{st['min']}, {st['max']}]，中位{st['median']}）"
                )
            else:
                v_parts.append(f"{label}={st['current']}({st.get('note', '分位不可用')})")
        if v_parts:
            _add_ev(
                "F",
                "历史估值分位",
                f"区间 {vh['start_date']}~{vh['as_of']}：" + "；".join(v_parts) + "。",
                "em_valuation_hist",
                vh["as_of"],
            )
    if peer_res.get("status") == "ok" and peer_res.get("data"):
        pd = peer_res["data"]
        p_parts = []
        im = pd.get("industry_median")
        ia = pd.get("industry_avg")
        if im:
            p_parts.append(
                f"行业中值 PE(TTM)={im['pe_ttm']} / PB={im['pb_mrq']} / PS={im['ps_ttm']} / PEG={im['peg']}"
            )
        if ia:
            p_parts.append(f"行业均值 PB={ia['pb_mrq']} / PS={ia['ps_ttm']}")
        if pd.get("top_peers"):
            peers_s = "、".join(
                f"{x['name']}("
                + (f"今日{float(x['change_pct']):+.2f}%," if x.get("change_pct") is not None else "")
                + f"PE={x['pe_ttm']},PB={x['pb_mrq']})"
                for x in pd["top_peers"][:3]
            )
            p_parts.append(f"主要同行：{peers_s}")
        if pd.get("vs_hs300"):
            ex_s = "；".join(
                f"{x['period']}个股{x['stock_pct']:+.1f}% vs 沪深300 {x['hs300_pct']:+.1f}%(超额{x['excess_pct']:+.1f}%)"
                for x in pd["vs_hs300"][:3]
            )
            p_parts.append(f"相对大盘强弱：{ex_s}")
        if p_parts:
            _add_ev("F", "同行估值与相对强弱", "；".join(p_parts) + "。", "em_peer_compare")
    if bal_res.get("status") == "ok" and bal_res.get("latest"):
        bl = bal_res["latest"]
        risk_flags = []
        if (bl.get("ar_yoy_pct") or 0) >= 50:
            risk_flags.append("【应收账款高增警惕】")
        if (bl.get("goodwill_to_equity_pct") or 0) >= 20:
            risk_flags.append("【高商誉减值风险】")
        b_parts = [
            f"货币资金 {bl['cash_yi']}亿(同比{bl['cash_yoy_pct']}%)",
            f"应收账款 {bl['ar_yi']}亿(同比{bl['ar_yoy_pct']}%)",
            f"存货 {bl['inventory_yi']}亿(同比{bl['inventory_yoy_pct']}%)",
        ]
        if bl.get("contract_liab_yi") is not None:
            cl_yoy = f"(同比{bl['contract_liab_yoy_pct']:+.2f}%)" if bl.get("contract_liab_yoy_pct") is not None else ""
            b_parts.append(f"合同负债/预收 {bl['contract_liab_yi']}亿{cl_yoy}")
        if bl.get("goodwill_yi") is not None:
            b_parts.append(f"商誉 {bl['goodwill_yi']}亿(占净资产{bl['goodwill_to_equity_pct']}%)")
        if bl.get("short_loan_yi") is not None:
            sl_yoy = f"(同比{bl['short_loan_yoy_pct']:+.2f}%)" if bl.get("short_loan_yoy_pct") is not None else ""
            b_parts.append(f"短期借款 {bl['short_loan_yi']}亿{sl_yoy}")
        b_parts.append(f"净资产 {bl['total_equity_yi']}亿")
        _add_ev(
            "R",
            "资产负债表风控指标",
            f"{''.join(risk_flags)}截至 {bl['report_date']}：" + "，".join(b_parts) + "。",
            "em_balance_sheet",
            bl.get("notice_date") or bl["report_date"],
        )
    if main_biz_res.get("status") == "ok" and main_biz_res.get("items"):
        biz_s = "；".join(
            f"{x['name']} {x['income_yi']}亿(占比{x['ratio_pct']}%"
            + (f", 毛利率{x['gross_margin_pct']}%" if x.get("gross_margin_pct") is not None else "")
            + ")"
            for x in main_biz_res["items"][:4]
        )
        _add_ev(
            "F",
            "主营业务构成",
            f"{main_biz_res['report_name']}分项营收与毛利：{biz_s}。",
            "em_main_business",
            main_biz_res.get("report_date", ""),
        )
    if top_holders_res.get("status") == "ok":
        th_parts = []
        insts = top_holders_res.get("inst_breakdown") or []
        if insts:
            inst_s = "；".join(
                f"{x['type']}{x['count']}家(占流通{x['free_ratio_pct']}%"
                + (f", {x['action']}" if x.get("action") else "")
                + ")"
                for x in insts[:4]
            )
            th_parts.append(f"机构持仓({top_holders_res['report_name']})：{inst_s}")
        holders = top_holders_res.get("top_holders") or []
        if holders:
            movers = [h for h in holders if h["change"] not in ("不变", "")]
            show_h = movers[:4] if movers else holders[:3]
            h_s = "；".join(f"#{h['rank']}{h['name']}({h['ratio_pct']}%, {h['change']})" for h in show_h)
            th_parts.append(f"十大流通股东动向：{h_s}")
        if th_parts:
            _add_ev("C", "十大流通股东与机构持仓", "；".join(th_parts) + "。", "em_top_holders_inst", top_holders_res.get("end_date", ""))
    if lhb_desks_res.get("status") == "ok" and lhb_desks_res.get("latest"):
        ld = lhb_desks_res["latest"]
        if ld["is_recent_90d"]:
            buy_s = "、".join(f"{x['dept']}({x['net_wan']:+.0f}万)" for x in ld["top_buys"][:3])
            sell_s = "、".join(f"{x['dept']}({x['net_wan']:+.0f}万)" for x in ld["top_sells"][:3])
            _add_ev(
                "C",
                "龙虎榜席位明细",
                f"最近上榜 {ld['date']}({ld['reason']})：机构专用买{ld['inst_buy_count']}家/卖{ld['inst_sell_count']}家"
                f"(机构合计净额 {ld['inst_net_wan']:+.1f}万)，沪深股通净额 {ld['north_net_wan']:+.1f}万；"
                f"买前席位：{buy_s or '无'}；卖前席位：{sell_s or '无'}。",
                "em_lhb_desks",
                ld["date"],
            )
    if major_plan_res.get("status") == "ok":
        recent_plans = [x for x in (major_plan_res.get("items") or []) if x.get("is_recent_1y")]
        if recent_plans:
            p_s = "；".join(
                f"{x['notice_date']} {x['holder']} {x['direction']}{x['change_shares_wan']}万股(占总股本{x['change_ratio_pct']}%)"
                for x in recent_plans[:3]
            )
            _add_ev("R", "大股东增减持计划", f"近一年重要股东增减持披露：{p_s}。", "em_major_holder_plan", recent_plans[0]["notice_date"])
        else:
            _add_ev("R", "大股东增减持计划", "近一年无5%以上重要大股东增减持公告记录。", "em_major_holder_plan")
    if broker_rep_res.get("status") == "ok" and broker_rep_res.get("items"):
        for rep in broker_rep_res["items"][:3]:
            ex_note = _annotate_pre_ex_rights_price(rep.get("aim_price"), rep.get("date", ""), split_events) if rep.get("aim_price") else ""
            aim_s = f"，目标价 {rep['aim_price']} 元{ex_note}" if rep.get("aim_price") else ""
            _add_ev(
                "F",
                "卖方研报摘要",
                f"[{rep['org']}|{rep['rating']}{aim_s}] {rep['title']} — {rep['summary']}",
                "em_broker_reports",
                rep["date"],
            )
    if major_events_res.get("status") == "ok":
        ev_parts = []
        cal = major_events_res.get("earnings_calendar")
        if cal and cal.get("report_name"):
            st_txt = f"已于 {cal['actual_date']} 披露" if cal["is_published"] else f"【即将披露】预约日 {cal['appoint_date']}"
            ev_parts.append(f"财报排期：{cal['report_name']}（{st_txt}）")
        for ev in (major_events_res.get("events") or [])[:4]:
            ev_parts.append(f"{ev['date']}[{ev['type']}] {ev['content']}")
        if ev_parts:
            _add_ev("R", "大事提醒与财报排期", "；".join(ev_parts) + "。", "em_major_events")
    if div_res.get("status") == "ok" and div_res.get("items"):
        d_s = "；".join(_format_dividend_item(x) for x in div_res["items"][:2])
        _add_ev("F", "分红送转记录", f"近期分红方案：{d_s}。", "em_dividend", div_res["items"][0]["ex_date"] or div_res["items"][0]["report_date"])
    if survey_qa_res.get("status") == "ok" and survey_qa_res.get("items"):
        qa0 = survey_qa_res["items"][0]
        qa_text, qa_date = _format_survey_qa_evidence(qa0)
        _add_ev(
            "F",
            "管理层调研问答纪要",
            qa_text,
            "em_survey_qa",
            qa_date,
        )
    if profit_rev_res.get("status") == "ok" and profit_rev_res.get("forecasts"):
        pr_items = []
        for fc in profit_rev_res["forecasts"][:3]:
            rev_tag = ""
            if fc.get("eps_revision_pct") is not None:
                if fc["eps_revision_pct"] > 0.2:
                    rev_tag = f", 较上月【上调{fc['eps_revision_pct']:+.1f}%】"
                elif fc["eps_revision_pct"] < -0.2:
                    rev_tag = f", 较上月【下调{fc['eps_revision_pct']:+.1f}%】"
                else:
                    rev_tag = ", 较上月持平"
            pr_items.append(
                f"{fc['year']}E:EPS={fc['eps']}{rev_tag} / 营收{fc['revenue_yi']}亿 / 净利{fc['net_profit_yi']}亿 / ROE {fc['roe_pct']}%"
            )
        rs = profit_rev_res.get("rating_summary")
        rs_s = f"；{rs['window']}综合评级 {rs['compre_rating']}({rs['org_num']}家)" if rs else ""
        _add_ev("F", "卖方盈利预测与修正动量", " | ".join(pr_items) + rs_s + "。", "em_profit_revision")
    if cb_bond_res.get("status") == "ok" and cb_bond_res.get("items"):
        cb_parts = []
        for b in cb_bond_res["items"][:2]:
            bits = [f"{b['bond_name']}({b['bond_code']})"]
            if b.get("transfer_price") is not None:
                bits.append(f"转股价{b['transfer_price']}元")
            if b.get("transfer_value") is not None:
                bits.append(f"转股价值{b['transfer_value']}")
            if b.get("premium_pct") is not None:
                bits.append(f"溢价率{b['premium_pct']}%")
            if b.get("issue_scale_yi") is not None:
                bits.append(f"规模{b['issue_scale_yi']}亿")
            if b.get("redeem_trig_price") is not None:
                bits.append(f"强赎触发{b['redeem_trig_price']}元")
            if b.get("resale_trig_price") is not None:
                bits.append(f"回售触发{b['resale_trig_price']}元")
            cb_parts.append(" / ".join(bits))
        _add_ev("C", "可转债联动博弈", f"存续可转债：{'；'.join(cb_parts)}。", "em_convertible_bond")

    # Market context evidence
    if market_ctx["benchmarks"].get("status") == "ok":
        idx_str = " | ".join(
            f"{x['name']} {x['price']}({x['change_pct']}%)" for x in market_ctx["benchmarks"]["items"]
        )
        _add_ev("M", "大盘与外盘指数", idx_str, "tx_quotes_batch")
    if market_ctx["a50_and_fx"].get("status") == "ok":
        af = market_ctx["a50_and_fx"]["data"]
        a50_s = f"富时A50 {af['a50']['price']}({af['a50']['change_pct']}%)" if "a50" in af else "A50缺失"
        fx_s = f"离岸人民币 {af['usdcnh']['price']}" if "usdcnh" in af else ""
        _add_ev("M", "夜盘与汇率", f"{a50_s}；{fx_s}", "sina_a50_fx")
    mb_res = market_ctx.get("market_breadth") or {}
    if mb_res.get("status") == "ok":
        mb = mb_res["data"]
        mb_src = str(mb_res.get("source") or "em_market_breadth")
        mb_note = "（腾讯+财联社备源口径）" if mb_src != "em_market_breadth" else ""
        _add_ev(
            "M",
            "两市成交额与涨跌广度",
            f"沪深两市总成交额 {mb['total_amount_yi']} 亿元（沪市 {mb['sh_amount_yi']}亿 / 深市 {mb['sz_amount_yi']}亿 / 创业板 {mb['cyb_amount_yi']}亿）；"
            f"全市场上涨 {mb['up_count']} 家、下跌 {mb['down_count']} 家、平盘 {mb['flat_count']} 家（上涨占比 {mb['up_ratio_pct']}%）；"
            f"创业板涨/跌 {mb['cyb_up']}/{mb['cyb_down']}，科创50涨/跌 {mb['kc50_up']}/{mb['kc50_down']}{mb_note}。",
            mb_src,
        )
    gm_res = market_ctx.get("global_macro") or {}
    if gm_res.get("status") == "ok" and gm_res.get("items"):
        gm_s = " | ".join(
            f"{x['name']} {x['price']}" + (f"({x['change_pct']:+.2f}%)" if x.get("change_pct") is not None else "")
            for x in gm_res["items"]
        )
        _add_ev("M", "全球商品与宏观风向标", gm_s, "sina_global_macro")
    if market_ctx["shortline_emotion"].get("status") in {"ok", "partial"}:
        em = market_ctx["shortline_emotion"]["data"]
        themes = ", ".join(f"{t['industry']}({t['count']})" for t in em.get("top_limit_up_industries", [])[:5])
        yzt_val = em.get("yesterday_limit_up_avg_pct")
        yzt_txt = f"{yzt_val}%" if yzt_val is not None else "暂缺"
        bomb_txt = f"{em['bomb_rate_pct']}%" if em.get("bomb_rate_pct") is not None else "暂缺"
        _add_ev(
            "M",
            "大A短线情绪生态",
            f"涨停 {em['limit_up_count']} 家，炸板 {em['broken_board_count']} 家（炸板率 {bomb_txt}），"
            f"跌停 {em['limit_down_count']} 家，最高连板 {em['max_consecutive_boards']} 板，"
            f"昨日涨停股今日平均涨幅 {yzt_txt}；主线方向：{themes or '分散'}。",
            "em_shortline_emotion",
        )
    if market_ctx["board_fund_flow"].get("status") == "ok":
        top_in = ", ".join(
            f"{b['name']}({b['main_net_yi']}亿)" for b in market_ctx["board_fund_flow"]["top_inflow"][:5]
        )
        top_out = ", ".join(
            f"{b['name']}({b['main_net_yi']}亿)" for b in market_ctx["board_fund_flow"]["top_outflow"][:5]
        )
        all_boards = market_ctx["board_fund_flow"].get("all_boards") or []
        total_b = market_ctx["board_fund_flow"].get("total_boards") or len(all_boards)
        matched_boards = _match_stock_comparison_boards(
            all_boards=all_boards,
            stock_boards=major_events_res.get("stock_boards") or [],
            profile_industry=str((profile_res.get("data") or {}).get("industry") or ""),
            consensus_industry=str((org_res.get("consensus") or {}).get("industry_board") or ""),
            core_themes=themes_res.get("items") if themes_res.get("status") == "ok" else [],
            max_boards=4,
        )
        own_ind_txt = ""
        if matched_boards:
            seg_txts = []
            for b in matched_boards:
                chg_5d = b.get("change_5d_pct")
                net_5d = b.get("main_net_5d_yi")
                tail_5d = f"; 5日{chg_5d}%, 5日主力{net_5d}亿" if (chg_5d is not None or net_5d is not None) else ""
                seg_txts.append(
                    f"[{b['name']}] 排名{b['rank']}/{total_b}(当日{b['change_pct']}%, 主力{b['main_net_yi']:+.2f}亿{tail_5d})"
                )
            own_ind_txt = " 本股多维所属行业对照：" + "；".join(seg_txts) + "。"
        _add_ev("M", "行业板块资金流", f"主力净流入前五：{top_in}；净流出前五：{top_out}。{own_ind_txt}", "em_board_fund_flow")
    cf_res = market_ctx.get("concept_fund_flow") or {}
    if cf_res.get("status") == "ok":
        c_in = ", ".join(f"{b['name']}({b['change_pct']}%, {b['main_net_yi']}亿)" for b in cf_res.get("top_inflow", [])[:5])
        c_out = ", ".join(f"{b['name']}({b['change_pct']}%, {b['main_net_yi']}亿)" for b in cf_res.get("top_outflow", [])[:4])
        _add_ev("M", "热门概念题材资金流", f"概念主力净流入前五：{c_in}；净流出前四：{c_out}。", "em_concept_fund_flow")
    st_res = market_ctx.get("style_indices") or {}
    if st_res.get("status") == "ok" and st_res.get("items"):
        st_s = " | ".join(f"{x['name']} {x['change_pct']:+.2f}%" for x in st_res["items"] if x.get("change_pct") is not None)
        sp = st_res.get("small_minus_large_pct")
        sp_s = f"；风格差(中证1000-上证50)={sp:+.2f}%（{st_res.get('style_label')}）" if sp is not None else ""
        _add_ev("M", "大小盘风格分化", f"{st_s}{sp_s}。", "em_style_indices")
    fb_res = market_ctx.get("index_futures_basis") or {}
    if fb_res.get("status") == "ok" and fb_res.get("items"):
        fb_s = " | ".join(
            f"{x['label']} 期价{x['futures_price']}({x['futures_chg_pct']:+.2f}%)"
            + (f" 基差{x['basis_pts']:+.1f}点({x['basis_pct']:+.2f}%)" if x.get("basis_pct") is not None else "")
            for x in fb_res["items"]
        )
        _add_ev("M", "股指期货升贴水基差", fb_s, "sina_index_futures")
    mt_res = market_ctx.get("market_margin_total") or {}
    if mt_res.get("status") == "ok" and mt_res.get("data"):
        mt = mt_res["data"]
        _add_ev(
            "M",
            "全市场两融杠杆水位",
            f"截至 {mt['date']} 沪深融资总余额 {mt['rz_balance_yi']} 亿元（占流通市值 {mt['rz_ratio_circ_pct']}%），"
            f"当日净买入 {mt['rz_net_1d_yi']:+.1f} 亿，近3日 {mt['rz_net_3d_yi']:+.1f} 亿，"
            f"近5日 {mt['rz_net_5d_yi']:+.1f} 亿，近10日 {mt['rz_net_10d_yi']:+.1f} 亿；融券余额 {mt['rq_balance_yi']} 亿。",
            "em_market_margin_total",
            mt["date"],
        )
    mr_res = market_ctx.get("macro_rates_pmi") or {}
    if mr_res.get("status") == "ok" and mr_res.get("data"):
        mr = mr_res["data"]
        m_parts = []
        if mr.get("cn_10y_pct") is not None:
            spread_s = f"（中美利差 {mr['cn_us_spread_bp']:+d}bp）" if mr.get("cn_us_spread_bp") is not None else ""
            m_parts.append(f"中债10Y={mr['cn_10y_pct']}% / 美债10Y={mr.get('us_10y_pct')}%{spread_s}")
        if mr.get("mfg_pmi") is not None:
            m_parts.append(f"{mr.get('pmi_month')}官方制造业PMI={mr['mfg_pmi']} / 非制造业={mr.get('non_mfg_pmi')}")
        if mr.get("cpi_yoy_pct") is not None:
            m_parts.append(f"{mr.get('cpi_month')}CPI同比={mr['cpi_yoy_pct']}%")
        if m_parts:
            _add_ev("M", "宏观利率与PMI景气", "；".join(m_parts) + "。", "em_macro_rates_pmi", mr.get("rates_date", ""))

    # Announcements, raw Stock News & raw Telegraph (curated semantically by LLM before debate)
    raw_stock_news = list(news_res.get("items") or [])[:15]
    raw_telegraph = list(market_ctx["cls_telegraph"].get("items") or [])[:20]

    for ann in (ann_res.get("items") or [])[:8]:
        cat_lbl = f"[{ann['category']}] " if ann.get("category") else ""
        _add_ev("A", "公司公告", f"{cat_lbl}{ann['title']}", "em_announcements", ann["date"])
    for news in raw_stock_news[:8]:
        _add_ev("N", "个股资讯", f"{news['title']} — {news['snippet']}", news["source"], news["date"])
    for tel in raw_telegraph[:6]:
        _add_ev("W", "财联社电报", f"{tel['title']} {tel['content']}".strip(), "cls_telegraph", tel["time"])
    for m in memories:
        lesson_txt = str(m.get("lesson") or "").strip()
        if not lesson_txt:
            continue
        orig_wk = str(m.get("origin_week") or "").strip()
        dt_lbl = orig_wk or str(m.get("created_at") or "")[:10]
        _add_ev(
            "H",
            "历史实盘证伪档案",
            lesson_txt,
            "empirical_miss_ledger",
            dt_lbl,
            extra={"origin_week": orig_wk, "memory_id": m.get("id")},
        )

    # Source health summary
    sources_status = {
        "tencent_quote": "ok" if quote else "failed",
        "tencent_kline": kline_res.get("status", "failed"),
        "technicals": technicals.get("status", "failed"),
        "chip_distribution": chips.get("status", "failed"),
        "weekly_structure": weekly_struct.get("status", "failed"),
        "em_stock_info": profile_res.get("status", "failed"),
        "em_fund_flow": fund_flow_res.get("status", "failed"),
        "em_margin": margin_res.get("status", "failed"),
        "em_lockup": lockup_res.get("status", "failed"),
        "em_announcements": ann_res.get("status", "failed"),
        "em_stock_news": news_res.get("status", "failed"),
        "em_dragon_tiger": lhb_res.get("status", "failed"),
        "earnings_forecast": forecast_res.get("status", "failed"),
        "em_financials": fin_res.get("status", "failed"),
        "em_holder_num": holder_res.get("status", "failed"),
        "em_core_themes": themes_res.get("status", "failed"),
        "em_insider_trades": insider_res.get("status", "failed"),
        "em_block_trades": block_res.get("status", "failed"),
        "em_pledge": pledge_res.get("status", "failed"),
        "em_org_consensus": org_res.get("status", "failed"),
        "em_valuation_hist": val_hist_res.get("status", "failed"),
        "em_peer_compare": peer_res.get("status", "failed"),
        "em_lhb_desks": lhb_desks_res.get("status", "failed"),
        "em_balance_sheet": bal_res.get("status", "failed"),
        "em_broker_reports": broker_rep_res.get("status", "failed"),
        "em_major_events": major_events_res.get("status", "failed"),
        "em_major_holder_plan": major_plan_res.get("status", "failed"),
        "em_top_holders_inst": top_holders_res.get("status", "failed"),
        "em_main_business": main_biz_res.get("status", "failed"),
        "em_dividend": div_res.get("status", "failed"),
        "em_survey_qa": survey_qa_res.get("status", "failed"),
        "em_profit_revision": profit_rev_res.get("status", "failed"),
        "em_convertible_bond": cb_bond_res.get("status", "failed"),
        "benchmarks": market_ctx["benchmarks"].get("status", "failed"),
        "a50_and_fx": market_ctx["a50_and_fx"].get("status", "failed"),
        "market_breadth": mb_res.get("status", "failed"),
        "global_macro": gm_res.get("status", "failed"),
        "shortline_emotion": market_ctx["shortline_emotion"].get("status", "failed"),
        "board_fund_flow": market_ctx["board_fund_flow"].get("status", "failed"),
        "concept_fund_flow": cf_res.get("status", "failed"),
        "style_indices": st_res.get("status", "failed"),
        "index_futures_basis": fb_res.get("status", "failed"),
        "market_margin_total": mt_res.get("status", "failed"),
        "macro_rates_pmi": mr_res.get("status", "failed"),
        "cls_telegraph": market_ctx["cls_telegraph"].get("status", "failed"),
    }

    return {
        "symbol": code,
        "market": market,
        "name": resolved_name,
        "as_of": datetime.now().isoformat(timespec="seconds"),
        "quote": quote,
        "technicals": technicals,
        "chips": chips,
        "weekly_structure": weekly_struct,
        "profile": profile_res.get("data") if profile_res.get("status") == "ok" else None,
        "consensus": (org_res.get("consensus") if org_res.get("status") == "ok" else None),
        "fund_flow": fund_flow_res.get("summary") if fund_flow_res.get("status") == "ok" else None,
        "lockup": lockup_res,
        "market_context": market_ctx,
        "raw_stock_news": raw_stock_news,
        "raw_telegraph": raw_telegraph,
        "evidence_items": evidence_items,
        "review_checklist": memories,
        "applied_memory_ids": [int(m["id"]) for m in memories if m.get("id") is not None],
        "empirical_miss_loaded": db is not None,
        "sources_status": sources_status,
        "ok_source_count": sum(1 for v in sources_status.values() if v in {"ok", "partial"}),
        "total_source_count": len(sources_status),
    }
