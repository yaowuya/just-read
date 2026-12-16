@echo off
setlocal
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo Node.js 18.18 or newer is required for the development server.
  echo You can open dist\index.html directly to preview the design.
  pause
  exit /b 1
)
node scripts\dev.mjs %*
if errorlevel 1 pause
