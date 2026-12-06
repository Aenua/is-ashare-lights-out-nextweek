# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文)

---

<a id="english"></a>

## English

A local desktop application for weekly (5-trading-day) A-share market analysis and personal trading-logic archival.

### Design Philosophy

This project is not intended to replace human investment judgment. Its core purpose is **tiered multi-AI collaboration—anchoring analysis on deterministic first-hand market data, then letting a high-capability reasoning model coordinate lower-cost models and targeted web search through structured bull/bear adversarial debate, helping users articulate, record, and review their own trading logic**.

Single-model prompting tends to mirror user bias, rely on noisy secondary articles, and understate downside risk. This system enforces four structural safeguards:

1. **First-Hand Data Priority & Anti-Noise Retrieval**
   - Before any LLM runs, the backend concurrently gathers **45 deterministic first-hand sources** (33 stock-specific + 12 market-wide shared, all via free public endpoints plus local quantitative computation).
   - Open web search is strictly positioned as an **incremental blind-spot complement** rather than a primary data feed: **4 targeted Round-1 queries** cover only what structured tables cannot capture (recent contract wins/price hikes, contrarian community/competitor risks, exchange IR Q&A replies, and breaking 7-day industry policy), followed by **2 Round-2 dispute-verification queries** authored by the Judge. All web results pass strict stock-relevance filtering and deduplication. When a dedicated Chinese search provider (Bocha/Tavily/Serper) is configured, Gemini's unfiltered Google Search is disabled in Round 1 to avoid duplicate noise.
   - **Evidence Authority Hierarchy**: Whenever secondary web articles conflict with the 45 official first-hand sources on financials, capital flow, or valuation figures, official first-hand figures unconditionally take precedence.
2. **Tiered Multi-AI Collaboration & Neutral Fact-Checking**
   - **Data Cleaning & Dispute Verification (Low-Cost Model, e.g., DeepSeek)**: Compresses the 45-source evidence packet and incremental web clues into a neutral *Fact Sheet* (`16–24` indexed facts). Between Round 1 and Round 2, a dedicated neutral **Dispute Fact-Checker** cross-checks every Judge-identified dispute against first-hand data and Round-2 verification results (`Supported / Partially Supported / Unverified / Refuted`) without taking a directional stance.
   - **Adversarial Reasoning & Verdict (Flagship Reasoning Model, e.g., Gemini)**: Plays three roles—**Bull Researcher**, **Bear Risk Officer**, and **Independent Judge**—across two rounds. The Judge stays strictly neutral in Round 1 (no early verdict), issues targeted cross-examination questions, and delivers the final decisive verdict only after Round-2 rebuttals, calibrating the expected weekly return range against the stock's actual 52-week weekly return quantiles (`P10/P50/P90`) and weekly ATR.
3. **Blind-Test Position Isolation**
   - Throughout the debate and final verdict, models have zero visibility into the user's holdings or cost basis. Position-specific action plans are generated separately only after the objective verdict is locked.
4. **Auditable Trading Logic, Full Export & Review Loop**
   - Every run persists the user's focus, numbered evidence packet, cleaned Fact Sheet, two-round claims/rebuttals, Judge audit, fact-check table, expected range, support/resistance levels, invalidation triggers, and step-by-step execution logs locally, with **one-click full-process Markdown export**.
   - Mid-week checks and deep revisions preserve original versions (`v1`) while creating new versions (`v2`); weekend reviews compare forecasts against actual weekly market performance and distill lessons into local memory.

---

### 45 First-Hand Data Sources

All 45 sources are gathered concurrently via free public endpoints (Tencent Finance, Eastmoney Datacenter / F10 / Push2, Sina Finance) and deterministic local calculation (`trust_env=False`, no API key required for market data). The 12 market-wide sources are cached locally in SQLite (10-minute TTL) and shared across watchlist stocks.

#### A. Price, Technicals & Multi-Timeframe Structure (5 Sources)

