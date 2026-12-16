---
name: pico-spatial-window-choreography
description: >-
  Hardware-verified PICO OS 6 SpatialUI multi-window (`Augment` / `SpatialWindow`)
  choreography specification for eliminating `PXR-HWUI: Resize` UV convulsions,
  `SPR-SpriteSurface` 3D depth-buffer VST passthrough bleed, `SPR-Page: rebuild page`
  focus-switch `BufferQueue` teardowns, and cross-Dialog VSync commit flashes at 90Hz.
---

# PICO OS 6 SpatialUI Multi-Window Zero-Jitter & Zero-VST-Bleed Specification (`SKILL.md`)

This document captures the hardware-verified architecture and compositor rules discovered on **PICO Space Pro (PICO OS 6 / Spatial SDK `6.3.4`, 90Hz VST Shared Space)** while engineering the `1 ↔ 2 ↔ 5` multi-board spatial cockpit in `com.aenua.lightsout.xr` (`app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt`).

Read this specification before designing, animating, resizing, crossfading, pooling, or debugging multiple `Augment` / `SpatialWindow` surfaces on PICO OS 6.

---

## 1. The 4 Hardware Laws of the PICO OS 6 `SPR` & `PXR-HWUI` Compositor

On PICO OS 6 Shared Space, every `Augment` creates an independent Android `Dialog` backed by its own `ViewRootImpl`, `PXR-HWUI` swapchain, `BufferQueue`, and 3D `SPR-SpriteSurface` quad inside `com.pico.spatial.runtime`. Four low-level compositor behaviors break standard 2D Android/Compose animation techniques:

### Law 1 — `PXR-HWUI: Resize` Causes a 2–4 VSync UV Texture Stretch (`22–45 ms`)
- When an `Augment`'s outer pixel width or height changes dynamically (e.g., `1280.dp ↔ 780.dp` or per-frame height interpolation), `SpaceWindowManager` updates the 3D quad geometry on **Frame 0**, while `PXR-HWUI` takes **2–4 VSyncs** to allocate and submit the newly sized swapchain buffer.
- During those 2–4 VSyncs, `SPR` stretches or squashes the **old texture (`UV [0..1]`)** across the **new 3D quad**, producing a violent horizontal/vertical convulsion (`抽搐`).
- **Mandate**: Every `Augment` instance must preserve an **immutable outer width** for its entire lifetime (e.g., `1280.dp` `@wide` vs `780.dp` `@multi`), and vertical dynamic expansion must use discrete **step-envelope bounds** rather than per-frame outer resizing.

### Law 2 — `SPR-SpriteSurface` Unsorted 3D Depth-Buffer Occlusion Punches Holes to Raw VST
- `SPR` renders `Augment` quads in **`WindowManager` window-list order** (not per-frame back-to-front Z-sorted) with **both `DepthTest = ON` and `DepthWrite = ON`** over the live VST camera feed.
- **Fatal Consequence**: Whenever a foreground `Augment` at `z_front` is drawn **before** an overlapping background `Augment` at `z_back < z_front`:
  1. The foreground quad writes `z_front` across its entire rectangular bounds into the hardware 3D depth buffer — **even where its pixels are semi-transparent (`0 < windowAlpha < 1`) or completely transparent (`alpha == 0`, such as top layout padding)!**
  2. When `SPR` subsequently draws the `100%`-opaque background `Augment` at `z_back`, the GPU depth test (`z_back < z_front`) **rejects 100% of the background window's pixels**.
  3. The headset displays `alpha_front * FrontColor + (1 - alpha_front) * RAW_VST_PASSTHROUGH` — slicing a real-world VST hole straight through solid UI (`一瞬间切到 VST`).
