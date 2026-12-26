---
name: pico-os6-rendering-pipeline
description: >-
  Mental model and hardware-verified architecture of the PICO OS 6 Shared Space
  window rendering pipeline (per-Dialog ViewRootImpl/BufferQueue + process-wide
  singleton RenderThread -> asynchronous SPR-SpriteSurface 3D quads -> VST
  passthrough), explaining why resize convulsions, 3D depth-eraser VST holes,
  focus BufferQueue rebuilds, and CaptionBar AABB shifts occur. Read this first
  before building or debugging multi-window SpatialUI apps on PICO OS 6.
---

# PICO OS 6 空间窗口双层异步渲染流水线与底层合成器原理

在 PICO OS 6 的空间共享模式（**Shared Space**）下，空间窗口并不是像传统手机那样“一层一层叠在同一个 2D 平面屏幕上混合画出来”的，而是采用了 **「App 进程内 2D 画布先印好贴纸 → 跨进程异步投递至 3D 空间合成器裱上悬浮画框 → 叠加到真实世界摄像头画面（VST）上」** 的双层异步流水线架构。

理解这套底层流水线，是彻底消灭窗口缩放抽搐（`PXR-HWUI: Resize`）、动画切穿现实背景（VST 闪屏）、点击面板瞬间消失（`SPR-Page: rebuild page`）以及多窗口掉帧的总钥匙。

---

## 一、 窗口的本质：披着 3D 外衣的独立 Android `Dialog`

在 SpatialUI 代码里每挂载一个空间面板（`Augment` 或 `WindowContainer`），PICO OS 6 底层都在跨进程同时维护两套实体：

1. **2D 内容生产车间（App 进程内）**
   - 每一个 `Augment` 本质上都是一个**独立的 Android `Dialog`**，拥有自己专属的 `ViewRootImpl`、Vulkan 交换链上下文（`PXR-HWUI` `CanvasContext`）以及专属的跨进程图像传输队列（**`BufferQueue`**）。
   - 你在 Jetpack Compose 里编写的按钮、文字、多股 K 线图，都会先在这里被 Skia / Vulkan 引擎光栅化成一张平面的 2D 纹理贴图。
   - **关键硬件铁律（全局共享单 `RenderThread`）**：虽然每个 `Dialog` 拥有各自独立的 `ViewRootImpl` 和 `BufferQueue`，但 Android `libhwui` 的硬件加速渲染线程 **`RenderThread` 在同一个 App 进程内是全局单例的**（真机日志中同一进程的 10 个 `SpatialWindow` 共享同一个 `RenderThread` `TID`）。这意味着：**哪怕在后台修改一个 `alpha = 0f` 隐藏窗口的尺寸，或者让侧边栏窗口提交一帧毫无变化的重绘，都会在同一条 `RenderThread` 上串行排队，直接阻塞正在播放动画的主窗口！**

2. **3D 空间悬浮画框（系统合成进程 `com.pico.spatial.runtime`）**
   - PICO 的空间运行时（**`SPR`**）会在 3D 世界坐标系里创建一个矩形平面网格（**`SPR-SpriteSurface` quad**），就像在半空中挂起一块硬质画框，专门从对应的 `BufferQueue` 消费最新送达的 2D 贴图。

```mermaid
flowchart LR
    subgraph App["App 进程 (Single Shared RenderThread)"]
        D1["Augment A (Dialog)\nViewRootImpl + Swapchain"]
        D2["Augment B (Dialog)\nViewRootImpl + Swapchain"]
        D3["Augment C (Dialog)\nViewRootImpl + Swapchain"]
        RT["全局唯一 RenderThread\n(串行执行 Resize / Vulkan Draw)"]
        D1 & D2 & D3 --> RT
    end
    subgraph IPC["各自独立的异步跨进程队列 (1~3 VSync 时间差)"]
        BQ1["BufferQueue A"]
        BQ2["BufferQueue B"]
        BQ3["BufferQueue C"]
    end
    subgraph SPR["系统空间合成器 (com.pico.spatial.runtime @ 90Hz)"]
        Q1["3D Quad A (DepthTest+DepthWrite)"]
        Q2["3D Quad B (DepthTest+DepthWrite)"]
        Q3["3D Quad C (DepthTest+DepthWrite)"]
        VST["真实世界摄像头画面 (VST Passthrough)"]
    end
    RT --> BQ1 --> Q1 --> VST
    RT --> BQ2 --> Q2 --> VST
    RT --> BQ3 --> Q3 --> VST
```

---

## 二、 单帧画面的诞生流水线（以 90Hz / `11.1 ms` 为例）

头显每秒刷新 90 次（每帧预算仅 **`11.1 ms`**，即 1 个 VSync），一帧画面从 Compose 状态变成眼前的全息窗口要走完三步：

1. **第一步：2D 内部绘制（Compose → `RenderThread` → Vulkan 贴图）**
   - App 主线程完成发生变化的 `Dialog` 的测量与录制（Record DisplayList），交给**进程内唯一的 `RenderThread`** 光栅化为 2D 图像并推入该窗口自己的 `BufferQueue`。