| Source Key | Category | Coverage |
| :--- | :--- | :--- |
| `tencent_quote` | Live Quote | Real-time price, % change, turnover rate, amount, PE(TTM), PB, float market cap |
| `tencent_kline` | Historical Bars | 260 trading days of forward-adjusted (`qfq`) daily OHLCV bars |
| `technicals` | Daily Technicals (Local) | MA5/10/20/60/120 alignment, MACD, RSI(6/14), KDJ, BOLL, ATR(14), 5d/20d/60d return & 60d drawdown |
| `chip_distribution` | Chip Cost (Local CYQ) | Estimated profit ratio %, average market cost, 90% chip cost range & concentration |
| `weekly_structure` | Weekly Structure (Local) | ISO-weekly MA5/10/20 & weekly MACD, 52-week weekly return quantiles (`P10/P50/P90`), weekly win rate, weekly natural volatility (ATR), 5-day volume 1-year percentile |

#### B. Valuation, Peer Comparison & Analyst Expectations (5 Sources)

| Source Key | Category | Coverage |
| :--- | :--- | :--- |
| `em_valuation_hist` | Historical Valuation Percentile | ~500 trading days (~2Y) daily `PE_TTM`, `PB_MRQ`, `PS_TTM` exact percentile, min/median/max |
| `em_peer_compare` | Peer & Excess Return | Industry median/average PE/PB/PS/PEG, top comparable peers, 1M/3M/6M excess return vs CSI300 |
| `em_org_consensus` | Consensus & Surveys | Secondary industry classification, institutional survey cadence/headcount, broker rating coverage, consensus EPS |
| `em_profit_revision` | Earnings Revision Momentum | Current vs prior-month consensus EPS revision % (upgrades/downgrades) + 3-year revenue, net profit & ROE forecast |
| `em_broker_reports` | Broker Report Abstracts | Latest 3 sell-side research reports with institution, rating, target price, and report body abstract |

#### C. Fundamentals, Business Mix & Risk Screening (11 Sources)

| Source Key | Category | Coverage |
| :--- | :--- | :--- |
| `em_stock_info` | Basic Profile | Industry, region, ROE, gross/net margin, revenue & net profit YoY |
| `em_financials` | Multi-Period Financials | Latest 4 periods: revenue, net & deducted profit YoY, single-quarter YoY/QoQ, operating cash flow & net-cash ratio, debt ratio, AR turnover days |
| `em_balance_sheet` | Balance Sheet Risk | Cash, accounts receivable, inventory, contract liabilities, goodwill-to-equity %, short-term loans & YoY with automatic high-risk flagging |
| `em_main_business` | Business Breakdown | Revenue share % and gross margin % by product / operating segment |
| `earnings_forecast` | Earnings Guidance | Official earnings preview / profit guidance announcements |
| `em_core_themes` | Official Themes | Core board/concept classification and official inclusion rationale |
| `em_dividend` | Dividend Records | Recent cash dividend plans, ex-dividend dates, implementation status, and yield |
| `em_lockup` | Lock-up Expirations | Upcoming 90-day restricted share unlock schedule, shares, and % of total equity |
| `em_pledge` | Share Pledge | CSDC weekly share pledge ratio % and pledge deal count (flags ≥30% risk) |
| `em_insider_trades` | Executive Trades | Director/executive buy/sell disclosures with exact date, shares, avg price, and reason |
| `em_major_holder_plan` | 5%+ Shareholder Plans | Major shareholder increase/decrease announcements over the past year |

#### D. Ownership, Capital Flow, Desks & Derivatives (8 Sources)

| Source Key | Category | Coverage |
| :--- | :--- | :--- |
| `em_fund_flow` | Stock Capital Flow | 5d/10d cumulative net main inflow + 5-day daily breakdown (main / super-large / small orders) |
| `em_margin` | Stock Margin Trading | Latest financing balance, daily net margin buy, securities lending balance, and 6-day balance delta |
| `em_holder_num` | Shareholder Count | Official shareholder count trend across recent periods & average shares per holder |
| `em_top_holders_inst` | Top 10 & Institutions | Top 10 tradable shareholder movements (`New / Add / Reduce`) + fund/institution holding ratios |
| `em_dragon_tiger` | Dragon-Tiger Summary | Recent 45-day Dragon-Tiger list appearances, reason, and net buy amount |
| `em_lhb_desks` | Dragon-Tiger Desk Details | Top-5 buy/sell broker desks with explicit tally of `机构专用` (Institutional) & Northbound net amounts |
| `em_block_trades` | Block Trades | Recent block trade price, discount/premium %, amount, and buyer/seller desks |
| `em_convertible_bond` | Convertible Bond Linkage | Active convertible bond code, conversion value, premium %, issue scale, and redemption/put trigger prices (omitted silently if none) |

