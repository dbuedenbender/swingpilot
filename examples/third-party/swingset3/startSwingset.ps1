# Starts build\swingset3.jar with the SwingPilot agent, read-only by default. Further arguments go to SwingSet3.
#   -Java      java.exe of any Java 7+ runtime (default: JAVA, else java on the PATH)
#   -Agent     swingpilot-agent.jar (default: SWINGPILOT_AGENT, else the jar of a source build of this repository)
#   -Port      endpoint port (default: SWINGPILOT_PORT, else 8767, apart from the demo on 8766)
#   -ReadOnly  true or false (default: SWINGPILOT_READONLY, else true)
param(
    [string]$Java,
    [string]$Agent,
    [int]$Port,
    [string]$ReadOnly,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$AppArgs
)

# "Run with PowerShell" from Explorer opens a console of its own that closes when the script ends. When this is
# the only process on the console, keep it open after a failure so that the message stays readable.
Add-Type -Namespace SwingSet3 -Name Console -MemberDefinition @'
[DllImport("kernel32.dll")] public static extern uint GetConsoleProcessList(uint[] list, uint count);
'@
$ownConsole = [SwingSet3.Console]::GetConsoleProcessList((New-Object UInt32[] 4), 4) -eq 1 -and
    -not [Console]::IsInputRedirected
function Exit-Script([int]$code, [string]$message) {
    if ($message) { Write-Host $message -ForegroundColor Red }
    if ($ownConsole -and $code -ne 0) { Read-Host "Press Enter to close" | Out-Null }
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
if (-not $Agent) {
    $Agent = Get-Setting "SWINGPILOT_AGENT" (Join-Path $PSScriptRoot "..\..\..\swingpilot-agent\target\swingpilot-agent.jar")
}
if (-not $Port) { $Port = [int](Get-Setting "SWINGPILOT_PORT" "8767") }
if (-not $ReadOnly) { $ReadOnly = Get-Setting "SWINGPILOT_READONLY" "true" }

$appJar = Join-Path $PSScriptRoot "build\swingset3.jar"
if (-not (Test-Path $appJar)) {
    Exit-Script 1 "Missing $appJar; run buildSwingset.ps1 first."
}
if (-not (Test-Path $Agent)) {
    Exit-Script 1 "Missing $Agent; pass -Agent or set SWINGPILOT_AGENT to swingpilot-agent.jar."
}

try {
    & $Java "-javaagent:$Agent=port=$Port,token=auto" "-Dswingpilot.readonly=$ReadOnly" -jar $appJar @AppArgs
} catch {
    Exit-Script 1 "Cannot start ${Java}: $_"
}
if ($LASTEXITCODE -ne 0) {
    Exit-Script $LASTEXITCODE "SwingSet3 ended with exit code $LASTEXITCODE."
}
