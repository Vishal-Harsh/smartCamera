@echo off
setlocal
cd /d "%~dp0"
python build_windows.py
if errorlevel 1 echo Build stopped. Check the message above.
pause
