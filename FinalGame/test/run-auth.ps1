param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac')
$classes = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'auth-test'
$sources = @(
    (Join-Path $projectRoot 'src/main/java/account/AccountProfile.java'),
    (Join-Path $projectRoot 'src/main/java/server/accounts/AuthService.java'),
    (Join-Path $projectRoot 'src/main/java/server/accounts/UserStore.java'),
    (Join-Path $projectRoot 'src/test/java/support/MemoryUserStore.java'),
    (Join-Path $projectRoot 'src/test/java/accounts/AuthModuleTest.java')
)
& (Join-Path $testJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Auth compilation failed.' }
& (Join-Path $testJdk 'bin/java.exe') '--limit-modules=java.base' '-cp' $classes 'AuthModuleTest'
if ($LASTEXITCODE -ne 0) { throw 'Auth module test failed.' }
