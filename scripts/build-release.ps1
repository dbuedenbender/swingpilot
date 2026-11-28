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
foreach ($file in @("LICENSE", "NOTICE", "README.md", "CHANGELOG.md")) {
    Copy-Item (Join-Path $root $file) $out
}
Copy-Item (Join-Path $root "docs") $out -Recurse
Copy-Item (Join-Path $root "examples\plans") $out -Recurse
Copy-Item (Join-Path $root "scripts") $out -Recurse

$bom = Join-Path $root "target\bom.json"
if (Test-Path $bom) {
    Copy-Item $bom (Join-Path $out "swingpilot-sbom.json")
}

$hashes = Get-ChildItem $out -File | Where-Object { $_.Name -ne "SHA256SUMS" } | Sort-Object Name | ForEach-Object {
    $hash = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash *$($_.Name)"
}
Set-Content -Path (Join-Path $out "SHA256SUMS") -Value $hashes -Encoding ASCII
Get-ChildItem $out -Filter *.jar | ForEach-Object {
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
