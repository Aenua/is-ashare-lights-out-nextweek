# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文)

---

<a id="english"></a>

## English

A local-first desktop and web workbench for **natural-week A-share market reasoning, adversarial multi-agent deliberation, deterministic risk verification, and personal trading-logic archival**.

### Design Philosophy: Aging-Proof Environmental Harness Over Cognitive Crutches

This system is not designed to supersede human judgment in capital markets. Its purpose is to establish a disciplined, auditable analytical protocol: **ground every inquiry in 45 deterministic first-hand feeds with multi-tier failover, isolate adversarial perspectives where confirmation bias actually arises, verify claims through deterministic code rather than redundant LLM self-review, and archive each security's weekly thesis into a single Natural-Week Dossier (`v1 → v2 → v3…`) closed by an objective weekend K-line review**.

#### The Bitter Lesson in Agent Engineering: Environmental vs. Cognitive Harness

As foundation models expand their native reasoning horizons every few months, rigid "workflow-first" orchestration quickly accumulates **Harness Debt**—paying per-request interest in duplicated tokens, serial waiting barriers, lossy text-to-text handoffs (*telephone games*), correlated homogeneous `LLM-as-a-Reviewer` blind spots, and weak-model summaries that cap a stronger model's ceiling.

To build an **aging-proof architecture** whose value compounds rather than decays as models improve, this project strictly separates **Environmental Harness** (which we harden in deterministic Python) from **Cognitive Harness** (which we actively ablate):

| Architectural Layer | Engineering Principle | How It Is Realized in `lights-out` |
| :--- | :--- | :--- |
| **1. Environmental Harness**<br>*(Appreciates with stronger models)* | Connect probabilistic models to deterministic ground truth, mathematical anchors, and hard state boundaries instead of lecturing prompts on arithmetic or format rules. | • **45-Source Lossless Dossier**: 100% of structured tables & primary texts assembled by Python with zero LLM compression loss.<br>• **0ms Deterministic Verifiers (`verifiers.py`)**: Exact $\sqrt{t/5}$ ATR & 52-week `P10/P50/P90` volatility bands, pre-split/outlier price scanners, exact `[ID]` citation grounding audits, and post-verdict price/range inversion repairs.<br>• **Hard Trading Guardrails**: Deterministic A-share `T+1` sellable-share ledger replay, broken-thesis buy blocks, and real weekly K-line backtest scoring. |
| **2. Principled Context Boundaries**<br>*(Information-theoretic isolation, not roleplay)* | Split contexts **only** where single-context attention suffers provable contamination, confirmation bias, or raw-data rot. | • **Adversarial Framing (`Bull` ‖ `Bear`)**: Parallel isolated contexts break single-pass sycophancy and the structural bullish bias of A-share sell-side coverage.<br>• **Blind-Test Cost Isolation (`Judge` → `Position Advice`)**: Personal share counts and cost basis are physically withheld until market adjudication is locked.<br>• **Search Garbage Collection (`GeminiSearchClient`)**: Lightweight sub-agents filter web clickbait/PR fluff and discard raw web noise before injecting clean `[G1]~[Gn]` facts. |
| **3. Cognitive Harness Ablation**<br>*(Eliminating per-request Harness Debt)* | Never pay serial LLM latency/tokens for tasks a deterministic verifier can prove in `<1ms` or that add zero new external facts. | • **Ablated Blocking `fact_sheet` LLM Digest**: Primary filings, Q&A, news & telegraph go verbatim into the shared prefix—no weak-model summary biasing flagship reasoning.<br>• **Ablated Same-Model `dispute_fact_check`**: Replaced correlated homogeneous LLM review with Python's deterministic citation & ex-rights ledger.<br>• **Adaptive Round-2 Escalation**: Settles in **1 round** when no external factual blind spots remain; escalates to Round 2 **only** when targeted verification search retrieves new external evidence. |

---

### Complete End-to-End Deliberation & Lifecycle Workflow

