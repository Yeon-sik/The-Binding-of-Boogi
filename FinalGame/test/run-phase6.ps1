param(
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$ArtifactsPath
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
$projectRoot = Split-Path $PSScriptRoot
$buildPath = Join-Path ([IO.Path]::GetTempPath()) ('network-game-phase6-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $buildPath | Out-Null
$sources = @(Get-ChildItem (Join-Path $projectRoot 'src') -Filter '*.java' | ForEach-Object FullName)
$sources += @(Get-ChildItem $PSScriptRoot -Filter '*.java' | ForEach-Object FullName)
& $javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d $buildPath @sources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
$testArgs = @('-Dfile.encoding=UTF-8', '-cp', $buildPath, 'Phase6AcceptanceTest')
if ($ArtifactsPath) { $testArgs += $ArtifactsPath }
& $java @testArgs
if ($LASTEXITCODE -ne 0) { throw 'Phase 4-6 acceptance failed' }
Write-Output "Compiled classes: $buildPath"
