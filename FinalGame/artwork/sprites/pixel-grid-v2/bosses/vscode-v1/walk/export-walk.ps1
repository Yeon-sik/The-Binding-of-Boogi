param()
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$walkDrawingReferences = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($walkDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $walkDrawingReferences += [System.Reflection.Assembly]::Load($walkDependency).Location
}

$walkAtlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Raw | ConvertFrom-Json
$walkParentAtlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../atlas.json') -Raw | ConvertFrom-Json
$walkSymbols = -join @($walkParentAtlas.palette | ForEach-Object { $_.symbol })
$walkRgb = @($walkParentAtlas.palette | ForEach-Object { [Convert]::ToInt32($_.hex.TrimStart('#'), 16) })
if ($walkAtlas.frames -ne $walkAtlas.poses.Count -or
    $walkAtlas.rows * $walkAtlas.columns -ne $walkAtlas.frames -or
    $walkAtlas.loopDurationMs -ne $walkAtlas.frames * $walkAtlas.frameDurationMs) {
    throw 'Walk frame metadata does not match the sheet and loop.'
}

$walkExporterSource = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;

public sealed class ExportVSCodeWalk
{
    private const int SourceSize = 128;
    private const int FrameSize = 144;
    private const int Pad = (FrameSize - SourceSize) / 2;
    private const int Ground = Pad + 119;
    private const int ArmRoot = 72;
    private const int ClawStart = 94;
    private const int LegRoot = 99;
    private const int FootStart = 111;

    private readonly byte[,] core = new byte[SourceSize, SourceSize];
    private readonly byte[,] leftArm = new byte[SourceSize, SourceSize];
    private readonly byte[,] rightArm = new byte[SourceSize, SourceSize];
    private readonly byte[,] leftLeg = new byte[SourceSize, SourceSize];
    private readonly byte[,] rightLeg = new byte[SourceSize, SourceSize];
    private readonly byte outline;

    private ExportVSCodeWalk(string[] grid, string symbols)
    {
        outline = (byte)(symbols.IndexOf('K') + 1);
        if (grid.Length != SourceSize || outline == 0)
            throw new InvalidDataException("Invalid idle grid or missing outline color.");
        for (int y = 0; y < SourceSize; y++)
        {
            if (grid[y].Length != SourceSize) throw new InvalidDataException("Invalid idle grid width.");
            for (int x = 0; x < SourceSize; x++)
            {
                char symbol = grid[y][x];
                if (symbol == '.') continue;
                int index = symbols.IndexOf(symbol);
                if (index < 0) throw new InvalidDataException("Unknown idle palette symbol: " + symbol);
                byte pixel = (byte)(index + 1);
                if (y >= ArmRoot && x < 28)
                    leftArm[y, x] = pixel;
                else if (y >= ArmRoot && x >= 97)
                    rightArm[y, x] = pixel;
                else if (y > LegRoot && (y > 101 || x >= 39))
                {
                    byte[,] leg = x < 62 ? leftLeg : rightLeg;
                    leg[y, x] = pixel;
                }
                else
                    core[y, x] = pixel;
            }
        }

        // One row of the leg roots stays under the lower chassis.
        for (int x = 39; x <= 59; x++) leftLeg[LegRoot, x] = core[LegRoot, x];
        for (int x = 63; x <= 85; x++) rightLeg[LegRoot, x] = core[LegRoot, x];
    }

    private static void PaintRow(byte[] frame, byte[,] layer, int sourceY, int destY, int shiftX)
    {
        for (int x = 0; x < SourceSize; x++)
        {
            byte pixel = layer[sourceY, x];
            if (pixel == 0) continue;
            int destX = Pad + x + shiftX;
            if (destX < 4 || destX >= FrameSize - 4 || destY < 4 || destY >= FrameSize - 4)
                throw new InvalidDataException("Walk pose exceeds four-pixel padding.");
            frame[destY * FrameSize + destX] = pixel;
        }
    }