```mermaid
flowchart TD
    Start(["Select Watchlist Security & Trigger Weekly Deliberation"]) --> P1["Phase 1: 45-Source Primary Acquisition & Multi-Tier Failover (33 Stock + 12 Market Feeds)"]
    Start --> P2["Phase 2: Context-Primed Round-1 Parallel Web Research (gemini-4-neon 3-Way Search -> G1..Gn)"]
    P1 --> P3["Phase 3: 0ms Python Environmental Audit & Lossless Shared Prefix (sqrt(t/5) Band + Outlier Scan + Prefix Cache)"]
    P2 --> P3

    P3 --> BullR1["Phase 4a: Bull R1 (Blind Parallel) — Independent Bullish Thesis & Weak-Link"]
    P3 --> BearR1["Phase 4b: Bear R1 (Blind Parallel) — Counter-Consensus Risk Thesis & Weak-Link"]

    BullR1 --> CitAudit1["Phase 4c: <1ms Python Citation & Ex-Rights Verifier (Ground-Truth ID/URL Audit)"]
    BearR1 --> CitAudit1

    CitAudit1 --> JudgeR1["Phase 5: Judge Cross-Audit & Adaptive Routing (Disputes + Direct Verdict + 0-3 Queries)"]

    JudgeR1 --> HasGap{"External Factual Blind Spot? (followup_queries > 0)"}
    HasGap -- "No (0 Blind Spots)" --> DirectLock["Adaptive Single-Round Direct Verdict (Skips Zero-Info R2 Restatement)"]
    HasGap -- "Yes (1-3 Parallel Queries)" --> R2Search["Phase 5b: On-Demand 1-to-1 Parallel Web Verification"]

    R2Search --> FoundNew{"New External Facts Found? (followup_web > 0)"}
    FoundNew -- "No (0 New Hits)" --> DirectLock
    FoundNew -- "Yes (New Evidence Arrived)" --> R2Rebuttal["Phase 5c: Round-2 Parallel Cross-Rebuttal (Bull R2 and Bear R2)"]
    R2Rebuttal --> JudgeR2["Phase 5d: Python R2 Citation Audit -> Judge R2 Final Blind Verdict"]

    DirectLock --> Guard["Phase 6a: 0ms Post-Verdict Hard Guardrails (Support <= Resistance & Range Sanity)"]
    JudgeR2 --> Guard

    Guard --> PosAdvice["Phase 6b: Decoupled Personal Position Playbook (4-Decimal Cost Ledger -> 4 Scenarios)"]
    PosAdvice --> Dossier[("SQLite Natural-Week Dossier: v1 -> v2 -> v3...")]

    Dossier --> Midweek["Phase 7a: Intra-Week Quick Check (Live Data + T+1 Sellable Replay + Playbook Guardrails)"]
    Dossier --> Review["Phase 7b: Unified Weekend Trajectory Review (Actual Weekly K-Line -> stock_memories MEM*)"]
    Review -. "Feeds Next Week Phase 1" .-> P1
```

#### Step-by-Step Pipeline Breakdown

1. **Phase 1 — 45-Source Primary Acquisition, Failover & Temporal Anchoring (`src/data/market_intel.py`, `src/data/kline.py`)**
   - Concurrently pulls **33 security-specific** and **12 market-wide** public feeds directly without commercial API keys (12 market feeds use a 10-minute SQLite cache).
   - **Multi-Tier Failover**: When Eastmoney's `push2` cluster undergoes maintenance (`HTTP 502`), all 7 dependent modules fail over automatically within milliseconds to Tencent (`qt.gtimg.cn`), Cailianpress (`x-quote.cls.cn`), Sina MoneyFlow, and Eastmoney F10 (`emweb`), paired with a **Tencent → Eastmoney → Sina** 3-tier K-line fallback.
   - **Data Hygiene & Natural-Week Window**: Infers the exact `Mon–Fri` natural-week target window and remaining trading days $t \in \{1,2,3,4,5\}$; enriches F10 balance sheets with **Contract Liabilities** and **Short-Term Loans YoY**; matches 2–4 peer boards across ~496 sectors; annotates pre-split historical target/block/insider prices with adjusted equivalents (`[除权前未复权价]`); segments management Q&A on semantic boundaries; and folds stale historical disclosures (`>12–18m`).

2. **Phase 2 — Context-Primed Round-1 Parallel Web Research (`src/llm/clients.py`, `src/debate/engine.py`)**
   - **Sub-Agent Garbage Collection**: Briefs **`gemini-4-neon` (Google Search)** (or `Bocha` / `Tavily` / `Serper`) with known themes, financial anomalies, and already-fetched announcement titles so search queries probe genuine incremental blind spots rather than re-fetching exchange filings.
   - **Three Concurrent Lenses**: Executes (i) catalysts, investor Q&A (`上证e互动` / `互动易`), and open discovery, (ii) an **isolated-quota counter-consensus risk lens** (preventing bullish PR from crowding out downside checks), and (iii) high-frequency industry and global supply-chain signals.
   - **Anti-Spam & Three-Tier Stratification**: Drops tape-recap bots, multi-stock ranking dumps, and ETF boilerplate (`≤1`), sorting verified survivors into **`[权威一手]` (Primary Authorities)**, **`[主流财经]` (Mainstream Financial Press)**, and **`[一般网媒/需甄别软文]` (General Web Media)** as numbered `[G1]~[Gn]` items with archived provenance URLs.

3. **Phase 3 — 0ms Python Environmental Audit & Byte-Identical Lossless Prefix (`src/debate/verifiers.py`, `src/debate/prompts.py`)**
   - **100% Lossless Assembly**: Serializes every structured indicator (`[Q/T/C/F/R/M#]`), every unstructured primary text (`[A#]` filings, `[F#]` broker abstracts & survey Q&A, `[N#]` filtered stock news, `[W#]` filtered telegraph, `[MEM#]` review memories), and all `[G1]~[Gn]` web facts verbatim—with **zero intermediate LLM summarization**.
   - **Deterministic Mathematical & Risk Anchors**: Computes the exact $\sqrt{t/5}$-scaled ATR price band and 52-week `P10/P50/P90` return quantiles in Python, scans for pre-split/outlier price mentions (`>2.4x` or `<0.42x` spot) and hard filing/balance-sheet red flags, and seals one **100% byte-identical `systemInstruction`** shared from token 0 by every blind stage to maximize provider **Implicit Prefix Caching**.

