---
name: pico-multi-board-split-merge
description: >-
  Zero-resize, zero-VST-bleed PICO OS 6 multi-window choreography for splitting
  and merging 1 <-> 2 <-> 5 spatial boards (`1280.dp` <-> `780.dp`) and wrapping
  panels around a concave user-facing cockpit arc. Use whenever implementing
  multi-panel transitions, cross-size window morphs, floating chrome bars, or
  curved multi-window layouts with SpatialUI `Augment`s.
---

# PICO OS 6 多看板 `1 ↔ 2 ↔ 5` 零 Resize 空间分合与内弧环绕 Skill

本 Skill 沉淀了在 PICO Space Pro（90Hz VST 共享空间）上彻底攻克 **`1 ↔ 2` 跨尺寸看板分裂/合拢抽搐、3D 深度缓冲切穿 VST 闪屏、以及 `2..5` 多看板环绕朝向** 的完整工程架构（参考实现：`app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt`）。

前置底层合成器原理请参阅：`../pico-os6-rendering-pipeline/SKILL.md`。

---

## 一、 常驻不可变宽度窗口池（`DORMANT_HIDDEN` @ `z = 6.0.dp`）

1. **严禁对同一个 `Augment` 动态修改宽度（`1280.dp ↔ 780.dp`）**，也**严禁在 `1 ↔ 2` 点击瞬间临时创建或销毁 `Dialog`**（冷创建 4 个 `SpatialWindow` 会阻塞主线程与渲染线程约 `330 ms`）。
2. 在稳定的 `key(slot.instanceKey)` 下常驻挂载 3 个核心槽位：
   - `RESIDENT_WIDE_INSTANCE_KEY`（`1280.dp` 终身固定宽单看板 `@wide`）
   - `RESIDENT_MULTI_SLOT_0_KEY`（`780.dp` 终身固定宽左副翼 `@multi_0`）
   - `RESIDENT_MULTI_SLOT_1_KEY`（`780.dp` 终身固定宽右副翼 `@multi_1`）
   - 第 `3..5` 块扩展看板使用固定 `780.dp` 的 `"$boardId@multi"` 槽位，在互不重叠的外侧弧线位置平滑淡入/淡出。
3. **零开销休眠态（`DORMANT_HIDDEN`）**：
   - 休眠槽位统一停靠至常量位姿 `STATIC_DORMANT_PARKED_POSE = RawPanelPose(0f, 6.0f, 0f)`（严格位于活跃面板 `z >= 14.0.dp` 后方）、`windowAlpha = 0f` 并开启 `FLAG_NOT_TOUCHABLE`。
   - 休眠期间停止收集 `StateFlow`（`if (isDormantHidden) return@LaunchedEffect`）且不读取动画时钟 `glideProgressState.value`（**0 CPU/GPU 重组**），同时对任何跨 `Dialog` 共享的视觉会话对象（如 `BoardVisualSession`）严格执行 **`0` 写入 + `0` `MutableState` 读取**（切断跨窗 Compose Snapshot 订阅，防止前台状态变更唤醒休眠 `Dialog` 并拿冻结旧快照反写前台状态，详见 `../pico-stunt-double-vertical-resize/SKILL.md` §二.1）；唤醒第 0 帧在 Composition 内同步刷新最新快照并对齐残留退场项与滚动偏移。
   - `.graphicsLayer(...)` 修饰符保持**终身挂载**，避免第 0 帧临时分配 `RenderNode` 造成掉帧。

---

## 二、 实心外翼 + 翼内 2D Skia `SRC_OVER` 切片变形（`1 ↔ 2` 魔术分合）

要在不改变任何窗口外宽、且不使用任何 `0 < windowAlpha < 1` 半透明窗口的前提下，把一块 `1280.dp` 主看板（覆盖 `[-640..+640 dp]`）丝滑一分为二成两块向两侧滑开的 `780.dp` 看板（以及反向合二为一）：