#### E. Official Filings, Management Q&A & Events (4 Sources)

| Source Key | Category | Coverage |
| :--- | :--- | :--- |
| `em_announcements` | Exchange Filings | Latest 12 official announcements with risk-keyword highlighting |
| `em_survey_qa` | Management Q&A Transcript | Official management & investor Q&A transcript from recent earnings briefings / institutional surveys |
| `em_major_events` | Events & Earnings Calendar | Upcoming major corporate events (e.g., shareholder meetings) + official earnings disclosure appointment date |
| `em_stock_news` | Stock News | Latest stock-specific financial news headlines and snippets |

#### F. Market-Wide Liquidity, Style, Derivatives & Macro (12 Shared Sources)

| Source Key | Category | Coverage |
| :--- | :--- | :--- |
| `benchmarks` | Global Benchmarks | SSE, SZSE, ChiNext, CSI300, STAR50, Hang Seng, Hang Seng Tech, Dow Jones, Nasdaq |
| `a50_and_fx` | Futures & FX | FTSE China A50 futures & USD/CNH offshore exchange rate |
| `market_breadth` | Turnover & Breadth | Combined SH+SZ total turnover, ChiNext turnover, and market-wide advance/decline/flat counts |
| `shortline_emotion` | Short-Term Sentiment | Limit-up count, broken-board rate %, limit-down count, max consecutive boards, yesterday limit-up avg return |
| `board_fund_flow` | Industry Flow & Own Rank | Dual-side (top inflow & true top outflow) industry rankings + exact rank and 1d/5d flow of the stock's own industry |
| `concept_fund_flow` | Concept Theme Flow | Top inflow and top outflow concept themes (with noisy technical tags filtered out) |
| `style_indices` | Size-Style Spread | SSE50, CSI300, CSI500, CSI1000, CNI2000, BSE50 performance + small-minus-large spread |
| `index_futures_basis` | Index Futures Basis | Continuous `IF / IH / IC / IM` futures vs spot basis points & premium/discount % |
| `market_margin_total` | Market Margin Leverage | Total A-share financing balance, % of float market cap, and 1d/3d/5d/10d net leverage inflow |
| `global_macro` | Commodities & Global Barometers | COMEX Gold, WTI Crude, LME Copper, Philadelphia Semiconductor Index (`SOX`), US Dollar Index (`DXY`) |
| `macro_rates_pmi` | Rates & Macro Data | China 10Y & US 10Y Treasury yields, CN-US spread (bp), official China PMI (Mfg/Non-Mfg) & CPI YoY |
| `cls_telegraph` | 7x24 Flash News | Real-time A-share and global macro flash news stream |

---

### Core Capabilities

- **Structured 2-Round Debate, Fact-Checking & Full Markdown Export**
  - Outputs decisive rating, confidence, calibrated weekly range, support/resistance levels, invalidation triggers, numbered claims/evidence, neutral dispute fact-check verdicts, and decoupled position advice.
  - Supports exporting any completed prediction (or run log) to a local `.md` file covering the full audit trail from the 45-source evidence packet and Fact Sheet through both debate rounds, reviews, execution logs, and token usage.
  - Every run's step-by-step logs and error tracebacks are persisted locally (`debate_runs`), backed by automatic LLM retry and SSE keepalive.
- **Intraday, K-Line & Multi-Timezone Index Tracking**
  - Supports up to 30 trading days of intraday trends (1-minute resolution for the most recent 5 days, 5-minute resolution further back) with live A-share trading-hours updates, plus daily/weekly/monthly K-lines (`qfq/hfq/unadjusted`) and MA overlays.
  - Automatically overlays the latest prediction's support and resistance lines on the chart.
  - Global top-bar indices refresh automatically using independent IANA timezone schedules for A-shares (`Asia/Shanghai`), Hong Kong (`Asia/Hong_Kong`), and US markets (`America/New_York`, DST-aware).