- **Mandate**:
  - **Never** crossfade two overlapping `Augment` windows using outer `0 < windowAlpha < 1`.
  - **Never** embed transparent spacer strips (e.g., a `74.dp` floating tab margin) inside an `Augment` that can overlap another `Augment`.
  - Keep every overlapping foreground `Augment` strictly **`windowAlpha == 1.0f` (100% opaque)** or **`0.0f` parked behind active windows (`z_parked < z_active`)**, and perform any cross-size visual dissolve **inside a single `Augment`'s 2D Skia/Compose canvas**.

### Law 3 — Focus Churn & `FLAG_NOT_FOCUSABLE` Mutations Tear Down the `BufferQueue`
- Setting `Augment(..., focusable = true)` on non-text-input panels triggers `WindowManager.updateFocusedWindow` + `PicoKeyboard` IME session resets whenever the user gaze-pinches between panels.
- Manually mutating `WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE` (`0x8`) inside a Compose `SideEffect` fights `DialogWrapper.updateParameters` inside `com.pico.spatial.ui:foundation` (which calls `clearFlags(8)` / `addFlags(8)` on every update).
- Both actions force `com.pico.spatial.runtime` to destroy and recreate the window surface:
  - `SPR-Page: [BufferQueueReleaseDiag] rebuild page`
  - `SPR-SpriteRenderable: surfaceLowQ texture is null, use transparent texture instead`
  - Result: the entire window vanishes to **raw VST passthrough for 1–2 frames (`11–22 ms`)**.
- **Mandate**: Set `focusable = true` **only** on panels that contain an active keyboard `TextField` (e.g., `LeftWatchlistScreen` search input and `IsolatedCockpitModalHost`). Keep all other interactive panels `focusable = false` (they still receive 100% of gaze-pinch, hover, scroll, and drag pointer events!), and only toggle `FLAG_NOT_TOUCHABLE` in `SideEffect`.

### Law 4 — Cross-`Dialog` Asynchronous `BufferQueue` Commit Skew (`1–3 VSyncs`)
- Because each `Augment` runs an independent `RenderThread` -> `BufferQueue` -> `SPR` pipeline, flipping Window A `1.0f → 0.0f` on the exact same Compose frame (`t = 0` or `t = 1`) that Window B flips `0.0f → 1.0f` frequently leaves **1–3 VSync frames (`11–33 ms` at 90Hz)** where Window A has hidden before Window B's newly awakened buffer is latched by `SPR`.
- **Mandate**: Always bridge cross-window handoffs with a **`9–14` VSync binary `1.0f` opaque overlap hold** where the backing `1.0f` window stays at `z_back` behind the `1.0f` front windows across the commit boundary.

### Law 5 — `WorldScale.Dynamic` Effective Eye-Pivot Radius (`R_eye ≈ 1820 dp`, Right-Handed `+Y = Up` Yaw)
- On PICO OS 6 `SPR`, `Augment` `Rotation3D(degree, RotationAxis3D.Y)` uses **right-handed `+Y = Up`** (`left-side panels > 0`, `right-side panels < 0` to face inward toward `x = 0`), while `WorldScale.Dynamic` scales Planar windows around a seated viewing sphere of **`R_eye ≈ 1820 dp` (~1.32 m)** (NOT `lengthToDp(2.35m) ≈ 3400 dp`!).
- **Fatal Consequence**: Using `r = 3400 dp` under-rotates 2–5 boards by nearly **2×**, stretching 3–5 boards into a flat billboard wall whose outer panels face past the user's shoulders instead of toward their eyes.
- **Mandate**: Size the concave tangent-arc viewing radius to **`r ≈ 1820 dp` (`coerceIn(1700f, 1980f)`)** with **`+yawDeg > 0` on left-side panels (`x < 0`)** and **`-yawDeg < 0` on right-side panels (`x > 0`)** (`2 boards: ±12.3°`, `3 boards: 0° / ±24.7°`, `5 boards: 0° / ±24.7° / ±49.3°`, rails `±66.8°`) so every board (`1..5`) and both side rails point their surface normal directly at the wearer's eyes with `0.0 dp` seam step.

