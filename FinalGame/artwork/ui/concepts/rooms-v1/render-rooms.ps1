param()
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Drawing
$roomReferences = @(
    [System.Drawing.Bitmap].Assembly.Location
    [System.Drawing.Color].Assembly.Location
    [System.Console].Assembly.Location
)
foreach ($roomDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $roomReferences += [System.Reflection.Assembly]::Load($roomDependency).Location
}

$layout = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'layout.json') -Raw | ConvertFrom-Json
$drawingAtlasPath = Join-Path $PSScriptRoot $layout.backgroundDrawings
$drawingFolder = Split-Path -Parent $drawingAtlasPath
$drawingAtlas = Get-Content -LiteralPath $drawingAtlasPath -Raw | ConvertFrom-Json
if ($drawingAtlas.loopDurationMs -ne $drawingAtlas.sequence.Count * $drawingAtlas.frameDurationMs) {
    throw 'The paper drawing sequence does not match its loop time.'
}
$buttonFolder = Join-Path $PSScriptRoot '../buttons-v1'
$buttons = Get-Content -LiteralPath (Join-Path $buttonFolder 'atlas.json') -Raw | ConvertFrom-Json
$paperLayoutPath = Join-Path $PSScriptRoot $layout.paperLayout
$paperLayout = Get-Content -LiteralPath $paperLayoutPath -Raw | ConvertFrom-Json
$paperPath = Join-Path (Split-Path -Parent $paperLayoutPath) $paperLayout.paperPatch.file

$roomSource = @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.IO;
using System.Text;

public static class RenderBoogiRooms
{
    public sealed class Part
    {
        public readonly string Id, Label, Tone;
        public readonly Size Size;
        public readonly string[] States;
        public readonly int FontSize;

        public Part(string id, string label, string tone, int[] size, string[] states, int fontSize)
        {
            Id = id;
            Label = label;
            Tone = tone;
            Size = new Size(size[0], size[1]);
            States = states;
            FontSize = fontSize;
        }
    }

    public sealed class Placement
    {
        public readonly string Id, State;
        public readonly Point Position;

        public Placement(string id, string state, int[] position)
        {
            Id = id;
            State = state;
            Position = new Point(position[0], position[1]);
        }
    }

    public sealed class Label
    {
        public readonly string Text;
        public readonly Point Anchor;
        public readonly bool Centered;
        public readonly Color Ink;

        public Label(string text, int[] anchor, bool centered, int ink)
        {
            Text = text;
            Anchor = new Point(anchor[0], anchor[1]);
            Centered = centered;
            Ink = BoogiButtonArt.Opaque(ink);
        }
    }

    public sealed class Rule
    {
        public readonly Rectangle Bounds;
        public readonly Color Ink;

        public Rule(int[] bounds, int ink)
        {
            Bounds = new Rectangle(bounds[0], bounds[1], bounds[2], bounds[3]);
            Ink = BoogiButtonArt.Opaque(ink);
        }
    }

    public sealed class Panel
    {
        public readonly string Id, Output;
        public readonly Rule[] Rules;
        public readonly Placement[] Parts;
        public readonly Label[] Labels;
        public Panel(string id, string output, Rule[] rules, Placement[] parts, Label[] labels)
        {
            Id = id;
            Output = output;
            Rules = rules;
            Parts = parts;
            Labels = labels;
        }
    }

    private static readonly BoogiButtonArt.Palette Paper = new BoogiButtonArt.Palette(
        0x795A4D, 0xA9836B, 0xD7B79C, 0xEDD1AE, 0xC6A58C, 0xB59177, 0x252B3F);
    private static readonly BoogiButtonArt.Palette Selected = new BoogiButtonArt.Palette(
        0x733848, 0xA17D68, 0xE2BDA6, 0xF3D8BD, 0xC99585, 0xB17D71, 0x763747);
    private static readonly BoogiButtonArt.Palette Locked = new BoogiButtonArt.Palette(
        0x8D7668, 0xAB8974, 0xC8AD98, 0xDDC3AB, 0xBDA08A, 0xA98D78, 0x6C5953);
    private static readonly BoogiButtonArt.Palette Ready = new BoogiButtonArt.Palette(
        0x59654F, 0xA68A6D, 0xCFC2A3, 0xE8D9B7, 0xB6B092, 0x9C977E, 0x354E41);

