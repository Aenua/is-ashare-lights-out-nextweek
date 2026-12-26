---
name: lightsout-xr-pico-os6-spatial
description: >-
  Master architectural specification and AI Agent skill index for LightsOutXR
  (《大A下周关灯吗》, package `com.aenua.lightsout.xr`), a native PICO OS 6 Spatial SDK
  (`6.3.4`) mixed-reality financial research cockpit with an embedded Chaquopy Python 3.12
  45-source market engine and StressTest-Bayesian-V3 multi-agent deliberation pipeline.
---

# LightsOutXR — PICO OS 6 原生空间架构与五维实证 Skill 总纲 (`SKILL.md`)

本仓库（包名 `com.aenua.lightsout.xr`）是 **《大A下周关灯吗》** 面向 **PICO OS 6（Spatial SDK `6.3.4`，90Hz VST 混合现实）** 打造的原生空间金融看盘与多智能体策略推演客户端：

- **零外部后端内嵌双引擎**：通过 **Chaquopy（Python 3.12）** 在 APK 内部自包含运行 `app/src/main/python/src/` 下的 **45 源金融数据并发采集引擎**、`T+1` 持仓结算账本与 **`StressTest-Bayesian-V3` 五阶段波普尔反事实压测 + 贝叶斯三态赔率树终裁引擎**（纯 Python 依赖已离线内嵌，支持无宿主 Python 环境的云端确定性编译）。
- **双空间无缝协同架构（`[ 自选 | 推演 ]` 悬浮空间顶栏 + `⚙` 空间设置）**：
  1. **`自选`（Shared Space 多联屏投研工作台）**：默认展开左自选列表（`LeftWatchlistWindow`）、中主行情看板（`CenterMarketWindow`，支持 `1 ↔ 2 ↔ 5` 零 Resize 内弧分合与多股纵向同屏扩容）及右公告与 `7×24` 电报资讯窗（`RightNewsWindow`）。
  2. **`推演`（Full Space 90Hz 沉浸式 3D 曲面星座与近景手势舞台）**：切入 `82%` VST 柔和压暗穹顶，将最多 `99` 只自选股排布为 3D 曲面周趋势空间卡片阵列（支持 `L1 经典全景 / L2 极简大字 / L3 双排灵动` 样式切换），并在近景展开支持**免捏合开掌悬空轻拂（Open-Hand Air Flick）+ 食指入盒下压触发**的 3D 推演扑克卡与无框极简杂志版式深度研报（`OnlinePredictionReportPanel.kt`）。

在设计、修改、动画编排或排查任何 PICO OS 6 `Augment` / `SpatialWindow` / `Stage` 界面前，请按任务类型加载 `skills/` 目录下的 **9 个专项真机实证 Skill**：

---

## 一、`skills/` 九大 PICO OS 6 真机实证 Skill 路由表

| 序号 | Skill 目录与入口文件 | 核心解决的问题与必读时机 |
| :---: | :--- | :--- |
| **1** | **[pico-os6-rendering-pipeline](skills/pico-os6-rendering-pipeline/SKILL.md)**<br>*双层异步渲染流水线与合成器原理* | **【总纲必读】** 阐明「每窗独立 `Dialog/BufferQueue` + **进程内全局唯一 `RenderThread`** → 跨进程异步投递 → `SPR-SpriteSurface` 3D 硬质表面（不排序 + 强开 `DepthWrite`）→ VST 现实叠加」完整流水线，以及 5 大底层合成器边界约束（UV 拉伸、3D 深度缓冲穿透 VST、焦点重建丢贴图、`CaptionBar` 包围盒、右手系内弧偏航角）。 |
| **2** | **[pico-multi-board-split-merge](skills/pico-multi-board-split-merge/SKILL.md)**<br>*多看板 `1 ↔ 2 ↔ 5` 零 Resize 分合与内弧环绕* | 实现 `1280.dp` 单主看板与 `780.dp` 多看板之间的 **0 `PXR-HWUI: Resize`、0.00% VST 穿透** 丝滑分合：常驻休眠池（`z = 6.0.dp`）、`±250.dp` 外边缘对接、翼内 2D Skia `SRC_OVER` 实心混合、`10～14` 帧跨进程托底重叠、独立悬浮胶囊顶栏，以及 `R ≈ 1820.dp` 切线铰接内弧（接缝 `0.0 dp` Z 台阶）。 |
| **3** | **[pico-stunt-double-vertical-resize](skills/pico-stunt-double-vertical-resize/SKILL.md)**<br>*离屏替身乒乓纵向扩容与异高双翼过渡* | 实现看板增删股票时高度 `820 → 1135 → 1450 → 1768.dp` 的零抽搐平滑生长与收缩：`0..2` 股 `820.dp` 等高设计、`onSizeChanged` 实测像素 + 7 帧 Vulkan 提交双屏障、跨壳共享 `BoardModeChoreographer` 单写者契约、空闲期归位原生 `CaptionBar`，以及高翼在前（`16.4.dp > 15.2.dp`）遮挡准则。 |
| **4** | **[pico-compose-90fps-gpu-caching](skills/pico-compose-90fps-gpu-caching/SKILL.md)**<br>*Compose 槽位字节码稳定与 90Hz GPU 纹理缓存* | 攻克 Kotlin 2.0 `key(slot.instanceKey)` 内条件内联 Lambda 触发非对称 `startReplaceGroup` 重建 `SpatialWindow` 的编译器陷阱；通过绘制期 `Outline.Rounded` 动态圆角裁剪 + 恒定边界 `CompositingStrategy.Offscreen` `VkImage` 预烘焙 + 刚体平移静态图层单例，使多股满高度分合稳定锁定 **90 / 90 FPS**。 |
| **5** | **[pico-compositor-forensics-playbook](skills/pico-compositor-forensics-playbook/SKILL.md)**<br>*真机合成器日志与 VST 截图取证排查手册* | 汇总 `PXR-HWUI`、`SPR-Page`、`WorldSpaceNative`、`SPR-ClientJankMetrics`、`PxrMetric` 日志判读标准，以及使用 `pico-cli` 进行真机空间画面与帧率验证的标准闭环。 |
| **6** | **[pico-spatial-input-routing](skills/pico-spatial-input-routing/SKILL.md)**<br>*眼手交互、重复投递与新窗误触* | 手势射线能点但**眼手交互点不动**（宿主 2560×1440 空白窗口拦截捏合）、一次捏合触发两次、新窗口滑入接住同一次捏合、父容器「抬手激活」抢回焦点；附逐窗口只读日志取证方法。 |
| **7** | **[pico-fullspace-many-panels-performance](skills/pico-fullspace-many-panels-performance/SKILL.md)**<br>*Full Space 数十张空间卡片的 90Hz 性能与低耗动效* | 39～99 张 `AttachmentPanel` 卡片场景：正确指标（`Choreographer Skipped` 而非 `PxrMetric`）、高频状态就地读取、稳定参数跳过重组、`drawWithCache`、静止卡片零写入、分批挂载，以及入场波浪 / 点选轻弹 / 价格闪烁等事件驱动动效。 |
| **8** | **[pico-chaquopy-llm-networking](skills/pico-chaquopy-llm-networking/SKILL.md)**<br>*应用内嵌 Python 调用大模型* | 电脑通、头显不通的分层定位；`certifi` 证书、按服务商 HTTP 代理（Android 系统代理对内嵌 Python 无效）、约 8 秒连通性预检与中文诊断、HTTP 状态翻译、Key 输入清洗、零宿主 Python 构建。 |
| **9** | **[pico-vibelab-release-pitfalls](skills/pico-vibelab-release-pitfalls/SKILL.md)**<br>*Vibe Lab 发布与更新避坑* | 资料更新审核期间版本更新被锁（`active info update`）的应对；`uri:` 复用已上传素材；素材规格；提交前检查清单。 |

