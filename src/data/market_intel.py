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
from datetime import datetime, timedelta
from typing import Any

import httpx

from src.data.indicators import compute_chip_distribution, compute_technical_indicators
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
    return f"1.{code}" if market == "sh" else f"0.{code}"


async def _get_json(url: str, params: dict[str, Any] | None = None, headers: dict[str, str] | None = None, timeout: float = 10.0) -> Any:
    async with httpx.AsyncClient(
        timeout=timeout,
        trust_env=False,
        follow_redirects=True,
        headers=headers or EM_HEADERS,
    ) as client:
        resp = await client.get(url, params=params)
        resp.raise_for_status()
        return resp.json()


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
    headers = {**DEFAULT_HEADERS, "Referer": "https://finance.sina.com.cn/"}
    try:
        async with httpx.AsyncClient(timeout=8.0, trust_env=False, headers=headers) as client:
            resp = await client.get(url)
            resp.raise_for_status()
            text = resp.content.decode("gbk", errors="replace")
        result: dict[str, Any] = {}
        for line in text.splitlines():
            if '="' not in line:
                continue
            key_part, rest = line.split('="', 1)
            key = key_part.split("_")[-1]
            parts = rest.rstrip('";').split(",")
            if "CHA50CFD" in key_part and len(parts) >= 8:
                price = float(parts[0]) if parts[0] else None
                prev = float(parts[7]) if parts[7] else None
                pct = round(((price - prev) / prev) * 100, 2) if (price and prev) else None
                result["a50"] = {"price": price, "prev_close": prev, "change_pct": pct}
            elif "susdcny" in key_part.lower() and len(parts) >= 9:
                result["usdcny"] = {"price": float(parts[1]) if parts[1] else None, "time": parts[0]}
            elif "susdcnh" in key_part.lower() and len(parts) >= 9:
                result["usdcnh"] = {"price": float(parts[1]) if parts[1] else None, "time": parts[0]}
        if not result:
            return {"status": "failed", "source": "sina_a50_fx", "error": "A50/汇率返回为空"}
        return {"status": "ok", "source": "sina_a50_fx", "data": result}
    except Exception as exc:
        return {"status": "failed", "source": "sina_a50_fx", "error": str(exc)}


async def fetch_market_breadth_and_emotion() -> dict[str, Any]:
    """Fetch A-share limit-up / broken-board / limit-down pools & breadth emotion summary."""
    # Roll back weekend dates to Friday so weekend weekly-predictions get the latest session's pools
    d = datetime.now()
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

    zt, zb, dt, yzt = await asyncio.gather(
        _fetch_pool("getTopicZTPool", "涨停池"),
        _fetch_pool("getTopicZBPool", "炸板池"),
        _fetch_pool("getTopicDTPool", "跌停池"),
        _fetch_pool("getTopicYZTPool", "昨日涨停池"),
    )

    zt_count = len(zt)
    zb_count = len(zb)
    dt_count = len(dt)
    bomb_rate = round((zb_count / (zt_count + zb_count)) * 100.0, 1) if (zt_count + zb_count) > 0 else None
    max_boards = max((int(item.get("lbc") or 1) for item in zt), default=0)
    yzt_changes = [float(item["zdp"]) for item in yzt if item.get("zdp") is not None]
    yzt_avg_pct = round(sum(yzt_changes) / len(yzt_changes), 2) if yzt_changes else None

    # Hot themes from limit-up industries
    theme_counts: dict[str, int] = {}
    for item in zt:
        ind = str(item.get("hybk") or "").strip()
        if ind:
            theme_counts[ind] = theme_counts.get(ind, 0) + 1
    top_themes = sorted(theme_counts.items(), key=lambda x: x[1], reverse=True)[:8]

    pools = {
        "limit_up_count": zt_count,
        "broken_board_count": zb_count,
        "limit_down_count": dt_count,
        "bomb_rate_pct": bomb_rate,
        "max_consecutive_boards": max_boards,
        "yesterday_limit_up_avg_pct": yzt_avg_pct,
        "top_limit_up_industries": [{"industry": k, "count": v} for k, v in top_themes],
    }

    if zt_count == 0 and zb_count == 0 and dt_count == 0 and errors:
        return {"status": "failed", "source": "em_shortline_emotion", "error": "; ".join(errors)}
    return {
        "status": "partial" if errors else "ok",
        "source": "em_shortline_emotion",
        "data": pools,
        "errors": errors,
    }


