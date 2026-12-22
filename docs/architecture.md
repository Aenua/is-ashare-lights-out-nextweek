# 系统架构设计（《大A下周关灯吗？》 · `StressTest-Bayesian-V3`）

## 1. 产品定位与两代「去脚手架技术债（De-Harnessing）」工程演进

面向个人投资者的本地优先桌面客户端、私有 Web 投研工作台与 PICO OS 6 原生空间计算座舱，用于 A 股自选股管理、持仓流水账本、**45 源官方一手数据采集（内置多级自动容灾）**与**波普尔反事实极限压测 + 贝叶斯三态赔率推演**，形成「自然周五节点压测推演（`v1 → v2 → v3…`） → 周中 `T+1` 三态分支与支柱健康度巡检 → 周末 Brier 概率校准、压测混淆矩阵复盘与记忆净化」的完整闭环。

在智能体工程架构上，本系统历经**两次系统性的「消除脚手架技术债（Harness Debt Elimination）」改版**，确立了**「物理与算术归 Python，因果洞察与极限证伪 100% 归前沿深度思考模型」**的现代范式：

- **第一次 Harness Debt 改版（数据与环境层去拐杖化）**：
  - 彻底废除阻塞式前置弱模型摘要（`fact_sheet` 预压缩）、僵化行业关键词搜索模板、静态媒体域名分级贴纸以及脆弱的硬风险/日历迷信正则补丁；
  - 45 源结构化总表、公告与 2,000 字完整调研问答原文 100% 无损直喂主模型；非结构化资讯 `[N]`、7×24 电报 `[W]` 与首轮检索 `[G1..Gn]` 由轻量模型仅按**整数下标**去重精选（`curate_unstructured_dossier`，0 字符改写原文）。
