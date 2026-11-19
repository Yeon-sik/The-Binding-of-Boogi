param([string]$JdkHome, [switch]$ModelOnly, [switch]$GuiOnly)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot # 실제 게임 프로젝트 경로다.
$testJdk = Resolve-GameJdk -JdkHome $JdkHome # 설치된 Java 21 이상 JDK다.
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'prototype-test' # 이번 검증 전용 출력이다.
$classes = Join-Path $testBuild 'classes' # 컴파일 결과 경로다.
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources @((Join-Path $PSScriptRoot 'networkgame/server/PrototypeAcceptanceTest.java'), (Join-Path $PSScriptRoot 'networkgame/protocol/ProtocolTestSupport.java'))
$testArgs = @('-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', '-cp', $classes, 'networkgame.server.PrototypeAcceptanceTest', $testBuild) # 현재 소스로 실행할 검증이다.
if ($ModelOnly) { $testArgs += '--model-only' }
if ($GuiOnly) { $testArgs += '--gui-only' }
& (Join-Path $testJdk 'bin/java.exe') @testArgs
if ($LASTEXITCODE -ne 0) { throw 'Prototype acceptance test failed.' }
