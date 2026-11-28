@echo off
REM ===== Chord Reader server: double-click to start. Keep this window open. =====
cd /d "%~dp0"
if not exist venv\Scripts\python.exe (
  echo Please run setup_server.bat first.
  pause
  exit /b
)
title Chord Reader server - keep open
echo.
echo ================================================================
venv\Scripts\python -c "import socket;s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM);s.connect(('8.8.8.8',80));print('  Put this address in the app Settings:  http://'+s.getsockname()[0]+':7860')"
echo   (phone and PC must be on the same Wi-Fi)
echo   Keep this window open while you use the app.
echo   If Windows Firewall asks, tick Private networks and click Allow.
echo ================================================================
echo.
venv\Scripts\python -m uvicorn app:app --host 0.0.0.0 --port 7860
pause
