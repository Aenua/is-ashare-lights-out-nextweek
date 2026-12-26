---
name: pico-spatial-input-routing
description: >-
  Real-headset verified input routing rules for PICO OS 6 SpatialUI multi-window
  (Augment / SpatialWindow / AttachmentPanel) apps. Use whenever a button works with
  the hand ray but not with eye-hand (gaze + pinch), a tap only focuses a window
  instead of clicking, one pinch triggers an action twice, a newly spawned window
  "eats" or mis-receives the same pinch, or a parent tap-to-activate handler steals
  focus back after a child button acted.
---

# PICO OS 6 空间多窗输入路由：眼手交互、重复投递与新窗误触

本 Skill 总结《大A下周关灯吗》在 PICO OS 6 真机（Spatial SDK `6.3.4`）上，排查「第一个看板的 `＋` 在 3 个看板后眼手交互点不动、手势射线却能点」「点一次 `＋` 出现两个看板」「刚加的看板被同一次捏合关掉」时得到的 **4 条输入路由规律**与**标准排查方法**。

---

## 一、症状速查表

| 症状 | 根因 | 标准解法 |
| :--- | :--- | :--- |
| 手势射线能点，**眼手交互（注视 + 捏合）点不动**，且只在某个布局下复现 | 系统默认的 **2560×1440 宿主 2D 窗口**（所有 `Augment` 背后的空白 Activity 窗口）可触摸，眼手交互把捏合判给了它 | 宿主窗口常驻 `FLAG_NOT_TOUCHABLE`（**只动这一个 flag**，不动 `FLAG_NOT_FOCUSABLE`） |
| 点一次按钮，动作执行**两次** | 系统在一次捏合后约 **1 s** 又向同一控件补投一次按下（窗口布局正变化时尤其明显） | 按钮在**抬起**时触发（`clickable`），业务层再加 **≥ 1.5 s** 的同类操作防抖 |
| 新增窗口后，新窗口上的按钮（如 `✕`）被**同一次捏合**点中 | 新窗口滑入时恰好位于仍在捏合的射线 / 注视点下，收到一次新的 down/up | 结构变化（新增窗口）后 **1 s 内忽略破坏性操作**（关闭 / 删除） |
| 子按钮成功执行后，焦点又被拉回父容器所在窗口 | 父容器用 `PointerEventPass.Final` 的「抬手激活本窗口」处理器，在子按钮 `onClick` 之后执行 | 父处理器记录按下时的激活 ID；若手势期间激活 ID 已变或子控件已消费按下，则跳过激活 |

---

## 二、规律 1：宿主窗口必须在所有页面保持不可触摸

PICO OS 6 的 `Activity` 默认带一块 **2560×1440 的空白 2D 宿主窗口**。应用的可交互内容全部放在独立的 `Augment` / `SpatialWindow` 面板中时，这块宿主窗口在视觉上不可见，却仍参与命中测试：

- **手势射线**按几何先命中前方面板，通常不受影响；
- **眼手交互**按注视点选择目标，在特定布局下（本项目：3 个看板时最左侧第一个看板右上角）会**把捏合判给宿主窗口**。

真机日志实证（为每个窗口根节点加 `PointerEventPass.Initial` 只读日志后）：

```
09:25:16.079 down w=780.0 x=-387.7 ... at=(1361,77)   ← 手势射线：命中第一个看板，add(+) click
09:25:18.045 HOST window down at=(243,15)              ← 眼手交互：7 次捏合全部落到宿主窗口
09:25:18.853 HOST window down at=(242,40)
...
```

标准写法（与 Full Space `SpatialStubActivity` 同一模式，**Shared Space 页面也必须常驻**，不能只在 Full Space 时设置）：

```kotlin
DisposableEffect(activity) {
    val hostWin = activity?.window
    hostWin?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) // 仅此一个 flag
    onDispose { hostWin?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) }
}
```

> 各 `Augment` 是独立 `Dialog` 窗口，flag 互不继承；设置弹窗等需要输入法的面板继续用 `Augment(focusable = true)`，不受影响。

---

## 三、规律 2：一次捏合可能被补投为两次按下

日志实证：一次捏合 → `09:21:12.199 add(+) down`，随后 `09:21:13.168` **同一控件再次收到 down**（间隔约 1 s，正值新看板窗口创建 / 布局滑动）。

