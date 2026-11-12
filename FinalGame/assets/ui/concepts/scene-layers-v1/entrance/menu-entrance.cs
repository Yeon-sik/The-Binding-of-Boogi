public sealed class MenuEntrance
{
    public sealed class Phase
    {
        public readonly int Lamp, GlowOpacity, ShadowOpacity, BlackoutOpacity, Duration;

        public Phase(int lamp, int glowOpacity, int shadowOpacity, int blackoutOpacity, int duration)
        {
            Lamp = lamp;
            GlowOpacity = glowOpacity;
            ShadowOpacity = shadowOpacity;
            BlackoutOpacity = blackoutOpacity;
            Duration = duration;
            if (glowOpacity < 0 || glowOpacity > 255 || shadowOpacity < 0 || shadowOpacity > 255 ||
                blackoutOpacity < 0 || blackoutOpacity > 255)
                throw new InvalidDataException("Invalid start transition opacity.");
        }
    }

    private readonly ExportBoogiScene.PixelLayer boogi, shadow, glow;
    private readonly ExportBoogiScene.PixelLayer[] lamps;
    private readonly Phase[] phases;
    private readonly Rectangle previewCrop;
    private readonly int scale;
    private readonly string previewPath;

    public MenuEntrance(ExportBoogiScene.PixelLayer boogi, ExportBoogiScene.PixelLayer shadow,
        ExportBoogiScene.PixelLayer glow, ExportBoogiScene.PixelLayer[] lamps, Phase[] phases,
        int[] previewBounds, int scale, string previewPath)
    {
        this.boogi = boogi;
        this.shadow = shadow;
        this.glow = glow;
        this.lamps = lamps;
        this.phases = phases;
        this.scale = scale;
        this.previewPath = previewPath;
        previewCrop = new Rectangle(previewBounds[0], previewBounds[1], previewBounds[2], previewBounds[3]);
        if (lamps.Length != 3 || phases.Length != 3 || scale < 1 || previewCrop.IsEmpty ||
            Array.Exists(lamps, lamp => lamp.Bounds != lamps[0].Bounds) ||
            Array.Exists(phases, phase => phase.Lamp < 0 || phase.Lamp >= lamps.Length) ||
            phases[0].BlackoutOpacity != 0 || phases[2].BlackoutOpacity != 255)
            throw new InvalidDataException("Expected three aligned lamp poses ending at full blackout.");
    }

    private void Paint(int[] scene, Size size, Phase phase)
    {
        glow.Paint(scene, size, phase.GlowOpacity);
        shadow.Paint(scene, size, phase.ShadowOpacity);
        boogi.Paint(scene, size);
        lamps[phase.Lamp].Paint(scene, size);
    }

    internal void PaintLit(int[] scene, Size size) => Paint(scene, size, phases[0]);

    internal void Export(int[] backdrop, Size size)
    {
        if (!new Rectangle(Point.Empty, size).Contains(previewCrop))
            throw new InvalidDataException("Start preview crop leaves the backdrop.");
        shadow.Save();
        glow.Save();
        foreach (ExportBoogiScene.PixelLayer lamp in lamps) lamp.Save();

        int frameSize = previewCrop.Width * previewCrop.Height;
        var samples = new int[frameSize * phases.Length];
        const int paletteLimit = 256;
        var reservedColors = new int[paletteLimit];
        int reservedCount = 1; // Black is reserved for the final frame.
        for (int f = 0; f < phases.Length; f++)
        {
            Phase phase = phases[f];
            reservedCount = boogi.AddOpaqueColors(reservedColors, reservedCount, phase.BlackoutOpacity);
            var scene = (int[])backdrop.Clone();
            Paint(scene, size, phase);
            for (int y = 0; y < previewCrop.Height; y++)
                for (int x = 0; x < previewCrop.Width; x++)
                {
                    int world = (previewCrop.Y + y) * size.Width + previewCrop.X + x;
                    samples[f * frameSize + y * previewCrop.Width + x] =
                        ExportBoogiScene.Blend(scene[world], 0, phase.BlackoutOpacity, 255);
                }
        }

        Array.Resize(ref reservedColors, reservedCount);
        int[] palette = ExportBoogiScene.BuildPalette(samples, null, null, reservedColors, paletteLimit);
        int width = previewCrop.Width * scale, height = previewCrop.Height * scale;
        var frames = new byte[phases.Length][];
        for (int f = 0; f < phases.Length; f++)
        {
            var pixels = new byte[width * height];
            for (int y = 0; y < previewCrop.Height; y++)
                for (int x = 0; x < previewCrop.Width; x++)
                {
                    int rgb = samples[f * frameSize + y * previewCrop.Width + x];
                    byte index = (byte)Array.IndexOf(palette, ExportBoogiScene.Quantize(rgb, palette));
                    for (int dy = 0; dy < scale; dy++)
                        for (int dx = 0; dx < scale; dx++)
                            pixels[(y * scale + dy) * width + x * scale + dx] = index;
                }
            frames[f] = pixels;
        }
        UiAnimationGif.Save(previewPath, frames, Array.ConvertAll(palette, ExportBoogiScene.Opaque),
            width, height, Array.ConvertAll(phases, phase => phase.Duration), scale);
        Console.WriteLine("PASS: Three lamp poses, transparent lighting and full blackout preview.");
    }
}
