---
name: is-ashare-lights-out-nextweek
description: >-
  Architectural blueprint, domain guardrails, prompt contracts, 45-source A-share
  data pipeline, and full lifecycle specification (Deliberation / Mid-Week Check /
  Weekend Review) for the "Is A-Share Lights-Out Next Week?" workbench. Read this
  document before modifying, extending, auditing, or replicating any part of the
  system with an AI agent.
---

# `is-ashare-lights-out-nextweek` — AI Agent Engineering Specification (`SKILL.md`)

This document serves two purposes for AI coding and research agents (Antigravity, Claude Code, Cursor, Codex, etc.):
1. **In-Repo Maintenance Guide**: Exact invariants, state machines, SQLite tables, API routes, and verification checks required when editing this codebase.
2. **Reusable Architecture Blueprint**: Reference pattern for building **hallucination-resistant, prefix-cached, blind multi-agent financial deliberation harnesses** where deterministic Python verifiers enforce arithmetic, settlement, and citation truth.

---

## 1. Non-Negotiable Architectural Invariants (Read First)

Any AI agent modifying or porting this system **MUST preserve** the following 9 invariants:

1. **De-Harnessing Boundary ("Physics & Arithmetic in Python; Semantics 100% in Frontier LLMs")**:
   - **Never** introduce brittle Python keyword/substring relevance filters on web/news/telegraph items, static media-tier domain dictionaries (`[一般网媒]` stickers), regex risk-word/negation scanners, or calendar/dogma regex patches.
   - Python enforces **only** deterministic physical, mathematical, and institutional rules ($\sqrt{t/5}$ bands, pre-split exact ratios & `>2.4x` price outliers, `[ID]`/URL existence, `low <= high` / `support <= resistance`, `T+1` share settlement, numeric-set invariance when collapsing duplicate reposts, and TTL expiry). Semantic relevance, source authority, and risk severity belong exclusively to the LLMs (`curate_unstructured_dossier` selects `[N]/[W]/[G]` strictly by integer index with **zero text rewriting**).
2. **Physical Isolation Between Market Blind-Test and Personal Cost Basis**:
   - `bull_r1`, `bear_r1`, `judge_r1`, `dispute_fact_check`, `bull_r2`, `bear_r2`, and `judge_r2` **must never** receive user share counts, cost basis, or unrealized PnL.
   - Personal holdings (`trades` table) are read **only** in `position_advice` (after `judge_r2` is locked) and in `midweek_check`'s `action_detail` (never in `midweek_check.summary`).
3. **Zero Historical Memory Contamination in Round-1 Evidence**:
   - Historical review lessons (`stock_memories`) **must never** be injected as `[MEM*]` items into `evidence_items` or the shared Round-1 dossier seen by `bull_r1` / `bear_r1`.
   - Active memories exist strictly as a **non-directional blind-spot verification checklist** (`format_judge_checklist_block`) shown only to `judge_r1` and `judge_r2` to prevent confirmation-bias echo chambers.
4. **Byte-Identical Lossless Shared Prefix (`100%` Implicit Prefix Caching)**:
   - Do **not** reintroduce a serial pre-debate `fact_sheet` LLM summarization step.
   - `build_shared_dossier_prefix(...)` in `src/debate/prompts.py` constructs one byte-identical lossless prefix (45 structured & primary text feeds + `[G1]~[Gn]` web items + deterministic Python volatility/outlier audit) placed in `systemInstruction` across all 7 blind stages so Gemini 2.5/3/4 implicit prefix caching triggers at `90%` input-token discount.
5. **Non-Anchoring First Hearing (`judge_r1`) & Unbiased Round-2 Grounding**:
   - `judge_r1` is strictly prohibited from outputting a directional rating or premature winner. Its sole output is consensus facts, core disputes, mandatory cross-examination questions, and `0–3` on-demand external `followup_queries` (`[]` when existing 45-source + `[G#]` facts already cover the dispute).
   - In `GeminiSearchClient` mode, preserve `judge_r1`'s natural-language `followup_queries` verbatim (never forcibly prepend the Chinese stock name onto global maritime/macro/supply-chain verification queries), expose explicit `(来源:site, 域名:domain, URL:...)` behind opaque Google grounding redirect URLs across all `[G#]` and `[追证#]` prompts, and always keep brief leading grounding prose + fenced ```` ```json ```` output whenever `use_google_search=True` (pure raw JSON causes Gemini's API to strip `groundingMetadata`).
