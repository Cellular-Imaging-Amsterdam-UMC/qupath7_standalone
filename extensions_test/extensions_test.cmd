@echo off
setlocal EnableExtensions

set "TEST_DIR=%~dp0"
for %%I in ("%TEST_DIR%..") do set "QUPATH_BASE=%%~fI"

set "STARDIST_LOCAL_MODELS_PATH=%QUPATH_BASE%\stardist_models"
set "CELLPOSE_LOCAL_MODELS_PATH=%QUPATH_BASE%\cellpose_models"
set "INSTANSEG_LOCAL_MODELS_PATH=%QUPATH_BASE%\instanseg_models"
set "SPOTIFLOW_LOCAL_MODELS_PATH=%QUPATH_BASE%\spotiflow_models"
set "SPOTIFLOW_CACHE_DIR=%SPOTIFLOW_LOCAL_MODELS_PATH%"

set "QUPATH_DIR=%QUPATH_BASE%\QuPath-v0.7.0-Windows"
set "QUPATH_CONSOLE=%QUPATH_DIR%\QuPath-0.7.0 (console).exe"
set "TEST_SCRIPT=%TEST_DIR%Test_segmentation_extensions.groovy"
set "PORTABLE_CLI_HELPER=%QUPATH_BASE%\tools\EnsurePortableCLIs.cmd"

if not exist "%QUPATH_CONSOLE%" (
  echo [ERROR] QuPath console not found:
  echo         "%QUPATH_CONSOLE%"
  echo.
  pause
  exit /b 1
)

if not exist "%TEST_SCRIPT%" (
  echo [ERROR] Test script not found:
  echo         "%TEST_SCRIPT%"
  echo.
  pause
  exit /b 1
)

if exist "%PORTABLE_CLI_HELPER%" (
  call "%PORTABLE_CLI_HELPER%" "%QUPATH_BASE%\PythonEnvs\cellpose3_spotiflow"
)

echo [INFO] Running segmentation extension smoke test...
echo [INFO] Base: "%QUPATH_BASE%"
echo.

"%QUPATH_CONSOLE%" -q script "%TEST_SCRIPT%"
set "EXIT_CODE=%ERRORLEVEL%"

echo.
if "%EXIT_CODE%"=="0" (
  echo [PASS] Segmentation extension smoke test completed successfully.
) else (
  echo [FAIL] Segmentation extension smoke test failed with exit code %EXIT_CODE%.
)
echo.
if /i not "%~1"=="/nopause" pause
exit /b %EXIT_CODE%
