---
name: pico-stunt-double-vertical-resize
description: >-
  Off-screen stunt-double ping-pong vertical window expansion and shrinking
  (`820 -> 1135 -> 1450 -> 1768.dp`), cross-Dialog single-writer / dormant
  zero-Snapshot shared visual sessions, and heterogeneous-height 1 <-> 2 wing
  morphing on PICO OS 6 without visible `PXR-HWUI: Resize` convulsions, 90Hz
  cross-window Snapshot ping-pong deadlocks, stale single-stock flashes, or
  stuck `WorldSpaceNative` system Caption Bars.
---

# PICO OS 6 离屏替身乒乓纵向扩容与异高双看板过渡 Skill

当用户在看板中动态增删股票、使看板高度在 `820.dp`（1～2 股）至 `1768.dp`（5+ 股）之间变化时，直接修改可见 `Augment` 的高度会触发 `PXR-HWUI: Resize` 2～4 帧 UV 纵向拉伸抽搐。本 Skill 定义了彻底规避可见 Resize 的三级架构（参考实现：`CenterMarketScreen.kt` 中的 `PingPongMarketBoardSlot`）。

---

## 一、 第一级（`0 ↔ 1 ↔ 2` 只股票）：`820.dp` 等高零扩容层

- 将多股同屏单行卡片高度精确设计为 `303.dp`（顶栏与工具条 `202.dp + 303.dp × 2 + 间距 12.dp = 820.dp == SINGLE_STOCK_SHELL_HEIGHT`）。
- 因此 **空看板 ↔ 1 只股票 ↔ 2 只股票** 之间的全部切换，窗口外框高度恒定保持 **`820.dp`**（`0` 次 `PXR-HWUI: Resize`），仅在 2D 画布内部执行约 `230 ms` 的丝滑淡入淡出，且 PICO OS 6 原生底部系统控制条（`-0.3696 m`）纹丝不动。

---

## 二、 第二级（`2 ↔ 3 ↔ 4 ↔ 5+` 只股票）：离屏替身乒乓切换（`PingPongMarketBoardSlot`）

### 黄金不变量
**任何 `windowAlpha > 0f` 的可见 `Augment` 壳，绝对禁止在台前改变外框像素宽高。** 每个看板槽位内部维护 `Shell 0` 与 `Shell 1` 两个替身壳（扩展看板 `3..5` 仅在真正需要纵向扩容时按需懒挂载第 2 个壳）。

### 1. 跨壳状态共享与休眠 Snapshot 隔离铁律（防止唤醒闪旧画面与跨窗 90Hz 乒乓死锁）
- 同一逻辑看板的所有常驻壳与替身壳（如 `@wide`、`@multi_0`、`@multi_1` 内的 `Shell 0 / Shell 1`）必须通过 `BoardVisualSession` **终身持有同一个 `BoardModeChoreographer` 实例与滚动/时间戳会话引用（严禁对休眠或退场壳传 `null` 切断会话记忆）**。
- 若每个壳各自独立 `remember { BoardModeChoreographer(...) }`，休眠在“1 股（`single`）”时代的替身壳在第 3 股（`multi`）被唤醒时，会误判发生 `single → multi` 切换而把单股大 K 线图叠加闪现出来。
- **跨 `Dialog` 单写者 + 休眠零 Snapshot 订阅契约**：多个 `Augment` 虽是独立 `Dialog`（独立 `ViewRootImpl`），却共享进程内同一个 Compose Snapshot 依赖图，而常驻休眠壳（见 `../pico-multi-board-split-merge/SKILL.md` §一.3）因暂停 `StateFlow` 收集而在内存中持有**冻结的旧时代快照**。因此必须仅用纯 `Boolean` 标志（**严禁引入任何条件 `@Composable` 分支**破坏 `../pico-compose-90fps-gpu-caching/SKILL.md` 槽位字节码对称性）严格划分三态职责：
  1. **休眠壳（`isDormant == true`）**：**`0` 写入 + `0` `MutableState` 读取**。彻底断开对共享 `BoardModeChoreographer` 的 Compose Snapshot 观察订阅，杜绝前台合法状态变更跨窗唤醒休眠 `Dialog`、休眠壳再用冻结旧模式（如 `"empty"`）反写前台状态（如 `"single"`）引发 **90Hz 跨窗乒乓死锁（前台内容被锁死在 `alpha = 0f`，仅在取消选择与旧状态重合时闪现一帧）**。
  2. **唯一活跃主驱动壳（`isSessionDriver == true`，即 `isShellVisible && !slot.isOutgoing && shellIdx == activeIdx`）**：**唯一允许调用状态推进与写入共享滚动/缩放快照的写者**。
  3. **离屏预热 / 托底退场 / 变形底切片观察壳（`!isDormant && !isSessionDriver`）**：**只读共享状态、绝不反写**；其中 `1280.dp` 宽窄变形底层切片须额外开启 `suppressModeOverlays = true`，避免与顶层 `780.dp` 目标面板重复叠画模式淡入/托底遮罩。
