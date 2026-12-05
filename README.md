# 大A下周关灯吗？ (`is-ashare-lights-out-nextweek`)

> 一款本地独立桌面客户端，聚焦 **A 股未来一周（5 个交易日）行情推演**：结合个人自选股与持仓流水管理，采用 **Gemini 4 Carbon + DeepSeek 满血双核** 与 **多方 / 空方 / 裁判两轮对抗辩论**，完成「周前推演 → 周中追踪与黑天鹅修正 → 周末真实行情复盘」的完整闭环。

## 核心亮点

- **本地独立桌面客户端**：`Python FastAPI + PyWebView（Windows 原生 WebView2）`，所有自选股、持仓成本、交易流水与 API Key 均保存在本地 `data/app.db`，不上传云端。
- **极速持仓账本**：支持期初建仓、买入、卖出、做 T、现金分红、送转股；自动计算 A 股费用（佣金/印花税/过户费）、**持仓均价**、**摊薄成本**、实时浮盈亏与累计已实现盈亏。
- **满血双核分工**：
  - **本地 Python**：行情、指标、情绪与持仓核算（0 成本、0 幻觉）
  - **DeepSeek**：海量新闻公告清洗压缩、证据编号打标、周中轻量巡检
  - **Gemini 4 Carbon（Google 官方 API）**：多空两轮辩论 + 裁判质证与盲测终审 + 持仓策略预案 + 黑天鹅重评与周末复盘
- **架构与设计文档**：详见 [docs/architecture.md](docs/architecture.md)。

## 开发进度

- [x] **阶段 1**：独立桌面客户端骨架、SQLite 完整数据表、自选股与极速持仓记账、腾讯实时行情与东财股票搜索、模型与代理设置页
- [ ] **阶段 2**：15~20 个核心 A 股免费数据接口 + 反共识多空独立检索 + DeepSeek 事实资料包
- [ ] **阶段 3**：两轮三角色并行流式辩论引擎 + 关灯指数与证伪线 + 盲测解耦持仓应对预案
- [ ] **阶段 4**：周中两级追踪（轻量巡检 & 黑天鹅 v2 修正）+ 周末真实周 K 自动打分与复盘记忆库

## 快速启动（Windows）

```powershell
# 1. 创建虚拟环境并安装依赖
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt

# 2. 启动独立桌面客户端（或直接双击 启动大A下周关灯吗.bat）
.\.venv\Scripts\python run_desktop.py
```

如需在浏览器中打开调试：
```powershell
.\.venv\Scripts\python run_desktop.py --web
```

## 运行测试

```powershell
.\.venv\Scripts\pytest -v
```

## 免责声明

> **本项目仅供编程学习、数据分析与量化/AI 技术研究，不构成任何投资建议或收益承诺。股市有风险，入市需谨慎，请勿盲目据此操作。**
