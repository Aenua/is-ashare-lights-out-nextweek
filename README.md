# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek` · **`StressTest-Bayesian-V3`**

[English](#english) | [中文](#中文) | [Whitebox Walkthrough & Math](docs/deliberation-walkthrough-and-math.md) | [推演白盒拆解与精算白皮书](docs/deliberation-walkthrough-and-math.md#中文) | [2nd-Wave De-Harnessing (`V3`)](#second-wave-en) | [第二次 Harness Debt 改版 (`V3`)](#second-wave-zh) | [PICO OS 6 Spatial XR (`pico-xr/`)](#pico-xr-en) | [PICO OS 6 空间计算版 (`pico-xr/`)](#pico-xr-zh) | [AI Agent Spec (`SKILL.md`)](SKILL.md) | [PICO XR Skills (`pico-xr/skills/`)](pico-xr/SKILL.md)

> **Architecture Milestone — Second-Wave De-Harnessing (`StressTest-Bayesian-V3`, Dec 2026) / 第二次「消除脚手架技术债（Harness Debt）」架构改版**：
> - **第一次 Harness Debt 改版（1st-Wave · 数据与环境层去拐杖化）**：废除前置小模型有损摘要（`fact_sheet`）、僵化行业搜索词模板、静态媒体分级贴纸与硬风险/日历迷信正则补丁，实现 45 源一手底稿 100% 无损直喂与轻量模型纯整数下标策展（`curate_unstructured_dossier`）。
> - **第二次 Harness Debt 改版（2nd-Wave · 多智能体拓扑与概率定价层去拐杖化）**：面向 `Gemini 4 Carbon`、`ChatGPT Astra 3`、`Claude Opus 4.7` 等新一代原生深度思考旗舰，彻底废除强行五五开站队演戏的「双轮七步戏剧化多空辩论（`mad_v2`）」，重构为 **「全景无偏因果立论 → 无上限满血反事实极限压测（SSE 流式保活 + 按需实时联网反证 `[V1..Vk]` + 可选异构双模盲审）→ Python 零 Token 贝叶斯外部视角基准率锚定与连续三态赔率树终裁」**（`1 采集 → 2 立论 → 3 压测 → 4 终裁 → 5 结论`），配套 `TIER-01 / TIER-02` 多模型分层统计护栏、周中三态分支与承重支柱健康度巡检、以及周末多分类 **Brier 概率校准分** 与 **压测四象限混淆矩阵复盘**（100% 双轨无损兼容历史 `mad_v2` 档案）。

---

<a id="english"></a>

## English

A local-first Windows desktop, private web, and PICO OS 6 spatial research workbench for **natural-week A-share market deliberation, Popperian counterfactual stress-testing (`StressTest-Bayesian-V3`), zero-token Bayesian base-rate & MECE 3-regime payoff calibration, `T+1`-aware mid-week regime/pillar patrol, empirical weekend Brier attribution, and personal trading-logic archival**.

> - **End-to-End Whitebox Walkthrough & Quantitative Math**: For an intuitive 8-room stateless isolation walkthrough, exact deterministic Python formulas ($\sqrt{t/5}$ scaling, CYQ chips, detrended HAR symmetric priors, matched-boundary alignment, piecewise-triangular $E[R]$ & Omega Ratio $\Omega$), and a calculator-verifiable live worked audit on `601975`, see **[docs/deliberation-walkthrough-and-math.md](docs/deliberation-walkthrough-and-math.md)**.
> - **AI Agent & Architecture Specs**: For autonomous coding agents or developers adapting this architecture, see [SKILL.md](SKILL.md) and [docs/architecture.md](docs/architecture.md).

---

### I. Architectural Philosophy & Two-Wave Harness Debt Elimination

Capital-market deliberation by large language models routinely fails along four structural fault lines: **sell-side optimism bias, partisan roleplay cherry-picking, personal cost-basis anchoring, and uncalibrated inside-view point predictions**. This workbench addresses those failure modes not by exhorting models to "be careful," but by embedding frontier reasoning inside a deterministic Python **Environmental Harness**:

| Architectural Layer | Governing Principle | Realization in `lights-out` (`StressTest-Bayesian-V3`) |
| :--- | :--- | :--- |
| **1. Deterministic Environmental Harness & `0`-Token Bayesian Base-Rate Anchor** | Entrust arithmetic, calendar boundaries, empirical reference-class priors, citation existence, MECE payoff continuity, and `T+1` settlement rules exclusively to `<1ms` Python verifiers—while returning 100% of causal synthesis and risk reading to frontier LLMs. | • **100% Lossless 45-Source Dossier + Index-Only Curation**: Structured tables and primary filings/transcripts (`[Q/T/C/F/R/A/M#]`) are assembled directly by Python; unstructured news, `24x7` telegraphs, and Round-1 web hits (`[N/W/G#]`) are curated by a fast integer-index-only LLM pass (`curate_unstructured_dossier`) with **zero text rewriting**.<br>• **`<1ms` Drift-Free Symmetric Priors & Piecewise-Triangular Omega Verifiers (`src/debate/verifiers.py`)**: Exact $\sqrt{t/5}$ ATR volatility scaling, median-detrended & HAR-adapted (`0.35` shrinkage) **Symmetric Bayesian Base-Rate Priors** (`33.3% / 33.4% / 33.3%` tertiles + single-sided distance exceedance ruler + 41-point `abs_quantiles` sketch over 252 daily bars), pre-split price annotations, `[ID]`/URL set-membership audits (`[Q..G#]` + `[V1..Vk]`), and piecewise-triangular **Omega Ratio** ($\Omega = E[R^+] / E[R^-]$) 3-Regime Payoff reconciliation (`compute_bayesian_payoff_ledger`).<br>• **Settlement & Cost Ledger**: 4-decimal cost basis, deterministic A-share `T+1` sellable-share replay (with post-`15:00` session rollover), and append-only `usage_events` cost accounting via `usageMetadata`. |
| **2. Popperian Falsification Topology (`Holistic Thesis → Uncapped Stress-Test → Bayesian 3-Regime Arbiter`)** | Replace theatrical 50/50 Bull-vs-Bear bickering (`Harness Debt`) with unbiased causal pillar synthesis, uncapped counterfactual pre-mortem falsification, and outside-view Bayesian updating—strictly isolated from personal holdings. | • **Node 2 Holistic Thesis (`thesis_architect`)**: Synthesizes all 45 feeds without partisan blinders into magazine-grade editorial prose + `4` weighted falsifiable pillars (`P1..P4`, $\sum w_i = 100$), physically blind to user holdings and historical memories.<br>• **Node 3 Full-Power Stress Tester (`stress_tester`, `thinking_budget=-1`)**: Streams uncapped deep reasoning over SSE (`:streamGenerateContent?alt=sse` + `includeThoughts: True`) + targeted live web verification (`[V1..Vk]`), running direction-symmetric counterfactual pre-mortems (`✓ SURVIVED` / `⚠ WEAKENED` / `✗ FALSIFIED`) with optional heterogeneous cross-model auditing (`stress_tester_provider`).<br>• **Node 4 Bayesian 3-Regime Arbiter (`regime_arbiter`) → Node 5 `Position Advice`**: Updates the Python historical base-rate prior by weighted pillar survival into a seamless 3-Regime Scenario Tree (`BULL_BREAKOUT`, `BASE_REGIME`, `BEAR_BREAKDOWN`), computing exact $E[R]$ and Payoff Asymmetry Ratio before mapping onto personal holdings. |
| **3. Prefix-Cache Alignment, Multi-Model Tier Guardrails & Brier-Calibrated Memory** | Maximize implicit prefix-cache hits across blind stages, protect second-tier BYOK models against extreme variance, and grade probability forecasts via proper scoring rules. | • **Byte-Identical Shared `systemInstruction`**: All 3 blind deliberation calls share an identical lossless dossier prefix, activating **Implicit Prefix Caching** (`90%` cached-input discount on Gemini 2.5/3/4 tiers) while cutting serial LLM hops from `7` to `3`.<br>• **Tier-Aware BYOK Guardrails (`TIER-01` vs. `TIER-02`)**: Frontier flagships (`Gemini / ChatGPT / Claude`) run unthrottled; second-tier models (`Kimi / Qwen / DeepSeek / GLM / Doubao`) automatically receive decoupled search-to-JSON degradation, `20%` Empirical Bayes shrinkage toward historical base rates, and citation-required `FALSIFIED` gates—governed by *"lower-tier models never auto-audit higher-tier primaries"* with 100% automatic fail-safe fallback.<br>• **Brier Calibration & Self-Purifying Checklist**: Weekend reviews compute multi-class **3-Regime Brier Scores** and a 4-quadrant **Stress Confusion Matrix**, retiring falsified memories and exposing surviving rules strictly to the Arbiter. |

<a id="second-wave-en"></a>

#### 1. Why Theatrical "Bull vs. Bear" Debate Became Harness Debt: Popperian Pre-Mortem & Reference-Class Forecasting

In early 2023–2024 agent architectures, instructing two LLM instances to roleplay opposing "Bull" and "Bear" personas across multiple rounds compensated for shallow single-pass attention. However, empirical A/B/C testing with frontier native-thinking models (`Gemini 4 Carbon`, `ChatGPT Astra 3`, `Claude Opus 4.7`) across live A-share securities (`招商南油 601975`, `高德红外 002414`, `中国海防 600764`, `航天彩虹 002389`) demonstrated that **forced two-round adversarial roleplay has itself degenerated into Harness Debt**:

| Failure Mode of Legacy 2-Round Bull/Bear Debate (`mad_v2`) | Empirical Distortion Observed on Live A-Share Dossiers | Structural Remedy in `StressTest-Bayesian-V3` |
| :--- | :--- | :--- |
| **1. Partisan Cherry-Picking & Accounting-Blind Rhetoric** | Assigning a partisan persona hijacks `thoughtsTokenCount` into lawyerly distortion: the Bull cites a single-day main inflow while hiding a 10-day net outflow; the Bear mechanically screams *"PE-TTM 257x bubble!"* on defense/equipment manufacturers whose Q4 revenue delivery is seasonal—ignoring surging contract liabilities and inventory buildup in the exact same packet. | • **Unbiased Synthesis + Industry-Penetrating Stress Test**: `thesis_architect` inspects all 45 feeds holistically without a forced directional mask; `stress_tester` audits cross-table accounting consistency (contract liabilities/inventory vs. static `PE-TTM`, net charter rates vs. headline freight) and **must** stamp `✓ SURVIVED` when a pillar's data and horizon hold up. |
| **2. Forced 50/50 Symmetry & Muddy Verdict Collapse** | Real market setups are rarely `50/50`. Forcing four arguments per side inflates minor background noise into theatrical crisis, nudging the Judge into uninformative verbal neutrality (`震荡磨人`) even when tail payoff skew is heavily positive or negative. | • **Contiguous MECE 3-Regime Payoff Tree & Skew Calibration**: Replaces binary winner-picking with a 3-branch probability distribution (`BULL_BREAKOUT` / `BASE_REGIME` / `BEAR_BREAKDOWN`). `reconcile_verdict_with_payoff` mathematically upgrades/downgrades flat verbal ratings whenever expected return $E[R]$ and Payoff Asymmetry Ratio exhibit heavy tail skew. |
| **3. 7-Call Serial Topology Tax & `json_mode` Thought Starvation** | Splitting deliberation across `7` ceremonial turns (`Bull R1`, `Bear R1`, `Judge R1`, `Fact-Check`, `Bull R2`, `Bear R2`, `Judge R2`) under strict `responseMimeType: "application/json"` suppresses deep multi-hop thought chains or triggers 240s non-streaming HTTP timeouts on 20k+ token reasoning bursts. | • **3 Blind Calls + Uncapped SSE Streaming (`thinking_budget=-1`)**: Collapses blind reasoning from `7` calls to `3`, uses fenced JSON (`json_mode=False`) to unlock full native reasoning, and streams `stress_tester` via `:streamGenerateContent?alt=sse` (`includeThoughts: True`) so 20k–30k thought chains never drop connections. |
| **4. Inside-View Base-Rate Neglect** | Narratives sound persuasive in isolation; without an empirical Outside-View anchor (Kahneman & Tetlock Reference-Class Forecasting), LLMs routinely assign `65%+` breakout probabilities to stocks whose historical 5-day breakout base rate is `19%`. | • **`0`-Token Python Bayesian Base-Rate Anchor (`compute_bayesian_base_rate`)**: Pre-computes rolling $t$-day empirical frequencies ($P_{\text{hist}}(\text{Bull / Base / Bear})$) from 252 daily bars in `<1ms` and requires `regime_arbiter` to justify every posterior probability shift ($\Delta P$) strictly via surviving pillars. |

> **Epistemic Boundary**: In financial econometrics, a single 5-trading-day window sits in a noisy band between microstructure momentum and quarterly fundamental realization. This workbench is engineered as an **anti-bias stress-testing, probability-calibration, and `T+1` execution-discipline harness**—asymmetric downside protection via pre-committed falsification lines—rather than a deterministic price oracle.

#### 2. Chronicle of Two-Wave De-Harnessing & Multi-Model BYOK Tiering (`TIER-01` vs. `TIER-02`)

**Harness Debt** accumulates whenever rigid engineering scaffolding built to babysit yesterday's weak models ends up **throttling or distorting today's frontier reasoning models**. `lights-out` has executed two deliberate waves of de-harnessing:

| De-Harnessing Wave | Retired Cognitive Crutch *(Harness Debt Removed)* | Aging-Proof Architecture in `lights-out` *(Scales with Frontier Intelligence)* |
| :--- | :--- | :--- |
| **Wave 1: Data & Environment De-Harnessing** | • Pre-debate weak-model `fact_sheet` LLM summarization<br>• Rigid sector search-keyword templates & post-search stock-name substring filters<br>• Static media-domain tier dictionaries (`[一般网媒]` stickers)<br>• Brittle regex risk-word scanners (`"0.0% pledge"` false alarms) & blind 4-gram text deduplication | • **100% Lossless 45-Source Raw Dossier** under one shared `systemInstruction`<br>• **Autonomous Hypothesis Search + Integer-Index-Only Curation** (`curate_unstructured_dossier`, `0` text rewriting) + transparent `(site, domain, URL)` provenance<br>• **Numeric-Set Invariance in Python; Semantic Risk in LLMs** |
| **Wave 2: Topology & Calibration De-Harnessing (`StressTest-Bayesian-V3`)** | • Theatrical 2-round, 7-call forced Bull-vs-Bear roleplay (`mad_v2`)<br>• `responseMimeType: "application/json"` thought suppression & non-streaming timeout bottlenecks<br>• Unanchored inside-view point verdicts without expected-value math<br>• One-size-fits-all prompt assumptions across disparate BYOK model tiers | • **3-Call Popperian Pipeline** (`Holistic Thesis → Uncapped SSE Stress-Test → Bayesian 3-Regime Arbiter`)<br>• **`0`-Token Python Empirical Base-Rate Anchor + Contiguous MECE Payoff Ledger** ($E[R]$, Payoff Asymmetry Ratio, plain-language human interpretations)<br>• **Tier-Aware Multi-Model Guardrails (`TIER-01` vs. `TIER-02`) & Heterogeneous Cross-Model Stress-Testing**<br>• **100% Dual-Track SQLite Compatibility** (all legacy `mad_v2` 6-node reports remain intact and readable) |

##### Multi-Model Tiering & Multi-Key Collaboration Protocol (`src/config.py` · `src/debate/engine.py`)

- **`TIER-01` Frontier Flagships (`Gemini 4 Carbon`, `ChatGPT Astra 3`, `Claude Opus 4.7`)**: Full uncapped reasoning + native live search grounding. When `2+` flagship API keys are configured, setting **Stress-Tester Collaboration (`stress_tester_provider`)** to `Auto Heterogeneous` routes Step 2 (`stress_tester`) to an independent model family (e.g., `Claude Opus 4.7` stress-testing `Gemini 4 Carbon`'s thesis) to break single-family blind spots—with **zero-interruption automatic fallback** to the primary engine on any upstream timeout or quota error.
- **`TIER-02` Contender Models (`Kimi`, `Qwen`, `DeepSeek`, `Zhipu GLM`, `Volcengine Doubao`)**: Automatically protected by three deterministic Python guardrails:
  1. **Decoupled Search-to-JSON Degradation (`allow_search_degrade`)**: Prevents tool-call + fenced-JSON formatting crashes.
  2. **`20%` Empirical Bayes Shrinkage & Tail Clamping**: Regularizes posterior probabilities toward the stock's empirical base rate ($p_{\text{adj}} = 0.80\,p_{\text{LLM}} + 0.20\,P_{\text{hist}}$) and clamps extreme tail scenarios within $\pm 2.85\,\text{ATR}_t$.
  3. **Citation-Required Falsification Gate**: Downgrades any ungrounded `FALSIFIED` stamp lacking a verified `[Q..G#]` / `[V#]` reference ID to `WEAKENED`, preventing reckless ungrounded kills.
  4. **Asymmetric Supervision Law (*"Lower-Tier Never Auto-Audits Higher-Tier"*)**: In `auto` mode, a `TIER-02` key will never be auto-assigned to audit a `TIER-01` primary model (unless explicitly selected by the user).

---

### II. Complete Lifecycle Workflows: 5-Node Deliberation, Mid-Week Patrol & Weekend Brier Review

Every security and ISO natural week (`YYYY-Www`, bounded strictly to Friday `15:00` market close) is consolidated into a single **Natural-Week Dossier (`v1 → v2 → v3…`)**.

#### 1. Natural-Week 5-Node Deliberation Workflow (`推演` · `1 采集 → 2 立论 → 3 压测 → 4 终裁 → 5 结论`)

When invoked after Friday `15:00`, across the weekend, or before Monday `09:30`, the engine targets the full upcoming 5-day trading week (`t = 5`). When invoked mid-week (Monday `15:00` through Friday `14:59`), it automatically infers the remaining `1..4` trading days ending that Friday and scales volatility bands and empirical base rates to horizon $t$.

> **Deep Dive**: See **[Whitebox Deliberation Walkthrough & Quantitative Actuarial Specification](docs/deliberation-walkthrough-and-math.md)** for the plain-language step-by-step information-barrier relay and digit-by-digit derivations of every quantitative figure ($E[R]$, $\Omega$, Pillar Survival `%`, and Matched-Boundary Priors).

| UI Node | Stage Key | Executing Component | Input Visibility & Isolation | Deterministic & Analytical Operations |
| :---: | :--- | :--- | :--- | :--- |
| **1 · Gather** (`采集`) | `data_fetch` → `dossier_curation` → `bayesian_prior` | `market_intel.py` / `GeminiSearchClient` / `verifiers.py` | 45 primary feeds (`trust_env=False`) + 3-way grounded search → `[N/W/G1..Gn]` | Concurrently fetches 33 stock + 12 market feeds (with explicit `[C6]/[M35]` failover provenance tags and `[F19]` live peer `%`); curates `[N]/[W]/[G]` strictly by integer index (`0` text rewrite); computes `<1ms` $\sqrt{t/5}$ volatility bands, pre-split outlier alerts, and **median-detrended HAR-adapted symmetric Bayesian priors** (`compute_bayesian_base_rate`), sealing one byte-identical shared `systemInstruction`. |
| **2 · Thesis** (`立论`) | `thesis_architect` | Primary reasoning LLM (`thinking_budget=8192`) → `audit_stage_citations` | Shared 45-source + `[G#]` prefix **only** *(blind to holdings & memories)* | Synthesizes cross-table price/volume, chip overhang, multi-day institutional vs. retail flows, accounting seasonality, and macro liquidity into editorial `thesis_narrative` + `4` weighted pillars (`P1..P4`), each declaring an explicit plain-language `falsifiable_premise`. Audited in `<1ms` for citation validity. |
| **3 · Stress** (`压测`) | `stress_tester` | Uncapped primary or heterogeneous LLM (`thinking_budget=-1` SSE) → `compute_pillar_stress_survival` | Shared prefix + `Thesis` + Step-1 citation audit *(blind to holdings & memories)* | Streams uncapped deep reasoning over SSE + on-demand live web search (`web_verifications` paired with `[V1..Vk]` URLs) to execute direction-symmetric counterfactual pre-mortems (`UP` checks bull traps/overhang; `DOWN` checks short-squeeze catalysts; `SIDEWAYS` checks breakout triggers), stamping each pillar `✓ SURVIVED` / `⚠ WEAKENED` / `✗ FALSIFIED` and surfacing `unpriced_tail_risks`. |
| **4 · Arbiter** (`终裁`) | `regime_arbiter` | Primary reasoning LLM (`thinking_budget=8192`, `temp=0.15`) → `compute_bayesian_payoff_ledger` | Shared prefix + `Thesis` + `Stress` + `[V#]` + **Symmetric Bayesian Prior & Exceedance Ruler** + Arbiter checklist *(blind to holdings)* | Anchors on drift-free symmetric priors (`33.3/33.4/33.3`) and weighted pillar survival to output a contiguous MECE 3-Regime Tree (`BULL_BREAKOUT`, `BASE_REGIME`, `BEAR_BREAKDOWN`) with observable intraday `trigger_condition`s; Python aligns exact `[support, resistance]` matched-boundary priors, enforces `P10/P90` tail floors prior to physical exchange limits, and computes piecewise-triangular $E[R]$, **Omega Ratio** ($E[R^+]/E[R^-]$), `TIER-02` Bayes shrinkage, and directional rating reconciliation. |
| **5 · Verdict** (`结论`) | `position_advice` | Primary LLM (`thinking_budget=1024`) + Dual-Track SQLite Persistence | Locked `Arbiter` verdict & 3-Regime Payoff + SQLite `trades` ledger snapshot | Maps the locked objective verdict onto the user's real share count, 4-decimal cost basis, and board lot rules across 4 `T+1` contingency branches, persisting both native V3 columns (`thesis_json`, `stress_test_json`, `arbiter_json`) and compatibility mirrors (`compat_bull/bear/judge`). |

#### 2. Mid-Week 3-Regime & Pillar-Health Discipline Check (`周中快检 / 更新推演` · `src/tracking/midweek.py`)

Designed for intraday or post-close execution during the active week without corrupting the blind integrity of future deliberations:

| Phase | Mechanism | Hard Guardrails & Behavioral Guarantees |
| :--- | :--- | :--- |
| **1. Incremental Pulse & Mandatory Grounded Search** | Concurrent Level-1 quote (`OHLC`, turnover, amount), intra-week daily bars, fresh filings/news/telegraph, and `1` mandatory live web verification. | Computes exact `pct_since_pred` from the prediction's anchor price, filters out prior-week stale news, and flags intraday pierces or closes beyond `support_price` / `resistance_price`. |
| **2. Post-`15:00` Aware `T+1` Ledger Replay** | `compute_t1_position_snapshot` replays `INIT / BUY / SELL / DIVIDEND / BONUS` rows and automatically rolls settlement forward once `15:00` CST close passes. | Separates holdings into `sellable_shares` and `t1_locked_shares`, while tracking `shares_at_prediction` and `trades_since_prediction`. |
| **3. 3-Regime Realization & Pillar-Health Patrol** | Lightweight model (`gemini-4-neon` or `deepseek-chat`) classifies `active_regime` (`BULL_BREAKOUT / BASE_REGIME / BEAR_BREAKDOWN`) and grades load-bearing pillars `P1..P4` (`INTACT / CHALLENGED / BROKEN`). | • `summary` remains 100% objective (zero personal cost/share leakage).<br>• **Broken-Pillar Circuit Breaker**: If **any** load-bearing (`SURVIVED`/`WEAKENED`) pillar is graded `BROKEN`, Python deterministically forces `recommend_revision = True`, `trigger_hit = 1`, and upgrades `NORMAL → WARNING` even before price breaches support. |
| **4. 7-Code Deterministic Discipline Matrix & `v2+` Stack** | `_build_disciplined_action_guide` maps actions into `HOLD_WAIT`, `EMPTY_WAIT`, `WATCH_BUY`, `PARTIAL_TAKE_PROFIT`, `DEFENSIVE_TRIM`, `T1_LOCKED_HOLD`, or `PAUSE_AND_REVISE`. | Blocks `WATCH_BUY` on `BLACK_SWAN` / `recommend_revision` / bearish ratings; blocks sells on `0` shares; converts locked same-day sells into `T1_LOCKED_HOLD`. Deep revisions (`run_midweek_revision`) preserve 3-Regime `scenarios` and `v1` history intact. |

#### 3. Weekend Zero-Harness-Debt Empirical Review, Matched-Boundary `ΔBrier/BSS` & `[H#]` Falsification Ledger (`周末复盘` · `src/tracking/review.py`)

Executed only after the target natural week closes on Friday `15:00` Beijing time (`ensure_natural_week_closed`), **100% decoupled from personal holdings (`trades`)** and **strictly anchored on `v1`** (preventing Friday half-day revisions from overwriting weekly win rates):

| Analytical Dimension | Deterministic Computation (`Python` · `zero_debt_v32`) | Open-Book Empirical Attribution (`weekly_review` Auditor) |
| :--- | :--- | :--- |
| **1. `v1`-Anchored Stratification & Matched-Boundary `ΔBrier / BSS`** | Stratifies `FULL_WEEK` (`≥4d`) vs. `SHORT_WINDOW` (`1–3d`); evaluates the identical median-detrended HAR-adapted symmetric empirical distribution on the **exact same `[b_down, b_up]` corridor** (`compute_matched_boundary_prior`) to defeat both wide-corridor Brier gaming and pre/post prior double standards; reports single-week `ΔBrier = BS_prior − BS_post` and unlocks pooled **Brier Skill Score** $\text{BSS} = 1 - \sum \text{BS}_{\text{post}} / \sum \text{BS}_{\text{prior}}$ once $N \ge 3$ weeks (`build_stock_calibration_telemetry`). | Audits probability calibration (`HIGH_PROB_HIT` / `SECONDARY_REGIME_MATERIALIZED` / `TAIL_SURPRISE`) alongside the full `v1..vN` trajectory (`per_version_eval`, isolating tactical Friday updates from genuine mid-week rescues). |
| **2. Corridor Geometry & 4-Quadrant Stress Confusion Matrix** | Evaluates `support_price / resistance_price` width efficiency vs. historical volatility (`PRECISE_BOUNDARY`, `OVERWIDE_PADDING`, `TOO_TIGHT_WHIPSAW`, or `SHORT_WINDOW_EXEMPT`); deterministically computes SQLite role score columns with `0` LLM guesswork. | Classifies every pillar stress call into **`TRUE_SURVIVAL` (`真金火炼`)**, **`TRUE_KILL` (`精准排雷`)**, **`FALSE_KILL` (`过度防卫误杀`)**, or **`MISSED_BLINDSPOT` (`漏检暗礁`)**, holding the Stress-Tester accountable against knee-jerk pessimism. |
| **3. Benchmark Excess `Alpha`, Live Index Stitch & 3-Bucket Attribution** | Stitches Friday post-close live benchmark bars (`qt.gtimg.cn`) when daily index endpoints lag; scales hit bands by $\text{ATR}_{14}\sqrt{t/5}$; filters multi-ticker robo-listicle spam & procedural board notices. | Separates realized moves into **`ENDOGENOUS_THESIS` (`内生基本面与筹码逻辑`)**, **`SYSTEMIC_BETA` (`大盘与板块系统性波动`)**, or **`EXOGENOUS_SHOCK` (`周中突发外生黑天鹅 · 免责隔离`)**. |
| **4. 3-Gate `[H#]` Stock-Specific Empirical Miss Ledger (Zero Dogma)** | One-time migration (`_migrate_zero_debt_review_v32`) archives legacy dogmatic/`GLOBAL` rules; **3-Gate physical lock** (`target_days ≥ 3`, `v1` miss or `TAIL_SURPRISE`, non-Beta + `ENDOGENOUS_THESIS`) permits at most `1` factual `[H#]` card per missed week (`FIFO ≤ 3` active per stock, `90`-day TTL, strict `origin_week < target_iso_week` temporal leakage guard). | Records strictly factual falsified business/flow assumptions (`falsified_causal_card`, rejecting imperative superstitions like *"always sell on Wednesday"*), injected losslessly as `[H#]` into `evidence_items` across Nodes 2–4. |

---

### III. Eight-Role Prompt Architecture & Live Hot-Reload Registry

All active V3 prompts follow a two-layer contract managed in `src/prompts_registry.py` and `src/debate/prompts.py`:
1. **Editable Role Instruction Layer**: Inspectable and customizable live via the top-right **`ⓘ` Architecture & Prompts Modal** (`GET / PUT /api/prompts`, `POST /api/prompts/reset`), persisted in SQLite `app_settings.prompt_overrides_json` (any retired legacy `mad_v2` override keys are silently ignored).
2. **Locked Environmental & Schema Layer**: Python automatically prepends the lossless 45-source shared prefix (for blind stages) and appends the deterministic JSON schema contract so user prompt tuning never breaks downstream parsing or prefix caching.

| # | Prompt Key | Lifecycle Node | Default Model Slot | Context Visibility & Isolation Boundary | Core Analytical Mandate & Locked Output Contract |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **0** | `_GEMINI_SEARCH_SYSTEM` *(internal)* | Search Hygiene | `gemini-4-neon` (`google_search`, `tb=1024`) | Stock identity + known 45-source filings/anomalies | **Grounded Web Exploration**: Preserves native `groundingChunks` via brief prose + fenced ```` ```json ```` output (with same-domain chunk rotation); explores 1–2 pricing variables across filings, exchange Q&A, and global supply chains → `{"items": [{title, date, site, domain, snippet, url, bucket}]}`. |
| **1** | `dossier_curation` | Node 1 (`采集`) | Cleaning fast model (`tb=512`, `0` rewrite) | Candidate `[N]` stock news, `[W]` `24x7` telegraph & `[G]` web hits + `custom_focus` | **Lossless Integer-Index Curator**: Deduplicates reposts and drops unrelated noise by outputting kept integer indices only (`keep_news`, `keep_telegraph`, `keep_web`), guaranteeing `0` character alteration of surviving primary texts. |
| **2** | `thesis_architect` | Node 2 (`立论`) | Primary reasoning LLM (`tb=8192`) | Shared 45-source + `[G#]` prefix **only** *(blind to holdings & memories)* | **Holistic Causal Thesis Architect**: Synthesizes all 45 feeds without pre-assigned bull/bear bias into magazine-grade `thesis_narrative` (`180–260` chars with `[Q..G#]` citations), cross-table `raw_data_sanity_check`, and `4` weighted pillars (`P1..P4`) with explicit `falsifiable_premise` targets. |
| **3** | `stress_tester` | Node 3 (`压测`) | Uncapped primary or heterogeneous LLM (`tb=-1` SSE + live search) | Shared prefix + `Thesis` + Step-1 citation audit *(blind to holdings & memories)* | **Full-Power Counterfactual Stress-Tester**: Runs direction-symmetric pre-mortem falsification across data/accounting seasonality, sample truncation, horizon mismatch, and chip liquidity; searches live counter-evidence (`web_verifications` → `[V1..Vk]`); stamps `SURVIVED / WEAKENED / FALSIFIED` honestly + `unpriced_tail_risks`. |
| **4** | `regime_arbiter` | Node 4 (`终裁`) | Primary reasoning LLM (`tb=8192`) | Shared prefix (incl. `[H#]`) + `Thesis` + `Stress` + `[V#]` + **Bayesian Base-Rate Prior & Calibration Telemetry** *(blind to holdings)* | **Bayesian 3-Regime & Payoff Arbiter**: Updates outside-view historical base rates and $N \ge 3$ empirical calibration telemetry by pillar survival into contiguous `BULL_BREAKOUT / BASE_REGIME / BEAR_BREAKDOWN` scenarios with observable intraday `trigger_condition`s, `arbiter_narrative`, `bayesian_shift_reason`, `lights_rating`, S/R levels, and `invalidation_triggers`. |
| **5** | `position_advice` | Node 5 (`结论`) | Primary LLM (`tb=1024`) | Locked `Arbiter` verdict & 3-Regime Payoff + live `trades` position snapshot | **Post-Verdict `T+1` Contingency Mapper**: Never alters the locked market verdict; formats 4 concise scenario playbooks (`if_breakout_resistance`, `if_break_support`, `if_sideways`, `risk_control_line`) tailored to share count, cost basis, and lot rules. |
| **6** | `midweek_check` | Mid-Week (`快检`) | Fast grounded model (`tb=2048` + `google_search`) | Original verdict, pillars & playbook + live OHLC/filings/news/telegraph + `T+1` snapshot | **3-Regime & Pillar-Health Patrol Officer**: Classifies `active_regime`, grades `pillar_health` (`INTACT / CHALLENGED / BROKEN`), keeps `summary` 100% free of personal holdings, and maps `T+1` sellable shares onto the 7-code action matrix. |
| **7** | `midweek_revision` | Revision (`修正`) | Primary reasoning LLM (`tb=8192` + search) | Prior version verdict/pillars + mid-week breach evidence & refreshed 45-source packet *(blind to holdings)* | **Deep 3-Regime Probability Reviser**: Audits broken vs. intact prior assumptions (`v1_audit`) and recalibrates the 3-Regime Scenario Tree, rating, and S/R corridor (`v2+`) for the remaining trading days of the week. |
| **8** | `weekly_review` | Post-Mortem (`复盘`) | Primary reasoning LLM (uncapped + search) | `v1`-anchored trajectory + realized daily bars + **Matched-Boundary `ΔBrier`** + corridor geometry + intra-week facts + 3-Gate status *(100% holding-agnostic)* | **Zero-Harness-Debt Empirical Auditor (`zero_debt_v32`)**: Classifies `attribution_bucket` (`ENDOGENOUS_THESIS / SYSTEMIC_BETA / EXOGENOUS_SHOCK`), populates the 4-quadrant `stress_audit`, and—only when Python's 3-Gate lock opens—records `1` factual stock-specific `[H#]` Empirical Miss Card (`FIFO ≤ 3`, `90d` TTL, `0` behavioral dogmas). |

---

### IV. Exhaustive Catalog of All 45 First-Hand Data Sources

All 45 primary sources connect directly to public domestic financial endpoints (`trust_env=False`, isolating domestic traffic from any Gemini HTTP proxy) or run deterministic local quantitative algorithms. The 12 market-wide feeds are shared across securities via a 10-minute SQLite TTL cache (`data_cache`).

#### 1. Evidence Tag Taxonomy

| Prefix | Domain | Origin | Citation & Verification Rule |
| :---: | :--- | :--- | :--- |
| `[Q#]` | Real-Time Quote & Valuation Snapshot | Tencent Level-1 Snapshot | Exact price, turnover, `PE(TTM)`, `PB`, circulating market cap |
| `[T#]` | Technicals, CYQ Chips, Quantiles & Bayesian Priors | Local Python over 260d `qfq` K-lines | `MA/MACD/RSI/KDJ/BOLL/ATR`, CYQ 90% cost band, 52w `P10/P50/P90`, rolling `1..5d` empirical base rates |
| `[F#]` | Fundamentals, Valuation Percentiles & Consensus | Eastmoney Datacenter / F10 | Multi-period financials, 500d `PE/PB/PS` rank, peers, EPS revisions, broker & survey Q&A |
| `[R#]` | Balance-Sheet & Governance Risk | Eastmoney Datacenter / F10 | AR/goodwill/contract liabilities, 90d lock-ups, pledges, insider & 5%+ holder plans |
| `[C#]` | Micro-Structure Capital Flow & Ownership | Eastmoney / Sina Failover | 5d/10d daily main/super/retail flow, margin, holder count, top-10 institutions, LHB, block trades, CBs |
| `[A#]` / `[N#]` / `[W#]` | Primary Filings, Security News & Telegraph | Eastmoney Filings / News / Cailianpress | Structured exchange announcements, plus verbatim stock news & `cls_telegraph` curated by integer index |
| `[M#]` | Macro, Liquidity, Breadth & Derivatives | Tencent / Sina / Eastmoney / CLS Failover | Global indices, A50/FX, turnover & breadth, limit-up emotion, ~496 sector flows, `IF/IH/IC/IM` basis, macro |
| `[G#]` | Round-1 Grounded External Web Intelligence | `GeminiSearchClient` *(or Bocha/Tavily/Serper)* | Verbatim pre-deliberation web facts with explicit `(site, domain, URL)` provenance in shared Node-1 dossier |
| `[V#]` | Node-3 Stress-Tester Live Counter-Evidence (`压测新证`) | `stress_tester` live grounded search | On-demand counter-evidence facts paired deterministically with grounding URLs (`[V1]~[Vk]`) and one-click UI jump |
| `[H#]` | Historical Empirical Falsification Ledger (`历史实盘证伪档案`) | `stock_memories` (`EMPIRICAL_MISS`) | Stock-specific factual falsification records (`FIFO ≤ 3`, `90d` TTL, `origin_week < target_iso_week`) verified by citation auditor |

#### 2. Stock-Specific Primary Feeds (33 Sources)

| # | Source Key (`sources_status`) | Tag | Upstream & Failover Chain | Extracted Quantitative Fields & Data Hygiene |
| :---: | :--- | :---: | :--- | :--- |
| 1 | `tencent_quote` | `[Q]` | Tencent `qt.gtimg.cn` batch Level-1 | Live price, daily `%`, turnover `%`, amount (`万元`), `PE(TTM)`, `PB`, total & circulating market cap (`亿元`). |
| 2 | `tencent_kline` | `[T]` | Tencent `fqkline` → Eastmoney `push2his` → Sina `CN_MarketData` (3-tier) | 260-day `qfq` daily `OHLCV` + turnover enrichment (`1m` & `5m` multi-day intraday with STAR Market share-to-lot VWAP calibration). |
| 3 | `technicals` | `[T]` | Local deterministic (`indicators.py`) | `MA5/10/20/60` alignment, `MACD(12,26,9)`, `RSI14`, `KDJ(9,3,3)`, `BOLL(20,2)`, `5d/20d/60d` returns, 60d high drawdown, 20d volume ratio. |
| 4 | `chip_distribution` | `[T]` | Local CYQ decay model (`indicators.py`) | Profit-chip ratio `%`, market average cost, `90%` chip cost interval `[low, high]`, chip concentration `%`, overhang/support regime. |
| 5 | `weekly_structure` | `[T]` | Local ISO-week resampling (`indicators.py`) | Weekly `MA5/10/20` & weekly `MACD`, 52-week return `P10 / P50 / P90` quantiles, weekly win rate, daily `ATR14%`, $\sqrt{5}$ weekly natural range, 1y volume percentile. |
| 6 | `em_stock_info` | `[F]` | Eastmoney `push2` → Datacenter / F10 profile fallback | Sector/industry classification, region, `ROE%`, gross & net margin `%`, revenue & net profit YoY `%`. |
| 7 | `em_financials` | `[F]` | Eastmoney `RPT_LICO_FN_CPD` (latest 4 periods) | Revenue, GAAP & non-GAAP net profit YoY, single-quarter YoY/QoQ profit, operating cash flow (`OCF`) & `OCF/Net Profit` quality ratio, debt ratio, AR turnover days. |
| 8 | `em_balance_sheet` | `[R]` | Eastmoney `RPT_DMSK_FN_BALANCE` + F10 `zcfzb` enrichment | Cash, accounts receivable YoY (`≥50%` risk flag), inventory YoY, **contract liabilities / advance receipts YoY**, goodwill/equity (`≥20%` risk flag), short-term loans YoY. |
| 9 | `em_main_business` | `[F]` | Eastmoney F10 `zygc` segment breakdown | Top revenue segments by product/region, segment revenue (`亿元`), revenue share `%`, and segment gross margin `%`. |
| 10 | `earnings_forecast` | `[F]` | Eastmoney `RPT_PUBLIC_OP_NEWPREDICT` | Latest official earnings guidance type (`预增/扭亏/预亏`), net-profit range, midpoint YoY `%`, management explanation, stale-period folding. |
| 11 | `em_dividend` | `[F]` | Eastmoney `RPT_SHAREBONUS_DET` | Cash dividend, bonus/transfer split ratios, ex-rights date (`除权除息日`)—drives automatic pre-split price annotations across broker reports, block trades & insider records. |
| 12 | `em_core_themes` | `[F]` | Eastmoney F10 `CoreConception` | Official thematic board memberships (excluding generic index/margin tags) and fundamental inclusion rationales. |
| 13 | `em_valuation_hist` | `[F]` | Eastmoney 500-trading-day valuation series | Current `PE(TTM)`, `PB(MRQ)`, `PS(TTM)` and exact 500-day historical percentile rank, min/max, and median. |
| 14 | `em_peer_compare` | `[F]` | Eastmoney F10 industry valuation + Tencent live peer `%` | Industry median/average `PE/PB/PS/PEG`, top peer multiples with live daily `change_pct`, and `1M / 3M / 6M` excess return vs. CSI 300. |
| 15 | `em_org_consensus` | `[F]` | Eastmoney institutional rating & survey summary | Covering broker count (`Buy / Add / Neutral`), multi-year consensus `EPS`, and recent institutional visit frequency. |
| 16 | `em_profit_revision` | `[F]` | Eastmoney F10 `盈利预测` monthly revision tracker | `1M / 3M` consensus `EPS` upward/downward revision momentum (`%`), projected revenue, net profit, and `ROE`. |
| 17 | `em_broker_reports` | `[F]` | Eastmoney research report center | Deduplicated sell-side report titles, ratings, target prices (auto-annotated if issued prior to ex-rights split), and core abstracts. |
| 18 | `em_survey_qa` | `[F]` | Eastmoney `RPT_ORG_SURVEY` management transcripts | Semantically segmented full Q&A blocks (up to `2,000` chars, never cutting mid-answer) from latest institutional roadshows. |
| 19 | `em_fund_flow` | `[C]` | Cailianpress `stock/fundflow` primary → Eastmoney `fflow/daykline` same-methodology zero-sum failover | Strict zero-sum order-attribution flow (`主力 + 中单 + 小单 ≡ 0`): `1d / 3d / 5d / 10d / 20d` cumulative main net flow, latest-day 4-tier breakdown (`Super / Large / Medium / Small`), and multi-day step-diff ladder (`Today → Prev 2-3d → Prev 4-5d → Prev 6-10d`); Sina non-zero-sum tick-direction feed removed to guarantee cross-run consistency. |
| 20 | `em_margin` | `[C]` | Eastmoney `RPT_MARGIN_DETAIL` | Individual stock margin financing balance (`亿元`), daily net margin buy (`万元`), short balance, and multi-day leverage delta. |
| 21 | `em_holder_num` | `[C]` | Eastmoney `RPT_HOLDERNUM_DET` | Latest 3 disclosures of total shareholder count, sequential `%` change, and average shares per account (chip gathering vs. dispersal). |
| 22 | `em_top_holders_inst` | `[C]` | Eastmoney F10 `十大流通股东` & institutional breakdown | Mutual fund /QFII / Social Security / Northbound ownership `%` of float and top-10 circulating holder additions/reductions. |
| 23 | `em_dragon_tiger` | `[C]` | Eastmoney `RPT_DAILYBILLBOARD_DETAILS` (45d window) | Recent Dragon-Tiger list appearances, trigger reasons, daily `%`, and net billboard buy/sell (`万元`). |
| 24 | `em_lhb_desks` | `[C]` | Eastmoney Dragon-Tiger seat breakdown (90d window) | Institutional seat (`机构专用`) buy/sell count & net amount, Northbound (`沪深股通`) net amount, and top-3 buy/sell brokerage desks. |
| 25 | `em_block_trades` | `[C]` | Eastmoney `RPT_DATA_BLOCKTRADE` | Recent block-trade transaction prices (with pre-split check), discount/premium `%`, deal size (`万元`), and buyer/seller camps. |
| 26 | `em_convertible_bond` | `[C]` | Eastmoney F10 / Bond center active CB linkage | Active convertible bond code, conversion price & value, conversion premium `%`, outstanding scale, and forced-redemption / put trigger prices. |
| 27 | `em_lockup` | `[R]` | Eastmoney `RPT_LIFT_STAGE` (forward 90d window) | Exact unlock dates within the next 90 days, unlocked volume (`万股`), `%` of total equity, and share type (explicitly confirms zero unlock when clear). |
| 28 | `em_pledge` | `[R]` | Eastmoney `RPT_CSDC_LIST` CSDC pledge registry | Latest controlling/total share pledge ratio `%`, pledged volume, and YoY trend. |
| 29 | `em_insider_trades` | `[R]` | Eastmoney `RPT_SHARE_HOLDER_INCREASE` | Executive and director open-market additions/reductions, average price (pre-split aware), and share count. |
| 30 | `em_major_holder_plan` | `[R]` | Eastmoney `RPT_MAJORHOLDER_TRADE` (1y window) | `5%+` major shareholder disclosed reduction/addition plans, volume (`万股`), and `%` of total equity. |
| 31 | `em_major_events` | `[R]` | Eastmoney F10 `大事提醒` & earnings appointment calendar | Exact upcoming financial report appointment date (`预约披露日`), shareholder meetings, litigation, regulatory inquiries, or restructurings. |
| 32 | `em_announcements` | `[A]` | Eastmoney `np-anotice-stock` exchange filings | Latest official exchange announcements with structured category tags and dates (zero brittle regex risk-prefixing). |
| 33 | `em_stock_news` | `[N]` | Eastmoney / Sina security news | Exact-title deduplicated candidate news snippets, semantically selected by index via `curate_unstructured_dossier` without text alteration. |

#### 3. Market-Wide Liquidity, Sentiment, Sector & Macro Feeds (12 Sources · 10-Min SQLite Cache)

| # | Source Key (`sources_status`) | Tag | Upstream & Failover Chain | Extracted Quantitative Fields & Data Hygiene |
| :---: | :--- | :---: | :--- | :--- |
| 34 | `benchmarks` | `[M]` | Tencent batch global quotes | SSE Composite, SZSE Component, ChiNext, CSI 300, STAR 50, Hang Seng, HSTECH, Dow Jones, Nasdaq live `%`. |
| 35 | `a50_and_fx` | `[M]` | Sina `hf_CHA50CFD`, `fx_susdcny`, `fx_susdcnh` | FTSE China A50 index futures overnight/intraday `%` and onshore/offshore `USD/CNY` & `USD/CNH` spot rates. |
| 36 | `market_breadth` | `[M]` | Eastmoney `push2` → Tencent + Cailianpress failover | Combined SSE+SZSE total turnover (`亿元`), advance/decline/flat counts, advance ratio `%`, plus ChiNext & STAR 50 breadth. |
| 37 | `shortline_emotion` | `[M]` | Eastmoney `push2ex` (`getTopicZTPool` / `ZDPool` / `DTGC` / `BK0815`) | Limit-up count, broken-board count & bomb rate `%`, limit-down count, highest consecutive board height, **yesterday limit-up average return (`BK0815`)**, leading limit-up industries (auto-rolls back pre-open `<09:30` to last close). |
| 38 | `board_fund_flow` | `[M]` | Eastmoney ~496 boards → Cailianpress + Sina sector failover | Top-5 inflow/outflow industry boards plus **exact multi-dimensional rank (`rank / ~496`), 1d/5d `%`, and main net flow for the target stock's own matched industry boards**. |
| 39 | `concept_fund_flow` | `[M]` | Eastmoney concept boards → Cailianpress failover | Top inflow/outflow thematic concept boards (filtering structural pseudo-boards such as `融资融券`, `沪股通`, `深股通`, `昨日涨停`). |
| 40 | `style_indices` | `[M]` | Tencent / Eastmoney size-style spread | SSE 50, CSI 300, CSI 500, CSI 1000, CSI 2000 live `%` and `CSI 1000 − SSE 50` small-vs-large style spread. |
| 41 | `index_futures_basis` | `[M]` | Sina `CFFEX` (`IF` / `IH` / `IC` / `IM`) vs. spot indices | Front-month futures prices and exact premium/discount basis points & `%` (`升贴水`) across CSI 300, SSE 50, CSI 500, and CSI 1000. |
| 42 | `market_margin_total` | `[M]` | Eastmoney `RPT_MARGIN_MARKET` | Total A-share margin financing balance (`亿元`), `%` of circulating market cap, `1d / 3d / 5d / 10d` net financing momentum, and aggregate short balance. |
| 43 | `global_macro` | `[M]` | Sina global commodities & macro benchmarks | COMEX Gold, WTI Crude, LME Copper, Philadelphia Semiconductor Index (`SOX`), US Dollar Index (`DXY`), VIX/global risk proxies. |
| 44 | `macro_rates_pmi` | `[M]` | Eastmoney macro treasury & NBS series | China 10Y vs. US 10Y government bond yields, CN–US spread (`bp`), official Manufacturing & Non-Manufacturing `PMI`, and `CPI` YoY `%`. |
| 45 | `cls_telegraph` | `[W]` | Cailianpress `24x7` rolling telegraph | Raw rolling market dispatches semantically selected by index (`keep_telegraph`) for macro liquidity or true supply-chain transmission. |

---

### V. Exact Per-Operation Token & Grounding Cost Ledger

Google AI Studio does not expose a per-request real-time dollar billing REST endpoint (GCP Cloud Billing BigQuery exports are account-wide and delayed by hours). Instead, `src/llm/clients.py` and `src/llm/pricing.py` compute real-time CNY expenditure immediately after every operation (`推演`, `快检`, `修正`, `复盘`) from the exact per-response `usageMetadata` and `groundingMetadata` fields, persisting each operation into an append-only SQLite `usage_events` table:

| Metered Field | Source in Gemini REST Response | Accounting Rule in `pricing.py` |
| :--- | :--- | :--- |
| **Uncached Input Tokens** | `promptTokenCount + toolUsePromptTokenCount - cachedContentTokenCount` | Billed at standard input rate (automatically switches to `>200k` long-context tier when prompt tokens exceed `200,000`). |
| **Prefix-Cached Input Tokens** | `usageMetadata.cachedContentTokenCount` | Billed at `10%` of standard input rate on Gemini 2.5/3/4 models (`25%` on DeepSeek / legacy tiers). |
| **Output + Thinking Tokens** | `candidatesTokenCount + thoughtsTokenCount` | Internal reasoning `thoughtsTokenCount` is summed with visible output tokens and billed at the model's output rate. |
| **Search Grounding Invocations** | `candidates[0].groundingMetadata.webSearchQueries` | Billed per grounded search invocation (`gemini_search`, `bocha`, `tavily`, or `serper`) only when external search actually executes. |
| **Top-Left Dual Display** | `GET /api/usage/summary` (`usage_events`) | Always displays **latest operation delta (`+¥X.XX` · `推演/快检/复盘·标的`)** alongside **lifetime cumulative spend (`累计 ¥Y.YY`)**; deleting old report cards never erases historical sunk API costs. |

---

### VI. PICO OS 6 Native Spatial Computing Edition (`pico-xr/`) & 90Hz Multi-Window Compositor Engineering

<a id="pico-xr-en"></a>

In addition to the Windows desktop and private web workbench, `pico-xr/` (`com.aenua.lightsout.xr`) delivers a native **PICO OS 6 Multi-Window Spatial Computing Cockpit** (Spatial SDK `6.3.4`, verified on **PICO Space Pro** at **90Hz stereo VST Shared Space**). It embeds the repository's exact `src/` Python core inside the Android `arm64-v8a` APK via **Chaquopy (Python 3.12)** (`src/xr_bridge.py`) with **zero business-logic duplication**, arranging `1..5` curved market boards, `0..12` stacked multi-stock K-line canvases, arm's-reach (`40 cm`) deliberation playing cards, and 45-source `WorldAnchor`-persisted spatial widgets in physical space around the user.

#### 1. How PICO OS 6 Shared-Space Windows Actually Render: The Dual-Layer Asynchronous Pipeline

Unlike a traditional smartphone—where `SurfaceFlinger` alpha-blends every 2D view synchronously onto a single flat display—PICO OS 6 Shared Space operates an asynchronous **"2D Sticker Workshop → Cross-Process `BufferQueue` → 3D Hard-Plastic Floating Frame (`SPR-SpriteSurface`) → Live VST Camera Passthrough"** pipeline:

1. **App-Process 2D Sticker Workshop (Per-`Dialog` `BufferQueue` + Process-Wide Singleton `RenderThread`)**: Every SpatialUI `Augment` is an independent Android `Dialog` with its own `ViewRootImpl`, Vulkan swapchain, and cross-process `BufferQueue`. Crucially, however, Android `libhwui` runs **one single shared `RenderThread` across the entire App process**—meaning an off-screen `PXR-HWUI: Resize` (~`120 ms`) on an invisible standby `Dialog` or redundant 2D redraws on side rails serialize directly onto the same thread driving active animations.
2. **Asynchronous Cross-Process Delivery (`1–3` VSync Skew)**: Separate `Dialog → BufferQueue → com.pico.spatial.runtime (SPR)` pipes have no cross-window atomic commit barrier; flipping Window A `1f → 0f` on the exact Compose frame Window B flips `0f → 1f` routinely leaves `11–33 ms` (`1–3` VSyncs at 90Hz) with neither surface latched.
3. **3D Spatial Compositor (`SPR`) Quirks over Live VST**:
   - **Frame-0 Quad Resize vs. 2–4 VSync Texture Lag (`PXR-HWUI: Resize`)**: `SpaceWindowManager` resizes the 3D quad immediately while `PXR-HWUI` takes `22–45 ms` to allocate the new swapchain, stretching the old `UV [0..1]` texture like a rubber sheet (`抽搐`).
   - **Unsorted `WindowManager` Draw Order + `DepthTest = ON` & `DepthWrite = ON` ("3D Depth Eraser")**: `SPR` does not depth-sort overlapping quads back-to-front. Any foreground quad drawn first writes `z_front` across its entire rectangle—even where semi-transparent (`0 < alpha < 1`) or completely transparent (`alpha == 0` exterior padding)—causing the GPU depth test to discard `100%` of solid windows behind it and punch raw real-world VST holes straight through solid UI.
   - **Focus & Flag `BufferQueue` Teardowns (`SPR-Page: rebuild page`)**: Gaze-pinch focus transfers or `FLAG_NOT_FOCUSABLE` ping-pong destroy and recreate the `BufferQueue` (`surfaceLowQ texture is null`), vanishing the panel to raw VST for `1–2` frames.
   - **Container-Wide Caption Bar AABB (`WorldSpaceNative: CaptionBar::setTransformByBoundingBox`)**: The native bottom window bar tracks the maximum height bounding box of **all** mounted `SpaceWindow`s in the container—even hidden `alpha = 0f` windows.

#### 2. Six Hardware-Verified Breakthroughs for Locked 90 / 90 FPS Spatial Choreography

| Engineering Challenge | Standard Compose Failure on PICO OS 6 | Hardware-Verified Solution in `CenterMarketScreen.kt` |
| :--- | :--- | :--- |
| **1. `1 ↔ 2` Cross-Width Split & Merge (`1280.dp ↔ 780.dp`)** | Dynamic width resize stretches `UV [0..1]` violently; 3D window alpha crossfade punches VST holes via `DepthWrite = ON`. | **Resident Immutable-Width Pool + In-Wing 2D Skia `SRC_OVER` Morph**: Pre-warmed `1280.dp` `@wide` and twin `780.dp` `@multi` wings (`DORMANT_HIDDEN` at `z = 6.0.dp`) dock edge-flush at `x = ±250.dp` (`[-640..+640 dp]`), keep outer `windowAlpha == 1.0f`, and crossfade aligned `1280.dp` slices inside each wing's 2D canvas ($\alpha_{\text{out}} \equiv 1.000$, `0.00%` VST bleed) bridged by `10–14` VSync binary `1.0f` backing holds. |
| **2. `2 ↔ 3 ↔ 4 ↔ 5+` Multi-Stock Vertical Growth (`820..1768.dp`)** | Resizing a visible board convulses K-lines; trimming the retired shell mid-glide stalls the shared `RenderThread` for `122 ms`; per-shell state flashes stale 1-stock charts. | **Measured-Layout Stunt-Double Ping-Pong (`PingPongMarketBoardSlot`)**: `0..2` stocks fit exact `820.dp` (`303.dp` cells, `0` resize); `3+` stocks resize an `alpha = 0f` standby shell off-screen, await `onSizeChanged` pixel confirmation + `7` VSyncs, share one `BoardModeChoreographer` via `BoardVisualSession`, promote at `zBoost = 0f`, and defer standby shell trimming to post-animation idle (`+160..880 ms`) so `WorldSpaceNative` restores the Caption Bar cleanly. |
| **3. Heterogeneous-Height `1 ↔ 2` (`3..5` Stocks vs. Empty Wing)** | Shorter front wing's transparent margins depth-occlude the taller wing; cold wing resize stalls split onset. | **Idle $H_{\max}$ Envelope Pre-Warming + Taller-Wing-In-Front Z Law**: Idle pre-warming sizes `@wide / @multi_0 / @multi_1` to $H_{\max}$ (`0` `PXR-HWUI: Resize` during `1 ↔ 2`, `0 mm` Caption Bar shift), while the taller wing always takes front Z (`16.4.dp > 15.2.dp`). |
| **4. `1 ↔ 2` `331 ms` Cold-Recreate Freeze** | Passing `if (cond) { { ... } } else null` inside `key(slot.instanceKey)` makes Kotlin 2.0 emit an asymmetric `startReplaceGroup`, shifting the Slot Table and destroying/recreating `4` `SpatialWindow`s. | **Branch-Free Movable-Group Contract**: Pass strictly stable `MutableFloatState` + plain `Boolean` flags inside `key(slot.instanceKey)` (verified via `javap -c -p` for `0` conditional groups) and pin sleeping shells to `STATIC_DORMANT_PARKED_POSE`. |
| **5. 4–5 Stock (`3530 px`) Split FPS Drop (`~30 → 90 FPS`)** | Resizing a K-line `graphicsLayer` by `1 px`/frame reallocates `~22 MB` Vulkan `VkImage`s every VSync; capturing `rawT` forces side rails to submit redundant 2D frames onto the shared `RenderThread`. | **Fixed-Bounds `CompositingStrategy.Offscreen` + Draw-Phase `Outline.Rounded` & Static Layer Singletons**: Shorter-wing card height clips in Draw phase (`DynamicCenteredCardShape`); multi-stock K-line layers bake once into immutable `VkImage` textures (`<0.3 ms` quad draw); rigid-body gliding rails use singleton `StaticOpaqueGraphicsLayerBlock` (`0` 2D redraws, locked **`89–90 / 90 FPS`**). |
| **6. Multi-Board Orientation & Focus Stability (`1..5` Boards)** | Flat `3400 dp` radius faces outer boards past user's shoulders; `focusable = true` on boards triggers `SPR-Page: rebuild page` flashes on click. | **Circumscribed Tangent Arc (`R ≈ 1820 dp / ~1.32 m`) & Focus Minimization**: Right-handed `+Y = Up` edge-hinged chaining (`+yaw` left, `-yaw` right, `0.0 dp` seam step) points every board normal at the wearer's eyes; `focusable = true` is restricted strictly to text-input panels. |

#### 3. Open-Source PICO OS 6 SpatialUI Engineering Skills (`pico-xr/skills/`)

To help future PICO OS 6 developers and AI coding agents avoid every low-level `SPR` / `PXR-HWUI` / Compose / input-routing / Chaquopy pitfall above, the complete hardware-verified engineering knowledge is distilled into **9 modular Skills** (indexed in [pico-xr/SKILL.md](pico-xr/SKILL.md)):

| # | Skill Module | Focus & Reusable Scope |
| :---: | :--- | :--- |
| **1** | [pico-os6-rendering-pipeline](pico-xr/skills/pico-os6-rendering-pipeline/SKILL.md) | Dual-layer asynchronous rendering pipeline, shared-`RenderThread` vs. per-`Dialog` `BufferQueue` mechanics, and the 5 `SPR` compositor quirks ("3D hard-plastic board" model). |
| **2** | [pico-multi-board-split-merge](pico-xr/skills/pico-multi-board-split-merge/SKILL.md) | Immutable-width resident window pool, `±250.dp` edge-aligned wing dock, in-wing 2D Skia `SRC_OVER` morph, `10–14` VSync backing overlap, floating chrome `Augment`, and tangent-arc math. |
| **3** | [pico-stunt-double-vertical-resize](pico-xr/skills/pico-stunt-double-vertical-resize/SKILL.md) | `820.dp` 2-stock tier, `onSizeChanged` + 7-VSync off-screen stunt-double ping-pong resize, shared `BoardModeChoreographer`, idle `CaptionBar` trim, and Taller-Wing-In-Front Z law. |
| **4** | [pico-compose-90fps-gpu-caching](pico-xr/skills/pico-compose-90fps-gpu-caching/SKILL.md) | Kotlin 2.0 `startMovableGroup` conditional-lambda bytecode hazard, Draw-phase `Outline.Rounded` card inset, fixed-bounds `CompositingStrategy.Offscreen` `VkImage` caching, and zero-redraw static glide blocks. |
| **5** | [pico-compositor-forensics-playbook](pico-xr/skills/pico-compositor-forensics-playbook/SKILL.md) | Real-headset `adb logcat` signature dictionary (`PXR-HWUI`, `SPR-Page`, `WorldSpaceNative`, `SPR-ClientJankMetrics`, `PxrMetric`) and VST-composited `pico-cli capture screenshot` pixel auditing. |
| **6** | [pico-spatial-input-routing](pico-xr/skills/pico-spatial-input-routing/SKILL.md) | Eye-hand gaze+pinch swallowed by host 2560×1440 blank `Window` (`FLAG_NOT_TOUCHABLE` fix), double-pinch delivery, newly spawned board stray-close guards, and parent focus recapture. |
| **7** | [pico-fullspace-many-panels-performance](pico-xr/skills/pico-fullspace-many-panels-performance/SKILL.md) | 39–99 `AttachmentPanel` curved cards in Full Space: `Choreographer` frame profiling, scoped high-frequency gesture reads, `drawWithCache`, zero ECS writes when static, and event-driven motion. |
| **8** | [pico-chaquopy-llm-networking](pico-xr/skills/pico-chaquopy-llm-networking/SKILL.md) | Embedded Chaquopy Python 3.12 outbound LLM calls: `certifi` CA bundle, per-provider HTTP proxy, ~8s fast-fail reachability preflight with Chinese diagnostics, and zero-host-Python vendoring. |
| **9** | [pico-vibelab-release-pitfalls](pico-xr/skills/pico-vibelab-release-pitfalls/SKILL.md) | PICO Vibe Lab publishing & version update workflow: active Info-Update review lock handling, `uri:` reuse of uploaded TOS assets, media specs, and pre-submission checks. |

---

### VII. Quick Start & Verification

```powershell
# 1. Create virtual environment and install dependencies (use requirements-server.txt for headless Linux servers)
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch native frameless Windows desktop app (or run 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py

# 3. Run full test suite & frontend syntax verification
node --check src\app\static\app.js
.\.venv\Scripts\python.exe -m pytest -v

# 4. Build & deploy PICO OS 6 Spatial Computing APK (`pico-xr/`) to PICO Space Pro or Emulator
Set-Location .\pico-xr
.\gradlew.bat :app:installDebug
```

### License & Disclaimer

- **License**: Released under **[Apache-2.0 with Commons Clause (Non-Commercial Condition)](LICENSE)**. Personal, academic, and internal non-commercial use (including Bring-Your-Own-Key local execution and source modification) is completely free; unauthorized commercial sale, paid packaging, or commercial SaaS / credit-hosting distribution is strictly prohibited without prior written consent from `Aenua`.

> This software is intended solely for personal trading-logic archival, primary financial data analysis, and multi-agent research experimentation. It does not constitute investment advice or any guarantee of financial return. Securities markets entail inherent risk; all investment decisions are made independently at the user's own responsibility.

---

<a id="中文"></a>

## 中文

一款面向个人投资者的本地优先桌面、私有 Web 与 PICO OS 6 原生空间计算投研工作台，专注于 **A 股自然周全景因果立论与满血极限压测（`StressTest-Bayesian-V3`）、零 Token 贝叶斯外部视角基准率与三态连续赔率树精算、周中 `T+1` 三态分支与承重支柱健康度巡检、周末 Brier 概率校准与压测混淆矩阵复盘，以及个人交易逻辑留档**（100% 双轨无损兼容历史 `mad_v2` 双轮辩论档案）。

> - **推演全链路白盒拆解与定量精算白皮书**：若希望通过通俗易懂的“8 间物理隔音盲室接力”五分钟找回全局逻辑，或拿计算器逐位核对每一个核心数值（$\sqrt{t/5}$ 波幅折算、CYQ 筹码沉淀、去趋势 HAR 对称先验、同边界重对齐、支柱存活率、分段三角 $E[R]$ 与 Omega 赔率比 $\Omega$）的推导及 `601975` 实盘验算，请直接参阅 **[docs/deliberation-walkthrough-and-math.md](docs/deliberation-walkthrough-and-math.md#中文)**。
> - **AI 编程助手与工程规程**：若需供其他 AI 编程助手（如 Antigravity、Claude Code、Cursor、Codex 等）直接读取或复刻本系统之工程规程，请参阅根目录下的 [SKILL.md](SKILL.md)、架构概览 [docs/architecture.md](docs/architecture.md)，以及 PICO OS 6 空间多窗口专项工程手册集 [pico-xr/SKILL.md](pico-xr/SKILL.md)。

---

### 一、设计理念：确定性「环境层脚手架」与两次「消除脚手架技术债（Harness Debt）」架构进化

大模型涉足证券投研，常受制于四重结构性偏误：**卖方语料天然唱多偏误、角色扮演诱导的选择性截断样本、个人持仓成本锚定（回本执念），以及缺乏外部视角基准率锚的拍脑袋单点预测**。本系统不依赖空泛的自然语言叮嘱，而是以确定性 Python 代码筑起「环境层脚手架（Environmental Harness）」，并在底层模型迈入新一代原生深度思考旗舰（`Gemini 4 Carbon`、`ChatGPT Astra 3`、`Claude Opus 4.7`）之际，完成了从**数据层**到**多智能体认知拓扑层**的两次系统性去拐杖化重构：

| 架构层次 | 核心工程准则 | 在本系统中的落地实现（`StressTest-Bayesian-V3`） |
| :--- | :--- | :--- |
| **一、物理与算术确定性环境层 + 零 Token 贝叶斯基准率锚** | **物理、算术与历史统计先验归 Python，因果洞察与风险阅读 100% 归大模型**：凡属算术折算、交易日历、历史滚动基准率、引证编号真伪、三态赔率树连续性与 `T+1` 交收规则悉数交由 `<1ms` Python 确定性裁断。 | • **45 源无损底稿 + 纯整数下标策展**：结构化总表与公告/研报/调研问答原文（`[Q/T/C/F/R/A/M#]`）由 Python 原样直出；非结构化资讯、电报与首轮外搜（`[N/W/G#]`）由轻量模型仅输出保留下标（`curate_unstructured_dossier`，**0 字符改写原文**）完成语义去重。<br>• **`<1ms` 去趋势对称先验与分段三角 Omega 精算器（`src/debate/verifiers.py`）**：基于 252 日 K 线中位数去趋势（剔除过去一年无样本外预测力的历史涨跌漂移）与 HAR `0.35` 近期波动率自适应缩放，直算无偏对称先验 `compute_bayesian_base_rate`（`33.3% / 33.4% / 33.3%` + 单侧距离越界标尺 + 41 分位草图 `abs_quantiles`）、$\sqrt{t/5}$ ATR 波动带、除权比例折算、`[Q..G#]` 与 `[V1..Vk]` 真实性核验，以及基于分段三角密度的全分布 **Omega 赔率比**（$\Omega = E[R^+] / E[R^-]$）与同边界先验对账 `compute_bayesian_payoff_ledger`。<br>• **账本与精确计费**：4 位小数持仓成本、含 `15:00` 盘后跨日自动滚动的 A 股 `T+1` 可卖股数重放，以及基于 `usageMetadata` 的追加式费用账本（`usage_events`）。 |
| **二、全景立论 → 无上限满血极限压测 → 贝叶斯三态赔率终裁（`StressTest-Bayesian-V3`）** | 摒弃在前沿思考模型时代沦为「脚手架技术债」的强行五五开戏剧化多空对吵，代之以无偏因果支柱提炼、反事实极限施压证伪与外部视角贝叶斯概率定价。 | • **节点 2 全景因果立论（`thesis_architect`）**：不预设死多或死空立场、物理屏蔽个人持仓与历史记忆，通盘审视 45 源卷宗撰写买方首席级流畅主叙事（`thesis_narrative`），并拆解 `4` 根附带大白话可证伪前提（`falsifiable_premise`）的承重支柱（`P1..P4`，权重和严格为 `100`）。<br>• **节点 3 无上限满血极限压测（`stress_tester`，`thinking_budget=-1`）**：启用 `:streamGenerateContent?alt=sse` 流式保活释放无上限深度思考链 + 按需实时联网搜证（自动配对真实 URL 生成 `[V1..Vk]`），执行方向对称的反事实事前压力测试并实事求是三档盖章（`✓ 压测通过 SURVIVED` / `⚠ 承压预警 WEAKENED` / `✗ 压测未过 FALSIFIED`）；支持多 Key 异构旗舰交叉盲审与故障零中断回退。<br>• **节点 4 贝叶斯三态终裁（`regime_arbiter`）→ 节点 5 解耦持仓预案**：以 Python 历史基准率为统计起点，按支柱加权压测存活率裁定连续无断层的三态剧本树（`上行突破 / 基准运行 / 下行破位`），精算数学期望 $E[R]$ 与不对称赔率比并附一句大白话通俗解读，锁定客观裁决后再映射个人 `T+1` 持仓预案。 |
| **三、前缀缓存对齐、多模型分层护栏与 Brier 校准记忆闭环** | 跨盲审节点吃满隐式前缀缓存折扣，为二流 BYOK 模型提供统计方差收敛保护，并以严格概率评分规则持续进化记忆。 | • **字节级一致的 `systemInstruction`**：`立论 / 压测 / 终裁` 3 个盲审节点共享同一无损卷宗前缀，激活 Gemini 2.5/3/4 **隐式前缀缓存**（命中部分按 `10%` 计费），同时将盲审串行跳数由 `7` 步压缩至 `3` 步。<br>• **御三家与二流模型分层护栏（`TIER-01` vs. `TIER-02`）**：御三家旗舰满血放行；二流模型（`Kimi / Qwen / DeepSeek / GLM / 豆包`）自动启用「搜索与 JSON 解耦降级、20% 经验贝叶斯向历史基准率收缩、无真实引证编号禁判 `FALSIFIED`」三重保护；自动异构协同严守 **“下位绝不自动审上位”**。<br>• **Brier 概率校准与压测混淆矩阵**：周末复盘自动核算三分类 **Brier 校准分** 与四象限压测精准度（`真金火炼 / 精准排雷 / 过度防卫误杀 / 漏检暗礁`），证伪淘汰失效旧记忆，仅将无方向防漏查项注入终裁官。 |

<a id="second-wave-zh"></a>

#### 1. 为什么「双轮多空辩论角色扮演」在前沿思考模型时代沦为了 Harness Debt？

在早期（2023–2024）浅层注意力模型时代，让两个 Agent 分饰多头与空头对吵两轮，曾是弥补单次推理视野盲区的有效手段。然而，当底层模型进化至具备数万 Token 原生隐式思维链的 `Gemini 4 Carbon`、`ChatGPT Astra 3`、`Claude Opus 4.7` 后，我们在 **招商南油（`601975`）、高德红外（`002414`）、中国海防（`600764`）、航天彩虹（`002389`）** 等真实 45 源卷宗上的多架构对照实证表明——**强行分配正反人设的双轮七步多空辩论（`mad_v2`），本身已异化为束缚前沿模型智力的头号脚手架技术债（Harness Debt）**：

| 传统双轮多空辩论（`mad_v2`）的结构性病灶 | 在 A 股真实 45 源实盘测试中暴露的失真机理 | `StressTest-Bayesian-V3` 的科学破局机制 |
| :--- | :--- | :--- |
| **一、人设绑架导致「律师式截断样本」与「行业会计失明」** | 一旦指令要求模型“扮演多方/空方”，模型便将宝贵的 `thoughtsTokenCount` 消耗在为预设臀位找补的诡辩上：多方只提单日主力净流入却隐瞒近 10 日累计巨额流出；空方在军工/高端制造标的上无视「年末四季度集中交付确收、三季报合同负债与存货高增」的行业铁律，仅凭失真的静态 `PE-TTM 257倍` 机械高呼崩盘。 | • **全景无偏立论 + 穿透式专业压测**：`thesis_architect` 卸下站队面具，全景交叉审视 45 源数据构建主假设；`stress_tester` 专职穿透核查「样本截断、行业季节性与会计先导指标（合同负债/存货/净租金）、除权旧价、时间窗口错配」，且对无硬伤的支柱**必须诚实盖章 `✓ 压测通过（SURVIVED）`**，拒绝为反对而硬凑。 |
| **二、强行五五开戏剧化对称与「震荡磨人」和稀泥坍缩** | 真实盘面极少五五开。强迫弱势方硬凑 4 条等权论据与二轮反驳，会将远期静态慢变量包装成迫在眉睫的危机，诱使终审裁判在修辞轰炸下大面积折中和稀泥为「震荡磨人」，掩盖了显著的左右尾赔率偏态。 | • **无缝连续三态赔率树与尾部偏态自动校准**：废除二元判输赢，改由 `regime_arbiter` 输出无缝衔接的三态概率分布（`上行突破 / 基准运行 / 下行破位`）；当基准分支虽处震荡但加权数学期望 $E[R]$ 与赔率比呈显著单边偏态时，`reconcile_verdict_with_payoff` 自动将评级向 `关灯预警` 或 `小吃一口` 精准纠偏。 |
| **三、7 次串行调用通讯税与 `json_mode` 思考链窒息** | 一场推演拆成 7 次礼仪性问答（一轮多空、一审、审计、二轮多空、终审），不仅拖慢耗时，且在超长卷宗下强开 `responseMimeType: "application/json"` 会严重挤压原生思考链（甚至出现 `thoughts_tokens = 0`），而非流式长思考又极易撞上 240s 网关超时。 | • **3 次盲审高密度跃迁 + SSE 无上限满血流式推理**：盲审调用由 `7` 次减半至 `3` 次，改用代码块协议（`json_mode=False`）彻底解放深度思考；**压力测试官全开 `thinking_budget = -1`** 并走 `:streamGenerateContent?alt=sse` 实时流式心跳保活，从容承载 20,000+ Token 极限反事实推演。 |
| **四、缺乏外部视角基准率锚（Base-Rate Neglect）** | 纯靠内部叙事（Inside View）拍脑袋定置信度，极易在热门题材上给出 `65%+` 的暴涨概率，而忽略该股过去一年真实 5 日窗口突破该幅度的客观历史频率仅 `18%`。 | • **Python `0 Token` 贝叶斯外部视角基准率锚**：借鉴 Philip Tetlock《超预测》与 Kahneman 参考类预测法，`compute_bayesian_base_rate` 在 `<1ms` 内从历史日 K 线算出同周期客观发生率作为**统计起点先验**，唯有经压测存活的硬催化方能合法驱动后验概率位移（$\Delta P$）。 |

> **科学认知边界**：在金融计量学中，单周（5 个交易日）处于高频微观动量与季度基本面兑现之间的高噪音夹层。本系统之定位并非“预测必涨代码的算命圣杯”，而是集 **Gary Klein 事前反事实压测（Pre-Mortem）**、**Karl Popper 可证伪主义**、**贝叶斯外部视角赔率定价** 与 **A 股 `T+1` 纪律护栏** 于一体的非对称风控决策脚手架。

#### 2. 两次「消除脚手架技术债（Harness Debt）」演进全记录与多模型分层协同

所谓 **「脚手架技术债（Harness Debt）」**，系指工程端为迁就早期弱模型而搭建的繁琐认知拐杖，在底层模型智力跃迁后反而沦为蒙蔽视野、制造幻觉与内耗的负资产。本仓库清晰记录了两次去债演进里程碑：

| 架构进化阶段 | 被彻底拆除的旧时代「认知拐杖」*(已清偿之 Harness Debt)* | 随前沿模型升级持续增值的「无债化」设计 |
| :--- | :--- | :--- |
| **第一次 Harness Debt 改版**<br>*(数据与环境层去拐杖化)* | • 前置弱模型串行有损摘要（`fact_sheet` 预压缩抹平跨表微细破绽）<br>• 僵化行业搜索词模板与后置中文股名子串硬过滤（误杀国际海事/供应链核查）<br>• 静态媒体域名分级词表（误把部委/政采官网贴上“一般网媒”标签）<br>• 硬风险否定词正则补丁（把“质押 0.0%”误报红灯）与纯文本 4-gram 盲目去重 | • **45 源 100% 无损原文共享前缀**：主模型直读全量表与 2,000 字调研问答实录<br>• **自主定题检索 + 整数下标无损策展**（`curate_unstructured_dossier`，0 原文改写）+ 真实 `(来源, 域名, URL)` 透传<br>• **算术不变量归 Python（核心数字变动的披露绝不合并），语义判断 100% 归大模型** |
| **第二次 Harness Debt 改版**<br>*(`StressTest-Bayesian-V3` · 拓扑与概率定价层去拐杖化)* | • 双轮七步强行五五开戏剧化多空角色扮演（`mad_v2` 律师式诡辩与和稀泥）<br>• 长上下文 `json_mode=True` 思考链压制与非流式长思考网关超时<br>• 无历史统计先验锚定的拍脑袋单点评级、缺失数学期望 $E[R]$ 与赔率比精算<br>• 忽视 BYOK 二流模型指令遵循与方差差距的“一刀切”裸奔调用 | • **三步波普尔认识论流水线**（`全景因果立论 → 无上限满血 SSE 极限压测 → 贝叶斯三态赔率终裁`）且**每一步均产出报刊级高可读性叙事与大白话解读**<br>• **Python `0 Token` 贝叶斯历史基准率锚 + 连续无断层三态赔率精算账本**<br>• **`TIER-01` 御三家 vs. `TIER-02` 二流模型分层护栏 + 多 Key 异构交叉压测**<br>• **SQLite 双轨持久化**：`21+` 份历史 `mad_v2` 六节点老报告与新版 V3 五节点报告 100% 无损并存 |

##### 多模型接入分层护栏（`TIER-01` vs. `TIER-02`）与多 Key 异构协同法则

在「⚙ 模型和费用」中，系统既支持单枚 API Key 跑通全链路，也支持同时接入多家模型开启 **压力测试官异构协同（`stress_tester_provider`）**：
1. **御三家旗舰（`TIER-01`：`Gemini 4 Carbon`、`ChatGPT Astra 3`、`Claude Opus 4.7`）**：完全放开无上限深度思考与原生实时联网反证。当配置了 2 家及以上旗舰 Key 并选择「自动异构盲审」时，系统自动指派**另一家族旗舰模型担任压力测试官**（例如 `Gemini` 立论 → `Claude` 满血压测 → `Gemini` 贝叶斯终裁），利用异构训练分布打破同源模型盲区；一旦异构通道超时或限流，**100% 自动无缝回退主模型**，推演零中断。
2. **二流与高性价比模型（`TIER-02`：`Kimi`、`通义千问 Qwen`、`DeepSeek`、`智谱 GLM`、`火山豆包`）**：自动挂载三重确定性统计护栏：
   - **搜索与 JSON 解耦降级（`allow_search_degrade`）**：避免二流模型在同时开启联网工具与复杂 JSON 输出时格式崩溃；
   - **20% 经验贝叶斯方差收缩与极值钳制**：将模型输出的后验概率向该股历史客观基准率温和拉回（$p_{\text{adj}} = 0.80\,p_{\text{LLM}} + 0.20\,P_{\text{hist}}$），并将极端情景涨跌幅钳制在 $\pm 2.85\,\text{ATR}_t$ 物理包络内，防止拍脑袋暴涨暴跌；
   - **无真实引证禁判 `FALSIFIED` 门禁**：若二流模型判某支柱 `✗ 压测未过` 却未给出任何经核验的 `[Q..G#]` / `[V#]` 真实编号，环境层自动将其降级校准为 `⚠ 承压预警（WEAKENED）`，杜绝无据乱杀；
   - **“下位绝不自动审上位”铁律**：当主模型为御三家旗舰且同时填入了二流模型 Key 时，`自动异构` 模式**绝不会**让二流模型自动充当旗舰模型的压力测试官（仅在用户手动显式指定时放行）。

---

### 二、推演、周检、复盘全周期规程详解

系统以 **「一票 · 一自然周 · 一本卷宗（`v1 → v2 → v3…`）」** 组织全周期投研记录，所有推演窗口严格锚定于周五 `15:00` 收盘。

#### 1. 自然周五节点压测推演流程（`推演` · `1 采集 → 2 立论 → 3 压测 → 4 终裁 → 5 结论`）

于周五 `15:00` 收盘后、周末或周一 `09:30` 开盘前发起时，自动推演下周一至周五完整 5 个交易日（$t = 5$）；于周中（周一 `15:00` 至周五 `14:59`）发起时，自动推算截至本周五的剩余 `1..4` 个交易日，并以 $\sqrt{t/5}$ 同步折算历史波动走廊与同窗口贝叶斯基准率。

> **全流程白盒拆解与公式手算对账**：关于每一步隔离边界内的具体行为、防造假引证门禁，以及支柱存活率、同边界先验重对齐、分段三角期望收益 $E[R]$ 与 Omega 赔率比 $\Omega$ 的完整公式推导与实盘逐位验算，详见 **[推演全链路白盒拆解与定量精算白皮书](docs/deliberation-walkthrough-and-math.md#中文)**。

| 报告节点 | 阶段标识 | 执行模块 | 上下文可见域与盲测边界 | 确定性算术处理与核心投研职责 |
| :---: | :--- | :--- | :--- | :--- |
| **节点 1 · 采集** | `data_fetch` → `dossier_curation` → `bayesian_prior` | `market_intel.py` / `GeminiSearchClient` / `verifiers.py` | 45 项一手信源（国内直连 `trust_env=False`）+ 多路联网外搜候选 | 并发拉取 33 项个股源 + 12 项全市场源（自动标注 `[C6]/[M35]` 备源口径并补齐 `[F19]` 同行当日实时涨跌）；轻量模型仅按整数下标无损精选 `[N/W/G1..Gn]`（0 原文改写）；Python `<1ms` 算出 $\sqrt{t/5}$ 波幅带、除权跨度提示与 **去趋势 HAR 自适应对称贝叶斯先验**（`compute_bayesian_base_rate`），封装跨盲审阶段 100% 字节一致的共享 `systemInstruction`。 |
| **节点 2 · 立论** | `thesis_architect` | 主推理模型 (`thinking_budget=8192`) → `audit_stage_citations` | **仅** 45 源与 `[G#]` 共享无损前缀 *(严格屏蔽持仓成本与历史记忆)* | 无预设立场通盘交叉审视量价筹码、多日主力/小单流向、行业财务季节性（如合同负债/存货先导指标）与全市场板块生态，撰写报刊级流畅导语 `thesis_narrative`，拆解 `4` 根附带大白话可证伪前提（`falsifiable_premise`）的承重支柱 `P1..P4`，并经 `<1ms` 引证真伪对账。 |
| **节点 3 · 压测** | `stress_tester` | 主模型或异构模型 (`thinking_budget=-1` 满血 SSE 流式 + 实时外搜) | 共享前缀 + 节点 2 立论草案 + 引证对账单 *(屏蔽持仓与历史记忆)* | 设定时间快进至周期末收盘后主假设落败的反事实场景（看多查诱多套牢、看空查逼空踏空、震荡查单边破局），按需发起实时联网核验生成带真实溯源链接的 `[V1..Vk]`，逐支柱实事求是盖章（`✓ 压测通过` / `⚠ 承压预警` / `✗ 压测未过`），揭示场外未定价暗礁，由 Python 算出加权支柱存活率。 |
| **节点 4 · 终裁** | `regime_arbiter` | 主推理模型 (`thinking_budget=8192`, `temp=0.15`) → `compute_bayesian_payoff_ledger` | 共享前缀 + 立论 + 压测 + `[V#]` + **对称贝叶斯先验与越界标尺** + 防漏查清单 *(屏蔽持仓)* | 剔除被证伪伪逻辑、折半采信承压支柱，在 `33.3% / 33.4% / 33.3%` 无偏对称起点与单侧距离越界标尺上完成有据可查的贝叶斯更新，输出连续无断层的三态剧本树（`上行突破 / 基准运行 / 下行破位`）；Python 按精确 `[支撑, 压力]` 对齐同边界先验、执行 `P10/P90` 尾部保底与涨跌停物理截断，并以分段三角分布精算数学期望 $E[R]$、全分布 **Omega 赔率比**（$E[R^+]/E[R^-]$）与对数对称评级校准。 |
| **节点 5 · 结论** | `position_advice` | 主模型 (`thinking_budget=1024`) + SQLite 双轨持久化 | 已锁定的终裁结论与三态赔率 + SQLite `trades` 真实持仓快照 | 在绝不篡改客观行情结论与支撑压力位的前提下，结合真实持股数、4 位小数均价与板块手数规则生成四情景 `T+1` 执行细则，并双轨写入 V3 原生字段与 XR/旧版兼容镜像。 |

#### 2. 周中三态分支巡检、支柱健康度快检与深度修正（`周中快检 / 更新推演` · `src/tracking/midweek.py`）

用于在周内交易时段或收盘后核验盘面实际落入哪条三态分支、原承重支柱前提是否动摇，同时严守 A 股 `T+1` 交收铁律与盲测隔离边界：

| 环节 | 执行机制 | 硬风控护栏与行为准则 |
| :--- | :--- | :--- |
| **1. 增量盘口与强制联网求证** | 并发拉取腾讯实时 `OHLC`/换手/成交额、周内逐日 K 线、最新公告/资讯/电报，并强制执行至少 `1` 次实时联网求证（自动过滤前周陈旧旧闻）。 | 精确核算较推演基准价偏离 `pct_since_pred`，识别盘中刺破或收盘跌破支撑位、突破压力位及单日 `±5%` 异动。 |
| **2. 含 `15:00` 盘后跨日滚动的 `T+1` 重放** | `compute_t1_position_snapshot` 重放全部交易流水；当日 `15:00` 收盘后自动切换至下一交易日 `T+1` 可卖口径。 | 精确拆分 `sellable_shares` 与 `t1_locked_shares`，并向巡检模型同步推演后新增买卖净变动。 |
| **3. 三态激活分支与承重支柱健康度核验** | 轻量模型判定当前盘面所处 `active_regime`（`上行突破 / 基准运行 / 下行破位`），并对承重支柱逐一评定 `pillar_health`（`INTACT 完好 / CHALLENGED 承压 / BROKEN 击穿`）。 | • 主摘要 `summary` 严禁泄露个人持股数或成本价；<br>• **支柱击穿熔断护栏**：即便股价尚在区间内，只要任一核心承重支柱（原 `SURVIVED/WEAKENED`）被突发事件击穿（`BROKEN`），Python 代码层**强制升级 `recommend_revision = True` 与 `WARNING` 预警**，提示立即重跑更新三态概率。 |
| **4. 七档纪律动作状态机与同周版本栈（`v2+`）** | `_build_disciplined_action_guide` 规整为 `HOLD_WAIT / EMPTY_WAIT / WATCH_BUY / PARTIAL_TAKE_PROFIT / DEFENSIVE_TRIM / T1_LOCKED_HOLD / PAUSE_AND_REVISE`。 | 黑天鹅/建议重跑/看空评级下强制禁买；空仓禁卖；`T+1` 锁仓自动转 `T1_LOCKED_HOLD`。深度修正（`run_midweek_revision`）完整保留三态 `scenarios` 与 `v1` 初判锚点。 |

#### 3. 周末开卷 Brier 概率校准、压测混淆矩阵复盘与记忆自我净化（`周末复盘` · `src/tracking/review.py`）

严格受周五 `15:00` 收盘门禁（`ensure_natural_week_closed`）保护，收盘后对本周 `v1 → v2 → …` 全版本链执行**单次统一开卷复盘**（支持 `对比 | v1 | v2…` 视角切换）：

| 复盘维度 | Python 确定性量化核算 | 复盘教练（`weekly_review`）开卷归因与净化 |
| :--- | :--- | :--- |
| **1. `v1` 锚定同边界 `ΔBrier / BSS` 概率校准分（`compute_matched_boundary_prior`）** | 严格区分整周（`≥4d`）与短窗（`1~3d`），在模型自选的精确 `[支撑, 压力]` 走廊上用与事前推演完全同源的**去趋势 HAR 自适应对称经验分布**核算基准 Brier（彻底杜绝拉宽走廊刷分与事前/事后先验双标），输出单周 `ΔBrier = BS_prior − BS_post` 及 $N \ge 3$ 周累计 **Brier 技能分（BSS）**。 | 评定概率分布属于 `主剧本精准兑现`、`备选分支兑现` 抑或 `低概率尾部意外`，同时对比 `v1` 初判与周中改判的净增益（`纠偏有效` vs. `改判带偏`）。 |
| **2. 压力测试四象限混淆矩阵（`stress_audit`）** | 将每根支柱的事前压测印章（`SURVIVED / WEAKENED / FALSIFIED`）与周内实盘量价及新增公告对表，输出 `立论 / 压测 / 终裁评分`。 | 逐支柱归入 **`真金火炼（TRUE_SURVIVAL）`**、**`精准排雷（TRUE_KILL）`**、**`过度防卫误杀（FALSE_KILL）`** 或 **`漏检暗礁（MISSED_BLINDSPOT）`**，既嘉奖排雷，亦追责“无脑唱空误杀主升浪”。 |
| **3. 基准超额 Alpha、自适应 ATR 与盘中洗盘路径审计** | 自动匹配板块基准指数核算超额 `alpha_pct`，按 $\text{ATR}_{14}\sqrt{t/5}$ 动态标定命中阈值，并按逐日 `OHLC` 检测 `STOPPED_OUT_WHIPSAW`（先破支撑扫损后拉回）。 | 结合周内补抓公告与联网求证（`collect_intraweek_facts`），剥离大盘 Beta、周内突发新事件与周初逻辑兑现。 |
| **4. 历史记忆反向证伪淘汰与去方向化沉淀** | 自动休眠超 `30/60` 日半衰期旧记忆，隔离单样本 `OBSERVATION` 观察（`active = 0`），单股激活上限 `6` 条、全局 `5` 条。 | 通过 `memory_audits` 续期应验规则（`VALIDATED`）、立即淘汰被实盘证伪规则（`FALSIFIED`），并提炼 `0~2` 条无方向防漏查项（**仅注入后续 `regime_arbiter` 终裁防漏查，绝不污染立论与压测事实池**）。 |

---

### 三、八角色提示词体系与在线热修改工作台

系统内全部活跃 AI 角色提示词统一注册于 [src/prompts_registry.py](src/prompts_registry.py) 与 [src/debate/prompts.py](src/debate/prompts.py)，采用 **「可编辑角色指令层 + 锁定环境与 JSON 契约层」** 双层设计：
- 点击界面右上角 **`ⓘ`（架构说明与提示词配置）** 图标，即可在线审阅、热修改全部 8 大 V3 角色的指令并持久化至本地 SQLite（支持单角色恢复默认或一键全部重置；旧版已退役角色键自动静默忽略，零报错兼容）；
- Python 底层自动拼接 45 源无损卷宗共享前缀与末尾锁定 JSON Schema，确保用户自定义提示词绝不破坏隐式前缀缓存与前端报刊排版渲染。

| 序号 | 角色标识 (`key`) | 所属节点 | 默认模型与思考配置 | 上下文可见域与隔离边界 | 核心职责纪律与锁定输出契约 |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **0** | `_GEMINI_SEARCH_SYSTEM` *(内置检索员)* | 联网补盲 | `gemini-4-neon` (`google_search`, `tb=1024`) | 标的代码名称 + 45 源已知公告与疑点摘要 | **原生溯源增量检索**：通过简短自然语言前置 + ```` ```json ```` 代码块保留 Google `groundingChunks` 并支持同域名多 chunk 轮转回填；深挖互动平台、权威财经与海外产业链 → `items[{title, date, site, domain, snippet, url, bucket}]`。 |
| **1** | `dossier_curation` | 节点 1 · 采集 | 轻量清洗模型 (`tb=512`, 0 改写) | 候选个股资讯 `[N]`、财联社电报 `[W]`、首轮检索 `[G]` + `custom_focus` | **无损卷宗整数下标策展**：仅输出保留项整数下标（`keep_news / keep_telegraph / keep_web`）剔除撞车通稿与无关杂讯，对保留原文执行 **0 字符删改**。 |
| **2** | `thesis_architect` | 节点 2 · 立论 | 主推理模型 (`tb=8192`) | **仅** 45 源与 `[G#]` 共享无损前缀 *(严格盲测：屏蔽持仓与历史记忆)* | **首席全景立论架构师**：无预设立场通盘综合 45 源跨表数据，撰写报刊级 `thesis_narrative`（180~260 字，自然内嵌 `[Q..G#]` 标号）、`raw_data_sanity_check` 口径核对，以及 `4` 根附带大白话可证伪前提 `falsifiable_premise` 的承重支柱 `P1..P4`。 |
| **3** | `stress_tester` | 节点 3 · 压测 | 主模型或异构模型 (`tb=-1` 无上限 SSE 流式 + 实时外搜) | 共享前缀 + 节点 2 立论草案 + Python 引证对账单 *(屏蔽持仓与记忆)* | **满血极限压力测试官**：执行方向对称的反事实事前压力测试，穿透样本截断、军工/周期会计口径失真、时间窗口错配与筹码流动性暗礁；按需联网搜证生成 `web_verifications`（配对 `[V1..Vk]`）；实事求是三档盖章 `SURVIVED / WEAKENED / FALSIFIED` 并揭示 `unpriced_tail_risks`。 |
| **4** | `regime_arbiter` | 节点 4 · 终裁 | 主推理模型 (`tb=8192`) | 共享前缀 + 立论 + 压测 + `[V#]` + **Python 贝叶斯基准率锚** + 防漏查清单 *(屏蔽持仓)* | **贝叶斯三态情景与赔率终裁官**：在历史统计基准率上按压测存活证据做贝叶斯更新，输出连续无断层的 `BULL_BREAKOUT / BASE_REGIME / BEAR_BREAKDOWN` 三态剧本树（含一眼可辨的盘口 `trigger_condition`）、`arbiter_narrative`、`bayesian_shift_reason`、五档评级、支撑/压力位与 `3` 条认错红线。 |
| **5** | `position_advice` | 节点 5 · 结论 | 主推理模型 (`tb=1024`) | 已锁定的终裁客观结论与三态赔率 + 真实持股、均价与浮盈亏快照 | **解耦 `T+1` 持仓风控顾问**：绝不因迎合个人成本而篡改客观行情判断；按 `一句话干脆动作结论（18字内）：量化触发条件与仓位细则` 输出突破、破位、震荡及风控底线四情景预案。 |
| **6** | `midweek_check` | 周中快检 | 轻量联网模型 (`tb=2048` + `google_search`) | 原终裁三态剧本与承重支柱 + 实时 `OHLC`/新增公告/快讯 + `T+1` 可卖快照 | **周中分支巡检员**：判定当前落位分支 `active_regime` 与各支柱健康度 `pillar_health`（`INTACT / CHALLENGED / BROKEN`）；`summary` 严禁泄露个人持仓；结合 `T+1` 可卖股数映射 7 档纪律动作码。 |
| **7** | `midweek_revision` | 深度修正 | 主推理模型 (`tb=8192` + 联网外搜) | 前序版本三态结论与支柱 + 周中破位/支柱击穿新证据 + 刷新数据包 *(屏蔽持仓)* | **周中三态概率修正终裁官**：审计前序版本哪些假设已验证或被击穿（`v1_audit`），面向本周剩余交易日重算三态概率分布、评级与支撑压力走廊（生成 `v2+`）。 |
| **8** | `weekly_review` | 周末复盘 | 主推理模型 (无上限思考 + 联网求证) | `v1..vN` 全轨迹 + 真实逐日 K 线 + **三态 Brier 校准结果** + Alpha/ATR/路径审计 + 周内公告 + 激活旧记忆 | **周末概率校准与压测复盘教练**：评定 `thesis_score / stress_score / arbiter_score`，逐支柱输出 `stress_audit` 四象限复盘（`真金火炼 / 精准排雷 / 过度防卫误杀 / 漏检暗礁`），通过 `memory_audits` 证伪淘汰失效记忆并提炼 `0~2` 条无方向防漏查项。 |

---

### 四、四十五项官方一手数据源与编号体系全表

全部 45 项数据源（33 项个股专属信源 + 12 项全市场共享信源）均直连公开免费金融接口（国内请求强制 `trust_env=False` 旁路代理，与海外模型代理物理隔离）或由本地确定性量化算法生成；12 项全市场数据共享本地 SQLite 10 分钟缓存（`data_cache`）。

#### 1. 证据编号前缀规范

| 编号前缀 | 证据域 | 数据来源 | 引证与环境层核验规则 |
| :---: | :--- | :--- | :--- |
| `[Q#]` | 实时盘口与估值快照 | 腾讯行情 Level-1 批量接口 | 最新价、换手率、成交额、`PE(TTM)`、`PB`、总市值与流通市值 |
| `[T#]` | 技术指标、筹码、周分位与贝叶斯先验 | 基于 260 日前复权 K 线本地核算 | `MA/MACD/RSI/KDJ/BOLL/ATR`、CYQ 90% 筹码区间、52 周 `P10/P50/P90` 及 `1..5` 日滚动实证基准率 |
| `[F#]` | 基本面、历史估值分位与预期 | 东方财富数据中心 / F10 | 多期财报、500 日估值分位、同行相对强弱、EPS 修正动量、研报与调研问答原文 |
| `[R#]` | 资产负债排雷与治理风险 | 东方财富数据中心 / F10 | 应收/商誉/合同负债同比、90 天解禁、股权质押、高管与 5%+ 股东增减持、财报预约日 |
| `[C#]` | 微观资金流、股东与衍生品 | 东方财富 / 新浪财经自动容灾 | 5/10 日逐日主力与小单背离、个股两融、股东户数、十大流通与机构、龙虎榜席位、大宗、可转债 |
| `[A#]` / `[N#]` / `[W#]` | 公告、精选资讯与电报 | 东方财富公告 / 资讯 / 财联社 | 交易所结构化分类公告，以及经轻量模型整数下标无损精选后的个股资讯与财联社电报原文 |
| `[M#]` | 全市场流动性、情绪与宏观 | 腾讯 / 新浪 / 东财 / 财联社多源容灾 | 全球指数、A50/汇率、两市量能广度、涨停情绪与昨涨停溢价、~496 行业资金流、期指基差、宏观利差 |
| `[G#]` | 节点 1 首轮联网增量情报 | `GeminiSearchClient` *(或博查/Tavily/Serper)* | 显式附带 `(来源:site, 域名:domain, URL)` 真实溯源信息并入共享无损卷宗前缀 |
| `[V#]` | 节点 3 压测实时联网反证（`压测新证`） | `stress_tester` 按需联网核验 | 压力测试官针对可疑前提实时搜证并自动配对真实 Grounding URL（`[V1]~[Vk]`），支持文内悬停预览与一键跳转台账 |

#### 2. 个股专属一手信源清单（33 源）

| 序号 | 状态键名 (`sources_status`) | 编号 | 上游接口与多级容灾链路 | 核心采集字段与金融清洗规则 |
| :---: | :--- | :---: | :--- | :--- |
| 1 | `tencent_quote` | `[Q]` | 腾讯 `qt.gtimg.cn` 批量盘口 | 最新价、涨跌幅、换手率、成交额（万元）、`PE(TTM)`、`PB`、总市值与流通市值（亿元）。 |
| 2 | `tencent_kline` | `[T]` | 腾讯 `fqkline` → 东财 `push2his` → 新浪 `CN_MarketData`（三级兜底） | 260 日前复权日 K 线及换手率回填（含多日 `1m/5m` 分时及科创板按股计价 VWAP 自动校准）。 |
| 3 | `technicals` | `[T]` | 本地确定性计算（`src/data/indicators.py`） | `MA5/10/20/60` 均线排列、`MACD(12,26,9)`、`RSI14`、`KDJ(9,3,3)`、`BOLL(20,2)`、`5/20/60` 日涨跌、60 日高点回撤与 20 日量比。 |
| 4 | `chip_distribution` | `[T]` | 本地 CYQ 换手衰减筹码模型（`indicators.py`） | 获利盘比例、市场平均持仓成本、`90%` 筹码成本集中区间、筹码集中度及上方套牢/下方支撑判定。 |
| 5 | `weekly_structure` | `[T]` | 本地 ISO 自然周重采样统计（`indicators.py`） | 周线 `MA5/10/20` 与周 `MACD`、近 52 周真实周涨跌幅 `P10 / P50 / P90` 分位、周胜率、日 `ATR14%`、推算周自然波幅及量能百分位。 |
| 6 | `em_stock_info` | `[F]` | 东财 `push2` 个股资料 → 数据中心 / F10 概况兜底 | 所属行业、地域、`ROE%`、毛利率、净利率、营收同比与归母净利同比。 |
| 7 | `em_financials` | `[F]` | 东财 `RPT_LICO_FN_CPD`（近 4 期核心财务） | 营收、归母及扣非净利同比、单季净利同比/环比、经营性现金流净额（`OCF`）与净现比、资产负债率、应收周转天数。 |
| 8 | `em_balance_sheet` | `[R]` | 东财 `RPT_DMSK_FN_BALANCE` + F10 `zcfzb` 补齐 | 货币资金、应收账款同比（`≥50%` 自动预警）、存货同比、**合同负债/预收款同比**、商誉占净资产比（`≥20%` 预警）、短期借款同比。 |
| 9 | `em_main_business` | `[F]` | 东财 F10 `zygc` 主营构成 | 按产品/行业分项营收（亿元）、营收占比及分项毛利率。 |
| 10 | `earnings_forecast` | `[F]` | 东财 `RPT_PUBLIC_OP_NEWPREDICT` | 最新业绩预告类型（预增/扭亏/预亏等）、预计净利区间、中枢同比变动及变动原因（陈旧期自动折叠标注）。 |
| 11 | `em_dividend` | `[F]` | 东财 `RPT_SHAREBONUS_DET` 分红送转 | 现金分红、送转股比例及精确**除权除息日**（自动驱动研报目标价、大宗成交价与高管增减持均价的除权前历史口径提示）。 |
| 12 | `em_core_themes` | `[F]` | 东财 F10 `CoreConception` 核心题材 | 官方归属题材板块（剔除指数/两融等伪标签）及核心业务入选依据。 |
| 13 | `em_valuation_hist` | `[F]` | 东财近 500 交易日估值序列 | 当前 `PE(TTM)`、`PB(MRQ)`、`PS(TTM)` 所处近两年精确历史百分位、区间极值与中位数。 |
| 14 | `em_peer_compare` | `[F]` | 东财 F10 同行估值 + 腾讯同行当日实时涨跌 | 行业中值与均值 `PE/PB/PS/PEG`、核心可比公司估值与当日实时涨跌幅（`change_pct`），以及近 `1月 / 3月 / 6月` 相对沪深 300 超额收益。 |
| 15 | `em_org_consensus` | `[F]` | 东财机构评级统计与调研汇总 | 覆盖机构家数（买入/增持/中性分布）、多年期一致预测 `EPS` 及近期机构调研批次与家数。 |
| 16 | `em_profit_revision` | `[F]` | 东财 F10 卖方盈利预测月度修正追踪 | 一致预期 `EPS` 较上月上调/下调动量（`%`），以及未来三年预测营收、净利与 `ROE`。 |
| 17 | `em_broker_reports` | `[F]` | 东财个股研报中心 | 去重后最新卖方研报标题、机构评级、目标价（含除权前旧价校验标注）与核心逻辑摘要。 |
| 18 | `em_survey_qa` | `[F]` | 东财 `RPT_ORG_SURVEY` 投资者关系活动记录表 | 按完整问答块语义切分的管理层调研问答原文（保留最多 `2,000` 字一手实录，绝不半句腰斩）。 |
| 19 | `em_fund_flow` | `[C]` | 财联社 `stock/fundflow` 全局主源 → 东财 `fflow/daykline` 同口径零和容灾 | 严格锁定**零和委托归属口径**（`主力 + 中单 + 小单 ≡ 0`，彻底剔除新浪非零和内外盘口径）：输出 `1日/3日/5日/10日/20日` 累计主力净额、最新交易日四档零和拆解（超大单/大单/中单/小单）及分段阶梯还原（`当日 → 前2~3日 → 前4~5日 → 前6~10日`），仅在北交所标的或盘前零成交重置窗口回退同口径东财。 |
| 20 | `em_margin` | `[C]` | 东财 `RPT_MARGIN_DETAIL` 个股两融 | 融资余额（亿元）、当日融资净买入（万元）、融券余额及多日杠杆资金增减趋势。 |
| 21 | `em_holder_num` | `[C]` | 东财 `RPT_HOLDERNUM_DET` 股东户数 | 近 3 期股东总户数、环比增减比例及户均持股数（度量筹码集中或派发）。 |
| 22 | `em_top_holders_inst` | `[C]` | 东财 F10 十大流通股东与机构持仓明细 | 基金/QFII/社保/北向等机构持仓占流通比，以及最新十大流通股东新进、增持或减持动向。 |
| 23 | `em_dragon_tiger` | `[C]` | 东财 `RPT_DAILYBILLBOARD_DETAILS`（近 45 日） | 上榜日期、异动上榜原因、当日涨跌幅及龙虎榜资金净买卖额。 |
| 24 | `em_lhb_desks` | `[C]` | 东财龙虎榜营业部席位明细（近 90 日） | `机构专用` 买卖家数与净额、`沪深股通` 净额，以及买卖前五核心游资/机构营业部席位。 |
| 25 | `em_block_trades` | `[C]` | 东财 `RPT_DATA_BLOCKTRADE` 大宗交易 | 近期大宗成交价（含除权折算提示）、折溢价率、成交金额（万元）及买卖双方席位。 |
| 26 | `em_convertible_bond` | `[C]` | 东财存续可转债正股联动接口 | 关联存续转债代码、最新转股价、转股价值、转股溢价率、剩余规模及强赎/回售触发价。 |
| 27 | `em_lockup` | `[R]` | 东财 `RPT_LIFT_STAGE` 限售解禁排期 | 未来 **90 天**内精确解禁日期、解禁股数（万股）、占总股本比例与股份类型（无解禁亦明确出具零解禁确认）。 |
| 28 | `em_pledge` | `[R]` | 东财中登公司股权质押统计 | 最新全市场质押比例、质押笔数及高比例质押风险提示。 |
| 29 | `em_insider_trades` | `[R]` | 东财董监高及相关人员持股变动 | 高管增减持方向、变动股数、成交均价（含除权前价格标注）及变动日期。 |
| 30 | `em_major_holder_plan` | `[R]` | 东财 `5%` 以上重要股东增减持计划 | 近一年重要大股东预披露减持/增持公告、拟变动股数及占总股本比例。 |
| 31 | `em_major_events` | `[R]` | 东财 F10 大事提醒与定期报告预约披露日 | **下一期财报精确预约披露日**、股东大会、诉讼仲裁、监管问询及重大合同事项。 |
| 32 | `em_announcements` | `[A]` | 东财交易所正式公告流 | 最新公司公告标题、交易所结构化分类与日期（不做脆弱正则风险词强贴标签）。 |
| 33 | `em_stock_news` | `[N]` | 东财 / 新浪个股资讯 | 精确标题去重后保留原始候选，由 `curate_unstructured_dossier` 按整数下标做无损语义精选。 |

#### 3. 全市场流动性、情绪、板块与宏观共享信源（12 源 · 本地 10 分钟缓存）

| 序号 | 状态键名 (`sources_status`) | 编号 | 上游接口与多级容灾链路 | 核心采集字段与金融清洗规则 |
| :---: | :--- | :---: | :--- | :--- |
| 34 | `benchmarks` | `[M]` | 腾讯全球核心指数批量接口 | 上证指数、深证成指、创业板指、沪深 300、科创 50、恒生指数、恒生科技、道琼斯、纳斯达克实时涨跌。 |
| 35 | `a50_and_fx` | `[M]` | 新浪 `hf_CHA50CFD`、`fx_susdcny`、`fx_susdcnh` | 富时中国 A50 期指夜盘/盘中涨跌幅，以及在岸/离岸人民币（`USD/CNY`、`USD/CNH`）实时汇率。 |
| 36 | `market_breadth` | `[M]` | 东财 `push2` → 腾讯指数成交额 + 财联社广度容灾 | 沪深两市总成交额（亿元）、全市场涨跌平家数与上涨占比，以及创业板、科创 50 涨跌广度。 |
| 37 | `shortline_emotion` | `[M]` | 东财 `push2ex` 涨停/炸板/跌停池与 `BK0815` | 涨停家数、炸板率、跌停家数、最高连板高度、**昨日涨停股今日平均溢价率**及主线涨停行业分布（早盘 `<09:30` 自动回滚至上一完结交易日）。 |
| 38 | `board_fund_flow` | `[M]` | 东财全量 ~496 行业板块 → 财联社 + 新浪行业容灾 | 全市场主力净流入/流出前五行业，并**多维精确匹配目标个股所属细分行业在 ~496 板块中的真实排名、当日及 5 日主力净额**。 |
| 39 | `concept_fund_flow` | `[M]` | 东财概念板块流向 → 财联社主题流向容灾 | 剔除 `融资融券 / 沪股通 / 昨日涨停` 等通道伪概念后的真实热门概念主力净流入前五与净流出前四。 |
| 40 | `style_indices` | `[M]` | 腾讯 / 东财大小盘风格指数对照 | 上证 50、沪深 300、中证 500、中证 1000、中证 2000 涨跌及 `中证1000 − 上证50` 大小盘风格剪刀差。 |
| 41 | `index_futures_basis` | `[M]` | 新浪中金所 `IF / IH / IC / IM` 期指对照现货 | 四大股指期货当月合约价格及相对现货指数的精确**升贴水点数与基差率（`%`）**。 |
| 42 | `market_margin_total` | `[M]` | 东财 `RPT_MARGIN_MARKET` 全市场两融 | 沪深融资总余额（亿元）、占流通市值比、`1 / 3 / 5 / 10` 日融资净买入动量及全市场融券余额。 |
| 43 | `global_macro` | `[M]` | 新浪全球大宗商品与宏观风向标 | COMEX 黄金、WTI 原油、伦铜、费城半导体指数（`SOX`）、美元指数（`DXY`）等跨市场映射指标。 |
| 44 | `macro_rates_pmi` | `[M]` | 东财中美国债收益率与国家统计局宏观序列 | 中债 10Y 与美债 10Y 收益率、中美利差（`bp`）、官方制造业/非制造业 `PMI` 及 `CPI` 同比。 |
| 45 | `cls_telegraph` | `[W]` | 财联社 `7×24` 电报流 | 原始滚动电报候选流，由轻量模型结合主营与 `custom_focus` 按整数下标筛选宏观流动性或真实产业链传导快讯。 |

---

### 五、全操作精确 Token 与联网费用账本（`usage_events`）

Google AI Studio 并未提供按单次请求实时查询扣费金额的 REST 接口（GCP Cloud Billing 账单导出属账户级且存在数小时延迟）。为此，系统在 [src/llm/clients.py](src/llm/clients.py) 与 [src/llm/pricing.py](src/llm/pricing.py) 中直接读取每次 `generateContent` 响应返回的官方 `usageMetadata` 与 `groundingMetadata` 计量原件，在**推演、周中快检、深度修正、周末复盘**任一操作结束瞬间算出精确增量花费，并写入追加式 SQLite 账本表 `usage_events`：

| 计量维度 | Gemini 响应原始字段 | 系统精确算费规则 |
| :--- | :--- | :--- |
| **未命中缓存之输入 Token** | `promptTokenCount + toolUsePromptTokenCount - cachedContentTokenCount` | 包含联网检索工具回填至上下文的 `toolUsePromptTokenCount`；单次输入超 `200,000` Token 时自动切换至 Gemini Pro 长上下文阶梯单价。 |
| **前缀缓存命中 Token** | `usageMetadata.cachedContentTokenCount` | Gemini 2.5/3/4 系列按标准输入单价的 **`10%`** 计费（DeepSeek 等按 `25%` 计费）。 |
| **可见输出 + 内部思考 Token** | `candidatesTokenCount + thoughtsTokenCount` | 模型内部推理 `thoughtsTokenCount` 与可见文本合并，按官方规则统一以输出单价计费。 |
| **联网检索实际触发次数** | `candidates[0].groundingMetadata.webSearchQueries` | 仅当模型真实发起联网 Grounding 查询时计入检索费（支持 `Gemini Search` / `博查` / `Tavily` / `Serper`）。 |
| **左上角双行常驻展示** | `GET /api/usage/summary`（聚合 `usage_events`） | 左上角同时直显 **刚刚完成操作的新增费用（`+¥X.XX` · `推演/快检/复盘·标的`）** 与 **全历史累计总费用（`累计 ¥Y.YY`）**；删除历史推演卡片不会抹除已发生的真实 API 累计开销。 |

---

### 六、PICO OS 6 原生空间计算客户端（`pico-xr/`）与 90Hz 零抽搐 · 零 VST 穿透多窗口渲染工程

<a id="pico-xr-zh"></a>

除桌面与私有 Web 工作台外，本仓库在 `pico-xr/`（包名 `com.aenua.lightsout.xr`）中完整构建了面向 **PICO OS 6（Spatial SDK `6.3.4`，基于 PICO Space Pro 真机 90Hz 双目 VST 共享空间实证调校）** 的原生多窗口空间计算客户端。系统通过 **Chaquopy（Python 3.12）**（[src/xr_bridge.py](src/xr_bridge.py)）将根目录下的 45 源金融采集、`T+1` 账本与 `StressTest-Bayesian-V3` 四步压测及贝叶斯三态赔率内核 **100% 零分叉原样嵌入 Android `arm64-v8a` APK**，在真实物理房间中展开支持 **`1 ↔ 2 ↔ 5` 块行情看板内弧环绕分合、`0 ↔ 12` 只股票同屏纵向自适应扩容、40cm 触手可及的近场推演扑克牌、以及 45 源 `WorldAnchor` 空间持久化组件** 的全息投研座舱。

#### 1. 深度透视：PICO OS 6 空间共享模式（Shared Space）双层异步渲染流水线

在 PICO OS 6 共享空间下，空间窗口绝非像传统手机那样“由 `SurfaceFlinger` 在同一块 2D 平面屏幕上逐层做透明度叠加画出来”，而是采用 **「App 进程内 2D 车间先印好贴纸 → 跨进程异步队列投递 → 3D 空间合成器裱上悬浮硬质塑料画框 → 叠加至真实世界摄像头画面（VST）」** 的双层异步流水线：

1. **窗口的物理本质：每窗独立 `Dialog / BufferQueue` + 进程内全局唯一 `RenderThread`**
   - **2D 内容生产车间（App 进程内）**：代码中每创建一个 `Augment`（`SpatialWindow`），底层都实例化一个独立的 Android `Dialog`，拥有专属的 `ViewRootImpl`、Vulkan 交换链上下文与专属的跨进程图像队列（`BufferQueue`），由 Skia/Vulkan 将按钮、文字与 K 线图绘制成平面 2D 贴图。**但极具迷惑性的硬件真相在于：Android `libhwui` 的渲染线程 `RenderThread` 在同一 App 进程内系全局单例共享**——这意味着即便在后台修改一个 `alpha = 0f` 隐藏替身窗口的尺寸（阻塞 `~120 ms`），或让左右侧边栏顺带重交一帧毫无变化的 2D 画面，都会在唯一的那条 `RenderThread` 上串行排队，直接卡顿前台动画！
   - **3D 空间悬浮画框（系统合成进程 `com.pico.spatial.runtime`）**：空间运行时（`SPR`）在 3D 空间挂起矩形平面网格（`SPR-SpriteSurface` quad），各自独立地从对应 `BufferQueue` 异步取图（无跨窗口原子同步锁，哪怕同一帧 Compose 代码同时切换 A/B 两窗，贴图真正到达 `SPR` 锁存上屏的时间也常相差 **1～3 个 VSync / `11～33 ms`**），最后叠加在双目摄像头 VST 现实画面之上。
2. **决定画面表现的五大底层合成器“怪癖”（传统手机 2D 叠层 vs. PICO 3D 硬质塑料板）**
   - **怪癖一（改尺寸画框快、贴纸慢 → `PXR-HWUI: Resize` 抽搐）**：`SpaceWindowManager` 在第 0 帧瞬间缩放 3D 画框，而 `PXR-HWUI` 重建 Vulkan 交换链画好新尺寸贴纸需滞后 2～4 帧（`22～45 ms`），期间旧贴纸按 `UV [0..1]` 被强行扯开铺满新画框，造成文字与图表剧烈拉伸抽搐。
   - **怪癖二（不按远近排序 + 强开 `DepthTest` 与 `DepthWrite` → “3D 深度橡皮擦”切穿现实 VST）**：`SPR` 不对半透明窗口做由远及近的 Z 排序，而是直接按 `WindowManager` 列表顺序绘制且强开深度写入。一旦靠前的窗口（`z_front`）先画，哪怕局部半透明（`0 < alpha < 1`）或带完全透明的布局外边距（`alpha = 0`），也会在整块矩形写入近处深度，导致后画的后方实心窗口（`z_back`）因深度测试失败被 GPU 整片丢弃——前窗透明区像橡皮擦一样把后窗擦穿，直接漏出摄像头拍到的现实房间！
   - **怪癖三（焦点与 Flag 抖动推倒重建 → `SPR-Page: rebuild page` 闪屏）**：视线捏合触发窗口焦点转移或代码篡改 `FLAG_NOT_FOCUSABLE` 时，`SPR` 直接销毁重建 `BufferQueue`（`surfaceLowQ texture is null`），用全透明贴图顶替 1～2 帧，导致面板瞬间消失闪出 VST 背景。
   - **怪癖四（系统底部控制条全容器包围盒定位 → `CaptionBar::setTransformByBoundingBox`）**：`WorldSpaceNative` 取同一容器内**所有已挂载窗口（即便 `alpha = 0f` 完全隐藏）的最大高度 3D 包围盒**定位原生底部控制条。
   - **怪癖五（`WorldScale.Dynamic` 观察球与右手系偏航角）**：`SPR` 采用右手系 `+Y = Up`（左正右负向内偏转），坐姿有效观察球半径约 `R_eye ≈ 1820 dp`（`~1.32 m`），误用 `3400 dp` 会令多看板摊平为朝向肩膀外侧的平板墙。

#### 2. 六大真机实证破局工程（实现 1～5 看板 · 1～5+ 股全程 90 / 90 FPS 丝滑过渡）

| 核心痛点场景 | 常规 Android / Compose 写法在头显上的翻车表现 | 本项目在 [CenterMarketScreen.kt](pico-xr/app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt) 中的破局架构 |
| :--- | :--- | :--- |
| **1. `1 ↔ 2` 跨宽度看板分合**<br>(`1280.dp ↔ 780.dp`) | 直接改窗口宽度引发剧烈 UV 拉伸抽搐；两窗叠加做 Alpha 渐隐渐显瞬间切穿漏出 VST 现实背景。 | **不可变宽常驻休眠池 + 翼内 2D Skia `SRC_OVER` 100% 实心变形**：常驻 `1280.dp` `@wide` 与左右 `780.dp` `@multi_0/1`（休眠停靠 `z = 6.0.dp`）；双翼在 `x = ±250.dp` 严丝合缝对齐主看板 `±640.dp` 左右外沿，全程保持外层 `windowAlpha == 1.0f`，在单块不透明 `#1C1C1E` 画布内部完成 `1280 ↔ 780` 切片余弦交叉混合（$\alpha_{\text{out}} \equiv 1.000$，**0.00% VST 穿透**），辅以 `10～14` 帧纯实心跨进程托底重叠。 |
| **2. 单看板 `2 ↔ 3..5+` 股纵向扩容**<br>(`820 → 1768.dp`) | 台前改窗口高度导致整块看板纵向抽搐；盲等帧数或中途重置旧壳尺寸阻塞共享 `RenderThread` 引发中途卡顿与单股残影闪现。 | **实测像素双屏障离屏替身乒乓切换（`PingPongMarketBoardSlot`）**：`0..2` 股精确填入 `820.dp`（`303.dp` 行高，`0` 次扩容）；`3+` 股在 `alpha = 0f` 离屏替身壳扩容，经 `onSizeChanged` 实测像素到位 + `7` 帧 Vulkan 提交后以 `zBoost = 0f` 原位接管，跨壳共享同一 `BoardModeChoreographer` 杜绝旧态闪现，动画中途绝不修剪旧壳；删股时先在 2D 内平滑收拢卡片，空闲期再修剪高壳令系统底部 `CaptionBar` 自动上移归位。 |
| **3. 含 `3..5` 股时的异高 `1 ↔ 2` 分合** | 较矮副翼上下透明区在 3D 深度缓冲中“削掉”高看板上下半截，或分裂瞬间触发冷扩容卡顿。 | **空闲期 $H_{\max}$ 错峰静默预热 + 高翼在前铁律**：利用系统底部控制条已处 $H_{\max}$ 的特性，在扩容结束 `+740 / +880 ms` 空闲期将休眠双翼静默预热至 $H_{\max}$（使 `1 ↔ 2` 全程 **`0` 次 `PXR-HWUI: Resize`**），并严格令更高一翼占据前层 $Z = 16.4\text{ dp} > 15.2\text{ dp}$。 |
| **4. `1 ↔ 2` 点击瞬间 `331 ms` 硬卡顿** | 在 `key(slot.instanceKey)` 内传入 `if (cond) { { ... } } else null` 条件内联 Lambda，Kotlin 2.0 编译器仅在 `if` 分支生成 `startReplaceGroup`，导致 Slot Table 移位销毁并冷重建 4 个 `SpatialWindow`。 | **零分支槽位契约 + 字节码核验**：`key(slot.instanceKey)` 内仅传递恒定 `MutableFloatState` 与纯 `Boolean` 标记（经 `javap -c -p` 验证 `startMovableGroup` 后 **0 条件分支 Group**，`[SpatialWindow] destroy / firstCreate` 恒为 **`0` 次**）。 |
| **5. 4～5 股满高度（`3530 px`）新建看板掉帧** | 随高度收缩每帧改动包裹 K 线图的 `graphicsLayer` 边界，迫使 Vulkan 每帧销毁重分配 `22 MB` `VkImage` 贴图并重绘 5 张矢量 K 线；侧边栏闭包捕获 `rawT` 每帧无效重交 2D 帧挤占共享 `RenderThread`。 | **绘制期 `Outline.Rounded` 圆角裁剪 + 恒定边界 `CompositingStrategy.Offscreen` 贴图预烘焙 + 刚体滑移静态图层单例**：较矮副翼圆角收缩纯走 Draw 阶段（`DynamicCenteredCardShape`）；多股 K 线图层锁死恒定宽高并预烘焙为持久 GPU `VkImage`（每帧仅画两张贴图 `<0.3 ms`）；平移侧边栏复用 `StaticOpaqueGraphicsLayerBlock` 单例实现 **0 次 2D 重绘提交**，5 股满高度下实测稳定 **`89～90 / 90 FPS`**。 |
| **6. 多看板内弧朝向与点击焦点闪屏** | `3400 dp` 半径令 3～5 看板摊平斜视；面板开 `focusable = true` 导致点击切换触发 `SPR-Page: rebuild page` 闪屏。 | **外切边缘铰接内弧（`R ≈ 1820 dp`）与焦点最小化**：按右手系左正右负沿 `1.32m` 观察球切线铰接（2 看板 `±12.3°`、3 看板 `0°/±24.7°`、5 看板 `0°/±24.7°/±49.3°`，接缝 `0.0 dp` 台阶），每块看板正对双眼；仅搜索/输入弹窗开启 `focusable = true`，悬浮顶栏独立成窗消除面板透明外边距。 |

#### 3. 开源贡献：`pico-xr/skills/` 九大 PICO OS 6 空间工程专项 Skill 手册

为帮助后来的 PICO OS 6 开发者及其 AI 编程助手（Antigravity、Claude Code、Cursor、Codex 等）系统掌握空间合成器、眼手输入路由与内嵌 Python 底层规律，我们将整套硬件取证与修复体系拆解沉淀为 `pico-xr/skills/` 下的 **9 个独立开源 Skill**（总纲入口见 [pico-xr/SKILL.md](pico-xr/SKILL.md)）：

| 序号 | Skill 专项文档 | 核心收录内容与复用场景 |
| :---: | :--- | :--- |
| **1** | **[pico-os6-rendering-pipeline](pico-xr/skills/pico-os6-rendering-pipeline/SKILL.md)** | PICO OS 6 双层异步渲染流水线总纲（每窗独立 `Dialog / BufferQueue` + 进程全局唯一 `RenderThread` → `SPR` 3D 硬质塑料画框 → VST 叠加）与五大底层合成器怪癖详解。 |
| **2** | **[pico-multi-board-split-merge](pico-xr/skills/pico-multi-board-split-merge/SKILL.md)** | 常驻不可变宽休眠池、`±250.dp` 边缘对接几何、翼内 2D Skia `SRC_OVER` 100% 实心分合、`10～14` 帧跨进程托底时间轴、独立悬浮顶栏与外切内弧环绕算法。 |
| **3** | **[pico-stunt-double-vertical-resize](pico-xr/skills/pico-stunt-double-vertical-resize/SKILL.md)** | `0..2` 股 `820.dp` 等高设计、`onSizeChanged` + 7 帧离屏替身乒乓扩容、跨壳共享 `BoardModeChoreographer`、空闲期归位 `CaptionBar` 及异高双翼“高翼在前”铁律。 |
| **4** | **[pico-compose-90fps-gpu-caching](pico-xr/skills/pico-compose-90fps-gpu-caching/SKILL.md)** | Kotlin 2.0 `key(...)` 条件内联 Lambda 槽位崩溃字节码剖析、Draw 阶段 `Outline.Rounded` 动态圆角裁剪、恒定边界 `CompositingStrategy.Offscreen` `VkImage` 预烘焙与刚体平移零重绘优化。 |
| **5** | **[pico-compositor-forensics-playbook](pico-xr/skills/pico-compositor-forensics-playbook/SKILL.md)** | 真机 `adb logcat` 合成器指标判读字典（`PXR-HWUI`、`SPR-Page`、`WorldSpaceNative`、`SPR-ClientJankMetrics`、`PxrMetric`）与 `pico-cli capture screenshot` VST 实景慢动作像素取证工作流。 |
| **6** | **[pico-spatial-input-routing](pico-xr/skills/pico-spatial-input-routing/SKILL.md)** | 眼手交互被宿主 2560×1440 空窗拦截（`FLAG_NOT_TOUCHABLE` 根治）、单次捏合重复投递、新窗滑入误触与父容器焦点抢回的逐窗口取证与修复。 |
| **7** | **[pico-fullspace-many-panels-performance](pico-xr/skills/pico-fullspace-many-panels-performance/SKILL.md)** | Full Space 39～99 张 `AttachmentPanel` 空间卡片的 `Choreographer` 主线程优化、高频状态就地读取、`drawWithCache`、静止零写入与事件驱动动效。 |
| **8** | **[pico-chaquopy-llm-networking](pico-xr/skills/pico-chaquopy-llm-networking/SKILL.md)** | 应用内嵌 Python 调用大模型：`certifi` 证书、按服务商 HTTP 代理、约 8 秒连通性预检与中文故障诊断、Key 清洗与零宿主 Python 打包。 |
| **9** | **[pico-vibelab-release-pitfalls](pico-xr/skills/pico-vibelab-release-pitfalls/SKILL.md)** | Vibe Lab 发布与更新避坑：资料更新审核锁应对、`uri:` 复用已上传素材、素材规格与提审前核对清单。 |

---

### 七、快速启动与测试校验

```powershell
# 1. 创建虚拟环境并安装依赖（Linux 无头服务端部署可使用 requirements-server.txt）
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动 Windows 原生无边框桌面客户端（或直接双击 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py

# 3. 前端脚本语法检查与全量单元测试
node --check src\app\static\app.js
.\.venv\Scripts\python.exe -m pytest -v

# 4. 编译并部署 PICO OS 6 原生空间计算客户端（pico-xr/）至 PICO Space Pro 真机或模拟器
Set-Location .\pico-xr
.\gradlew.bat :app:installDebug
```

首次启动后点击右上角「⚙（模型和费用）」填写 API Key（保存时自动连通性校验）。默认单 Key 极简模式仅需一枚 `Gemini`（或 `ChatGPT` / `Claude`）API Key 即可满血驱动 `StressTest-Bayesian-V3` 全链路（`gemini-4-carbon` 承担全景立论、无上限 SSE 极限压测、贝叶斯三态终裁与周末 Brier 校准复盘；`gemini-4-neon` 承担无损下标策展、Google 联网补盲与周中 `T+1` 分支巡检）。同时支持 `Claude`、`ChatGPT`、`Kimi`、`通义千问`、`DeepSeek`、`智谱 GLM`、`火山豆包` 多 Key 接入与**异构双模交叉压测**，并兼容 `博查`、`Tavily`、`Serper` 独立搜索源。

### 开源许可与免责声明

- **许可协议**：本项目采用 **[Apache-2.0 + Commons Clause 商业限制附加条款](LICENSE)** 授权。个人自用（含自备 API Key 本地运行）、学习研究与非营利修改分享完全免费；未经著作权人（`Aenua`）事先书面授权，严禁将本软件或其衍生作品用于商业售卖、付费安装包分发、商业算力充值托管或捆绑付费社群/课程变现。

> 本项目仅作个人交易逻辑留档、官方一手数据分析与波普尔反事实压测/贝叶斯概率校准研究之用，不构成任何证券投资建议或收益承诺。市场有风险，决策须审慎，投资者应独立判断并自担全部风险。