- **`SystemClock.uptimeMillis()` 起点锚定 + 唤醒第 0 帧 Composition 同步对账**：
  - 共享过渡触发器（如 `holdNonce`、`revealNonce`）必须同时记录 `SystemClock.uptimeMillis()` 绝对起点：替身壳在过渡早已静止后（`elapsed >= durationMs`）才被唤醒时直接落于稳态 `1.0f`（**0 重复淡入闪烁**），在过渡中途接力时按已耗时毫秒无缝续播；
  - 常驻挂载的列表与滚动容器在 `isDormant: true → false` 的唤醒第 0 帧，必须在 **Composition 阶段同步清除休眠前残留的退场项，并以共享会话的 `lastScrollPx` 重建 `ScrollState(initial = ...)`**（跨市场标的增删改变共享日期轴 `masterKeys` 时同理，必须在 Composition 阶段同步更新 `sharedStartIdx / sharedEndIdx`，禁止延后到 `LaunchedEffect` 导致第 0 帧水平或纵向跳动）。

### 2. 纵向生长（`820 → 1135 → 1450 → 1768.dp`）：实测像素屏障 + 零中途修剪
由于所有 `Dialog` 共享进程内**唯一的一条 `RenderThread`**：
1. 当前壳 `cur` 在前台稳稳保持原尺寸显示；离屏替身壳 `next`（`alpha = 0f`，锁定常量 `STATIC_DORMANT_PARKED_POSE` `z = 6.0.dp`）将外框设为 `targetOuterH`。
2. **实测布局 + Vulkan 提交双屏障**：不能只盲等固定 6 帧！必须等待 `next` 内部 `onSizeChanged` 实测像素高度满足 `abs(measuredPx - expectedPx) <= 4`（确认独立 `DialogLayout` 已完成 `relayoutWindow`），**再额外等待 7 个 VSync（`~78 ms`）** 让共享 `RenderThread` 完成 `PXR-HWUI: Resize` 与首帧 Vulkan 提交。
3. **零 Z 轴位移接管 + 严禁中途修剪旧壳**：
   - 重置新股票行的入场时间戳（`alignPendingSymbolRevealsToNow`），使新股票行展开与卡片高度生长同步起步；
   - 令 `next` 以 **`zBoost = 0f`（精确最终 Z 位置，后续永不发生 Z 微跳）** 切为 `alpha = 1f`，同时令旧壳 `cur` 退后 `zBoost = -0.45.dp` 托底 6 个 VSync 后隐藏（`shellShown[cur] = false`）；
   - `next` 内部的 2D 圆角卡片高度 `visualHeightAnim` 以 `SoftSpatialGlideEasing` 在 `520 ms` 内从旧高度平滑生长至 `targetOuterH`；
   - **关键禁忌**：在 `520 ms` 生长动画进行期间，**绝对不要修改已隐藏旧壳 `cur` 的 `shellOuterDp`**！一旦在动画中途重置旧壳尺寸，共享 `RenderThread` 会被阻塞 `~120 ms` 造成肉眼可见的中途卡顿（旧壳比新壳矮，保留原尺寸既不占包围盒，下次缩回时还能 **0 Resize 直接复用**！）。

