param([string]$JdkHome, [switch]$WriteAssets)
$ErrorActionPreference='Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$boogiProjectRoot=Split-Path $PSScriptRoot
$boogiTestJdk=Resolve-GameJdk -JdkHome $JdkHome
$boogiTestBuild=New-GameBuildDirectory -ProjectRoot $boogiProjectRoot -Purpose 'player-animation-test'
$boogiTestClasses=Join-Path $boogiTestBuild 'classes'
Invoke-GameCompile -JdkHome $boogiTestJdk -ProjectRoot $boogiProjectRoot -OutputPath $boogiTestClasses -ExtraSources @((Join-Path $boogiProjectRoot 'src/test/java/legacy/PlayerAnimationAcceptanceTest.java'))
$artwork = Join-Path $boogiProjectRoot 'artwork/sprites/pixel-grid-v2'
$spriteWorkspace = if ($WriteAssets) {
    $workspace = & (Join-Path $boogiProjectRoot 'tools/prepare-artwork.ps1')
    Join-Path $workspace 'sprites/pixel-grid-v2'
} else { $artwork }
$boogiTestArgs=@('-Djava.awt.headless=true','-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-Dstderr.encoding=UTF-8','-cp',$boogiTestClasses,'PlayerAnimationAcceptanceTest',$boogiTestBuild,$spriteWorkspace)
if($WriteAssets){$boogiTestArgs += '--write-assets'}
& (Join-Path $boogiTestJdk 'bin/java.exe') @boogiTestArgs
if($LASTEXITCODE -ne 0){throw 'Player animation acceptance test failed.'}
if($WriteAssets){
    & (Join-Path $spriteWorkspace 'export-grid.ps1') -WalkingOnly

    $runtimeMovement = Join-Path $boogiProjectRoot 'assets/sprites/pixel-grid-v2/movement'
    foreach ($frame in (Get-ChildItem -LiteralPath $runtimeMovement -Filter '*.png' -File)) {
        Copy-Item -LiteralPath (Join-Path $spriteWorkspace "movement/$($frame.Name)") -Destination $frame.FullName
    }
    $grids = Get-ChildItem -LiteralPath (Join-Path $spriteWorkspace 'source/movement-grids') -Filter '*.grid.txt' -File
    Copy-Item -LiteralPath $grids.FullName -Destination (Join-Path $artwork 'source/movement-grids')
    foreach ($preview in @('walk-sheet.png', 'walk-sheet-4x.png', 'walk-preview.gif')) {
        Copy-Item -LiteralPath (Join-Path $spriteWorkspace "movement/$preview") -Destination (Join-Path $artwork 'movement')
    }
    foreach ($preview in @('move-attack-preview.gif', 'movement-attack-comparison.png')) {
        Copy-Item -LiteralPath (Join-Path $boogiTestBuild $preview) -Destination (Join-Path $artwork 'attack-v1')
    }
}
Write-Output "PlayerAnimationArtifacts=$boogiTestBuild"
