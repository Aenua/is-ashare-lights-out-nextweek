---
name: pico-spatial-window-choreography
description: >-
  Eliminates PICO OS 6 SpatialUI multi-window (`Augment` / `SpatialWindow`) resize
  convulsions (`PXR-HWUI: Resize`), 3D Z-buffer VST passthrough flashes
  (`SPR-SpriteSurface` `DepthWrite = ON`), focus-switch `BufferQueue` teardowns
  (`SPR-Page: rebuild page`), and cross-Dialog VSync commit gaps at 90Hz. Use
  whenever creating, animating, splitting/merging, crossfading, pooling, or
  debugging multiple `Augment` panels in `pico-xr/`.
---

# PICO OS 6 SpatialUI Multi-Window Choreography Skill

Apply these hardware-verified rules whenever building or modifying multi-window `Augment` / `SpatialWindow` transitions on PICO OS 6 (`com.pico.spatial.ui:*` / `com.pico.spatial.runtime`). For full mathematical derivations, timeline tables, and reference Kotlin snippets from `CenterMarketScreen.kt`, read `pico-xr/SKILL.md`.

## Core Compositor Constraints (Why Standard Compose Transitions Flash VST)

1. **`PXR-HWUI: Resize` UV Stretch (2–4 VSyncs)**:
   - Changing an `Augment`'s outer width/height while visible updates the 3D quad immediately while `PXR-HWUI`'s swapchain buffer lags 2–4 VSyncs, stretching/squashing the old `UV [0..1]` texture across the new quad.
   - **Rule**: Keep every `Augment`'s outer width **immutable for life** (`1280.dp` `@wide` vs `780.dp` `@multi`), fit `0..2` stocks inside tight `820.dp` (`303.dp` cells), and perform any `2 ↔ 3+` vertical height reallocation **off-screen on an `alpha = 0f` ping-pong stunt `Augment`** (waiting for `onSizeChanged` measured height + 7 VSyncs before promoting at `zBoost = 0f` with a 6-VSync `-0.45.dp` backing hold, sharing one `BoardModeChoreographer` in `BoardVisualSession`, and trimming retired shells only in post-animation idle so shared `RenderThread` never stalls mid-glide). Never mutate `outerHeightDp` on a shell with `windowAlpha > 0f`.

2. **`SPR-SpriteSurface` Unsorted 3D Depth-Buffer Occlusion (`DepthTest = ON`, `DepthWrite = ON`)**:
   - `SPR` draws `Augment` quads in `WindowManager` window-list order without per-frame back-to-front Z-sorting.
   - Any foreground `Augment` with `0 < windowAlpha < 1` — or transparent exterior padding strips inside its quad — writes `z_front` into the 3D depth buffer. When an overlapping `100%`-opaque background `Augment` at `z_back < z_front` renders afterward, the GPU depth test discards 100% of the background window and blends `alpha * front + (1 - alpha) * RAW_VST_CAMERA`.
   - **Rule**:
     - **Never** use `0 < windowAlpha < 1` across overlapping `Augment` windows.
     - **Never** put transparent layout padding strips (e.g., floating top tab margins) inside an overlapping `Augment`; extract floating bars (`SpatialDarkTopTabBar`) into their own dedicated `Augment` (`focusable = false`).
     - Keep overlapping outer `Augment` shells strictly **`1.0f` opaque** (or **`0.0f` parked behind at `z = 6.0.dp < z_active`**). Perform `1280.dp ↔ 780.dp` split/merge dissolves **inside each foreground wing's own 2D Compose/Skia canvas** over an opaque `#1C1C1E` background (`alpha_composite == 1.000f` every pixel).

3. **`SPR-Page: rebuild page` Empty-Texture Flash on Focus / Flag Churn**:
   - `Augment(..., focusable = true)` on non-input panels causes `WindowManager.updateFocusedWindow` + IME session resets on gaze-pinch; mutating `FLAG_NOT_FOCUSABLE` in `SideEffect` fights `DialogWrapper.updateParameters`. Both tear down the window's `BufferQueue` (`surfaceLowQ texture is null, use transparent texture instead`), flashing raw VST for 1–2 frames.
   - **Rule**: Set `focusable = true` **only** on panels with keyboard text inputs (`LeftWatchlistScreen` search box, input modals). Set `focusable = false` on all other interactive `Augment`s (gaze-pinch, hover, tap, and scroll still work 100%), and only toggle `WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE` in `SideEffect`.

