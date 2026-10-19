param(
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$ArtifactsPath
)
$ErrorActionPreference = 'Stop'
Write-Output 'Phase 3 echo was expanded to relay/protocol; running cumulative Phase 4-6 tests.'
& (Join-Path $PSScriptRoot 'run-phase6.ps1') -JdkHome $JdkHome -ArtifactsPath $ArtifactsPath
