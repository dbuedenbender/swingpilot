param(
    [string]$Version = "",
    [string]$Sha256 = "",
    [string]$Url = "http://127.0.0.1:8766",
    [string]$Jar = "",
    [string]$Java = "java",
    [string]$Token = "",
    [string]$ConfigPath = "$env:APPDATA\Claude\claude_desktop_config.json"
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "swingpilot-jar.ps1")
if (-not $Version) {
    $Version = $SwingPilotDefaultVersion
}
Assert-Java11 $Java
$jar = Resolve-SwingPilotJar -Jar $Jar -Version $Version -Sha256 $Sha256

$configDir = Split-Path -Parent $ConfigPath
if ($configDir) {
    New-Item -ItemType Directory -Force $configDir | Out-Null
}

if (Test-Path $ConfigPath) {
    $config = Get-Content -Raw $ConfigPath | ConvertFrom-Json
    Copy-Item $ConfigPath "$ConfigPath.bak" -Force
} else {
    $config = [pscustomobject]@{}
}

if (-not $config.PSObject.Properties["mcpServers"]) {
    $config | Add-Member -NotePropertyName "mcpServers" -NotePropertyValue ([pscustomobject]@{})
}

$envMap = [ordered]@{ SWINGPILOT_URL = $Url }
if ($Token) {
    $envMap["SWINGPILOT_TOKEN"] = $Token
}

$entry = [pscustomobject]@{
    command = $Java
    args = @("-jar", $jar)
    env = [pscustomobject]$envMap
}

if ($config.mcpServers.PSObject.Properties["swingpilot"]) {
    $config.mcpServers.swingpilot = $entry
} else {
    $config.mcpServers | Add-Member -NotePropertyName "swingpilot" -NotePropertyValue $entry
}

$json = $config | ConvertTo-Json -Depth 10
[IO.File]::WriteAllText($ConfigPath, $json, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[swingpilot] jar: $jar"
Write-Host "[swingpilot] config: $ConfigPath"
Write-Host "[swingpilot] restart Claude Desktop completely, then call swing_health"
