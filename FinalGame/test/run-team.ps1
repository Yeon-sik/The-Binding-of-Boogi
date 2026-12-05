param([string]$JdkHome, [switch]$Items)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'team-test'
$classes = Join-Path $testBuild 'classes'
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources @(
    (Join-Path $projectRoot 'src/test/java/rooms/TeamFeatureTest.java'),
    (Join-Path $projectRoot 'src/test/java/support/MemoryUserStore.java'),
    (Join-Path $projectRoot 'src/test/java/support/StubGameModule.java')
)
$teamProtocol = if ($Items) { '9' } else { '8' }
& (Join-Path $testJdk 'bin/java.exe') '-Djava.awt.headless=true' '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' "-Dtest.team.protocol=$teamProtocol" '-cp' $classes 'TeamFeatureTest' $testBuild
if ($LASTEXITCODE -ne 0) { throw 'Team feature test failed.' }