### 1. 外边缘严丝合缝对接几何
$$\Delta x_{\text{dock}} = \pm \frac{W_{\text{wide}} - W_{\text{multi}}}{2} = \pm \frac{1280 - 780}{2} = \pm 250\text{ dp}$$
- 左翼（宽 `780.dp`）中心置于 `x = -250.dp`，恰好覆盖 **`[-640 .. +140 dp]`**（左边缘对齐主看板 `-640.dp`）；
- 右翼（宽 `780.dp`）中心置于 `x = +250.dp`，恰好覆盖 **`[-140 .. +640 dp]`**（右边缘对齐主看板 `+640.dp`）；
- 两翼拼接后精确覆盖 **`[-640 .. +640 dp]`**，中间 `[-140 .. +140 dp]` 重叠区通过 Z 轴分层（前翼 `16.4.dp` > 后翼 `15.2.dp` > 主看板 `14.0.dp`）彻底避免 Z-fighting。

### 2. 翼内 2D 画布 100% 不透明合成证明（`0.00%` VST 穿透）
- 两块 `780.dp` 副翼在整个 `680 ms` 飞行过程中，外层窗口透明度恒为 **`windowAlpha == 1.0f`**，底色铺满实心深灰 `#1C1C1E`（`AppColors.bgCanvas`）。
- 在每块副翼的 2D 容器内部叠放两层内容：
  1. **底层（`1280.dp` 主看板对齐切片，`alpha = 1f`）**：必须使用 `wrapContentSize(unbounded = true)` 左对齐/右对齐裁剪出主看板的左 `780.dp` 与右 `780.dp`（**严禁使用 `requiredWidth(1280.dp)`**，因为 Compose 的 `requiredWidth` 会强制居中偏移 `-250.dp`！）：
     ```kotlin
     Box(
         modifier = Modifier
             .fillMaxSize()
             .wrapContentSize(
                 align = if (isLeftMorphWing) Alignment.CenterStart else Alignment.CenterEnd,
                 unbounded = true,
             )
             .size(width = SINGLE_BOARD_WIDTH, height = wideCardHeightDp),
     ) {
         MarketBoardCard(/* 1280.dp 快照, isBoardActive = false */)
     }
     ```
     并在该层上方覆盖 `.clearAndSetSemantics {}` 与被动触摸拦截层（`awaitFirstDown(requireUnconsumed = false).consume()`），防止点击 `780.dp` 前景空白处穿透点中底层隐藏按钮。
  2. **顶层（`780.dp` 目标看板 UI，`alpha = 1f - wideSliceAlpha`）**：采用首尾零斜率余弦 S 曲线 $f(u) = \frac{1 - \cos(\pi u)}{2}$（$f'(0)=f'(1)=0$）：
     - **`1 → 2` 分裂（`SPLIT_WING_FROM_WIDE`）**：双翼从 `±250.dp` 向 `±388.dp` 展开，同时 `wideSliceAlpha` 在 $t \in [0, 0.42]$ 由 `1 → 0` 平滑退去，`780.dp` 看板浮现；
     - **`2 → 1` 合拢（`MERGE_WING_TO_WIDE`）**：双翼从两侧向 `±250.dp` 归拢，同时 `wideSliceAlpha` 在 $t \in [0.24, 0.76]$ 由 `0 → 1` 浮现，在 $t = 0.78$ 对接完成前双翼表面已合成出与 `1280.dp` 主看板像素 1:1 一致的完整画面。
- 由于 Skia 在送往 `SPR` 之前已在单张 2D 贴图内完成 Porter-Duff `SRC_OVER` 混合：
  $$\alpha_{\text{out}} = (1 - w) + 1.0 \cdot w \equiv 1.000 \quad \forall (x, y), \forall t \in [0, 1]$$
  `SPR` 的 3D 深度缓冲全程只收到 **100% 实心贴图**，从数学上根除了半透明深度擦穿导致的 VST 闪屏。

---

## 三、 跨进程 `BufferQueue` 托底重叠时间轴（消除 `1～3` 帧上屏时间差）

