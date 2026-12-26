"""In-process Python bridge for the PICO OS 6 Spatial SDK native client (`pico-xr`).

Exposes a single thread-safe JSON dispatch entrypoint (`call_json`) backed by a persistent
background `asyncio` event loop so all 45 domestic A-share feeds, SQLite ledger operations,
2-round blind multi-agent debates, T+1 mid-week patrols, weekend reviews, `lights-out-cloud`
4-digit pairing, and 45-source spatial widgets run identically to the desktop workbench
with zero business-logic duplication.
"""

from __future__ import annotations

import asyncio
import json
import os
import threading
import time
import traceback
from datetime import date, datetime
from pathlib import Path
from typing import Any, Callable

# Ensure Android embedded Python (Chaquopy) uses certifi's CA bundle for outbound HTTPS
try:
    import certifi

    os.environ.setdefault("SSL_CERT_FILE", certifi.where())
    os.environ.setdefault("REQUESTS_CA_BUNDLE", certifi.where())
except Exception:
    pass

import httpx

from src.config import (
    DEFAULT_SETTINGS,
    PROVIDER_BY_ID,
    PROVIDER_CATALOG,
    SECRET_SETTING_KEYS,
    UNRECOMMENDED_MODELS_WARNING,
    XR_PROVIDER_CATALOG,
    resolve_active_provider_id,
    resolve_stress_tester_provider_id,
    sanitize_settings_for_client,
)
from src.data.indicators import (
    compute_chip_distribution,
    compute_technical_indicators,
    compute_weekly_structure,
)
from src.data.kline import enrich_bars_turnover, fetch_intraday_async, fetch_tx_kline_async
from src.data.market_intel import (
    _cache_get,
    _cache_set,
    fetch_a50_and_fx,
    fetch_board_fund_flow,
    fetch_cls_telegraph,
    fetch_concept_fund_flow,
    fetch_global_benchmarks,
    fetch_global_macro_commodities,
    fetch_index_futures_basis,
    fetch_macro_rates_and_pmi,
    fetch_market_breadth_and_emotion,
    fetch_market_breadth_turnover,
    fetch_market_margin_total,
    fetch_stock_announcements,
    fetch_stock_balance_sheet,
    fetch_stock_block_trades,
    fetch_stock_convertible_bond,
    fetch_stock_core_themes,
    fetch_stock_dividend,
    fetch_stock_dragon_tiger,
    fetch_stock_earnings_forecast,
    fetch_stock_f10_ops_and_calendar,
    fetch_stock_financials_f10,
    fetch_stock_fund_flow,
    fetch_stock_holder_num,
    fetch_stock_insider_trades,
    fetch_stock_lhb_desks,
    fetch_stock_lockup_expiry,
    fetch_stock_main_business,
    fetch_stock_major_holder_plan,
    fetch_stock_margin,
    fetch_stock_news,
    fetch_stock_org_consensus,
    fetch_stock_peer_comparison,
    fetch_stock_pledge,
    fetch_stock_profile_em,
    fetch_stock_profit_revision,
    fetch_stock_survey_qa,
    fetch_stock_top_holders_and_inst,
    fetch_stock_valuation_history,
    fetch_style_indices,
)
from src.data.quotes import fetch_tencent_quotes, search_a_share_stocks
from src.data.symbols import normalize_a_share_symbol
from src.db import Database, expire_stale_memories_in_conn, now_iso
from src.debate.engine import (
    append_debate_run_log,
    create_debate_run,
    extract_iso_week_key,
    finish_debate_run,
    get_debate_run,
    get_prediction_detail,
    infer_target_week_context,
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
    clear_local_personal_portfolio,
    collect_prediction_delete_tombstones,
    collect_symbol_deliberation_tombstones,
    export_local_deliberation_upserts,
    pull_cloud_deliberations_if_updated_sync,
    pull_cloud_portfolio_if_updated_async,
    pull_cloud_portfolio_if_updated_sync,
    push_local_deliberations_to_cloud_async,
    push_local_deliberations_to_cloud_sync,
    push_local_portfolio_to_cloud_sync,
    sync_portfolio_on_login_async,
)
from src.tracking.midweek import (
    compute_t1_position_snapshot,
    run_midweek_light_check,
    run_midweek_revision,
)
from src.tracking.review import get_review_scoreboard, run_weekly_review

MAX_SPATIAL_WIDGETS = 45

# ==============================================================================
# 45-Source Spatial Widget Catalog (12 Market-Wide + 33 Stock-Specific)
# Templates: METRIC_TICKER | FLOW_BAR | TIMELINE_FEED | TABLE_RANK | RISK_RADAR | MINI_CHART
# ==============================================================================