### Law 6 — Kotlin 2.0 Compose Compiler Conditional-Lambda Slot-Table Shift Destroys `SpatialWindow`s
- Passing a conditional inline lambda (`onHeight = if (cond) { { ... } } else null`) to a `@Composable` inside `key(slot.instanceKey)` makes Kotlin 2.0's Compose compiler emit `Composer.startReplaceGroup(5004770)` **only inside the `if` branch** while jumping directly to `aconst_null` in the `else` branch.
- **Fatal Consequence**: Whenever `cond` flips during `1 → 2` or `2 → 1` (e.g., `isDormantHidden` or `isOutgoing` toggles), the movable group's Slot Table shifts, causing Compose to **dispose and cold-recreate all child `Augment` `Dialog`s (`[SpatialWindow] destroy` + `[SpatialWindow] firstCreate`, ~330 ms main/RenderThread stall!)** on every click.
- **Mandate**: Inside `key(slot.instanceKey)`, pass **only stable value/state arguments** (e.g., `firstBoardLiveHeightState: MutableFloatState` + `reportFirstBoardHeight: Boolean`) — never conditional lambdas (`if (...) { ... } else null`). Verify with `javap -c -p` that `startMovableGroup` calls the slot `@Composable` with zero branching `startReplaceGroup` instructions in between.

---

## 2. The 6-Part Zero-VST-Bleed Architecture

```mermaid
flowchart TD
    subgraph Cockpit["CenterMarketScreen Cockpit (90Hz Single Choreographer Clock)"]
        Tab["Floating Top Tab Augment\n(focusable = false, z = board1.z + 1.8dp)\nZero transparent padding on board quads"]
        Left["Left Watchlist Augment\n(330dp immutable, focusable = true)\nSole permanent IME focus owner"]
        Wide["Resident @wide Augment\n(1280dp immutable, focusable = false)\nBinary alpha ONLY: 1.0f @ z=14dp OR 0.0f @ z=6dp"]
        WingL["Resident @multi_0 Left Wing\n(780dp immutable, focusable = false)\n100% opaque #1C1C1E shell + 2D aligned 1280dp slice"]
        WingR["Resident @multi_1 Right Wing\n(780dp immutable, focusable = false)\n100% opaque #1C1C1E shell + 2D aligned 1280dp slice"]
        Right["Right News Augment\n(380dp immutable, focusable = false)"]
    end
    Wide ---|"1->2: Holds alpha=1f @ z=14dp for 10 VSyncs (t<0.16)\n2->1: Wakes alpha=1f @ z=14dp 14 VSyncs early (t>=0.78)"| WingL
    Wide ---|"Covered 100% by [-640..+640dp] opaque wings"| WingR
```

### 2.1 Immutable-Width Resident `Augment` Pool (`DORMANT_HIDDEN` at `z = 6.0.dp`)
1. **Never cold-create (`Dialog.show()`) or destroy (`Dialog.dismiss()`) primary `1 ↔ 2` windows mid-transition.** Keep three permanent resident slots mounted under stable Compose `key(slot.instanceKey)` keys:
   - `RESIDENT_WIDE_INSTANCE_KEY` (`1280.dp` immutable `@wide`)
   - `RESIDENT_MULTI_SLOT_0_KEY` (`780.dp` immutable left `@multi` wing)
   - `RESIDENT_MULTI_SLOT_1_KEY` (`780.dp` immutable right `@multi` wing)
   - Additional boards `3..5` allocate fixed `780.dp` `"$boardId@multi"` keys that enter/exit into non-overlapping outer tangent-arc slots.
2. **Zero-Cost Sleeping State (`DORMANT_HIDDEN`)**:
   - Park unused resident slots at `alpha = 0f` and **`z = 6.0.dp` (`DORMANT_PARKED_Z_DP < 14.0.dp`)** with `FLAG_NOT_TOUCHABLE` enabled. Parking strictly behind active windows (`z >= 14.0.dp`) guarantees an invisible sleeping quad can never depth-occlude an active window even for a single VSync.
   - Skip `glideProgressState.value` reads and suspend `StateFlow` collection (`if (isDormantHidden) return@LaunchedEffect`) while parked (`0` CPU/GPU recompositions when idle), and refresh state synchronously during Frame-0 composition upon wake-up.
