@echo off
setlocal
rem SHA-256 of the published default version, so the jar is checked against a value from this repository and not
rem only against a file from the same server. Another SWINGPILOT_VERSION is checked against SWINGPILOT_SHA256 or, without
rem it, against the .sha256 file attached to the GitHub release next to the jar.
rem 0.1.0 is not published yet; the zero hash makes the launcher refuse it until pin-release sets the real one.
set "DEFAULT_VERSION=0.1.0"
set "DEFAULT_SHA256=679919ed395e0696963e11491b502c61e2098c5163e8baffbae2ab98d17f8b79"

if "%SWINGPILOT_VERSION%"=="" set "SWINGPILOT_VERSION=%DEFAULT_VERSION%"
set "CACHE_DIR=%LOCALAPPDATA%\SwingPilot"
set "JAR=%CACHE_DIR%\swingpilot-%SWINGPILOT_VERSION%.jar"
set "SWP_URL=https://github.com/dbuedenbender/swingpilot/releases/download/v%SWINGPILOT_VERSION%/swingpilot.jar"
set "SWP_PART=%JAR%.part"
set "SWP_EXPECTED=%SWINGPILOT_SHA256%"
if "%SWP_EXPECTED%"=="" if "%SWINGPILOT_VERSION%"=="%DEFAULT_VERSION%" set "SWP_EXPECTED=%DEFAULT_SHA256%"

if not exist "%CACHE_DIR%" mkdir "%CACHE_DIR%"
if not exist "%JAR%" (
    echo [swingpilot] downloading %SWP_URL% 1>&2
    rem PowerShell instead of curl.exe: curl's schannel fails where the certificate revocation server is unreachable.
    rem Everything goes to stderr, because stdout belongs to the MCP protocol.
    powershell.exe -NoProfile -NonInteractive -Command "$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'; try { Invoke-WebRequest -UseBasicParsing -Uri $env:SWP_URL -OutFile $env:SWP_PART; $want = $env:SWP_EXPECTED; if (-not $want) { Invoke-WebRequest -UseBasicParsing -Uri ($env:SWP_URL + '.sha256') -OutFile ($env:SWP_PART + '.sha256'); $want = (Get-Content -Raw ($env:SWP_PART + '.sha256')).Trim().Substring(0, 64); Remove-Item ($env:SWP_PART + '.sha256') }; if ((Get-FileHash -Algorithm SHA256 $env:SWP_PART).Hash -ne $want) { throw ('checksum mismatch for ' + $env:SWP_URL) }; Move-Item -Force $env:SWP_PART $env:JAR } catch { [Console]::Error.WriteLine('[swingpilot] download failed: ' + $_.Exception.Message); Remove-Item -Force -ErrorAction SilentlyContinue $env:SWP_PART, ($env:SWP_PART + '.sha256'); exit 1 }" 1>&2
    if errorlevel 1 exit /b 1
)

java -jar "%JAR%"
