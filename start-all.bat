@echo off
REM ============================================
REM  Factory system one-click launcher
REM  Backend 8080 + Frontend 5173
REM  Injects DB connection from .env
REM ============================================
cd /d "%~dp0"

if not exist ".env" (
  echo [ERROR] .env not found in %~dp0
  pause
  exit /b 1
)

REM Inject .env (skip comment lines and empty lines)
for /f "usebackq eol=# tokens=1,* delims==" %%a in (".env") do set "%%a=%%b"

echo Starting backend (8080) and frontend (5173) ...
start "factory-backend" cmd /k "cd /d "%~dp0backend" && call mvnw.cmd spring-boot:run"
start "factory-frontend" cmd /k "cd /d "%~dp0frontend" && call npm run dev"

echo.
echo Started in new windows:
echo   Backend : http://localhost:8080  (first build takes 30-60s)
echo   Frontend: http://localhost:5173
echo Close the corresponding window to stop the service.
echo This window can be closed now.
pause