2. **第二步：跨窗口异步跨进程投递（各自独立、互不同步）**
   - 不同 `Dialog` 的 `BufferQueue → SPR` 消费链路**没有跨窗口原子事务锁**。哪怕你在同一帧 Compose 代码里同时令窗口 A 隐藏（`1f → 0f`）、窗口 B 显示（`0f → 1f`），它们的缓冲区被 `SPR` 真正锁存上屏的时间也常常相差 **1～3 个 VSync（`11～33 ms`）**，裸切必然产生空窗闪屏。
3. **第三步：3D 空间合成、深度测试与 VST 叠加**
   - `SPR` 先铺好双目摄像头拍到的真实世界画面（VST 背景），再按 `WindowManager` 窗口列表顺序把各窗口最新送达的 2D 贴图“裱”到各自的 3D 矩形画框（Quad）上，结合头部 6DoF 位姿做双目透视投影与 ATW 时间扭曲，输出至头显屏幕。

---

## 三、 决定画面生死的 5 个底层“硬件怪癖”

因为管“3D 画框几何”的模块与管“2D 贴纸绘制”的模块异步解耦，且 3D 合成器为保 90Hz 做了激进的深度缓冲简化，产生了 5 个与手机/桌面截然不同的底层特性：

| 渲染环节 | PICO OS 6 底层合成器的真实逻辑 | 直接导致的视觉灾难 | 工程破局铁律 |
| :--- | :--- | :--- | :--- |
| **1. 动态改尺寸：画框快、贴纸慢**<br>(`PXR-HWUI: Resize`) | `SpaceWindowManager` 在第 0 帧瞬间放大/缩小 3D 画框；但 `PXR-HWUI` 重新申请 Vulkan 交换链并画好新尺寸 2D 贴纸需 **2～4 帧（`22～45 ms`）**。在此期间 `SPR` 把旧贴纸按 `UV [0..1]` 强行扯开铺满新画框，且 `Resize` 会阻塞共享 `RenderThread` 约 `120 ms`。 | 窗口动态缩放时文字和 K 线发生剧烈橡皮筋拉伸抽搐；后台窗口乱做 Resize 也会卡死前台动画。 | **外宽终身不可变**（`1280.dp` 与 `780.dp` 分池常驻）；纵向扩容必须在 **`alpha = 0f` 离屏替身壳**上实测到位后再切换上场，动画中途严禁修剪旧壳。 |
| **2. 多窗口遮挡：不按远近排序 + 强开深度写入**<br>(`DepthTest=ON, DepthWrite=ON`) | 常规 3D 引擎渲染半透明物体须按 Z 轴由远及近排序；但 `SPR` 直接按 `WindowManager` 列表顺序绘制，且**同时开启 `DepthTest` 与 `DepthWrite`**。靠前的窗口（`z_front`）一旦先画，哪怕局部半透明（`0 < alpha < 1`）甚至完全透明（`alpha = 0` 外边距），也会在整个矩形范围内写死近处深度值；后画的后方实心窗口（`z_back`）因深度测试失败被 GPU 整片丢弃。 | 前方窗口的半透明过渡或透明外边距像**“3D 深度橡皮擦”**一样把背后的实心窗口擦穿，直接漏出摄像头拍到的现实世界（一瞬间切到 VST）。 | 重叠窗口**严禁使用 `0 < windowAlpha < 1` 跨窗淡入淡出**，**严禁在面板内留透明顶部外边距**（悬浮顶栏必须拆成独立 `Augment`）；异高双翼重叠时**高翼永远置前（$Z_{\text{tall}} > Z_{\text{short}}$）**，所有交叉溶解必须在同一块不透明画布内部用 2D Skia 合成。 |
| **3. 焦点与 Flag 抖动：推倒重建画布**<br>(`SPR-Page: rebuild page`) | 用户视线捏合触发 `WindowManager` 焦点转移，或代码在 `SideEffect` 中修改 `FLAG_NOT_FOCUSABLE` 与 SDK `DialogWrapper` 打架时，运行时直接销毁并重建 `BufferQueue`（期间 `surfaceLowQ texture is null`，系统用全透明贴图顶替）。 | 点击或切换不同面板时，窗口突然彻底消失 **1～2 帧（`11～22 ms`）**，闪一下现实背景。 | **仅含键盘输入框的面板设 `focusable = true`**，其余交互面板一律 `focusable = false`（视线捏合、点击、滚动 100% 正常可用）；`SideEffect` 仅允许切换 `FLAG_NOT_TOUCHABLE`。 |
| **4. 系统底部控制条：全窗口包围盒定位**<br>(`CaptionBar::setTransformByBoundingBox`) | `WorldSpaceNative` 按同一容器内**所有已挂载 `SpaceWindow`（即便 `alpha = 0f` 完全隐藏）的最大高度 3D 包围盒**计算系统原生底部拖拽条（Caption Bar）的 Y 坐标。 | 若回落到 1～2 只股票后离屏替身壳仍停留在 `1450/1768.dp`，底部控制条会悬在半空下移不归位；反之在 3～5 股下提前预热双翼到 $H_{\max}$ 则控制条 **0 位移**。 | 1～2 股稳态下在动画结束后的空闲期（`+160..880 ms`）将休眠壳修剪回紧凑 `820.dp`；1～2 看板含 3～5 股时利用空闲期静默预热共享 $H_{\max}$ 包络，实现 `1 ↔ 2` **0 次 Resize**。 |
| **5. 动态世界尺度与右手系偏航角**<br>(`WorldScale.Dynamic`) | `SPR` 的 `Rotation3D(deg, RotationAxis3D.Y)` 采用**右手系 `+Y = Up`**，坐姿有效观察球半径约 **`R_eye ≈ 1820 dp`（`~1.32 m`）**。若误按 `3400 dp` 计算或正负号写反，多看板会摊成朝向肩膀外侧的平板墙。 | 创建 3～5 个看板后，两侧面板不朝向用户眼睛，边缘阅读斜视严重。 | 左侧面板（`x < 0`）取 **`+yawDeg > 0`**、右侧面板（`x > 0`）取 **`-yawDeg < 0`**，沿 `R ≈ 1820 dp` 做切线边缘铰接（接缝 Z 台阶恒为 `0.0 dp`）。 |

