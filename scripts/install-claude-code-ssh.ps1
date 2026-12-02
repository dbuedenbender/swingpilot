param(
    [Parameter(Mandatory = $true)][string]$SshHost,
    [string]$RemoteWrapper = "/opt/swingpilot/scripts/swingpilot-mcp-ssh.sh",
    [string]$Ssh = "ssh",
    [string[]]$SshOptions = @("-T", "-o", "BatchMode=yes"),
    [string]$Name = "swingpilot"
)

$ErrorActionPreference = "Stop"

if (-not (Get-Command claude -ErrorAction SilentlyContinue)) {
    throw "Claude Code CLI ('claude') is not installed or not on PATH."
}
if (-not (Get-Command $Ssh -ErrorAction SilentlyContinue)) {
    throw "SSH client '$Ssh' was not found. Pass -Ssh with the full path to ssh.exe if needed."
}

# Remove an existing entry first, so a second run does not fail with "already exists".
$remove = @("mcp", "remove", "--scope", "user", $Name)
# Windows PowerShell 5.1 turns native stderr into an error record, which "Stop" would make fatal when no entry
# exists yet.
$previous = $ErrorActionPreference
$ErrorActionPreference = "Continue"
try {
    & claude @remove 2>$null | Out-Null
} finally {
    $ErrorActionPreference = $previous
}

$add = @("mcp", "add", "--scope", "user", $Name, "--", $Ssh)
if ($SshOptions) {
    $add += @($SshOptions)
}
$add += @($SshHost)
if ($RemoteWrapper) {
    $add += $RemoteWrapper
}

& claude @add
if ($LASTEXITCODE -ne 0) {
    throw "claude mcp add failed with exit code $LASTEXITCODE"
}

Write-Host "[swingpilot] registered '$Name' over SSH to $SshHost"
Write-Host "[swingpilot] remote command: $RemoteWrapper"
Write-Host "[swingpilot] run 'claude mcp list' to verify; call swing_health from the agent"
Write-Host "[swingpilot] see docs/remote-access.md for token, SSH key and working-directory details"