| 时间区间（`680 ms` @ 90Hz ≈ 61 帧） | `1 → 2` 分裂（`HOLD_WIDE_BACKING_OUT`） | `2 → 1` 合拢（`PREPARE_WIDE_BACKING_IN`） |
| :--- | :--- | :--- |
| **`t ∈ [0.00, 0.16)`**（前 ~10 帧） | 左右 `780.dp` 实心副翼在 `z = 16.4 / 15.2.dp` 唤醒滑出；底层 `1280.dp` `@wide` 在 `z = 14.0.dp` **继续保持 `alpha = 1.0f` 托底 10 帧**，掩护副翼跨进程首帧锁存。 | 左右实心副翼开始向中心滑移归拢；`@wide` 保持 `alpha = 0f, z = 6.0.dp` 休眠。 |
| **`t ∈ [0.16, 0.78)`**（中段 ~38 帧） | `@wide` 通过 `derivedStateOf` 单次切换退回 `alpha = 0f, z = 6.0.dp`；双翼完成 2D 交叉变形与弧线展开。 | 双翼在滑向 `±250.dp` 的同时在 2D 画布内渐变为 `1280.dp` 幸存看板的左右半幅。 |
| **`t ∈ [0.78, 1.00]`**（末尾 ~14 帧） | 双翼平稳落位至双看板内弧姿态（`yaw = ±12.3°`）。 | `@wide` 在双翼 100% 实心遮盖下提前 14 帧在 `z = 14.0.dp` 切为 `alpha = 1.0f` 完成上屏；`t = 1.0` 收起双翼时用户完全无感。 |

---

## 四、 外部悬浮顶栏独立成窗与切线内弧环绕（`computeTangentCockpitLayout`）

1. **悬浮胶囊顶栏独立 `Augment`**：
   - 将 `[ 自选 | 推演 ]` 顶栏抽出为独立的 `IsolatedFloatingTopTabHost`（`focusable = false`，通过 `yOffsetDp = -(firstBoardLiveHeightDp * 0.5f + 45.dp)` 实时追踪首块看板上沿）。所有看板窗口自身均为 **100% 满幅圆角实心卡片**，不含任何透明外边距条带，彻底杜绝透明顶边在 3D 深度缓冲中“削掉”后方高看板顶部。
2. **外切边缘铰接内弧（`R_eye ≈ 1820 dp / ~1.32 m`）**：
   - 相邻面板从前一面板的外边缘跨过间隙 `gap` 沿坐姿观察球切线铰接（$\Delta\theta = 2\arctan\frac{w + g}{2R}$），接缝处 Z 轴台阶恒为 **`0.0 dp`**。
   - 遵循 `SPR` 右手系 `+Y = Up`：**左侧面板（`x < 0`）赋正偏航角 `+yawDeg > 0`，右侧面板（`x > 0`）赋负偏航角 `-yawDeg < 0`**（2 看板 `±12.3°`、3 看板 `0° / ±24.7°`、5 看板 `0° / ±24.7° / ±49.3°`、侧边栏 `±66.8°`），保证 `1..5` 块看板每一块的表面法线都自然指向佩戴者双眼。

---
## 附录：适用范围、代码锚点与验证清单

### 适用场景
- 实现 `1 ↔ 2 ↔ 5` 块空间看板的新增、关闭与跨宽度分合；多个面板沿用户视线内弧环绕排布；顶栏独立成窗。

### 不适用场景
- 单块看板内增删股票导致的**纵向**高度变化 → 见 `../pico-stunt-double-vertical-resize/SKILL.md`。
- 新增看板时的捏合误触、眼手交互点不中 → 见 `../pico-spatial-input-routing/SKILL.md`。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt` → `CockpitGlideController`, `RESIDENT_WIDE_INSTANCE_KEY`, `RESIDENT_MULTI_POOL_KEYS`, `STATIC_DORMANT_PARKED_POSE`, `edgeAlignedDockPose`, `computeTangentCockpitLayout`, `IsolatedFloatingTopTabHost`, `SPLIT_WING_FROM_WIDE`, `MERGE_WING_TO_WIDE`, `HOLD_WIDE_BACKING_OUT`, `PREPARE_WIDE_BACKING_IN`
- `app/src/main/java/com/aenua/lightsout/xr/state/WorkbenchStore.kt` → `addMarketBoard`, `closeMarketBoard`, `setActiveMarketScreen`

### 验证清单
- [ ] `1 → 2`、`2 → 1`、`2 → 5 → 2` 全程无 `PXR-HWUI: Resize`，无现实背景闪现。
- [ ] 休眠槽位停在 `STATIC_DORMANT_PARKED_POSE`，且 `FLAG_NOT_TOUCHABLE`。
- [ ] 左侧面板偏航角为正、右侧为负，每块看板表面法线指向用户。
- [ ] 眼手交互与手势射线都能点中每块看板的 `＋` / `✕`（见 Skill 6）。
