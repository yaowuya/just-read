@echo off
setlocal
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  where py >nul 2>nul
  if errorlevel 1 (
    echo Install Node.js or Python 3, or open the existing dist\index.html.
    pause
    exit /b 1
  )
  py -3 build.py
) else (
  node scripts\build.mjs
)
if errorlevel 1 (
  echo Build failed.
  pause
  exit /b 1
)
echo Build complete: dist\index.html
pause
