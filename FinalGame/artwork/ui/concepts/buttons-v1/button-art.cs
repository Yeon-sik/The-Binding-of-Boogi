internal static class BoogiButtonArt
{
    internal sealed class Palette
    {
        public readonly Color Outline, Shadow, Face, Highlight, Side, Bevel, Ink;

        public Palette(int outline, int shadow, int face, int highlight, int side, int bevel, int ink)
        {
            Outline = Opaque(outline);
            Shadow = Opaque(shadow);
            Face = Opaque(face);
            Highlight = Opaque(highlight);
            Side = Opaque(side);
            Bevel = Opaque(bevel);
            Ink = Opaque(ink);
        }
    }

    private static readonly Palette Paper = new Palette(
        0x51403D, 0x977461, 0xCFB398, 0xEED2AC, 0xBE9B81, 0xA58670, 0x252B3F);
    private static readonly Palette Parchment = new Palette(
        0x785A53, 0xA2816B, 0xC9A989, 0xE5C7A3, 0xBC9B81, 0xA2816B, 0x252B3F);
    private static readonly Palette Wine = new Palette(
        0x3B2431, 0x8E6959, 0x743347, 0xB36970, 0x8C4656, 0x522638, 0xFFEDD8);
    private static readonly Palette Focus = new Palette(
        0x39232F, 0x866252, 0x873B50, 0xDC9A83, 0xAC5B66, 0x5A2B3E, 0xFFEDD8);
    private static readonly Palette Pressed = new Palette(
        0x321D29, 0x866252, 0x552839, 0x8D505A, 0x693746, 0x3E2330, 0xF2D7BB);

    internal static Color Opaque(int rgb) => Color.FromArgb(rgb | unchecked((int)0xFF000000));

    private static int CornerInset(int row, int height)
    {
        int edge = Math.Min(row, height - 1 - row);
        return edge == 0 ? 3 : edge == 1 ? 1 : 0;
    }

    private static void DrawFace(Bitmap sprite, Palette palette, int faceWidth, int faceHeight, int yOffset)
    {
        for (int y = 0; y < faceHeight; y++)
        {
            int start = CornerInset(y, faceHeight);
            for (int x = start; x < faceWidth - start; x++)
                sprite.SetPixel(x + 1, y + 2, palette.Shadow);
        }

        for (int y = 0; y < faceHeight; y++)
        {
            int start = CornerInset(y, faceHeight);
            int inside = start + 1;
            if (y > 0 && y < faceHeight - 1)
                inside = Math.Max(inside, Math.Max(CornerInset(y - 1, faceHeight), CornerInset(y + 1, faceHeight)));

            for (int x = start; x < faceWidth - start; x++)
            {
                Color color = palette.Face;
                if (y == 0 || y == faceHeight - 1 || x < inside || x >= faceWidth - inside)
                    color = palette.Outline;
                else if (y == 1)
                    color = palette.Highlight;
                else if (y >= faceHeight - 3)
                    color = palette.Bevel;
                else if (x == inside || x == faceWidth - inside - 1)
                    color = palette.Side;
                sprite.SetPixel(x, yOffset + y, color);
            }
        }
    }

    private static Color PaperTone(Color face, Color accent, int amount)
    {
        return Color.FromArgb(
            face.R + (accent.R - face.R) / amount,
            face.G + (accent.G - face.G) / amount,
            face.B + (accent.B - face.B) / amount);
    }

    private static void PaintPaperTexture(Bitmap sprite, Palette palette, int yOffset, int variation,
        Rectangle label, Rectangle icon)
    {
        int width = sprite.Width - 1;
        int height = sprite.Height - 2;
        int face = palette.Face.ToArgb();
        var bounds = new Rectangle(Point.Empty, sprite.Size);
        label.Inflate(2, 1);

        Rectangle Mark(int x, int y, int length, int depth = 1) => new Rectangle(x, y + yOffset, length, depth);

        void Paint(Color color, Rectangle[] marks)
        {
            foreach (Rectangle mark in marks)
            {
                Rectangle area = Rectangle.Intersect(mark, bounds);
                for (int y = area.Top; y < area.Bottom; y++)
                    for (int x = area.Left; x < area.Right; x++)
                    {
                        if (label.Contains(x, y) || icon.Contains(x, y) || sprite.GetPixel(x, y).ToArgb() != face)
                            continue;
                        sprite.SetPixel(x, y, color);
                    }
            }
        }

        // Short fibers and stepped stains stay on the paper face, clear of its printed ink.
        Paint(PaperTone(palette.Face, palette.Outline, 7), new[]
        {
            Mark(4, 3, 10), Mark(4, 4, 7), Mark(5, 5, 3),
            Mark(22 + variation, 3, 7), Mark(width / 2 + variation, 2, 9),
            Mark(width - 19 - variation, 3, 12), Mark(width - 15 - variation, 4, 8),
            Mark(width - 10 - variation, 5, 4),
            Mark(5, height - 6, 5, 2), Mark(7, height - 4, 9),
            Mark(width / 3 + variation, height - 5, 7), Mark(width / 2 + 5, height - 4, 9),
            Mark(width - 24 + variation, height - 5, 14), Mark(width - 17, height - 4, 10),
            Mark(width - 8, height / 2, 3, 2)
        });
        Paint(PaperTone(palette.Face, palette.Highlight, 5), new[]
        {
            Mark(11, 4, 5), Mark(19 + variation, 2, 6),
            Mark(width / 3 + variation, 4, 8), Mark(width * 2 / 3 - variation, 3, 7),
            Mark(width - 24 - variation, 5, 7), Mark(width - 10, height / 2 - 1, 5),
            Mark(9, height - 7, 6), Mark(23 + variation, height - 4, 7),
            Mark(width / 2 - variation, height - 6, 8),
            Mark(width - 28 + variation, height - 6, 9), Mark(width - 12, height - 7, 4)
        });
    }

    internal static Bitmap ReadGlyph(string label, Font face, StringFormat format)
    {
        using (var buffer = new Bitmap(160, 24, PixelFormat.Format32bppArgb))
        {
            using (var graphics = Graphics.FromImage(buffer))
            {
                graphics.TextRenderingHint = TextRenderingHint.SingleBitPerPixelGridFit;
                graphics.DrawString(label, face, Brushes.White, new PointF(2, 0), format);
            }
            int left = buffer.Width, top = buffer.Height, right = -1, bottom = -1;
            for (int y = 0; y < buffer.Height; y++)
            {
                for (int x = 0; x < buffer.Width; x++)
                {
                    byte alpha = buffer.GetPixel(x, y).A;
                    if (alpha == 0) continue;
                    if (alpha != 255) throw new InvalidDataException("Antialiased glyph: " + label);
                    left = Math.Min(left, x);
                    top = Math.Min(top, y);
                    right = Math.Max(right, x);
                    bottom = Math.Max(bottom, y);
                }
            }
            if (right < left || bottom < top) throw new InvalidDataException("Empty glyph: " + label);
            var bounds = Rectangle.FromLTRB(left, top, right + 1, bottom + 1);
            return buffer.Clone(bounds, PixelFormat.Format32bppArgb);
        }
    }

    internal static Bitmap MakeButton(string label, int width, int height, string tone, string state,
        string[] icon, Bitmap glyph, bool showIcon = true, bool paperTexture = false)
    {
        Palette palette = state == "pressed" ? Pressed : state == "focus" ? Focus :
            tone == "wine" ? Wine : tone == "parchment" ? Parchment : Paper;
        int faceWidth = width - 1;
        int faceHeight = height - 2;
        int yOffset = state == "pressed" ? 1 : 0;
        const int iconX = 7;
        int labelX = (faceWidth - glyph.Width) / 2;
        int labelY = yOffset + (faceHeight - glyph.Height + 1) / 2;
        int iconY = yOffset + (faceHeight - icon.Length + 1) / 2;
        int minLabelX = icon.Length == 0 ? 4 : iconX + 11 + 2;
        if (labelX < minLabelX || labelY < yOffset + 2 ||
            labelY + glyph.Height >= yOffset + faceHeight)
            throw new InvalidDataException("Label does not fit the button: " + label);

        var sprite = MakePlate(width, height, palette, yOffset);
        if (paperTexture)
        {
            var labelBounds = new Rectangle(labelX, labelY, glyph.Width, glyph.Height);
            var iconBounds = icon.Length == 0 ? Rectangle.Empty : new Rectangle(iconX - 1, iconY - 1, 13, icon.Length + 2);
            PaintPaperTexture(sprite, palette, yOffset, label[label.Length - 1] % 6, labelBounds, iconBounds);
        }
        if (showIcon) DrawIcon(sprite, icon, new Point(iconX, iconY), palette.Ink);
        DrawGlyph(sprite, glyph, labelX, labelY, 1, palette.Ink);

        if (state == "focus")
        {
            int x = faceWidth - (icon.Length == 0 ? 6 : 12);
            if (x < labelX + glyph.Width + 2)
                throw new InvalidDataException("Focus marker overlaps the label: " + label);
            int y = (faceHeight - 5) / 2;
            for (int step = 0; step < 5; step++)
                sprite.SetPixel(x + 2 - Math.Abs(step - 2), y + step, palette.Ink);
        }
        return sprite;
    }

    internal static void DrawIcon(Bitmap target, string[] icon, Point position, Color ink)
    {
        for (int row = 0; row < icon.Length; row++)
            for (int col = 0; col < icon[row].Length; col++)
                if (icon[row][col] == '#')
                    target.SetPixel(position.X + col, position.Y + row, ink);
    }

    internal static void Blit(Bitmap source, Bitmap target, int x, int y, int scale)
    {
        if (!new Rectangle(0, 0, target.Width, target.Height).Contains(
            new Rectangle(x, y, source.Width * scale, source.Height * scale)))
            throw new InvalidDataException("Button exceeds its sheet or preview.");
        for (int row = 0; row < source.Height; row++)
        {
            for (int col = 0; col < source.Width; col++)
            {
                Color pixel = source.GetPixel(col, row);
                if (pixel.A == 0) continue;
                if (pixel.A != 255) throw new InvalidDataException("Button has partially transparent pixels.");
                for (int dy = 0; dy < scale; dy++)
                    for (int dx = 0; dx < scale; dx++)
                        target.SetPixel(x + col * scale + dx, y + row * scale + dy, pixel);
            }
        }
    }

    internal static Bitmap MakePlate(int width, int height, Palette palette, int yOffset = 0)
    {
        var sprite = new Bitmap(width, height, PixelFormat.Format32bppArgb);
        DrawFace(sprite, palette, width - 1, height - 2, yOffset);
        return sprite;
    }

    internal static void DrawGlyph(Bitmap target, Bitmap glyph, int x, int y, int scale, Color ink)
    {
        for (int row = 0; row < glyph.Height; row++)
        {
            for (int col = 0; col < glyph.Width; col++)
            {
                if (glyph.GetPixel(col, row).A == 0) continue;
                for (int dy = 0; dy < scale; dy++)
                    for (int dx = 0; dx < scale; dx++)
                        target.SetPixel(x + col * scale + dx, y + row * scale + dy, ink);
            }
        }
    }
}