    private static void PaintLimb(byte[] frame, byte[,] layer, int root, int rigidStart,
        int rootX, int rootY, int tipX, int tipY)
    {
        int cableRows = rigidStart - root;
        int posedRows = cableRows + tipY - rootY;
        if (posedRows < 2) throw new InvalidDataException("Walk pose folds a cable into its joint.");
        for (int row = 0; row < posedRows; row++)
        {
            int sourceY = root + (int)Math.Round(row * (cableRows - 1.0) / (posedRows - 1));
            int shiftX = rootX + (int)Math.Round((tipX - rootX) * row / (double)(posedRows - 1));
            PaintRow(frame, layer, sourceY, Pad + root + rootY + row, shiftX);
        }
        for (int y = rigidStart; y < SourceSize; y++)
            PaintRow(frame, layer, y, Pad + y + tipY, tipX);
    }

    private byte[] MakeFrame(int x, int y, int leftLift, int rightLift, int swing)
    {
        var frame = new byte[FrameSize * FrameSize];
        // The swinging foot moves outward by two pixels. Its opposite foot keeps its idle footprint.
        PaintLimb(frame, leftLeg, LegRoot, FootStart, x, y, -Math.Min(leftLift, 4) / 2, -leftLift);
        PaintLimb(frame, rightLeg, LegRoot, FootStart, x, y, Math.Min(rightLift, 4) / 2, -rightLift);
        PaintLimb(frame, leftArm, ArmRoot, ClawStart, x, y, x + swing, y - swing);
        PaintLimb(frame, rightArm, ArmRoot, ClawStart, x, y, x + swing, y + swing);
        for (int row = 0; row < SourceSize; row++)
            PaintRow(frame, core, row, Pad + row + y, x);

        for (int row = 4; row < FrameSize - 4; row++)
        {
            for (int col = 4; col < FrameSize - 4; col++)
            {
                int p = row * FrameSize + col;
                if (frame[p] != 0 && (frame[p - 1] == 0 || frame[p + 1] == 0 ||
                    frame[p - FrameSize] == 0 || frame[p + FrameSize] == 0))
                    frame[p] = outline;
            }
        }
        return frame;
    }

    private void ValidateFrame(byte[] frame, int index, int x, int y, int leftLift, int rightLift)
    {
        if (Array.FindLastIndex(frame, pixel => pixel != 0) / FrameSize != Ground ||
            (leftLift != 0 && rightLift != 0))
            throw new InvalidDataException("Walk frame " + index + " lost its ground contact.");

        for (int row = 65; row <= 94; row++)
        {
            for (int col = 40; col <= 91; col++)
            {
                int target = (Pad + row + y) * FrameSize + Pad + col + x;
                if (frame[target] != core[row, col])
                    throw new InvalidDataException("Walk frame " + index + " altered the front-facing screen.");
            }
        }

        int first = Array.FindIndex(frame, pixel => pixel != 0);
        var visited = new bool[frame.Length];
        var queue = new int[frame.Length];
        visited[first] = true;
        queue[0] = first;
        int count = 1;
        int[] neighbours = { -1, 1, -FrameSize, FrameSize };
        for (int read = 0; read < count; read++)
        {
            foreach (int delta in neighbours)
            {
                int next = queue[read] + delta;
                if (visited[next] || frame[next] == 0) continue;
                visited[next] = true;
                queue[count++] = next;
            }
        }
        for (int p = 0; p < frame.Length; p++)
        {
            if (frame[p] != 0 && !visited[p])
                throw new InvalidDataException("Walk frame " + index + " has a detached cable pixel at " +
                    (p % FrameSize) + ", " + (p / FrameSize) + ".");
        }
    }

    private static void WriteSheet(string path, byte[][] frames, Color[] palette, int columns)
    {
        using (var sheet = new Bitmap(FrameSize * columns, FrameSize * (frames.Length / columns),
            PixelFormat.Format32bppArgb))
        {
            for (int f = 0; f < frames.Length; f++)
            {
                int left = f % columns * FrameSize;
                int top = f / columns * FrameSize;
                for (int row = 0; row < FrameSize; row++)
                {
                    for (int col = 0; col < FrameSize; col++)
                    {
                        byte color = frames[f][row * FrameSize + col];
                        if (color != 0) sheet.SetPixel(left + col, top + row, palette[color]);
                    }
                }
            }
            sheet.Save(path, ImageFormat.Png);
        }
    }

