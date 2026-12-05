param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac')
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'room-test'
$classes = Join-Path $testBuild 'classes'
New-Item -ItemType Directory -Path $classes -ErrorAction Stop | Out-Null
$sources = @(Get-ContractSources -ProjectRoot $projectRoot)
$sources += Join-Path $projectRoot 'src/main/java/server/rooms/RoomRuntime.java'
$sources += Join-Path $projectRoot 'src/test/java/rooms/RoomModuleTest.java'
& (Join-Path $testJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Room compilation failed.' }
& (Join-Path $testJdk 'bin/java.exe') '--limit-modules=java.base' '-cp' $classes 'RoomModuleTest'
if ($LASTEXITCODE -ne 0) { throw 'Room module test failed.' }
Write-Output "Compiled classes: $classes"
