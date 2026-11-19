param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac')
$classes = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'auth-test'
$sourceRoot = Join-Path $projectRoot 'src/networkgame'
$sources = @('server/AuthService.java', 'server/persistence/UserStore.java' | ForEach-Object { Join-Path $sourceRoot $_ })
$sources += @('networkgame/server/persistence/MemoryUserStore.java', 'networkgame/server/AuthModuleTest.java' |
    ForEach-Object { Join-Path $PSScriptRoot $_ })
& (Join-Path $testJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Auth compilation failed.' }
& (Join-Path $testJdk 'bin/java.exe') '--limit-modules=java.base' '-cp' $classes 'networkgame.server.AuthModuleTest'
if ($LASTEXITCODE -ne 0) { throw 'Auth module test failed.' }
