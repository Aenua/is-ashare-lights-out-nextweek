---
name: pico-chaquopy-llm-networking
description: >-
  Real-headset verified rules for running an embedded Chaquopy Python 3.12 network
  stack (httpx / anyio / certifi) inside a PICO OS 6 Spatial APK to call LLM
  providers (BYOK). Use when a provider works on the PC but not on the headset,
  verification hangs on "connecting", users in mainland China need a proxy for
  Gemini / ChatGPT / Claude, API keys typed on the virtual keyboard fail validation,
  or vendored Python packages must build without a host Python.
---

# PICO 应用内嵌 Python 调用大模型：证书、代理、快速失败与 Key 清洗

本 Skill 来自《大A下周关灯吗》在 PICO 真机上排查「DeepSeek 连不上」「Gemini 一直显示验证连接中」的完整过程。应用用 **Chaquopy（Python 3.12）** 在 APK 内运行数据采集与多智能体推理，8 家模型统一由 Python `httpx` 客户端访问。

---

## 一、先分层定位：Key / 网络 / 应用，各用一种证据

| 层 | 方法 | 本项目实测 |
| :--- | :--- | :--- |
| **Key 是否有效** | 电脑上直接调用 `/models` 与一次最小对话 | DeepSeek、Gemini 的 Key 在电脑上均 HTTP 200 |
| **应用代码是否正确** | 在电脑上 `import` 应用内同一份 `src/` 代码，跑同一套验证流程 | 两家在电脑上均通过（电脑开着本地代理） |
| **头显网络能否到达** | `adb shell curl -m 12 <base_url>`；`adb shell settings get global http_proxy` | DeepSeek 0.14 s 通；Google 12 s 超时、ping 100% 丢包；头显无代理 |
| **应用是否保存了配置** | Debug 包用 `run-as` 读取应用 SQLite（Key 打码显示） | DeepSeek Key 为空：验证失败所以未保存 |

结论模式：**电脑通、头显不通 → 网络（代理）问题；电脑与头显都通、应用不通 → 输入或保存逻辑问题。**

> 注意：给头显设置 Android 系统代理**无效**——内嵌 Python 不读取 Android 系统代理，只认应用自己传给 `httpx` 的 `proxy` 参数。

---

## 二、五条规则

### 1. 证书：Chaquopy 环境显式使用 `certifi`

```python
import certifi, os
os.environ.setdefault("SSL_CERT_FILE", certifi.where())
os.environ.setdefault("REQUESTS_CA_BUNDLE", certifi.where())
```

### 2. 每家模型单独可配 HTTP 代理，并规范化输入

- 设置项按服务商独立（`gemini_proxy`、`deepseek_proxy`…），界面在「高级网关设置」中提供输入框；
- 允许用户只填 `host:port`，统一补全为 `http://host:port`，并去除全部空白；
- 有代理时 `httpx.AsyncClient(proxy=..., trust_env=False)`，无代理时按服务商决定是否 `trust_env`。

国内网络典型用法：电脑代理软件开启「允许局域网连接」，头显填 `http://<电脑局域网 IP>:<端口>`。若代理软件只监听 `127.0.0.1`，头显经代理同样会超时——可用 `adb shell curl -x http://<IP>:<端口> <url>` 先验证。

### 3. 验证前先做约 8 秒连通性预检，按失败位置给出中文原因

全量推理调用带重试，超时叠加可能超过一分钟，用户只看到「验证连接中…」。在真正调用模型前先 `GET base_url`（任何 HTTP 响应都算可达），连接超时设为 8 秒：

| 异常 | 有代理 | 无代理 |
| :--- | :--- | :--- |
| `ConnectTimeout` / `ConnectError` | 「无法连接代理：请确认已开启允许局域网连接、端口正确、同一 Wi-Fi」 | 「无法连接 xxx（8 秒无响应），国内网络需在高级网关设置填写 HTTP 代理」 |
| `ProxyError` | 「已连上代理，但代理无法访问目标：检查代理节点」 | — |
| 其他超时 | 「网络或代理节点过慢，请稍后重试」 | 同左 |

电脑侧复现实测：无代理 8.2 s 给出提示；经代理 0.5 s 连通；错误端口 2.1 s 给出代理不可达提示。

### 4. 把 HTTP 状态翻译成用户能处理的原因

`401/403` → Key 无效（建议用「粘贴」）；`402` → 余额不足；`404` → 模型不存在或无权限；`429` → 配额不足。

### 5. Key 与地址输入：单行 + 清除全部空白

虚拟键盘在窄输入框中输入 30+ 位 Key 时会折行、看不到尾部，混入空格或换行。输入框设为 `singleLine = true`，保存前 `replace(Regex("\\s"), "")`；同时提供「粘贴」按钮。调试时可用 `pico-cli app-function clipboard copy` 把 Key 写入头显剪贴板，再让用户点「粘贴」。

---

## 三、构建约束：零宿主 Python

- 纯 Python 依赖（`httpx`、`httpcore`、`h11`、`anyio`、`idna`、`certifi`、`dotenv`、`typing_extensions`）以源码形式放在 `app/src/main/python/`，**不要**在 Gradle 中使用需要宿主 Python 的 `pip { install(...) }`；
- 本地在电脑上运行这些代码做复现时设置 `PYTHONDONTWRITEBYTECODE=1`，避免把 `__pycache__` 带进仓库；
- 第三方许可证见根目录 `THIRD_PARTY_NOTICES.md`。

---

## 附录：代码锚点与验证清单

### 代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）
- `app/src/main/python/src/xr_bridge.py` → `SSL_CERT_FILE`, `_probe_llm_endpoint`, `_PROBE_CONNECT_TIMEOUT_S`, `verify_and_save_settings`
- `app/src/main/python/src/llm/clients.py` → `_normalize_proxy`, `_client_kwargs`, `build_clients_from_settings`, `_instantiate_provider_llm`
- `app/src/main/python/src/config.py` → `SECRET_SETTING_KEYS`, `mask_secret`
- `app/src/main/java/com/aenua/lightsout/xr/state/WorkbenchStore.kt` → `verifyAndSaveProviderSettings`, `proxyClean`, `keyClean`

### 验证清单
- [ ] 无代理、正确代理、错误端口、`host:port` 简写四种情况下，验证结果与提示符合预期。
- [ ] 验证失败时不保存配置；成功后 Key 在界面中只显示打码值。
- [ ] 仓库中无 `__pycache__`，日志与文档中无明文 Key。