3. **Permanent `.graphicsLayer` Attachment**:
   - Keep `.graphicsLayer { alpha = ...; scaleX = ...; scaleY = ... }` permanently attached across `STEADY_GLIDE`, transitions, and `DORMANT_HIDDEN` so `PXR-HWUI` never stalls Frame 0 allocating an ~18 MB offscreen `RenderNode`.

### 2.2 Opaque Outer Wings + In-Wing 2D Skia `SRC_OVER` Crossfade (`1 ↔ 2` Split & Merge)

To morph cleanly between one `1280.dp` board (`[-640..+640 dp]`) and two `780.dp` boards (`[-788..-8 dp]` and `[+8..+788 dp]`) without resizing any window or using 3D window alpha:

1. **Exact Edge-Aligned Dock Geometry**:
   $$\Delta x_{\text{dock}} = \pm \frac{W_{\text{wide}} - W_{\text{multi}}}{2} = \pm \frac{1280 - 780}{2} = \pm 250\text{ dp}$$
   - Left `780.dp` wing centered at `x = -250.dp, z = 16.4.dp` spans `[-640..+140 dp]`.
   - Right `780.dp` wing centered at `x = +250.dp, z = 15.2.dp` spans `[-140..+640 dp]`.
   - Together, the two docked wings cover **`[-640..+640 dp]` — exact 1:1 pixel parity with the `1280.dp` `@wide` board!** Their central `[-140..+140 dp]` overlap is cleanly stratified in Z (`16.4.dp > 15.2.dp > 14.0.dp`) with zero Z-fighting.

2. **In-Wing 2D Porter-Duff `SRC_OVER` Guarantee (`alpha_out == 1.000f`)**:
   - Both wings maintain **outer `windowAlpha == 1.0f`** over an opaque `#1C1C1E` card background across the entire `680 ms` flight.
   - Inside each `780.dp` wing's 2D Compose `Box(Modifier.clip(RoundedCornerShape(32.dp)).background(AppColors.bgCanvas))`:
     - **Bottom 2D Layer**: The `1280.dp` `@wide` board rendered at `alpha = 1.0f`, clipped to the wing's `780.dp` viewport and aligned to the wing's outer border so the left wing shows `[0..780 dp]` of the `1280.dp` board and the right wing shows `[500..1280 dp]`:
       ```kotlin
       // CRITICAL: Use wrapContentWidth(unbounded = true), NEVER requiredWidth(1280.dp)
       // (requiredWidth forcibly centers oversized children at -250.dp regardless of Box alignment!)
       Box(
           modifier = Modifier
               .fillMaxHeight()
               .wrapContentWidth(
                   align = if (isLeftMorphWing) Alignment.Start else Alignment.End,
                   unbounded = true,
               )
               .width(SINGLE_BOARD_WIDTH), // 1280.dp
       ) {
           MarketBoardCard(/* 1280.dp wide snapshot, isBoardActive = false */)
       }
       ```
     - **Passive Pointer & Semantics Shield**: Immediately cover the `1280.dp` backdrop layer with `.clearAndSetSemantics {}` and a passive touch-consuming `Box` (`awaitFirstDown(requireUnconsumed = false).consume()`) so taps on non-interactive background areas of the `780.dp` foreground card never fall through to buttons on the pre-warmed `1280.dp` backdrop.
     - **Top 2D Layer**: The `780.dp` multi-board card rendered with `graphicsLayer { alpha = 1f - wideSliceAlpha }`, where `wideSliceAlpha` uses a zero-slope cosine S-curve (`f(u) = 0.5f * (1f - cos(PI * u))`, `f'(0) = f'(1) = 0`):
       - **`1 → 2` (`SPLIT_WING_FROM_WIDE`)**: Wings wake at `x = ±250.dp` showing 100% of their aligned `1280.dp` slices (`wideSliceAlpha = 1 → 0` over `t ∈ [0, 0.42]`, so `780.dp` UI fades `0 → 1`) while gliding outward along `SoftSpatialGlideEasing` to `x ≈ ±398.dp`.
       - **`2 → 1` (`MERGE_WING_TO_WIDE`)**: Wings glide inward from `x ≈ ±398.dp` to `x = ±250.dp` while `wideSliceAlpha` rises `0 → 1` over `t ∈ [0.24, 0.76]` (`780.dp` UI dissolves `1 → 0` into the unified `1280.dp` survivor layout). By `t = 0.78`, both docked wings already display an exact pixel-identical `1280.dp` board!
   - Because Skia composites `780.dp` (`alpha = 1 - w`) over `1280.dp` (`alpha = 1`) over `#1C1C1E` (`alpha = 1`) **inside one 2D buffer** before `SPR` ever sees the texture:
     $$\alpha_{\text{composite}} = (1 - w) + 1.0 \cdot w = 1.000\quad \forall (x, y), \forall t \in [0, 1]$$
     `SPR`'s 3D depth buffer receives a **100% solid opaque texture** on every single frame — **0.00% VST passthrough bleed is mathematically guaranteed.**

