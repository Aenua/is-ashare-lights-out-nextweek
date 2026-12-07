# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文)

---

<a id="english"></a>

## English

A local-first Windows desktop application for **natural-week A-share market reasoning, adversarial multi-agent debate, and personal trading-logic archival**.

### Design Philosophy

This project is not intended to replace human investment judgment. Its goal is to **anchor analysis on 45 deterministic first-hand A-share data sources with multi-provider automatic failover, run a lossless multi-agent Bull/Bear/Judge adversarial debate with shared prefix caching, and organize every stock's weekly decisions into a single auditable Natural-Week Dossier (`v1 → v2 → v3…`) with one unified weekend trajectory review**.

Single-model prompting tends to mirror user bias, drop numerical details during summarization, or rely on noisy secondary articles. This system enforces five structural safeguards:

1. **45 First-Hand Data Sources + 7-Module Automatic Failover**
   - Before any LLM runs, the backend concurrently gathers **45 deterministic first-hand sources** (33 stock-specific + 12 shared market-wide, all via free public endpoints plus local quantitative computation; `trust_env=False` so LLM proxies never interfere with domestic feeds).
   - **Zero-Downtime Multi-Source Failover**: Whenever Eastmoney's `push2` cluster enters off-hours maintenance (`HTTP 502`), all 7 dependent modules automatically fail over in milliseconds to **Tencent Finance (`qt.gtimg.cn`)**, **Cailianpress (`x-quote.cls.cn`)**, **Sina MoneyFlow (`vip.stock.finance.sina.com.cn`)**, and **Eastmoney F10 (`emweb`)**—keeping the full **45/45** packet intact.
   - **Data Hygiene & Financial Sanity Rules**:
     - Enriches balance sheets via Eastmoney F10 `zcfzbAjaxNew` to capture modern CAS-14 **Contract Liabilities (`合同负债`) & Short-Term Loans YoY** alongside Inventory.
     - Matches **2–4 exact industry comparison sectors** across all ~496 boards using official F10 `BK` codes (eliminating loose substring mis-mapping such as shipping → port, and ensuring dual-attribute stocks compare e.g. `国防军工` / `军工电子Ⅱ` alongside `电子`).
     - Automatically cross-checks `em_dividend` splits against historical broker target prices, block trades, and insider trades, tagging pre-split figures with `[除权前未复权价，折算现口径≈…]`.
     - Semantically splits management Q&A transcripts (`em_survey_qa`, up to 2,000 chars on complete Q&A boundaries), collapses repetitive ETF template news & cross-site announcement reprints, and relevance-filters `cls_telegraph` flashes.
2. **Lossless Structured Dossier + Cross-Stage Prefix Caching + Unified Gemini Stack**
   - **Zero-Loss Structured Assembly**: All structured official tables (quotes, daily/weekly technicals incl. `KDJ`, CYQ chips, daily main/super/small order flow, margin, financials, balance sheet, valuation percentiles, peers, EPS revisions, holders, desks, market breadth/style/futures basis) are assembled deterministically in Python—**never lossily compressed by an LLM**.
   - **Unified Gemini Stack (Optional DeepSeek / OpenAI-Compat Fallback)**:
     - **Data Cleaning & Midweek Fast Check (`Gemini 4 Neon`, default)**: Digests *unstructured* texts only (filings, broker summaries, Q&A transcripts, news, web extracts), flags financial magnitude anomalies (`anomaly_warnings`), and runs 3-second midweek fast checks (`NORMAL / WARNING / BLACK_SWAN` + explicit `recommend_revision` verdict). Automatically shares the same Gemini API key in Settings.
     - **Adversarial Debate, Neutral Fact-Check & Verdict (`Gemini 4 Carbon`, default)**: Runs all 7 blind stages—**Bull R1**, **Bear R1**, **Judge R1** (neutral cross-examination), **Neutral Dispute Fact-Checker** (cross-auditing every dispute against lossless raw IDs), **Bull R2**, **Bear R2**, and **Judge R2** (final decisive verdict)—plus **Decoupled Position Advice** and **Weekend Review**.
   - **True Cross-Stage Implicit Prefix Caching**: All 7 blind stages share ONE **100% byte-identical `systemInstruction`** starting from token 0 (containing safety rules, temporal anchors, lossless structured tables, verbatim key filings/Q&A, and unstructured digest). This eliminates cross-stage information asymmetry AND unlocks automatic provider prefix caching, with `cachedContentTokenCount` tracked and billed at discounted rates in the cost widget and exported reports.
