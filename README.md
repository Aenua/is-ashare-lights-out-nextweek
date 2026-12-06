# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文)

---

<a id="english"></a>

## English

A local desktop application for weekly (5-trading-day) A-share market analysis and personal trading-logic archival.

### Design Philosophy

This project is not meant to replace human investment judgment. Its core purpose is **tiered multi-AI collaboration—letting the strongest reasoning model lead lower-cost models and search engines through structured multi-agent bull/bear adversarial debate, helping users articulate, record, and review their own trading logic**.

Single-model prompting often mirrors the user's bias and understates downside risks. This tool introduces three structural safeguards:

1. **Tiered Multi-AI Collaboration**
   - **Data Collection & Cleaning**: The backend concurrently gathers 17 free first-hand A-share data sources alongside multi-dimensional Chinese web search results. A cost-effective model (e.g., DeepSeek or another OpenAI-compatible model) deduplicates and compresses raw inputs into a neutral *Fact Sheet*, and handles lightweight mid-week checks.
   - **Adversarial Reasoning & Verdict**: The strongest reasoning model (e.g., Gemini or another OpenAI-compatible reasoning model) assumes three roles—**Bull Researcher**, **Bear Risk Officer**, and **Independent Judge**—across two rounds of debate. The Bull builds catalyst cases, the Bear actively searches for contrarian risks, the Judge conducts Round-1 cross-examination without taking a side early, and delivers the final verdict only after Round-2 rebuttals.
2. **Blind-Test Position Isolation**
   - During the debate and final verdict, the models have zero visibility into the user's actual holdings or cost basis, preventing unrealized gains/losses from distorting objective market judgment. Position-specific action plans are generated separately only after the objective verdict is locked.
3. **Auditable Trading Logic & Review Loop**
   - Every run records the user's focus, core claims and supporting evidence, expected weekly return range, support/resistance levels, and invalidation triggers as a permanent local record.
   - Mid-week checks and deep revisions create new versions (`v2`) while keeping the original forecast (`v1`) intact. Weekend reviews pull actual weekly market performance to calculate direction/range hit rates and distill reusable lessons into local memory.

### Core Capabilities

- **Multi-Source A-Share Data & Local Indicators**
  - Direct concurrent access to public endpoints (Tencent, Eastmoney, Sina, CLS) covering live quotes, adjusted K-lines, main capital flow, margin trading, 90-day lock-up expirations, Dragon-Tiger list, earnings previews, filings, sector flows, and market breadth; deterministic local computation of technical indicators and CYQ chip distribution.
  - 6-dimension parallel web research before Round 1, plus 2 targeted dispute-verification searches driven by the Judge's Round-1 findings.
- **Structured 2-Round Debate & Persistent Run Logs**
  - Outputs rating, confidence, expected range, support/resistance levels, invalidation triggers, structured claims/evidence, and decoupled position advice.
  - Every run's step-by-step logs and any error tracebacks are persisted locally (`debate_runs`), backed by automatic LLM retry and SSE keepalive.
- **Intraday & K-Line Charting**
  - Supports up to 30 trading days of intraday trends (1-minute resolution for the most recent 5 days, 5-minute resolution further back) with live trading-hours updates, plus daily/weekly/monthly K-lines (qfq/hfq/unadjusted) and MA overlays.
  - Automatically overlays the latest prediction's support and resistance reference lines directly on the chart.
- **Watchlist, Portfolio Ledger & Cost Visibility**
  - Supports stock search, trade logging (Buy, Sell, Initial Position, Dividend, Bonus) with customizable fee rates, and automatic cost-basis / PnL calculation.
  - Removing a stock from the watchlist preserves its historical trades and prediction archive; re-adding the stock restores them automatically.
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
- **Data Cleaning**: DeepSeek or another OpenAI-compatible model
- **Web Search**: Bocha, Tavily, or Serper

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

本项目并非用于替代人工做买卖决策，核心目的是：**由能力最强的推理模型带队，协调低成本模型与搜索引擎分工协作，通过多 Agent 多空对抗辩论，帮助用户在交易前梳理、记录并留存自己的交易逻辑，并在行情走完后进行客观复盘。**

传统单模型问答容易受提问倾向影响，也难以系统暴露反面风险。本系统通过以下机制约束分析过程：

1. **分级协作，各司其职**
   - **数据采集与清洗**：程序并发采集 17 项免费 A 股一手数据与多维度中文联网资料，由高性价比模型（如 DeepSeek 或其他 OpenAI 兼容模型）负责去重压缩，生成中立的《事实资料包》，同时承担周中轻量巡检任务。
   - **深度推理与对抗**：由最强推理模型（如 Gemini 或其他 OpenAI 兼容推理模型）分别担任 **多方研究员、空方风控官、独立裁判**，基于同一份事实资料进行两轮对抗辩论——多方提炼潜在催化，空方专注反共识风险排查，裁判首轮仅归纳争议并提出质证问题，二轮交叉反驳后再给出最终结论。
2. **持仓盲测隔离**
   - 辩论与终审阶段不向模型提供用户的持仓数量与成本价，避免盈亏立场干扰客观判断。客观结论锁定后，再由独立的仓位模块结合真实持仓生成应对预案。
3. **交易逻辑留档与复盘闭环**
   - 每次推演都会记录当时的关注焦点、核心论点与论据、预期涨跌区间、支撑/压力位及证伪条件，作为该次判断的书面依据。
   - 交易周内支持巡检与修订（修订生成新版本并保留原判，不覆盖历史记录）；周末基于真实行情自动核算方向与区间命中率，将复盘结论沉淀为可复用的经验记忆。

### 核心功能

- **多源 A 股数据与本地指标计算**
  - 并发直连腾讯、东方财富、新浪、财联社等免费公开数据源，覆盖实时行情、复权 K 线、主力资金流、两融、未来 90 天限售解禁、龙虎榜、业绩预告、公司公告、板块资金与市场情绪；本地计算常用技术指标与 CYQ 筹码分布。
  - 首轮辩论前执行 6 维度中文联网检索，裁判一审后针对核心争议追加 2 次定向查证，减少单一信息源偏差。
- **两轮三角色推演与日志留存**
  - 结构化输出评级、置信度、预期区间、支撑/压力位、核心证伪条件、论点与论据及持仓预案。
  - 每次推演的全过程步骤与异常信息均持久化保存至本地数据库（`debate_runs`），支持过程回溯与异常排查，内置 API 重试与流式连接保活机制。
- **分时与 K 线行情图表**
  - 支持最高 30 个交易日的分时走势（近 5 日为 1 分钟精度，更早区间为 5 分钟精度），交易时段自动更新实时盘口与分时数据；支持日线、周线、月线及前复权/后复权/不复权切换与均线叠加。
  - 图表自动叠加最新推演的压力位与支撑位参考线，便于盘中对照原定逻辑。
- **自选股、持仓账本与费用透明**
  - 支持股票联想搜索、交易流水记录（买入、卖出、期初、现金分红、送转）与自定义交易费率，自动核算持仓成本、当日盈亏、浮动盈亏及已实现盈亏。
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
- **数据清理**：DeepSeek 或其他 OpenAI 兼容模型
- **搜索资料**：博查（Bocha）、Tavily 或 Serper

交易费率可在设置菜单中按实际券商标准独立配置。

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅用于个人交易逻辑记录、数据分析与多 Agent 技术研究，不构成任何投资建议或收益承诺。证券市场存在波动风险，请基于自身判断独立决策并自担风险。