### 2.3 Binary Opaque Backing Overlap Timeline (`0` VSync Commit Gaps)

| Phase (`680 ms` @ 90Hz ≈ 61 VSyncs) | `1 → 2` Split (`HOLD_WIDE_BACKING_OUT` + `SPLIT_WING_FROM_WIDE`) | `2 → 1` Merge (`MERGE_WING_TO_WIDE` + `PREPARE_WIDE_BACKING_IN`) |
| :--- | :--- | :--- |
| **`t ∈ [0.00, 0.16)`** (~10 VSyncs) | Front `780.dp` wings wake at `alpha = 1.0f` (`z = 16.4 / 15.2.dp`) at `±250.dp` and begin peeling outward; `@wide` **holds `alpha = 1.0f` at `z = 14.0.dp`** behind them so any 1–3 VSync wing buffer-latch delay still shows solid `@wide` UI instead of VST. | Front `780.dp` wings (`alpha = 1.0f`) begin gliding inward from `±398.dp`; `@wide` remains parked at `alpha = 0.0f, z = 6.0.dp`. |
| **`t ∈ [0.16, 0.78)`** (~38 VSyncs) | `@wide` switches atomically to `alpha = 0.0f, z = 6.0.dp`; wings complete their 2D `1280 → 780.dp` crossfade at `t = 0.42` and finish gliding to `±398.dp`. | Wings crossfade their 2D canvas from `780.dp` into the aligned `1280.dp` survivor slices (`t ∈ [0.24, 0.76]`) while converging onto `±250.dp` (`[-642..+642 dp]`). |
| **`t ∈ [0.78, 1.00]`** (~14 VSyncs) | Wings settle smoothly onto final 2-board tangent-arc poses (`±398.dp, yaw = ±6.76°`). | `@wide` **wakes early to `alpha = 1.0f` at `z = 14.0.dp`** while 100% covered by the `1.0f` docked wings (`[-642..+642] ⊇ [-640..+640]`). By `t = 1.0`, `@wide`'s buffer is already committed on screen, so parking both wings to `alpha = 0.0f, z = 6.0.dp` is completely invisible! |

