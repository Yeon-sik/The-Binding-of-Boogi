param()
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$drawingReferences = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($drawingDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $drawingReferences += [System.Reflection.Assembly]::Load($drawingDependency).Location
}

$atlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Raw | ConvertFrom-Json
if ($atlas.loopDurationMs -ne $atlas.sequence.Count * $atlas.frameDurationMs) {
    throw 'Drawing loop duration does not match the frame sequence.'
}

$drawingSource = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;

public static class ExportBoardDrawings
{
    public sealed class Drawing
    {
        public readonly string Source;
        public readonly Point Position;
        public readonly Rectangle InkBounds;
        public readonly int Cutoff, Phase;
        public readonly Color Dark, Light;

        public Drawing(string source, int[] position, int[] inkBounds, int cutoff, int phase, int dark, int light)
        {
            Source = source;
            Position = new Point(position[0], position[1]);
            InkBounds = new Rectangle(inkBounds[0], inkBounds[1], inkBounds[2], inkBounds[3]);
            Cutoff = cutoff;
            Phase = phase;
            Dark = Opaque(dark);
            Light = Opaque(light);
        }
    }

    private static Color Opaque(int rgb) => Color.FromArgb(rgb | unchecked((int)0xFF000000));

    private static byte[][] ReadFrames(string path, Size frame, int frameCount)
    {
        string[] rows = Array.FindAll(File.ReadAllLines(path), line => !string.IsNullOrWhiteSpace(line));
        if (rows.Length != frame.Height * frameCount)
            throw new InvalidDataException("Unexpected frame count in " + path);
        var frames = new byte[frameCount][];
        var shapes = new string[frameCount];
        for (int f = 0; f < frameCount; f++)
        {
            shapes[f] = string.Join("", rows, f * frame.Height, frame.Height);
            if (Array.IndexOf(shapes, shapes[f], 0, f) >= 0)
                throw new InvalidDataException("Repeated drawing pose in " + path);
            var pixels = new byte[frame.Width * frame.Height];
            for (int y = 0; y < frame.Height; y++)
            {
                string row = rows[f * frame.Height + y];
                if (row.Length != frame.Width) throw new InvalidDataException("Invalid drawing grid width.");
                for (int x = 0; x < frame.Width; x++)
                {
                    char pixel = row[x];
                    if (pixel == '.') continue;
                    if ((pixel != '#' && pixel != '+') || x == 0 || y == 0 ||
                        x == frame.Width - 1 || y == frame.Height - 1)
                        throw new InvalidDataException("Invalid ink symbol or missing sprite padding.");
                    pixels[y * frame.Width + x] = (byte)(pixel == '#' ? 1 : 2);
                }
            }
            frames[f] = pixels;
        }
        return frames;
    }

    private static bool NearStroke(byte[] trace, Size size, int x, int y)
    {
        for (int dy = Math.Max(0, y - 1); dy <= Math.Min(size.Height - 1, y + 1); dy++)
            for (int dx = Math.Max(0, x - 1); dx <= Math.Min(size.Width - 1, x + 1); dx++)
                if (trace[dy * size.Width + dx] != 0) return true;
        return false;
    }

    private static Color SamplePaper(Color[] source, bool[] ink, Size tile, int x, int y, int cutoff)
    {
        const int radius = 13;
        double red = 0, green = 0, blue = 0, weight = 0;
        for (int sy = Math.Max(0, y - radius); sy < Math.Min(tile.Height, y + radius + 1); sy++)
        {
            for (int sx = Math.Max(0, x - radius); sx < Math.Min(tile.Width, x + radius + 1); sx++)
            {
                int p = sy * tile.Width + sx;
                Color pixel = source[p];
                int distance = (sy - y) * (sy - y) + (sx - x) * (sx - x);
                if (distance > radius * radius || ink[p] || pixel.R <= cutoff) continue;
                double amount = 1.0 / (distance + 1);
                red += pixel.R * amount;
                green += pixel.G * amount;
                blue += pixel.B * amount;
                weight += amount;
            }
        }
        if (weight == 0) throw new InvalidDataException("Missing paper beside an original ink stroke.");
        return Color.FromArgb((int)Math.Round(red / weight), (int)Math.Round(green / weight),
            (int)Math.Round(blue / weight));
    }

