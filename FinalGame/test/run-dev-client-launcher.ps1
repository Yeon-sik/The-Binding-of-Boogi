param([string]$JdkHome, [string]$ClientJar, [switch]$VerifyGitHub)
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
& (Join-Path $jdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -cp $classPath -d $classes (Join-Path $project 'src/test/java/launcher/DevClientLauncherTest.java')
if ($LASTEXITCODE -ne 0) { throw 'Development launcher test compilation failed.' }
Push-Location -LiteralPath $work
try {
    & (Join-Path $jdk 'bin/java.exe') '-Djava.awt.headless=true' -cp $classPath DevClientLauncherTest $ClientJar (Join-Path $work 'cache')
    if ($LASTEXITCODE -ne 0) { throw 'Development launcher test failed.' }
    if ($VerifyGitHub) {
        $lookup = & (Join-Path $jdk 'bin/java.exe') -cp $classPath DevClientLauncherTest --live-update $work
        if ($LASTEXITCODE -ne 0) { throw 'Live launcher lookup failed.' }
        $runId, $commit = $lookup -split '\s+'
        $run = gh api --hostname github.com "repos/Yeon-sik/The-Binding-of-Boogi/actions/runs/$runId" | ConvertFrom-Json
        if ($LASTEXITCODE -ne 0 -or $run.event -ne 'push' -or $run.head_branch -ne 'main' -or
                $run.conclusion -ne 'success' -or $run.head_sha -ne $commit -or $run.path -ne '.github/workflows/client-dev.yml') {
            throw "Launcher selected an unexpected workflow run: $lookup"
        }
        Write-Host "PASS: live launcher selected successful main build $runId ($commit)"
    }
} finally {
    Pop-Location
}
