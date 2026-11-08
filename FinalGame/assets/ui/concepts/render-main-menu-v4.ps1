$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$fontFile=Join-Path $PSScriptRoot '../../fonts/galmuri/Galmuri11-Bold.ttf'
$backgroundFile=Join-Path $PSScriptRoot 'main-menu-v4-background.png'
$outputFile=Join-Path $PSScriptRoot 'main-menu-v4.png'
$board=[System.Drawing.Bitmap]::new([System.IO.Path]::GetFullPath($backgroundFile))
$collection=[System.Drawing.Text.PrivateFontCollection]::new()
$collection.AddFontFile([System.IO.Path]::GetFullPath($fontFile))
$family=$collection.Families[0]
if($family.Name -ne 'Galmuri11 Bold') { throw 'Expected the original Galmuri11 Bold font' }
$font=[System.Drawing.Font]::new($family,12,[System.Drawing.FontStyle]::Regular,[System.Drawing.GraphicsUnit]::Pixel)
$format=[System.Drawing.StringFormat]::GenericTypographic.Clone()
$format.FormatFlags=[System.Drawing.StringFormatFlags]::NoClip -bor [System.Drawing.StringFormatFlags]::MeasureTrailingSpaces
$entries=@(
    @{Text='방 만들기';X=320;Y=376;RGB=@(13,22,40)},
    @{Text='방 참가';X=320;Y=488;RGB=@(39,49,74)},
    @{Text='설정';X=320;Y=583;RGB=@(39,49,74)},
    @{Text='나가기';X=320;Y=677;RGB=@(39,49,74)}
)
$scale=5
$report=@()
foreach($entry in $entries) {
    $native=[System.Drawing.Bitmap]::new(240,40)
    $g=[System.Drawing.Graphics]::FromImage($native)
    $g.Clear([System.Drawing.Color]::Transparent)
    $g.TextRenderingHint=[System.Drawing.Text.TextRenderingHint]::SingleBitPerPixelGridFit
    $ink=[System.Drawing.Color]::FromArgb($entry.RGB[0],$entry.RGB[1],$entry.RGB[2])
    $brush=[System.Drawing.SolidBrush]::new($ink)
    $g.DrawString($entry.Text,$font,$brush,[System.Drawing.PointF]::new(2,0),$format)
    $g.Dispose();$brush.Dispose()
    $minX=240;$minY=40;$maxX=-1;$maxY=-1
    for($y=0;$y -lt 40;$y++) { for($x=0;$x -lt 240;$x++) {
        if($native.GetPixel($x,$y).A -eq 0) { continue }
        $minX=[math]::Min($minX,$x);$minY=[math]::Min($minY,$y)
        $maxX=[math]::Max($maxX,$x);$maxY=[math]::Max($maxY,$y)
    }}
    if($maxX -lt 0) { throw 'Menu text rendered empty' }
    for($y=$minY;$y -le $maxY;$y++) { for($x=$minX;$x -le $maxX;$x++) {
        $color=$native.GetPixel($x,$y)
        if($color.A -eq 0) { continue }
        for($sy=0;$sy -lt $scale;$sy++) { for($sx=0;$sx -lt $scale;$sx++) {
            $board.SetPixel($entry.X+($x-$minX)*$scale+$sx,$entry.Y+($y-$minY)*$scale+$sy,$color)
        }}
    }}
    $report+=[pscustomobject]@{Text=$entry.Text;X=$entry.X;Y=$entry.Y;Width=($maxX-$minX+1)*$scale;Height=($maxY-$minY+1)*$scale}
    $native.Dispose()
}
$board.Save([System.IO.Path]::GetFullPath($outputFile),[System.Drawing.Imaging.ImageFormat]::Png)
$board.Dispose();$font.Dispose();$format.Dispose();$collection.Dispose()
[pscustomobject]@{Font='Galmuri11 Bold';NativeSizePx=12;Scale=$scale;Output=$outputFile;Labels=$report} | ConvertTo-Json -Depth 4
