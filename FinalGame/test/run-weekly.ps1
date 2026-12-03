param([string]$JdkHome, [switch]$Items)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'weekly-test'
$classes = Join-Path $testBuild 'classes'
$checks = @('WeeklyGoalTest.java', 'GameModuleChecker.java', 'ProtocolTestSupport.java' | ForEach-Object { Join-Path $PSScriptRoot $_ })
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources $checks
$serverClassPath = Get-GameServerClassPath -ProjectRoot $projectRoot -ClassesPath $classes
$weeklyArgs = @('-Djava.awt.headless=true', '-cp', $serverClassPath, 'WeeklyGoalTest', $testBuild)
if ($Items) { $weeklyArgs += '--items' }
& (Join-Path $testJdk 'bin/java.exe') @weeklyArgs
if ($LASTEXITCODE -ne 0) { throw 'Weekly goal test failed.' }