- **Watchlist, Portfolio Ledger & Cost Visibility**
  - Automatically selects the first watchlist stock on startup; supports stock search, trade logging (Buy, Sell, Initial Position, Dividend, Bonus) with customizable brokerage fees, and automatic cost-basis / PnL calculation.
  - Removing a stock from the watchlist preserves its historical trades and prediction archive; re-adding restores them automatically.
  - Tracks per-run and cumulative API token usage and estimated cost across reasoning, cleaning, and search providers.
- **Local-First Architecture**
  - Runs locally via `FastAPI + PyWebView`. All watchlist items, trades, prediction archives, run logs, and API keys stay strictly inside local `data/app.db`.

For architecture details, see [docs/architecture.md](docs/architecture.md).

### Quick Start (Windows)

```powershell
# 1. Create virtual environment and install dependencies
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch the desktop app (or run 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py
```

On first launch, open Settings in the top-right corner to configure the three service roles (connectivity is verified automatically on save):
- **Reasoning & Verdict**: Gemini (optional proxy and Google Search) or any OpenAI-compatible reasoning model
- **Data Cleaning & Fact-Checking**: DeepSeek or another OpenAI-compatible model
- **Incremental Web Search**: Bocha, Tavily, or Serper

Brokerage fee rates can be configured separately from the Settings menu.

### Running Tests

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### Disclaimer

> This project is strictly for personal trading-logic journaling, data analysis, and multi-agent AI research. It does not constitute financial or investment advice. Securities markets carry risk; make all decisions independently at your own risk.

---

<a id="中文"></a>

## 中文

一款运行在本地的 A 股周度行情推演与交易逻辑记录桌面工具。

### 设计理念

本项目并非用于替代人工做买卖决策，核心目的是：**以高纯度的官方一手数据为底座，由能力最强的推理模型带队，协调低成本模型与增量搜索引擎分工协作，通过多 Agent 多空对抗辩论与中立事实核查，帮助用户在交易前梳理、记录并留存自己的交易逻辑，并在行情走完后进行客观复盘。**

传统单模型问答容易受提问倾向影响，也容易被互联网二手自媒体文章误导。本系统通过四项机制约束分析过程：

1. **45 源官方一手数据优先 + 抗噪增量检索**
   - 在调用任何大模型之前，后端先并发直连采集 **45 项免费官方一手信源**（33 项个股专属 + 12 项全市场共享，外加本地量化计算），覆盖行情、周/日量价波幅、历史估值分位、同行对比、盈利预测修正、财报与资产负债表排雷、管理层调研问答原文、席位/股东/可转债与大盘风格/期指基差/宏观利率。
   - 联网搜索严格定位为**“纯增量补盲”**而非主信源：第 1 轮仅执行 **4 维增量检索**（突发中标订单与涨价、反共识社区/竞品负面、深/上交所互动易最新董秘回复、近 7 天行业政策与产业链动态），去掉已被官方数据覆盖且噪声最大的泛搜；裁判一审后再按其提炼的精准检索词执行 **2 次争议追证**（共 `4+2=6` 次）。所有网页结果均经过标的硬相关性过滤与去重；当已配置博查/Tavily/Serper 时，第 1 轮自动关闭 Gemini 重复的 Google Search，避免双重搜索绕过过滤。
   - **信源优先级铁律**：一旦联网二手文章中的财务、资金或估值数字与 45 源官方一手数据冲突，一律以官方一手数据为准。
2. **分级协作与中立争议事实核查**
   - **数据清洗与事实核查（低成本模型，如 DeepSeek）**：将 45 源一手证据与增量线索清洗压缩为中立《事实资料包》（精选 16~24 条核心事实）；在第 1 轮与第 2 轮之间新增独立的 **中立争议事实核查员**，逐条对照一手数据与追加检索对裁判提炼的争议焦点做客观核验（标注 `支持 / 部分成立 / 缺乏证据 / 证伪`），不站队、不预测涨跌，防止二轮辩论各说各话。
   - **深度推理与对抗裁决（旗舰推理模型，如 Gemini）**：分别担任 **多方研究员、空方风控官、独立裁判** 进行两轮对抗。裁判首轮不提前站队，仅归纳争议、提出质证问题与精准追查词；二轮交叉反驳后再结合近 52 周历史周涨跌幅分位（`P10/P50/P90`）与推算周自然波幅（ATR）校准预期区间，给出明确终审结论。
