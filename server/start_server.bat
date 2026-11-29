@echo off
REM ===== Chord Reader server: double-click to start. Keep this window open. =====
cd /d "%~dp0"
if not exist venv\Scripts\python.exe (
  echo Please run setup_server.bat first.
  pause
  exit /b
)
title Chord Reader server - keep open
REM Internet access (Cloudflare quick tunnel, free): download cloudflared.exe once (~60 MB)
if not exist cloudflared.exe (
  echo Downloading cloudflared.exe for internet access ^(one time, about 60 MB^)...
  curl.exe -L --fail -o cloudflared.part https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe && move /y cloudflared.part cloudflared.exe >nul
  if not exist cloudflared.exe echo Could not download cloudflared. The app still works on home Wi-Fi.
)
venv\Scripts\python -c "import remote;remote.ask_groq_key()"
echo.
echo ================================================================
venv\Scripts\python -c "import socket;s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM);s.connect(('8.8.8.8',80));print('  Put this address in the app Settings:  http://'+s.getsockname()[0]+':7860')"
echo   (home Wi-Fi address - phone and PC on the same Wi-Fi)
venv\Scripts\python -c "import remote;print('  Connection code (Settings > Use it away from home):  '+remote.CODE)"
echo   The internet address appears below in a few seconds; the app finds it by itself.
echo   Keep this window open while you use the app.
echo   If Windows Firewall asks, tick Private networks and click Allow.
echo ================================================================
echo.
venv\Scripts\python -m uvicorn app:app --host 0.0.0.0 --port 7860
pause
