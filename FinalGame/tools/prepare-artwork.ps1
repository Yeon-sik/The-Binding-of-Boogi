$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
. (Join-Path $projectRoot 'build-common.ps1')

$work = New-GameBuildDirectory -ProjectRoot $projectRoot -Purpose 'artwork'
$workspace = Join-Path $work 'assets'
Copy-Item -LiteralPath (Join-Path $projectRoot 'assets') -Destination $workspace -Recurse
$artwork = Get-ChildItem -LiteralPath (Join-Path $projectRoot 'artwork') -Directory
foreach ($folder in $artwork) {
    Copy-Item -LiteralPath $folder.FullName -Destination $workspace -Recurse -Force
}
Write-Output $workspace
