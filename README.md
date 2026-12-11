# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文)

---

<a id="english"></a>

## English

A local-first desktop and private web workbench for **natural-week A-share market reasoning, two-round multi-agent adversarial deliberation, deterministic risk verification, and personal trading-logic archival**.

### Design Philosophy: Aging-Proof Environmental Harness with Rigorous Adversarial Deliberation

This system is not designed to supersede human judgment in capital markets. Its purpose is to establish a disciplined, auditable analytical protocol: **ground every inquiry in 45 deterministic first-hand feeds with multi-tier failover, isolate adversarial perspectives where confirmation bias actually arises, combine `<1ms` deterministic Python verifiers with mandatory two-round cross-rebuttal and neutral factual auditing, and archive each security's weekly thesis into a single Natural-Week Dossier (`v1 → v2 → v3…`) closed by an objective weekend K-line review**.

| Architectural Layer | Engineering Principle | Realization in `lights-out` |
| :--- | :--- | :--- |
| **1. Deterministic Environmental Harness**<br>*(Appreciates with stronger models)* | Anchor probabilistic models to deterministic ground truth, exact arithmetic, and hard state invariants rather than relying on prompt arithmetic. | • **45-Source Lossless Dossier**: 100% of structured tables & primary texts (`[A/N/W/F#]`) assembled by Python with zero blocking `fact_sheet` summarization loss.<br>• **0ms Python Verifiers (`verifiers.py`)**: Exact $\sqrt{t/5}$ ATR & 52-week `P10/P50/P90` volatility bands, negation-aware hard-risk & pre-split/outlier price scanners, exact `[ID]`/URL/free-text citation grounding audits, and post-verdict price/range inversion repairs.<br>• **Hard Trading Guardrails**: Deterministic A-share `T+1` sellable-share ledger replay, broken-thesis buy blocks, and real weekly K-line backtest scoring. |
| **2. Principled Context Boundaries & Mandatory Cross-Rebuttal** | Isolate contexts where single-pass prompting suffers provable bias, then force direct confrontation across opposing theses. | • **Round-1 Adversarial Isolation (`Bull R1` ‖ `Bear R1`)**: Parallel isolated contexts break single-pass sycophancy and the structural bullish bias of A-share sell-side coverage.<br>• **Anti-Anchoring Cross-Examination (`Judge R1` → `Neutral Fact-Checker` → `Round 2`)**: `Judge R1` is strictly prohibited from issuing a premature verdict; after on-demand verification (`0–3` parallel searches) and neutral semantic/numerical auditing, `Bull R2` and `Bear R2` confront each other's R1 claims directly before `Judge R2` adjudicates.<br>• **Blind-Test Cost Isolation (`Judge R2` → `Position Advice`)**: Personal share counts and cost basis remain physically withheld until the objective market verdict is locked. |
| **3. Cognitive Crutch Ablation**<br>*(Eliminating zero-value overhead)* | Eliminate serial weak-model bottlenecks and redundant empty searches without sacrificing adversarial depth. | • **Ablated Blocking `fact_sheet` Digest**: Primary filings, broker abstracts, management Q&A, news & telegraph enter the byte-identical shared prefix verbatim—saving serial latency while activating **Implicit Prefix Caching** across all 7 blind stages.<br>• **On-Demand Round-2 Search (`0–3` calls)**: Skips Round-2 web retrieval (`0` calls) whenever existing 45-source and `[G#]` evidence already covers external facts, while preserving full Round-2 analytical cross-rebuttal. |

---

### End-to-End Deliberation & Lifecycle Pipeline