### 2.4 Dedicated Floating `Augment` for External Chrome (`SpatialDarkTopTabBar`)
- **Problem**: Placing a floating top bar `[ 自选 | 推演 ]` inside Board 1's `Augment` forces every board `Augment` to carry a `74.dp` transparent top layout strip so top borders align. During `1 ↔ 2` or `2 ↔ 3`, any front board's `74.dp` transparent strip writes `z_front` into `SPR`'s depth buffer and **slices off the top `74.dp` of any taller multi-stock board behind it to raw VST**, while also creating duplicate top-bar ghosts when Board 1 closes (`2 → 1`).
- **Solution**: Extract `SpatialDarkTopTabBar` into its own compact floating `GlidingSpatialAugmentPanel` (`focusable = false`, `z = firstBoard.z + 1.8.dp`, `yOffsetDp = -(firstBoardVisualHeightDp * 0.5f + 45.dp)`). Every market board `Augment` becomes a **100% edge-to-edge opaque rounded card** with zero transparent exterior padding.

### 2.5 Circumscribed Edge-to-Edge Tangent Arc (`2..5` Boards), Off-Screen Ping-Pong Vertical Resize (`0..12` Stocks), & Heterogeneous-Height `1 ↔ 2` Morph
- **Horizontal Concave Arc (`computeTangentCockpitLayout`)**: Chain adjacent windows edge-to-edge around the user's `WorldScale.Dynamic` seated viewing sphere (`r ≈ 1820.dp`, `stepTurn = 2 * atan((w + g) / (2 * R))`), applying **`+yawDeg` on left-side panels and `-yawDeg` on right-side panels** (`Law 5`). Every seam maintains **`0.0.dp` Z-step protrusion** and every panel faces directly toward the wearer's eyes across `1..5` boards.
- **Vertical Multi-Stock Growth Without Visible `PXR-HWUI: Resize` (`PingPongMarketBoardSlot`)**:
  - **Tier 1 (`0 ↔ 1 ↔ 2` Stocks — Zero Outer Height Change)**: Size multi-stock cells at `303.dp` (`202 + 303×2 + 12 = 820.dp == SINGLE_STOCK_SHELL_HEIGHT`) and crossfade `"empty" ↔ "single" ↔ "multi"` in 2D Skia (`~230 ms`), keeping `0..2` stocks permanently at tight `820.dp` so PICO OS 6's native `WorldSpaceNative: CaptionBar::setTransformByBoundingBox` bottom **Window Caption Bar** (`-0.3696 m`) hugs `820.dp`.
  - **Tier 2 (`2 ↔ 3 ↔ 4 ↔ 5+` Stocks — Measured-Layout Off-Screen Stunt-Double Ping-Pong)**:
    - **Golden Invariant**: An `Augment` shell is strictly forbidden from mutating its outer `Window` height while `windowAlpha > 0f`, and all hidden standby shells must stay pinned to a constant `STATIC_DORMANT_PARKED_POSE` (`0` `DialogWrapper.updateParameters` / `ImeTracker` IPCs).
    - **Shared `BoardModeChoreographer`**: Both shells of a slot MUST share one `BoardModeChoreographer` stored in `BoardVisualSession`; per-shell `remember` causes a waking standby shell to replay a stale `"single" → "multi"` hero-chart flash on `2 → 3` stocks.
    - **Growing (`820 → 1135 → 1450 → 1768.dp`)**: All `Augment` `Dialog`s share one `RenderThread`. The standby shell (`alpha = 0f, z = 6.0.dp`) sets `targetOuterH`, waits until `onSizeChanged` confirms `abs(measuredHeightPx - expectedPx) <= 4` **plus 7 VSyncs (~78 ms)** for Vulkan swapchain commit, aligns pending stock-row reveal timestamps, and promotes at **`zBoost = 0f`** (never shifting in Z!) while the retiring shell steps back `-0.45.dp` for 6 VSyncs and hides **without resizing mid-animation** (eliminating mid-glide `RenderThread` stalls!).
    - **Shrinking (`1768 → 1450 → 1135 → 820.dp`)**: The active shell **first** animates its inner 2D Skia card down (`540 ms`, `0` outer resize during motion!), then promotes the tight `targetOuterH` standby shell (`0` resize if standby kept its prior smaller size!) and trims the retired tall shell after `+160 ms` idle so `WorldSpaceNative` lifts the Caption Bar smoothly.
  - **Tier 3 (`1 ↔ 2` Boards When Board 1 Has `3..5` Stocks — Zero-Resize Pre-Warmed `H_max` Envelope + Layout-Phase 2D Wing Morph)**:
    - Because `WorldSpaceNative` positions the native Caption Bar from the `max(height)` AABB of all mounted `SpaceWindow`s in the container, pre-warming dormant `@wide`, `@multi_0`, and `@multi_1` to `H_max` during post-animation idle (`+740 ms / +880 ms`) when `boardCount <= 2` causes **0 mm** of Caption Bar movement while allowing **both `1 → 2` and `2 → 1` with 3–5 stocks to execute with `0` `PXR-HWUI: Resize`s**!
    - **Taller-Wing-In-Front Z Rule (`Law 2` Proof)**: Always assign the taller wing (`H_own` larger, resolved across live + cached outgoing boards) to `EDGE_DOCK_FRONT_Z_DP` (`16.4.dp`) and the shorter wing to `EDGE_DOCK_BACK_Z_DP` (`15.2.dp`). Since `visualHeight(left, t) - visualHeight(right, t)` preserves constant sign across all `t ∈ [0, 1]`, the front wing's opaque card is always `>=` the back wing's card (`0%` transparent-margin depth occlusion!).
    - **Zero-Recomposition `Modifier.layout` Wing Height Morph**: Read `glideProgressState.value` for `computeWingVisualCardHeightAt` (`SPLIT: t = 0.18..0.78`, `MERGE: t = 0.10..0.72`) strictly inside `Modifier.layout` (never in Composition!) and wrap the `1280.dp` wide backdrop in `Modifier.wrapContentSize(align = CenterStart / CenterEnd, unbounded = true).size(1280.dp, wideCardHeightDp)` so all multi-stock K-line charts do **0 recompositions and 0 re-measurements** across all 61 frames (`90/90 FPS`, `0` `APP_2D_JANK`).

