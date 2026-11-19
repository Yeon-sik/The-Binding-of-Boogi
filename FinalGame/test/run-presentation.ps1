param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot
$testJdk = Resolve-GameJdk -JdkHome $JdkHome
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'presentation-test'
$classes = Join-Path $testBuild 'classes'
Invoke-GameCompile -JdkHome $testJdk -ProjectRoot $projectRoot -OutputPath $classes -ExtraSources @((Join-Path $PSScriptRoot 'networkgame/server/PresentationAcceptanceTest.java'))
& (Join-Path $testJdk 'bin/java.exe') '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' '-cp' $classes 'networkgame.server.PresentationAcceptanceTest' $testBuild
if ($LASTEXITCODE -ne 0) { throw 'Presentation acceptance test failed.' }