    private static readonly string[] SelectMark = { "##.....", ".##....", "..##...", "...##..", "..##...", ".##....", "##....." };
    private static readonly string[] LockMark = { ".###...", ".#.#...", ".#.#...", "#####..", "##.##..", "#####..", ".###..." };

    private static Bitmap MakePart(Part part, string state, Font font, StringFormat format)
    {
        if (!string.IsNullOrEmpty(part.Label))
        {
            using (var compactFont = part.FontSize > 0 ? new Font(font.FontFamily, part.FontSize, font.Style, font.Unit) : null)
            using (var glyph = BoogiButtonArt.ReadGlyph(part.Label, compactFont ?? font, format))
                return BoogiButtonArt.MakeButton(part.Label, part.Size.Width, part.Size.Height,
                    part.Tone, state, Array.Empty<string>(), glyph);
        }

        BoogiButtonArt.Palette palette;
        string[] marker = null;
        if (part.Id == "room-row")
        {
            palette = state == "selected" ? Selected : state == "locked" ? Locked : Paper;
            marker = state == "selected" ? SelectMark : state == "locked" ? LockMark : null;
        }
        else if (part.Id == "player-slot")
        {
            palette = state == "ready" ? Ready : state == "empty" ? Locked : Paper;
        }
        else
        {
            throw new InvalidDataException("Unknown popup part: " + part.Id);
        }

        var plate = BoogiButtonArt.MakePlate(part.Size.Width, part.Size.Height, palette);
        if (marker != null)
        {
            int top = (part.Size.Height - 2 - marker.Length) / 2;
            for (int y = 0; y < marker.Length; y++)
                for (int x = 0; x < marker[y].Length; x++)
                    if (marker[y][x] == '#') plate.SetPixel(7 + x, top + y, palette.Ink);
        }
        return plate;
    }

    private static void PopulateSheet(Bitmap sheet, Part[] parts, Size cell, Point origin,
        Bitmap avatar, Font font, StringFormat format)
    {
        for (int row = 0; row < parts.Length; row++)
        {
            Part part = parts[row];
            if (part.States.Length == 0 || part.States.Length > 3 ||
                origin.X + part.Size.Width >= cell.Width || origin.Y + part.Size.Height >= cell.Height)
                throw new InvalidDataException("Popup part does not fit its sheet cell: " + part.Id);
            for (int col = 0; col < part.States.Length; col++)
            {
                using (var sprite = part.Id == "portrait" ? (Bitmap)avatar.Clone() : MakePart(part, part.States[col], font, format))
                {
                    if (sprite.Size != part.Size) throw new InvalidDataException("Popup part size differs from its layout.");
                    BoogiButtonArt.Blit(sprite, sheet, col * cell.Width + origin.X, row * cell.Height + origin.Y, 1);
                }
            }
        }
    }

    private static void RequirePaper(Rectangle paper, Rectangle area)
    {
        if (!paper.Contains(area)) throw new InvalidDataException("Popup content exceeds the paper: " + area);
    }

    private static void PaintPanel(Bitmap scene, Bitmap paper, Rectangle paperBounds,
        Bitmap sheet, Part[] parts, Size cell, Point origin, Panel panel, Font font, StringFormat format, int scale,
        RoomPaperDrawings drawings, Bitmap drawingSheet, int frame)
    {
        BoogiButtonArt.Blit(paper, scene, paperBounds.X, paperBounds.Y, 1);
        drawings.Paint(scene, paperBounds, drawingSheet, panel.Id, frame, scale);
        foreach (Rule rule in panel.Rules)
        {
            RequirePaper(paperBounds, rule.Bounds);
            for (int y = rule.Bounds.Top; y < rule.Bounds.Bottom; y++)
                for (int x = rule.Bounds.Left; x < rule.Bounds.Right; x++)
                    scene.SetPixel(x, y, rule.Ink);
        }

        foreach (Placement placement in panel.Parts)
        {
            int row = Array.FindIndex(parts, part => part.Id == placement.Id);
            if (row < 0) throw new InvalidDataException("Missing popup part: " + placement.Id);
            Part part = parts[row];
            int col = Array.IndexOf(part.States, placement.State);
            if (col < 0) throw new InvalidDataException("Missing popup part state: " + placement.State);
            var box = new Rectangle(placement.Position, new Size(part.Size.Width * scale, part.Size.Height * scale));
            RequirePaper(paperBounds, box);
            var source = new Rectangle(new Point(col * cell.Width + origin.X, row * cell.Height + origin.Y), part.Size);
            using (var sprite = sheet.Clone(source, PixelFormat.Format32bppArgb))
                BoogiButtonArt.Blit(sprite, scene, box.X, box.Y, scale);
        }

        foreach (Label label in panel.Labels)
        {
            using (var glyph = BoogiButtonArt.ReadGlyph(label.Text, font, format))
            {
                int x = label.Centered ? label.Anchor.X - glyph.Width / 2 * scale : label.Anchor.X;
                int y = label.Anchor.Y;
                RequirePaper(paperBounds, new Rectangle(x, y, glyph.Width * scale, glyph.Height * scale));
                BoogiButtonArt.DrawGlyph(scene, glyph, x, y, scale, label.Ink);
            }
        }
    }

