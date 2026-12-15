param(
    [string]$JdkHome,
    [string]$RuntimeHome,
    [string]$ServerHost,
    [ValidateRange(1, 65535)]
    [int]$Port,
    [string]$ServerFingerprint,
    [ValidateSet('5', '7', '8')]
    [string]$ProtocolVersion = '8',
    [ValidatePattern('\A[0-9]+\.[0-9]+\.[0-9]+\z')]
    [string]$AppVersion = '2.3.0',
    [switch]$ClientOnly,
    [switch]$DevClient,
    [switch]$ReleaseClient,
    [switch]$Zip,
    [switch]$Railway
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')
if ($DevClient -and $ProtocolVersion -ne '8') { throw 'The development update channel uses the default v8 client.' }
if ($DevClient -and $ReleaseClient) { throw 'Choose one launcher mode.' }
$hasLauncher = $DevClient -or $ReleaseClient
$applications = if ($ClientOnly -or $hasLauncher) { @('GameClient') } else { @('GameServer', 'GameClient') }
$clientSettings = @{}
foreach ($option in @('ServerHost', 'Port', 'ServerFingerprint')) {
    if ($PSBoundParameters.ContainsKey($option)) { $clientSettings[$option] = $PSBoundParameters[$option] }
}
if ($Railway) { $clientSettings = Get-GameRailwayClientSettings -ProjectRoot $PSScriptRoot -Overrides $clientSettings }
if ($clientSettings.ContainsKey('ServerHost') -and [Uri]::CheckHostName($clientSettings.ServerHost) -eq [UriHostNameType]::Unknown) {
    throw 'ServerHost must be a hostname or IP address.'
}
if ($clientSettings.ContainsKey('ServerFingerprint') -and $clientSettings.ServerFingerprint -notmatch '\A[a-fA-F0-9]{64}\z') {
    throw 'Expected a SHA-256 certificate fingerprint (64 hex characters).'
}

$packagingJdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('java', 'javac', 'jar', 'jpackage', 'keytool', 'jdeps')
$sqliteDriver = if ($applications -contains 'GameServer' -and $ProtocolVersion -ne '5') { Get-GameSqliteDriver -ProjectRoot $PSScriptRoot } else { $null }
if (!$RuntimeHome) {
    $installedRuntime = 'C:/Program Files/Android/Android Studio/jbr' # 이 개발 PC에 설치된 Java 21 런타임 후보이다.
    $RuntimeHome = if (Test-Path -LiteralPath (Join-Path $installedRuntime 'bin/keytool.exe')) { $installedRuntime } else { $packagingJdk }
}
$runtimePath = (Resolve-Path -LiteralPath $RuntimeHome).Path # 두 실행 파일에 각각 복사할 독립 런타임이다.
foreach ($requiredFile in @('bin/java.exe', 'bin/javaw.exe', 'bin/keytool.exe', 'release', 'legal/java.base/LICENSE')) {
    if (!(Test-Path -LiteralPath (Join-Path $runtimePath $requiredFile) -PathType Leaf)) {
        throw "Runtime is missing $requiredFile. A Java 21+ runtime including keytool and license notices is required."
    }
}
$runtimeRelease = Get-Content -LiteralPath (Join-Path $runtimePath 'release') -Raw # 동봉 런타임의 버전 정보다.
if ($runtimeRelease -notmatch 'JAVA_VERSION="(\d+)' -or [int]$Matches[1] -lt 21) {
    throw 'The bundled runtime must support Java 21 or newer.'
}
$buildPath = New-GameBuildDirectory -ProjectRoot $PSScriptRoot -Purpose 'package' # 이번 패키징의 중간 파일 폴더다.
$classesPath = Join-Path $buildPath 'classes' # 패키지에 포함할 컴파일 결과다.
$clientInput = Join-Path $buildPath 'client-input'
$javaTempPath = Join-Path $buildPath 'java-temp' # 임시 파일도 쓰기 가능한 프로젝트 안에 둔다.
$releaseName = '{0}-{1}' -f (Get-Date -Format 'yyyyMMdd-HHmmss'), ([guid]::NewGuid().ToString('N').Substring(0, 8)) # 기존 배포본을 덮어쓰지 않는 이름이다.
$distributionPath = Join-Path (Join-Path $PSScriptRoot 'dist') $releaseName # 두 독립 실행 파일의 배포 위치다.
Invoke-GameCompile -JdkHome $packagingJdk -ProjectRoot $PSScriptRoot -OutputPath $classesPath
New-Item -ItemType Directory -Path $clientInput, $distributionPath, $javaTempPath -ErrorAction Stop | Out-Null
$clientJar = Join-Path $clientInput 'network-game.jar'
if ($hasLauncher) {
    $bundled = Join-Path $clientInput 'client-base'
    $launcherClasses = Join-Path $buildPath 'launcher-classes'
    New-Item -ItemType Directory -Path $bundled, $launcherClasses | Out-Null
    $clientJar = Join-Path $bundled 'network-game.jar'
    Invoke-GameLauncherCompile -JdkHome $packagingJdk -ProjectRoot $PSScriptRoot -ClientClassPath $classesPath -OutputPath $launcherClasses
}
New-GameClientJar -JdkHome $packagingJdk -ClassesPath $classesPath -JarPath $clientJar -StagingPath (Join-Path $buildPath 'client-classes')
$clientJarHash = (Get-FileHash -LiteralPath $clientJar -Algorithm SHA256).Hash
if ($hasLauncher) {
    $launcherJar = if ($ReleaseClient) { 'release-launcher.jar' } else { 'dev-launcher.jar' }
    if ($ReleaseClient) {
        Set-Content -LiteralPath (Join-Path $launcherClasses 'release-client.sha256') -Value $clientJarHash.ToLowerInvariant() -Encoding ascii -NoNewline
    }
    New-GameJar -JdkHome $packagingJdk -ClassesPath $launcherClasses -JarPath (Join-Path $clientInput $launcherJar)
}
$serverInput = Join-Path $buildPath 'server-input'
$serverJar = Join-Path $serverInput 'network-game.jar'
if ($applications -contains 'GameServer') {
    New-Item -ItemType Directory -Path $serverInput | Out-Null
    New-GameJar -JdkHome $packagingJdk -ClassesPath $classesPath -JarPath $serverJar
    if ($sqliteDriver) { Copy-Item -LiteralPath $sqliteDriver -Destination $serverInput }
}

foreach ($application in $applications) {
    $applicationInput = if ($application -eq 'GameServer') { $serverInput } else { $clientInput }
    $mainClass = $application
    $mainJar = 'network-game.jar'
    if ($hasLauncher) {
        $mainClass = if ($ReleaseClient) { 'ReleaseClientLauncher' } else { 'DevClientLauncher' }
        $mainJar = $launcherJar
    }
    $packageArgs = @(
        "-J-Djava.io.tmpdir=$javaTempPath",
        '-J-Dstdout.encoding=UTF-8', '-J-Dstderr.encoding=UTF-8',
        '--type', 'app-image', '--name', $application,
        '--input', $applicationInput, '--main-jar', $mainJar, '--main-class', $mainClass,
        '--runtime-image', $runtimePath, '--dest', $distributionPath,
        '--temp', (Join-Path $buildPath "jpackage-$application"),
        '--app-version', $AppVersion, '--vendor', 'Network Game Project',
        '--java-options', '-Dfile.encoding=UTF-8',
        '--java-options', '-Xmx256m'
    ) # 프로그램별 진입점과 공통 런타임 옵션이다.
    if ($application -eq 'GameServer') { $packageArgs += @('--win-console', '--java-options', "-Dnetworkgame.protocolVersion=$ProtocolVersion") }
    if ($application -eq 'GameClient') {
        $packageArgs += @('--icon', (Join-Path $PSScriptRoot 'assets/ui/app/boogi-icon.ico'),
            '--description', 'The Binding of Boogi')
        if ($ProtocolVersion -eq '5') { $packageArgs += @('--arguments', '--legacy') }
        if ($ProtocolVersion -eq '7') { $packageArgs += @('--arguments', '--v7') }
        if ($clientSettings.ContainsKey('ServerHost')) { $packageArgs += @('--java-options', "-Dnetworkgame.host=$($clientSettings.ServerHost)") }
        if ($clientSettings.ContainsKey('Port')) { $packageArgs += @('--java-options', "-Dnetworkgame.port=$($clientSettings.Port)") }
        if ($clientSettings.ContainsKey('ServerFingerprint')) { $packageArgs += @('--java-options', "-Dnetworkgame.fingerprint=$($clientSettings.ServerFingerprint)") }
    }
    & (Join-Path $packagingJdk 'bin/jpackage.exe') @packageArgs
    if ($LASTEXITCODE -ne 0) { throw "$application packaging failed. Partial output remains at $distributionPath" }
    $imagePath = Join-Path $distributionPath $application # 생성된 프로그램 전체 폴더다.
    $expectedJar = if ($hasLauncher) { 'app/client-base/network-game.jar' } else { 'app/network-game.jar' }
    foreach ($expected in @("$application.exe", "app/$mainJar", $expectedJar, 'runtime/bin/java.exe', 'runtime/bin/javaw.exe', 'runtime/bin/keytool.exe', 'runtime/legal/java.base/LICENSE')) {
        if (!(Test-Path -LiteralPath (Join-Path $imagePath $expected) -PathType Leaf)) {
            throw "Missing packaged file: $application/$expected"
        }
    }
    if ($application -eq 'GameServer' -and $sqliteDriver -and
        !(Test-Path -LiteralPath (Join-Path $imagePath 'app/sqlite-jdbc.jar') -PathType Leaf)) {
        throw 'Missing packaged file: GameServer/app/sqlite-jdbc.jar'
    }
    & (Join-Path $imagePath 'runtime/bin/java.exe') -version
    if ($LASTEXITCODE -ne 0) { throw "$application bundled Java cannot start." }
    & (Join-Path $imagePath 'runtime/bin/keytool.exe') -help 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "$application bundled keytool cannot start." }
    if (($ClientOnly -or $ReleaseClient) -and !$DevClient -and $Railway -and $ProtocolVersion -eq '8') {
        $instructions = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'PLAY.txt') -Raw -Encoding UTF8
        [IO.File]::WriteAllText((Join-Path $imagePath '게임 안내.txt'), $instructions, [Text.UTF8Encoding]::new($true))
    } else {
        foreach ($document in @('README.md', 'RUN.md')) {
            Copy-Item -LiteralPath (Join-Path (Split-Path $PSScriptRoot) $document) -Destination (Join-Path $imagePath $document)
        }
    }
    @"
