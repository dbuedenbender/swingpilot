# Points the launchers at a published version and pins its SHA-256 in swingpilot-mcp.cmd, swingpilot-mcp.sh and
# swingpilot-jar.ps1. Run it after the GitHub release is published (not a draft): the hash comes from the
# release, and pinning before the jar is downloadable would make every launcher reject the new version.
param(
    [Parameter(Mandatory = $true)][string]$Version,
    [string]$Sha256 = ""
)

$ErrorActionPreference = "Stop"

# Replace expects a literal replacement; the match is passed to a script block so '$' in the PS1 file stays as is.
function Update-File([string]$Name, [string]$Pattern, [string]$Replacement) {
    $path = Join-Path $PSScriptRoot $Name
    $text = [System.IO.File]::ReadAllText($path)
    if ([regex]::Matches($text, $Pattern).Count -eq 0) {
        throw "no line matching '$Pattern' in $Name"
    }
    $updated = [regex]::Replace($text, $Pattern, { param($match) $Replacement })
    if ($updated -ne $text) {
        [System.IO.File]::WriteAllText($path, $updated, (New-Object System.Text.UTF8Encoding($false)))
    }
}

try {
    if ($Version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') {
        throw "'$Version' is not a version like 1.1.1"
    }

    if (-not $Sha256) {
        $url = "https://github.com/dbuedenbender/swingpilot/releases/download/v$Version/swingpilot.jar.sha256"
        try {
            $text = (Invoke-WebRequest -Uri $url -UseBasicParsing).Content
        } catch {
            throw "could not download $url. Is v$Version published as a GitHub release (not a draft)? Pass -Sha256 to skip the download."
        }
        if ($text -is [byte[]]) {
            $text = [System.Text.Encoding]::UTF8.GetString($text)
        }
        $Sha256 = ($text.Trim().Substring(0, 64))
    }
    $Sha256 = $Sha256.ToLowerInvariant()
    if ($Sha256 -notmatch '^[0-9a-f]{64}$') {
        throw "'$Sha256' is not a SHA-256. Is v$Version published as a GitHub release?"
    }

    Update-File "swingpilot-mcp.cmd" '(?m)^set "DEFAULT_VERSION=[^"]*"' "set `"DEFAULT_VERSION=$Version`""
    Update-File "swingpilot-mcp.cmd" '(?m)^set "DEFAULT_SHA256=[^"]*"' "set `"DEFAULT_SHA256=$Sha256`""
    Update-File "swingpilot-mcp.sh" '(?m)^DEFAULT_VERSION="[^"]*"' "DEFAULT_VERSION=`"$Version`""
    Update-File "swingpilot-mcp.sh" '(?m)^DEFAULT_SHA256="[^"]*"' "DEFAULT_SHA256=`"$Sha256`""
    Update-File "swingpilot-jar.ps1" '(?m)^\$SwingPilotDefaultVersion = "[^"]*"' "`$SwingPilotDefaultVersion = `"$Version`""
    Update-File "swingpilot-jar.ps1" '(?m)^\$SwingPilotDefaultSha256 = "[^"]*"' "`$SwingPilotDefaultSha256 = `"$Sha256`""
} catch {
    [Console]::Error.WriteLine("[swingpilot] " + $_.Exception.Message)
    exit 1
}

Write-Host "[swingpilot] launchers now pin $Version ($Sha256)"
Write-Host "[swingpilot] LauncherScriptsTest checks that the three scripts agree; commit the change."