4. **Phase 4 — Round-1 Blind Adversarial Deliberation & `<1ms` Citation Grounding Audit (`bull_r1` ‖ `bear_r1`)**
   - Flagship reasoning agents (`gemini-4-carbon` by default) construct independent bullish and counter-consensus bearish cases **in parallel**, strictly blind to each other and to the user's holdings. Each side cites explicit dossier IDs (`[Q1]`, `[T3]`, `[C6]`, `[A1]`, `[G1]`) and discloses its own `weak_link`.
   - **Code-Level Anti-Hallucination & Citation Verifier**: Python forcibly clears fabricated `search_highlights` when zero external sources exist, then cross-checks every cited `[ID]` and URL against the lossless dossier in `<1ms`—producing a deterministic **Ground-Truth Citation Ledger** that flags non-existent IDs and pre-split price citations.

5. **Phase 5 — Judge Cross-Audit & Adaptive Round-2 Escalation Gate (`judge_r1` → Direct Verdict vs. Round 2)**
   - The blind `Judge` evaluates `Bull R1` and `Bear R1` alongside Python's Ground-Truth Citation Ledger and $\sqrt{t/5}$ volatility anchor, extracting `consensus_facts`, `key_disputes`, cross-examination questions, a complete `direct_verdict`, and `0–3` optional `followup_queries`:
     - **Fast Path — Adaptive Single-Round Direct Verdict (`followup_queries = []` or `0` new R2 hits)**: When existing 45-source and `[G#]` evidence already covers all verifiable facts, the engine **skips zero-information-gain Round-2 restatement** and locks `direct_verdict` immediately (**only 3 blind flagship calls total**).
     - **Escalated Path — Targeted Verification & Round-2 Cross-Rebuttal (`followup_web > 0`)**: When `1–3` parallel Round-2 verification searches uncover genuinely new external facts (`[追证1]~[追证k]`), `Bull R2` and `Bear R2` reconvene in parallel to confront the new evidence, answer the Judge's questions, and record explicit `concessions`; Python audits Round-2 citations, and `Judge R2` renders the final blind verdict (including `prior_version_audit` when running `v2+` in the same natural week).

6. **Phase 6 — Post-Verdict Hard Guardrails & Decoupled Position Playbook (`enforce_verdict_guardrails` → `position_advice`)**
   - **Post-Verdict Verifier**: Deterministically enforces `support_price <= resistance_price`, `expected_low_pct <= expected_high_pct`, `0..100` confidence bounds, and canonical 5-tier rating enums (`吃大肉 / 小吃一口 / 震荡磨人 / 关灯预警 / 关灯吃面`).
   - **Decoupled Personal Strategy**: Only after the objective market verdict is immutable does a capped-budget (`thinking_budget=1024`) stage read the user's SQLite trade ledger (`shares`, 4-decimal `avg_cost` / `diluted_cost`) to generate a 4-scenario contingency plan (`突破压力位应对`, `跌破支撑/证伪线风控`, `缩量震荡处理`, `风控纪律线`).

7. **Phase 7 — Intra-Week Playbook Quick Check (`midweek.py`) & Unified Weekend Review (`review.py`)**
   - **Mid-Week Quick Check (Tier-1)**: Triggered via an in-app frosted-glass modal with in-card scan animation (no auto-navigation hijack). Concurrently fetches live Tencent quote + latest 6 filings + 6 news + 6 filtered telegraph items, replays the SQLite trade ledger to compute **exact A-share `T+1` sellable vs. same-day locked shares**, maps current price action against the locked `position_advice` into 7 standardized discipline tags (`持仓观望`, `空仓等待`, `接近支撑·观察低吸`, `接近压力·分批减仓`, `触发风控·防守减仓`, `T+1锁仓·次日应对`, `逻辑生变·暂停操作先重推`), and enforces hard Python guardrails (blocking buy hints on `recommend_revision`, `BLACK_SWAN`, or bearish ratings; blocking same-day sell hints when `T+1` sellable shares equal `0`) while keeping personal cost isolated from future `v2+` blind debates.
   - **Unified Weekend Trajectory Review**: Evaluates the complete weekly version chain (`v1 → v2 → v3…`) against actual weekly K-line performance in a single consolidated review, scoring `Bull`, `Bear`, and `Judge`, auditing whether midweek revisions added alpha or chased noise, and distilling reusable lessons into `stock_memories` (`[MEM*]`) for subsequent weeks.

---

### Stage & Engine Summary

