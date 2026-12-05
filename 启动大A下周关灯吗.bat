@echo off
chcp 65001 >nul
cd /d "%~dp0"
if exist ".venv\Scripts\python.exe" (
    ".venv\Scripts\python.exe" run_desktop.py
) else (
    python run_desktop.py
)
if errorlevel 1 pause