| Phase | Module / Stage | Default Engine | Execution Mode & Analytical Responsibility |
| :--- | :--- | :--- | :--- |
| **1. Primary 45-Source Acquisition** | `market_intel.py` / `kline.py` | Pure Python (Multi-Tier Failover) | Concurrently retrieves 33 stock + 12 market feeds; 7-module `push2` failover (Tencent/CLS/Sina/F10), 3-tier K-line fallback, F10 contract liabilities, pre-split price annotation & noise hygiene |
| **2. Round-1 Web Exploration** | `GeminiSearchClient` *(or Bocha/Tavily/Serper)* | `gemini-4-neon` (3-way parallel) | 45-source-primed parallel retrieval across (i) catalysts & investor Q&A, (ii) isolated-quota counter-consensus risks, and (iii) industry/global supply chains → stratified `[G1]~[Gn]` |
| **3. Environmental Audit & Prefix** | `verifiers.py` / `prompts.py` | Pure Python (`0ms`, `0` tokens) | Computes $\sqrt{t/5}$ ATR & `P10/P50/P90` bands, runs negation-aware hard-risk & outlier scans, and seals one 100% lossless byte-identical `systemInstruction` for prefix caching |
| **4. Round-1 Blind Debate & ID Audit** | `bull_r1` ‖ `bear_r1` → `verifiers.py` | `gemini-4-carbon` + Python Verifier | Information-isolated parallel thesis construction, followed by `<1ms` deterministic `[ID]`/URL existence, ungrounded free-text & ex-rights citation audit |
| **5. Neutral Cross-Examination** | `judge_r1` | `gemini-4-carbon` | Strictly non-anchoring first hearing: audits evidence, defines core disputes, poses mandatory cross-examination questions, and issues `0–3` on-demand `followup_queries` |
| **6. On-Demand Search & Fact-Check** | `gemini_search_r2` → `dispute_fact_check` | `gemini-4-neon` + `gemini-4-carbon` | Skips web calls (`0`) if no external blind spots exist (or runs `1–3` parallel searches), then audits numerical/semantic fidelity of disputed claims against raw primary IDs |
| **7. Round-2 Rebuttal & Final Verdict** | `bull_r2` ‖ `bear_r2` → `verifiers.py` → `judge_r2` | `gemini-4-carbon` + Python Verifier | Direct cross-rebuttal of opponent R1 arguments, answers to Judge R1 & honest concessions; R2 citation audit; final blind verdict + `enforce_verdict_guardrails` |
| **8. Decoupled Position Playbook** | `position_advice` | `gemini-4-carbon` (`thinking_budget=1024`) | Reads SQLite trade ledger (4-decimal cost basis & board lot rules) only after verdict lock to produce a 4-scenario contingency playbook |
| **9. Mid-Week Check & Weekend Review** | `midweek.py` / `review.py` | `gemini-4-neon` / `gemini-4-carbon` | `T+1`-aware sellable-share replay + 7-code playbook discipline check with hard risk guardrails; single unified weekend K-line trajectory review & `[MEM*]` distillation |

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

### Workbench Capabilities

- **Natural-Week Dossier & Markdown Archival**: Consolidates each `(security, natural_week)` into a single dossier card (resistance above support, matching chart visual hierarchy) with inline `v1 / v2 / v3` version switching, frosted-glass midweek check modal with in-card scan animation, `prior_version_audit` callouts, persisted telemetry logs, and one-click `.md` export.
- **Desktop, Wide-Web & Mobile Touch Experience**: Runs as a frameless Windows desktop app (`PyWebView`), a centered `1380px` wide-screen web workbench, or a responsive mobile web app featuring 3-level stack navigation (`Watchlist ↔ Detail ↔ Report` with swipe-back history), bottom-sheet modals, and full HTML5 Canvas touch gestures (1-finger crosshair scrub, horizontal pan, 2-finger pinch-zoom, and range-slider drag).
- **Transparent Portfolio Ledger & Deployment Flexibility**: Tracks 4-decimal cost basis, `T+1` sellable availability, configurable brokerage fees, and token/cache expenditure inside SQLite (`data/app.db` or `APP_DB_PATH`), supporting sub-path reverse proxies and headless deployment via `requirements-server.txt`.

Further technical notes are documented in [docs/architecture.md](docs/architecture.md).

### Quick Start

```powershell
# 1. Create a virtual environment and install desktop dependencies (use requirements-server.txt for headless web deployment)
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch the desktop application (or run 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py
```

Configure API credentials in **Settings** upon first launch (connectivity is verified automatically on save). One Gemini API key suffices for the default unified stack (`gemini-4-carbon` for two-round deliberation, neutral fact-checking, and adjudication; `gemini-4-neon` for Google Search and `T+1`-aware midweek checks), while `DeepSeek`, `Bocha`, `Tavily`, `Serper`, and OpenAI-compatible endpoints remain supported.

### Running Tests

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### Disclaimer

> This software is intended solely for personal trading-logic archival, primary data analysis, and multi-agent research. It does not constitute investment advice or any guarantee of financial return. Securities markets entail inherent uncertainty; all investment decisions are made independently at the user's own risk.

---

<a id="中文"></a>

## 中文

一款支持本地桌面、宽屏 Web 与移动端触控访问的投研工作台，致力于 **A 股自然周行情推演、两轮多智能体对抗辩论、确定性风控校验与个人交易逻辑留档**。

