# Attach compatibility runner for Windows (PowerShell 5.1 or newer). Builds the jars, starts the demo without
# an agent on each target Java, loads swingpilot-agent.jar through the Attach API from each attach JDK and checks
# the endpoint (/health and the main window). Needs a desktop session: the demo opens a window.
#
#   powershell -File attach-tests\run.ps1 `
#       -Attach "11=C:\jdk-11;17=C:\jdk-17;21=C:\jdk-21" `
#       -Target "7=C:\zulu7;8=C:\zulu8;21=C:\zulu21"
#
# -Attach and -Target accept several entries separated by ';' (or as a PowerShell array when the script is called
# directly). Without them the runner takes JDK11_HOME, JDK17_HOME, JDK21_HOME and JAVA7_HOME, JAVA8_HOME,
# JAVA21_HOME from the environment. -TargetJvmArgs passes extra options to the target JVM (for example
# "-XX:+EnableDynamicAgentLoading" for the Java 21 dynamic-agent warning).
param(
    [string[]]$Attach = @(),
    [string[]]$Target = @(),
    [string]$AgentJar,
    [string]$DemoJar,
    [string]$TargetJvmArgs = "",
    [int]$BasePort = 18800,
    [int]$TimeoutSeconds = 30,
    [switch]$SkipBuild
)

# Not "Stop": Windows PowerShell turns stderr lines of java and Maven into errors when the output is redirected;
# failures are detected through $LASTEXITCODE and the process exit code instead.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
if (-not $AgentJar) { $AgentJar = Join-Path $root "swingpilot-agent\target\swingpilot-agent.jar" }
if (-not $DemoJar) { $DemoJar = Join-Path $root "examples\swing-demo\target\swing-demo.jar" }

if ($Attach.Count -eq 0) {
    foreach ($v in @("11", "17", "21")) {
        $homeDir = [Environment]::GetEnvironmentVariable("JDK" + $v + "_HOME")
        if ($homeDir) { $Attach += "$v=$homeDir" }
    }
}
if ($Target.Count -eq 0) {
    foreach ($v in @("7", "8", "21")) {
        $homeDir = [Environment]::GetEnvironmentVariable("JAVA" + $v + "_HOME")
        if ($homeDir) { $Target += "$v=$homeDir" }
    }
}
if ($Attach.Count -eq 0 -or $Target.Count -eq 0) {
    throw "Pass -Attach <label>=<jdk-home> and -Target <label>=<java-home>, or set JDK11_HOME/JDK17_HOME/JDK21_HOME and JAVA7_HOME/JAVA8_HOME/JAVA21_HOME."
}
if (-not (Test-Path $AgentJar)) { throw "agent jar not found: $AgentJar (build first or drop -SkipBuild)" }
if (-not (Test-Path $DemoJar)) { throw "demo jar not found: $DemoJar (build first or drop -SkipBuild)" }

function Resolve-JavaHome([string]$entry, [string]$kind) {
    $eq = $entry.IndexOf('=')
    if ($eq -le 0) { throw "$kind entry '$entry' must be <label>=<java-home>" }
    $label = $entry.Substring(0, $eq).Trim()
    $homeDir = $entry.Substring($eq + 1).Trim().Trim('"')
    $java = Join-Path $homeDir "bin\java.exe"
    if (-not (Test-Path $java)) {
        $java = Join-Path $homeDir "bin/java"
    }
    if (-not (Test-Path $java)) { throw "$kind $label '$homeDir' has no bin/java" }
    return New-Object PSObject -Property @{ Label = $label; Java = $java }
}

$attachJdks = @()
foreach ($entry in $Attach) {
    foreach ($part in $entry.Split(';')) {
        if ($part.Trim()) { $attachJdks += Resolve-JavaHome $part.Trim() "-Attach" }
    }
}
$targetJavas = @()
foreach ($entry in $Target) {
    foreach ($part in $entry.Split(';')) {
        if ($part.Trim()) { $targetJavas += Resolve-JavaHome $part.Trim() "-Target" }
    }
}

if (-not $SkipBuild) {
    $mvnw = Join-Path $root "mvnw.cmd"
    if (-not (Test-Path $mvnw)) { $mvnw = Join-Path $root "mvnw" }
    & $mvnw -B -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
}

