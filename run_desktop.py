"""Desktop client launcher for 《大A下周关灯吗？》.

Starts the local FastAPI server on an available localhost port and opens
a frameless native Windows WebView2 standalone window via pywebview,
exposing minimize / close window controls to the frontend UI.
Use `--web` to open in the default browser instead (e.g. for debugging).
"""

from __future__ import annotations

import argparse
import socket
import threading
import time
import webbrowser

import httpx
import uvicorn

from src.app.server import create_app


class DesktopWindowApi:
    """JS bridge exposed to pywebview (`window.pywebview.api.*`)."""

    def __init__(self) -> None:
        self._window = None

    def bind(self, window) -> None:
        self._window = window

    def minimize(self) -> None:
        if self._window is not None:
            self._window.minimize()

    def close(self) -> None:
        if self._window is not None:
            self._window.destroy()

    def open_external(self, url: str) -> dict[str, str]:
        target = str(url or "").strip()
        if target.startswith(("http://", "https://")):
            webbrowser.open(target)
            return {"status": "ok"}
        return {"status": "ignored"}

    def save_markdown(self, filename: str, content: str) -> dict[str, object]:
        if self._window is None:
            return {"status": "error", "error": "窗口未就绪"}
        import os
        from pathlib import Path
        import webview

        default_dir = str(Path.home() / "Desktop")
        if not os.path.isdir(default_dir):
            default_dir = str(Path.home())

        dialog_type = getattr(getattr(webview, "FileDialog", None), "SAVE", getattr(webview, "SAVE_DIALOG", 30))
        result = self._window.create_file_dialog(
            dialog_type,
            directory=default_dir,
            save_filename=filename or "prediction_report.md",
            file_types=("Markdown 文件 (*.md)", "所有文件 (*.*)"),
        )
        if not result:
            return {"status": "cancelled"}
        target = result[0] if isinstance(result, (list, tuple)) else str(result)
        if not target:
            return {"status": "cancelled"}
        if not target.lower().endswith(".md"):
            target += ".md"
        Path(target).write_text(content or "", encoding="utf-8")
        return {"status": "ok", "path": target}


def _find_free_port(host: str = "127.0.0.1") -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind((host, 0))
        return int(s.getsockname()[1])


def _wait_until_ready(url: str, timeout: float = 10.0) -> bool:
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            resp = httpx.get(f"{url}/api/health", timeout=1.0, trust_env=False)
            if resp.status_code == 200:
                return True
        except Exception:
            pass
        time.sleep(0.15)
    return False


def main() -> None:
    parser = argparse.ArgumentParser(description="启动《大A下周关灯吗？》独立桌面客户端")
    parser.add_argument("--web", action="store_true", help="使用系统默认浏览器打开而不是独立桌面窗口")
    parser.add_argument("--port", type=int, default=0, help="指定本地端口（默认自动分配空闲端口）")
    args = parser.parse_args()

    host = "127.0.0.1"
    port = args.port or _find_free_port(host)
    url = f"http://{host}:{port}"

    app = create_app()
    config = uvicorn.Config(app, host=host, port=port, log_level="warning")
    server = uvicorn.Server(config)

    server_thread = threading.Thread(target=server.run, daemon=True)
    server_thread.start()

    if not _wait_until_ready(url):
        raise RuntimeError("本地后端服务启动超时")

    if args.web:
        print(f"服务已启动：{url}")
        webbrowser.open(url)
        try:
            server_thread.join()
        except KeyboardInterrupt:
            server.should_exit = True
        return

    import webview

    window_api = DesktopWindowApi()
    win = webview.create_window(
        title="大A下周关灯吗？",
        url=url,
        width=1360,
        height=860,
        min_size=(1040, 660),
        frameless=True,
        easy_drag=False,
        background_color="#1c1c1e",
        js_api=window_api,
    )
    window_api.bind(win)
    webview.start(gui="edgechromium")
    server.should_exit = True


if __name__ == "__main__":
    main()