4. **Cross-`Dialog` `BufferQueue` VSync Commit Skew (1–3 VSyncs at 90Hz)**:
   - Separate `Augment` `Dialog`s commit buffers asynchronously. Flipping Window A `1f → 0f` on the exact frame Window B flips `0f → 1f` leaves 1–3 VSyncs with neither buffer visible.
   - **Rule**: Bridge handoffs with binary `1.0f` opaque overlap holds:
     - **`1 → 2` (`HOLD_WIDE_BACKING_OUT`)**: Hold back `1280.dp` `@wide` at `alpha = 1.0f, z = 14.0.dp` for ~10 VSyncs (`t < 0.16`) behind the waking `1.0f` front wings (`z = 16.4 / 15.2.dp`) before parking `@wide` at `alpha = 0f, z = 6.0.dp`.
     - **`2 → 1` (`PREPARE_WIDE_BACKING_IN`)**: Wake `1280.dp` `@wide` to `alpha = 1.0f, z = 14.0.dp` ~14 VSyncs early (`t >= 0.78`) while 100% covered by the converging `1.0f` docked wings (`x = ±250.dp` -> `[-640..+640 dp]`) before parking the wings at `t = 1.0`.

5. **`WorldScale.Dynamic` Seated Viewing Sphere (`R_eye ≈ 1820 dp`, Right-Handed `+Y = Up` Yaw)**:
   - `Augment` `Rotation3D(degree, RotationAxis3D.Y)` is right-handed `+Y = Up` (**`+yawDeg > 0` on left panels `x < 0`**, **`-yawDeg < 0` on right panels `x > 0`**). Size the concave tangent-arc viewing radius to **`R_eye ≈ 1820 dp` (~1.32 m)** (`2 boards: ±12.3°`, `3 boards: 0° / ±24.7°`, `5 boards: 0° / ±24.7° / ±49.3°`, rails `±66.8°`) so every board faces the wearer's eyes without over-folding outer rails.

6. **Kotlin 2.0 Compose Conditional-Lambda Slot-Table Stability & Heterogeneous-Height `1 ↔ 2` Morph**:
   - **Never** pass conditional inline lambdas (`if (cond) { { ... } } else null`) inside `key(slot.instanceKey)` — Kotlin 2.0's Compose compiler emits an asymmetric `startReplaceGroup` only in the `if` branch, shifting the Slot Table and destroying/recreating `SpatialWindow` `Dialog`s (~330 ms freeze) whenever `cond` flips. Pass stable `MutableFloatState` + plain `Boolean` flags and pin sleeping shells to `STATIC_DORMANT_PARKED_POSE`.
   - When `boardCount <= 2` and a board has `3..5` stocks (`H_max > 820.dp`), pre-warm `@wide`, `@multi_0`, and `@multi_1` outer envelopes to `H_max` in idle (`+740 / +880 ms`, `0` `PXR-HWUI: Resize` during `1 ↔ 2`!), put the **taller** wing at front Z (`16.4.dp > 15.2.dp`), and morph the shorter wing's 2D card height inside `Modifier.layout` while keeping the `1280.dp` backdrop at fixed `.wrapContentSize(align = CenterStart / CenterEnd, unbounded = true).size(1280.dp, wideCardHeightDp)` (`0` recompositions, `0` K-line re-measurements, locked 90fps).

## Mandatory Implementation Checklist for `1 ↔ 2` In-Wing 2D Morph

- **Resident Pre-Warmed Pool**: Keep `__resident_wide_board__` (`1280.dp`) and `__resident_multi_0__` / `__resident_multi_1__` (`780.dp`) permanently mounted under stable `key(slot.instanceKey)` keys; park dormant slots in `DORMANT_HIDDEN` (`alpha = 0f`, `z = 6.0.dp`, `FLAG_NOT_TOUCHABLE`, suspended `StateFlow` collection, permanently attached `.graphicsLayer`).
- **Unbounded Slice Alignment**: Render the `1280.dp` backdrop slice inside each `780.dp` wing with:
  `Modifier.wrapContentSize(align = if (isLeftMorphWing) Alignment.CenterStart else Alignment.CenterEnd, unbounded = true).size(1280.dp, wideCardHeightDp)`
  (never `requiredWidth(1280.dp)`, which centers at `-250.dp`, and never `fillMaxHeight()` during height morphs, which re-measures K-line charts every frame).
- **Backdrop Input & Semantics Isolation**: Apply `.clearAndSetSemantics {}` and a passive touch-consuming overlay `Box` over the `1280.dp` backdrop slice so background clicks on the `780.dp` card never fall through.

## Hardware Verification Commands

1. **Compositor Log Check (`0` matches required during transitions)**:
   ```powershell
   adb -s <SERIAL> logcat -c
   # Trigger 1 -> 2 -> 3 -> 2 -> 1 transitions
   adb -s <SERIAL> logcat -d | Select-String -Pattern "SPR-Page|BufferQueueReleaseDiag|texture is null|PXR-HWUI.*Resize"
   ```
2. **VST-Composited Display Capture**: Use `pico-cli app-function screenshot` (captures real 3D `SPR` + VST output, unlike 2D `adb screencap`) paired with slow-motion `transitionDurationMs` to verify `0.00%` VST pixel bleed across `t ∈ (0, 1)`.
