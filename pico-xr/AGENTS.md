# LightsOutXR (`大A下周关灯吗` — PICO OS 6 Spatial App)

## 1. What This Project Does

`pico-xr/` (`com.aenua.lightsout.xr`) is the standalone **PICO OS 6 Native Multi-Screen Spatial Application** presentation layer inside the `is-ashare-lights-out-nextweek` monorepo.

- **Shared Embedded Python Core**: Packages the repository's shared `../src` Python engine directly into the APK via **Chaquopy (Python 3.12)**. Any change to the 45-source market fetcher (`src/data/market_intel.py`), multi-market symbol/quote/K-line fetchers (`src/data/symbols.py`, `quotes.py`, `kline.py` covering SSE/SZSE/STAR/BSE/NEEQ/HKEX), 2-round adversarial debate engine (`src/engine/`), `T+1` portfolio ledger (`src/portfolio/tracker.py`), or 10 prompt specs (`src/llm/prompts.py`) automatically takes effect on both Desktop/Web and PICO XR with zero business-logic duplication.
- **3-Tab Spatial Architecture** (controlled via the floating charcoal-dark `Augment` tab bar `[ 自选 | 推演 | 空间组件 ]` above `CenterMarketWindow`):
  1. **Tab 1 — `自选` (Default Shared Space 3-Screen Cockpit)**: Auto-opens `CenterMarketWindow` (`DefaultWindowContainer`, `1280×820 dp`, dynamically growing up to `1800 dp` when stacking multiple fixed-height stock charts top-to-bottom with a shared master timeline slider), `LeftWatchlistWindow` (`Placement.left`, `330×820 dp` with long-press vertical drag-to-reorder), and `RightNewsWindow` (`Placement.right`, `380×820 dp`). Closing the center window synchronously closes all companion containers.
  2. **Tab 2 — `推演` (Darkened Immersive Spotlight Stage)**: Transitions into `ImmersiveDebateStage` (`Brightness.Dark` + theatrical room dimming + `UpperLimbRenderMode.Visible`) placing standalone frameless desktop `.pred-card`s at **`40 cm` (`0.40 m`)** direct finger-poke reach (`+` launch card, rising-liquid running card, and completed prediction cards opening a near-ground editorial report popup) beneath an **overhead volumetric spotlight beam** whose light brightens on bullish verdicts, extinguishes on bearish verdicts, and flickers like a faulty bulb on volatile/neutral verdicts.
  3. **Tab 3 — `空间组件` (Normal Real-World VST Spatial Widgets)**: Opens `MixedResearchStage` (`StageStyle.Mixed`) in normal bright VST, allowing up to **45 spatially anchored mini-cards** across different stocks (`PINNED` to any watchlist stock, `FOLLOW_FOCUS`, or `GLOBAL` market sources) with free 3D spatial dragging and `WorldAnchor` + SQLite 3D pose persistence.

## 2. Key Files & Responsibilities

- `app/build.gradle.kts` — Configures Spatial SDK BOM `6.3.4`, Chaquopy `17.2.0` (`arm64-v8a` + `x86_64`), and `syncPythonCore` task syncing `../src` (excluding `app/static/**` and `app/server.py`).
- `../src/xr_bridge.py` — Persistent `asyncio` event-loop RPC facade (`call_json(action, payload_json)`) shared with Kotlin (`PythonBridge.kt`), preserving Eastmoney `push2` `Semaphore(2)` throttling and the 6-template 45-source widget normalizer.
- `app/src/main/java/com/aenua/lightsout/xr/Main.kt` — Declares `DefaultWindowContainer`, `LeftWatchlistWindow`, `RightNewsWindow`, `ImmersiveDebateStage`, and `MixedResearchStage`.
- `app/src/main/java/com/aenua/lightsout/xr/state/WorkbenchStore.kt` — Process-wide `StateFlow<WorkbenchUiState>` coordinating 3-tab container transitions (`minimizeWindowContainer` / `restoreWindowContainer` / `openStage`), focus & multi-stock selection, watchlist reordering, debate polling, and widget pose updates.
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/` — `CenterMarketScreen.kt` (including floating top `Augment` tab bar), `LeftWatchlistScreen.kt`, and `RightNewsScreen.kt`.
- `app/src/main/java/com/aenua/lightsout/xr/ui/charts/StockSpatialCharts.kt` — Custom Compose `Canvas` K-line (MA5/10/20/60 + `Judge R2` support/resistance & expected volatility band), multi-day 1m/5m intraday quote, CYQ chip distribution charts, and wide-grab timeline range slider (`RED = UP #E25352`, `GREEN = DOWN #2EB86B`).
- `app/src/main/java/com/aenua/lightsout/xr/ui/stage/` — `ImmersiveDebateStageScreen.kt` (`40 cm` frameless cards + overhead verdict spotlight), `MixedResearchStageScreen.kt` (normal VST 45-source multi-stock widgets), and `NearGroundDebatePanels.kt` (1:1 desktop playing-card animations & `#prediction-report-view` editorial dossier).
- `app/src/main/java/com/aenua/lightsout/xr/ui/widgets/SpatialSourceWidgets.kt` & `anchor/SpatialAnchorCoordinator.kt` — Multi-stock 45-source spatial widget picker, 6 universal templates, 3D spatial drag, and `WorldTrackingManager` hardware anchor persistence.

## 3. Mandatory SpatialUI-Only & Multi-Window Compositor Rules (Hard Constraints)

- **All 2D UI must use PICO SpatialUI (`com.pico.spatial.ui.design.*`)** and every container root (`DefaultWindowContainer`, `WindowContainer`, `Stage`) must be wrapped in `PicoTheme { ... }`.
- **Material / Material3 is strictly forbidden**: Never add or import `androidx.compose.material`, `androidx.compose.material3`, `MaterialTheme`, or `Scaffold`.
- **Zero-Jitter & Zero-VST-Bleed Multi-Window Choreography** (see `SKILL.md` in this directory, the 5 modular skills under `skills/*/SKILL.md`, and `../.agents/skills/pico-spatial-window-choreography/SKILL.md`): Never dynamically resize a visible `Augment` (`PXR-HWUI: Resize`), never crossfade overlapping `Augment`s with `0 < windowAlpha < 1` (`SPR-SpriteSurface` `DepthWrite = ON` depth-buffer VST hole), never pass conditional inline lambdas inside `key(slot.instanceKey)` (Compose Slot-Table shift destroying `SpatialWindow`s), keep chart-bearing `graphicsLayer`s at fixed bounds with `CompositingStrategy.Offscreen`, and keep `focusable = true` strictly limited to text-input panels (`0` `SPR-Page: rebuild page` `BufferQueue` teardowns).
- **Preserve Core A-Share Invariants** (see root `../SKILL.md`): Never fork financial or `T+1` calculations into Kotlin; always keep `RED = UP / GREEN = DOWN` semantics and blind-test isolation.

## 4. Build, Test & Run

```powershell
# 1. Verify shared Python core & XR bridge unit tests from monorepo root
.\.venv\Scripts\python.exe -m pytest -p no:cacheprovider -q

# 2. Build Debug APK (arm64-v8a for PICO OS 6 headset + x86_64 for PICO OS 6.3 Emulator)
$env:JAVA_HOME = "<path-to-jdk-21>"
$env:ANDROID_HOME = "<path-to-android-sdk>"
Set-Location ".\pico-xr"
.\gradlew.bat assembleDebug
```
