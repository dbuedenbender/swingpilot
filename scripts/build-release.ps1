param(
    [string]$Version = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $Version) {
    $Version = (& (Join-Path $root "mvnw.cmd") -q -DforceStdout help:evaluate -Dexpression=project.version).Trim()
}
$out = Join-Path $root "dist\$Version"
if (Test-Path $out) {
    Remove-Item -Recurse -Force $out
}
New-Item -ItemType Directory -Force $out | Out-Null

$jars = @(
    "swingpilot-agent\target\swingpilot-agent.jar",
    "swingpilot-mcp\target\swingpilot.jar",
    "examples\swing-demo\target\swing-demo.jar"
)
foreach ($jar in $jars) {
    $source = Join-Path $root $jar
    if (-not (Test-Path $source)) {
        throw "Missing $source; run 'mvnw clean package' first."
    }
    Copy-Item $source $out
}
foreach ($file in @("LICENSE", "NOTICE", "README.md", "CHANGELOG.md", "SECURITY.md", "CONTRIBUTING.md", "SUPPORT.md",
        "CODE_OF_CONDUCT.md", "SKILL.md", "llms.txt")) {
    Copy-Item (Join-Path $root $file) $out
}
Copy-Item (Join-Path $root "docs") $out -Recurse
Copy-Item (Join-Path $root "examples\plans") $out -Recurse
Copy-Item (Join-Path $root "scripts") $out -Recurse
& (Join-Path $PSScriptRoot "build-mcpb.ps1") -Version $Version -Jar (Join-Path $out "swingpilot.jar") `
    -Out (Join-Path $out "swingpilot-$Version.mcpb") | Out-Null

# Pin the copied launchers and docs to this package's version and jar hash, so the zip is usable as-is.
$jarHash = (Get-FileHash (Join-Path $out "swingpilot.jar") -Algorithm SHA256).Hash.ToLowerInvariant()
$launcher = Join-Path $out "scripts\swingpilot-jar.ps1"
$text = [IO.File]::ReadAllText($launcher)
$text = [regex]::Replace($text, '(?m)^\$SwingPilotDefaultVersion = "[^"]*"', { param($m) '$SwingPilotDefaultVersion = "' + $Version + '"' })
$text = [regex]::Replace($text, '(?m)^\$SwingPilotDefaultSha256 = "[^"]*"', { param($m) '$SwingPilotDefaultSha256 = "' + $jarHash + '"' })
[IO.File]::WriteAllText($launcher, $text, (New-Object System.Text.UTF8Encoding($false)))
$cmd = Join-Path $out "scripts\swingpilot-mcp.cmd"
$text = [IO.File]::ReadAllText($cmd)
$text = [regex]::Replace($text, '(?m)^set "DEFAULT_VERSION=.*"', { param($m) 'set "DEFAULT_VERSION=' + $Version + '"' })
$text = [regex]::Replace($text, '(?m)^set "DEFAULT_SHA256=.*"', { param($m) 'set "DEFAULT_SHA256=' + $jarHash + '"' })
[IO.File]::WriteAllText($cmd, $text, (New-Object System.Text.UTF8Encoding($false)))
$sh = Join-Path $out "scripts\swingpilot-mcp.sh"
$text = [IO.File]::ReadAllText($sh)
$text = [regex]::Replace($text, '(?m)^DEFAULT_VERSION=.*', { param($m) 'DEFAULT_VERSION="' + $Version + '"' })
$text = [regex]::Replace($text, '(?m)^DEFAULT_SHA256=.*', { param($m) 'DEFAULT_SHA256="' + $jarHash + '"' })
[IO.File]::WriteAllText($sh, $text, (New-Object System.Text.UTF8Encoding($false)))
# the same replacements as in pin-release.ps1
foreach ($doc in @("README.md", "SKILL.md", "llms.txt", "docs\configuration.md", "docs\tools.md", "docs\use-with-claude.md",
        "docs\use-with-other-clients.md")) {
    $path = Join-Path $out $doc
    $text = [IO.File]::ReadAllText($path)
    $text = [regex]::Replace($text, 'download version [0-9][0-9.]*[0-9]', "download version $Version")
    if ($doc -eq "docs\use-with-other-clients.md") {
        $text = [regex]::Replace($text, 'releases/download/v[0-9][0-9.]*[0-9]/', "releases/download/v$Version/")
        $text = [regex]::Replace($text, 'swingpilot-[0-9][0-9.]*[0-9]\.jar', "swingpilot-$Version.jar")
        $text = [regex]::Replace($text, 'SHA-256 of this file is `[0-9a-f]*`', "SHA-256 of this file is ``$jarHash``")
    }
    [IO.File]::WriteAllText($path, $text, (New-Object System.Text.UTF8Encoding($false)))
}

$bom = Join-Path $root "target\bom.json"
if (Test-Path $bom) {
    Copy-Item $bom (Join-Path $out "swingpilot-sbom.json")
}

$hashes = Get-ChildItem $out -File | Where-Object { $_.Name -ne "SHA256SUMS" } | Sort-Object Name | ForEach-Object {
    $hash = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash *$($_.Name)"
}
Set-Content -Path (Join-Path $out "SHA256SUMS") -Value $hashes -Encoding ASCII
Get-ChildItem $out -File | Where-Object { $_.Extension -in ".jar", ".mcpb" } | ForEach-Object {
    $hash = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -Path "$($_.FullName).sha256" -Value $hash -Encoding ASCII
}

$zip = Join-Path $root "dist\swingpilot-$Version.zip"
if (Test-Path $zip) {
    Remove-Item -Force $zip
}
Compress-Archive -Path (Join-Path $out "*") -DestinationPath $zip
Write-Host "Release package: $zip"
Write-Host "Directory:       $out"