| Phase | Module | Default Engine | Execution Mode & Role |
| :--- | :--- | :--- | :--- |
| 1. Primary 45-Source Packet | `market_intel.py` / `kline.py` | Pure Python (Multi-Tier Failover) | Concurrent first-hand acquisition, `push2` & K-line failover, pre-split annotation & noise hygiene |
| 2. Round-1 Web Exploration | `GeminiSearchClient` *(or Bocha/Tavily/Serper)* | `gemini-4-neon` (3-way parallel) | 45-source-primed retrieval across catalysts, isolated counter-consensus risks & industry chains → `[G1]~[Gn]` |
| 3. Environmental Audit & Prefix | `verifiers.py` / `prompts.py` | Pure Python (`0ms`, `0` tokens) | $\sqrt{t/5}$ volatility band, risk/outlier scan, 100% lossless byte-identical `systemInstruction` (prefix cached) |
| 4. Round-1 Blind Debate & Audit | `bull_r1` ‖ `bear_r1` + `verifiers.py` | `gemini-4-carbon` + Python Verifier | Parallel isolated thesis construction followed by `<1ms` deterministic `[ID]`/URL & ex-rights grounding audit |
| 5a. Judge Audit & Adaptive Gate | `judge_r1` | `gemini-4-carbon` | Cross-examines R1, drafts `direct_verdict`, and issues `0–3` `followup_queries` (settles directly if `0` new facts) |
| 5b. Conditional Round-2 Escalation | `gemini_search_r2` → `bull_r2` ‖ `bear_r2` → `judge_r2` | `gemini-4-neon` + `gemini-4-carbon` | Executed **only** when R2 search retrieves new external evidence (`followup_web > 0`); cross-rebuttal & final verdict |
| 6. Guardrails & Position Playbook | `verifiers.py` → `position_advice` | Pure Python + `gemini-4-carbon` | Repairs price/range inversions, then generates decoupled 4-scenario playbook from 4-decimal personal cost ledger |
| 7. Mid-Week Check & Weekend Review | `midweek.py` / `review.py` | `gemini-4-neon` / `gemini-4-carbon` | `T+1`-aware playbook discipline check with hard risk guardrails; unified weekend K-line review & `[MEM*]` archival |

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

- **Natural-Week Dossier & Markdown Archival**: Consolidates each `(security, natural_week)` into a single playing-card dossier (resistance above support, intuitive chart alignment) with inline `v1 / v2 / v3` version switching, in-card midweek scan animations with explicit view confirmation, `prior_version_audit` callouts, persisted telemetry logs, and one-click `.md` export.
- **Responsive Watchlist & Multi-Period Charting**: Decoupled asynchronous loading with in-memory TTL caching and long-press drag-and-drop ordering (`sort_order`); up to 30 trading days of intraday trends with calibrated STAR Market (`688xxx`) share-unit VWAP, daily/weekly/monthly K-lines (`qfq/hfq/none`), support/resistance overlays, and multi-timezone market index bars.
- **Transparent Portfolio Ledger & Deployment Flexibility**: Tracks 4-decimal cost basis, `T+1` sellable availability, configurable brokerage fees, and token/cache expenditure inside SQLite (`data/app.db` or `APP_DB_PATH`), running seamlessly either as a frameless Windows desktop app (`PyWebView`) or behind a reverse-proxied FastAPI web service (`requirements-server.txt`).

Further technical notes are documented in [docs/architecture.md](docs/architecture.md).

### Quick Start

```powershell
# 1. Create a virtual environment and install desktop dependencies (use requirements-server.txt for headless web deployment)
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch the desktop application (or run 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py
```

Configure API credentials in **Settings** upon first launch (connectivity is verified automatically on save). One Gemini API key suffices for the default unified stack (`gemini-4-carbon` for adversarial deliberation and adjudication; `gemini-4-neon` for Google Search and `T+1`-aware midweek checks), while `DeepSeek`, `Bocha`, `Tavily`, `Serper`, and OpenAI-compatible endpoints remain supported.

### Running Tests

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### Disclaimer

> This software is intended solely for personal trading-logic archival, primary data analysis, and multi-agent research. It does not constitute investment advice or any guarantee of financial return. Securities markets entail inherent uncertainty; all investment decisions are made independently at the user's own risk.

---

<a id="中文"></a>

## 中文

一款支持本地桌面与私有 Web 部署的投研工作台，致力于 **A 股自然周行情推演、多智能体对抗辩论、确定性风控校验与个人交易逻辑留档**。

### 设计理念：构筑抗老化的「环境层脚手架」，消融贬值的「认知层拐杖」

本工具并非旨在替代投资者的独立判断，其立意在于建立一套审慎、可溯源的周度投研规程：**以 45 项官方一手数据（内置多级自动容灾）为客观底座，仅在存在真实统计偏误处施行物理上下文隔离，以 0 毫秒确定性代码校验替代同源大模型的重复软审核，并以「一票一周一本卷宗（`v1 → v2 → v3…`）」收拢周初推演、周中 `T+1` 纪律快检与周末实盘周 K 复盘，使交易前之思辨、盘中之权衡、周末之检讨皆有据可查、有迹可循。**

#### 《苦涩的教训》在 Agent 工程层的映射：环境层硬化 vs. 认知层消融

