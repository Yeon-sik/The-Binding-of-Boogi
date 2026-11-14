param(
    [ValidateSet('7', '8')]
    [string]$ProtocolVersion = '7'
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')
$clientSettings = Get-GameRailwayClientSettings -ProjectRoot $PSScriptRoot
& (Join-Path $PSScriptRoot 'run.ps1') -Mode client -ProtocolVersion $ProtocolVersion @clientSettings
