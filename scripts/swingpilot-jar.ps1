# Shared by the installers: downloads the SwingPilot jar from its GitHub release into the cache and verifies it.

# SHA-256 of the published default version, so the jar is checked against a value from this repository and not
# only against a file from the same server. Keep in sync with swingpilot-mcp.cmd and swingpilot-mcp.sh.
# 0.1.0 is not published yet; the zero hash makes the launcher refuse it until pin-release sets the real one.
$SwingPilotDefaultVersion = "0.1.0"
$SwingPilotDefaultSha256 = "679919ed395e0696963e11491b502c61e2098c5163e8baffbae2ab98d17f8b79"

# Returns the path of the cached jar. Another version is checked against $Sha256 or, without it, against the
# .sha256 file attached to the GitHub release next to the jar.
# Path of a local jar (-Jar) or the downloaded one, and the java that will run it (must be 11 or newer).
function Resolve-SwingPilotJar([string]$Jar, [string]$Version, [string]$Sha256) {
    if ($Jar) {
        return (Resolve-Path $Jar).Path
    }
    return Get-SwingPilotJar -Version $Version -Sha256 $Sha256
}

function Assert-Java11([string]$Java) {
    $out = & cmd /c "`"$Java`" -version 2>&1"
    $line = ($out | Select-Object -First 1)
    if ($LASTEXITCODE -ne 0 -or $line -notmatch 'version "(\d+)(\.(\d+))?') {
        throw "cannot run '$Java'; pass -Java C:\path\to\jdk-11\bin\java.exe"
    }
    $major = [int]$Matches[1]
    if ($major -eq 1) { $major = [int]$Matches[3] }
    if ($major -lt 11) {
        throw "'$Java' is Java $major; the SwingPilot MCP server needs Java 11 or newer. Pass -Java C:\path\to\jdk-11\bin\java.exe"
    }
}

function Get-SwingPilotJar {
    param(
        [string]$Version = $SwingPilotDefaultVersion,
        [string]$Sha256 = ""
    )
    $cacheDir = Join-Path $env:LOCALAPPDATA "SwingPilot"
    $jar = Join-Path $cacheDir "swingpilot-$Version.jar"
    if (Test-Path $jar) {
        return $jar
    }
    $url = "https://github.com/dbuedenbender/swingpilot/releases/download/v$Version/swingpilot.jar"
    $part = "$jar.part"
    New-Item -ItemType Directory -Force $cacheDir | Out-Null
    Write-Host "[swingpilot] downloading $url"
    try {
        Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing
        $expected = $Sha256
        if (-not $expected -and $Version -eq $SwingPilotDefaultVersion) {
            $expected = $SwingPilotDefaultSha256
        }
        if (-not $expected) {
            Invoke-WebRequest -Uri "$url.sha256" -OutFile "$part.sha256" -UseBasicParsing
            $expected = (Get-Content -Raw "$part.sha256").Trim().Substring(0, 64)
        }
        if ((Get-FileHash -Algorithm SHA256 $part).Hash -ne $expected) {
            throw "checksum mismatch for $url"
        }
        Move-Item -Force $part $jar
    } finally {
        Remove-Item -Force -ErrorAction SilentlyContinue $part, "$part.sha256"
    }
    return $jar
}
