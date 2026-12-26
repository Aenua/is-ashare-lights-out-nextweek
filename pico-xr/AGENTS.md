# LightsOutXR (`大A下周关灯吗` — PICO OS 6 Spatial App, `V1.0.1`)

## 1. What This Project Does

`pico-xr/` (`com.aenua.lightsout.xr`) is the **PICO OS 6 Native Spatial Computing Application** presentation layer inside the `is-ashare-lights-out-nextweek` monorepo, kept in lockstep with the standalone publishing repository [Aenua/is-ashare-lights-out-nextweek-xr](https://github.com/Aenua/is-ashare-lights-out-nextweek-xr).

- **Shared Embedded Python Core (Zero Host-Python Build)**: Packages the repository's shared `../src` Python engine (`syncPythonCore`) alongside the 8 vendored pure-Python runtime packages (`httpx`, `httpcore`, `h11`, `anyio`, `idna`, `certifi`, `dotenv`, `typing_extensions`) directly into the APK via **Chaquopy (Python 3.12)** with `pyc { src = false }`. Any change to the 45-source market fetcher (`src/data/market_intel.py`), multi-market quote/K-line fetchers (`src/data/symbols.py`, `quotes.py`, `kline.py`), `StressTest-Bayesian-V3.2` deliberation engine (`src/debate/`), `T+1` portfolio ledger (`src/portfolio.py`), or cloud account & deliberation sync (`src/portfolio_sync.py`) automatically takes effect on both Desktop/Web and PICO XR with zero business-logic duplication.
- **Dual-Mode Spatial Architecture** (controlled via the floating `[ 自选 | 推演 ]` top pill + `⚙` settings above `CenterMarketWindow`):
  1. **`自选` (Shared Space Multi-Screen Cockpit)**: Auto-opens `CenterMarketWindow` (`DefaultWindowContainer`, `1..5` curved inner-arc market boards with zero-`Resize` split/merge and off-screen stunt-double vertical multi-stock expansion), `LeftWatchlistWindow` (`Placement.left`, `330×820 dp` with long-press drag-to-reorder/delete and one-click clear), and `RightNewsWindow` (`Placement.right`, `380×820 dp` for announcements, stock news, and CLS `7×24` telegraph).
  2. **`推演` (Full Space 90Hz Surround Constellation & Near-Field Hand-Tracking Stage)**: Enters `ImmersiveDebateStage` (`82%` dimmed VST dome + `UpperLimbRenderMode.Visible`), rendering up to **99 watchlist stocks** as 3D curved weekly-trend cards (`L1 / L2 / L3` layout switcher) plus a chest-level 3-card arc supporting **pinch-free Open-Hand Air Flick** page turning, **index-finger in-box down-press** trigger, and frameless editorial 5-stage prediction reports (`OnlinePredictionReportPanel.kt`).

## 2. Key Files & Responsibilities

- `app/build.gradle.kts` — Spatial SDK BOM `6.3.4`, Chaquopy `3.12` (`pyc { src = false }`), vendored pure-Python `src/main/python` + `syncPythonCore` from `../src`.
- `../src/xr_bridge.py` — Persistent `asyncio` event-loop RPC facade (`call_json(action, payload_json)`) shared with Kotlin (`PythonBridge.kt`), including ~8s per-provider proxy reachability probing, 39-stock / 13-prediction default showcase seed, and cloud account/deliberation delta sync.
- `app/src/main/java/com/aenua/lightsout/xr/Main.kt` — Declares `DefaultWindowContainer`, `LeftWatchlistWindow`, `RightNewsWindow`, and `ImmersiveDebateStage`.
- `app/src/main/java/com/aenua/lightsout/xr/state/WorkbenchStore.kt` & `CockpitSpatialAnchorBridge.kt` — Process-wide `StateFlow<WorkbenchUiState>` coordinating dual-space transitions, multi-board focus & stock stacking, debate polling, cloud account sync, and 90Hz ECS anchor transforms.
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/` — `CenterMarketScreen.kt`, `LeftWatchlistScreen.kt`, and `RightNewsScreen.kt`.
- `app/src/main/java/com/aenua/lightsout/xr/ui/charts/StockSpatialCharts.kt` — Compose `Canvas` K-line (`分时1 / 分时5 / 日线 / 周线 / 月线`, MA5/10/20/60 + prediction corridor), CYQ chip distribution, and timeline range slider (`RED = UP #E25352`, `GREEN = DOWN #2EB86B`).
- `app/src/main/java/com/aenua/lightsout/xr/ui/stage/` — `FullSpaceDebateStageScreen.kt`, `OpenHandAirFlickGesture.kt`, `NearGroundDebatePanels.kt`, and `OnlinePredictionReportPanel.kt`.
- `SKILL.md` & `skills/*/SKILL.md` — Master index and **9 hardware-verified PICO OS 6 Spatial engineering skills**, verified automatically via `scripts/check_skill_anchors.py`.

## 3. Mandatory Engineering Invariants (Hard Constraints)

See [SKILL.md](SKILL.md) for the full symptom router and the **9 modular skills** under `skills/*/SKILL.md`:
1. **Pure SpatialUI Only**: All UI must use `com.pico.spatial.ui.*` wrapped in `PicoTheme { ... }`; `androidx.compose.material*` is strictly forbidden.
2. **Immutable Outer Width & Binary Overlapping Alpha**: Never dynamically resize a visible `Augment`, and keep overlapping `Augment` outer alpha strictly binary (`1.0f` or dormant `0.0f`) to prevent `SPR` 3D depth-buffer VST bleed.
3. **Host Window `FLAG_NOT_TOUCHABLE` & Pulse-Clutch Hand Gestures**: Keep host 2D `Window`s `FLAG_NOT_TOUCHABLE` so Eye-Hand gaze+pinch reaches all spatial boards; preserve `OpenHandAirFlickGesture.kt`'s pulse-clutch air flick and index down-press state machine.
4. **Zero Host-Python Dependency Contract**: Keep pure-Python dependencies vendored under `app/src/main/python/` without Gradle `pip { install(...) }`, and keep `__pycache__` out of git.
5. **A-Share Semantics & Blind-Test Isolation**: Never fork financial or `T+1` math into Kotlin; preserve `RED = UP / GREEN = DOWN` polarity and strict holdings blind isolation across deliberation nodes.

## 4. Build, Test & Run

```powershell
# 1. Verify shared Python core, XR bridge unit tests & skill code anchors
.\.venv\Scripts\python.exe -m pytest -p no:cacheprovider -q
.\.venv\Scripts\python.exe pico-xr\scripts\check_skill_anchors.py

# 2. Build Debug APK (default arm64-v8a for PICO OS 6 headset; add -PtargetAbi=all for Emulator)
Set-Location ".\pico-xr"
.\gradlew.bat assembleDebug
```