    public static void Render(string backgroundPath, string paperPath, int[] paperRect, string portraitPath,
        int[] crop, string fontPath, string fontFamily, int fontSize, int scale, string sheetPath,
        int[] cellSize, int[] cellOrigin, Part[] parts, Panel[] panels, RoomPaperDrawings drawings)
    {
        var paperBounds = new Rectangle(paperRect[0], paperRect[1], paperRect[2], paperRect[3]);
        var cell = new Size(cellSize[0], cellSize[1]);
        var origin = new Point(cellOrigin[0], cellOrigin[1]);
        var portraitCrop = new Rectangle(crop[0], crop[1], crop[2], crop[3]);
        using (var background = new Bitmap(backgroundPath))
        using (var paper = new Bitmap(paperPath))
        using (var boogi = new Bitmap(portraitPath))
        using (var avatar = boogi.Clone(portraitCrop, PixelFormat.Format32bppArgb))
        using (var sheet = new Bitmap(cell.Width * 3, cell.Height * parts.Length, PixelFormat.Format32bppArgb))
        using (var fonts = new PrivateFontCollection())
        using (var format = (StringFormat)StringFormat.GenericTypographic.Clone())
        {
            if (paper.Size != paperBounds.Size || scale < 1) throw new InvalidDataException("Unexpected popup paper or scale.");
            fonts.AddFontFile(fontPath);
            if (fonts.Families.Length != 1 || fonts.Families[0].Name != fontFamily)
                throw new InvalidDataException("The room art requires the existing Galmuri font.");
            format.FormatFlags = StringFormatFlags.NoClip | StringFormatFlags.MeasureTrailingSpaces;

            // Trace the two hood edges where the original sprite meets the shoulder.
            for (int x = 0; x < 6; x++) avatar.SetPixel(x, 32, Color.Transparent);
            for (int x = 0; x < 9; x++) avatar.SetPixel(x, 33, Color.Transparent);
            Color outline = avatar.GetPixel(19, 0);
            for (int x = 0; x < avatar.Width; x++)
                avatar.SetPixel(x, 34, x >= 12 && x <= 32 ? outline : Color.Transparent);
            using (var font = new Font(fonts.Families[0], fontSize, FontStyle.Regular, GraphicsUnit.Pixel))
            using (var drawingSheet = drawings.ExportSheet())
            {
                PopulateSheet(sheet, parts, cell, origin, avatar, font, format);
                Size previewSize = drawings.PreviewSize(panels.Length);
                var frames = new byte[drawings.PreviewFrames][];
                for (int f = 0; f < frames.Length; f++)
                {
                    using (var preview = new Bitmap(previewSize.Width, previewSize.Height, PixelFormat.Format32bppArgb))
                    {
                        using (var graphics = Graphics.FromImage(preview))
                        {
                            graphics.Clear(drawings.PreviewBackdrop);
                            graphics.InterpolationMode = InterpolationMode.NearestNeighbor;
                            graphics.PixelOffsetMode = PixelOffsetMode.Half;
                            for (int p = 0; p < panels.Length; p++)
                            {
                                Panel panel = panels[p];
                                using (var scene = (Bitmap)background.Clone())
                                {
                                    PaintPanel(scene, paper, paperBounds, sheet, parts, cell, origin,
                                        panel, font, format, scale, drawings, drawingSheet, f);
                                    if (f == 0) scene.Save(panel.Output, ImageFormat.Png);
                                    graphics.DrawImage(scene, drawings.PreviewSlot(p), drawings.PreviewCrop, GraphicsUnit.Pixel);
                                }
                            }
                        }
                        frames[f] = drawings.IndexPreview(preview);
                    }
                }
                drawings.SavePreview(frames, previewSize);
            }
            sheet.Save(sheetPath, ImageFormat.Png);
        }
        Console.WriteLine("PASS: " + panels.Length + " paper popup designs and " + parts.Length +
            " native part rows using the existing button palette and Galmuri glyphs.");
    }
}
'@
$buttonArt = Get-Content -LiteralPath (Join-Path $buttonFolder 'button-art.cs') -Raw
$drawingSource = Get-Content -LiteralPath (Join-Path $drawingFolder 'paper-drawings.cs') -Raw
$gifSource = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../animation-gif.cs') -Raw
Add-Type -ReferencedAssemblies $roomReferences -TypeDefinition (
    @($roomSource, $buttonArt, $drawingSource, $gifSource) -join [Environment]::NewLine
)

