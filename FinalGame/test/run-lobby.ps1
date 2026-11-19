param([string]$JdkHome, [switch]$Headless, [switch]$Preview)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'lobby-test'
$classes = Join-Path $testBuild 'classes'
$checks = @('networkgame/client/RoomClientAcceptanceTest.java', 'networkgame/game/api/StubGameModule.java',
    'networkgame/server/persistence/MemoryUserStore.java' | ForEach-Object { Join-Path $PSScriptRoot $_ })
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources $checks
$testArgs = @('-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', "-Djava.awt.headless=$($Headless.IsPresent.ToString().ToLowerInvariant())", '-cp', $classes, 'networkgame.client.RoomClientAcceptanceTest', $testBuild)
if ($Preview) { $testArgs += '--preview' }
Write-Output "Lobby artifacts: $testBuild"
& (Join-Path $testJdk 'bin/java.exe') @testArgs
if ($LASTEXITCODE -ne 0) { throw 'Room client acceptance test failed.' }
