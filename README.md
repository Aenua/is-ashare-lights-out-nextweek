# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文)

---

<a id="english"></a>

## English

A local-first Windows desktop workbench for **natural-week A-share market reasoning, multi-agent adversarial deliberation, and personal trading-logic archival**.

### Design Philosophy

This system is not designed to supersede human judgment in capital markets. Its purpose is to establish a disciplined analytical protocol: **ground every inquiry in 45 deterministic first-hand data sources with multi-provider automatic failover, conduct a blind two-round adversarial deliberation backed by lossless shared context and prefix caching, and organize each security's weekly thesis into a single auditable Natural-Week Dossier (`v1 → v2 → v3…`) concluded by a unified weekend trajectory review**.

Single-prompt market queries are inherently susceptible to confirmation bias, silent omission of primary figures, unverified secondary commentary, and hindsight rationalization. To counter these failure modes, the architecture enforces five structural safeguards:

1. **45 First-Hand Data Sources & Multi-Tier Automatic Failover**
   - Prior to invoking any language model, the local backend concurrently retrieves **45 deterministic first-hand feeds** (33 security-specific and 12 market-wide, accessed directly via public endpoints without proxy interference or commercial market-data keys).
   - **Resilient Upstream Failover**: When Eastmoney's `push2` cluster enters off-hours maintenance (`HTTP 502`), all 7 dependent modules automatically transition within milliseconds to **Tencent Finance (`qt.gtimg.cn`)**, **Cailianpress (`x-quote.cls.cn`)**, **Sina MoneyFlow (`vip.stock.finance.sina.com.cn`)**, and **Eastmoney F10 (`emweb`)**—complemented by a 3-tier **Tencent → Eastmoney → Sina** K-line fallback—preserving a complete `45/45` data packet. A lightweight pre-debate connectivity check interrupts the workflow only if both primary and backup feeds are unavailable.
   - **Financial Sanity & Data Hygiene**:
     - Augments balance sheets via Eastmoney F10 (`zcfzbAjaxNew`) to capture modern **Contract Liabilities (`合同负债`)** and **Short-Term Loans YoY** alongside inventory metrics.
     - Resolves **2–4 exact industry peer sectors** across ~496 boards via official F10 `BK` codes while filtering pseudo-concept labels, multi-stock tape dumps, duplicate broker reports, redundant `股东户数` event entries, and empty dividend-yield fields; caps cross-ETF constituent boilerplate at `≤1` item and relevance-filters `cls_telegraph` flashes.
     - Cross-references `em_dividend` split records against historical broker target prices, block trades, and insider transactions, annotating pre-split prices with adjusted present-basis equivalents (`[除权前未复权价，折算现口径≈…]`).
     - Semantically segments management Q&A transcripts (`em_survey_qa`, up to 2,000 characters on complete Q&A boundaries) and folds stale historical records (`>18m` insider/pledge, `>15m` earnings forecasts, `>12m` Q&A) to prevent prior-year distortion.
2. **Lossless Shared Dossier, Prefix Caching & Unified Gemini Stack**
   - **Zero-Loss Assembly**: All structured official tables (quotes, daily/weekly technicals including `KDJ`, CYQ chip distribution, daily main/super-large/small order flows, margin, financials, balance sheet, 500-day valuation percentiles, peer comparisons, EPS revisions, holders, Dragon-Tiger desks, market breadth/style/futures basis) together with verified Round-1 web facts (`[G1]~[Gn]`) are deterministically assembled in Python without lossy LLM compression.
   - **Cross-Stage Implicit Prefix Caching**: All 7 blind deliberation stages share a **100% byte-identical `systemInstruction`** starting from token 0, eliminating inter-stage information asymmetry while automatically activating provider prefix caching. `cachedContentTokenCount` is tracked and billed at discounted rates alongside lightweight-tier pricing for `gemini-4-neon`.
