---
name: pico-compose-90fps-gpu-caching
description: >-
  Kotlin 2.0 Jetpack Compose compiler slot-table stability and 90Hz PXR-HWUI
  Vulkan offscreen texture caching rules for PICO OS 6 SpatialUI apps. Prevents
  330ms `SpatialWindow` destroy/firstCreate freezes caused by conditional inline
  lambdas inside `key(...)`, and eliminates 28-35fps multi-chart frame drops via
  fixed-bounds `CompositingStrategy.Offscreen`, Draw-phase `Outline.Rounded`
  clipping, and zero-redraw static glide layer blocks.
---

# PICO OS 6 Compose 编译器槽位稳定性与 90Hz GPU 离屏纹理缓存 Skill

即使完全遵守了“零可见 `PXR-HWUI: Resize`”与“零 3D 半透明窗口”，在 PICO OS 6 上使用 Kotlin 2.0 + Jetpack Compose 驱动多窗口重度图表（如 4～5 张同屏矢量 K 线图，单窗高度达 `3530 px`）时，仍有三大隐藏陷阱会导致 **`330 ms` 硬卡顿** 或 **帧率跌至 `~30 FPS`**。

---

## 一、 致命陷阱 1：Kotlin 2.0 条件内联 Lambda 破坏 `key(...)` 槽位表（导致 `SpatialWindow` 销毁重建）

### 1. 现象与字节码根因
在常驻窗口池循环 `mountedSlots.forEach { slot -> key(slot.instanceKey) { ... } }` 中，若传入如下条件内联 Lambda：
```kotlin
// ❌ 致命反例：切勿在 key(slot.instanceKey) 内传条件内联 Lambda！
PingPongMarketBoardSlot(
    slot = slot,
    onFirstBoardVisualHeight = if (slot.showAsFirstBoard && !slot.isDormantHidden && !slot.isOutgoing) {
        { liveH -> firstBoardLiveHeightVal.floatValue = liveH }
    } else null,
)
```
反编译 `javap -c -p` 可见：Kotlin 2.0 的 Compose 编译器在自动记忆化（auto-memoization）该 Lambda 时，**仅在 `if` 分支内部生成了 `Composer.startReplaceGroup(5004770)`，而在 `else` 分支直接压入 `aconst_null`（未开启任何 Group）**！
一旦 `1 → 2` 或 `2 → 1` 切换导致 `isDormantHidden` / `isOutgoing` 翻转，`startMovableGroup(slot.instanceKey)` 内部的 Slot Table 布局立刻错位，导致 Compose 将子树判定为结构不兼容，**当场销毁并冷重建底下全部 4 个 `SpatialWindow` `Dialog`（`[SpatialWindow] destroy` + `firstCreate`，主线程与 `RenderThread` 硬卡 `~331 ms`）**！

### 2. 标准解法与字节码校验
- **铁律**：在 `key(slot.instanceKey)` 内部调用槽位 `@Composable` 时，**只允许传入类型与数量恒定的状态引用和纯基础值（`MutableFloatState` + `Boolean`）**，将判断逻辑放在子组件无条件执行的 `SideEffect` 内部：
  ```kotlin
  // ✅ 正确写法：零条件 Lambda，Slot Table 100% 恒定
  PingPongMarketBoardSlot(
      slot = slot,
      firstBoardLiveHeightState = firstBoardLiveHeightVal,
      reportFirstBoardHeight = isActiveHeightReporter,
  )
  ```
- **编译后验证**：用 `javap -c -p` 检查 `Composer.startMovableGroup` 到目标槽位函数调用之间，必须只有纯布尔运算指令（**0 条条件分支 `startReplaceGroup`**）。

---

## 二、 致命陷阱 2：`graphicsLayer` 动态改高度导致每帧重分配 `22 MB` Vulkan 贴图与重绘 K 线

### 1. 现象与 `PXR-HWUI` 机理
当第一看板含 4～5 只股票（像素尺寸 `1560 × 2900..3530 px`）新建空看板（`820.dp = 1640 px`）时，右副翼的圆角卡片高度需从 `3530 px` 平滑收缩到 `1640 px`。
- **错误做法**：用 `Modifier.layout` 每帧改变外层 `Box` 的像素高度 `hPx`，再让内部包裹 5 张 K 线图的 `Box(Modifier.fillMaxSize().graphicsLayer { alpha = ... })` 跟随改变高度。
- **底层后果**：
  1. 在 Android `libhwui`（`RenderNode` / Vulkan）中，任何开启离屏混合的 `graphicsLayer` 只要边界高度 `(width, hPx)` 变化 `1 px`，就必须**销毁并重新分配整张 `1560 × hPx × 4B`（约 `22 MB`）的 `VkImage` 离屏缓冲区，并重新执行全部 5 张矢量 K 线图（数千条 `Path` 与渐变着色器）的光栅化**！
  2. 此外，默认的 `CompositingStrategy.Auto` 在 `alpha == 1f` 时不缓存纹理（`LayerType::None`），进入 `0 < alpha < 1` 的第 1 帧才突然切换为 `LayerType::RenderLayer` 临时分配 `22 MB` 贴图，到 `t = 0.42` 归 `1f` 时又销毁贴图，令帧率从 90Hz 跌至 `~30 FPS`。

