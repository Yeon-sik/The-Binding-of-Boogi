param()
$ErrorActionPreference = 'Stop'

$atlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Raw | ConvertFrom-Json
$buttonAtlasPath = Join-Path $PSScriptRoot $atlas.buttonAtlas
$buttonAtlas = Get-Content -LiteralPath $buttonAtlasPath -Raw | ConvertFrom-Json
$scale = $buttonAtlas.previewScale
if ($atlas.rows.Count -ne $buttonAtlas.buttons.Count -or
    $atlas.loopDurationMs -ne $atlas.sequence.Count * $atlas.frameDurationMs) {
    throw 'Icon rows or loop timing do not match the atlas.'
}

Add-Type -AssemblyName System.Drawing
$references = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($dependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $references += [System.Reflection.Assembly]::Load($dependency).Location
}

$source = @(
    'using System; using System.Drawing; using System.Drawing.Imaging; using System.Drawing.Text; using System.IO; using System.Text;'
    Get-Content -LiteralPath (Join-Path (Split-Path -Parent $buttonAtlasPath) 'button-art.cs') -Raw
    Get-Content -LiteralPath (Join-Path $PSScriptRoot 'icon-motion.cs') -Raw
    Get-Content -LiteralPath (Join-Path $PSScriptRoot '../../animation-gif.cs') -Raw
) -join [Environment]::NewLine
Add-Type -ReferencedAssemblies $references -TypeDefinition $source

$icons = for ($row = 0; $row -lt $atlas.rows.Count; $row++) {
    $icon = $atlas.rows[$row]
    $button = $buttonAtlas.buttons[$row]
    if ($icon.id -ne $button.id -or $button.position[0] % $scale -ne 0 -or $button.position[1] % $scale -ne 0) {
        throw "Invalid base sheet row or position for $($icon.id)."
    }
    $tint = $button.previewState
    if ($tint -eq 'normal') { $tint = $button.tone }
    $rgb = [Convert]::ToInt32($atlas.tint.$tint.TrimStart('#'), 16)
    $bounds = [int[]]@(
        $button.position[0] / $scale
        $button.position[1] / $scale
        $button.width
        $button.height
    )
    $poses = [string[][]]@(foreach ($pose in $icon.poses) { ,([string[]]$pose) })
    [BoogiIconMotion+IconRow]::new($icon.id, $button.screen, $button.previewState, $bounds,
        [int[]]$icon.buttonOffset, $rgb, $icon.phase, $poses)
}

$motion = [BoogiIconMotion]::new(
    (Join-Path $PSScriptRoot $atlas.iconSheet), (Join-Path $PSScriptRoot $atlas.preview),
    [int[]]$atlas.frameSize, [int[]]$atlas.cell, [int[]]$atlas.origin,
    $atlas.frameCount, [int[]]$atlas.sequence, $atlas.frameDurationMs, $atlas.pressedOffsetY
)
$baseSheet = [System.Drawing.Bitmap]::new((Join-Path $PSScriptRoot $atlas.baseSheet))
try {
    $motion.Save($baseSheet, [BoogiIconMotion+IconRow[]]$icons, [string[]]$buttonAtlas.states,
        [int[]]$buttonAtlas.cell, [int[]]$buttonAtlas.origin, $scale)
} finally {
    $baseSheet.Dispose()
}
