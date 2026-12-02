# Starts build\swingset3.jar with the SwingPilot agent (actions enabled), replays every plan in plans\, prints a
# summary and stops the application again. Exit code 0 when all plans pass, 1 when a plan fails, 2 on setup errors.
#   -Java            java.exe that runs SwingSet3, any Java 7+ (default: JAVA, else java on the PATH)
#   -ReplayJava      java.exe 11+ for the replay (default: SWINGPILOT_JAVA, else JAVA_HOME\bin\java.exe, else java)
#   -Agent           swingpilot-agent.jar (default: SWINGPILOT_AGENT, else the jar of a source build)
#   -SwingPilotJar   swingpilot.jar, the MCP server with the replay CLI (default: SWINGPILOT_JAR, else source build)
#   -Port            endpoint port (default: SWINGPILOT_PORT, else 8767)
#   -Password        value for ${password} in the plans (default: TEST_PASSWORD, else secret)
param(
    [string]$Java,
    [string]$ReplayJava,
    [string]$Agent,
    [string]$SwingPilotJar,
    [int]$Port,
    [string]$Password
)

# "Run with PowerShell" from Explorer opens a console of its own that closes when the script ends. When this is
# the only process on the console, keep it open so that the summary stays readable.
Add-Type -Namespace SwingSet3 -Name Console -MemberDefinition @'
[DllImport("kernel32.dll")] public static extern uint GetConsoleProcessList(uint[] list, uint count);
'@
$ownConsole = [SwingSet3.Console]::GetConsoleProcessList((New-Object UInt32[] 4), 4) -eq 1 -and
    -not [Console]::IsInputRedirected
function Exit-Script([int]$code, [string]$message) {
    if ($message) { Write-Host $message -ForegroundColor Red }
    if ($ownConsole) { Read-Host "Press Enter to close" | Out-Null }
    exit $code
}

# Explorer keeps the environment it started with, so variables set later only show up in the registry.
# Windows PowerShell 5.1 may have no $PSScriptRoot yet in the parameter defaults, so defaults are resolved here.
function Get-Setting([string]$name, [string]$default) {
    foreach ($scope in @("Process", "User", "Machine")) {
        $value = [Environment]::GetEnvironmentVariable($name, $scope)
        if ($value) { return $value }
    }
    $default
}
if (-not $Java) { $Java = Get-Setting "JAVA" "java" }
if (-not $ReplayJava) {
    $javaHome = Get-Setting "JAVA_HOME" ""
    $ReplayJava = Get-Setting "SWINGPILOT_JAVA" $(if ($javaHome) { Join-Path $javaHome "bin\java.exe" } else { "java" })
}
if (-not $Agent) {
    $Agent = Get-Setting "SWINGPILOT_AGENT" (Join-Path $PSScriptRoot "..\..\..\swingpilot-agent\target\swingpilot-agent.jar")
}
if (-not $SwingPilotJar) {
    $SwingPilotJar = Get-Setting "SWINGPILOT_JAR" (Join-Path $PSScriptRoot "..\..\..\swingpilot-mcp\target\swingpilot.jar")
}
if (-not $Port) { $Port = [int](Get-Setting "SWINGPILOT_PORT" "8767") }
if (-not $Password) { $Password = Get-Setting "TEST_PASSWORD" "secret" }

$appJar = Join-Path $PSScriptRoot "build\swingset3.jar"
$plans = Get-ChildItem (Join-Path $PSScriptRoot "plans") -Filter *.json | Sort-Object Name
$tokenFile = Join-Path $env:LOCALAPPDATA "SwingPilot\ports\$Port.token"

function Get-ListenerPid {
    $conn = Get-NetTCPConnection -LocalAddress 127.0.0.1 -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($conn) { $conn.OwningProcess }
}

foreach ($file in @($appJar, $Agent, $SwingPilotJar)) {
    if (-not (Test-Path $file)) {
        Exit-Script 2 "Missing $file"
    }
}
# The replay needs Java 11+; a dry run fails fast with an older java instead of failing every plan later.
try {
    & $ReplayJava -jar $SwingPilotJar --replay $plans[0].FullName --dry-run > $null 2> $null
    $dryRun = $LASTEXITCODE
} catch {
    $dryRun = 1
}
if ($dryRun -ne 0) {
    Exit-Script 2 "$ReplayJava cannot run $SwingPilotJar. Pass -ReplayJava or set JAVA_HOME to a Java 11+ runtime."
}
$busy = Get-ListenerPid
if ($busy) {
    Exit-Script 2 "Port $Port is already in use by process $busy; stop it first."
}

Write-Host "Starting SwingSet3 on port $Port ..."
try {
    $app = Start-Process -FilePath $Java -WindowStyle Minimized -PassThru -ArgumentList @(
        "`"-javaagent:$Agent=port=$Port,token=auto`"", "-Dswingpilot.readonly=false", "-jar", "`"$appJar`"")
} catch {
    Exit-Script 2 "Cannot start ${Java}: $_"
}

$rc = 2
try {
    # Wait up to 90 s until the endpoint reports the main window.
    $up = $false
    for ($waited = 1; $waited -le 90 -and -not $app.HasExited; $waited++) {
        Start-Sleep -Seconds 1
        if (-not (Test-Path $tokenFile)) { continue }
        $token = (Get-Content $tokenFile -TotalCount 1).Trim()
        try {
            $health = Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 -Headers @{ "X-SwingPilot-Token" = $token } `
                -Uri "http://127.0.0.1:$Port/health"
            if ($health.Content -match "SwingSet3") { $up = $true; break }
        } catch { }
    }
    if (-not $up) {
        throw "SwingSet3 did not come up within 90 s."
    }
    Write-Host "SwingSet3 is up after $waited s."

    $failed = @()
    foreach ($plan in $plans) {
        Write-Host ""
        Write-Host "=== $($plan.BaseName)"
        & $ReplayJava -jar $SwingPilotJar --replay $plan.FullName --port $Port --var "password=$Password"
        if ($LASTEXITCODE -ne 0) { $failed += $plan.BaseName }
    }
    Write-Host ""
    Write-Host "Plans passed: $($plans.Count - $failed.Count), failed: $($failed.Count)"
    if ($failed.Count -gt 0) {
        Write-Host "Failed: $($failed -join ' ')" -ForegroundColor Red
        $rc = 1
    } else {
        $rc = 0
    }
} catch {
    Write-Host $_ -ForegroundColor Red
} finally {
    if (-not $app.HasExited) { Stop-Process -Id $app.Id -Force }
}
Exit-Script $rc
