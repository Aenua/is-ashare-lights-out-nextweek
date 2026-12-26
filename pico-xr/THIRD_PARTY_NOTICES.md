# Third-Party Notices

`app/src/main/python/` 下以源码形式离线内嵌了以下纯 Python 第三方依赖（用于在 APK 内运行 Chaquopy 网络栈，免除宿主 Python 环境）。它们**不属于**本项目源码许可证的范围，各自保留其原始许可证。

| 包 | 内嵌版本 | 许可证 | 上游项目 |
| :--- | :--- | :--- | :--- |
| `httpx` | 0.29.0 | BSD-3-Clause | https://github.com/encode/httpx |
| `httpcore` | 1.0.9 | BSD-3-Clause | https://github.com/encode/httpcore |
| `h11` | 0.16.0 | MIT | https://github.com/python-hyper/h11 |
| `anyio` | 未在源码中标注 | MIT | https://github.com/agronholm/anyio |
| `idna` | 18.0.0 | BSD-3-Clause | https://github.com/kjd/idna |
| `certifi` | 2026.11.20 | MPL-2.0 | https://github.com/certifi/python-certifi |
| `python-dotenv`（`dotenv`） | 1.2.4 | BSD-3-Clause | https://github.com/theskumar/python-dotenv |
| `typing_extensions` | 未在源码中标注 | PSF-2.0 | https://github.com/python/typing_extensions |

说明：

- 以上文件未作修改，原样内嵌；版本号取自各包源码中的 `__version__`。
- `certifi` 采用 MPL-2.0（文件级弱著佐权）：如修改其文件，需以 MPL-2.0 公开修改后的该文件源码；本项目未修改。
- 完整许可证文本请参见各上游仓库。

应用另依赖 PICO Spatial SDK、AndroidX、Kotlin 与 Chaquopy 等构建期 / 运行期组件，由 Gradle 依赖解析获取，适用其各自许可与条款。
