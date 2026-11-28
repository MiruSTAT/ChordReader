@echo off
REM ===== Chord Reader: download the lyrics AI (Whisper) once. Can take hours on slow internet. =====
cd /d "%~dp0"
if not exist venv\Scripts\python.exe (
  echo Please run setup_server.bat first.
  pause
  exit /b
)
title Downloading the lyrics AI - keep open
echo.
echo Which lyrics AI do you want?
echo   1 = large-v3        most accurate   (about 3 GB)
echo   2 = large-v3-turbo  faster          (about 1.6 GB)
echo   3 = both                            (about 4.6 GB)
echo.
set /p pick="Type 1, 2 or 3 and press Enter: "
set models=large-v3
if "%pick%"=="2" set models=large-v3-turbo
if "%pick%"=="3" set models=large-v3 large-v3-turbo
echo.
echo If the download stops, just run this file again - it continues where it stopped.
for %%m in (%models%) do (
  echo.
  echo Downloading %%m ...
  venv\Scripts\python -c "from faster_whisper.utils import download_model; print('Saved in', download_model('%%m'))"
)
echo.
echo ===== Done. Pick the same model in the app: Settings - Lyrics - AI model =====
pause
