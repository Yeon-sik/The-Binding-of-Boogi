public sealed class BoogiIconMotion
{
    public sealed class IconRow
    {
        public readonly string Id, Screen, State;
        public readonly Rectangle Bounds;
        public readonly Point Offset;
        public readonly Color Ink;
        public readonly int Phase;
        public readonly string[][] Poses;

        public IconRow(string id, string screen, string state, int[] bounds, int[] offset,
            int rgb, int phase, string[][] poses)
        {
            Id = id;
            Screen = screen;
            State = state;
            Bounds = new Rectangle(bounds[0], bounds[1], bounds[2], bounds[3]);
            Offset = new Point(offset[0], offset[1]);
            Ink = BoogiButtonArt.Opaque(rgb);
            Phase = phase;
            Poses = poses;
        }
    }

    private readonly string sheetPath, previewPath;
    private readonly Size frameSize, cell;
    private readonly Point origin;
    private readonly int frameCount, duration, pressedOffsetY;
    private readonly int[] sequence;

    public BoogiIconMotion(string sheetPath, string previewPath, int[] frameSize,
        int[] cell, int[] origin, int frameCount, int[] sequence, int duration, int pressedOffsetY)
    {
        this.sheetPath = sheetPath;
        this.previewPath = previewPath;
        this.frameSize = new Size(frameSize[0], frameSize[1]);
        this.cell = new Size(cell[0], cell[1]);
        this.origin = new Point(origin[0], origin[1]);
        this.frameCount = frameCount;
        this.sequence = sequence;
        this.duration = duration;
        this.pressedOffsetY = pressedOffsetY;

        if (this.frameSize != new Size(11, 11) || origin[0] < 1 || origin[1] < 1 ||
            cell[0] <= origin[0] + frameSize[0] || cell[1] <= origin[1] + frameSize[1] ||
            frameCount < 2 || sequence.Length < 2 || duration <= 0 || duration % 10 != 0 || pressedOffsetY < 0 ||
            Array.Exists(sequence, index => index < 0 || index >= frameCount))
            throw new InvalidDataException("Invalid icon frame or loop dimensions.");
    }

    private void Validate(IconRow icon, string[] states)
    {
        if (icon.Poses.Length != frameCount || icon.Phase < 0 || icon.Phase >= sequence.Length)
            throw new InvalidDataException("Invalid icon frame count or phase: " + icon.Id);
        var shapes = new string[frameCount];
        for (int f = 0; f < frameCount; f++)
        {
            string[] frame = icon.Poses[f];
            string pixels = string.Concat(frame);
            if (frame.Length != frameSize.Height || Array.Exists(frame, line => line.Length != frameSize.Width) ||
                pixels.IndexOf('#') < 0 || Array.Exists(pixels.ToCharArray(), ch => ch != '.' && ch != '#') ||
                Array.IndexOf(shapes, pixels, 0, f) >= 0)
                throw new InvalidDataException("Missing or repeated icon pose: " + icon.Id);
            shapes[f] = pixels;
        }
        var face = new Rectangle(1, 1, icon.Bounds.Width - 3, icon.Bounds.Height - 3);
        foreach (string state in states)
        {
            if (!face.Contains(new Rectangle(IconPosition(icon, state), frameSize)))
                throw new InvalidDataException("Icon exceeds the button face: " + icon.Id);
        }
    }

    private Point IconPosition(IconRow icon, string state)
    {
        return new Point(icon.Offset.X, icon.Offset.Y + (state == "pressed" ? pressedOffsetY : 0));
    }

    public void Save(Bitmap baseSheet, IconRow[] icons, string[] states,
        int[] buttonCell, int[] buttonOrigin, int scale)
    {
        if (baseSheet.Size != new Size(buttonCell[0] * states.Length, buttonCell[1] * icons.Length))
            throw new InvalidDataException("Button base sheet does not match the icon rows.");
        foreach (IconRow icon in icons) Validate(icon, states);

        using (var sheet = new Bitmap(cell.Width * frameCount, cell.Height * icons.Length, PixelFormat.Format32bppArgb))
        {
            for (int row = 0; row < icons.Length; row++)
            {
                for (int f = 0; f < frameCount; f++)
                {
                    var position = new Point(f * cell.Width + origin.X, row * cell.Height + origin.Y);
                    BoogiButtonArt.DrawIcon(sheet, icons[row].Poses[f], position, Color.White);
                }
            }
            sheet.Save(sheetPath, ImageFormat.Png);
        }
        WritePreview(baseSheet, icons, states, buttonCell, buttonOrigin, scale);
        Console.WriteLine("PASS: " + icons.Length + " icon rows with " + frameCount +
            " poses each and a " + (sequence.Length * duration) + " ms loop.");
    }

    private static Rectangle ScreenBounds(IconRow[] icons, string screen)
    {
        Rectangle bounds = Rectangle.Empty;
        foreach (IconRow icon in icons)
        {
            if (icon.Screen != screen) continue;
            bounds = bounds.IsEmpty ? icon.Bounds : Rectangle.Union(bounds, icon.Bounds);
        }
        if (bounds.IsEmpty) throw new InvalidDataException("Missing buttons for " + screen);
        return bounds;
    }

    private void WritePreview(Bitmap baseSheet, IconRow[] icons, string[] states,
        int[] buttonCell, int[] buttonOrigin, int scale)
    {
        const int margin = 7;
        const int gap = 14;
        Rectangle main = ScreenBounds(icons, "main");
        Rectangle login = ScreenBounds(icons, "login");
        int width = main.Width + login.Width + gap + margin * 2;
        int contentHeight = Math.Max(main.Height, login.Height);
        int height = contentHeight + margin * 2;
        var iconPositions = new Point[icons.Length];
        var frames = new byte[sequence.Length][];
        var colors = new Color[32];
        var argbValues = new int[colors.Length];
        int colorCount = 0;

        using (var layout = new Bitmap(width, height, PixelFormat.Format32bppArgb))
        {
            using (var graphics = Graphics.FromImage(layout))
                graphics.Clear(Color.FromArgb(219, 191, 162));

            for (int row = 0; row < icons.Length; row++)
            {
                IconRow icon = icons[row];
                bool mainScreen = icon.Screen == "main";
                Rectangle group = mainScreen ? main : login;
                int x = margin + icon.Bounds.X - group.X + (mainScreen ? 0 : main.Width + gap);
                int y = margin + (contentHeight - group.Height) / 2 + icon.Bounds.Y - group.Y;
                int col = Array.IndexOf(states, icon.State);
                if (col < 0) throw new InvalidDataException("Unknown preview state: " + icon.State);
                var bounds = new Rectangle(col * buttonCell[0] + buttonOrigin[0],
                    row * buttonCell[1] + buttonOrigin[1], icon.Bounds.Width, icon.Bounds.Height);
                using (var sprite = baseSheet.Clone(bounds, PixelFormat.Format32bppArgb))
                    BoogiButtonArt.Blit(sprite, layout, x, y, 1);
                Point offset = IconPosition(icon, icon.State);
                iconPositions[row] = new Point(x + offset.X, y + offset.Y);
            }

            for (int f = 0; f < sequence.Length; f++)
            {
                using (var frame = (Bitmap)layout.Clone())
                {
                    for (int row = 0; row < icons.Length; row++)
                    {
                        IconRow icon = icons[row];
                        int pose = sequence[(f + icon.Phase) % sequence.Length];
                        BoogiButtonArt.DrawIcon(frame, icon.Poses[pose], iconPositions[row], icon.Ink);
                    }
                    frames[f] = IndexPixels(frame, colors, argbValues, ref colorCount, scale);
                }
            }
        }
        Array.Resize(ref colors, colorCount);
        UiAnimationGif.Save(previewPath, frames, colors, width * scale, height * scale, duration, scale);
    }

    private static byte[] IndexPixels(Bitmap frame, Color[] colors, int[] argbValues, ref int colorCount, int scale)
    {
        int width = frame.Width * scale;
        var pixels = new byte[width * frame.Height * scale];
        for (int y = 0; y < frame.Height; y++)
        {
            for (int x = 0; x < frame.Width; x++)
            {
                Color color = frame.GetPixel(x, y);
                int argb = color.ToArgb();
                int index = Array.IndexOf(argbValues, argb, 0, colorCount);
                if (index < 0)
                {
                    if (colorCount >= colors.Length) throw new InvalidDataException("Icon preview exceeds the GIF palette.");
                    index = colorCount++;
                    colors[index] = color;
                    argbValues[index] = argb;
                }
                for (int dy = 0; dy < scale; dy++)
                    for (int dx = 0; dx < scale; dx++)
                        pixels[(y * scale + dy) * width + x * scale + dx] = (byte)index;
            }
        }
        return pixels;
    }
}
