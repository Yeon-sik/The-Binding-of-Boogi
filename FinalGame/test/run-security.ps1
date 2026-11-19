param(
    [string]$JdkHome,
    [string]$ArtifactsPath
)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot # 실제 게임 프로젝트 폴더다.
$resolvedJdk = Resolve-GameJdk -JdkHome $JdkHome # 테스트에 사용할 설치된 JDK다.
$buildPath = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'security-test' # 테스트별 독립 빌드 폴더다.
$classesPath = Join-Path $buildPath 'classes' # 게임과 새 보안 테스트의 클래스 출력 경로다.
$testSource = Join-Path $PSScriptRoot 'networkgame/server/SecurityAcceptanceTest.java' # 현재 프로토콜의 보안 수용 테스트다.
if (!(Test-Path -LiteralPath $testSource -PathType Leaf)) { throw "Test source is missing: $testSource" }
Invoke-GameCompile -JdkHome $resolvedJdk -ProjectRoot $projectRoot -OutputPath $classesPath -ExtraSources @($testSource, (Join-Path $PSScriptRoot 'networkgame/protocol/ProtocolTestSupport.java'), (Join-Path $PSScriptRoot 'networkgame/server/DeploymentAcceptanceTest.java'))
$deploymentArtifacts = if ($ArtifactsPath) { $ArtifactsPath } else { $buildPath }
$serverClassPath = Get-GameServerClassPath -ProjectRoot $projectRoot -ClassesPath $classesPath
& (Join-Path $resolvedJdk 'bin/java.exe') '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' '-cp' $serverClassPath 'networkgame.server.DeploymentAcceptanceTest' $deploymentArtifacts
if ($LASTEXITCODE -ne 0) { throw 'Deployment acceptance test failed.' }
$testArgs = @('-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', '-cp', $classesPath, 'networkgame.server.SecurityAcceptanceTest') # 테스트 실행 인자다.
if ($ArtifactsPath) { $testArgs += $ArtifactsPath }
& (Join-Path $resolvedJdk 'bin/java.exe') @testArgs
if ($LASTEXITCODE -ne 0) { throw 'Security acceptance test failed.' }
Write-Output "Compiled classes: $classesPath"