3. **Anti-Noise 4+2 Web Research with Zero-Hit Gate**
   - Open web search (Bocha / Tavily / Serper) is strictly an incremental complement: **4 concise Round-1 queries** (with automatic 2-query relaxed fallback on 0 hits) plus **2 Round-2 dispute queries** authored by Judge R1, deduplicated against already-fetched company announcements.
   - **Code + Rendering Anti-Hallucination Gate**: When external `web_sources` is empty, `search_highlights` is forcibly cleared so models can never disguise built-in `F/N/W` evidence as web search findings.
4. **Blind-Test Position Isolation**
   - Throughout both debate rounds, fact-checking, and final verdict, models have zero visibility into user holdings or cost basis. Position-specific action plans are generated separately only after the objective verdict is locked.
5. **Natural-Week Dossier (`v1 → v2 → v3…`) & Unified Trajectory Review**
   - **Natural-Week Calendar (Mon–Fri)**: Runs from Friday 15:00 through Monday 09:30 target the full upcoming Mon–Fri week (5 trading days); midweek re-runs from Monday 15:00 through Friday 15:00 (including Thursday evening & Friday pre-open) target the remaining trading days through THIS Friday, automatically scaling expected volatility by $\sqrt{\text{remaining\_days}/5}$.
   - **Automatic Version Chaining**: Re-running a full debate for the same stock within the same natural week automatically appends `v2`, `v3`… under that week's single dossier card (preserving `v1` untouched), injects prior-version anchors and midweek checks, and requires Judge R2 to output a `prior_version_audit`.
   - **One Unified Weekend Review per Week**: Regardless of how many midweek versions (`v1→v2→v3`) were created, each `(stock, natural_week)` runs **one** unified weekend review that grades `v1` against actual weekly K-line returns, audits whether midweek updates helped or got shaken out by noise, and saves distilled lessons into `stock_memories` (`[MEM*]`) for future weeks.

---

### Model Routing Overview (Default Unified Gemini Stack)

| Stage | Module / Role | Default Engine | Purpose |
| :--- | :--- | :--- | :--- |
| 1. Data Collection | `market_intel.py` | Pure Python (45 Sources + Failover) | Deterministic official feeds, F10 contract liabilities, multi-sector flow, ex-rights notes, semantic Q&A, news/telegraph filtering |
| 2. Web Research | Round 1 (4+fallback) & Round 2 (2) | Bocha / Tavily / Serper | Incremental blind-spot & dispute search with cross-site announcement reprint dedupe |
| 3. Lossless Prefix | `build_shared_system_prompt` | Pure Python | Byte-identical `systemInstruction` shared across all 7 blind stages (0% compression loss + Prefix Caching) |
| 4. Unstructured Digest | `fact_sheet` | `gemini-4-neon` *(configurable)* | Digests announcements/reports/Q&A/news + flags financial magnitude anomalies |
| 5. Adversarial Debate & Audit | `bull_r1/r2`, `bear_r1/r2`, `judge_r1/r2`, `dispute_fact_check` | `gemini-4-carbon` *(configurable)* | 2-round blind adversarial debate, neutral fact-checking & calibrated decisive verdict |
| 6. Position Strategy | `position_advice` | `gemini-4-carbon` | Decoupled Stage-B action plan mapped to actual shares & 4-decimal cost basis |
| 7. Midweek Fast Check | `run_midweek_light_check` | `gemini-4-neon` | 3-second check outputting `NORMAL / WARNING / BLACK_SWAN` + `recommend_revision` |
| 8. Weekend Review | `run_weekly_review` | `gemini-4-carbon` | Single full-trajectory review (`v1→v2→v3`) + lesson distillation into `stock_memories` |

---

### 45 First-Hand Data Sources (with Automatic Failover)

All 45 sources use free public endpoints (Tencent Finance, Eastmoney Datacenter / F10 / Push2, Sina Finance, Cailianpress) plus deterministic local calculation (no market-data API key required). The 12 market-wide sources are cached locally in SQLite (10-minute TTL).