### 设计理念：以确定性「环境层脚手架」托底，以严谨「两轮盲测质证」求真

本工具并非旨在替代投资者的独立判断，其立意在于建立一套审慎、可溯源的周度投研规程：**以 45 项官方一手数据（内置多级自动容灾）为客观底座，以 0 毫秒确定性 Python 校验器约束算术与引证边界，保留完整「背靠背首轮立论 → 裁判不站队一审质证 → 按需追证与中立事实审计 → 二轮正面交叉反驳 → 终审落槌」之对抗深度，并以「一票一周一本卷宗（`v1 → v2 → v3…`）」收拢周初推演、周中 `T+1` 纪律快检与周末实盘周 K 复盘，使交易前之思辨、盘中之权衡、周末之检讨皆有据可查、有迹可循。**

| 架构分层 | 核心工程准则 | 在本系统中的落地实现 |
| :--- | :--- | :--- |
| **一、确定性环境层脚手架**<br>*(随模型变强持续增值)* | 不靠自然语言叮嘱模型心算开根号或自检格式，而是以确定性代码构建真值锚点与硬验证器（Verifiers）。 | • **45 源 100% 无损底稿**：全量结构化总表与公告/研报/调研问答/快讯原文（`[A/N/W/F#]`）由 Python 直拼入共享前缀，零摘要损耗。<br>• **0ms 确定性环境校验器（`verifiers.py`）**：Python 直算剩余交易日 $\sqrt{t/5}$ ATR 与 52 周 `P10/P50/P90` 客观波动带、支持否定语义排除的硬风险与除权/极端跨度价格扫描、引证 `[ID]`/URL 与无编号自由文本核查，以及终审支撑/压力位与区间倒挂自动修正。<br>• **硬风控状态机**：A 股 `T+1` 可卖股数账本重放、破位/黑天鹅强制禁买护栏、周末真实周 K 线客观回测计分。 |
| **二、物理级上下文隔离与两轮正面交锋** | 在存在真实统计偏误处施行物理隔离，再通过二轮正面交叉质证拆穿片面叙事。 | • **首轮对抗隔离（`Bull R1` ‖ `Bear R1`）**：多空互不可见且屏蔽持仓，破除 A 股卖方语料天然唱多偏误与单上下文自洽幻觉。<br>• **一审防锚定与二轮交叉反驳（`Judge R1` → `中立审计` → `Round 2`）**：一审裁判**严禁提前站队下结论**，先提炼分歧并抛出尖锐质证；经按需外搜与中立争议事实审计（核查原编号内数值与因果是否被曲解）后，多空于第 2 轮首次直面彼此论点展开正面反驳与坦承让步，最终由 `Judge R2` 落槌。<br>• **盲测成本隔离（`Judge R2` → `Position Advice`）**：行情裁决全程物理屏蔽个人持仓股数与成本价，待客观评级锁定后方解耦生成仓位预案。 |
| **三、冗余瓶颈消融**<br>*(降延迟、保深度、吃满前缀缓存)* | 砍除有损且阻塞的弱模型前置摘要与无效空搜，但不牺牲多空交叉质证深度。 | • **消融阻塞式 `fact_sheet` 前置摘要**：移除开辩前的小模型串行摘要等待与信息漏损；全部 7 个盲审阶段自第 1 个 Token 起共享 **100% 字节一致的 `systemInstruction`**，消除信息断层并自动吃满 **隐式前缀缓存（Implicit Prefix Caching）** 折扣。<br>• **按需二轮检索（`0~3` 路并行）**：若 45 源卷宗与首轮 `[G#]` 已覆盖外部事实，一审返回 `[]` 直接跳过二次联网检索（0 次空搜），直接基于一手底稿开展中立审计与二轮交锋。 |

---

### 推演与全周期追踪流程总览

