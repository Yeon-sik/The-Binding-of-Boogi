$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')
$clientSettings = Get-GameRailwayClientSettings -ProjectRoot $PSScriptRoot
& (Join-Path $PSScriptRoot 'run.ps1') -Mode client @clientSettings
