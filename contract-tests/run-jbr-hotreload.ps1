# Runs the structural hot reload contract test against the demo on JetBrains Runtime started with
# -XX:+AllowEnhancedClassRedefinition. Builds the jars unless -SkipBuild is set.
#
#   $env:JAVA_HOME = 'C:\path\to\jdk-11'
#   contract-tests\run-jbr-hotreload.ps1 -JbrHome 'C:\path\to\jbr-21'
param(
    [string]$JbrHome = $env:JBR_HOME,
    [int]$Port = 18771,
    [switch]$SkipBuild
)

$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
if (-not $JbrHome) {
    throw "Pass -JbrHome or set JBR_HOME to a JetBrains Runtime 21 (the target JVM of the agent)."
}
if (-not $env:JAVA_HOME) {
    throw "Set JAVA_HOME to JDK 11 (it builds the project and runs the tests)."
}
$jbr = Join-Path $JbrHome "bin\java.exe"
$mvnw = Join-Path $root "mvnw.cmd"
$agent = Join-Path $root "swingpilot-agent\target\swingpilot-agent.jar"
$demo = Join-Path $root "examples\swing-demo\target\swing-demo.jar"

& $jbr -XX:+AllowEnhancedClassRedefinition -version
if (-not $SkipBuild) {
    & $mvnw -B -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
}

$tokenDir = Join-Path ([IO.Path]::GetTempPath()) ("swingpilot-jbr-" + [Guid]::NewGuid().ToString("N"))
$hotReload = Join-Path $tokenDir "classes-jbr"
New-Item -ItemType Directory -Force $hotReload | Out-Null
$demoProcess = $null
$failed = $false
try {
    $demoProcess = Start-Process -FilePath $jbr -WorkingDirectory $root -PassThru -ArgumentList @(
        "-XX:+AllowEnhancedClassRedefinition",
        "-javaagent:`"$agent`"=port=$Port,token=none,hotreload=true,hotreloadFolders=`"$hotReload`"",
        "-jar", "`"$demo`"")
    $deadline = (Get-Date).AddSeconds(30)
    while ($true) {
        try {
            Invoke-WebRequest -UseBasicParsing "http://127.0.0.1:$Port/health" | Out-Null
            break
        } catch {
            if ($_.Exception.Response) { break }
            if ((Get-Date) -gt $deadline) { throw "the demo on JetBrains Runtime (port $Port) did not start" }
            Start-Sleep -Milliseconds 300
        }
    }
    & $mvnw -B -pl contract-tests -am verify "-Dtest=HotReloadContractTest" `
        "-Dsurefire.failIfNoSpecifiedTests=false" "-Djacoco.skip=true" "-Dcontract.skip=false" `
        "-Dcontract.hotReloadUrlJbr=http://127.0.0.1:$Port" "-Dcontract.hotReloadFolderJbr=$hotReload"
    if ($LASTEXITCODE -ne 0) { $failed = $true }
} finally {
    if ($demoProcess) { Stop-Process -Id $demoProcess.Id -Force -ErrorAction SilentlyContinue }
    Remove-Item -Recurse -Force $tokenDir -ErrorAction SilentlyContinue
}
if ($failed) {
    Write-Error "JetBrains Runtime structural hot reload tests failed"
    exit 1
}
Write-Host "JetBrains Runtime structural hot reload tests passed"
