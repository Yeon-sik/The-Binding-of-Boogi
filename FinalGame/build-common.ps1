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

function Get-ContractSources { # M0 공통 계약·스텁과 검사 도구(드라이버·계약 검사)의 소스 목록이다. 공통 파일이 바뀔 때만 수정한다.
    param([string]$ProjectRoot)
    $contract = @('ContractIds', 'GameModule', 'MatchPlan', 'MatchSetup', 'GameInput', 'GameSnapshot', 'DungeonLayout', 'GameDomainEvent',
        'StepResult', 'RewardGrant', 'VerifiedSnapshot', 'LobbySnapshot', 'GameScreen', 'PlayerOutfit', 'GameInputSink', 'TeamSignal', 'StubGameModule') # src의 A/B 공동 파일이다.
    $tools = @('GameModuleDriver', 'GameModuleChecker') # test의 A/B 공동 검사 도구다.
    $sources = @($contract | ForEach-Object { Join-Path $ProjectRoot "src/$_.java" })
    $sources += @($tools | ForEach-Object { Join-Path $ProjectRoot "test/$_.java" })
    return $sources
}

function Invoke-GameCompile { # Java 21 호환성과 모든 컴파일 경고를 검사한다.
    param([string]$JdkHome, [string]$ProjectRoot, [string]$OutputPath, [string[]]$ExtraSources = @())
    New-Item -ItemType Directory -Path $OutputPath -ErrorAction Stop | Out-Null
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'src') -Filter '*.java' | ForEach-Object FullName) # 실제 게임 소스 목록이다.
    $sources += $ExtraSources
    & (Join-Path $JdkHome 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $OutputPath @sources
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    # Copy runtime resources into the classpath for source and packaged runs.
    Copy-Item -LiteralPath (Join-Path $ProjectRoot 'assets/audio') -Destination (New-Item -ItemType Directory -Force -Path (Join-Path $OutputPath 'assets')).FullName -Recurse -Force
    $spriteRoot = Join-Path $ProjectRoot 'assets/sprites/pixel-grid-v2'
    $spriteFolders = @('movement', 'costumes', 'attack-v1/bodies', 'attack-v1/arms-front',
        'friends-monsters-v1/hansung-nyang-walk-v1', 'friends-monsters-v1/hansung-nyang-spit-v1',
        'friends-monsters-v1/white-chicken-walk-v2',
        'friends-monsters-v1/sangchi-run-v5')
    foreach ($spriteFolder in $spriteFolders) {
        $resourceTarget = Join-Path $OutputPath ('assets/sprites/pixel-grid-v2/' + $spriteFolder)
        New-Item -ItemType Directory -Force -Path $resourceTarget | Out-Null
        Get-ChildItem -LiteralPath (Join-Path $spriteRoot $spriteFolder) -Filter '*.png' -File |
            Where-Object {
                $_.BaseName -match '^(idle-)?(down|left|right|up)(-(0|1|2|3|drop-start|drop-mid|drop-end|idle))?$' -or
                $_.BaseName -match '^(run-)?(front|left|right|up)-[0-3]$' -or
                $_.BaseName -match '^spit-(front|up)$' -or
                $_.BaseName -in @('hoodie-mask', 'shell-mask', 'crown')
            } |
            ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $resourceTarget $_.Name)}
    }
    foreach ($projectilePng in @('paper-ball.png', 'paper-ball-sheet.png')) {
        Copy-Item -LiteralPath (Join-Path $spriteRoot ('attack-v1/' + $projectilePng)) -Destination (Join-Path $OutputPath ('assets/sprites/pixel-grid-v2/attack-v1/' + $projectilePng))
    }
    Copy-Item -LiteralPath (Join-Path $spriteRoot 'boogi-idle-64.png') -Destination (Join-Path $OutputPath 'assets/sprites/pixel-grid-v2')
    $dungeonArt = @(
        'dungeon-room-v1/room-tiles.png',
        'friends-monsters-v1/01-hansung-nyang.png',
        'bosses/vscode-v1/idle-front-128.png',
        'bosses/vscode-v1/walk/walk-front-sheet.png',
        'bosses/vscode-v1/hit/hit-front-sheet.png',
        'bosses/vscode-v1/death/death-front-sheet.png',
        'bosses/vscode-v1/death/death-sparks-sheet.png',
        'bosses/vscode-v1/attack/attack-front-sheet.png',
        'bosses/vscode-v1/attack/error-shot.png',
        'bosses/vscode-v1/slam/slam-front-sheet.png',
        'bosses/vscode-v1/slam/slam-left-arm-sheet.png',
        'bosses/vscode-v1/slam/slam-impact.png',
        'bosses/vscode-v1/slam/slam-warning-sheet.png',
        'bosses/vscode-v1/slam/slam-shockwave-sheet.png',
        'bosses/vscode-v1/sweep/sweep-front-sheet.png',
        'bosses/vscode-v1/sweep/sweep-warning-sheet.png',
        'bosses/vscode-v1/sweep/sweep-trail-sheet.png',
        'bosses/vscode-v1/sweep/sweep-flash.png',
        'bosses/claude-v1/hover/hover-front-sheet.png',
        'bosses/claude-v1/glide/glide-front-sheet.png',
        'bosses/claude-v1/attack/attack-front-sheet.png',
        'bosses/claude-v1/attack/charge-front-sheet.png',
        'bosses/claude-v1/attack/torn-note.png',
        'bosses/claude-v1/beam/beam-4dir-sheet.png',
        'bosses/claude-v1/beam/beam-4dir-effects-sheet.png',
        'bosses/claude-v1/slam/slam-front-sheet.png',
        'bosses/claude-v1/slam/slam-ground-sheet.png',
        'bosses/claude-v1/slam/patterns/slam-pulse-sheet.png',
        'bosses/claude-v1/hit/hit-front-sheet.png',
        'bosses/claude-v1/death/death-front-sheet.png',
        'bosses/claude-v1/phase2/hover-sheet.png',
        'bosses/claude-v1/phase2/glide-sheet.png',
        'bosses/claude-v1/phase2/paper-attack-sheet.png',
        'bosses/claude-v1/phase2/beam-4dir-sheet.png',
        'bosses/claude-v1/phase2/beam-effects-sheet.png',
        'bosses/claude-v1/phase2/slam-sheet.png',
        'bosses/claude-v1/phase2/hit-sheet.png',
        'bosses/claude-v1/phase2/transition-sheet.png',
        'bosses/claude-v1/phase2/orbit-back-sheet.png',
        'bosses/claude-v1/phase2/orbit-front-sheet.png',
        'bosses/claude-v1/phase2/transition-orbit-back-sheet.png',
        'bosses/claude-v1/phase2/transition-orbit-front-sheet.png'
    )
    foreach ($relativePath in $dungeonArt) {
        $destination = Join-Path $OutputPath "assets/sprites/pixel-grid-v2/$relativePath"
        New-Item -ItemType Directory -Force -Path (Split-Path $destination) | Out-Null
        Copy-Item -LiteralPath (Join-Path $spriteRoot $relativePath) -Destination $destination
    }
    $itemTarget = Join-Path $OutputPath 'assets/sprites/pixel-grid-v2/items'
    New-Item -ItemType Directory -Path $itemTarget -Force | Out-Null
    Get-ChildItem -LiteralPath (Join-Path $spriteRoot 'items') -Filter '*.png' -File | ForEach-Object {
        Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $itemTarget $_.Name)
    }
    foreach ($partsFolder in @('sprites/pixel-grid-v2/room-doors-v1/parts', 'ui/concepts/dungeon-map-v1/parts', 'ui/concepts/ingame-chat-v1/parts')) {
        $sourceParts = Join-Path $ProjectRoot "assets/$partsFolder"
        $targetParts = Join-Path $OutputPath "assets/$partsFolder"
        New-Item -ItemType Directory -Force -Path $targetParts | Out-Null
        Get-ChildItem -LiteralPath $sourceParts -Filter '*.png' -File | ForEach-Object {
            Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $targetParts $_.Name)
        }
    }
    $fontTarget = Join-Path $OutputPath 'assets/fonts/galmuri'
    New-Item -ItemType Directory -Path $fontTarget -Force | Out-Null
    foreach ($fontFile in @('Galmuri11-Bold.ttf', 'OFL.md')) {
        Copy-Item -LiteralPath (Join-Path $ProjectRoot "assets/fonts/galmuri/$fontFile") -Destination $fontTarget
    }
    $menuArt = @(
        'game-hud-v1/hud-sheet.png',
        'scene-layers-v1/dungeon-background.png',
        'scene-layers-v1/entrance/lamp-glow.png',
        'scene-layers-v1/entrance/boogi-shadow.png',
        'scene-layers-v1/entrance/lamp-on.png',
        'scene-layers-v1/entrance/lamp-dim.png',
        'scene-layers-v1/entrance/lamp-off.png',
        'scene-layers-v1/memo-board.png',
        'scene-layers-v1/notes/lower-note.png',
        'scene-layers-v1/notes/menu-paper.png',
        'scene-layers-v1/notes/school-note.png',
        'scene-layers-v1/notes/side-note.png',
        'scene-layers-v1/title/title-sheet.png',
        'buttons-v1/button-sheet.png',
        'buttons-v1/icon-motion/button-base-sheet.png',
        'buttons-v1/icon-motion/icon-sheet.png',
        'drawing-motion-v1/drawing-sheet.png',
        'rooms-v1/popup-parts.png',
        'rooms-v1/drawings/paper-drawing-sheet.png'
    )
    foreach ($relativePath in $menuArt) {
        $asset = "assets/ui/concepts/$relativePath"
        $destination = Join-Path $OutputPath $asset
        New-Item -ItemType Directory -Force -Path (Split-Path $destination) | Out-Null
        Copy-Item -LiteralPath (Join-Path $ProjectRoot $asset) -Destination $destination
    }
}

function Invoke-GameLauncherCompile {
    param([string]$JdkHome, [string]$ProjectRoot, [string]$ClientClassPath, [string]$OutputPath)
    New-Item -ItemType Directory -Path $OutputPath -Force | Out-Null
    $sources = (Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'launcher') -Filter '*.java').FullName
    & (Join-Path $JdkHome 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -cp $ClientClassPath -d $OutputPath @sources
    if ($LASTEXITCODE -ne 0) { throw 'Development launcher compilation failed.' }
    $fontRoot = New-Item -ItemType Directory -Path (Join-Path $OutputPath 'assets/fonts') -Force
    Copy-Item -LiteralPath (Join-Path $ProjectRoot 'assets/fonts/galmuri') -Destination $fontRoot.FullName -Recurse -Force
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
