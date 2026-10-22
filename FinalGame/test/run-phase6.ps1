param(
    [string]$JdkHome,
    [string]$ArtifactsPath
)
$ErrorActionPreference = 'Stop'
Write-Output 'Running cumulative movement, chat, GUI reconnect, and security acceptance tests.'
& (Join-Path $PSScriptRoot 'run-security.ps1') -JdkHome $JdkHome -ArtifactsPath $ArtifactsPath
