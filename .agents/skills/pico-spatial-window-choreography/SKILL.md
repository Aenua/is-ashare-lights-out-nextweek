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
   - Changing an `Augment`'s outer width/height updates the 3D quad immediately while `PXR-HWUI`'s swapchain buffer lags 2–4 VSyncs, stretching the old `UV [0..1]` texture across the new quad.
   - **Rule**: Keep every `Augment`'s outer width **immutable for life** (`1280.dp` `@wide` vs `780.dp` `@multi`). For vertical multi-stock expansion, step the outer envelope height once before growing and once after shrinking while animating the clipped inner card in 2D.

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

## Mandatory Implementation Checklist for `1 ↔ 2` In-Wing 2D Morph

- **Resident Pre-Warmed Pool**: Keep `__resident_wide_board__` (`1280.dp`) and `__resident_multi_0__` / `__resident_multi_1__` (`780.dp`) permanently mounted under stable `key(slot.instanceKey)` keys; park dormant slots in `DORMANT_HIDDEN` (`alpha = 0f`, `z = 6.0.dp`, `FLAG_NOT_TOUCHABLE`, suspended `StateFlow` collection, permanently attached `.graphicsLayer`).
- **Unbounded Slice Alignment**: Render the `1280.dp` backdrop slice inside each `780.dp` wing with:
  `Modifier.wrapContentWidth(align = if (isLeftMorphWing) Alignment.Start else Alignment.End, unbounded = true).width(1280.dp)`
  (never `requiredWidth(1280.dp)`, which centers at `-250.dp`).
- **Backdrop Input & Semantics Isolation**: Apply `.clearAndSetSemantics {}` and a passive touch-consuming overlay `Box` over the `1280.dp` backdrop slice so background clicks on the `780.dp` card never fall through.

## Hardware Verification Commands

1. **Compositor Log Check (`0` matches required during transitions)**:
   ```powershell
   adb -s <SERIAL> logcat -c
   # Trigger 1 -> 2 -> 3 -> 2 -> 1 transitions
   adb -s <SERIAL> logcat -d | Select-String -Pattern "SPR-Page|BufferQueueReleaseDiag|texture is null|PXR-HWUI.*Resize"
   ```
2. **VST-Composited Display Capture**: Use `pico-cli app-function screenshot` (captures real 3D `SPR` + VST output, unlike 2D `adb screencap`) paired with slow-motion `transitionDurationMs` to verify `0.00%` VST pixel bleed across `t ∈ (0, 1)`.