在底层基础模型能力每半年外扩一次的演进周期中，早期重度依赖固定工作流编排（Workflow-first）的架构极易积攒沉重的 **「脚手架债务（Harness Debt）」**——这种债务在每一次线上推演时都会强制扣息：表现为成倍膨胀的 Token 消耗、串行阻塞的端到端延迟、跨智能体有损自然语言转述（“传话游戏”）、同源模型互审的共模盲区（`LLM-as-a-Reviewer`），以及用弱模型的摘要先验锁死强模型的原生推理上限（**昨天抬高下限的拐杖，沦为今天压低上限的天花板**）。

为此，本系统将架构严格切分为随模型升级持续增值的 **「环境层脚手架（Environmental Harness）」**、具备信息论依据的 **「物理隔离边界」**，以及主动做减法砍除的 **「认知层脚手架（Cognitive Harness）」**：

| 架构分层 | 核心工程准则 | 在本系统中的落地实现 |
| :--- | :--- | :--- |
| **一、环境层脚手架**<br>*(随模型变强产生指数级杠杆)* | 不在 Prompt 里教模型做算术与格式自检，而是用确定性代码打造高信噪比真值锚点与硬验证器（Verifiers）。 | • **45 源 100% 无损底稿**：全量结构化总表与公告/研报/调研问答/快讯原文由 Python 直拼，零模型压缩损耗。<br>• **0ms 确定性环境校验器（`verifiers.py`）**：Python 直算剩余交易日 $\sqrt{t/5}$ ATR 与 52 周 `P10/P50/P90` 客观波动带、除权与极端跨度价格扫描、多空引证 `[ID]` 真值对账单，以及终审支撑/压力位倒挂自动修正。<br>• **硬风控状态机**：A 股 `T+1` 可卖股数账本重放、破位/黑天鹅强制禁买护栏、周末真实周 K 线客观回测计分。 |
| **二、物理级上下文隔离**<br>*(信息论反偏误，绝非拟人化伪分工)* | 拒绝“产品经理→架构师→测试”式的同源角色扮演；**唯在单一上下文必然产生统计污染或注意力腐烂处**方拆分子代理。 | • **对抗性视角隔离（`Bull` ‖ `Bear`）**：A 股卖方语料天然唱多，单上下文极易陷入自洽偏误；并行物理隔离多空目标函数以切断路径依赖。<br>• **盲测成本防锚定（`Judge` → `Position Advice`）**：行情裁决全程物理屏蔽个人持仓与成本价，待客观评级锁定后方解耦生成仓位预案。<br>• **搜索上下文垃圾回收（`GeminiSearchClient`）**：由轻量模型并行外搜、过滤软文与资金流复读机并丢弃脏网页，仅将提纯后的 `[G1]~[Gn]` 注入主模型，防止注意力稀释（Context Rot）。 |
| **三、认知层脚手架消融**<br>*(主动退出的能力，清零线上扣息)* | 凡确定性代码可在 `<1ms` 证伪之事，或无新增外部事实输入之空转轮次，一律从串行链路中消融。 | • **消融阻塞式 `fact_sheet` 摘要**：移除辩论前的轻量模型串行摘要关卡，消除 10~20 秒等待与弱模型摘要对主推理模型的先验锚定干扰。<br>• **消融同源 `dispute_fact_check` 软审核**：不再用同一个主模型多跑一轮去“猜”引用真伪，由 Python 编号真值对账器零成本替代。<br>• **按需自适应二轮机制**：无未解外部事实盲区时**单轮直裁**（盲测仅 3 次调用）；唯二轮定向追证抓回**新增外部证据**时方升级开启二轮交叉质证。 |

---

### 周度推演与全周期追踪完整流程详解

```mermaid
flowchart TD
    Start(["选定自选标的 · 启动自然周推演"]) --> P1["阶段 1：45 源一手数据并发采集与多级容灾（33 个股源 + 12 全市场源 · 除权标注与降噪）"]
    Start --> P2["阶段 2：底牌前置的首轮三路并行联网深挖（gemini-4-neon 反软文门控与三级分层 -> G1..Gn）"]
    P1 --> P3["阶段 3：0ms Python 环境层确定性审计与无损共享前缀（sqrt(t/5) 波幅带 + 异常扫描 + 前缀缓存）"]
    P2 --> P3

    P3 --> BullR1["阶段 4a：多方首轮独立举证 Bull R1（盲测并行 · 挖掘催化与自省短板）"]
    P3 --> BearR1["阶段 4b：空方首轮反共识风控 Bear R1（盲测并行 · 排查暗雷与踏空边界）"]

    BullR1 --> CitAudit1["阶段 4c：<1ms Python 证据编号与除权真值对账（拦截虚构 ID 与未复权原价误用）"]
    BearR1 --> CitAudit1

    CitAudit1 --> JudgeR1["阶段 5：裁判交叉审计与自适应分流 Judge R1（审理分歧 · 拟定直裁结论与 0~3 条追证问题）"]

    JudgeR1 --> HasGap{"是否存在未解外部事实盲区？（followup_queries 非空）"}
    HasGap -- "否（现有卷宗已充分覆盖）" --> DirectLock["自适应单轮直裁落槌（消融零信息增量的二轮复述）"]
    HasGap -- "是（派发 1~3 路并行追证）" --> R2Search["阶段 5b：二轮 1 问 1 路并行定向联网追证"]

    R2Search --> FoundNew{"是否抓回新增外部硬证据？（followup_web > 0）"}
    FoundNew -- "否（0 新增有效资料）" --> DirectLock
    FoundNew -- "是（捕获新证据 追证1..k）" --> R2Rebuttal["阶段 5c：第 2 轮多空并行交叉质证（Bull R2 与 Bear R2 直面新证据反驳与让步）"]
    R2Rebuttal --> JudgeR2["阶段 5d：Python 二轮引证对账 -> 裁判终审盲测落槌 Judge R2"]

    DirectLock --> Guard["阶段 6a：0ms 终审确定性硬护栏校验（修正支撑/压力位倒挂与区间越界）"]
    JudgeR2 --> Guard

    Guard --> PosAdvice["阶段 6b：解耦生成个性化持仓应对预案（4 位小数成本账本 -> 四情景执行纪律）"]
    PosAdvice --> Dossier[("SQLite 自然周卷宗归档：v1 -> v2 -> v3...")]

    Dossier --> Midweek["阶段 7a：周中轻量快检与 T+1 预案对照（实时数据 + T+1 可卖重放 + 破位禁买硬护栏）"]
    Dossier --> Review["阶段 7b：周末单次全轨迹客观复盘（对照真实周 K 线评分 -> 沉淀经验至 stock_memories MEM*）"]
    Review -. "回流注入后续周度阶段 1" .-> P1
```