### 3. 纵向收缩（`1768 → 1450 → 1135 → 820.dp`）：先 2D 收拢，空闲期再归位系统控制条
1. **第 1 步（`0` Resize 纯 2D 收拢）**：当前高壳外框锁死不动，内部 2D 卡片与退场股票行同步以 `540 ms` `SoftSpatialGlideEasing` 平滑向上收拢至目标高度（全程满帧 90Hz）。
2. **第 2 步（无缝切回紧凑壳）**：唤醒替身壳 `next`（若 `next` 此前正好停在该紧凑尺寸则 **0 次 Resize**，仅预热 4 帧；否则离屏实测到位 + 7 帧），以 `zBoost = 0f` 接管前台，`cur` 退后 `-0.45.dp` 托底 6 帧后隐藏。
3. **第 3 步（空闲期修剪高壳，归位原生底部控制条）**：等待动画彻底静止 `+160 ms` 后，将隐藏的旧高壳修剪至紧凑高度。PICO OS 6 的 `WorldSpaceNative: CaptionBar::setTransformByBoundingBox` 检测到全容器最大高度回落，自动平滑上移底部控制条归位。

---

## 三、 第三级（含 `3..5` 只股票时的 `1 ↔ 2` 增删看板）：空闲期 $H_{\max}$ 预热 + 高翼在前铁律

1. **空闲期静默共享包络预热（`1 ↔ 2` 全程 `0` Resize）**：
   - 当看板数 `<= 2` 且存在 `3..5` 只股票的高看板（高度 $H_{\max} > 820\text{ dp}$）时，系统底部控制条**本来就已经位于 $H_{\max}$ 下方**。
   - 因此让休眠中的 `@wide`、`@multi_0`、`@multi_1` 在主面板扩容动画彻底结束后的空闲期（延迟 `+740 ms` 与 `+880 ms` 错峰执行，绝不与前台动画争抢 `RenderThread`）静默预热外框至 $H_{\max}$。这样无论是点击 `+`（`1 → 2`）还是点击 `×`（`2 → 1`），全程均为 **`0` 次 `PXR-HWUI: Resize`**！
2. **异高双翼 Z 轴铁律（高翼永远在前：`16.4.dp > 15.2.dp`）**：
   - 在 `1 → 2` 或 `2 → 1` 期间，较矮副翼（例如 `820.dp` 空看板处在 `1450.dp` 共享外框中）上下带有透明区域。
   - 根据 `SPR` 深度缓冲法则，透明区域绝不能画在实心卡片前方！由于线性插值恒满足 $\text{height}_{\text{left}}(t) - \text{height}_{\text{right}}(t)$ 全程不变号，只需在过渡开始时（综合活跃看板与刚关闭看板的缓存快照高度）**始终将更高的一翼置于前层 $Z = 16.4\text{ dp}$、较矮的一翼置于后层 $Z = 15.2\text{ dp}$**，即可在每一帧保证前层实心高度 $\ge$ 后层高度，实现 **0 裁切、0 VST 穿透**。

---
## 附录：适用范围、代码锚点与验证清单

### 适用场景
- 看板内增删股票导致窗口高度在 `820 → 1135 → 1450 → 1768.dp` 间生长 / 收缩；异高双翼重叠过渡；系统底部控制条归位。

### 不适用场景
- 看板数量变化（横向分合）→ 见 `../pico-multi-board-split-merge/SKILL.md`。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt` → `PingPongMarketBoardSlot`, `IsolatedMarketBoardHost`, `BoardVisualSession`, `BoardModeChoreographer`, `DynamicCenteredCardShape`, `MAX_BOARD_SHELL_HEIGHT`

### 验证清单
- [ ] 生长时替身壳在 `alpha = 0f` 下实测像素高度到位并等待 7 个 VSync 后才上场。
- [ ] 收缩时先缩内部 2D 卡片，再在空闲期修剪外壳；动画中途不改可见壳高度。
- [ ] 休眠壳不写入、不读取共享会话的 `MutableState`。
- [ ] 回到 1～2 只股票后，系统底部控制条回到看板下沿。
