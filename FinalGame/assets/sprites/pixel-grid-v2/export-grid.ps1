param(
    [string]$CharacterSource = (Join-Path $PSScriptRoot 'source/character-generated.png'),
    [string]$ItemsSource = (Join-Path $PSScriptRoot 'source/items-generated.png'),
    [string]$ItemDetailSource = (Join-Path $PSScriptRoot 'source/items-shaded-generated.png'),
    [string]$WalkingSource = (Join-Path $PSScriptRoot 'source/walk-material-repair-generated.png'),
    [string]$WalkingMotionDirectory = (Join-Path $PSScriptRoot 'source/walk-motion-base'),
    [string]$WalkingGridDirectory = (Join-Path $PSScriptRoot 'source/movement-grids'),
    [string]$IdleGridSource = (Join-Path $PSScriptRoot 'source/boogi-idle-64.grid.txt'),
    [string]$IdleRedrawSource = (Join-Path $PSScriptRoot 'source/character-idle-shaded.png'),
    [switch]$RebuildIdleGrid,
    [switch]$RebuildWalkingGrids,
    [switch]$IdleOnly,
    [switch]$WalkingOnly,
    [switch]$DetailedPreviews
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$drawingReferences = @([System.Drawing.Bitmap].Assembly.Location, [System.Drawing.Color].Assembly.Location, [System.Console].Assembly.Location)
foreach ($drawingDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $drawingReferences += [System.Reflection.Assembly]::Load($drawingDependency).Location
}
Add-Type -ReferencedAssemblies $drawingReferences -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;

public static class BoogiPixelGridV2 {
    // One shared palette, including background only during source classification.
    static readonly Color Background = Color.FromArgb(24, 28, 43);
    static readonly Color[] Palette = {
        Color.FromArgb(10, 15, 30), Color.FromArgb(39, 49, 82),
        Color.FromArgb(64, 77, 118), Color.FromArgb(119, 150, 193),
        Color.FromArgb(167, 187, 215), Color.FromArgb(255, 237, 216),
        Color.FromArgb(220, 193, 171), Color.FromArgb(175, 139, 119),
        Color.FromArgb(165, 60, 81), Color.FromArgb(111, 42, 62),
        Color.FromArgb(139, 137, 150), Color.FromArgb(84, 82, 101),
        Color.FromArgb(127, 134, 92), Color.FromArgb(53, 39, 47)
    };

    static int Nearest(Color color, bool items) {
        if (color.A < 128) return -1;
        int winner = -1;
        double best = double.MaxValue;
        if (items) {
            double dr = color.R - Background.R, dg = color.G - Background.G, db = color.B - Background.B;
            best = dr * dr + dg * dg + db * db;
        }
        for (int i = 0; i < Palette.Length; i++) {
            double dr = color.R - Palette[i].R, dg = color.G - Palette[i].G, db = color.B - Palette[i].B;
            double distance = dr * dr + dg * dg + db * db;
            if (distance < best) { best = distance; winner = i; }
        }
        return winner;
    }

    static Bitmap Rasterize(Bitmap source, Rectangle region, int size, bool items) {
        var output = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            var counts = new int[Palette.Length + 1];
            // Area voting quantizes the source onto one real pixel grid.
            for (int sy = 0; sy < 5; sy++) for (int sx = 0; sx < 5; sx++) {
                int px = region.X + Math.Min(region.Width - 1, (int)((x + (sx + .5) / 5) * region.Width / size));
                int py = region.Y + Math.Min(region.Height - 1, (int)((y + (sy + .5) / 5) * region.Height / size));
                counts[Nearest(source.GetPixel(px, py), items) + 1]++;
            }
            int best = 0;
            for (int i = 1; i < counts.Length; i++) if (counts[i] > counts[best]) best = i;
            output.SetPixel(x, y, best == 0 ? Color.Transparent : Palette[best - 1]);
        }
        return output;
    }

    static Bitmap Enlarge(Bitmap source, int scale) {
        var output = new Bitmap(source.Width * scale, source.Height * scale, PixelFormat.Format32bppArgb);
        for (int y = 0; y < output.Height; y++) for (int x = 0; x < output.Width; x++)
            output.SetPixel(x, y, source.GetPixel(x / scale, y / scale));
        return output;
    }

    static void Place(Bitmap canvas, Bitmap sprite, int left, int top) {
        for (int y = 0; y < sprite.Height; y++) for (int x = 0; x < sprite.Width; x++) {
            Color c = sprite.GetPixel(x, y);
            if (c.A == 255) canvas.SetPixel(left + x, top + y, c);
        }
    }

    static void Save(Bitmap bitmap, string path) {
        bitmap.Save(path, ImageFormat.Png);
    }

    const string GridSymbols = "KNSHBFfbrRgmoc";

    public static void CreateIdleGrid(string referencePath, string gridPath) {
        using (var reference = new Bitmap(referencePath))
        using (var sprite = Rasterize(reference, new Rectangle(0,0,reference.Width,reference.Height),64,false)) {
            var rows = new string[64];
            for (int y = 0; y < 64; y++) {
                var row = new char[64];
                for (int x = 0; x < 64; x++) {
                    Color color = sprite.GetPixel(x,y);
                    row[x] = color.A == 0 ? '.' : GridSymbols[Nearest(color,false)];
                }
                rows[y] = new string(row);
            }
            File.WriteAllLines(gridPath,rows);
        }
    }

    static Bitmap ReadIdleGrid(string gridPath) {
        string[] rows = File.ReadAllLines(gridPath);
        if (rows.Length != 64) throw new InvalidDataException("Idle grid must have 64 rows");
        var sprite = new Bitmap(64,64,PixelFormat.Format32bppArgb);
        for (int y = 0; y < 64; y++) {
            if (rows[y].Length != 64) throw new InvalidDataException("Idle grid row must have 64 pixels");
            for (int x = 0; x < 64; x++) {
                char value = rows[y][x];
                int color = GridSymbols.IndexOf(value);
                if (value != '.' && color < 0) throw new InvalidDataException("Unknown idle grid color");
                if (color >= 0) sprite.SetPixel(x,y,Palette[color]);
            }
        }
        return sprite;
    }

    static void WriteNativeGrid(Bitmap sprite, string path) {
        var rows = new string[64];
        for (int y = 0; y < 64; y++) {
            var row = new char[64];
            for (int x = 0; x < 64; x++) {
                Color color = sprite.GetPixel(x,y);
                row[x] = color.A == 0 ? '.' : GridSymbols[Nearest(color,false)];
            }
            rows[y] = new string(row);
        }
        File.WriteAllLines(path,rows);
    }

    public static void ExportIdle(string gridPath, string outputDirectory, bool detailedPreviews) {
        using (var character = ReadIdleGrid(gridPath))
        using (var items = new Bitmap(Path.Combine(outputDirectory,"items-32-sheet.png")))
        using (var comparison = new Bitmap(256,152,PixelFormat.Format32bppArgb)) {
            Save(character,Path.Combine(outputDirectory,"boogi-idle-64.png"));
            using (var preview = Enlarge(character,8)) Save(preview,Path.Combine(outputDirectory,"boogi-idle-8x.png"));
            using (Graphics g = Graphics.FromImage(comparison)) g.Clear(Background);
            Place(comparison,character,8,44);
            Place(comparison,items,88,12);
            if (detailedPreviews) using (var preview = Enlarge(comparison,8)) Save(preview,Path.Combine(outputDirectory,"comparison-8x.png"));
        }
    }

    static int ItemMaterial(Color color) {
        int index = -1;
        for (int i = 0; i < Palette.Length; i++)
            if (color.ToArgb() == Palette[i].ToArgb()) { index = i; break; }
        if (index == 5 || index == 6 || index == 7) return 0;
        if (index == 1 || index == 2) return 1;
        if (index == 3 || index == 4) return 2;
        if (index == 10 || index == 11) return 3;
        if (index == 8 || index == 9) return 4;
        return index == 12 ? 5 : -1;
    }

    static bool MatchesItemMaterial(Color color, int material) {
        if (color.A < 192 || Math.Max(color.R, Math.Max(color.G, color.B)) < 48) return false;
        if (material == 0) return color.R >= color.G && color.G >= color.B && color.R - color.B > 16;
        if (material == 1 || material == 2) return color.B > color.R + 8 && color.B >= color.G;
        if (material == 3) return Math.Max(color.R, Math.Max(color.G, color.B)) - Math.Min(color.R, Math.Min(color.G, color.B)) < 55;
        if (material == 4) return color.R > color.G + 22 && color.R > color.B + 12;
        return color.G > color.B + 12 && color.R > color.B;
    }

    static void ShadeItem(Bitmap icon, Bitmap detail, Rectangle region) {
        // Transfer material tones only. The approved native silhouette and ink stay exact.
        Color[][] ramps = {
            new[] { Palette[5], Color.FromArgb(227,209,184), Palette[6], Color.FromArgb(180,157,136), Color.FromArgb(142,119,106) },
            new[] { Color.FromArgb(99,118,156), Palette[2], Palette[1], Color.FromArgb(27,34,57) },
            new[] { Palette[4], Palette[3], Color.FromArgb(85,110,151), Palette[2] },
            new[] { Palette[4], Color.FromArgb(170,173,183), Palette[10], Color.FromArgb(103,107,128), Palette[11] },
            new[] { Color.FromArgb(194,102,119), Palette[8], Color.FromArgb(140,48,68), Palette[9], Color.FromArgb(79,30,47) },
            new[] { Palette[12], Color.FromArgb(93,103,69), Color.FromArgb(65,74,53) }
        };
        using (var original = (Bitmap)icon.Clone()) {
            for (int y = 0; y < icon.Height; y++) for (int x = 0; x < icon.Width; x++) {
                Color before = original.GetPixel(x,y);
                if (before.A == 0 || IsInk(before)) continue;
                int material = ItemMaterial(before);
                if (material < 0) continue;
                int red = 0, green = 0, blue = 0, count = 0;
                for (int sy = 0; sy < 5; sy++) for (int sx = 0; sx < 5; sx++) {
                    int px = region.X + Math.Min(region.Width - 1, (int)((x + (sx + .5) / 5) * region.Width / icon.Width));
                    int py = region.Y + Math.Min(region.Height - 1, (int)((y + (sy + .5) / 5) * region.Height / icon.Height));
                    Color sample = detail.GetPixel(px,py);
                    if (!MatchesItemMaterial(sample,material)) continue;
                    red += sample.R; green += sample.G; blue += sample.B; count++;
                }
                if (count < 6) continue;
                double factor = material == 0 ? .95 : .97;
                double r = red * factor / count, g = green * factor / count, b = blue * factor / count;
                int minimum = 0;
                if (before.ToArgb() == Palette[6].ToArgb()) minimum = 2;
                if (before.ToArgb() == Palette[7].ToArgb()) minimum = 3;
                if (before.ToArgb() == Palette[1].ToArgb()) minimum = 2;
                if (before.ToArgb() == Palette[2].ToArgb()) minimum = 1;
                if (before.ToArgb() == Palette[3].ToArgb()) minimum = 1;
                if (before.ToArgb() == Palette[9].ToArgb()) minimum = 3;
                if (before.ToArgb() == Palette[11].ToArgb()) minimum = 4;
                int winner = minimum;
                double best = double.MaxValue;
                for (int i = minimum; i < ramps[material].Length; i++) {
                    Color tone = ramps[material][i];
                    double distance = (tone.R-r)*(tone.R-r) + (tone.G-g)*(tone.G-g) + (tone.B-b)*(tone.B-b);
                    if (distance < best) { best = distance; winner = i; }
                }
                icon.SetPixel(x,y,ramps[material][winner]);
            }
        }
    }

    static void Stamp(Bitmap bitmap, int left, int top, string[] rows, Color color) {
        for (int y = 0; y < rows.Length; y++) for (int x = 0; x < rows[y].Length; x++)
            if (rows[y][x] == '#') bitmap.SetPixel(left + x, top + y, color);
    }

    static void DrawRoundEye(Bitmap bitmap, int left, int top, bool profile) {
        string[] shape = profile
            ? new[] { ".##.", "####", "####", "####", ".##." }
            : new[] { ".###.", "#####", "#####", "#####", ".###." };
        Stamp(bitmap, left, top, shape, Palette[0]);
        bitmap.SetPixel(left + 1, top + 1, Palette[5]);
    }

    static void ClearFaceDetailArea(Bitmap bitmap, int left, int top, int width, int height) {
        for (int y = top; y < top + height; y++) {
            int skinLeft = bitmap.Width, skinRight = -1;
            for (int x = 0; x < bitmap.Width; x++) {
                Color c = bitmap.GetPixel(x, y);
                if (c.A == 255 && (c.ToArgb() == Palette[5].ToArgb() || c.ToArgb() == Palette[6].ToArgb())) {
                    skinLeft = Math.Min(skinLeft, x); skinRight = Math.Max(skinRight, x);
                }
            }
            // Facial cleanup must never paint across the hood rim or the outer face contour.
            for (int x = Math.Max(left, skinLeft); x < Math.Min(left + width, skinRight + 1); x++)
                bitmap.SetPixel(x, y, Palette[5]);
        }
    }

    static bool IsInk(Color c) { return c.A == 255 && c.ToArgb() == Palette[0].ToArgb(); }

    static void RefineOutline(Bitmap bitmap, string label) {
        int w = bitmap.Width, h = bitmap.Height;
        var exterior = new bool[w * h];
        var queue = new int[w * h];
        int head = 0, tail = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
            if ((x == 0 || y == 0 || x == w - 1 || y == h - 1) && bitmap.GetPixel(x, y).A == 0) {
                exterior[y * w + x] = true; queue[tail++] = y * w + x;
            }
        int[] dx = { -1, 1, 0, 0 }, dy = { 0, 0, -1, 1 };
        while (head < tail) {
            int p = queue[head++], x = p % w, y = p / w;
            for (int n = 0; n < 4; n++) {
                int xx = x + dx[n], yy = y + dy[n];
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                int next = yy * w + xx;
                if (!exterior[next] && bitmap.GetPixel(xx, yy).A == 0) {
                    exterior[next] = true; queue[tail++] = next;
                }
            }
        }
        var soften = new Color[w * h];
        var reinforce = new bool[w * h];
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            Color c = bitmap.GetPixel(x, y);
            if (IsInk(c)) {
                int nearestOutside = 100;
                for (int sy = -3; sy <= 3; sy++) for (int sx = -3; sx <= 3; sx++) {
                    int xx = x + sx, yy = y + sy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    if (exterior[yy * w + xx]) nearestOutside = Math.Min(nearestOutside, sx * sx + sy * sy);
                }
                // Preserve the outer silhouette. Expand adjacent fill only inside a heavy dark band.
                if (nearestOutside < 4 || nearestOutside > 9) continue;
                var votes = new int[Palette.Length];
                for (int n = 0; n < 4; n++) {
                    Color other = bitmap.GetPixel(x + dx[n], y + dy[n]);
                    if (other.A != 255 || IsInk(other)) continue;
                    for (int k = 1; k < Palette.Length; k++)
                        if (other.ToArgb() == Palette[k].ToArgb()) votes[k]++;
                }
                int winner = 0;
                for (int k = 1; k < votes.Length; k++) if (votes[k] > votes[winner]) winner = k;
                if (winner > 0) soften[y * w + x] = Palette[winner];
            } else if (c.A == 255) {
                int support = 0;
                for (int sy = -1; sy <= 1; sy++) for (int sx = -1; sx <= 1; sx++)
                    if ((sx != 0 || sy != 0) && bitmap.GetPixel(x + sx, y + sy).A == 255) support++;
                if (support < 5) continue;
                for (int n = 0; n < 4; n++) {
                    int xx = x + dx[n], yy = y + dy[n];
                    // Reinforce only exposed edges where the original outline dropped out.
                    if (exterior[yy * w + xx]) reinforce[yy * w + xx] = true;
                }
            }
        }
        int softened = 0, added = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (soften[y * w + x].A == 255) { bitmap.SetPixel(x, y, soften[y * w + x]); softened++; }
            if (reinforce[y * w + x]) { bitmap.SetPixel(x, y, Palette[0]); added++; }
        }
        Console.WriteLine(label + ": heavy bands softened " + softened + ", edge gaps " + added);
    }

    static void RetouchCharacter(Bitmap character) {
        // Redraw facial lines on the native grid instead of accepting broken sampled edges.
        for (int y = 17; y <= 33; y++) {
            int left = 64, right = -1;
            for (int x = 0; x < 64; x++) {
                Color c = character.GetPixel(x, y);
                if (c.A == 255 && c.ToArgb() == Palette[5].ToArgb()) {
                    left = Math.Min(left, x); right = Math.Max(right, x);
                }
            }
            for (int x = left; x <= right; x++) {
                Color c = character.GetPixel(x, y);
                if (c.ToArgb() == Palette[0].ToArgb() || c.ToArgb() == Palette[3].ToArgb() || c.ToArgb() == Palette[4].ToArgb())
                    character.SetPixel(x, y, Palette[5]);
            }
        }
        Stamp(character, 29, 17, new[] { ".......##.", "#........#", ".#....###.", "..#...#...", "...###...." }, Palette[0]);
        Stamp(character, 25, 22, new[] { "....#", "..##." }, Palette[0]);
        Stamp(character, 39, 22, new[] { "#....", ".##.." }, Palette[0]);
        for (int y = 24; y <= 30; y++) {
            for (int x = 24; x <= 31; x++) character.SetPixel(x, y, Palette[5]);
            for (int x = 38; x <= 45; x++) character.SetPixel(x, y, Palette[5]);
        }
        DrawRoundEye(character, 25, 25, false);
        DrawRoundEye(character, 39, 25, false);
        Stamp(character, 23, 30, new[] { "##", "##" }, Palette[4]);
        Stamp(character, 44, 30, new[] { "##", "##" }, Palette[4]);
        Stamp(character, 33, 32, new[] { ".#.", "#.#" }, Palette[0]);
        // Keep the source hoodie's silhouette, cuffs, drawstrings, folds and curved pocket.
        // Remove only pale logo pixels; never flatten or widen the whole torso for lettering.
        for (int y = 44; y <= 48; y++) for (int x = 36; x <= 43; x++) {
            Color c = character.GetPixel(x, y);
            if (c.ToArgb() == Palette[5].ToArgb() || c.ToArgb() == Palette[6].ToArgb())
                character.SetPixel(x, y, Palette[1]);
        }
    }

    static void RoundHoodCrown(Bitmap character) {
        int[] left =  {29, 27, 25, 23, 21, 20, 19, 18, 17};
        int[] right = {34, 36, 38, 40, 42, 43, 44, 45, 46};
        using (var original = (Bitmap)character.Clone()) {
            for (int i = 0; i < left.Length; i++) {
                int y = 5 + i;
                for (int x = 0; x < character.Width; x++) {
                    if (x < left[i] || x > right[i]) { character.SetPixel(x, y, Color.Transparent); continue; }
                    if (i == 0 || x == left[i] || x == right[i]) { character.SetPixel(x, y, Palette[0]); continue; }
                    Color c = original.GetPixel(x, y);
                    if (c.A == 0 || (IsInk(c) && (x - left[i] < 3 || right[i] - x < 3))) {
                        c = Palette[2];
                        for (int step = 1; step < 12; step++) {
                            int xx = x < 32 ? x + step : x - step;
                            if (xx < 0 || xx >= character.Width) continue;
                            Color neighbor = original.GetPixel(xx, y);
                            if (neighbor.A == 255 && !IsInk(neighbor)) { c = neighbor; break; }
                        }
                    }
                    character.SetPixel(x, y, c);
                }
            }
        }
    }

    static Rectangle VisibleBounds(Bitmap bitmap) {
        int left = bitmap.Width, right = -1, top = bitmap.Height, bottom = -1;
        for (int y = 0; y < bitmap.Height; y++) for (int x = 0; x < bitmap.Width; x++)
            if (bitmap.GetPixel(x, y).A == 255) {
                left = Math.Min(left, x); right = Math.Max(right, x);
                top = Math.Min(top, y); bottom = Math.Max(bottom, y);
            }
        if (right < left) throw new InvalidDataException("Empty animation frame");
        return Rectangle.FromLTRB(left, top, right + 1, bottom + 1);
    }

    static void CleanSpecks(Bitmap bitmap) {
        int w = bitmap.Width, h = bitmap.Height;
        var visited = new bool[w * h];
        var component = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int start = y * w + x;
            if (visited[start] || bitmap.GetPixel(x, y).A == 0) continue;
            int head = 0, tail = 1;
            component[0] = start; visited[start] = true;
            while (head < tail) {
                int p = component[head++], px = p % w, py = p / w;
                for (int sy = -1; sy <= 1; sy++) for (int sx = -1; sx <= 1; sx++) {
                    int xx = px + sx, yy = py + sy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    int next = yy * w + xx;
                    if (!visited[next] && bitmap.GetPixel(xx, yy).A == 255) {
                        visited[next] = true; component[tail++] = next;
                    }
                }
            }
            if (tail < 3) for (int i = 0; i < tail; i++) bitmap.SetPixel(component[i] % w, component[i] / w, Color.Transparent);
        }
    }

    static void SaveGif(Bitmap[] frames, string path, int scale) {
        int width = frames[0].Width * scale, height = frames[0].Height * scale;
        using (var stream = File.Create(path)) using (var writer = new BinaryWriter(stream)) {
            writer.Write(System.Text.Encoding.ASCII.GetBytes("GIF89a"));
            writer.Write((ushort)width); writer.Write((ushort)height);
            writer.Write((byte)0xF3); writer.Write((byte)0); writer.Write((byte)0);
            writer.Write(new byte[] { 0, 0, 0 });
            for (int i = 0; i < Palette.Length; i++) writer.Write(new byte[] { Palette[i].R, Palette[i].G, Palette[i].B });
            writer.Write(new byte[] { Background.R, Background.G, Background.B });
            writer.Write(new byte[] { 0x21, 0xFF, 11 });
            writer.Write(System.Text.Encoding.ASCII.GetBytes("NETSCAPE2.0"));
            writer.Write(new byte[] { 3, 1, 0, 0, 0 });
            foreach (var frame in frames) {
                writer.Write(new byte[] { 0x21, 0xF9, 4, 9, 12, 0, 0, 0 });
                writer.Write((byte)0x2C); writer.Write((ushort)0); writer.Write((ushort)0);
                writer.Write((ushort)width); writer.Write((ushort)height); writer.Write((byte)0);
                writer.Write((byte)4);
                // Literal LZW blocks reset before the dictionary needs a wider code.
                var packed = new MemoryStream();
                int bits = 0, buffer = 0, group = 0;
                for (int p = -1; p <= width * height; p++) {
                    int code;
                    if (p == -1) code = 16;
                    else if (p == width * height) code = 17;
                    else {
                        if (group == 10) {
                            buffer |= 16 << bits; bits += 5;
                            while (bits >= 8) { packed.WriteByte((byte)(buffer & 255)); buffer >>= 8; bits -= 8; }
                            group = 0;
                        }
                        Color c = frame.GetPixel((p % width) / scale, (p / width) / scale);
                        code = c.A == 0 ? 0 : 15;
                        if (c.A != 0) for (int i = 0; i < Palette.Length; i++)
                            if (c.ToArgb() == Palette[i].ToArgb()) { code = i + 1; break; }
                        group++;
                    }
                    buffer |= code << bits; bits += 5;
                    while (bits >= 8) { packed.WriteByte((byte)(buffer & 255)); buffer >>= 8; bits -= 8; }
                }
                if (bits > 0) packed.WriteByte((byte)(buffer & 255));
                byte[] data = packed.ToArray();
                for (int i = 0; i < data.Length; i += 255) {
                    int length = Math.Min(255, data.Length - i);
                    writer.Write((byte)length); writer.Write(data, i, length);
                }
                writer.Write((byte)0); packed.Dispose();
            }
            writer.Write((byte)0x3B);
        }
    }

    static void TintWalkMaterials(Bitmap frame, Bitmap reference) {
        // Color-only transfer: keep the previous native silhouettes, ink, hands and feet.
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            Color before = frame.GetPixel(x,y);
            if (before.A == 0 || IsInk(before)) continue;
            int old = Nearest(before,false);
            int detail = Nearest(reference.GetPixel(x,y),false);
            if (old == 3) frame.SetPixel(x,y,detail == 3 ? Palette[3] : Palette[4]);
            else if (old == 2 && detail == 1) frame.SetPixel(x,y,Palette[1]);
        }
    }

    public static void ExportWalking(string sourcePath, string motionDirectory, string idleGridPath, string gridDirectory, string outputDirectory, bool rebuild, bool detailedPreviews) {
        string directory = Path.Combine(outputDirectory, "movement");
        Directory.CreateDirectory(directory);
        string[] directions = { "down", "left", "right", "up" };
        var frames = new Bitmap[16];
        bool native = !rebuild;
        for (int i = 0; i < 16; i++)
            native &= File.Exists(Path.Combine(gridDirectory,directions[i / 4] + "-" + (i % 4) + ".grid.txt"));
        using (var source = new Bitmap(sourcePath)) {
            using (var sheet = new Bitmap(256,256,PixelFormat.Format32bppArgb)) {
                for (int i = 0; i < 16; i++) {
                    int col = i % 4, row = i / 4;
                    string name = directions[row] + "-" + col;
                    if (native) {
                        frames[i] = ReadIdleGrid(Path.Combine(gridDirectory,name + ".grid.txt"));
                        continue;
                    }
                    // Use the original 64x64 poses directly. Never scale rows independently.
                    frames[i] = new Bitmap(Path.Combine(motionDirectory,name + ".png"));
                    int left = col * source.Width / 4, right = (col+1) * source.Width / 4;
                    int top = row * source.Height / 4, bottom = (row+1) * source.Height / 4;
                    using (var colorReference = Rasterize(source,Rectangle.FromLTRB(left,top,right,bottom),64,false))
                        TintWalkMaterials(frames[i],colorReference);
                }
                if (!native) {
                    // Preserve the earlier walk's already-clean facial layout and native proportions.
                    // The old motion's head ends at row 36. Do not cut into the moving torso.
                    for (int row = 0; row < 4; row++) using (var head = (Bitmap)frames[row*4].Clone()) {
                        for (int phase = 1; phase < 4; phase++) {
                            int bob = phase % 2;
                            Bitmap frame = frames[row*4+phase];
                            for (int y = 0; y < 37+bob; y++) for (int x = 0; x < 64; x++) frame.SetPixel(x,y,Color.Transparent);
                            for (int y = 0; y < 37; y++) for (int x = 0; x < 64; x++) frame.SetPixel(x,y+bob,head.GetPixel(x,y));
                        }
                    }
                    // Lock the back shell's central panels while the original arms and feet move.
                    using (var shell = (Bitmap)frames[12].Clone()) {
                        for (int phase = 1; phase < 4; phase++) {
                            int bob = phase % 2;
                            Bitmap frame = frames[12+phase];
                            for (int y = 39; y <= 53; y++) for (int x = 23; x <= 41; x++) {
                                Color c = shell.GetPixel(x,y), current = frame.GetPixel(x,y+bob);
                                bool skin = current.ToArgb() == Palette[5].ToArgb() || current.ToArgb() == Palette[6].ToArgb();
                                if (c.A == 255 && current.A == 255 && !skin) frame.SetPixel(x,y+bob,c);
                            }
                        }
                    }
                    Directory.CreateDirectory(gridDirectory);
                    for (int i = 0; i < 16; i++) {
                        string path = Path.Combine(gridDirectory,directions[i/4] + "-" + (i%4) + ".grid.txt");
                        WriteNativeGrid(frames[i],path);
                        frames[i].Dispose();
                        frames[i] = ReadIdleGrid(path);
                    }
                }
                for (int i = 0; i < 16; i++) {
                    Save(frames[i], Path.Combine(directory, directions[i / 4] + "-" + (i % 4) + ".png"));
                    Place(sheet, frames[i], (i % 4) * 64, (i / 4) * 64);
                }
                Save(sheet, Path.Combine(directory, "walk-sheet.png"));
                using (var preview = Enlarge(sheet, 4)) Save(preview, Path.Combine(directory, "walk-sheet-4x.png"));
                for (int row = 0; row < 4; row++) using (var strip = new Bitmap(256, 64, PixelFormat.Format32bppArgb)) {
                    var cycle = new Bitmap[4];
                    for (int col = 0; col < 4; col++) { cycle[col] = frames[row * 4 + col]; Place(strip, cycle[col], col * 64, 0); }
                    if (detailedPreviews) {
                        Save(strip, Path.Combine(directory, "walk-" + directions[row] + ".png"));
                        SaveGif(cycle, Path.Combine(directory, "walk-" + directions[row] + ".gif"), 4);
                    }
                    if (row == 0) {
                        using (var idle = ReadIdleGrid(idleGridPath)) Save(idle,Path.Combine(directory,"idle-down.png"));
                    } else using (var idle = new Bitmap(64,64,PixelFormat.Format32bppArgb)) {
                        for (int y = 0; y < 63; y++) for (int x = 0; x < 64; x++)
                            idle.SetPixel(x,y,frames[row * 4 + 1].GetPixel(x,y+1));
                        Save(idle,Path.Combine(directory,"idle-" + directions[row] + ".png"));
                    }
                }
                var previewFrames = new Bitmap[4];
                for (int col = 0; col < 4; col++) {
                    var preview = new Bitmap(144, 144, PixelFormat.Format32bppArgb);
                    using (Graphics g = Graphics.FromImage(preview)) g.Clear(Background);
                    for (int row = 0; row < 4; row++) Place(preview, frames[row * 4 + col], 4 + (row % 2) * 72, 4 + (row / 2) * 72);
                    previewFrames[col] = preview;
                }
                SaveGif(previewFrames, Path.Combine(directory, "walk-preview.gif"), 4);
                if (detailedPreviews) using (var first = Enlarge(previewFrames[0], 4)) Save(first, Path.Combine(directory, "walk-preview.png"));
                foreach (var frame in previewFrames) frame.Dispose();
            }
        }
        foreach (var frame in frames) frame.Dispose();
    }

    public static void Export(string characterPath, string itemsPath, string detailPath, string gridPath, string outputDirectory, bool detailedPreviews) {
        Directory.CreateDirectory(outputDirectory);
        string itemDirectory = Path.Combine(outputDirectory, "items");
        Directory.CreateDirectory(itemDirectory);
        string[] ids = { "stale-lunch", "attendance-slip", "worn-jacket", "last-bandage", "prescription",
            "red-pen", "torn-textbook", "late-coffee", "broken-clock", "worn-sneakers",
            "stairwell-key", "syllabus", "bent-ruler", "failed-answer", "scholarship",
            "photocopier", "stapler", "paper-plane", "nameless-teammate", "undo-key" };
        using (var sourceCharacter = new Bitmap(characterPath))
        using (var sourceItems = new Bitmap(itemsPath))
        using (var itemDetail = File.Exists(detailPath) ? new Bitmap(detailPath) : null)
        using (var character = File.Exists(gridPath) ? ReadIdleGrid(gridPath) : Rasterize(sourceCharacter, new Rectangle(0, 0, sourceCharacter.Width, sourceCharacter.Height), 64, false))
        using (var sheet = new Bitmap(160, 128, PixelFormat.Format32bppArgb))
        using (var comparison = new Bitmap(256, 152, PixelFormat.Format32bppArgb)) {
            using (Graphics g = Graphics.FromImage(comparison)) g.Clear(Background);
            if (!File.Exists(gridPath)) {
                RetouchCharacter(character);
                RefineOutline(character, "character");
                RoundHoodCrown(character);
            }
            Save(character, Path.Combine(outputDirectory, "boogi-idle-64.png"));
            using (var preview = Enlarge(character, 8)) Save(preview, Path.Combine(outputDirectory, "boogi-idle-8x.png"));
            for (int i = 0; i < ids.Length; i++) {
                int col = i % 5, row = i / 5;
                int left = col * sourceItems.Width / 5, right = (col + 1) * sourceItems.Width / 5;
                int top = row * sourceItems.Height / 4, bottom = (row + 1) * sourceItems.Height / 4;
                using (var icon = Rasterize(sourceItems, new Rectangle(left, top, right - left, bottom - top), 32, true)) {
                    if (i == 18) Stamp(icon, 6, 14, new[] {
                        "..###..", ".#####.", ".#####.", "..###..",
                        "...#...", "..###..", ".#####.", "#######"
                    }, Palette[0]);
                    RefineOutline(icon, ids[i]);
                    if (itemDetail != null) {
                        int detailLeft = col * itemDetail.Width / 5, detailRight = (col + 1) * itemDetail.Width / 5;
                        int detailTop = row * itemDetail.Height / 4, detailBottom = (row + 1) * itemDetail.Height / 4;
                        ShadeItem(icon, itemDetail, Rectangle.FromLTRB(detailLeft,detailTop,detailRight,detailBottom));
                    }
                    Save(icon, Path.Combine(itemDirectory, (i + 1).ToString("D2") + "-" + ids[i] + ".png"));
                    Place(sheet, icon, col * 32, row * 32);
                }
            }
            Save(sheet, Path.Combine(outputDirectory, "items-32-sheet.png"));
            using (var preview = Enlarge(sheet, 8)) Save(preview, Path.Combine(outputDirectory, "items-sheet-8x.png"));
            Place(comparison, character, 8, 44);
            Place(comparison, sheet, 88, 12);
            if (detailedPreviews) using (var preview = Enlarge(comparison, 8)) Save(preview, Path.Combine(outputDirectory, "comparison-8x.png"));
        }
    }
}
'@

if ($RebuildIdleGrid) {
    [BoogiPixelGridV2]::CreateIdleGrid($IdleRedrawSource, $IdleGridSource)
}
if ($IdleOnly) {
    [BoogiPixelGridV2]::ExportIdle($IdleGridSource, $PSScriptRoot, $DetailedPreviews.IsPresent)
} elseif ($WalkingOnly) {
    [BoogiPixelGridV2]::ExportWalking($WalkingSource, $WalkingMotionDirectory, $IdleGridSource, $WalkingGridDirectory, $PSScriptRoot, $RebuildWalkingGrids.IsPresent, $DetailedPreviews.IsPresent)
} else {
    [BoogiPixelGridV2]::Export($CharacterSource, $ItemsSource, $ItemDetailSource, $IdleGridSource, $PSScriptRoot, $DetailedPreviews.IsPresent)
    if (Test-Path -LiteralPath $WalkingSource) {
        [BoogiPixelGridV2]::ExportWalking($WalkingSource, $WalkingMotionDirectory, $IdleGridSource, $WalkingGridDirectory, $PSScriptRoot, $RebuildWalkingGrids.IsPresent, $DetailedPreviews.IsPresent)
    }
}