- **不要**把创建窗口类按钮改成「按下即触发」来规避焦点问题：按下触发 + 短防抖（如 450～700 ms）会让补投的第二次按下也生效 → 一次捏合新增两个窗口。
- 标准做法：按钮使用 `clickable`（抬起触发）；在 Store 层对「新增窗口」这类结构性操作加 **≥ 1.5 s** 全局防抖（按控件局部防抖不够，因为补投可能落在另一个窗口的同名按钮上）。

---

## 四、规律 3：新窗口会接住仍在进行的捏合

新窗口带滑入动画出现时，若其上的按钮恰好在用户仍保持捏合的射线 / 注视点下，系统会向**新窗口**投递一次完整的 down/up。日志实证：

```
09:14:25.385 addMarketBoard ...                                   ← 第一个看板的 ＋ 新增 board-2
09:14:26.249 board gesture id=board-2 consumedByChild=true activeNow=board-primary  ← 同一次捏合落到 board-2 的 ✕，board-2 被关闭
```

用户感知为「点了 ＋ 没反应，第一个窗口被选中」。标准解法：在 Store 层记录最近一次结构变化时间，**新增后 1 s 内忽略关闭 / 删除**等破坏性操作：

```kotlin
fun closeMarketBoard(id: String) {
    if (SystemClock.uptimeMillis() - lastBoardAddAtMs < 1_000L) return
    ...
}
```

---

## 五、规律 4：父容器「抬手激活」不得覆盖子按钮的结果

常见写法是在看板根 `Box` 上用 `PointerEventPass.Final` 监听整次手势，抬手后若本看板非激活则激活它。问题：子按钮（如 `＋` 新增看板并把激活 ID 设为新看板）的 `onClick` 在 Main pass 先执行，父处理器随后又把激活 ID 改回自己。

```kotlin
.pointerInput(boardId) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        val consumedByChild = down.isConsumed
        val activeAtDown = store.state.value.activeId
        do { val ev = awaitPointerEvent(PointerEventPass.Final) } while (ev.changes.any { it.pressed })
        val activeNow = store.state.value.activeId
        if (!isActive && !consumedByChild && activeNow == activeAtDown) store.setActive(boardId)
    }
}
```

---

## 六、标准排查方法（必须先取证再修）

1. **区分输入方式**：让用户分别用「眼手交互」和「手势射线」复现。只有一种失败 → 命中测试 / 宿主窗口问题；两种都失败 → 业务逻辑或补投 / 误触问题。
2. **给每个窗口根节点加只读日志**（`PointerEventPass.Initial`、不消费），打印窗口宽度、位姿 `x/z/yaw`、模式与是否不可触摸；宿主 Activity 根节点也要加，标记为 `HOST`。
3. **业务层日志**：在新增 / 关闭 / 激活入口打印调用来源与当时数量，确认是「没收到」「收到两次」还是「收到后被撤销」。
4. **无障碍语义驱动回归**：`pico-cli interact query/act` 可按 `contentDescription` 点击按钮，验证业务逻辑（它绕过命中测试，不能证明眼手交互可用）。
5. 修复后**删除全部临时日志**再提交。

---
## 附录：适用范围、代码锚点与验证清单

### 不适用场景
- 视觉类问题（闪屏、拉伸、掉帧）→ 见 `../pico-compositor-forensics-playbook/SKILL.md`。
- 近场手部追踪手势（开掌轻拂、食指下压）本身的状态机设计 → 见 `app/src/main/java/com/aenua/lightsout/xr/ui/stage/OpenHandAirFlickGesture.kt`。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt` → `FLAG_NOT_TOUCHABLE`, `consumedByChild`, `activeAtDown`, `showAddBoardButton`, `latestOnAddBoard`
- `app/src/main/java/com/aenua/lightsout/xr/state/WorkbenchStore.kt` → `BOARD_ADD_GUARD_MS`, `BOARD_CLOSE_AFTER_ADD_GUARD_MS`, `lastBoardAddAtMs`, `addMarketBoard`, `closeMarketBoard`
- `app/src/main/java/com/aenua/lightsout/xr/ui/stage/FullSpaceDebateStageScreen.kt` → `FLAG_NOT_TOUCHABLE`, `triggerOnPressDown`

### 验证清单
- [ ] 每个可交互面板分别用**眼手交互**与**手势射线**各点 3 次，均命中。
- [ ] 连续快速捏合 `＋`：每次只新增一个窗口；新窗口不会被同一次捏合关闭。
- [ ] 子按钮操作后，焦点停留在操作结果对应的窗口上。
- [ ] 临时输入诊断日志（如 `LO_WIN`）在提交前全部删除。