6. **Network Proxy Isolation (`trust_env=False` on Domestic Feeds)**:
   - Domestic A-share data providers (Tencent, Eastmoney, Sina, Cailianpress, DeepSeek, Bocha) **must always** use `httpx.AsyncClient(..., trust_env=False)` so a local/system proxy configured for Google AI Studio (`gemini_proxy`) never hijacks or slows down domestic financial endpoints.
7. **A-Share Market Rules (`RED = UP / GREEN = DOWN` & `T+1` Settlement)**:
   - Visual polarity everywhere in CSS/Canvas/badges follows mainland China convention: **Red (`#e25352`) = Up / Bullish / Profit**, **Green (`#2eb86b`) = Down / Bearish / Loss**.
   - Shares purchased on trade date `D` cannot be sold on date `D` (`t1_locked_shares`). `compute_t1_position_snapshot` in `src/tracking/midweek.py` enforces this deterministically.
8. **Self-Purifying Falsifiable Memory Lifecycle**:
   - Memories have a 30/60-day TTL (`expires_at`), undergo reverse audit (`VALIDATED` / `FALSIFIED` / `EXPIRED` / `IRRELEVANT`) during every weekend review, and single-sample `confidence_tier = 'OBSERVATION'` notes remain quarantined (`active = 0`) while `STRUCTURAL` blind-spot checks cap at `6` per stock and `5` globally.
9. **Append-Only Cost Accounting (`usage_events`)**:
   - Every LLM/search operation (`DEBATE`, `CHECK`, `REVISE`, `REVIEW`) appends its `TokenTracker.summary()` to `usage_events` (including `promptTokenCount + toolUsePromptTokenCount`, `cachedContentTokenCount`, `candidatesTokenCount + thoughtsTokenCount`, and grounded search invocations). Deleting old prediction cards must never subtract historical sunk API spend.

---

## 2. Repository Map & Module Ownership

