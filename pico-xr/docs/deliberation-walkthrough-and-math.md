# Whitebox Deliberation Walkthrough & Quantitative Actuarial Specification / 推演全链路白盒拆解与定量精算白皮书

`is-ashare-lights-out-nextweek` · **`StressTest-Bayesian-V3.2 Zero-Harness-Debt`**

[English](#english) | [中文](#中文) | [7-Stage Relay & Isolation](#en-relay) | [七步盲室接力全流程](#zh-relay) | [7 Whitebox Formulas & Live Audit (`601975`)](#en-math) | [七大精算公式与实盘逐位验算 (`601975`)](#zh-math) | [Back to `README.md`](../README.md)

---

<a id="english"></a>

## English

This specification provides a transparent, end-to-end **whitebox walkthrough** of how a single A-share security travels from raw primary filings and market microstructure feeds to a locked **Bayesian 3-Regime Scenario Tree**, **Piecewise-Triangular Omega Payoff Ratio**, and **Decoupled `T+1` Execution Playbook**.

It serves two complementary purposes:
1. **Rapid Mental-Model Recovery**: Understand the exact sequence of cognitive hops, information barriers, and anti-bias safeguards in five minutes when revisiting the repository on a new workstation.
2. **Auditable Quantitative Rigor**: Expose every deterministic Python equation in [`src/data/indicators.py`](../../src/data/indicators.py), [`src/debate/verifiers.py`](../../src/debate/verifiers.py), and [`src/tracking/review.py`](../../src/tracking/review.py)—accompanied by a **calculator-verifiable live worked example** on **CMES Nanjing Tanker (`601975` 招商南油)**.

---

### I. Core Epistemic Principle: Why Stateless Blind Rooms + Zero LLM Mental Math?

Conventional "AI stock analysis" fails because asking a single LLM session to simultaneously gather news, argue bull/bear cases, grade its own arguments, and advise on user holdings introduces four fatal distortions:
- **Rubric Back-Solving**: If the reasoning node already knows the downstream payoff thresholds or the user's entry cost, it unconsciously reverse-engineers numbers to cross rating cutoffs or comfort an underwater position.
- **Sell-Side Search Bias**: Standard financial queries return overwhelmingly promotional news, burying freight/product price drops, ETF redemptions, or governance red flags.
- **Mental-Math Hallucination**: Allowing an LLM to eyeball volatility scaling, multi-branch expected returns, or asymmetry ratios produces internally inconsistent numbers.
- **Unverified Citation Fabrication**: Summarizing external news without set-membership ID checks invites subtle date, ex-rights price, or source hallucinations.

`StressTest-Bayesian-V3.2` eliminates all four failure modes through **strict stateless role isolation** paired with a **`<1ms` deterministic Python actuarial harness**:

| Responsibility Domain | Assigned Exclusively To | Strictly Forbidden From |
| :--- | :--- | :--- |
| **Causal Synthesis, Accounting Penetration & Pre-Mortem Falsification** | Stateless Frontier LLMs (`Gemini 4 Carbon` / `ChatGPT Astra 3` / `Claude Opus 4.7`) operating inside isolated prompt boundaries | Performing volatility scaling, base-rate counting, survival arithmetic, expected-value integration, or seeing personal holdings during Steps 0–5 |
| **Arithmetic, Empirical Priors, Citation Set-Membership, Payoff Integration & Rating Guardrails** | `<1ms` Pure-Python Deterministic Verifiers (`indicators.py`, `verifiers.py`, `portfolio.py`, `review.py`) | Hard-coding brittle keyword superstitions, rewriting primary source prose, or overriding causal analysis without mathematical threshold violation |

```mermaid
flowchart TD
    S0["Step 0: Python Primary Ingestion (45 Feeds)<br/>33 stock + 12 market feeds, CYQ chips, 252d K-lines"] --> S1
    subgraph S1["Step 1: 3 Orthogonal Stateless Web Scouts (Live Search)"]
        R1A["Scout A (Bull): Catalysts & Exchange Q&A"]
        R1B["Scout B (Bear): Anti-Consensus Red Flags"]
        R1C["Scout C (Industry): High-Freq Spot & Global Peers"]
    end
    S1 --> S2["Step 2: Lossless Index-Only Curator (No Web)<br/>Outputs integer indices keep_news / keep_telegraph / keep_web (0 text rewrite)"]
    S2 --> ENV1["Python Deterministic Harness (<1ms)<br/>Temporal [H#] guard + sqrt(t/5) ATR & limit bounds + Detrended HAR Symmetric Prior"]
    ENV1 --> S3["Step 3: Holistic Thesis Architect (Blind to Holdings & Memories)<br/>Cross-table sanity check + 4 weighted falsifiable pillars (P1..P4)"]
    S3 --> ENV2["Python Citation Auditor (<1ms)<br/>Weight normalization (sum=100) + [Q..G#] set-membership check"]
    ENV2 --> S4["Step 4: Uncapped Counterfactual Stress-Tester (SSE + Live Search)<br/>Pre-mortem falsification + domain-matched [V1..Vk] + SURVIVED / WEAKENED / FALSIFIED"]
    S4 --> ENV3["Python Survival & Provenance Engine (<1ms)<br/>Binds [V1..Vk] bare-domain URLs + computes Weighted Pillar Survival %"]
    ENV3 --> S5["Step 5: Bayesian 3-Regime Arbiter (Blind to Holdings)<br/>Updates prior into contiguous BULL / BASE / BEAR tree + S/R levels"]
    S5 --> ENV4["Python Piecewise-Triangular Omega Engine (<1ms)<br/>Matched-boundary prior + P10/P90 tail floor + E[R] & Omega + Rating reconciliation"]
    ENV4 --> S6["Step 6: Decoupled T+1 Position Advisor (Holdings Injected First Time)<br/>Maps locked verdict onto real share count, 4-decimal cost basis & T+1 rules"]
    S6 --> LOOP["Post-Deliberation Closed Loop<br/>Mid-Week Broken-Pillar Circuit Breaker -> Weekend Matched-Boundary Delta-Brier & 3-Gate [H#]"]
```

---

<a id="en-relay"></a>

### II. Step-by-Step Relay: Concrete Behavior Inside Each Isolated Room

Think of the weekly deliberation pipeline as **eight blindfolded specialists working in separate soundproof rooms**, coordinated by a deterministic Python clerk who checks every citation and runs every equation between rooms.

#### Step 0 · Deterministic 45-Source Primary Ingestion (`market_intel.py` · `indicators.py`)
Before any LLM is called, Python concurrently fetches **33 stock-specific feeds** and **12 market-wide liquidity/macro feeds** directly from public primary endpoints (`trust_env=False`):
- Real-time Level-1 quote, 260-day forward-adjusted (`qfq`) daily K-lines, weekly resampled structure, and CYQ turnover-decay chip cost distribution (`[Q#]`, `[T#]`);
- Multi-period income/cash-flow metrics, balance-sheet contract liabilities & inventory leading indicators, 500-day valuation percentiles, live peer performance, broker consensus revisions, and full 2,000-character institutional survey Q&A transcripts (`[F#]`, `[R#]`);
- 3-day/5-day/10-day/20-day strict zero-sum institutional vs. retail order-attribution flow (Cailianpress primary with Eastmoney same-methodology zero-sum failover, step-diff inflection ladder, and 4-tier breakdown), individual stock margin leverage, shareholder count trends, top-10 circulating institutions, block trades, and 90-day unlock/reduction schedules (`[C#]`, `[A#]`);
- Market breadth, limit-up/broken-board emotion, ~496细分 industry rankings, `IF/IH/IC/IM` index futures basis (`升贴水`), treasury yields, and `PMI` (`[M#]`).

#### Step 1 · Three Orthogonal Web Scouts (`GeminiSearchClient.research_stock_round1` · Rooms 1–3)
Standard search engines skew heavily toward bullish PR. To force balanced discovery, Python dispatches **three independent, stateless web-grounded calls** in parallel—each given the already-known official announcements so they never waste quota re-fetching known filings:
1. **Room 1 — Company Catalyst & Exchange Q&A Scout (`bucket='bull'/'shared'`)**: Hunts for incremental order wins, vessel/capacity deliveries, product price hikes, and latest `sseinfo` / `irm.cninfo` board-secretary replies.
2. **Room 2 — Dedicated Anti-Consensus Red-Flag Scout (`bucket='bear'`)**: Explicitly forbidden from returning generic price-drop commentary; follows balance-sheet anomalies to uncover regional oversupply, order cancellations, high-tick capex dilution, governance disputes, or active ETF/institutional exits.
3. **Room 3 — High-Frequency Industry & Global Supply-Chain Scout (`bucket='shared'`)**: Searches domestic ministry releases and English/international maritime, commodity, or global peer guidance (`Scorpio`, `Hafnia`, `Baltic Exchange`, `S&P Global`, etc.) for the 1–2 high-frequency pricing variables governing the sector.

Every returned fact is paired deterministically with its real `groundingChunks` bare source domain and URL.

#### Step 2 · Lossless Integer-Index Curator (`curate_unstructured_dossier` · Room 4)
Room 4 has **zero web access**. It inspects candidate stock news (`[N]`), `24x7` Cailianpress telegraphs (`[W]`), and the merged Round-1 web discoveries (`[G]`), and is permitted to output **only three integer index arrays**:
```json
{"keep_news": [1, 9], "keep_telegraph": [8], "keep_web": [0, 1, 2, 3, ...]}
```
Python slices the original arrays using those indices. **Zero characters of surviving primary text are rewritten or summarized**, eliminating weak-model compression loss while stripping duplicate announcement reposts and listicle noise. Python then applies the temporal leakage guard (`origin_week < target_iso_week`) on historical `[H#]` Empirical Miss cards and seals one **byte-identical shared dossier prefix** (`build_shared_dossier_prefix`) across Steps 3, 4, and 5.

#### Step 3 · Holistic Causal Thesis Architect (`thesis_architect` · Room 5 / UI Node 2)
Room 5 has **zero web access** and is **physically blind to user holdings, cost basis, and historical behavioral rules**. Without a forced bull or bear mask, it cross-examines all 45 feeds + `[G1..Gn]` to produce:
1. **`raw_data_sanity_check`**: Cross-table accounting & timestamp audit (intraday unclosed volume ratio vs. full-day volume, ex-rights dividend adjustments on historical target/block-trade prices, Q3 vs. Q4 seasonal revenue recognition).
2. **`thesis_narrative` & `core_hypothesis`**: Primary directional hypothesis (`UP`, `DOWN`, or `SIDEWAYS`) with embedded `[ID]` citations.
3. **Four Weighted Load-Bearing Pillars (`P1..P4`, $\sum w_i = 100$)**: Crucially, every pillar must declare an explicit, plain-language **`falsifiable_premise`**—stating upfront what concrete data or market behavior would invalidate that pillar.

Immediately on exit, Python normalizes pillar weights to exact integers summing to `100` and runs `audit_stage_citations` in `<1ms` to verify every cited `[ID]` exists in the dossier.

#### Step 4 · Uncapped Counterfactual Stress-Tester (`stress_tester` · Room 6 / UI Node 3)
Room 6 streams uncapped deep reasoning (`thinking_budget = -1` over SSE) **with live web search enabled** (and optionally runs on a heterogeneous flagship model family such as `Claude` auditing `Gemini`). Assuming time has fast-forwarded to Friday `15:00` and Step 3's hypothesis failed, it attacks each pillar across four orthogonal dimensions (**Data & Accounting Caliber**, **Capital & Chip Microstructure**, **Sector & Catalyst Elasticity**, **Horizon & Calendar Window**):
- Executes targeted live web verifications (`web_verifications`). Python's `_build_stress_v_web_items` **only admits a verification into `[V1..Vk]` if its bare domain matches a genuine grounding URL from the live search stream**—ungrounded claims are discarded automatically.
- Stamps every pillar honestly as **`SURVIVED` (`✓ 压测通过`)**, **`WEAKENED` (`⚠ 承压预警`)**, or **`FALSIFIED` (`✗ 压测未过`)**—strictly prohibited from macro double-jeopardy (using one market-wide factor to kill multiple stock pillars) or knee-jerk falsification when data holds up.
- Surfaces up to 3 **`unpriced_tail_risks`**. Python audits all Step-4 citations and computes the exact **Weighted Pillar Survival Rate**.

#### Step 5 · Bayesian 3-Regime & Payoff Arbiter (`regime_arbiter` · Room 7 / UI Node 4)
Room 7 has **zero web access** and remains **100% blind to personal holdings**. Armed with the shared dossier, Step-3 pillars, Step-4 stress findings + `[V1..Vk]`, Weighted Pillar Survival `%`, and Python's **Drift-Free Symmetric Bayesian Base-Rate Prior**, it outputs:
- A **contiguous, non-overlapping (MECE) 3-Regime Scenario Tree** (`BULL_BREAKOUT`, `BASE_REGIME`, `BEAR_BREAKDOWN`) summing to `100%`, each bound to observable intraday **`trigger_condition`** thresholds (exact half-day/full-day turnover in RMB hundreds of millions, price levels, and peer resonance);
- Concrete `support_price`, `resistance_price`, `lights_rating`, and 3 `invalidation_triggers`.

Immediately on exit, Python executes `enforce_verdict_guardrails`, `compute_bayesian_payoff_ledger`, and `reconcile_verdict_with_payoff`—locking the matched-boundary prior deltas, `P10/P90` fat-tail floors, piecewise-triangular expected return $E[R]$, Omega Ratio $\Omega$, and symmetric rating consistency **before** the verdict can touch portfolio data.

#### Step 6 · Decoupled `T+1` Contingency Position Advisor (`position_advice` · Room 8 / UI Node 5)
**Only after the objective market verdict and S/R levels are immutable** does Python query SQLite `trades`, compute the user's exact share count and 4-decimal cost basis (`compute_position`), and pass them into Room 8. Forbidden from altering the rating, probabilities, or S/R levels, Room 8 translates the 3-Regime tree into four actionable, A-share `T+1`-compliant contingency playbooks (`if_breakout_resistance`, `if_break_support`, `if_sideways`, `risk_control_line`).

---

<a id="en-math"></a>

### III. Seven Whitebox Quantitative Mechanisms & Live Worked Audit (`601975` CMES Nanjing Tanker)

Every quantitative figure below is taken verbatim from a real mid-week blind deliberation run on **CMES Nanjing Tanker (`601975` 招商南油)** captured on **Tuesday, Dec 22, 2026 at `10:52` CST** (spot price **`RMB 3.57`**, previous close **`RMB 3.50`**, `45/45` feeds `ok`). You can verify every result on a pocket calculator.

#### 1. Remaining-Day $\sqrt{t/5}$ Volatility Scaling & Cent-Compounded Exchange Price Limits
*Source: [`compute_volatility_calibration`](../../src/debate/verifiers.py#L126-L225) & [`compute_ashare_price_limits`](../../src/debate/verifiers.py#L32-L123)*

When deliberation runs mid-week, `infer_target_week_context` counts the exact remaining trading days $t \in \{1, 2, 3, 4, 5\}$ through Friday `15:00` close. Under additive daily return variance, the 5-day weekly $\text{ATR}_{14}$ natural range scales by $\sqrt{t/5}$:

$$
\text{ATR}_t = \text{round}\!\left(\text{ATR}_{\text{week}} \times \sqrt{\frac{t}{5}},\; 2\right), \qquad \text{Band}_t = \left[P_0\left(1 - \frac{\text{ATR}_t}{100}\right),\; P_0\left(1 + \frac{\text{ATR}_t}{100}\right)\right]
$$

Simultaneously, Python compounds exact cent-rounded A-share daily price limits ($r_{\text{lim}} \in \{5\%, 10\%, 20\%, 30\%\}$ by board; during an active intraday session, Day 1 is anchored on `prev_close` $P_{\text{prev}}$ and subsequent $t - 1$ days compound sequentially):

$$
P_{\max}^{(1)} = \text{round}(P_{\text{prev}}(1 + r_{\text{lim}}), 2), \qquad P_{\max}^{(k)} = \text{round}(P_{\max}^{(k-1)}(1 + r_{\text{lim}}), 2) \quad (k = 2 \dots t)
$$

- **Live Audit on `601975` (`2026-12-22 10:52` CST)**:
  - Remaining trading days Tue–Fri: $t = 4 \implies \sqrt{4/5} = 0.8944$.
  - 5-day weekly ATR estimate $= 6.95\% \implies \text{ATR}_4 = 6.95\% \times 0.8944 = \mathbf{\pm 6.22\%}$.
  - Applied to spot `RMB 3.57`: $3.57 \times (1 \mp 0.0622) \implies \mathbf{[\text{RMB } 3.35,\; \text{RMB } 3.79]}$.
  - Main Board ($\pm 10\%$) 4-day physical ceiling/floor from `prev_close = 3.50`:
    - Ceiling: $3.50 \to 3.85 \to 4.24 \to 4.66 \to \mathbf{\text{RMB } 5.13}$ (`+43.70%` vs. `3.57`)
    - Floor: $3.50 \to 3.15 \to 2.84 \to 2.56 \to \mathbf{\text{RMB } 2.29}$ (`-35.85%` vs. `3.57`).

#### 2. 1-Year Rolling Volume Percentile & CYQ Turnover-Decay Chip Model
*Source: [`compute_weekly_structure`](../../src/data/indicators.py#L441-L450) & [`compute_chip_distribution`](../../src/data/indicators.py#L180-L262)*

- **Rolling 5-Day Volume Percentile**: Across the trailing ~252 daily bars, Python computes every 5-day moving-average volume $V_k^{(5)} = \frac{1}{5}\sum_{j=k-4}^{k} V_j$ ($M = 248$ windows) and ranks the current window:

$$
\text{VolRank}_{5\text{d}} = \frac{\#\big\{k : V_k^{(5)} \le V_{\text{now}}^{(5)}\big\}}{M} \times 100\%
$$

- **CYQ Chip Cost Distribution**: Over a 120-bin price grid spanning the 1-year range, each daily bar decays existing chip weights by bounded relative turnover $\delta_t = \text{clip}\!\left(0.03 \cdot \frac{V_t}{\bar{V}}, 0.01, 0.20\right)$ and deposits $\delta_t$ of fresh chips across $[L_t, H_t]$ with triangular peak at typical price $P_{\text{typ}, t} = \frac{H_t + L_t + 2C_t}{4}$:

$$
c_{t}(p) = (1 - \delta_t)\,c_{t-1}(p) + \delta_t \cdot \frac{w_t(p)}{\sum_q w_t(q)}, \qquad \text{ProfitRatio} = \sum_{p \le C_{\text{last}}} \hat{c}_T(p)
$$

- **Live Audit on `601975`**: $\text{VolRank}_{5\text{d}} = \mathbf{9.4\%}$ ($\le 15\%$ threshold $\rightarrow$ tagged *"1-Year Extreme Dry-Up Volume"*); CYQ average holding cost $= \mathbf{\text{RMB } 3.79}$, profit-chip ratio $= 44.1\%$, leaving **$100\% - 44.1\% = \mathbf{55.9\%}$ overhead trapped supply** above spot.

#### 3. Deterministic Citation Set-Membership & Bare-Domain Grounding Gate
*Source: [`audit_stage_citations`](../../src/debate/verifiers.py#L634-L707) & [`_build_stress_v_web_items`](../../src/debate/engine.py)*

Let $\mathcal{I}_{\text{valid}} = \{Q_1, \dots, M_k\} \cup \{G_1, \dots, G_n\} \cup \{V_1, \dots, V_m\} \cup \{H_1, \dots, H_r\}$ be the exact set of IDs present in the lossless dossier. After Steps 3, 4, and 5, regex extraction checks every cited ID $c$:
- Any $c \notin \mathcal{I}_{\text{valid}}$ is flagged immediately in `unverified_refs` (and under `TIER-02` models, any `FALSIFIED` verdict lacking a verified citation ID is automatically downgraded to `WEAKENED`).
- In Step 4, each live `web_verifications[j]` entry is promoted to `[Vj]` **if and only if** `_match_grounding_source` matches its normalized bare domain (e.g., `njtc.com.cn`, `balticexchange.com`, `sina.com.cn`) to an authentic URL returned by the search engine's `groundingChunks`.
- **Live Audit on `601975`**: Step 3 verified `29` IDs (`unverified_refs = []`); Step 4 verified `26` IDs + `3/3` live web verifications (`[V1..V3]`, `unverified_refs = []`); Step 5 verified `25` IDs (`unverified_refs = []`).

#### 4. Weighted Causal Pillar Survival Rate
*Source: [`normalize_pillar_weights`](../../src/debate/verifiers.py#L710-L759) & [`compute_pillar_stress_survival`](../../src/debate/verifiers.py#L762-L830)*

Step 3 assigns raw weights $w_1, \dots, w_4$ ($\sum w_i = 100$) blindly before Step 4 runs. Step 4 stamps each pillar $i$ with verdict $v_i \in \{\text{SURVIVED}, \text{WEAKENED}, \text{FALSIFIED}\}$, mapped to fixed survival multipliers $m(\text{SURVIVED}) = 1.0$, $m(\text{WEAKENED}) = 0.5$, $m(\text{FALSIFIED}) = 0.0$:

$$
S_{\text{pillar}} = \frac{\sum_{i=1}^{4} w_i \cdot m(v_i)}{\sum_{i=1}^{4} w_i} \times 100\%
$$

- **Live Audit on `601975`**:
  - `P1` (Sanctions & winter freight peak, $w_1 = 30\%$) $\to$ `WEAKENED` ($\times 0.5 = 15.0\%$): ~41.3% revenue is domestic fixed COA (`[V1]`), Pacific MR basket fell 43% on Singapore tonnage buildup (`[G10]`), and Baltic Exchange pauses BCTI publication Dec 25 for Christmas (`[V2]`).
  - `P2` (Dividend rotation & inflow, $w_2 = 25\%$) $\to$ `FALSIFIED` ($\times 0.0 = 0.0\%$): 1-day inflow hid 5-day net main outflow of RMB 59.2M (`[C6]`), trailing dividend yield is `0.51%` (`[F28]`), buying was short-term margin leverage (`[C7]`), and active ETF reductions ranked #1 market-wide (`[N49]`).
  - `P3` (Dry-up base reclaiming MA20, $w_3 = 25\%$) $\to$ `WEAKENED` ($\times 0.5 = 12.5\%$): `10:52` intraday unclosed cross on `0.64` volume ratio facing `3.66–3.79` 4-layer overhead supply (`[T3]`, `[T4]`, `[C13]`).
  - `P4` (11.12x PE, RMB 4.84B cash & 40% payout+buyback floor, $w_4 = 20\%$) $\to$ `SURVIVED` ($\times 1.0 = 20.0\%$).
  - **Exact Sum**: $15.0\% + 0.0\% + 12.5\% + 20.0\% = \mathbf{47.5\%}$.

#### 5. Median-Detrended HAR (`0.35`) Mirror-Symmetric Prior & Matched-Boundary Re-Alignment
*Source: [`build_drift_free_symmetric_abs_samples`](../../src/data/indicators.py#L265-L309) & [`evaluate_symmetric_corridor_prior_from_abs`](../../src/data/indicators.py#L312-L341)*

Across 5,500+ A-share 5-day windows, trailing 1-year mean return drift exhibits near-zero out-of-sample predictive correlation ($\rho \approx -0.01$) for next week's direction, whereas volatility scale and fat-tail kurtosis persist strongly. Python therefore constructs a **drift-free, volatility-adapted mirror-symmetric empirical distribution**:

1. **Rolling $t$-Day Returns & Median Detrending**: From trailing ~252 daily closes, compute all $N$ rolling $t$-day returns $r_i = \left(\frac{C_i - C_{i-t}}{C_{i-t}}\right) \times 100\%$ and subtract their sample median $\tilde{r} = \text{median}(r_1, \dots, r_N)$ (immune to historical limit-up streaks).
2. **HAR `0.35` Volatility Regime Adaptation**: Compare recent 20-day daily mean absolute deviation ($\text{MAD}_{20}$) against full-year $\text{MAD}_{\text{1y}}$ with `0.35` mean-reverting shrinkage:

$$
s_{\text{vol}} = \text{clip}\!\left(1.0 + 0.35 \times \left(\frac{\text{MAD}_{20}}{\text{MAD}_{\text{1y}}} - 1.0\right),\; 0.80,\; 1.35\right), \qquad a_i = |r_i - \tilde{r}| \cdot s_{\text{vol}}
$$

3. **Mirror-Symmetric Sample $\mathcal{D}_{\text{sym}}$ of Size $2N$**: Reflecting $\{-a_i\} \cup \{+a_i\}$ yields a zero-drift empirical distribution preserving exact stock-specific A-share fat tails:
   - Neutral symmetric tertile threshold $\pm \theta$ splits $\mathcal{D}_{\text{sym}}$ into `33.3% / 33.4% / 33.3%` (`±1.92%` on `601975`, $N = 248$, $s_{\text{vol}} = 0.84$, symmetric 90th-percentile tail `P10 = -7.43% / P90 = +7.43%`).
4. **Post-S3 Matched-Boundary Prior Re-Alignment**: When Step 5 selects asymmetric support $S$ and resistance $R$ around spot $P_0$, define percentage boundaries:

$$
b_{\text{dn}} = \frac{S - P_0}{P_0} \times 100\%, \qquad b_{\text{up}} = \frac{R - P_0}{P_0} \times 100\%
$$

Even under pure zero-drift random motion, a closer boundary is crossed more frequently than a farther boundary. Python re-evaluates $\mathcal{D}_{\text{sym}}$ directly on $[b_{\text{dn}}, b_{\text{up}}]$ (with continuity-corrected exceedance):

$$
P_{\text{prior}}(\text{Bull}) = \frac{\#\{a_i > b_{\text{up}}\} + 0.5}{2N + 1.5}, \qquad P_{\text{prior}}(\text{Bear}) = \frac{\#\{a_i > |b_{\text{dn}}|\} + 0.5}{2N + 1.5}
$$

- **Live Audit on `601975`**:
  - Spot `3.57`, Support `3.46` ($b_{\text{dn}} = \mathbf{-3.08\%}$), Resistance `3.70` ($b_{\text{up}} = \mathbf{+3.64\%}$).
  - Because `-3.08%` sits closer to spot than `+3.64%`, evaluating the 248-sample mirror distribution on `[-3.08%, +3.64%]` yields exact **Matched-Boundary Priors**:
    `BULL_BREAKOUT = 23.4%`, `BASE_REGIME = 49.7%`, `BEAR_BREAKDOWN = 26.9%`.
  - Arbiter posterior **`25.0% / 48.0% / 27.0%`** represents clean, disciplined shifts of **`+1.6% / -1.7% / +0.1%`**.

#### 6. `P10 / P90` Fat-Tail Floor & Piecewise-Triangular Full-Distribution $E[R]$ and Omega Ratio ($\Omega$)
*Source: [`_piecewise_branch_pos_neg_moments`](../../src/debate/verifiers.py#L833-L880) & [`compute_bayesian_payoff_ledger`](../../src/debate/verifiers.py#L883-L1117)*

First, to prevent LLMs from underestimating A-share tail excursions, Python enforces the empirical `P10 / P90` outer floor before clamping to physical exchange price limits:

$$
\text{bull\_high} = \min\!\big(r_{\text{lim\_max}},\; \max(\text{LLM\_bull\_high},\; b_{\text{up}} + 0.6\%,\; P_{90})\big), \qquad \text{bear\_low} = \max\!\big(r_{\text{lim\_min}},\; \min(\text{LLM\_bear\_low},\; b_{\text{dn}} - 0.6\%,\; P_{10})\big)
$$

Second, instead of naive uniform midpoints $(lo + hi)/2$—which create artificial drift illusions whenever spot sits closer to support or resistance and ignore intra-corridor gains/losses—Python integrates a **Piecewise-Triangular Probability Density** across all three MECE branches:
- **`BULL_BREAKOUT` $[b_{\text{up}}, H]$** (right-angled triangle peaking at inner breakout threshold $b_{\text{up}} \ge 0$):

$$
E_{\text{bull}}[X^+] = \mu_{\text{bull}} = \frac{2\,b_{\text{up}} + H}{3}, \qquad E_{\text{bull}}[X^-] = 0
$$

- **`BASE_REGIME` $[b_{\text{dn}}, b_{\text{up}}]$** (for $b_{\text{dn}} < 0 < b_{\text{up}}$, span $\Delta = b_{\text{up}} - b_{\text{dn}}$, triangular density peaking at current spot return $0\%$):

$$
E_{\text{base}}[X^+] = \frac{b_{\text{up}}^2}{3\,\Delta}, \qquad E_{\text{base}}[X^-] = \frac{b_{\text{dn}}^2}{3\,\Delta}, \qquad \mu_{\text{base}} = E_{\text{base}}[X^+] - E_{\text{base}}[X^-] = \frac{b_{\text{up}} + b_{\text{dn}}}{3}
$$

- **`BEAR_BREAKDOWN` $[L, b_{\text{dn}}]$** (right-angled triangle peaking at inner breakdown threshold $b_{\text{dn}} \le 0$):

$$
E_{\text{bear}}[X^+] = 0, \qquad E_{\text{bear}}[X^-] = |\mu_{\text{bear}}| = \left|\frac{L + 2\,b_{\text{dn}}}{3}\right|
$$

Summing across posterior branch weights $p_k$ ($k \in \{\text{bull}, \text{base}, \text{bear}\}$) yields exact full-distribution expected upside $E[R^+]$, expected downside $E[R^-]$, net expected return $E[R]$, and **Omega Ratio** $\Omega$:

$$
E[R^+] = \sum_{k} p_k\,E_k[X^+], \qquad E[R^-] = \sum_{k} p_k\,E_k[X^-], \qquad E[R] = E[R^+] - E[R^-], \qquad \Omega = \frac{E[R^+]}{\max(0.08\%,\; E[R^-])}
$$

- **Calculator-Verifiable Live Audit on `601975`**:
  1. **Tail Floor**: Arbiter raw outer bounds (`+6.80%` / `-6.20%`) are widened by empirical 4-day `P90 / P10` (`±7.43%`) to **`[+3.64%, +7.43%]`** and **`[-7.43%, -3.08%]`**.
  2. **Branch 1 (`BULL_BREAKOUT`, $p_{\text{bull}} = 0.25$, $[+3.64\%, +7.43\%]$)**:
     - $\mu_{\text{bull}} = (2 \times 3.64 + 7.43) / 3 = 14.71 / 3 = \mathbf{+4.903\%}$ (displayed `mid_pct = +4.90%`).
     - Weighted upside contribution: $0.25 \times 4.9033\% = \mathbf{+1.2258\%}$; downside: $0$.
  3. **Branch 2 (`BASE_REGIME`, $p_{\text{base}} = 0.48$, $[-3.08\%, +3.64\%]$, $\Delta = 6.72\%$ )**:
     - $E_{\text{base}}[X^+] = 3.64^2 / (3 \times 6.72) = 13.2496 / 20.16 = \mathbf{+0.6572\%}$.
     - $E_{\text{base}}[X^-] = 3.08^2 / (3 \times 6.72) = 9.4864 / 20.16 = \mathbf{0.4706\%}$ (net $\mu_{\text{base}} = 0.6572\% - 0.4706\% = \mathbf{+0.19\%}$).
     - Weighted upside contribution: $0.48 \times 0.6572\% = \mathbf{+0.3155\%}$; weighted downside: $0.48 \times 0.4706\% = \mathbf{0.2259\%}$.
  4. **Branch 3 (`BEAR_BREAKDOWN`, $p_{\text{bear}} = 0.27$, $[-7.43\%, -3.08\%]$)**:
     - $\mu_{\text{bear}} = (-7.43 + 2 \times (-3.08)) / 3 = -13.59 / 3 = \mathbf{-4.530\%}$.
     - Weighted downside contribution: $0.27 \times 4.530\% = \mathbf{1.2231\%}$; upside: $0$.
  5. **Exact Ledger Totals**:
     - $E[R^+] = 1.2258\% + 0.3155\% = 1.5413\% \implies \mathbf{+1.54\%}$
     - $E[R^-] = 0.2259\% + 1.2231\% = 1.4490\% \implies \mathbf{-1.45\%}$
     - $E[R] = 1.5413\% - 1.4490\% = +0.0923\% \implies \mathbf{+0.09\%}$
     - $\Omega = 1.5413\% / 1.4490\% = 1.0637 \implies \mathbf{1.06\times}$

#### 7. Log-Symmetric 5-Tier Verdict Reconciliation Guardrails
*Source: [`reconcile_verdict_with_payoff`](../../src/debate/verifiers.py#L1120-L1202)*

To prevent verbal optimism/pessimism disconnected from payoff math (and conversely, to prevent lazy "muddy middle" `震荡磨人` ratings when tail skew is decisive), Python enforces log-symmetric rating invariants ($\Omega$ cutoffs are exact reciprocals, e.g., $1 / 1.35 \approx 0.74$, $1 / 1.12 \approx 0.89$, $1 / 1.38 \approx 0.72$, with adaptive skew threshold $\tau_{\text{skew}} = \min(1.05\%, \max(0.35\%, 0.14 \cdot \text{ATR}_t))$):

| Verbal Rating | Required Mathematical Invariants to Hold Rating | Automatic Reconciliation Action on Violation |
| :--- | :--- | :--- |
| **`吃大肉`** *(Strong Bull)* | $E[R] \ge +0.80\%$ **and** $\Omega \ge 1.35\times$ **and** $p_{\text{bull}} \ge p_{\text{bear}}$ | Downgrades to `小吃一口` (if $E[R] \ge +0.22\%, \Omega \ge 1.12\times, p_{\text{bull}} \ge p_{\text{bear}}$) else `震荡磨人` |
| **`小吃一口`** *(Mild Bull)* | $E[R] \ge +0.05\%$ **and** $\Omega \ge 1.02\times$ **and** $p_{\text{bear}} \le p_{\text{bull}} + 6\%$ | Downgrades to `震荡磨人` |
| **`震荡磨人`** *(Range-Bound)* | Neither bullish nor bearish tail-skew breakout threshold is breached | Auto-upgrades to `小吃一口` if $p_{\text{bull}} > p_{\text{bear}}$ and $(E[R] \ge \tau_{\text{skew}}, \Omega \ge 1.38\times)$; auto-downgrades to `关灯预警` if $p_{\text{bear}} > p_{\text{bull}}$ and $(E[R] \le -\tau_{\text{skew}}, \Omega \le 0.72\times)$ |
| **`关灯预警`** *(Mild Bear)* | $E[R] \le -0.05\%$ **and** $\Omega \le 0.98\times$ **and** $p_{\text{bull}} \le p_{\text{bear}} + 6\%$ | Reconciles to `震荡磨人` |
| **`关灯吃面`** *(Strong Bear)* | $E[R] \le -0.80\%$ **and** $\Omega \le 0.74\times$ **and** $p_{\text{bear}} \ge p_{\text{bull}}$ | Calibrates to `关灯预警` (if $E[R] \le -0.22\%, \Omega \le 0.89\times, p_{\text{bear}} \ge p_{\text{bull}}$) else `震荡磨人` |

- **Live Audit on `601975`**: With $\tau_{\text{skew}} = \min(1.05\%, 0.14 \times 6.22\%) = 0.87\%$, $E[R] = +0.09\%$, and $\Omega = 1.06\times$, upside and downside almost exactly offset; Arbiter's blind rating `震荡磨人` passed natively with **zero guardrail overrides (`env_guardrail_notes = []`)**.

---

### IV. Post-Deliberation Accountability Loop: Mid-Week Patrol & Weekend `ΔBrier / BSS`

1. **Mid-Week `T+1` & Broken-Pillar Circuit Breaker (`src/tracking/midweek.py`)**:
   - Replays `trades` with post-`15:00` CST settlement rollover to separate `sellable_shares` from `t1_locked_shares` (converting illegal same-day sells into `T1_LOCKED_HOLD` and blocking sells on `0` shares).
   - **Broken-Pillar Circuit Breaker**: If any load-bearing (`SURVIVED` / `WEAKENED`) pillar is graded `BROKEN` by mid-week news/filings, Python deterministically forces `recommend_revision = True` and upgrades severity to `WARNING` even before price breaches support.
2. **Weekend `v1`-Anchored Matched-Boundary `ΔBrier / BSS` & 3-Gate `[H#]` Ledger (`src/tracking/review.py`)**:
   - Locked until Friday `15:00` CST market close (`ensure_natural_week_closed`) and strictly anchored on `v1` so mid-week revisions cannot rewrite initial forecasting track records.
   - Evaluates multi-class Brier Score $\text{BS}_{\text{post}} = \sum_{k=1}^{3} (p_k - y_k)^2$ ($y_k \in \{0, 1\}$ for the realized regime on $[b_{\text{dn}}, b_{\text{up}}]$) against $\text{BS}_{\text{prior}}$ computed by the **exact same detrended symmetric empirical distribution on the exact same $[b_{\text{dn}}, b_{\text{up}}]$ corridor**—eliminating wide-corridor Brier gaming:

$$
\Delta\text{Brier} = \text{BS}_{\text{prior}} - \text{BS}_{\text{post}} \quad (>0 \implies \text{positive skill over historical base rate}), \qquad \text{BSS} = 1 - \frac{\sum_{w=1}^{W} \text{BS}_{\text{post}, w}}{\sum_{w=1}^{W} \text{BS}_{\text{prior}, w}} \quad (W \ge 3)
$$

   - **3-Gate `[H#]` Empirical Miss Lock**: Permits writing at most `1` stock-specific factual falsification card (`FIFO <= 3` active, `90`-day TTL, strict `origin_week < target_iso_week` anti-leakage filter, regex-rejecting imperative behavioral dogmas) **only** when: **(Gate 1)** horizon $\ge 3$ days, **(Gate 2)** `v1` missed direction/range or suffered `TAIL_SURPRISE`, and **(Gate 3)** move was `ENDOGENOUS_THESIS` rather than `SYSTEMIC_BETA` or `EXOGENOUS_SHOCK`.

---

<a id="中文"></a>

## 中文

本文档对《大A下周关灯吗？》（`StressTest-Bayesian-V3.2 Zero-Harness-Debt`）的单股推演全生命周期进行**端到端通俗白盒拆解**与**底层定量公式完全公开**。

编写本专篇旨在达成两个核心目标：
1. **跨设备五分钟找回全局直觉**：无论何时换新电脑重新拉取仓库，无需通读数千行源码，即可通过“8 间物理隔音盲室接力”模型迅速理清整套防偏见认知流水线；
2. **计算器级白盒公信力核验**：将 [`src/data/indicators.py`](../../src/data/indicators.py)、[`src/debate/verifiers.py`](../../src/debate/verifiers.py) 与 [`src/tracking/review.py`](../../src/tracking/review.py) 中所有确定性 Python 数学公式全部摊开，并附上 **招商南油（`601975`）真实盘中盲测的逐位算术验算**——任何读者均可拿手机计算器现场核对每一个小数位。

---

### 一、 核心设计哲学：为什么要“8 间独立隔音盲室 + 零大模型心算”？

市面上绝大多数“AI 炒股分析”之所以不可信，根源在于让同一个大模型在同一段对话里“既找资料、又唱多唱空、又自己当裁判打分、还顺带看一眼你的持仓成本给建议”，这会触发四重致命失真：
- **看答案反向凑数**：如果立论或终裁节点提前知道打分门槛或你的持仓均价，潜意识会凑出刚好过线的概率数字，或者因为你深套而“报喜不报忧”。
- **卖方唱多语料淹没暗雷**：A 股常规搜索天然充斥正面通稿，如果不设专职排雷通道，亚太运价暴跌、ETF 大额赎回、关联收购溢价等负面硬伤极易被漏检。
- **大模型心算幻觉**：让大模型靠直觉估算剩余交易日波动缩放、三分支期望收益或盈亏赔率比，极易出现前后数字自相矛盾。
- **无编号自由引证造假**：允许模型不带原始凭证编号自由发挥，极易把除权前老目标价或过期旧闻张冠李戴。

为此，`StressTest-Bayesian-V3.2` 确立了**“无状态盲室物理隔离 + `<1ms` Python 确定性精算脚手架”**的黄金分工铁律：

| 职责边界 | 100% 归属执行体 | 绝对禁止越界行为 |
| :--- | :--- | :--- |
| **跨表因果穿透、行业会计季节性辨析、反事实事前证伪（Pre-Mortem）** | 处于严格上下文隔离边界内的前沿深度思考大模型（`Gemini 4 Carbon` / `ChatGPT Astra 3` / `Claude Opus 4.7`） | 严禁大模型自行心算波幅缩放、基准率统计、支柱存活率、期望收益积分，且在前 5 个客观推演环节物理屏蔽用户持仓股数与成本 |
| **日历波幅折算、去趋势历史先验、引证户口核验、分段三角积分与评级校准** | `<1ms` 纯标准库确定性 Python 精算引擎（`indicators.py`、`verifiers.py`、`portfolio.py`、`review.py`） | 严禁写死僵化关键词迷信正则、严禁改写一手公告/问答原文字符、严禁在未触发数学失衡阈值时强行干预因果定性 |

---

<a id="zh-relay"></a>

### 二、 七步盲室接力全流程：每个房间具体拿到了什么、干了什么？

你可以把单只股票的一次完整推演，想象成**“8 位蒙眼专家关在 8 间完全隔音的房间里接力办案”**，房间之间由一位铁面无私的 **Python 精算书记员**负责核对证据编号与运行数学公式：

#### 第 0 步 · 机器管家“搬账本”：45 项官方一手数据源并发直采（0 大模型参与）
还没让任何 AI 开口前，Python 先并发直连国内公开金融接口（强制 `trust_env=False` 物理旁路海外代理），把目标股票的 **33 项个股硬数据**与 **12 项全市场宏观/情绪硬数据**全量抓回：
- **量价与筹码（`[Q#]`、`[T#]`）**：实时 Level-1 盘口、260 日前复权日 K 线、周线重采样结构、本地 CYQ 换手衰减筹码成本分布、近一年 5 日量能百分位；
- **财报、估值与机构预期（`[F#]`、`[R#]`）**：近 4 期营收/扣非/净现比、资产负债表先导指标（货币资金、合同负债/预收款、存货、应收与商誉排雷）、500 交易日估值分位、同行当日实时涨跌对比、卖方 EPS 修正动量、最新 2,000 字完整机构调研问答实录、未来 90 天解禁与股东减持排期；
- **微观资金与盘面生态（`[C#]`、`[A#]`、`[M#]`）**：统一零和委托归属口径的 `1/3/5/10/20` 日主力资金流阶梯与超大单/大单/中单/小单四档拆解（财联社全局主源 + 东财同口径零和容灾）、个股融资融券余额变动、股东户数环比、十大流通股东与社保/ETF 动向、大宗交易折溢价、交易所正式公告、两市成交额与炸板率、~496 细分行业主力排名、中金所 `IF/IH/IC/IM` 期指升贴水与中美利差/`PMI`。

#### 第 1 步 · 三路“正交侦探”分头联网挖增量（1~3 号盲室 · 允许公开联网搜索）
为了彻底打破常规搜索“报喜不报忧”的幸存者偏差，系统把已知官方公告清单塞给 **3 个互不通气的独立联网子通道**（避免重复搜已知公告），强迫它们从三个正交视角深挖场外增量：
1. **1 号盲室（多头催化与互动侦探 · `Bull`）**：专挖重大中标/订单、新船/新产能提前交付、上证 e 互动 / 深交所互动易最新董秘回复与分红规划；
2. **2 号盲室（反共识负面与暗雷侦探 · `Bear`）**：明令避开正面通稿与无营养盘面下跌股评，顺着财报/估值疑点专门深挖区域运力/库存积压、产品降价、周期高位资本开支争议、关联交易溢价或主动基金/ETF 大额减持；
3. **3 号盲室（行业高频景气与海外映射侦探 · `Ind`）**：穿透至英文/国际权威行业源（如波罗的海交易所、海事经纪周报、海外同行龙头最新季报锁价指引、海关进出口高频数据），锁定真正左右盈利的 1~2 个高频定价变量。

每条检索结果均由 Python 自动绑定底层搜索引擎返回的真实源站纯域名（如 `balticexchange.com`、`hellenicshippingnews.com`、`sseinfo.com`）与溯源 URL。

#### 第 2 步 · 档案管理员“零改写挤水分”（4 号盲室 · 严禁联网）
4 号盲室拿不到任何推理任务，也严禁联网。它只看候选个股资讯 `[N]`、财联社 7×24 电报 `[W]` 与第 1 步合并去重后的联网情报 `[G]`，且**只被允许输出保留条目的整数下标数组**：
```json
{"keep_news": [1, 9], "keep_telegraph": [8], "keep_web": [0, 1, 2, 3, ...]}
```
Python 按下标直接从原数组切片组装最终编号卷宗——**既剔除了同一公告的重复转述和凑字数名单文，又保证留存一手原文 0 字符被篡改或压缩失真**。随后 Python 先执行历史实盘证伪卡 `[H#]` 的防时间穿越过滤（仅允许 `origin_week < 当周` 的历史事实卡入卷），再一次性封装出跨后续三个盲审节点 **100% 字节一致的共享卷宗前缀**（直接激活旗舰模型 90% 隐式前缀缓存折扣）。

#### 第 3 步 · 首席全景立论架构师“搭台立柱”（5 号盲室 / 节点 2 · 严禁联网 · 屏蔽持仓）
5 号盲室在**完全不知道自己即将如何被挑刺、且完全看不到用户持仓与历史教条**的纯净状态下，通盘交叉审视 45 源底稿与 `[G1..Gn]`：
1. 先做 **`raw_data_sanity_check`（跨表口径体检）**：核查盘中未收盘量比口径、分红除权前旧研报目标价与除权后大宗交易价折算、季度财报淡旺季与资产处置非经常性损益；
2. 给出无偏初判方向（`UP / DOWN / SIDEWAYS`）与报刊级主叙事；
3. 搭建 **4 根带权重的承重逻辑支柱（`P1..P4`，权重和为 `100`）**，且**每根支柱必须主动写明大白话 `falsifiable_premise`（可证伪前提）**——即自己立靶子说明“如果盘面或数据出现什么情况，我这根柱子就算倒塌”。

交卷瞬间，Python 在 `<1ms` 内归一化整数权重，并调用 `audit_stage_citations` 逐个核查引用编号——任何不在卷宗内的虚构编号当场标红拦截。

#### 第 4 步 · 满血极限压力测试官“联网拆台”（6 号盲室 / 节点 3 · 开启无上限思考与实时联网核查）
6 号盲室全开无上限深度思考链（`thinking_budget = -1` SSE 流式保活，多 Key 下可自动指派异构旗舰家族交叉盲审），假设时间已快进到周五收盘且第 3 步的主假设惨遭打脸，从**数据财务口径、资金筹码微观结构、板块催化传导弹性、日历时间窗口**四个正交维度逐根暴锤 4 根支柱：
- **按需实时联网反证（`[V1..Vk]` 反幻觉硬锁）**：针对立论中的可疑前提主动上网查证（例如去公司官网查内外贸收入结构、去海外交易所查假期停更排期）。Python 的 `_build_stress_v_web_items` 必须在底层真实搜索流中匹配到一致的源站纯域名与真实 URL 才准予挂载为 `[V1..Vk]`，**无真实网页溯源的“据查证”一律自动丢弃**；
- **实事求是三档盖章**：逐支柱盖下 `SURVIVED`（`✓ 压测通过`）、`WEAKENED`（`⚠ 承压预警`）或 `FALSIFIED`（`✗ 压测未过`）印章——严守“反宏观连坐四杀准则”（禁止用同一个大盘缩量因素重复枪毙多根个股基本面支柱），真金不怕火炼的支柱必须诚实放行；
- 挖掘最多 3 条立论未覆盖的场外暗礁（`unpriced_tail_risks`）。交卷后 Python 立即核验所有引用编号，并用硬公式算出**支柱加权压测存活率**。

#### 第 5 步 · 贝叶斯三态与赔率终裁官“定概率剧本”（7 号盲室 / 节点 4 · 严禁联网 · 屏蔽持仓）
7 号盲室同样严禁联网且看不到任何个人持仓。它同时拿到共享卷宗、立论 4 支柱、压测报告与 `[V1..Vk]`、Python 算出的支柱存活率，以及 Python 预先算好的**去趋势对称历史基准率起跑线**：
- 剔除已被证伪的伪逻辑、对承压支柱打折采信，在客观统计起跑线上完成有据可依的概率更新；
- 输出无缝衔接、不重不漏（MECE）的**三态连续概率剧本树**（`BULL_BREAKOUT 上行突破` / `BASE_REGIME 基准运行` / `BEAR_BREAKDOWN 下行破位`，概率和恒为 `100%`），每条分支必须绑定盘中一眼可核验的量化 **`trigger_condition`**（半日/全日成交额门槛、关键价位、龙头共振幅度）；
- 给出明确支撑位、压力位、五档关灯评级与 3 条核心证伪红线。

交卷瞬间，Python 精算引擎立刻接管：完成**非对称走廊同边界基准率重对齐**、**`P10/P90` 历史肥尾保底与涨跌停裁剪**、**分段三角分布全分布积分（算出 $E[R]$ 与 Omega 赔率比 $\Omega$）** 以及**五档评级防嘴硬对账校准**，彻底锁死客观市场结论。

#### 第 6 步 · 隔离仓位与 `T+1` 风控顾问“写执行单”（8 号盲室 / 节点 5 · 首次注入真实持仓）
**直到客观评级、概率与支撑压力位被彻底锁死、任何人都无法再修改之后**，Python 才首次读取本地 `trades` 流水算出用户真实持股数与 4 位小数持仓均价，交由 8 号盲室映射为符合 A 股 `T+1` 交收规则（当日买入不可卖出、空仓禁卖、黑天鹅禁买）的四情景实战应对预案（突破压力、跌破支撑、箱体震荡、风控底线）。

---

<a id="zh-math"></a>

### 三、 七大白盒精算公式与招商南油（`601975`）计算器级逐位验算

以下全部数值均取自 **招商南油（`601975`）** 于 **2026 年 12 月 22 日（周二）`10:52` 盘中** 执行的真实物理隔离盲测档案（基准现价 **`3.57` 元**，昨收 **`3.50` 元**，`45/45` 信源全通）。你可以直接用计算器逐项验算：

#### 1. 剩余交易日 $\sqrt{t/5}$ 波幅缩放与分板块逐日四舍五入物理涨跌停极值
*对应源码：[`compute_volatility_calibration`](../../src/debate/verifiers.py#L126-L225) · [`compute_ashare_price_limits`](../../src/debate/verifiers.py#L32-L123)*

周中发起推演时，`infer_target_week_context` 自动推算截至本周五 `15:00` 收盘所覆盖的剩余交易日数 $t \in \{1, 2, 3, 4, 5\}$。依据独立增量方差可加性，5 日标准周自然波幅 $\text{ATR}_{\text{week}}$ 按 $\sqrt{t/5}$ 精确收敛：

$$
\text{ATR}_t = \text{round}\!\left(\text{ATR}_{\text{week}} \times \sqrt{\frac{t}{5}},\; 2\right), \qquad \text{客观波动带} = \left[P_0\left(1 - \frac{\text{ATR}_t}{100}\right),\; P_0\left(1 + \frac{\text{ATR}_t}{100}\right)\right]
$$

同时，Python 按所属板块涨跌停制度（ST `±5%` / 沪深主板 `±10%` / 创业板与科创板 `±20%` / 北交所 `±30%`）逐日执行“分位四舍五入”复利推演（盘中时段第 1 日以昨收价 $P_{\text{prev}}$ 为基准，后续 $t-1$ 日连乘复利）：

$$
P_{\max}^{(1)} = \text{round}(P_{\text{prev}}(1 + r_{\text{lim}}), 2), \qquad P_{\max}^{(k)} = \text{round}(P_{\max}^{(k-1)}(1 + r_{\text{lim}}), 2) \quad (k = 2 \dots t)
$$

- **招商南油（`601975`）实盘验算**：
  - 周二盘中至周五共覆盖 **$t = 4$ 个交易日** $\implies$ 缩放系数 $\sqrt{4/5} \approx \mathbf{0.8944}$；
  - 近 14 日真实波幅折算标准 5 日周波幅为 $\pm 6.95\% \implies 4$ 日自然波幅 $\text{ATR}_4 = 6.95\% \times 0.8944 = \mathbf{\pm 6.22\%}$；
  - 代入现价 `3.57` 元：$3.57 \times (1 \mp 6.22\%) \implies \mathbf{[3.35,\; 3.79]}$ **元**；
  - 沪深主板（`±10%`）自昨收 `3.50` 元起 4 日连续涨跌停物理天花板与地板：
    - 连续涨停：$3.50 \to 3.85 \to 4.24 \to 4.66 \to \mathbf{5.13}$ **元**（较现价 `+43.70%`）
    - 连续跌停：$3.50 \to 3.15 \to 2.84 \to 2.56 \to \mathbf{2.29}$ **元**（较现价 `-35.85%`）。

#### 2. 近一年量能百分位与本地 CYQ 换手衰减筹码沉淀模型
*对应源码：[`compute_weekly_structure`](../../src/data/indicators.py#L441-L450) · [`compute_chip_distribution`](../../src/data/indicators.py#L180-L262)*

- **近一年 5 日量能分位**：在过去约 252 根日 K 线上计算全部滚动 5 日均量 $V_k^{(5)}$（共 $M = 248$ 个窗口），求最新 5 日均量所处历史经验分位 $\text{VolRank}_{5\text{d}} = \frac{\#\{k : V_k^{(5)} \le V_{\text{now}}^{(5)}\}}{M} \times 100\%$（$\le 15\%$ 判定为“近一年极度地量”）。
- **CYQ 换手衰减筹码分布**：在一年高低价 120 格网格上，逐日按受限相对换手率 $\delta_t = \text{clip}\!\left(0.03 \cdot \frac{V_t}{\bar{V}}, 0.01, 0.20\right)$ 衰减历史存量老筹码，并将当日新换手筹码 $\delta_t$ 按典型价 $P_{\text{typ}, t} = \frac{H_t + L_t + 2C_t}{4}$ 为峰值的三角权重注入当日 $[L_t, H_t]$ 区间。
- **招商南油（`601975`）实盘验算**：5 日量能排在近一年倒数第 **`9.4%` 分位**（极度地量）；全市场平均持仓成本 **`3.79` 元**，现价 `3.57` 元及以下获利筹码占 `44.1%`，上方未解套筹码精确为 $100\% - 44.1\% = \mathbf{55.9\%}$。

#### 3. 证据编号集合真伪对账与 `[V1..Vk]` 源站纯域名防幻觉门禁
*对应源码：[`audit_stage_citations`](../../src/debate/verifiers.py#L634-L707) · [`_build_stress_v_web_items`](../../src/debate/engine.py)*

每次节点 2（立论）、节点 3（压测）、节点 4（终裁）输出后，Python 均将引用的全部编号对表卷宗合法集合 $\mathcal{I}_{\text{valid}}$：
- 只要出现 1 个不存在的编号立即打入 `unverified_refs` 告警（且对 `TIER-02` 二流模型，凡无真实核验编号支撑的 `FALSIFIED` 印章一律强制降级为 `WEAKENED`）；
- 压测官联网补充的 `web_verifications`，必须与搜索引擎底层真实返回流 `groundingChunks` 中的源站纯域名（如 `njtc.com.cn`、`balticexchange.com`、`sina.com.cn`）成功配对真实 URL，方可获颁 `[V1..Vk]` 编号入库，无真实链接支撑的条目当场剔除。
- **招商南油（`601975`）实盘验算**：立论核验 `29` 个编号、压测核验 `26` 个编号 + `3/3` 条新增联网实证 `[V1..V3]`、终裁核验 `25` 个编号，**三轮 `unverified_refs` 全部为 `[]`（零幻觉引用）**。

#### 4. 承重支柱加权压测存活率公式（一秒心算可验）
*对应源码：[`normalize_pillar_weights`](../../src/debate/verifiers.py#L710-L759) · [`compute_pillar_stress_survival`](../../src/debate/verifiers.py#L762-L830)*

立论官在盲态下预先锁定 4 根支柱权重 $\sum_{i=1}^4 w_i = 100\%$；压测官逐根盖章后，Python 按固定折算率 $m(\text{SURVIVED}) = 1.0$、$m(\text{WEAKENED}) = 0.5$、$m(\text{FALSIFIED}) = 0.0$ 核算：

$$
S_{\text{pillar}} = \frac{\sum_{i=1}^{4} w_i \cdot m(v_i)}{\sum_{i=1}^{4} w_i} \times 100\%
$$

- **招商南油（`601975`）实盘验算**：
  - `P1`（制裁与冬季高运价，权重 `30%`）→ 官网证实 41.3% 营收系内贸固定长协 `[V1]`、太平洋 MR 运价跌 43% `[G10]` 且 25 日起波交所圣诞停更 `[V2]` → 判 **`WEAKENED`（打 5 折）**：$30\% \times 0.5 = \mathbf{15.0\%}$；
  - `P2`（红利避险与资金回流，权重 `25%`）→ 单日流入难掩 5 日主力净流出 5920 万 `[C6]`、股息率仅 0.51% `[F28]`、买盘实为短线融资杠杆 `[C7]` 且主动 ETF 减持居全市场榜首 `[N49]` → 判 **`FALSIFIED`（归零）**：$25\% \times 0.0 = \mathbf{0.0\%}$；
  - `P3`（地量站上 20 日线，权重 `25%`）→ `10:52` 盘中未收盘截面量比仅 0.64，头顶 `3.66~3.79` 元四重套牢带 `[T3][T4][C13]` → 判 **`WEAKENED`（打 5 折）**：$25\% \times 0.5 = \mathbf{12.5\%}$；
  - `P4`（11.12 倍 PE + 48.42 亿现金 + 40% 回报底线，权重 `20%`）→ 硬核财务安全垫与零解禁过测 → 判 **`SURVIVED`（全额保留）**：$20\% \times 1.0 = \mathbf{20.0\%}$；
  - **四项合计**：$15.0\% + 0.0\% + 12.5\% + 20.0\% = \mathbf{47.5\%}$。

#### 5. 中位数去趋势 HAR（`0.35`）镜像对称先验与“非对称支撑/压力同边界重对齐”
*对应源码：[`build_drift_free_symmetric_abs_samples`](../../src/data/indicators.py#L265-L309) · [`evaluate_symmetric_corridor_prior_from_abs`](../../src/data/indicators.py#L312-L341)*

在逾 5,500 个 A 股真实周窗口样本外检验中，“过去一年平均涨跌趋势”对下周方向的预测相关性接近于零（$\rho \approx -0.01$），而个股的**波动率尺度与厚尾分布形态**则高度持续。为彻底消除“过去跌多了就惯性看空、涨多了就惯性看多”的趋势偏见，Python 构建了**去趋势自适应镜像经验分布**：

1. **滚动 $t$ 日真实收益抽样与中位数去趋势**：在过去一年日 K 线上提取全部 $N$ 个间隔 $t$ 日的真实涨跌幅 $r_i$，全部减去样本中位数 $\tilde{r} = \text{median}(r)$（免疫历史连板异常值干扰）。
2. **HAR `0.35` 近期波动率均值回归缩放**：比较近 20 日日均绝对波幅 $\text{MAD}_{20}$ 与全年日均波幅 $\text{MAD}_{\text{1y}}$：

$$
s_{\text{vol}} = \text{clip}\!\left(1.0 + 0.35 \times \left(\frac{\text{MAD}_{20}}{\text{MAD}_{\text{1y}}} - 1.0\right),\; 0.80,\; 1.35\right), \qquad a_i = |r_i - \tilde{r}| \cdot s_{\text{vol}}
$$

3. **$2N$ 正负镜像对称分布 $\mathcal{D}_{\text{sym}} = \{-a_i\} \cup \{+a_i\}$**：既令先验数学期望严格归零（无方向偏见），又 100% 保留了该股真实的肥尾厚度：
   - 招商南油过去一年共 $N = 248$ 个 4 日样本，近期缩量令 $s_{\text{vol}} = \mathbf{0.84}$；将分布等分为三分位（`33.5% / 33.0% / 33.5%`）的中性分界阈值为 **`±1.92%`**，两端 10% 对称厚尾分位点精确为 **`P10 = -7.43% / P90 = +7.43%`**。
4. **终裁后“同边界基准率重对齐（Matched-Boundary Alignment）”**：
   终裁官结合技术筹码选定了实战支撑位 **`3.46` 元**（距现价 `3.57` 元为 $b_{\text{dn}} = \mathbf{-3.08\%}$）和压力位 **`3.70` 元**（距现价为 $b_{\text{up}} = \mathbf{+3.64\%}$）。
   **关键几何直觉**：压力位（`+3.64%`）离现价更远，支撑位（`-3.08%`）离现价更近！即便股价完全随机无偏游走，4 天内触碰近处 `-3.08%` 的自然频率也必然高于冲过远处 `+3.64%` 的频率。Python 立即将 `[-3.08%, +3.64%]` 放回同一组 $N = 248$ 镜像分布 $\mathcal{D}_{\text{sym}}$ 中重算同尺度无偏概率：

$$
P_{\text{prior}}(\text{上行突破}) = \frac{\#\{a_i > 3.64\%\} + 0.5}{2N + 1.5} = \mathbf{23.4\%}, \qquad P_{\text{prior}}(\text{下行破位}) = \frac{\#\{a_i > 3.08\%\} + 0.5}{2N + 1.5} = \mathbf{26.9\%}
$$

   中间基准震荡自然概率即为 $100\% - 23.4\% - 26.9\% = \mathbf{49.7\%}$。对比终裁官给出的后验概率 **`25.0% / 48.0% / 27.0%`**（较同边界自然基准仅微调 **`+1.6% / -1.7% / +0.1%`**），直观印证概率定价严丝合缝、毫无拍脑袋水分。

#### 6. `P10 / P90` 肥尾保底与分段三角全分布积分（期望收益 $E[R]$ 与 Omega 赔率比 $\Omega$）
*对应源码：[`_piecewise_branch_pos_neg_moments`](../../src/debate/verifiers.py#L833-L880) · [`compute_bayesian_payoff_ledger`](../../src/debate/verifiers.py#L883-L1117)*

大模型天生容易低估 A 股暴涨暴跌的尾部幅度。Python 首先用第 5 步测出的历史同周期 `P10 / P90` 对牛熊外沿执行**肥尾保底拓宽**（随后再受物理涨跌停极值约束）：
- 招商南油终裁官原始填写的牛市上限 `+6.80%`、熊市下限 `-6.20%`，被代码按历史 4 日 `P90 / P10`（`±7.43%`）自动保底拓宽至 **`[+3.64%, +7.43%]`**（`3.70 ~ 3.84` 元）与 **`[-7.43%, -3.08%]`**（`3.30 ~ 3.46` 元）。

接着，为什么绝对不能用简单的区间中点 $(lo + hi)/2$ 算期望收益？因为：① 一旦突破压力位 $b_{\text{up}}$，收盘落点在靠近 $b_{\text{up}}$ 一侧密度最高、越往极端外沿密度越低；② 在 $[b_{\text{dn}}, b_{\text{up}}]$ 箱体震荡时，围绕现价 $0\%$ 的概率密度最高，且向上半箱体波动产生浮盈、向下半箱体波动产生浮亏。为此，Python 对三态分支分别做精确的**分段三角概率密度积分**：

- **上行突破分支 $[b_{\text{up}}, H]$**（峰值在突破内沿 $b_{\text{up}} \ge 0$ 的直角三角形）：

$$
E_{\text{bull}}[X^+] = \mu_{\text{bull}} = \frac{2\,b_{\text{up}} + H}{3}, \qquad E_{\text{bull}}[X^-] = 0
$$

- **基准运行分支 $[b_{\text{dn}}, b_{\text{up}}]$**（当 $b_{\text{dn}} < 0 < b_{\text{up}}$，总跨度 $\Delta = b_{\text{up}} - b_{\text{dn}}$，峰值在现价 $0\%$ 的三角形分布，精确拆解箱体内正向盈利期望与负向回撤期望）：

$$
E_{\text{base}}[X^+] = \frac{b_{\text{up}}^2}{3\,\Delta}, \qquad E_{\text{base}}[X^-] = \frac{b_{\text{dn}}^2}{3\,\Delta}, \qquad \mu_{\text{base}} = E_{\text{base}}[X^+] - E_{\text{base}}[X^-] = \frac{b_{\text{up}} + b_{\text{dn}}}{3}
$$

- **下行破位分支 $[L, b_{\text{dn}}]$**（峰值在破位内沿 $b_{\text{dn}} \le 0$ 的直角三角形）：

$$
E_{\text{bear}}[X^+] = 0, \qquad E_{\text{bear}}[X^-] = |\mu_{\text{bear}}| = \left|\frac{L + 2\,b_{\text{dn}}}{3}\right|
$$

按三态后验概率 $p_k$ 加权求和，即得全分布总上行弹性 $E[R^+]$、总下行敞口 $E[R^-]$、净数学期望收益 $E[R]$ 以及衡量盈亏性价比的 **Omega 赔率比 $\Omega$**：

$$
E[R^+] = \sum_{k} p_k\,E_k[X^+], \qquad E[R^-] = \sum_{k} p_k\,E_k[X^-], \qquad E[R] = E[R^+] - E[R^-], \qquad \Omega = \frac{E[R^+]}{\max(0.08\%,\; E[R^-])}
$$

- **招商南油（`601975`）手机计算器逐位核对表**：
  1. **上行突破分支**（区间 `[+3.64%, +7.43%]`，概率 **`25%`**）：
     - 分支重心 $\mu_{\text{bull}} = (2 \times 3.64\% + 7.43\%) / 3 = 14.71\% / 3 = \mathbf{+4.9033\%}$（报告显示 `+4.90%`）；
     - 贡献加权正收益：$0.25 \times 4.9033\% = \mathbf{+1.2258\%}$（负向亏损为 `0`）。
  2. **基准震荡分支**（区间 `[-3.08%, +3.64%]`，总跨度 $\Delta = 6.72\%$，概率 **`48%`**）：
     - 箱体内平均正收益 $E_{\text{base}}[X^+] = 3.64^2 / (3 \times 6.72) = 13.2496 / 20.16 = \mathbf{+0.6572\%}$；
     - 箱体内平均负亏损 $E_{\text{base}}[X^-] = 3.08^2 / (3 \times 6.72) = 9.4864 / 20.16 = \mathbf{0.4706\%}$（净重心 $0.6572\% - 0.4706\% = \mathbf{+0.19\%}$）；
     - 乘以 `48%` 概率 → 贡献加权正收益：$0.48 \times 0.6572\% = \mathbf{+0.3155\%}$；贡献加权亏损：$0.48 \times 0.4706\% = \mathbf{0.2259\%}$。
  3. **下行破位分支**（区间 `[-7.43%, -3.08%]`，概率 **`27%`**）：
     - 分支重心 $\mu_{\text{bear}} = (-7.43\% + 2 \times (-3.08\%)) / 3 = -13.59\% / 3 = \mathbf{-4.5300\%}$；
     - 贡献加权负亏损：$0.27 \times 4.5300\% = \mathbf{1.2231\%}$（正向收益为 `0`）。
  4. **三项合并总账**：
     - **总加权上行弹性 $E[R^+]$** $= 1.2258\% + 0.3155\% + 0 = 1.5413\% \implies$ 报告精确显示 **`+1.54%`**
     - **总加权下行敞口 $E[R^-]$** $= 0 + 0.2259\% + 1.2231\% = 1.4490\% \implies$ 报告精确显示 **`-1.45%`**
     - **净数学期望收益 $E[R]$** $= 1.5413\% - 1.4490\% = +0.0923\% \implies$ 报告精确显示 **`+0.09%`**
     - **Omega 赔率比 $\Omega$** $= 1.5413\% \div 1.4490\% = 1.0637 \implies$ 报告精确显示 **`1.06x`**

#### 7. 对数对称五档评级“防嘴硬”强制对账护栏
*对应源码：[`reconcile_verdict_with_payoff`](../../src/debate/verifiers.py#L1120-L1202)*

算出精确 $E[R]$ 与 $\Omega$ 后，为彻底杜绝“数学期望根本不赚钱却嘴硬喊买”或“左右尾已严重偏态却和稀泥判震荡”，Python 执行严格对数倒数对称（如 $1 / 1.35 \approx 0.74$、$1 / 1.38 \approx 0.72$，动态偏态阈值 $\tau_{\text{skew}} = \min(1.05\%, \max(0.35\%, 0.14 \cdot \text{ATR}_t))$）的五档评级硬校准：

| 终裁五档评级 | 允许保留该评级的硬性数学充要边界 | 不达标时的自动强制校准机制 |
| :--- | :--- | :--- |
| **`吃大肉`** | $E[R] \ge +0.80\%$ **且** $\Omega \ge 1.35\times$ **且** $p_{\text{bull}} \ge p_{\text{bear}}$ | 满足温和看多（$E[R] \ge +0.22\%, \Omega \ge 1.12\times, p_{\text{bull}} \ge p_{\text{bear}}$）降为 `小吃一口`，否则降为 `震荡磨人` |
| **`小吃一口`** | $E[R] \ge +0.05\%$ **且** $\Omega \ge 1.02\times$ **且** $p_{\text{bear}} \le p_{\text{bull}} + 6\%$ | 未形成正期望优势，自动校准为 `震荡磨人` |
| **`震荡磨人`** | 未触发单边显著正偏或负偏突破阈值 | 若 $p_{\text{bull}} > p_{\text{bear}}$ 且 $E[R] \ge \tau_{\text{skew}}, \Omega \ge 1.38\times$ 自动提级为 `小吃一口`；若 $p_{\text{bear}} > p_{\text{bull}}$ 且 $E[R] \le -\tau_{\text{skew}}, \Omega \le 0.72\times$ 自动降级为 `关灯预警` |
| **`关灯预警`** | $E[R] \le -0.05\%$ **且** $\Omega \le 0.98\times$ **且** $p_{\text{bull}} \le p_{\text{bear}} + 6\%$ | 未呈净负向敞口，自动校准为 `震荡磨人` |
| **`关灯吃面`** | $E[R] \le -0.80\%$ **且** $\Omega \le 0.74\times$ **且** $p_{\text{bear}} \ge p_{\text{bull}}$ | 满足温和看空（$E[R] \le -0.22\%, \Omega \le 0.89\times, p_{\text{bear}} \ge p_{\text{bull}}$）校准为 `关灯预警`，否则校准为 `震荡磨人` |

- **招商南油（`601975`）实盘验算**：$\tau_{\text{skew}} = \min(1.05\%, 0.14 \times 6.22\%) = 0.87\%$，实测 $E[R] = +0.09\%$、$\Omega = 1.06\times$ 恰好处于多空近乎 1:1 抵消的箱体平衡带，与终裁官盲判 `震荡磨人` 100% 自洽，**零护栏纠偏（`env_guardrail_notes = []`）原生通过**。

---

### 四、 推演后实证闭环：周中支柱熔断与周末同边界 `ΔBrier / BSS` 考核

1. **周中 `T+1` 跨日交收重放与“支柱击穿熔断”（`src/tracking/midweek.py`）**：
   - 精确重放交易流水并在交易日 `15:00` 收盘后自动滚动 `T+1` 可卖股数（当日新买锁仓股遇减仓信号自动转为 `T1_LOCKED_HOLD`，`0` 股空仓硬性禁卖）；
   - **支柱击穿前置熔断**：即便股价尚未跌破支撑位，只要周中新增公告或突发事件令任一承重支柱（原 `SURVIVED / WEAKENED`）被评为 `BROKEN（击穿）`，Python 代码层**强制置 `recommend_revision = True` 并升级为 `WARNING` 预警**，提示立即重跑生成同周 `v2+` 修正概率。
2. **周末 `v1` 锚定同边界 `ΔBrier / BSS` 技能分与三门禁 `[H#]` 证伪档案（`src/tracking/review.py`）**：
   - 严守周五 `15:00` 收盘门禁（`ensure_natural_week_closed`），且主计分板**唯一锚定周初首版 `v1`**（防止周五临收盘改判刷高胜率）；
   - 用实盘落入的三态分支 $y_k \in \{0, 1\}$ 计算多分类 Brier 误差 $\text{BS}_{\text{post}} = \sum_{k=1}^{3} (p_k - y_k)^2$，并在**完全相同的 `[b_down, b_up]` 走廊上用同一套去趋势镜像分布**计算无偏基准误差 $\text{BS}_{\text{prior}}$（彻底封死“故意把震荡区间拉宽到 `±10%` 刷命中率”的漏洞）：

$$
\Delta\text{Brier} = \text{BS}_{\text{prior}} - \text{BS}_{\text{post}} \quad (>0 \text{ 代表跑赢客观历史基准率}), \qquad \text{BSS} = 1 - \frac{\sum_{w=1}^{W} \text{BS}_{\text{post}, w}}{\sum_{w=1}^{W} \text{BS}_{\text{prior}, w}} \quad (W \ge 3)
$$

   - **三门禁 `[H#]` 零教条错题准入锁**：仅当同时满足 **① 覆盖周期 $\ge 3$ 日**、**② `v1` 方向/区间失误或遭遇低概率尾部意外**、**③ 归因确属 `ENDOGENOUS_THESIS`（个股内生业务逻辑误判，非大盘 Beta 或周中突发黑天鹅免责项）** 三道物理闸门时，才允许写入最多 `1` 张纯客观业务反证事实卡 `[H#]`（单股激活上限 `3` 张 FIFO 轮替、`90` 天自动过期、正则硬性拦截“今后务必/遇均线必跌”等教条口号，且严格执行 `origin_week < target_iso_week` 防时间穿越保护）。
