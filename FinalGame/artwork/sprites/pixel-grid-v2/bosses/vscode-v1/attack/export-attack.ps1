param([switch]$Slam, [switch]$Sweep, [switch]$Hit, [switch]$Death)
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$references = @([System.Drawing.Bitmap].Assembly.Location, [System.Drawing.Color].Assembly.Location, [System.Console].Assembly.Location)
foreach ($dependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $references += [System.Reflection.Assembly]::Load($dependency).Location
}

if (@($Slam, $Sweep, $Hit, $Death | Where-Object { $_ }).Count -gt 1) { throw 'Choose one boss animation.' }
$groundAttack = $Slam -or $Sweep
$folder = if ($Slam) {
    Join-Path $PSScriptRoot '../slam'
} elseif ($Sweep) {
    Join-Path $PSScriptRoot '../sweep'
} elseif ($Hit) {
    Join-Path $PSScriptRoot '../hit'
} elseif ($Death) {
    Join-Path $PSScriptRoot '../death'
} else {
    $PSScriptRoot
}
$attack = Get-Content -LiteralPath (Join-Path $folder 'atlas.json') -Raw | ConvertFrom-Json
$boss = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../atlas.json') -Raw | ConvertFrom-Json
$symbols = -join @($boss.palette | ForEach-Object symbol)
$rgb = [int[]]@($boss.palette | ForEach-Object { [Convert]::ToInt32($_.hex.TrimStart('#'), 16) })
$delays = [int[]]@($attack.poses | ForEach-Object durationMs)
if ($attack.frameWidth -ne 144 -or $attack.frameHeight -ne 144 -or
    $attack.rows -ne 1 -or $attack.columns -ne $attack.frames -or
    $attack.poses.Count -ne $attack.frames -or
    @($delays | Where-Object { $_ -le 0 -or $_ % 10 -ne 0 }).Count -gt 0 -or
    ($delays | Measure-Object -Sum).Sum -ne $attack.totalDurationMs) {
    throw 'Animation atlas dimensions or timing do not match its poses.'
}
$elapsed = 0
$starts = [int[]]@(foreach ($delay in $delays) {
    $elapsed
    $elapsed += $delay
})
if ($groundAttack) {
    if ($attack.effect.width -ne 32 -or $attack.effect.height -ne 32 -or
        $attack.impactFrame -lt 0 -or $attack.impactFrame -ge $attack.frames -or
        $starts[$attack.impactFrame] -ne $attack.impactAtMs -or
        $attack.poses[$attack.impactFrame].phase -ne 'impact') {
        throw 'Ground attack effect size or impact timing does not match the atlas.'
    }
    $ground = $attack.groundEffects
    $warning = $ground.warning
    $recovery = if ($Sweep) { $ground.trail } else { $ground.shockwave }
    $floorPoint = if ($null -eq $ground.point) { $attack.impactPoint } else { $ground.point }
    if ($ground.frameWidth -le 0 -or $ground.frameHeight -le 0 -or
        $warning.startAtMs -ne 0 -or $recovery.startAtMs -ne $attack.impactAtMs -or
        $warning.source.Count * $warning.frameDurationMs -ne $attack.impactAtMs -or
        $recovery.source.Count * $recovery.frameDurationMs -ne ($attack.totalDurationMs - $attack.impactAtMs)) {
        throw 'The ground warning and recovery effect must span the full attack.'
    }
    foreach ($strip in @($warning, $recovery)) {
        if ($strip.frameDurationMs -le 0 -or $strip.frameDurationMs % 10 -ne 0) {
            throw 'Ground effect durations must be whole centiseconds.'
        }
    }
} elseif ($Hit -or $Death) {
    $idleHold = $attack.previewScene.idleHoldMs
    if ($idleHold -le 0 -or $idleHold % 10 -ne 0) {
        throw 'Preview idle hold must be a positive number of whole centiseconds.'
    }
    if ($Death -and ($attack.previewScene.finalHoldMs -lt 0 -or $attack.previewScene.finalHoldMs % 10 -ne 0)) {
        throw 'Death preview final hold must be a non-negative number of whole centiseconds.'
    }
} elseif ($attack.projectile.width -ne 24 -or $attack.projectile.height -ne 24 -or
    $attack.previewScene.projectileTravel.Count -ne $attack.frames -or
    $attack.releaseFrame -lt 0 -or $attack.releaseFrame -ge $attack.frames -or
    $starts[$attack.releaseFrame] -ne $attack.releaseAtMs -or
    $attack.poses[$attack.releaseFrame].phase -ne 'release') {
    throw 'Projectile size or release timing does not match the atlas.'
}