#### 七大阶段逐层展开说明

1. **阶段 1：四十五源官方一手数据采集、多级容灾与时间锚定（`src/data/market_intel.py`、`src/data/kline.py`）**
   - **并发直连与无缝容灾**：直连拉取 **33 项个股专属信源** 与 **12 项全市场宏观/流动性信源**（全市场源带 10 分钟本地缓存）。遇东方财富 `push2` 夜间维护（`HTTP 502`），7 个受影响模块毫秒级自动切换至 **腾讯行情、财联社、新浪资金流及东财 F10**；K 线内置 **腾讯 → 东财 → 新浪** 三级兜底，保障 `45/45` 满血卷宗。
   - **自然周日历推算**：严格锚定自然周（周一至周五），自动识别周末/周一盘前（覆盖整周 $t=5$ 个交易日）或周中盘后重跑（自动收敛至本周五收官的剩余 $t \in \{1..4\}$ 个交易日）。
   - **金融口径净化**：F10 资产负债表补齐 **合同负债与短期借款同比**；基于官方 `BK` 代码在 ~496 个行业板块中精确匹配 **2~4 个细分对照板块**；结合分红送转记录对历史研报目标价、大宗成交价与高管增减持价自动加注 **`[除权前未复权价，折算现口径≈…]`**；管理层调研问答（`em_survey_qa`）按完整问答边界切分，逾 12~18 个月古早记录自动折叠降噪；剔除多股资金流排行榜水文并将跨 ETF 通稿限制在 `≤1` 篇。

2. **阶段 2：底牌前置的首轮三路并行联网检索与信源分级（`src/llm/clients.py`、`src/debate/engine.py`）**
   - **上下文垃圾回收子代理**：先从 45 源数据包提炼约 300 字《已知底牌与已拉取公告清单》喂给轻量检索模型（默认 **`gemini-4-neon` + Google Search**，可选博查/Tavily/Serper），避免重复检索已知公告，并将脏网页隔离在主推理上下文之外。
   - **三路正交镜头**：并行执行 ① 个股硬催化、上下游订单与互动易/e互动回复；② **独立配额的反共识负面与潜在暗雷排查**（防止被正面通稿挤占配额）；③ 行业高频景气度与海外映射。
   - **三级信源分层**：滤除盘面播报机器人与营销软文，按域名与机构权威度自动标记为 **`[权威一手]`**（交易所、部委、互动易、`USTR`/`SEC`/`IMO`/波罗的海交易所等）、**`[主流财经]`**、**`[一般网媒/需甄别软文]`**，统一编号为 `[G1]~[Gn]` 并归档溯源 URL。

3. **阶段 3：0 毫秒 Python 环境层确定性审计与无损共享前缀（`src/debate/verifiers.py`、`src/debate/prompts.py`）**
   - **100% 无损底稿直拼（零摘要损耗）**：废除阻塞式 LLM 清洗环节，由 Python 将全部结构化指标（`[Q/T/C/F/R/M#]`）、全部非结构化一手原文（`[A#]` 公告、`[F#]` 研报摘要与调研问答、`[N#]` 精选个股新闻、`[W#]` 相关性过滤电报、`[MEM#]` 历史复盘教训）以及 `[G1]~[Gn]` 外部情报原封不动拼入共享卷宗。
   - **确定性数学与风控真值锚点**：由 Python 直接算出剩余 $t$ 个交易日的 **$\sqrt{t/5}$ ATR 自然波幅价格带** 与 **近 52 周历史周涨跌折算分位带（`P10 / P50 / P90`）**，自动扫描未复权历史价、偏离现价逾 1 倍的极端目标价警示（`anomaly_warnings`）及减持/解禁/问询/高应收高商誉等硬风险标签（`risk_red_flags`）。
   - **100% 字节一致前缀缓存**：所有盲测阶段自 Token 0 起共享完全相同的 `systemInstruction`，消除阶段间信息不对称并自动吃满大模型 **隐式前缀缓存（Implicit Prefix Caching）** 折扣。