### 按症状快速定位

| 症状 | 先读 |
| :--- | :--- |
| 窗口缩放时文字 / K 线拉伸抖动 | Skill 1 → Skill 3 |
| 新增 / 关闭看板时闪一下现实背景 | Skill 1 → Skill 2 |
| 点击某个面板后它消失 1～2 帧 | Skill 1（焦点重建） |
| 系统底部控制条悬在半空 | Skill 3 |
| 切换时窗口被销毁重建、卡顿约 0.3 s | Skill 4 |
| 手势射线能点、眼手交互点不动 | Skill 6 |
| 点一次触发两次 / 新窗口被同一次捏合误点 | Skill 6 |
| Full Space 卡片多了变卡 | Skill 7 |
| 模型在电脑能用、头显上连不上 / 一直验证中 | Skill 8 |
| Vibe Lab `commit` 被拒、素材复用 | Skill 9 |
| 任何真机异常的取证 | Skill 5 |

### 改动后必跑的检查

1. `./gradlew assembleDebug` 编译通过，安装到真机后启动。
2. 受影响的交互分别用**眼手交互**与**手势射线**各验证一次。
3. `logcat` 无 `PXR-HWUI: Resize` / `SPR-Page: rebuild page` / 大段 `Choreographer: Skipped`。
4. `python scripts/check_skill_anchors.py` 通过（文档引用的源码与标识符均存在）。
5. 临时诊断日志已删除；仓库中无密钥与 `__pycache__`。

---

## 二、全局不可违背的硬约束清单（Engineering Invariants）

1. **纯正 SpatialUI 组件规范**：所有 2D/空间界面统一使用 `com.pico.spatial.ui.*` 并在容器根节点包裹 `PicoTheme { ... }`，**零引入 `androidx.compose.material*` 依赖**。
2. **外宽恒定与重叠窗口二值化 Alpha**：任何可见 `Augment`（`windowAlpha > 0f`）严禁动态改外框像素尺寸；重叠窗口外层 Alpha 严格二值化（`1.0f` 或休眠态 `0.0f`），杜绝深度缓冲擦穿 VST。
3. **Full Space 空间输入与手势防回带**：
   - `SpatialStubActivity` 与 Shared Space 主 Activity 的宿主空 2D `Window` **始终**保持 `FLAG_NOT_TOUCHABLE`，防止拦截空间顶栏、看板按钮与近场手势（眼手交互尤其容易被其拦截，见 Skill 6）；
   - 近景 3D 推演卡片坚持使用 `OpenHandAirFlickGesture.kt` 的**免捏合开掌悬空轻拂脉冲离合器 + 食指入盒下压状态机**，严禁改为 1:1 持续手部位置跟随，避免回手复位时反向带回卡片。
4. **Chaquopy 零宿主依赖云端构建契约**：
   - `app/src/main/python/` 下已内嵌 8 个纯 Python 运行时依赖包（`anyio`、`certifi`、`dotenv`、`h11`、`httpcore`、`httpx`、`idna`、`typing_extensions.py`），切勿在 `app/build.gradle.kts` 中添加需要宿主 Python 的 `pip { install(...) }`，且提交前确保无残留 `__pycache__`。
5. **A 股金融语义与盲测隔离**：严格保持 A 股 **`红涨绿跌`（`#E25352` / `#2EB86B`）** 视觉极性；立论（Node 2）、压测（Node 3）、终裁（Node 4）对个人持仓严格物理盲隔离，仅在 Node 5 操作建议阶段映射 `T+1` 持仓账本。
