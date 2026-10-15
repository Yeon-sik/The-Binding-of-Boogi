param([string]$JdkHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
if ($JdkHome) {
    $javac = Join-Path $JdkHome 'bin/javac.exe'
    $java = Join-Path $JdkHome 'bin/java.exe'
} else {
    $javac = (Get-Command javac -ErrorAction Stop).Source
    $java = (Get-Command java -ErrorAction Stop).Source
}
$projectRoot = Split-Path $PSScriptRoot
$buildPath = Join-Path ([IO.Path]::GetTempPath()) ('network-game-phase3-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $buildPath | Out-Null
$sources = @(Get-ChildItem (Join-Path $projectRoot 'src') -Filter '*.java' | ForEach-Object FullName)
$sources += Join-Path $PSScriptRoot 'Phase3AcceptanceTest.java'
& $javac --release 21 -encoding UTF-8 -Xlint:all -d $buildPath @sources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
& $java '-Dfile.encoding=UTF-8' -cp $buildPath Phase3AcceptanceTest
if ($LASTEXITCODE -ne 0) { throw 'Phase 3 acceptance failed' }
Write-Output "Compiled classes: $buildPath"
