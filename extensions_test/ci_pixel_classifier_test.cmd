@echo off
setlocal EnableExtensions

for %%I in ("%~dp0..") do set "QUPATH_BASE=%%~fI"
set "QUPATH_CONSOLE=%QUPATH_BASE%\QuPath-v0.7.0-Windows\QuPath-0.7.0 (console).exe"

if not exist "%QUPATH_CONSOLE%" (
  echo [ERROR] QuPath console not found: "%QUPATH_CONSOLE%"
  exit /b 1
)

"%QUPATH_CONSOLE%" -q -Dqupath.prefs.name=io.github.qupath/standalone-ci-pixel-diagnostics script "%~dp0Test_ci_pixel_classifier.groovy"
set "EXIT_CODE=%ERRORLEVEL%"
if /I not "%~1"=="/nopause" pause
exit /b %EXIT_CODE%
