param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'weekly-test'
$classes = Join-Path $testBuild 'classes'
$checks = @('networkgame/server/persistence/WeeklyGoalTest.java', 'networkgame/game/api/GameModuleChecker.java', 'networkgame/protocol/ProtocolTestSupport.java' | ForEach-Object { Join-Path $PSScriptRoot $_ })
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources $checks
$serverClassPath = Get-GameServerClassPath -ProjectRoot $projectRoot -ClassesPath $classes
& (Join-Path $testJdk 'bin/java.exe') '-Djava.awt.headless=true' '-cp' $serverClassPath 'networkgame.server.persistence.WeeklyGoalTest' $testBuild
if ($LASTEXITCODE -ne 0) { throw 'Weekly goal test failed.' }
