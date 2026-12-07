@echo off
setlocal EnableExtensions EnableDelayedExpansion

set "SCRIPT_DIR=%~dp0"
if "%SCRIPT_DIR:~-1%"=="\" set "SCRIPT_DIR=%SCRIPT_DIR:~0,-1%"
for %%I in ("%SCRIPT_DIR%\..") do set "QUPATH_BASE=%%~fI"

set "ENV_DIR=%SCRIPT_DIR%\qupathenv"
set "INSTALL_MODE=cuda"
set "PYTHON_VERSION=3.12"
set "PYTHON_EXE="

:ParseArgs
if "%~1"=="" goto ArgsDone
if /I "%~1"=="/cuda" (
  set "INSTALL_MODE=cuda"
  shift
  goto ParseArgs
)
if /I "%~1"=="/cpu" (
  set "INSTALL_MODE=cpu"
  shift
  goto ParseArgs
)
echo [ERROR] Unknown option: %~1
echo         Usage: %~nx0 [/cuda ^| /cpu]
exit /b 1

:ArgsDone
set "REQ_FILE=%SCRIPT_DIR%\requirements-%INSTALL_MODE%.txt"

echo [INFO] QuPath base: "%QUPATH_BASE%"
echo [INFO] Environment: "%ENV_DIR%"
echo [INFO] Install mode: "%INSTALL_MODE%"

if not exist "%REQ_FILE%" (
  echo [ERROR] Requirements file not found:
  echo         "%REQ_FILE%"
  exit /b 1
)

call :FindPython
if defined PYTHON_EXE (
  call :NormalizePythonLocation
  call :FindPython
  echo [INFO] Reusing existing environment.
  goto InstallPackages
)

where mamba >nul 2>nul
if not errorlevel 1 (
  echo [INFO] Creating environment with mamba...
  call mamba create -y -p "%ENV_DIR%" python=%PYTHON_VERSION% pip
  if errorlevel 1 exit /b 1
  goto CreatedEnvironment
)

where micromamba >nul 2>nul
if not errorlevel 1 (
  echo [INFO] Creating environment with micromamba...
  call micromamba create -y -p "%ENV_DIR%" python=%PYTHON_VERSION% pip
  if errorlevel 1 exit /b 1
  goto CreatedEnvironment
)

where conda >nul 2>nul
if not errorlevel 1 (
  echo [INFO] Creating environment with conda...
  call conda create -y -p "%ENV_DIR%" python=%PYTHON_VERSION% pip
  if errorlevel 1 exit /b 1
  goto CreatedEnvironment
)

where uv >nul 2>nul
if not errorlevel 1 (
  echo [INFO] Creating environment with uv...
  call uv venv --python "%PYTHON_VERSION%" --seed "%ENV_DIR%"
  if errorlevel 1 exit /b 1
  goto CreatedEnvironment
)

where py >nul 2>nul
if not errorlevel 1 (
  echo [INFO] Creating environment with py -%PYTHON_VERSION% -m venv...
  call py -%PYTHON_VERSION% -m venv "%ENV_DIR%"
  if errorlevel 1 exit /b 1
  goto CreatedEnvironment
)

echo [ERROR] Could not find mamba, micromamba, conda, uv, or the Windows py launcher.
echo         Install one of these tools and run this script again.
exit /b 1

:CreatedEnvironment
call :NormalizePythonLocation
call :FindPython
if not defined PYTHON_EXE (
  echo [ERROR] Environment was created, but no Python executable was found.
  exit /b 1
)

:InstallPackages
echo [INFO] Python: "%PYTHON_EXE%"
echo [INFO] Upgrading pip tooling...
"%PYTHON_EXE%" -m pip install --no-warn-script-location --upgrade pip setuptools wheel
if errorlevel 1 exit /b 1

echo [INFO] Installing QuPath Python requirements...
"%PYTHON_EXE%" -m pip install --no-warn-script-location --upgrade --no-cache-dir -r "%REQ_FILE%"
if errorlevel 1 exit /b 1

if exist "%QUPATH_BASE%\tools\EnsurePortableCLIs.cmd" (
  echo [INFO] Ensuring portable CLI wrappers...
  call "%QUPATH_BASE%\tools\EnsurePortableCLIs.cmd" "%ENV_DIR%"
)

echo [INFO] Verifying key imports...
"%PYTHON_EXE%" -c "import torch, cellpose, spotiflow, ci_deconvolve; print('torch:', torch.__version__); print('cuda available:', torch.cuda.is_available()); print('cuda version:', getattr(torch.version, 'cuda', None)); print('cellpose/spotiflow/ci_deconvolve imports: ok')"
if errorlevel 1 exit /b 1

if /I "%INSTALL_MODE%"=="cpu" (
  "%PYTHON_EXE%" -c "from importlib.metadata import distributions; import torch; assert torch.version.cuda is None; assert not any(d.metadata['Name'].lower().startswith('nvidia-') for d in distributions())"
  if errorlevel 1 (
    echo [ERROR] The environment contains CUDA packages. Create a fresh CPU environment.
    exit /b 1
  )
  > "%ENV_DIR%\.cpu-only" echo cpu
) else if exist "%ENV_DIR%\.cpu-only" (
  del /q "%ENV_DIR%\.cpu-only"
)

echo.
echo [PASS] QuPath Python environment is ready:
echo        "%ENV_DIR%"
exit /b 0

:FindPython
set "PYTHON_EXE="
if exist "%ENV_DIR%\python.exe" (
  set "PYTHON_EXE=%ENV_DIR%\python.exe"
  exit /b 0
)
if exist "%ENV_DIR%\Scripts\python.exe" (
  set "PYTHON_EXE=%ENV_DIR%\Scripts\python.exe"
  exit /b 0
)
exit /b 0

:NormalizePythonLocation
if exist "%ENV_DIR%\python.exe" exit /b 0
if exist "%ENV_DIR%\Scripts\python.exe" (
  echo [INFO] Creating root-level python.exe for QuPath preferences...
  copy /Y "%ENV_DIR%\Scripts\python.exe" "%ENV_DIR%\python.exe" >nul
)
exit /b 0
