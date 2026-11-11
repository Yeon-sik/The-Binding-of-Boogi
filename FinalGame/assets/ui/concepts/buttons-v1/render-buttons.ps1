param()
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$buttonReferences = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($buttonDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $buttonReferences += [System.Reflection.Assembly]::Load($buttonDependency).Location
}

$buttonAtlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Raw | ConvertFrom-Json
$paperLayoutPath = Join-Path $PSScriptRoot $buttonAtlas.paperLayout
$paperLayout = Get-Content -LiteralPath $paperLayoutPath -Raw | ConvertFrom-Json
$paperPath = Join-Path (Split-Path -Parent $paperLayoutPath) $paperLayout.paperPatch.file

$buttonSource = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Drawing.Text;
using System.IO;

public static class RenderBoogiButtons
{
    public sealed class Button
    {
        public readonly string Label, Screen, Tone, PreviewState;
        public readonly string[] Icon;
        public readonly int X, Y, Width, Height;

        public Button(string label, string screen, string tone, string previewState,
            string[] icon, int x, int y, int width, int height)
        {
            Label = label;
            Screen = screen;
            Tone = tone;
            PreviewState = previewState;
            Icon = icon;
            X = x;
            Y = y;
            Width = width;
            Height = height;
        }
    }

    private static void RestorePaper(Bitmap screen, Bitmap patch, Rectangle patchBounds, Rectangle area, int feather = 0)
    {
        if (!patchBounds.Contains(area)) throw new InvalidDataException("Paper restoration exceeds the blank patch.");
        for (int y = area.Top; y < area.Bottom; y++)
        {
            for (int x = area.Left; x < area.Right; x++)
            {
                Color paper = patch.GetPixel(x - patchBounds.X, y - patchBounds.Y);
                int edge = Math.Min(Math.Min(x - area.Left, area.Right - 1 - x),
                    Math.Min(y - area.Top, area.Bottom - 1 - y));
                if (edge < feather)
                {
                    Color original = screen.GetPixel(x, y);
                    int keep = feather - edge;
                    paper = Color.FromArgb(
                        (paper.R * edge + original.R * keep) / feather,
                        (paper.G * edge + original.G * keep) / feather,
                        (paper.B * edge + original.B * keep) / feather);
                }
                screen.SetPixel(x, y, paper);
            }
        }
    }

    private static void CheckBackdrop(Bitmap before, Bitmap after, Rectangle paperBounds)
    {
        for (int y = 0; y < before.Height; y++)
        {
            for (int x = 0; x < before.Width; x++)
            {
                if (!paperBounds.Contains(x, y) && before.GetPixel(x, y).ToArgb() != after.GetPixel(x, y).ToArgb())
                    throw new InvalidDataException("A preview changed outside the paper.");
            }
        }
    }