| Group | Count | Highlights |
| :--- | :---: | :--- |
| **A. Price, Technicals & Weekly Structure** | 5 | Live quote, 260d `qfq` daily bars, MA/MACD/RSI/KDJ/BOLL/ATR, local CYQ chip cost, ISO weekly structure + 52-week `P10/P50/P90` return quantiles |
| **B. Valuation, Peers & Analyst Expectations** | 5 | 500-day `PE/PB/PS` percentiles, peer compare & 1/3/6M excess return vs CSI300, deduplicated consensus/surveys, EPS revision momentum, broker report abstracts (with pre-split annotations) |
| **C. Fundamentals, Business Mix & Risk** | 11 | Profile (auto F10 fallback), 4-period financials & cash flow, balance sheet with **F10 Contract Liabilities & Short-Term Loans YoY**, segment mix, guidance, themes, dividends/splits, 90d lock-up, pledge, insider trades, 5%+ holder plans |
| **D. Ownership, Capital Flow & Derivatives** | 8 | 5d/10d daily main/super/small order flow (**Sina MoneyFlow auto-failover**), stock margin, shareholder count, top 10 & institutional holdings, Dragon-Tiger & desk details, block trades (with pre-split notes), convertible bonds |
| **E. Official Filings, Management Q&A & Events** | 4 | Exchange filings, **semantically split** management Q&A transcripts (up to 2,000 chars), corporate events & earnings calendar, **template-deduplicated** stock news |
| **F. Market Liquidity, Style, Futures & Macro** | 12 | Global benchmarks, FTSE A50 & USD/CNH, market turnover & breadth (**Tencent + CLS failover**), shortline emotion & yesterday limit-up return (**`BK0815` + CLS failover**), **full ~496-board multi-sector industry flow** (**CLS + Sina failover**), concept flow (**CLS failover**), size-style spread (**Tencent primary**), `IF/IH/IC/IM` futures basis, total A-share margin leverage, global macro (`Gold/WTI/Copper/SOX/DXY`), CN/US 10Y yields & PMI/CPI, relevance-filtered `cls_telegraph` |

---

### Core Desktop Capabilities

- **Natural-Week Dossier & Full Markdown Export**: One clean card per `(stock, natural_week)` with clickable `v1 / v2 / v3` version switcher, `prior_version_audit` callout, on-demand pre-debate upstream data health check (only interrupting if both primary & backup feeds fail), persisted `debate_runs` telemetry logs, and one-click full-process `.md` export with dynamic Chinese chapter numbering and cache-hit token stats.
- **Instant Watchlist Switching & Drag-to-Reorder**: Decoupled 3-pipeline loading with in-memory TTL caches and background prewarming; **long-press drag-and-drop** watchlist reordering persisted in SQLite (`sort_order`).
- **Accurate Intraday & Multi-Period Charts**: Up to 30 trading days of intraday trends (1m for last 5 days, 5m further back) with auto-calibrated STAR Market (`688xxx`) share-unit VWAP, daily/weekly/monthly K-lines (`qfq/hfq/none`), MA overlays, and latest support/resistance guide lines. Multi-timezone top-bar indices (`Asia/Shanghai`, `Asia/Hong_Kong`, `America/New_York`).
- **Portfolio Ledger & Cost Transparency**: Supports 4-decimal cost basis precision, customizable brokerage fees, selective trade/debate cleanup checkboxes when removing a stock, and top-bar token + discounted-cache cost tracking.
- **100% Local-First**: Runs via `FastAPI + PyWebView`; all watchlist items, trades, predictions, memories, logs, and API keys stay strictly inside local `data/app.db`.

For architecture details, see [docs/architecture.md](docs/architecture.md).

### Quick Start (Windows)

```powershell
# 1. Create virtual environment and install dependencies
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch the desktop app (or double-click 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py
```

On first launch, open **Settings** in the top-right corner (connectivity is verified automatically on save):
- **Reasoning & Verdict**: `Gemini` (`gemini-4-carbon` recommended, optional proxy & Google Search) or any OpenAI-compatible reasoning model
- **Data Cleaning & Midweek Fast Check**: Defaults to `Gemini` (`gemini-4-neon`, auto-synced with the Gemini API key above; `DeepSeek` and OpenAI-compatible options remain available)
- **Incremental Web Search**: `Bocha`, `Tavily`, or `Serper`

### Running Tests

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### Disclaimer

> This project is strictly for personal trading-logic journaling, data analysis, and multi-agent AI research. It does not constitute financial or investment advice. Securities markets carry risk; make all decisions independently at your own risk.

---

<a id="中文"></a>

## 中文

一款运行在本地的 **A 股自然周行情推演、多智能体对抗辩论与个人交易逻辑留档** 桌面工具。

### 设计理念