    private static void WritePreview(string path, byte[][] frames, Color[] palette, int scale, int duration)
    {
        int size = FrameSize * scale;
        int shadow = palette.Length;
        var previewColors = new Color[palette.Length + 1];
        palette.CopyTo(previewColors, 0);
        previewColors[0] = Color.FromArgb(42, 46, 52);
        previewColors[shadow] = Color.FromArgb(31, 35, 43);
        var previewFrames = new byte[frames.Length][];
        const int shadowWidth = 37;
        const int shadowHeight = 3;
        for (int f = 0; f < frames.Length; f++)
        {
            var preview = new byte[size * size];
            for (int row = 0; row < size; row++)
            {
                int nativeY = row / scale;
                int dy = nativeY - Ground - 2;
                for (int col = 0; col < size; col++)
                {
                    int nativeX = col / scale;
                    int dx = nativeX - FrameSize / 2;
                    byte color = frames[f][nativeY * FrameSize + nativeX];
                    if (color == 0 &&
                        dx * dx * shadowHeight * shadowHeight + dy * dy * shadowWidth * shadowWidth <=
                        shadowWidth * shadowWidth * shadowHeight * shadowHeight)
                        color = (byte)shadow;
                    preview[row * size + col] = color;
                }
            }
            previewFrames[f] = preview;
        }
        BossAnimationGif.Save(path, previewFrames, previewColors, size, size, duration, scale);
    }

    public static void Run(string gridPath, string sheetPath, string gifPath, string symbols, int[] rgb,
        int width, int height, int columns, int duration, int scale, int[] x, int[] y,
        int[] leftLift, int[] rightLift, int[] swing)
    {
        if (width != FrameSize || height != FrameSize || duration <= 0 || duration % 10 != 0 || scale < 1 ||
            symbols.Length != rgb.Length || rgb.Length > 30)
            throw new InvalidDataException("Invalid frame, palette or GIF metadata.");
        var walk = new ExportVSCodeWalk(File.ReadAllLines(gridPath), symbols);
        var palette = new Color[rgb.Length + 1];
        for (int i = 0; i < rgb.Length; i++)
            palette[i + 1] = Color.FromArgb(rgb[i] | unchecked((int)0xFF000000));
        var frames = new byte[x.Length][];
        for (int f = 0; f < frames.Length; f++)
        {
            frames[f] = walk.MakeFrame(x[f], y[f], leftLift[f], rightLift[f], swing[f]);
            walk.ValidateFrame(frames[f], f, x[f], y[f], leftLift[f], rightLift[f]);
        }
        WriteSheet(sheetPath, frames, palette, columns);
        WritePreview(gifPath, frames, palette, scale, duration);
        Console.WriteLine("PASS: " + frames.Length + " connected front frames, fixed screen detail, planted foot, " +
            "four-pixel padding and " + (frames.Length * duration) + " ms GIF loop.");
    }
}
'@
$walkGifSource = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../../animation-gif.cs') -Raw
Add-Type -ReferencedAssemblies $walkDrawingReferences -TypeDefinition ($walkExporterSource + [Environment]::NewLine + $walkGifSource)

[ExportVSCodeWalk]::Run(
    (Join-Path $PSScriptRoot $walkAtlas.source),
    (Join-Path $PSScriptRoot $walkAtlas.sheet),
    (Join-Path $PSScriptRoot $walkAtlas.preview),
    $walkSymbols, $walkRgb, $walkAtlas.frameWidth, $walkAtlas.frameHeight,
    $walkAtlas.columns, $walkAtlas.frameDurationMs, $walkAtlas.previewScale,
    @($walkAtlas.poses.x), @($walkAtlas.poses.y), @($walkAtlas.poses.leftLift),
    @($walkAtlas.poses.rightLift), @($walkAtlas.poses.armSwing)
)
