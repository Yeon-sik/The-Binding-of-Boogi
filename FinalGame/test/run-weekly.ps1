param([string]$JdkHome, [switch]$Items, [switch]$GoldRooms)
$ErrorActionPreference = 'Stop'
if ($Items -and $GoldRooms) { throw 'Choose either -Items or -GoldRooms.' }
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'weekly-test'
$classes = Join-Path $testBuild 'classes'
$checks = @(
    (Join-Path $projectRoot 'src/test/java/rooms/WeeklyGoalTest.java'),
    (Join-Path $projectRoot 'src/test/java/coop/rules/MvpTestNavigation.java'),
    (Join-Path $projectRoot 'src/test/java/support/GameModuleChecker.java'),
    (Join-Path $projectRoot 'src/test/java/support/ProtocolTestSupport.java')
)
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources $checks
$serverClassPath = Get-GameServerClassPath -ProjectRoot $projectRoot -ClassesPath $classes
$weeklyArgs = @('-Djava.awt.headless=true', '-cp', $serverClassPath, 'WeeklyGoalTest', $testBuild)
if ($Items) { $weeklyArgs += '--items' }
if ($GoldRooms) { $weeklyArgs += '--gold-rooms' }
& (Join-Path $testJdk 'bin/java.exe') @weeklyArgs
if ($LASTEXITCODE -ne 0) { throw 'Weekly goal test failed.' }