3. **Structured Web Research & Source-Reliability Stratification**
   - Defaults to **`Gemini Search` (`gemini-4-neon` + native Google Search)**, with `Bocha`, `Tavily`, and `Serper` retained as selectable alternatives.
   - **45-Source Context Priming**: Known themes, financial anomalies, and already-retrieved filings are briefed prior to search so queries target genuine incremental developments rather than duplicating exchange announcements.
   - **Round-1 Three-Way Parallel Exploration**: Executes three concurrent lenses—(i) catalysts, investor Q&A, and open discovery, (ii) dedicated counter-consensus risk investigation (isolated quota preventing promotional coverage from crowding out risk checks), and (iii) industry high-frequency indicators and global supply-chain mapping—before merging all verified items verbatim as `[G1]~[Gn]`.
   - **Round-2 On-Demand 1-to-1 Verification (`0–3` parallel calls)**: If Judge R1 determines no external blind spots remain (`followup_queries: []`), Round-2 search is skipped entirely (`0` calls); otherwise each natural-language verification question dispatches an independent parallel search call.
   - **Three-Tier Source Stratification**: Strips capital-flow recap bots and promotional noise, stratifying surviving items into **`[权威一手]` (Primary Authorities)**, **`[主流财经]` (Mainstream Financial Press)**, and **`[一般网媒/需甄别软文]` (General Web Media)**—accurately recognizing exchanges, domestic ministries, and international bodies/wires (`USTR`, `SEC`, `IMO`, `Reuters`, `Baltic Exchange`, etc.)—while archiving Google grounding provenance URLs.
4. **Strict Blind-Test Position Isolation**
   - Throughout both debate rounds, neutral dispute auditing, and final adjudication, models have no visibility into the user's share count or cost basis. Objective ratings (`吃大肉 / 小吃一口 / 震荡磨人 / 关灯预警 / 关灯吃面`), $\sqrt{\text{remaining\_days}/5}$-scaled return intervals, support/resistance boundaries, and explicit invalidation criteria are locked before a decoupled stage generates a position-specific risk-control plan.
5. **Natural-Week Dossier (`v1 → v2 → v3…`) & Unified Weekend Review**
   - **Natural-Week Calendar (Mon–Fri)**: Weekend and pre-open runs evaluate the upcoming 5-trading-day week; midweek re-runs automatically target the remaining trading days through Friday, append sequentially as `v2`, `v3`… under the same weekly dossier card (preserving `v1` intact), and require Judge R2 to produce a `prior_version_audit`.
   - **Single Unified Weekend Trajectory Review**: Each `(security, natural_week)` produces one consolidated weekend audit comparing `v1 → v2 → v3` against actual weekly K-line performance, evaluating whether midweek revisions improved judgment or reacted to noise, and distilling reusable lessons into `stock_memories` (`[MEM*]`).

---

### Deliberation Pipeline & Model Routing

| Stage | Component | Default Engine | Analytical Responsibility |
| :--- | :--- | :--- | :--- |
| 1. Primary Acquisition | `market_intel.py` / `kline.py` | Pure Python (45 Sources + Failover) | Concurrent first-hand collection, 7-module `push2` failover, 3-tier K-line fallback, ex-rights annotation & noise filtering |
| 2. Round-1 Web Research | 3-way parallel exploration | **Gemini Search (`gemini-4-neon`)** *(or Bocha / Tavily / Serper)* | 45-source-primed parallel retrieval across catalysts, counter-consensus risks & global industry chains, stratified into `[G1]~[Gn]` |
| 3. Lossless Prefix | `build_shared_system_prompt` | Pure Python | Deterministic byte-identical `systemInstruction` shared across all 7 blind stages for zero asymmetry & prefix caching |
| 4. Unstructured Digest | `fact_sheet` | `gemini-4-neon` *(configurable)* | Summarizes announcements, broker abstracts, Q&A transcripts & news; flags numerical anomalies (`anomaly_warnings`) |
| 5. Round-1 Independent Debate | `bull_r1`, `bear_r1` | `gemini-4-carbon` *(configurable)* | Information-isolated thesis construction from identical lossless evidence without visibility into opponent arguments |
| 6. Neutral Cross-Examination | `judge_r1` | `gemini-4-carbon` | Audits citation accuracy, defines core disputes without prematurely taking sides, and issues `0–3` targeted verification queries |
| 7. On-Demand Verification & Audit | `gemini_search_r2`, `dispute_fact_check` | `gemini-4-neon` + `gemini-4-carbon` | 1-to-1 parallel verification (`0` calls if no blind spots) followed by neutral item-by-item factual adjudication |
| 8. Round-2 Rebuttal & Verdict | `bull_r2`, `bear_r2`, `judge_r2` | `gemini-4-carbon` | Cross-rebuttal, explicit concessions, calibrated return range, support/resistance levels, invalidation triggers & prior-version audit |
| 9. Position Strategy & Review | `position_advice`, `midweek_check`, `weekly_review` | `gemini-4-carbon` / `gemini-4-neon` | Decoupled position plan (4-decimal cost basis & board lot rules), 3-second midweek check & unified weekend trajectory review |