本项目并非用于替代人工做买卖决策，核心目的是：**以 45 项官方一手数据（内置多源自动容灾）为无损底座，由统一 Gemini 模型栈通过共享前缀缓存驱动多空对抗辩论与中立事实审计，并以「一票一周一本卷宗（`v1 → v2 → v3…`）」组织周度推演、周中快检与周末全轨迹复盘，帮助投资者在交易前厘清逻辑、在盘中理性修正、在周末诚实复盘。**

系统通过五项工程机制保障分析质量与使用体验：

1. **45 源官方一手数据 + 7 模块多源自动容灾**
   - 在调用任何大模型前，后端并发直连采集 **45 项免费官方一手信源**（33 项个股专属 + 12 项全市场共享，直连不走代理，无需额外行情 Key）。
   - **上游维护零中断容灾**：当东方财富 `push2` 行情集群夜间维护（如返回 `HTTP 502`）时，受影响的 7 个模块会在毫秒级自动切换至 **腾讯行情（`qt.gtimg.cn`）+ 财联社（`x-quote.cls.cn`）+ 新浪资金流（`vip.stock.finance.sina.com.cn`）+ 东财 F10（`emweb`）** 兜底，依然保持 **45/45** 完整数据包；每次启动推演前实时执行一次接口健康检查，仅在主备源均不可用时弹出简洁状态确认窗。
   - **深度数据清洗与金融风控规则**：
     - 资产负债表接入东财 F10 `zcfzbAjaxNew`，补齐新会计准则 **合同负债（预收账款）与短期借款同比**，直接与存货配对验证“订单备货 vs 滞销积压”；
     - 行业资金流拉取全量 5 页（约 496 个板块），结合 F10 `ssbk` 官方 `BK` 代码精确匹配 **2~4 个细分对照板块**（根治“航运错配港口”与缺失“国防军工/军工电子Ⅱ”横向对照问题）；
     - 自动比对 `em_dividend` 送转除权日，对除权日前的研报目标价、大宗交易价、高管增减持价自动附注 `[除权前未复权价，折算现口径≈…]`；
     - 管理层调研问答（`em_survey_qa`）按完整问答块语义切分（上限 2,000 字不断句）；自动折叠同质化 ETF 模板新闻与多站转载公告，并对财联社电报执行个股/宏观相关性降噪过滤。
2. **无损结构化卷宗 + 真正跨阶段前缀缓存 + 统一 Gemini 模型栈**
   - **结构化数据 0 压缩丢失**：行情、日/周技术指标（含完整 `KDJ`）、CYQ 筹码、逐日主力/超大单/小单资金流、两融、财报、资产负债表、估值分位、同行对比、盈利修正、席位股东、大盘风格与期指基差全部由确定性 Python 无损拼装，彻底杜绝 LLM 摘要丢数据导致的“裁判误杀真实一手数据”。
   - **统一 Gemini 分级协作（保留 DeepSeek / OpenAI 兼容备选）**：
     - **非结构化文本清洗与周中快检（默认 `Gemini 4 Neon`）**：仅消化公告、研报、调研问答、新闻与网文，输出要点、缺口与**金融数量级异常预警**（`anomaly_warnings`）；周中 3 秒快检输出 `NORMAL / WARNING / BLACK_SWAN` 及明确的 `recommend_revision`（是否建议更新推演）。设置页选择 Gemini 时自动同步填入与上方一致的 API Key。
     - **对抗辩论、中立争议审计与终审（默认 `Gemini 4 Carbon`）**：承担多方、空方、裁判与**升级后的中立争议事实审计核查员**，全链路共 7 个盲审阶段 + 解耦持仓预案 + 周末复盘。
   - **真正跨 7 轮命中的隐式前缀缓存（Prefix Caching）**：全部 7 个盲审节点共享从第 1 个 Token 起 **100% 字节一致的 `systemInstruction`**（安全规则 + 时间锚点 + 无损官方结构化总表 + 关键公告/研报/调研原文 + 清洗摘要），既根治上下游信息不对称，又自动触发前缀缓存降本提速；系统精确采集 `usageMetadata.cachedContentTokenCount`，在顶部费用条与导出报告中展示缓存命中量与折后预估费用。
3. **抗噪 4+2 增量联网检索与 0 命中防冒充门控**
   - 外部联网检索（博查 / Tavily / Serper）定位为纯增量补盲：首轮 **4 维简洁查询**（0 命中自动触发 2 次放宽降级检索）+ 裁判一审后 **2 次定向追证**，自动剔除与已收录公司公告重合的多站转载，并在运行日志中记录每条 Query 的召回明细。
   - **代码层 + 渲染层双重门控**：外部网页收录为 0 时强制清空 `search_highlights`，严禁模型把内置 `F/N/W` 证据包装成联网检索成果。
