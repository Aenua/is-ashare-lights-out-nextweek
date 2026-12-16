# Is A-Share Lights-Out Next Week? / 大A下周关灯吗？

`is-ashare-lights-out-nextweek`

[English](#english) | [中文](#中文) | [PICO OS 6 Spatial XR (`pico-xr/`)](#pico-xr-en) | [PICO OS 6 空间计算版 (`pico-xr/`)](#pico-xr-zh) | [AI Agent Reference (`SKILL.md`)](SKILL.md) | [PICO XR Skills (`pico-xr/skills/`)](pico-xr/SKILL.md)

---

<a id="english"></a>

## English

A local-first desktop and private web research workbench for **natural-week A-share market deliberation, two-round multi-agent blind cross-examination, deterministic risk verification, `T+1`-aware mid-week discipline auditing, empirical weekend attribution, and personal trading-logic archival**.

> For AI coding agents, autonomous research harnesses, or developers adapting this architecture, a machine-oriented engineering specification is provided in [SKILL.md](SKILL.md), complementing [docs/architecture.md](docs/architecture.md).

---

### I. Architectural Philosophy

Capital-market deliberation by large language models routinely fails along four structural fault lines: **sell-side optimism bias, single-context sycophancy, cost-basis anchoring, and unverified numerical hallucination**. This workbench addresses those failure modes not by exhorting models to "be careful," but by embedding probabilistic reasoning inside a deterministic Python **Environmental Harness**:

| Architectural Layer | Governing Principle | Realization in `lights-out` |
| :--- | :--- | :--- |
| **1. Deterministic Environmental Harness** | Entrust arithmetic, calendar boundaries, citation existence, price-band sanity, and `T+1` settlement rules exclusively to `<1ms` Python verifiers—while returning 100% of semantic relevance, risk reading, and source-authority judgment to frontier LLMs. | • **100% Lossless 45-Source Dossier + Index-Only Curation**: Structured tables and primary filings/transcripts (`[Q/T/C/F/R/A/M#]`) are assembled directly by Python; unstructured news, `24x7` telegraphs, and Round-1 web hits (`[N/W/G#]`) are curated by a fast integer-index-only LLM pass (`curate_unstructured_dossier`) with **zero text rewriting**.<br>• **0ms Mathematical Verifiers (`src/debate/verifiers.py`)**: Exact $\sqrt{t/5}$ ATR and 52-week `P10/P50/P90` volatility bands, pre-split ratio annotations and `>2.4x` numerical price-outlier alerts, `[ID]`/URL set-membership citation audits, and post-verdict support/resistance/range inversion repairs.<br>• **Settlement & Accounting Ledger**: 4-decimal cost basis, deterministic A-share `T+1` sellable-share replay, and append-only `usage_events` cost accounting via Gemini `usageMetadata`. |
| **2. Physical Context Isolation & Two-Round Confrontation** | Enforce strict information walls where statistical bias arises, then compel direct cross-rebuttal under neutral audit. | • **Blind Round-1 Isolation (`Bull R1` ‖ `Bear R1`)**: Bull and Bear agents execute concurrently without seeing each other's arguments, user holdings, or historical lessons.<br>• **Non-Anchoring First Hearing (`Judge R1` → `Fact-Checker` → `Round 2`)**: `Judge R1` is forbidden from issuing an early directional verdict; following on-demand external verification (`0–3` searches) and neutral numerical/semantic auditing, `Bull R2` and `Bear R2` confront each other's Round-1 theses before `Judge R2` adjudicates.<br>• **Post-Verdict Position Mapping (`Judge R2` → `Position Advice`)**: Personal share count and cost basis remain physically withheld until the objective market verdict is locked. |
| **3. Prefix-Cache Alignment & Self-Purifying Memory** | Maximize implicit prefix-cache hits across blind calls while preventing historical post-mortems from degenerating into directional echo chambers. | • **Byte-Identical Shared `systemInstruction`**: All 7 blind deliberation calls share an identical lossless dossier prefix, activating **Implicit Prefix Caching** (90% cached-input discount on Gemini 2.5/3/4 tiers).<br>• **Falsifiable Non-Directional Checklist**: Weekend reviews audit prior memories against realized price action (`VALIDATED` renews TTL; `FALSIFIED`/`EXPIRED` auto-retires), quarantine directional or weekday superstitions, and expose surviving rules strictly to the Judge as a non-directional blind-spot checklist. |

#### 1. Epistemology of Multi-Agent Debate: Orthogonal Recall & Falsification vs. Naive Roleplay

Naive "Bull vs. Bear" roleplay—merely instructing two LLM instances to argue opposing stances—frequently degenerates into pseudoscientific theater. Empirical multi-agent research and buy-side investment practice expose three inherent traps in unverified debate, each of which must be neutralized structurally:

| Pathology of Naive LLM Debate | Failure Mechanism in Financial Markets | Structural Countermeasure in `lights-out` |
| :--- | :--- | :--- |
| **1. False Balance (Forced Symmetry)** | Real equities are rarely `50/50`: a deteriorating breakdown may be `90%` bearish vs. `10%` bullish. Forcing both roles to fabricate four equal-weight arguments inflates trivialities and causes the Judge to collapse most verdicts into muddy neutrality (`SIDEWAYS`). | • **Asymmetric Concession Protocol**: Round-1 prompts require honest downward adjustment of `stance_strength` and `confidence` when primary data is lopsided, plus mandatory self-disclosure of `weak_link`; Round-2 explicitly rewards `concessions` when claims are falsified rather than penalizing retreat. |
| **2. Rhetoric Over 5-Day Base Rates** | Bearish warnings ("goodwill is 24% of equity!") always sound rhetorically prudent, even when the next impairment window is months away and the 5-day trigger probability is near zero—allowing chronic background flaws to drown imminent short-horizon catalysts. | • **Horizon-Scoped Calibration**: Every prompt and Judge rubric anchors strictly to the `remaining_trading_days` calendar window, $\sqrt{t/5}$ ATR bands, and imminent `key_watch_dates`, distinguishing unpriced 5-day marginal triggers from static background conditions. |
| **3. Autoregressive Commitment vs. Same-Weights Echo** | Left to a single context, autoregressive decoding commits to whichever tone appears in its opening tokens (skewed heavily bullish by 90%+ Buy-rated A-share sell-side coverage); yet debating without ground-truth verification merely samples the same model weights twice. | • **Orthogonal High-Recall Scan + Raw-ID Falsification**: Round-1 isolation serves not as theatrical quarrel, but as **orthogonal recall** sweeping all 45 feeds from opposite priors; truth is then filtered—not argued—into existence by `<1ms` Python `[ID]`/ex-rights verifiers and the zero-stance `dispute_fact_check` auditor. |

> **Epistemic Boundary**: In financial econometrics, a single 5-trading-day window sits in a low signal-to-noise band between microstructure momentum and quarterly fundamental realization. This workbench is engineered as an **anti-bias stress-testing and execution-discipline harness**—asymmetric downside protection via pre-committed invalidation lines and `T+1` guardrails—rather than a deterministic price oracle.

#### 2. Unleashing Frontier Reasoning & Avoiding Harness Debt

**Harness Debt** arises when engineers erect heavy cognitive crutches to compensate for early, weaker models—lossy pre-summarization stages, rigid keyword templates, micro-scripted reasoning chains, and mandatory tool loops—that subsequently **blindfold and throttle frontier reasoning models** as model intelligence scales. `lights-out` explicitly strips away cognitive crutches while retaining only objective environmental verifiers:

| Legacy "Cognitive Crutch" *(Harness Debt Avoided)* | Why It Throttles Frontier Models | Aging-Proof Design in `lights-out` *(Appreciates with Model Scaling)* |
| :--- | :--- | :--- |
| **Pre-Debate Weak-Model Digest (`fact_sheet` LLM Summary)** | Caps the flagship model's analytical ceiling at whatever subtle cross-table anomalies (e.g., contract-liability vs. OCF divergence) the cheap summarizer discarded, while adding serial latency. | **100% Lossless Raw Dossier**: Ablated completely. The frontier model inspects all 45 quantitative tables, primary filings, and 2,000-char management Q&A transcripts verbatim under one cached `systemInstruction`. |
| **Rigid Sector Keyword Templates & Post-Search Regex Filters** | Forces brittle boilerplate queries across radically different industries, silently deletes valid indirect macro/maritime/supply-chain facts lacking stock-name substrings, and mislabels un-whitelisted official ministries or procurement portals with static media-tier dictionaries. | **Autonomous Hypothesis Search, Index-Only Curation & Domain-Transparent Grounding**: Search models explore 1–2 true pricing variables and preserve unpolluted Round-2 macro/supply-chain questions; `curate_unstructured_dossier` selects `[N]/[W]/[G]` purely by integer index (zero rewrite); true source domains (`site` + `domain`) are exposed behind opaque Google grounding redirects so `gemini-4-carbon` weighs source authority natively. |
| **Regex Risk/Dogma Scanners & Blind n-Gram Deduplication** | Keyword risk scanners trigger false alarms on benign disclosures (`"0.0% pledge"`), while pure text n-gram Jaccard filters collapse templated disclosures whose actual numbers changed (e.g., updated shareholder counts). | **Physics & Arithmetic in Python, Semantics in LLMs**: All regex risk/superstition patches are removed; Python enforces numerical invariance (never collapsing two disclosures whose Arabic number sets differ) while frontier models judge semantic risk and classify `STRUCTURAL` vs. `OBSERVATION` lessons directly. |
| **Uniform Thinking Throttles or Micro-Scripted Factor Weights** | Dictating fixed heuristic weights or choking reasoning tokens prevents frontier thinking models from performing deep multi-hop causal synthesis across conflicting feeds. | **Uncapped Native Thinking Where Synthesis Matters**: `thoughtsTokenCount` runs uncapped across all 7 deliberation, audit, and empirical review calls—capped (`thinking_budget=512~1024`) strictly on index curation, mechanical post-verdict mapping (`position_advice`), and fast intraday checks. |
| **Prompt-Based Self-Policing of Math & Settlement Rules** | Wastes reasoning capacity on square-root arithmetic, `[ID]` bookkeeping, and `T+1` share counting where probabilistic tokens remain error-prone. | **Pure Environmental Boundaries**: Python never dictates *how* the model weighs valid evidence; Python enforces *only* external physical truth ($\sqrt{t/5}$ bands, `[ID]` existence, pre-split flags, `T+1` ledger law, and weekend empirical falsification). |

---

### II. Complete Lifecycle Workflows: Deliberation, Mid-Week Check & Weekend Review

Every security and ISO natural week (`YYYY-Www`, bounded strictly to Friday `15:00` market close) is consolidated into a single **Natural-Week Dossier (`v1 → v2 → v3…`)**.

#### 1. Natural-Week Deliberation Workflow (`推演` · `src/debate/engine.py`)

When invoked after Friday `15:00`, across the weekend, or before Monday `09:30`, the engine targets the full upcoming 5-day trading week (`t = 5`). When invoked mid-week (Monday `15:00` through Friday `14:59`), it automatically infers the remaining `1..4` trading days ending that Friday and scales volatility bands by $\sqrt{t/5}$.

| Step | Stage Key | Executing Component | Input Visibility | Deterministic & Analytical Operations |
| :---: | :--- | :--- | :--- | :--- |
| **1** | `data_fetch` | `market_intel.py` / `kline.py` | 33 stock + 12 market public endpoints (`trust_env=False`) | Concurrently fetches all 45 primary feeds with 7-module `push2` failover, 3-tier K-line fallback, F10 balance-sheet enrichment, pre-split price tagging, and lossless candidate extraction for stock news & Cailianpress telegraph. |
| **2** | `bocha_search` & `dossier_curation` | `GeminiSearchClient` → `curate_unstructured_dossier` | Stock identity, 45-source known announcements & raw `[N]/[W]/[G]` candidates | Runs 3 parallel Google Search grounded calls (corporate catalysts/Q&A, counter-consensus risks, global supply-chain/sector signals) with domain-first URL matching, followed by a fast index-only LLM pass (`keep_news`, `keep_telegraph`, `keep_web`) that deduplicates and curates `[N]`, `[W]`, and `[G1]~[Gn]` with zero text rewriting or brittle keyword/source-tier heuristics. |
| **3** | `fact_sheet` | `verifiers.py` / `prompts.py` | Complete 45-source packet + `[G1]~[Gn]` | `0ms`, `0`-token Python mathematical pass: computes $\sqrt{t/5}$ ATR & `P10/P50/P90` reference bands, flags pre-split & `>2.4x` numerical price outliers, and seals one byte-identical shared dossier prefix. |
| **4** | `round1_research` | `bull_r1` ‖ `bear_r1` → `verifiers.py` | Shared dossier prefix only *(blind to opponent, holdings & memories)* | Parallel independent thesis construction (`3–5` cited arguments + honest `weak_link`), immediately audited in `<1ms` by `verify_claims_against_dossier` for fabricated `[ID]`s, ungrounded numbers, and pre-split price misuse. |
| **5** | `judge_r1` | `judge_r1` | Shared dossier + `Bull R1` + `Bear R1` + R1 citation audit + Judge checklist | Strictly non-anchoring first hearing: identifies consensus facts, formalizes core disputes, poses mandatory cross-examination questions to each side, and emits `0–3` external `followup_queries` (`[]` when existing evidence suffices). |
| **6** | `bocha_followup` & `fact_check` | `GeminiSearchClient` → `dispute_fact_check` | Core disputes + raw dossier IDs + optional R2 web results | Executes `0` web calls if no external blind spots remain (or `1–3` parallel targeted searches), followed by a zero-stance Neutral Fact-Checker auditing whether cited IDs were numerically or causally distorted. |
| **7** | `round2_debate` & `judge_r2` | `bull_r2` ‖ `bear_r2` → `judge_r2` → `verifiers.py` | Full R1 theses + Judge R1 questions + Neutral Fact-Check + R2 citation audit | Direct cross-rebuttal, mandatory question responses, and honest concessions; R2 citation audit; final blind adjudication (`lights_rating`, `expected_direction`, range, support/resistance, `invalidation_triggers`) clamped by `enforce_verdict_guardrails`. |
| **8** | `position_advice` | `position_advice` (`thinking_budget=1024`) | Locked `Judge R2` verdict + SQLite `trades` ledger snapshot | Maps the locked objective verdict onto the user's actual share count, 4-decimal average cost, and board lot rules across 4 contingency branches (`breakout`, `breakdown`, `sideways`, `risk_control_line`). |

#### 2. Mid-Week Discipline Check & Deep Revision (`周中快检 / 更新推演` · `src/tracking/midweek.py`)

Designed for intraday or post-close execution during the active week without corrupting the blind integrity of future deliberations:

| Phase | Mechanism | Hard Guardrails & Behavioral Guarantees |
| :--- | :--- | :--- |
| **1. Incremental Pulse Acquisition** | Concurrent Level-1 quote snapshot (`fetch_tencent_quotes`), latest exchange filings, stock news, latest Cailianpress telegraph, and 1 targeted web search. | Computes exact `pct_since_pred` from the prediction's anchor price and flags deterministic breaches of `support_price`, `resistance_price`, or `±5%` single-day swings. |
| **2. Deterministic `T+1` Ledger Replay** | `compute_t1_position_snapshot(db, code, price, as_of_date)` replays chronological `INIT / BUY / SELL / DIVIDEND / BONUS` rows up to the session date. | Separates total holdings into `sellable_shares` (settled prior to today) and `t1_locked_shares` (bought today under A-share `T+1` settlement). |
| **3. Blind Summary vs. Personal Action Split** | Lightweight model (`gemini-4-neon` or `deepseek-chat`) evaluates thesis validity against the locked `position_advice` playbook. | `summary` must remain 100% objective and free of personal cost/share figures; personal position guidance is confined strictly to `action_detail`. |
| **4. 7-Code Deterministic Discipline Matrix** | `_build_disciplined_action_guide` post-processes model output into one of 7 canonical codes: `HOLD_WAIT`, `EMPTY_WAIT`, `WATCH_BUY`, `PARTIAL_TAKE_PROFIT`, `DEFENSIVE_TRIM`, `T1_LOCKED_HOLD`, or `PAUSE_AND_REVISE`. | • Forcibly blocks `WATCH_BUY` if `severity == BLACK_SWAN`, `recommend_revision == True`, or original rating is bearish (`关灯预警` / `关灯吃面`).<br>• Forcibly blocks sell codes when `shares == 0`, and converts same-day sell recommendations into `T1_LOCKED_HOLD` whenever `sellable_shares == 0` and `t1_locked_shares > 0`. |
| **5. Tier-2 Deep Revision (`v2+`)** | Optional `run_midweek_revision` or full re-deliberation appends `v2 / v3` under the same `root_id` natural-week stack. | Preserves `v1` intact for weekend counterfactual comparison (`v1` initial anchor vs. post-revision execution). |

#### 3. Weekend Open-Book Empirical Review & Memory Purification (`周末复盘` · `src/tracking/review.py`)

Executed only after the target natural week closes on Friday `15:00` Beijing time (`ensure_natural_week_closed`), producing **one unified review** across the entire `v1 → v2 → …` version trajectory:

| Analytical Dimension | Deterministic Computation (`Python`) | Open-Book Attribution & Purification (`weekly_review` Coach) |
| :--- | :--- | :--- |
| **1. Window & Intraday Anchor Calibration** | Caps K-lines strictly at natural-week Friday `until_date` (preventing post-holiday cross-week bar leakage). Predictions generated mid-session (`09:30–15:00`) anchor against their live snapshot price; post-close/weekend runs anchor against prior close. Each version `vk` is evaluated over its own remaining-day window. | Evaluates both **`v1` initial anchor accuracy** and **final version (`vN`) execution accuracy**, classifying mid-week revisions into `纠偏有效` (value-adding rescue), `改判带偏` (negative whipsaw), `维持命中`, or `未能挽回`. |
| **2. Benchmark Excess Return (`Alpha`) & Adaptive ATR Thresholds** | Matches each security to its board index (`688* → sh000688` STAR 50, `300/301* → sz399006` ChiNext, `60* → sh000001` SSE, `00* → sz399001` SZSE), computes `alpha_pct = actual_pct - benchmark_pct`, and scales directional/sideways hit tolerances to the stock's own $\text{ATR}_{14}\sqrt{t/5}$. | Separates realized returns into **market/sector Beta**, **unforeseen intra-week events** (grounded via `collect_intraweek_facts` announcements, news & web verification), and **pre-week fundamental/chip thesis realization**—forbidding post-hoc storytelling. |
| **3. Intra-Week Path & Playbook Tradability (`path_audit`)** | Inspects chronological daily `high / low / close` order against `support_price` and `resistance_price` to detect `STOPPED_OUT_WHIPSAW` (broke support intraday/mid-week before rebounding to a winning Friday close), `TARGET_REACHED`, or `BROKEN_DOWN`. | Audits whether the pre-week support/resistance corridor was actionable in live trading or whether stop-loss bandwidth was set inside normal ATR noise. |
| **4. Closed-Loop Memory Falsification & Non-Directional Distillation** | Auto-expires stale rules past 30/60-day TTL (`expire_stale_memories_in_conn`), quarantines `OBSERVATION`-tier notes (`active = 0`), deduplicates repeats, and caps active stock rules at `6` (and global rules at `5`). | • **Reverse Audit (`memory_audits`)**: Grades existing active memories against this week's tape—`VALIDATED` (+1 count, renews TTL +60d), `FALSIFIED` or `EXPIRED` (auto-retires `active = 0`), or `IRRELEVANT`.<br>• **Checklist Distillation (`lessons`, `0–2` max, `[]` preferred)**: Emits strictly non-directional blind-spot verification items (`STRUCTURAL` vs. inactive `OBSERVATION`) injected **only** into `Judge R1/R2` (never into Round-1 Bull/Bear facts). |

---

### III. Prompt Architecture & Role Registry

All prompts follow a two-layer contract managed in `src/prompts_registry.py` and `src/debate/prompts.py`:
1. **Editable Role Instruction Layer**: Inspectable and customizable live via the top-right **`ⓘ` Architecture & Prompts Modal** (`GET / PUT /api/prompts`, `POST /api/prompts/reset`), persisted in SQLite `app_settings.prompt_overrides_json`.
2. **Locked Environmental & Schema Layer**: Python automatically prepends the lossless 45-source shared prefix (for blind debate stages) and appends the deterministic JSON schema contract so user prompt tuning never breaks downstream parsing or prefix caching.

| # | Prompt Key | Lifecycle Stage | Default Model Tier | Context Visibility & Isolation Boundary | Core Analytical Mandate & Locked Output Contract |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **0** | `_GEMINI_SEARCH_SYSTEM` *(internal)* | Search Hygiene | `gemini-4-neon` (`google_search`) | Stock identity + known 45-source announcements/anomalies | **Grounded Web Exploration**: Preserves native `groundingChunks` via brief grounding prose + fenced ```` ```json ```` output (with chunk rotation across multi-item same-domain hits); explores 1–2 pricing variables across domestic filings, exchange Q&A, and global supply chains → `{"items": [{title, date, site, domain, snippet, url, bucket}]}`. |
| **1** | `bull_r1` | Round-1 Thesis (`立论`) | `gemini-4-carbon` | Shared 45-source + `[G#]` prefix **only** *(blind to Bear, holdings, memories)* | **Independent Bullish Case**: Extracts `3–5` causal arguments with mandatory `[ID]`/URL citations, forbids pre-split price misuse, honestly lowers confidence when fundamentals/flows are weak, and states own `weak_link` → `{stance_strength, core_thesis, points, weak_link, search_highlights}`. |
| **2** | `bear_r1` | Round-1 Thesis (`立论`) | `gemini-4-carbon` | Shared 45-source + `[G#]` prefix **only** *(blind to Bull, holdings, memories)* | **Counter-Consensus Risk Case**: Breaks sell-side bullish bias to audit KDJ/weekly exhaustion, main-vs-retail flow divergence, AR/goodwill/OCF stress, EPS downgrades, lock-ups, pledges, and futures discount → `{stance_strength, core_thesis, points, weak_link, search_highlights}`. |
| **3** | `judge_r1` | First Hearing (`一审`) | `gemini-4-carbon` | Shared prefix + `Bull R1` + `Bear R1` + Python R1 citation audit + non-directional checklist | **Non-Anchoring Cross-Examination**: Strictly forbidden from early directional verdict; verifies raw `[ID]` text before accusing distortion, isolates `consensus_facts` and `key_disputes`, poses mandatory questions to Bull & Bear, and outputs `0–3` `followup_queries` (`[]` if covered) → `{preliminary_observation, consensus_facts, key_disputes, questions_for_bull, questions_for_bear, followup_queries, evidence_audit}`. |
| **4** | `dispute_fact_check` | Fact Audit (`一审`) | `gemini-4-carbon` | Shared prefix + `Judge R1` disputes + R1 claims + optional R2 web hits | **Zero-Stance Numerical & Semantic Audit**: Verifies disputed claims word-for-word against raw primary IDs, catches inverted causality, unit errors, and pre-split price confusion, and logs `unverified_gaps` without predicting direction → `{overall_verification, dispute_verifications}`. |
| **5** | `bull_r2` | Cross-Rebuttal (`辩论`) | `gemini-4-carbon` | Shared prefix + full `Bear R1` + `Judge R1` questions + Neutral Fact-Check + R2 web hits | **Bullish Rebuttal & Concession**: Directly answers Judge R1 questions without repeating R1 text, dismantles Bear R1's top `2–3` claims, and honestly concedes falsified assumptions → `{rebuttals, answers_to_judge, concessions, updated_confidence, closing_statement}`. |
| **6** | `bear_r2` | Cross-Rebuttal (`辩论`) | `gemini-4-carbon` | Shared prefix + full `Bull R1` + `Judge R1` questions + Neutral Fact-Check + R2 web hits | **Bearish Rebuttal & Concession**: Directly answers Judge R1 questions, pierces Bull R1's top `2–3` optimistic assumptions (priced-in catalysts, volume deficits, horizon mismatch), and concedes invalidated risks → `{rebuttals, answers_to_judge, concessions, updated_confidence, closing_statement}`. |
| **7** | `judge_r2` | Final Verdict (`终审`) | `gemini-4-carbon` | Full 2-round record + Python R1/R2 citation audits + $\sqrt{t/5}$ volatility bands + checklist *(blind to holdings)* | **Rigid Blind Adjudication**: Locks 5-tier `lights_rating` (`吃大肉 / 小吃一口 / 震荡磨人 / 关灯预警 / 关灯吃面`), `expected_direction`, `expected_low_pct` / `expected_high_pct`, `support_price`, `resistance_price`, `3` quantifiable `invalidation_triggers`, `verdict_points`, and calendar-verified `key_watch_dates`. |
| **8** | `position_advice` | Execution (`结论`) | `gemini-4-carbon` (`thinking_budget=1024`) | Locked `Judge R2` verdict + user's live position & 4-decimal cost snapshot | **Post-Verdict Contingency Mapper**: Never alters the locked market verdict; formats 4 scenario playbooks (`if_breakout_resistance`, `if_break_support`, `if_sideways`, `risk_control_line`) in `concise action (≤18 chars): quantitative trigger & lot execution detail` format. |
| **9** | `midweek_check` | Mid-Week (`快检`) | `gemini-4-neon` *(or DeepSeek)* | Original verdict & playbook + live quote/filings/news/telegraph + `T+1` position snapshot | **Intraday Discipline Officer**: Keeps `summary` strictly objective (zero personal cost leakage), checks invalidation triggers, and maps `T+1` sellable shares onto the 7-code playbook action matrix → `{severity, trigger_hit, recommend_revision, summary, matched_events, action_code, matched_playbook, action_detail}`. |
| **10** | `weekly_review` | Post-Mortem (`复盘`) | `gemini-4-carbon` | Full `v1..vN` trajectory + realized daily bars + Alpha + ATR/path audits + intra-week facts + active memories | **Empirical Attribution & Memory Purifier**: Separates Alpha vs. Beta vs. intra-week news, audits intra-week stop whipsaws, falsifies/retires bad memories via `memory_audits`, and distills `0–2` strictly non-directional blind-spot checklist items (`lessons`). |

---

### IV. Exhaustive Catalog of All 45 First-Hand Data Sources

All 45 primary sources connect directly to public domestic financial endpoints (`trust_env=False`, isolating domestic traffic from any Gemini HTTP proxy) or run deterministic local quantitative algorithms. The 12 market-wide feeds are shared across securities via a 10-minute SQLite TTL cache (`data_cache`).

#### 1. Evidence Tag Taxonomy

| Prefix | Domain | Origin | Citation & Verification Rule |
| :---: | :--- | :--- | :--- |
| `[Q#]` | Real-Time Quote & Valuation Snapshot | Tencent Level-1 Snapshot | Exact price, turnover, `PE(TTM)`, `PB`, circulating market cap |
| `[T#]` | Technicals, CYQ Chips & Weekly Quantiles | Local NumPy/Python over 260d `qfq` K-lines | `MA/MACD/RSI/KDJ/BOLL/ATR`, CYQ 90% cost band, 52-week `P10/P50/P90` |
| `[F#]` | Fundamentals, Valuation Percentiles & Consensus | Eastmoney Datacenter / F10 | Multi-period financials, 500d `PE/PB/PS` rank, peers, EPS revisions, broker & survey Q&A |
| `[R#]` | Balance-Sheet & Governance Risk | Eastmoney Datacenter / F10 | AR/goodwill/contract liabilities, 90d lock-ups, pledges, insider & 5%+ holder plans |
| `[C#]` | Micro-Structure Capital Flow & Ownership | Eastmoney / Sina Failover | 5d/10d daily main/super/retail flow, margin, holder count, top-10 institutions, LHB, block trades, CBs |
| `[A#]` / `[N#]` / `[W#]` | Primary Filings, Security News & Telegraph | Eastmoney Filings / News / Cailianpress | Structured exchange announcements, plus verbatim stock news & `cls_telegraph` curated by integer index |
| `[M#]` | Macro, Liquidity, Breadth & Derivatives | Tencent / Sina / Eastmoney / CLS Failover | Global indices, A50/FX, turnover & breadth, limit-up emotion, ~496 sector flows, `IF/IH/IC/IM` basis, macro |
| `[G#]` | Grounded External Web Intelligence | `GeminiSearchClient` *(or Bocha/Tavily/Serper)* | Verbatim web facts with explicit `(site, domain, URL)` provenance for native LLM authority weighting |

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
| 14 | `em_peer_compare` | `[F]` | Eastmoney F10 industry valuation & relative performance | Industry median/average `PE/PB/PS/PEG`, top peer multiples, and `1M / 3M / 6M` excess return vs. CSI 300. |
| 15 | `em_org_consensus` | `[F]` | Eastmoney institutional rating & survey summary | Covering broker count (`Buy / Add / Neutral`), multi-year consensus `EPS`, and recent institutional visit frequency. |
| 16 | `em_profit_revision` | `[F]` | Eastmoney F10 `盈利预测` monthly revision tracker | `1M / 3M` consensus `EPS` upward/downward revision momentum (`%`), projected revenue, net profit, and `ROE`. |
| 17 | `em_broker_reports` | `[F]` | Eastmoney research report center | Deduplicated sell-side report titles, ratings, target prices (auto-annotated if issued prior to ex-rights split), and core abstracts. |
| 18 | `em_survey_qa` | `[F]` | Eastmoney `RPT_ORG_SURVEY` management transcripts | Semantically segmented full Q&A blocks (up to `2,000` chars, never cutting mid-answer) from latest institutional roadshows. |
| 19 | `em_fund_flow` | `[C]` | Eastmoney `fflow/daykline` → Sina `MoneyFlow` failover | `5d` & `10d` cumulative main net flow plus day-by-day breakdown of main, super-large, and retail small-order divergence. |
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

To help future PICO OS 6 developers and AI coding agents avoid every low-level `SPR` / `PXR-HWUI` / Compose pitfall above, the complete hardware-verified engineering knowledge is distilled into **5 modular Skills** (indexed in [pico-xr/SKILL.md](pico-xr/SKILL.md)):

| # | Skill Module | Focus & Reusable Scope |
| :---: | :--- | :--- |
| **1** | [pico-os6-rendering-pipeline](pico-xr/skills/pico-os6-rendering-pipeline/SKILL.md) | Dual-layer asynchronous rendering pipeline, shared-`RenderThread` vs. per-`Dialog` `BufferQueue` mechanics, and the 5 `SPR` compositor quirks ("3D hard-plastic board" model). |
| **2** | [pico-multi-board-split-merge](pico-xr/skills/pico-multi-board-split-merge/SKILL.md) | Immutable-width resident window pool, `±250.dp` edge-aligned wing dock, in-wing 2D Skia `SRC_OVER` morph, `10–14` VSync backing overlap, floating chrome `Augment`, and tangent-arc math. |
| **3** | [pico-stunt-double-vertical-resize](pico-xr/skills/pico-stunt-double-vertical-resize/SKILL.md) | `820.dp` 2-stock tier, `onSizeChanged` + 7-VSync off-screen stunt-double ping-pong resize, shared `BoardModeChoreographer`, idle `CaptionBar` trim, and Taller-Wing-In-Front Z law. |
| **4** | [pico-compose-90fps-gpu-caching](pico-xr/skills/pico-compose-90fps-gpu-caching/SKILL.md) | Kotlin 2.0 `startMovableGroup` conditional-lambda bytecode hazard, Draw-phase `Outline.Rounded` card inset, fixed-bounds `CompositingStrategy.Offscreen` `VkImage` caching, and zero-redraw static glide blocks. |
| **5** | [pico-compositor-forensics-playbook](pico-xr/skills/pico-compositor-forensics-playbook/SKILL.md) | Real-headset `adb logcat` signature dictionary (`PXR-HWUI`, `SPR-Page`, `WorldSpaceNative`, `SPR-ClientJankMetrics`, `PxrMetric`) and VST-composited `pico-cli capture screenshot` pixel auditing. |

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

一款面向个人投资者的本地优先桌面与私有 Web 投研工作台，专注于 **A 股自然周盲测对抗推演、确定性环境层风控核验、周中 `T+1` 预案纪律快检、周末开卷实证复盘与交易逻辑留档**。

> 若需供其他 AI 编程助手（如 Claude Code、Antigravity、Cursor、Codex 等）直接读取或复刻本系统之工程规程，请参阅仓库根目录下的 [SKILL.md](SKILL.md)、架构补充文档 [docs/architecture.md](docs/architecture.md)，以及 PICO OS 6 空间多窗口专项工程手册集 [pico-xr/SKILL.md](pico-xr/SKILL.md)。

---

### 一、设计理念：确定性「环境层脚手架」与「两轮盲测质证」

大模型涉足证券投研，常受制于四重结构性偏误：**卖方语料天然唱多偏误、单上下文自洽迎合、个人持仓成本锚定（回本执念），以及未经核验的数值幻觉**。本系统不依赖空泛的自然语言叮嘱，而是以确定性 Python 代码筑起「环境层脚手架（Environmental Harness）」，将概率推演严格约束于可证伪的事实与算术边界之内：

| 架构层次 | 核心工程准则 | 在本系统中的落地实现 |
| :--- | :--- | :--- |
| **一、物理与算术确定性环境层** | **物理与算术归 Python，语义判断 100% 归大模型**：凡属算术折算、交易日历、引证编号真伪、除权跨度与 `T+1` 交收规则悉数交由 `<1ms` Python 确定性裁断；绝不用正则或静态词表替大模型裁剪相关性或扫风险词。 | • **45 源无损底稿 + 纯整数下标策展**：结构化总表与公告/研报/调研问答原文（`[Q/T/C/F/R/A/M#]`）由 Python 原样直出；非结构化资讯、电报与首轮外搜（`[N/W/G#]`）由轻量模型仅输出保留下标（`curate_unstructured_dossier`，**0 字符改写原文**）完成语义去重。<br>• **0ms 算术校验器（`src/debate/verifiers.py`）**：直算剩余交易日 $\sqrt{t/5}$ ATR 与近 52 周 `P10/P50/P90` 历史波动带；执行除权比例折算与 `>2.4x` 极端价格跨度预警；核验多空引证 `[ID]`/URL 集合存在性；终审落槌后自动修正支撑/压力位与区间倒挂。<br>• **账本与精确计费**：4 位小数持仓成本、A 股 `T+1` 可卖股数重放，以及基于 Gemini `usageMetadata` 的全操作追加式费用账本（`usage_events`）。 |
| **二、物理级上下文隔离与两轮正面交锋** | 在统计偏误发生处施行物理级信息隔离，再以二轮正面交叉反驳拆穿片面叙事。 | • **首轮背靠背盲测（`Bull R1` ‖ `Bear R1`）**：多空并行独立举证，彼此不可见，且同时物理屏蔽个人持仓成本与历史复盘记忆（零历史先验污染）。<br>• **一审禁站队与中立事实审计（`Judge R1` → `中立审计` → `Round 2`）**：一审裁判严禁提前定性涨跌；经无偏置按需二次外搜（`0~3` 路）与中立审计员逐编号复核数值/除权口径后，多空于第 2 轮首次直面对方论点展开交叉反击与诚实让步，最终由 `Judge R2` 落槌。<br>• **盲测成本解耦（`Judge R2` → `Position Advice`）**：客观行情评级完全锁定后，方才读取个人持仓与均价映射四情景应对预案。 |
| **三、前缀缓存对齐与自我净化记忆闭环** | 跨盲审节点吃满隐式前缀缓存折扣，同时防止复盘记忆演变为“看图说话”的回音室。 | • **字节级一致的 `systemInstruction`**：全部 7 个盲审调用共享同一无损卷宗前缀，自动激活 Gemini 2.5/3/4 **隐式前缀缓存**（命中部分按标准输入单价 `10%` 计费）。<br>• **可证伪之无方向盲区核查清单**：周末开卷复盘按 30/60 日 TTL 半衰期与实盘表现反向考核旧记忆（`VALIDATED` 续期、`FALSIFIED`/`EXPIRED` 自动淘汰停用），将单周观察（`OBSERVATION`）隔离休眠，仅将结构性《无方向防漏查清单》（`STRUCTURAL`）注入裁判席。 |

#### 1. 多空辩论之科学性辨析：破除「伪对称戏剧」，行「正交检索与原编号证伪」

倘若仅令两个大模型简单扮演多头与空头对吵两轮（朴素多智能体角色扮演），非但难以求真，反而极易堕入伪科学之窠臼。结合前沿多智能体辩论实证研究与买方投委会决策实践，本系统针对朴素辩论的三大固有陷阱施以结构性矫治：

| 朴素多空辩论之固有陷阱 | 在证券投研中的失真机理 | 本系统的结构性矫治规程 |
| :--- | :--- | :--- |
| **一、强行对等谬误**<br>*(False Balance)* | 真实市场鲜有五五对等：破位恶化之标的往往系「九分利空对一分利多」。若强迫弱势方硬凑四条论据，大模型必以华丽修辞将边角料注水放大，最终诱使裁判和稀泥，令结论大面积坍缩为平庸的「震荡磨人」。 | • **非对称认怂机制**：首轮明确要求在基本面或资金面单边孱弱时诚实调低 `stance_strength` 与 `confidence`，并强制自曝 `weak_link`；二轮专设 `concessions`（诚实让步字段），被审计证伪处必须坦承退让而非死辩到底。 |
| **二、修辞杀伤力混淆基准概率**<br>*(Rhetoric vs. Base Rate)* | 辩论场上空方天然占尽修辞便宜（如高呼“商誉高企恐暴雷”听似极度审慎，实则距年报窗口尚远，下周 5 日内触发定价之基准概率不足 3%），易令“听似骇人的慢变量”淹没“下周即刻定价的快变量”。 | • **严格时间窗与边际触发器锚定**：全流程紧扣 `remaining_trading_days` 剩余交易日历、$\sqrt{t/5}$ 客观波幅带与目标周 `key_watch_dates`，强制区分「长期静态背景板」与「下周 5 日内具催化触发器的边际定价变量」。 |
| **三、自回归路径依赖与同源回声**<br>*(Commitment Bias vs. Echo)* | 单模型自回归生成极易受首段定调绑架（在 A 股超 90% 卖方唱多语料诱导下尤甚，一旦开篇写利多，后续注意力便自动向维护首段倾斜）；反之，若无外部硬核验，同源权重左右互搏亦无法凭空产生真知。 | • **正交高召回扫描 + 原编号证伪筛查**：首轮背靠背隔离之科学本质并非“演戏吵架”，而是以两束正交探照灯对 45 源卷宗做**无遗漏高召回扫描**；真理并非“吵”出，而是经 `<1ms` Python 编号/除权对账与零立场 `dispute_fact_check` **逐编号证伪筛出**。 |

> **科学认知边界**：在金融计量学中，单周（5 个交易日）处于高频盘口微观动量与季度基本面兑现之间的高噪音夹层，长期方向胜率存在客观统计上限。本系统之科学定位并非“预测下周必涨代码的算命圣杯”，而是**通过前置反方压力测试、锁死量化证伪红线与执行 `T+1` 禁买护栏，实现「看错少亏、看对拿住」的非对称风控决策脚手架**。

#### 2. 释放前沿大模型推理上限与消弭「脚手架技术债（Harness Debt）」

所谓 **「脚手架技术债（Harness Debt）」**，系指早期大模型能力孱弱时，工程端不得不搭建繁复的「认知拐杖」——诸如前置小模型有损摘要、僵化行业关键词模板、微操式思维链拆解与形式主义固定工具循环；当底层模型跃迁至新一代前沿推理模型（如 `gemini-4-carbon`）后，昔日的拐杖反而沦为**蒙蔽模型视野、锁死推理上限的负资产**。本系统在架构演进中刻意剥离一切认知拐杖，仅保留随模型进化持续增值的客观环境边界：

| 传统 Agent 常见「认知拐杖」<br>*(已规避之 Harness Debt)* | 为何会限制顶级大模型能力 | 本系统的「无债化」设计<br>*(随模型升级持续增值)* |
| :--- | :--- | :--- |
| **前置弱模型串行摘要**<br>*(如 `fact_sheet` 预压缩)* | 旗舰模型的视野上限被前置小模型彻底锁死——诸如「合同负债高增但经营现金流背离」「研报目标价系除权前旧价」等跨表微细破绽在摘要阶段即被抹平，且徒增串行等待。 | **45 源 100% 无损原文直喂**：彻底消融前置 LLM 摘要环节。前沿推理模型在同一字节级共享 `systemInstruction` 下直接审阅全量结构化总表、公告与 2,000 字完整调研问答实录，自由捕捉跨表非线性关联并吃满前缀缓存。 |
| **僵化搜索词模板与后置关键词/媒体白名单裁剪** | 死板关键词过滤会误杀未点名本股但直接决定定价的海外海事/供应链/大宗核查（如 UKMTO 通报、海外龙头指引），而静态媒体域名表又会把未收录的部委/政采官网误贴上“一般网媒”标签。 | **自主定题检索 + 整数下标无损策展 + 真实域名透传**：检索模型自由锁定 1~2 个行业定价变量，二轮追证 100% 保持裁判原问句不强塞股名；`curate_unstructured_dossier` 结合主营与 `custom_focus` 仅输出保留下标（0 改写）；全链路透传 `(来源, 域名, URL)` 并按同域名多 chunk 轮转回填，由主模型自主裁量权威度。 |
| **正则扫风险词与盲目文本 n-gram 去重** | 否定词打补丁的硬风险正则会把“质押比例 0.0%（风险可控）”误报为风险红灯；纯文本 4-gram 重合度去重则会把同句式但数字已变的新披露（如最新股东户数大降）误判为旧闻重复稿删掉。 | **「物理与算术归 Python，语义归大模型」**：彻底删除硬风险/日历迷信正则补丁；Python 仅执行算术不变量保护（如两条快讯的核心阿拉伯数字集合不同则绝不合并），风险轻重与记忆层级（`STRUCTURAL` / `OBSERVATION`）100% 交由旗舰模型语义裁断。 |
| **一刀切阉割思考预算或写死因子权重** | 在提示词中强行规定机械评分权重或全局压低思考 Token，会剥夺推理模型在复杂多空矛盾中做多跳因果权衡的能力。 | **核心思辨全开原生深度思考（Uncapped Thinking）**：在立论、一审、中立事实审计、二轮交锋、终审及周末归因等全部核心推理节点完全放开模型原生 `thoughtsTokenCount`，仅在下标策展（`512`）、终审后机械持仓映射与盘中快检（`1024`）做精准低延迟限流。 |
| **靠提示词叮嘱模型自检算术与交收制度** | 消耗宝贵推理注意力去心算开根号、核对证据编号存在性或盘算 `T+1` 可卖股数，既浪费智力又易出错。 | **严守「推理自由」与「物理真值」边界**：Python 绝不微操模型如何权衡商业逻辑，只负责托底外部客观物理法则（$\sqrt{t/5}$ 算术、`[ID]` 真伪、除权标注、`T+1` 交收铁律与周末实盘反向证伪）——模型越强，推理越深，脚手架越稳。 |

---

### 二、推演、周检、复盘全周期规程详解

系统以 **「一票 · 一自然周 · 一本卷宗（`v1 → v2 → v3…`）」** 组织全周期投研记录，所有推演窗口严格锚定于周五 `15:00` 收盘。

#### 1. 自然周两轮对抗推演流程（`推演` · `src/debate/engine.py`）

于周五 `15:00` 收盘后、周末或周一 `09:30` 开盘前发起时，自动推演下周一至周五完整 5 个交易日（$t = 5$）；于周中（周一 `15:00` 至周五 `14:59`）发起时，自动推算截至本周五的剩余 `1..4` 个交易日，并以 $\sqrt{t/5}$ 折算周内合理波动走廊。

| 步序 | 阶段标识 | 执行模块 | 上下文可见域 | 确定性处理与投研职责 |
| :---: | :--- | :--- | :--- | :--- |
| **1** | `data_fetch` | `market_intel.py` / `kline.py` | 33 项个股源 + 12 项全市场源（国内直连 `trust_env=False`） | 并发采集全部 45 项官方免费一手数据；内建 7 模块 `push2` 容灾、3 级前复权 K 线兜底、F10 合同负债补齐、分红除权前历史价格自动标注及原始资讯/电报无损候选提取。 |
| **2** | `bocha_search` & `dossier_curation` | `GeminiSearchClient` → `curate_unstructured_dossier` | 股票代码名称 + 45 源已知公告 + `[N]/[W]/[G]` 原始候选 | 启动 3 路并行 Google Search 深挖（公司催化/互动易、反共识暗雷、行业与海外产业链），通过简短自然语言前置 + ```` ```json ```` 规约完整保留 `groundingChunks` 并支持同域名多条独立事实 URL 轮转回填；随后由轻量模型结合主营与 `custom_focus` 仅按整数下标去重精选 `[N/W/G1..Gn]`（0 原文改写）。 |
| **3** | `fact_sheet` | `verifiers.py` / `prompts.py` | 45 源完整数据包 + `[G1]~[Gn]` | `0ms`、`0 Token` 纯 Python 算术审计：计算 $\sqrt{t/5}$ ATR 与 `P10/P50/P90` 历史分位带，执行除权折算与 `>2.4x` 极端价格跨度扫描，封装跨 7 阶段字节完全一致的共享无损卷宗前缀。 |
| **4** | `round1_research` | `bull_r1` ‖ `bear_r1` → `verifiers.py` | **仅**共享无损卷宗前缀 *(屏蔽对手、持仓成本与历史记忆)* | 多空背靠背并行独立举证（各提炼 `3~5` 条带 `[ID]`/URL 引证的核心论据并坦承自身 `weak_link`）；随即由 Python 在 `<1ms` 内执行编号存在性、无编号自由引用与除权口径对账。 |
| **5** | `judge_r1` | `judge_r1` | 共享卷宗 + 多空一轮报告 + Python 对账单 + 裁判防漏查清单 | **严禁提前站队定性涨跌**：核对原编号正文防止误杀真数据，提炼双方共识硬事实与核心争议焦点，分别向多空下发二轮必答质证问题，并按需开具 `0~3` 条外部盲区检索词（无盲区则输出 `[]`）。 |
| **6** | `bocha_followup` & `fact_check` | `GeminiSearchClient` → `dispute_fact_check` | 核心争议焦点 + 原始编号全文 + 按需二轮追证结果 | 若一审 `followup_queries` 为空则 `0` 次调用直接跳过外搜；若有盲区则 100% 保持裁判原问句（不强塞中文股名以免污染国际海事/宏观查证）1 问 1 路并行追证并透传真实域名。随后由零立场【中立争议事实审计核查员】逐条核对原编号数值、单位数量级与因果是否被曲解。 |
| **7** | `round2_debate` & `judge_r2` | `bull_r2` ‖ `bear_r2` → `judge_r2` → `verifiers.py` | 对手一轮全文 + 裁判质证单 + 中立事实审计报告 + 二轮对账单 | 多空首次交叉审视对方论点，正面回答必答题、拆解对方核心假设并对被证伪处诚实让步；经二轮引证对账后由终审裁判盲测落槌，并经 `enforce_verdict_guardrails` 校验价位与区间自洽性。 |
| **8** | `position_advice` | `position_advice` (`thinking_budget=1024`) | 已锁定的终审客观裁决 + SQLite `trades` 真实持仓快照 | 在绝不篡改客观行情结论的前提下，结合真实持股数、4 位小数均价与板块手数规则，生成突破压力、跌破支撑、区间震荡及风控底线四情景执行细则。 |

#### 2. 周中轻量纪律快检与深度修正（`周中快检 / 更新推演` · `src/tracking/midweek.py`）

用于在周内交易时段或收盘后快速核验原推演走廊与证伪条件是否被触发，同时严守 A 股 `T+1` 交收铁律与盲测隔离边界：

| 环节 | 执行机制 | 硬风控护栏与行为准则 |
| :--- | :--- | :--- |
| **1. 增量盘面与快讯拉取** | 并发获取腾讯实时盘口、最新交易所公告、个股资讯、最新财联社电报及 Google Search 实时联网求证（保留原文溯源链接）。 | 自动核算较推演基准价的累计偏离 `pct_since_pred`，确定性识别是否跌破预设支撑位、突破压力位或出现单日 `±5%` 剧烈异动。 |
| **2. 本地账本 `T+1` 交收重放** | `compute_t1_position_snapshot` 按交易日期重放 `INIT / BUY / SELL / DIVIDEND / BONUS` 全部流水。 | 精确拆分当前总持仓为今日可卖股数 `sellable_shares` 与今日新买入锁定的 `t1_locked_shares`。 |
| **3. 客观摘要与个人仓位物理分离** | 由轻量模型（默认 `gemini-4-neon` 或 `deepseek-chat`）对照原推演 `position_advice` 预案分支做纪律巡检。 | 主摘要 `summary` 严禁写入用户持股数或成本价，确保盘面偏差评估纯粹客观；个人仓位执行建议仅允许写入 `action_detail`。 |
| **4. 七档纪律动作确定性状态机** | `_build_disciplined_action_guide` 将输出规整为 7 类标准动作码：`HOLD_WAIT`、`EMPTY_WAIT`、`WATCH_BUY`、`PARTIAL_TAKE_PROFIT`、`DEFENSIVE_TRIM`、`T1_LOCKED_HOLD`、`PAUSE_AND_REVISE`。 | • 凡遇 `BLACK_SWAN`、触发 `recommend_revision` 或原评级为 `关灯预警 / 关灯吃面` 时，代码层**强制拦截一切 `WATCH_BUY`（禁买护栏）**；<br>• 空仓（`shares == 0`）强制拦截卖出/减仓码；持有仓位但受 `T+1` 锁定（`sellable_shares == 0`）时，当日卖出建议自动转为 `T1_LOCKED_HOLD`。 |
| **5. 同周版本栈演进（`v2+`）** | 若盘中突发重大基本面变故，可通过「更新推演」或「深度修正」在同一自然周卷宗下生成 `v2 / v3`。 | 完整保留周初 `v1` 原判不被覆盖，供周末复盘逐版对照「初判胜率 vs 改判净增益」。 |

#### 3. 周末开卷实证复盘与记忆自我净化（`周末复盘` · `src/tracking/review.py`）

严格受周五 `15:00` 收盘门禁（`ensure_natural_week_closed`）保护——未收盘前点击将在卡片内温和提示「尚未收盘」，收盘后对本周 `v1 → v2 → …` 全版本链执行**单次统一开卷复盘**（右上角支持切换 `对比 | v1 | v2…` 视角）：

| 复盘维度 | Python 确定性量化核算 | 复盘教练（`weekly_review`）开卷归因与净化 |
| :--- | :--- | :--- |
| **1. 自然周边界与盘中锚点对齐** | 严格以目标自然周周五 `until_date` 截断周 K 线（杜绝长假后跨周 K 线渗入）；盘中（`09:30–15:00`）生成的版本自动取当时实时快照价为基准，盘后/周末版本取前一收盘价为基准；各版本按自身剩余窗口独立计分。 | 同时核算 **`v1` 初判命中率** 与 **终审版执行命中率**，客观评定周中改判属于 `纠偏有效`、`改判带偏`、`维持命中` 抑或 `未能挽回`。 |
| **2. 对标指数超额 Alpha 与自适应 ATR 阈值** | 按板块自动匹配基准指数（`688* → 科创50`、`300/301* → 创业板指`、`60* → 上证指数`、`00* → 深证成指`），核算同期超额收益 `alpha_pct`，并按个股自身 $\text{ATR}_{14}\sqrt{t/5}$ 动态标定方向与震荡容差带。 | 结合周内补抓的真实公告与催化事实（`collect_intraweek_facts`），剥离本周涨跌究竟源于 **大盘/板块系统性 Beta**、**周内突发新事件** 还是 **周初多空逻辑兑现**，严禁无视周内新公告强套周初旧论点。 |
| **3. 周内路径与预案可交易性（`path_audit`）** | 按逐日 `OHLC` 高低点先后顺序核验支撑/压力位触达路径，精准识别 `STOPPED_OUT_WHIPSAW`（周中先破支撑打止损、周五又拉回命中）、`TARGET_REACHED` 或 `BROKEN_DOWN`。 | 检视原预案支撑位是否设在正常日内 ATR 噪音带内导致被洗盘扫损，或冲高触及压力位时是否提供了从容兑现窗口。 |
| **4. 历史记忆反向证伪与去方向化沉淀** | 启动时自动休眠超 `30/60` 日半衰期而未获再验证的旧记忆（`expire_stale_memories_in_conn`）；将 `OBSERVATION` 单周观察默认休眠隔离（`active = 0`）；单股激活上限 `6` 条、全局 `5` 条自动滚动归档，并对周内快讯做数字敏感去重（不同数字披露绝不误合）。 | • **反向淘汰审计（`memory_audits`）**：逐条考核已激活旧记忆在本周实盘的表现——再次应验标 `VALIDATED`（验证次数 `+1` 并续期 60 日），被实盘证伪标 `FALSIFIED` 或窗口期满标 `EXPIRED`（**立即自动停用淘汰**）；<br>• **盲区核查项提炼（`lessons`：`0~2` 条，宁缺毋滥）**：仅允许沉淀无方向性的《防漏查指标清单 / 止损带宽校准》，且**仅注入后续裁判席防漏查，绝不进入首轮多空事实池**。 |

---

### 三、十角色提示词体系与在线热修改机制

系统内全部 AI 角色提示词统一注册于 [src/prompts_registry.py](src/prompts_registry.py) 与 [src/debate/prompts.py](src/debate/prompts.py)，采用 **「可编辑角色指令层 + 锁定结构契约层」** 双层设计：
- 点击界面右上角 **`ⓘ`（架构说明与提示词配置）** 图标，即可在线审阅、修改任意角色的指令并持久化至本地 SQLite（支持单项恢复默认或全部恢复默认，方便开源用户按自身交易体系调校）；
- Python 底层自动拼接 45 源无损卷宗前缀与末尾 JSON 输出契约，确保自定义提示词不会破坏前缀缓存命中率与前端结构化渲染。

| 序号 | 角色标识 (`key`) | 所属环节 | 默认模型槽位 | 上下文可见域与隔离边界 | 核心职责纪律与锁定输出字段 |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **0** | `_GEMINI_SEARCH_SYSTEM` *(内置检索员)* | 联网补盲 | `gemini-4-neon` (`google_search`) | 标的代码名称 + 45 源已知公告与疑点摘要 | **原生溯源增量检索**：通过简短自然语言核实前置 + ```` ```json ```` 代码块保留 Google `groundingChunks` 并按同域名多 chunk 轮转回填；自主锁定 1~2 个核心定价变量检索交易所互动平台、权威财经与海外产业链 → `items[{title, date, site, domain, snippet, url, bucket}]`。 |
| **1** | `bull_r1` | 立论 | `gemini-4-carbon` | **仅** 45 源与 `[G#]` 共享无损前缀 *(盲测：屏蔽空方、持仓、记忆)* | **多方首轮独立立论**：提炼 `3~5` 条附带精确 `[ID]`/URL 引证的看多因果论据；严禁拿除权前未复权旧价充当上涨空间；基本面/资金面孱弱时须诚实调低信心分，并坦承自身 `weak_link` → `{stance_strength, core_thesis, points, weak_link, search_highlights}`。 |
| **2** | `bear_r1` | 立论 | `gemini-4-carbon` | **仅** 45 源与 `[G#]` 共享无损前缀 *(盲测：屏蔽多方、持仓、记忆)* | **空方首轮反共识风控**：跳出卖方唱多惯性，重点排查技术超买、主力与散户小单背离、应收/商誉/现金流隐患、EPS 下修、解禁减持质押及期指贴水，坦承最易踏空环节 → `{stance_strength, core_thesis, points, weak_link, search_highlights}`。 |
| **3** | `judge_r1` | 一审 | `gemini-4-carbon` | 共享前缀 + 多空一轮报告 + Python 编号对账单 + 无方向防漏查清单 | **一审分歧凝练与质证**：**严禁提前给出涨跌定性**；质疑数据前须核对原编号正文以防误杀真数据；提炼 `consensus_facts` 与 `key_disputes`，向多空分别下发必答质证问题，并按需开具 `0~3` 条外部核查词 `followup_queries`（已覆盖则填 `[]`）。 |
| **4** | `dispute_fact_check` | 一审 | `gemini-4-carbon` | 共享前缀 + 一审争议焦点 + 多空主张 + 二轮追证结果 | **中立争议事实审计**：零立场、不预测涨跌；逐条对照无损总表与公告调研原文复核原编号内数字、单位数量级与除权口径是否被曲解或说反，无法查证处如实记入 `unverified_gaps` → `{overall_verification, dispute_verifications}`。 |
| **5** | `bull_r2` | 辩论 | `gemini-4-carbon` | 共享前缀 + 空方一轮全文 + 裁判质证单 + 中立审计结论 + 追证材料 | **多方二轮交叉反驳**：首次直面空方论点；逐条正面回答裁判必答题（禁抄一轮旧文），精准拆解空方最具杀伤力的 `2~3` 条风险假设，对被审计证伪处诚实记入 `concessions` → `{rebuttals, answers_to_judge, concessions, updated_confidence, closing_statement}`。 |
| **6** | `bear_r2` | 辩论 | `gemini-4-carbon` | 共享前缀 + 多方一轮全文 + 裁判质证单 + 中立审计结论 + 追证材料 | **空方二轮交叉反驳**：首次直面多方论点；逐条回应裁判质证，精准刺破多方 `2~3` 条乐观假设（预期透支、量能匮乏、周期错配或除权瑕疵），对已解除之风险诚实让步 → `{rebuttals, answers_to_judge, concessions, updated_confidence, closing_statement}`。 |
| **7** | `judge_r2` | 终审 | `gemini-4-carbon` | 两轮完整交锋记录 + 一二轮对账单 + $\sqrt{t/5}$ 波幅带 + 防漏查清单 *(屏蔽持仓)* | **终审盲测落槌**：严禁模棱两可话术；对照环境层客观波幅带锁定五档 `lights_rating`（`吃大肉 / 小吃一口 / 震荡磨人 / 关灯预警 / 关灯吃面`）、方向、预期涨跌区间、支撑位、压力位、`3` 条量化 `invalidation_triggers`、`verdict_points` 及严格落在目标周内的 `key_watch_dates`。 |
| **8** | `position_advice` | 结论 | `gemini-4-carbon` (`thinking_budget=1024`) | 已锁定的终审客观裁决 + 真实持股、均价与浮盈亏快照 | **解耦持仓应对预案**：绝不因迎合个人成本而篡改客观行情评级；按 `一句话干脆动作结论（18字内）：量化触发条件与仓位细则` 格式输出突破、破位、震荡及风控底线四情景预案。 |
| **9** | `midweek_check` | 快检 | `gemini-4-neon` *(或 DeepSeek)* | 原推演结论与预案 + 实时盘口/新增公告/快讯 + `T+1` 可卖股数快照 | **周中轻量纪律巡检**：`summary` 仅客观陈述盘面与原推演偏差（严禁泄露个人持仓成本）；结合 `T+1` 可卖股数对照原预案分支输出 7 档纪律动作码与 `action_detail`。 |
| **10** | `weekly_review` | 复盘 | `gemini-4-carbon` | `v1..vN` 全轨迹 + 真实逐日 K 线 + Alpha + ATR/路径核验 + 周内公告 + 激活旧记忆 | **周末开卷归因与记忆净化**：剥离大盘 Beta、周内突发事件与周初逻辑兑现；结合 `path_audit` 复盘盘中洗盘打止损风险；通过 `memory_audits` 证伪淘汰失效旧记忆，并按宁缺毋滥原则提炼 `0~2` 条无方向防漏查项（`lessons`）。 |

---

### 四、四十五项官方一手数据源与编号体系全表

全部 45 项数据源（33 项个股专属信源 + 12 项全市场共享信源）均直连公开免费金融接口（国内请求强制 `trust_env=False` 旁路代理，与 Gemini 代理物理隔离）或由本地确定性量化算法生成；12 项全市场数据共享本地 SQLite 10 分钟缓存（`data_cache`）。

#### 1. 证据编号前缀规范

| 编号前缀 | 证据域 | 数据来源 | 引证与环境层核验规则 |
| :---: | :--- | :--- | :--- |
| `[Q#]` | 实时盘口与估值快照 | 腾讯行情 Level-1 批量接口 | 最新价、换手率、成交额、`PE(TTM)`、`PB`、总市值与流通市值 |
| `[T#]` | 技术指标、筹码与周线分位 | 基于 260 日前复权 K 线本地核算 | `MA/MACD/RSI/KDJ/BOLL/ATR`、CYQ 90% 筹码区间、52 周 `P10/P50/P90` |
| `[F#]` | 基本面、历史估值分位与预期 | 东方财富数据中心 / F10 | 多期财报、500 日估值分位、同行相对强弱、EPS 修正动量、研报与调研问答原文 |
| `[R#]` | 资产负债排雷与治理风险 | 东方财富数据中心 / F10 | 应收/商誉/合同负债同比、90 天解禁、股权质押、高管与 5%+ 股东增减持、财报预约日 |
| `[C#]` | 微观资金流、股东与衍生品 | 东方财富 / 新浪财经自动容灾 | 5/10 日逐日主力与小单背离、个股两融、股东户数、十大流通与机构、龙虎榜席位、大宗、可转债 |
| `[A#]` / `[N#]` / `[W#]` | 公告、精选资讯与电报 | 东方财富公告 / 资讯 / 财联社 | 交易所结构化分类公告，以及经轻量模型整数下标无损精选后的个股资讯与财联社电报原文 |
| `[M#]` | 全市场流动性、情绪与宏观 | 腾讯 / 新浪 / 东财 / 财联社多源容灾 | 全球指数、A50/汇率、两市量能广度、涨停情绪与昨涨停溢价、~496 行业资金流、期指基差、宏观利差 |
| `[G#]` | 外部联网增量情报 | `GeminiSearchClient` *(或博查/Tavily/Serper)* | 显式附带 `(来源:site, 域名:domain, URL)` 真实溯源信息，由主推理模型自主衡量证据公信力 |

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
| 14 | `em_peer_compare` | `[F]` | 东财 F10 同行估值与相对大盘表现 | 行业中值与均值 `PE/PB/PS/PEG`、核心可比公司估值，以及近 `1月 / 3月 / 6月` 相对沪深 300 超额收益。 |
| 15 | `em_org_consensus` | `[F]` | 东财机构评级统计与调研汇总 | 覆盖机构家数（买入/增持/中性分布）、多年期一致预测 `EPS` 及近期机构调研批次与家数。 |
| 16 | `em_profit_revision` | `[F]` | 东财 F10 卖方盈利预测月度修正追踪 | 一致预期 `EPS` 较上月上调/下调动量（`%`），以及未来三年预测营收、净利与 `ROE`。 |
| 17 | `em_broker_reports` | `[F]` | 东财个股研报中心 | 去重后最新卖方研报标题、机构评级、目标价（含除权前旧价校验标注）与核心逻辑摘要。 |
| 18 | `em_survey_qa` | `[F]` | 东财 `RPT_ORG_SURVEY` 投资者关系活动记录表 | 按完整问答块语义切分的管理层调研问答原文（保留最多 `2,000` 字一手实录，绝不半句腰斩）。 |
| 19 | `em_fund_flow` | `[C]` | 东财 `fflow/daykline` → 新浪 `MoneyFlow` 自动容灾 | 近 5 日、10 日累计主力净流入及近 5 日逐日主力、超大单与散户小单背离明细。 |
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

除桌面与私有 Web 工作台外，本仓库在 `pico-xr/`（包名 `com.aenua.lightsout.xr`）中完整构建了面向 **PICO OS 6（Spatial SDK `6.3.4`，基于 PICO Space Pro 真机 90Hz 双目 VST 共享空间实证调校）** 的原生多窗口空间计算客户端。系统通过 **Chaquopy（Python 3.12）**（[src/xr_bridge.py](src/xr_bridge.py)）将根目录下的 45 源金融采集、`T+1` 账本与两轮盲测辩论内核 **100% 零分叉原样嵌入 Android `arm64-v8a` APK**，在真实物理房间中展开支持 **`1 ↔ 2 ↔ 5` 块行情看板内弧环绕分合、`0 ↔ 12` 只股票同屏纵向自适应扩容、40cm 触手可及的近场推演扑克牌、以及 45 源 `WorldAnchor` 空间持久化组件** 的全息投研座舱。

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

#### 3. 开源贡献：`pico-xr/skills/` 五大 PICO OS 6 空间窗口专项 Skill 手册

为帮助后来的 PICO OS 6 开发者及其 AI 编程助手（Antigravity、Claude Code、Cursor、Codex 等）系统掌握空间合成器底层规律、免于重踩跨进程异步与 3D 深度缓冲之坑，我们将整套硬件取证与修复体系拆解沉淀为 `pico-xr/skills/` 下的 **5 个独立开源 Skill**（总纲入口见 [pico-xr/SKILL.md](pico-xr/SKILL.md)）：

| 序号 | Skill 专项文档 | 核心收录内容与复用场景 |
| :---: | :--- | :--- |
| **1** | **[pico-os6-rendering-pipeline](pico-xr/skills/pico-os6-rendering-pipeline/SKILL.md)** | PICO OS 6 双层异步渲染流水线总纲（每窗独立 `Dialog / BufferQueue` + 进程全局唯一 `RenderThread` → `SPR` 3D 硬质塑料画框 → VST 叠加）与五大底层合成器怪癖详解。 |
| **2** | **[pico-multi-board-split-merge](pico-xr/skills/pico-multi-board-split-merge/SKILL.md)** | 常驻不可变宽休眠池、`±250.dp` 边缘对接几何、翼内 2D Skia `SRC_OVER` 100% 实心分合、`10～14` 帧跨进程托底时间轴、独立悬浮顶栏与外切内弧环绕算法。 |
| **3** | **[pico-stunt-double-vertical-resize](pico-xr/skills/pico-stunt-double-vertical-resize/SKILL.md)** | `0..2` 股 `820.dp` 等高设计、`onSizeChanged` + 7 帧离屏替身乒乓扩容、跨壳共享 `BoardModeChoreographer`、空闲期归位 `CaptionBar` 及异高双翼“高翼在前”铁律。 |
| **4** | **[pico-compose-90fps-gpu-caching](pico-xr/skills/pico-compose-90fps-gpu-caching/SKILL.md)** | Kotlin 2.0 `key(...)` 条件内联 Lambda 槽位崩溃字节码剖析、Draw 阶段 `Outline.Rounded` 动态圆角裁剪、恒定边界 `CompositingStrategy.Offscreen` `VkImage` 预烘焙与刚体平移零重绘优化。 |
| **5** | **[pico-compositor-forensics-playbook](pico-xr/skills/pico-compositor-forensics-playbook/SKILL.md)** | 真机 `adb logcat` 合成器指标判读字典（`PXR-HWUI`、`SPR-Page`、`WorldSpaceNative`、`SPR-ClientJankMetrics`、`PxrMetric`）与 `pico-cli capture screenshot` VST 实景慢动作像素取证工作流。 |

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

首次启动后点击右上角「⚙（模型和费用）」填写 API Key（保存时自动连通性校验）。默认统一 Gemini 架构仅需一枚 Gemini API Key 即可驱动全链路（`gemini-4-carbon` 负责两轮盲测辩论、中立争议审计、终审与周末复盘；`gemini-4-neon` 负责 Google 降噪外搜与周中 `T+1` 纪律快检），同时兼容 `DeepSeek`、`博查`、`Tavily`、`Serper` 及各类 OpenAI 兼容接口。

### 开源许可与免责声明

- **许可协议**：本项目采用 **[Apache-2.0 + Commons Clause 商业限制附加条款](LICENSE)** 授权。个人自用（含自备 API Key 本地运行）、学习研究与非营利修改分享完全免费；未经著作权人（`Aenua`）事先书面授权，严禁将本软件或其衍生作品用于商业售卖、付费安装包分发、商业算力充值托管或捆绑付费社群/课程变现。

> 本项目仅作个人交易逻辑留档、官方一手数据分析与多智能体对抗研究之用，不构成任何证券投资建议或收益承诺。市场有风险，决策须审慎，投资者应独立判断并自担全部风险。