    private static Color[] CleanPaper(Bitmap reference, Drawing drawing, byte[] trace, Size frame, Size tile, int scale)
    {
        var bounds = new Rectangle(drawing.Position, tile);
        if (!new Rectangle(Point.Empty, reference.Size).Contains(bounds) || !bounds.Contains(drawing.InkBounds))
            throw new InvalidDataException("Drawing patch leaves the reference.");
        var source = new Color[tile.Width * tile.Height];
        var ink = new bool[source.Length];
        for (int y = 0; y < tile.Height; y++)
        {
            for (int x = 0; x < tile.Width; x++)
            {
                int xx = bounds.X + x, yy = bounds.Y + y;
                int p = y * tile.Width + x;
                source[p] = reference.GetPixel(xx, yy);
                if (!drawing.InkBounds.Contains(xx, yy) || source[p].R > drawing.Cutoff ||
                    !NearStroke(trace, frame, x / scale, y / scale)) continue;
                // Include the soft edge of the old stroke when restoring the paper beneath it.
                for (int dy = Math.Max(0, y - 2); dy <= Math.Min(tile.Height - 1, y + 2); dy++)
                    for (int dx = Math.Max(0, x - 2); dx <= Math.Min(tile.Width - 1, x + 2); dx++)
                        ink[dy * tile.Width + dx] = true;
            }
        }
        var paper = (Color[])source.Clone();
        for (int y = 0; y < tile.Height; y++)
            for (int x = 0; x < tile.Width; x++)
                if (ink[y * tile.Width + x])
                    paper[y * tile.Width + x] = SamplePaper(source, ink, tile, x, y, drawing.Cutoff);
        return paper;
    }

    private static readonly int[] PreviewPaperColors =
    {
        0x1A1C29, 0x2B2434, 0x3C2C3B, 0x503746, 0x624752, 0x76565D, 0x886864,
        0x967571, 0xA18176, 0xAC8B80, 0xB59588, 0xBC9C8F, 0xC2A497, 0xCAA99A,
        0xCDAA94, 0xD2AF98, 0xD7B49E, 0xDCBAA4, 0xE1BFA8, 0xE7C6AE, 0xEDCDB7
    };

    private static byte PaperIndex(Color pixel, Color[] palette)
    {
        int bestDistance = int.MaxValue;
        byte best = 0;
        for (byte i = 0; i < PreviewPaperColors.Length; i++)
        {
            Color candidate = palette[i];
            int r = pixel.R - candidate.R, g = pixel.G - candidate.G, b = pixel.B - candidate.B;
            int distance = r * r + 2 * g * g + b * b;
            if (distance >= bestDistance) continue;
            bestDistance = distance;
            best = i;
        }
        return best;
    }

    private static void WritePreview(string path, Drawing[] drawings, Color[][] paper, byte[][][] poses,
        Size frame, Size tile, int scale, int[] sequence, int duration)
    {
        const int margin = 8;
        const int gap = 12;
        const int zoom = 2;
        int width = margin * 2 + drawings.Length * tile.Width + (drawings.Length - 1) * gap;
        int height = margin * 2 + tile.Height;
        int inkStart = PreviewPaperColors.Length;
        var palette = new Color[inkStart + drawings.Length * 2];
        for (int i = 0; i < inkStart; i++) palette[i] = Opaque(PreviewPaperColors[i]);
        var background = new byte[width * height];
        for (int row = 0; row < drawings.Length; row++)
        {
            palette[inkStart + row * 2] = drawings[row].Dark;
            palette[inkStart + row * 2 + 1] = drawings[row].Light;
            int left = margin + row * (tile.Width + gap);
            for (int y = 0; y < tile.Height; y++)
                for (int x = 0; x < tile.Width; x++)
                    background[(margin + y) * width + left + x] = PaperIndex(paper[row][y * tile.Width + x], palette);
        }

        var frames = new byte[sequence.Length][];
        for (int f = 0; f < sequence.Length; f++)
        {
            var image = (byte[])background.Clone();
            for (int row = 0; row < drawings.Length; row++)
            {
                byte[] drawing = poses[row][sequence[(f + drawings[row].Phase) % sequence.Length]];
                int left = margin + row * (tile.Width + gap);
                for (int y = 0; y < tile.Height; y++)
                {
                    for (int x = 0; x < tile.Width; x++)
                    {
                        byte ink = drawing[(y / scale) * frame.Width + x / scale];
                        if (ink != 0) image[(margin + y) * width + left + x] = (byte)(inkStart + row * 2 + ink - 1);
                    }
                }
            }
            int scaledWidth = width * zoom, scaledHeight = height * zoom;
            var enlarged = new byte[scaledWidth * scaledHeight];
            for (int y = 0; y < scaledHeight; y++)
                for (int x = 0; x < scaledWidth; x++)
                    enlarged[y * scaledWidth + x] = image[(y / zoom) * width + x / zoom];
            frames[f] = enlarged;
        }
        UiAnimationGif.Save(path, frames, palette, width * zoom, height * zoom, duration, zoom);
    }

