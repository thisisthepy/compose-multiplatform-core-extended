@echo off
rem Compares the two ways of showing a drag step with the prebuilt probe beside this file. No
rem compiler is needed. It moves a window and the pointer for about ten minutes: leave the
rem mouse and keyboard alone. The result is drag-compare-summary.txt in this folder.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-drag-compare.ps1" %*
set result=%errorlevel%
echo.
echo Done. Send drag-compare-summary.txt from this folder.
pause
exit /b %result%
