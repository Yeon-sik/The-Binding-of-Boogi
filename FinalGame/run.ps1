param(
    [ValidateSet('server', 'client', 'console')]
    [string]$Mode = 'client',
    [string]$ServerHost = 'localhost',
    [int]$Port = 5000,
    [string]$JdkHome = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
if (!$JdkHome -and !(Get-Command javac -ErrorAction SilentlyContinue)) {
    $JdkHome = (Get-ChildItem -Path 'C:/Program Files/Java/jdk-21*' -Directory -ErrorAction SilentlyContinue |
        Select-Object -First 1).FullName
}
if ($JdkHome) {
    $javac = Join-Path $JdkHome 'bin/javac.exe'
    $java = Join-Path $JdkHome 'bin/java.exe'
} else {
    $javac = (Get-Command javac -ErrorAction Stop).Source
    $java = (Get-Command java -ErrorAction Stop).Source
}
$buildPath = Join-Path ([IO.Path]::GetTempPath()) ('network-game-run-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $buildPath | Out-Null
$sources = @(Get-ChildItem (Join-Path $PSScriptRoot 'src') -Filter '*.java' | ForEach-Object FullName)
& $javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d $buildPath @sources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
$runArgs = @('-Dfile.encoding=UTF-8', '-cp', $buildPath)
switch ($Mode) {
    'server' { $runArgs += @('GameServer', "$Port") }
    'client' { $runArgs += @('GameClient', $ServerHost, "$Port") }
    'console' { $runArgs += @('GameClient', '--console', $ServerHost, "$Port") }
}
& $java @runArgs
if ($LASTEXITCODE -ne 0) { throw "Game process exited with code $LASTEXITCODE" }
