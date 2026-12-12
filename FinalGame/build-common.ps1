Set-StrictMode -Version Latest
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$OutputEncoding = [Text.UTF8Encoding]::new($false) # Java와 PowerShell 사이의 한글 출력 인코딩이다.

function Resolve-GameJdk { # 필요한 Java 도구가 설치된 JDK 경로를 찾는다.
    param(
        [string]$JdkHome,
        [string[]]$RequiredTools = @('java', 'javac', 'keytool')
    )

    $candidates = @() # 명시한 경로를 우선하는 JDK 후보 목록이다.
    if ($JdkHome) {
        $candidates = @($JdkHome)
    } else {
        if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
        $compiler = Get-Command javac.exe -ErrorAction SilentlyContinue # PATH에서 찾은 컴파일러다.
        if ($compiler) { $candidates += Split-Path (Split-Path $compiler.Source) }
        $candidates += @(Get-ChildItem -Path (Join-Path $env:USERPROFILE '.jdks') -Directory -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | ForEach-Object FullName)
        $candidates += @(Get-ChildItem -Path 'C:/Program Files/Java' -Directory -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | ForEach-Object FullName)
        $candidates += 'C:/Program Files/Android/Android Studio/jbr'
    }

    foreach ($candidate in $candidates | Select-Object -Unique) { # 후보별 도구와 Java 버전을 검증한다.
        $complete = $true # 모든 필수 도구를 갖춘 후보인지 표시한다.
        foreach ($tool in $RequiredTools) {
            if (!(Test-Path -LiteralPath (Join-Path $candidate "bin/$tool.exe") -PathType Leaf)) {
                $complete = $false
                break
            }
        }
        if (!$complete) { continue }
        $version = & (Join-Path $candidate 'bin/javac.exe') --version 2>&1 # Java 21 이상인지 확인한다.
        if ($LASTEXITCODE -eq 0 -and "$version" -match '^javac (\d+)' -and [int]$Matches[1] -ge 21) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    throw "A local JDK 21+ with $($RequiredTools -join ', ') is required. Pass -JdkHome explicitly; nothing is downloaded."
}

function Get-GameSqliteDriver {
    param([string]$ProjectRoot)
    $dependency = Get-Content -LiteralPath (Join-Path $ProjectRoot 'sqlite-jdbc.properties') -Raw | ConvertFrom-StringData
    $cacheDirectory = Join-Path $ProjectRoot 'build/dependencies'
    $driver = Join-Path $cacheDirectory 'sqlite-jdbc.jar'
    if ((Test-Path -LiteralPath $driver -PathType Leaf) -and
        (Get-FileHash -LiteralPath $driver -Algorithm SHA256).Hash -eq $dependency.SQLITE_JDBC_SHA256) {
        return $driver
    }
    New-Item -ItemType Directory -Path $cacheDirectory -Force | Out-Null
    $download = Join-Path $cacheDirectory ("sqlite-" + [guid]::NewGuid().ToString('N') + '.tmp')
    try {
        Invoke-WebRequest -UseBasicParsing -Uri $dependency.SQLITE_JDBC_URL -OutFile $download -TimeoutSec 60
        if ((Get-FileHash -LiteralPath $download -Algorithm SHA256).Hash -ne $dependency.SQLITE_JDBC_SHA256) {
            throw 'SQLite JDBC download failed SHA-256 verification.'
        }
        Move-Item -LiteralPath $download -Destination $driver -Force
    } finally {
        if (Test-Path -LiteralPath $download -PathType Leaf) { Remove-Item -LiteralPath $download }
    }
    return $driver
}

function Get-GameServerClassPath {
    param([string]$ProjectRoot, [string]$ClassesPath)
    return ($ClassesPath, (Get-GameSqliteDriver -ProjectRoot $ProjectRoot) -join [IO.Path]::PathSeparator)
}

function New-GameBuildDirectory { # 기존 출력과 겹치지 않는 작업 폴더를 만든다.
    param([string]$ProjectRoot, [string]$Purpose)
    $name = '{0}-{1}-{2}' -f $Purpose, (Get-Date -Format 'yyyyMMdd-HHmmss'), ([guid]::NewGuid().ToString('N').Substring(0, 8)) # 작업별 고유 이름이다.
    $buildPath = Join-Path (Join-Path $ProjectRoot 'build') $name # 이 작업이 소유하는 빌드 폴더다.
    New-Item -ItemType Directory -Path $buildPath -ErrorAction Stop | Out-Null
    return $buildPath
}

function Get-GameRailwayClientSettings {
    param([string]$ProjectRoot, [hashtable]$Overrides = @{})

    $variableNames = [ordered]@{
        ServerHost = 'NETWORK_GAME_HOST'
        Port = 'NETWORK_GAME_PORT'
        ServerFingerprint = 'NETWORK_GAME_SERVER_FINGERPRINT'
    }
    $originalValues = @{}
    foreach ($name in $variableNames.Values) {
        $originalValues[$name] = [Environment]::GetEnvironmentVariable($name)
    }

    $configPath = Join-Path $ProjectRoot '.env.railway.ps1'
    try {
        if ($Overrides.Count -lt $variableNames.Count -and (Test-Path -LiteralPath $configPath -PathType Leaf)) {
            & $configPath | Out-Null
        }
        $settings = @{}
        foreach ($option in $variableNames.Keys) {
            $name = $variableNames[$option]
            $value = if ($Overrides.ContainsKey($option)) { $Overrides[$option] } else { [Environment]::GetEnvironmentVariable($name) }
            if ([string]::IsNullOrWhiteSpace($value)) { throw "Set $name in $configPath or the environment, or pass -$option." }
            $settings[$option] = ([string]$value).Trim()
        }
        $port = 0
        if (![int]::TryParse($settings.Port, [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
            throw 'NETWORK_GAME_PORT must be a whole number from 1 to 65535.'
        }
        $settings.Port = $port
        return $settings
    } finally {
        foreach ($name in $originalValues.Keys) {
            if ($null -eq $originalValues[$name]) { Remove-Item -LiteralPath "Env:$name" -ErrorAction SilentlyContinue }
            else { [Environment]::SetEnvironmentVariable($name, $originalValues[$name]) }
        }
    }
}

function Get-GameJavaSources {
    param(
        [string]$ProjectRoot,
        [ValidateSet('main', 'launcher', 'preview', 'test')]
        [string]$SourceSet = 'main'
    )
    # 기능별 폴더 전체를 이 소스 집합의 소스로 읽는다.
    Get-ChildItem -LiteralPath (Join-Path $ProjectRoot "src/$SourceSet/java") -Filter '*.java' -File -Recurse |
        Sort-Object FullName
}

function Get-ContractSources {
    param([string]$ProjectRoot)
    # 공통 계약과 스텁, 드라이버만 모아 네트워크 없이 게임 모듈을 검사한다.
    $api = Join-Path $ProjectRoot 'src/main/java/game/api'
    $support = Join-Path $ProjectRoot 'src/test/java/support'
    (Get-ChildItem -LiteralPath $api -Filter '*.java' -File).FullName
    foreach ($name in @('StubGameModule', 'GameModuleDriver', 'GameModuleChecker')) {
        Join-Path $support "$name.java"
    }
}

function Invoke-GameCompile {
    param([string]$JdkHome, [string]$ProjectRoot, [string]$OutputPath, [string[]]$ExtraSources = @())
    New-Item -ItemType Directory -Path $OutputPath -ErrorAction Stop | Out-Null
    $sources = @((Get-GameJavaSources -ProjectRoot $ProjectRoot).FullName) + $ExtraSources
    & (Join-Path $JdkHome 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $OutputPath @sources
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }

    # assets에는 게임에서 배포할 리소스만 있다. 제작 원본은 artwork에 둔다.
    Copy-Item -LiteralPath (Join-Path $ProjectRoot 'assets') -Destination $OutputPath -Recurse
}

function Invoke-GameLauncherCompile {
    param([string]$JdkHome, [string]$ProjectRoot, [string]$ClientClassPath, [string]$OutputPath)
    New-Item -ItemType Directory -Path $OutputPath -Force | Out-Null
    $sources = @((Get-GameJavaSources -ProjectRoot $ProjectRoot -SourceSet launcher).FullName)
    & (Join-Path $JdkHome 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -cp $ClientClassPath -d $OutputPath @sources
    if ($LASTEXITCODE -ne 0) { throw 'Development launcher compilation failed.' }
    $fontRoot = New-Item -ItemType Directory -Path (Join-Path $OutputPath 'assets/fonts') -Force
    Copy-Item -LiteralPath (Join-Path $ProjectRoot 'assets/fonts/galmuri') -Destination $fontRoot.FullName -Recurse -Force
    $iconRoot = New-Item -ItemType Directory -Path (Join-Path $OutputPath 'assets/ui/app') -Force
    Copy-Item -LiteralPath (Join-Path $ProjectRoot 'assets/ui/app/boogi-icon.png') -Destination $iconRoot.FullName
}

function New-GameJar {
    param([string]$JdkHome, [string]$ClassesPath, [string]$JarPath)
    & (Join-Path $JdkHome 'bin/jar.exe') --create --file $JarPath -C $ClassesPath .
    if ($LASTEXITCODE -ne 0) { throw "JAR creation failed: $JarPath" }
}

function New-GameClientJar {
    param([string]$JdkHome, [string]$ClassesPath, [string]$JarPath, [string]$StagingPath)

    # Follow client bytecode dependencies and keep each reachable class with its nested classes.
    $classFiles = @(Get-ChildItem -LiteralPath $ClassesPath -Filter '*.class' -File)
    $groups = $classFiles | Group-Object -AsHashTable -AsString -Property { $_.BaseName.Split('$')[0] }
    $dependencies = @{}
    $analysis = @(& (Join-Path $JdkHome 'bin/jdeps.exe') -verbose:class -filter:none $ClassesPath)
    if ($LASTEXITCODE -ne 0) { throw 'Client dependency analysis failed.' }
    foreach ($line in $analysis) {
        if ($line -match '^\s+(\S+)\s+->\s+(\S+)\s+') {
            $sourceClass = $Matches[1].Split('$')[0]
            $targetClass = $Matches[2].Split('$')[0]
            if ($groups.ContainsKey($sourceClass) -and $groups.ContainsKey($targetClass)) {
                if (!$dependencies.ContainsKey($sourceClass)) { $dependencies[$sourceClass] = [Collections.Generic.HashSet[string]]::new() }
                [void]$dependencies[$sourceClass].Add($targetClass)
            }
        }
    }
    if (!$dependencies.ContainsKey('GameClient')) { throw 'No bytecode dependencies were found for GameClient.' }

    New-Item -ItemType Directory -Path $StagingPath -ErrorAction Stop | Out-Null
    $visited = [Collections.Generic.HashSet[string]]::new()
    $pending = [Collections.Generic.Queue[string]]::new()
    $pending.Enqueue('GameClient')
    while ($pending.Count -gt 0) {
        $class = $pending.Dequeue()
        if (!$visited.Add($class)) { continue }
        foreach ($file in $groups[$class]) { Copy-Item -LiteralPath $file.FullName -Destination $StagingPath }
        foreach ($target in $dependencies[$class]) { $pending.Enqueue($target) }
    }
    foreach ($serverClass in @('GameServer', 'GameWorld', 'RoomService', 'RoomRuntime', 'AuthService', 'SqliteUserStore', 'SqliteMatchStore')) {
        if ($visited.Contains($serverClass)) { throw "Client JAR depends on server-only class: $serverClass" }
    }
    Copy-Item -LiteralPath (Join-Path $ClassesPath 'assets') -Destination $StagingPath -Recurse
    New-GameJar -JdkHome $JdkHome -ClassesPath $StagingPath -JarPath $JarPath
}
