# 大A下周关灯吗？ / Is A-Share Lights-Out Next Week?

> **每个周五收盘后，A 股投资者都会直面同一个终极哲学拷问：**
> 下周是 **吃大肉**、**小吃一口**、**震荡磨人**，还是 **关灯预警 / 关灯吃面**？
>
> 与其拿一个对话框找 AI 要一句“进可攻、退可守”的算命话术，不如在自己电脑上拉齐 **45 项官方一手数据**，把多头、空头、中立事实审计员和裁判关进同一个“小黑屋”背靠背吵两轮——**吵完锁死客观结论，再把你的真实持仓放进来，算一笔冷静明白的账。**

[中文](#中文) | [English](#english)

---

<a id="中文"></a>

## 中文

### 它是什么，又不是什么

- **它是**：一款 100% 运行在本地的 Windows 桌面投研工具（`FastAPI + PyWebView + SQLite`），专注 **自然周 A 股推演、多智能体对抗辩论、盘中轻量巡检与个人交易逻辑留档**。
- **它不是**：AI 荐股神器、量化印钞机，也不是“看你深套 50% 就贴心唱多”的心理按摩师。
- **它的底层执念只有一句话**：**先把事实拉齐、把软文滤掉、把反面逻辑拍在桌上，再让清醒的人自己做决定。**

---

### 为什么单问 AI 炒股容易翻车？我们的 5 道防呆墙

平时直接问大模型“某只票下周怎么走”，常见翻车无非五种：*没看全一手数据、被东财/网媒软文带偏、拿除权前的古早目标价吹空间、知道你被套后顺着你说话、以及涨跌全靠事后嘴硬。* 这套系统的每一条工程规则，都是为了堵住这些坑：

1. **防盲人摸象｜45 源官方一手底稿 + 多源自动容灾**
   - 辩论开始前，本地 Python 并发直连采集 **45 项免费一手信源**（33 项个股专属 + 12 项全市场流动性与宏观，直连不走代理，无需额外行情 API Key）。
   - 东财 `push2` 夜间维护抽风（`HTTP 502`）怎么办？7 大受影响模块自动在毫秒级切换至 **腾讯行情 + 财联社 + 新浪资金流 + 东财 F10**，K 线更内置 **腾讯 → 东财 → 新浪** 三层兜底，照样稳稳 `45/45` 全绿；启动推演前仅静默快检一次接口，主备全挂才会打扰你。
2. **防软文带节奏｜「严底线 + 宽探索」3 路并行深挖 + 按需追证**
   - 默认采用 **`Gemini Search`（`gemini-4-neon` + 原生 Google 检索）**（仍保留博查 / Tavily / Serper 可切）。开搜前先喂入 45 源已知底牌，让模型跳过已拉取公告，直奔真正的增量催化与财报疑点。
   - **首轮 3 路并行**：① 催化/互动与自由深挖、② **独立配额的反共识负面挖雷**（防止被利好通稿挤掉）、③ 行业高频景气与海外产业链映射。
   - **裁判一审按需追证（0~3 路并行）**：现有卷宗已经清楚就直接跳过（0 次调用、不为了搜而搜）；真有盲区则按“1 问 1 路”并发核查（比如核实某公司到底有没有签航展订单、董事会换届是不是原班连任）。
   - **双层去噪与信源分级**：硬过滤资金流复读机、跨 ETF 成分股水文、多股盘中播报、伪概念词与重复研报；按 **`[权威一手]` → `[主流财经]` → `[一般网媒/需甄别软文]`** 自动分级（准确识别交易所、国内部委与 USTR / SEC / IMO / 路透 / 波交所等国际权威）。
3. **防信息失真与胡编｜无损共享卷宗 + 金融防呆 + 跨 7 轮前缀缓存**
   - 所有官方结构化表格与首轮验证过的外部硬事实 `[G1]~[Gn]`，均由 Python **无损拼装**进全员唯一的共享卷宗（从第 1 个 Token 起 100% 字节一致），全部 7 个盲审节点读同一份底稿——**消除信息不对称的同时，自动命中 Gemini 隐式前缀缓存**。
   - 自动给除权前的历史研报目标价、大宗交易价、高管增减持价打标并折算现口径（`[除权前未复权价，折算现口径≈…]`）；自动折叠超过 12~18 个月的古早旧闻；资产负债表直连 F10 补齐**合同负债与短期借款同比**，专治“嘴上说订单爆满、账上预收款腰斩”。
4. **防心理按摩｜严格盲测隔离 + 解耦持仓预案**
   - 两轮多空辩论、中立争议事实审计、裁判终审全程屏蔽你的持仓股数与成本价。
   - 先用近 52 周真实波动分位（`P10/P50/P90`）与剩余交易日 $\sqrt{\text{剩余天数}/5}$ 缩放，锁死**客观评级、预期涨跌幅区间、支撑/压力位与刚性证伪红线**；锁死之后，再把你的真实持仓与 4 位小数成本放进来，单独生成克制的风控预案（严禁无脑逆势摊平、兼顾科创板 200 股起步等实盘规则）。
5. **防事后诸葛亮｜一票一周一本卷宗（`v1 → v2 → v3…`）+ 周末单次全轨迹复盘**
   - 严格遵循自然周交易日历（周一～周五）：周末/周一开盘前推演整周 5 日，周中重跑自动聚焦**本周剩余交易日**并挂到同一张卷宗卡下成为 `v2 / v3`，裁判必须输出 **《较本周前序版本逻辑审计》** 说明为何维持或修正判断。
   - 周末统一只写 1 份全轨迹复盘：既给 `v1` 初判打分，也拷问周中每次改判到底是“及时纠偏”还是“被盘中噪音洗下车”，把提炼出的教训存进 `stock_memories`（`[MEM*]`），下周自动提醒自己别在同一块石头上绊倒两次。

---

### 推演流水线一览

```mermaid
flowchart TD
    A["45 项官方一手数据<br/>(多源自动容灾 + 除权/古早防呆)"] --> C["Python 无损共享卷宗<br/>(字节一致 · 自动命中前缀缓存)"]
    B["R1 3路并行 Google 降噪探索<br/>①催化/互动 ②独立挖雷 ③行业海外链"] --> C
    C --> D["非结构化清洗 & 异常预警<br/>(Gemini 4 Neon)"]
    C --> E1["多方 R1 (盲测)"]
    C --> E2["空方 R1 (反共识盲测)"]
    D --> E1
    D --> E2
    E1 --> J1["裁判一审<br/>只质证不站队 · 提炼核心争议"]
    E2 --> J1
    J1 -->|"无盲区: 0次跳过<br/>有盲区: 1问1路并行"| R2S["R2 按需定向追证<br/>(0~3 路 Google 核查)"]
    R2S --> FC["中立争议事实审计员<br/>(逐条核对一手原编号)"]
    FC --> B2["多方 R2 交叉反击 & 坦承让步"]
    FC --> S2["空方 R2 交叉反击 & 坦承让步"]
    B2 --> J2["裁判终审落槌<br/>关灯评级 · 波幅区间 · 证伪红线"]
    S2 --> J2
    J2 --> PA["解锁真实持仓 & 4位小数成本<br/>生成克制的个性化应对预案"]
```

---

### 模型分工（默认统一 Gemini 栈，开箱即省心）

只需一把 Gemini API Key 即可跑通全链路（设置页自动同步，精确追踪缓存命中与轻量化费率）；同时也完整保留 **DeepSeek / 博查 / Tavily / Serper / OpenAI 兼容接口** 自由切换。

| 环节 | 负责模块 | 默认引擎 | 干什么用 |
| :--- | :--- | :--- | :--- |
| 1. 一手底稿 | `market_intel.py` | 纯 Python（45 源 + 多源容灾） | 并发直连官方行情/财报/资金/情绪 + K 线三层兜底 + 金融防呆规则 |
| 2. 增量检索 | 首轮 3 路 & 二轮按需 0~3 路 | **`Gemini Search` (`gemini-4-neon`)** | 45 源底牌前置喂入 + 独立空方挖雷 + 1 问 1 路定向追证 + 信源分级 |
| 3. 清洗与快检 | `fact_sheet` / `midweek_check` | `gemini-4-neon` *(可配)* | 仅提炼公告/研报/调研要点并预警数值异常；周中 3 秒快检给出 `NORMAL / WARNING / BLACK_SWAN` |
| 4. 辩论、审计与终审 | `bull` / `bear` / `judge` / `fact_check` | `gemini-4-carbon` *(可配)* | 7 个盲审节点共享无损前缀（命中缓存），两轮交锋 + 中立事实审计 + 刚性终审 |
| 5. 持仓预案 & 周末复盘 | `position_advice` / `weekly_review` | `gemini-4-carbon` | 解耦持仓风控预案 + 一周一次全轨迹复盘与记忆沉淀 |

---

### 45 项官方一手数据版图

全部来自免费公开接口（腾讯行情、东方财富数据中心 / F10 / Push2、新浪行情、财联社）与本地定量计算，12 项全市场共享指标内置 SQLite 10 分钟缓存：

| 维度 | 数量 | 核心覆盖 |
| :--- | :---: | :--- |
| **一、行情、技术与周线结构** | 5 源 | 实时盘口、260 日前复权 K 线（腾讯/东财/新浪 3 层兜底）、MA/MACD/RSI/KDJ/BOLL/ATR、本地 CYQ 筹码成本、ISO 周线结构与近 52 周 `P10/P50/P90` 涨跌幅分位 |
| **二、估值分位与卖方预期** | 5 源 | 近 500 交易日 `PE/PB/PS` 历史分位、同行横向对比与 1/3/6 月相对沪深 300 超额、机构调研与一致 EPS、EPS 修正动量、去重卖方研报摘要（附除权前标注） |
| **三、基本面与财报排雷** | 11 源 | 个股概况（F10 兜底）、近 4 期财报与现金流、**资产负债表（F10 补齐合同负债与短期借款同比）**、主营构成、业绩预告、核心题材、分红送转、90 天解禁、质押、高管增减持、5%+ 大股东减持计划 |
| **四、筹码、资金流与席位** | 8 源 | 5/10 日逐日主力/超大单/小单资金流（新浪自动容灾）、个股两融、股东户数、十大流通股东与机构持仓、龙虎榜及席位明细、大宗交易（含除权标注）、可转债联动 |
| **五、公告、调研原文与事件** | 4 源 | 交易所公告风险标红、按完整问答块切分的管理层调研纪要（2,000 字）、大事提醒与财报排期、去噪个股直属资讯 |
| **六、全市场流动性与宏观** | 12 源 | 全球基准指数、富时 A50/汇率、两市成交额与涨跌广度（腾讯+财联社容灾）、短线涨停与昨日涨停表现、全量 ~496 板块精确多维对照资金流（财联社+新浪容灾）、去伪词概念资金流、大小盘风格差、`IF/IH/IC/IM` 期指基差、全市场两融水位、全球商品/SOX/DXY、中美 10Y 利差与 PMI/CPI、相关性过滤财联社电报 |

---

### 顺手的桌面端细节

- **自然周卷宗 + 一键导出全过程 Markdown**：一票一周收拢为一张干净卷宗卡，`v1 / v2 / v3` 顶部一键切换；一键导出带完整证据链、辩论全记录、执行日志与缓存折后费用的本地 `.md` 报告。
- **丝滑切股 + 长按拖拽排序**：三管线异步解耦加载 + 内存缓存 + 后台预热，切股零卡顿；自选列表支持鼠标长按自由拖拽排序并持久化。
- **准确的分时与 K 线**：最高 30 日分时（近 5 日 1 分钟精度），自动校准科创板（`688xxx`）按股计价的均价线（VWAP）；支持日/周/月 K 线、复权切换与最新支撑/压力线叠加；顶部 A 股/港股/美股指数按各自交易时段独立刷新。
- **清醒的持仓账本**：支持 4 位小数成本价、自定义券商费率、期初/买卖/分红/送转流水记录；顶部实时展示本次与累计 Token 消耗及折后预估费用（花多少心里有数）。
- **100% 本地隐私**：所有自选股、交易流水、推演档案、复盘记忆与 API Key 仅存放在本地 `data/app.db`，不上传任何第三方服务器。

更多架构说明见 [docs/architecture.md](docs/architecture.md)。

---

### 快速启动（Windows）

```powershell
# 1. 创建虚拟环境并安装依赖
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动桌面客户端（或直接双击根目录 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

首次打开后，点击右上角「设置」填入 API Key 即可（保存时自动校验连通性）：
- **推理与终审**：默认 `Gemini`（`gemini-4-carbon`，支持代理与 OpenAI 兼容模型）
- **清洗与周中快检**：默认 `Gemini`（`gemini-4-neon`，自动复用上方 Gemini Key，可选 `DeepSeek` 等）
- **增量联网检索**：默认 **`Gemini Search`**（`gemini-4-neon` + 原生 Google 检索，自动复用上方 Key，可选博查 / Tavily / Serper）

### 运行测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

### 免责声明

> 本项目仅用于个人交易逻辑留档、一手数据分析与多智能体技术研究，**不构成任何投资建议或收益承诺**。股市永远有不确定性，模型也会犯错——**看清逻辑、守住仓位、独立决策、自担风险。**

---

<a id="english"></a>

## English

> **Every Friday after the bell, A-share investors face the same existential question:**
> Next week—**feast (`吃大肉`)**, **small bite (`小吃一口`)**, **choppy grind (`震荡磨人`)**, or **lights out (`关灯吃面`)**?
>
> Instead of asking a single LLM for a polite, hedging fortune-cookie answer, this local Windows app gathers **45 deterministic first-hand A-share data sources**, locks a **Bull**, a **Bear**, a **Neutral Fact-Checker**, and a **Judge** in a blind room for two adversarial rounds, and only *after* locking the objective verdict brings your actual portfolio cost basis in to write a disciplined action plan.

### What It Is (and Isn't)

- **It is**: A 100% local-first Windows desktop app (`FastAPI + PyWebView + SQLite`) for **natural-week A-share reasoning, adversarial multi-agent debate, midweek fast checks, and auditable trading-logic archival**.
- **It is not**: An AI "predict-next-limit-up" crystal ball, nor a yes-man that cheers you on just because you're sitting on a -50% drawdown.
- **Core belief**: *Gather hard facts first, strip out PR noise, put the bear case on the table, and let a clear-headed human make the final call.*

### Five Anti-Delusion Engineering Guardrails

Single-prompt stock chats usually fail in five predictable ways: missing primary data, falling for PR clickbait, quoting pre-split historical targets, pandering to the user's cost basis, and rewriting history after the fact. This app puts a concrete guardrail in front of each one:

1. **45 First-Hand Data Sources + Zero-Downtime Failover**
   - Concurrently fetches **45 free public first-hand sources** (33 stock-specific + 12 market-wide, direct domestic connections bypassing LLM proxies, no market-data API key needed).
   - When Eastmoney's `push2` cluster enters off-hours maintenance (`HTTP 502`), all 7 affected modules fail over in milliseconds to **Tencent Finance + Cailianpress + Sina MoneyFlow + Eastmoney F10** (plus a 3-tier **Tencent → Eastmoney → Sina** K-line fallback), keeping the full **45/45** packet green.
2. **"Strict Floor, Open Ceiling" Anti-Advertorial Web Research**
   - Defaults to **`Gemini Search` (`gemini-4-neon` + native Google Search)** (with `Bocha`, `Tavily`, and `Serper` still selectable). Before searching, a compact 45-source brief primes the researcher so it skips known filings and probes genuine incremental catalysts and financial red flags.
   - **Round-1 3-Way Parallel Exploration**: ① Catalysts / e-Interactive / Open Discovery, ② **Dedicated Counter-Consensus Bear Digging** (isolated quota so bullish PR never crowds out risk hunting), and ③ High-Frequency Industry & Global Supply Chain.
   - **Judge R1 On-Demand 1-to-1 Verification (`0–3` parallel calls)**: Skips Round-2 search completely (`0` calls) when existing evidence is sufficient; otherwise dispatches full natural-language queries in parallel to verify genuine blind spots.
   - Filters out capital-flow recap bots, ETF boilerplate, multi-stock tape dumps, pseudo-concepts, and duplicate broker reports; sorts all surviving web facts by reliability tier (**`[权威一手]` → `[主流财经]` → `[一般网媒/需甄别软文]`**, recognizing exchanges, domestic ministries, and international authorities like USTR/SEC/IMO/Reuters/Baltic Exchange).
3. **Lossless Shared Dossier + Financial Sanity Checks + Cross-Stage Prefix Caching**
   - All official structured tables and Round-1 verified web facts (`[G1]~[Gn]`) are deterministically assembled in Python—never lossily summarized by an LLM—into ONE byte-identical `systemInstruction` shared across all 7 blind stages, eliminating information asymmetry and automatically triggering **Gemini Implicit Prefix Caching**.
   - Automatically annotates pre-split historical broker targets, block trades, and insider prices with adjusted equivalents (`[除权前未复权价，折算现口径≈…]`), folds stale `>12–18m` historical records, and enriches balance sheets via F10 with **Contract Liabilities & Short-Term Loans YoY**.
4. **Strict Blind-Test Position Isolation**
   - Throughout both debate rounds, neutral dispute fact-checking, and final verdict, models cannot see your shares or cost basis. Only after the objective rating, $\sqrt{\text{remaining\_days}/5}$-calibrated return band, support/resistance levels, and hard invalidation triggers are locked does a decoupled stage generate a tailored risk-control plan (respecting 4-decimal cost basis and STAR Market 200-share lot rules).
5. **Natural-Week Dossier (`v1 → v2 → v3…`) & Unified Trajectory Review**
   - Strictly anchored to the Mon–Fri natural trading week: weekend/pre-open runs target the full 5-day week, while midweek re-runs automatically target remaining days through Friday and chain cleanly as `v2 / v3` under the same dossier card (requiring a `prior_version_audit`).
   - Each `(stock, natural_week)` runs **one** unified weekend review grading `v1` against real weekly K-line returns, auditing whether midweek updates helped or got shaken out by noise, and distilling lessons into `stock_memories` (`[MEM*]`) for future weeks.

### Model Stack (Unified Gemini by Default)

One Gemini API key powers the whole stack (with `DeepSeek`, `Bocha`, `Tavily`, `Serper`, and OpenAI-compatible fallbacks ready in Settings):

| Stage | Module | Default Engine | Role |
| :--- | :--- | :--- | :--- |
| 1. Primary Data | `market_intel.py` | Pure Python (45 Sources + Failover) | Official quotes/financials/flows/macro, 3-tier K-line fallback & sanity rules |
| 2. Web Research | R1 (3-way) + R2 (0–3 on-demand) | **`Gemini Search` (`gemini-4-neon`)** | 45-source-primed Google Search, dedicated bear digging & 1-to-1 dispute checks |
| 3. Digest & Fast Check | `fact_sheet` / `midweek_check` | `gemini-4-neon` *(configurable)* | Unstructured text digest + anomaly flags; 3-second midweek `NORMAL / WARNING / BLACK_SWAN` check |
| 4. Debate, Audit & Verdict | 7 blind stages | `gemini-4-carbon` *(configurable)* | Prefix-cached 2-round Bull/Bear/Judge debate + Neutral Fact-Checker + decisive verdict |
| 5. Position Plan & Review | `position_advice` / `weekly_review` | `gemini-4-carbon` | Decoupled portfolio risk plan + unified weekend trajectory review |

### Quick Start (Windows)

```powershell
# 1. Create virtual environment and install dependencies
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. Launch the desktop app (or double-click 启动大A下周关灯吗.bat)
.\.venv\Scripts\python run_desktop.py
```

Open **Settings** in the top-right corner on first launch (connectivity is verified on save), and run tests anytime with:

```powershell
.\.venv\Scripts\python.exe -m pytest -v
```

For technical architecture details, see [docs/architecture.md](docs/architecture.md).

### Disclaimer

> Strictly for personal trading-logic journaling, primary data analysis, and multi-agent AI research. **Not investment advice.** Markets are uncertain and models make mistakes—verify the logic, manage your own risk, and own every trade.
