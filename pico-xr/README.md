# 【PICO Space Program 参赛作品】大A下周关灯吗 (Is A-Share Lights-Out Next Week? — PICO OS 6 Spatial Edition)

> **“靠水晶球谋生的人，早晚得学会吞碎玻璃。所有预测模型都是错的，但有些是有用的，能帮你做好准备。”**
>
> **应用包名**：`com.aenua.lightsout.xr` · **版本**：`V1.0.1` · **技术栈**：PICO OS 6 Native Spatial SDK (`6.3.4`, Kotlin + SpatialUI Compose + Embedded Chaquopy Python `3.12`) · **同源桌面 / Web 主仓库**：[Aenua/is-ashare-lights-out-nextweek](https://github.com/Aenua/is-ashare-lights-out-nextweek)

[设计理念（低 Harness Debt）](#一设计理念消除脚手架技术债harness-debt与贝叶斯证伪推演) | [推演白盒拆解与精算白皮书](docs/deliberation-walkthrough-and-math.md#中文) | [双模态空间工作流](#二双模态空间工作流shared-space--full-space) | [系统架构](#三系统架构) | [PICO OS 6 真机渲染与交互工程](#四pico-os-6-原生空间渲染与交互工程) | [开源 Skill 手册（9 篇）](#五开源贡献9-篇-pico-os-6-空间工程-skill-手册) | [本地构建](#七本地构建与运行) | [版本变更](CHANGELOG.md)

![大A下周关灯吗](docs/images/poster.jpg)

**《大A下周关灯吗》** 是一款 **PICO OS 6 原生空间交易工作台**。融合 **Shared Space（共享空间多联屏看盘）** 与 **Full Space（全空间趋势复盘与免捏合隔空手势推演）** 双模态协同，在 APK 内部零外部后端自包含运行 **45 路金融数据** 与 **贝叶斯证伪模型（`StressTest-Bayesian-V3`）**，基于 **低 Harness Debt** 的多模型高自主推演，评估下一周多空期望。

---

## 一、设计理念：消除「脚手架技术债（Harness Debt）」与贝叶斯证伪推演

大模型涉足证券投研，常受制于四重结构性偏误：**卖方语料天然唱多偏误、多空角色扮演诱导的选择性截断样本、个人持仓成本锚定（回本执念），以及缺乏外部视角基准率锚的拍脑袋单点预测**。

所谓 **「脚手架技术债（Harness Debt）」**，是指工程端为迁就早期弱模型而搭建的繁琐认知拐杖，在底层模型步入新一代原生深度思考旗舰后反而沦为束缚推理、制造幻觉与内耗的负资产。本项目将主仓库的 **`StressTest-Bayesian-V3`** 内核通过 Chaquopy 零分叉嵌入 PICO OS 6 APK，遵循 **“物理、算术与历史统计先验归 Python，因果洞察与风险阅读 100% 归大模型”** 的环境层准则，完成了两轮系统性去拐杖化重构：

| 去债阶段 | 拆除的旧时代「认知拐杖」*(已清偿 Harness Debt)* | 随前沿模型进化持续增值的无债化设计 |
| :--- | :--- | :--- |
| **第一轮 · 数据与环境层** | 前置小模型有损摘要（抹平跨表微细破绽）、僵化行业搜索词模板、静态媒体评级贴纸、硬风险正则误报（把“质押 0.0%”误标红灯） | **45 路一手金融数据源 100% 无损原文直喂**（`33` 个股源 + `12` 全市场源）；非结构化资讯、财联社电报与联网情报仅由轻量模型输出**保留整数下标**（`curate_unstructured_dossier`，**0 字符改写原文**） |
| **第二轮 · 拓扑与概率定价层** | 强行五五开的戏剧化双轮七步多空对吵（律师式诡辩与“震荡磨人”和稀泥）、长上下文 `json_mode` 思考链窒息、无外部基准率的单点猜涨跌 | **3 次盲审高密度波普尔流水线**（`全景因果立论 → 无上限满血 SSE 反事实极限压测 → 贝叶斯三态赔率树终裁`）；全部盲审阶段共享字节级一致的 `systemInstruction`（吃满隐式前缀缓存折扣），并对个人持仓实施严格物理盲隔离 |

### 推演、周检与复盘全周期（自然周 `YYYY-Www`，锚定周五 `15:00` 收盘）

| 阶段 | 核心机制与源码落点 | 确定性护栏 |
| :--- | :--- | :--- |
| **1 · 采集** | [`market_intel.py`](app/src/main/python/src/data/market_intel.py) 并发拉取 45 路公开金融数据（国内源直连 `trust_env=False`，含 `[C6]/[M35]` 备源口径显式标注与 `[F19]` 同行当日实时涨跌）+ 多路联网补盲，[`verifiers.py`](app/src/main/python/src/debate/verifiers.py) 在 `<1 ms` 内基于 252 日 K 线中位数去趋势与 HAR `0.35` 波动率缩放算出剩余 $t$ 日的**无偏对称贝叶斯先验**（`33.3% / 33.4% / 33.3%` + 单侧越界标尺，`compute_bayesian_base_rate`）与 $\sqrt{t/5}$ ATR 波动带 | 0 Token 去趋势对称先验、除权前历史价格自动折算提示、100% 原文无损 |
| **2 · 全景立论** | [`engine.py`](app/src/main/python/src/debate/engine.py) 无预设立场综合全部 45 路跨表数据，输出无框杂志导语与 `4` 根附带可证伪前提的承重支柱（`P1..P4`，权重和严格为 `100`） | 物理屏蔽个人持仓与历史记忆；`<1 ms` 引证编号真伪对账 |
| **3 · 满血压测** | SSE 流式保活释放无上限深度思考 + 按需实时联网反证（自动配对溯源链接 `[V1..Vk]`），执行方向对称的反事实事前压力测试并实事求是三档盖章（`✓ SURVIVED / ⚠ WEAKENED / ✗ FALSIFIED`，严禁把同一宏观背景逆风在无关基本面支柱上重复连坐四杀） | 支持多 Key **异构模型交叉压测**（故障自动无缝回退主模型）；拒绝为反对而硬凑 |
| **4 · 贝叶斯终裁** | 以去趋势对称先验与单侧距离越界标尺为起点，按支柱加权压测存活率完成贝叶斯更新（去数字模板锚定，`temp=0.15`），输出连续无断层的三态剧本树（`上行突破 / 基准运行 / 下行破位`）与盘口触发条件 | `compute_bayesian_payoff_ledger` 按精确 `[支撑, 压力]` 对齐同边界先验、`P10/P90` 尾部保底，并以分段三角分布精算数学期望 $E[R]$ 与全分布 **Omega 赔率比**（$E[R^+]/E[R^-]$） |
| **5 · 解耦结论** | 在绝不篡改客观行情判断的前提下，结合本地 SQLite 持仓成本与 `T+1` 可卖股数映射四情景执行纪律 | 个人成本锚定物理隔离在客观裁决之外 |
| **周中快检 & 周末复盘** | [`midweek.py`](app/src/main/python/src/tracking/midweek.py) 巡检当前落位分支与承重支柱健康度（任一承重支柱击穿即自动触发预警）；[`review.py`](app/src/main/python/src/tracking/review.py) 在周五收盘后以 `v1` 为锚、用与事前推演同源的去趋势对称经验分布核算**匹配边界 `ΔBrier / BSS` 概率校准分**与压测四象限混淆矩阵（`真金火炼 / 精准排雷 / 过度防卫误杀 / 漏检暗礁`） | 防止靠宽走廊刷分、消除事前/事后先验双标；历史证伪事实卡片按 3 道门禁沉淀 |

- **多模型 BYOK 分层护栏（[`config.py`](app/src/main/python/src/config.py) · [`clients.py`](app/src/main/python/src/llm/clients.py)）**：支持 `Gemini`、`ChatGPT`、`Claude`、`DeepSeek`、`Qwen`、`Kimi`、`GLM`、`Doubao` 8 家模型。御三家旗舰（`TIER-01`）满血放行并支持自动异构盲审；高性价比模型（`TIER-02`）自动挂载「搜索与 JSON 解耦降级、20% 经验贝叶斯向基准率收缩、无真实引证禁判 `FALSIFIED`」三重确定性护栏，且严守“下位绝不自动审上位”。
- **推演全链路白盒拆解与定量精算白皮书（[`docs/deliberation-walkthrough-and-math.md`](docs/deliberation-walkthrough-and-math.md#中文)）**：中英双语详解“8 间物理隔音盲室”7 步信息流隔离边界，完整公开 APK 内嵌 Python 引擎的 7 大确定性精算公式（$\sqrt{t/5}$ 波幅缩放与分板块物理涨跌停复利、CYQ 换手衰减筹码分布、引证集合对账与 `[V1..Vk]` 纯域名防幻觉门禁、支柱加权存活率、去趋势 HAR 对称先验与非对称走廊同边界重对齐、分段三角全分布 $E[R]$ 与 **Omega 赔率比** $\Omega$、对数对称五档评级护栏），并附 **招商南油（`601975`）计算器级实盘逐位验算**。
- 完整的 **45 路数据源清单、8 角色提示词体系与双语架构详解**，请参阅同源主仓库 [Aenua/is-ashare-lights-out-nextweek](https://github.com/Aenua/is-ashare-lights-out-nextweek)。

---

## 二、双模态空间工作流（Shared Space × Full Space）

传统交易盯盘受制于物理显示器边界，看盘与复盘挤在同一块平面里。本应用围绕 PICO OS 6 空间特性将工作流拆为两种互补的空间模态：

- **Shared Space（共享空间 · 多联屏看盘）**：保留真实物理桌面与办公环境（VST 透视），左「自选」、中「1～5 块内弧环绕看板」、右「公告与 `7×24` 电报」沿观察球切线自然环绕；每块看板均可独立叠加多只股票纵向同屏对比，并绘制周度推演的压力 / 支撑走廊。
- **Full Space（全空间 · 沉浸趋势复盘）**：切入 `82%` 柔和压暗穹顶隔绝环境干扰，最多 **99 只自选股**化为沿视野展开的 **3D 曲面周趋势卡片阵列**；点选标的即可在胸前近景展开推演卡，通过**免捏合开掌悬空轻拂**翻页、**食指探入线框盒下压**展开无框杂志版式深度研报。

### 开箱即用体验（无需任何 API Key）

应用内置真实预置数据种子（[`server_predictions_seed.json`](app/src/main/python/src/data/server_predictions_seed.json)），包含 **39 只代表性 A 股自选** 与 **13 份完整五阶段推演卷宗**，安装即可体验全部空间交互：

1. **多联屏看盘**：启动后三联屏展开，点左侧任意股票联动分时（`分时1 / 分时5`）、K 线与右侧公告；点任意看板右上角 **`＋`** 在右侧展开新看板（最多 5 块），每块看板可纵向叠加多只股票。
2. **全空间趋势与手势复盘**：点顶部胶囊 **`推演`** 进入 Full Space，点选带有推演结果的卡片唤出近景推演卡；在胸前**张开手掌左右轻拂**翻页，**食指探入中心卡上方线框盒轻轻下压**（或手柄射线点击）展开 `采集 · 立论 · 压测 · 终裁 · 结论` 五阶段研报；通过顶栏 `⚙ → ⋯ → 推演样式` 在 `L1 经典全景 / L2 极简横条 / L3 海报方卡` 间切换。
3. **实时发起新推演（可选 BYOK）**：在 `⚙` 中填入任一模型的 API Key，点近景首张 **`＋`** 卡即可实时采集 45 路数据并运行完整推演、周中快检与周末复盘。国内网络访问 Gemini / ChatGPT / Claude 可在该模型的「高级网关设置 → HTTP 代理」填入局域网代理地址（如 `http://192.168.1.10:7897`），连接异常约 8 秒内给出中文原因诊断。

---

## 三、系统架构

```mermaid
flowchart LR
    U["空间输入<br/>眼手交互 / 手势射线 / 手柄<br/>开掌轻拂 / 食指下压"] --> SS
    U --> FS
    subgraph APK["PICO OS 6 APK（零外部业务后端依赖）"]
        SS["Shared Space 多联屏座舱<br/>左自选 / 中 1~5 看板 / 右资讯<br/>CenterMarketScreen.kt 等"]
        FS["Full Space 推演舞台<br/>90Hz ECS 曲面卡片 + 近景手势卡 + 研报<br/>FullSpaceDebateStageScreen.kt"]
        ST["WorkbenchStore<br/>StateFlow 全局状态机"]
        PB["PythonBridge<br/>Kotlin ⇄ Chaquopy JSON RPC"]
        PY["xr_bridge.py<br/>内嵌 Python 3.12 内核"]
        MI["45 路金融数据组件<br/>行情 / K 线 / 财务 / 资金 / 宏观"]
        DE["StressTest-Bayesian-V3<br/>五阶段推演 · 周中快检 · Brier 复盘"]
        DB[("SQLite app.db<br/>自选 / 持仓 / 推演 / 设置")]
        SS --> ST
        FS --> ST
        ST --> PB --> PY
        PY --> MI
        PY --> DE
        PY --> DB
    end
    MI -->|"直连 trust_env=False"| ND["公开金融数据接口"]
    DE -->|"按服务商可选 HTTP 代理"| LLM["用户自选大模型（BYOK）"]
    PY -.->|"首启 / 增量同步公开推演快照"| SNAP["stop-dreaming.com/lights"]
```

---

## 四、PICO OS 6 原生空间渲染与交互工程

### 1. 为什么在 PICO OS 6 上写多窗口不能照搬手机 Compose？

与智能手机上由 `SurfaceFlinger` 在同一 2D 平面同步混合不同，PICO OS 6 Shared Space 采用 **「App 进程内 2D 车间印贴纸 → 跨进程异步 `BufferQueue` → `com.pico.spatial.runtime (SPR)` 3D 硬质塑料画框 → 叠加实时 VST 现实画面」** 的双层异步管线：

- **每窗独立 `Dialog / BufferQueue`，但全进程共享唯一一条 `RenderThread`**：后台哪怕对一个 `alpha = 0f` 隐藏窗口做 Resize（约 `120 ms`），或让平移中的侧边栏顺带提交无效 2D 重绘，都会串行阻塞前台 90Hz 动画。
- **无跨窗口原子同步锁**：同一帧 Compose 切换两块窗口，实际锁存到 `SPR` 上屏常存在 `1–3` 个 VSync（`11–33 ms`）错位。
- **`SPR` 的四大 3D 合成器特性**：① 改外框尺寸时 3D Quad 第 0 帧立刻缩放，而 `PXR-HWUI` 重建交换链滞后 2–4 帧，导致旧贴图被 `UV [0..1]` 暴力拉伸（抽搐）；② 不做半透明 Z 排序且强开 `DepthTest / DepthWrite`，前窗透明区会像**“3D 深度橡皮擦”**一样擦穿后窗、直接漏出 VST 现实背景；③ 窗口焦点切换会触发 `SPR-Page: rebuild page` 重建 `BufferQueue` 闪屏；④ 原生底部控制条 `CaptionBar` 跟随容器内**所有已挂载窗口**（含隐藏窗）的最大高度包围盒定位。

### 2. Shared Space × Full Space 七大真机破局工程

本项目全部 UI 采用纯 `com.pico.spatial.ui.*` 与 `PicoTheme` 构建（**0 个 `androidx.compose.material*` 依赖**），针对上述底层规律与实机测试沉淀了七项核心工程方案：

| 工程难题 | 常规写法在头显上的问题 | 本项目破局架构与源码落点 |
| :--- | :--- | :--- |
| **1. `1 ↔ 2 ↔ 5` 跨宽度看板分合与内弧环绕** | 动态改宽度引发 `PXR-HWUI: Resize` 剧烈拉伸；两窗交叉淡入淡出触发 `DepthWrite` 穿透 VST；大半径圆弧让外侧看板斜视 | **不可变宽常驻休眠池 + 翼内 2D Skia `SRC_OVER` 实心变形 + `R ≈ 1820.dp` 外切内弧**：常驻 `1280.dp` 与 `780.dp` 窗口，外层 `windowAlpha` 严格二值化（`1.0f / 0.0f`），在单块不透明画布内完成切片变形（`0.00%` VST 穿透）；右手法则切线铰接令每块看板正对双眼（[`CenterMarketScreen.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt)） |
| **2. 单看板 `2 ↔ 3..5+` 股纵向扩容** | 台前改高导致 K 线抽搐；中途修剪旧壳阻塞共享 `RenderThread`；异高双翼分合时矮翼透明边削穿高翼 | **实测像素双屏障离屏替身乒乓（`PingPongMarketBoardSlot`）+ 高翼在前 Z 铁律**：`0..2` 股等高 `820.dp` 零扩容；`3+` 股在离屏替身壳完成扩容，经 `onSizeChanged` + 7 帧确认后原位接管，跨壳共享 `BoardModeChoreographer`，空闲期再修剪高壳归位 `CaptionBar`（[`CenterMarketScreen.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt)） |
| **3. Kotlin 2.0 槽位冷重建与多股满高 90 FPS** | `key(...)` 内条件内联 Lambda 生成非对称 `startReplaceGroup`，切换时冷重建 4 个 `SpatialWindow` 卡顿 `~330 ms`；每帧改边界重分配 `VkImage` 掉至 `~30 FPS` | **零分支槽位契约 + Draw 期 `Outline.Rounded`（`DynamicCenteredCardShape`）+ 恒定边界 `CompositingStrategy.Offscreen` 贴图预烘焙 + 刚体滑移静态图层单例（`StaticOpaqueGraphicsLayerBlock`）**：5 股满高度分合实测稳定 **`89–90 / 90 FPS`**（[`CenterMarketScreen.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt)、[`StockSpatialCharts.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/charts/StockSpatialCharts.kt)） |
| **4. Full Space 39～99 股 90Hz 曲面卡片与暗场舞台** | `PxrMetric` 虽报 90 FPS，但主线程一次性重组数十张 `AttachmentPanel` 与高频手势状态引发 `Choreographer` 掉帧 | **90Hz ECS 锚定 + `SortAsUIElementComponent(distanceBias = -10f)` `82%` 压暗穹顶 + 主线程瘦身**：高频手势状态仅在近场面板内读取、稳定回调与 `drawWithCache` 缓存曲线、静止卡片跳过 ECS 变换写入、分批挂载，并以事件驱动动效（入场波浪 / 点选轻弹 / 涨跌轻闪）替代常驻动画（[`FullSpaceDebateStageScreen.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/stage/FullSpaceDebateStageScreen.kt)、[`CockpitSpatialAnchorBridge.kt`](app/src/main/java/com/aenua/lightsout/xr/state/CockpitSpatialAnchorBridge.kt)） |
| **5. 免捏合手部追踪交互（Hand Tracking）** | 1:1 持续手部位置跟随在回手复位时会把卡片反向带回；远距离射线操作近场研报不够直观 | **开掌悬空轻拂（Open-Hand Air Flick）脉冲离合器状态机 + 食指入盒下压触发器**：基于 `HandTrackingProvider` 关节速度脉冲翻页、回手彻底脱离；中心焦点卡悬停 3D 线框盒与指尖光点，食指毫米级下压即展开研报（[`OpenHandAirFlickGesture.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/stage/OpenHandAirFlickGesture.kt)、[`NearGroundDebatePanels.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/stage/NearGroundDebatePanels.kt)） |
| **6. 眼手交互（Eye-Hand）空间输入路由** | 手势射线正常但眼手捏合点不中边缘看板按钮（被系统 2560×1440 空白宿主 2D Activity 窗口截走）；布局位移期间系统补投按下引发重复触发 | **宿主 2D `Window` 常驻 `FLAG_NOT_TOUCHABLE` + 抬起触发与状态机时序防抖**：Shared Space 与 Full Space 宿主窗口一律放行空间事件，配合点击态隔离避免新增/关闭误触（[`CenterMarketScreen.kt`](app/src/main/java/com/aenua/lightsout/xr/ui/windows/CenterMarketScreen.kt)、[`WorkbenchStore.kt`](app/src/main/java/com/aenua/lightsout/xr/state/WorkbenchStore.kt)） |
| **7. 内嵌 Python 零宿主编译与双通道网络** | 云端编译机无 Python 环境无法 `pip install`；Android 系统代理对内嵌 Python 无效；国内直连海外模型长时间无反馈 | **8 个纯 Python 依赖离线内嵌 + 国内/海外网络物理隔离**：国内 45 路金融接口固定 `trust_env=False` 直连，海外大模型支持按服务商独立配置 HTTP 代理，内置约 8 秒连通性预检与中文故障诊断（[`app/build.gradle.kts`](app/build.gradle.kts)、[`xr_bridge.py`](app/src/main/python/src/xr_bridge.py)、[`clients.py`](app/src/main/python/src/llm/clients.py)） |

---

## 五、开源贡献：9 篇 PICO OS 6 空间工程 Skill 手册

为帮助后来的 PICO OS 6 开发者与 AI 编程助手（Antigravity、Claude Code、Cursor、Codex 等）系统掌握空间合成器、输入路由与内嵌 Python 底层规律，我们将上述真机实证经验拆解沉淀为 [skills/](skills/) 下的 **9 篇独立 Skill**（总纲与按症状速查表见 [SKILL.md](SKILL.md)），并配套 [`scripts/check_skill_anchors.py`](scripts/check_skill_anchors.py) 自动核验文档引用的源码文件与标识符：

| 序号 | Skill 模块 | 收录内容与适用场景 |
| :---: | :--- | :--- |
| **1** | **[pico-os6-rendering-pipeline](skills/pico-os6-rendering-pipeline/SKILL.md)** | PICO OS 6 双层异步渲染流水线（每窗 `Dialog / BufferQueue` + 单例 `RenderThread` → `SPR` 3D 画框 → VST）与五大合成器边界约束。 |
| **2** | **[pico-multi-board-split-merge](skills/pico-multi-board-split-merge/SKILL.md)** | 常驻不可变宽休眠池、`±250.dp` 边缘对接、翼内 2D Skia 实心变形、`10–14` 帧跨进程托底与 `R ≈ 1820.dp` 切线内弧算法。 |
| **3** | **[pico-stunt-double-vertical-resize](skills/pico-stunt-double-vertical-resize/SKILL.md)** | `0..2` 股等高设计、`onSizeChanged` + 7 帧离屏替身乒乓扩容、共享 `BoardModeChoreographer`、空闲期归位 `CaptionBar` 与高翼在前法则。 |
| **4** | **[pico-compose-90fps-gpu-caching](skills/pico-compose-90fps-gpu-caching/SKILL.md)** | Kotlin 2.0 `key(...)` 条件 Lambda 槽位字节码陷阱、Draw 期 `Outline.Rounded`、恒定边界 `VkImage` 预烘焙与零重绘刚体平移。 |
| **5** | **[pico-compositor-forensics-playbook](skills/pico-compositor-forensics-playbook/SKILL.md)** | 真机 `adb logcat` 合成器指标判读（`PXR-HWUI`、`SPR-Page`、`WorldSpaceNative`、`PxrMetric`）与 `pico-cli` VST 实景取证流程。 |
| **6** | **[pico-spatial-input-routing](skills/pico-spatial-input-routing/SKILL.md)** | 眼手交互被宿主空窗拦截、重复投递、新窗误触与父容器焦点抢回的逐窗口只读取证与根治方案。 |
| **7** | **[pico-fullspace-many-panels-performance](skills/pico-fullspace-many-panels-performance/SKILL.md)** | Full Space 数十张空间卡片的 `Choreographer` 主线程优化、就地状态读取、`drawWithCache`、静止零写入与事件驱动动效。 |
| **8** | **[pico-chaquopy-llm-networking](skills/pico-chaquopy-llm-networking/SKILL.md)** | 应用内嵌 Python 调用大模型：`certifi` 证书、按服务商 HTTP 代理、8 秒连通性预检、中文状态诊断与零宿主 Python 打包。 |
| **9** | **[pico-vibelab-release-pitfalls](skills/pico-vibelab-release-pitfalls/SKILL.md)** | Vibe Lab 发布与更新避坑：信息更新审核锁应对、`uri:` 复用已上传素材、素材规格与提审前核对清单。 |

---

## 六、隐私、网络与工程目录结构

### 隐私与网络边界
- **API Key 仅存于头显本地**：写入应用私有目录 SQLite（`files/lights_out_data/app.db`），界面打码展示；仅在调用对应模型时发送至你配置的模型端点或代理。
- **公开推演快照同步**：首启与增量同步从 `stop-dreaming.com/lights` 拉取公开推演卷宗，**不上传** API Key、自选或持仓。
- **内测云端额度（可选）**：仅在用户主动注册 / 登录时与云端网关交换登录令牌；行情与资讯来自公开金融接口。

### 工程目录结构

```text
is-ashare-lights-out-nextweek-xr/
├── app/
│   ├── build.gradle.kts                 # Spatial SDK 6.3.4 + Chaquopy（零宿主 Python 编译）
│   └── src/main/
│       ├── AndroidManifest.xml          # PICO OS 6 Spatial 声明（手势追踪 / VST / 手柄）
│       ├── java/com/aenua/lightsout/xr/
│       │   ├── Main.kt                  # SpatialApp 入口：Shared Space 三窗口与 Full Space 舞台
│       │   ├── anchor/                  # 空间锚点协调（SpatialAnchorCoordinator.kt）
│       │   ├── bridge/                  # Kotlin <-> Chaquopy Python JSON RPC（PythonBridge.kt）
│       │   ├── model/                   # 行情、持仓、推演状态与空间卡片不可变数据模型
│       │   ├── platform/                # LaunchActivity / SpatialApplication
│       │   ├── state/                   # WorkbenchStore.kt 与 CockpitSpatialAnchorBridge.kt
│       │   ├── theme/                   # 炭黑暗色调色板与 A 股红涨绿跌语义（AppColors.kt）
│       │   └── ui/
│       │       ├── charts/              # 分时 / K 线 / 筹码分布 / 推演走廊 Canvas 图表
│       │       ├── components/          # SpatialUI 胶囊顶栏、控件与输入组件
│       │       ├── stage/               # Full Space 曲面卡片场、隔空轻拂手势与研报面板
│       │       ├── widgets/             # 数据源空间小组件模板
│       │       └── windows/             # 左自选、中多联屏看板、右公告电报三大空间窗口
│       └── python/
│           ├── src/                     # 45 路数据采集、StressTest-Bayesian-V3、快检复盘、多模型客户端
│           └── (httpx, anyio, h11...)   # 8 个离线内嵌纯 Python 依赖（见 THIRD_PARTY_NOTICES.md）
├── docs/
│   ├── deliberation-walkthrough-and-math.md # 推演全链路白盒拆解与七大精算公式白皮书（中英双语）
│   └── images/                          # 封面海报
├── gradle/                              # Gradle Wrapper 与 Version Catalog
├── scripts/check_skill_anchors.py       # 自动校验文档与 Skill 中的源码路径及标识符
├── skills/                              # 9 篇 PICO OS 6 真机实证 Skill
├── CHANGELOG.md                         # 版本变更记录
├── LICENSE / THIRD_PARTY_NOTICES.md     # 许可证与第三方声明
├── SKILL.md                             # AI Agent 架构导航与硬约束总纲
└── vibelab.yaml                         # PICO Vibe Lab 发布清单
```

---

## 七、本地构建与运行

- **环境要求**：JDK 17（编译目标 `Java 11`）、Android SDK `35`、内置 Gradle Wrapper（PICO Spatial SDK BOM `6.3.4`）；**无需宿主 Python**。

```bash
# 编译无签名 Release 包（Vibe Lab 云端打包同款命令；Windows 使用 .\gradlew.bat）
./gradlew assembleRelease

# 编译并安装 Debug 包至 PICO OS 6 真机或模拟器
./gradlew assembleDebug
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace --grant-permissions
pico-cli app launch com.aenua.lightsout.xr

# 校验 README 与 9 篇 Skill 中引用的源码路径及标识符
python scripts/check_skill_anchors.py
```

---

## 八、许可证与免责声明

- 本仓库源码采用 [Apache License 2.0](LICENSE) 开源；`app/src/main/python/` 下内嵌的第三方依赖保留各自许可证，见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 本应用提供的行情汇总、历史统计基准率、多智能体反事实压测、概率分布及价格区间推演仅供个人投研学习、逻辑压力测试与纪律复盘参考，**不构成任何证券投资建议或收益承诺**。股市有风险，投资需谨慎。
