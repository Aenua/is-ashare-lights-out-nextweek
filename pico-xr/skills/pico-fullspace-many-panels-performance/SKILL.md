---
name: pico-fullspace-many-panels-performance
description: >-
  Real-headset verified performance rules for PICO OS 6 Full Space stages that host
  dozens of AttachmentPanel cards (tested with 39 watchlist cards, designed for 99)
  driven by a 90 Hz ECS SceneEvents.Update loop. Use when a Full Space page with many
  panels stutters, the main thread skips frames on entry, hand-gesture interaction
  feels laggy, or when adding motion effects to many spatial cards without regressing
  frame time.
---

# PICO OS 6 Full Space 数十张空间卡片的 90Hz 性能与低耗动效

本 Skill 来自《大A下周关灯吗》推演页（Full Space，`SpatialView` + 每张自选股一个 `AttachmentPanel`，39 张实测、最高 99 张）在 PICO 真机上的卡顿排查与优化。

---

## 一、先测对指标：卡顿通常在 App 主线程，而不是 GPU

| 指标来源 | 本项目实测 | 判读 |
| :--- | :--- | :--- |
| `logcat` 中 `PxrMetric`（`Pkg=com.pico.spatial.runtime`） | 稳定 `FPS=90/90`，GPU 约 40～60% | 系统合成器正常，**不能**据此判定 App 流畅 |
| `dumpsys gfxinfo <pkg>` | `Total frames rendered: 0` | Spatial 面板不走宿主窗口 HWUI 统计，**无参考价值** |
| `logcat` 中 `Choreographer: Skipped N frames` | 进入推演页时 `Skipped 39 frames`（约 0.43 s） | **App 主线程卡顿的直接证据** |

结论：多面板 Full Space 页「感觉卡」时，优先排查 **Compose 重组范围**与 **ECS 每帧工作量**。

---

## 二、五条优化规则

### 1. 高频状态只在使用它的面板内读取

在顶层 Composable 读取翻页焦点、食指下压行程等 90Hz 引擎同步出来的状态，会让 `SpatialView(attachments = { ... })` 整体重组，**牵连全部数十张卡片**。

```kotlin
// ❌ 顶层读取：每 2mm 行程变化都重组 39 张自选卡
val tapDownTravelMm = holder.tapDownTravelMmState.intValue

// ✅ 只在近景标题栏面板内部读取
AttachmentPanel(id = "near_deck_header") {
    NearFieldFloatingDeckHeader(tapDownTravelMm = holder.tapDownTravelMmState.intValue, ...)
}
```

### 2. 卡片参数稳定，未变化的卡片直接跳过

- 数据模型用 `@Immutable data class`；每张卡只传入它自己的数据（例如 `activeRun = run.takeIf { it.symbol == item.symbol }`，其余卡片恒为 `null`）。
- **点击回调按槽位 `remember`**，通过 `rememberUpdatedState` 调用最新逻辑，否则每次重组都是新 Lambda，卡片无法跳过：

```kotlin
val latestSelect = rememberUpdatedState<(String, String) -> Unit> { sym, key -> select(sym, key) }
val onCardClick = remember(slot.slotKey) { { latestSelect.value(slot.symbol, slot.slotKey) } }
```

效果：推演进行中每 1.2 s 的进度轮询、每 20 s 的行情刷新，只重组真正变化的卡片。

### 3. 曲线绘制用 `drawWithCache`，计算只做一次

把抽样、平滑、贝塞尔路径构建放进 `Modifier.drawWithCache`（按尺寸缓存），并用 `remember(数据...)` 固定 Modifier 实例；悬停 / 透明度动画引起的重绘直接复用缓存路径。

### 4. ECS 主循环：卡片静止到位后不再写入变换

每帧对每张卡调用 `setPosition / setQuaternion / scaleVector`（39 张 × 90Hz ≈ 每秒 1 万次 JNI 写入）是主要固定开销。记录上次实际写入值，**只有超过阈值才写入**，并在写入分支内才构造 `Vector3` / `Quat`：

| 分量 | 阈值 |
| :--- | :--- |
| 位置 | 0.4 mm |
| 偏航角 | 0.05° |
| 俯仰角（随眼高轻微变化） | 0.25° |
| 缩放 | 0.08% |

卡片被拖拽、点选、重新排布或重新加入场景时强制写入一次（`needsApply = true`）。
注意：常驻的「呼吸浮动」等持续动画会让卡片永远无法静止，使本规则失效，并持续消耗主线程。

### 5. 首帧分批挂载

`AttachmentPanel` 槽位按需分批分配：每帧 **6 张**（每帧 12 张时实测进入卡顿明显），用 `LaunchedEffect` + `delay(16)` 逐步提高已分配数量。

---

## 三、低耗动效：事件驱动、一次性、到位后零开销

| 动效 | 实现 | 开销 |
| :--- | :--- | :--- |
| **入场波浪** | 卡片首次进入场景时从「稍远 +10 cm、极小尺寸」起步，按偏离正前方的角度错开 0～0.45 s 开始，复用现有极坐标平滑插值滑入原位 | 仅进入时约 0.5 s |
| **点选轻弹** | 选中瞬间把该卡缩放设为目标的 1.08 倍，由同一插值自然回落 | 单卡、一次性 |
| **价格涨跌闪烁** | `Animatable` 在价格变化时 `snapTo(1f)` 后 1.1 s 淡出；**只在 `drawBehind` 中读取**动画值（红涨绿跌底色），不触发重组 | 仅价格变化的卡片、仅绘制阶段 |

避免：`rememberInfiniteTransition`、每帧正弦浮动等**常驻**动画。

---

## 四、相关视觉细节：面板裁切圆角必须与卡片圆角一致

`AttachmentPanelStyle(cornerRadius = 16.dp)` 会按 16dp 裁切面板内容；若内部卡片圆角为 14dp，卡片四角描边会被削掉一块（「卡片四角像缺了一点」）。为卡片面板单独建样式，直接引用卡片圆角常量：

```kotlin
val nearCardPanelStyle = remember {
    AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = DESKTOP_CARD_RADIUS)
}
```

---
## 附录：适用范围、代码锚点与验证清单

### 不适用场景
- Shared Space 窗口缩放、分合的合成器问题 → 见 `../pico-os6-rendering-pipeline/SKILL.md`、`../pico-compose-90fps-gpu-caching/SKILL.md`。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/stage/FullSpaceDebateStageScreen.kt` → `watchlistSlotNeedsApply`, `watchlistSlotRevealAtSec`, `lastPopSlotKey`, `latestSelectStock`, `nearCardPanelStyle`, `priceFlash`, `drawWithCache`, `RefinedWeeklyCurveCanvas`, `allocatedWatchlistSlots`
- `app/src/main/java/com/aenua/lightsout/xr/ui/stage/SpatialDebateCarouselScreen.kt` → `DESKTOP_CARD_RADIUS`

### 验证清单
- [ ] 进入页面、转头浏览、翻卡、推演进行中四个场景下，`logcat` 无 `Choreographer: Skipped` 大段跳帧。
- [ ] 静止观看时卡片不再每帧写入变换（无常驻浮动类动画）。
- [ ] 推演进行中的进度刷新只重组对应那张卡片。
- [ ] 卡片面板裁切圆角与卡片自身圆角一致，四角描边完整。