3. **持仓盲测隔离**
   - 辩论与终审阶段不向模型提供用户的持仓数量与成本价，避免盈亏立场干扰客观判断。客观结论锁定后，再由独立的仓位模块结合真实持仓生成应对预案。
4. **交易逻辑留档、全流程导出与复盘闭环**
   - 每次推演均持久化保存关注焦点、45 源原始证据、清洗资料包、两轮论点与反驳、中立核查结论、预期区间、支撑/压力位、证伪条件与完整执行日志，支持**一键导出全过程 Markdown 文档**至本地。
   - 交易周内支持巡检与深度修订（修订生成新版本 `v2` 并完整保留原判 `v1`）；周末基于真实行情自动核算方向与区间命中率，将复盘结论沉淀为可复用的经验记忆。

---

### 45 项官方一手信源明细

全部 45 项信源均通过免费公开接口（腾讯行情、东方财富数据中心 / F10 / Push2、新浪行情）并发直连及本地确定性计算获取（直连不走代理，无需额外行情 API Key）。其中 12 项全市场共享信源内置本地 SQLite 10 分钟缓存，跨自选股复用以降低延迟。

#### 一、行情、技术指标与多周期结构（5 源）

| 信源标识 | 维度 | 核心内容 |
| :--- | :--- | :--- |
| `tencent_quote` | 实时盘口 | 最新价、涨跌幅、换手率、成交额、PE(TTM)、PB、流通市值 |
| `tencent_kline` | 历史日 K | 近 260 个交易日前复权（`qfq`）日线 OHLCV |
| `technicals` | 日线技术指标（本地） | MA5/10/20/60/120 排列、MACD、RSI(6/14)、KDJ、BOLL、ATR(14)、5/20/60 日涨跌与 60 日回撤 |
| `chip_distribution` | 筹码分布（本地 CYQ） | 估算获利盘比例、市场平均成本、现价偏离度、90% 筹码区间与集中度 |
| `weekly_structure` | 周线与波动统计（本地） | ISO 周线 MA5/10/20 与周 MACD、近 52 周涨跌幅 `P10/P50/P90` 分位与周胜率、日 ATR(14) 推算周自然波幅、近 5 日量能处近一年分位 |

#### 二、估值分位、同行对比与卖方预期（5 源）

| 信源标识 | 维度 | 核心内容 |
| :--- | :--- | :--- |
| `em_valuation_hist` | 历史估值分位 | 近 500 个交易日（约 2 年）日频 `PE_TTM`、`PB_MRQ`、`PS_TTM` 精确百分位、区间极值与中位数 |
| `em_peer_compare` | 同行对比与超额收益 | 行业估值中值/均值（PE/PB/PS/PEG）、主要可比同行估值、近 1/3/6 月相对沪深 300 超额收益 |
| `em_org_consensus` | 机构覆盖与调研频次 | 二级行业归属、近期机构调研时间/方式/接待家数、卖方评级覆盖统计与一致 EPS |
| `em_profit_revision` | 盈利预测修正动量 | 当月与上月一致预期 EPS 对比（量化识别卖方近期上调/下调动量）+ 未来 3 年营收、归母净利与 ROE 预测 |
| `em_broker_reports` | 卖方研报摘要与目标价 | 最新 3 篇券商研报的机构名、评级、目标价与核心正文摘要 |

#### 三、基本面、业务构成与排雷指标（11 源）

