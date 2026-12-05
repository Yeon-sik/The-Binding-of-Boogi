param()
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$sceneReferences = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($sceneDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $sceneReferences += [System.Reflection.Assembly]::Load($sceneDependency).Location
}

$layout = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'layout.json') -Raw | ConvertFrom-Json
$titleAtlasPath = Join-Path $PSScriptRoot $layout.title
$titleFolder = Split-Path -Parent $titleAtlasPath
$titleAtlas = Get-Content -LiteralPath $titleAtlasPath -Raw | ConvertFrom-Json
if ($titleAtlas.loopDurationMs -ne ($titleAtlas.frameDurationsMs | Measure-Object -Sum).Sum) {
    throw 'The title atlas loop does not match its frame timing.'
}
$paperLayoutPath = Join-Path $PSScriptRoot $layout.paperLayout
$paperLayout = Get-Content -LiteralPath $paperLayoutPath -Raw | ConvertFrom-Json
$paperPath = Join-Path (Split-Path -Parent $paperLayoutPath) $paperLayout.paperPatch.file
$noteAtlasPath = Join-Path $PSScriptRoot $layout.notes
$noteFolder = Split-Path -Parent $noteAtlasPath
$noteAtlas = Get-Content -LiteralPath $noteAtlasPath -Raw | ConvertFrom-Json
$entranceAtlasPath = Join-Path $PSScriptRoot $layout.entrance
$entranceFolder = Split-Path -Parent $entranceAtlasPath
$entranceAtlas = Get-Content -LiteralPath $entranceAtlasPath -Raw | ConvertFrom-Json
$backdropColors = @($layout.backgroundGrid.palette.PSObject.Properties)
$backdropSymbols = -join @($backdropColors | ForEach-Object Name)
$backdropRgb = @($backdropColors | ForEach-Object { [Convert]::ToInt32($_.Value.TrimStart('#'), 16) })
$wallColors = @($layout.wallRepair.palette.PSObject.Properties)
$wallSymbols = -join @($wallColors | ForEach-Object Name)
$wallRgb = @($wallColors | ForEach-Object { [Convert]::ToInt32($_.Value.TrimStart('#'), 16) })

$sceneSource = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;

public static class ExportBoogiScene
{
    internal static Color Opaque(int rgb) => Color.FromArgb(rgb | unchecked((int)0xFF000000));
    private static int Rgb(Color color) => color.ToArgb() & 0xFFFFFF;
    private static Rectangle Rect(int[] p) => new Rectangle(p[0], p[1], p[2], p[3]);

    public sealed class PixelLayer
    {
        public readonly Rectangle Bounds;
        private readonly string imagePath;
        private readonly int[] pixels, alpha;

        public PixelLayer(string source, string image, int[] bounds, int[] anchor, string symbols, int[] colors,
            int[] opacities)
        {
            Bounds = Rect(bounds);
            imagePath = image;
            pixels = ReadGrid(source, Bounds, symbols, colors, true);
            if (Array.IndexOf(pixels, -1) < 0 || Array.TrueForAll(pixels, pixel => pixel < 0))
                throw new InvalidDataException("A layer must contain ink and transparency: " + source);
            if (opacities.Length != 0)
            {
                if (opacities.Length != colors.Length || Array.Exists(opacities, value => value < 1 || value > 255))
                    throw new InvalidDataException("Invalid opacity palette: " + source);
                alpha = ReadGrid(source, Bounds, symbols, opacities, true);
            }
            if (anchor.Length == 0) return;
            if (anchor.Length != 2 || !new Rectangle(0, 0, Bounds.Width, Bounds.Height).Contains(anchor[0], anchor[1]) ||
                pixels[anchor[1] * Bounds.Width + anchor[0]] < 0)
                throw new InvalidDataException("The anchor must land on the sprite: " + source);
        }

