param(
    [ValidateSet('server', 'client', 'console')]
    [string]$Mode = 'client',
    [string]$ServerHost = '127.0.0.1',
    [ValidateRange(1, 65535)]
    [int]$Port = 5000,
    [string]$BindAddress = '127.0.0.1',
    [ValidateRange(1, 16)]
    [int]$MaxClients = 8,
    [string]$JoinCode,
    [string]$JdkHome
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')
$resolvedJdk = Resolve-GameJdk -JdkHome $JdkHome # 실행과 컴파일에 사용할 설치된 JDK다.
$buildPath = New-GameBuildDirectory -ProjectRoot $PSScriptRoot -Purpose 'run' # 이번 실행 전용 빌드 폴더다.
$classesPath = Join-Path $buildPath 'classes' # 기존 bin과 분리한 클래스 출력 경로다.
Invoke-GameCompile -JdkHome $resolvedJdk -ProjectRoot $PSScriptRoot -OutputPath $classesPath
$runArgs = @('-Dfile.encoding=UTF-8', '-cp', $classesPath) # 파일 인코딩과 독립적으로 표준 입출력은 앱에서 감지한다.
switch ($Mode) {
    'server' { $runArgs += @("-Dnetworkgame.approvedDevicesDir=$(Join-Path $PSScriptRoot 'approved-devices')", 'GameServer', '--bind', $BindAddress, '--port', "$Port", '--max-clients', "$MaxClients") }
    'client' { $runArgs += @('GameClient', $ServerHost, "$Port") }
    'console' { $runArgs += @('GameClient', '--console', $ServerHost, "$Port") }
}
$previousCode = [Environment]::GetEnvironmentVariable('NETWORK_GAME_JOIN_CODE', 'Process') # 종료 후 복원할 접속 코드 환경 변수다.
try {
    if ($PSBoundParameters.ContainsKey('JoinCode')) {
        $env:NETWORK_GAME_JOIN_CODE = $JoinCode
    }
    & (Join-Path $resolvedJdk 'bin/java.exe') @runArgs
    if ($LASTEXITCODE -ne 0) { throw "Game process exited with code $LASTEXITCODE" }
} finally {
    [Environment]::SetEnvironmentVariable('NETWORK_GAME_JOIN_CODE', $previousCode, 'Process')
}
