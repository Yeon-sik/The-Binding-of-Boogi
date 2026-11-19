param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac', 'jdeps')
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'm0-test'
$classes = Join-Path $testBuild 'classes'
New-Item -ItemType Directory -Path $classes -ErrorAction Stop | Out-Null
# v5 게임·소켓·DB 없이 M0 계약만 독립 컴파일한다. GameScreen의 Swing 타입은 컴파일에만 쓰고 실행은 java.base만 사용한다.
$sources = @(Get-ContractSources -ProjectRoot $projectRoot)
$sources += Join-Path $PSScriptRoot 'networkgame/game/api/StubGameModule.java'
$sources += Join-Path $PSScriptRoot 'networkgame/game/api/M0AcceptanceTest.java'
& (Join-Path $testJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'M0 compilation failed.' }
& (Join-Path $testJdk 'bin/java.exe') '--limit-modules=java.base' '-cp' $classes 'networkgame.game.api.M0AcceptanceTest'
if ($LASTEXITCODE -ne 0) { throw 'M0 acceptance test failed.' }
& (Join-Path $PSScriptRoot 'test-mvp-game-script.ps1') -JdkHome $testJdk
Write-Output "Compiled classes: $classes"