WIDGET_SOURCE_CATALOG: list[dict[str, Any]] = [
    # --- 12 Market-Wide Sources (scope = MARKET) ---
    {"source_key": "benchmarks", "title": "大盘与外盘核心指数", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "METRIC_TICKER", "ttl_sec": 30, "desc": "上证/深成/创业板/科创50/恒指/纳指实时涨跌"},
    {"source_key": "a50_and_fx", "title": "富时A50夜盘与人民币汇率", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "METRIC_TICKER", "ttl_sec": 30, "desc": "富时中国A50期指与离岸/在岸人民币汇率"},
    {"source_key": "market_breadth", "title": "两市成交额与涨跌广度", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "FLOW_BAR", "ttl_sec": 45, "desc": "沪深总成交额及全市场涨跌平家数温度"},
    {"source_key": "shortline_emotion", "title": "大A短线连板与情绪生态", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "MINI_CHART", "ttl_sec": 45, "desc": "涨跌停家数、炸板率、最高连板与昨涨停溢价"},
    {"source_key": "cls_telegraph", "title": "财联社 7×24 实时电报", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "TIMELINE_FEED", "ttl_sec": 45, "desc": "财联社全球宏观与A股突发快讯滚动流"},
    {"source_key": "board_fund_flow", "title": "行业板块主力资金流", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "FLOW_BAR", "ttl_sec": 90, "desc": "申万/东财行业主力净流入与净流出前五榜单"},
    {"source_key": "concept_fund_flow", "title": "热门概念题材资金流", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "FLOW_BAR", "ttl_sec": 90, "desc": "剔除伪指数标签后的纯题材主力资金净流向"},
    {"source_key": "style_indices", "title": "大小盘风格剪刀差", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "METRIC_TICKER", "ttl_sec": 60, "desc": "上证50/沪深300/中证500/中证1000风格强弱差"},
    {"source_key": "index_futures_basis", "title": "股指期货升贴水基差", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "METRIC_TICKER", "ttl_sec": 60, "desc": "IH / IF / IC / IM 四大期指主力合约升贴水"},
    {"source_key": "global_macro", "title": "全球大宗商品与SOX风向", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "METRIC_TICKER", "ttl_sec": 90, "desc": "黄金、原油、伦铜、费城半导体指数与美元指数"},
    {"source_key": "market_margin_total", "title": "全市场两融杠杆水位", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "FLOW_BAR", "ttl_sec": 600, "desc": "沪深融资总余额、占流通比及近1/3/5/10日净买"},
    {"source_key": "macro_rates_pmi", "title": "中美利差与PMI宏观景气", "group": "宏观与大盘 (12源)", "scope": "MARKET", "template": "METRIC_TICKER", "ttl_sec": 1800, "desc": "中债10Y、美债10Y利差、官方制造业PMI与CPI"},
    # --- 33 Stock-Specific Sources (scope = STOCK) ---
    {"source_key": "tencent_quote", "title": "个股实时盘口快照", "group": "行情与量价筹码 (5源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 12, "desc": "最新价、涨跌幅、换手率、成交额、量比与市值"},
    {"source_key": "tencent_kline", "title": "近期日K线量价走势", "group": "行情与量价筹码 (5源)", "scope": "STOCK", "template": "MINI_CHART", "ttl_sec": 90, "desc": "前复权日K线高低区间与近期振幅表现"},
    {"source_key": "technicals", "title": "核心技术指标雷达", "group": "行情与量价筹码 (5源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 90, "desc": "均线排列、MACD、RSI14、KDJ 与 20/60日区间"},
    {"source_key": "chip_distribution", "title": "CYQ 筹码分布与获利盘", "group": "行情与量价筹码 (5源)", "scope": "STOCK", "template": "MINI_CHART", "ttl_sec": 120, "desc": "获利盘比例、平均成本、90%筹码集中度与筹码峰"},
    {"source_key": "weekly_structure", "title": "周线波动率与ATR分位", "group": "行情与量价筹码 (5源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 300, "desc": "52周收益P10/P50/P90分位、周胜率与日/周ATR"},
    {"source_key": "em_fund_flow", "title": "个股主力与超大单资金流", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "FLOW_BAR", "ttl_sec": 60, "desc": "当日及近5/10日主力、超大单、中小单净流入"},
    {"source_key": "em_margin", "title": "个股融资融券动向", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "FLOW_BAR", "ttl_sec": 300, "desc": "个股最新融资余额、当日净买入与融券余量趋势"},
    {"source_key": "em_dragon_tiger", "title": "龙虎榜上榜异动记录", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "TABLE_RANK", "ttl_sec": 300, "desc": "近45日龙虎榜上榜原因、涨跌幅与净买额"},
    {"source_key": "em_lhb_desks", "title": "龙虎榜机构与游资席位", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "TABLE_RANK", "ttl_sec": 300, "desc": "机构专用净额、北向席位及买卖前五营业部明细"},
    {"source_key": "em_block_trades", "title": "大宗交易折溢价追踪", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "TABLE_RANK", "ttl_sec": 600, "desc": "近期大宗交易成交价、折溢价率与买方席位"},
    {"source_key": "em_holder_num", "title": "股东户数与筹码集中趋势", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "FLOW_BAR", "ttl_sec": 1800, "desc": "最新股东户数增减比例与户均持股变化"},
    {"source_key": "em_convertible_bond", "title": "存续可转债股债联动", "group": "资金与交易博弈 (7源)", "scope": "STOCK", "template": "MINI_CHART", "ttl_sec": 300, "desc": "关联可转债转股溢价率、规模与强赎/回售触发价"},
    {"source_key": "em_stock_info", "title": "个股基本面财务概况", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 300, "desc": "行业归属、PE/PB、ROE、毛利率与营收净利增速"},
    {"source_key": "em_financials", "title": "多期财报与经营现金流", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 1800, "desc": "归母/扣非净利、单季环比、净现比与周转天数"},
    {"source_key": "earnings_forecast", "title": "最新业绩预告扫描", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "RISK_RADAR", "ttl_sec": 900, "desc": "预增/预减/扭亏/首亏预告区间与变动归因"},
    {"source_key": "em_valuation_hist", "title": "历史估值分位水位", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 900, "desc": "PE(TTM)/PB/PS 所处历史交易日百分位与中位数"},
    {"source_key": "em_peer_compare", "title": "同行估值与超额强弱对比", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "TABLE_RANK", "ttl_sec": 900, "desc": "行业估值中位数、主要同行对标及相对沪深300超额"},
    {"source_key": "em_main_business", "title": "主营业务收入与毛利构成", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "TABLE_RANK", "ttl_sec": 3600, "desc": "分业务产品营收占比与分项毛利率拆解"},
    {"source_key": "em_org_consensus", "title": "机构覆盖评级与一致预期", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "METRIC_TICKER", "ttl_sec": 900, "desc": "买方/卖方评级分布、近期调研频次与一致EPS"},
    {"source_key": "em_profit_revision", "title": "卖方盈利预测修正动量", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "MINI_CHART", "ttl_sec": 900, "desc": "年度EPS一致预期较上月上调/下调幅度与ROE预测"},
    {"source_key": "em_broker_reports", "title": "近期券商研报摘要", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 900, "desc": "最新卖方机构评级、目标价（含除权校验）与核心观点"},
    {"source_key": "em_core_themes", "title": "官方核心题材概念归属", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 3600, "desc": "核心概念板块标签及官方入选逻辑说明"},
    {"source_key": "em_dividend", "title": "历史分红送转与除权记录", "group": "财务与估值研报 (11源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 3600, "desc": "历次现金派息、送转股比例与除权除息日期"},
    {"source_key": "em_announcements", "title": "公司最新法定公告", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 180, "desc": "交易所最新披露法定公告分类滚动清单"},
    {"source_key": "em_stock_news", "title": "个股精选财经资讯", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 180, "desc": "个股最新经营、订单与产业链新闻动态"},
    {"source_key": "em_survey_qa", "title": "机构调研管理层问答纪要", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 1800, "desc": "投资者关系活动记录表中的一问一答实录"},
    {"source_key": "em_major_events", "title": "大事提醒与财报预约排期", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "TIMELINE_FEED", "ttl_sec": 900, "desc": "财报披露预约日、股东大会与重大事项日历"},
    {"source_key": "em_top_holders_inst", "title": "十大流通股东与机构持仓", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "TABLE_RANK", "ttl_sec": 3600, "desc": "基金/社保/北向持仓占比与十大流通股东新进增减"},
    {"source_key": "em_lockup", "title": "未来90天限售解禁扫雷", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "RISK_RADAR", "ttl_sec": 1800, "desc": "未来90天限售股解禁日期、规模与占总股本比例"},
    {"source_key": "em_pledge", "title": "控股股东股权质押风险", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "RISK_RADAR", "ttl_sec": 1800, "desc": "全市场质押比例、质押笔数及高比例预警"},
    {"source_key": "em_major_holder_plan", "title": "5%以上大股东增减持计划", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "RISK_RADAR", "ttl_sec": 1800, "desc": "近一年重要股东拟减持/增持规模与进度披露"},
    {"source_key": "em_insider_trades", "title": "董监高内部增减持明细", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "RISK_RADAR", "ttl_sec": 1800, "desc": "公司高管及亲属二级市场真实买卖记录"},
    {"source_key": "em_balance_sheet", "title": "资产负债表商誉与应收排雷", "group": "公司治理与风控雷区 (10源)", "scope": "STOCK", "template": "RISK_RADAR", "ttl_sec": 3600, "desc": "货币资金、应收账款激增、存货、合同负债与高商誉排查"},
]

WIDGET_CATALOG_BY_KEY: dict[str, dict[str, Any]] = {
    item["source_key"]: item for item in WIDGET_SOURCE_CATALOG
}


# ==============================================================================
# Persistent Runtime & Single Event-Loop Executor (Shared Push2 Semaphore!)
# ==============================================================================

class _XRRuntime:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self.db: Database | None = None
        self.enable_live_quotes: bool = True
        self._loop: asyncio.AbstractEventLoop | None = None
        self._loop_thread: threading.Thread | None = None
        self._active_debates: dict[int, Any] = {}

    def ensure_loop(self) -> asyncio.AbstractEventLoop:
        with self._lock:
            if self._loop is not None and self._loop.is_running():
                return self._loop
            ready = threading.Event()

            def _runner() -> None:
                loop = asyncio.new_event_loop()
                asyncio.set_event_loop(loop)
                self._loop = loop
                ready.set()
                loop.run_forever()

            t = threading.Thread(target=_runner, name="xr-python-asyncio", daemon=True)
            t.start()
            ready.wait(timeout=5.0)
            self._loop_thread = t
            assert self._loop is not None
            return self._loop

    def run_async(self, coro: Any, timeout: float = 240.0) -> Any:
        loop = self.ensure_loop()
        fut = asyncio.run_coroutine_threadsafe(coro, loop)
        return fut.result(timeout=timeout)

    def init_db(
        self,
        app_data_dir: str | Path | None = None,
        db_path: str | Path | None = None,
        seed_defaults: bool = True,
        enable_live_quotes: bool = True,
    ) -> Database:
        with self._lock:
            self.enable_live_quotes = enable_live_quotes
            if app_data_dir:
                data_dir = Path(app_data_dir)
                data_dir.mkdir(parents=True, exist_ok=True)
                os.environ["APP_DATA_DIR"] = str(data_dir)
                resolved_db = Path(db_path) if db_path else (data_dir / "app.db")
                os.environ["APP_DB_PATH"] = str(resolved_db)
            elif db_path:
                resolved_db = Path(db_path)
                resolved_db.parent.mkdir(parents=True, exist_ok=True)
                os.environ["APP_DB_PATH"] = str(resolved_db)
            else:
                from src.config import DB_PATH as DEFAULT_DB_PATH

                resolved_db = DEFAULT_DB_PATH

            self.db = Database(db_path=resolved_db)
            with self.db.connect() as conn:
                conn.execute(
                    """
                    UPDATE debate_runs
                    SET status = 'FAILED',
                        error_message = COALESCE(NULLIF(error_message, ''), '应用重启，前序未完成推演已中止'),
                        finished_at = COALESCE(finished_at, ?)
                    WHERE status = 'RUNNING'
                    """,
                    (now_iso(),),
                )
                if seed_defaults:
                    ts = now_iso()
                    _apply_web_default_seed_v5_in_conn(conn, ts)
            return self.db

    def require_db(self) -> Database:
        if self.db is None:
            return self.init_db(seed_defaults=False)
        return self.db


_RUNTIME = _XRRuntime()
_REMOTE_LIGHTS_BASE_URL = "https://stop-dreaming.com"

_PROBE_CONNECT_TIMEOUT_S = 8.0
_PROBE_CACHE: dict[tuple[str, str], tuple[float, str]] = {}


async def _probe_llm_endpoint(cli: Any) -> str:
    """Fast reachability probe (~8s) before the full LLM ping.

    Any HTTP response (even 401/404) means the host is reachable. Returns "" when reachable,
    otherwise a user-facing Chinese message explaining whether the proxy or the target failed.
    """
    base = str(getattr(cli, "base_url", "") or getattr(cli, "API_BASE", "") or "").strip()
    if not base.startswith(("http://", "https://")):
        return ""
    proxy = str(getattr(cli, "proxy", "") or "").strip()
    if proxy and "://" not in proxy:
        proxy = f"http://{proxy}"
    key = (base, proxy)
    cached = _PROBE_CACHE.get(key)
    if cached and time.monotonic() - cached[0] < 5.0:
        return cached[1]
    host = base.split("://", 1)[1].split("/", 1)[0]
    kwargs: dict[str, Any] = {
        "timeout": httpx.Timeout(12.0, connect=_PROBE_CONNECT_TIMEOUT_S),
        "trust_env": not proxy,
        "follow_redirects": False,
    }
    if proxy:
        kwargs["proxy"] = proxy
    err = ""
    try:
        async with httpx.AsyncClient(**kwargs) as probe:
            await probe.get(base)
    except httpx.ProxyError as exc:
        err = (
            f"已连上代理 {proxy}，但代理无法访问 {host}：请检查代理节点是否可用。"
            f"（{type(exc).__name__}）"
        )
    except (httpx.ConnectTimeout, httpx.ConnectError) as exc:
        if proxy:
            err = (
                f"无法连接代理 {proxy}：请确认电脑代理软件已开启「允许局域网连接」、"
                f"端口正确，且头显与电脑在同一 Wi-Fi（电脑防火墙需放行该端口）。（{type(exc).__name__}）"
            )
        else:
            err = (
                f"无法连接 {host}（{int(_PROBE_CONNECT_TIMEOUT_S)} 秒内无响应）。国内网络访问 Gemini / ChatGPT / Claude "
                f"需要代理：请在「高级网关设置 → HTTP 代理」填写电脑代理地址，如 http://192.168.1.10:7897。"
                f"（{type(exc).__name__}）"
            )
    except httpx.TimeoutException as exc:
        via = f"经代理 {proxy} " if proxy else ""
        err = f"{via}连接 {host} 超时：网络或代理节点过慢，请稍后重试。（{type(exc).__name__}）"
    except httpx.UnsupportedProtocol:
        err = f"代理地址格式不正确：{proxy}，应形如 http://192.168.1.10:7897。"
    except Exception:
        err = ""  # Unknown probe failure: fall through to the full LLM ping for the real error
    _PROBE_CACHE[key] = (time.monotonic(), err)
    return err


def _upsert_remote_prediction_bundle_in_conn(
    conn: Any,
    pred: dict[str, Any],
    checks: list[dict[str, Any]] | None = None,
    review: dict[str, Any] | None = None,
) -> tuple[bool, int, int]:
    """Insert or sync a single remote server prediction + its midweek_checks & weekly_review into SQLite."""
    pid = int(pred["id"])
    sym = str(pred.get("symbol") or "").strip()
    if pid <= 0 or not sym:
        return False, 0, 0

    existing = conn.execute("SELECT id, symbol FROM predictions WHERE id = ?", (pid,)).fetchone()
    inserted_pred = False
    if existing is None:
        conn.execute(
            """
            INSERT INTO predictions (
                id, symbol, week_label, version, parent_id, status, architecture_ver,
                model_config_json, data_packet_json, thesis_json, stress_test_json, arbiter_json,
                bull_r1_json, bear_r1_json, judge_r1_json, bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json, lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price, invalidation_triggers_json, token_usage_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                pid,
                sym,
                str(pred.get("week_label") or ""),
                int(pred.get("version") or 1),
                int(pred["parent_id"]) if pred.get("parent_id") else None,
                str(pred.get("status") or "COMPLETED"),
                str(pred.get("architecture_ver") or "mad_v2"),
                json.dumps(pred.get("model_config") or {}, ensure_ascii=False),
                json.dumps(pred.get("data_packet") or {}, ensure_ascii=False),
                json.dumps(pred.get("thesis") or {}, ensure_ascii=False),
                json.dumps(pred.get("stress_test") or {}, ensure_ascii=False),
                json.dumps(pred.get("arbiter") or {}, ensure_ascii=False),
                json.dumps(pred.get("bull_r1") or {}, ensure_ascii=False),
                json.dumps(pred.get("bear_r1") or {}, ensure_ascii=False),
                json.dumps(pred.get("judge_r1") or {}, ensure_ascii=False),
                json.dumps(pred.get("bull_r2") or {}, ensure_ascii=False),
                json.dumps(pred.get("bear_r2") or {}, ensure_ascii=False),
                json.dumps(pred.get("judge_r2") or {}, ensure_ascii=False),
                json.dumps(pred.get("position_advice") or {}, ensure_ascii=False),
                str(pred.get("lights_rating") or ""),
                str(pred.get("expected_direction") or ""),
                pred.get("expected_low_pct"),
                pred.get("expected_high_pct"),
                pred.get("confidence"),
                pred.get("support_price"),
                pred.get("resistance_price"),
                json.dumps(pred.get("invalidation_triggers") or [], ensure_ascii=False),
                json.dumps(pred.get("token_usage") or {}, ensure_ascii=False),
                str(pred.get("created_at") or now_iso()),
            ),
        )
        inserted_pred = True
        run_logs = pred.get("run_logs")
        if isinstance(run_logs, list) and run_logs:
            conn.execute(
                """
                INSERT INTO debate_runs (
                    symbol, stock_name, custom_focus, status, current_step, progress_pct,
                    prediction_id, error_message, error_traceback, logs_json, started_at, finished_at
                ) VALUES (?, '', '', 'COMPLETED', 'done', 100, ?, '', '', ?, ?, ?)
                """,
                (
                    sym,
                    pid,
                    json.dumps(run_logs, ensure_ascii=False),
                    str(pred.get("created_at") or now_iso()),
                    str(pred.get("created_at") or now_iso()),
                ),
            )
    elif str(existing["symbol"]) != sym:
        # Local table has an unrelated prediction at this ID; skip rather than overwrite user data
        return False, 0, 0

    inserted_checks = 0
    for mc in checks or []:
        if not isinstance(mc, dict) or not mc.get("id"):
            continue
        mc_id = int(mc["id"])
        mc_pid = int(mc.get("prediction_id") or pid)
        if conn.execute("SELECT 1 FROM predictions WHERE id = ?", (mc_pid,)).fetchone() is None:
            continue
        if conn.execute("SELECT 1 FROM midweek_checks WHERE id = ?", (mc_id,)).fetchone() is not None:
            continue
        ph_raw = mc.get("pillar_health_json")
        if not isinstance(ph_raw, str) or not ph_raw.strip():
            ph_raw = json.dumps(mc.get("pillar_health") or [], ensure_ascii=False)
        rn_raw = mc.get("raw_news_json")
        if not isinstance(rn_raw, str) or not rn_raw.strip():
            rn_raw = "{}"
        rev_pid = int(mc["revised_prediction_id"]) if mc.get("revised_prediction_id") else None
        conn.execute(
            """
            INSERT OR IGNORE INTO midweek_checks (
                id, prediction_id, symbol, check_time, current_price, pct_since_pred,
                trigger_hit, severity, active_regime, pillar_health_json, summary, raw_news_json, revised_prediction_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                mc_id,
                mc_pid,
                str(mc.get("symbol") or sym),
                str(mc.get("check_time") or ""),
                mc.get("current_price"),
                mc.get("pct_since_pred"),
                int(mc.get("trigger_hit") or 0),
                str(mc.get("severity") or "NORMAL"),
                str(mc.get("active_regime") or ""),
                ph_raw,
                str(mc.get("summary") or ""),
                rn_raw,
                rev_pid,
            ),
        )
        inserted_checks += 1

    inserted_reviews = 0
    if isinstance(review, dict) and review.get("id"):
        rv_id = int(review["id"])
        rv_pid = int(review.get("prediction_id") or pid)
        if (
            conn.execute("SELECT 1 FROM predictions WHERE id = ?", (rv_pid,)).fetchone() is not None
            and conn.execute("SELECT 1 FROM weekly_reviews WHERE id = ?", (rv_id,)).fetchone() is None
        ):
            ls_raw = review.get("lessons_json")
            if not isinstance(ls_raw, str) or not ls_raw.strip():
                ls_raw = json.dumps(review.get("lessons") or [], ensure_ascii=False)
            an_raw = review.get("analytics_json")
            if not isinstance(an_raw, str) or not an_raw.strip():
                an_raw = json.dumps(review.get("analytics") or {}, ensure_ascii=False)
            conn.execute(
                """
                INSERT OR IGNORE INTO weekly_reviews (
                    id, prediction_id, symbol, week_label, actual_open, actual_close, actual_high, actual_low,
                    actual_pct, direction_hit, range_hit, v1_direction_hit, v1_range_hit,
                    benchmark_symbol, benchmark_pct, alpha_pct, bull_score, bear_score, judge_score,
                    review_markdown, lessons_json, analytics_json, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    rv_id,
                    rv_pid,
                    str(review.get("symbol") or sym),
                    str(review.get("week_label") or ""),
                    review.get("actual_open"),
                    review.get("actual_close"),
                    review.get("actual_high"),
                    review.get("actual_low"),
                    review.get("actual_pct"),
                    review.get("direction_hit"),
                    review.get("range_hit"),
                    review.get("v1_direction_hit"),
                    review.get("v1_range_hit"),
                    str(review.get("benchmark_symbol") or ""),
                    review.get("benchmark_pct"),
                    review.get("alpha_pct"),
                    review.get("bull_score"),
                    review.get("bear_score"),
                    review.get("judge_score"),
                    str(review.get("review_markdown") or ""),
                    ls_raw,
                    an_raw,
                    str(review.get("created_at") or now_iso()),
                ),
            )
            inserted_reviews += 1

    return inserted_pred, inserted_checks, inserted_reviews


def _bump_sqlite_sequences_in_conn(conn: Any) -> None:
    for tbl in ("predictions", "midweek_checks", "weekly_reviews", "trades"):
        row = conn.execute(f"SELECT COALESCE(MAX(id), 0) AS m FROM {tbl}").fetchone()
        max_id = int(row["m"] or 0) if row else 0
        if max_id > 0:
            seq_row = conn.execute("SELECT seq FROM sqlite_sequence WHERE name = ?", (tbl,)).fetchone()
            if seq_row is None:
                conn.execute("INSERT INTO sqlite_sequence (name, seq) VALUES (?, ?)", (tbl, max_id))
            elif int(seq_row["seq"] or 0) < max_id:
                conn.execute("UPDATE sqlite_sequence SET seq = ? WHERE name = ?", (max_id, tbl))


def _load_default_seed_bundle() -> dict[str, Any]:
    seed_path = Path(__file__).resolve().parent / "data" / "server_predictions_seed.json"
    if not seed_path.is_file():
        return {}
    try:
        data = json.loads(seed_path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def _load_default_seed_watchlist() -> list[dict[str, Any]]:
    bundle = _load_default_seed_bundle()
    wl = bundle.get("watchlist")
    return [x for x in wl if isinstance(x, dict) and x.get("symbol")] if isinstance(wl, list) else []


def _apply_web_default_seed_v5_in_conn(conn: Any, ts: str) -> None:
    """One-time clean-slate reset & default seed from stop-dreaming.com/lights snapshot (`server_predictions_seed.json`).

    - Clears legacy board/watchlist/trade/debate records (while keeping user API keys & preferences in `app_settings`);
    - Populates the 39 web watchlist stocks and 13 authentic `2026-W52` predictions as the app's built-in defaults;
    - Records `xr_web_default_seed_v5 = '1'` so if the user subsequently chooses「清空自选」, it stays empty across restarts.
    """
    already = conn.execute(
        "SELECT value FROM app_settings WHERE key = 'xr_web_default_seed_v5'"
    ).fetchone()
    if already is not None:
        return

    seed_path = Path(__file__).resolve().parent / "data" / "server_predictions_seed.json"
    bundle: dict[str, Any] = {}
    if seed_path.is_file():
        try:
            bundle = json.loads(seed_path.read_text(encoding="utf-8"))
        except Exception:
            bundle = {}

    # Wipe legacy watchlist, personal trades/holdings, old predictions/reviews/checks, runs, memories, and stale quote cache
    for tbl in (
        "watchlist",
        "trades",
        "midweek_checks",
        "weekly_reviews",
        "predictions",
        "debate_runs",
        "stock_memories",
        "usage_events",
        "data_cache",
    ):
        conn.execute(f"DELETE FROM {tbl}")
    conn.execute(
        """
        DELETE FROM sqlite_sequence
        WHERE name IN (
            'watchlist', 'trades', 'midweek_checks', 'weekly_reviews',
            'predictions', 'debate_runs', 'stock_memories', 'usage_events'
        )
        """
    )

    wl_items = bundle.get("watchlist") or []
    for idx, wl in enumerate(wl_items, start=1):
        if not isinstance(wl, dict) or not wl.get("symbol"):
            continue
        sym = str(wl["symbol"]).strip()
        nm = str(wl.get("name") or sym).strip()
        mkt = str(wl.get("market") or ("sh" if sym.startswith("6") else "sz")).strip()
        ind = str(wl.get("industry") or "").strip()
        note = str(wl.get("note") or "").strip()
        order = int(wl.get("sort_order") or idx)
        conn.execute(
            """
            INSERT OR IGNORE INTO watchlist
            (symbol, name, market, industry, note, sort_order, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (sym, nm, mkt, ind, note, order, ts, ts),
        )

    preds = bundle.get("predictions") or []
    all_checks = bundle.get("midweek_checks") or []
    all_reviews = bundle.get("weekly_reviews") or []
    all_trades = bundle.get("trades") or []

    seeded_ids: list[int] = []
    for pred in preds:
        if not isinstance(pred, dict) or not pred.get("id"):
            continue
        _upsert_remote_prediction_bundle_in_conn(conn, pred, checks=None, review=None)
        seeded_ids.append(int(pred["id"]))

    for mc in all_checks:
        if isinstance(mc, dict) and mc.get("prediction_id"):
            _upsert_remote_prediction_bundle_in_conn(
                conn,
                {"id": int(mc["prediction_id"]), "symbol": str(mc.get("symbol") or "000000")},
                checks=[mc],
                review=None,
            )

    for rv in all_reviews:
        if isinstance(rv, dict) and rv.get("prediction_id"):
            _upsert_remote_prediction_bundle_in_conn(
                conn,
                {"id": int(rv["prediction_id"]), "symbol": str(rv.get("symbol") or "000000")},
                checks=None,
                review=rv,
            )

    if all_trades:
        for tr in all_trades:
            if not isinstance(tr, dict) or not tr.get("symbol"):
                continue
            conn.execute(
                """
                INSERT OR IGNORE INTO trades (
                    id, symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    int(tr["id"]),
                    str(tr["symbol"]),
                    str(tr.get("trade_type") or "BUY"),
                    str(tr.get("trade_date") or ""),
                    float(tr.get("shares") or 0.0),
                    float(tr.get("price") or 0.0),
                    float(tr.get("amount") or 0.0),
                    float(tr.get("fee") or 0.0),
                    str(tr.get("note") or ""),
                    str(tr.get("created_at") or ts),
                ),
            )

    _bump_sqlite_sequences_in_conn(conn)
    conn.execute(
        "DELETE FROM app_settings WHERE key IN ('xr_default_watchlist_v4', 'xr_server_predictions_seed_v1')"
    )
    conn.execute(
        "INSERT OR REPLACE INTO app_settings (key, value, updated_at) VALUES ('xr_web_default_seed_v5', '1', ?)",
        (ts,),
    )
    conn.execute(
        "INSERT OR REPLACE INTO app_settings (key, value, updated_at) VALUES ('xr_synced_remote_pred_ids_json', ?, ?)",
        (json.dumps(sorted(set(seeded_ids))), ts),
    )


async def _sync_server_predictions_async(db: Database) -> dict[str, Any]:
    """Incrementally pull new predictions: account-bound deliberations when logged in, or public showcase for guests."""
    tok = (db.get_all_settings().get("cloud_auth_token") or "").strip()
    if tok:
        xr_hdrs, _ = _detect_xr_client_headers()
        changed = await pull_cloud_portfolio_if_updated_async(
            db,
            force=True,
            extra_headers=xr_hdrs,
            transport=getattr(_RUNTIME, "cloud_http_transport", None),
        )
        return {"synced_predictions": 1 if changed else 0, "synced_checks": 0, "synced_reviews": 0, "account_mode": True}

    if not _RUNTIME.enable_live_quotes:
        return {"synced_predictions": 0, "synced_checks": 0, "synced_reviews": 0, "skipped": True}

    with db.connect() as conn:
        seen_row = conn.execute(
            "SELECT value FROM app_settings WHERE key = 'xr_synced_remote_pred_ids_json'"
        ).fetchone()
        try:
            seen_ids: set[int] = {int(x) for x in json.loads(seen_row["value"])} if seen_row and seen_row["value"] else set()
        except Exception:
            seen_ids = set()

        local_rows = conn.execute(
            """
            SELECT p.id,
                   (SELECT COUNT(*) FROM midweek_checks mc WHERE mc.prediction_id = p.id) AS check_cnt,
                   (SELECT COUNT(*) FROM weekly_reviews wr WHERE wr.prediction_id = p.id) AS rev_cnt
            FROM predictions p
            """
        ).fetchall()
        local_counts = {int(r["id"]): (int(r["check_cnt"] or 0), int(r["rev_cnt"] or 0)) for r in local_rows}

    to_fetch_ids: list[int] = []
    async with httpx.AsyncClient(base_url=_REMOTE_LIGHTS_BASE_URL, timeout=15.0, follow_redirects=True) as cli:
        r_gate = await cli.post("/api/gate", json={"target": "lights", "answer": "关灯"})
        r_gate.raise_for_status()

        r_list = await cli.get("/lights/api/predictions?limit=150")
        r_list.raise_for_status()
        remote_items = r_list.json().get("items") or []

        for item in remote_items:
            if not isinstance(item, dict) or not item.get("id"):
                continue
            pid = int(item["id"])
            r_chk = int(item.get("check_count") or 0)
            r_rev = int(item.get("review_count") or 0)
            if pid not in seen_ids:
                to_fetch_ids.append(pid)
            elif pid in local_counts:
                l_chk, l_rev = local_counts[pid]
                if r_chk > l_chk or (r_rev > 0 and l_rev == 0):
                    to_fetch_ids.append(pid)

        to_fetch_ids = sorted(set(to_fetch_ids))
        if not to_fetch_ids:
            return {"synced_predictions": 0, "synced_checks": 0, "synced_reviews": 0}

        fetched_details: list[dict[str, Any]] = []
        for pid in to_fetch_ids[:30]:
            rp = await cli.get(f"/lights/api/predictions/{pid}")
            if rp.status_code != 200:
                continue
            raw_d = rp.json()
            d = raw_d.get("prediction") if isinstance(raw_d.get("prediction"), dict) else raw_d
            if isinstance(d, dict) and d.get("id"):
                fetched_details.append(d)

    new_p = 0
    new_c = 0
    new_r = 0
    ts = now_iso()
    with db.connect() as conn:
        for d in fetched_details:
            ip, ic, ir = _upsert_remote_prediction_bundle_in_conn(
                conn,
                d,
                checks=d.get("midweek_checks") if isinstance(d.get("midweek_checks"), list) else [],
                review=d.get("weekly_review") if isinstance(d.get("weekly_review"), dict) else None,
            )
            if ip:
                new_p += 1
            new_c += ic
            new_r += ir
            seen_ids.add(int(d["id"]))
        _bump_sqlite_sequences_in_conn(conn)
        conn.execute(
            "INSERT OR REPLACE INTO app_settings (key, value, updated_at) VALUES ('xr_synced_remote_pred_ids_json', ?, ?)",
            (json.dumps(sorted(seen_ids)), ts),
        )
    return {"synced_predictions": new_p, "synced_checks": new_c, "synced_reviews": new_r}


def _board_min_lot(symbol: str) -> int:
    s = str(symbol)
    if s == "00752":
        return 2000
    if len(s) == 5 and s.startswith("0"):
        return 100
    return 200 if s.startswith("688") else 100


def _board_limit_pct(symbol: str) -> int:
    s = str(symbol)
    if len(s) == 5 and s.startswith("0"):
        return 0
    if s.startswith(("688", "300", "301")):
        return 20
    if s.startswith(("8", "4", "920")):
        return 30
    return 10


def _tone_for_signed(val: float | int | None) -> str:
    if val is None:
        return "neutral"
    try:
        f = float(val)
    except (TypeError, ValueError):
        return "neutral"
    if f > 0:
        return "bull"
    if f < 0:
        return "bear"
    return "neutral"


def _fmt_num(val: Any, suffix: str = "", signed: bool = False, digits: int = 2) -> str:
    if val in (None, "", "--"):
        return "--"
    try:
        f = float(val)
        s = f"{f:+.{digits}f}" if signed else f"{f:.{digits}f}"
        if digits == 2 and s.endswith(".00"):
            s = s[:-3]
        return f"{s}{suffix}"
    except (TypeError, ValueError):
        return f"{val}{suffix}"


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


def _detect_xr_client_headers() -> tuple[dict[str, str], dict[str, Any]]:
    import base64
    import platform as _plat

    meta = {
        "surface": "pico_xr",
        "device_model": "PICO XR",
        "host_os": f"PICO OS ({_plat.machine()})",
        "host_arch": _plat.machine(),
    }
    b64 = base64.urlsafe_b64encode(json.dumps(meta, ensure_ascii=False).encode("utf-8")).decode("ascii").rstrip("=")
    hdrs = {
        "X-Client-Surface": "pico_xr",
        "X-Client-User-Agent": f"LightsOutXR/1.0 ({meta['device_model']}; {meta['host_os']})",
        "X-Client-Meta": b64,
    }
    return hdrs, meta


async def _cloud_http_request(
    method: str,
    path: str,
    *,
    base_url: str,
    token: str = "",
    json_body: dict[str, Any] | None = None,
) -> dict[str, Any]:
    url = f"{base_url.rstrip('/')}{path}"
    xr_hdrs, xr_meta = _detect_xr_client_headers()
    headers: dict[str, str] = {"Accept": "application/json", **xr_hdrs}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if isinstance(json_body, dict) and path.startswith("/v1/auth/"):
        json_body = {**json_body, "client_meta": xr_meta}
    client_kwargs: dict[str, Any] = {"timeout": 20.0, "trust_env": False, "follow_redirects": True}
    custom_transport = getattr(_RUNTIME, "cloud_http_transport", None)
    if custom_transport is not None:
        client_kwargs["transport"] = custom_transport
    async with httpx.AsyncClient(**client_kwargs) as client:
        resp = await client.request(method, url, json=json_body, headers=headers)
    try:
        data = resp.json()
    except Exception:
        data = {}
    if resp.status_code >= 400:
        detail = data.get("detail") if isinstance(data, dict) else None
        raise ValueError(str(detail or f"云算力网关请求失败 (HTTP {resp.status_code})"))
    return data if isinstance(data, dict) else {}


# ==============================================================================
# 1. Watchlist, Search & T+1 Trade Ledger
# ==============================================================================

def _list_watchlist_sync(db: Database, refresh_quotes: bool = True) -> dict[str, Any]:
    if _RUNTIME.enable_live_quotes or getattr(_RUNTIME, "cloud_http_transport", None) is not None:
        pull_cloud_portfolio_if_updated_sync(
            db,
            min_interval_sec=2.5 if refresh_quotes else 10.0,
            transport=getattr(_RUNTIME, "cloud_http_transport", None),
        )
    with db.connect() as conn:
        stocks = conn.execute("SELECT * FROM watchlist ORDER BY sort_order ASC, id ASC").fetchall()
        all_recent_preds = conn.execute(
            """
            SELECT p.id, p.symbol, p.week_label, p.version, p.lights_rating,
                   p.expected_direction, p.expected_low_pct, p.expected_high_pct,
                   p.support_price, p.resistance_price, p.invalidation_triggers_json,
                   p.confidence, p.created_at
            FROM predictions p
            ORDER BY p.id DESC
            """
        ).fetchall()

    today_iso = date.today().isocalendar()
    today_week_key = f"{today_iso.year}-W{today_iso.week:02d}"
    target_week_key = infer_target_week_context()["iso_week"]
    active_week_keys = {k for k in (today_week_key, target_week_key) if k}

    pred_by_symbol: dict[str, dict[str, Any]] = {}
    cur_week_pred_by_symbol: dict[str, dict[str, Any]] = {}
    for row in all_recent_preds:
        sym_k = row["symbol"]
        if sym_k in pred_by_symbol and sym_k in cur_week_pred_by_symbol:
            continue
        d = dict(row)
        try:
            d["invalidation_triggers"] = json.loads(d.pop("invalidation_triggers_json", "[]") or "[]")
        except Exception:
            d["invalidation_triggers"] = []
        if sym_k not in pred_by_symbol:
            pred_by_symbol[sym_k] = d
        row_wk = extract_iso_week_key(d.get("week_label") or "")
        if sym_k not in cur_week_pred_by_symbol and row_wk in active_week_keys:
            cur_week_pred_by_symbol[sym_k] = d

    symbols = [row["symbol"] for row in stocks]
    quotes: dict[str, dict[str, Any]] = {}
    if refresh_quotes and _RUNTIME.enable_live_quotes and symbols:
        quotes = fetch_tencent_quotes(symbols, timeout=6.5)

    items: list[dict[str, Any]] = []
    total_mv = 0.0
    total_cost = 0.0
    total_upnl = 0.0
    total_rpnl = 0.0
    total_day_pnl = 0.0

    for row in stocks:
        sym = row["symbol"]
        quote = quotes.get(sym)
        if quote:
            _xr_mem_set(f"quote:{sym}", quote, ttl_sec=30.0)
        else:
            cached_q = _xr_mem_get(f"quote:{sym}")
            if isinstance(cached_q, dict):
                quote = cached_q
        last_price = quote.get("price") if quote else None
        stock_name = row["name"] or (quote.get("name") if quote else "") or sym
        if stock_name != sym and not row["name"]:
            with db.connect() as conn:
                conn.execute("UPDATE watchlist SET name = ? WHERE symbol = ?", (stock_name, sym))

        t1_pos = compute_t1_position_snapshot(db, sym, last_price)
        day_pnl = 0.0
        if quote and quote.get("change") is not None and float(t1_pos.get("shares") or 0) > 0:
            day_pnl = round(float(t1_pos["shares"]) * float(quote["change"]), 2)

        pred = pred_by_symbol.get(sym)
        cur_week_pred = cur_week_pred_by_symbol.get(sym)
        support_broken = bool(
            pred
            and last_price is not None
            and pred.get("support_price") is not None
            and float(last_price) < float(pred["support_price"])
        )

        total_mv += float(t1_pos.get("market_value") or 0.0)
        total_cost += float(t1_pos.get("cost_basis") or 0.0)
        total_upnl += float(t1_pos.get("unrealized_pnl") or 0.0)
        total_rpnl += float(t1_pos.get("realized_pnl") or 0.0)
        total_day_pnl += day_pnl

        items.append(
            {
                "id": row["id"],
                "symbol": sym,
                "name": stock_name,
                "market": row["market"],
                "industry": row["industry"],
                "note": row["note"],
                "sort_order": row["sort_order"],
                "min_lot": _board_min_lot(sym),
                "limit_pct": _board_limit_pct(sym),
                "quote": quote,
                "position": {**t1_pos, "day_pnl": day_pnl},
                "latest_prediction": pred,
                "current_week_prediction": cur_week_pred,
                "support_broken": support_broken,
            }
        )

    total_upnl_pct = round((total_upnl / total_cost) * 100.0, 2) if total_cost > 0 else 0.0
    return {
        "items": items,
        "summary": {
            "stock_count": len(items),
            "holding_count": sum(1 for i in items if float(i["position"]["shares"] or 0) > 0),
            "total_market_value": round(total_mv, 2),
            "total_cost_basis": round(total_cost, 2),
            "total_unrealized_pnl": round(total_upnl, 2),
            "total_unrealized_pct": total_upnl_pct,
            "total_realized_pnl": round(total_rpnl, 2),
            "total_pnl": round(total_upnl + total_rpnl, 2),
            "total_day_pnl": round(total_day_pnl, 2),
        },
    }


# ==============================================================================
# 2. Center Window Multi-Stock Market Panels & Right Window News Feed
# ==============================================================================

_XR_MEM_LOCK = threading.Lock()
_XR_MEM_CACHE: dict[str, tuple[float, Any]] = {}


def _xr_mem_get(key: str) -> Any | None:
    now_t = time.monotonic()
    with _XR_MEM_LOCK:
        hit = _XR_MEM_CACHE.get(key)
        if hit is None:
            return None
        exp_t, val = hit
        if now_t >= exp_t:
            _XR_MEM_CACHE.pop(key, None)
            return None
        return val


def _xr_mem_set(key: str, val: Any, ttl_sec: float) -> None:
    with _XR_MEM_LOCK:
        _XR_MEM_CACHE[key] = (time.monotonic() + ttl_sec, val)


def _xr_mem_find_kline_superset(tx_code: str, period: str, adjust: str, min_count: int) -> dict[str, Any] | None:
    prefix = f"kl:{tx_code}:{period}:{adjust}:"
    now_t = time.monotonic()
    with _XR_MEM_LOCK:
        for k, (exp_t, val) in list(_XR_MEM_CACHE.items()):
            if not k.startswith(prefix):
                continue
            if now_t >= exp_t:
                _XR_MEM_CACHE.pop(k, None)
                continue
            try:
                cached_cnt = int(k[len(prefix) :])
            except ValueError:
                continue
            if cached_cnt >= min_count and isinstance(val, dict) and val.get("bars"):
                return {**val, "bars": list(val["bars"])[-min_count:]}
    return None


async def _cached_single_quote(norm_code: str, tx_code: str, fresh: bool = False) -> dict[str, Any]:
    ck = f"quote:{norm_code}"
    if not fresh:
        hit = _xr_mem_get(ck)
        if isinstance(hit, dict):
            return {norm_code: hit}
    q_map = await asyncio.to_thread(fetch_tencent_quotes, [tx_code], 6.0)
    q = q_map.get(norm_code)
    if q:
        _xr_mem_set(ck, q, ttl_sec=15.0)
    return q_map


async def _cached_tx_kline(tx_code: str, period: str, count: int, adjust: str, fresh: bool = False) -> dict[str, Any]:
    ck = f"kl:{tx_code}:{period}:{adjust}:{count}"
    if not fresh:
        hit = _xr_mem_get(ck)
        if hit is not None:
            return hit
        sup = _xr_mem_find_kline_superset(tx_code, period, adjust, count)
        if sup is not None:
            return sup
    res = await fetch_tx_kline_async(tx_code, period=period, count=count, adjust=adjust)
    if res.get("bars"):
        _xr_mem_set(ck, res, ttl_sec=120.0)
    return res


async def _fetch_single_weekly_trend(symbol: str, fresh: bool = False) -> tuple[str, dict[str, Any]]:
    norm = normalize_a_share_symbol(symbol)
    ck = f"wk_trend5d:{norm.code}"
    if not fresh:
        cached = _xr_mem_get(ck)
        if isinstance(cached, dict) and cached.get("points"):
            return norm.code, cached

    points: list[float] = []
    day_breaks: list[int] = []
    dates: list[str] = []
    base_pre_close: float | None = None

    if _RUNTIME.enable_live_quotes:
        try:
            intra = await _cached_intraday(norm.tx_code, days=6, fresh=fresh)
        except Exception:
            intra = {}
        raw_pts = list(intra.get("points_5m") or intra.get("points_1m") or intra.get("points") or [])
        if raw_pts:
            all_dates = sorted({str(p.get("date") or "") for p in raw_pts if p.get("date")})
            target_dates = set(all_dates[-5:]) if all_dates else set()
            # Exact 1-week baseline: closing price of the trading day immediately preceding the 5-day window
            if len(all_dates) >= 6:
                prev_week_date = all_dates[-6]
                for p in reversed(raw_pts):
                    if str(p.get("date") or "") == prev_week_date:
                        try:
                            cand_pc = float(p.get("price") or 0.0)
                            if cand_pc > 0:
                                base_pre_close = cand_pc
                                break
                        except (TypeError, ValueError):
                            pass
            filtered = [p for p in raw_pts if not target_dates or str(p.get("date") or "") in target_dates]
            if filtered:
                # Sample ~10 representative points per trading day (~50 total across 5 days) while keeping daily extremes
                by_day: dict[str, list[float]] = {}
                day_order: list[str] = []
                for p in filtered:
                    d_str = str(p.get("date") or "")
                    px = p.get("price")
                    if px is None:
                        continue
                    try:
                        f_px = float(px)
                    except (TypeError, ValueError):
                        continue
                    if f_px <= 0:
                        continue
                    if base_pre_close is None:
                        pc = p.get("prev_close") or intra.get("pre_close")
                        if pc is not None:
                            try:
                                base_pre_close = float(pc)
                            except (TypeError, ValueError):
                                base_pre_close = f_px
                        else:
                            base_pre_close = f_px
                    if d_str not in by_day:
                        by_day[d_str] = []
                        day_order.append(d_str)
                    by_day[d_str].append(f_px)

                for d_idx, d_str in enumerate(day_order):
                    d_vals = by_day[d_str]
                    if not d_vals:
                        continue
                    if d_idx > 0 and points:
                        day_breaks.append(len(points))
                    dates.append(d_str)
                    if len(d_vals) <= 11:
                        points.extend(round(v, 3) for v in d_vals)
                    else:
                        step = max(1, len(d_vals) // 10)
                        for idx_v, val in enumerate(d_vals):
                            if idx_v == 0 or idx_v == len(d_vals) - 1 or idx_v % step == 0:
                                points.append(round(val, 3))

        if len(points) < 3:
            try:
                kl = await _cached_tx_kline(norm.tx_code, period="day", count=7, adjust="qfq", fresh=fresh)
                all_bars = list(kl.get("bars") or [])
                if len(all_bars) >= 6 and base_pre_close is None:
                    try:
                        pc6 = float(all_bars[-6].get("close") or 0.0)
                        if pc6 > 0:
                            base_pre_close = pc6
                    except (TypeError, ValueError):
                        pass
                bars = all_bars[-5:]
                points = []
                day_breaks = []
                dates = []
                for b_idx, b in enumerate(bars):
                    o = float(b.get("open") or b.get("close") or 0.0)
                    h = float(b.get("high") or o)
                    l = float(b.get("low") or o)
                    c = float(b.get("close") or o)
                    if c <= 0:
                        continue
                    if base_pre_close is None:
                        base_pre_close = o
                    if b_idx > 0 and points:
                        day_breaks.append(len(points))
                    dates.append(str(b.get("date") or ""))
                    if c >= o:
                        points.extend([round(o, 3), round(l, 3), round(h, 3), round(c, 3)])
                    else:
                        points.extend([round(o, 3), round(h, 3), round(l, 3), round(c, 3)])
            except Exception:
                pass

    res_obj = {
        "points": points,
        "day_breaks": day_breaks,
        "dates": dates,
        "pre_close": round(base_pre_close, 3) if base_pre_close else None,
    }
    if len(points) >= 3:
        _xr_mem_set(ck, res_obj, ttl_sec=120.0)
    return norm.code, res_obj


async def _fetch_watchlist_weekly_trends(db: Database, symbols: list[str], fresh: bool = False) -> dict[str, Any]:
    if not symbols:
        with db.connect() as conn:
            symbols = [r["symbol"] for r in conn.execute("SELECT symbol FROM watchlist ORDER BY sort_order ASC, id ASC").fetchall()]
    clean: list[str] = []
    seen: set[str] = set()
    for s in symbols[:99]:
        try:
            c = normalize_a_share_symbol(s).code
            if c not in seen:
                seen.add(c)
                clean.append(c)
        except Exception:
            continue
    sem = asyncio.Semaphore(12)

    async def _throttled(sym_code: str) -> tuple[str, dict[str, Any]]:
        async with sem:
            return await _fetch_single_weekly_trend(sym_code, fresh=fresh)

    tasks = [_throttled(c) for c in clean]
    pairs = await asyncio.gather(*tasks, return_exceptions=True)
    trends: dict[str, Any] = {}
    for item in pairs:
        if isinstance(item, tuple) and len(item) == 2:
            code, obj = item
            if isinstance(obj, dict) and len(obj.get("points") or []) >= 2:
                trends[code] = obj
    return {"trends": trends, "as_of": now_iso()}


async def _cached_intraday(tx_code: str, days: int = 30, fresh: bool = False) -> dict[str, Any]:
    ck = f"intra:{tx_code}:{days}"
    if not fresh:
        hit = _xr_mem_get(ck)
        if hit is not None:
            return hit
        if days < 30:
            sup = _xr_mem_get(f"intra:{tx_code}:30")
            if sup is not None:
                return sup
    res = await fetch_intraday_async(tx_code, days=days)
    has_pts = bool(res.get("points_1m") or res.get("points_5m") or res.get("points"))
    _xr_mem_set(ck, res, ttl_sec=25.0 if has_pts else 60.0)
    return res


async def _build_single_market_panel(
    db: Database,
    symbol: str,
    period: str = "day",
    adjust: str = "qfq",
    count: int = 1200,
    intraday_days: int = 30,
    fresh: bool = False,
) -> dict[str, Any]:
    norm = normalize_a_share_symbol(symbol)
    adj = adjust if adjust in {"qfq", "hfq", "none"} else "qfq"
    with db.connect() as conn:
        w_row = conn.execute("SELECT name, industry FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
        p_row = conn.execute(
            """
            SELECT id, week_label, version, lights_rating, expected_direction,
                   expected_low_pct, expected_high_pct, support_price, resistance_price,
                   invalidation_triggers_json, confidence, created_at
            FROM predictions
            WHERE symbol = ?
            ORDER BY id DESC LIMIT 1
            """,
            (norm.code,),
        ).fetchone()

    stock_name = (w_row["name"] if w_row else "") or norm.code
    industry = (w_row["industry"] if w_row else "") or ""

    if not _RUNTIME.enable_live_quotes:
        quotes: dict[str, Any] = {}
        kline_res: dict[str, Any] = {"status": "ok", "bars": []}
        intraday_res: dict[str, Any] = {"status": "ok", "points": [], "points_1m": [], "points_5m": [], "dates": [], "dates_1m": [], "pre_close": None}
    elif period == "intraday":
        quotes, kline_res, intraday_res = await asyncio.gather(
            _cached_single_quote(norm.code, norm.tx_code, fresh=fresh),
            _cached_tx_kline(norm.tx_code, period="day", count=90, adjust="qfq", fresh=fresh),
            _cached_intraday(norm.tx_code, days=intraday_days, fresh=fresh),
        )
    else:
        k_period = period if period in {"day", "week", "month"} else "day"
        quotes, kline_res = await asyncio.gather(
            _cached_single_quote(norm.code, norm.tx_code, fresh=fresh),
            _cached_tx_kline(norm.tx_code, period=k_period, count=max(60, count), adjust=adj, fresh=fresh),
        )
        intraday_res = {"status": "ok", "points": [], "points_1m": [], "points_5m": [], "dates": [], "dates_1m": [], "pre_close": None}

    quote = quotes.get(norm.code)
    if quote and quote.get("name") and stock_name == norm.code:
        stock_name = str(quote["name"])
    bars = [dict(b) for b in (kline_res.get("bars") or [])]
    if quote and bars:
        enrich_bars_turnover(bars, quote.get("circ_mv_yi"), quote.get("price"))

    technicals = compute_technical_indicators(bars) if len(bars) >= 5 else {"status": "failed"}
    chips = compute_chip_distribution(bars) if len(bars) >= 15 else {"status": "failed"}
    t1_pos = compute_t1_position_snapshot(db, norm.code, quote.get("price") if quote else None)

    corridor: dict[str, Any] | None = None
    if p_row:
        try:
            trigs = json.loads(p_row["invalidation_triggers_json"] or "[]")
        except Exception:
            trigs = []
        corridor = {
            "prediction_id": int(p_row["id"]),
            "week_label": p_row["week_label"],
            "version": int(p_row["version"] or 1),
            "lights_rating": p_row["lights_rating"],
            "expected_direction": p_row["expected_direction"],
            "expected_low_pct": p_row["expected_low_pct"],
            "expected_high_pct": p_row["expected_high_pct"],
            "support_price": p_row["support_price"],
            "resistance_price": p_row["resistance_price"],
            "confidence": p_row["confidence"],
            "invalidation_triggers": trigs[:4],
        }

    pts_1m = list(intraday_res.get("points_1m") or [])
    pts_5m = list(intraday_res.get("points_5m") or [])
    pts_legacy = list(intraday_res.get("points") or [])
    intra_dates = list(intraday_res.get("dates") or [])
    intra_dates_1m = list(intraday_res.get("dates_1m") or [])
    intra_pre_close = intraday_res.get("pre_close") or (quote.get("prev_close") if quote else None)

    # Graceful flat session synthesis for illiquid NEEQ boards (e.g. 874660 小鸟科技) when no minute ticks occurred recently
    if period == "intraday" and not pts_1m and not pts_5m and not pts_legacy and (quote or bars):
        ref_date = (bars[-1]["date"] if bars else date.today().isoformat())[:10]
        ref_px = float((quote.get("price") if quote else None) or (bars[-1]["close"] if bars else 0.0) or 0.0)
        if ref_px > 0:
            prev_px = float(intra_pre_close or ref_px)
            intra_pre_close = prev_px
            intra_dates = [ref_date]
            intra_dates_1m = [ref_date]
            synth_5m_times = [
                *(f"{m // 60:02d}:{m % 60:02d}" for m in range(575, 695, 5)),
                *(f"{m // 60:02d}:{m % 60:02d}" for m in range(785, 905, 5)),
            ]
            synth_1m_times = [
                *(f"{m // 60:02d}:{m % 60:02d}" for m in range(570, 691)),
                *(f"{m // 60:02d}:{m % 60:02d}" for m in range(780, 901)),
            ]
            pts_5m = [
                {
                    "datetime": f"{ref_date} {tm}",
                    "date": ref_date,
                    "time": tm,
                    "price": ref_px,
                    "avg_price": ref_px,
                    "volume": 0.0,
                    "amount": 0.0,
                    "prev_close": prev_px,
                }
                for tm in synth_5m_times
            ]
            pts_1m = [
                {
                    "datetime": f"{ref_date} {tm}",
                    "date": ref_date,
                    "time": tm,
                    "price": ref_px,
                    "avg_price": ref_px,
                    "volume": 0.0,
                    "amount": 0.0,
                    "prev_close": prev_px,
                }
                for tm in synth_1m_times
            ]

    return {
        "symbol": norm.code,
        "market": norm.market,
        "name": stock_name,
        "industry": industry,
        "min_lot": _board_min_lot(norm.code),
        "limit_pct": _board_limit_pct(norm.code),
        "period": period,
        "adjust": adj,
        "quote": quote,
        "bars": bars[-count:],
        "intraday": {
            "pre_close": intra_pre_close,
            "dates": intra_dates,
            "dates_1m": intra_dates_1m,
            "points_1m": pts_1m,
            "points_5m": pts_5m,
            "points": (pts_1m or pts_legacy)[-242:],
        },
        "technicals": technicals,
        "chips": chips,
        "position": t1_pos,
        "corridor": corridor,
        "as_of": now_iso(),
    }


async def _fetch_news_window_feed(db: Database, symbols: list[str], include_telegraph: bool = True) -> dict[str, Any]:
    clean_syms: list[tuple[str, str]] = []
    seen: set[str] = set()
    with db.connect() as conn:
        for raw in symbols[:4]:
            try:
                c = normalize_a_share_symbol(raw).code
            except ValueError:
                continue
            if c in seen:
                continue
            seen.add(c)
            row = conn.execute("SELECT name FROM watchlist WHERE symbol = ?", (c,)).fetchone()
            clean_syms.append((c, (row["name"] if row else "") or c))

    if not _RUNTIME.enable_live_quotes:
        return {"symbols": [c for c, _ in clean_syms], "announcements": [], "stock_news": [], "telegraphs": [], "as_of": now_iso()}

    ann_tasks = [fetch_stock_announcements(c, limit=10) for c, _ in clean_syms]
    news_tasks = [fetch_stock_news(c, nm, limit=10) for c, nm in clean_syms]
    cls_task = fetch_cls_telegraph(limit=25) if include_telegraph else asyncio.sleep(0, result={"items": []})

    results = await asyncio.gather(*ann_tasks, *news_tasks, cls_task, return_exceptions=True)
    n_s = len(clean_syms)
    ann_results = results[:n_s]
    news_results = results[n_s : 2 * n_s]
    cls_res = results[-1] if not isinstance(results[-1], Exception) else {"items": []}

    announcements: list[dict[str, Any]] = []
    stock_news: list[dict[str, Any]] = []
    for (c, nm), a_res in zip(clean_syms, ann_results):
        if isinstance(a_res, dict):
            for it in a_res.get("items") or []:
                announcements.append({**it, "symbol": c, "stock_name": nm})
    for (c, nm), n_res in zip(clean_syms, news_results):
        if isinstance(n_res, dict):
            for it in n_res.get("items") or []:
                stock_news.append({**it, "symbol": c, "stock_name": nm})

    announcements.sort(key=lambda x: str(x.get("date") or ""), reverse=True)
    stock_news.sort(key=lambda x: str(x.get("date") or ""), reverse=True)
    telegraphs = list((cls_res.get("items") if isinstance(cls_res, dict) else None) or [])

    return {
        "symbols": [c for c, _ in clean_syms],
        "announcements": announcements[:24],
        "stock_news": stock_news[:24],
        "telegraphs": telegraphs[:25],
        "as_of": now_iso(),
    }


# ==============================================================================
# 3. Near-Ground 5-Card Stage Tray & Single Expandable Detail Payload
# ==============================================================================

def _build_near_stage_cards(db: Database, symbol: str, prediction_id: int | None = None) -> dict[str, Any]:
    norm = normalize_a_share_symbol(symbol)
    code = norm.code
    with db.connect() as conn:
        w_row = conn.execute("SELECT name, industry FROM watchlist WHERE symbol = ?", (code,)).fetchone()
        expire_stale_memories_in_conn(conn)
        mem_rows = [
            dict(r)
            for r in conn.execute(
                """
                SELECT id, symbol, category, memory_kind, origin_week, regime_tag, lesson, validated_count, expires_at
                FROM stock_memories
                WHERE active = 1 AND symbol = ? AND memory_kind = 'EMPIRICAL_MISS'
                ORDER BY origin_week DESC, id DESC
                LIMIT 3
                """,
                (code,),
            ).fetchall()
        ]
        active_run_row = conn.execute(
            "SELECT * FROM debate_runs WHERE symbol = ? AND status = 'RUNNING' ORDER BY id DESC LIMIT 1",
            (code,),
        ).fetchone()

    stock_name = (w_row["name"] if w_row else "") or code
    cached_q = _xr_mem_get(f"quote:{code}")
    quote = cached_q if isinstance(cached_q, dict) else (
        fetch_tencent_quotes([norm.tx_code], timeout=2.5).get(code)
        if _RUNTIME.enable_live_quotes
        else None
    )
    curr_price = quote.get("price") if quote else None
    t1_pos = compute_t1_position_snapshot(db, code, curr_price)

    preds = list_predictions(db, symbol=code, limit=40)
    active_run = get_debate_run(db, int(active_run_row["id"])) if active_run_row else None
    recent_runs = list_debate_runs(db, symbol=code, limit=6)
    failed_runs = [
        get_debate_run(db, int(r["id"]))
        for r in recent_runs
        if r.get("status") == "FAILED" and (not active_run or int(r["id"]) != int(active_run["id"]))
    ][:2]

    if not preds:
        return {
            "symbol": code,
            "stock_name": stock_name,
            "min_lot": _board_min_lot(code),
            "has_prediction": False,
            "active_run": active_run,
            "failed_runs": failed_runs,
            "versions": [],
            "week_groups": [],
            "selected_prediction_id": None,
            "position": t1_pos,
            "active_memories": mem_rows,
            "cards": [
                {
                    "key": "BULL",
                    "title": "全景立论支柱",
                    "badge": "待推演",
                    "tone": "bull",
                    "headline": "点击【开始推演】并发采集 45 源数据构建 4 根可证伪承重支柱",
                    "subline": "严格盲测隔离个人持仓成本 · 零 Token 贝叶斯基准率锚定",
                    "detail": {},
                },
                {
                    "key": "BEAR",
                    "title": "满血极限压测",
                    "badge": "待推演",
                    "tone": "bear",
                    "headline": "无上限满血深度推演 + 方向对称反事实穿透样本与财务口径暗礁",
                    "subline": "实事求是三档压测盖章（✓通过 / ⚠承压 / ✗未过）",
                    "detail": {},
                },
                {
                    "key": "VERDICT",
                    "title": "三态终裁与赔率",
                    "badge": "未生成",
                    "tone": "neutral",
                    "headline": f"{stock_name} ({code}) 本自然周尚未生成盲测终裁与三态赔率树",
                    "subline": "点击右侧或顶部【⚡ 推演】一键启动四步压测推演",
                    "detail": {},
                },
                {
                    "key": "PLAYBOOK_T1",
                    "title": "T+1 纪律与巡检",
                    "badge": f"持仓 {int(t1_pos['shares'])}股" if t1_pos["shares"] > 0 else "当前空仓",
                    "tone": "warn" if t1_pos["t1_locked_shares"] > 0 else "neutral",
                    "headline": f"可卖 {int(t1_pos['sellable_shares'])} 股 · T+1锁仓 {int(t1_pos['t1_locked_shares'])} 股",
                    "subline": f"摊薄成本 {_fmt_num(t1_pos['diluted_cost'], '元')}" if t1_pos["shares"] > 0 else "支持免键盘步进记账",
                    "detail": {"position": t1_pos, "playbook": {}, "midweek_checks": []},
                },
                {
                    "key": "REVIEW",
                    "title": "概率校准复盘",
                    "badge": f"盲点记忆 {len(mem_rows)}条",
                    "tone": "neutral",
                    "headline": "自然周周五 15:00 收盘后开放 Brier 概率校准与压测混淆矩阵复盘",
                    "subline": "自动证伪淘汰失效经验",
                    "detail": {"review": None, "active_memories": mem_rows},
                },
            ],
        }

    target_id = int(prediction_id) if prediction_id else int(preds[0]["id"])
    try:
        detail = get_prediction_detail(db, target_id)
    except KeyError:
        detail = get_prediction_detail(db, int(preds[0]["id"]))

    is_v3 = str(detail.get("architecture_ver") or "") == "stresstest_v3"
    thesis = detail.get("thesis") or {}
    stress = detail.get("stress_test") or {}
    arb = detail.get("arbiter") or detail.get("judge_r2") or {}
    bull_r1 = detail.get("bull_r1") or {}
    bear_r1 = detail.get("bear_r1") or {}
    judge_r1 = detail.get("judge_r1") or {}
    bull_r2 = detail.get("bull_r2") or {}
    bear_r2 = detail.get("bear_r2") or {}
    judge_r2 = detail.get("judge_r2") or {}
    pos_adv = detail.get("position_advice") or {}
    mw_checks = detail.get("midweek_checks") or []
    review = detail.get("weekly_review")
    dp = detail.get("data_packet") or {}

    bull_head = str(bull_r2.get("final_summary") or bull_r1.get("core_thesis") or bull_r1.get("summary") or "查看多方两轮立论与反驳").strip()
    bear_head = str(bear_r2.get("final_summary") or bear_r1.get("core_thesis") or bear_r1.get("summary") or "查看空方风险排查与质证").strip()
    rating = str(detail.get("lights_rating") or arb.get("lights_rating") or "留灯观望")
    rating_tone = (
        "bull"
        if rating in {"吃大肉", "亮灯冲锋", "小吃一口"}
        else ("bear" if rating in {"关灯吃面", "关灯预警"} else "neutral")
    )
    low_p = detail.get("expected_low_pct")
    high_p = detail.get("expected_high_pct")
    rng_txt = f"{_fmt_num(low_p, '%', signed=True)} ~ {_fmt_num(high_p, '%', signed=True)}"
    sr_txt = f"支撑 {_fmt_num(detail.get('support_price'))} / 压力 {_fmt_num(detail.get('resistance_price'))}"

    latest_mw = mw_checks[0] if mw_checks else None
    mw_ag = ((latest_mw or {}).get("action_guide") or {}) if isinstance(latest_mw, dict) else {}

    if is_v3:
        survival = stress.get("survival") if isinstance(stress.get("survival"), dict) else {}
        surv_pct = survival.get("weighted_survival_pct")
        cnt = survival.get("counts") if isinstance(survival.get("counts"), dict) else {}
        payoff = arb.get("payoff_ledger") if isinstance(arb.get("payoff_ledger"), dict) else {}
        p_dir = str(thesis.get("primary_direction") or "SIDEWAYS").upper()
        bull_card = {
            "key": "BULL",
            "title": "全景立论支柱",
            "badge": f"初判 {p_dir} · {thesis.get('prior_confidence', '--')}%",
            "tone": "bull" if p_dir == "UP" else ("bear" if p_dir == "DOWN" else "neutral"),
            "headline": str(thesis.get("core_hypothesis") or bull_head)[:72],
            "subline": f"承重支柱 {len(thesis.get('pillars') or [])} 根 · 共享45源无损卷宗",
            "detail": {
                "architecture_ver": "stresstest_v3",
                "thesis": thesis,
                "bull_r1": bull_r1,
                "bull_r2": bull_r2,
            },
        }
        surv_val = float(surv_pct) if surv_pct is not None else 50.0
        bear_card = {
            "key": "BEAR",
            "title": "满血极限压测",
            "badge": f"存活 {_fmt_num(surv_pct, '%', digits=0)}" if surv_pct is not None else "满血压测",
            "tone": "bull" if surv_val >= 72.0 else ("bear" if surv_val < 45.0 else "warn"),
            "headline": str(stress.get("stress_headline") or bear_head)[:72],
            "subline": f"✓通过 {cnt.get('SURVIVED', 0)} · ⚠承压 {cnt.get('WEAKENED', 0)} · ✗未过 {cnt.get('FALSIFIED', 0)}",
            "detail": {
                "architecture_ver": "stresstest_v3",
                "stress_test": stress,
                "bear_r1": bear_r1,
                "bear_r2": bear_r2,
            },
        }
        verdict_head = (
            f"期望 E[R] {_fmt_num(payoff.get('expected_return_pct'), '%', signed=True)} · "
            f"赔率 {_fmt_num(payoff.get('payoff_asymmetry_ratio'), 'x')} · 区间 {rng_txt}"
            if payoff.get("expected_return_pct") is not None
            else f"预期区间 {rng_txt}（{detail.get('week_label') or ''}）"
        )
        verdict_card = {
            "key": "VERDICT",
            "title": "三态终裁与赔率",
            "badge": f"{rating} · v{detail.get('version', 1)}",
            "tone": rating_tone,
            "headline": verdict_head[:72],
            "subline": sr_txt,
            "detail": {
                "architecture_ver": "stresstest_v3",
                "week_label": detail.get("week_label"),
                "version": detail.get("version"),
                "lights_rating": rating,
                "expected_direction": detail.get("expected_direction"),
                "expected_range_pct": [low_p, high_p],
                "support_price": detail.get("support_price"),
                "resistance_price": detail.get("resistance_price"),
                "confidence": detail.get("confidence"),
                "invalidation_triggers": detail.get("invalidation_triggers") or [],
                "arbiter": arb,
                "scenarios": arb.get("scenarios") or [],
                "payoff_ledger": payoff,
                "bayesian_prior": arb.get("bayesian_prior") or dp.get("bayesian_prior"),
                "judge_r1": judge_r1,
                "dispute_fact_check": dp.get("dispute_fact_check"),
                "judge_r2": judge_r2,
                "evidence_items": (dp.get("evidence_items") or [])[:45],
                "r1_web_items": dp.get("r1_web_items") or [],
                "v_web_items": dp.get("v_web_items") or [],
                "r2_followup_items": dp.get("r2_followup_items") or [],
            },
        }
    else:
        bull_card = {
            "key": "BULL",
            "title": "多方立论",
            "badge": f"置信 {bull_r2.get('confidence') or bull_r1.get('confidence') or '--'}%",
            "tone": "bull",
            "headline": bull_head[:72],
            "subline": f"R1 论据 {len(bull_r1.get('key_points') or bull_r1.get('points') or bull_r1.get('arguments') or [])} 条 · R2 交叉回应",
            "detail": {
                "bull_r1": bull_r1,
                "bull_r2": bull_r2,
            },
        }
        bear_card = {
            "key": "BEAR",
            "title": "空方风险",
            "badge": f"置信 {bear_r2.get('confidence') or bear_r1.get('confidence') or '--'}%",
            "tone": "bear",
            "headline": bear_head[:72],
            "subline": f"风险点 {len(bear_r1.get('key_points') or bear_r1.get('points') or bear_r1.get('risk_factors') or [])} 项 · 证伪防线",
            "detail": {
                "bear_r1": bear_r1,
                "bear_r2": bear_r2,
            },
        }
        verdict_card = {
            "key": "VERDICT",
            "title": "裁判终审",
            "badge": f"{rating} · v{detail.get('version', 1)}",
            "tone": rating_tone,
            "headline": f"预期区间 {rng_txt}（{detail.get('week_label') or ''}）",
            "subline": sr_txt,
            "detail": {
                "week_label": detail.get("week_label"),
                "version": detail.get("version"),
                "lights_rating": rating,
                "expected_direction": detail.get("expected_direction"),
                "expected_range_pct": [low_p, high_p],
                "support_price": detail.get("support_price"),
                "resistance_price": detail.get("resistance_price"),
                "confidence": detail.get("confidence"),
                "invalidation_triggers": detail.get("invalidation_triggers") or [],
                "judge_r1": judge_r1,
                "dispute_fact_check": dp.get("dispute_fact_check"),
                "judge_r2": judge_r2,
                "evidence_items": (dp.get("evidence_items") or [])[:45],
                "r1_web_items": dp.get("r1_web_items") or [],
                "r2_followup_items": dp.get("r2_followup_items") or [],
            },
        }

    mw_regime_tag = f" · 轨道 {latest_mw['active_regime']}" if (isinstance(latest_mw, dict) and latest_mw.get("active_regime")) else ""
    rv_an = (review.get("analytics") or {}) if isinstance(review, dict) else {}
    rv_cal = (rv_an.get("popperian_calibration") or {}) if isinstance(rv_an, dict) else {}
    rv_is_v32 = str(rv_an.get("review_engine_ver") or "") == "zero_debt_v32"
    rv_brier_tail = (
        f" · Brier {_fmt_num(rv_cal.get('brier_score'), digits=3)}"
        + (
            f" (Δ {_fmt_num(rv_cal.get('delta_brier'), digits=3, signed=True)})"
            if rv_cal.get("delta_brier") is not None
            else ""
        )
        if rv_cal.get("brier_score") is not None
        else ""
    )

    cards = [
        bull_card,
        bear_card,
        verdict_card,
        {
            "key": "PLAYBOOK_T1",
            "title": "T+1 纪律与巡检" if is_v3 else "T+1 纪律与快检",
            "badge": mw_ag.get("label") or (f"持仓 {int(t1_pos['shares'])}股" if t1_pos["shares"] > 0 else "空仓预案"),
            "tone": mw_ag.get("tone") or ("warn" if t1_pos["t1_locked_shares"] > 0 else "neutral"),
            "headline": str(
                mw_ag.get("detail")
                or pos_adv.get("action_summary")
                or pos_adv.get("core_strategy")
                or pos_adv.get("position_status")
                or pos_adv.get("current_position_assessment")
                or "已生成四分支个人持仓应对预案"
            )[:72],
            "subline": f"可卖 {int(t1_pos['sellable_shares'])} 股 / T+1锁定 {int(t1_pos['t1_locked_shares'])} 股 · 已快检 {len(mw_checks)} 次{mw_regime_tag}",
            "detail": {
                "position": t1_pos,
                "position_advice": pos_adv,
                "midweek_checks": mw_checks,
            },
        },
        {
            "key": "REVIEW",
            "title": "概率校准复盘" if is_v3 else "周末开卷复盘",
            "badge": (
                (rv_cal.get("calibration_label") or ("方向命中" if review.get("direction_hit") else "方向偏差"))
                if isinstance(review, dict)
                else "待收盘复盘"
            ),
            "tone": (
                ("bull" if review.get("direction_hit") else "warn")
                if isinstance(review, dict)
                else "neutral"
            ),
            "headline": (
                f"实际涨跌 {_fmt_num(review.get('actual_pct'), '%', signed=True)} · 超额 Alpha {_fmt_num(review.get('alpha_pct'), '%', signed=True)}{rv_brier_tail}"
                if isinstance(review, dict)
                else "周五 15:00 收盘后解锁实盘胜率归因与记忆自净化"
            ),
            "subline": (
                (
                    f"{rv_an.get('attribution_label') or '客观实证归因'} · 错题档案 {len(mem_rows)} 张"
                    if rv_is_v32
                    else f"立论 {_fmt_num(review.get('bull_score'), digits=0)} / 压测 {_fmt_num(review.get('bear_score'), digits=0)} / 终裁 {_fmt_num(review.get('judge_score'), digits=0)} · 错题档案 {len(mem_rows)} 张"
                    if is_v3
                    else f"裁判评分 {_fmt_num(review.get('judge_score'))} · 错题档案 {len(mem_rows)} 张"
                )
                if isinstance(review, dict)
                else f"当前生效个股错题实证卡 {len(mem_rows)} 张"
            ),
            "detail": {
                "review": review,
                "active_memories": mem_rows,
            },
        },
    ]

    def _resolve_payoff_pair(p_row: dict[str, Any]) -> tuple[float | None, float | None]:
        er_raw = p_row.get("expected_return_pct")
        pr_raw = p_row.get("payoff_asymmetry_ratio")
        er_val = float(er_raw) if er_raw is not None else None
        pr_val = float(pr_raw) if pr_raw is not None else None
        if er_val is not None and pr_val is not None:
            return round(er_val, 2), round(pr_val, 2)
        lo_raw = p_row.get("expected_low_pct")
        hi_raw = p_row.get("expected_high_pct")
        if lo_raw is None or hi_raw is None:
            return er_val, pr_val
        try:
            lo = float(lo_raw)
            hi = float(hi_raw)
        except (TypeError, ValueError):
            return er_val, pr_val
        if lo > hi:
            lo, hi = hi, lo
        conf_raw = p_row.get("confidence")
        try:
            conf = max(50.0, min(95.0, float(conf_raw if conf_raw is not None else 68.0))) / 100.0
        except (TypeError, ValueError):
            conf = 0.68
        direction = str(p_row.get("expected_direction") or "SIDEWAYS").strip().upper()
        skew = 0.35 * ((conf - 0.50) / 0.45)
        if direction in {"UP", "BULLISH"}:
            w_hi = min(0.85, 0.50 + skew)
        elif direction in {"DOWN", "BEARISH"}:
            w_hi = max(0.15, 0.50 - skew)
        else:
            w_hi = 0.50
        if er_val is None:
            er_val = round(lo * (1.0 - w_hi) + hi * w_hi, 2)
        if pr_val is None:
            upside = max(0.0, hi)
            downside = abs(min(0.0, lo))
            pr_val = round(upside / max(0.12, downside), 2)
        return er_val, pr_val

    versions_meta = []
    for p in preds:
        er_v, pr_v = _resolve_payoff_pair(p)
        versions_meta.append(
            {
                "id": int(p["id"]),
                "week_label": p.get("week_label"),
                "version": int(p.get("version") or 1),
                "lights_rating": p.get("lights_rating"),
                "expected_low_pct": p.get("expected_low_pct"),
                "expected_high_pct": p.get("expected_high_pct"),
                "support_price": p.get("support_price"),
                "resistance_price": p.get("resistance_price"),
                "expected_return_pct": er_v,
                "payoff_asymmetry_ratio": pr_v,
                "confidence": p.get("confidence"),
                "reviewed": bool(p.get("review_count")),
                "created_at": str(p.get("created_at") or "")[:16],
            }
        )

    # Group predictions by natural week (`week_label`) while keeping `versions` untouched for backwards compatibility
    week_order: list[str] = []
    week_map: dict[str, list[dict[str, Any]]] = {}
    for vm in versions_meta:
        wk = str(vm.get("week_label") or "未分组周")
        if wk not in week_map:
            week_order.append(wk)
            week_map[wk] = []
        week_map[wk].append(vm)
    week_groups = [
        {
            "week_label": wk,
            "versions": sorted(
                week_map[wk],
                key=lambda item: (int(item.get("version") or 1), int(item.get("id") or 0)),
                reverse=True,
            ),
        }
        for wk in week_order
    ]

    return {
        "symbol": code,
        "stock_name": stock_name,
        "min_lot": _board_min_lot(code),
        "has_prediction": True,
        "active_run": active_run,
        "failed_runs": failed_runs,
        "selected_prediction_id": int(detail["id"]),
        "week_label": detail.get("week_label"),
        "version": int(detail.get("version") or 1),
        "lights_rating": rating,
        "versions": versions_meta,
        "week_groups": week_groups,
        "position": t1_pos,
        "active_memories": mem_rows,
        "cards": cards,
        "prediction_detail": detail,
    }


# ==============================================================================
# 4. 45-Source Single/Batch Fetcher & 6-Template Spatial Card Normalizer
# ==============================================================================

async def _fetch_raw_source(db: Database, source_key: str, symbol: str = "", use_cache: bool = True) -> tuple[dict[str, Any], str, str]:
    spec = WIDGET_CATALOG_BY_KEY.get(source_key)
    if not spec:
        raise ValueError(f"未知的数据源标识: {source_key}")

    scope = spec["scope"]
    ttl = int(spec["ttl_sec"])
    code = ""
    market = ""
    stock_name = ""

    if scope == "STOCK":
        if not symbol:
            return {"status": "failed", "error": "请先选择自选股"}, "", ""
        norm = normalize_a_share_symbol(symbol)
        code, market = norm.code, norm.market
        with db.connect() as conn:
            row = conn.execute("SELECT name FROM watchlist WHERE symbol = ?", (code,)).fetchone()
        stock_name = (row["name"] if row else "") or code

    cache_key = f"xr_w:{source_key}:{code or 'GLOBAL'}"
    if use_cache:
        cached = _cache_get(db, cache_key)
        if cached is not None:
            return cached, code, cached.get("_stock_name") or stock_name

    if not _RUNTIME.enable_live_quotes:
        return {"status": "ok", "offline": True}, code, stock_name

    # Dispatch exact fetcher among the 45 primary feeds
    if source_key == "benchmarks":
        raw = await fetch_global_benchmarks()
    elif source_key == "a50_and_fx":
        raw = await fetch_a50_and_fx()
    elif source_key == "market_breadth":
        raw = await fetch_market_breadth_turnover()
    elif source_key == "global_macro":
        raw = await fetch_global_macro_commodities()
    elif source_key == "shortline_emotion":
        raw = await fetch_market_breadth_and_emotion()
    elif source_key == "board_fund_flow":
        raw = await fetch_board_fund_flow()
    elif source_key == "concept_fund_flow":
        raw = await fetch_concept_fund_flow()
    elif source_key == "style_indices":
        raw = await fetch_style_indices()
    elif source_key == "index_futures_basis":
        st = await fetch_style_indices()
        raw = await fetch_index_futures_basis(st)
    elif source_key == "market_margin_total":
        raw = await fetch_market_margin_total()
    elif source_key == "macro_rates_pmi":
        raw = await fetch_macro_rates_and_pmi()
    elif source_key == "cls_telegraph":
        raw = await fetch_cls_telegraph(limit=15)
    elif source_key == "tencent_quote":
        qs = await asyncio.to_thread(fetch_tencent_quotes, [f"{market}{code}"], 6.0)
        q = qs.get(code)
        if q and q.get("name"):
            stock_name = str(q["name"])
        raw = {"status": "ok" if q else "failed", "quote": q}
    elif source_key in {"tencent_kline", "technicals", "chip_distribution", "weekly_structure"}:
        kl = await fetch_tx_kline_async(f"{market}{code}", period="day", count=260, adjust="qfq")
        bars = kl.get("bars") or []
        if source_key == "tencent_kline":
            raw = {"status": kl.get("status", "failed"), "bars": bars[-30:]}
        elif source_key == "technicals":
            raw = compute_technical_indicators(bars) if bars else {"status": "failed"}
        elif source_key == "chip_distribution":
            raw = compute_chip_distribution(bars) if bars else {"status": "failed"}
        else:
            raw = compute_weekly_structure(bars) if bars else {"status": "failed"}
    elif source_key == "em_stock_info":
        raw = await fetch_stock_profile_em(code, market)
    elif source_key == "em_fund_flow":
        raw = await fetch_stock_fund_flow(code, market, days=10)
    elif source_key == "em_margin":
        raw = await fetch_stock_margin(code)
    elif source_key == "em_lockup":
        raw = await fetch_stock_lockup_expiry(code)
    elif source_key == "em_announcements":
        raw = await fetch_stock_announcements(code, limit=10)
    elif source_key == "em_stock_news":
        raw = await fetch_stock_news(code, stock_name, limit=10)
    elif source_key == "em_dragon_tiger":
        raw = await fetch_stock_dragon_tiger(code)
    elif source_key == "earnings_forecast":
        raw = await fetch_stock_earnings_forecast(code)
    elif source_key == "em_financials":
        raw = await fetch_stock_financials_f10(code)
    elif source_key == "em_holder_num":
        raw = await fetch_stock_holder_num(code)
    elif source_key == "em_core_themes":
        raw = await fetch_stock_core_themes(code)
    elif source_key == "em_insider_trades":
        raw = await fetch_stock_insider_trades(code)
    elif source_key == "em_block_trades":
        raw = await fetch_stock_block_trades(code)
    elif source_key == "em_pledge":
        raw = await fetch_stock_pledge(code)
    elif source_key == "em_org_consensus":
        raw = await fetch_stock_org_consensus(code)
    elif source_key == "em_valuation_hist":
        raw = await fetch_stock_valuation_history(code)
    elif source_key == "em_peer_compare":
        raw = await fetch_stock_peer_comparison(code, market)
    elif source_key == "em_lhb_desks":
        raw = await fetch_stock_lhb_desks(code)
    elif source_key == "em_balance_sheet":
        raw = await fetch_stock_balance_sheet(code)
    elif source_key in {"em_broker_reports", "em_major_events"}:
        ops = await fetch_stock_f10_ops_and_calendar(code, market)
        raw = ops["broker_reports"] if source_key == "em_broker_reports" else ops["major_events"]
    elif source_key == "em_major_holder_plan":
        raw = await fetch_stock_major_holder_plan(code)
    elif source_key == "em_top_holders_inst":
        raw = await fetch_stock_top_holders_and_inst(code)
    elif source_key == "em_main_business":
        raw = await fetch_stock_main_business(code)
    elif source_key == "em_dividend":
        raw = await fetch_stock_dividend(code)
    elif source_key == "em_survey_qa":
        raw = await fetch_stock_survey_qa(code)
    elif source_key == "em_profit_revision":
        raw = await fetch_stock_profit_revision(code, market)
    elif source_key == "em_convertible_bond":
        raw = await fetch_stock_convertible_bond(code)
    else:
        raw = {"status": "failed", "error": f"未绑定采集器: {source_key}"}

    if isinstance(raw, dict) and raw.get("status") in {"ok", "partial"}:
        raw = {**raw, "_stock_name": stock_name}
        _cache_set(db, cache_key, raw, ttl_seconds=ttl)
    return raw, code, stock_name


def _normalize_widget_card(source_key: str, raw: dict[str, Any], symbol: str = "", stock_name: str = "") -> dict[str, Any]:
    """Project any of the 45 data sources into one of the 6 clean Spatial UI card schemas."""
    spec = WIDGET_CATALOG_BY_KEY[source_key]
    status = str(raw.get("status") or "failed")
    target_label = f"{stock_name}({symbol})" if symbol and stock_name and stock_name != symbol else (symbol or "全市场")

    card: dict[str, Any] = {
        "source_key": source_key,
        "title": spec["title"],
        "group": spec["group"],
        "scope": spec["scope"],
        "template": spec["template"],
        "target_label": target_label,
        "status": status,
        "tone": "neutral",
        "headline": "",
        "metrics": [],
        "bars": [],
        "feed": [],
        "rows": [],
        "points": [],
        "as_of": now_iso()[11:19],
    }

    if status not in {"ok", "partial"}:
        card["headline"] = str(raw.get("error") or "暂无可用数据")
        return card

    # --- Market-Wide 12 ---
    if source_key == "benchmarks":
        for it in (raw.get("items") or [])[:6]:
            pct = it.get("change_pct")
            card["metrics"].append({"label": it.get("name"), "value": _fmt_num(it.get("price")), "delta": _fmt_num(pct, "%", True), "tone": _tone_for_signed(pct)})
    elif source_key == "a50_and_fx":
        d = raw.get("data") or {}
        if "a50" in d:
            p = d["a50"].get("change_pct")
            card["metrics"].append({"label": "富时中国A50", "value": _fmt_num(d["a50"].get("price")), "delta": _fmt_num(p, "%", True), "tone": _tone_for_signed(p)})
        for fk, lbl in (("usdcnh", "离岸人民币"), ("usdcny", "在岸人民币")):
            if fk in d:
                p = d[fk].get("change_pct")
                card["metrics"].append({"label": lbl, "value": str(d[fk].get("price") or "--"), "delta": _fmt_num(p, "%", True), "tone": _tone_for_signed(p)})
    elif source_key == "market_breadth":
        d = raw.get("data") or {}
        card["headline"] = f"两市成交 {_fmt_num(d.get('total_amount_yi'), '亿')} · 上涨占比 {_fmt_num(d.get('up_ratio_pct'), '%')}"
        card["bars"] = [
            {"label": "上涨家数", "value": float(d.get("up_count") or 0), "display": f"{d.get('up_count', 0)}家", "tone": "bull"},
            {"label": "下跌家数", "value": float(d.get("down_count") or 0), "display": f"{d.get('down_count', 0)}家", "tone": "bear"},
            {"label": "平盘家数", "value": float(d.get("flat_count") or 0), "display": f"{d.get('flat_count', 0)}家", "tone": "neutral"},
        ]
    elif source_key == "shortline_emotion":
        d = raw.get("data") or {}
        card["headline"] = f"最高 {d.get('max_consecutive_boards', '--')} 连板 · 炸板率 {_fmt_num(d.get('bomb_rate_pct'), '%')}"
        card["metrics"] = [
            {"label": "涨停家数", "value": f"{d.get('limit_up_count', 0)}", "delta": "", "tone": "bull"},
            {"label": "跌停家数", "value": f"{d.get('limit_down_count', 0)}", "delta": "", "tone": "bear"},
            {"label": "炸板家数", "value": f"{d.get('broken_board_count', 0)}", "delta": _fmt_num(d.get("bomb_rate_pct"), "%"), "tone": "warn"},
            {"label": "昨涨停溢价", "value": _fmt_num(d.get("yesterday_limit_up_avg_pct"), "%", True), "delta": "", "tone": _tone_for_signed(d.get("yesterday_limit_up_avg_pct"))},
        ]
    elif source_key == "cls_telegraph":
        for it in (raw.get("items") or [])[:8]:
            card["feed"].append({"time": it.get("time") or "", "title": it.get("title") or (it.get("content") or "")[:36], "summary": (it.get("content") or "")[:110]})
    elif source_key in {"board_fund_flow", "concept_fund_flow"}:
        for b in (raw.get("top_inflow") or [])[:3]:
            v = float(b.get("main_net_yi") or 0)
            card["bars"].append({"label": b.get("name"), "value": v, "display": _fmt_num(v, "亿", True), "tone": "bull"})
        for b in (raw.get("top_outflow") or [])[:3]:
            v = float(b.get("main_net_yi") or 0)
            card["bars"].append({"label": b.get("name"), "value": v, "display": _fmt_num(v, "亿", True), "tone": "bear"})
    elif source_key == "style_indices":
        card["headline"] = str(raw.get("style_label") or "")
        for it in (raw.get("items") or [])[:4]:
            p = it.get("change_pct")
            card["metrics"].append({"label": it.get("name"), "value": _fmt_num(it.get("price")), "delta": _fmt_num(p, "%", True), "tone": _tone_for_signed(p)})
    elif source_key == "index_futures_basis":
        for it in (raw.get("items") or [])[:4]:
            bp = it.get("basis_pts")
            card["metrics"].append({"label": it.get("label"), "value": _fmt_num(it.get("futures_price")), "delta": f"基差{_fmt_num(bp, '点', True)}", "tone": _tone_for_signed(bp)})
    elif source_key == "global_macro":
        for it in (raw.get("items") or [])[:5]:
            p = it.get("change_pct")
            card["metrics"].append({"label": it.get("name"), "value": _fmt_num(it.get("price")), "delta": _fmt_num(p, "%", True), "tone": _tone_for_signed(p)})
    elif source_key == "market_margin_total":
        d = raw.get("data") or {}
        card["headline"] = f"融资余额 {_fmt_num(d.get('rz_balance_yi'), '亿')} (占流通 {_fmt_num(d.get('rz_ratio_circ_pct'), '%')})"
        for lbl, k in (("当日净买", "rz_net_1d_yi"), ("近3日", "rz_net_3d_yi"), ("近5日", "rz_net_5d_yi"), ("近10日", "rz_net_10d_yi")):
            v = float(d.get(k) or 0)
            card["bars"].append({"label": lbl, "value": v, "display": _fmt_num(v, "亿", True), "tone": _tone_for_signed(v)})
    elif source_key == "macro_rates_pmi":
        d = raw.get("data") or {}
        card["metrics"] = [
            {"label": "中债10Y", "value": _fmt_num(d.get("cn_10y_pct"), "%"), "delta": "", "tone": "neutral"},
            {"label": "美债10Y", "value": _fmt_num(d.get("us_10y_pct"), "%"), "delta": f"利差{d.get('cn_us_spread_bp', '--')}bp", "tone": "neutral"},
            {"label": "制造业PMI", "value": _fmt_num(d.get("mfg_pmi")), "delta": str(d.get("pmi_month") or ""), "tone": "bull" if (d.get("mfg_pmi") or 0) >= 50 else "warn"},
            {"label": "CPI同比", "value": _fmt_num(d.get("cpi_yoy_pct"), "%", True), "delta": str(d.get("cpi_month") or ""), "tone": "neutral"},
        ]

    # --- Stock-Specific 33 ---
    elif source_key == "tencent_quote":
        q = raw.get("quote") or {}
        p = q.get("change_pct")
        card["tone"] = _tone_for_signed(p)
        card["metrics"] = [
            {"label": "最新价", "value": _fmt_num(q.get("price")), "delta": _fmt_num(p, "%", True), "tone": _tone_for_signed(p)},
            {"label": "换手率", "value": _fmt_num(q.get("turnover_pct"), "%"), "delta": f"量比{_fmt_num(q.get('volume_ratio'))}", "tone": "neutral"},
            {"label": "成交额", "value": _fmt_num((q.get("amount_wan") or 0) / 10000.0, "亿") if q.get("amount_wan") else "--", "delta": "", "tone": "neutral"},
            {"label": "PE / PB", "value": f"{_fmt_num(q.get('pe_ttm'))} / {_fmt_num(q.get('pb'))}", "delta": f"流通{_fmt_num(q.get('circ_mv_yi'), '亿')}", "tone": "neutral"},
        ]
    elif source_key == "tencent_kline":
        bars = raw.get("bars") or []
        card["points"] = [float(b.get("close") or 0) for b in bars[-25:]]
        if bars:
            last = bars[-1]
            card["headline"] = f"{last.get('date')} 收 {_fmt_num(last.get('close'))} ({_fmt_num(last.get('change_pct'), '%', True)})"
    elif source_key == "technicals":
        card["headline"] = f"{raw.get('ma_alignment', '--')} · MACD {raw.get('macd_signal', '--')}"
        card["metrics"] = [
            {"label": "MA5 / MA20", "value": f"{_fmt_num(raw.get('ma5'))} / {_fmt_num(raw.get('ma20'))}", "delta": "", "tone": "neutral"},
            {"label": "RSI14", "value": _fmt_num(raw.get("rsi14")), "delta": f"J={_fmt_num(raw.get('kdj_j'))}", "tone": "neutral"},
            {"label": "5日/20日涨跌", "value": _fmt_num(raw.get("ret_5d_pct"), "%", True), "delta": _fmt_num(raw.get("ret_20d_pct"), "%", True), "tone": _tone_for_signed(raw.get("ret_5d_pct"))},
            {"label": "20日高低", "value": f"{_fmt_num(raw.get('low_20d'))}~{_fmt_num(raw.get('high_20d'))}", "delta": "", "tone": "neutral"},
        ]
    elif source_key == "chip_distribution":
        card["headline"] = str(raw.get("chip_signal") or "")
        card["metrics"] = [
            {"label": "获利盘比例", "value": _fmt_num(raw.get("profit_ratio_pct"), "%"), "delta": "", "tone": "bull" if (raw.get("profit_ratio_pct") or 0) >= 50 else "bear"},
            {"label": "平均成本", "value": _fmt_num(raw.get("avg_cost"), "元"), "delta": f"偏离{_fmt_num(raw.get('price_vs_avg_cost_pct'), '%', True)}", "tone": "neutral"},
            {"label": "90%筹码带", "value": f"{_fmt_num(raw.get('cost_90_low'))}~{_fmt_num(raw.get('cost_90_high'))}", "delta": f"集中{_fmt_num(raw.get('concentration_90_pct'), '%')}", "tone": "neutral"},
        ]
        hist = raw.get("histogram") or []
        card["points"] = [float(h.get("weight") or h.get("ratio") or 0) for h in hist[:24] if isinstance(h, dict)]
    elif source_key == "weekly_structure":
        card["headline"] = f"{raw.get('w_alignment', '--')} · {raw.get('vol_regime', '')}"
        card["metrics"] = [
            {"label": "周自然波幅ATR", "value": f"±{_fmt_num(raw.get('weekly_atr_est_pct'), '%')}", "delta": f"日ATR {_fmt_num(raw.get('atr14_pct'), '%')}", "tone": "neutral"},
            {"label": "周胜率", "value": _fmt_num(raw.get("week_win_rate_pct"), "%"), "delta": f"样本{raw.get('sample_weeks', '--')}周", "tone": "neutral"},
            {"label": "P10 / P90分位", "value": f"{_fmt_num(raw.get('week_ret_p10_pct'), '%')} / {_fmt_num(raw.get('week_ret_p90_pct'), '%', True)}", "delta": "", "tone": "neutral"},
        ]
    elif source_key == "em_fund_flow":
        s = raw.get("summary") or {}
        card["headline"] = f"5日主力 {_fmt_num(s.get('main_net_5d_wan'), '万', True)} · 10日 {_fmt_num(s.get('main_net_10d_wan'), '万', True)}"
        period_bars = raw.get("period_bars") or []
        if period_bars:
            for b in period_bars:
                v = float(b.get("value") or 0)
                card["bars"].append({"label": str(b.get("label") or ""), "value": v, "display": _fmt_num(v, "万", True), "tone": _tone_for_signed(v)})
        else:
            for d in reversed((raw.get("recent_days") or [])[-5:]):
                v = float(d.get("main_net_wan") or 0)
                card["bars"].append({"label": str(d.get("date") or "")[5:], "value": v, "display": _fmt_num(v, "万", True), "tone": _tone_for_signed(v)})
    elif source_key == "em_margin":
        days = raw.get("recent_days") or []
        if days:
            d0 = days[0]
            card["headline"] = f"{d0.get('date')} 融资余额 {_fmt_num(d0.get('rz_balance_yi'), '亿')}"
            for d in days[:5]:
                v = float(d.get("rz_net_buy_wan") or 0)
                card["bars"].append({"label": str(d.get("date") or "")[5:], "value": v, "display": _fmt_num(v, "万", True), "tone": _tone_for_signed(v)})
        else:
            card["headline"] = "该标的暂无两融标的记录"
    elif source_key == "em_dragon_tiger":
        recs = raw.get("recent_45d") or []
        card["headline"] = f"近45日上榜 {len(recs)} 次"
        for r in recs[:5]:
            v = r.get("net_buy_wan")
            card["rows"].append({"col1": r.get("date"), "col2": str(r.get("reason") or "")[:14], "col3": f"净买{_fmt_num(v, '万', True)}", "tone": _tone_for_signed(v)})
    elif source_key == "em_lhb_desks":
        ld = raw.get("latest") or {}
        if ld:
            card["headline"] = f"{ld.get('date')} 机构净额 {_fmt_num(ld.get('inst_net_wan'), '万', True)} · 北向 {_fmt_num(ld.get('north_net_wan'), '万', True)}"
            for b in (ld.get("top_buys") or [])[:3]:
                card["rows"].append({"col1": "买席", "col2": str(b.get("dept") or "")[:14], "col3": _fmt_num(b.get("net_wan"), "万", True), "tone": "bull"})
            for s in (ld.get("top_sells") or [])[:2]:
                card["rows"].append({"col1": "卖席", "col2": str(s.get("dept") or "")[:14], "col3": _fmt_num(s.get("net_wan"), "万", True), "tone": "bear"})
        else:
            card["headline"] = "近期无龙虎榜席位明细"
    elif source_key == "em_block_trades":
        items = raw.get("items") or []
        card["headline"] = f"近期大宗成交 {len(items)} 笔"
        for x in items[:5]:
            p = x.get("premium_pct")
            card["rows"].append({"col1": x.get("date"), "col2": f"{_fmt_num(x.get('price'), '元')} ({_fmt_num(p, '%', True)})", "col3": _fmt_num(x.get("amount_wan"), "万"), "tone": _tone_for_signed(p)})
    elif source_key == "em_holder_num":
        items = raw.get("items") or []
        if items:
            h0 = items[0]
            card["headline"] = f"最新 {h0.get('holder_num')} 户 (较上期 {_fmt_num(h0.get('change_pct'), '%', True)})"
            for x in items[:4]:
                v = float(x.get("change_pct") or 0)
                card["bars"].append({"label": x.get("end_date"), "value": v, "display": f"{x.get('holder_num')}户 ({_fmt_num(v, '%', True)})", "tone": "bull" if v < 0 else "warn"})
    elif source_key == "em_convertible_bond":
        items = raw.get("items") or []
        if items:
            b0 = items[0]
            card["headline"] = f"{b0.get('bond_name')}({b0.get('bond_code')}) 溢价率 {_fmt_num(b0.get('premium_pct'), '%')}"
            card["metrics"] = [
                {"label": "转股价", "value": _fmt_num(b0.get("transfer_price"), "元"), "delta": f"转股价值{_fmt_num(b0.get('transfer_value'))}", "tone": "neutral"},
                {"label": "强赎/回售触发", "value": f"{_fmt_num(b0.get('redeem_trig_price'))} / {_fmt_num(b0.get('resale_trig_price'))}", "delta": f"规模{_fmt_num(b0.get('issue_scale_yi'), '亿')}", "tone": "neutral"},
            ]
        else:
            card["headline"] = "无存续关联可转债"
    elif source_key == "em_stock_info":
        d = raw.get("data") or {}
        card["headline"] = f"行业：{d.get('industry', '--')}"
        card["metrics"] = [
            {"label": "ROE / 毛利率", "value": f"{_fmt_num(d.get('roe_pct'), '%')} / {_fmt_num(d.get('gross_margin_pct'), '%')}", "delta": "", "tone": "neutral"},
            {"label": "营收同比", "value": _fmt_num(d.get("revenue_yoy_pct"), "%", True), "delta": "", "tone": _tone_for_signed(d.get("revenue_yoy_pct"))},
            {"label": "净利同比", "value": _fmt_num(d.get("net_profit_yoy_pct"), "%", True), "delta": "", "tone": _tone_for_signed(d.get("net_profit_yoy_pct"))},
            {"label": "总市值", "value": _fmt_num(d.get("total_mv_yi"), "亿"), "delta": f"PE {_fmt_num(d.get('pe_ttm'))}", "tone": "neutral"},
        ]
    elif source_key == "em_financials":
        ps = raw.get("periods") or []
        if ps:
            p0 = ps[0]
            card["headline"] = f"{p0.get('report_name')} · 净现比 {_fmt_num(p0.get('ocf_to_profit'))}"
            card["metrics"] = [
                {"label": "营收", "value": _fmt_num(p0.get("revenue_yi"), "亿"), "delta": _fmt_num(p0.get("revenue_yoy_pct"), "%", True), "tone": _tone_for_signed(p0.get("revenue_yoy_pct"))},
                {"label": "归母净利", "value": _fmt_num(p0.get("net_profit_yi"), "亿"), "delta": _fmt_num(p0.get("net_profit_yoy_pct"), "%", True), "tone": _tone_for_signed(p0.get("net_profit_yoy_pct"))},
                {"label": "经营现金流", "value": _fmt_num(p0.get("ocf_yi"), "亿"), "delta": _fmt_num(p0.get("ocf_yoy_pct"), "%", True), "tone": _tone_for_signed(p0.get("ocf_yoy_pct"))},
                {"label": "负债率 / ROE", "value": f"{_fmt_num(p0.get('debt_ratio_pct'), '%')} / {_fmt_num(p0.get('roe_pct'), '%')}", "delta": "", "tone": "neutral"},
            ]
    elif source_key == "earnings_forecast":
        items = raw.get("items") or []
        if items:
            f0 = items[0]
            t_str = str(f0.get("predict_type") or f0.get("type") or "")
            card["tone"] = "bull" if any(k in t_str for k in ("预增", "扭亏", "略增", "续盈")) else "warn"
            rep_d = str(f0.get("report_date") or f0.get("report_period") or "")
            card["headline"] = f"{rep_d} [{t_str}]".strip()
            lo_amp = f0.get("change_ratio_low") if f0.get("change_ratio_low") is not None else f0.get("change_min_pct")
            hi_amp = f0.get("change_ratio_high") if f0.get("change_ratio_high") is not None else f0.get("change_max_pct")
            amp_title = (
                f"变动幅度 {_fmt_num(lo_amp, '%')} ~ {_fmt_num(hi_amp, '%')}"
                if (lo_amp is not None or hi_amp is not None)
                else (t_str or "业绩预告")
            )
            card["feed"] = [
                {
                    "time": str(f0.get("notice_date") or ""),
                    "title": amp_title,
                    "summary": str(f0.get("predict_content") or f0.get("reason") or f0.get("summary") or "")[:120],
                }
            ]
        else:
            card["headline"] = "近期无最新业绩预告披露"
    elif source_key == "em_valuation_hist":
        d = raw.get("data") or {}
        for lbl, k in (("PE(TTM)", "pe_ttm"), ("PB(MRQ)", "pb_mrq"), ("PS(TTM)", "ps_ttm")):
            st = d.get(k)
            if isinstance(st, dict):
                rk = st.get("pct_rank")
                card["metrics"].append({"label": lbl, "value": _fmt_num(st.get("current")), "delta": f"{_fmt_num(rk, '%')}分位" if rk is not None else "亏损/无分位", "tone": "bull" if (rk is not None and rk <= 30) else ("warn" if (rk is not None and rk >= 80) else "neutral")})
    elif source_key == "em_peer_compare":
        d = raw.get("data") or {}
        im = d.get("industry_median") or {}
        card["headline"] = f"行业中值 PE {_fmt_num(im.get('pe_ttm'))} / PB {_fmt_num(im.get('pb_mrq'))}"
        for p in (d.get("top_peers") or [])[:4]:
            card["rows"].append({"col1": p.get("name"), "col2": f"PE {_fmt_num(p.get('pe_ttm'))}", "col3": f"PB {_fmt_num(p.get('pb_mrq'))}", "tone": "neutral"})
    elif source_key == "em_main_business":
        items = raw.get("items") or []
        card["headline"] = str(raw.get("report_name") or "主营构成")
        for x in items[:5]:
            card["rows"].append({"col1": str(x.get("name") or "")[:10], "col2": f"{_fmt_num(x.get('income_yi'), '亿')} ({_fmt_num(x.get('ratio_pct'), '%')})", "col3": f"毛利{_fmt_num(x.get('gross_margin_pct'), '%')}", "tone": "neutral"})
    elif source_key == "em_org_consensus":
        c = raw.get("consensus") or {}
        card["headline"] = f"覆盖机构 {c.get('rating_org_num', 0)} 家 (买{c.get('rating_buy_num', 0)}/增{c.get('rating_add_num', 0)})"
        for ep in (c.get("eps_forecast") or [])[:3]:
            card["metrics"].append({"label": "一致EPS", "value": str(ep), "delta": "", "tone": "bull"})
    elif source_key == "em_profit_revision":
        fcs = raw.get("forecasts") or []
        rs = raw.get("rating_summary") or {}
        card["headline"] = f"综合评级 {rs.get('compre_rating', '--')} ({rs.get('org_num', 0)}家)" if rs else "盈利预测修正"
        for fc in fcs[:3]:
            rev = fc.get("eps_revision_pct")
            card["metrics"].append({"label": f"{fc.get('year')}E EPS", "value": _fmt_num(fc.get("eps")), "delta": f"较上月{_fmt_num(rev, '%', True)}" if rev is not None else f"净利{_fmt_num(fc.get('net_profit_yi'), '亿')}", "tone": _tone_for_signed(rev)})
    elif source_key == "em_broker_reports":
        for rep in (raw.get("items") or [])[:6]:
            card["feed"].append({"time": rep.get("date") or "", "title": f"[{rep.get('org')}|{rep.get('rating')}] {rep.get('title')}", "summary": str(rep.get("summary") or "")[:100]})
    elif source_key == "em_core_themes":
        for th in (raw.get("items") or [])[:6]:
            card["feed"].append({"time": "核心题材", "title": str(th.get("board_name") or ""), "summary": str(th.get("reason") or "")[:100]})
    elif source_key == "em_dividend":
        for dv in (raw.get("items") or [])[:5]:
            card["feed"].append({"time": str(dv.get("ex_date") or dv.get("report_date") or ""), "title": str(dv.get("plan") or dv.get("progress") or "分红方案"), "summary": f"进度：{dv.get('progress', '--')}"})
    elif source_key == "em_announcements":
        for a in (raw.get("items") or [])[:7]:
            card["feed"].append({"time": a.get("date") or "", "title": a.get("title") or "", "summary": a.get("category") or "法定公告"})
    elif source_key == "em_stock_news":
        for n in (raw.get("items") or [])[:7]:
            card["feed"].append({"time": n.get("date") or "", "title": n.get("title") or "", "summary": str(n.get("snippet") or "")[:100]})
    elif source_key == "em_survey_qa":
        for qa in (raw.get("items") or [])[:4]:
            aud = str(qa.get("audience") or "").strip()
            org_cnt = qa.get("org_count")
            qa_title = f"调研纪要 ({aud})" if aud else (f"调研纪要 ({org_cnt}家机构)" if org_cnt is not None else "机构调研问答纪要")
            card["feed"].append(
                {
                    "time": str(qa.get("date") or ""),
                    "title": qa_title,
                    "summary": str(qa.get("qa_digest") or qa.get("content") or qa.get("summary") or "")[:120],
                }
            )
    elif source_key == "em_major_events":
        cal = raw.get("earnings_calendar") or {}
        if cal.get("report_name"):
            card["headline"] = f"{cal.get('report_name')} 预约 {cal.get('appoint_date') or cal.get('actual_date') or '--'}"
        for ev in (raw.get("events") or [])[:5]:
            card["feed"].append({"time": ev.get("date") or "", "title": f"[{ev.get('type', '事项')}]", "summary": str(ev.get("content") or "")[:100]})
    elif source_key == "em_top_holders_inst":
        card["headline"] = str(raw.get("report_name") or "十大流通股东")
        for h in (raw.get("top_holders") or [])[:5]:
            card["rows"].append({"col1": f"#{h.get('rank')} {str(h.get('name') or '')[:8]}", "col2": f"{_fmt_num(h.get('ratio_pct'), '%')}", "col3": str(h.get("change") or "不变"), "tone": "bull" if "新进" in str(h.get("change")) or "增" in str(h.get("change")) else "neutral"})
    elif source_key == "em_lockup":
        has_lk = bool(raw.get("has_upcoming_lockup"))
        card["tone"] = "warn" if has_lk else "bull"
        card["headline"] = "⚠️ 未来90天存在限售解禁排期" if has_lk else "✓ 未来90天暂无限售解禁排期"
        for u in (raw.get("upcoming_90d") or [])[:4]:
            card["feed"].append({"time": u.get("free_date") or "", "title": f"解禁 {_fmt_num(u.get('free_shares_wan'), '万股')} (占总股本 {_fmt_num(u.get('free_ratio_pct'), '%')})", "summary": str(u.get("share_type") or "")})
    elif source_key == "em_pledge":
        pl = raw.get("latest") or {}
        ratio = float(pl.get("pledge_ratio_pct") or 0.0)
        deal_cnt = pl.get("pledge_deal_num") if pl.get("pledge_deal_num") is not None else pl.get("pledge_count", 0)
        card["tone"] = "warn" if ratio >= 25.0 else "neutral"
        card["headline"] = f"最新质押比例 {_fmt_num(ratio, '%')} ({pl.get('date', '--')})" if pl else "无股权质押记录"
        if pl:
            sh_wan = pl.get("pledge_shares_wan")
            second_metric = (
                {"label": "质押股数", "value": _fmt_num(sh_wan, "万股"), "delta": "", "tone": "neutral"}
                if sh_wan is not None
                else {"label": "质押笔数", "value": f"{deal_cnt or 0}笔", "delta": str(pl.get("industry") or ""), "tone": "neutral"}
            )
            card["metrics"] = [
                {"label": "质押比例", "value": _fmt_num(ratio, "%"), "delta": f"{deal_cnt or 0}笔", "tone": card["tone"]},
                second_metric,
            ]
    elif source_key == "em_major_holder_plan":
        plans = [x for x in (raw.get("items") or []) if x.get("is_recent_1y")]
        card["tone"] = "warn" if any("减" in str(x.get("direction")) for x in plans) else "neutral"
        card["headline"] = f"近一年重要股东增减持计划 {len(plans)} 项" if plans else "✓ 近一年无5%以上股东增减持计划"
        for x in plans[:4]:
            card["feed"].append({"time": x.get("notice_date") or "", "title": f"{x.get('holder')} {x.get('direction')}", "summary": f"规模 {_fmt_num(x.get('change_shares_wan'), '万股')} (占总股本 {_fmt_num(x.get('change_ratio_pct'), '%')})"})
    elif source_key == "em_insider_trades":
        items = raw.get("items") or []
        card["headline"] = f"近期董监高内部交易 {len(items)} 笔" if items else "近期无董监高增减持记录"
        for x in items[:4]:
            if x.get("change_shares_wan") is not None:
                chg_w = float(x.get("change_shares_wan") or 0.0)
                disp_q = f"{'增' if chg_w > 0 else '减'}{abs(chg_w):.2f}万股"
                tone_q = _tone_for_signed(chg_w)
            else:
                chg = float(x.get("change_shares") or 0)
                disp_q = f"{'增' if chg > 0 else '减'}{abs(int(chg))}股"
                tone_q = _tone_for_signed(chg)
            card["rows"].append({"col1": x.get("date"), "col2": str(x.get("person") or x.get("executive") or "")[:8], "col3": disp_q, "tone": tone_q})
    elif source_key == "em_balance_sheet":
        bl = raw.get("latest") or {}
        gw = float(bl.get("goodwill_to_equity_pct") or 0)
        ar = float(bl.get("ar_yoy_pct") or 0)
        card["tone"] = "warn" if (gw >= 20 or ar >= 50) else "neutral"
        card["headline"] = f"截至 {bl.get('report_date', '--')} 净资产 {_fmt_num(bl.get('total_equity_yi'), '亿')}"
        card["metrics"] = [
            {"label": "货币资金", "value": _fmt_num(bl.get("cash_yi"), "亿"), "delta": _fmt_num(bl.get("cash_yoy_pct"), "%", True), "tone": "neutral"},
            {"label": "应收账款", "value": _fmt_num(bl.get("ar_yi"), "亿"), "delta": _fmt_num(bl.get("ar_yoy_pct"), "%", True), "tone": "warn" if ar >= 50 else "neutral"},
            {"label": "存货", "value": _fmt_num(bl.get("inventory_yi"), "亿"), "delta": _fmt_num(bl.get("inventory_yoy_pct"), "%", True), "tone": "neutral"},
            {"label": "商誉占净资产", "value": _fmt_num(bl.get("goodwill_to_equity_pct"), "%"), "delta": _fmt_num(bl.get("goodwill_yi"), "亿"), "tone": "warn" if gw >= 20 else "neutral"},
        ]

    return card


# ==============================================================================
# 5. Spatial Anchored Widget Persistence (`xr_spatial_widgets`)
# ==============================================================================

def _list_spatial_widgets(db: Database) -> list[dict[str, Any]]:
    with db.connect() as conn:
        rows = conn.execute("SELECT * FROM xr_spatial_widgets ORDER BY id ASC").fetchall()
    out = []
    for r in rows:
        d = dict(r)
        spec = WIDGET_CATALOG_BY_KEY.get(d["source_key"], {})
        d["title"] = spec.get("title", d["source_key"])
        d["scope"] = spec.get("scope", "STOCK")
        d["template"] = spec.get("template", "METRIC_TICKER")
        out.append(d)
    return out


def _create_spatial_widget(db: Database, payload: dict[str, Any]) -> dict[str, Any]:
    source_key = str(payload.get("source_key") or "").strip()
    spec = WIDGET_CATALOG_BY_KEY.get(source_key)
    if not spec:
        raise ValueError(f"不支持的数据源: {source_key}")

    bind_mode = str(payload.get("bind_mode") or ("GLOBAL" if spec["scope"] == "MARKET" else "FOLLOW_FOCUS")).upper()
    if spec["scope"] == "MARKET":
        bind_mode = "GLOBAL"
        pinned_symbol = ""
    else:
        if bind_mode not in {"FOLLOW_FOCUS", "PINNED"}:
            bind_mode = "FOLLOW_FOCUS"
        pinned_symbol = normalize_a_share_symbol(payload["pinned_symbol"]).code if (bind_mode == "PINNED" and payload.get("pinned_symbol")) else ""
        if bind_mode == "PINNED" and not pinned_symbol:
            raise ValueError("锁定个股模式必须指定股票代码")

    ts = now_iso()
    with db.connect() as conn:
        cnt = int(conn.execute("SELECT COUNT(*) AS c FROM xr_spatial_widgets").fetchone()["c"])
        if cnt >= MAX_SPATIAL_WIDGETS:
            raise ValueError(f"同屏空间锚定小组件上限为 {MAX_SPATIAL_WIDGETS} 个，请先移除不再使用的组件")
        # Offset default spawn position slightly per widget index so new widgets never overlap at exact (0,0,0)
        slot_offset_x = ((cnt % 4) - 1.5) * 0.42
        slot_offset_y = 1.45 - (cnt // 4) * 0.34
        pos_x = float(payload.get("pos_x", round(slot_offset_x, 3)))
        pos_y = float(payload.get("pos_y", round(slot_offset_y, 3)))
        pos_z = float(payload.get("pos_z", -1.55))
        cur = conn.execute(
            """
            INSERT INTO xr_spatial_widgets (
                anchor_uuid, source_key, bind_mode, pinned_symbol,
                pos_x, pos_y, pos_z, rot_pitch, rot_yaw, rot_roll, scale,
                created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                str(payload.get("anchor_uuid") or "").strip(),
                source_key,
                bind_mode,
                pinned_symbol,
                pos_x,
                pos_y,
                pos_z,
                float(payload.get("rot_pitch", 0.0)),
                float(payload.get("rot_yaw", 0.0)),
                float(payload.get("rot_roll", 0.0)),
                float(payload.get("scale", 1.0)),
                ts,
                ts,
            ),
        )
        wid = int(cur.lastrowid)
    return next(w for w in _list_spatial_widgets(db) if w["id"] == wid)


def _update_spatial_widget_pose(db: Database, payload: dict[str, Any]) -> dict[str, Any]:
    wid = int(payload["id"])
    ts = now_iso()
    with db.connect() as conn:
        row = conn.execute("SELECT * FROM xr_spatial_widgets WHERE id = ?", (wid,)).fetchone()
        if not row:
            raise ValueError(f"空间小组件 #{wid} 不存在")
        conn.execute(
            """
            UPDATE xr_spatial_widgets
            SET anchor_uuid = ?,
                pos_x = ?, pos_y = ?, pos_z = ?,
                rot_pitch = ?, rot_yaw = ?, rot_roll = ?,
                scale = ?, updated_at = ?
            WHERE id = ?
            """,
            (
                str(payload.get("anchor_uuid", row["anchor_uuid"]) or ""),
                float(payload.get("pos_x", row["pos_x"])),
                float(payload.get("pos_y", row["pos_y"])),
                float(payload.get("pos_z", row["pos_z"])),
                float(payload.get("rot_pitch", row["rot_pitch"])),
                float(payload.get("rot_yaw", row["rot_yaw"])),
                float(payload.get("rot_roll", row["rot_roll"])),
                float(payload.get("scale", row["scale"])),
                ts,
                wid,
            ),
        )
    return next(w for w in _list_spatial_widgets(db) if w["id"] == wid)


async def _fetch_widgets_batch(db: Database, focus_symbol: str = "", force_fresh: bool = False) -> dict[str, Any]:
    widgets = _list_spatial_widgets(db)
    if not widgets:
        return {"items": [], "as_of": now_iso()}

    async def _one(w: dict[str, Any]) -> dict[str, Any]:
        target_sym = ""
        if w["scope"] == "STOCK":
            target_sym = w["pinned_symbol"] if w["bind_mode"] == "PINNED" else focus_symbol
        raw, code, s_name = await _fetch_raw_source(db, w["source_key"], symbol=target_sym, use_cache=not force_fresh)
        card = _normalize_widget_card(w["source_key"], raw, symbol=code, stock_name=s_name)
        return {**w, "card": card}

    hydrated = await asyncio.gather(*(_one(w) for w in widgets))
    return {"items": list(hydrated), "as_of": now_iso()}


# ==============================================================================
# 6. Unified JSON RPC Entrypoint for Kotlin / Chaquopy (`call_json`)
# ==============================================================================

def _dispatch(action: str, payload: dict[str, Any], progress_cb: Callable[[str], Any] | None = None) -> dict[str, Any]:
    if action == "init_runtime":
        db = _RUNTIME.init_db(
            app_data_dir=payload.get("app_data_dir"),
            db_path=payload.get("db_path"),
            seed_defaults=bool(payload.get("seed_defaults", True)),
            enable_live_quotes=bool(payload.get("enable_live_quotes", True)),
        )
        settings = db.get_all_settings()
        return {
            "db_path": str(db.db_path),
            "compute_mode": settings.get("compute_mode", "byok"),
            "cloud_logged_in": bool((settings.get("cloud_auth_token") or "").strip()),
            "cloud_user_email": settings.get("cloud_user_email", ""),
            "cloud_balance_credits": int(settings.get("cloud_balance_credits") or 0),
            "widget_catalog_count": len(WIDGET_SOURCE_CATALOG),
        }

    db = _RUNTIME.require_db()

    if action == "list_watchlist":
        return _list_watchlist_sync(db, refresh_quotes=bool(payload.get("refresh_quotes", True)))

    if action == "search_stocks":
        q = str(payload.get("query") or "").strip()
        items = search_a_share_stocks(q, limit=int(payload.get("limit", 12))) if (q and _RUNTIME.enable_live_quotes) else []
        return {"items": items}

    if action == "add_watchlist":
        norm = normalize_a_share_symbol(str(payload["symbol"]))
        stock_name = str(payload.get("name") or "").strip()
        if not stock_name and _RUNTIME.enable_live_quotes:
            q = fetch_tencent_quotes([norm.tx_code]).get(norm.code)
            if q and q.get("name"):
                stock_name = str(q["name"])
        ts = now_iso()
        init_shares = float(payload.get("initial_shares") or 0)
        init_cost = float(payload.get("initial_cost") or 0)
        with db.connect() as conn:
            exists = conn.execute("SELECT id FROM watchlist WHERE symbol = ?", (norm.code,)).fetchone()
            if not exists:
                mx = int(conn.execute("SELECT COALESCE(MAX(sort_order), 0) AS mx FROM watchlist").fetchone()["mx"])
                conn.execute(
                    """
                    INSERT INTO watchlist (symbol, name, market, industry, note, sort_order, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (norm.code, stock_name or norm.code, norm.market, str(payload.get("industry") or ""), str(payload.get("note") or ""), mx + 1, ts, ts),
                )
                if init_shares > 0:
                    d_str = str(payload.get("initial_date") or "").strip() or date.today().isoformat()
                    conn.execute(
                        """
                        INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                        VALUES (?, 'INIT', ?, ?, ?, ?, 0, '空间端期初建仓', ?)
                        """,
                        (norm.code, d_str, init_shares, init_cost, round(init_shares * init_cost, 4), ts),
                    )
        push_local_portfolio_to_cloud_sync(db, transport=getattr(_RUNTIME, "cloud_http_transport", None))
        return {"symbol": norm.code, "name": stock_name or norm.code, "market": norm.market}

    if action == "remove_watchlist":
        norm = normalize_a_share_symbol(str(payload["symbol"]))
        del_debates = bool(payload.get("delete_debates"))
        delib_tombstones = collect_symbol_deliberation_tombstones(db, norm.code) if del_debates else []
        with db.connect() as conn:
            conn.execute("DELETE FROM watchlist WHERE symbol = ?", (norm.code,))
            if payload.get("delete_trades"):
                conn.execute("DELETE FROM trades WHERE symbol = ?", (norm.code,))
            if del_debates:
                conn.execute("DELETE FROM predictions WHERE symbol = ?", (norm.code,))
                conn.execute("DELETE FROM debate_runs WHERE symbol = ?", (norm.code,))
                conn.execute("DELETE FROM stock_memories WHERE symbol = ?", (norm.code,))
        push_local_portfolio_to_cloud_sync(db, transport=getattr(_RUNTIME, "cloud_http_transport", None))
        if delib_tombstones:
            push_local_deliberations_to_cloud_sync(
                db,
                upserts_override=[],
                deletes=delib_tombstones,
                transport=getattr(_RUNTIME, "cloud_http_transport", None),
            )
        return {"deleted": norm.code}

    if action == "clear_watchlist":
        with db.connect() as conn:
            deleted_count = conn.execute("DELETE FROM watchlist").rowcount
            if payload.get("delete_trades"):
                conn.execute("DELETE FROM trades")
        push_local_portfolio_to_cloud_sync(db, transport=getattr(_RUNTIME, "cloud_http_transport", None))
        return {"ok": True, "deleted_count": int(deleted_count or 0)}

    if action == "reorder_watchlist":
        raw_syms = list(payload.get("symbols") or [])
        ordered: list[str] = []
        seen: set[str] = set()
        for s in raw_syms:
            try:
                code = normalize_a_share_symbol(str(s)).code
            except ValueError:
                continue
            if code not in seen:
                seen.add(code)
                ordered.append(code)
        ts = now_iso()
        with db.connect() as conn:
            all_rows = conn.execute("SELECT symbol FROM watchlist ORDER BY sort_order ASC, id ASC").fetchall()
            existing = [r["symbol"] for r in all_rows]
            existing_set = set(existing)
            final_order = [c for c in ordered if c in existing_set] + [c for c in existing if c not in seen]
            for idx, code in enumerate(final_order, start=1):
                conn.execute(
                    "UPDATE watchlist SET sort_order = ?, updated_at = ? WHERE symbol = ?",
                    (idx, ts, code),
                )
        push_local_portfolio_to_cloud_sync(db, transport=getattr(_RUNTIME, "cloud_http_transport", None))
        return {"ok": True, "order": final_order}

    if action == "get_multi_stock_panels":
        syms = list(payload.get("symbols") or [])[:12]
        period = str(payload.get("period") or "day")
        adjust = str(payload.get("adjust") or "qfq")
        fresh = bool(payload.get("fresh", False))
        default_counts = (
            {"day": 1200, "week": 500, "month": 240}
            if len(syms) <= 1
            else {"day": 260, "week": 180, "month": 120}
        )
        raw_count = payload.get("count")
        count = int(raw_count) if raw_count is not None else default_counts.get(period, 120)
        # Keep uniform 30-day intraday cache horizon across single & multi-stock views (same 2 HTTP calls, 100% cache hit!)
        intra_days = 30
        skip_benchmarks = bool(payload.get("skip_benchmarks", False))

        async def _fetch_top_benchmarks() -> list[dict[str, Any]]:
            if not _RUNTIME.enable_live_quotes or skip_benchmarks:
                return []
            if not fresh:
                cached_b = _xr_mem_get("benchmarks:top8")
                if isinstance(cached_b, list) and cached_b:
                    return cached_b
            # 1:1 parity with desktop `/api/market/indices` (CN + US + HK)
            idx_defs = [
                ("sh000001", "000001", "上证", "CN"),
                ("sh000300", "000300", "沪深300", "CN"),
                ("sz399001", "399001", "深成指", "CN"),
                ("sz399006", "399006", "创业板", "CN"),
                ("usDJI", "DJI", "道指", "US"),
                ("usIXIC", "IXIC", "纳指", "US"),
                ("hkHSI", "HSI", "恒生", "HK"),
                ("hkHSTECH", "HSTECH", "恒生科技", "HK"),
            ]
            try:
                q_map = await asyncio.to_thread(fetch_tencent_quotes, [x[0] for x in idx_defs], 5.0)
            except Exception:
                return []
            out: list[dict[str, Any]] = []
            for tx_c, bare_c, short_nm, region in idx_defs:
                q = q_map.get(tx_c) or q_map.get(bare_c)
                if q:
                    out.append(
                        {
                            "code": tx_c,
                            "name": short_nm,
                            "region": region,
                            "price": q.get("price"),
                            "change": q.get("change"),
                            "change_pct": q.get("change_pct"),
                        }
                    )
            if out:
                _xr_mem_set("benchmarks:top8", out, ttl_sec=15.0)
            return out

        async def _batch() -> dict[str, Any]:
            panels_res, benches = await asyncio.gather(
                asyncio.gather(
                    *(
                        _build_single_market_panel(
                            db,
                            s,
                            period=period,
                            adjust=adjust,
                            count=count,
                            intraday_days=intra_days,
                            fresh=fresh,
                        )
                        for s in syms
                    )
                ),
                _fetch_top_benchmarks(),
            )
            return {"panels": list(panels_res), "benchmarks": benches, "as_of": now_iso()}

        return _RUNTIME.run_async(_batch())

    if action == "get_stock_news_feed":
        syms = list(payload.get("symbols") or [])
        include_cls = bool(payload.get("include_telegraph", True))
        return _RUNTIME.run_async(_fetch_news_window_feed(db, syms, include_telegraph=include_cls))

    if action == "get_near_stage_cards":
        if payload.get("purge_failed"):
            with db.connect() as conn:
                conn.execute("DELETE FROM debate_runs WHERE status = 'FAILED'")
        if _RUNTIME.enable_live_quotes or getattr(_RUNTIME, "cloud_http_transport", None) is not None:
            pull_cloud_deliberations_if_updated_sync(
                db,
                min_interval_sec=2.5,
                transport=getattr(_RUNTIME, "cloud_http_transport", None),
            )
        pred_id = int(payload["prediction_id"]) if payload.get("prediction_id") else None
        return _build_near_stage_cards(db, str(payload["symbol"]), prediction_id=pred_id)

    if action == "record_trade":
        norm = normalize_a_share_symbol(str(payload["symbol"]))
        t_type = str(payload["trade_type"]).upper()
        t_date = str(payload.get("trade_date") or "").strip() or date.today().isoformat()
        shares = float(payload.get("shares") or 0.0)
        price = float(payload.get("price") or 0.0)
        settings = db.get_all_settings()
        fee_cfg = _get_fee_config(settings)
        if t_type == "DIVIDEND":
            amount = float(payload.get("amount") or price)
            fee = float(payload.get("fee") or 0.0)
            shares, price = 0.0, 0.0
        elif t_type == "BONUS":
            amount, price, fee = 0.0, 0.0, 0.0
        else:
            amount = round(float(payload["amount"]) if payload.get("amount") is not None else shares * price, 4)
            fee = float(payload["fee"]) if payload.get("fee") is not None else estimate_a_share_fee(t_type, amount, fee_cfg)

        ts = now_iso()
        with db.connect() as conn:
            existing = [
                dict(r)
                for r in conn.execute("SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date ASC, id ASC", (norm.code,)).fetchall()
            ]
            candidate = sorted(
                existing + [{"id": 10**9, "trade_type": t_type, "trade_date": t_date, "shares": shares, "price": price, "amount": amount, "fee": fee}],
                key=lambda x: (x["trade_date"], x["id"]),
            )
            compute_position(norm.code, candidate)
            cur = conn.execute(
                """
                INSERT INTO trades (symbol, trade_type, trade_date, shares, price, amount, fee, note, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (norm.code, t_type, t_date, shares, price, amount, fee, str(payload.get("note") or "").strip(), ts),
            )
            trade_id = int(cur.lastrowid)
        push_local_portfolio_to_cloud_sync(db, transport=getattr(_RUNTIME, "cloud_http_transport", None))
        return {"trade_id": trade_id, "position": compute_t1_position_snapshot(db, norm.code, price or None)}

    if action == "list_trades":
        norm = normalize_a_share_symbol(str(payload["symbol"]))
        with db.connect() as conn:
            rows = [
                dict(r)
                for r in conn.execute("SELECT * FROM trades WHERE symbol = ? ORDER BY trade_date DESC, id DESC", (norm.code,)).fetchall()
            ]
        return {"symbol": norm.code, "trades": rows, "position": compute_t1_position_snapshot(db, norm.code, None)}

    if action == "delete_trade":
        tid = int(payload["trade_id"])
        with db.connect() as conn:
            row = conn.execute("SELECT symbol FROM trades WHERE id = ?", (tid,)).fetchone()
            if not row:
                raise ValueError("交易记录不存在")
            sym = row["symbol"]
            rem = [dict(r) for r in conn.execute("SELECT * FROM trades WHERE symbol = ? AND id != ? ORDER BY trade_date ASC, id ASC", (sym, tid)).fetchall()]
            compute_position(sym, rem)
            conn.execute("DELETE FROM trades WHERE id = ?", (tid,))
        push_local_portfolio_to_cloud_sync(db, transport=getattr(_RUNTIME, "cloud_http_transport", None))
        return {"deleted_id": tid, "position": compute_t1_position_snapshot(db, sym, None)}

    if action == "start_debate":
        symbol = str(payload["symbol"])
        custom_focus = str(payload.get("custom_focus") or "")
        week_label = str(payload.get("week_label") or "")
        blocking = bool(payload.get("blocking", False))
        run_id = create_debate_run(db, symbol, custom_focus=custom_focus)

        async def _on_prog(step: str, message: str, data: dict[str, Any] | None) -> None:
            pct, label = append_debate_run_log(db, run_id, step, message)
            if progress_cb is not None:
                try:
                    progress_cb(
                        json.dumps(
                            {"run_id": run_id, "step": step, "label": label, "pct": pct, "message": message, "data": data},
                            ensure_ascii=False,
                        )
                    )
                except Exception:
                    pass

        async def _worker() -> dict[str, Any]:
            try:
                rec = await run_weekly_debate(
                    db=db,
                    symbol=symbol,
                    custom_focus=custom_focus,
                    week_label=week_label,
                    on_progress=_on_prog,
                )
                pred_id = int(rec["id"]) if isinstance(rec, dict) and rec.get("id") else None
                finish_debate_run(db, run_id, status="COMPLETED", prediction_id=pred_id)
                xr_hdrs, _ = _detect_xr_client_headers()
                await push_local_deliberations_to_cloud_async(
                    db,
                    symbol=symbol,
                    extra_headers=xr_hdrs,
                    transport=getattr(_RUNTIME, "cloud_http_transport", None),
                )
                return {"run_id": run_id, "status": "COMPLETED", "prediction_id": pred_id}
            except Exception as exc:
                err_msg = f"{type(exc).__name__}: {exc}"
                finish_debate_run(db, run_id, status="FAILED", error_message=err_msg, error_traceback=traceback.format_exc())
                if blocking:
                    raise
                return {"run_id": run_id, "status": "FAILED", "error": err_msg}
            finally:
                _RUNTIME._active_debates.pop(run_id, None)

        if blocking:
            return _RUNTIME.run_async(_worker(), timeout=420.0)
        loop = _RUNTIME.ensure_loop()
        fut = asyncio.run_coroutine_threadsafe(_worker(), loop)
        _RUNTIME._active_debates[run_id] = fut
        return {"run_id": run_id, "status": "RUNNING"}

    if action == "get_debate_status":
        rid = int(payload["run_id"])
        return {"run": get_debate_run(db, rid)}

    if action == "dismiss_debate_run":
        rid = int(payload["run_id"])
        with db.connect() as conn:
            conn.execute("DELETE FROM debate_runs WHERE id = ? AND status != 'RUNNING'", (rid,))
        return {"deleted_id": rid}

    if action == "clear_failed_debate_runs":
        raw_sym = str(payload.get("symbol") or "").strip()
        with db.connect() as conn:
            if raw_sym:
                norm_sym = normalize_a_share_symbol(raw_sym).code
                cur = conn.execute("DELETE FROM debate_runs WHERE symbol = ? AND status = 'FAILED'", (norm_sym,))
            else:
                cur = conn.execute("DELETE FROM debate_runs WHERE status = 'FAILED'")
            deleted = int(cur.rowcount or 0)
        return {"deleted_count": deleted}

    if action == "delete_prediction":
        from src.debate.engine import extract_iso_week_key

        pid = int(payload["prediction_id"])
        tombstones = collect_prediction_delete_tombstones(db, pid)
        with db.connect() as conn:
            row = conn.execute(
                "SELECT id, symbol, parent_id, week_label FROM predictions WHERE id = ?",
                (pid,),
            ).fetchone()
            if not row:
                return {"deleted_id": pid}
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
                (row["symbol"], pid, root_id, root_id, f"{iso_wk}%"),
            ).fetchall()

            if survivors:
                new_anchor_id = int(survivors[-1]["id"])
                conn.execute(
                    "UPDATE weekly_reviews SET prediction_id = ? WHERE prediction_id = ?",
                    (new_anchor_id, pid),
                )
            else:
                rv_ids = [
                    int(r["id"])
                    for r in conn.execute(
                        "SELECT id FROM weekly_reviews WHERE prediction_id = ?",
                        (pid,),
                    ).fetchall()
                ]
                if rv_ids:
                    ph = ",".join("?" for _ in rv_ids)
                    conn.execute(f"DELETE FROM stock_memories WHERE source_review_id IN ({ph})", rv_ids)
                    conn.execute(f"DELETE FROM weekly_reviews WHERE id IN ({ph})", rv_ids)

            conn.execute("DELETE FROM midweek_checks WHERE prediction_id = ?", (pid,))
            conn.execute(
                "UPDATE midweek_checks SET revised_prediction_id = NULL WHERE revised_prediction_id = ?",
                (pid,),
            )
            conn.execute(
                "UPDATE debate_runs SET prediction_id = NULL WHERE prediction_id = ?",
                (pid,),
            )

            children = conn.execute(
                "SELECT id FROM predictions WHERE parent_id = ? ORDER BY version ASC, id ASC",
                (pid,),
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

            conn.execute("DELETE FROM predictions WHERE id = ?", (pid,))
        surviving_upserts = export_local_deliberation_upserts(
            db,
            symbol=target_sym,
            include_global_memories=False,
        )
        push_local_deliberations_to_cloud_sync(
            db,
            upserts_override=surviving_upserts,
            deletes=tombstones,
            transport=getattr(_RUNTIME, "cloud_http_transport", None),
        )
        return {"deleted_id": pid}

    if action == "run_midweek_check":
        pid = int(payload["prediction_id"])
        note = str(payload.get("user_note") or "")
        res = _RUNTIME.run_async(run_midweek_light_check(db=db, prediction_id=pid, user_note=note), timeout=210.0)
        push_local_deliberations_to_cloud_sync(
            db,
            prediction_id=pid,
            transport=getattr(_RUNTIME, "cloud_http_transport", None),
        )
        return {"check": res}

    if action == "run_midweek_revise":
        pid = int(payload["prediction_id"])
        note = str(payload.get("user_note") or "")
        cid = int(payload["check_id"]) if payload.get("check_id") else None
        res = _RUNTIME.run_async(run_midweek_revision(db=db, prediction_id=pid, user_note=note, check_id=cid), timeout=240.0)
        push_local_deliberations_to_cloud_sync(
            db,
            prediction_id=pid,
            transport=getattr(_RUNTIME, "cloud_http_transport", None),
        )
        return {"prediction": res}

    if action == "run_weekend_review":
        pid = int(payload["prediction_id"])
        override = payload.get("actual_override")
        res = _RUNTIME.run_async(run_weekly_review(db=db, prediction_id=pid, actual_override=override), timeout=240.0)
        push_local_deliberations_to_cloud_sync(
            db,
            prediction_id=pid,
            transport=getattr(_RUNTIME, "cloud_http_transport", None),
        )
        return {"review": res}

    if action == "get_settings":
        raw_s = db.get_all_settings()
        return {
            "settings": sanitize_settings_for_client(raw_s),
            "providers": PROVIDER_CATALOG,
            "unrecommended_warning": UNRECOMMENDED_MODELS_WARNING,
            "cloud": {
                "logged_in": bool((raw_s.get("cloud_auth_token") or "").strip()),
                "email": raw_s.get("cloud_user_email") or "",
                "balance_credits": int(raw_s.get("cloud_balance_credits") or 0),
                "base_url": raw_s.get("cloud_base_url") or DEFAULT_SETTINGS["cloud_base_url"],
            },
        }

    if action == "update_settings":
        vals = payload.get("values") or {}
        clean_updates: dict[str, str] = {}
        for k, v in vals.items():
            if k not in DEFAULT_SETTINGS:
                continue
            s_val = str(v if v is not None else "").strip()
            if k in SECRET_SETTING_KEYS and "****" in s_val:
                continue
            clean_updates[k] = s_val
        updated = db.update_settings(clean_updates)
        return {
            "settings": sanitize_settings_for_client(updated),
            "providers": PROVIDER_CATALOG,
            "unrecommended_warning": UNRECOMMENDED_MODELS_WARNING,
        }

    if action == "verify_and_save_settings":
        vals = payload.get("values") or {}
        do_verify = bool(payload.get("verify", True))
        target_provider_id = str(payload.get("verify_provider_id") or "").strip().lower()
        scoped_pid = target_provider_id if target_provider_id in PROVIDER_BY_ID else ""
        clean_updates_v: dict[str, str] = {}
        for k, v in vals.items():
            if k not in DEFAULT_SETTINGS:
                continue
            s_val = str(v if v is not None else "").strip()
            if k in SECRET_SETTING_KEYS and "****" in s_val:
                continue
            clean_updates_v[k] = s_val

        candidate = dict(db.get_all_settings())
        candidate.update(clean_updates_v)

        async def _verify_candidate() -> dict[str, Any]:
            eff_settings = dict(candidate)
            if scoped_pid:
                p_spec = PROVIDER_BY_ID[scoped_pid]
                eff_settings["compute_mode"] = "byok"
                eff_settings["reasoning_provider"] = scoped_pid
                eff_settings["cleaning_provider"] = scoped_pid
                eff_settings["search_provider"] = str(p_spec.get("search_provider_id") or "native_search")

            r_cli, c_cli, s_cli = build_clients_from_settings(eff_settings)
            stress_cli: Any = None
            stress_pid = ""
            is_hetero = False
            if not scoped_pid:
                stress_cli, stress_pid, is_hetero = build_stress_tester_client_from_settings(eff_settings, r_cli)

            async def _ping_llm(cli: Any, role_label: str) -> dict[str, Any]:
                p_lbl = getattr(cli, "provider_label", role_label)
                lbl = f"{role_label} ({p_lbl})" if p_lbl and p_lbl not in role_label else role_label
                if not getattr(cli, "api_key", ""):
                    return {"ok": False, "label": lbl, "message": f"未配置 {p_lbl} API Key"}
                probe_err = await _probe_llm_endpoint(cli)
                if probe_err:
                    return {"ok": False, "label": lbl, "model": getattr(cli, "model", ""), "message": probe_err}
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
                    elif "(401)" in msg or "(403)" in msg or "API_KEY_INVALID" in msg:
                        msg = f"API Key 无效或无权限，请检查 Key 是否完整正确（建议用「粘贴」而非手动输入）。原始信息：{msg[:200]}"
                    elif "(402)" in msg or "Insufficient Balance" in msg:
                        msg = f"账户余额不足 (402)，请到服务商后台充值。原始信息：{msg[:200]}"
                    elif "(404)" in msg:
                        msg = f"模型（{m_name}）不存在或当前 Key 无权使用，请换一个模型。原始信息：{msg[:200]}"
                    elif "网络/超时" in msg or "Timeout" in msg or "timed out" in msg.lower():
                        msg = f"请求超时：网络不稳定或代理节点较慢，请稍后重试。原始信息：{msg[:200]}"
                    return {"ok": False, "label": lbl, "model": m_name, "message": msg}

            async def _chk_r() -> dict[str, Any]:
                lbl = f"{PROVIDER_BY_ID.get(scoped_pid, {}).get('name', '模型')} 模型连接" if scoped_pid else "主推理模型"
                return await _ping_llm(r_cli, lbl)

            async def _chk_c() -> dict[str, Any]:
                if scoped_pid:
                    return {"ok": True, "skipped": True, "model": getattr(c_cli, "model", ""), "message": "单模型统一驱动"}
                same_channel = (
                    getattr(c_cli, "api_key", "") == getattr(r_cli, "api_key", "")
                    and getattr(c_cli, "model", "") == getattr(r_cli, "model", "")
                    and getattr(c_cli, "base_url", "") == getattr(r_cli, "base_url", "")
                )
                if same_channel and getattr(r_cli, "api_key", ""):
                    return {"ok": True, "skipped": True, "model": getattr(c_cli, "model", ""), "message": "与主模型共用同一通道"}
                return await _ping_llm(c_cli, "辅助清洗模型")

            async def _chk_s() -> dict[str, Any]:
                if isinstance(s_cli, GeminiSearchClient):
                    s_lbl = getattr(s_cli, "search_label", "联网检索")
                    if not s_cli.api_key:
                        return {"ok": False, "label": "原生联网检索", "model": s_cli.model, "message": f"未配置 {s_lbl} API Key"}
                    if not getattr(s_cli.client, "enable_search", True):
                        return {"ok": True, "label": "原生联网检索", "skipped": True, "model": s_cli.model, "message": "已关闭联网检索（已跳过）"}
                    probe_err = await _probe_llm_endpoint(s_cli.client)
                    if probe_err:
                        return {"ok": False, "label": "原生联网检索", "model": s_cli.model, "message": probe_err}
                    t0 = time.perf_counter()
                    res = await s_cli.ping(timeout=45.0)
                    res["label"] = "原生联网检索"
                    res["latency_ms"] = int((time.perf_counter() - t0) * 1000)
                    return res
                if not getattr(s_cli, "enabled", False):
                    return {"ok": True, "label": "原生联网检索", "skipped": True, "message": "未配置（已跳过）"}
                t0 = time.perf_counter()
                items = await s_cli.search("A股 上证指数", count=1)
                return {
                    "ok": len(items) > 0,
                    "label": "原生联网检索",
                    "latency_ms": int((time.perf_counter() - t0) * 1000),
                    "message": "连接正常" if items else "未返回搜索结果，请检查搜索 API Key 是否有效",
                }

            tasks: list[Any] = [_chk_r(), _chk_c(), _chk_s()]
            if is_hetero and stress_cli is not None:
                tasks.append(_ping_llm(stress_cli, f"压力测试模型 ({PROVIDER_BY_ID.get(stress_pid, {}).get('name', stress_pid)})"))
            gathered = await asyncio.gather(*tasks)
            out_res: dict[str, Any] = {
                "gemini": gathered[0],
                "deepseek": gathered[1],
                "bocha": gathered[2],
            }
            if len(gathered) > 3:
                out_res["stress_tester"] = gathered[3]
            return out_res

        should_run_verify = do_verify and (
            bool(scoped_pid) or (candidate.get("compute_mode") or "byok").strip().lower() != "cloud"
        )
        if should_run_verify:
            results = _RUNTIME.run_async(_verify_candidate(), timeout=65.0)
            check_keys = ["gemini", "deepseek", "bocha"]
            if "stress_tester" in results:
                check_keys.append("stress_tester")
            all_ok = all(bool((results.get(k) or {}).get("ok")) for k in check_keys)
            if not all_ok:
                return {"ok": False, "saved": False, "results": results}
        else:
            results = {}

        updated = db.update_settings(clean_updates_v)
        return {
            "ok": True,
            "saved": True,
            "settings": sanitize_settings_for_client(updated),
            "providers": PROVIDER_CATALOG,
            "unrecommended_warning": UNRECOMMENDED_MODELS_WARNING,
            "results": results,
        }

    if action in {"cloud_register", "cloud_login"}:
        email = str(payload.get("email") or "").strip().lower()
        password = str(payload.get("password") or "")
        if not email or "@" not in email:
            raise ValueError("请输入有效的邮箱地址")
        if len(password) < 6:
            raise ValueError("密码长度至少为 6 位")
        cur_s = db.get_all_settings()
        base = str(payload.get("cloud_base_url") or cur_s.get("cloud_base_url") or DEFAULT_SETTINGS["cloud_base_url"]).strip().rstrip("/")
        auth_path = "/v1/auth/register" if action == "cloud_register" else "/v1/auth/login"

        async def _cloud_auth() -> dict[str, Any]:
            data = await _cloud_http_request(
                "POST",
                auth_path,
                base_url=base,
                json_body={"email": email, "password": password},
            )
            user = data.get("user") or {}
            tok = str(data.get("token") or "")
            me = await _cloud_http_request("GET", "/v1/auth/me", base_url=base, token=tok) if tok else {}
            final_user = me.get("user") or user
            uid = int(final_user.get("id") or 0)
            bal = int(final_user.get("balance_credits") or 0)

            prev_bound = (cur_s.get("last_bound_user_id") or "").strip()
            can_seed = bool(cur_s.get("local_portfolio_dirty") == "1" and prev_bound in {"", str(uid)})
            xr_hdrs, _ = _detect_xr_client_headers()
            sync_res = await sync_portfolio_on_login_async(
                db,
                base_url=base,
                token=tok,
                user_id=uid or "",
                can_seed_cloud=can_seed,
                can_seed_deliberations=(prev_bound in {"", str(uid)}),
                purge_xr_showcase=True,
                extra_headers=xr_hdrs,
                transport=getattr(_RUNTIME, "cloud_http_transport", None),
            )

            has_byok = any(
                bool((cur_s.get(sp["api_key_field"]) or "").strip())
                for sp in PROVIDER_CATALOG
            ) or bool((cur_s.get("reasoning_api_key") or "").strip())
            next_mode = "cloud" if (bal > 0 or not has_byok) else (cur_s.get("compute_mode") or "byok")
            updated = db.update_settings(
                {
                    "compute_mode": next_mode,
                    "cloud_base_url": base,
                    "cloud_auth_token": tok,
                    "cloud_user_id": str(uid) if uid else "",
                    "last_bound_user_id": str(uid) if uid else "",
                    "cloud_user_email": str(final_user.get("email") or email),
                    "cloud_balance_credits": str(bal),
                }
            )
            return {
                "user": final_user,
                "store_url": me.get("store_url") or base,
                "portfolio_sync": sync_res,
                "settings": sanitize_settings_for_client(updated),
            }

        return _RUNTIME.run_async(_cloud_auth(), timeout=25.0)

    if action == "xr_pair_exchange":
        code = str(payload.get("code") or "").strip()
        if not code:
            raise ValueError("请输入 4 位头显配对码")
        cur_s = db.get_all_settings()
        base = str(payload.get("cloud_base_url") or cur_s.get("cloud_base_url") or DEFAULT_SETTINGS["cloud_base_url"]).strip().rstrip("/")

        async def _exchange() -> dict[str, Any]:
            ex = await _cloud_http_request("POST", "/v1/auth/xr-exchange", base_url=base, json_body={"code": code})
            tok = str(ex.get("token") or "")
            user = ex.get("user") or {}
            me = await _cloud_http_request("GET", "/v1/auth/me", base_url=base, token=tok) if tok else {}
            final_user = me.get("user") or user
            uid = int(final_user.get("id") or 0)
            bal = int(final_user.get("balance_credits") or 0)

            prev_bound = (cur_s.get("last_bound_user_id") or "").strip()
            can_seed = bool(cur_s.get("local_portfolio_dirty") == "1" and prev_bound in {"", str(uid)})
            xr_hdrs, _ = _detect_xr_client_headers()
            sync_res = await sync_portfolio_on_login_async(
                db,
                base_url=base,
                token=tok,
                user_id=uid or "",
                can_seed_cloud=can_seed,
                can_seed_deliberations=(prev_bound in {"", str(uid)}),
                purge_xr_showcase=True,
                extra_headers=xr_hdrs,
                transport=getattr(_RUNTIME, "cloud_http_transport", None),
            )

            updated = db.update_settings(
                {
                    "compute_mode": "cloud",
                    "cloud_base_url": base,
                    "cloud_auth_token": tok,
                    "cloud_user_id": str(uid) if uid else "",
                    "last_bound_user_id": str(uid) if uid else "",
                    "cloud_user_email": str(final_user.get("email") or ""),
                    "cloud_balance_credits": str(bal),
                }
            )
            return {
                "user": final_user,
                "store_url": me.get("store_url") or base,
                "portfolio_sync": sync_res,
                "settings": sanitize_settings_for_client(updated),
            }

        return _RUNTIME.run_async(_exchange(), timeout=25.0)

    if action == "cloud_refresh_me":
        cur_s = db.get_all_settings()
        tok = (cur_s.get("cloud_auth_token") or "").strip()
        base = (cur_s.get("cloud_base_url") or DEFAULT_SETTINGS["cloud_base_url"]).strip().rstrip("/")
        if not tok:
            return {"logged_in": False, "store_url": base}

        async def _me() -> dict[str, Any]:
            me = await _cloud_http_request("GET", "/v1/auth/me", base_url=base, token=tok)
            u = me.get("user") or {}
            db.update_settings(
                {
                    "cloud_user_email": str(u.get("email") or ""),
                    "cloud_user_id": str(u.get("id") or cur_s.get("cloud_user_id") or ""),
                    "cloud_balance_credits": str(int(u.get("balance_credits") or 0)),
                }
            )
            xr_hdrs, _ = _detect_xr_client_headers()
            synced = await pull_cloud_portfolio_if_updated_async(
                db,
                base_url=base,
                token=tok,
                force=True,
                extra_headers=xr_hdrs,
                transport=getattr(_RUNTIME, "cloud_http_transport", None),
            )
            return {"logged_in": True, "user": u, "store_url": me.get("store_url") or base, "portfolio_synced": synced}

        return _RUNTIME.run_async(_me(), timeout=20.0)

    if action == "cloud_logout":
        keep_local = bool(payload.get("keep_local_data", False))
        if not keep_local:
            clear_local_personal_portfolio(
                db,
                seed_watchlist=_load_default_seed_watchlist(),
                clear_deliberations=True,
                restore_xr_seed_bundle=_load_default_seed_bundle(),
            )
        updated = db.update_settings(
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
        return {"kept_local_data": keep_local, "settings": sanitize_settings_for_client(updated)}

    if action == "get_usage_summary":
        db.sync_unlogged_predictions_to_usage_events()
        with db.connect() as conn:
            rows = [dict(r) for r in conn.execute("SELECT * FROM usage_events ORDER BY id DESC").fetchall()]
        summary = aggregate_usage_summaries(rows)
        settings = db.get_all_settings()
        active_pid = resolve_active_provider_id(settings)
        active_spec = PROVIDER_BY_ID.get(active_pid, {})
        stress_pid = resolve_stress_tester_provider_id(settings)
        stress_spec = PROVIDER_BY_ID.get(stress_pid, {})
        summary["compute_mode"] = (settings.get("compute_mode") or "byok").strip().lower()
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

    if action == "list_widget_catalog":
        return {"items": WIDGET_SOURCE_CATALOG, "max_widgets": MAX_SPATIAL_WIDGETS}

    if action == "list_spatial_widgets":
        return {"items": _list_spatial_widgets(db), "max_widgets": MAX_SPATIAL_WIDGETS}

    if action == "create_spatial_widget":
        return {"widget": _create_spatial_widget(db, payload)}

    if action == "update_spatial_widget_pose":
        return {"widget": _update_spatial_widget_pose(db, payload)}

    if action == "delete_spatial_widget":
        wid = int(payload["id"])
        with db.connect() as conn:
            conn.execute("DELETE FROM xr_spatial_widgets WHERE id = ?", (wid,))
        return {"deleted_id": wid}

    if action == "fetch_widgets_batch":
        focus_sym = str(payload.get("focus_symbol") or "").strip()
        fresh = bool(payload.get("fresh", False))
        return _RUNTIME.run_async(_fetch_widgets_batch(db, focus_symbol=focus_sym, force_fresh=fresh), timeout=45.0)

    if action == "get_watchlist_weekly_trends":
        raw_syms = payload.get("symbols")
        syms = [str(s) for s in raw_syms] if isinstance(raw_syms, list) else []
        fresh = bool(payload.get("fresh", False))
        return _RUNTIME.run_async(_fetch_watchlist_weekly_trends(db, symbols=syms, fresh=fresh), timeout=50.0)

    if action == "sync_server_predictions":
        return _RUNTIME.run_async(_sync_server_predictions_async(db), timeout=25.0)

    raise ValueError(f"不支持的 XR 桥接指令: {action}")


def call_json(
    action: str,
    payload_json: str = "{}",
    progress_cb: Callable[[str], Any] | None = None,
) -> str:
    """Single JSON-in / JSON-out entrypoint invoked by Kotlin via Chaquopy."""
    try:
        payload = json.loads(payload_json or "{}") if isinstance(payload_json, str) else dict(payload_json or {})
        data = _dispatch(str(action or "").strip(), payload, progress_cb=progress_cb)
        return json.dumps({"ok": True, "data": data}, ensure_ascii=False)
    except Exception as exc:
        return json.dumps(
            {
                "ok": False,
                "error": str(exc) or type(exc).__name__,
                "error_type": type(exc).__name__,
            },
            ensure_ascii=False,
        )
