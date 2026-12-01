param([string]$JdkHome, [string]$ClientJar)
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot
. (Join-Path $project 'build-common.ps1')
$jdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac', 'jar', 'jdeps')
$work = New-GameBuildDirectory -ProjectRoot $project -Purpose 'dev-launcher-test'
if (!$ClientJar) {
    $artifact = Join-Path $work 'artifact'
    & (Join-Path $project 'build-client.ps1') -JdkHome $jdk -OutputDirectory $artifact
    $ClientJar = Join-Path $artifact 'network-game.jar'
}
$ClientJar = (Resolve-Path -LiteralPath $ClientJar).Path
$classes = Join-Path $work 'classes'
Invoke-GameLauncherCompile -JdkHome $jdk -ProjectRoot $project -ClientClassPath $ClientJar -OutputPath $classes
$classPath = $classes, $ClientJar -join [IO.Path]::PathSeparator
& (Join-Path $jdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -cp $classPath -d $classes (Join-Path $PSScriptRoot 'DevClientLauncherTest.java')
if ($LASTEXITCODE -ne 0) { throw 'Development launcher test compilation failed.' }
Push-Location -LiteralPath $work
try {
    & (Join-Path $jdk 'bin/java.exe') '-Djava.awt.headless=true' -cp $classPath DevClientLauncherTest $ClientJar (Join-Path $work 'cache')
    if ($LASTEXITCODE -ne 0) { throw 'Development launcher test failed.' }
} finally {
    Pop-Location
}