| 信源标识 | 维度 | 核心内容 |
| :--- | :--- | :--- |
| `em_stock_info` | 基本面概况 | 所属行业、地域、ROE、毛利率、净利率、营收与净利润同比 |
| `em_financials` | 多期核心财报 | 近 4 期营收/归母净利/扣非净利同比、单季同比与环比、经营性现金流与净现比、资产负债率、应收周转天数 |
| `em_balance_sheet` | 资产负债表风控 | 货币资金、应收账款、存货、合同负债/预收款、商誉及占净资产比、短期借款与同比，对高应收增速/高商誉自动标红预警 |
| `em_main_business` | 主营业务构成 | 分产品/分行业营收金额、营收占比与分项毛利率 |
| `earnings_forecast` | 业绩预告 | 官方披露的业绩预告类型、变动区间与原因摘要 |
| `em_core_themes` | 官方核心题材 | 核心归属概念板块及官方入选要点说明 |
| `em_dividend` | 分红送转记录 | 近期分红方案、除权除息日、实施进度与股息率 |
| `em_lockup` | 限售解禁排期 | 未来 90 天限售解禁日期、解禁股数、占总股本比例与股份类型 |
| `em_pledge` | 股权质押 | 中登周度全市场质押比例与质押笔数（≥30% 自动预警） |
| `em_insider_trades` | 高管增减持明细 | 董监高变动日期、人员、变动股数、成交均价、金额与原因 |
| `em_major_holder_plan` | 大股东增减持计划 | 近一年 5% 以上重要股东增减持公告记录与变动比例 |

#### 四、筹码结构、资金流向、席位与衍生品（8 源）

| 信源标识 | 维度 | 核心内容 |
| :--- | :--- | :--- |
| `em_fund_flow` | 个股主力资金流 | 近 5/10 日主力净流入汇总 + 近 5 个交易日逐日主力/超大单/小单净额明细 |
| `em_margin` | 个股融资融券 | 最新融资余额、当日融资净买入、融券余额及近 6 个交易日融资余额变化 |
| `em_holder_num` | 官方股东户数 | 近 3~4 期股东户数、较上期变动率与户均持股 |
| `em_top_holders_inst` | 十大流通股东与机构持仓 | 公募基金/外资等机构持股家数与占流通股比，以及前十大流通股东新进/增减持动向 |
| `em_dragon_tiger` | 龙虎榜摘要 | 近 45 日上榜日期、上榜原因、涨跌幅与龙虎榜净买额 |
| `em_lhb_desks` | 龙虎榜前五席位 | 买卖前五营业部明细，单独汇总“机构专用”与沪深股通席位买卖净额 |
| `em_block_trades` | 大宗交易 | 近期成交价、折溢价率、成交额及买卖方营业部 |
| `em_convertible_bond` | 可转债联动博弈 | 若标的含存续可转债，提取转债代码、转股价值、溢价率、规模及强赎/回售触发价（无转债静默跳过） |

#### 五、官方公告、管理层调研原文与事件日历（4 源）

| 信源标识 | 维度 | 核心内容 |
| :--- | :--- | :--- |
| `em_announcements` | 公司公告 | 最新 12 条交易所正式公告标题，自动标记减持/问询/诉讼/担保等风险词 |
| `em_survey_qa` | 管理层调研问答纪要 | 业绩说明会与机构调研完整问答原文，剔除客套话提炼高密度核心回复 |
| `em_major_events` | 大事提醒与财报排期 | 临近股东大会、增发等公司事件日历 + 最新财报预约/实际披露日期 |
| `em_stock_news` | 个股资讯 | 近期标的直属财经新闻与摘要 |

#### 六、全市场流动性、风格、期指基差与宏观（12 源，本地缓存共享）