### 2. 标准解法：恒定边界 `CompositingStrategy.Offscreen` + 绘制期硬件 `Outline.Rounded` 裁剪
1. **外层圆角高度形变纯走 Draw 阶段（零 Layout、零子节点边界变动）**：
   外层容器保持恒定包络尺寸 `(fixedBoardWidthDp, envelopeShellHeightDp)`，在 `graphicsLayer` 内动态更新自定义 `Shape`（返回 `Outline.Rounded(RoundRect(0f, topInset, width, topInset + cardH, CornerRadius(r, r)))` 调用硬件 `RenderNode.setOutline` 圆角裁剪器），配合 `.drawBehind` 绘制同尺寸 `#1C1C1E` 圆角底板：
   ```kotlin
   @Immutable
   private data class DynamicCenteredCardShape(
       val cardHeightPx: Int,
       val cornerRadiusPx: Float,
   ) : Shape {
       override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
           val clampedH = cardHeightPx.toFloat().coerceIn(1f, size.height)
           val topInset = (size.height - clampedH) * 0.5f
           return Outline.Rounded(
               RoundRect(0f, topInset, size.width, topInset + clampedH, CornerRadius(cornerRadiusPx, cornerRadiusPx))
           )
       }
   }
   ```
2. **所有承载 K 线图的 `graphicsLayer` 锁死恒定宽高并开启 `CompositingStrategy.Offscreen`**：
   - 底层 `1280.dp` 宽幅切片层固定为 `Modifier.size(fixedBoardWidthDp, wideCardHeightDp)`，顶层含 K 线的 `780.dp` 卡片层固定为 `Modifier.size(fixedBoardWidthDp, clampedOwnVisualHeightDp)`（若需贴顶跟随收缩外框，仅在 `graphicsLayer` 内做纯 GPU `translationY = -((liveHDp - ownHVal) * 0.5f) * density`）；
   - 开启 `compositingStrategy = CompositingStrategy.Offscreen` 后，5 张复杂矢量 K 线图在休眠期即一次性烘焙进持久 `VkImage` 硬件贴图；`1 ↔ 2` 全程 `61` 帧仅修改 `RenderNode` 的 `alpha / translationY` 属性位，**GPU 每帧只需绘制两张现成贴图矩形（耗时 `< 0.3 ms`），0 次矢量路径重算、0 次贴图重分配**！

---

## 三、 致命陷阱 3：刚体滑移侧边栏闭包捕获 `rawT` 挤占全局唯一 `RenderThread`

1. **根因**：在 `GlidingSpatialAugmentPanel` 中，若直接写 `.graphicsLayer { alpha = computeSlotAlphaAt(rawT, ...) }`，由于每帧重组生成捕获新 `Float` `rawT` 的新 Lambda 实例，Compose 会判定 `GraphicsLayerElement` 脏了，迫使 `自选`、`资讯`、`顶部胶囊` 虽然 `alpha ≡ 1f, scale ≡ 1f` **像素毫无变化**，却每帧都向共享 `RenderThread` 与 `SPR` 提交新的 2D 缓冲区（导致排在队尾的窗口等待 `25～35 ms`）。
2. **标准解法**：
   - 定义文件级单例常量 Lambda（保持 `===` 引用完全一致）：
     ```kotlin
     private val StaticOpaqueGraphicsLayerBlock: GraphicsLayerScope.() -> Unit = {
         alpha = 1f; scaleX = 1f; scaleY = 1f
     }
     private val StaticHiddenGraphicsLayerBlock: GraphicsLayerScope.() -> Unit = {
         alpha = 0f; scaleX = 1f; scaleY = 1f
     }
     ```
   - 在 `STEADY_GLIDE`、`SPLIT_WING_FROM_WIDE`、`MERGE_WING_TO_WIDE` 下直接复用 `StaticOpaqueGraphicsLayerBlock`（侧边栏 3D 滑移期间 **0 次 2D 重绘提交**）；
   - 对 `@wide` 的 `HOLD_WIDE_BACKING_OUT`（`t >= 0.16f`）与 `PREPARE_WIDE_BACKING_IN`（`t >= 0.78f`）使用 `derivedStateOf` 阶跃触发，使 `@wide` 在整个 `680 ms` 过渡内仅重组 **1 次**（而非 61 次）；
   - **后台任务错峰**：在 `680 ms` 空间分合或 `540 ms` 纵向扩缩动画期间，将非关键后台刷新（如右侧资讯栏的 Chaquopy Python / JSON 拉取与列表重组）统一 `delay(740..760L)` 推迟到动画落定后的空闲期。

---
## 附录：适用范围、代码锚点与验证清单

### 适用场景
- `key(slot.instanceKey)` 内的槽位组件出现窗口被销毁重建（`[SpatialWindow] destroy` + `firstCreate`）。
- 看板满高度分合或高度形变时掉帧、`RenderThread` 被大纹理重分配拖慢。

### 不适用场景
- Full Space 多卡片场景的重组范围与 ECS 每帧开销 → 见 `../pico-fullspace-many-panels-performance/SKILL.md`。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt` → `PingPongMarketBoardSlot`, `firstBoardLiveHeightState`, `reportFirstBoardHeight`, `DynamicCenteredCardShape`, `StaticOpaqueGraphicsLayerBlock`

### 验证清单
- [ ] `key(slot.instanceKey)` 内调用槽位组件时只传类型恒定的状态引用与基础值，无条件 Lambda。
- [ ] 高度形变走绘制阶段（`Outline.Rounded` 裁剪），外层图层边界恒定。
- [ ] 多股满高度分合时 `PxrMetric` 维持 `FPS=90/90`，`logcat` 无 `SpatialWindow` 冷重建。