async def fetch_board_fund_flow() -> dict[str, Any]:
    """Fetch Eastmoney industry sector 1d & 5d net main fund flow ranking."""
    url = "https://push2.eastmoney.com/api/qt/clist/get"
    params = {
        "pn": "1",
        "pz": "80",
        "po": "1",
        "np": "1",
        "fltt": "2",
        "invt": "2",
        "fid": "f62",
        "fs": "m:90+t:2",
        "fields": "f12,f14,f3,f62,f184,f109,f164",
    }
    try:
        data = await _get_json(url, params=params, timeout=8.0)
        diff = ((data.get("data") or {}).get("diff")) or []
        cleaned = []
        for row in diff:
            cleaned.append(
                {
                    "name": row.get("f14"),
                    "change_pct": row.get("f3"),
                    "main_net_yi": round(float(row["f62"]) / 1e8, 2) if row.get("f62") not in (None, "-") else None,
                    "main_ratio_pct": row.get("f184"),
                    "change_5d_pct": row.get("f109"),
                    "main_net_5d_yi": round(float(row["f164"]) / 1e8, 2) if row.get("f164") not in (None, "-") else None,
                }
            )
        if not cleaned:
            return {"status": "failed", "source": "em_board_fund_flow", "error": "板块资金流返回为空"}
        return {
            "status": "ok",
            "source": "em_board_fund_flow",
            "top_inflow": cleaned[:8],
            "top_outflow": list(reversed(cleaned[-8:])),
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_board_fund_flow", "error": str(exc)}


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


async def fetch_market_context(db: Database | None = None, use_cache: bool = True) -> dict[str, Any]:
    """Fetch or return cached market-wide A-share context shared across watchlist stocks."""
    cache_key = "market_context_v1"
    if use_cache:
        cached = _cache_get(db, cache_key)
        if cached:
            return {**cached, "cached": True}

    benchmarks, a50_fx, emotion, boards, telegraph = await asyncio.gather(
        fetch_global_benchmarks(),
        fetch_a50_and_fx(),
        fetch_market_breadth_and_emotion(),
        fetch_board_fund_flow(),
        fetch_cls_telegraph(limit=20),
    )
    payload = {
        "as_of": datetime.now().isoformat(timespec="seconds"),
        "benchmarks": benchmarks,
        "a50_and_fx": a50_fx,
        "shortline_emotion": emotion,
        "board_fund_flow": boards,
        "cls_telegraph": telegraph,
        "cached": False,
    }
    _cache_set(db, cache_key, payload, ttl_seconds=600)
    return payload


# ==============================================================================
# 2. Stock-Specific Endpoints (Fund Flow, Margin, Lockup, Announcements, News, LHB, Earnings)
# ==============================================================================


async def fetch_stock_fund_flow(code: str, market: str, days: int = 15) -> dict[str, Any]:
    url = "https://push2his.eastmoney.com/api/qt/stock/fflow/daykline/get"
    params = {
        "lmt": str(days),
        "klt": "101",
        "fields1": "f1,f2,f3,f7",
        "fields2": "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61,f62,f63,f64,f65",
        "secid": _em_secid(code, market),
    }
    try:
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
            return {"status": "failed", "source": "em_fund_flow", "error": "个股资金流返回为空"}
        net_5d = round(sum(r["main_net_wan"] for r in rows[-5:]), 1)
        net_10d = round(sum(r["main_net_wan"] for r in rows[-10:]), 1)
        return {
            "status": "ok",
            "source": "em_fund_flow",
            "summary": {
                "main_net_5d_wan": net_5d,
                "main_net_10d_wan": net_10d,
                "latest_day": rows[-1],
            },
            "recent_days": rows[-10:],
        }
    except Exception as exc:
        return {"status": "failed", "source": "em_fund_flow", "error": str(exc)}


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
    sort_type: int = -1,
    page_size: int = 10,
    source_name: str = "em_datacenter",
) -> dict[str, Any]:
    url = "https://datacenter-web.eastmoney.com/api/data/v1/get"
    params = {
        "reportName": report_name,
        "columns": "ALL",
        "filter": filter_expr,
        "sortColumns": sort_col,
        "sortTypes": str(sort_type),
        "pageNumber": "1",
        "pageSize": str(page_size),
    }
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
    red_flags = ("减持", "解禁", "问询", "警示", "立案", "处罚", "亏损", "质押", "诉讼", "终止", "ST")
    try:
        data = await _get_json(url, params=params, timeout=8.0)
        rows = ((data.get("data") or {}).get("list")) or []
        items = []
        for r in rows[:limit]:
            title = str(r.get("title") or "").strip()
            cols = [c.get("column_name", "") for c in (r.get("columns") or []) if isinstance(c, dict)]
            items.append(
                {
                    "date": str(r.get("notice_date") or "")[:10],
                    "title": title,
                    "category": "/".join(filter(None, cols)),
                    "is_risk_flag": any(kw in title for kw in red_flags),
                }
            )
        return {"status": "ok", "source": "em_announcements", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "em_announcements", "items": [], "error": str(exc)}


