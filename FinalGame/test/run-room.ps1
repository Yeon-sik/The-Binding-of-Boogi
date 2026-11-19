param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac')
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'room-test'
$classes = Join-Path $testBuild 'classes'
New-Item -ItemType Directory -Path $classes -ErrorAction Stop | Out-Null
$sources = @(Get-ContractSources -ProjectRoot $projectRoot)
$sources += Join-Path $PSScriptRoot 'networkgame/game/api/StubGameModule.java'
$sources += Join-Path $projectRoot 'src/networkgame/server/RoomRuntime.java'
$sources += Join-Path $PSScriptRoot 'networkgame/server/RoomModuleTest.java'
& (Join-Path $testJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Room compilation failed.' }
& (Join-Path $testJdk 'bin/java.exe') '--limit-modules=java.base' '-cp' $classes 'networkgame.server.RoomModuleTest'
if ($LASTEXITCODE -ne 0) { throw 'Room module test failed.' }
Write-Output "Compiled classes: $classes"
