internal static class UiAnimationGif
{
    public static void Save(string path, byte[][] frames, Color[] colors,
        int width, int height, int duration, int previewScale)
    {
        Save(path, frames, colors, width, height, Array.ConvertAll(frames, _ => duration), previewScale);
    }

    public static void Save(string path, byte[][] frames, Color[] colors,
        int width, int height, int[] frameDurations, int previewScale)
    {
        if (frameDurations.Length != frames.Length ||
            Array.Exists(frameDurations, duration => duration < 10 || duration % 10 != 0 || duration / 10 > ushort.MaxValue))
            throw new InvalidDataException("Invalid GIF frame timing.");
        if (colors.Length == 0 || colors.Length > 256)
            throw new InvalidDataException("Invalid GIF palette size.");
        int paletteBits = colors.Length > 32 ? 8 : 5;
        int paletteSize = 1 << paletteBits;

        using (var writer = new BinaryWriter(File.Create(path)))
        {
            writer.Write(Encoding.ASCII.GetBytes("GIF89a"));
            writer.Write((ushort)width);
            writer.Write((ushort)height);
            writer.Write(new byte[] { (byte)(0xF0 | (paletteBits - 1)), 0, 0 });
            for (int i = 0; i < paletteSize; i++)
            {
                Color color = i < colors.Length ? colors[i] : colors[0];
                writer.Write(new byte[] { color.R, color.G, color.B });
            }
            writer.Write(new byte[] { 0x21, 0xFF, 11 });
            writer.Write(Encoding.ASCII.GetBytes("NETSCAPE2.0"));
            writer.Write(new byte[] { 3, 1, 0, 0, 0 });
            for (int f = 0; f < frames.Length; f++)
            {
                writer.Write(new byte[] { 0x21, 0xF9, 4, 4 });
                writer.Write((ushort)(frameDurations[f] / 10));
                writer.Write(new byte[] { 0, 0, 0x2C });
                writer.Write((ushort)0);
                writer.Write((ushort)0);
                writer.Write((ushort)width);
                writer.Write((ushort)height);
                writer.Write((byte)0);
                writer.Write((byte)paletteBits);
                WritePixels(writer, frames[f], paletteBits);
            }
            writer.Write((byte)0x3B);
        }

        using (var saved = new Bitmap(path))
        {
            if (saved.Width != width || saved.Height != height ||
                saved.GetFrameCount(FrameDimension.Time) != frames.Length)
                throw new InvalidDataException("GIF dimensions or frame count differ from the preview.");
            byte[] delays = saved.GetPropertyItem(0x5100).Value;
            for (int f = 0; f < frames.Length; f++)
            {
                if (BitConverter.ToInt32(delays, f * 4) * 10 != frameDurations[f])
                    throw new InvalidDataException("GIF timing differs from the atlas.");
                saved.SelectActiveFrame(FrameDimension.Time, f);
                for (int y = 0; y < height; y += previewScale)
                {
                    for (int x = 0; x < width; x += previewScale)
                    {
                        Color expected = colors[frames[f][y * width + x]];
                        if (saved.GetPixel(x, y).ToArgb() != expected.ToArgb())
                            throw new InvalidDataException("GIF pixel differs from frame " + f + ".");
                    }
                }
            }
        }
    }

    private static void WriteCode(MemoryStream packed, int code, int codeBits, ref int buffer, ref int bits)
    {
        buffer |= code << bits;
        bits += codeBits;
        while (bits >= 8)
        {
            packed.WriteByte((byte)(buffer & 255));
            buffer >>= 8;
            bits -= 8;
        }
    }

    private static void WritePixels(BinaryWriter writer, byte[] pixels, int paletteBits)
    {
        using (var packed = new MemoryStream())
        {
            // Reset before the dictionary requires a wider GIF code.
            int paletteSize = 1 << paletteBits;
            int codeBits = paletteBits + 1;
            int clearCode = paletteSize, endCode = paletteSize + 1, firstEntry = paletteSize + 2;
            int resetAt = (1 << codeBits) - 1;
            var dictionary = new int[(1 << codeBits) * paletteSize];
            int buffer = 0;
            int bits = 0;
            int nextCode = firstEntry;
            int prefix = pixels[0];
            WriteCode(packed, clearCode, codeBits, ref buffer, ref bits);
            for (int i = 1; i < pixels.Length; i++)
            {
                int pixel = pixels[i];
                int key = prefix * paletteSize + pixel;
                int code = dictionary[key];
                if (code != 0)
                {
                    prefix = code;
                    continue;
                }
                WriteCode(packed, prefix, codeBits, ref buffer, ref bits);
                if (nextCode == resetAt)
                {
                    WriteCode(packed, clearCode, codeBits, ref buffer, ref bits);
                    Array.Clear(dictionary, 0, dictionary.Length);
                    nextCode = firstEntry;
                }
                else
                {
                    dictionary[key] = nextCode++;
                }
                prefix = pixel;
            }
            WriteCode(packed, prefix, codeBits, ref buffer, ref bits);
            WriteCode(packed, endCode, codeBits, ref buffer, ref bits);
            if (bits != 0) packed.WriteByte((byte)buffer);
            byte[] data = packed.ToArray();
            for (int start = 0; start < data.Length; start += 255)
            {
                int length = Math.Min(255, data.Length - start);
                writer.Write((byte)length);
                writer.Write(data, start, length);
            }
            writer.Write((byte)0);
        }
    }
}
