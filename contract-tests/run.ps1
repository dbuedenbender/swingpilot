# Runs the contract tests on Windows: builds the jars, starts the demo twice on a Java 7 runtime with the agent
# (one instance with token=auto and a deny list, one read-only with token=none), runs the contract tests from JDK 11 against
# them, replays examples/plans and stops the demos again. Needs a desktop session (the demos open windows).
#
#   $env:JAVA_HOME = 'C:\path\to\jdk-11'
#   contract-tests\run.ps1 -Java7Home 'C:\path\to\jdk1.7'
param(
    [string]$Java7Home = $env:JAVA7_HOME,
    [int]$Port = 18766,
    [int]$ReadOnlyPort = 18767,
    [switch]$SkipBuild
)

# Not "Stop": Windows PowerShell turns stderr lines of java and Maven into errors when the output is redirected;
# failures are detected through $LASTEXITCODE instead.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
if (-not $Java7Home) {
    throw "Pass -Java7Home or set JAVA7_HOME to a Java 7 runtime (the target JVM of the agent)."
}
if (-not $env:JAVA_HOME) {
    throw "Set JAVA_HOME to JDK 11 (it builds the project and runs the tests)."
}
$java7 = Join-Path $Java7Home "bin\java.exe"
$java11 = Join-Path $env:JAVA_HOME "bin\java.exe"
$mvnw = Join-Path $root "mvnw.cmd"
$agent = Join-Path $root "swingpilot-agent\target\swingpilot-agent.jar"
$demo = Join-Path $root "examples\swing-demo\target\swing-demo.jar"
$mcp = Join-Path $root "swingpilot-mcp\target\swingpilot.jar"

& $java7 -version
if (-not $SkipBuild) {
    & $mvnw -B -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
}

$tokenDir = Join-Path ([IO.Path]::GetTempPath()) ("swingpilot-contract-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force $tokenDir | Out-Null
$demos = @()
$failed = $false
try {
    $demos += Start-Process -FilePath $java7 -PassThru -ArgumentList @(
        "-Dswingpilot.tokenDir=`"$tokenDir`"", "-Dswingpilot.deny=text=Exit,postButton,shieldButton,glassButton,layerButton,deniedDragSource,deniedDragTarget",
        "-javaagent:`"$agent`"=port=$Port,token=auto", "-jar", "`"$demo`"")
    $demos += Start-Process -FilePath $java7 -PassThru -ArgumentList @(
        "-javaagent:`"$agent`"=port=$ReadOnlyPort,token=none,readonly=true", "-jar", "`"$demo`"")

    # up means: the endpoint answers at all (the main one with 401 until a token is sent)
    foreach ($p in @($Port, $ReadOnlyPort)) {
        $deadline = (Get-Date).AddSeconds(30)
        while ($true) {
            try {
                Invoke-WebRequest -UseBasicParsing "http://127.0.0.1:$p/health" | Out-Null
                break
            } catch {
                if ($_.Exception.Response) { break }
                if ((Get-Date) -gt $deadline) { throw "the demo on port $p did not start" }
                Start-Sleep -Milliseconds 300
            }
        }
    }

    & $mvnw -B -pl contract-tests -am verify "-Dtest=*ContractTest" "-Dsurefire.failIfNoSpecifiedTests=false" `
        "-Dcontract.skip=false" `
        "-Dcontract.url=http://127.0.0.1:$Port" "-Dcontract.readonlyUrl=http://127.0.0.1:$ReadOnlyPort" `
        "-Dcontract.tokenDir=$tokenDir"
    if ($LASTEXITCODE -ne 0) { $failed = $true }

    $env:SWINGPILOT_TOKEN_DIR = $tokenDir
    foreach ($plan in @("demo-save.json", "demo-orders.json")) {
        & $java11 -jar $mcp --replay (Join-Path $root "examples\plans\$plan") --port $Port --delay 0 --var password=contract
        if ($LASTEXITCODE -ne 0) { $failed = $true }
    }
} finally {
    Remove-Item Env:SWINGPILOT_TOKEN_DIR -ErrorAction SilentlyContinue
    foreach ($d in $demos) {
        Stop-Process -Id $d.Id -Force -ErrorAction SilentlyContinue
    }
    Remove-Item -Recurse -Force $tokenDir -ErrorAction SilentlyContinue
}
if ($failed) {
    Write-Error "contract tests or plan replays failed"
    exit 1
}
Write-Host "contract tests and plan replays passed"