4. **严格持仓盲测隔离**
   - 两轮辩论、争议审计与终审裁决全程屏蔽用户持仓股数与成本价；客观评级与关键位锁定后，再由阶段 B 结合真实持仓与 4 位小数成本价生成个性化操作预案。
5. **自然周卷宗（`v1 → v2 → v3…` 自动版本链）与周末单次全轨迹复盘**
   - **自然周交易日历（周一～周五）**：周五 15:00 后至周一 09:30 前锁定即将开盘的整周 5 个交易日（彻底修复周一凌晨跳周 Bug）；周一收盘后至周五 15:00 前（含周四晚与周五开盘前）锚定**本周剩余交易日（截止本周五）**，并按 $\sqrt{\text{剩余天数}/5}$ 缩放预期波幅、聚焦次日操作。
   - **同周重跑自动串成版本链**：同一只股票在同一自然周内随时可以重跑完整推演，系统自动归并进同一张卷宗卡记为 `v2`、`v3`（完好保留 `v1`），自动带入本周前序版本锚点与快检记录，裁判终审输出 **《较本周前序版本逻辑审计》**，告别“该点深度修正还是重新推演”的纠结。
   - **一周仅复盘 1 次（全轨迹审计）**：周末复盘针对同一自然周卷宗只保留 1 份统一报告，一次性对照 `v1 → v2 → v3` 整条轨迹与本周真实 K 线，既考核 `v1` 初判准度，也专门点评周中每次重跑究竟是“及时纠偏”还是“被噪音洗下车”，提炼 1~3 条经验沉淀至 `stock_memories`（`[MEM*]`）供下周自动注入。

---

### 各环节模型分工总览（默认统一 Gemini 栈）

| 环节 | 代码模块 / 阶段 | 默认引擎 / 模型 | 核心职责 |
| :--- | :--- | :--- | :--- |
| 1. 一手数据采集 | `market_intel.py` | 纯 Python（45 源 + 多源容灾） | 并发直连采集、F10 合同负债、全量多维板块对照、除权前折算标注、语义问答切分与资讯/电报降噪 |
| 2. 增量联网检索 | 首轮 4 维（+降级）& 二轮 2 维 | 博查 / Tavily / Serper | 补盲突发催化/负面/互动易/政策与裁判追证，自动过滤多站转载公告 |
| 3. 无损共享前缀 | `build_shared_system_prompt` | 纯 Python | 拼装 7 轮字节一致的 `systemInstruction`（0 压缩丢失 + 自动命中隐式前缀缓存） |
| 4. 非结构化清洗 | `fact_sheet` | `gemini-4-neon` *(可配)* | 仅提炼公告/研报/调研问答/新闻要点，并输出数量级异常预警 `anomaly_warnings` |
| 5. 对抗辩论与审计 | `bull_r1/r2`、`bear_r1/r2`、`judge_r1/r2`、`dispute_fact_check` | `gemini-4-carbon` *(可配)* | 两轮多空盲测辩论、中立争议事实审计、波幅缩放校准终审与前序版本逻辑审计 |
| 6. 持仓应对预案 | `position_advice` | `gemini-4-carbon` | 解耦解锁真实持仓与 4 位小数成本，生成次日及本周剩余交易日风控预案 |
| 7. 周中快检 | `run_midweek_light_check` | `gemini-4-neon` | 3 秒核对最新价、公告与降噪快讯，返回风险等级及是否建议更新推演 |
| 8. 周末统一复盘 | `run_weekly_review` | `gemini-4-carbon` | 一票一周单次全轨迹复盘，沉淀高复用经验入库供下周推演自动引用 |

---

### 45 项官方一手信源与自动容灾一览

全部 45 项信源均由免费公开接口（腾讯行情、东方财富数据中心 / F10 / Push2、新浪行情、财联社）与本地确定性计算获取（直连不走代理，无需行情 API Key）；12 项全市场共享信源内置本地 SQLite 10 分钟缓存。

