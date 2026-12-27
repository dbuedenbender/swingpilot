@echo off
rem Remote wrapper for the SwingPilot MCP server: start it on the application host and carry its stdio protocol
rem over SSH. The endpoint itself stays on 127.0.0.1; this script only sets safe defaults and a working directory.
rem
rem   ssh -T appuser@apphost C:\SwingPilot\scripts\swingpilot-mcp-ssh.cmd
rem
rem See docs/remote-access.md. Keep stdout clean: every diagnostic goes to stderr.
setlocal
rem Without this, cmd starts a java.exe or powershell.exe from the working directory before the one on PATH.
set "NoDefaultCurrentDirectoryInExePath=1"

if "%SWINGPILOT_URL%"=="" set "SWINGPILOT_URL=http://127.0.0.1:8766"
if "%SWINGPILOT_TOOLS%"=="" set "SWINGPILOT_TOOLS=standard"
if "%SWINGPILOT_EXEC%"=="" set "SWINGPILOT_EXEC=false"
if "%SWINGPILOT_DANGEROUS%"=="" set "SWINGPILOT_DANGEROUS=false"

if "%SWINGPILOT_WORKDIR%"=="" set "SWINGPILOT_WORKDIR=%USERPROFILE%\.swingpilot"
if not exist "%SWINGPILOT_WORKDIR%" (
    mkdir "%SWINGPILOT_WORKDIR%" >nul 2>nul
    if errorlevel 1 (
        echo [swingpilot] cannot create working directory "%SWINGPILOT_WORKDIR%" 1>&2
        exit /b 1
    )
)

rem Resolve the jar before changing the working directory.
if not "%SWINGPILOT_JAR%"=="" for %%I in ("%SWINGPILOT_JAR%") do set "SWINGPILOT_JAR=%%~fI"
if "%SWINGPILOT_JAR%"=="" if exist "%~dp0..\swingpilot.jar" set "SWINGPILOT_JAR=%~dp0..\swingpilot.jar"
if "%SWINGPILOT_JAR%"=="" if exist "%~dp0swingpilot.jar" set "SWINGPILOT_JAR=%~dp0swingpilot.jar"

cd /d "%SWINGPILOT_WORKDIR%"
if errorlevel 1 (
    echo [swingpilot] cannot enter working directory "%SWINGPILOT_WORKDIR%" 1>&2
    exit /b 1
)

if not "%SWINGPILOT_JAR%"=="" (
    if not exist "%SWINGPILOT_JAR%" (
        echo [swingpilot] jar not found: "%SWINGPILOT_JAR%" 1>&2
        exit /b 1
    )
    call :run_jar
    exit /b %errorlevel%
)

rem The launcher downloads the pinned release into the per-user cache and verifies its checksum.
call "%~dp0swingpilot-mcp.cmd"
exit /b %errorlevel%

:run_jar
if "%SWINGPILOT_JAVA%"=="" set "SWINGPILOT_JAVA=java"
"%SWINGPILOT_JAVA%" -jar "%SWINGPILOT_JAR%"
exit /b %errorlevel%