| 阶段 | 负责模块 | 默认执行引擎 | 运行方式与核心职责 |
| :--- | :--- | :--- | :--- |
| **1. 四十五源采集** | `market_intel.py` / `kline.py` | 纯 Python（多级自动容灾） | 并发直连采集 33 个股源 + 12 全市场源；7 模块 `push2` 容灾、3 级 K 线兜底、合同负债补齐、除权折算标注与文本净化 |
| **2. 首轮增量外搜** | `GeminiSearchClient` *(可选博查/Tavily/Serper)* | `gemini-4-neon`（三路并行） | 45 源底牌前置防重，并行深挖 ① 催化/互动、② 独立配额反共识暗雷、③ 行业与海外链，三级信源分层汇入 `[G1]~[Gn]` |
| **3. 环境审计与前缀** | `verifiers.py` / `prompts.py` | 纯 Python（`0ms` / `0 Token`） | 直算 $\sqrt{t/5}$ 波幅校准带、否定语义感知的硬风险与异常跨度扫描，封装 7 阶段 100% 字节一致无损共享前缀 |
| **4. 首轮盲测与编号对账** | `bull_r1` ‖ `bear_r1` → `verifiers.py` | `gemini-4-carbon` + Python 校验 | 信息隔离下多空并行独立举证；接 `<1ms` Python 证据编号真实性、无编号自由引用拦截与除权口径对账 |
| **5. 裁判一审质证** | `judge_r1` | `gemini-4-carbon` | **严禁提前站队定性**：核查引证、凝练核心争议焦点、向多空分别下发必答质证问题，并按需提出 `0~3` 项外部盲区检索词 |
| **6. 按需追证与中立审计** | `gemini_search_r2` → `dispute_fact_check` | `gemini-4-neon` + `gemini-4-carbon` | 无外部盲区则 0 次跳过外搜，有盲区则 1 问 1 路并行追证；中立审计员逐条核对原编号内具体数字与因果是否被曲解 |
| **7. 二轮交锋与终审落槌** | `bull_r2` ‖ `bear_r2` → `verifiers.py` → `judge_r2` | `gemini-4-carbon` + Python 校验 | 多空首次交叉审视对方论点并正面反击、回应必答题与坦承让步；经二轮编号对账后由终审裁判落槌，并执行终审价位硬护栏 |
| **8. 解耦持仓应对预案** | `position_advice` | `gemini-4-carbon` (`thinking_budget=1024`) | 客观裁决锁定后读取 SQLite 账本（4 位小数成本与板块交易规则），生成四情景风控预案 |
| **9. 周中快检与周末复盘** | `midweek.py` / `review.py` | `gemini-4-neon` / `gemini-4-carbon` | 重放 `T+1` 可卖股数并执行 7 档原预案纪律快检（内置破位禁买与锁仓硬护栏）；周末对照真实周 K 复盘并沉淀 `[MEM*]` |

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

### 工作台核心特性

- **自然周卷宗卡片与全流程 Markdown 归档**：每只自选股每一自然周收拢为单一卷宗卡片（压力位在上、支撑位在下，贴合看盘直觉），支持 `v1 / v2 / v3` 顶部切换、毛玻璃周中快检弹窗与卡片内流光扫描动效、前序版本逻辑审计、完整运行日志留存及一键导出规范编号之本地 `.md` 报告。
- **桌面端、宽屏 Web 与移动端触控全适配**：既可作为 Windows 无边框桌面应用运行，亦可在宽屏浏览器居中悬浮展示（`1380px`），并在手机端自动切换为三级栈式导航（`自选列表 ↔ 个股详情 ↔ 推演报告`，支持滑动返回）、底部抽屉弹窗及完整 HTML5 Canvas K 线/分时触控手势（单指长按十字线查价、单指平移、双指捏合缩放与区间滑块拖拽）。
- **明晰之持仓账本与双形态部署**：成本价保留 4 位小数精度，自动核算 `T+1` 可卖股数、自定义券商费率及全流程 Token 与前缀缓存折后费用；支持子路径反向代理、`APP_DB_PATH` 环境变量及 `requirements-server.txt` 轻量服务端部署。

详尽技术架构请参阅 [docs/architecture.md](docs/architecture.md)。

### 快速启动

```powershell
# 1. 创建虚拟环境并安装依赖（服务端无头 Web 部署可使用 requirements-server.txt）
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动桌面客户端（或直接运行 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

首次启动后，于右上角「设置」中配置服务密钥（保存时自动校验连通性）。默认统一 Gemini 栈仅需配置一枚 Gemini API Key 即可贯通全链路（`gemini-4-carbon` 负责两轮对抗辩论、中立争议审计与终审，`gemini-4-neon` 负责 Google 降噪检索与周中 `T+1` 纪律快检），同时保留 `DeepSeek`、`博查`、`Tavily`、`Serper` 及其他 OpenAI 兼容模型备选。

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅作个人交易逻辑留档、一手数据分析与多智能体研究之用，不构成任何投资建议或收益承诺。证券市场瞬息万变，请秉持独立审慎之判断，自担相应投资风险。
