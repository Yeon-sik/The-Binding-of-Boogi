param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot
$deviceJdk = Resolve-GameJdk -JdkHome $JdkHome
$deviceBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'device-test'
$deviceClasses = Join-Path $deviceBuild 'classes'
Invoke-GameCompile -JdkHome $deviceJdk -ProjectRoot $projectRoot -OutputPath $deviceClasses -ExtraSources @((Join-Path $PSScriptRoot 'DeviceAcceptanceTest.java'), (Join-Path $PSScriptRoot 'DeviceFolderAcceptanceTest.java'))
& (Join-Path $deviceJdk 'bin/java.exe') '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' '-cp' $deviceClasses 'DeviceAcceptanceTest' $deviceBuild
if ($LASTEXITCODE -ne 0) { throw 'Device acceptance test failed.' }
& (Join-Path $deviceJdk 'bin/java.exe') '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' '-cp' $deviceClasses 'DeviceFolderAcceptanceTest' $deviceBuild
if ($LASTEXITCODE -ne 0) { throw 'Device folder acceptance test failed.' }
