@echo off
REM ===== Chord Reader server: one-time setup (about 10 minutes) =====
cd /d "%~dp0"
echo.
echo [1/4] Checking Python 3.11...
py -3.11 --version >nul 2>nul
if errorlevel 1 (
  echo Installing Python 3.11 - click Yes if Windows asks.
  winget install -e --id Python.Python.3.11 --accept-package-agreements --accept-source-agreements
)
echo.
echo [2/4] Checking ffmpeg...
where ffmpeg >nul 2>nul
if errorlevel 1 (
  echo Installing ffmpeg - click Yes if Windows asks.
  winget install -e --id Gyan.FFmpeg --accept-package-agreements --accept-source-agreements
)
echo.
echo [3/4] Creating the Python environment...
if not exist venv py -3.11 -m venv venv
if not exist venv\Scripts\python.exe (
  echo.
  echo Python was just installed. Please close this window and double-click setup_server.bat again.
  pause
  exit /b
)
echo.
echo [4/4] Installing the chord-reading AI (big download, please wait)...
venv\Scripts\python -m pip install --upgrade pip
venv\Scripts\python -m pip install -r requirements.txt
if errorlevel 1 (
  echo.
  echo Something went wrong. Take a screenshot of this window and send it to Claude.
  pause
  exit /b
)
echo.
echo ===== Setup finished! Now double-click start_server.bat =====
pause