4. **阶段 4：首轮盲测多空并行举证与 `<1ms` 证据编号真值对账（`bull_r1` ‖ `bear_r1` → `verifiers.py`）**
   - **对抗性隔离立论**：主推理模型（默认 `gemini-4-carbon`）在互不可见且完全屏蔽用户持仓的盲测环境下，并行输出多方看多报告（`bull_r1`）与空方反共识风控报告（`bear_r1`），每条核心论点须绑定精确卷宗编号（如 `[Q1]`、`[T3]`、`[C6]`、`[A1]`、`[G1]`）并坦承自身逻辑最脆弱的 `weak_link`。
   - **代码级防幻觉与引证对账**：若本轮无外部网页命中，Python 强制清空模型编造的 `search_highlights`；随后 `verify_claims_against_dossier` 在 `<1ms` 内逐条核验双方引用的所有编号与 URL 是否真实存在于卷宗内、是否踩中 `[除权前未复权价]` 条目，生成《Python 环境层确定性证据对账单》直供裁判。

5. **阶段 5：裁判交叉审计与按需自适应二轮分流（`judge_r1` → 单轮直裁 vs. 二轮升级）**
   - 独立裁判读取共享无损卷宗、多空首轮陈述及 Python 证据对账单，提炼双方共识（`consensus_facts`）、核心争议焦点（`key_disputes`）、质证问题，同步拟定基于当前完整证据的盲测终审裁决（`direct_verdict`），并严格评估是否存在外部事实盲区（`followup_queries`）：
     - **路径 A —— 自适应单轮直裁（无外部盲区 / 追证无新增，占常规标的多数）**：当 45 源官方卷宗与首轮 `[G#]` 已覆盖可查证核心事实（`followup_queries = []`），或二轮追证未检出任何新增有效资料（`followup_web = []`）时，系统**直接拒绝无信息增量的二轮车轱辘话复述**，立即采纳 `direct_verdict` 终审落槌（全程盲测仅 **3 次**主模型调用：1 组并行 + 1 次直裁）。
     - **路径 B —— 定向追证与第 2 轮交叉反击（捕获新增外部事实 `followup_web > 0`）**：当裁判指出 1~3 项足以左右胜负的外部事实盲区且并行追证抓回新硬核证据（`[追证1]~[追证k]`）时，自动升级开启第 2 轮：`Bull R2` 与 `Bear R2` 并行直面新增证据回应必答题、反驳对方并做出诚实让步（`concessions`）；经 Python 二轮引证对账后，由 `Judge R2` 综合新证据下达终审裁决（若属同周 `v2+` 更新，同步输出《较本周前序版本逻辑审计》）。

6. **阶段 6：终审确定性价位护栏与解耦持仓应对预案（`enforce_verdict_guardrails` → `position_advice`）**
   - **0ms 终审硬护栏**：确定性代码自动校验并修复可能出现的 `支撑位 > 压力位` 倒挂、`预期区间下沿 > 上沿` 倒挂、置信度越界或非标五档评级（`吃大肉 / 小吃一口 / 震荡磨人 / 关灯预警 / 关灯吃面`）。
   - **解耦个人仓位映射**：待客观行情裁决完全锁定后，独立阶段（限制 `thinking_budget=1024` 快速收敛）方才读取本地 SQLite `trades` 账本重放出的真实持仓股数与 4 位小数成本价，生成四情景执行预案（`突破压力位应对`、`跌破支撑/证伪线风控`、`缩量震荡处理`、`风控纪律线`）。推演卡片按直觉将**压力位排在上方、支撑位排在下方**展示。

7. **阶段 7：周中 `T+1` 纪律快检（`midweek.py`）与周末全轨迹复盘闭环（`review.py`）**
   - **周中快检（Tier-1 原预案纪律执行官）**：点击推演卡片快检按钮弹出统一毛玻璃备注窗，巡检期间卡片内保持流光扫描动效，完成后就地展示状态与「查看」入口（不强制跳页打断浏览）。后端并发拉取最新实时价 + 6 条最新公告 + 6 条个股新闻 + 6 条过滤电报，同时重放本地交易流水精确计算 **A 股当日 `T+1` 可卖股数与新开仓锁定股数**，对照原推演预案输出 7 档标准化纪律指南（`持仓观望`、`空仓等待`、`接近支撑·观察低吸`、`接近压力·分批减仓`、`触发风控·防守减仓`、`T+1锁仓·次日应对`、`逻辑生变·暂停操作先重推`），并由 Python 硬护栏兜底（触发证伪/黑天鹅/原判看空时**严禁提示买入**；当日可卖为 0 股时**严禁提示当日卖出**；且个人成本存于扩展元数据，绝不污染同周后续 `v2+` 盲测辩论）。
   - **周末单次全轨迹复盘与记忆沉淀**：周末拉取真实周 K 线，对本周同一卷宗下的 `v1 → v2 → v3` 完整轨迹做一次性统一复盘，客观量化多方、空方与裁判得分，审视周中修正究竟是“及时纠偏”还是“被盘中噪音吓跑”，并将高价值教训写入 `stock_memories`（`[MEM*]`），在下一周推演阶段 1 自动回流进共享卷宗，构成自我进化的环境记忆闭环。

