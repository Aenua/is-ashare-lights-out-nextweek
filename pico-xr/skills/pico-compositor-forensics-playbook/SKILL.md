---
name: pico-compositor-forensics-playbook
description: >-
  Hardware forensics and real-headset debugging playbook for PICO OS 6 SpatialUI
  multi-window apps using `pico-cli`, `adb logcat`, and `javap`. Use whenever
  diagnosing window convulsions, 1-frame VST flashes, stuck system Caption Bars,
  `SpatialWindow` cold-recreate freezes, or multi-window FPS drops on PICO Space
  Pro or PICO OS 6 hardware.
---

# PICO OS 6 空间窗口抽搐、闪屏与掉帧真机取证排查手册

人眼在头显高对比度 VST 视野下能轻易察觉单帧 `11 ms`（90Hz 下仅 1 帧）的穿透闪烁或 `120 ms` 的渲染线程停顿，而常规 Android 2D 截屏工具对此完全失明。本 Skill 汇总了在 **PICO Space Pro（PICO OS 6）** 上百试百灵的真机取证工作流。

---

## 一、 合成器与渲染线程日志签名速查表（`adb logcat`）

在执行增删看板或增删内容前后清空日志（`pico-cli adb logcat -c`），采集并检索以下黄金指标：

```powershell
pico-cli adb logcat -d --device <SERIAL> | Select-String -Pattern `
  "SpatialWindow.*(firstCreate|destroy)|PXR-HWUI.*(Resize|processNodeMetrics)|SPR-Page|BufferQueueReleaseDiag|texture is null|CaptionBar::setTransformByBoundingBox|APP_2D_JANK|SERVER_2D_JANK|PxrMetric"
```

| 日志特征关键字 | 精确物理含义 | 健康基线与故障定位方向 |
| :--- | :--- | :--- |
| `[SpatialWindow] destroy` + `[SpatialWindow] firstCreate` |某个 `Augment` `Dialog` 被 Compose 销毁并冷重建（每次重建阻塞约 `80～330 ms`）。 | **`1 ↔ 2` 过渡期间必须为 `0` 次**。若出现，立即用 `javap -c -p` 检查 `key(slot.instanceKey)` 内是否存在非对称的条件内联 Lambda（`startReplaceGroup`）。 |
| `PXR-HWUI: ... Resize ... w=... h=...` | 某个 `SpatialWindow` 重新分配了 Vulkan 交换链尺寸（阻塞进程内全局唯一 `RenderThread` 约 `100～125 ms`）。 | **`1 ↔ 2` 分合及 `0..2` 股切换期间必须为 `0` 次**；`2 ↔ 3+` 股扩容只允许在动画开始前的 `alpha = 0f` 离屏替身壳或动画结束 `+160..880 ms` 后的空闲期出现，**绝不允许出现在动画进行中途**。 |
| `PXR-HWUI: #Uni-Render# processNodeMetrics ... spatialNodeCount2: 2, renderNodeCount2: 1` | `PXR-HWUI` **并非每帧输出**该日志，而是每个持续提交渲染帧的 `SpatialWindow` **每满 450 帧（90Hz 下恰好 `5.0 s`）节流输出 1 次**。 | **处于 `DORMANT_HIDDEN`（`alpha = 0f`）的休眠窗口必须为 `0` 次输出**。若某个休眠窗口每隔 `~5.0 s` 与前台窗口同步刷出该指标，即为**跨 `Dialog` Compose Snapshot 90Hz 隐形乒乓重绘**的硬件铁证（立即检查休眠壳是否仍在读写跨窗共享会话的 `MutableState`）。 |
| `SPR-Page: [BufferQueueReleaseDiag] rebuild page` + `surfaceLowQ texture is null` | 焦点切换或 `FLAG_NOT_FOCUSABLE` 冲突导致 `SPR` 销毁重建窗口 `BufferQueue`，窗口瞬间变全透明漏出 1～2 帧 VST。 | **非输入框面板交互期间必须为 `0` 次**。检查是否误设了 `focusable = true` 或在 `SideEffect` 中篡改了 `FLAG_NOT_FOCUSABLE`。 |
| `WorldSpaceNative: CaptionBar::setTransformByBoundingBox` | 系统根据容器内**所有已挂载窗口（含 `alpha = 0f`）的最大高度包围盒**移动底部原生控制条。 | 核查 `targetPosition` 的 Y 值（如 `820.dp ≈ -0.3696 m`）：确认回落至 `<= 2` 股后所有隐藏高壳均已在空闲期修剪回 `820.dp`。 |
| `SPR-ClientJankMetrics` (`mLongestPhase[1/4/12]`) + `APP_2D_JANK` | 单窗口 2D 帧超时：`Phase[1]` 为主线程输入/遍历，`Phase[4]` 为 `RenderThread` 同步与 GPU 光栅化（含排队等待前序窗口），`Phase[12]` 为缓冲区提交。 | 若某窗口 `Phase[4]` 连续 `18～45 ms`：（1）检查是否有 `graphicsLayer` 在逐帧改变像素高度导致 `22 MB` `VkImage` 重分配；（2）检查侧边栏是否因闭包捕获 `rawT` 每帧无效重交 2D 帧。 |
| `PxrMetric: FPS=90/90, FrmLate=0, Stuck=0, Skip=0` | `com.pico.spatial.runtime` 每秒输出一次的真实双目合成帧率与 GPU 负载。 | 佩戴/亮屏稳态（`LayerCnt >= 1`）下动画全程应保持 **`89～90 / 90 FPS`**。注意：头显平放桌面未遮挡距离传感器时约 `10 s` 会自动进入 `LayerCnt=0, FPS=2/90` 省电休眠，测帧率前须唤醒并等待 `~3 s` 进入稳态。 |

