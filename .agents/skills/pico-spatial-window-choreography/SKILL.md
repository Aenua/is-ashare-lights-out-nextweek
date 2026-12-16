---
name: pico-spatial-window-choreography
description: >-
  Hardware-verified PICO OS 6 SpatialUI multi-window (`Augment` / `SpatialWindow`)
  architecture and 5-skill routing entry covering the Shared Space asynchronous
  rendering pipeline, zero-resize 1<->2<->5 board split/merge, stunt-double
  ping-pong vertical expansion, Compose slot-table & 90Hz Vulkan Offscreen
  caching, and real-headset compositor forensics. Use whenever creating,
  animating, resizing, pooling, or debugging `Augment` windows in `pico-xr/`.
---

# PICO OS 6 SpatialUI Multi-Window Choreography Skill Suite

Whenever designing, animating, splitting/merging, resizing, optimizing, or debugging `Augment` / `SpatialWindow` surfaces in `pico-xr/`, load the relevant specialized Skill from `pico-xr/skills/` (indexed in `pico-xr/SKILL.md`):

1. **Rendering Pipeline & 5 Compositor Quirks (Read First)**:
   `pico-xr/skills/pico-os6-rendering-pipeline/SKILL.md` — Dual-layer asynchronous architecture (per-`Dialog` `ViewRootImpl`/`BufferQueue` + **process-wide singleton `RenderThread`** → `SPR-SpriteSurface` unsorted 3D quads with `DepthTest=ON, DepthWrite=ON` → VST passthrough), explaining UV resize convulsions, 3D depth-eraser VST holes, `SPR-Page: rebuild page` focus teardowns, `WorldSpaceNative` Caption Bar AABB positioning, and right-handed `+Y = Up` concave yaw (`R_eye ≈ 1820 dp`).
2. **Zero-Resize `1 ↔ 2 ↔ 5` Board Split/Merge & Concave Cockpit Arc**:
   `pico-xr/skills/pico-multi-board-split-merge/SKILL.md` — Resident `1280.dp` `@wide` + `780.dp` `@multi_0/1` pool (`DORMANT_HIDDEN` at `z = 6.0.dp`), `±250.dp` edge-aligned wing dock, in-wing 2D Skia `SRC_OVER` 100%-opaque crossfade, `10–14` VSync binary `1.0f` backing holds, dedicated floating top-tab `Augment`, and circumscribed tangent-arc chaining (`0.0 dp` seam step).
3. **Off-Screen Stunt-Double Ping-Pong Vertical Resize & Heterogeneous-Height Wings**:
   `pico-xr/skills/pico-stunt-double-vertical-resize/SKILL.md` — `0..2` stocks in tight `820.dp`, `onSizeChanged` measured-pixel + 7-VSync Vulkan commit barrier, shared `BoardModeChoreographer` in `BoardVisualSession`, zero mid-animation standby trimming, idle `CaptionBar` restoration, idle `H_max` envelope pre-warming, and **Taller-Wing-In-Front Z Stratification (`16.4.dp > 15.2.dp`)**.
4. **Compose Slot-Table Bytecode Stability & 90Hz Vulkan `Offscreen` Texture Caching**:
   `pico-xr/skills/pico-compose-90fps-gpu-caching/SKILL.md` — Eliminating Kotlin 2.0 conditional-lambda `startReplaceGroup` slot-table shifts (`330 ms` `SpatialWindow` destroy/firstCreate freezes), decoupling dynamic card height clipping into Draw-phase `Outline.Rounded` (`DynamicCenteredCardShape`), locking K-line `graphicsLayer` bounds with `CompositingStrategy.Offscreen`, and using singleton `StaticOpaqueGraphicsLayerBlock` so gliding side rails submit `0` redundant 2D redraws (locked `90/90 FPS` at 5 stocks / `3530 px`).
5. **Real-Device Compositor Log & VST Screenshot Forensics Playbook**:
   `pico-xr/skills/pico-compositor-forensics-playbook/SKILL.md` — Auditing `PXR-HWUI`, `SPR-Page`, `WorldSpaceNative`, `SPR-ClientJankMetrics`, and `PxrMetric`, plus capturing true 3D VST-composited output via `pico-cli capture screenshot`.