        public PixelLayer(string source, int[] position, int scale)
        {
            if (position.Length != 2 || scale < 1)
                throw new InvalidDataException("Expected a layer position and positive integer scale: " + source);
            using (var sprite = new Bitmap(source))
            {
                Bounds = new Rectangle(position[0], position[1], sprite.Width * scale, sprite.Height * scale);
                pixels = new int[Bounds.Width * Bounds.Height];
                alpha = new int[pixels.Length];
                for (int y = 0; y < Bounds.Height; y++)
                    for (int x = 0; x < Bounds.Width; x++)
                    {
                        Color color = sprite.GetPixel(x / scale, y / scale);
                        int pixel = y * Bounds.Width + x;
                        pixels[pixel] = color.A == 0 ? -1 : Rgb(color);
                        alpha[pixel] = color.A;
                    }
            }
        }

        internal void Paint(int[] scene, Size size, int opacity = 255)
        {
            if (!new Rectangle(Point.Empty, size).Contains(Bounds))
                throw new InvalidDataException("A layer leaves the canvas: " + (imagePath ?? "imported sprite"));
            if (opacity == 0) return;
            for (int y = 0; y < Bounds.Height; y++)
                for (int x = 0; x < Bounds.Width; x++)
                {
                    int pixel = y * Bounds.Width + x;
                    int rgb = pixels[pixel];
                    if (rgb < 0) continue;
                    int target = (Bounds.Y + y) * size.Width + Bounds.X + x;
                    int amount = alpha == null ? opacity : alpha[pixel] * opacity / 255;
                    scene[target] = amount == 255 ? rgb : Blend(scene[target], rgb, amount, 255);
                }
        }

        internal int AddOpaqueColors(int[] palette, int count, int blackoutOpacity)
        {
            for (int pixel = 0; pixel < pixels.Length && count < palette.Length; pixel++)
            {
                if (pixels[pixel] < 0 || (alpha != null && alpha[pixel] != 255)) continue;
                int color = Blend(pixels[pixel], 0, blackoutOpacity, 255);
                if (Array.IndexOf(palette, color, 0, count) < 0)
                    palette[count++] = color;
            }
            return count;
        }

        internal void Save()
        {
            if (imagePath == null)
                throw new InvalidOperationException("An imported sprite has no output path.");
            using (var sprite = new Bitmap(Bounds.Width, Bounds.Height, PixelFormat.Format32bppArgb))
            {
                for (int y = 0; y < Bounds.Height; y++)
                    for (int x = 0; x < Bounds.Width; x++)
                    {
                        int pixel = y * Bounds.Width + x;
                        if (pixels[pixel] < 0) continue;
                        sprite.SetPixel(x, y, Color.FromArgb(alpha == null ? 255 : alpha[pixel], Opaque(pixels[pixel])));
                    }
                sprite.Save(imagePath, ImageFormat.Png);
            }
        }
    }

    internal static int Blend(int first, int second, int amount, int total)
    {
        int rest = total - amount;
        int red = ((first >> 16) * rest + (second >> 16) * amount) / total;
        int green = (((first >> 8) & 255) * rest + ((second >> 8) & 255) * amount) / total;
        int blue = ((first & 255) * rest + (second & 255) * amount) / total;
        return (red << 16) | (green << 8) | blue;
    }

    private static int Sample(Bitmap source, Bitmap paper, Rectangle paperArea, int x, int y, int scale, long[] samples)
    {
        const int feather = 9;
        int count = 0;
        for (int dy = 0; dy < scale; dy++)
        {
            for (int dx = 0; dx < scale; dx++)
            {
                int px = Math.Min(source.Width - 1, x * scale + dx);
                int py = Math.Min(source.Height - 1, y * scale + dy);
                int rgb = Rgb(source.GetPixel(px, py));
                if (paper != null && paperArea.Contains(px, py))
                {
                    int edge = Math.Min(Math.Min(px - paperArea.Left, paperArea.Right - 1 - px),
                        Math.Min(py - paperArea.Top, paperArea.Bottom - 1 - py));
                    int fill = Rgb(paper.GetPixel(px - paperArea.X, py - paperArea.Y));
                    rgb = Blend(rgb, fill, Math.Min(edge, feather), feather);
                }
                int luma = (rgb >> 16) * 3 + ((rgb >> 8) & 255) * 6 + (rgb & 255);
                samples[count++] = ((long)luma << 24) | (uint)rgb;
            }
        }
        Array.Sort(samples);
        return (int)(samples[samples.Length / 2] & 0xFFFFFF);
    }