---

## 3. Anti-Patterns Hall of Shame (Never Re-Introduce)

| Tempting Pattern | Exact Failure Mode on PICO OS 6 Hardware | Required Replacement |
| :--- | :--- | :--- |
| Animating or toggling an `Augment`'s `Modifier.width(1280.dp ↔ 780.dp)` in place | `PXR-HWUI: Resize` lags `SpaceWindowManager` by 2–4 VSyncs, stretching the old `UV [0..1]` texture violently across the new quad. | Separate immutable-width `@wide` (`1280.dp`) and `@multi` (`780.dp`) resident `Augment` instances. |
| Crossfading overlapping `Augment`s with `0 < graphicsLayer.alpha < 1` | `SPR-SpriteSurface` writes `z_front` with `DepthWrite = ON`; when drawn before the back window, GPU depth-test discards the solid back window and blends front UI directly over **raw VST camera**. | Keep outer `windowAlpha` strictly binary (`1.0f` or `0.0f` parked at `z = 6.0.dp`); crossfade inside one window's 2D Skia canvas over `#1C1C1E`. |
| Crossing two `Augment` Z-planes (`z: 14 → 6` while incoming moves `z: 6 → 14`) | When rotated by `yawDeg != 0`, intersecting 3D planes slice through each other along a moving vertical Z-buffer seam. | Keep strict Z-stratification (`z_left_wing = 16.4 > z_right_wing = 15.2 > z_wide = 14.0 > z_dormant = 6.0`). |
| Setting `focusable = true` on all `Augment`s or toggling `FLAG_NOT_FOCUSABLE` in `SideEffect` | Gaze-pinch focus switches & `DialogWrapper` flag ping-pong trigger `SPR-Page: rebuild page` (`surfaceLowQ texture is null`), flashing raw VST for 1–2 frames. | `focusable = true` **only** on panels with text inputs (`LeftWatchlistScreen`, modals); `focusable = false` everywhere else; mutate only `FLAG_NOT_TOUCHABLE`. |
| Using `Modifier.requiredWidth(1280.dp)` to render the wide slice inside a `780.dp` wing | Compose's `requiredWidth` centers oversized children (`offset = -250.dp`), showing `[250..1030 dp]` on both wings instead of `[0..780 dp]` and `[500..1280 dp]`. | Use `Modifier.wrapContentSize(align = Alignment.CenterStart / CenterEnd, unbounded = true).size(1280.dp, wideCardHeightDp)`. |
| Passing conditional inline lambdas (`if (cond) { { ... } } else null`) inside `key(slot.instanceKey)` | Kotlin 2.0's Compose compiler emits an asymmetric `startReplaceGroup` only in the `if` branch, shifting the movable group's Slot Table and cold-recreating (`destroy` + `firstCreate`, ~330 ms freeze) all child `SpatialWindow`s on `1 ↔ 2`. | Pass stable `MutableFloatState` + plain `Boolean` flags; verify zero branching `startReplaceGroup` after `startMovableGroup` via `javap -c -p`. |
| Resizing the retired ping-pong shell mid-animation or reading `glideProgressState` in Composition for height morphs | All `Augment` `Dialog`s share one `RenderThread` (`PXR-HWUI: Resize` stalls active animations ~120 ms), and Composition-phase height reads re-measure all multi-stock K-line `Canvas`es every frame (~25 ms/frame jank). | Leave retired shells untouched during growth (trim only in `+160..880 ms` idle), share `BoardModeChoreographer` in `BoardVisualSession`, and morph wing card height inside `Modifier.layout`. |