| Path | Responsibility |
| :--- | :--- |
| `run_desktop.py` | Launches FastAPI on a local port + frameless Windows `PyWebView` desktop window (Edge WebView2). |
| `src/config.py` | Paths (`APP_DATA_DIR`, `APP_DB_PATH`), default model IDs (`gemini-4-carbon`, `gemini-4-neon`), brokerage fee defaults. |
| `src/db.py` | SQLite connection manager, schema initialization, non-destructive migrations, `expire_stale_memories_in_conn`, `record_usage_event`, and `sync_unlogged_predictions_to_usage_events`. |
| `src/portfolio.py` | Chronological trade replay (`INIT`, `BUY`, `SELL`, `DIVIDEND`, `BONUS`), 4-decimal diluted/avg cost calculation, board-aware brokerage/stamp-tax calculator. |
| `src/prompts_registry.py` | Central registry of all `10` editable AI role prompts (`PROMPT_SPECS`), default instructions, locked JSON schema previews, and DB override persistence (`prompt_overrides_json`). |
| `src/data/symbols.py` | A-share symbol normalization (`600519` / `002414` / `300750` / `688522` / `8xxxxx`), exchange & board lot rules (STAR/ChiNext 20% limit & 200-share minimum lot vs. Main Board 10% & 100-share lot). |
| `src/data/quotes.py` | High-speed Tencent batch Level-1 quote parser (`qt.gtimg.cn`). |
| `src/data/kline.py` | 3-tier daily/weekly/monthly K-line fetcher (Tencent → Eastmoney → Sina) + `1m` / `5m` multi-day intraday parser (with STAR Market `688*` share-to-lot VWAP auto-calibration). |
| `src/data/indicators.py` | Pure Python/NumPy `MA`, `MACD`, `RSI14`, `KDJ`, `BOLL`, `ATR14`, CYQ chip distribution decay engine, and 52-week ISO weekly return quantile (`P10/P50/P90`) analyzer. |
| `src/data/market_intel.py` | Async concurrent orchestrator for all **45 first-hand data sources** (33 stock + 12 cached market feeds), multi-provider failovers, ex-rights price annotations, staleness folding, and lossless candidate extraction for stock news & Cailianpress telegraphs. |
| `src/llm/clients.py` | Pure-`httpx` async clients: `GeminiClient` (extracting `usageMetadata` + `groundingMetadata`), `GeminiSearchClient` (3-way R1 & 1-per-query R2 grounded search with domain-first & chunk-rotating URL assignment), `DeepSeekClient`, `OpenAICompatReasoningClient`, `BochaSearchClient`, `TavilySearchClient`, `SerperSearchClient`, and `extract_json_object`. |
| `src/llm/pricing.py` | Per-call CNY cost calculator (supporting Gemini `>200k` tier, `10%` prefix-cache discount, thinking tokens, and search grounding fees) + `aggregate_usage_summaries`. |
| `src/debate/verifiers.py` | `0ms` deterministic Python mathematical verifiers: `build_deterministic_dossier_audit` ($\sqrt{t/5}$ bands, ex-rights & `>2.4x` price-outlier scan), `verify_claims_against_dossier` (`[ID]`/URL set-membership audit), and `enforce_verdict_guardrails` (support/resistance/range inversion repair). |
| `src/debate/prompts.py` | Prompt builders for all deliberation stages (exposing `(来源, 域名, URL)` behind opaque grounding redirects), `build_shared_dossier_prefix`, and `format_judge_checklist_block`. |
| `src/debate/engine.py` | Natural-week calendar engine (`infer_target_week_context`), `TokenTracker`, index-only lossless LLM dossier curator (`curate_unstructured_dossier`), full 2-round deliberation orchestrator (`run_weekly_debate`), run telemetry (`debate_runs`), and natural-week dossier hydration (`get_prediction_detail`, `list_predictions`). |
| `src/tracking/midweek.py` | `compute_t1_position_snapshot`, Tier-1 intraday discipline check (`run_midweek_light_check`) with grounded search provenance & 7-code hard guardrails, and Tier-2 deep revision (`run_midweek_revision`). |
| `src/tracking/review.py` | Friday `15:00` close guard (`ensure_natural_week_closed`), board benchmark Alpha matching, adaptive ATR hit evaluation (`evaluate_objective_hit`), intra-week OHLC path audit (`evaluate_path_execution`), numeric-invariant `collect_intraweek_facts`, and closed-loop memory falsification (`run_weekly_review`). |
| `src/tracking/exporter.py` | Self-contained Markdown dossier exporter (`export_prediction_markdown`). |
| `src/app/server.py` | FastAPI application, SSE streaming (`/api/debate/stream`), CRUD routes for watchlist, trades, predictions, midweek checks, reviews, memories, settings, usage summary, and prompts. |
| `src/app/static/` | Vanilla HTML/CSS/JS single-page workbench (`index.html`, `styles.css`, `app.js`) — frameless desktop topbar, HTML5 Canvas K-line/intraday chart, poker-fan weekly card stack, editorial magazine report view, and mobile 3-pane touch navigation. |
| `src/xr_bridge.py` | Persistent `asyncio` event-loop RPC facade shared with Kotlin (`PythonBridge.kt`) inside the PICO OS 6 Spatial APK (`pico-xr/`), exposing the exact 45-source fetcher, multi-market quotes/K-lines, `T+1` ledger, and 2-round deliberation engine with zero business-logic forking. |
| `pico-xr/` & `pico-xr/skills/` | Native **PICO OS 6 Multi-Window Spatial Computing Client** (`com.aenua.lightsout.xr`, Spatial SDK `6.3.4`, Chaquopy Python 3.12) + **5 hardware-verified PICO OS 6 SpatialUI choreography & 90Hz GPU optimization skills** (indexed in `pico-xr/SKILL.md`). |

---

## 3. End-to-End Lifecycle State Machines & Mathematical Formulas

### 3.1 Natural-Week Window Inference & $\sqrt{t/5}$ Volatility Scaling