    private static bool Inside(double x, double y, int[] contourX, int[] contourY)
    {
        bool result = false;
        for (int i = 0, j = contourX.Length - 1; i < contourX.Length; j = i++)
        {
            if ((contourY[i] > y) != (contourY[j] > y) &&
                x < (contourX[j] - contourX[i]) * (y - contourY[i]) /
                    (contourY[j] - contourY[i]) + contourX[i])
                result = !result;
        }
        return result;
    }

    private static int[] MaskDistance(bool[] mask, Size size)
    {
        var distance = new int[mask.Length];
        for (int y = 0; y < size.Height; y++)
        {
            for (int x = 0; x < size.Width; x++)
            {
                int i = y * size.Width + x;
                int value = mask[i] ? 0 : size.Width + size.Height;
                if (x > 0) value = Math.Min(value, distance[i - 1] + 1);
                if (y > 0) value = Math.Min(value, distance[i - size.Width] + 1);
                distance[i] = value;
            }
        }
        for (int y = size.Height - 1; y >= 0; y--)
            for (int x = size.Width - 1; x >= 0; x--)
            {
                int i = y * size.Width + x;
                if (x < size.Width - 1) distance[i] = Math.Min(distance[i], distance[i + 1] + 1);
                if (y < size.Height - 1) distance[i] = Math.Min(distance[i], distance[i + size.Width] + 1);
            }
        return distance;
    }

    private static int BookLeftEdge(int y) => y < 246 ? 320 : Math.Max(240, 264 - (y - 245) * 3 / 4);

    private static bool KeepForeground(int rgb, int x, int y)
    {
        int red = rgb >> 16;
        int green = (rgb >> 8) & 255;
        int blue = rgb & 255;
        bool title = y < 89 && red >= 145 && red - green >= 12 && red - blue >= 18;
        bool underline = x >= 88 && x <= 217 && (y <= 93 || (x >= 187 && x <= 193 && y <= 98)) &&
            red >= 70 && red - green >= 36 && red - blue >= 20;
        // Preserve the title ink and the handrail and book beside the board.
        return title || underline ||
            (x >= 254 && y < 245) || x >= BookLeftEdge(y);
    }

    private static int[] ReadGrid(string path, Rectangle bounds, string symbols, int[] colors, bool transparent = false)
    {
        string[] rows = File.ReadAllLines(path);
        if (rows.Length != bounds.Height || symbols.Length != colors.Length)
            throw new InvalidDataException("The pixel grid does not match its bounds: " + path);
        var pixels = new int[bounds.Width * bounds.Height];
        for (int y = 0; y < rows.Length; y++)
        {
            if (rows[y].Length != bounds.Width) throw new InvalidDataException("Invalid grid row width: " + path);
            for (int x = 0; x < bounds.Width; x++)
            {
                int index = symbols.IndexOf(rows[y][x]);
                if (index < 0 && (!transparent || rows[y][x] != '.'))
                    throw new InvalidDataException("Invalid grid palette symbol: " + path);
                pixels[y * bounds.Width + x] = index < 0 ? -1 : colors[index];
            }
        }
        return pixels;
    }

    private static int ColorDistance(int first, int second)
    {
        int r = (first >> 16) - (second >> 16);
        int g = ((first >> 8) & 255) - ((second >> 8) & 255);
        int b = (first & 255) - (second & 255);
        return 2 * r * r + 4 * g * g + 3 * b * b;
    }

    private static void Tally(int rgb, int[] count, int[] red, int[] green, int[] blue)
    {
        int r = rgb >> 16, g = (rgb >> 8) & 255, b = rgb & 255;
        int bucket = (r >> 3) * 1024 + (g >> 3) * 32 + (b >> 3);
        count[bucket]++;
        red[bucket] += r;
        green[bucket] += g;
        blue[bucket] += b;
    }