---

### 45 First-Hand Data Sources

All 45 sources rely exclusively on free public interfaces (Tencent Finance, Eastmoney Datacenter / F10 / Push2, Sina Finance, Cailianpress) and deterministic local computation. The 12 market-wide sources are cached locally in SQLite (10-minute TTL).

| Category | Count | Coverage & Failover Architecture |
| :--- | :---: | :--- |
| **A. Price, Technicals & Weekly Structure** | 5 | Live quotes, 260-day `qfq` daily bars (Tencent → Eastmoney → Sina 3-tier fallback), MA/MACD/RSI/KDJ/BOLL/ATR, local CYQ chip cost, ISO weekly structure & 52-week `P10/P50/P90` return quantiles |
| **B. Valuation, Peers & Consensus** | 5 | 500-day `PE/PB/PS` historical percentiles, peer multiples & 1/3/6M excess returns vs CSI300, deduplicated consensus & surveys, EPS revision momentum, deduplicated broker abstracts (with pre-split notes) |
| **C. Fundamentals & Risk Screening** | 11 | Corporate profile (F10 fallback), 4-period financials & cash flow, balance sheet with **F10 Contract Liabilities & Short-Term Loans YoY**, revenue mix, guidance, themes, dividends/splits, 90-day lock-ups, pledges, insider trades & 5%+ holder plans |
| **D. Ownership, Capital Flow & Derivatives** | 8 | 5d/10d daily main/super-large/small order flow (Sina MoneyFlow failover), margin balances, shareholder count, top-10 & institutional holdings, Dragon-Tiger & desk details, block trades (with pre-split notes), convertible bonds |
| **E. Filings, Q&A & Events** | 4 | Exchange filings, semantically segmented management Q&A transcripts (up to 2,000 chars), corporate events & earnings calendar, deduplicated security news |
| **F. Market Liquidity, Style & Macro** | 12 | Global benchmarks, FTSE A50 & USD/CNH, market turnover & breadth (Tencent + CLS failover), limit-up sentiment & prior-day limit-up return, full ~496-board multi-sector flow (CLS + Sina failover), filtered concept flow (CLS failover), size-style spread, `IF/IH/IC/IM` futures basis, total A-share margin leverage, global commodities/SOX/DXY, CN/US 10Y yields & PMI/CPI, relevance-filtered `cls_telegraph` |

---

### Desktop Capabilities

- **Natural-Week Dossier & Markdown Archival**: Consolidates each `(security, natural_week)` into a single dossier card with inline `v1 / v2 / v3` version switching, `prior_version_audit` callouts, persisted telemetry logs, and one-click full-process `.md` export with dynamic numbering and cache-hit billing summaries.
- **Responsive Watchlist & Multi-Period Charting**: Decoupled asynchronous loading with in-memory TTL caching and long-press drag-and-drop ordering (`sort_order`); up to 30 trading days of intraday trends with calibrated STAR Market (`688xxx`) share-unit VWAP, daily/weekly/monthly K-lines (`qfq/hfq/none`), support/resistance overlays, and multi-timezone market index bars.
- **Transparent Portfolio Ledger & Local Privacy**: Tracks 4-decimal cost basis, configurable brokerage fees, and token/cache expenditure strictly inside local `data/app.db` (`FastAPI + PyWebView`).

Further technical notes are documented in [docs/architecture.md](docs/architecture.md).

### Quick Start (Windows)

```powershell
# 1. Create a virtual environment and install dependencies
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch the desktop application (or run 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py
```

Configure API credentials in **Settings** upon first launch (connectivity is verified automatically on save). One Gemini API key suffices for the default unified stack (`gemini-4-carbon` for deliberation and adjudication; `gemini-4-neon` for Google Search, unstructured digestion, and midweek checks), while `DeepSeek`, `Bocha`, `Tavily`, `Serper`, and OpenAI-compatible endpoints remain supported.

### Running Tests

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### Disclaimer

> This software is intended solely for personal trading-logic archival, primary data analysis, and multi-agent research. It does not constitute investment advice or any guarantee of financial return. Securities markets entail inherent uncertainty; all investment decisions are made independently at the user's own risk.

---

<a id="中文"></a>