$attachSource = Join-Path $PSScriptRoot "AttachAgent.java"
$logDir = Join-Path ([IO.Path]::GetTempPath()) ("swingpilot-attach-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force $logDir | Out-Null
$token = "probe"
$rows = @()
$combo = 0
$failed = $false

function Get-FreePort([int]$start) {
    $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}

function Get-Health([int]$port) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $r = Invoke-WebRequest -UseBasicParsing -TimeoutSec 2 `
                -Uri "http://127.0.0.1:$port/health" -Headers @{ "X-SwingPilot-Token" = $token }
            if ($r.StatusCode -eq 200) {
                $body = [string]$r.Content
                if ($body -match '"status"\s*:\s*"ok"' -and $body -match '"titles"\s*:\s*\[[^\]]*"SwingPilot Demo"') {
                    return $body
                }
            }
        } catch {
        }
        Start-Sleep -Milliseconds 300
    }
    return $null
}

try {
    foreach ($targetJava in $targetJavas) {
        foreach ($attachJdk in $attachJdks) {
            $combo++
            $port = Get-FreePort $BasePort
            $tag = "combo-$combo"
            $targetOut = Join-Path $logDir "$tag-target.out"
            $targetErr = Join-Path $logDir "$tag-target.err"
            $attachOut = Join-Path $logDir "$tag-attach.out"
            $attachErr = Join-Path $logDir "$tag-attach.err"
            $result = "ok"
            $notes = ""
            $proc = $null
            try {
                $targetArgs = @()
                if ($TargetJvmArgs.Trim()) { $targetArgs += $TargetJvmArgs.Trim() }
                $targetArgs += "-jar"
                $targetArgs += '"' + $DemoJar + '"'
                $proc = Start-Process -FilePath $targetJava.Java -ArgumentList $targetArgs -PassThru `
                    -RedirectStandardOutput $targetOut -RedirectStandardError $targetErr
                Start-Sleep -Milliseconds 1200
                if ($proc.HasExited) {
                    $result = "FAILED"
                    $notes = "demo exited early"
                } else {
                    # .NET Process instead of Start-Process: with redirection Windows PowerShell 5.1 loses the
                    # exit code of a process waited on through Process.WaitForExit(milliseconds).
                    $psi = New-Object System.Diagnostics.ProcessStartInfo
                    $psi.FileName = $attachJdk.Java
                    $psi.Arguments = '"' + $attachSource + '" ' + $proc.Id + ' "' + $AgentJar + '" "port=' +
                        $port + ',token=' + $token + '"'
                    $psi.UseShellExecute = $false
                    $psi.RedirectStandardOutput = $true
                    $psi.RedirectStandardError = $true
                    $psi.CreateNoWindow = $true
                    $attachProc = [System.Diagnostics.Process]::Start($psi)
                    $outTask = $attachProc.StandardOutput.ReadToEndAsync()
                    $errTask = $attachProc.StandardError.ReadToEndAsync()
                    $finished = $attachProc.WaitForExit($TimeoutSeconds * 1000)
                    if (-not $finished) {
                        try { $attachProc.Kill() } catch { }
                        $attachProc.WaitForExit(5000) | Out-Null
                    }
                    [IO.File]::WriteAllText($attachOut, $outTask.Result)
                    [IO.File]::WriteAllText($attachErr, $errTask.Result)
                    if (-not $finished) {
                        $result = "FAILED"
                        $notes = "AttachAgent timed out after $TimeoutSeconds s"
                    } elseif ($attachProc.ExitCode -ne 0) {
                        $result = "FAILED"
                        $notes = "AttachAgent exit $($attachProc.ExitCode)"
                    } else {
                        $health = Get-Health $port
                        if (-not $health) {
                            $result = "FAILED"
                            $notes = "endpoint did not report status ok and the demo window"
                        }
                    }
                }
            } catch {
                $result = "FAILED"
                $notes = $_.Exception.Message
            } finally {
                if ($proc -ne $null) {
                    try {
                        if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
                        $proc.WaitForExit(5000) | Out-Null
                    } catch { }
                }
            }

            $warnings = @()
            foreach ($file in @($targetErr, $attachErr)) {
                if (Test-Path $file) {
                    $warnings += Get-Content -LiteralPath $file -ErrorAction SilentlyContinue | Where-Object {
                        $_ -match 'WARNING|Warning|warning:|^NOTE:' -and $_ -notmatch '^\[swingpilot\]'
                    }
                }
            }
            $warningText = ($warnings -join " | ")
            if ($warningText) {
                if ($notes) { $notes += "; " } else { $notes = "" }
                $notes += $warningText
            }
            if ($result -ne "ok") {
                $failed = $true
                $details = @()
                if (Test-Path $attachErr) {
                    $details += (Get-Content -LiteralPath $attachErr -ErrorAction SilentlyContinue | Select-Object -Last 3)
                }
                if (Test-Path $targetErr) {
                    $details += (Get-Content -LiteralPath $targetErr -ErrorAction SilentlyContinue | Select-Object -Last 5)
                }
                $details = @($details | Where-Object { $_ -and $_.Trim() })
                if ($details.Count -gt 0) { $notes += "; " + ($details -join " / ") }
            }
            $notes = ($notes -replace '\|', '/' -replace '[\r\n]+', ' ').Trim()
            Write-Host ("attach JDK {0} -> demo Java {1}: {2}{3}" -f $attachJdk.Label, $targetJava.Label, $result,
                $(if ($notes) { " (" + $notes + ")" } else { "" }))
            $rows += New-Object PSObject -Property @{
                Attach = $attachJdk.Label; Target = $targetJava.Label; Result = $result; Notes = $notes
            }
        }
    }
} finally {
    Remove-Item -Recurse -Force $logDir -ErrorAction SilentlyContinue
}

Write-Host ""
Write-Host "| Attach JDK | Target Java | Result | Notes |"
Write-Host "|---|---|---|---|"
foreach ($row in $rows) {
    Write-Host ("| {0} | {1} | {2} | {3} |" -f $row.Attach, $row.Target, $row.Result, $row.Notes)
}
if ($failed) {
    Write-Error "at least one attach combination failed"
    exit 1
}
Write-Host "all attach combinations passed"