$source = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;

public sealed class ExportVSCodeAttack
{
    private const int SourceSize = 128;
    private const int FrameSize = 144;
    private const int Pad = (FrameSize - SourceSize) / 2;
    private const int ProjectileSize = 24;
    private const int Foot = 111;
    private const int Ground = Pad + 119;

    private readonly string symbols;
    private readonly byte outline;

    public sealed class GroundStrip
    {
        public readonly string[] Sources;
        public readonly string Sheet;
        public readonly int FrameDuration;

        public GroundStrip(string[] sources, string sheet, int frameDuration)
        {
            Sources = sources;
            Sheet = sheet;
            FrameDuration = frameDuration;
        }
    }

    private ExportVSCodeAttack(string symbols)
    {
        this.symbols = symbols;
        outline = Ink('K');
    }

    private byte Ink(char symbol)
    {
        int index = symbols.IndexOf(symbol);
        if (index < 0) throw new InvalidDataException("Unknown palette symbol: " + symbol);
        return (byte)(index + 1);
    }

    private byte[] ReadGrid(string path, int size) => ReadGrid(path, size, size);

    private byte[] ReadGrid(string path, int width, int height)
    {
        string[] rows = File.ReadAllLines(path);
        if (rows.Length != height) throw new InvalidDataException("Unexpected grid height: " + path);
        var pixels = new byte[width * height];
        for (int y = 0; y < height; y++)
        {
            if (rows[y].Length != width) throw new InvalidDataException("Unexpected grid width: " + path);
            for (int x = 0; x < width; x++)
                if (rows[y][x] != '.') pixels[y * width + x] = Ink(rows[y][x]);
        }
        return pixels;
    }

    private static bool Exposed(byte[] pixels, int p, int stride)
    {
        return pixels[p - 1] == 0 || pixels[p + 1] == 0 || pixels[p - stride] == 0 || pixels[p + stride] == 0;
    }

    private void ValidateSprite(byte[] pixels, int size, int padding, string name)
    {
        int ink = 0;
        for (int p = 0; p < pixels.Length; p++)
        {
            if (pixels[p] == 0) continue;
            int x = p % size, y = p / size;
            if (x < padding || y < padding || x >= size - padding || y >= size - padding)
                throw new InvalidDataException(name + " leaves its frame padding.");
            if (pixels[p] != outline && Exposed(pixels, p, size))
                throw new InvalidDataException(name + " has an open outline.");
            ink++;
        }
        if (ink == 0) throw new InvalidDataException(name + " is empty.");

        var queue = new int[ink];
        var seen = new bool[pixels.Length];
        int first = Array.FindIndex(pixels, value => value != 0);
        int count = 1;
        queue[0] = first;
        seen[first] = true;
        int[] neighbours = { -1, 1, -size, size };
        for (int read = 0; read < count; read++)
            foreach (int delta in neighbours)
            {
                int next = queue[read] + delta;
                if (pixels[next] == 0 || seen[next]) continue;
                seen[next] = true;
                queue[count++] = next;
            }
        if (count != ink) throw new InvalidDataException(name + " has detached pixels.");
    }

    private static void ValidateFeet(byte[] frame, byte[] idle)
    {
        if (Array.FindLastIndex(frame, value => value != 0) / FrameSize != Ground)
            throw new InvalidDataException("The pose lost its ground contact.");
        for (int y = Foot; y < SourceSize; y++)
            for (int x = 28; x < 97; x++)
                if (frame[(Pad + y) * FrameSize + Pad + x] != idle[y * SourceSize + x])
                    throw new InvalidDataException("The pose moved a planted foot.");
    }

    private static void Place(byte[] canvas, int width, byte[] sprite, int spriteWidth, int x, int y)
    {
        int spriteHeight = sprite.Length / spriteWidth;
        if (x < 0 || y < 0 || x + spriteWidth > width || y + spriteHeight > canvas.Length / width)
            throw new InvalidDataException("A preview layer leaves its canvas.");
        for (int row = 0; row < spriteHeight; row++)
            for (int col = 0; col < spriteWidth; col++)
            {
                byte pixel = sprite[row * spriteWidth + col];
                if (pixel != 0) canvas[(y + row) * width + x + col] = pixel;
            }
    }

