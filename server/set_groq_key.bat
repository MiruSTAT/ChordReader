@echo off
REM ===== Chord Reader: add or change the free Groq key (online lyrics AI) =====
cd /d "%~dp0"
if not exist venv\Scripts\python.exe (
  echo Please run setup_server.bat first.
  pause
  exit /b
)
venv\Scripts\python -c "import remote;remote.ask_groq_key(True)"
echo No restart needed - the server reads the key each time.
pause
