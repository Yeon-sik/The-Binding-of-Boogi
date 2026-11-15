param([switch]$Glide)
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$hoverDrawingReferences = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($hoverDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $hoverDrawingReferences += [System.Reflection.Assembly]::Load($hoverDependency).Location
}

$animationFolder = if ($Glide) { Join-Path $PSScriptRoot '../glide' } else { $PSScriptRoot }
$hoverAtlas = Get-Content -LiteralPath (Join-Path $animationFolder 'atlas.json') -Raw | ConvertFrom-Json
$hoverParentAtlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../atlas.json') -Raw | ConvertFrom-Json
$hoverSymbols = -join @($hoverParentAtlas.palette | ForEach-Object { $_.symbol })
$hoverRgb = @($hoverParentAtlas.palette | ForEach-Object { [Convert]::ToInt32($_.hex.TrimStart('#'), 16) })
$hoverX = @($hoverAtlas.poses | ForEach-Object { $_.x })
$hoverY = @($hoverAtlas.poses | ForEach-Object { $_.y })
$hoverHem = @($hoverAtlas.poses | ForEach-Object { $_.hem })
$directions = [int[]]@(if ($Glide) {
    foreach ($clip in $hoverAtlas.animations) {
        $clip.directionX
    }
} else { 0 })
$cycleFrames = $hoverAtlas.poses.Count
if ($directions.Count -eq 0 -or $cycleFrames -eq 0 -or
    $hoverAtlas.frames -ne $cycleFrames * $directions.Count -or
    $hoverAtlas.rows * $hoverAtlas.columns -ne $hoverAtlas.frames -or
    $hoverAtlas.loopDurationMs -ne $cycleFrames * $hoverAtlas.frameDurationMs) {
    throw 'Front motion metadata does not match the sheet and loop.'
}
if ($Glide) {
    for ($i = 0; $i -lt $directions.Count; $i++) {
        $clip = $hoverAtlas.animations[$i]
        if ([Math]::Abs($directions[$i]) -ne 1 -or $clip.frames -ne $cycleFrames -or
            $clip.firstFrame -ne $i * $cycleFrames) {
            throw 'Glide clip does not match its sheet frames.'
        }
    }
}

$hoverExporterSource = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;

public static class ExportClaudeHover
{
    private const int SourceSize = 128;
    private const int PreviewBottomSpace = 8;
    private static readonly int[][] ClothShiftRows =
    {
        new int[0],
        new[] { 95 },
        new[] { 85, 107 },
        new[] { 79, 94, 109 }
    };

    // Row changes are placed in broad folds so each hand and hem stays attached.
    private static int ClothOffset(int row, int hem)
    {
        int shift = 0;
        foreach (int start in ClothShiftRows[Math.Abs(hem)])
        {
            if (row >= start) shift++;
        }
        return Math.Sign(hem) * shift;
    }

    private static int GlideOffset(int row, int column, int hem, int direction)
    {
        // Keep the fingers together as the sleeves bend.
        if (row >= 88 && (column < 30 || column >= 96))
            row = 88;
        // These two torn cloth tips share the row above at their attachment.
        if ((direction < 0 && column == 92 && row == 99) ||
            (direction > 0 && column == 32 && row == 102))
            row--;
        // Keep the head rigid and let the cloth fall farther behind toward the loose ends.
        double t = Math.Clamp((row - 49) / 69.0, 0, 1);
        return (int)Math.Round(hem * t * t * (3 - 2 * t));
    }

    private static byte[] MakeFrame(string[] source, string symbols, int width, int height,
        int xOffset, int yOffset, int hem, int outline, int direction)
    {
        var frame = new byte[width * height];
        for (int y = 0; y < SourceSize; y++)
        {
            int targetY = y + yOffset;
            for (int x = 0; x < SourceSize; x++)
            {
                char symbol = source[y][x];
                if (symbol == '.') continue;
                int shift = direction == 0
                    ? xOffset + ClothOffset(y, hem)
                    : direction * (xOffset + GlideOffset(y, x, hem, direction));
                int targetX = x + shift;
                if (targetX < 4 || targetX >= width - 4 || targetY < 4 || targetY >= height - 4)
                    throw new InvalidDataException("Front motion exceeds four-pixel padding.");
                int color = symbols.IndexOf(symbol);
                if (color < 0) throw new InvalidDataException("Unknown paper or cloak palette symbol.");
                frame[targetY * width + targetX] = (byte)(color + 1);
            }
        }
        for (int y = 4; y < height - 4; y++)
        {
            for (int x = 4; x < width - 4; x++)
            {
                int p = y * width + x;
                if (frame[p] != 0 && (frame[p - 1] == 0 || frame[p + 1] == 0 ||
                    frame[p - width] == 0 || frame[p + width] == 0))
                    frame[p] = (byte)outline;
            }
        }
        return frame;
    }

    private static void ValidateFrame(byte[] frame, int width, int index)
    {
        int start = Array.FindIndex(frame, pixel => pixel != 0);
        if (start < 0) throw new InvalidDataException("Empty front frame.");
        var visited = new bool[frame.Length];
        var queue = new int[frame.Length];
        int read = 0;
        int count = 1;
        queue[0] = start;
        visited[start] = true;
        int[] neighbours = { -1, 1, -width, width };
        while (read < count)
        {
            int pixel = queue[read++];
            foreach (int neighbour in neighbours)
            {
                int next = pixel + neighbour;
                if (visited[next] || frame[next] == 0) continue;
                visited[next] = true;
                queue[count++] = next;
            }
        }
        for (int pixel = 0; pixel < frame.Length; pixel++)
        {
            if (frame[pixel] != 0 && !visited[pixel])
                throw new InvalidDataException("Front frame " + index + " has a detached paper or cloak pixel.");
        }
    }

