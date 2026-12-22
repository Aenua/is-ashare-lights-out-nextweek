"""V3.2 Zero-Harness-Debt Weekend Review: Matched-Boundary Brier Skill, Corridor Geometry,
3-Gate Empirical Miss Ledger [H1..H3], and Pure Python Calibration Telemetry (0 dogmatic prompt rules).
"""

from __future__ import annotations

import asyncio
import json
import math
import re
from datetime import date, datetime, timedelta, timezone
from typing import Any

from src.data.kline import (
    compute_window_performance_from_bars,
    enrich_bars_turnover,
    fetch_tx_kline_async,
)
from src.data.market_intel import (
    fetch_stock_announcements,
    fetch_stock_news,
)
from src.db import Database, expire_stale_memories_in_conn, now_iso
from src.debate.engine import extract_iso_week_key, get_prediction_detail
from src.llm.clients import (
    GeminiClient,
    _match_grounding_url,
    build_clients_from_settings,
    extract_json_object,
)

CN_TZ = timezone(timedelta(hours=8))
MIN_CALIBRATION_WEEKS = 3
MAX_EMPIRICAL_MISS_CARDS_PER_STOCK = 3
EMPIRICAL_MISS_TTL_DAYS = 90

_WEEKLY_REVIEW_JSON_BODY = """{
  "attribution_bucket": "ENDOGENOUS_THESIS | SYSTEMIC_BETA | EXOGENOUS_SHOCK",
  "review_markdown": "结构化中文复盘报告（Markdown，含：### 一、实盘分支与超额 Alpha 归因；### 二、周内路径与走廊几何核验；### 三、立论支柱与压测混淆矩阵复盘；### 四、核心因果证伪与认知校准）",
  "stress_audit": [
    {
      "pillar_id": "P1",
      "stress_verdict": "SURVIVED | WEAKENED | FALSIFIED",
      "outcome": "TRUE_SURVIVAL | TRUE_KILL | FALSE_KILL | MISSED_BLINDSPOT",
      "note": "36字内实盘检验点评（旧版无压测支柱时返回空数组[]）"
    }
  ],
  "web_verifications": [
    {
      "date": "YYYY-MM-DD",
      "title": "主模型联网核实的周内催化/政策/异动事实标题（未发起联网或无新增外部事实时返回空数组[]）",
      "snippet": "120字内纯硬事实摘要（含具体日期、主体与核心因果）",
      "site": "来源媒体或官方平台名",
      "domain": "来源网站主域名如 sseinfo.com / cls.cn（未知留空）"
    }
  ],
  "falsified_causal_card": {
    "claimed_driver": "当周被实盘证伪的原推演核心驱动假设（28字内；当 Python 物理闸门 allow_empirical_miss_card=false 或属外生黑天鹅/大盘Beta波动时，整个 falsified_causal_card 必须填 null！）",
    "empirical_falsification": "60~115字纯客观业务/筹码/财务反证硬事实（只陈述【何种传导链在该股实盘失效及经核实的客观原因】，严禁写‘以后应谨慎/遇均线必跌/下调看多权重’等任何行为教条指令！）",
    "category": "业务逻辑 | 资金筹码 | 财报事件 | 板块联动"
  }
}"""

WEEKLY_REVIEW_SCHEMA_BLOCK = f"严格只输出一个合法 JSON 对象（不要在 JSON 外写多余解释）：\n{_WEEKLY_REVIEW_JSON_BODY}"

WEEKLY_REVIEW_GROUNDED_SCHEMA_BLOCK = (
    "输出格式要求（保留 Google Search 原文溯源链接）：\n"
    "若本次发起了 Google Search 联网查证，请先用 1~3 行极简自然语言简述检索核实到的核心事实与来源媒体（以便系统挂载原文溯源链接），"
    "随后换行在 ```json 代码块中输出以下合法 JSON 对象（未发起联网时可直接输出 JSON 代码块）：\n"
    f"```json\n{_WEEKLY_REVIEW_JSON_BODY}\n```"
)

WEEKLY_REVIEW_SYSTEM = f"""你是【A股量化投研复盘审计官（V3.2 零教条实证版）】。
本自然周交易已经结束，你将拿到完整的**客观市场开卷档案**（全程与个人持仓 100% 物理隔离）：
1. 本周首版盲测初判（`v1_initial_anchor`，主计分板唯一硬实力考核基准）及周中历次重演轨迹（`version_trajectory`）；
2. 本周真实的逐日 OHLCV 走势（`daily_price_tape`）、对标宽基指数同期涨跌幅与**超额收益 Alpha**；
3. Python 确定性核算的：**同走廊尺度历史基准率对比（`popperian_calibration`，含后验 Brier 误差与单周净信息增益 `delta_brier`）**、**周内路径与走廊几何质量核验（`path_audit` & `corridor_geometry`）**；
4. 系统抓取去噪后的**本周内新增公告与个股资讯（`intraweek_facts`）**及精确自然周窗口（`week_window`）；
5. Python 物理闸门状态 `empirical_miss_gate`（指示本周是否满足写入个股错题实证卡 `[H#]` 的硬条件）。

请你做一次严守实证逻辑、零事后诸葛亮教条的客观复盘：
- **主模型自主联网求证（Google Search）**：开启联网工具时，针对 `daily_price_tape` 中的单日显著异动或未解背离，主动发起定向检索核实本周发生的行业政策、订单/互动平台回复及产业链变化，将硬事实填入 `web_verifications`（避开推演前的旧闻与凑数名单文）；
- **三大归因桶严格剥离（`attribution_bucket`）**：
  - `ENDOGENOUS_THESIS`：涨跌主因系周初立论支柱/压测暗雷的内生基本面、订单传导或筹码结构如期兑现/证伪；
  - `SYSTEMIC_BETA`：涨跌主因系大盘/板块整体系统性普涨普跌带动（个股超额 Alpha 不显著）；
  - `EXOGENOUS_SHOCK`：涨跌主因系周初推演时不可能预知的周中突发外生黑天鹅、突发监管政策或突发停复牌重大公告（明确客观免责，不强行怪罪周初模型！）；
- **压力测试官四象限混淆矩阵审计（`stress_audit`）**：针对 V3 四根支柱逐一对照实盘表现定性——`TRUE_SURVIVAL`（真金火炼：压测放行且实盘兑现）、`TRUE_KILL`（精准排雷：压测预警/证伪成功避开伪利好或下跌）、`FALSE_KILL`（过度防卫误杀：压测过度保守误杀真上涨主线）、`MISSED_BLINDSPOT`（漏检暗礁：支柱通过压测却在实盘崩塌）；
- **零教条·个股历史错题实证卡提取（`falsified_causal_card`）**：
  - 当输入档案中 `empirical_miss_gate.allow_card == false`，或者你判定 `attribution_bucket` 为 `EXOGENOUS_SHOCK` / `SYSTEMIC_BETA` 时，`falsified_causal_card` **必须输出 `null`**！
  - 仅当 `empirical_miss_gate.allow_card == true` 且确属**个股内生业务逻辑或筹码传导误判**时，填写 `claimed_driver` 与 `empirical_falsification`：只允许陈述**经本次实盘证伪的客观业务事实**（例如：“公司 52.4% 营收系亚太 MR 成品油轮、无波斯湾 VLCC 船队，中东海峡袭船未传导至公司即期运价”），**绝对禁止出现“以后要谨慎、下调概率、放宽止损”等行为规则指令**！

{WEEKLY_REVIEW_SCHEMA_BLOCK}"""

_BARE_DOMAIN_RE = re.compile(r"^[a-z0-9-]+(?:\.[a-z0-9-]+)+$", re.IGNORECASE)
_PROCEDURAL_CATEGORIES = frozenset({"法律意见书", "会议资料", "通知", "股东大会会议资料", "章程", "制度"})
_PROCEDURAL_TITLE_RE = re.compile(
    r"(?:职工代表董事|证券事务代表|会议通知|召开.*股东.*通知|法律意见书|议事规则|公司章程|独立董事述职)",
    re.IGNORECASE,
)
_ROBO_LISTICLE_TITLE_RE = re.compile(
    r"(?:\d+家公司获机构调研|附名单|概念(?:涨|上涨|走强|异动).*(?:主力资金|这些股)|融资余额环比(?:增加|增幅)|杠杆资金大手笔加仓股名单|龙虎榜机构活跃度|今日盘中突破(?:半年线|年线).*个股)",
    re.IGNORECASE,
)
_DOGMATIC_IMPERATIVE_REJECT_RE = re.compile(
    r"(?:每逢.*必[买卖涨跌]|遇.*必[跌涨买卖]|果断(?:满仓|清仓|追涨|杀跌|买入|卖出)|严禁看多|严禁看空|必须下调概率|必须上调概率)",
    re.IGNORECASE,
)
_DOGMATIC_PHRASE_RE = re.compile(
    r"(?:切勿轻信|建议今后谨慎|今后务必)",
    re.IGNORECASE,
)


def _is_procedural_category(cat: str, title: str = "") -> bool:
    c = str(cat or "").strip()
    t = str(title or "").strip()
    return any(p in c for p in _PROCEDURAL_CATEGORIES) or bool(_PROCEDURAL_TITLE_RE.search(t))


def _is_robo_listicle_news(title: str, snippet: str, stock_name: str = "", code: str = "") -> bool:
    """Filter multi-stock robo-generated listicle tables where the target stock is merely one row in a roster."""
    t = str(title or "").strip()
    s = str(snippet or "").strip()
    clean_name = (stock_name or "").strip()
    name_in_title = bool(clean_name and clean_name in t) or bool(code and code in t)
    if not name_in_title and _ROBO_LISTICLE_TITLE_RE.search(t):
        return True
    if not name_in_title:
        distinct_codes = set(re.findall(r"\b(?:00|30|60|68)\d{4}\b", s))
        if len(distinct_codes) >= 3:
            return True
    return False


def _normalize_fact_core(text: str, stock_name: str = "", code: str = "") -> str:
    """Strip media tags, stock-name prefixes, and robo boilerplate to expose core event semantics."""
    s = str(text or "").strip()
    s = re.sub(r"^【[^】]{1,12}】", "", s).strip()
    s = re.sub(r"^(?:证券日报网讯|人民财讯|21财经|财联社)\s*\d{0,2}月?\d{1,2}日(?:讯|电)?[，,：:\s]*", "", s)
    for token in filter(None, [stock_name.strip(), code.strip()]):
        s = s.replace(token, "")
    s = re.sub(r"\(\d{6}\)|（\d{6}）", "", s)
    s = re.sub(r"(?:在互动平台表示|发布公告称|公告称)", "", s)
    return re.sub(r"[\s\W_]+", "", s.lower())


def _extract_numeric_tokens(text: str, code: str = "") -> frozenset[str]:
    cleaned = re.sub(r"(?<=\d)[,，](?=\d)", "", str(text or ""))
    if code:
        cleaned = cleaned.replace(code.strip(), " ")
    return frozenset(re.findall(r"\d+(?:\.\d+)?", cleaned))


def _char_ngrams(norm_text: str, n: int = 4) -> set[str]:
    if len(norm_text) < n:
        return {norm_text} if norm_text else set()
    return {norm_text[i : i + n] for i in range(len(norm_text) - n + 1)}


def _is_near_duplicate_fact(
    title: str,
    snippet: str,
    seen_title_cores: set[str],
    seen_snip_grams: list[Any],
    stock_name: str = "",
    code: str = "",
) -> bool:
    t_core = _normalize_fact_core(title, stock_name=stock_name, code=code)[:28]
    if not t_core:
        return True
    if t_core in seen_title_cores:
        return True

    s_nums = _extract_numeric_tokens(f"{title} {snippet}", code=code)
    s_core = _normalize_fact_core(snippet, stock_name=stock_name, code=code)[:110]
    s_grams = _char_ngrams(s_core, 4) if len(s_core) >= 14 else set()
    if len(s_grams) >= 6:
        for prev_entry in seen_snip_grams:
            if isinstance(prev_entry, tuple):
                prev_g, prev_nums = prev_entry
            else:
                prev_g, prev_nums = prev_entry, frozenset()
            if s_nums and prev_nums and s_nums != prev_nums:
                continue
            inter = len(s_grams & prev_g)
            union = len(s_grams | prev_g)
            if union > 0 and (inter / union) >= 0.50:
                return True

    seen_title_cores.add(t_core)
    if len(s_grams) >= 6:
        seen_snip_grams.append((s_grams, s_nums))
    return False


def build_weekly_review_system_prompt(
    prompt_overrides: dict[str, str] | None = None,
    use_google_search: bool = False,
    provider_id: str = "gemini",
) -> str:
    from src.prompts_registry import get_custom_instruction

    schema_blk = WEEKLY_REVIEW_GROUNDED_SCHEMA_BLOCK if use_google_search else WEEKLY_REVIEW_SCHEMA_BLOCK
    custom = get_custom_instruction("weekly_review", prompt_overrides)
    if not custom:
        base_p = WEEKLY_REVIEW_SYSTEM.replace(WEEKLY_REVIEW_SCHEMA_BLOCK, schema_blk) if use_google_search else WEEKLY_REVIEW_SYSTEM
    else:
        base_p = f"""【角色：A股量化投研复盘审计官（V3.2 零教条实证版）】
{custom}

{schema_blk}"""
    if use_google_search and (provider_id or "gemini").lower() != "gemini":
        base_p = base_p.replace("Google Search", "实时联网搜索工具")
    return base_p


def resolve_benchmark_for_symbol(symbol: str) -> tuple[str, str]:
    """Map an A-share stock code to its most representative market benchmark index."""
    s = str(symbol or "").strip().lower()
    if s.startswith(("sh", "sz", "bj")) and len(s) >= 8:
        s = s[2:]
    if s.startswith("688"):
        return "sh000688", "科创50"
    if s.startswith(("300", "301")):
        return "sz399006", "创业板指"
    if s.startswith("00"):
        return "sz399001", "深证成指"
    return "sh000001", "上证指数"


def extract_daily_atr_pct(
    pred: dict[str, Any],
    prev_bars: list[dict[str, Any]] | None = None,
) -> float | None:
    """Resolve daily ATR% prior to the target week from saved packet or historical K-lines."""
    dp = pred.get("data_packet") or {}
    tech = dp.get("technicals") or {}
    quote = dp.get("quote") or {}

    for key in ("atr14_pct", "atr_pct"):
        val = tech.get(key)
        if val is not None:
            try:
                f_val = float(val)
                if 0.3 <= f_val <= 25.0:
                    return round(f_val, 2)
            except (TypeError, ValueError):
                pass

    atr_abs = tech.get("atr14")
    ref_price = tech.get("last_close") or quote.get("price") or quote.get("prev_close")
    if atr_abs is not None and ref_price:
        try:
            f_atr = float(atr_abs)
            f_px = float(ref_price)
            if f_atr > 0 and f_px > 0:
                pct = (f_atr / f_px) * 100.0
                if 0.3 <= pct <= 25.0:
                    return round(pct, 2)
        except (TypeError, ValueError):
            pass

    bars = prev_bars or []
    if len(bars) >= 5:
        recent = bars[-15:]
        trs: list[float] = []
        for idx in range(1, len(recent)):
            prev_c = float(recent[idx - 1]["close"])
            hi = float(recent[idx]["high"])
            lo = float(recent[idx]["low"])
            if prev_c <= 0:
                continue
            tr = max(hi - lo, abs(hi - prev_c), abs(lo - prev_c))
            trs.append((tr / prev_c) * 100.0)
        if trs:
            return round(sum(trs) / len(trs), 2)
    return None