---

## 四、 一张对照表看懂：传统手机渲染 vs PICO OS 6 空间渲染

- **传统 Android 手机渲染（`SurfaceFlinger` 2D 叠层）**：
  所有 View / Window 都在同一个 2D 屏幕平面里由下往上老老实实做像素 Alpha 混合——前面面板透明 `50%`，就自然露出后面面板的 `50%`，随时改宽高也都在同一帧重新排版绘制。
- **PICO OS 6 空间窗口渲染（悬浮在现实世界里的「硬质塑料板」）**：
  每个 `Augment` 都是挂在半空中的一块**硬质不透明塑料板**：
  1. **塑料板尺寸订好就别在台前改**——当场改尺寸，印刷贴纸会慢 2～4 帧被强行扯变形；真要换高板子，让替身板在后台（`alpha = 0, z = 6.dp`）裁好印妥后再瞬间替身上场。
  2. **塑料板上别留透明窟窿，也别把整块板调成半透明叠在别的板前面**——它的 3D 深度阴影会像橡皮擦一样把背后的塑料板直接擦穿漏出现实房间。
  3. **一切丝滑的宽度分裂、内容交叉淡入淡出、高度收拢，都在同一块实心塑料板内部的 2D 印刷层（Skia/Vulkan 画布）里合成完 `100%` 不透明像素再送出车间**。
  4. **两块塑料板交接班时，底下的旧板子要多垫 `6～14` 帧**，等新板子的贴纸真正被 `SPR` 锁存上屏后再撤走；且所有不改图案只做空间滑移的塑料板一律复用现成 GPU 贴图，绝不挤占进程内唯一的那条 `RenderThread`。

---

## 五、 配套专项工程 Skill 导航

- **多看板 `1 ↔ 2 ↔ 5` 零 Resize 空间分合与切线内弧编排**：见 `../pico-multi-board-split-merge/SKILL.md`
- **多股纵向扩容（离屏替身乒乓切换与异高双翼形变）**：见 `../pico-stunt-double-vertical-resize/SKILL.md`
- **Compose 槽位字节码稳定性与 90Hz Vulkan `Offscreen` 纹理缓存**：见 `../pico-compose-90fps-gpu-caching/SKILL.md`
- **真机合成器日志审计与 VST 截图取证排查手册**：见 `../pico-compositor-forensics-playbook/SKILL.md`

---
## 附录：适用范围、代码锚点与验证清单

### 适用场景
- 新建或改造任何 PICO OS 6 Shared Space 多窗口（`Augment` / `SpatialWindow`）界面前，建立渲染流水线心智模型。
- 排查窗口缩放拉伸、VST 闪屏、点击后面板闪一下、系统底部控制条错位、多窗口掉帧。

### 不适用场景
- Full Space 中数十张 `AttachmentPanel` 卡片的卡顿 → 见 `../pico-fullspace-many-panels-performance/SKILL.md`。
- 眼手交互点不中、单次捏合触发两次等输入问题 → 见 `../pico-spatial-input-routing/SKILL.md`。

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt` → `GlidingSpatialAugmentPanel`, `StaticOpaqueGraphicsLayerBlock`, `StaticHiddenGraphicsLayerBlock`, `FLAG_NOT_TOUCHABLE`, `DORMANT_PARKED_Z_DP`

### 验证清单
- [ ] 可见窗口（`windowAlpha > 0f`）的外框宽高在动画期间不变。
- [ ] 重叠窗口外层透明度只取 `1f` 或休眠 `0f`，跨窗淡入淡出全部在同一块不透明画布内完成。
- [ ] 只有含输入框的面板 `focusable = true`；`SideEffect` 中只切换 `FLAG_NOT_TOUCHABLE`。
- [ ] 真机 `logcat` 中动画期间无 `PXR-HWUI: Resize` 与 `SPR-Page: rebuild page`。