## 中文

一款本地优先的 Windows 桌面投研工作台，致力于 **A 股自然周行情推演、多智能体对抗辩论与个人交易逻辑留档**。

### 设计理念

本工具并非旨在替代投资者的独立判断，其立意在于建立一套审慎、可溯源的周度投研规程：**以 45 项官方一手数据（内置多源自动容灾）为客观底座，借无损共享卷宗与跨阶段前缀缓存驱动多空对抗辩论及中立事实审计，并以「一票一周一本卷宗（`v1 → v2 → v3…`）」收拢周初推演、周中快检与周末统一复盘，使交易前之思辨、盘中之权衡、周末之检讨皆有据可查、有迹可循。**

单一模型问答往往受制于确认偏误、一手数值漏损、次生软文干扰及事后合理化归因。为约束上述失真，本系统在工程层面确立五重制度性屏障：

1. **四十五源官方一手数据与多级自动容灾**
   - 在调用任何大模型之前，后端先并发直连采集 **45 项公开免费一手信源**（33 项个股专属 + 12 项全市场流动性与宏观，直连绕过代理，无需额外行情接口密钥）。
   - **上游维护无缝容灾**：若东方财富 `push2` 集群进入夜间维护（如返回 `HTTP 502`），受影响的 7 项核心模块将在毫秒级自动切换至 **腾讯行情（`qt.gtimg.cn`）、财联社（`x-quote.cls.cn`）、新浪资金流（`vip.stock.finance.sina.com.cn`）及东财 F10（`emweb`）** 兜底，K 线亦内置 **腾讯 → 东财 → 新浪** 三级容灾，维持完整 `45/45` 数据包；启动推演前仅执行轻量静默检活，唯主备源尽数不可用时方提示确认。
   - **金融口径校准与数据净化**：
     - 资产负债表接入东财 F10（`zcfzbAjaxNew`），补齐新会计准则下之 **合同负债与短期借款同比**，与存货变动相互印证；
     - 拉取全量约 496 个行业板块，依据官方 F10 `BK` 代码精确匹配 **2~4 项细分对照板块**；剔除伪概念词、多股盘中播报列表、重复研报、冗余 `股东户数` 事件及空值股息率，并将跨 ETF 成分股通稿限定在 `≤1` 篇，同时对财联社电报施行相关性过滤；
     - 自动核对 `em_dividend` 除权除息记录，对除权前之历史研报目标价、大宗交易价及高管增减持价标注现口径折算值（`[除权前未复权价，折算现口径≈…]`）；
     - 管理层调研问答（`em_survey_qa`）按完整问答语义边界切分（上限 2,000 字），并对逾 12~18 个月之陈旧记录自动折叠，避免跨财年旧闻干扰当下判断。
2. **无损共享卷宗、跨阶段前缀缓存与统一 Gemini 模型栈**
   - **结构化数据零压缩留存**：官方行情、日/周技术指标（含完整 `KDJ`）、CYQ 筹码分布、逐日主力/超大单/小单资金流、两融、多期财报、资产负债表、近 500 日估值分位、同行对比、EPS 修正、股东席位、全市场广度/风格/期指基差，以及首轮核验后的外部硬事实 `[G1]~[Gn]`，均由 Python 确定性拼装，杜绝大模型摘要环节的数值损耗。
   - **真正跨 7 轮命中的隐式前缀缓存**：全部 7 个盲审节点共用自第 1 个 Token 起 **100% 字节一致的 `systemInstruction`**，既消弭上下游信息不对称，亦自动触发前缀缓存降本提速；系统精确统计 `cachedContentTokenCount` 并结合 `gemini-4-neon` 轻量化费率核算折后成本。
3. **「严底线 + 宽探索」增量检索与信源三级甄别**
   - 默认采用 **`Gemini Search`（`gemini-4-neon` + 原生 Google 检索）**，并保留 `博查（Bocha）`、`Tavily` 与 `Serper` 作为可选备援。
   - **45 源底牌前置注入**：检索前先将个股核心题材、财报异常线索及已拉取公告清单注入检索模型，使其略过已知公告，专注发掘增量催化与潜在风险。
   - **首轮三路并行深挖**：同步开启三路检索——① 催化、投资者互动与自由探索；② 独立配额的反共识负面排查（避免被乐观通稿挤占）；③ 行业高频景气与海外产业链映射——汇总核验后以 `[G1]~[Gn]` 原文汇入全员共享卷宗。
   - **二轮裁判按需「1 问 1 路」并行追证（0~3 次）**：若裁判一审确认现有卷宗已无外部事实盲区（`followup_queries: []`），则直接略过二次检索；若确有未解争议，则将完整自然语言核查问题按 1 问 1 路并行查证。
   - **信源三级分层与反软文门控**：过滤盘面资金流复读机及营销水文，按 **`[权威一手]` → `[主流财经]` → `[一般网媒/需甄别软文]`** 自动分级排序（涵盖交易所、国内各部委及 `USTR`、`SEC`、`IMO`、路透、波罗的海交易所等国际权威机构），并完整归档 Google 溯源链接。