def compute_adaptive_hit_thresholds(
    daily_atr_pct: float | None,
    window_days: int | float = 5,
) -> dict[str, float]:
    """Scale directional dead-zone and sideways band to the stock's ATR volatility and remaining days."""
    eff_days = max(0.5, min(5.0, float(window_days or 5)))
    if not daily_atr_pct or daily_atr_pct <= 0:
        scale = math.sqrt(eff_days / 5.0)
        return {
            "daily_atr_pct": 0.0,
            "window_sigma_pct": round(3.6 * scale, 2),
            "dir_threshold_pct": round(max(0.25, min(1.25, 0.35 * scale)), 2),
            "sideways_band_pct": round(max(1.2, min(5.5, 2.5 * scale)), 2),
        }

    sigma_t = float(daily_atr_pct) * math.sqrt(eff_days)
    dir_th = round(max(0.25, min(1.25, 0.18 * sigma_t)), 2)
    sw_band = round(max(1.2, min(5.5, 0.72 * sigma_t)), 2)
    return {
        "daily_atr_pct": round(float(daily_atr_pct), 2),
        "window_sigma_pct": round(sigma_t, 2),
        "dir_threshold_pct": dir_th,
        "sideways_band_pct": sw_band,
    }


def evaluate_objective_hit(
    pred: dict[str, Any],
    actual_pct: float,
    *,
    benchmark_pct: float | None = None,
    daily_atr_pct: float | None = None,
    window_days: int | float = 5,
) -> tuple[int, int]:
    """Deterministically evaluate direction_hit (0/1) and range_hit (0/1) with ATR & Beta calibration."""
    low = pred.get("expected_low_pct")
    high = pred.get("expected_high_pct")
    if low is not None and high is not None:
        lo, hi = min(float(low), float(high)), max(float(low), float(high))
        range_hit = 1 if lo <= actual_pct <= hi else 0
    else:
        range_hit = 0

    th = compute_adaptive_hit_thresholds(daily_atr_pct, window_days=window_days)
    dir_th = th["dir_threshold_pct"]
    sw_band = th["sideways_band_pct"]
    alpha = (actual_pct - float(benchmark_pct)) if benchmark_pct is not None else None

    direction = str(pred.get("expected_direction") or "SIDEWAYS").upper()
    if direction == "UP":
        if benchmark_pct is not None and alpha is not None:
            if benchmark_pct >= 3.5 and actual_pct < max(dir_th, 0.8) and alpha <= -2.5:
                direction_hit = 0
            elif actual_pct > dir_th:
                direction_hit = 1
            elif benchmark_pct <= -2.0 and alpha >= 2.0 and actual_pct >= -0.8:
                direction_hit = 1
            else:
                direction_hit = 0
        else:
            direction_hit = 1 if actual_pct > dir_th else 0
    elif direction == "DOWN":
        if benchmark_pct is not None and alpha is not None:
            if benchmark_pct <= -3.5 and actual_pct > -max(dir_th, 0.8) and alpha >= 2.5:
                direction_hit = 0
            elif actual_pct < -dir_th:
                direction_hit = 1
            elif benchmark_pct >= 2.0 and alpha <= -2.0 and actual_pct <= 0.8:
                direction_hit = 1
            else:
                direction_hit = 0
        else:
            direction_hit = 1 if actual_pct < -dir_th else 0
    else:
        direction_hit = 1 if (abs(actual_pct) <= sw_band or range_hit == 1) else 0
    return direction_hit, range_hit


_REGIME_LABELS: dict[str, str] = {
    "BULL_BREAKOUT": "上行突破分支",
    "BASE_REGIME": "基准运行分支",
    "BEAR_BREAKDOWN": "下行破位分支",
}

_STRESS_OUTCOME_LABELS: dict[str, str] = {
    "TRUE_SURVIVAL": "真金火炼",
    "TRUE_KILL": "精准排雷",
    "FALSE_KILL": "过度防卫误杀",
    "MISSED_BLINDSPOT": "漏检暗礁",
}

_ATTRIBUTION_LABELS: dict[str, str] = {
    "ENDOGENOUS_THESIS": "个股内生逻辑兑现/证伪",
    "SYSTEMIC_BETA": "大盘/板块系统性 Beta",
    "EXOGENOUS_SHOCK": "周中突发外生事件（免责）",
}