---

## 二、 为什么必须用 `pico-cli capture screenshot` 而非 `adb screencap`？

1. **传统 `adb exec-out screencap` 的盲区**：它只截取 Android 2D 图层，**完全看不到 `SPR` 3D 深度缓冲（`DepthWrite = ON`）擦穿后方窗口漏出真实世界 VST 摄像头的破洞**！
2. **真实 VST 合成画面取证**：
   - 使用 `pico-cli capture screenshot --device <SERIAL> --out frame.jpeg --format json`（底层走 `app-function` 路由，即使在部分 ROM 因 `screenOff.picoPolicy == null` 限制 `capture record` 录屏时也 100% 可用；**切勿擅自改写用户设备的 `screen-timeout` 策略**）。
   - **慢动作逐帧采样法**：排查一闪而过的半帧 VST 穿透时，可临时将 `transitionDurationMs` 调至 `10000`（10 秒慢动作），在 $t \approx 0.15, 0.45, 0.80$ 连续抓取 VST 合成截图，检查重叠区深色 `#1C1C1E` / 蓝色分时图区域的色彩通道（实心 UI 呈显著蓝大于红 `B - R > +40`，一旦漏出暖色室内 VST 画面 `B - R` 会骤降至 `0` 附近），验证无误后恢复 `680 ms`。

---

## 三、 无干扰自动化回归压测技巧（避开 `Activity` 焦点扰动）

在真机自动化复现复杂多步交互（如「连续加到 5 只股票 → 新建看板 → 关闭看板 → 逐只删回 1 只股票」）以采集零噪音合成器日志时：
- 不要通过反复 `am start` 拉起 `Activity` 传 Intent（会引入额外的窗口生命周期与焦点切换噪音）；
- 可在 Debug 构建下临时注册一个仅响应内存态 `WorkbenchStore` 方法的轻量 `BroadcastReceiver`（验证完毕后**必须彻底移除并 `git checkout` 还原**，重新安装干净包交付），即可在不触碰任何 `WindowManager` 焦点的前提下，以毫秒级精度重放用户操作并审计每一条 `PXR-HWUI` / `SPR` 日志。

---
## 附录：适用范围、代码锚点与验证清单

### 适用场景
- 任何真机视觉异常（抽搐、闪屏、控制条卡住、掉帧）的取证与复现闭环。

### 不适用场景
- 输入类问题（点不中、点两次、误触）→ 见 `../pico-spatial-input-routing/SKILL.md` 的逐窗口输入日志方法。
- 判断 App 主线程是否卡顿 → `PxrMetric` 只反映系统合成器，应看 `Choreographer: Skipped N frames`（见 `../pico-fullspace-many-panels-performance/SKILL.md`）。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt` → `GlidingSpatialAugmentPanel`, `PingPongMarketBoardSlot`

### 验证清单
- [ ] 每次修复都附真机 `logcat` 前后对比（`PXR-HWUI` / `SPR-Page` / `PxrMetric` / `Choreographer`）。
- [ ] 截图使用 `pico-cli capture screenshot`，确认画面为用户视角合成结果。
- [ ] 临时诊断日志在提交前全部删除。
