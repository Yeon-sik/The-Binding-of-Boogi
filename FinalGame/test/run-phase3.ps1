param(
    [string]$JdkHome,
    [string]$ArtifactsPath
)
$ErrorActionPreference = 'Stop'
Write-Output 'Running the current cumulative game and security acceptance tests.'
& (Join-Path $PSScriptRoot 'run-security.ps1') -JdkHome $JdkHome -ArtifactsPath $ArtifactsPath
