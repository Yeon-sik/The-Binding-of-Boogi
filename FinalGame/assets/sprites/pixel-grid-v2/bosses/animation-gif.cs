internal static class BossAnimationGif
{
    private const int ClearCode = 32;
    private const int EndCode = 33;
    private const int FirstEntry = 34;
    private const int ResetAt = 63;

    public static void Save(string path, byte[][] frames, Color[] colors,
        int width, int height, int duration, int previewScale)
    {
        var durations = new int[frames.Length];
        Array.Fill(durations, duration);
        Save(path, frames, colors, width, height, durations, previewScale);
    }

    public static void Save(string path, byte[][] frames, Color[] colors,
        int width, int height, int[] durations, int previewScale)
    {
        if (durations.Length != frames.Length ||
            Array.Exists(durations, duration => duration <= 0 || duration > ushort.MaxValue * 10 || duration % 10 != 0))
            throw new InvalidDataException("GIF frame durations must be whole centiseconds.");
        using (var writer = new BinaryWriter(File.Create(path)))
        {
            writer.Write(Encoding.ASCII.GetBytes("GIF89a"));
            writer.Write((ushort)width);
            writer.Write((ushort)height);
            writer.Write(new byte[] { 0xF4, 0, 0 });
            for (int i = 0; i < 32; i++)
            {
                Color color = i < colors.Length ? colors[i] : colors[0];
                writer.Write(new byte[] { color.R, color.G, color.B });
            }
            writer.Write(new byte[] { 0x21, 0xFF, 11 });
            writer.Write(Encoding.ASCII.GetBytes("NETSCAPE2.0"));
            writer.Write(new byte[] { 3, 1, 0, 0, 0 });
            for (int frame = 0; frame < frames.Length; frame++)
            {
                writer.Write(new byte[] { 0x21, 0xF9, 4, 4 });
                writer.Write((ushort)(durations[frame] / 10));
                writer.Write(new byte[] { 0, 0, 0x2C });
                writer.Write((ushort)0);
                writer.Write((ushort)0);
                writer.Write((ushort)width);
                writer.Write((ushort)height);
                writer.Write((byte)0);
                writer.Write((byte)5);
                WritePixels(writer, frames[frame]);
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
                if (BitConverter.ToInt32(delays, f * 4) * 10 != durations[f])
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

    private static void WriteCode(MemoryStream packed, int code, ref int buffer, ref int bits)
    {
        buffer |= code << bits;
        bits += 6;
        while (bits >= 8)
        {
            packed.WriteByte((byte)(buffer & 255));
            buffer >>= 8;
            bits -= 8;
        }
    }

    private static void WritePixels(BinaryWriter writer, byte[] pixels)
    {
        using (var packed = new MemoryStream())
        {
            // Reset before the dictionary would require seven-bit GIF codes.
            var dictionary = new int[64 * 32];
            int buffer = 0;
            int bits = 0;
            int nextCode = FirstEntry;
            int prefix = pixels[0];
            WriteCode(packed, ClearCode, ref buffer, ref bits);
            for (int i = 1; i < pixels.Length; i++)
            {
                int pixel = pixels[i];
                int key = prefix * 32 + pixel;
                int code = dictionary[key];
                if (code != 0)
                {
                    prefix = code;
                    continue;
                }
                WriteCode(packed, prefix, ref buffer, ref bits);
                if (nextCode == ResetAt)
                {
                    WriteCode(packed, ClearCode, ref buffer, ref bits);
                    Array.Clear(dictionary, 0, dictionary.Length);
                    nextCode = FirstEntry;
                }
                else
                {
                    dictionary[key] = nextCode++;
                }
                prefix = pixel;
            }
            WriteCode(packed, prefix, ref buffer, ref bits);
            WriteCode(packed, EndCode, ref buffer, ref bits);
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
