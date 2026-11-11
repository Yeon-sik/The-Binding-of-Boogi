public sealed class MenuTitleMotion
{
    public sealed class InkLayer
    {
        public readonly string Id;
        public readonly bool Red;
        public readonly Rectangle[] Regions;
        public readonly double Strength, Phase;

        public InkLayer(string id, string tone, int[] regions, double strength, double phase)
        {
            if (regions.Length == 0 || regions.Length % 4 != 0 || strength < 0 || strength > 1 ||
                (tone != "cream" && tone != "red"))
                throw new InvalidDataException("Invalid title layer: " + id);
            Id = id;
            Red = tone == "red";
            Strength = strength;
            Phase = phase;
            Regions = new Rectangle[regions.Length / 4];
            for (int i = 0; i < Regions.Length; i++)
                Regions[i] = new Rectangle(regions[i * 4], regions[i * 4 + 1], regions[i * 4 + 2], regions[i * 4 + 3]);
        }

        public bool Contains(int x, int y) => Array.Exists(Regions, area => area.Contains(x, y));

        public bool IsInk(int rgb, bool edge)
        {
            int r = rgb >> 16, g = (rgb >> 8) & 255, b = rgb & 255;
            if (Red)
                return edge ? r >= 46 && r - g >= 21 && r - b >= 10 :
                    r >= 67 && r - g >= 34 && r - b >= 14;
            return edge ? r >= 72 && g >= 51 && r - b >= 7 && r - g >= 5 :
                r >= 116 && g >= 83 && r - b >= 12 && r - g >= 8;
        }
    }

    internal readonly Rectangle Bounds;
    private readonly int columns, frames, previewScale;
    private readonly int[] frameDurations;
    private readonly double[] contourPhases;
    private readonly string imagePath, sheetPath, previewPath;
    private readonly InkLayer[] layers;
    private static readonly int[] DirectionX = { 0, 0, -1, 1 };
    private static readonly int[] DirectionY = { -1, 1, 0, 0 };

    public MenuTitleMotion(int[] bounds, int columns, int rows, int frames, int[] frameDurations, int previewScale,
        double[] contourPhases, string imagePath, string sheetPath, string previewPath, InkLayer[] layers)
    {
        Bounds = new Rectangle(bounds[0], bounds[1], bounds[2], bounds[3]);
        this.columns = columns;
        this.frames = frames;
        this.frameDurations = frameDurations;
        this.previewScale = previewScale;
        this.contourPhases = contourPhases;
        this.imagePath = imagePath;
        this.sheetPath = sheetPath;
        this.previewPath = previewPath;
        this.layers = layers;
        if (columns < 1 || rows < 1 || frames != columns * rows || frameDurations.Length != frames ||
            previewScale < 1 || layers.Length == 0 || layers.Length > byte.MaxValue ||
            contourPhases.Length != frames ||
            Array.Exists(layers, layer => Array.Exists(layer.Regions, area => !Bounds.Contains(area))))
            throw new InvalidDataException("Invalid title sprite or loop dimensions.");
    }

    private byte[] Trace(int[] background, bool[] board, int sceneWidth)
    {
        var mask = new byte[Bounds.Width * Bounds.Height];
        for (int y = 0; y < Bounds.Height; y++)
        {
            for (int x = 0; x < Bounds.Width; x++)
            {
                int worldX = Bounds.X + x, worldY = Bounds.Y + y;
                int p = worldY * sceneWidth + worldX;
                if (board[p]) continue;
                for (int layer = 0; layer < layers.Length; layer++)
                {
                    if (!layers[layer].Contains(worldX, worldY) || !layers[layer].IsInk(background[p], false)) continue;
                    mask[y * Bounds.Width + x] = (byte)(layer + 1);
                    break;
                }
            }
        }

        // Preserve one native pixel of the worn, colored edges around the title ink.
        var strong = (byte[])mask.Clone();
        int[] neighbors = { -1, 1, -Bounds.Width, Bounds.Width };
        for (int y = 1; y < Bounds.Height - 1; y++)
        {
            for (int x = 1; x < Bounds.Width - 1; x++)
            {
                int p = y * Bounds.Width + x;
                int worldX = Bounds.X + x, worldY = Bounds.Y + y;
                int scene = worldY * sceneWidth + worldX;
                if (strong[p] != 0 || board[scene]) continue;
                foreach (int neighbor in neighbors)
                {
                    byte layer = strong[p + neighbor];
                    if (layer == 0 || !layers[layer - 1].Contains(worldX, worldY) ||
                        !layers[layer - 1].IsInk(background[scene], true)) continue;
                    mask[p] = layer;
                    break;
                }
            }
        }

        for (int layer = 0; layer < layers.Length; layer++)
            if (Array.IndexOf(mask, (byte)(layer + 1)) < 0)
                throw new InvalidDataException("Missing title ink: " + layers[layer].Id);
        return mask;
    }

    private int SampleWall(int[] source, bool[] board, bool[] erase, Size size, int x, int y)
    {
        const int radius = 16;
        double red = 0, green = 0, blue = 0, weight = 0;
        for (int sy = Math.Max(0, y - radius); sy <= Math.Min(size.Height - 1, y + radius); sy++)
        {
            for (int sx = Math.Max(0, x - radius); sx <= Math.Min(size.Width - 1, x + radius); sx++)
            {
                int distance = (sx - x) * (sx - x) + (sy - y) * (sy - y);
                if (distance > radius * radius) continue;
                int i = sy * size.Width + sx;
                if (board[i] || (Bounds.Contains(sx, sy) &&
                    erase[(sy - Bounds.Y) * Bounds.Width + sx - Bounds.X])) continue;

                int rgb = source[i], r = rgb >> 16, g = (rgb >> 8) & 255, b = rgb & 255;
                if (r > 92 || b < r - 4) continue;
                double amount = 1.0 / (distance + 1);
                red += r * amount;
                green += g * amount;
                blue += b * amount;
                weight += amount;
            }
        }
        if (weight == 0) throw new InvalidDataException("Missing dungeon wall samples behind the title.");
        return ((int)Math.Round(red / weight) << 16) | ((int)Math.Round(green / weight) << 8) |
            (int)Math.Round(blue / weight);
    }

    private bool[] OutsideInk(byte[] mask)
    {
        var outside = new bool[mask.Length];
        var queue = new int[mask.Length];
        if (mask[0] != 0) throw new InvalidDataException("The title reaches its frame corner.");
        outside[0] = true;
        int count = 1;
        for (int read = 0; read < count; read++)
        {
            int p = queue[read];
            int x = p % Bounds.Width, y = p / Bounds.Width;
            for (int d = 0; d < DirectionX.Length; d++)
            {
                int nx = x + DirectionX[d], ny = y + DirectionY[d];
                if (nx < 0 || ny < 0 || nx >= Bounds.Width || ny >= Bounds.Height) continue;
                int next = ny * Bounds.Width + nx;
                if (outside[next] || mask[next] != 0) continue;
                outside[next] = true;
                queue[count++] = next;
            }
        }
        return outside;
    }

    private double ContourOffset(InkLayer layer, Rectangle glyph, int frame, int x, int y, int dx, int dy)
    {
        double phase = contourPhases[frame] + layer.Phase;
        if (layer.Red)
        {
            double alongMark = x * 0.092 + y * 0.145 + dx * 0.8 + dy * 1.3;
            return layer.Strength * Math.Sin(phase + alongMark);
        }

        if (glyph.Height < 24) return 0;
        double alongStroke = dy != 0 ? (x - glyph.X + 0.5) / glyph.Width : (y - glyph.Y + 0.5) / glyph.Height;
        double letterPhase = glyph.X * 0.093 + glyph.Y * 0.064;
        double edgePhase = letterPhase + alongStroke * 5.1 + dx * 1.5 + dy * 0.95;
        // Neighboring strokes bow in different directions while their centers stay anchored.
        double bend = 0.72 * Math.Sin(edgePhase + phase) +
            0.28 * Math.Cos(edgePhase * 1.68 - phase * 0.73);
        return layer.Strength * bend;
    }

    private int[] InkComponents(byte[] mask)
    {
        var labels = new int[mask.Length];
        var queue = new int[mask.Length];
        int width = Bounds.Width, height = Bounds.Height, component = 0;
        for (int p = 0; p < mask.Length; p++)
        {
            if (mask[p] == 0 || labels[p] != 0) continue;
            labels[p] = ++component;
            queue[0] = p;
            int count = 1;
            for (int read = 0; read < count; read++)
            {
                int x = queue[read] % width, y = queue[read] / width;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++)
                    {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue;
                        int next = ny * width + nx;
                        if (labels[next] != 0 || mask[next] != mask[p]) continue;
                        labels[next] = component;
                        queue[count++] = next;
                    }
            }
        }
        return labels;
    }

    private Rectangle[] MeasureInk(int[] components)
    {
        int count = 0;
        foreach (int component in components) count = Math.Max(count, component);
        var bounds = new Rectangle[count + 1];
        for (int p = 0; p < components.Length; p++)
        {
            int component = components[p];
            if (component == 0) continue;
            var pixel = new Rectangle(p % Bounds.Width, p / Bounds.Width, 1, 1);
            bounds[component] = bounds[component].IsEmpty ? pixel : Rectangle.Union(bounds[component], pixel);
        }
        return bounds;
    }

    private static bool TouchesOtherInk(int p, int width, int component, int[] labels)
    {
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++)
            {
                int neighbor = labels[p + dy * width + dx];
                if (neighbor != 0 && neighbor != component) return true;
            }
        return false;
    }

    private bool IsOuterEdge(int x, int y, int dx, int dy, Rectangle glyph, int component, int[] components)
    {
        for (int nx = x + dx, ny = y + dy; glyph.Contains(nx, ny); nx += dx, ny += dy)
            if (components[ny * Bounds.Width + nx] == component) return false;
        return true;
    }

    private int[] MakeFrame(byte[] mask, bool[] outside, int[] components, Rectangle[] bounds, int[] still,
        bool[] board, int sceneWidth, int frame)
    {
        const double threshold = 0.63;
        var pixels = (int[])still.Clone();
        var labels = (int[])components.Clone();
        int width = Bounds.Width;

        // Pull back a pixel only where a thick edge or an attached red tip can spare it.
        for (int y = 2; y < Bounds.Height - 2; y++)
        {
            for (int x = 2; x < width - 2; x++)
            {
                int p = y * width + x;
                byte layer = mask[p];
                if (layer == 0) continue;
                InkLayer ink = layers[layer - 1];
                if (ink.Strength == 0) continue;
                Rectangle glyph = bounds[components[p]];
                for (int d = 0; d < DirectionX.Length; d++)
                {
                    int dx = DirectionX[d], dy = DirectionY[d];
                    int step = dy * width + dx;
                    if (!outside[p + step] || mask[p - step] != layer || mask[p - 2 * step] != layer)
                        continue;
                    int tangent = dy != 0 ? 1 : width;
                    bool flat = mask[p - tangent] == layer && mask[p + tangent] == layer;
                    bool tip = ink.Red && outside[p - tangent] && outside[p + tangent] &&
                        outside[p + step - tangent] && outside[p + step + tangent];
                    if (!flat && !tip) continue;
                    if (!ink.Red && !IsOuterEdge(x, y, dx, dy, glyph, components[p], components)) continue;
                    if (ContourOffset(ink, glyph, frame, x, y, dx, dy) >= -threshold) continue;
                    pixels[p] = 0;
                    break;
                }
            }
        }

        // Grow from surviving ink so every new dot stays attached to its stroke.
        for (int y = 2; y < Bounds.Height - 2; y++)
        {
            for (int x = 2; x < width - 2; x++)
            {
                int p = y * width + x;
                byte layer = mask[p];
                if (layer == 0 || pixels[p] == 0) continue;
                InkLayer ink = layers[layer - 1];
                if (ink.Strength == 0) continue;
                Rectangle glyph = bounds[components[p]];
                for (int d = 0; d < DirectionX.Length; d++)
                {
                    int dx = DirectionX[d], dy = DirectionY[d];
                    bool vertical = dy != 0;
                    int step = dy * width + dx;
                    if (!outside[p + step] || pixels[p + step] != 0 || mask[p - step] != layer) continue;
                    int tangent = vertical ? 1 : width;
                    if (!ink.Red && mask[p - tangent] != layer && mask[p + tangent] != layer) continue;
                    if (ContourOffset(ink, glyph, frame, x, y, dx, dy) <= threshold) continue;
                    if (!ink.Red && !IsOuterEdge(x, y, dx, dy, glyph, components[p], components)) continue;
                    int scene = (Bounds.Y + y + dy) * sceneWidth + Bounds.X + x + dx;
                    int target = p + step;
                    if (board[scene] || TouchesOtherInk(target, width, labels[p], labels)) continue;
                    pixels[target] = still[p];
                    labels[target] = labels[p];
                }
            }
        }
        return pixels;
    }

    private void SaveSprites(int[][] poses)
    {
        using (var still = new Bitmap(Bounds.Width, Bounds.Height, PixelFormat.Format32bppArgb))
        using (var sheet = new Bitmap(Bounds.Width * columns, Bounds.Height * (frames / columns), PixelFormat.Format32bppArgb))
        {
            for (int f = 0; f < frames; f++)
            {
                int left = f % columns * Bounds.Width;
                int top = f / columns * Bounds.Height;
                for (int y = 0; y < Bounds.Height; y++)
                    for (int x = 0; x < Bounds.Width; x++)
                    {
                        int rgb = poses[f][y * Bounds.Width + x];
                        if (rgb == 0) continue;
                        Color ink = ExportBoogiScene.Opaque(rgb);
                        sheet.SetPixel(left + x, top + y, ink);
                        if (f == 0) still.SetPixel(x, y, ink);
                    }
            }
            still.Save(imagePath, ImageFormat.Png);
            sheet.Save(sheetPath, ImageFormat.Png);
        }
    }

    private void SavePreview(int[][] poses, int[] scenePalette)
    {
        var colors = (int[])scenePalette.Clone();
        var counts = new int[colors.Length];
        foreach (int rgb in poses[0])
            if (rgb != 0) counts[Array.IndexOf(colors, rgb)]++;
        Array.Sort(counts, colors);
        int colorCount = Math.Min(31, Array.FindAll(counts, count => count != 0).Length);
        var palette = new int[colorCount + 1];
        palette[0] = 0x141626;
        for (int i = 1; i <= colorCount; i++) palette[i] = colors[colors.Length - i];

        int width = Bounds.Width * previewScale, height = Bounds.Height * previewScale;
        var preview = new byte[frames][];
        for (int f = 0; f < frames; f++)
        {
            var pixels = new byte[width * height];
            for (int y = 0; y < Bounds.Height; y++)
            {
                for (int x = 0; x < Bounds.Width; x++)
                {
                    int rgb = poses[f][y * Bounds.Width + x];
                    if (rgb == 0) continue;
                    byte index = (byte)Array.IndexOf(palette, ExportBoogiScene.Quantize(rgb, palette));
                    for (int dy = 0; dy < previewScale; dy++)
                        for (int dx = 0; dx < previewScale; dx++)
                            pixels[(y * previewScale + dy) * width + x * previewScale + dx] = index;
                }
            }
            preview[f] = pixels;
        }
        UiAnimationGif.Save(previewPath, preview, Array.ConvertAll(palette, ExportBoogiScene.Opaque),
            width, height, frameDurations, previewScale);
    }

    internal int[] Export(int[] background, bool[] board, Size size, int[] palette)
    {
        if (!new Rectangle(Point.Empty, size).Contains(Bounds))
            throw new InvalidDataException("The title leaves the native scene.");
        byte[] mask = Trace(background, board, size.Width);
        var poses = new int[frames][];
        var still = new int[mask.Length];
        for (int y = 0; y < Bounds.Height; y++)
            for (int x = 0; x < Bounds.Width; x++)
                if (mask[y * Bounds.Width + x] != 0)
                    still[y * Bounds.Width + x] = background[(Bounds.Y + y) * size.Width + Bounds.X + x];

        bool[] outside = OutsideInk(mask);
        int[] components = InkComponents(mask);
        Rectangle[] bounds = MeasureInk(components);
        poses[0] = still;
        for (int f = 1; f < frames; f++) poses[f] = MakeFrame(mask, outside, components, bounds, still, board, size.Width, f);

        // Clear the shadow around the old ink as well as the colored pixels.
        const int fringe = 3;
        var erase = new bool[mask.Length];
        for (int y = 0; y < Bounds.Height; y++)
            for (int x = 0; x < Bounds.Width; x++)
            {
                if (mask[y * Bounds.Width + x] == 0) continue;
                for (int ey = Math.Max(0, y - fringe); ey <= Math.Min(Bounds.Height - 1, y + fringe); ey++)
                    for (int ex = Math.Max(0, x - fringe); ex <= Math.Min(Bounds.Width - 1, x + fringe); ex++)
                        if ((ex - x) * (ex - x) + (ey - y) * (ey - y) <= fringe * fringe)
                            erase[ey * Bounds.Width + ex] = true;
            }

        var original = (int[])background.Clone();
        for (int y = 0; y < Bounds.Height; y++)
            for (int x = 0; x < Bounds.Width; x++)
            {
                if (!erase[y * Bounds.Width + x]) continue;
                int worldX = Bounds.X + x, worldY = Bounds.Y + y;
                int pixel = worldY * size.Width + worldX;
                if (board[pixel]) continue;
                int wall = SampleWall(original, board, erase, size, worldX, worldY);
                background[pixel] = ExportBoogiScene.Quantize(wall, palette);
            }
        SaveSprites(poses);
        SavePreview(poses, palette);
        int loopDuration = 0;
        foreach (int duration in frameDurations) loopDuration += duration;
        Console.WriteLine("PASS: " + frames + " native title frames, paper clear and " + loopDuration + " ms loop.");
        return poses[0];
    }
}
