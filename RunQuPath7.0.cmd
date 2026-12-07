@echo off
setlocal EnableExtensions EnableDelayedExpansion


REM --- Set base path to the folder where this .cmd lives ---
set QUPATH_BASE=%~dp0
REM Strip trailing backslash if present
if "%QUPATH_BASE:~-1%"=="\" set "QUPATH_BASE=%QUPATH_BASE:~0,-1%"

set STARDIST_LOCAL_MODELS_PATH=%QUPATH_BASE%\stardist_models
set CELLPOSE_LOCAL_MODELS_PATH=%QUPATH_BASE%\cellpose_models
set INSTANSEG_LOCAL_MODELS_PATH=%QUPATH_BASE%\instanseg_models
set SPOTIFLOW_LOCAL_MODELS_PATH=%QUPATH_BASE%\spotiflow_models
set SPOTIFLOW_CACHE_DIR=%SPOTIFLOW_LOCAL_MODELS_PATH%

if exist "%QUPATH_BASE%\PythonEnvs\qupathenv\.cpu-only" (
  set "CUDA_VISIBLE_DEVICES=-1"
  set "PYTORCH_FLAVOR=cpu"
  set "DJL_CACHE_DIR=%QUPATH_BASE%\.engine-cache"
  set "PYTHONNOUSERSITE=1"
)

set "PORTABLE_CLI_HELPER=%QUPATH_BASE%\tools\EnsurePortableCLIs.cmd"
if exist "%PORTABLE_CLI_HELPER%" (
  call "%PORTABLE_CLI_HELPER%" "%QUPATH_BASE%\PythonEnvs\qupathenv"
) else (
  echo [WARN] Missing helper script "%PORTABLE_CLI_HELPER%"; skipping CLI wrapper check.
)

REM --- Adjust if your QuPath folder lives elsewhere ---
set "QUPATH_DIR=%QUPATH_BASE%\QuPath-v0.7.0-Windows"
set "QUPATH_CONSOLE=%QUPATH_DIR%\QuPath-0.7.0 (console).exe"
set "QUPATH_GUI=%QUPATH_DIR%\QuPath-0.7.0.exe"

REM --- Paths to scripts ---
set "BOOTSTRAP=%QUPATH_BASE%\QuPathPrefs\BootstrapAndImportPrefs.groovy"

echo [INFO] Running first-run bootstrap...
set QUPATH_BASE=%QUPATH_BASE%
"%QUPATH_CONSOLE%" -q script "%BOOTSTRAP%"
if errorlevel 1 (
  echo [WARN] Bootstrap returned non-zero exit code. Continuing anyway...
) else (
  echo done
)

echo [INFO] Starting QuPath GUI...
start "" "%QUPATH_GUI%" -q
exit /b 0