Implemented in `infer_target_week_context` (`src/debate/engine.py`) and `build_deterministic_dossier_audit` (`src/debate/verifiers.py`):
- **Target Window**:
  - Invoked **Friday `≥ 15:00`**, **Saturday**, **Sunday**, or **Monday `< 09:30`** → targets upcoming **Monday–Friday (`remaining_trading_days = 5`)** of the next ISO week.
  - Invoked **Monday `≥ 15:00` through Friday `< 15:00`** (or weekday `09:30–14:59` including that day) → targets the remaining `t ∈ {1, 2, 3, 4, 5}` trading days ending **that same Friday** (`end_d = start_d + (4 - start_d.weekday())`).
- **Horizon Volatility Scaling**:
  $$\text{HorizonATR\%} = \text{ATR}_{14}\% \times \sqrt{t} \equiv \text{WeeklyATR\%} \times \sqrt{\frac{t}{5}}$$
  Historical 52-week `P10 / P50 / P90` weekly returns are scaled by the same $\sqrt{t/5}$ factor so Judge R2 never projects a full 5-day swing onto a Thursday-evening 1-day (`t = 1`) run.

### 3.2 Two-Round Deliberation Pipeline (`run_weekly_debate`)

```text
[Step 1] build_stock_evidence_packet (45 primary feeds, async concurrent, domestic direct)
   │
[Step 2] _run_round1_web_research + curate_unstructured_dossier (3-way parallel search + index-only LLM curation -> [N/W/G1..Gn])
   │
[Step 3] build_deterministic_dossier_audit (0ms Python √(t/5) volatility & ex-rights/outlier math scan)
   │     + build_shared_dossier_prefix (100% lossless byte-identical systemInstruction)
   ▼
[Step 4] bull_r1  ‖  bear_r1   (parallel, isolated, blind to holdings & memories)
   │
   ├─► verify_claims_against_dossier (<1ms Python [ID]/URL/ungrounded-number audit)
   ▼
[Step 5] judge_r1 (non-anchoring cross-examination + Judge checklist -> disputes, questions, 0..3 queries)
   │
[Step 6] _run_round2_dispute_research (0 calls if followup_queries == [], else 1..3 parallel searches)
   │     + dispute_fact_check (zero-stance raw-[ID] numerical & semantic verification)
   ▼
[Step 7] bull_r2  ‖  bear_r2   (first exposure to opponent R1; mandatory answers + rebuttals + concessions)
   │
   ├─► verify_claims_against_dossier (R2 citation audit)
   ▼
[Step 8] judge_r2 (final blind verdict) ─► enforce_verdict_guardrails (repairs inverted S/R or range)
   │
[Step 9] position_advice (reads SQLite `trades` ONLY now; maps verdict -> 4-branch personal playbook)
   │
[Step 10] Persist `predictions` (v1 or sibling v2+ linked by `parent_id = root_id`) + `usage_events`
```

### 3.3 Mid-Week `T+1` Discipline Check (`run_midweek_light_check`)

1. Replays `trades` up to `resolved_trade_date` to compute `shares`, `sellable_shares` (settled before today), `t1_locked_shares` (bought today), and 4-decimal `avg_cost`.
2. Calls lightweight model (`midweek_check` prompt) with live quote, incremental announcements/news/telegraph/web search, original `judge_r2` corridor, and original `position_advice`.
3. Enforces deterministic post-LLM overrides (`_build_disciplined_action_guide`):
   - **No-Buy Guardrail**: If `severity == "BLACK_SWAN"`, `recommend_revision == True`, or `lights_rating in {"关灯预警", "关灯吃面"}`, any `WATCH_BUY` output is overridden to `PAUSE_AND_REVISE` / `EMPTY_WAIT` / `HOLD_WAIT`.
   - **Empty-Position Guardrail**: If `shares <= 0`, any sell/trim/lock code (`PARTIAL_TAKE_PROFIT`, `DEFENSIVE_TRIM`, `T1_LOCKED_HOLD`) is overridden to `EMPTY_WAIT` or `PAUSE_AND_REVISE`.
   - **`T+1` Lock Guardrail**: If `shares > 0` and `sellable_shares <= 0`, any same-day sell/trim code is overridden to `T1_LOCKED_HOLD`.

