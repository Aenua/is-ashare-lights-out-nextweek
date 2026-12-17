---
name: pico-xr-spatial-skills-index
description: >-
  Master index and architectural entry guide for the PICO OS 6 Native Multi-Window
  Spatial Application (`pico-xr/` / `com.aenua.lightsout.xr`), routing developers
  and AI agents to the 5 specialized hardware-verified PICO OS 6 SpatialUI skills
  under `pico-xr/skills/`.
---

# LightsOutXR — PICO OS 6 空间多窗口架构与五维 Skill 总纲 (`pico-xr/SKILL.md`)

本目录（`pico-xr/`，包名 `com.aenua.lightsout.xr`）是 **《大A下周关灯吗》** 在 **PICO OS 6（Spatial SDK `6.3.4`，90Hz VST 共享空间）** 上的原生多窗口空间计算客户端：通过 **Chaquopy（Python 3.12）** 零分叉内嵌仓库根目录的 45 源金融采集与两轮盲测辩论引擎（`../src`），并在 3D 共享空间内构建支持 **1～5 看板丝滑分合内弧环绕、0～12 股同屏纵向自适应扩容、40cm 近场推演扑克牌以及 45 源空间锚定组件** 的全息投研座舱。

在设计、修改、动画编排或排查任何 PICO OS 6 `Augment` / `SpatialWindow` 界面前，请按任务类型加载 `pico-xr/skills/` 下的 **5 个专项硬件实证 Skill**：

---

## 一、 `pico-xr/skills/` 五大专项 Skill 路由表

| 序号 | Skill 目录与入口文件 | 核心解决的问题与必读时机 |
| :---: | :--- | :--- |
| **1** | **[pico-os6-rendering-pipeline](skills/pico-os6-rendering-pipeline/SKILL.md)**<br>*双层异步渲染流水线与合成器原理* | **【总纲必读】** 阐明「每窗独立 `Dialog/BufferQueue` + **进程内全局唯一 `RenderThread`** → 跨进程异步投递 → `SPR-SpriteSurface` 3D 硬质塑料板（不排序 + 强开 `DepthWrite`）→ VST 现实叠加」完整流水线，以及 5 大底层合成器怪癖（UV 拉伸、3D 深度橡皮擦穿透 VST、焦点重建丢贴图、`CaptionBar` 全容器包围盒、右手系内弧偏航角）。 |
| **2** | **[pico-multi-board-split-merge](skills/pico-multi-board-split-merge/SKILL.md)**<br>*多看板 `1 ↔ 2 ↔ 5` 零 Resize 分合与内弧环绕* | 实现 `1280.dp` 单主看板与 `780.dp` 多看板之间的 **0 `PXR-HWUI: Resize`、0.00% VST 穿透** 魔术分合：常驻休眠池（`z = 6.0.dp`）、`±250.dp` 外边缘对接、翼内 2D Skia `SRC_OVER` 100% 实心混合、`10～14` 帧跨进程托底重叠、独立悬浮胶囊顶栏，以及 `R ≈ 1820.dp` 切线铰接内弧（接缝 `0.0 dp` Z 台阶）。 |
| **3** | **[pico-stunt-double-vertical-resize](skills/pico-stunt-double-vertical-resize/SKILL.md)**<br>*离屏替身乒乓纵向扩容与异高双翼过渡* | 实现看板增删股票时高度 `820 → 1135 → 1450 → 1768.dp` 的零抽搐平滑生长与收缩：`0..2` 股 `820.dp` 等高设计、`onSizeChanged` 实测像素 + 7 帧 Vulkan 提交双屏障、跨壳共享 `BoardModeChoreographer` 的**单写者 + 休眠零 Snapshot 订阅 + `uptimeMillis` 锚定契约**、严禁动画中途修剪旧壳、空闲期归位原生 `CaptionBar`，以及 3～5 股下 $H_{\max}$ 预热与**高翼在前（`16.4.dp > 15.2.dp`）**铁律。 |
| **4** | **[pico-compose-90fps-gpu-caching](skills/pico-compose-90fps-gpu-caching/SKILL.md)**<br>*Compose 槽位字节码稳定与 90Hz GPU 纹理缓存* | 攻克 Kotlin 2.0 `key(slot.instanceKey)` 内条件内联 Lambda 触发非对称 `startReplaceGroup` 销毁重建全部 `SpatialWindow`（`~331 ms` 硬卡顿）的编译器陷阱；通过绘制期 `Outline.Rounded` 动态圆角裁剪 + 恒定边界 `CompositingStrategy.Offscreen` `VkImage` 预烘焙 + 刚体平移静态图层单例，使 5 股满高度（`3530 px`）分合锁定 **90 / 90 FPS**。 |
| **5** | **[pico-compositor-forensics-playbook](skills/pico-compositor-forensics-playbook/SKILL.md)**<br>*真机合成器日志与 VST 截图取证排查手册* | 汇总 `PXR-HWUI`（含 `Resize` 与 `processNodeMetrics` 450 帧节流隐形重绘签名）、`SPR-Page`、`WorldSpaceNative`、`SPR-ClientJankMetrics`（`Phase[1/4/12]`）、`PxrMetric` 日志判读标准，以及为何必须使用 `pico-cli capture screenshot`（`app-function` 路由）配合慢动作采样检测 3D 深度缓冲 VST 破洞。 |

---

## 二、 全局不可违背的硬约束清单（Quick Checklist）

1. **纯正 SpatialUI 组件规范**：所有 2D UI 必须使用 `com.pico.spatial.ui.*` 并在容器根节点包裹 `PicoTheme { ... }`；**严禁引入任何 `androidx.compose.material*` 依赖**（详见 [AGENTS.md](AGENTS.md)）。
2. **外宽终身不可变，可见壳绝不改外高**：任何 `windowAlpha > 0f` 的 `Augment` 严禁发生外框像素宽高变化。
3. **重叠窗口外层 Alpha 严格二值化（`1.0f` 或退居 `z = 6.0.dp` 的 `0.0f`）**：严禁对重叠 `Augment` 使用 `0 < windowAlpha < 1`，严禁在重叠面板内留透明布局外边距。
4. **焦点最小化原则**：仅含 `TextField` 键盘输入的面板（左自选搜索栏、设置/交易弹窗）设 `focusable = true`，其余面板一律 `focusable = false`，`SideEffect` 内仅切换 `FLAG_NOT_TOUCHABLE`。
5. **金融核心零分叉**：A 股 `红涨绿跌`（`#E25352` / `#2EB86B`）、45 源采集、`T+1` 账本与两轮盲测逻辑 100% 复用 `../src` Python 内核（详见仓库根目录 [../SKILL.md](../SKILL.md)）。