---

### 阶段与引擎分工速览表

| 阶段 | 负责模块 | 默认执行引擎 | 运行方式与核心职责 |
| :--- | :--- | :--- | :--- |
| 1. 四十五源采集 | `market_intel.py` / `kline.py` | 纯 Python（多级自动容灾） | 并发采集 45 项官方一手源、`push2` 与三级 K 线兜底、除权折算标注与文本净化 |
| 2. 首轮增量外搜 | `GeminiSearchClient` *(可选博查等)* | `gemini-4-neon`（三路并行） | 45 源底牌前置防重，并行深挖催化、独立配额反共识暗雷与行业链 → `[G1]~[Gn]` |
| 3. 环境审计与前缀 | `verifiers.py` / `prompts.py` | 纯 Python（`0ms` / `0 Token`） | 直算 $\sqrt{t/5}$ 波幅校准带、硬风险与异常跨度扫描，拼装 100% 无损且字节一致前缀缓存 |
| 4. 首轮盲测与对账 | `bull_r1` ‖ `bear_r1` + `verifiers.py` | `gemini-4-carbon` + Python 校验 | 盲测并行对抗立论，接 `<1ms` Python 证据编号真实性与除权口径真值对账 |
| 5a. 裁判审计与分流 | `judge_r1` | `gemini-4-carbon` | 对照真值账单交叉审计，拟定 `direct_verdict` 并判定 `0~3` 项外部盲区（无新事实即单轮直裁） |
| 5b. 按需二轮交锋 | `gemini_search_r2` → `bull_r2` ‖ `bear_r2` → `judge_r2` | `gemini-4-neon` + `gemini-4-carbon` | **唯追证抓回新增外部证据时触发**：围绕新事实并行反驳与让步，二轮对账后终审落槌 |
| 6. 价位护栏与预案 | `verifiers.py` → `position_advice` | 纯 Python + `gemini-4-carbon` | 0ms 修正支撑/压力与区间倒挂；解耦读取 4 位小数真实成本账本生成四情景应对预案 |
| 7. 周中快检与复盘 | `midweek.py` / `review.py` | `gemini-4-neon` / `gemini-4-carbon` | 结合 `T+1` 可卖股数与硬风控护栏输出纪律操作指南；周末对照真实周 K 复盘并沉淀 `[MEM*]` |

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

- **自然周卷宗卡片与全流程 Markdown 归档**：每只自选股每一自然周收拢为单一扑克比例卷宗卡片（压力位在上、支撑位在下，贴合 K 线直觉），支持 `v1 / v2 / v3` 顶部切换、卡片内流光快检动效与手动查看确认、前序版本逻辑审计、完整运行日志留存及一键导出连续章节编号之 `.md` 报告。
- **高响应自选管理与多周期图表**：三管线异步解耦加载配合内存缓存，支持长按拖拽排序并持久化（`sort_order`）；支持最高 30 日分时走势（自动校准科创板 `688xxx` 按股计价均价线 VWAP）、日/周/月 K 线复权切换、支撑/压力参考线叠加及多时区指数栏独立刷新。
- **明晰之持仓账本与双形态部署**：成本价保留 4 位小数精度，自动核算 `T+1` 可卖股数、自定义券商费率及全流程 Token 与前缀缓存折后费用；既可通过 `FastAPI + PyWebView` 作为纯本地 Windows 桌面端运行，亦可通过 `requirements-server.txt` 部署为反向代理后的私有 Web 服务（支持 `APP_DB_PATH` 数据隔离）。

详尽技术架构请参阅 [docs/architecture.md](docs/architecture.md)。

### 快速启动

```powershell
# 1. 创建虚拟环境并安装依赖（服务端无头 Web 部署可使用 requirements-server.txt）
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动桌面客户端（或直接运行 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

首次启动后，于右上角「设置」中配置服务密钥（保存时自动校验连通性）。默认统一 Gemini 栈仅需配置一枚 Gemini API Key 即可贯通全链路（`gemini-4-carbon` 负责对抗辩论、自适应审计与终审，`gemini-4-neon` 负责 Google 降噪检索与周中 `T+1` 纪律快检），同时保留 `DeepSeek`、`博查`、`Tavily`、`Serper` 及其他 OpenAI 兼容模型备选。

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅作个人交易逻辑留档、一手数据分析与多智能体研究之用，不构成任何投资建议或收益承诺。证券市场瞬息万变，请秉持独立审慎之判断，自担相应投资风险。