### 3.4 Weekend Open-Book Review & Memory Purification (`run_weekly_review`)

1. **Market-Close Gate**: `ensure_natural_week_closed(week_end_date)` blocks final review before Friday `15:00` Asia/Shanghai (`尚未收盘`), preventing incomplete-week distortion of win-rate statistics and memories.
2. **Per-Version Window & Benchmark Alpha**:
   - Caps K-lines at `until_date = week_end_date` (natural-week Friday).
   - If a version was generated mid-session (`09:30 ≤ t < 15:00` weekday), anchors its return base to `quote.price` at generation time (`resolve_intraday_anchor_price`); otherwise anchors to the prior session close.
   - Matches board benchmark (`688* → sh000688`, `300/301* → sz399006`, `60* → sh000001`, else `sz399001`) and computes `alpha_pct = actual_pct - benchmark_pct`.
3. **Adaptive ATR Hit & Path Audit**:
   - `compute_adaptive_hit_thresholds(daily_atr_pct, window_days)` scales sideways band (`max(1.5%, min(4.5%, 0.65 * horizon_atr))`) and range buffer (`max(0.6%, min(1.8%, 0.25 * horizon_atr))`) to the stock's true volatility; `UP` / `DOWN` also honors significant relative excess Alpha (`±2.0%`) during market-wide surges/selloffs.
   - `evaluate_path_execution` checks daily lows/highs against `support_price` and `resistance_price` to flag `STOPPED_OUT_WHIPSAW` (winning Friday close preceded by an intra-week support breakdown).
4. **Closed-Loop Memory Falsification**:
   - First runs `expire_stale_memories_in_conn` (retiring rules past `expires_at` or unvalidated after 60 days).
   - Feeds pre-existing active memories (`existing_active_memories`, excluding any created by a prior re-run of the same week) to `weekly_review`.
   - Applies `memory_audits`:
     - `VALIDATED`: `validated_count += 1`, extends `expires_at` by `+60` days.
     - `FALSIFIED` / `EXPIRED`: `contradicted_count += 1`, immediately sets `active = 0` for stock-specific rules (and for global rules once `contradicted_count > validated_count`).
   - Persists `lessons` (`0–2` max): `STRUCTURAL` blind-spot checklist items enter `Judge R1/R2` (`active = 1`), while single-sample `OBSERVATION` notes stay quarantined (`active = 0`). Rolling cap keeps at most `6` active stock-specific items and `5` global items.

---

## 4. Prompt Registry & Customization Contract (`src/prompts_registry.py`)

Prompts are split so open-source users or external agents can modify analytical instructions without breaking JSON deserialization:

- **Registered Prompt Keys (`PROMPT_SPECS`)**:
  1. `bull_r1` — Round-1 independent bullish thesis (`立论`)
  2. `bear_r1` — Round-1 counter-consensus risk thesis (`立论`)
  3. `judge_r1` — Round-1 non-anchoring cross-examination (`一审`)
  4. `dispute_fact_check` — Neutral raw-ID numerical & semantic fact-checker (`一审`)
  5. `bull_r2` — Round-2 bullish cross-rebuttal & concessions (`辩论`)
  6. `bear_r2` — Round-2 bearish cross-rebuttal & concessions (`辩论`)
  7. `judge_r2` — Round-2 final blind adjudication (`终审`)
  8. `position_advice` — Post-verdict personal contingency playbook (`结论`)
  9. `midweek_check` — Intraday `T+1` discipline patrol (`快检`)
  10. `weekly_review` — Open-book empirical attribution & memory purifier (`复盘`)
- **Override API**:
  - `GET /api/prompts` → returns `workflow_overview` + all 10 specs with `instructions`, `default_instructions`, `is_overridden`, and `locked_schema_preview`.
  - `PUT /api/prompts` (`{"overrides": {key: custom_text}}`) → persists custom instructions in `app_settings` (`key = 'prompt_overrides_json'`); values identical to `default_instructions` are automatically pruned so future upstream default improvements still take effect.
  - `POST /api/prompts/reset` (`{"key": optional_key}`) → resets one role or all roles to official defaults.

---