def compute_matched_boundary_prior(
    stock_bars: list[dict[str, Any]] | None,
    before_date: str,
    horizon_days: int,
    b_down_pct: float,
    b_up_pct: float,
    fallback_prior: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Count historical N-day drift-free symmetric empirical probabilities on the EXACT `[b_down_pct, b_up_pct]` corridor.

    Uses the identical median-detrended, volatility-adapted mirror distribution `D_sym` as forward inference
    (`indicators.build_drift_free_symmetric_abs_samples`), eliminating both wide-corridor Brier gaming AND
    pre-debate vs post-review prior drift double standards.
    """
    from src.data.indicators import (
        build_drift_free_symmetric_abs_samples,
        evaluate_symmetric_corridor_prior_from_abs,
    )

    hist = [
        b for b in (stock_bars or [])
        if isinstance(b, dict) and (not before_date or str(b.get("date") or "")[:10] <= before_date)
    ][-252:]
    step = max(1, min(5, int(round(float(horizon_days or 5)))))
    if len(hist) >= step + 20:
        closes: list[float] = []
        for b in hist:
            try:
                c_val = float(b["close"])
            except (KeyError, TypeError, ValueError):
                continue
            if c_val > 0:
                closes.append(c_val)
        _, scaled_abs, _ = build_drift_free_symmetric_abs_samples(closes, step)
        if len(scaled_abs) >= 15:
            p_bull, p_base, p_bear = evaluate_symmetric_corridor_prior_from_abs(scaled_abs, b_down_pct, b_up_pct)
            return {
                "BULL_BREAKOUT": p_bull,
                "BASE_REGIME": p_base,
                "BEAR_BREAKDOWN": p_bear,
                "samples": len(scaled_abs),
                "source": "matched_corridor_kline",
            }

    bp = fallback_prior or {}
    abs_grid = bp.get("abs_quantiles")
    if isinstance(abs_grid, list) and len(abs_grid) >= 11:
        clean_grid = [float(x) for x in abs_grid if x is not None]
        if clean_grid:
            p_bull, p_base, p_bear = evaluate_symmetric_corridor_prior_from_abs(clean_grid, b_down_pct, b_up_pct)
            return {
                "BULL_BREAKOUT": p_bull,
                "BASE_REGIME": p_base,
                "BEAR_BREAKDOWN": p_bear,
                "samples": int(bp.get("sample_count") or len(clean_grid)),
                "source": "packet_symmetric_quantiles",
            }
    if bp.get("prior_base_pct") is not None:
        p_bull = max(0.01, float(bp.get("prior_bull_pct") or 25.0) / 100.0)
        p_base = max(0.01, float(bp.get("prior_base_pct") or 50.0) / 100.0)
        p_bear = max(0.01, float(bp.get("prior_bear_pct") or 25.0) / 100.0)
        s = p_bull + p_base + p_bear
        return {
            "BULL_BREAKOUT": p_bull / s,
            "BASE_REGIME": p_base / s,
            "BEAR_BREAKDOWN": p_bear / s,
            "samples": int(bp.get("sample_count") or bp.get("sample_weeks") or 0),
            "source": "packet_bayesian_prior",
        }

    return {
        "BULL_BREAKOUT": 0.25,
        "BASE_REGIME": 0.50,
        "BEAR_BREAKDOWN": 0.25,
        "samples": 0,
        "source": "uniform_default",
    }


def evaluate_popperian_calibration(
    pred: dict[str, Any],
    actual_pct: float,
    *,
    stock_bars: list[dict[str, Any]] | None = None,
    before_date: str = "",
    horizon_days: int | float = 5,
) -> dict[str, Any] | None:
    """Deterministically evaluate 3-Regime branch realization, multi-class Brier score, and Matched-Boundary ΔBrier."""
    arb = pred.get("arbiter") if isinstance(pred.get("arbiter"), dict) and pred.get("arbiter") else (pred.get("judge_r2") or {})
    if not isinstance(arb, dict):
        return None
    scenarios = [s for s in (arb.get("scenarios") or []) if isinstance(s, dict)]
    if not scenarios:
        return None

    by_reg: dict[str, dict[str, Any]] = {}
    for s in scenarios:
        rk = str(s.get("regime") or "").strip().upper()
        if rk in _REGIME_LABELS:
            by_reg[rk] = s
    if "BASE_REGIME" not in by_reg:
        return None

    probs: dict[str, float] = {}
    total_p = 0.0
    for rk in ("BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN"):
        raw_p = float((by_reg.get(rk) or {}).get("probability_pct") or 0.0)
        probs[rk] = max(0.0, raw_p)
        total_p += probs[rk]
    if total_p <= 0:
        probs = {"BULL_BREAKOUT": 25.0, "BASE_REGIME": 50.0, "BEAR_BREAKDOWN": 25.0}
        total_p = 100.0
    norm_probs = {rk: probs[rk] / total_p for rk in probs}

    base_s = by_reg["BASE_REGIME"]
    b_down = float(base_s.get("low_pct") if base_s.get("low_pct") is not None else (pred.get("expected_low_pct") or -1.5))
    b_up = float(base_s.get("high_pct") if base_s.get("high_pct") is not None else (pred.get("expected_high_pct") or 1.5))
    if b_down > b_up:
        b_down, b_up = b_up, b_down

    if actual_pct > b_up:
        realized = "BULL_BREAKOUT"
    elif actual_pct < b_down:
        realized = "BEAR_BREAKDOWN"
    else:
        realized = "BASE_REGIME"

    brier_post = sum(
        (norm_probs[rk] - (1.0 if rk == realized else 0.0)) ** 2
        for rk in ("BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN")
    )
    top_pred = max(norm_probs, key=lambda k: norm_probs[k])
    realized_prob_pct = round(norm_probs[realized] * 100.0, 1)

    if realized == top_pred or realized_prob_pct >= 45.0:
        cal_tag = "HIGH_PROB_HIT"
        cal_lbl = "主剧本精准兑现"
    elif realized_prob_pct >= 20.0:
        cal_tag = "SECONDARY_REGIME_MATERIALIZED"
        cal_lbl = "备选分支兑现"
    else:
        cal_tag = "TAIL_SURPRISE"
        cal_lbl = "低概率尾部意外"

    dp = pred.get("data_packet") or {}
    fallback_bp = arb.get("bayesian_prior") or dp.get("bayesian_prior") or {}
    matched_prior = compute_matched_boundary_prior(
        stock_bars,
        before_date=before_date,
        horizon_days=max(1, int(round(float(horizon_days or 5)))),
        b_down_pct=b_down,
        b_up_pct=b_up,
        fallback_prior=fallback_bp if isinstance(fallback_bp, dict) else None,
    )
    brier_prior = sum(
        (float(matched_prior[rk]) - (1.0 if rk == realized else 0.0)) ** 2
        for rk in ("BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN")
    )
    delta_brier = round(brier_prior - brier_post, 4)
    if delta_brier > 0.03:
        skill_tag = "POSITIVE_GAIN"
        skill_lbl = f"优于历史同尺基准 (ΔBrier {delta_brier:+.3f})"
    elif delta_brier < -0.03:
        skill_tag = "NEGATIVE_DRIFT"
        skill_lbl = f"弱于历史同尺基准 (ΔBrier {delta_brier:+.3f})"
    else:
        skill_tag = "PARITY"
        skill_lbl = f"与历史同尺基准持平 (ΔBrier {delta_brier:+.3f})"

    payoff = arb.get("payoff_ledger") if isinstance(arb.get("payoff_ledger"), dict) else {}
    er_raw = payoff.get("expected_return_pct")
    er_pct = round(float(er_raw), 2) if er_raw is not None else None
    er_err = round(float(actual_pct) - er_pct, 2) if er_pct is not None else None

    return {
        "realized_regime": realized,
        "realized_regime_label": _REGIME_LABELS[realized],
        "realized_branch_prob_pct": realized_prob_pct,
        "top_predicted_regime": top_pred,
        "top_predicted_prob_pct": round(norm_probs[top_pred] * 100.0, 1),
        "boundary_down_pct": round(b_down, 2),
        "boundary_up_pct": round(b_up, 2),
        "brier_score": round(brier_post, 4),
        "brier_matched_prior": round(brier_prior, 4),
        "prior_brier_score": round(brier_prior, 4),
        "delta_brier": delta_brier,
        "skill_tag": skill_tag,
        "skill_label": skill_lbl,
        "matched_prior_probs_pct": {
            rk: round(float(matched_prior[rk]) * 100.0, 1)
            for rk in ("BULL_BREAKOUT", "BASE_REGIME", "BEAR_BREAKDOWN")
        },
        "matched_prior_samples": int(matched_prior.get("samples") or 0),
        "matched_prior_source": str(matched_prior.get("source") or ""),
        "calibration_tag": cal_tag,
        "calibration_label": cal_lbl,
        "expected_return_pct": er_pct,
        "er_error_pct": er_err,
    }


def evaluate_corridor_geometry(
    pred: dict[str, Any],
    path_audit: dict[str, Any],
    window_bars: list[dict[str, Any]],
    base_close: float | None,
    daily_atr_pct: float | None,
    window_days: int | float,
) -> dict[str, Any]:
    """Holding-agnostic corridor geometry audit (detects overwide padding vs stop-loss whipsaws on >=3d horizons)."""
    lo_raw = pred.get("expected_low_pct")
    hi_raw = pred.get("expected_high_pct")
    lo_pct = float(lo_raw) if lo_raw is not None else -2.0
    hi_pct = float(hi_raw) if hi_raw is not None else 2.0
    if lo_pct > hi_pct:
        lo_pct, hi_pct = hi_pct, lo_pct
    corridor_width = round(max(0.2, hi_pct - lo_pct), 2)

    realized_span = 0.0
    if window_bars and base_close and base_close > 0:
        hi_px = max(float(b.get("high") or base_close) for b in window_bars)
        lo_px = min(float(b.get("low") or base_close) for b in window_bars)
        realized_span = round(max(0.0, ((hi_px - lo_px) / base_close) * 100.0), 2)
    else:
        max_up = float(path_audit.get("max_runup_pct") or 0.0)
        max_dn = float(path_audit.get("max_drawdown_pct") or 0.0)
        realized_span = round(max(0.0, max(0.0, max_up) - min(0.0, max_dn)), 2)

    eff_days = float(window_days or 5)
    if eff_days < 3.0:
        return {
            "corridor_width_pct": corridor_width,
            "realized_span_pct": realized_span,
            "utilization_ratio": round(realized_span / corridor_width, 2),
            "code": "SHORT_WINDOW_EXEMPT",
            "label": "短窗盘中截面（豁免虚宽考核）",
        }

    utilization = round(realized_span / corridor_width, 2)
    expected_atr_span = round((daily_atr_pct or 3.0) * math.sqrt(max(1.0, eff_days)) * 1.15, 2)
    p_code = str(path_audit.get("code") or "")

    if p_code == "STOPPED_OUT_WHIPSAW":
        code = "TOO_TIGHT_WHIPSAW"
        label = "走廊偏窄 · 盘中毛刺打损后收回"
    elif p_code in {"SUPPORT_HELD", "RESISTANCE_REJECTED"}:
        code = "PRECISE_BOUNDARY"
        label = f"边界精准卡位（走廊利用率 {int(round(utilization * 100))}%）"
    elif p_code in {"SUPPORT_BROKEN", "RESISTANCE_BREAKOUT"}:
        code = "DIRECTIONAL_ESCAPE"
        label = "实质突破/跌破走廊（进入极端分支）"
    elif corridor_width > max(expected_atr_span * 1.45, 4.5) and utilization < 0.35:
        code = "OVERWIDE_PADDING"
        label = f"走廊虚宽预警（预设宽 {corridor_width:.1f}% vs 实盘波幅仅 {realized_span:.1f}%）"
    else:
        code = "WELL_CALIBRATED"
        label = f"走廊带宽适中（利用率 {int(round(utilization * 100))}%）"

    return {
        "corridor_width_pct": corridor_width,
        "realized_span_pct": realized_span,
        "utilization_ratio": utilization,
        "expected_atr_span_pct": expected_atr_span,
        "code": code,
        "label": label,
    }


def evaluate_path_execution(
    pred: dict[str, Any],
    window_bars: list[dict[str, Any]],
    base_close: float | None,
) -> dict[str, Any]:
    """Audit intra-week price path against support/resistance playbooks to catch stop-loss whipsaws."""
    if not window_bars or not base_close or base_close <= 0:
        return {
            "code": "NO_BARS",
            "label": "逐日路径未载入",
            "summary": "无逐日 K 线明细，仅按期末收盘点对点核验",
            "stop_whipsaw_risk": False,
        }

    sup = float(pred["support_price"]) if pred.get("support_price") is not None else None
    res = float(pred["resistance_price"]) if pred.get("resistance_price") is not None else None
    direction = str(pred.get("expected_direction") or "SIDEWAYS").upper()

    high_bar = max(window_bars, key=lambda b: float(b.get("high") or 0))
    low_bar = min(window_bars, key=lambda b: float(b.get("low") or 1e12))
    max_high = float(high_bar["high"])
    min_low = float(low_bar["low"])
    final_close = float(window_bars[-1]["close"])

    max_runup_pct = round(((max_high - base_close) / base_close) * 100.0, 2)
    max_drawdown_pct = round(((min_low - base_close) / base_close) * 100.0, 2)

    first_break_sup_date = ""
    close_broke_sup = False
    first_touch_res_date = ""
    for idx, b in enumerate(window_bars):
        b_low = float(b.get("low") or 0)
        b_high = float(b.get("high") or 0)
        b_close = float(b.get("close") or 0)
        b_date = str(b.get("date") or f"D{idx + 1}")
        if sup and sup > 0:
            if not first_break_sup_date and b_low < sup:
                first_break_sup_date = b_date
            if b_close < sup:
                close_broke_sup = True
        if res and res > 0 and not first_touch_res_date and b_high >= res:
            first_touch_res_date = b_date

    sup_breach_pct = round(((min_low - sup) / sup) * 100.0, 2) if (sup and sup > 0 and min_low < sup) else 0.0
    recovered_above_sup = bool(sup and final_close >= sup)

    whipsaw = bool(
        direction in {"UP", "SIDEWAYS"}
        and first_break_sup_date
        and (sup_breach_pct <= -0.8 or close_broke_sup)
        and recovered_above_sup
    )

    if whipsaw:
        code = "STOPPED_OUT_WHIPSAW"
        label = "先破支撑后拉回 · 洗盘打损警示"
        summary = (
            f"{first_break_sup_date} 盘中最低下探 ¥{min_low:.2f}（跌穿支撑位 ¥{sup:.2f} 达 {sup_breach_pct:.2f}%），"
            f"随后反抽收于 ¥{final_close:.2f}；期末价格虽回升，但实盘按破位止损纪律易被中途震出局，支撑安全垫偏窄。"
        )
    elif first_break_sup_date and sup and final_close < sup:
        code = "SUPPORT_BROKEN"
        label = "跌破支撑位 · 风控防线触发"
        summary = (
            f"{first_break_sup_date} 失守支撑位 ¥{sup:.2f}，周内最低 ¥{min_low:.2f}（最大回撤 {max_drawdown_pct:+.2f}%），"
            f"收官 ¥{final_close:.2f} 未能收复支撑，破位防守预案被实质触发。"
        )
    elif first_touch_res_date and res and final_close >= res:
        code = "RESISTANCE_BREAKOUT"
        label = "突破压力位并站稳"
        summary = (
            f"{first_touch_res_date} 触及压力位 ¥{res:.2f}，周内最高 ¥{max_high:.2f}（最大上冲 {max_runup_pct:+.2f}%），"
            f"收官 ¥{final_close:.2f} 站稳压力位上方。"
        )
    elif first_touch_res_date and res and final_close < res:
        code = "RESISTANCE_REJECTED"
        label = "冲高触压回落 · 兑现窗口有效"
        summary = (
            f"{first_touch_res_date} 上探触及压力位 ¥{res:.2f}（最高 ¥{max_high:.2f}，上冲 {max_runup_pct:+.2f}%），"
            f"其后回落收于 ¥{final_close:.2f}，压力位高抛兑现预案有效。"
        )
    elif sup and sup > 0 and min_low >= sup and ((min_low - sup) / sup) <= 0.015:
        code = "SUPPORT_HELD"
        label = "回踩支撑有效承接"
        summary = (
            f"{low_bar.get('date')} 最低回踩 ¥{min_low:.2f}，在预设支撑位 ¥{sup:.2f} 上方获有效承接，收于 ¥{final_close:.2f}。"
        )
    elif sup and sup > 0 and min_low < sup and recovered_above_sup:
        code = "SUPPORT_HELD"
        label = "日内微幅刺穿支撑 · 收盘有效收回"
        summary = (
            f"{first_break_sup_date or low_bar.get('date')} 盘中微幅刺穿支撑位 ¥{sup:.2f}（最低 ¥{min_low:.2f}，偏离 {sup_breach_pct:+.2f}%），"
            f"未达破位止损阈值且收盘有效收回至 ¥{final_close:.2f}。"
        )
    else:
        code = "CLEAN_CORRIDOR"
        label = "预设走廊内平稳运行"
        corridor_txt = f"[¥{sup:.2f}, ¥{res:.2f}]" if (sup and res) else "预期波动走廊"
        summary = (
            f"全周高低点 ¥{min_low:.2f} ~ ¥{max_high:.2f}（上冲 {max_runup_pct:+.2f}% / 回撤 {max_drawdown_pct:+.2f}%）"
            f"全程处于 {corridor_txt} 内，未触发破位止损。"
        )

    return {
        "code": code,
        "label": label,
        "summary": summary,
        "stop_whipsaw_risk": whipsaw,
        "max_runup_pct": max_runup_pct,
        "max_runup_date": str(high_bar.get("date") or ""),
        "max_drawdown_pct": max_drawdown_pct,
        "max_drawdown_date": str(low_bar.get("date") or ""),
        "first_break_support_date": first_break_sup_date,
        "support_breach_pct": sup_breach_pct,
        "first_touch_resistance_date": first_touch_res_date,
    }


def classify_revision_value_add(
    has_revisions: bool,
    v1_dir_hit: int,
    v1_rng_hit: int,
    final_dir_hit: int,
    final_rng_hit: int,
    *,
    v1_days: int = 5,
    final_days: int = 5,
) -> dict[str, Any]:
    """Quantify midweek revision trajectory WITHOUT letting Friday short-window updates claim fake weekly rescue."""
    if not has_revisions:
        return {"code": "SINGLE_V1", "label": "首版盲测到底", "net_gain": 0}
    if v1_days >= 4 and final_days <= 1:
        return {
            "code": "TACTICAL_CLOSING_UPDATE",
            "label": "周五收官战术重演（主榜独立锁定 v1 初判）",
            "net_gain": 0,
        }

    v1_pts = int(bool(v1_dir_hit)) * 2 + int(bool(v1_rng_hit))
    final_pts = int(bool(final_dir_hit)) * 2 + int(bool(final_rng_hit))
    if final_pts > v1_pts:
        return {"code": "POSITIVE_FIX", "label": "周中及时纠偏（正向增益）", "net_gain": 1}
    if final_pts < v1_pts:
        return {"code": "NEGATIVE_NOISE", "label": "周中改判负优化（被盘中噪音带偏）", "net_gain": -1}
    if final_dir_hit:
        return {"code": "MAINTAINED_HIT", "label": "周中更新维持正确方向", "net_gain": 0}
    return {"code": "STILL_MISSED", "label": "周中修正仍未命中", "net_gain": 0}


def check_empirical_miss_gate(
    *,
    target_days: int,
    v1_dir_hit: bool,
    v1_rng_hit: bool,
    v1_pred_dir: str,
    benchmark_pct: float | None,
    alpha_pct: float | None,
    popperian_cal: dict[str, Any] | None,
) -> dict[str, Any]:
    """Python 3-Gate physical lock deciding whether an Empirical Miss Card [H#] may be written."""
    if int(target_days) < 3:
        return {
            "allow_card": False,
            "reason": f"预测跨度仅 {target_days} 日（<3日短窗豁免，禁止将分时波动写入长期错题档案）",
        }
    is_tail_surprise = bool(popperian_cal and popperian_cal.get("calibration_tag") == "TAIL_SURPRISE")
    if v1_dir_hit and v1_rng_hit and not is_tail_surprise:
        return {
            "allow_card": False,
            "reason": "首版 v1 方向与区间均已命中（无需写入错题档案，保持零膨胀）",
        }

    p_dir = str(v1_pred_dir or "SIDEWAYS").upper()
    if benchmark_pct is not None and alpha_pct is not None:
        if p_dir == "UP" and benchmark_pct <= -2.5 and alpha_pct >= -0.8:
            return {
                "allow_card": False,
                "reason": f"大盘系统性下跌 ({benchmark_pct:+.2f}%) 拖累且个股未显著跑输 (Alpha {alpha_pct:+.2f}%)，属 Beta 免责",
            }
        if p_dir == "DOWN" and benchmark_pct >= 2.5 and alpha_pct <= 0.8:
            return {
                "allow_card": False,
                "reason": f"大盘系统性普涨 ({benchmark_pct:+.2f}%) 带动且个股无独立超额涨幅，属 Beta 免责",
            }

    return {
        "allow_card": True,
        "reason": "满足完整周期内生失准条件：若非周中突发外生黑天鹅，请提炼 1 张纯客观业务/筹码反证卡",
    }


def compute_deterministic_role_scores(
    *,
    direction_hit: bool,
    range_hit: bool,
    popperian_cal: dict[str, Any] | None,
    stress_audit: list[dict[str, Any]],
    whipsaw: bool,
) -> tuple[float, float, float]:
    """Deterministically map objective calibration & 4-quadrant confusion matrix to 0..100 column values (0 LLM guesswork)."""
    # 1. Arbiter / Judge objective calibration score
    if popperian_cal and popperian_cal.get("brier_score") is not None:
        brier = float(popperian_cal["brier_score"])
        d_brier = float(popperian_cal.get("delta_brier") or 0.0)
        raw_j = 100.0 * (1.0 - min(1.0, brier / 0.75)) + max(-12.0, min(12.0, d_brier * 45.0))
    else:
        raw_j = (72.0 if direction_hit else 38.0) + (14.0 if range_hit else -6.0)
    if whipsaw:
        raw_j -= 8.0
    judge_sc = float(max(15, min(98, int(round(raw_j)))))

    # 2. Stress Tester precision/recall score from 4-quadrant confusion matrix
    if stress_audit:
        pts_map = {
            "TRUE_KILL": 92.0,
            "TRUE_SURVIVAL": 86.0,
            "FALSE_KILL": 48.0,
            "MISSED_BLINDSPOT": 28.0,
        }
        vals = [pts_map.get(str(x.get("outcome") or ""), 70.0) for x in stress_audit]
        bear_sc = float(max(15, min(98, int(round(sum(vals) / len(vals))))))
    else:
        bear_sc = float(80 if range_hit else 55)

    # 3. Thesis Architect structural realization score
    if stress_audit:
        th_map = {
            "TRUE_SURVIVAL": 90.0,
            "FALSE_KILL": 84.0,
            "TRUE_KILL": 52.0,
            "MISSED_BLINDSPOT": 30.0,
        }
        t_vals = [th_map.get(str(x.get("outcome") or ""), 65.0) for x in stress_audit]
        base_th = sum(t_vals) / len(t_vals)
        if direction_hit:
            base_th += 5.0
        bull_sc = float(max(15, min(98, int(round(base_th)))))
    else:
        bull_sc = float(82 if direction_hit else 45)

    return bull_sc, bear_sc, judge_sc


def build_stock_calibration_telemetry(
    db: Database | None,
    symbol: str,
    target_iso_week: str = "",
) -> dict[str, Any]:
    """Build pure Python 3-line objective calibration telemetry from past reviews (strictly `origin_week < target_iso_week`).

    Enforces `MIN_CALIBRATION_WEEKS = 3` cold-start protection so N=1/N=2 single-week outcomes never inject directional bias.
    """
    if db is None or not symbol:
        return {
            "review_count": 0,
            "min_sample_reached": False,
            "credibility_tier": "COLD_START",
            "credibility_label": "暂无历史复盘",
            "pooled_bss": None,
            "prompt_block": "",
        }

    with db.connect() as conn:
        rows = conn.execute(
            """
            SELECT id, week_label, actual_pct, alpha_pct, direction_hit, range_hit,
                   v1_direction_hit, v1_range_hit, horizon_tier, analytics_json, created_at
            FROM weekly_reviews
            WHERE symbol = ?
            ORDER BY id DESC LIMIT 24
            """,
            (symbol,),
        ).fetchall()

    past_rows: list[dict[str, Any]] = []
    for r in rows:
        wk_key = extract_iso_week_key(str(r["week_label"] or ""))
        if target_iso_week and wk_key and wk_key >= target_iso_week:
            continue
        d = dict(r)
        try:
            d["analytics"] = json.loads(d.get("analytics_json") or "{}")
        except Exception:
            d["analytics"] = {}
        past_rows.append(d)

    full_wk_rows = [r for r in past_rows if str(r.get("horizon_tier") or "FULL_WEEK") == "FULL_WEEK"]
    eval_pool = full_wk_rows if len(full_wk_rows) >= MIN_CALIBRATION_WEEKS else past_rows
    n = len(eval_pool)
    if n == 0:
        return {
            "review_count": 0,
            "min_sample_reached": False,
            "credibility_tier": "COLD_START",
            "credibility_label": "暂无历史复盘",
            "pooled_bss": None,
            "prompt_block": "",
        }

    dir_hits = sum(
        1 for r in eval_pool
        if (r["v1_direction_hit"] if r.get("v1_direction_hit") is not None else r["direction_hit"])
    )
    rng_hits = sum(
        1 for r in eval_pool
        if (r["v1_range_hit"] if r.get("v1_range_hit") is not None else r["range_hit"])
    )

    if n < MIN_CALIBRATION_WEEKS:
        return {
            "review_count": n,
            "min_sample_reached": False,
            "credibility_tier": "ACCUMULATING",
            "credibility_label": f"校准样本积累中 ({n}/{MIN_CALIBRATION_WEEKS})",
            "v1_dir_hit_rate_pct": round(dir_hits / n * 100.0, 1),
            "v1_range_hit_rate_pct": round(rng_hits / n * 100.0, 1),
            "pooled_bss": None,
            "prompt_block": (
                f"【该股历史实盘校准遥测（Python 客观统计 · 样本积累期 {n}/{MIN_CALIBRATION_WEEKS} 周）】\n"
                f"- 历史首版命中：方向 {dir_hits}/{n}，区间 {rng_hits}/{n}（样本未满 {MIN_CALIBRATION_WEEKS} 周门槛，暂不判定系统性偏差，请完全依据当期硬数据与统计基准率独立定价）。"
            ),
        }

    sum_b_post = 0.0
    sum_b_prior = 0.0
    cal_cnt = 0
    true_kills = false_kills = missed_blinds = whipsaws = 0

    for r in eval_pool[:12]:
        an = r.get("analytics") or {}
        pcal = an.get("v1_popperian_calibration") or an.get("popperian_calibration") or {}
        if isinstance(pcal, dict) and pcal.get("brier_score") is not None and pcal.get("brier_matched_prior") is not None:
            sum_b_post += float(pcal["brier_score"])
            sum_b_prior += float(pcal["brier_matched_prior"])
            cal_cnt += 1
        for sa in (an.get("stress_audit") or []):
            if not isinstance(sa, dict):
                continue
            oc = str(sa.get("outcome") or "")
            if oc == "TRUE_KILL":
                true_kills += 1
            elif oc == "FALSE_KILL":
                false_kills += 1
            elif oc == "MISSED_BLINDSPOT":
                missed_blinds += 1
        pa = an.get("path_audit") or {}
        if isinstance(pa, dict) and pa.get("code") == "STOPPED_OUT_WHIPSAW":
            whipsaws += 1

    pooled_bss = round(1.0 - (sum_b_post / max(0.08 * cal_cnt, sum_b_prior)), 3) if cal_cnt >= MIN_CALIBRATION_WEEKS else None
    avg_brier = round(sum_b_post / cal_cnt, 3) if cal_cnt > 0 else None
    dir_rate = round(dir_hits / n * 100.0, 1)
    rng_rate = round(rng_hits / n * 100.0, 1)

    if (pooled_bss is not None and pooled_bss <= -0.10) or dir_rate < 40.0:
        cred_tier = "NEGATIVE_SKILL"
        cred_lbl = "近期推演失准警示"
        calib_hint = "近期主观概率偏移连续跑输同尺历史基准率，若本期缺乏公告级硬催化，后验概率应向历史统计基准率收敛"
    elif (pooled_bss is not None and pooled_bss >= 0.05) or (pooled_bss is None and dir_rate >= 65.0):
        cred_tier = "HIGH_SKILL"
        cred_lbl = "历史校准高可信"
        calib_hint = "近期主观概率定价稳定跑赢历史统计基准率，保持当前证据归因尺度"
    else:
        cred_tier = "NEUTRAL_SKILL"
        cred_lbl = "历史校准持平基准"
        calib_hint = "近期概率误差与历史统计基准大体持平"

    bss_txt = f"，同尺累计技能分 BSS={pooled_bss:+.3f}（平均 Brier={avg_brier:.3f}）" if (pooled_bss is not None and avg_brier is not None) else ""
    stress_bias_note = ""
    if false_kills >= 2 and false_kills > true_kills:
        stress_bias_note = "（历史压测存在过度防卫误杀倾向，注意勿轻易抹杀放量硬催化）"
    elif missed_blinds >= 2:
        stress_bias_note = "（历史曾多次漏检暗礁，须严格穿透现金流与套牢盘质量）"
    whipsaw_note = f"近 {min(n, 12)} 周发生 {whipsaws} 次盘中刺穿支撑洗盘后收回" + ("（支撑位宜留足 1.0~1.3 倍日 ATR 缓冲）" if whipsaws >= 2 else "")

    prompt_block = (
        f"【该股历史实盘校准遥测（Python 客观统计，近 {min(n, 12)} 周真实样本）】\n"
        f"- 实盘胜率与信息增益：首版方向命中 {dir_hits}/{n} ({dir_rate}%)，区间命中 {rng_hits}/{n} ({rng_rate}%){bss_txt} → {calib_hint}\n"
        f"- 压测四象限累计：精准排雷 {true_kills} 次 / 过度防卫误杀 {false_kills} 次 / 漏检暗礁 {missed_blinds} 次{stress_bias_note}\n"
        f"- 走廊路径统计：{whipsaw_note}"
    )

    return {
        "review_count": n,
        "min_sample_reached": True,
        "credibility_tier": cred_tier,
        "credibility_label": cred_lbl,
        "v1_dir_hit_rate_pct": dir_rate,
        "v1_range_hit_rate_pct": rng_rate,
        "avg_brier_score": avg_brier,
        "pooled_bss": pooled_bss,
        "true_kills": true_kills,
        "false_kills": false_kills,
        "missed_blindspots": missed_blinds,
        "whipsaws": whipsaws,
        "prompt_block": prompt_block,
    }


async def collect_intraweek_facts(
    code: str,
    name: str,
    after_date: str,
    until_date: str | None,
    search_client: Any = None,
    run_web_search: bool = True,
) -> list[dict[str, Any]]:
    """Fetch objective intra-week announcements, stock news (filtered of robo-listicles), and optional web catalysts."""
    tasks: list[Any] = [
        fetch_stock_announcements(code, limit=14),
        fetch_stock_news(code, name=name, limit=16),
    ]
    do_web = bool(run_web_search and search_client is not None and getattr(search_client, "enabled", False))
    if do_web:
        span = f"{after_date}~{until_date}" if (after_date and until_date) else (until_date or after_date or "")[:10]
        q = f"{name} {code} {span} 本周公告 盘中异动 行业催化".strip()

        async def _call_fallback_web() -> list[dict[str, Any]]:
            try:
                return await search_client.search(
                    q, count=5, freshness="oneWeek", timeout=120.0, after_date=after_date, until_date=until_date or ""
                )
            except TypeError:
                return await search_client.search(q, count=5, freshness="oneWeek")

        tasks.append(_call_fallback_web())

    results = await asyncio.gather(*tasks, return_exceptions=True)
    ann_res = results[0] if len(results) > 0 and isinstance(results[0], dict) else {}
    news_res = results[1] if len(results) > 1 and isinstance(results[1], dict) else {}
    web_res = results[2] if len(results) > 2 and isinstance(results[2], list) else []

    facts: list[dict[str, Any]] = []
    seen_title_cores: set[str] = set()
    seen_snip_grams: list[Any] = []

    def _norm_iso_date(dt_str: str) -> str:
        raw = str(dt_str or "").strip()
        if not raw:
            return ""
        m = re.search(r"(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})", raw)
        if not m:
            return ""
        return f"{int(m.group(1)):04d}-{int(m.group(2)):02d}-{int(m.group(3)):02d}"

    def _in_week(dt_str: str) -> bool:
        d = _norm_iso_date(dt_str)
        if not d:
            return True
        if after_date and d <= after_date:
            return False
        if until_date and d > until_date:
            return False
        return True

    def _push(kind: str, title: str, snippet: str, dt_s: str, url: str = "", source: str = "", risk: bool = False) -> bool:
        t = str(title or "").strip()
        s = str(snippet or "").strip()
        if not t:
            return False
        if kind != "公司公告" and _is_robo_listicle_news(t, s, stock_name=name, code=code):
            return False
        if _is_near_duplicate_fact(
            t,
            "" if kind == "公司公告" else s,
            seen_title_cores,
            seen_snip_grams,
            stock_name=name,
            code=code,
        ):
            return False
        facts.append(
            {
                "kind": kind,
                "title": t,
                "snippet": s[:220],
                "date": str(dt_s or "").strip()[:16],
                "url": str(url or "").strip(),
                "source": str(source or kind).strip(),
                "is_risk_flag": bool(risk),
            }
        )
        return True

    in_week_anns = [
        a for a in (ann_res.get("items") or []) if isinstance(a, dict) and _in_week(str(a.get("date") or "")[:10])
    ]
    in_week_anns.sort(
        key=lambda a: (0 if a.get("is_risk_flag") else (2 if _is_procedural_category(a.get("category") or "", a.get("title") or "") else 1))
    )
    has_substantive_ann = any(
        not _is_procedural_category(a.get("category") or "", a.get("title") or "") for a in in_week_anns
    )
    ann_added = 0
    for a in in_week_anns:
        a_title = str(a.get("title") or "")
        a_cat = str(a.get("category") or "")
        is_proc = _is_procedural_category(a_cat, a_title)
        if is_proc and (has_substantive_ann or ann_added >= 1):
            continue
        if ann_added >= 4:
            continue
        dt_s = str(a.get("date") or "")[:10]
        if _push(
            "公司公告",
            a_title,
            a_cat or "交易所正式披露公告",
            dt_s,
            source="东方财富公告",
            risk=bool(a.get("is_risk_flag")),
        ):
            ann_added += 1

    news_added = 0
    for n in (news_res.get("items") or []):
        dt_s = str(n.get("date") or n.get("time") or "")
        n_title = str(n.get("title") or "")
        n_snip = str(n.get("content") or n.get("snippet") or "")
        if _in_week(dt_s):
            if _push(
                "周内资讯",
                n_title,
                n_snip,
                dt_s,
                url=n.get("url") or "",
                source=n.get("media") or n.get("source") or "个股资讯",
            ):
                news_added += 1
                if news_added >= 6:
                    break

    web_added = 0
    for w in web_res:
        if not isinstance(w, dict):
            continue
        w_dt = str(w.get("date") or "")
        w_title = str(w.get("title") or "")
        w_snip = str(w.get("snippet") or "")
        if not _in_week(w_dt):
            continue
        if _push(
            "联网核验",
            w_title,
            w_snip,
            w_dt,
            url=w.get("url") or "",
            source=w.get("site") or "联网检索",
        ):
            web_added += 1
            if web_added >= 5:
                break

    return facts


def _extract_intraday_session_date(pred: dict[str, Any]) -> str | None:
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    ts_candidates = [
        str(time_ctx.get("generated_at") or "").strip(),
        str(dp.get("as_of") or "").strip(),
        str(pred.get("created_at") or "").strip(),
    ]
    for raw in ts_candidates:
        if not raw:
            continue
        try:
            dt = datetime.fromisoformat(raw.replace(" ", "T").replace("Z", "+00:00"))
            if dt.tzinfo is not None:
                dt = dt.astimezone(CN_TZ)
            mins = dt.hour * 60 + dt.minute
            if dt.weekday() < 5 and (9 * 60 + 30) <= mins < (15 * 60):
                return dt.date().isoformat()
            return None
        except ValueError:
            continue
    return None


def resolve_intraday_generation_info(pred: dict[str, Any]) -> tuple[float, str] | None:
    session_date = _extract_intraday_session_date(pred)
    if not session_date:
        return None
    dp = pred.get("data_packet") or {}
    quote = dp.get("quote") or {}
    try:
        snap_price = float(quote.get("price") or 0)
    except (TypeError, ValueError):
        snap_price = 0.0
    if snap_price <= 0:
        return None
    return snap_price, session_date


def sanitize_bars_for_intraday_pred(
    window_bars: list[dict[str, Any]],
    pred: dict[str, Any],
) -> list[dict[str, Any]]:
    if not window_bars:
        return window_bars
    info = resolve_intraday_generation_info(pred)
    if not info:
        return window_bars
    snap_price, gen_date = info
    b0 = window_bars[0]
    if str(b0.get("date") or "")[:10] != gen_date:
        return window_bars
    b0_close = float(b0.get("close") or snap_price)
    cleaned_b0 = {
        **b0,
        "open": snap_price,
        "high": max(snap_price, b0_close),
        "low": min(snap_price, b0_close),
    }
    return [cleaned_b0, *window_bars[1:]]


def _enrich_daily_bars_change_and_turnover(
    all_bars: list[dict[str, Any]],
    *preds: dict[str, Any],
) -> list[dict[str, Any]]:
    if not all_bars:
        return all_bars
    for idx, b in enumerate(all_bars):
        if b.get("change_pct") is None and idx > 0:
            prev_c = float(all_bars[idx - 1].get("close") or 0)
            cur_c = float(b.get("close") or 0)
            if prev_c > 0 and cur_c > 0:
                b["change_pct"] = round(((cur_c - prev_c) / prev_c) * 100.0, 2)

    circ_mv = None
    ref_px = None
    for p in preds:
        q = ((p or {}).get("data_packet") or {}).get("quote") or {}
        if q.get("circ_mv_yi") and (q.get("price") or q.get("prev_close")):
            circ_mv = q.get("circ_mv_yi")
            ref_px = q.get("price") or q.get("prev_close")
            break
    enrich_bars_turnover(all_bars, circ_mv_yi=circ_mv, ref_price=ref_px)
    return all_bars


def resolve_review_after_date(pred: dict[str, Any]) -> str:
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    start_date = str(time_ctx.get("start_date") or "").strip()[:10]
    intraday_date = _extract_intraday_session_date(pred)
    latest_close = str(time_ctx.get("latest_close_date") or "").strip()
    if len(latest_close) >= 10:
        lc_iso = latest_close[:10]
        if len(start_date) == 10 and lc_iso >= start_date:
            try:
                return (date.fromisoformat(start_date) - timedelta(days=1)).isoformat()
            except ValueError:
                pass
        if intraday_date and lc_iso >= intraday_date:
            try:
                return (date.fromisoformat(intraday_date) - timedelta(days=1)).isoformat()
            except ValueError:
                pass
        return lc_iso

    tech_date = str((dp.get("technicals") or {}).get("as_of_date") or "").strip()
    if len(tech_date) >= 10:
        td_iso = tech_date[:10]
        anchor_same_day = start_date if (len(start_date) == 10 and td_iso >= start_date) else (
            intraday_date if (intraday_date and td_iso >= intraday_date) else ""
        )
        if anchor_same_day:
            try:
                return (date.fromisoformat(anchor_same_day) - timedelta(days=1)).isoformat()
            except ValueError:
                pass
        return td_iso

    created_raw = str(pred.get("created_at") or "").strip()
    try:
        dt = datetime.fromisoformat(created_raw.replace(" ", "T").replace("Z", "+00:00"))
        if dt.tzinfo is not None:
            dt = dt.astimezone(CN_TZ)
        if dt.weekday() < 5 and (dt.hour * 60 + dt.minute) < (15 * 60):
            return (dt.date() - timedelta(days=1)).isoformat()
        return dt.date().isoformat()
    except ValueError:
        return created_raw[:10]


def resolve_review_week_end_date(pred: dict[str, Any]) -> str | None:
    dp = pred.get("data_packet") or {}
    time_ctx = dp.get("time_ctx") or {}
    end_raw = str(time_ctx.get("end_date") or "").strip()
    if len(end_raw) >= 10:
        try:
            date.fromisoformat(end_raw[:10])
            return end_raw[:10]
        except ValueError:
            pass

    wk_text = str(pred.get("iso_week") or pred.get("week_label") or "").strip()
    m = re.search(r"(\d{4})-W(\d{1,2})", wk_text, re.IGNORECASE)
    if m:
        try:
            return date.fromisocalendar(int(m.group(1)), int(m.group(2)), 5).isoformat()
        except ValueError:
            pass

    after_str = resolve_review_after_date(pred)
    if len(after_str) >= 10:
        try:
            ad = date.fromisoformat(after_str[:10])
            next_d = ad + timedelta(days=1)
            while next_d.weekday() >= 5:
                next_d += timedelta(days=1)
            return (next_d + timedelta(days=4 - next_d.weekday())).isoformat()
        except ValueError:
            pass
    return None


def resolve_intraday_anchor_price(pred: dict[str, Any]) -> float | None:
    info = resolve_intraday_generation_info(pred)
    return info[0] if info else None


def ensure_natural_week_closed(week_end_date: str | None, now_dt: datetime | None = None) -> None:
    if not week_end_date or len(str(week_end_date)) < 10:
        return
    try:
        end_d = date.fromisoformat(str(week_end_date)[:10])
    except ValueError:
        return

    if now_dt is None:
        now_cn = datetime.now(CN_TZ)
    elif now_dt.tzinfo is not None:
        now_cn = now_dt.astimezone(CN_TZ)
    else:
        now_cn = now_dt

    if now_cn.date() < end_d:
        raise ValueError(
            f"本周交易尚未结束（收官日 {end_d.isoformat()}），请于周五 15:00 收盘后再执行最终周末复盘（盘中请使用【周中巡检】）"
        )
    if now_cn.date() == end_d and (now_cn.hour * 60 + now_cn.minute) < (15 * 60):
        raise ValueError(
            f"今日（{end_d.isoformat()}）尚未收盘，请于 15:00 正式收盘后再执行周末复盘"
        )


def _compute_ttl_expiry_date(ref_date_str: str | None, ttl_days: int) -> str:
    base_str = (ref_date_str or datetime.now(CN_TZ).strftime("%Y-%m-%d"))[:10]
    try:
        base_d = date.fromisoformat(base_str)
    except ValueError:
        base_d = datetime.now(CN_TZ).date()
    clamped = max(14, min(180, int(ttl_days or EMPIRICAL_MISS_TTL_DAYS)))
    return (base_d + timedelta(days=clamped)).isoformat()


def _format_empirical_miss_card(
    raw_card: Any,
    *,
    wk_iso: str,
    v1_pred: dict[str, Any],
    v1_actual_pct: float,
    v1_alpha_pct: float | None,
    ref_date_str: str,
) -> dict[str, Any] | None:
    """Sanitize one factual Empirical Miss Card [H#] when Python 3-Gate lock permits it."""
    if not isinstance(raw_card, dict):
        return None
    driver = str(raw_card.get("claimed_driver") or raw_card.get("failed_assumption") or "").strip()[:48]
    fact = str(raw_card.get("empirical_falsification") or raw_card.get("empirical_reality") or "").strip()[:180]
    if len(fact) < 12:
        return None
    if _DOGMATIC_IMPERATIVE_REJECT_RE.search(f"{driver} {fact}"):
        return None
    fact = _DOGMATIC_PHRASE_RE.sub("实证显示", fact)
    valid_cats = {"业务逻辑", "资金筹码", "财报事件", "板块联动", "风险控制"}
    cat = str(raw_card.get("category") or "业务逻辑").strip()
    if cat not in valid_cats:
        cat = "业务逻辑"

    p_dir = str(v1_pred.get("expected_direction") or "SIDEWAYS").upper()
    lo = v1_pred.get("expected_low_pct")
    hi = v1_pred.get("expected_high_pct")
    rng_s = f"[{float(lo):+.1f}%, {float(hi):+.1f}%]" if (lo is not None and hi is not None) else ""
    alpha_s = f"，超额Alpha {v1_alpha_pct:+.2f}%" if v1_alpha_pct is not None else ""
    drv_s = f"原假设「{driver}」" if driver else "原初判主逻辑"
    text = f"【{wk_iso} 实盘证伪档案】{drv_s}（预判 {p_dir} {rng_s}），实盘收 {v1_actual_pct:+.2f}%{alpha_s}；反证事实：{fact}"

    return {
        "lesson": text,
        "claimed_driver": driver,
        "empirical_falsification": fact,
        "category": cat,
        "scope": "STOCK",
        "confidence_tier": "EMPIRICAL_MISS",
        "memory_kind": "EMPIRICAL_MISS",
        "regime_tag": "实证错题",
        "ttl_days": EMPIRICAL_MISS_TTL_DAYS,
        "expires_at": _compute_ttl_expiry_date(ref_date_str, EMPIRICAL_MISS_TTL_DAYS),
    }


async def run_weekly_review(
    db: Database,
    prediction_id: int,
    actual_override: dict[str, Any] | None = None,
    gemini_client: GeminiClient | None = None,
    search_client: Any = None,
    now_dt: datetime | None = None,
    skip_fact_fetch: bool = False,
) -> dict[str, Any]:
    """Run V3.2 Zero-Harness-Debt Weekend Review anchored on `v1` with Matched-Boundary BSS and 3-Gate [H#] ledger."""
    clicked_pred = get_prediction_detail(db, prediction_id)
    code = clicked_pred["symbol"]
    name = clicked_pred["stock_name"]
    versions = clicked_pred.get("versions") or []
    dossier_ids = [int(v["id"]) for v in versions] or [prediction_id]

    full_versions = [
        clicked_pred if vid == prediction_id else get_prediction_detail(db, vid)
        for vid in dossier_ids
    ]
    full_versions.sort(key=lambda x: (int(x.get("version") or 1), int(x.get("id") or 0)))
    v1_pred = full_versions[0]
    final_pred = full_versions[-1]
    # Primary scoreboard record ALWAYS anchors on `v1_pred` to prevent Friday Minute-89 goalpost shifting!
    anchor_pred_id = int(v1_pred["id"])
    first_v3_pred = next(
        (vk for vk in full_versions if str(vk.get("architecture_ver") or "") == "stresstest_v3"),
        None,
    )
    audit_target_pred = first_v3_pred or final_pred

    from src.prompts_registry import parse_prompt_overrides

    all_settings = db.get_all_settings()
    prompt_overrides = parse_prompt_overrides(all_settings)
    search_provider_name = (all_settings.get("search_provider") or "gemini_search").strip().lower()
    from src.debate.engine import TokenTracker

    tracker = TokenTracker(search_provider=search_provider_name)
    if gemini_client is None:
        gemini_client, _, built_search = build_clients_from_settings(all_settings)
        if search_client is None:
            search_client = built_search

    v1_time_ctx = (v1_pred.get("data_packet") or {}).get("time_ctx") or {}
    target_days = max(1, min(5, int(v1_time_ctx.get("remaining_trading_days") or 5)))
    horizon_tier = "FULL_WEEK" if target_days >= 4 else "SHORT_WINDOW"
    week_end_date = resolve_review_week_end_date(v1_pred)
    review_after_date = resolve_review_after_date(v1_pred)
    bench_code, bench_name = resolve_benchmark_for_symbol(code)

    use_main_google_search = (
        bool(isinstance(gemini_client, GeminiClient) or getattr(gemini_client, "supports_native_search", False))
        and bool(getattr(gemini_client, "enable_search", False))
        and not skip_fact_fetch
        and actual_override is None
    )
    is_native_llm_search = (
        search_provider_name in {"gemini_search", "native_search"} or search_provider_name.endswith("_search")
    )
    use_fallback_pre_search = (
        not skip_fact_fetch
        and search_client is not None
        and getattr(search_client, "enabled", False)
        and (not use_main_google_search or not is_native_llm_search)
    )
    all_bars: list[dict[str, Any]] | None = None
    bench_bars: list[dict[str, Any]] | None = None
    intraweek_facts: list[dict[str, Any]] = []
    benchmark_pct: float | None = None

    if actual_override is not None:
        actual = {
            "status": "ok",
            "actual_open": float(actual_override["actual_open"]),
            "actual_close": float(actual_override["actual_close"]),
            "actual_high": float(actual_override["actual_high"]),
            "actual_low": float(actual_override["actual_low"]),
            "actual_pct": float(actual_override["actual_pct"]),
            "trading_days": int(actual_override.get("trading_days", target_days)),
            "base_close": float(actual_override.get("base_close") or actual_override["actual_open"]),
            "bars": actual_override.get("bars") or [],
        }
        if actual_override.get("benchmark_pct") is not None:
            benchmark_pct = float(actual_override["benchmark_pct"])
    else:
        ensure_natural_week_closed(week_end_date, now_dt=now_dt)
        fetch_coros: list[Any] = [
            fetch_tx_kline_async(code, period="day", count=260, adjust="qfq"),
            fetch_tx_kline_async(bench_code, period="day", count=260, adjust="none"),
        ]
        if not skip_fact_fetch:
            fetch_coros.append(
                collect_intraweek_facts(
                    code=code,
                    name=name,
                    after_date=review_after_date,
                    until_date=week_end_date,
                    search_client=search_client,
                    run_web_search=use_fallback_pre_search,
                )
            )
        gathered = await asyncio.gather(*fetch_coros, return_exceptions=True)
        kline_res = gathered[0] if isinstance(gathered[0], dict) else {"status": "failed"}
        if kline_res.get("status") != "ok":
            raise ValueError(kline_res.get("error") or "无法获取本周真实 K 线行情")
        all_bars = kline_res["bars"]
        _enrich_daily_bars_change_and_turnover(all_bars, final_pred, v1_pred)

        bench_res = gathered[1] if len(gathered) > 1 and isinstance(gathered[1], dict) else {"status": "failed"}
        if bench_res.get("status") == "ok" and bench_res.get("bars"):
            bench_bars = bench_res["bars"]

        if len(gathered) > 2 and isinstance(gathered[2], list):
            intraweek_facts = gathered[2]
        if use_fallback_pre_search:
            if hasattr(search_client, "drain_responses"):
                for sr in search_client.drain_responses():
                    tracker.add("review_web_search", sr)
                    billed = (
                        int(getattr(sr, "web_search_requests", 0) or 0)
                        if (sr.prompt_tokens > 0 or getattr(sr, "web_search_requests", 0))
                        else 1
                    )
                    if billed > 0:
                        tracker.add_search(billed, provider=getattr(search_client, "search_provider_id", "gemini_search"))
            elif len(gathered) > 2 and isinstance(gathered[2], list):
                tracker.add_search(1, provider=search_provider_name)

        actual = compute_window_performance_from_bars(
            all_bars,
            after_date=review_after_date,
            until_date=week_end_date,
            max_trading_days=target_days,
            anchor_price=resolve_intraday_anchor_price(v1_pred),
        )
        if actual.get("status") != "ok":
            raise ValueError(actual.get("error") or "无法获取本周真实 K 线行情")

        if bench_bars:
            bench_perf = compute_window_performance_from_bars(
                bench_bars,
                after_date=review_after_date,
                until_date=week_end_date,
                max_trading_days=target_days,
            )
            if bench_perf.get("status") == "ok":
                benchmark_pct = float(bench_perf["actual_pct"])

    alpha_pct = round(float(actual["actual_pct"]) - benchmark_pct, 2) if benchmark_pct is not None else None
    prev_bars_for_atr = [b for b in (all_bars or []) if b["date"] <= review_after_date]
    daily_atr_pct = extract_daily_atr_pct(v1_pred, prev_bars=prev_bars_for_atr)
    week_thresholds = compute_adaptive_hit_thresholds(daily_atr_pct, window_days=int(actual.get("trading_days") or target_days))

    per_version_eval: dict[int, dict[str, Any]] = {}
    for vk in full_versions:
        vid = int(vk["id"])
        vk_tc = (vk.get("data_packet") or {}).get("time_ctx") or {}
        vk_days = max(1, min(5, int(vk_tc.get("remaining_trading_days") or target_days)))
        vk_after = resolve_review_after_date(vk)
        vk_bench_pct = benchmark_pct
        vk_bars: list[dict[str, Any]] = actual.get("bars") or []

        vk_intraday = resolve_intraday_generation_info(vk)
        if all_bars is not None:
            vk_perf = compute_window_performance_from_bars(
                all_bars,
                after_date=vk_after,
                until_date=week_end_date,
                max_trading_days=vk_days,
                anchor_price=vk_intraday[0] if vk_intraday else None,
            )
            if vk_perf.get("status") == "ok":
                vk_pct = float(vk_perf["actual_pct"])
                vk_base = vk_perf.get("base_close")
                vk_bars = vk_perf.get("bars") or []
                vk_days_real: int | float = int(vk_perf.get("trading_days") or vk_days)
                if vk_intraday and vk_bars and str(vk_bars[0].get("date") or "")[:10] == vk_intraday[1]:
                    vk_days_real = max(0.5, float(vk_days_real) - 0.5)
            else:
                vk_pct = float(actual["actual_pct"])
                vk_base = actual.get("base_close")
                vk_days_real = int(actual.get("trading_days") or vk_days)

            if bench_bars:
                b_perf_k = compute_window_performance_from_bars(
                    bench_bars,
                    after_date=vk_after,
                    until_date=week_end_date,
                    max_trading_days=vk_days,
                )
                if b_perf_k.get("status") == "ok":
                    vk_bench_pct = float(b_perf_k["actual_pct"])
        else:
            vk_pct = float(actual["actual_pct"])
            vk_base = actual.get("base_close")
            vk_days_real = int(actual.get("trading_days") or vk_days)

        vk_atr = extract_daily_atr_pct(vk, prev_bars=prev_bars_for_atr) or daily_atr_pct
        d_hit, r_hit = evaluate_objective_hit(
            vk,
            vk_pct,
            benchmark_pct=vk_bench_pct,
            daily_atr_pct=vk_atr,
            window_days=vk_days_real,
        )
        vk_bars_for_path = sanitize_bars_for_intraday_pred(vk_bars, vk)
        vk_path = evaluate_path_execution(vk, vk_bars_for_path, vk_base)
        vk_geom = evaluate_corridor_geometry(vk, vk_path, vk_bars_for_path, vk_base, vk_atr, vk_days_real)
        vk_cal = evaluate_popperian_calibration(
            vk,
            vk_pct,
            stock_bars=all_bars,
            before_date=vk_after,
            horizon_days=vk_days,
        )
        if vk_cal is not None:
            vk_cal["evaluated_version"] = vk.get("version")
            vk_cal["evaluated_horizon_days"] = vk_days
        per_version_eval[vid] = {
            "window_actual_pct": vk_pct,
            "window_benchmark_pct": vk_bench_pct,
            "window_alpha_pct": round(vk_pct - vk_bench_pct, 2) if vk_bench_pct is not None else None,
            "base_price": vk_base,
            "horizon_days": vk_days,
            "direction_hit": d_hit,
            "range_hit": r_hit,
            "path_audit": vk_path,
            "corridor_geometry": vk_geom,
            "popperian_calibration": vk_cal,
        }

    v1_eval = per_version_eval[int(v1_pred["id"])]
    final_eval = per_version_eval[int(final_pred["id"])]
    v1_dir_hit, v1_rng_hit = int(v1_eval["direction_hit"]), int(v1_eval["range_hit"])
    # Lock primary scoreboard hits strictly to `v1_pred` (eliminates Friday half-day goalpost shifting!)
    direction_hit, range_hit = v1_dir_hit, v1_rng_hit
    final_days = int(final_eval["horizon_days"])

    revision_outcome = classify_revision_value_add(
        has_revisions=len(full_versions) > 1,
        v1_dir_hit=v1_dir_hit,
        v1_rng_hit=v1_rng_hit,
        final_dir_hit=int(final_eval["direction_hit"]),
        final_rng_hit=int(final_eval["range_hit"]),
        v1_days=target_days,
        final_days=final_days,
    )
    week_path_audit = v1_eval["path_audit"]
    week_corridor_geometry = v1_eval["corridor_geometry"]

    # Primary calibration prefers `v1`'s 3-regime calibration; on transition weeks where `v1` was mad_v2,
    # expose the earliest V3 version's window calibration transparently without altering v1's win rate!
    primary_popperian_cal = v1_eval.get("popperian_calibration") or (
        per_version_eval[int(first_v3_pred["id"])].get("popperian_calibration") if first_v3_pred else None
    )

    miss_gate = check_empirical_miss_gate(
        target_days=target_days,
        v1_dir_hit=bool(v1_dir_hit),
        v1_rng_hit=bool(v1_rng_hit),
        v1_pred_dir=str(v1_pred.get("expected_direction") or "SIDEWAYS"),
        benchmark_pct=benchmark_pct,
        alpha_pct=alpha_pct,
        popperian_cal=v1_eval.get("popperian_calibration"),
    )

    daily_tape = [
        {
            "date": b.get("date"),
            "open": b.get("open"),
            "high": b.get("high"),
            "low": b.get("low"),
            "close": b.get("close"),
            "change_pct": b.get("change_pct"),
            "turnover_pct": b.get("turnover_pct"),
        }
        for b in (actual.get("bars") or [])
    ]

    trajectory = []
    for vk in full_versions:
        vid = int(vk["id"])
        ev = per_version_eval[vid]
        j2_k = vk.get("arbiter") or vk.get("judge_r2") or {}
        trajectory.append(
            {
                "version": vk.get("version"),
                "architecture_ver": vk.get("architecture_ver") or "mad_v2",
                "created_at": str(vk.get("created_at") or "")[:16],
                "week_label": vk.get("week_label"),
                "lights_rating": vk.get("lights_rating"),
                "expected_direction": vk.get("expected_direction"),
                "expected_range_pct": [vk.get("expected_low_pct"), vk.get("expected_high_pct")],
                "support_price": vk.get("support_price"),
                "resistance_price": vk.get("resistance_price"),
                "confidence": vk.get("confidence"),
                "verdict_summary": str(j2_k.get("verdict_summary") or j2_k.get("revision_reason") or "").strip(),
                "window_base_price": ev["base_price"],
                "window_actual_pct": ev["window_actual_pct"],
                "window_benchmark_pct": ev["window_benchmark_pct"],
                "window_alpha_pct": ev["window_alpha_pct"],
                "window_direction_hit": bool(ev["direction_hit"]),
                "window_range_hit": bool(ev["range_hit"]),
                "path_verdict": ev["path_audit"]["label"],
                "corridor_geometry": ev["corridor_geometry"],
                "popperian_calibration": ev.get("popperian_calibration"),
            }
        )

    ref_day_for_ttl = (week_end_date or (now_dt.strftime("%Y-%m-%d") if now_dt else now_iso()[:10]))[:10]
    with db.connect() as conn:
        expire_stale_memories_in_conn(conn, today_str=ref_day_for_ttl)

    review_prompt = json.dumps(
        {
            "stock": f"{name}({code})",
            "week_label": v1_pred["week_label"],
            "iso_week": v1_pred.get("iso_week") or final_pred.get("iso_week") or "",
            "horizon_tier": horizon_tier,
            "week_window": {
                "after_date": review_after_date,
                "until_date": week_end_date or "",
            },
            "benchmark": {
                "symbol": bench_code,
                "name": bench_name,
                "benchmark_pct": benchmark_pct,
                "excess_alpha_pct": alpha_pct,
            },
            "atr_volatility_thresholds": week_thresholds,
            "daily_price_tape": daily_tape,
            "path_audit": week_path_audit,
            "corridor_geometry": week_corridor_geometry,
            "revision_value_add": revision_outcome,
            "empirical_miss_gate": miss_gate,
            "intraweek_facts": intraweek_facts,
            "version_trajectory": trajectory,
            "v1_initial_anchor": {
                "version": v1_pred["version"],
                "architecture_ver": v1_pred.get("architecture_ver") or "mad_v2",
                "lights_rating": v1_pred["lights_rating"],
                "expected_direction": v1_pred["expected_direction"],
                "expected_range_pct": [v1_pred["expected_low_pct"], v1_pred["expected_high_pct"]],
                "v1_window_actual_pct": v1_eval["window_actual_pct"],
                "v1_direction_hit": bool(v1_dir_hit),
                "v1_range_hit": bool(v1_rng_hit),
            },
            "prediction": {
                "version": audit_target_pred["version"],
                "architecture_ver": audit_target_pred.get("architecture_ver") or "mad_v2",
                "lights_rating": audit_target_pred["lights_rating"],
                "expected_direction": audit_target_pred["expected_direction"],
                "expected_low_pct": audit_target_pred["expected_low_pct"],
                "expected_high_pct": audit_target_pred["expected_high_pct"],
                "confidence": audit_target_pred["confidence"],
                "support_price": audit_target_pred["support_price"],
                "resistance_price": audit_target_pred["resistance_price"],
                "invalidation_triggers": audit_target_pred["invalidation_triggers"],
                "thesis": audit_target_pred.get("thesis"),
                "stress_test": audit_target_pred.get("stress_test"),
                "arbiter": audit_target_pred.get("arbiter"),
                "bull_r1": v1_pred.get("bull_r1") or final_pred.get("bull_r1"),
                "bear_r1": v1_pred.get("bear_r1") or final_pred.get("bear_r1"),
                "bull_r2": v1_pred.get("bull_r2") or final_pred.get("bull_r2"),
                "bear_r2": v1_pred.get("bear_r2") or final_pred.get("bear_r2"),
                "judge_r2": v1_pred.get("judge_r2") or final_pred.get("judge_r2"),
                "midweek_checks": final_pred.get("midweek_checks"),
            },
            "popperian_calibration": primary_popperian_cal,
            "actual_week_result": {
                **{k: v for k, v in actual.items() if k != "bars"},
                "benchmark_name": bench_name,
                "benchmark_pct": benchmark_pct,
                "alpha_pct": alpha_pct,
                "final_version_window_actual_pct": final_eval["window_actual_pct"],
                "direction_hit": bool(direction_hit),
                "range_hit": bool(range_hit),
                "v1_direction_hit": bool(v1_dir_hit),
                "v1_range_hit": bool(v1_rng_hit),
            },
        },
        ensure_ascii=False,
    )

    rev_sys_prompt = build_weekly_review_system_prompt(
        prompt_overrides,
        use_google_search=use_main_google_search,
        provider_id=str(getattr(gemini_client, "provider_id", "gemini") or "gemini"),
    )
    resp = await gemini_client.generate(
        system_prompt=rev_sys_prompt,
        user_prompt=review_prompt,
        temperature=0.2,
        use_google_search=use_main_google_search,
        json_mode=not use_main_google_search,
    )
    tracker.add("weekly_review", resp)
    try:
        parsed = extract_json_object(resp.text)
    except ValueError:
        fix_resp = await gemini_client.generate(
            system_prompt="你是严格的 JSON 格式化器。将输入内容无损整理为一个合法 JSON 对象，不加任何解释。",
            user_prompt=resp.text,
            temperature=0.0,
            use_google_search=False,
            json_mode=True,
        )
        tracker.add("weekly_review_json_fix", fix_resp)
        parsed = extract_json_object(fix_resp.text)

    resp_gs = getattr(resp, "grounding_sources", []) or []
    seen_wv_title_cores: set[str] = {
        _normalize_fact_core(str(f.get("title") or ""), stock_name=name, code=code)[:28]
        for f in intraweek_facts
        if isinstance(f, dict) and f.get("title")
    } - {""}
    seen_wv_snip_grams: list[Any] = [
        (
            _char_ngrams(_normalize_fact_core(str(f.get("snippet") or ""), stock_name=name, code=code)[:110], 4),
            _extract_numeric_tokens(f"{f.get('title') or ''} {f.get('snippet') or ''}", code=code),
        )
        for f in intraweek_facts
        if isinstance(f, dict) and f.get("kind") != "公司公告" and len(str(f.get("snippet") or "")) >= 14
    ]
    used_gs_urls = {str(f.get("url") or "").strip() for f in intraweek_facts if isinstance(f, dict) and f.get("url")}
    assigned_wv_gs_urls: set[str] = set(used_gs_urls)

    def _wv_date_in_window(dt_str: str) -> bool:
        m_dt = re.search(r"(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})", str(dt_str or ""))
        if not m_dt:
            return True
        d_iso = f"{int(m_dt.group(1)):04d}-{int(m_dt.group(2)):02d}-{int(m_dt.group(3)):02d}"
        if review_after_date and d_iso <= review_after_date:
            return False
        if week_end_date and d_iso > week_end_date:
            return False
        return True

    added_wv_count = 0
    for wv in (parsed.get("web_verifications") or [])[:6]:
        if not isinstance(wv, dict):
            continue
        t = str(wv.get("title") or "").strip()
        w_snip = str(wv.get("snippet") or "").strip()
        w_dt = str(wv.get("date") or "").strip()[:16]
        if not t or not _wv_date_in_window(w_dt):
            continue
        if _is_robo_listicle_news(t, w_snip, stock_name=name, code=code):
            continue
        if _is_near_duplicate_fact(
            t, w_snip, seen_wv_title_cores, seen_wv_snip_grams, stock_name=name, code=code
        ):
            continue
        w_site = str(wv.get("site") or "Google Search").strip()
        w_dom = str(wv.get("domain") or "").strip()
        w_url = str(wv.get("url") or "").strip()
        if not w_url or not w_url.startswith(("http://", "https://")):
            w_url = _match_grounding_url(w_site, resp_gs, domain=w_dom, prefer_unused=assigned_wv_gs_urls)
        if w_url:
            used_gs_urls.add(w_url)
        intraweek_facts.append(
            {
                "kind": "主模型联网求证",
                "title": t,
                "snippet": w_snip[:220],
                "date": w_dt,
                "url": w_url,
                "source": w_site,
                "is_risk_flag": False,
            }
        )
        added_wv_count += 1

    if added_wv_count == 0:
        for gs in resp_gs[:4]:
            if not isinstance(gs, dict):
                continue
            g_url = str(gs.get("url") or "").strip()
            g_title = str(gs.get("title") or "").strip()
            if not g_url or g_url in used_gs_urls or _BARE_DOMAIN_RE.match(g_title):
                continue
            used_gs_urls.add(g_url)
            intraweek_facts.append(
                {
                    "kind": "主模型联网求证",
                    "title": f"Google 联网检索来源（{g_title}）" if g_title else g_url,
                    "snippet": "",
                    "date": "",
                    "url": g_url,
                    "source": g_title or "Google Search",
                    "is_risk_flag": False,
                }
            )

    attr_bucket = str(parsed.get("attribution_bucket") or "ENDOGENOUS_THESIS").strip().upper()
    if attr_bucket not in _ATTRIBUTION_LABELS:
        attr_bucket = "ENDOGENOUS_THESIS"

    stress_audit: list[dict[str, str]] = []
    if isinstance(parsed.get("stress_audit"), list):
        for sa in parsed["stress_audit"][:6]:
            if not isinstance(sa, dict):
                continue
            pid = str(sa.get("pillar_id") or "").strip().upper()
            if not pid:
                continue
            sv = str(sa.get("stress_verdict") or "SURVIVED").strip().upper()
            if sv not in {"SURVIVED", "WEAKENED", "FALSIFIED"}:
                sv = "WEAKENED"
            oc = str(sa.get("outcome") or "TRUE_SURVIVAL").strip().upper()
            if oc not in _STRESS_OUTCOME_LABELS:
                oc = "TRUE_SURVIVAL" if sv == "SURVIVED" else "TRUE_KILL"
            stress_audit.append(
                {
                    "pillar_id": pid,
                    "stress_verdict": sv,
                    "outcome": oc,
                    "outcome_label": _STRESS_OUTCOME_LABELS[oc],
                    "note": str(sa.get("note") or "").strip()[:100],
                }
            )

    # Secondary miss check: even if v1 range barely held, a MISSED_BLINDSPOT on a >=3d horizon with negative alpha may qualify
    has_blindspot_miss = bool(
        target_days >= 3
        and not bool(v1_dir_hit)
        and any(sa["outcome"] in {"MISSED_BLINDSPOT", "FALSE_KILL"} for sa in stress_audit)
    )
    effective_allow_card = bool(
        (miss_gate["allow_card"] or has_blindspot_miss)
        and attr_bucket == "ENDOGENOUS_THESIS"
    )

    wk_raw = str(v1_pred.get("iso_week") or final_pred.get("iso_week") or v1_pred["week_label"])
    m_wk_iso = re.search(r"(\d{4}-W\d{1,2})", wk_raw, re.IGNORECASE)
    wk_iso = f"{m_wk_iso.group(1)[:6]}{int(m_wk_iso.group(1)[6:]):02d}" if m_wk_iso else wk_raw[:8]

    empirical_card: dict[str, Any] | None = None
    if effective_allow_card:
        empirical_card = _format_empirical_miss_card(
            parsed.get("falsified_causal_card"),
            wk_iso=wk_iso,
            v1_pred=v1_pred,
            v1_actual_pct=float(actual["actual_pct"]),
            v1_alpha_pct=alpha_pct,
            ref_date_str=ref_day_for_ttl,
        )
    lessons = [empirical_card] if empirical_card else []

    bull_score, bear_score, judge_score = compute_deterministic_role_scores(
        direction_hit=bool(direction_hit),
        range_hit=bool(range_hit),
        popperian_cal=primary_popperian_cal,
        stress_audit=stress_audit,
        whipsaw=bool(week_path_audit.get("stop_whipsaw_risk")),
    )

    review_md = str(parsed.get("review_markdown") or "")
    ts = now_iso()

    per_version_eval_list = []
    for vk in full_versions:
        vid = int(vk["id"])
        ev = per_version_eval[vid]
        j2_k = vk.get("arbiter") or vk.get("judge_r2") or {}
        per_version_eval_list.append(
            {
                "id": vid,
                "version": vk.get("version"),
                "architecture_ver": vk.get("architecture_ver") or "mad_v2",
                "created_at": str(vk.get("created_at") or "")[:16],
                "lights_rating": vk.get("lights_rating"),
                "expected_direction": vk.get("expected_direction"),
                "expected_low_pct": vk.get("expected_low_pct"),
                "expected_high_pct": vk.get("expected_high_pct"),
                "support_price": vk.get("support_price"),
                "resistance_price": vk.get("resistance_price"),
                "confidence": vk.get("confidence"),
                "verdict_summary": str(j2_k.get("verdict_summary") or j2_k.get("revision_reason") or "").strip(),
                "base_price": ev["base_price"],
                "horizon_days": ev["horizon_days"],
                "window_actual_pct": ev["window_actual_pct"],
                "window_benchmark_pct": ev["window_benchmark_pct"],
                "window_alpha_pct": ev["window_alpha_pct"],
                "direction_hit": bool(ev["direction_hit"]),
                "range_hit": bool(ev["range_hit"]),
                "path_audit": ev["path_audit"],
                "corridor_geometry": ev["corridor_geometry"],
                "popperian_calibration": ev.get("popperian_calibration"),
            }
        )

    final_arch_ver = str(audit_target_pred.get("architecture_ver") or "mad_v2")
    analytics_payload = {
        "review_engine_ver": "zero_debt_v32",
        "architecture_ver": final_arch_ver,
        "horizon_tier": horizon_tier,
        "attribution_bucket": attr_bucket,
        "attribution_label": _ATTRIBUTION_LABELS[attr_bucket],
        "empirical_miss_gate": {
            **miss_gate,
            "effective_allow_card": effective_allow_card,
            "card_written": empirical_card is not None,
        },
        "role_scores": {
            "architecture_ver": final_arch_ver,
            "deterministic": True,
            "thesis_score": bull_score,
            "stress_score": bear_score,
            "arbiter_score": judge_score,
        },
        "popperian_calibration": primary_popperian_cal,
        "v1_popperian_calibration": v1_eval.get("popperian_calibration"),
        "final_popperian_calibration": final_eval.get("popperian_calibration"),
        "stress_audit": stress_audit,
        "benchmark_symbol": bench_code,
        "benchmark_name": bench_name,
        "benchmark_pct": benchmark_pct,
        "alpha_pct": alpha_pct,
        "atr_thresholds": week_thresholds,
        "path_audit": week_path_audit,
        "corridor_geometry": week_corridor_geometry,
        "revision_outcome": revision_outcome,
        "v1_window_actual_pct": v1_eval["window_actual_pct"],
        "v1_direction_hit": bool(v1_dir_hit),
        "v1_range_hit": bool(v1_rng_hit),
        "final_version": final_pred.get("version"),
        "final_window_actual_pct": final_eval["window_actual_pct"],
        "final_direction_hit": bool(final_eval["direction_hit"]),
        "final_range_hit": bool(final_eval["range_hit"]),
        "per_version_eval": per_version_eval_list,
        "memory_audits": [],
        "daily_tape": daily_tape,
        "intraweek_facts": intraweek_facts,
        "token_usage": tracker.summary(),
    }

    with db.connect() as conn:
        # 1. Replace any previous review & its empirical card in this natural-week dossier idempotently
        ph = ",".join("?" for _ in dossier_ids)
        old_rv_rows = conn.execute(
            f"SELECT id FROM weekly_reviews WHERE prediction_id IN ({ph})", dossier_ids
        ).fetchall()
        old_rv_ids = [int(r["id"]) for r in old_rv_rows]
        if old_rv_ids:
            rv_ph = ",".join("?" for _ in old_rv_ids)
            conn.execute(f"DELETE FROM stock_memories WHERE source_review_id IN ({rv_ph})", old_rv_ids)
            conn.execute(f"DELETE FROM weekly_reviews WHERE id IN ({rv_ph})", old_rv_ids)

        cur = conn.execute(
            """
            INSERT INTO weekly_reviews (
                prediction_id, symbol, week_label, horizon_tier,
                actual_open, actual_close, actual_high, actual_low, actual_pct,
                direction_hit, range_hit, v1_direction_hit, v1_range_hit,
                benchmark_symbol, benchmark_pct, alpha_pct,
                bull_score, bear_score, judge_score,
                review_markdown, lessons_json, analytics_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                anchor_pred_id,
                code,
                v1_pred["week_label"],
                horizon_tier,
                actual["actual_open"],
                actual["actual_close"],
                actual["actual_high"],
                actual["actual_low"],
                actual["actual_pct"],
                direction_hit,
                range_hit,
                v1_dir_hit,
                v1_rng_hit,
                bench_code,
                benchmark_pct,
                alpha_pct,
                bull_score,
                bear_score,
                judge_score,
                review_md,
                json.dumps(lessons, ensure_ascii=False),
                json.dumps(analytics_payload, ensure_ascii=False),
                ts,
            ),
        )
        review_id = int(cur.lastrowid)

        # 2. Insert stock-specific Empirical Miss Card [H#] ONLY when 3-Gate lock passed (strict FIFO <= 3, 90d expiry)
        if empirical_card is not None:
            conn.execute(
                """
                INSERT INTO stock_memories (
                    symbol, source_review_id, lesson, category, confidence_tier, memory_kind,
                    regime_tag, origin_week, validated_weeks_json, expires_at, status_note, active, created_at
                ) VALUES (?, ?, ?, ?, 'EMPIRICAL_MISS', 'EMPIRICAL_MISS', '实证错题', ?, '[]', ?, '90日有效期 · 满3条自动FIFO滚动', 1, ?)
                """,
                (
                    code,
                    review_id,
                    empirical_card["lesson"],
                    empirical_card["category"],
                    wk_iso,
                    empirical_card["expires_at"],
                    ts,
                ),
            )
            active_emp = conn.execute(
                """
                SELECT id FROM stock_memories
                WHERE symbol = ? AND active = 1 AND memory_kind = 'EMPIRICAL_MISS'
                ORDER BY origin_week DESC, id DESC
                """,
                (code,),
            ).fetchall()
            if len(active_emp) > MAX_EMPIRICAL_MISS_CARDS_PER_STOCK:
                overflow_ids = [int(r["id"]) for r in active_emp[MAX_EMPIRICAL_MISS_CARDS_PER_STOCK:]]
                ov_ph = ",".join("?" for _ in overflow_ids)
                conn.execute(
                    f"UPDATE stock_memories SET active = 0, status_note = '超出单股3张近期错题卡上限，FIFO自动滚动归档' WHERE id IN ({ov_ph})",
                    overflow_ids,
                )

    db.record_usage_event(
        op_type="REVIEW",
        op_label="复盘",
        symbol=code,
        stock_name=name,
        ref_id=review_id,
        token_usage=analytics_payload["token_usage"],
        created_at=ts,
    )

    return {
        "id": review_id,
        "prediction_id": anchor_pred_id,
        "symbol": code,
        "stock_name": name,
        "week_label": v1_pred["week_label"],
        "horizon_tier": horizon_tier,
        "actual_open": actual["actual_open"],
        "actual_close": actual["actual_close"],
        "actual_high": actual["actual_high"],
        "actual_low": actual["actual_low"],
        "actual_pct": actual["actual_pct"],
        "direction_hit": bool(direction_hit),
        "range_hit": bool(range_hit),
        "v1_direction_hit": bool(v1_dir_hit),
        "v1_range_hit": bool(v1_rng_hit),
        "benchmark_symbol": bench_code,
        "benchmark_pct": benchmark_pct,
        "alpha_pct": alpha_pct,
        "bull_score": bull_score,
        "bear_score": bear_score,
        "judge_score": judge_score,
        "review_markdown": review_md,
        "lessons": lessons,
        "analytics": analytics_payload,
    }


def get_review_scoreboard(db: Database, symbol: str | None = None, today_str: str | None = None) -> dict[str, Any]:
    with db.connect() as conn:
        expire_stale_memories_in_conn(conn, today_str=today_str)
        if symbol:
            reviews = conn.execute(
                """
                SELECT wr.*, w.name AS stock_name, p.architecture_ver, p.lights_rating, p.expected_direction,
                       p.expected_low_pct, p.expected_high_pct, p.version
                FROM weekly_reviews wr
                LEFT JOIN watchlist w ON w.symbol = wr.symbol
                LEFT JOIN predictions p ON p.id = wr.prediction_id
                WHERE wr.symbol = ?
                ORDER BY wr.id DESC LIMIT 50
                """,
                (symbol,),
            ).fetchall()
            memories = conn.execute(
                """
                SELECT m.*, w.name AS stock_name
                FROM stock_memories m
                LEFT JOIN watchlist w ON w.symbol = m.symbol
                WHERE m.symbol = ? AND m.memory_kind = 'EMPIRICAL_MISS'
                ORDER BY m.active DESC, m.origin_week DESC, m.id DESC LIMIT 30
                """,
                (symbol,),
            ).fetchall()
        else:
            reviews = conn.execute(
                """
                SELECT wr.*, w.name AS stock_name, p.architecture_ver, p.lights_rating, p.expected_direction,
                       p.expected_low_pct, p.expected_high_pct, p.version
                FROM weekly_reviews wr
                LEFT JOIN watchlist w ON w.symbol = wr.symbol
                LEFT JOIN predictions p ON p.id = wr.prediction_id
                ORDER BY wr.id DESC LIMIT 50
                """
            ).fetchall()
            memories = conn.execute(
                """
                SELECT m.*, w.name AS stock_name
                FROM stock_memories m
                LEFT JOIN watchlist w ON w.symbol = m.symbol
                WHERE m.memory_kind = 'EMPIRICAL_MISS'
                ORDER BY m.active DESC, m.origin_week DESC, m.id DESC LIMIT 50
                """
            ).fetchall()

    review_list = []
    for r in reviews:
        d = dict(r)
        try:
            d["lessons"] = json.loads(d.get("lessons_json") or "[]")
        except Exception:
            d["lessons"] = []
        try:
            d["analytics"] = json.loads(d.get("analytics_json") or "{}")
        except Exception:
            d["analytics"] = {}
        if not d.get("horizon_tier"):
            d["horizon_tier"] = str((d["analytics"] or {}).get("horizon_tier") or "FULL_WEEK")
        review_list.append(d)

    total = len(review_list)
    full_week_reviews = [r for r in review_list if str(r.get("horizon_tier") or "FULL_WEEK") == "FULL_WEEK"]
    short_window_reviews = [r for r in review_list if str(r.get("horizon_tier") or "") == "SHORT_WINDOW"]
    primary_pool = full_week_reviews if full_week_reviews else review_list

    if total > 0:
        p_tot = len(primary_pool)
        v1_dir_hits = sum(
            1
            for r in primary_pool
            if (r["v1_direction_hit"] if r.get("v1_direction_hit") is not None else r["direction_hit"])
        )
        v1_rng_hits = sum(
            1
            for r in primary_pool
            if (r["v1_range_hit"] if r.get("v1_range_hit") is not None else r["range_hit"])
        )
        v1_dir_hit_rate = round(v1_dir_hits / p_tot * 100.0, 1)
        v1_range_hit_rate = round(v1_rng_hits / p_tot * 100.0, 1)
        dir_hit_rate = round(sum(1 for r in review_list if r["direction_hit"]) / total * 100.0, 1)
        range_hit_rate = round(sum(1 for r in review_list if r["range_hit"]) / total * 100.0, 1)

        alphas = [float(r["alpha_pct"]) for r in primary_pool if r.get("alpha_pct") is not None]
        avg_alpha_pct = round(sum(alphas) / len(alphas), 2) if alphas else None

        revised_weeks = positive_revisions = negative_revisions = 0
        true_kills = false_kills = true_survivals = missed_blindspots = 0
        brier_vals: list[float] = []
        prior_brier_vals: list[float] = []
        delta_brier_vals: list[float] = []

        for r in review_list:
            an = r.get("analytics") or {}
            ro = an.get("revision_outcome") or {}
            code_ro = ro.get("code") or ""
            if code_ro and code_ro not in {"SINGLE_V1", "TACTICAL_CLOSING_UPDATE"}:
                revised_weeks += 1
                if code_ro == "POSITIVE_FIX":
                    positive_revisions += 1
                elif code_ro == "NEGATIVE_NOISE":
                    negative_revisions += 1
            cal = an.get("popperian_calibration")
            if isinstance(cal, dict) and cal.get("brier_score") is not None:
                b_post = float(cal["brier_score"])
                brier_vals.append(b_post)
                if cal.get("brier_matched_prior") is not None:
                    b_pri = float(cal["brier_matched_prior"])
                    prior_brier_vals.append(b_pri)
                    delta_brier_vals.append(b_pri - b_post)
            for sa in (an.get("stress_audit") or []):
                if not isinstance(sa, dict):
                    continue
                oc = str(sa.get("outcome") or "")
                if oc == "TRUE_KILL":
                    true_kills += 1
                elif oc == "FALSE_KILL":
                    false_kills += 1
                elif oc == "TRUE_SURVIVAL":
                    true_survivals += 1
                elif oc == "MISSED_BLINDSPOT":
                    missed_blindspots += 1

        avg_bull = round(sum(float(r["bull_score"] or 0) for r in review_list) / total, 1)
        avg_bear = round(sum(float(r["bear_score"] or 0) for r in review_list) / total, 1)
        avg_judge = round(sum(float(r["judge_score"] or 0) for r in review_list) / total, 1)
        avg_brier_score = round(sum(brier_vals) / len(brier_vals), 3) if brier_vals else None
        avg_delta_brier = round(sum(delta_brier_vals) / len(delta_brier_vals), 3) if delta_brier_vals else None
        calibrated_reviews_count = len(brier_vals)
        pooled_bss = (
            round(1.0 - (sum(brier_vals) / max(0.08 * len(prior_brier_vals), sum(prior_brier_vals))), 3)
            if len(prior_brier_vals) >= MIN_CALIBRATION_WEEKS and len(prior_brier_vals) == len(brier_vals)
            else None
        )
    else:
        dir_hit_rate = range_hit_rate = v1_dir_hit_rate = v1_range_hit_rate = 0.0
        avg_bull = avg_bear = avg_judge = 0.0
        avg_alpha_pct = avg_brier_score = avg_delta_brier = pooled_bss = None
        calibrated_reviews_count = 0
        revised_weeks = positive_revisions = negative_revisions = 0
        true_kills = false_kills = true_survivals = missed_blindspots = 0

    telemetry = build_stock_calibration_telemetry(db, symbol) if symbol else None

    return {
        "stats": {
            "total_reviews": total,
            "full_week_reviews": len(full_week_reviews),
            "short_window_reviews": len(short_window_reviews),
            "direction_hit_rate_pct": dir_hit_rate,
            "range_hit_rate_pct": range_hit_rate,
            "v1_direction_hit_rate_pct": v1_dir_hit_rate,
            "v1_range_hit_rate_pct": v1_range_hit_rate,
            "avg_alpha_pct": avg_alpha_pct,
            "avg_brier_score": avg_brier_score,
            "avg_delta_brier": avg_delta_brier,
            "pooled_bss": pooled_bss,
            "min_sample_reached": total >= MIN_CALIBRATION_WEEKS,
            "calibrated_reviews_count": calibrated_reviews_count,
            "stress_confusion": {
                "true_kills": true_kills,
                "false_kills": false_kills,
                "true_survivals": true_survivals,
                "missed_blindspots": missed_blindspots,
            },
            "credibility_tier": (telemetry or {}).get("credibility_tier"),
            "credibility_label": (telemetry or {}).get("credibility_label"),
            "revised_weeks": revised_weeks,
            "positive_revisions": positive_revisions,
            "negative_revisions": negative_revisions,
            "avg_bull_score": avg_bull,
            "avg_bear_score": avg_bear,
            "avg_judge_score": avg_judge,
        },
        "reviews": review_list,
        "memories": [dict(m) for m in memories],
    }


async def repair_existing_reviews_deterministic(db: Database) -> dict[str, Any]:
    """Recompute deterministic K-line windows (260d matched-boundary BSS, v1 anchor, corridor geometry) in-place."""
    search_provider_name = (db.get_all_settings().get("search_provider") or "gemini_search").strip().lower()
    with db.connect() as conn:
        rows = conn.execute("SELECT id, prediction_id, symbol, analytics_json FROM weekly_reviews ORDER BY id ASC").fetchall()

    repaired: list[dict[str, Any]] = []
    for row in rows:
        rv_id = int(row["id"])
        pred_id = int(row["prediction_id"])
        try:
            clicked_pred = get_prediction_detail(db, pred_id)
        except Exception:
            continue
        code = clicked_pred["symbol"]
        name = clicked_pred["stock_name"]
        versions = clicked_pred.get("versions") or []
        dossier_ids = [int(v["id"]) for v in versions] or [pred_id]
        full_versions = [
            clicked_pred if vid == pred_id else get_prediction_detail(db, vid)
            for vid in dossier_ids
        ]
        full_versions.sort(key=lambda x: (int(x.get("version") or 1), int(x.get("id") or 0)))
        v1_pred = full_versions[0]
        final_pred = full_versions[-1]
        anchor_pred_id = int(v1_pred["id"])
        first_v3_pred = next(
            (vk for vk in full_versions if str(vk.get("architecture_ver") or "") == "stresstest_v3"),
            None,
        )

        v1_time_ctx = (v1_pred.get("data_packet") or {}).get("time_ctx") or {}
        target_days = max(1, min(5, int(v1_time_ctx.get("remaining_trading_days") or 5)))
        horizon_tier = "FULL_WEEK" if target_days >= 4 else "SHORT_WINDOW"
        week_end_date = resolve_review_week_end_date(v1_pred)
        review_after_date = resolve_review_after_date(v1_pred)
        bench_code, bench_name = resolve_benchmark_for_symbol(code)

        kline_res, bench_res = await asyncio.gather(
            fetch_tx_kline_async(code, period="day", count=260, adjust="qfq"),
            fetch_tx_kline_async(bench_code, period="day", count=260, adjust="none"),
        )
        if kline_res.get("status") != "ok" or not kline_res.get("bars"):
            continue
        all_bars = kline_res["bars"]
        _enrich_daily_bars_change_and_turnover(all_bars, final_pred, v1_pred)
        bench_bars = bench_res.get("bars") if bench_res.get("status") == "ok" else None

        actual = compute_window_performance_from_bars(
            all_bars,
            after_date=review_after_date,
            until_date=week_end_date,
            max_trading_days=target_days,
            anchor_price=resolve_intraday_anchor_price(v1_pred),
        )
        if actual.get("status") != "ok":
            continue

        benchmark_pct: float | None = None
        if bench_bars:
            bench_perf = compute_window_performance_from_bars(
                bench_bars,
                after_date=review_after_date,
                until_date=week_end_date,
                max_trading_days=target_days,
            )
            if bench_perf.get("status") == "ok":
                benchmark_pct = float(bench_perf["actual_pct"])

        alpha_pct = round(float(actual["actual_pct"]) - benchmark_pct, 2) if benchmark_pct is not None else None
        prev_bars_for_atr = [b for b in all_bars if b["date"] <= review_after_date]
        daily_atr_pct = extract_daily_atr_pct(v1_pred, prev_bars=prev_bars_for_atr)
        week_thresholds = compute_adaptive_hit_thresholds(
            daily_atr_pct, window_days=int(actual.get("trading_days") or target_days)
        )

        per_version_eval: dict[int, dict[str, Any]] = {}
        for vk in full_versions:
            vid = int(vk["id"])
            vk_tc = (vk.get("data_packet") or {}).get("time_ctx") or {}
            vk_days = max(1, min(5, int(vk_tc.get("remaining_trading_days") or target_days)))
            vk_after = resolve_review_after_date(vk)
            vk_bench_pct = benchmark_pct
            vk_intraday = resolve_intraday_generation_info(vk)
            vk_perf = compute_window_performance_from_bars(
                all_bars,
                after_date=vk_after,
                until_date=week_end_date,
                max_trading_days=vk_days,
                anchor_price=vk_intraday[0] if vk_intraday else None,
            )
            if vk_perf.get("status") == "ok":
                vk_pct = float(vk_perf["actual_pct"])
                vk_base = vk_perf.get("base_close")
                vk_bars = vk_perf.get("bars") or []
                vk_days_real: int | float = int(vk_perf.get("trading_days") or vk_days)
                if vk_intraday and vk_bars and str(vk_bars[0].get("date") or "")[:10] == vk_intraday[1]:
                    vk_days_real = max(0.5, float(vk_days_real) - 0.5)
            else:
                vk_pct = float(actual["actual_pct"])
                vk_base = actual.get("base_close")
                vk_bars = actual.get("bars") or []
                vk_days_real = int(actual.get("trading_days") or vk_days)

            if bench_bars:
                b_perf_k = compute_window_performance_from_bars(
                    bench_bars,
                    after_date=vk_after,
                    until_date=week_end_date,
                    max_trading_days=vk_days,
                )
                if b_perf_k.get("status") == "ok":
                    vk_bench_pct = float(b_perf_k["actual_pct"])

            vk_atr = extract_daily_atr_pct(vk, prev_bars=prev_bars_for_atr) or daily_atr_pct
            d_hit, r_hit = evaluate_objective_hit(
                vk,
                vk_pct,
                benchmark_pct=vk_bench_pct,
                daily_atr_pct=vk_atr,
                window_days=vk_days_real,
            )
            vk_bars_for_path = sanitize_bars_for_intraday_pred(vk_bars, vk)
            vk_path = evaluate_path_execution(vk, vk_bars_for_path, vk_base)
            vk_geom = evaluate_corridor_geometry(vk, vk_path, vk_bars_for_path, vk_base, vk_atr, vk_days_real)
            vk_cal = evaluate_popperian_calibration(
                vk,
                vk_pct,
                stock_bars=all_bars,
                before_date=vk_after,
                horizon_days=vk_days,
            )
            per_version_eval[vid] = {
                "window_actual_pct": vk_pct,
                "window_benchmark_pct": vk_bench_pct,
                "window_alpha_pct": round(vk_pct - vk_bench_pct, 2) if vk_bench_pct is not None else None,
                "base_price": vk_base,
                "horizon_days": vk_days,
                "direction_hit": d_hit,
                "range_hit": r_hit,
                "path_audit": vk_path,
                "corridor_geometry": vk_geom,
                "popperian_calibration": vk_cal,
            }

        v1_eval = per_version_eval[int(v1_pred["id"])]
        final_eval = per_version_eval[int(final_pred["id"])]
        v1_dir_hit, v1_rng_hit = int(v1_eval["direction_hit"]), int(v1_eval["range_hit"])
        direction_hit, range_hit = v1_dir_hit, v1_rng_hit
        revision_outcome = classify_revision_value_add(
            has_revisions=len(full_versions) > 1,
            v1_dir_hit=v1_dir_hit,
            v1_rng_hit=v1_rng_hit,
            final_dir_hit=int(final_eval["direction_hit"]),
            final_rng_hit=int(final_eval["range_hit"]),
            v1_days=target_days,
            final_days=int(final_eval["horizon_days"]),
        )
        primary_cal = v1_eval.get("popperian_calibration") or (
            per_version_eval[int(first_v3_pred["id"])].get("popperian_calibration") if first_v3_pred else None
        )

        daily_tape = [
            {
                "date": b.get("date"),
                "open": b.get("open"),
                "high": b.get("high"),
                "low": b.get("low"),
                "close": b.get("close"),
                "change_pct": b.get("change_pct"),
                "turnover_pct": b.get("turnover_pct"),
            }
            for b in (actual.get("bars") or [])
        ]

        per_version_eval_list = []
        for vk in full_versions:
            vid = int(vk["id"])
            ev = per_version_eval[vid]
            j2_k = vk.get("arbiter") or vk.get("judge_r2") or {}
            per_version_eval_list.append(
                {
                    "id": vid,
                    "version": vk.get("version"),
                    "architecture_ver": vk.get("architecture_ver") or "mad_v2",
                    "created_at": str(vk.get("created_at") or "")[:16],
                    "lights_rating": vk.get("lights_rating"),
                    "expected_direction": vk.get("expected_direction"),
                    "expected_low_pct": vk.get("expected_low_pct"),
                    "expected_high_pct": vk.get("expected_high_pct"),
                    "support_price": vk.get("support_price"),
                    "resistance_price": vk.get("resistance_price"),
                    "confidence": vk.get("confidence"),
                    "verdict_summary": str(j2_k.get("verdict_summary") or j2_k.get("revision_reason") or "").strip(),
                    "base_price": ev["base_price"],
                    "horizon_days": ev["horizon_days"],
                    "window_actual_pct": ev["window_actual_pct"],
                    "window_benchmark_pct": ev["window_benchmark_pct"],
                    "window_alpha_pct": ev["window_alpha_pct"],
                    "direction_hit": bool(ev["direction_hit"]),
                    "range_hit": bool(ev["range_hit"]),
                    "path_audit": ev["path_audit"],
                    "corridor_geometry": ev["corridor_geometry"],
                    "popperian_calibration": ev.get("popperian_calibration"),
                }
            )

        try:
            old_an = json.loads(row["analytics_json"] or "{}")
        except ValueError:
            old_an = {}

        raw_old_facts = [f for f in (old_an.get("intraweek_facts") or []) if isinstance(f, dict)]
        cleaned_facts: list[dict[str, Any]] = []
        rep_title_cores: set[str] = set()
        rep_snip_grams: list[Any] = []
        for f in raw_old_facts:
            f_kind = str(f.get("kind") or "")
            f_title = str(f.get("title") or "").strip()
            f_snip = str(f.get("snippet") or "").strip()
            if not f_title or _BARE_DOMAIN_RE.match(f_title):
                continue
            if f_kind != "公司公告" and _is_robo_listicle_news(f_title, f_snip, stock_name=name, code=code):
                continue
            if _is_near_duplicate_fact(
                f_title, "" if f_kind == "公司公告" else f_snip, rep_title_cores, rep_snip_grams, stock_name=name, code=code
            ):
                continue
            cleaned_facts.append(dict(f))

        tok = old_an.get("token_usage") if isinstance(old_an.get("token_usage"), dict) else {}
        if isinstance(tok.get("search"), dict) and tok["search"].get("provider") == "bocha" and not tok["search"].get("calls"):
            tok["search"]["provider"] = search_provider_name

        new_an = {
            **old_an,
            "review_engine_ver": "zero_debt_v32",
            "horizon_tier": horizon_tier,
            "popperian_calibration": primary_cal,
            "v1_popperian_calibration": v1_eval.get("popperian_calibration"),
            "final_popperian_calibration": final_eval.get("popperian_calibration"),
            "benchmark_symbol": bench_code,
            "benchmark_name": bench_name,
            "benchmark_pct": benchmark_pct,
            "alpha_pct": alpha_pct,
            "atr_thresholds": week_thresholds,
            "path_audit": v1_eval["path_audit"],
            "corridor_geometry": v1_eval["corridor_geometry"],
            "revision_outcome": revision_outcome,
            "v1_window_actual_pct": v1_eval["window_actual_pct"],
            "v1_direction_hit": bool(v1_dir_hit),
            "v1_range_hit": bool(v1_rng_hit),
            "final_version": final_pred.get("version"),
            "final_window_actual_pct": final_eval["window_actual_pct"],
            "per_version_eval": per_version_eval_list,
            "daily_tape": daily_tape,
            "intraweek_facts": cleaned_facts,
            "token_usage": tok,
        }

        with db.connect() as conn:
            conn.execute(
                """
                UPDATE weekly_reviews
                SET prediction_id = ?, horizon_tier = ?,
                    actual_open = ?, actual_close = ?, actual_high = ?, actual_low = ?, actual_pct = ?,
                    direction_hit = ?, range_hit = ?, v1_direction_hit = ?, v1_range_hit = ?,
                    benchmark_symbol = ?, benchmark_pct = ?, alpha_pct = ?, analytics_json = ?
                WHERE id = ?
                """,
                (
                    anchor_pred_id,
                    horizon_tier,
                    actual["actual_open"],
                    actual["actual_close"],
                    actual["actual_high"],
                    actual["actual_low"],
                    actual["actual_pct"],
                    direction_hit,
                    range_hit,
                    v1_dir_hit,
                    v1_rng_hit,
                    bench_code,
                    benchmark_pct,
                    alpha_pct,
                    json.dumps(new_an, ensure_ascii=False),
                    rv_id,
                ),
            )
        repaired.append(
            {
                "review_id": rv_id,
                "symbol": code,
                "actual_pct": actual["actual_pct"],
                "final_window_pct": final_eval["window_actual_pct"],
                "direction_hit": bool(direction_hit),
                "range_hit": bool(range_hit),
                "facts_after_clean": len(cleaned_facts),
                "tape_bars": len(daily_tape),
            }
        )
    return {"repaired_count": len(repaired), "items": repaired}