| 信源标识 | 维度 | 核心内容 |
| :--- | :--- | :--- |
| `benchmarks` | 全球基准指数 | 上证、深证、创业板、沪深 300、科创 50、恒生、恒生科技、道指、纳指 |
| `a50_and_fx` | 夜盘与汇率 | 富时中国 A50 期货与离岸人民币（USD/CNH） |
| `market_breadth` | 两市成交额与广度 | 沪深两市总成交额、创业板成交额及全市场上涨/下跌/平盘家数与上涨占比 |
| `shortline_emotion` | 短线情绪生态 | 涨停家数、炸板率、跌停家数、最高连板高度、昨日涨停股今日平均涨幅与主线方向 |
| `board_fund_flow` | 行业资金流与本股行业排名 | 双向拉取真实主力净流入前五与净流出前五行业，并自动匹配标的自属行业排名与 1/5 日表现 |
| `concept_fund_flow` | 热门概念题材资金流 | 概念板块主力净流入前五与净流出前四（过滤干扰标签） |
| `style_indices` | 大小盘风格分化 | 上证 50 / 沪深 300 / 中证 500 / 中证 1000 / 国证 2000 / 北证 50 涨跌及风格差 |
| `index_futures_basis` | 股指期货升贴水基差 | `IF / IH / IC / IM` 主力连续合约相对对应现货指数的基差点数与升贴水率 |
| `market_margin_total` | 全市场两融杠杆水位 | 沪深两市融资总余额、占流通市值比及近 1/3/5/10 日两市融资净买入额 |
| `global_macro` | 全球商品与科技风向标 | 纽约黄金、WTI 原油、伦铜、费城半导体指数（`SOX`）、美元指数（`DXY`） |
| `macro_rates_pmi` | 宏观利率与实体景气 | 中债 10Y / 美债 10Y 收益率、中美利差（bp）、中国官方制造业/非制造业 PMI 与 CPI 同比 |
| `cls_telegraph` | 7x24 市场电报 | A 股与全球宏观实时快讯 |

---

### 核心功能

- **两轮三角色推演、事实核查与全流程 Markdown 导出**
  - 结构化输出评级、置信度、经 52 周波动校准的预期区间、支撑/压力位、核心证伪条件、编号论点与论据、中立争议核查表及独立持仓预案。
  - 支持在推演详情页右上角一键导出本地 `.md` 文档，完整留存从 45 源原始资料包、清洗事实表、两轮辩论、争议核查、复盘记录到执行日志与 Token 消耗的全部过程。
  - 每次推演的过程日志与异常栈均持久化保存至本地数据库（`debate_runs`），内置 API 重试与 SSE 流式保活机制。
- **分时、K 线图表与跨时区指数刷新**
  - 支持最高 30 个交易日的分时走势（近 5 日为 1 分钟精度，更早区间为 5 分钟精度），A 股交易时段自动更新盘口与分时；支持日/周/月 K 线及复权切换与均线叠加，自动标注最新推演的压力位与支撑位参考线。
  - 顶部全球指数栏按 A 股（`Asia/Shanghai`）、港股（`Asia/Hong_Kong`）、美股（`America/New_York`，自动适配夏令时/冬令时）各自开盘时段独立自动刷新。
- **自选股、持仓账本与费用透明**
  - 启动时若已有自选股则自动选中首个标的并加载右侧面板；支持股票联想搜索、交易流水记录（买入、卖出、期初、现金分红、送转）与自定义交易费率，自动核算成本与盈亏。
  - 将标的移出自选时保留其历史交易流水与推演档案，重新加入后自动恢复。
  - 内置模型调用 Token 与预估费用统计（区分最近一次推演与历史累计），实时掌握 API 消耗。
- **本地运行与数据隔离**
  - 基于 `FastAPI + PyWebView` 在本地独立窗口运行，所有自选股、流水、推演记录及 API Key 仅存储在本地 `data/app.db`，不经过任何第三方中转服务。

详细技术架构与数据接口设计见 [docs/architecture.md](docs/architecture.md)。

### 快速启动（Windows）

```powershell
# 1. 创建虚拟环境并安装依赖
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动桌面客户端（或直接运行根目录的 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

首次启动后，在右上角设置中配置以下三类服务（保存时自动校验连通性）：
- **推理与评估**：Gemini（可选独立代理与 Google Search）或其他 OpenAI 兼容推理模型
- **数据清理与核查**：DeepSeek 或其他 OpenAI 兼容模型
- **增量搜索资料**：博查（Bocha）、Tavily 或 Serper

交易费率可在设置菜单中按实际券商标准独立配置。

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅用于个人交易逻辑记录、数据分析与多 Agent 技术研究，不构成任何投资建议或收益承诺。证券市场存在波动风险，请基于自身判断独立决策并自担风险。
