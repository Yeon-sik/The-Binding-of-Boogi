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
    [ValidateSet('5', '7', '8', '9')]
    [string]$ProtocolVersion,
    [string]$JdkHome
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')
$resolvedJdk = Resolve-GameJdk -JdkHome $JdkHome
$buildPath = New-GameBuildDirectory -ProjectRoot $PSScriptRoot -Purpose 'run'
$classesPath = Join-Path $buildPath 'classes'
Invoke-GameCompile -JdkHome $resolvedJdk -ProjectRoot $PSScriptRoot -OutputPath $classesPath
$selectedProtocol = if ($PSBoundParameters.ContainsKey('ProtocolVersion')) { $ProtocolVersion } elseif ($Mode -eq 'console') { '5' } else { '8' }
$classPath = if ($Mode -eq 'server' -and $selectedProtocol -ne '5') {
    Get-GameServerClassPath -ProjectRoot $PSScriptRoot -ClassesPath $classesPath
} else { $classesPath }
$runArgs = @('-Dfile.encoding=UTF-8', '-cp', $classPath)
if ($PSBoundParameters.ContainsKey('ServerHost')) { $runArgs += "-Dnetworkgame.host=$ServerHost" }
if ($PSBoundParameters.ContainsKey('ServerFingerprint')) { $runArgs += "-Dnetworkgame.fingerprint=$ServerFingerprint" }
if ($PSBoundParameters.ContainsKey('IdentityDirectory')) { $runArgs += "-Dnetworkgame.identityDir=$IdentityDirectory" }
if ($PSBoundParameters.ContainsKey('Port')) {
    $property = if ($Mode -eq 'server') { 'listenPort' } else { 'port' }
    $runArgs += "-Dnetworkgame.$property=$Port"
}
switch ($Mode) {
    'server' { $runArgs += @("-Dnetworkgame.protocolVersion=$selectedProtocol", 'GameServer', '--bind', $BindAddress, '--max-clients', "$MaxClients") }
    'client' {
        $runArgs += 'GameClient'
        if ($selectedProtocol -eq '5') { $runArgs += '--legacy' }
        if ($selectedProtocol -eq '7') { $runArgs += '--v7' }
        if ($selectedProtocol -eq '9') { $runArgs += '--v9' }
    }
    'console' {
        if ($selectedProtocol -ne '5') { throw 'The legacy console requires -ProtocolVersion 5. Use -Mode client for v7 or v8.' }
        $runArgs += @('GameClient', '--console')
    }
}
& (Join-Path $resolvedJdk 'bin/java.exe') @runArgs
if ($LASTEXITCODE -ne 0) { throw "Game process exited with code $LASTEXITCODE" }