    private static void SavePng(string path, byte[] pixels, int width, int height, Color[] palette)
    {
        using (var image = new Bitmap(width, height, PixelFormat.Format32bppArgb))
        {
            for (int p = 0; p < pixels.Length; p++)
                if (pixels[p] != 0) image.SetPixel(p % width, p / width, palette[pixels[p]]);
            image.Save(path, ImageFormat.Png);
        }
    }

    private static byte[] PreviewFloor(int[] size, int[] body, byte shadow)
    {
        int width = size[0], height = size[1];
        var native = new byte[width * height];
        int centerX = body[0] + FrameSize / 2, groundY = body[1] + Ground + 3;
        for (int y = -3; y <= 3; y++)
            for (int x = -37; x <= 37; x++)
                if (9 * x * x + 1369 * y * y <= 12321)
                    native[(groundY + y) * width + centerX + x] = shadow;
        return native;
    }

    private static byte[] ScalePreview(byte[] native, int[] size, int scale)
    {
        int width = size[0], scaledWidth = width * scale, scaledHeight = size[1] * scale;
        var scaled = new byte[scaledWidth * scaledHeight];
        for (int y = 0; y < scaledHeight; y++)
            for (int x = 0; x < scaledWidth; x++)
                scaled[y * scaledWidth + x] = native[(y / scale) * width + x / scale];
        return scaled;
    }

    private static Color[] PreviewPalette(int[] rgb)
    {
        var palette = new Color[rgb.Length + 2];
        palette[0] = Color.FromArgb(42, 46, 52);
        palette[palette.Length - 1] = Color.FromArgb(31, 35, 43);
        for (int i = 0; i < rgb.Length; i++)
            palette[i + 1] = Color.FromArgb(rgb[i] | unchecked((int)0xFF000000));
        return palette;
    }

    private byte[][] ReadActors(string idlePath, string[] framePaths)
    {
        byte[] idle = ReadGrid(idlePath, SourceSize);
        var actors = new byte[framePaths.Length][];
        for (int i = 0; i < actors.Length; i++)
        {
            byte[] frame = ReadGrid(framePaths[i], FrameSize);
            ValidateSprite(frame, FrameSize, 4, "Front frame " + i);
            ValidateFeet(frame, idle);
            actors[i] = frame;
        }
        return actors;
    }

    public static void RunHit(string idlePath, string[] framePaths, string sheetPath, string previewPath,
        string symbols, int[] rgb, int[] frameDurations, int scale, int[] size, int[] body, int idleHold)
    {
        if (symbols.Length != rgb.Length || rgb.Length > 30 || scale < 1)
            throw new InvalidDataException("Invalid hit palette or preview scale.");
        var export = new ExportVSCodeAttack(symbols);
        byte[][] actors = export.ReadActors(idlePath, framePaths);
        Color[] palette = PreviewPalette(rgb);
        var previews = new byte[actors.Length + 1][];
        var delays = new int[previews.Length];
        delays[0] = idleHold;
        Array.Copy(frameDurations, 0, delays, 1, frameDurations.Length);
        for (int i = 0; i < previews.Length; i++)
        {
            // The recovery pose returns to idle, which also holds before the next hit in the preview.
            byte[] actor = i == 0 ? actors[actors.Length - 1] : actors[i - 1];
            byte[] native = PreviewFloor(size, body, (byte)(palette.Length - 1));
            Place(native, size[0], actor, FrameSize, body[0], body[1]);
            previews[i] = ScalePreview(native, size, scale);
        }
        SaveStrip(sheetPath, actors, new[] { FrameSize, FrameSize }, palette);
        BossAnimationGif.Save(previewPath, previews, palette, size[0] * scale, size[1] * scale, delays, scale);
        Console.WriteLine("PASS: Front hit poses, planted feet, and recovery preview.");
    }