4. **严格持仓盲测隔离**
   - 两轮辩论、中立争议事实审计及终审裁决全程屏蔽用户持仓股数与成本价。系统先依据近 52 周真实波幅分位与剩余交易日 $\sqrt{\text{剩余天数}/5}$ 缩放，锁定五档客观评级（`吃大肉 / 小吃一口 / 震荡磨人 / 关灯预警 / 关灯吃面`）、预期涨跌幅区间、支撑/压力位及刚性证伪红线；待客观裁决落定后，方由解耦阶段结合真实仓位、4 位小数成本与板块交易规则生成审慎之风控预案。
5. **自然周卷宗（`v1 → v2 → v3…`）与周末单次全轨迹复盘**
   - **自然周交易日历（周一至周五）**：周末及周一开盘前推演整周 5 个交易日；周中重跑自动锚定本周剩余交易日并续入同一卷宗卡记为 `v2 / v3`（完好留存 `v1`），裁判终审须出具《较本周前序版本逻辑审计》以明辨修正之理据。
   - **一周一审全轨迹复盘**：同一自然周卷宗于周末仅生成一份统一复盘报告，一次性对照 `v1 → v2 → v3` 演进轨迹与当周真实周 K 线，既评判初判准度，亦审视周中修正系“审时度势之纠偏”抑或“受制噪音之动摇”，并提炼经验沉淀至 `stock_memories`（`[MEM*]`）供后续周度推演自动参照。

---

### 推演流程与模型分工总览

| 阶段 | 负责模块 | 默认引擎 | 核心职责 |
| :--- | :--- | :--- | :--- |
| 1. 一手数据采集 | `market_intel.py` / `kline.py` | 纯 Python（45 源 + 自动容灾） | 并发采集 45 项官方信源、7 模块 `push2` 容灾、3 级 K 线兜底、除权折算标注与文本降噪 |
| 2. 首轮增量检索 | 三路并行深挖 | **Gemini Search（`gemini-4-neon`）** *(可选博查/Tavily/Serper)* | 45 源底牌前置喂入，并行检索催化/互动、反共识暗雷与行业海外链，分层编号汇入 `[G1]~[Gn]` |
| 3. 无损共享前缀 | `build_shared_system_prompt` | 纯 Python | 确定性拼装 7 轮字节一致的 `systemInstruction`，保障信息对称并自动命中前缀缓存 |
| 4. 非结构化清洗 | `fact_sheet` | `gemini-4-neon` *(可配)* | 专责提炼公告、研报摘要、调研问答与资讯要点，并输出数值异常预警（`anomaly_warnings`） |
| 5. 首轮独立举证 | `bull_r1`、`bear_r1` | `gemini-4-carbon` *(可配)* | 信息隔离环境下基于同一无损卷宗各自立论，严禁无据臆测 |
| 6. 裁判一审质证 | `judge_r1` | `gemini-4-carbon` | 核验引证真伪、凝练核心争议（严禁提前站队），并按需提出 `0~3` 项外部核查问题 |
| 7. 定向追证与中立审计 | `gemini_search_r2`、`dispute_fact_check` | `gemini-4-neon` + `gemini-4-carbon` | 无盲区即跳过（0 次），有盲区则 1 问 1 路并行追证，并由中立审计员逐项对照原编号核实事实 |
| 8. 二轮交锋与终审落槌 | `bull_r2`、`bear_r2`、`judge_r2` | `gemini-4-carbon` | 交叉反驳、坦承让步，落定五档评级、波幅区间、支撑/压力位、证伪红线及前序版本逻辑审计 |
| 9. 持仓预案与复盘闭环 | `position_advice`、`midweek_check`、`weekly_review` | `gemini-4-carbon` / `gemini-4-neon` | 解耦生成 4 位小数成本风控预案、周中 3 秒快检及周末全轨迹复盘与记忆入库 |