- **第二次 Harness Debt 改版（拓扑与概率校准层去拐杖化 · `StressTest-Bayesian-V3`）**：
  - 在 `Gemini 4 Carbon`、`ChatGPT Astra 3`、`Claude Opus 4.7` 等前沿原生思考模型时代，早期强迫同一模型分饰多空两角吵两轮的「7 步戏剧化多空辩论（`mad_v2`）」本身已异化为最大的脚手架技术债——既诱导模型为迎合人设而选择性截断样本或机械套用失真静态估值（如无视军工/高端制造年末集中确收季节性仅凭静态 `PE-TTM` 喊空），又因 7 次串行调用与 `json_mode` 抑制了连续深度思考链，且缺乏外部视角历史基准率锚。
  - V3 将 7 次盲审对话精简重构为共享同一字节级 `systemInstruction` 前缀缓存的 **3 次高密度认知跃迁**：
    1. **节点 2 全景因果立论（`thesis_architect`）**：无预设立场、物理屏蔽个人持仓与历史记忆，通盘审视 45 源证据撰写报刊级主叙事，拆解 `4` 根附带可证伪前提（`falsifiable_premise`）的承重支柱（`P1..P4`）；
    2. **节点 3 无上限满血极限压测（`stress_tester`，`thinking_budget = -1`）**：通过 `:streamGenerateContent?alt=sse` 流式保活释放无上限深度思考链 + 按需实时联网搜证（配对真实 URL 生成 `[V1..Vk]`），对主假设执行方向对称的反事实事前压力测试并三档盖章（`✓ 压测通过 SURVIVED` / `⚠ 承压预警 WEAKENED` / `✗ 压测未过 FALSIFIED`），支持多 Key 异构旗舰模型交叉盲审与故障零中断回退；
    3. **节点 4 贝叶斯三态赔率终裁（`regime_arbiter`）**：以 Python `0 Token` 滚动历史基准率（`compute_bayesian_base_rate`）为外部视角先验锚，按支柱加权压测存活率完成贝叶斯更新，输出无缝衔接的三态概率剧本树（`上行突破 / 基准运行 / 下行破位`），由 `<1ms` Python 精算器（`compute_bayesian_payoff_ledger` + `reconcile_verdict_with_payoff`）锁定数学期望 $E[R]$ 与不对称赔率比，随后再进入**节点 5 解耦持仓预案（`position_advice`）**。
  - **双轨无损兼容**：SQLite 数据库保留历史 `mad_v2` 六节点与新版 `stresstest_v3` 五节点双模读取、导出与复盘能力，零历史资产折损。
  - **全链路白盒拆解与定量精算公式**：关于单股推演的“8 间物理隔音盲室”逐步信息流边界、7 大确定性 Python 精算公式（去趋势 HAR 对称先验、同边界重对齐、支柱存活率、分段三角 $E[R]$ 与 Omega 赔率比 $\Omega$、对数对称评级护栏）及招商南油（`601975`）计算器级实盘逐位验算，详见同目录专篇 **[deliberation-walkthrough-and-math.md](deliberation-walkthrough-and-math.md#中文)**。

## 2. 技术栈与模块划分

- **桌面、宽屏 Web、移动端与 PICO OS 6 空间计算四端同源**：
  - 桌面端：`PyWebView`（Windows 原生 Edge WebView2 无边框独立窗口）；
  - 服务端：`FastAPI` + `Uvicorn`（支持反向代理、`APP_DATA_DIR` / `APP_DB_PATH` 环境变量与 `requirements-server.txt` 轻量部署）；
  - Web 前端（`src/app/static/`）：报刊级深色金融工作台，支持 V3 五节点（`1 采集 → 2 立论 → 3 压测 → 4 终裁 → 5 结论`）与历史 `mad_v2` 六节点自适应切换、`[Q/T/C/F/R/A/N/W/M/G/V#]` 悬停预览与一键溯源跳转、HTML5 Canvas K 线/分时多点触控及全流程 Markdown 导出；
  - 空间计算端（`pico-xr/` + `src/xr_bridge.py`）：通过 Chaquopy（Python 3.12）零分叉内嵌同一 Python 内核，驱动 PICO OS 6 90Hz 多看板行情座舱与 40cm 近场五张推演扑克牌。
- **数据层（`src/data/`）**：
  - `market_intel.py` & `kline.py`：并发直连采集 45 项官方免费信源（国内强制 `trust_env=False` 物理隔离代理），内建多级容灾、除权前历史价格折算标注、合同负债补齐与 ~496 细分行业多维匹配。
  - `indicators.py`：纯标准库核算 `MA/MACD/RSI/KDJ/BOLL/ATR14`、CYQ 筹码分布、52 周分位及 `1..5` 日滚动实证基准率（`bayesian_priors`）。
- **模型与多模型分层层（`src/llm/`、`src/config.py`）**：
  - 支持 8 大推理通道 BYOK 与多 Key 异构压测协同（`stress_tester_provider`）；
  - 区分御三家旗舰（`TIER-01`：`Gemini / ChatGPT / Claude`）与二流模型（`TIER-02`：`Kimi / Qwen / DeepSeek / GLM / 豆包`），为 `TIER-02` 自动提供搜索-JSON 解耦降级、20% 经验贝叶斯收缩与无真实引证禁判 `FALSIFIED` 三重确定性护栏，并恪守 **“下位绝不自动审上位”** 协同法则；
  - `pricing.py`：基于 `usageMetadata` 与 `groundingMetadata` 精确计量前缀缓存折扣、思考 Token 与分通道联网检索成本（`usage_events` 追加式账本）。
- **压测、环境精算与全周期追踪引擎（`src/debate/`、`src/tracking/`）**：
  - `verifiers.py`：`<1ms` $\sqrt{t/5}$ 波幅锚、`compute_bayesian_base_rate`、`audit_stage_citations`（支持 `[V1..Vk]`）、`compute_pillar_stress_survival`、`compute_bayesian_payoff_ledger` 与 `reconcile_verdict_with_payoff`；
  - `engine.py`：自然周日历推算、无损下标策展、四步 V3 压测引擎编排与双轨持久化；
  - `midweek.py`：实时 `T+1` 交收重放（含 `15:00` 盘后跨日滚动）、三态激活分支 `active_regime` 判定、承重支柱健康度 `pillar_health` 核验与 7 档纪律动作硬护栏；
  - `review.py` & `exporter.py`：周五 `15:00` 收盘门禁、三分类 Brier 概率校准分、四象限压测混淆矩阵（`stress_audit`）、基准超额 Alpha、盘中止损洗盘路径审计（`path_audit`）、历史记忆反向证伪淘汰及双模 Markdown 导出。