    internal static int[] BuildPalette(int[] background, int[] board, bool[] mask, int[] wallColors, int limit)
    {
        const int buckets = 32 * 32 * 32;
        var count = new int[buckets];
        var red = new int[buckets];
        var green = new int[buckets];
        var blue = new int[buckets];
        for (int i = 0; i < background.Length; i++)
        {
            Tally(background[i], count, red, green, blue);
            if (mask != null && mask[i]) Tally(board[i], count, red, green, blue);
        }

        var colors = new int[buckets];
        var nearest = new int[buckets];
        var weights = new double[buckets];
        for (int i = 0; i < buckets; i++)
        {
            if (count[i] == 0) continue;
            colors[i] = ((red[i] / count[i]) << 16) | ((green[i] / count[i]) << 8) | (blue[i] / count[i]);
            nearest[i] = int.MaxValue;
            weights[i] = 4 + Math.Sqrt(count[i]);
        }

        var palette = new int[limit];
        for (int slot = 0; slot < limit; slot++)
        {
            if (slot < wallColors.Length)
            {
                palette[slot] = wallColors[slot];
            }
            else
            {
                double bestScore = 0;
                int best = -1;
                for (int i = 0; i < buckets; i++)
                {
                    if (count[i] == 0) continue;
                    double score = nearest[i] * weights[i];
                    if (score <= bestScore) continue;
                    bestScore = score;
                    best = i;
                }
                if (best < 0)
                {
                    Array.Resize(ref palette, slot);
                    break;
                }
                palette[slot] = colors[best];
            }
            for (int i = 0; i < buckets; i++)
                if (count[i] != 0) nearest[i] = Math.Min(nearest[i], ColorDistance(colors[i], palette[slot]));
        }
        return palette;
    }

    internal static int Quantize(int rgb, int[] palette)
    {
        int best = 0, distance = int.MaxValue;
        for (int i = 0; i < palette.Length; i++)
        {
            int delta = ColorDistance(rgb, palette[i]);
            if (delta >= distance) continue;
            best = i;
            distance = delta;
            if (delta == 0) break;
        }
        return palette[best];
    }

