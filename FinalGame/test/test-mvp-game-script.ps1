param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac', 'jdeps')
$fixture = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'mvp-script-test'
$fixtureSrc = Join-Path $fixture 'src/main/java/game/coop'
$fixtureTests = Join-Path $fixture 'src/test/java/coop'
$fixtureScripts = Join-Path $fixture 'test'
$fixturePreview = Join-Path $fixture 'src/preview/java'
New-Item -ItemType Directory -Path $fixtureSrc, $fixtureTests, $fixtureScripts, $fixturePreview -ErrorAction Stop | Out-Null
# 실제 B 파일을 건드리지 않고 같은 실행 스크립트와 경로를 격리된 프로젝트에 복제한다.
Copy-Item -LiteralPath (Join-Path $projectRoot 'build-common.ps1') -Destination $fixture
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'run-mvp-game.ps1') -Destination $fixtureScripts
foreach ($source in @(Get-ContractSources -ProjectRoot $projectRoot)) {
    $relative = $source.Substring($projectRoot.Length + 1)
    $destination = Join-Path $fixture $relative
    New-Item -ItemType Directory -Path (Split-Path $destination -Parent) -Force | Out-Null
    Copy-Item -LiteralPath $source -Destination $destination
}
$main = @'
public final class MvpDependencyTest {
    public static void main(String[] args) {
        if (MvpDependency.value() != 42) { throw new AssertionError("Fixture did not run"); }
    }
}
'@
[IO.File]::WriteAllText((Join-Path $fixtureTests 'MvpDependencyTest.java'), $main, [Text.UTF8Encoding]::new($false))
$cases = @(
    @{ Name = 'ordinary B code'; Dependency = ''; Method = 'static int count() { return java.util.List.of(1).size(); }' },
    @{ Name = 'java.net in an uncalled method'; Dependency = 'java.net.Socket'; Method = 'static Object socket() { return new java.net.Socket(); }' },
    @{ Name = 'javax.net in an uncalled method'; Dependency = 'javax.net.ssl.SSLSocketFactory'; Method = 'static Object socket() { return javax.net.ssl.SSLSocketFactory.getDefault(); }' }
)
foreach ($case in $cases) {
    $body = 'public final class MvpDependency { public static int value() { return 42; } ' + $case.Method + ' }'
    [IO.File]::WriteAllText((Join-Path $fixtureSrc 'MvpDependency.java'), $body, [Text.UTF8Encoding]::new($false))
    $failure = $null
    try { & (Join-Path $fixtureScripts 'run-mvp-game.ps1') -JdkHome $testJdk | Out-Null }
    catch { $failure = $_.Exception.Message }
    if ($case.Dependency) {
        if (!$failure -or !$failure.Contains('B networking dependency is forbidden') -or !$failure.Contains($case.Dependency)) {
            throw "Expected networking dependency rejection for $($case.Name), got: $failure"
        }
    } elseif ($failure) {
        throw "Ordinary B code must pass: $failure"
    }
    Write-Output "[PASS] B script: $($case.Name)"
}
Write-Output "ALL B SCRIPT TESTS PASSED: $($cases.Count) cases"