| 分类 | 数量 | 核心覆盖与容灾机制 |
| :--- | :---: | :--- |
| **一、行情、技术与周线结构** | 5 源 | 实时盘口、260 日前复权 K 线、MA/MACD/RSI/KDJ/BOLL/ATR、本地 CYQ 筹码分布、ISO 周线结构与近 52 周 `P10/P50/P90` 涨跌幅分位 |
| **二、估值分位与卖方预期** | 5 源 | 近 500 交易日 `PE/PB/PS` 精确分位、同行估值与 1/3/6 月相对沪深 300 超额、去重机构调研与一致 EPS、EPS 修正动量、卖方研报摘要（自动附除权前标注） |
| **三、基本面与财报排雷** | 11 源 | 个股概况（东财 F10 自动兜底）、近 4 期财报与现金流、**资产负债表（F10 补齐合同负债与短期借款同比）**、主营构成、业绩预告、核心题材、分红送转、90 天解禁、质押、高管增减持、5%+ 大股东减持计划 |
| **四、筹码、资金流与席位** | 8 源 | 近 5/10 日逐日主力/超大单/小单资金流（**新浪资金流自动容灾**）、个股两融、股东户数、十大流通股东与机构持仓、龙虎榜及前五营业部/机构席位、大宗交易（含除权标注）、可转债联动 |
| **五、公告、调研原文与事件** | 4 源 | 交易所公告风险标红、**按完整问答语义切分**的管理层调研纪要（2,000 字）、大事提醒与财报排期、**模板去重后**的个股直属资讯 |
| **六、全市场流动性与宏观** | 12 源 | 全球基准指数、富时 A50/汇率、两市成交额与涨跌广度（**腾讯+财联社容灾**）、短线涨停与昨日涨停表现（**`BK0815`+财联社容灾**）、**全量 ~496 行业板块多维对照资金流**（**财联社+新浪容灾**）、概念资金流（**财联社容灾**）、大小盘风格差（**腾讯主源**）、`IF/IH/IC/IM` 期指基差、全市场两融水位、全球商品/SOX/DXY、中美 10Y 利差与 PMI/CPI、相关性降噪财联社电报 |

---

### 核心桌面端体验

- **自然周卷宗与全流程 Markdown 导出**：每只自选股每个自然周收拢为 1 张干净卷宗卡，报告内支持 `v1 / v2 / v3` 顶部一键切换、展示《较本周前序版本逻辑审计》与缺失数据源预警条；一键导出带动态顺序章节号、完整证据链、日志与缓存命中统计的本地 `.md` 报告。
- **丝滑自选切换与长按拖拽排序**：三管线异步解耦加载 + 内存 TTL 缓存 + 后台预热实现切股零卡顿；支持**鼠标长按自由拖拽排序**并持久化至 SQLite（`sort_order`）。
- **精准分时与 K 线图表**：支持最高 30 日分时（近 5 日 1 分钟精度，更早 5 分钟精度），自动校准科创板（`688xxx`）按股计价的分时均价线（VWAP）；支持日/周/月 K 线及复权切换、均线与最新支撑/压力参考线叠加；顶部多时区指数栏按 A 股/港股/美股各自交易时段独立刷新。
- **持仓账本与费用透明**：成本价保留 4 位小数精度，支持买卖/期初/分红/送转流水与自定义券商费率；移出自选时可自由勾选是否同步清理历史流水或推演档案；顶部费用条实时统计推理、清理、搜索及前缀缓存折后成本。
- **100% 本地运行与隐私隔离**：基于 `FastAPI + PyWebView` 本地桌面窗口运行，自选股、交易流水、推演卷宗、复盘记忆与 API Key 全部仅存本地 `data/app.db`。

详细架构与接口说明见 [docs/architecture.md](docs/architecture.md)。

### 快速启动（Windows）

```powershell
# 1. 创建虚拟环境并安装依赖
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动桌面客户端（或直接双击根目录 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

首次启动后，点击右上角设置配置以下三类服务（保存时自动校验连通性）：
- **推理与评估**：推荐 `Gemini`（默认 `gemini-4-carbon`，可选代理与 Google Search），亦支持其他 OpenAI 兼容推理模型
- **数据清理与快检**：默认 `Gemini`（`gemini-4-neon`，与上方同为 Gemini 时自动填入相同 API Key），同时完整保留 `DeepSeek` 及其他 OpenAI 兼容模型选项
- **增量搜索资料**：`博查（Bocha）`、`Tavily` 或 `Serper`

交易费率可在设置菜单右上角独立配置。

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅用于个人交易逻辑记录、数据分析与多 Agent 技术研究，不构成任何投资建议或收益承诺。证券市场存在波动风险，请基于自身判断独立决策并自担风险。
