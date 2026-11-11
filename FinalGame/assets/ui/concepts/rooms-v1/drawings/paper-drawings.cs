public sealed class RoomPaperDrawings
{
    public sealed class Drawing
    {
        public readonly string Screen, GridPath;
        public readonly Point Position;
        public readonly int Phase;
        public readonly Color Dark, Light;

        public Drawing(string screen, string gridPath, int[] position, int phase, int dark, int light)
        {
            Screen = screen;
            GridPath = gridPath;
            Position = new Point(position[0], position[1]);
            Phase = phase;
            Dark = BoogiButtonArt.Opaque(dark);
            Light = BoogiButtonArt.Opaque(light);
        }
    }

    private readonly string sheetPath, previewPath;
    private readonly Size frameSize;
    private readonly int frameCount, duration;
    private readonly int[] sequence;
    private readonly Drawing[] drawings;
    internal readonly Rectangle PreviewCrop;
    internal int PreviewFrames => sequence.Length;

    private const int PreviewMargin = 10;
    private const int PreviewGap = 18;

    private static readonly int[] PreviewRgb =
    {
        0x141521, 0x26243A, 0x403144, 0x624653, 0x805A5C, 0x9F7C70, 0xAF8874, 0xBC977F,
        0xCCA78C, 0xD9B397, 0xE2C0A6, 0xEACDB3, 0x222739, 0x354E41, 0x5F4D49, 0x665044,
        0x3B2431, 0x743347, 0xB36970, 0xCFB398, 0xEED2AC, 0xE2BDA6, 0xC8AD98, 0xD7B79C,
        0xCFC2A3, 0x0C1120, 0x3E4971, 0xA9BFD8, 0xFFEDD8, 0xA47E6C, 0x9D7969, 0xB9927E
    };

    internal Color PreviewBackdrop => BoogiButtonArt.Opaque(PreviewRgb[0]);

    public RoomPaperDrawings(string sheetPath, string previewPath, int[] frameSize, int frameCount,
        int[] sequence, int duration, int[] previewCrop, Drawing[] drawings)
    {
        this.sheetPath = sheetPath;
        this.previewPath = previewPath;
        this.frameSize = new Size(frameSize[0], frameSize[1]);
        this.frameCount = frameCount;
        this.sequence = sequence;
        this.duration = duration;
        this.drawings = drawings;
        PreviewCrop = new Rectangle(previewCrop[0], previewCrop[1], previewCrop[2], previewCrop[3]);
        if (frameCount < 2 || sequence.Length < 2 || duration < 10 || duration % 10 != 0 ||
            Array.Exists(sequence, frame => frame < 0 || frame >= frameCount) ||
            Array.Exists(drawings, drawing => drawing.Phase < 0 || drawing.Phase >= sequence.Length))
            throw new InvalidDataException("Invalid paper drawing frame sequence.");
    }

    private void PaintSheetRow(Bitmap sheet, int row)
    {
        Drawing drawing = drawings[row];
        string[] rows = Array.FindAll(File.ReadAllLines(drawing.GridPath), line => line.Length != 0);
        if (rows.Length != frameSize.Height * frameCount)
            throw new InvalidDataException("Paper drawing grid length differs from the atlas.");

        var poses = new string[frameCount];
        for (int f = 0; f < frameCount; f++)
        {
            string pose = string.Join("", rows, f * frameSize.Height, frameSize.Height);
            if (pose.IndexOf('#') < 0 || Array.IndexOf(poses, pose, 0, f) >= 0)
                throw new InvalidDataException("A paper drawing pose is empty or repeated.");
            poses[f] = pose;
            for (int y = 0; y < frameSize.Height; y++)
            {
                string line = rows[f * frameSize.Height + y];
                if (line.Length != frameSize.Width) throw new InvalidDataException("Invalid paper drawing width.");
                for (int x = 0; x < frameSize.Width; x++)
                {
                    char symbol = line[x];
                    if (symbol == '.') continue;
                    if ((symbol != '#' && symbol != '+') || x == 0 || y == 0 ||
                        x == frameSize.Width - 1 || y == frameSize.Height - 1)
                        throw new InvalidDataException("Invalid ink or missing drawing padding.");
                    sheet.SetPixel(f * frameSize.Width + x, row * frameSize.Height + y,
                        symbol == '#' ? drawing.Dark : drawing.Light);
                }
            }
        }
    }

    internal Bitmap ExportSheet()
    {
        var sheet = new Bitmap(frameSize.Width * frameCount, frameSize.Height * drawings.Length, PixelFormat.Format32bppArgb);
        try
        {
            for (int row = 0; row < drawings.Length; row++) PaintSheetRow(sheet, row);
            sheet.Save(sheetPath, ImageFormat.Png);
            return sheet;
        }
        catch
        {
            sheet.Dispose();
            throw;
        }
    }

    internal void Paint(Bitmap scene, Rectangle paper, Bitmap sheet, string screen, int frame, int scale)
    {
        for (int row = 0; row < drawings.Length; row++)
        {
            Drawing drawing = drawings[row];
            if (drawing.Screen != screen) continue;
            var area = new Rectangle(drawing.Position, new Size(frameSize.Width * scale, frameSize.Height * scale));
            if (!paper.Contains(area)) throw new InvalidDataException("Paper drawing leaves the paper.");
            int pose = sequence[(frame + drawing.Phase) % sequence.Length];
            var source = new Rectangle(pose * frameSize.Width, row * frameSize.Height, frameSize.Width, frameSize.Height);
            using (var sprite = sheet.Clone(source, PixelFormat.Format32bppArgb))
                BoogiButtonArt.Blit(sprite, scene, drawing.Position.X, drawing.Position.Y, scale);
        }
    }

    internal Size PreviewSize(int panels) =>
        new Size(panels * PreviewCrop.Width + (panels - 1) * PreviewGap + PreviewMargin * 2,
            PreviewCrop.Height + PreviewMargin * 2);

    internal Rectangle PreviewSlot(int panel) =>
        new Rectangle(PreviewMargin + panel * (PreviewCrop.Width + PreviewGap), PreviewMargin,
            PreviewCrop.Width, PreviewCrop.Height);

    internal byte[] IndexPreview(Bitmap frame)
    {
        var pixels = new byte[frame.Width * frame.Height];
        for (int y = 0; y < frame.Height; y++)
        {
            for (int x = 0; x < frame.Width; x++)
            {
                Color pixel = frame.GetPixel(x, y);
                int r = pixel.R, g = pixel.G, b = pixel.B;
                int best = 0, distance = int.MaxValue;
                for (int i = 0; i < PreviewRgb.Length; i++)
                {
                    int candidate = PreviewRgb[i];
                    int dr = r - (candidate >> 16);
                    int dg = g - ((candidate >> 8) & 255);
                    int db = b - (candidate & 255);
                    int delta = dr * dr + 2 * dg * dg + db * db;
                    if (delta >= distance) continue;
                    best = i;
                    distance = delta;
                    if (distance == 0) break;
                }
                pixels[y * frame.Width + x] = (byte)best;
            }
        }
        return pixels;
    }

    internal void SavePreview(byte[][] frames, Size size)
    {
        var colors = Array.ConvertAll(PreviewRgb, rgb => BoogiButtonArt.Opaque(rgb));
        UiAnimationGif.Save(previewPath, frames, colors, size.Width, size.Height, duration, 1);
    }
}