## 5. 45-Source Data Pipeline & Failover Rules (`src/data/market_intel.py`)

- **33 Stock Sources**: `tencent_quote`, `tencent_kline`, `technicals`, `chip_distribution`, `weekly_structure`, `em_stock_info`, `em_fund_flow`, `em_margin`, `em_lockup`, `em_announcements`, `em_stock_news`, `em_dragon_tiger`, `earnings_forecast`, `em_financials`, `em_holder_num`, `em_core_themes`, `em_insider_trades`, `em_block_trades`, `em_pledge`, `em_org_consensus`, `em_valuation_hist`, `em_peer_compare`, `em_lhb_desks`, `em_balance_sheet`, `em_broker_reports`, `em_major_events`, `em_major_holder_plan`, `em_top_holders_inst`, `em_main_business`, `em_dividend`, `em_survey_qa`, `em_profit_revision`, `em_convertible_bond`.
- **12 Market-Wide Cached Sources (10-min TTL in `data_cache`)**: `benchmarks`, `a50_and_fx`, `market_breadth`, `global_macro`, `shortline_emotion`, `board_fund_flow`, `concept_fund_flow`, `style_indices`, `index_futures_basis`, `market_margin_total`, `macro_rates_pmi`, `cls_telegraph`.
- **Resilience & Hygiene Rules**:
  - Eastmoney `push2` requests are throttled per event loop via `_get_push2_semaphore()` (`Semaphore(2)`) with automatic `push2.eastmoney.com ↔ push2delay.eastmoney.com` retry, plus secondary provider failovers (Tencent, Sina, Cailianpress, Eastmoney F10).
  - Never fabricate `0` for a failed endpoint: every fetcher returns explicit `status: "ok" | "partial" | "failed"`.
  - `_annotate_pre_ex_rights_price` cross-checks historical prices (broker target prices, block trades, executive trades) against `em_dividend` split/ex-rights dates to append explicit `【注意：系除权前历史未复权价】` warnings.

---

## 6. SQLite Database Schema (`src/db.py`)

| Table | Primary Purpose & Key Columns |
| :--- | :--- |
| `watchlist` | User watchlist (`symbol` UNIQUE, `name`, `market`, `industry`, `note`, `sort_order`). Decoupled from `trades` & `predictions` FKs so removing a stock preserves history unless explicitly purged. |
| `trades` | Chronological ledger (`symbol`, `trade_type` in `INIT/BUY/SELL/DIVIDEND/BONUS`, `trade_date`, `shares`, `price`, `amount`, `fee`). |
| `predictions` | Full 2-round dossier versions (`id`, `symbol`, `week_label`, `version`, `parent_id`, `status`, `data_packet_json`, `bull_r1_json`..`judge_r2_json`, `position_advice_json`, `lights_rating`, `expected_direction`, `expected_low_pct`, `expected_high_pct`, `support_price`, `resistance_price`, `invalidation_triggers_json`, `token_usage_json`). |
| `midweek_checks` | Intraday patrol records (`prediction_id` FK CASCADE, `current_price`, `pct_since_pred`, `trigger_hit`, `severity`, `summary`, `raw_news_json` containing `action_guide`, `materials` & `token_usage`). |
| `weekly_reviews` | One unified weekend review per natural-week dossier (`prediction_id`, `actual_open/close/high/low/pct`, `direction_hit`, `range_hit`, `v1_direction_hit`, `v1_range_hit`, `benchmark_symbol`, `benchmark_pct`, `alpha_pct`, `bull/bear/judge_score`, `review_markdown`, `lessons_json`, `analytics_json`). |
| `stock_memories` | Self-purifying Judge blind-spot checklist (`symbol` NULL=GLOBAL, `source_review_id`, `lesson`, `category`, `confidence_tier` in `STRUCTURAL/OBSERVATION`, `regime_tag`, `validated_count`, `contradicted_count`, `expires_at`, `status_note`, `active`). |
| `debate_runs` | Persistent live progress & error telemetry (`symbol`, `status`, `current_step`, `progress_pct`, `prediction_id`, `logs_json`). |
| `usage_events` | Append-only per-operation billing ledger (`id`, `op_type` in `DEBATE/CHECK/REVISE/REVIEW`, `op_label`, `symbol`, `stock_name`, `ref_id`, `token_usage_json`, `created_at`). |
| `app_settings` | Key-value configuration (`gemini_api_key`, `gemini_model`, `cleaning_gemini_model`, `gemini_proxy`, `prompt_overrides_json`, fee rates, etc.). |
| `data_cache` | TTL JSON cache for market-wide feeds (`cache_key`, `payload_json`, `fetched_at`, `expires_at`). |
| `xr_spatial_widgets` | PICO Spatial XR 45-source anchored widget instances (`source_key`, `scope`, `bind_mode` in `MARKET/FOLLOW_FOCUS/PINNED`, `pinned_symbol`, `template_type`, `anchor_uuid`, `pos_x/y/z`, `rot_pitch/yaw/roll`, `scale`). |