    public static void RunDeath(string idlePath, string[] framePaths, string[] sparkPaths, string sheetPath,
        string sparksPath, string previewPath, string symbols, int[] rgb, int[] frameDurations, int scale,
        int[] size, int[] body, int idleHold, int finalHold)
    {
        if (symbols.Length != rgb.Length || rgb.Length > 30 || scale < 1)
            throw new InvalidDataException("Invalid death palette or preview scale.");
        var export = new ExportVSCodeAttack(symbols);
        var actors = new byte[framePaths.Length][];
        var sparks = new byte[framePaths.Length][];
        for (int i = 0; i < actors.Length; i++)
        {
            byte[] actor = export.ReadGrid(framePaths[i], FrameSize);
            export.ValidateSprite(actor, FrameSize, 4, "Death frame " + i);
            if (Array.FindLastIndex(actor, ink => ink != 0) / FrameSize != Ground)
                throw new InvalidDataException("A death frame lost contact with the ground.");
            actors[i] = actor;
            sparks[i] = string.IsNullOrEmpty(sparkPaths[i])
                ? new byte[actor.Length]
                : export.ReadOverlay(sparkPaths[i], FrameSize, FrameSize);
        }
        var idle = new byte[FrameSize * FrameSize];
        Place(idle, FrameSize, export.ReadGrid(idlePath, SourceSize), SourceSize, Pad, Pad);
        Color[] palette = PreviewPalette(rgb);
        byte shadow = (byte)(palette.Length - 1);
        var previews = new byte[actors.Length + 1][];
        var delays = new int[previews.Length];
        byte[] idleScene = PreviewFloor(size, body, shadow);
        Place(idleScene, size[0], idle, FrameSize, body[0], body[1]);
        previews[0] = ScalePreview(idleScene, size, scale);
        delays[0] = idleHold;
        for (int i = 0; i < actors.Length; i++)
        {
            byte[] scene = PreviewFloor(size, body, shadow);
            Place(scene, size[0], actors[i], FrameSize, body[0], body[1]);
            Place(scene, size[0], sparks[i], FrameSize, body[0], body[1]);
            previews[i + 1] = ScalePreview(scene, size, scale);
            delays[i + 1] = frameDurations[i];
        }
        delays[delays.Length - 1] += finalHold;
        int[] cell = { FrameSize, FrameSize };
        SaveStrip(sheetPath, actors, cell, palette);
        SaveStrip(sparksPath, sparks, cell, palette);
        BossAnimationGif.Save(previewPath, previews, palette, size[0] * scale, size[1] * scale, delays, scale);
        Console.WriteLine("PASS: Front death poses, floor contact, and separate sparks.");
    }

    public static void RunShot(string idlePath, string[] framePaths, string projectileGrid, string sheetPath,
        string projectilePath, string previewPath, string symbols, int[] rgb, int release, int[] frameDurations,
        int scale, int[] size, int[] body, int[] muzzle, int[] anchor, int[] aim, int[] travel)
    {
        if (symbols.Length != rgb.Length || rgb.Length > 30 || scale < 1)
            throw new InvalidDataException("Invalid attack palette or preview scale.");
        var export = new ExportVSCodeAttack(symbols);
        byte[][] actors = export.ReadActors(idlePath, framePaths);
        byte[] projectile = export.ReadGrid(projectileGrid, ProjectileSize);
        export.ValidateSprite(projectile, ProjectileSize, 3, "Error shot");

        Color[] palette = PreviewPalette(rgb);

        var previews = new byte[actors.Length][];
        for (int i = 0; i < actors.Length; i++)
        {
            byte[] native = PreviewFloor(size, body, (byte)(palette.Length - 1));
            Place(native, size[0], actors[i], FrameSize, body[0], body[1]);
            if (i >= release)
                Place(native, size[0], projectile, ProjectileSize,
                    body[0] + muzzle[0] - anchor[0] + travel[i] * aim[0],
                    body[1] + muzzle[1] - anchor[1] + travel[i] * aim[1]);
            previews[i] = ScalePreview(native, size, scale);
        }

        SaveStrip(sheetPath, actors, new[] { FrameSize, FrameSize }, palette);
        SavePng(projectilePath, projectile, ProjectileSize, ProjectileSize, palette);
        BossAnimationGif.Save(previewPath, previews, palette, size[0] * scale, size[1] * scale, frameDurations, scale);
        Console.WriteLine("PASS: Front attack poses, planted feet, connected cables, and separate error shot.");
    }

    private byte[] ReadOverlay(string path, int width, int height)
    {
        byte[] pixels = ReadGrid(path, width, height);
        if (Array.IndexOf(pixels, (byte)0) < 0 || Array.TrueForAll(pixels, pixel => pixel == 0))
            throw new InvalidDataException("An effect must have ink and transparency: " + path);
        return pixels;
    }

    private byte[][] ReadStrip(GroundStrip strip, int[] cell)
    {
        var frames = new byte[strip.Sources.Length][];
        for (int i = 0; i < frames.Length; i++)
            frames[i] = ReadOverlay(strip.Sources[i], cell[0], cell[1]);
        return frames;
    }

