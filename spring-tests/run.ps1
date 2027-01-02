# Runs one Spring compatibility combination (docs/compatibility.md) on Windows: downloads the Spring version,
# compiles the small demo with the target JDK and starts it with the agent twice (XML and annotation
# configuration). Each run checks context discovery, bean listing and opening a window and a panel through the
# endpoint. Needs a desktop session and a JDK 11-19 in JAVA_HOME for the Maven build and dependency download.
#
#   powershell -File spring-tests\run.ps1 -SpringVersion 6.2.19 -SpringProfile spring6 -JavaHome C:\jdk-17
param(
    [Parameter(Mandatory = $true)][string]$SpringVersion,
    [Parameter(Mandatory = $true)][ValidateSet("spring3", "spring4", "spring5", "spring6")][string]$SpringProfile,
    [Parameter(Mandatory = $true)][string]$JavaHome,
    [string]$AgentJar,
    [int]$BasePort = 18900,
    [switch]$SkipBuild
)

# Not "Stop": Windows PowerShell turns stderr lines of java and Maven into errors when the output is redirected;
# failures are detected through $LASTEXITCODE instead.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
if (-not $AgentJar) { $AgentJar = Join-Path $root "swingpilot-agent\target\swingpilot-agent.jar" }

$targetJava = Join-Path $JavaHome "bin\java.exe"
$targetJavac = Join-Path $JavaHome "bin\javac.exe"
if (-not (Test-Path $targetJava) -or -not (Test-Path $targetJavac)) {
    throw "target JDK '$JavaHome' has no bin\java.exe and bin\javac.exe"
}
if (-not (Test-Path $AgentJar) -and $SkipBuild) {
    throw "agent jar not found: $AgentJar (drop -SkipBuild or build it first)"
}

$versionOutput = (& $targetJava -version 2>&1 | Select-Object -First 1) -join ''
$javaMajor = ""
if ($versionOutput -match '"1\.(\d+)') {
    $javaMajor = $Matches[1]
} elseif ($versionOutput -match '"(\d+)') {
    $javaMajor = $Matches[1]
} else {
    throw "cannot determine Java version from: $versionOutput"
}

$mvnw = Join-Path $root "mvnw.cmd"
if (-not (Test-Path $mvnw)) { $mvnw = Join-Path $root "mvnw" }
if (-not $SkipBuild) {
    & $mvnw -B -q -DskipTests -pl swingpilot-agent -am package
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
}
if (-not (Test-Path $AgentJar)) { throw "agent jar not found: $AgentJar" }

$probeJava = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME "bin\java.exe"
    if (Test-Path $candidate) { $probeJava = $candidate }
}
if (-not $probeJava) {
    $command = Get-Command java -ErrorAction SilentlyContinue
    if (-not $command) { throw "set JAVA_HOME to JDK 11-19 (used for Maven and the probe)" }
    $probeJava = $command.Source
}

function Get-FreePort([int]$start) {
    $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}

$work = Join-Path ([IO.Path]::GetTempPath()) ("swingpilot-spring-" + [Guid]::NewGuid().ToString("N"))
$lib = Join-Path $work "lib"
$classes = Join-Path $work "classes"
$tokens = Join-Path $work "tokens"
New-Item -ItemType Directory -Force $lib, $classes, $tokens | Out-Null
$probeSource = Join-Path $PSScriptRoot "SpringProbe.java"
$token = "spring-probe"
$failed = $false

try {
    & $mvnw -B -q -f (Join-Path $root "spring-tests\pom.xml") "-P$SpringProfile" `
        "-DoutputDirectory=$lib" dependency:copy-dependencies
    if ($LASTEXITCODE -ne 0) { throw "could not resolve Spring $SpringVersion" }

    $jars = @(Get-ChildItem -LiteralPath $lib -Filter "*.jar" -File | ForEach-Object { $_.FullName })
    if ($jars.Count -eq 0) { throw "no Spring jars were downloaded for profile $SpringProfile" }
    $classpath = $jars -join ";"

    $sourceList = Get-ChildItem -LiteralPath (Join-Path $root "spring-tests\demo\src\main\java") -Filter "*.java" -Recurse -File |
        Sort-Object FullName | ForEach-Object { $_.FullName }
    $sourcesFile = Join-Path $work "sources.txt"
    Set-Content -LiteralPath $sourcesFile -Value $sourceList -Encoding ASCII

    & $targetJavac -encoding UTF-8 -cp $classpath -d $classes "@$sourcesFile"
    if ($LASTEXITCODE -ne 0) { throw "compiling the Spring demo with Java $javaMajor failed" }
    Copy-Item -Path (Join-Path $root "spring-tests\demo\src\main\resources\*") -Destination $classes -Recurse -Force

    foreach ($mode in @("xml", "annotation")) {
        $port = Get-FreePort $BasePort
        $out = Join-Path $work "$mode.out"
        $err = Join-Path $work "$mode.err"
        $javaArgs = @(
            "-Dswingpilot.tokenDir=`"$tokens`"",
            "-javaagent:`"$AgentJar`"=port=$port,token=$token",
            "-cp", "`"$classes;$classpath`"",
            "io.github.dbuedenbender.swingpilot.springdemo.DemoApp",
            $mode
        )
        $proc = Start-Process -FilePath $targetJava -WorkingDirectory $root -PassThru `
            -ArgumentList $javaArgs -RedirectStandardOutput $out -RedirectStandardError $err
        try {
            & $probeJava -cp $AgentJar $probeSource $port $token $mode $SpringVersion $javaMajor
            $probeExit = $LASTEXITCODE
            if ($probeExit -eq 0) {
                Write-Host "Spring $SpringVersion on Java $javaMajor ($mode): ok"
            } else {
                Write-Host "Spring $SpringVersion on Java $javaMajor ($mode): FAILED" -ForegroundColor Red
                if ($proc.HasExited) { Write-Host "the demo exited before the probe finished" }
                Write-Host "--- application stderr (tail) ---"
                if (Test-Path $err) { Get-Content -LiteralPath $err -Tail 30 | ForEach-Object { Write-Host $_ } }
                Write-Host "--- application stdout (tail) ---"
                if (Test-Path $out) { Get-Content -LiteralPath $out -Tail 10 | ForEach-Object { Write-Host $_ } }
                $failed = $true
            }
        } finally {
            if ($proc -and -not $proc.HasExited) {
                Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
            }
            if ($proc) { $proc.WaitForExit(5000) | Out-Null }
        }
    }
} finally {
    Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
}
if ($failed) {
    Write-Error "Spring $SpringVersion on Java $javaMajor failed (xml/annotation)"
    exit 1
}
Write-Host "Spring $SpringVersion on Java $javaMajor passed (xml and annotation)"
