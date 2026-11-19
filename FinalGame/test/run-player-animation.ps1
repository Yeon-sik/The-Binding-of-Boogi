param([string]$JdkHome, [switch]$WriteAssets)
$ErrorActionPreference='Stop'
. (Join-Path (Split-Path $PSScriptRoot) 'build-common.ps1')
$boogiProjectRoot=Split-Path $PSScriptRoot
$boogiTestJdk=Resolve-GameJdk -JdkHome $JdkHome
$boogiTestBuild=New-GameBuildDirectory -ProjectRoot $boogiProjectRoot -Purpose 'player-animation-test'
$boogiTestClasses=Join-Path $boogiTestBuild 'classes'
Invoke-GameCompile -JdkHome $boogiTestJdk -ProjectRoot $boogiProjectRoot -OutputPath $boogiTestClasses -ExtraSources @((Join-Path $PSScriptRoot 'networkgame/client/view/PlayerAnimationAcceptanceTest.java'))
$boogiTestArgs=@('-Djava.awt.headless=true','-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-Dstderr.encoding=UTF-8','-cp',$boogiTestClasses,'networkgame.client.view.PlayerAnimationAcceptanceTest',$boogiTestBuild,(Join-Path $boogiProjectRoot 'assets/sprites/pixel-grid-v2'))
if($WriteAssets){$boogiTestArgs += '--write-assets'}
& (Join-Path $boogiTestJdk 'bin/java.exe') @boogiTestArgs
if($LASTEXITCODE -ne 0){throw 'Player animation acceptance test failed.'}
if($WriteAssets){
    & (Join-Path $boogiProjectRoot 'assets/sprites/pixel-grid-v2/export-grid.ps1') -WalkingOnly
    foreach($boogiPreview in @('move-attack-preview.gif','movement-attack-comparison.png')){
        Copy-Item -LiteralPath (Join-Path $boogiTestBuild $boogiPreview) -Destination (Join-Path $boogiProjectRoot ('assets/sprites/pixel-grid-v2/attack-v1/'+$boogiPreview))
    }
}
Write-Output "PlayerAnimationArtifacts=$boogiTestBuild"