    private static void SaveStrip(string path, byte[][] frames, int[] cell, Color[] palette)
    {
        int width = cell[0] * frames.Length;
        var sheet = new byte[width * cell[1]];
        for (int i = 0; i < frames.Length; i++)
            Place(sheet, width, frames[i], cell[0], i * cell[0], 0);
        SavePng(path, sheet, width, cell[1], palette);
    }

    private static void ValidateImpact(byte[] actor, int[] point)
    {
        if (point.Length != 2 || point[0] < 4 || point[0] >= FrameSize - 4 ||
            point[1] < 4 || point[1] >= FrameSize - 4)
            throw new InvalidDataException("The contact point leaves the frame padding.");
        if (actor[point[1] * FrameSize + point[0]] == 0)
            throw new InvalidDataException("The claw misses the impact point.");
    }

    public static void RunGroundVariant(string idlePath, string[] framePaths, string sheetPath,
        string symbols, int[] rgb, int impactFrame, int[] point)
    {
        var export = new ExportVSCodeAttack(symbols);
        byte[][] actors = export.ReadActors(idlePath, framePaths);
        ValidateImpact(actors[impactFrame], point);
        SaveStrip(sheetPath, actors, new[] { FrameSize, FrameSize }, PreviewPalette(rgb));
        Console.WriteLine("PASS: Ground variant poses, outlines, planted feet, and claw contact.");
    }

    public static void RunGroundAttack(string idlePath, string[] framePaths, string effectGrid, string sheetPath,
        string effectPath, string previewPath, string symbols, int[] rgb, int impactFrame, int[] point,
        int[] anchor, int[] frameDurations, int scale, int[] size, int[] body,
        int[] groundCell, int[] groundAnchor, int[] floorPoint, GroundStrip warning, GroundStrip recovery)
    {
        const int effectSize = 32;
        if (symbols.Length != rgb.Length || rgb.Length > 30 || scale < 1 ||
            floorPoint.Length != 2 || floorPoint[1] != Ground)
            throw new InvalidDataException("Invalid ground attack palette, scale, or contact point.");
        var export = new ExportVSCodeAttack(symbols);
        byte[][] actors = export.ReadActors(idlePath, framePaths);
        ValidateImpact(actors[impactFrame], point);
        byte[] effect = export.ReadOverlay(effectGrid, effectSize, effectSize);
        byte[][] warningFrames = export.ReadStrip(warning, groundCell);
        byte[][] recoveryFrames = export.ReadStrip(recovery, groundCell);

        Color[] palette = PreviewPalette(rgb);
        var frameEnds = new int[actors.Length];
        int total = 0;
        for (int i = 0; i < frameEnds.Length; i++)
        {
            total += frameDurations[i];
            frameEnds[i] = total;
        }

        int impactAt = impactFrame == 0 ? 0 : frameEnds[impactFrame - 1];
        int actor = 0;
        int previewCount = 0;
        var previews = new byte[actors.Length + warningFrames.Length + recoveryFrames.Length][];
        var delays = new int[previews.Length];
        // Advance to the next actor or floor frame, whichever changes first.
        for (int time = 0; time < total;)
        {
            while (time >= frameEnds[actor]) actor++;
            bool beforeImpact = time < impactAt;
            int start = beforeImpact ? 0 : impactAt;
            int groundDuration = beforeImpact ? warning.FrameDuration : recovery.FrameDuration;
            int groundFrame = (time - start) / groundDuration;
            byte[][] ground = beforeImpact ? warningFrames : recoveryFrames;
            int next = Math.Min(frameEnds[actor], start + (groundFrame + 1) * groundDuration);

            byte[] native = PreviewFloor(size, body, (byte)(palette.Length - 1));
            Place(native, size[0], ground[groundFrame], groundCell[0],
                body[0] + floorPoint[0] - groundAnchor[0], body[1] + floorPoint[1] - groundAnchor[1]);
            if (actor == impactFrame)
                Place(native, size[0], effect, effectSize,
                    body[0] + point[0] - anchor[0], body[1] + point[1] - anchor[1]);
            Place(native, size[0], actors[actor], FrameSize, body[0], body[1]);
            previews[previewCount] = ScalePreview(native, size, scale);
            delays[previewCount++] = next - time;
            time = next;
        }
        Array.Resize(ref previews, previewCount);
        Array.Resize(ref delays, previewCount);

        SaveStrip(sheetPath, actors, new[] { FrameSize, FrameSize }, palette);
        SavePng(effectPath, effect, effectSize, effectSize, palette);
        SaveStrip(warning.Sheet, warningFrames, groundCell, palette);
        SaveStrip(recovery.Sheet, recoveryFrames, groundCell, palette);
        BossAnimationGif.Save(previewPath, previews, palette, size[0] * scale, size[1] * scale, delays, scale);
        Console.WriteLine("PASS: Ground attack poses, planted feet, and synchronized warning, impact, and recovery effect.");
    }
}
'@

