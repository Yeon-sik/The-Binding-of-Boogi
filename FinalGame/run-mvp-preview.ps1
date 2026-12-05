param([string]$JdkHome, [string]$RoomTemplate, [switch]$Boss, [switch]$Claude, [switch]$Items)
$ErrorActionPreference = 'Stop'
$previewCount = @(@($Boss, $Claude, $Items) | Where-Object { $_ }).Count
if ($previewCount -gt 1 -or ($previewCount -gt 0 -and ![string]::IsNullOrWhiteSpace($RoomTemplate))) { throw 'Use one of -Boss, -Claude, -Items or -RoomTemplate.' }
. (Join-Path $PSScriptRoot 'build-common.ps1')
$previewJdk = Resolve-GameJdk -JdkHome $JdkHome
$previewBuild = New-GameBuildDirectory -ProjectRoot $PSScriptRoot -Purpose 'mvp-preview'
$classes = Join-Path $previewBuild 'classes'
New-Item -ItemType Directory -Path $classes -ErrorAction Stop | Out-Null
# B 파일과 공통 계약만으로 실행한다. A의 서버·계정·전송 코드가 필요 없다.
$sources = @(Get-ContractSources -ProjectRoot $PSScriptRoot)
$coopRoot = Join-Path $PSScriptRoot 'src/main/java/game/coop'
$sources += @(Get-ChildItem -LiteralPath $coopRoot -Filter '*.java' -File -Recurse | ForEach-Object FullName)
$sources += (Get-GameJavaSources -ProjectRoot $PSScriptRoot -SourceSet preview).FullName
& (Join-Path $previewJdk 'bin/javac.exe') --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'B preview compilation failed.' }
$assets = Join-Path $PSScriptRoot 'assets'
$previewArgs = @('-Dfile.encoding=UTF-8', "-Dmvp.assets=$assets", '-cp', $classes, 'MvpLocalPreview')
if (![string]::IsNullOrWhiteSpace($RoomTemplate)) { $previewArgs += $RoomTemplate.Trim() }
if ($Boss) { $previewArgs += '--boss' }
if ($Claude) { $previewArgs += '--claude' }
if ($Items) { $previewArgs += '--items' }
& (Join-Path $previewJdk 'bin/java.exe') @previewArgs
if ($LASTEXITCODE -ne 0) { throw 'B preview failed.' }