    public static void Run(string referencePath, string sheetPath, string paperPath, string previewPath,
        int[] frameSize, int[] tileSize, int scale, int count, int[] sequence, int duration, Drawing[] drawings)
    {
        var frame = new Size(frameSize[0], frameSize[1]);
        var tile = new Size(tileSize[0], tileSize[1]);
        if (tile.Width != frame.Width * scale || tile.Height != frame.Height * scale ||
            duration <= 0 || duration % 10 != 0 ||
            Array.Exists(sequence, f => f < 0 || f >= count) ||
            Array.Exists(drawings, drawing => drawing.Phase < 0 || drawing.Phase >= sequence.Length))
            throw new InvalidDataException("Invalid drawing animation dimensions or timing.");

        var poses = new byte[drawings.Length][][];
        var paper = new Color[drawings.Length][];
        using (var reference = new Bitmap(referencePath))
        using (var sheet = new Bitmap(frame.Width * count, frame.Height * drawings.Length, PixelFormat.Format32bppArgb))
        using (var patches = new Bitmap(tile.Width, tile.Height * drawings.Length, PixelFormat.Format32bppArgb))
        {
            for (int row = 0; row < drawings.Length; row++)
            {
                Drawing drawing = drawings[row];
                poses[row] = ReadFrames(drawing.Source, frame, count);
                paper[row] = CleanPaper(reference, drawing, poses[row][0], frame, tile, scale);
                for (int y = 0; y < tile.Height; y++)
                    for (int x = 0; x < tile.Width; x++)
                        patches.SetPixel(x, y + row * tile.Height, paper[row][y * tile.Width + x]);

                for (int f = 0; f < count; f++)
                {
                    for (int y = 0; y < frame.Height; y++)
                    {
                        for (int x = 0; x < frame.Width; x++)
                        {
                            byte ink = poses[row][f][y * frame.Width + x];
                            if (ink != 0)
                                sheet.SetPixel(x + f * frame.Width, y + row * frame.Height,
                                    ink == 1 ? drawing.Dark : drawing.Light);
                        }
                    }
                }
            }
            sheet.Save(sheetPath, ImageFormat.Png);
            patches.Save(paperPath, ImageFormat.Png);
        }
        WritePreview(previewPath, drawings, paper, poses, frame, tile, scale, sequence, duration);
        Console.WriteLine("PASS: " + drawings.Length + " drawings × " + count +
            " native poses, original note placements and " + (sequence.Length * duration) + " ms GIF loop.");
    }
}
'@
$drawingGifSource = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../animation-gif.cs') -Raw
Add-Type -ReferencedAssemblies $drawingReferences -TypeDefinition ($drawingSource + [Environment]::NewLine + $drawingGifSource)

$drawings = foreach ($drawing in $atlas.drawings) {
    [ExportBoardDrawings+Drawing]::new(
        (Join-Path $PSScriptRoot $drawing.source), [int[]]$drawing.position, [int[]]$drawing.sourceInkBounds,
        $drawing.paperInkCutoff, $drawing.phase,
        [Convert]::ToInt32($drawing.palette.'#'.TrimStart('#'), 16),
        [Convert]::ToInt32($drawing.palette.'+'.TrimStart('#'), 16)
    )
}

[ExportBoardDrawings]::Run(
    (Join-Path $PSScriptRoot $atlas.reference), (Join-Path $PSScriptRoot $atlas.sheet),
    (Join-Path $PSScriptRoot $atlas.paperSheet), (Join-Path $PSScriptRoot $atlas.preview),
    [int[]]$atlas.frameSize, [int[]]$atlas.paperTileSize, $atlas.scale, $atlas.frameCount,
    [int[]]$atlas.sequence, $atlas.frameDurationMs, [ExportBoardDrawings+Drawing[]]$drawings
)
