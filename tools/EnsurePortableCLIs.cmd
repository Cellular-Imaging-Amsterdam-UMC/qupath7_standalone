@echo off
setlocal EnableExtensions EnableDelayedExpansion

if "%~1"=="" (
  echo [WARN] Usage: %~n0 ^<env_path^>
  exit /b 1
)

set "ENV_DIR=%~1"
for %%I in (1) do set "ENV_DIR=%ENV_DIR%"
for %%I in ("%ENV_DIR%") do set "ENV_DIR=%%~fI"
set "PYTHON_EXE=%ENV_DIR%\python.exe"
if not exist "%PYTHON_EXE%" (
  set "PYTHON_EXE=%ENV_DIR%\Scripts\python.exe"
)
if not exist "%PYTHON_EXE%" (
  echo [WARN] Portable CLI setup skipped: no python.exe in "%ENV_DIR%"
  exit /b 0
)

set "SCRIPTS_DIR=%ENV_DIR%\Scripts"
if not exist "%SCRIPTS_DIR%" (
  echo [WARN] Portable CLI setup skipped: missing Scripts directory "%SCRIPTS_DIR%"
  exit /b 0
)

set "WRAPPER_PY_CMD=python.exe"
if exist "%SCRIPTS_DIR%\python.exe" (
  set "WRAPPER_PY_CMD=python.exe"
) else if exist "%ENV_DIR%\python.exe" (
  set "WRAPPER_PY_CMD=..\python.exe"
) else if exist "%ENV_DIR%\Scripts\python.exe" (
  set "WRAPPER_PY_CMD=python.exe"
) else (
  for %%I in ("%PYTHON_EXE%") do set "WRAPPER_PY_CMD=%%~nxI"
)

set "MARKER_FILE=%SCRIPTS_DIR%\.portable_prefix"
set "CURRENT_PREFIX=%ENV_DIR%"
set "NEED_REFRESH=0"

if exist "%MARKER_FILE%" (
  set /p LAST_PREFIX=<"%MARKER_FILE%"
  if /I not "!LAST_PREFIX!"=="%CURRENT_PREFIX%" set "NEED_REFRESH=1"
) else (
  set "NEED_REFRESH=1"
)

for %%F in (spotiflow-predict spotiflow-train cellpose) do (
  if not exist "%SCRIPTS_DIR%\%%F.cmd" set "NEED_REFRESH=1"
)

if "%NEED_REFRESH%"=="0" (
  echo [INFO] Portable CLI launchers already up to date.
  exit /b 0
)

echo [INFO] Regenerating portable CLI launchers in "%SCRIPTS_DIR%"
call :EnsureImport "%PYTHON_EXE%" spotiflow
call :EnsureImport "%PYTHON_EXE%" cellpose

call :WriteWrapper "%SCRIPTS_DIR%\spotiflow-predict.cmd" spotiflow.cli.predict
call :WriteWrapper "%SCRIPTS_DIR%\spotiflow-train.cmd" spotiflow.cli.train
call :WriteWrapper "%SCRIPTS_DIR%\cellpose.cmd" cellpose.__main__

call :DisableExe spotiflow-predict
call :DisableExe spotiflow-train
call :DisableExe cellpose

> "%MARKER_FILE%" (
  echo %CURRENT_PREFIX%
)

echo [INFO] Portable CLI launchers refreshed.
exit /b 0

:EnsureImport
"%~1" -c "import %~2" >nul 2>&1
if errorlevel 1 (
  echo [WARN] Could not import %~2 inside "%~1". CLI may fail at runtime.
)
goto :eof

:WriteWrapper
set "TARGET=%~1"
set "MODULE=%~2"
> "%TARGET%" (
  echo @echo off
  echo REM Auto-generated launcher to keep the CLI portable
  echo "%%~dp0%WRAPPER_PY_CMD%" -m %MODULE% %%*
)
goto :eof

:DisableExe
set "BASE=%~1"
set "EXE_PATH=%SCRIPTS_DIR%\%BASE%.exe"
set "BACKUP_PATH=%EXE_PATH%.disabled"
if exist "%EXE_PATH%" (
  if exist "%BACKUP_PATH%" (
    REM Already renamed
  ) else (
    ren "%EXE_PATH%" "%BASE%.exe.disabled" >nul 2>&1
  )
)
goto :eof