    private static void WritePreview(string path, byte[][] frames, Color[] palette,
        int width, int height, int scale, int duration, int[] bob)
    {
        int scaledCellWidth = width * scale;
        int scaledWidth = scaledCellWidth * (frames.Length / bob.Length);
        int scaledHeight = (height + PreviewBottomSpace) * scale;
        int shadowIndex = palette.Length;
        var previewPalette = new Color[palette.Length + 1];
        palette.CopyTo(previewPalette, 0);
        previewPalette[0] = Color.FromArgb(42, 46, 52);
        previewPalette[shadowIndex] = Color.FromArgb(31, 35, 43);
        var previewFrames = new byte[bob.Length][];
        for (int f = 0; f < previewFrames.Length; f++)
        {
            var preview = new byte[scaledWidth * scaledHeight];
            int radius = 18 + (bob[f] + 6) / 4;
            for (int y = 0; y < scaledHeight; y++)
            {
                int nativeY = y / scale;
                int shadowY = nativeY - (height + 2);
                for (int x = 0; x < scaledWidth; x++)
                {
                    int clip = x / scaledCellWidth;
                    int nativeX = x / scale % width;
                    byte pixel = nativeY < height ? frames[clip * bob.Length + f][nativeY * width + nativeX] : (byte)0;
                    int shadowX = nativeX - width / 2;
                    if (pixel == 0 && shadowY * shadowY * radius * radius + shadowX * shadowX * 9 <= radius * radius * 9)
                        pixel = (byte)shadowIndex;
                    preview[y * scaledWidth + x] = pixel;
                }
            }
            previewFrames[f] = preview;
        }
        BossAnimationGif.Save(path, previewFrames, previewPalette, scaledWidth, scaledHeight, duration, scale);
    }

    public static void Run(string sourcePath, string sheetPath, string previewPath,
        string symbols, int[] rgb, int width, int height, int columns, int duration, int scale,
        int[] x, int[] y, int[] hem, int[] directions)
    {
        if (width != SourceSize || height != 144 || duration <= 0 || duration % 10 != 0)
            throw new InvalidDataException("Expected 128×144 frames with a GIF-compatible duration.");
        if (symbols.Length != rgb.Length || rgb.Length > 29 || !symbols.Contains("K"))
            throw new InvalidDataException("Invalid boss palette.");
        string[] source = File.ReadAllLines(sourcePath);
        if (source.Length != SourceSize) throw new InvalidDataException("Invalid idle grid height.");
        foreach (string row in source)
        {
            if (row.Length != SourceSize) throw new InvalidDataException("Invalid idle grid width.");
            foreach (char symbol in row)
            {
                if (symbol == '.') continue;
                if (symbols.IndexOf(symbol) < 0) throw new InvalidDataException("Unknown idle palette symbol.");
            }
        }
        var palette = new Color[rgb.Length + 1];
        for (int i = 0; i < rgb.Length; i++) palette[i + 1] = Color.FromArgb(rgb[i] | unchecked((int)0xFF000000));
        int outline = symbols.IndexOf('K') + 1;
        var frames = new byte[x.Length * directions.Length][];
        var paperMotion = new ClaudePaperMotion(source);
        int baseY = (height - SourceSize) / 2;
        for (int f = 0; f < frames.Length; f++)
        {
            int pose = f % x.Length;
            int direction = directions[f / x.Length];
            frames[f] = MakeFrame(paperMotion.Frame(pose), symbols, width, height,
                x[pose], baseY + y[pose], hem[pose], outline, direction);
            ValidateFrame(frames[f], width, f);
            int headShift = direction == 0 ? x[pose] : direction * x[pose];
            int eyePixel = (33 + baseY + y[pose]) * width + 66 + headShift;
            if (frames[f][eyePixel] != symbols.IndexOf('F') + 1)
                throw new InvalidDataException("The front-facing eye moved within its head.");
        }
        using (var sheet = new Bitmap(width * columns, height * (frames.Length / columns), PixelFormat.Format32bppArgb))
        {
            for (int f = 0; f < frames.Length; f++)
            {
                int left = f % columns * width;
                int top = f / columns * height;
                for (int row = 0; row < height; row++)
                {
                    for (int col = 0; col < width; col++)
                    {
                        int index = frames[f][row * width + col];
                        if (index != 0) sheet.SetPixel(left + col, top + row, palette[index]);
                    }
                }
            }
            sheet.Save(sheetPath, ImageFormat.Png);
        }
        WritePreview(previewPath, frames, palette, width, height, scale, duration, y);
        Console.WriteLine("PASS: " + frames.Length + " connected front frames, seven independently folded papers, " +
            "four-pixel padding, intact eye and " + (x.Length * duration) + " ms GIF loop.");
    }
}
'@
$hoverPaperSource = Get-Content -LiteralPath (Join-Path $animationFolder $hoverAtlas.paperMotion) -Raw
$hoverGifSource = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../../animation-gif.cs') -Raw
Add-Type -ReferencedAssemblies $hoverDrawingReferences -TypeDefinition ($hoverExporterSource + "`n" + $hoverPaperSource + "`n" + $hoverGifSource)

[ExportClaudeHover]::Run(
    [IO.Path]::GetFullPath((Join-Path $animationFolder $hoverAtlas.source)),
    (Join-Path $animationFolder $hoverAtlas.sheet),
    (Join-Path $animationFolder $hoverAtlas.preview),
    $hoverSymbols, $hoverRgb, $hoverAtlas.frameWidth, $hoverAtlas.frameHeight,
    $hoverAtlas.columns, $hoverAtlas.frameDurationMs, $hoverAtlas.previewScale,
    $hoverX, $hoverY, $hoverHem, $directions
)