$parts = foreach ($part in $layout.popupParts.rows) {
    [RenderBoogiRooms+Part]::new($part.id, $part.label, $part.tone, [int[]]$part.size, [string[]]$part.states, [int]$part.fontSize)
}

$panels = foreach ($screen in $layout.screens) {
    $placements = foreach ($placement in $screen.parts) {
        [RenderBoogiRooms+Placement]::new($placement.id, $placement.state, [int[]]$placement.position)
    }
    $labels = foreach ($label in $screen.labels) {
        [RenderBoogiRooms+Label]::new($label.text, [int[]]$label.at, ($label.align -eq 'center'),
            [Convert]::ToInt32($label.ink.TrimStart('#'), 16))
    }
    $rules = foreach ($rule in $screen.rules) {
        [RenderBoogiRooms+Rule]::new([int[]]$rule.rect, [Convert]::ToInt32($rule.ink.TrimStart('#'), 16))
    }
    [RenderBoogiRooms+Panel]::new(
        $screen.id, (Join-Path $PSScriptRoot $screen.output), [RenderBoogiRooms+Rule[]]$rules,
        [RenderBoogiRooms+Placement[]]$placements, [RenderBoogiRooms+Label[]]$labels
    )
}

$drawingRows = foreach ($drawing in $drawingAtlas.rows) {
    if ($drawing.screen -notin $layout.screens.id) { throw "Unknown drawing screen $($drawing.screen)." }
    [RoomPaperDrawings+Drawing]::new(
        $drawing.screen, (Join-Path $drawingFolder $drawing.source), [int[]]$drawing.position, $drawing.phase,
        [Convert]::ToInt32($drawing.palette.'#'.TrimStart('#'), 16),
        [Convert]::ToInt32($drawing.palette.'+'.TrimStart('#'), 16)
    )
}
$paperDrawings = [RoomPaperDrawings]::new(
    (Join-Path $drawingFolder $drawingAtlas.sheet), (Join-Path $drawingFolder $drawingAtlas.preview),
    [int[]]$drawingAtlas.frameSize, $drawingAtlas.frameCount, [int[]]$drawingAtlas.sequence,
    $drawingAtlas.frameDurationMs, [int[]]$drawingAtlas.previewCrop, [RoomPaperDrawings+Drawing[]]$drawingRows
)

[RenderBoogiRooms]::Render(
    (Join-Path $PSScriptRoot $layout.reference), $paperPath, [int[]]$paperLayout.paperPatch.rect,
    (Join-Path $PSScriptRoot $layout.avatar.file), [int[]]$layout.avatar.crop,
    (Join-Path $buttonFolder $buttons.font.file), $buttons.font.family, $buttons.font.sizePx, $layout.scale,
    (Join-Path $PSScriptRoot $layout.popupParts.file), [int[]]$layout.popupParts.cell, [int[]]$layout.popupParts.origin,
    [RenderBoogiRooms+Part[]]$parts, [RenderBoogiRooms+Panel[]]$panels, $paperDrawings
)