async def fetch_stock_news(code: str, name: str = "", limit: int = 12) -> dict[str, Any]:
    """Fetch recent stock news via Eastmoney search/news API."""
    keyword = name.strip() or code
    url = "https://search-api-web.eastmoney.com/search/jsonp"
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
                "pageSize": limit,
                "preTag": "",
                "postTag": "",
            }
        },
    }
    try:
        async with httpx.AsyncClient(timeout=8.0, trust_env=False, headers=EM_HEADERS) as client:
            resp = await client.get(url, params={"cb": "cb", "param": json.dumps(inner, ensure_ascii=False)})
            resp.raise_for_status()
            text = resp.text.strip()
        if text.startswith("cb(") and text.endswith(")"):
            text = text[3:-1]
        data = json.loads(text)
        rows = ((data.get("result") or {}).get("cmsArticleWebOld")) or []
        items = []
        for r in rows[:limit]:
            title = str(r.get("title") or "").replace("<em>", "").replace("</em>", "").strip()
            content = str(r.get("content") or "").replace("<em>", "").replace("</em>", "").strip()[:220]
            items.append(
                {
                    "date": str(r.get("date") or "")[:16],
                    "source": r.get("mediaName") or "东财资讯",
                    "title": title,
                    "snippet": content,
                    "url": r.get("url") or "",
                }
            )
        return {"status": "ok", "source": "em_stock_news", "items": items}
    except Exception as exc:
        return {"status": "failed", "source": "em_stock_news", "items": [], "error": str(exc)}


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
    ) = await asyncio.gather(
        fetch_market_context(db=db, use_cache=use_cache),
        fetch_tx_kline_async(norm.tx_code, period="day", count=260, adjust="qfq"),
        fetch_stock_profile_em(code, market),
        fetch_stock_fund_flow(code, market, days=15),
        fetch_stock_margin(code),
        fetch_stock_lockup_expiry(code),
        fetch_stock_announcements(code, limit=12),
        fetch_stock_news(code, resolved_name, limit=12),
        fetch_stock_dragon_tiger(code),
        fetch_stock_earnings_forecast(code),
    )

    bars = kline_res.get("bars") or []
    technicals = compute_technical_indicators(bars) if bars else {"status": "failed", "error": kline_res.get("error")}
    chips = compute_chip_distribution(bars) if bars else {"status": "failed", "error": kline_res.get("error")}

    # Load active past weekend review lessons (stock-specific + global)
    memories: list[dict[str, Any]] = []
    if db is not None:
        with db.connect() as conn:
            rows = conn.execute(
                """
                SELECT id, symbol, category, lesson, created_at
                FROM stock_memories
                WHERE active = 1 AND (symbol = ? OR symbol IS NULL)
                ORDER BY id DESC LIMIT 8
                """,
                (code,),
            ).fetchall()
            memories = [dict(r) for r in rows]

    # Build numbered evidence index for strict citation by Bull/Bear/Judge
    evidence_items: list[dict[str, Any]] = []
    eid = 0

    def _add_ev(tag: str, category: str, text: str, source: str, date_str: str = "") -> None:
        nonlocal eid
        eid += 1
        evidence_items.append(
            {
                "id": f"{tag}{eid}",
                "category": category,
                "source": source,
                "date": date_str,
                "text": text,
            }
        )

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
        _add_ev(
            "F",
            "基本面概况",
            f"所属行业 {d.get('industry')}（{d.get('region')}），ROE={d.get('roe_pct')}%，"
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
    if fund_flow_res.get("status") == "ok":
        s = fund_flow_res["summary"]
        _add_ev(
            "C",
            "个股资金流",
            f"近5日主力净流入 {s['main_net_5d_wan']} 万元，近10日主力净流入 {s['main_net_10d_wan']} 万元；"
            f"最近一日({s['latest_day']['date']})主力净流入 {s['latest_day']['main_net_wan']} 万元（占比 {s['latest_day']['main_ratio_pct']}%）。",
            "em_fund_flow",
            s["latest_day"]["date"],
        )
    if margin_res.get("status") == "ok" and margin_res.get("recent_days"):
        latest_m = margin_res["recent_days"][0]
        _add_ev(
            "C",
            "融资融券",
            f"最新两融({latest_m['date']})：融资余额 {latest_m['rz_balance_yi']} 亿元，"
            f"当日融资净买入 {latest_m['rz_net_buy_wan']} 万元，融券余额 {latest_m['rq_balance_wan']} 万元。",
            "em_margin_trading",
            latest_m["date"],
        )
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
        _add_ev(
            "F",
            "业绩预告",
            f"{f0['notice_date']} 公告({f0['report_date']}期) {f0['predict_type']}：{f0['predict_content']}",
            "earnings_forecast",
            f0["notice_date"],
        )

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
    if market_ctx["shortline_emotion"].get("status") in {"ok", "partial"}:
        em = market_ctx["shortline_emotion"]["data"]
        themes = ", ".join(f"{t['industry']}({t['count']})" for t in em.get("top_limit_up_industries", [])[:5])
        _add_ev(
            "M",
            "大A短线情绪生态",
            f"涨停 {em['limit_up_count']} 家，炸板 {em['broken_board_count']} 家（炸板率 {em['bomb_rate_pct']}%），"
            f"跌停 {em['limit_down_count']} 家，最高连板 {em['max_consecutive_boards']} 板，"
            f"昨日涨停股今日平均涨幅 {em['yesterday_limit_up_avg_pct']}%；主线方向：{themes or '分散'}。",
            "em_shortline_emotion",
        )
    if market_ctx["board_fund_flow"].get("status") == "ok":
        top_in = ", ".join(
            f"{b['name']}({b['main_net_yi']}亿)" for b in market_ctx["board_fund_flow"]["top_inflow"][:5]
        )
        top_out = ", ".join(
            f"{b['name']}({b['main_net_yi']}亿)" for b in market_ctx["board_fund_flow"]["top_outflow"][:5]
        )
        _add_ev("M", "行业板块资金流", f"主力净流入前五：{top_in}；净流出前五：{top_out}。", "em_board_fund_flow")

    # Announcements & News
    for ann in (ann_res.get("items") or [])[:8]:
        flag = "【风险关注】" if ann.get("is_risk_flag") else ""
        _add_ev("A", "公司公告", f"{flag}[{ann['category']}] {ann['title']}", "em_announcements", ann["date"])
    for news in (news_res.get("items") or [])[:8]:
        _add_ev("N", "个股资讯", f"{news['title']} — {news['snippet']}", news["source"], news["date"])
    for tel in (market_ctx["cls_telegraph"].get("items") or [])[:8]:
        _add_ev("W", "财联社电报", f"{tel['title']} {tel['content']}".strip(), "cls_telegraph", tel["time"])
    for mem in memories:
        scope = "个股历史复盘" if mem.get("symbol") else "全局历史复盘"
        _add_ev("MEM", scope, f"[{mem['category']}] {mem['lesson']}", "weekly_review_memory", mem["created_at"][:10])

    # Source health summary
    sources_status = {
        "tencent_quote": "ok" if quote else "failed",
        "tencent_kline": kline_res.get("status", "failed"),
        "technicals": technicals.get("status", "failed"),
        "chip_distribution": chips.get("status", "failed"),
        "em_stock_info": profile_res.get("status", "failed"),
        "em_fund_flow": fund_flow_res.get("status", "failed"),
        "em_margin": margin_res.get("status", "failed"),
        "em_lockup": lockup_res.get("status", "failed"),
        "em_announcements": ann_res.get("status", "failed"),
        "em_stock_news": news_res.get("status", "failed"),
        "em_dragon_tiger": lhb_res.get("status", "failed"),
        "earnings_forecast": forecast_res.get("status", "failed"),
        "benchmarks": market_ctx["benchmarks"].get("status", "failed"),
        "a50_and_fx": market_ctx["a50_and_fx"].get("status", "failed"),
        "shortline_emotion": market_ctx["shortline_emotion"].get("status", "failed"),
        "board_fund_flow": market_ctx["board_fund_flow"].get("status", "failed"),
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
        "profile": profile_res.get("data") if profile_res.get("status") == "ok" else None,
        "fund_flow": fund_flow_res.get("summary") if fund_flow_res.get("status") == "ok" else None,
        "lockup": lockup_res,
        "market_context": market_ctx,
        "evidence_items": evidence_items,
        "sources_status": sources_status,
        "ok_source_count": sum(1 for v in sources_status.values() if v in {"ok", "partial"}),
        "total_source_count": len(sources_status),
    }
