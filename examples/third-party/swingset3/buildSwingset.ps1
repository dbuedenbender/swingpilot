# Downloads the SwingSet3 sources at a pinned commit, checks their hash and builds build\swingset3.jar for Java 7.
# Needs a JDK 11-19 (javac --release 7): first argument or JAVA_HOME. Uses tar.exe (Windows 10 1803 and later).
#   .\buildSwingset.ps1 C:\path\to\jdk-11
param(
    [string]$JavaHome = $env:JAVA_HOME
)

$ErrorActionPreference = "Stop"
$commit = "4c818d15eabdef91fd799ef631712866fc1a75d7"
$sha256 = "cc690615d9579de44da618e4eb8243216accccf1a9d2682aae50f8045a88810d"
$url = "https://codeload.github.com/sjas/swingset3/tar.gz/$commit"
# The progress bar of Invoke-WebRequest slows the download down a lot in Windows PowerShell 5.1.
$ProgressPreference = "SilentlyContinue"

# Everything the script prints also goes to build\buildSwingset.log, which the cleanup below keeps.
$out = Join-Path $PSScriptRoot "build"
$log = Join-Path $out "buildSwingset.log"
New-Item -ItemType Directory -Force $out | Out-Null
Start-Transcript -Path $log -Force | Out-Null
Write-Host "PowerShell $($PSVersionTable.PSVersion), started as: $([Environment]::CommandLine)"

# "Run with PowerShell" from Explorer opens a console of its own that closes when the script ends. When this is
# the only process on the console, keep it open so that the result stays readable.
Add-Type -Namespace SwingSet3 -Name Console -MemberDefinition @'
[DllImport("kernel32.dll")] public static extern uint GetConsoleProcessList(uint[] list, uint count);
'@
$ownConsole = [SwingSet3.Console]::GetConsoleProcessList((New-Object UInt32[] 4), 4) -eq 1 -and
    -not [Console]::IsInputRedirected
function Wait-IfExplorer {
    if ($ownConsole) { Read-Host "Press Enter to close" | Out-Null }
}
trap {
    Write-Host ($_ | Out-String) -ForegroundColor Red
    Write-Host "Log: $log"
    Stop-Transcript | Out-Null
    Wait-IfExplorer
    exit 1
}

# Explorer keeps the environment it started with, so a JAVA_HOME set later only shows up in the registry.
if (-not $JavaHome) { $JavaHome = [Environment]::GetEnvironmentVariable("JAVA_HOME", "User") }
if (-not $JavaHome) { $JavaHome = [Environment]::GetEnvironmentVariable("JAVA_HOME", "Machine") }
if (-not $JavaHome) {
    throw "Set -JavaHome or JAVA_HOME to a JDK 11-19."
}
$javac = Join-Path $JavaHome "bin\javac.exe"
$jar = Join-Path $JavaHome "bin\jar.exe"
if (-not (Test-Path $javac)) {
    throw "No javac.exe in $JavaHome\bin; it must point to a JDK 11-19."
}
Write-Host "JDK: $JavaHome"
Get-ChildItem $out | Where-Object { $_.FullName -ne $log } | Remove-Item -Recurse -Force
foreach ($dir in @("download", "classes", "lib")) {
    New-Item -ItemType Directory -Force (Join-Path $out $dir) | Out-Null
}

$archive = Join-Path $out "download\swingset3.tar.gz"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
Write-Host "Downloading $url ..."
Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $archive
$actual = (Get-FileHash -Algorithm SHA256 $archive).Hash.ToLowerInvariant()
if ($actual -ne $sha256) {
    throw "SHA-256 mismatch for ${url}: expected $sha256, got $actual"
}
# Runs a native tool and passes its output through Write-Host, so that it reaches the log too. Tools print notes on
# stderr; under "Stop" Windows PowerShell 5.1 would treat them as errors.
function Invoke-Tool([string]$name, [string]$exe, [string[]]$arguments) {
    Write-Host "$name ..."
    $ErrorActionPreference = "Continue"
    & $exe @arguments 2>&1 | Where-Object { "$_" -notmatch '^Note:' } | ForEach-Object { Write-Host "$_" }
    $exit = $LASTEXITCODE
    $ErrorActionPreference = "Stop"
    if ($exit -ne 0) { throw "$name failed with exit code $exit" }
}

# The Windows tar; a GNU tar earlier on the PATH (Git Bash) reads "C:" as a remote host.
Invoke-Tool "Extracting" (Join-Path $env:SystemRoot "System32\tar.exe") @("-xzf", $archive, "-C", (Join-Path $out "download"))
$src = Join-Path $out "download\swingset3-$commit\trunk\SwingSet3"

# The mirror builds source URLs as "file://" + user.dir + "/src/...", which on Windows reads the drive letter as a
# host name. The code viewer then keeps entries without a text pane, and every look-and-feel switch throws a
# NullPointerException. Load the sources from the classpath instead; the jar contains them.
$demoJava = Join-Path $src "src\com\sun\swingset3\Demo.java"
$broken = 'URL url = new URL("file://" + System.getProperty("user.dir") + "/src/" + path);'
$fixed = 'URL url = Demo.class.getClassLoader().getResource(path); if (url == null) throw new MalformedURLException(path);'
$demoText = [IO.File]::ReadAllText($demoJava)
if (-not $demoText.Contains($broken)) { throw "Demo.java no longer contains the line to patch" }
[IO.File]::WriteAllText($demoJava, $demoText.Replace($broken, $fixed))

$libs = Get-ChildItem (Join-Path $src "lib") -Filter *.jar
$libs | Copy-Item -Destination (Join-Path $out "lib")
$compileCp = ($libs | ForEach-Object { $_.FullName }) -join ";"
$manifestCp = ($libs | ForEach-Object { "lib/" + $_.Name }) -join " "

$srcRoot = Join-Path $src "src"
$sources = Join-Path $out "sources.txt"
Get-ChildItem -Recurse -File $srcRoot -Filter *.java |
    ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' } |
    Set-Content -Encoding ascii $sources
Invoke-Tool "Compiling" $javac @("--release", "7", "-nowarn", "-encoding", "UTF-8", "-cp", $compileCp,
    "-d", (Join-Path $out "classes"), "@$sources")

Get-ChildItem -Recurse -File $srcRoot | ForEach-Object {
    $target = Join-Path (Join-Path $out "classes") $_.FullName.Substring($srcRoot.Length + 1)
    New-Item -ItemType Directory -Force (Split-Path -Parent $target) | Out-Null
    Copy-Item $_.FullName $target
}

$manifest = Join-Path $out "manifest.txt"
Set-Content -Encoding ascii $manifest "Main-Class: com.sun.swingset3.SwingSet3`r`nClass-Path: $manifestCp`r`n"
Invoke-Tool "Packing" $jar @("--create", "--file", (Join-Path $out "swingset3.jar"), "--manifest", $manifest,
    "-C", (Join-Path $out "classes"), ".")
foreach ($item in @("classes", "download", "sources.txt", "manifest.txt")) {
    Remove-Item -Recurse -Force (Join-Path $out $item)
}
Write-Host "Built $(Join-Path $out 'swingset3.jar')"
Stop-Transcript | Out-Null
Wait-IfExplorer