---

## 4. Real-Device Empirical Verification Playbook (`pico-cli` + `adb logcat`)

Human eyes easily catch a single `11 ms` (1-frame at 90Hz) VST flash that casual manual inspection misses. Whenever modifying multi-window lifecycle or transitions in `pico-xr/`, run this deterministic hardware verification loop:

1. **Zero-Regression Compositor Log Audit** (must yield **`0` occurrences** of `SPR-Page: rebuild page`, `surfaceLowQ texture is null`, and runtime `PXR-HWUI: Resize` during `1 → 2 → 3 → 2 → 1`):
   ```powershell
   adb -s <DEVICE_SERIAL> logcat -c
   # Perform 1 -> 2 -> 3 -> 2 -> 1 transitions on headset (or via accessibility / tap)
   adb -s <DEVICE_SERIAL> logcat -d | Select-String -Pattern "SPR-Page|BufferQueueReleaseDiag|texture is null|PXR-HWUI.*Resize|updateFocusedWindow"
   ```

2. **VST-Composited Screenshot Pixel Audit (`pico-cli app-function screenshot`)**:
   - Standard `adb exec-out screencap` only dumps a 2D Android layer and **cannot** see `SPR` 3D depth-buffer VST occlusion holes. Always capture the real compositor output via `pico-cli app-function screenshot` (which works even on ROMs where `screenrecord` or `set_screen_timeout` `timeout_level` is restricted):
   - Temporarily set `transitionDurationMs = 20000` (20s slow-motion) to sample mid-transition frames (`t ≈ 0.20, 0.50, 0.85`) deterministically with `pico-cli app-function screenshot`:
     - Over the dark `#1C1C1E` / blue intraday area-fill chart region, solid UI exhibits strong positive blue-over-red channel dominance (`B - R >= +40..+105`), whereas warm indoor VST passthrough bleed collapses `B - R` toward `0..+5` (`R > G > B`).
   - Restore production `transitionDurationMs` (`680 / 760 ms`), reinstall, and re-verify `logcat` + `pico-app-performance-check`.

3. **SpatialUI Compliance Check**:
   - Confirm zero `androidx.compose.material*` imports across `pico-xr/` and `PicoTheme` wrapping at every container root (`pico-xr/AGENTS.md`).
