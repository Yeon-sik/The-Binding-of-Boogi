param(
    [ValidateSet('server', 'client', 'console')]
    [string]$Mode = 'client',
    [string]$ServerHost,
    [ValidateRange(1, 65535)]
    [int]$Port,
    [string]$BindAddress = '127.0.0.1',
    [ValidateRange(1, 16)]
    [int]$MaxClients = 8,
    [string]$ServerFingerprint,
    [string]$IdentityDirectory,
    [string]$JdkHome
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')
$resolvedJdk = Resolve-GameJdk -JdkHome $JdkHome
$buildPath = New-GameBuildDirectory -ProjectRoot $PSScriptRoot -Purpose 'run'
$classesPath = Join-Path $buildPath 'classes'
Invoke-GameCompile -JdkHome $resolvedJdk -ProjectRoot $PSScriptRoot -OutputPath $classesPath
$runArgs = @('-Dfile.encoding=UTF-8', '-cp', $classesPath)
if ($PSBoundParameters.ContainsKey('ServerHost')) { $runArgs += "-Dnetworkgame.host=$ServerHost" }
if ($PSBoundParameters.ContainsKey('ServerFingerprint')) { $runArgs += "-Dnetworkgame.fingerprint=$ServerFingerprint" }
if ($PSBoundParameters.ContainsKey('IdentityDirectory')) { $runArgs += "-Dnetworkgame.identityDir=$IdentityDirectory" }
if ($PSBoundParameters.ContainsKey('Port')) {
    $property = if ($Mode -eq 'server') { 'listenPort' } else { 'port' }
    $runArgs += "-Dnetworkgame.$property=$Port"
}
switch ($Mode) {
    'server' { $runArgs += @('GameServer', '--bind', $BindAddress, '--max-clients', "$MaxClients") }
    'client' { $runArgs += 'GameClient' }
    'console' { $runArgs += @('GameClient', '--console') }
}
& (Join-Path $resolvedJdk 'bin/java.exe') @runArgs
if ($LASTEXITCODE -ne 0) { throw "Game process exited with code $LASTEXITCODE" }