---

### 四十五项官方一手信源一览

全部 45 项信源均取自公开免费接口（腾讯行情、东方财富数据中心 / F10 / Push2、新浪行情、财联社）与本地定量核算；12 项全市场共享信源内置本地 SQLite 10 分钟缓存。

| 分类 | 数量 | 核心覆盖与容灾机制 |
| :--- | :---: | :--- |
| **一、行情、技术与周线结构** | 5 源 | 实时盘口、260 日前复权 K 线（腾讯 → 东财 → 新浪 3 级兜底）、MA/MACD/RSI/KDJ/BOLL/ATR、本地 CYQ 筹码成本、ISO 周线结构及近 52 周 `P10/P50/P90` 涨跌幅分位 |
| **二、估值分位与卖方预期** | 5 源 | 近 500 交易日 `PE/PB/PS` 历史分位、同行估值与 1/3/6 月相对沪深 300 超额、去重机构调研与一致 EPS、EPS 修正动量、去重卖方研报摘要（附除权前标注） |
| **三、基本面与财报排雷** | 11 源 | 个股概况（F10 兜底）、近 4 期财报与现金流、**资产负债表（F10 补齐合同负债与短期借款同比）**、主营构成、业绩预告、核心题材、分红送转、90 天解禁、质押、高管增减持、5%+ 大股东减持计划 |
| **四、筹码、资金流与席位** | 8 源 | 近 5/10 日逐日主力/超大单/小单资金流（新浪资金流自动容灾）、个股两融、股东户数、十大流通股东与机构持仓、龙虎榜及席位明细、大宗交易（含除权标注）、可转债联动 |
| **五、公告、调研原文与事件** | 4 源 | 交易所公告风险标红、按完整问答块语义切分的管理层调研纪要（2,000 字）、大事提醒与财报排期、去噪个股直属资讯 |
| **六、全市场流动性与宏观** | 12 源 | 全球基准指数、富时 A50/汇率、两市成交额与涨跌广度（腾讯+财联社容灾）、短线涨停与昨日涨停表现、全量 ~496 行业板块精确多维对照资金流（财联社+新浪容灾）、去伪词概念资金流（财联社容灾）、大小盘风格差、`IF/IH/IC/IM` 期指基差、全市场两融水位、全球商品/SOX/DXY、中美 10Y 利差与 PMI/CPI、相关性过滤财联社电报 |

---

### 桌面端核心特性

- **自然周卷宗与全流程 Markdown 归档**：每只自选股每一自然周收拢为单一卷宗卡片，支持 `v1 / v2 / v3` 顶部切换、前序版本逻辑审计展示、完整运行日志留存及一键导出规范编号之本地 `.md` 报告。
- **高响应自选管理与多周期图表**：三管线异步解耦加载配合内存缓存，支持长按拖拽排序并持久化（`sort_order`）；支持最高 30 日分时走势（自动校准科创板 `688xxx` 按股计价均价线 VWAP）、日/周/月 K 线复权切换、支撑/压力参考线叠加及多时区指数栏独立刷新。
- **明晰之持仓账本与本地隐私隔离**：成本价保留 4 位小数精度，支持自定义券商费率及全流程 Token 与缓存折后费用实时统计；基于 `FastAPI + PyWebView` 纯本地运行，全部自选、流水、推演卷宗、复盘记忆及密钥均留存于本地 `data/app.db`。

详尽技术架构请参阅 [docs/architecture.md](docs/architecture.md)。

### 快速启动（Windows）

```powershell
# 1. 创建虚拟环境并安装依赖
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动桌面客户端（或直接运行 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

首次启动后，于右上角「设置」中配置服务密钥（保存时自动校验连通性）。默认统一 Gemini 栈仅需配置一枚 Gemini API Key 即可贯通全链路（`gemini-4-carbon` 负责辩论、审计与终审，`gemini-4-neon` 负责 Google 降噪检索、非结构化清洗与周中快检），同时保留 `DeepSeek`、`博查`、`Tavily`、`Serper` 及其他 OpenAI 兼容模型备选。

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅作个人交易逻辑留档、一手数据分析与多智能体研究之用，不构成任何投资建议或收益承诺。证券市场瞬息万变，请秉持独立审慎之判断，自担相应投资风险。