    public static void Render(string referencePath, string paperPath, int[] paperRect, int[] nativeSize,
        int[] previewSize, int scale, int paletteLimit,
        PixelLayer boardLayer, PixelLayer[] notes, int[] contourX, int[] contourY,
        string wallPath, int[] wallRect, int feather, int rightFadeEnd, string wallSymbols, int[] wallColors,
        string backgroundGrid, string backgroundSymbols, int[] backgroundColors,
        string backgroundPath, string previewPath, MenuTitleMotion title, MenuEntrance entrance)
    {
        var size = new Size(nativeSize[0], nativeSize[1]);
        var boardArea = boardLayer.Bounds;
        var paperArea = Rect(paperRect);
        var repairArea = Rect(wallRect);
        var wall = ReadGrid(wallPath, repairArea, wallSymbols, wallColors);
        if (contourX.Length != contourY.Length || contourX.Length < 3 || scale < 1 || feather < 1 ||
            paletteLimit < wallColors.Length ||
            !new Rectangle(Point.Empty, size).Contains(boardArea) ||
            previewSize[0] != size.Width * scale || previewSize[1] != size.Height * scale)
            throw new InvalidDataException("The layer geometry does not fit the menu canvas.");

        using (var reference = new Bitmap(referencePath))
        using (var paper = new Bitmap(paperPath))
        using (var backgroundImage = new Bitmap(size.Width, size.Height, PixelFormat.Format32bppArgb))
        using (var preview = new Bitmap(previewSize[0], previewSize[1], PixelFormat.Format32bppArgb))
        {
            if (paper.Size != paperArea.Size || size.Width != (reference.Width + scale - 1) / scale ||
                size.Height != (reference.Height + scale - 1) / scale)
                throw new InvalidDataException("The paper or source canvas has unexpected dimensions.");

            var referenceRgb = new int[size.Width * size.Height];
            var mask = new bool[referenceRgb.Length];
            var sample = new long[scale * scale];
            for (int y = 0; y < size.Height; y++)
            {
                for (int x = 0; x < size.Width; x++)
                {
                    int i = y * size.Width + x;
                    referenceRgb[i] = Sample(reference, null, Rectangle.Empty, x, y, scale, sample);
                    mask[i] = Inside(x + 0.5, y + 0.5, contourX, contourY);
                }
            }

            // Include small wood chips adjacent to the traced edge.
            int[] distance = MaskDistance(mask, size);
            for (int y = boardArea.Top; y < boardArea.Bottom; y++)
                for (int x = boardArea.Left; x < boardArea.Right; x++)
                {
                    int i = y * size.Width + x, rgb = referenceRgb[i];
                    int r = rgb >> 16;
                    if (distance[i] == 1 && !KeepForeground(rgb, x, y) &&
                        r > 35 && r - (rgb & 255) > 4 && r - ((rgb >> 8) & 255) > 4)
                        mask[i] = true;
                }

            var background = new int[referenceRgb.Length];
            var board = new int[referenceRgb.Length];
            int boardCount = 0;
            for (int y = 0; y < size.Height; y++)
            {
                for (int x = 0; x < size.Width; x++)
                {
                    int i = y * size.Width + x;
                    background[i] = referenceRgb[i];
                    if (mask[i])
                    {
                        if (!boardArea.Contains(x, y) || !repairArea.Contains(x, y))
                            throw new InvalidDataException("The traced board is outside a layer.");
                        board[i] = Sample(reference, paper, paperArea, x, y, scale, sample);
                        boardCount++;
                    }
                    if (repairArea.Contains(x, y) && (mask[i] || !KeepForeground(referenceRgb[i], x, y)))
                    {
                        int edge = Math.Min(Math.Min(y - repairArea.Top, repairArea.Bottom - 1 - y),
                            Math.Min(rightFadeEnd - x, BookLeftEdge(y) - x) * 2);
                        int amount = mask[i] ? feather : Math.Clamp(edge, 0, feather);
                        int fill = wall[(y - repairArea.Y) * repairArea.Width + x - repairArea.X];
                        background[i] = Blend(referenceRgb[i], fill, amount, feather);
                    }
                }
            }
            if (boardCount == 0 || boardCount >= boardArea.Width * boardArea.Height)
                throw new InvalidDataException("The board layer needs visible pixels and transparent corners.");

            // Derive the title palette from its original scene before painting the new board.
            int[] palette = BuildPalette(background, board, mask, wallColors, paletteLimit);
            for (int i = 0; i < background.Length; i++)
                background[i] = Quantize(background[i], palette);

            int[] titleFrame = title.Export(background, mask, size, palette);
            background = ReadGrid(backgroundGrid, new Rectangle(Point.Empty, size), backgroundSymbols, backgroundColors);
            for (int y = 0; y < size.Height; y++)
                for (int x = 0; x < size.Width; x++)
                    backgroundImage.SetPixel(x, y, Opaque(background[y * size.Width + x]));

            entrance.Export(background, size);
            entrance.PaintLit(background, size);
            boardLayer.Save();
            boardLayer.Paint(background, size);
            foreach (PixelLayer note in notes)
            {
                note.Save();
                note.Paint(background, size);
            }
            for (int y = 0; y < preview.Height; y++)
                for (int x = 0; x < preview.Width; x++)
                {
                    int nx = x / scale, ny = y / scale;
                    int i = ny * size.Width + nx;
                    int rgb = background[i];
                    if (title.Bounds.Contains(nx, ny))
                    {
                        int ink = titleFrame[(ny - title.Bounds.Y) * title.Bounds.Width + nx - title.Bounds.X];
                        if (ink != 0) rgb = ink;
                    }
                    preview.SetPixel(x, y, Opaque(rgb));
                }

            backgroundImage.Save(backgroundPath, ImageFormat.Png);
            preview.Save(previewPath, ImageFormat.Png);
            Console.WriteLine("PASS: " + size.Width + "x" + size.Height + " unlit background, separate character, lamp, board and " +
                notes.Length + " note layers on an exact " + scale + "x grid.");
        }
    }
}
'@
$titleSource = Get-Content -LiteralPath (Join-Path $titleFolder 'title-motion.cs') -Raw
$entranceSource = Get-Content -LiteralPath (Join-Path $entranceFolder 'menu-entrance.cs') -Raw
$gifSource = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../animation-gif.cs') -Raw
Add-Type -ReferencedAssemblies $sceneReferences -TypeDefinition (
    @($sceneSource, $titleSource, $entranceSource, $gifSource) -join [Environment]::NewLine
)

