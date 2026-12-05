param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$projectRoot = Split-Path $PSScriptRoot
$testJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac', 'jdeps')
$testBuild = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'mvp-game-test'
$classes = Join-Path $testBuild 'classes'
New-Item -ItemType Directory -Path $classes -ErrorAction Stop | Out-Null
# B 전용 검사. 공통 계약·검사 도구와 B의 Mvp* 파일만 컴파일한다.
# B 코드가 v5 클래스(GameRules, GameWorld 등)나 A의 파일을 참조하면 여기서 컴파일 오류가 난다.
$coopRoot = Join-Path $projectRoot 'src/main/java/game/coop'
$coopTests = Join-Path $projectRoot 'src/test/java/coop'
$bSources = @(Get-ChildItem -LiteralPath $coopRoot -Filter '*.java' -File -Recurse)
$testFiles = @(Get-ChildItem -LiteralPath $coopTests -Filter '*.java' -File -Recurse)
$bTests = @($testFiles | Where-Object Name -like 'Mvp*Test.java' | Sort-Object Name | ForEach-Object BaseName)
$sources = @(Get-ContractSources -ProjectRoot $projectRoot) + @(
    $bSources + $testFiles | ForEach-Object FullName
    Get-GameJavaSources -ProjectRoot $projectRoot -SourceSet preview | ForEach-Object FullName
)
& (Join-Path $testJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'B game compilation failed. B files may use only shared contract types and Mvp* files.' }
# java.net·javax.net은 java.base에 포함되므로 모듈 제한과 별도로 B의 모든 클래스(내부 클래스 포함)를 검사한다.
$bClasses = @(Get-ChildItem -LiteralPath $classes -Filter 'Mvp*.class' | ForEach-Object FullName)
if ($bClasses.Count -gt 0) {
    $dependencies = @(& (Join-Path $testJdk 'bin/jdeps.exe') '-verbose:class' '-filter:none' '--class-path' $classes @bClasses)
    if ($LASTEXITCODE -ne 0) { throw 'B dependency analysis failed.' }
    $network = @($dependencies | Where-Object { $_ -match '->\s+(?:java\.net|javax\.net)\.' })
    if ($network.Count -gt 0) {
        throw "B networking dependency is forbidden: $($network -join [Environment]::NewLine)"
    }
}
if ($bTests.Count -eq 0) {
    Write-Output 'No B tests yet (FinalGame/src/test/java/coop). Compiled the shared contract and cooperative game sources only.'
}
foreach ($test in $bTests) {
    # 서버 게임 모듈 검사는 java.base만으로 실행해 Swing·SQL 의존을 막는다. 화면 검사(*ScreenTest)만 headless Swing을 허용한다.
    if ($test -like '*ScreenTest') {
        $javaArgs = @('--limit-modules=java.desktop', '-Djava.awt.headless=true', '-cp', $classes, $test)
    } else {
        $javaArgs = @('--limit-modules=java.base', '-cp', $classes, $test)
    }
    & (Join-Path $testJdk 'bin/java.exe') @javaArgs
    if ($LASTEXITCODE -ne 0) { throw "B test failed: $test" }
}
Write-Output "Compiled classes: $classes"
