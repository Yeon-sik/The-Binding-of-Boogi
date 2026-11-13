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
$sceneLayoutPath = Join-Path $PSScriptRoot $buttonAtlas.sceneLayout
$sceneFolder = Split-Path -Parent $sceneLayoutPath
$sceneLayout = Get-Content -LiteralPath $sceneLayoutPath -Raw | ConvertFrom-Json
$notes = Get-Content -LiteralPath (Join-Path $sceneFolder $sceneLayout.notes) -Raw | ConvertFrom-Json
$scale = $buttonAtlas.previewScale
if ($scale -ne $sceneLayout.scale) { throw 'The menu and its buttons must use the same pixel scale.' }

$drawingAtlasPath = Join-Path $PSScriptRoot $buttonAtlas.illustrationMotion
$drawingAtlas = Get-Content -LiteralPath $drawingAtlasPath -Raw | ConvertFrom-Json
$drawingSheet = Join-Path (Split-Path -Parent $drawingAtlasPath) $drawingAtlas.sheet
$drawingCells = [int[][]]@(for ($row = 0; $row -lt $drawingAtlas.drawings.Count; $row++) {
    $drawing = $drawingAtlas.drawings[$row]
    $note = $notes.layers | Where-Object { $_.id -eq $drawing.note }
    if ($null -eq $note) { throw "Missing note layer for $($drawing.id)." }
    ,([int[]]@(
        $drawingAtlas.sequence[$drawing.phase] * $drawingAtlas.frameSize[0]
        $row * $drawingAtlas.frameSize[1]
        $drawingAtlas.frameSize[0]
        $drawingAtlas.frameSize[1]
        ($note.nativeBounds[0] + $drawing.noteOffset[0]) * $scale
        ($note.nativeBounds[1] + $drawing.noteOffset[1]) * $scale
    ))
})
$iconAtlasPath = Join-Path $PSScriptRoot $buttonAtlas.iconMotion
$iconAtlas = Get-Content -LiteralPath $iconAtlasPath -Raw | ConvertFrom-Json
$iconBase = Join-Path (Split-Path -Parent $iconAtlasPath) $iconAtlas.baseSheet
$iconRows = [int[]]@(foreach ($icon in $iconAtlas.rows) {
    $row = [Array]::IndexOf($buttonAtlas.buttons.id, $icon.id)
    if ($row -lt 0) { throw "Missing button for $($icon.id)." }
    $row
})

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

    private static void RestorePaper(Bitmap screen, Bitmap patch, Rectangle patchBounds, Rectangle area)
    {
        if (!patchBounds.Contains(area)) throw new InvalidDataException("Paper restoration exceeds the blank patch.");
        for (int y = area.Top; y < area.Bottom; y++)
        {
            for (int x = area.Left; x < area.Right; x++)
                screen.SetPixel(x, y, patch.GetPixel(x - patchBounds.X, y - patchBounds.Y));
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

    private static void PaintDrawings(Bitmap menu, string sheetPath, int[][] cells, int scale)
    {
        using (var sheet = new Bitmap(sheetPath))
            foreach (int[] cell in cells)
            {
                var bounds = new Rectangle(cell[0], cell[1], cell[2], cell[3]);
                using (var drawing = sheet.Clone(bounds, PixelFormat.Format32bppArgb))
                    BoogiButtonArt.Blit(drawing, menu, cell[4], cell[5], scale);
            }
    }

    private static void PaintSettingsTitle(Bitmap settings, string title, int[] position, int scale,
        Font font, StringFormat format)
    {
        using (var glyph = BoogiButtonArt.ReadGlyph(title, font, format))
        {
            int left = (position[0] / scale - glyph.Width / 2) * scale;
            BoogiButtonArt.DrawGlyph(settings, glyph, left, position[1], scale, BoogiButtonArt.Opaque(0x252B3F));
        }
    }

    public static void Render(string fontPath, string fontFamily, int fontSize, string mainPath,
        string loginPath, string paperPath, int[] paperRect, int[] menuRect, int[] previewSize,
        string drawingSheet, int[][] drawingCells, string sheetPath, string iconBasePath, int[] iconRows,
        string mainOutput, string loginOutput, string settingsOutput, string settingsTitle, int[] titlePosition,
        int[] cell, int[] origin, int scale, string[] states, Button[] buttons)
    {
        if (scale < 1 || string.Join(",", states) != "normal,focus,pressed")
            throw new InvalidDataException("Expected a three-state pixel button sheet.");
        var paperBounds = new Rectangle(paperRect[0], paperRect[1], paperRect[2], paperRect[3]);
        var menuBounds = new Rectangle(menuRect[0], menuRect[1], menuRect[2], menuRect[3]);
        using (var fontCollection = new PrivateFontCollection())
        using (var patch = new Bitmap(paperPath))
        using (var mainBase = new Bitmap(mainPath))
        using (var loginBase = new Bitmap(loginPath))
        using (var login = (Bitmap)loginBase.Clone())
        using (var sheet = new Bitmap(cell[0] * states.Length, cell[1] * buttons.Length, PixelFormat.Format32bppArgb))
        using (var iconBase = new Bitmap(cell[0] * states.Length, cell[1] * iconRows.Length, PixelFormat.Format32bppArgb))
        using (var format = (StringFormat)StringFormat.GenericTypographic.Clone())
        {
            if (patch.Size != paperBounds.Size || mainBase.Size != new Size(previewSize[0], previewSize[1]))
                throw new InvalidDataException("Unexpected paper or screen size.");
            fontCollection.AddFontFile(fontPath);
            if (fontCollection.Families.Length != 1 || fontCollection.Families[0].Name != fontFamily)
                throw new InvalidDataException("Expected Galmuri11 Bold.");
            format.FormatFlags = StringFormatFlags.NoClip | StringFormatFlags.MeasureTrailingSpaces;

            RestorePaper(login, patch, paperBounds, new Rectangle(233, 634, 415, 125));
            PaintDrawings(mainBase, drawingSheet, drawingCells, scale);

            using (var main = (Bitmap)mainBase.Clone())
            using (var settings = (Bitmap)mainBase.Clone())
            using (var font = new Font(fontCollection.Families[0], fontSize, FontStyle.Regular, GraphicsUnit.Pixel))
            {
                PaintSettingsTitle(settings, settingsTitle, titlePosition, scale, font, format);
                for (int row = 0; row < buttons.Length; row++)
                {
                    Button button = buttons[row];
                    Bitmap preview = button.Screen switch
                    {
                        "main" => main,
                        "login" => login,
                        "settings" => settings,
                        _ => throw new InvalidDataException("Unknown button screen: " + button.Screen)
                    };
                    Rectangle bounds = button.Screen == "login" ? paperBounds : menuBounds;
                    bool paperTexture = button.Screen != "login";
                    if ((button.Icon.Length != 0 && button.Icon.Length != 11) || Array.Exists(button.Icon, line =>
                            line.Length != 11 || Array.Exists(line.ToCharArray(), ch => ch != '.' && ch != '#')) ||
                        origin[0] + button.Width >= cell[0] || origin[1] + button.Height >= cell[1] ||
                        button.X % scale != 0 || button.Y % scale != 0 ||
                        !bounds.Contains(new Rectangle(button.X, button.Y, button.Width * scale, button.Height * scale)))
                        throw new InvalidDataException("Invalid icon, sheet cell or preview position for " + button.Label);

                    using (var glyph = BoogiButtonArt.ReadGlyph(button.Label, font, format))
                    {
                        int iconRow = Array.IndexOf(iconRows, row);
                        for (int col = 0; col < states.Length; col++)
                        {
                            string state = states[col];
                            int left = col * cell[0] + origin[0];
                            using (var sprite = BoogiButtonArt.MakeButton(button.Label, button.Width, button.Height,
                                button.Tone, state, button.Icon, glyph, paperTexture: paperTexture))
                            {
                                BoogiButtonArt.Blit(sprite, sheet, left, row * cell[1] + origin[1], 1);
                                if (state == button.PreviewState)
                                    BoogiButtonArt.Blit(sprite, preview, button.X, button.Y, scale);
                            }
                            if (iconRow >= 0)
                                using (var plate = BoogiButtonArt.MakeButton(button.Label, button.Width, button.Height,
                                    button.Tone, state, button.Icon, glyph, showIcon: false, paperTexture: paperTexture))
                                    BoogiButtonArt.Blit(plate, iconBase, left, iconRow * cell[1] + origin[1], 1);
                        }
                    }
                }
                CheckBackdrop(mainBase, main, menuBounds);
                CheckBackdrop(mainBase, settings, menuBounds);
                CheckBackdrop(loginBase, login, paperBounds);
                sheet.Save(sheetPath, ImageFormat.Png);
                iconBase.Save(iconBasePath, ImageFormat.Png);
                main.Save(mainOutput, ImageFormat.Png);
                login.Save(loginOutput, ImageFormat.Png);
                settings.Save(settingsOutput, ImageFormat.Png);
            }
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
    (Join-Path $sceneFolder $sceneLayout.preview),
    (Join-Path $PSScriptRoot $buttonAtlas.previews.login.template),
    $paperPath, [int[]]$paperLayout.paperPatch.rect,
    [int[]]@($sceneLayout.board.controlsBounds | ForEach-Object { $_ * $scale }), [int[]]$sceneLayout.previewCanvas,
    $drawingSheet, $drawingCells, (Join-Path $PSScriptRoot $buttonAtlas.sheet), $iconBase, $iconRows,
    (Join-Path $PSScriptRoot $buttonAtlas.previews.main.output),
    (Join-Path $PSScriptRoot $buttonAtlas.previews.login.output),
    (Join-Path $PSScriptRoot $buttonAtlas.previews.settings.output),
    $buttonAtlas.previews.settings.title, [int[]]$buttonAtlas.previews.settings.titlePosition,
    [int[]]$buttonAtlas.cell, [int[]]$buttonAtlas.origin, $scale,
    [string[]]$buttonAtlas.states, [RenderBoogiButtons+Button[]]$buttonControls
)