The bundled runtime is copied from a locally installed OpenJDK-based runtime.
Preserve runtime/legal and runtime/release when distributing this application.
Read those license and third-party notices for the actual runtime terms.
This build does not download or purchase Java, installers, hosting, or services.
Runtime upstream source projects:
https://github.com/JetBrains/JetBrainsRuntime
https://github.com/openjdk/jdk
The SOURCE field below identifies this runtime's upstream revision.
For redistribution, retain the applicable notices and make corresponding runtime sources available under their license.

$runtimeRelease
"@ | Set-Content -LiteralPath (Join-Path $imagePath 'RUNTIME-NOTICE.txt') -Encoding UTF8
}

$metadata = [ordered]@{
    createdAt = (Get-Date).ToString('o')
    javaTarget = 21
    runtimeRelease = $runtimeRelease.Trim()
    packagingJdkRelease = (Get-Content -LiteralPath (Join-Path $packagingJdk 'release') -Raw).Trim()
    jarSha256 = if ($applications -contains 'GameServer') { (Get-FileHash -LiteralPath $serverJar -Algorithm SHA256).Hash } else { $null }
    clientJarSha256 = $clientJarHash
    launcherJar = if ($hasLauncher) { $launcherJar } else { $null }
    launcherJarSha256 = if ($hasLauncher) { (Get-FileHash -LiteralPath (Join-Path $clientInput $launcherJar) -Algorithm SHA256).Hash } else { $null }
    sqliteJdbcSha256 = if ($sqliteDriver) { (Get-FileHash -LiteralPath $sqliteDriver -Algorithm SHA256).Hash } else { $null }
    sources = @(Get-GameJavaSources -ProjectRoot $PSScriptRoot | Sort-Object Name | ForEach-Object {
        [ordered]@{ name = $_.Name; sha256 = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash }
    })
} # 배포본의 런타임 및 소스 일치 여부를 확인하는 기록이다.
$metadata | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $distributionPath 'build-info.json') -Encoding UTF8
if ($Zip) {
    foreach ($application in $applications) {
        Compress-Archive -LiteralPath (Join-Path $distributionPath $application) -DestinationPath (Join-Path $distributionPath "$application.zip") -CompressionLevel Optimal
    }
}
Write-Output "Distribution: $distributionPath"
if ($applications -contains 'GameServer') { Write-Output "Server: $(Join-Path $distributionPath 'GameServer/GameServer.exe')" }
Write-Output "Client: $(Join-Path $distributionPath 'GameClient/GameClient.exe')"