$gif = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../../animation-gif.cs') -Raw
Add-Type -ReferencedAssemblies $references -TypeDefinition ($source + [Environment]::NewLine + $gif)
$framePaths = [string[]]@($attack.poses | ForEach-Object { Join-Path $folder $_.source })
if ($Death) {
    $sparkPaths = [string[]]@(foreach ($pose in $attack.poses) {
        if ($pose.sparkSource) { Join-Path $folder $pose.sparkSource } else { '' }
    })
    [ExportVSCodeAttack]::RunDeath(
        (Join-Path $folder $attack.source), $framePaths, $sparkPaths,
        (Join-Path $folder $attack.sheet), (Join-Path $folder $attack.sparksSheet),
        (Join-Path $folder $attack.preview), $symbols, $rgb, $delays, $attack.previewScale,
        [int[]]$attack.previewScene.size, [int[]]$attack.previewScene.bodyOffset, $idleHold, $attack.previewScene.finalHoldMs
    )
    return
}
if ($Hit) {
    [ExportVSCodeAttack]::RunHit(
        (Join-Path $folder $attack.source), $framePaths,
        (Join-Path $folder $attack.sheet), (Join-Path $folder $attack.preview),
        $symbols, $rgb, $delays, $attack.previewScale, [int[]]$attack.previewScene.size,
        [int[]]$attack.previewScene.bodyOffset, $idleHold
    )
    return
}
if ($groundAttack) {
    function New-GroundStrip($strip) {
        [ExportVSCodeAttack+GroundStrip]::new(
            [string[]]@($strip.source | ForEach-Object { Join-Path $folder $_ }),
            (Join-Path $folder $strip.sheet), $strip.frameDurationMs
        )
    }
    [ExportVSCodeAttack]::RunGroundAttack(
        (Join-Path $folder $attack.source), $framePaths, (Join-Path $folder $attack.effect.source),
        (Join-Path $folder $attack.sheet), (Join-Path $folder $attack.effect.file), (Join-Path $folder $attack.preview),
        $symbols, $rgb, $attack.impactFrame, [int[]]$attack.impactPoint, [int[]]$attack.effect.anchor,
        $delays, $attack.previewScale, [int[]]$attack.previewScene.size, [int[]]$attack.previewScene.bodyOffset,
        [int[]]@($ground.frameWidth, $ground.frameHeight), [int[]]$ground.anchor, [int[]]$floorPoint,
        (New-GroundStrip $warning), (New-GroundStrip $recovery)
    )
    if ($Slam -and $null -ne $attack.variants) {
        foreach ($entry in $attack.variants.PSObject.Properties) {
            $variant = $entry.Value
            if ($variant.poseSources.Count -ne $attack.frames -or $variant.impactPoint[1] -ne $floorPoint[1]) {
                throw 'Slam variants must share the original timing and ground height.'
            }
            $variantPaths = [string[]]@($variant.poseSources | ForEach-Object { Join-Path $folder $_ })
            [ExportVSCodeAttack]::RunGroundVariant(
                (Join-Path $folder $attack.source), $variantPaths, (Join-Path $folder $variant.sheet),
                $symbols, $rgb, $attack.impactFrame, [int[]]$variant.impactPoint
            )
        }
    }
    return
}
[ExportVSCodeAttack]::RunShot(
    (Join-Path $PSScriptRoot $attack.source),
    $framePaths,
    (Join-Path $PSScriptRoot $attack.projectile.source),
    (Join-Path $PSScriptRoot $attack.sheet),
    (Join-Path $PSScriptRoot $attack.projectile.file),
    (Join-Path $PSScriptRoot $attack.preview),
    $symbols, $rgb, $attack.releaseFrame, $delays, $attack.previewScale,
    [int[]]$attack.previewScene.size, [int[]]$attack.previewScene.bodyOffset, [int[]]$attack.muzzle,
    [int[]]$attack.projectile.anchor, [int[]]$attack.aim, [int[]]$attack.previewScene.projectileTravel
)
