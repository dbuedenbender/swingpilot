# Builds the MCPB bundle for Claude Desktop from mcpb\ and swingpilot.jar. Run mvnw.cmd package first.
#   scripts\build-mcpb.ps1 [-Version <version>] [-Jar <jar>] [-Out <file>]
# The version defaults to the one in pom.xml, the output to dist\swingpilot-<version>.mcpb.
# Prints the SHA-256 of the bundle on the last line. A bundle is a zip file; the jar tool of the JDK writes it,
# because Compress-Archive of Windows PowerShell 5.1 stores backslashes in the entry names.
param(
    [string]$Version = "",
    [string]$Jar = "swingpilot-mcp\target\swingpilot.jar",
    [string]$Out = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
    if (-not $Version) {
        [xml]$pom = Get-Content -Raw pom.xml
        $Version = $pom.project.version
    }
    if ($Version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$') {
        throw "'$Version' is not a version like 1.1.1"
    }
    if (-not $Out) {
        $Out = "dist\swingpilot-$Version.mcpb"
    }
    if (-not (Test-Path $Jar)) {
        throw "Missing $Jar; run mvnw.cmd -DskipTests package first."
    }
    $jarTool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\jar.exe" } else { "jar" }

    $work = Join-Path ([IO.Path]::GetTempPath()) ("swingpilot-mcpb-" + [Guid]::NewGuid())
    New-Item -ItemType Directory -Force (Join-Path $work "server") | Out-Null
    try {
        $manifest = [IO.File]::ReadAllText((Join-Path $root "mcpb\manifest.json"))
        $placeholder = '(?m)^  "version": "0\.0\.0"'
        if ($manifest -notmatch $placeholder) {
            throw "No version placeholder in mcpb\manifest.json."
        }
        $manifest = $manifest -replace $placeholder, ('  "version": "' + $Version + '"')
        [IO.File]::WriteAllText((Join-Path $work "manifest.json"), $manifest, (New-Object System.Text.UTF8Encoding($false)))
        Copy-Item mcpb\server\index.js (Join-Path $work "server\index.js")
        Copy-Item $Jar (Join-Path $work "swingpilot.jar")
        Copy-Item LICENSE, NOTICE $work

        $outDir = Split-Path -Parent $Out
        if ($outDir) {
            New-Item -ItemType Directory -Force $outDir | Out-Null
        }
        if (Test-Path $Out) {
            Remove-Item -Force $Out
        }
        & $jarTool --create --no-manifest --file $Out -C $work manifest.json -C $work server/index.js `
            -C $work swingpilot.jar -C $work LICENSE -C $work NOTICE
        if ($LASTEXITCODE -ne 0) {
            throw "jar failed with exit code $LASTEXITCODE"
        }
        Write-Host "MCPB bundle: $Out"
        (Get-FileHash $Out -Algorithm SHA256).Hash.ToLowerInvariant()
    } finally {
        Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
    }
} finally {
    Pop-Location
}