$titleLayers = foreach ($layer in $titleAtlas.layers) {
    [MenuTitleMotion+InkLayer]::new(
        $layer.id, $layer.tone, [int[]]@(foreach ($box in $layer.regions) { $box }),
        $layer.strength, $layer.phase
    )
}
$titleMotion = [MenuTitleMotion]::new(
    [int[]]$titleAtlas.nativeBounds, $titleAtlas.columns, $titleAtlas.rows, $titleAtlas.frames,
    [int[]]$titleAtlas.frameDurationsMs, $titleAtlas.previewScale, [double[]]$titleAtlas.contourPhases,
    (Join-Path $titleFolder $titleAtlas.image), (Join-Path $titleFolder $titleAtlas.sheet),
    (Join-Path $titleFolder $titleAtlas.preview), [MenuTitleMotion+InkLayer[]]$titleLayers
)

function New-MenuPixelLayer($layer, $folder, $palette) {
    $entries = @($palette.PSObject.Properties)
    $symbols = -join @($entries | ForEach-Object Name)
    $colors = [int[]]@($entries | ForEach-Object { [Convert]::ToInt32($_.Value.TrimStart('#'), 16) })
    $opacities = [int[]]@(if ($null -ne $layer.opacity) {
        foreach ($entry in $entries) { $layer.opacity.PSObject.Properties[$entry.Name].Value }
    })
    [ExportBoogiScene+PixelLayer]::new(
        (Join-Path $folder $layer.source), (Join-Path $folder $layer.image),
        [int[]]$layer.nativeBounds, [int[]]@($layer.anchor | Where-Object { $null -ne $_ }), $symbols, $colors, $opacities
    )
}
$boardLayer = New-MenuPixelLayer $layout.board $PSScriptRoot $layout.board.palette
$notes = foreach ($note in $noteAtlas.layers) {
    New-MenuPixelLayer $note $noteFolder $noteAtlas.palette
}
$lamps = foreach ($lamp in $entranceAtlas.lamps) {
    New-MenuPixelLayer $lamp $entranceFolder $entranceAtlas.lampPalette
}
$phases = foreach ($frame in $entranceAtlas.frames) {
    [MenuEntrance+Phase]::new($frame.lamp, $frame.glowOpacity, $frame.shadowOpacity, $frame.blackoutOpacity, $frame.durationMs)
}
$boogi = $entranceAtlas.boogi
$entrance = [MenuEntrance]::new(
    [ExportBoogiScene+PixelLayer]::new(
        (Join-Path $entranceFolder $boogi.image), [int[]]$boogi.nativePosition, $boogi.scale
    ),
    (New-MenuPixelLayer $entranceAtlas.shadow $entranceFolder $entranceAtlas.shadow.palette),
    (New-MenuPixelLayer $entranceAtlas.glow $entranceFolder $entranceAtlas.glow.palette),
    [ExportBoogiScene+PixelLayer[]]$lamps, [MenuEntrance+Phase[]]$phases,
    [int[]]$entranceAtlas.previewCrop, $entranceAtlas.previewScale, (Join-Path $entranceFolder $entranceAtlas.preview)
)

[ExportBoogiScene]::Render(
    (Join-Path $PSScriptRoot $layout.reference), $paperPath, [int[]]$paperLayout.paperPatch.rect,
    [int[]]$layout.nativeCanvas, [int[]]$layout.previewCanvas, $layout.scale, $layout.paletteLimit,
    $boardLayer, [ExportBoogiScene+PixelLayer[]]$notes,
    [int[]]@($layout.board.contour | ForEach-Object { $_[0] }),
    [int[]]@($layout.board.contour | ForEach-Object { $_[1] }),
    (Join-Path $PSScriptRoot $layout.wallRepair.source), [int[]]$layout.wallRepair.nativeBounds,
    $layout.wallRepair.featherPixels, $layout.wallRepair.rightFadeEnd, $wallSymbols, [int[]]$wallRgb,
    (Join-Path $PSScriptRoot $layout.backgroundGrid.source), $backdropSymbols, [int[]]$backdropRgb,
    (Join-Path $PSScriptRoot $layout.background), (Join-Path $PSScriptRoot $layout.preview), $titleMotion, $entrance
)
