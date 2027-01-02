# Runs the contract tests on Windows: builds the jars, starts the demo twice on a Java 7 runtime with the agent
# (one instance with token=auto and a deny list, one read-only with token=none), runs the contract tests from JDK 11 against
# them, replays examples/plans and stops the demos again. Needs a desktop session (the demos open windows).
# With -Java8Home/-Java21Home (or JAVA8_HOME/JAVA21_HOME) set, additional demos run on Java 8 and Java 21,
# test hot reload there too, and Java 21 replays examples/plans/demo-drag.json.
#
#   $env:JAVA_HOME = 'C:\path\to\jdk-11'
#   contract-tests\run.ps1 -Java7Home 'C:\path\to\jdk1.7'
param(
    [string]$Java7Home = $env:JAVA7_HOME,
    [string]$Java8Home = $env:JAVA8_HOME,
    [string]$Java21Home = $env:JAVA21_HOME,
    [int]$Port = 18766,
    [int]$ReadOnlyPort = 18767,
    [int]$Java8Port = 18770,
    [int]$Java21Port = 18769,
    [switch]$SkipBuild
)

# Not "Stop": Windows PowerShell turns stderr lines of java and Maven into errors when the output is redirected;
# failures are detected through $LASTEXITCODE instead.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
if (-not $Java7Home) {
    throw "Pass -Java7Home or set JAVA7_HOME to a Java 7 runtime (the target JVM of the agent)."
}
if (-not $env:JAVA_HOME) {
    throw "Set JAVA_HOME to JDK 11 (it builds the project and runs the tests)."
}
$java7 = Join-Path $Java7Home "bin\java.exe"
$java11 = Join-Path $env:JAVA_HOME "bin\java.exe"
$java8 = $null
if ($Java8Home) { $java8 = Join-Path $Java8Home "bin\java.exe" }
$java21 = $null
if ($Java21Home) { $java21 = Join-Path $Java21Home "bin\java.exe" }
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
$hotReload7 = Join-Path $tokenDir "classes7"
$hotReload8 = Join-Path $tokenDir "classes8"
$hotReload21 = Join-Path $tokenDir "classes21"
New-Item -ItemType Directory -Force $hotReload7, $hotReload8, $hotReload21 | Out-Null
$demos = @()
$failed = $false
try {
    $demos += Start-Process -FilePath $java7 -WorkingDirectory $root -PassThru -ArgumentList @(
        "-Dswingpilot.tokenDir=`"$tokenDir`"", "-Dswingpilot.deny=text=Exit,postButton,shieldButton,glassButton,layerButton,deniedDragSource,deniedDragTarget",
        "-javaagent:`"$agent`"=port=$Port,token=auto,hotreload=true,hotreloadFolders=`"$hotReload7`"", "-jar", "`"$demo`"")
    $demos += Start-Process -FilePath $java7 -WorkingDirectory $root -PassThru -ArgumentList @(
        "-javaagent:`"$agent`"=port=$ReadOnlyPort,token=none,readonly=true", "-jar", "`"$demo`"")
    if ($java8) {
        $demos += Start-Process -FilePath $java8 -WorkingDirectory $root -PassThru -ArgumentList @(
            "-javaagent:`"$agent`"=port=$Java8Port,token=none,hotreload=true,hotreloadFolders=`"$hotReload8`"", "-jar", "`"$demo`"")
    }
    if ($java21) {
        $demos += Start-Process -FilePath $java21 -WorkingDirectory $root -PassThru -ArgumentList @(
            "-javaagent:`"$agent`"=port=$Java21Port,token=none,hotreload=true,hotreloadFolders=`"$hotReload21`"", "-jar", "`"$demo`"")
    }

    # up means: the endpoint answers at all (the main one with 401 until a token is sent)
    $healthPorts = @($Port, $ReadOnlyPort)
    if ($java8) { $healthPorts += $Java8Port }
    if ($java21) { $healthPorts += $Java21Port }
    foreach ($p in $healthPorts) {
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

    $hotReloadArgs = @(
        "-Dcontract.hotReloadUrl7=http://127.0.0.1:$Port", "-Dcontract.hotReloadFolder7=$hotReload7"
    )
    if ($java8) {
        $hotReloadArgs += "-Dcontract.hotReloadUrl8=http://127.0.0.1:$Java8Port", "-Dcontract.hotReloadFolder8=$hotReload8"
        $hotReloadArgs += "-Dcontract.java8Url=http://127.0.0.1:$Java8Port"
    }
    if ($java21) {
        $hotReloadArgs += "-Dcontract.hotReloadUrl21=http://127.0.0.1:$Java21Port", "-Dcontract.hotReloadFolder21=$hotReload21"
        $hotReloadArgs += "-Dcontract.java21Url=http://127.0.0.1:$Java21Port"
    }
    & $mvnw -B -pl contract-tests -am verify "-Dtest=*ContractTest" "-Dsurefire.failIfNoSpecifiedTests=false" `
        "-Dcontract.skip=false" `
        "-Dcontract.url=http://127.0.0.1:$Port" "-Dcontract.readonlyUrl=http://127.0.0.1:$ReadOnlyPort" `
        "-Dcontract.tokenDir=$tokenDir" @hotReloadArgs
    if ($LASTEXITCODE -ne 0) { $failed = $true }

    $env:SWINGPILOT_TOKEN_DIR = $tokenDir
    foreach ($plan in @("demo-save.json", "demo-orders.json")) {
        & $java11 -jar $mcp --replay (Join-Path $root "examples\plans\$plan") --port $Port --delay 0 --var password=contract
        if ($LASTEXITCODE -ne 0) { $failed = $true }
    }
    $reportDir = Join-Path $root "contract-tests\target\plans"
    New-Item -ItemType Directory -Force $reportDir | Out-Null
    $dragCases = @(@{ Port = $Port; Report = (Join-Path $reportDir "demo-drag-java7.xml") })
    if ($java21) {
        $dragCases += @{ Port = $Java21Port; Report = (Join-Path $reportDir "demo-drag-java21.xml") }
    }
    foreach ($case in $dragCases) {
        & $java11 -jar $mcp --replay (Join-Path $root "examples\plans\demo-drag.json") --port $case.Port `
            --delay 0 --var source=dropTargetSource --var target=dropTableTarget --var file=examples/plans/README.md `
            --report $case.Report
        if ($LASTEXITCODE -ne 0) { $failed = $true }
        if (-not (Test-Path $case.Report) -or -not (Select-String -Path $case.Report -Pattern 'name="step 3 swing_drag"' -Quiet)) {
            Write-Error "JUnit report does not list the drag as its own step: $($case.Report)"
            $failed = $true
        }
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
