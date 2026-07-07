@echo off
setlocal EnableExtensions

set "BASE=%~dp0"
if "%BASE:~-1%"=="\" set "BASE=%BASE:~0,-1%"
set "SCRIPT=%BASE%\tools\RunDiagnostics.ps1"

if not exist "%SCRIPT%" (
  echo [ERROR] Missing diagnostics script:
  echo         "%SCRIPT%"
  exit /b 1
)

set "ARGS="
:ParseArgs
if "%~1"=="" goto Run
if /I "%~1"=="/quick" (
  set "ARGS=%ARGS% -Quick"
  shift
  goto ParseArgs
)
if /I "%~1"=="/full" (
  set "ARGS=%ARGS% -Full"
  shift
  goto ParseArgs
)
set "ARGS=%ARGS% %~1"
shift
goto ParseArgs

:Run
powershell -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%" %ARGS%
exit /b %ERRORLEVEL%
