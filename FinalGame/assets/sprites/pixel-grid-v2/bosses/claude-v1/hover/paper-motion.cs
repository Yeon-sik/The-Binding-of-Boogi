internal sealed class ClaudePaperMotion
{
    private const int Size = 128;
    private readonly char[][] cloak;
    private readonly Paper[] papers;

    public ClaudePaperMotion(string[] source)
    {
        cloak = new char[Size][];
        for (int y = 0; y < Size; y++)
            cloak[y] = source[y].ToCharArray();

        // The outlines follow the seven papers in the front-facing master.
        papers = new[]
        {
            new Paper(source, 0, 2, 3, -1, new[] { 41,57,58,56,58,63,55,68,41,69,35,67,36,64,39,60 }),
            new Paper(source, 5, 1, 4, 1, new[] { 73,59,83,61,89,64,94,70,88,71,84,73,75,69,72,65 }),
            new Paper(source, 10, 2, 4, 1, new[] { 51,72,65,70,70,72,71,78,66,82,53,81,49,78 }),
            new Paper(source, 3, 1, 4, -1, new[] { 64,84,73,81,81,84,84,90,82,94,70,92,62,91 }),
            new Paper(source, 8, 1, 5, -1, new[] { 39,88,49,86,53,90,52,98,49,101,43,102,36,105,35,100,37,93 }),
            new Paper(source, 13, 2, 4, 1, new[] { 81,96,89,97,93,102,95,108,89,107,86,109,79,105,77,101 }),
            new Paper(source, 6, 1, 5, 1, new[] { 56,107,65,105,71,108,74,115,70,120,64,118,61,122,54,115 })
        };

        foreach (Paper paper in papers)
            paper.PaintBacking(cloak, source);
    }

    public string[] Frame(int index)
    {
        var pose = new char[Size][];
        for (int y = 0; y < Size; y++)
            pose[y] = (char[])cloak[y].Clone();
        foreach (Paper paper in papers)
            paper.Draw(pose, index);

        var rows = new string[Size];
        for (int y = 0; y < Size; y++)
            rows[y] = new string(pose[y]);
        return rows;
    }

    private sealed class Paper
    {
        private const int HingeRows = 3;
        private const int SideMargin = 3;
        private static readonly int[] Lift = { 0, 0, 1, 2, 3, 4, 4, 3, 2, 1, 0, 0, 1, 2, 1, 0 };
        private static readonly int[] Swing = { -1, -1, 0, 1, 2, 3, 3, 2, 1, 0, -1, -1, 0, 1, 0, -1 };
        private readonly int left;
        private readonly int top;
        private readonly int width;
        private readonly int height;
        private readonly int phase;
        private readonly int speed;
        private readonly int maxLift;
        private readonly int swingDirection;
        private readonly char[] pixels;

        public Paper(string[] source, int phase, int speed, int maxLift, int swingDirection, int[] outline)
        {
            this.phase = phase;
            this.speed = speed;
            this.maxLift = maxLift;
            this.swingDirection = swingDirection;
            int right = 0;
            int bottom = 0;
            left = Size;
            top = Size;
            for (int i = 0; i < outline.Length; i += 2)
            {
                left = Math.Min(left, outline[i]);
                right = Math.Max(right, outline[i]);
                top = Math.Min(top, outline[i + 1]);
                bottom = Math.Max(bottom, outline[i + 1]);
            }
            width = right - left;
            height = bottom - top;
            pixels = new char[width * height];
            for (int y = 0; y < height; y++)
            {
                for (int x = 0; x < width; x++)
                {
                    int sourceX = left + x;
                    int sourceY = top + y;
                    char pixel = source[sourceY][sourceX];
                    if (pixel != '.' && Inside(sourceX, sourceY, outline))
                        pixels[y * width + x] = pixel;
                }
            }
        }

        private static bool Inside(int x, int y, int[] outline)
        {
            bool inside = false;
            double px = x + 0.5;
            double py = y + 0.5;
            for (int i = 0, previous = outline.Length - 2; i < outline.Length; previous = i, i += 2)
            {
                double ax = outline[i], ay = outline[i + 1];
                double bx = outline[previous], by = outline[previous + 1];
                if ((ay > py) != (by > py) && px < ax + (bx - ax) * (py - ay) / (by - ay))
                    inside = !inside;
            }
            return inside;
        }

        public void PaintBacking(char[][] cloak, string[] source)
        {
            for (int y = 0; y < height; y++)
            {
                for (int x = 0; x < width; x++)
                {
                    if (pixels[y * width + x] == '\0') continue;
                    int cx = left + x;
                    int cy = top + y;
                    cloak[cy][cx] = x < width / 2 ? 's' : 'c';
                    // Clear the light fringe around the old face where a flap reveals the cloak.
                    for (int oy = -1; oy <= 1; oy++)
                    {
                        for (int ox = -1; ox <= 1; ox++)
                        {
                            char original = source[cy + oy][cx + ox];
                            if ("hpigfFb".IndexOf(original) >= 0)
                                cloak[cy + oy][cx + ox] = 's';
                        }
                    }
                }
            }
        }

        public void Draw(char[][] pose, int frame)
        {
            int step = (frame * speed + phase) % Lift.Length;
            int lift = (int)Math.Round(Lift[step] * maxLift / 4.0);
            int sway = Swing[step] * swingDirection;
            int foldedHeight = height - lift;
            int stride = width + 2 * SideMargin;
            var folded = new char[foldedHeight * stride];
            for (int y = 0; y < foldedHeight; y++)
            {
                double bend = Math.Max(0, y + 1 - HingeRows) / (double)(foldedHeight - HingeRows);
                int sourceRow = y + (int)Math.Round(lift * bend * bend);
                int shift = SideMargin + (int)Math.Round(sway * bend * bend);
                for (int x = 0; x < width; x++)
                    folded[y * stride + shift + x] = pixels[sourceRow * width + x];
            }

            // A small shadow under the loose end gives the paper depth over the cloak.
            for (int x = 0; x < stride; x++)
            {
                int tip = foldedHeight - 1;
                while (tip >= HingeRows && folded[tip * stride + x] == '\0') tip--;
                if (tip < HingeRows) continue;
                int shadowX = left + x - SideMargin + 1;
                int shadowY = top + tip + 1;
                char backing = pose[shadowY][shadowX];
                if ("scmqN".IndexOf(backing) >= 0)
                    pose[shadowY][shadowX] = 'K';
                if (lift >= 2 && tip >= foldedHeight - 3)
                {
                    int lip = tip * stride + x;
                    if ("hqpig".IndexOf(folded[lip]) >= 0)
                        folded[lip] = lift >= 4 ? 'i' : 'p';
                }
            }

            for (int y = 0; y < foldedHeight; y++)
            {
                for (int x = 0; x < stride; x++)
                {
                    char pixel = folded[y * stride + x];
                    if (pixel != '\0')
                        pose[top + y][left + x - SideMargin] = pixel;
                }
            }
        }
    }
}