---

## 6.5 PICO OS 6 Spatial XR Presentation Layer (`pico-xr/` & `src/xr_bridge.py`)

- **Monorepo Zero-Duplication Rule**: XR is strictly a spatial presentation layer (`pico-xr/`, package `com.aenua.lightsout.xr`) embedding the exact same Python `src/` engine inside the APK via **Chaquopy (Python 3.12)** and calling `src/xr_bridge.py` (`call_json(action, payload_json)` on a single persistent background `asyncio` loop). Never duplicate financial calculations, `T+1` math, or debate prompts in Kotlin.
- **3-Tab Native Spatial Architecture** (driven by a floating `#1C1C1E` `Augment` dark tab bar `[ 自选 | 推演 | 空间组件 ]` above `CenterMarketWindow`):
  1. **Tab 1 `自选` (Default Shared Space 3-Screen Cockpit)**: Auto-opens `LeftWatchlistWindow` (`330×820 dp`, long-press drag-to-reorder across A-Share, STAR, NEEQ & HKEX stocks), `CenterMarketWindow` (`1280×820 dp` up to `1800 dp` dynamic vertical multi-stock stacking with a shared master timeline range slider), and `RightNewsWindow` (`380×820 dp` announcements, stock news & 7×24 CLS telegraph).
  2. **Tab 2 `推演` (`ImmersiveDebateStage`)**: Transitions into a darkened immersive spotlight scene (`Brightness.Dark` + theatrical dark dome preserving real hands) with frameless standalone desktop `.pred-card`s at **`40 cm` (`0.40 m`)** direct finger-poke reach (`+` launch card -> adjacent rising-liquid running card -> completed history cards -> near-ground editorial report popup) under an **overhead volumetric spotlight beam** reacting to the verdict (brightens on bullish, extinguishes on bearish, flickers like a broken bulb on volatile/neutral).
  3. **Tab 3 `空间组件` (`MixedResearchStage`)**: Normal bright real-world VST (`StageStyle.Mixed`) where users can pick any stock's **45-source mini-cards** (`12` market-wide + `33` stock-level across multiple stocks), freely drag them in 3D room coordinates, and pin them in space (`WorldAnchor` + SQLite pose persistence).
- **SpatialUI Hard Constraint**: Inside `pico-xr/`, all 2D UI uses `com.pico.spatial.ui.design.*` wrapped in `PicoTheme`; `androidx.compose.material*` is forbidden. See `pico-xr/AGENTS.md`.

---

## 7. Mandatory Verification Checklist Before Committing Changes

Whenever an AI agent modifies backend Python or frontend static assets:

1. **Frontend JS Syntax & Cache Busting**:
   - Bump `?v=YYYYMMDD...` on both `static/styles.css` and `static/app.js` in `src/app/static/index.html` whenever `styles.css` or `app.js` is edited.
   - Run: `node --check src/app/static/app.js`
2. **Backend Automated Test Suite**:
   - Run: `python -m pytest -q` (must pass all tests with zero regressions across symbols, portfolio `T+1` math, indicators, multi-provider clients, usage ledger, debate verifiers, midweek guardrails, and review memory falsification).
3. **Secret & Runtime Hygiene**:
   - Never stage or commit `data/app.db`, `.env`, API keys (`AIza*`, `sk-*`), or `__pycache__/`.