    public static void Render(string fontPath, string fontFamily, int fontSize, string mainPath,
        string loginPath, string paperPath, int[] paperRect, string sheetPath, string mainOutput,
        string loginOutput, int[] cell, int[] origin, int scale, string[] states, Button[] buttons)
    {
        if (scale < 1 || string.Join(",", states) != "normal,focus,pressed")
            throw new InvalidDataException("Expected a three-state pixel button sheet.");
        var paperBounds = new Rectangle(paperRect[0], paperRect[1], paperRect[2], paperRect[3]);
        using (var fontCollection = new PrivateFontCollection())
        using (var patch = new Bitmap(paperPath))
        using (var mainBase = new Bitmap(mainPath))
        using (var loginBase = new Bitmap(loginPath))
        using (var main = (Bitmap)mainBase.Clone())
        using (var login = (Bitmap)loginBase.Clone())
        using (var sheet = new Bitmap(cell[0] * states.Length, cell[1] * buttons.Length, PixelFormat.Format32bppArgb))
        using (var format = (StringFormat)StringFormat.GenericTypographic.Clone())
        {
            if (patch.Size != paperBounds.Size || main.Size != login.Size)
                throw new InvalidDataException("Unexpected paper or screen size.");
            fontCollection.AddFontFile(fontPath);
            if (fontCollection.Families.Length != 1 || fontCollection.Families[0].Name != fontFamily)
                throw new InvalidDataException("Expected Galmuri11 Bold.");
            format.FormatFlags = StringFormatFlags.NoClip | StringFormatFlags.MeasureTrailingSpaces;

            // Clear the previous selection mark before laying out the buttons.
            RestorePaper(main, patch, paperBounds, new Rectangle(211, 365, 420, 121), 10);
            RestorePaper(login, patch, paperBounds, new Rectangle(233, 634, 415, 125));

            using (var font = new Font(fontCollection.Families[0], fontSize, FontStyle.Regular, GraphicsUnit.Pixel))
            {
                for (int row = 0; row < buttons.Length; row++)
                {
                    Button button = buttons[row];
                    if (button.Icon.Length != 11 || Array.Exists(button.Icon, line =>
                            line.Length != 11 || Array.Exists(line.ToCharArray(), ch => ch != '.' && ch != '#')) ||
                        origin[0] + button.Width >= cell[0] || origin[1] + button.Height >= cell[1] ||
                        button.X % scale != 0 || button.Y % scale != 0 ||
                        !paperBounds.Contains(new Rectangle(button.X, button.Y, button.Width * scale, button.Height * scale)))
                        throw new InvalidDataException("Invalid icon, sheet cell or preview position for " + button.Label);

                    using (var glyph = BoogiButtonArt.ReadGlyph(button.Label, font, format))
                    {
                        for (int col = 0; col < states.Length; col++)
                        {
                            string state = states[col];
                            using (var sprite = BoogiButtonArt.MakeButton(button.Label, button.Width, button.Height,
                                button.Tone, state, button.Icon, glyph))
                            {
                                BoogiButtonArt.Blit(sprite, sheet, col * cell[0] + origin[0], row * cell[1] + origin[1], 1);
                                if (state == button.PreviewState)
                                    BoogiButtonArt.Blit(sprite, button.Screen == "main" ? main : login, button.X, button.Y, scale);
                            }
                        }
                    }
                }
            }
            CheckBackdrop(mainBase, main, paperBounds);
            CheckBackdrop(loginBase, login, paperBounds);
            sheet.Save(sheetPath, ImageFormat.Png);
            main.Save(mainOutput, ImageFormat.Png);
            login.Save(loginOutput, ImageFormat.Png);
            Console.WriteLine("PASS: " + buttons.Length + " buttons × " + states.Length +
                " states, binary-alpha Galmuri glyphs, exact " + scale + "× preview grid and preserved backdrops.");
        }
    }
}
'@
$buttonArtSource = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'button-art.cs') -Raw
Add-Type -ReferencedAssemblies $buttonReferences -TypeDefinition ($buttonSource + [Environment]::NewLine + $buttonArtSource)

$buttonControls = foreach ($entry in $buttonAtlas.buttons) {
    [RenderBoogiButtons+Button]::new(
        $entry.label, $entry.screen, $entry.tone, $entry.previewState, [string[]]$entry.icon,
        $entry.position[0], $entry.position[1], $entry.width, $entry.height
    )
}

[RenderBoogiButtons]::Render(
    (Join-Path $PSScriptRoot $buttonAtlas.font.file), $buttonAtlas.font.family, $buttonAtlas.font.sizePx,
    (Join-Path $PSScriptRoot $buttonAtlas.previews.main.template),
    (Join-Path $PSScriptRoot $buttonAtlas.previews.login.template),
    $paperPath, [int[]]$paperLayout.paperPatch.rect,
    (Join-Path $PSScriptRoot $buttonAtlas.sheet),
    (Join-Path $PSScriptRoot $buttonAtlas.previews.main.output),
    (Join-Path $PSScriptRoot $buttonAtlas.previews.login.output),
    [int[]]$buttonAtlas.cell, [int[]]$buttonAtlas.origin, $buttonAtlas.previewScale,
    [string[]]$buttonAtlas.states, [RenderBoogiButtons+Button[]]$buttonControls
)
