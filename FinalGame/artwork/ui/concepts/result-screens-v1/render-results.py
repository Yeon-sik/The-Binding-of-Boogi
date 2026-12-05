"""Render editable death and final-clear pixel assets and their approved previews."""

import argparse
import json
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parent
LAYOUT = json.loads((ROOT / "layout.json").read_text(encoding="utf-8"))
FONT = ImageFont.truetype(str(ROOT / LAYOUT["font"]), 11)
THEMES = {
    "death": {
        "ink": (17, 14, 22, 255), "paper": (48, 36, 45, 255),
        "edge": (107, 80, 86, 255), "light": (137, 107, 102, 255),
        "text": (231, 213, 190, 255), "muted": (167, 139, 132, 255),
        "accent": (197, 99, 100, 255), "line": (93, 65, 76, 255),
        "grain": (62, 44, 53, 255), "shade": (16, 12, 21, 195),
        "selected": (181, 143, 112, 255), "selectedEdge": (224, 185, 144, 255),
        "selectedText": (46, 31, 38, 255), "secondary": (43, 31, 42, 255),
    },
    "clear": {
        "ink": (58, 40, 43, 255), "paper": (193, 163, 126, 255),
        "edge": (118, 86, 74, 255), "light": (222, 192, 151, 255),
        "text": (57, 39, 42, 255), "muted": (110, 80, 72, 255),
        "accent": (67, 92, 70, 255), "line": (155, 122, 96, 255),
        "grain": (180, 147, 116, 255), "shade": (24, 22, 27, 165),
        "selected": (65, 85, 66, 255), "selectedEdge": (133, 158, 117, 255),
        "selectedText": (244, 224, 187, 255), "secondary": (181, 149, 114, 255),
    },
}


def text(image, position, value, color, scale=1, align="left"):
    width = round(FONT.getlength(value)) + 2
    mask = Image.new("1", (width, 14))
    ImageDraw.Draw(mask).text((0, 11), value, font=FONT, anchor="ls", fill=1)
    if scale != 1:
        mask = mask.resize((width * scale, 14 * scale), Image.Resampling.NEAREST)
    x, y = position
    if align == "center":
        x -= width * scale // 2
    elif align == "right":
        x -= width * scale
    image.paste(color, (round(x), round(y)), mask)


def paper(theme):
    w, h = LAYOUT["panel"]["size"]
    image = Image.new("RGBA", (w, h))
    pen = ImageDraw.Draw(image)
    outer = ((0, 8), (8, 0), (w - 18, 0), (w - 18, 5), (w - 9, 5),
             (w - 9, 12), (w - 1, 12), (w - 1, h - 17), (w - 6, h - 17),
             (w - 6, h - 5), (w - 15, h - 5), (w - 15, h - 1),
             (10, h - 1), (10, h - 5), (0, h - 5))
    pen.polygon(outer, fill=theme["ink"])
    inner = ((3, 10), (10, 3), (w - 21, 3), (w - 21, 8), (w - 12, 8),
             (w - 12, 15), (w - 4, 15), (w - 4, h - 20), (w - 9, h - 20),
             (w - 9, h - 8), (w - 18, h - 8), (w - 18, h - 4),
             (13, h - 4), (13, h - 8), (3, h - 8))
    pen.polygon(inner, fill=theme["paper"], outline=theme["edge"])
    pen.line((12, 4, w - 23, 4), fill=theme["light"])
    pen.line((4, 12, 4, h - 12), fill=theme["light"])
    pen.line((w - 22, 4, w - 22, 16, w - 12, 16), fill=theme["edge"])
    rng = random.Random(20261125)
    for _ in range(420):
        x, y = rng.randrange(14, w - 20), rng.randrange(46, h - 15)
        pen.line((x, y, x + rng.randrange(1, 5), y), fill=theme["grain"])
    for x, y in ((18, 12), (w - 31, 12)):
        pen.rectangle((x, y, x + 5, y + 6), fill=theme["ink"])
        pen.rectangle((x + 1, y + 1, x + 4, y + 4), fill=(130, 67, 66, 255))
        pen.line((x + 1, y + 1, x + 3, y + 1), fill=(178, 115, 97, 255))
    return image


def stamp(image, state, theme):
    pen = ImageDraw.Draw(image)
    ink = theme["accent"]
    pen.ellipse((321, 147, 359, 185), outline=ink, width=2)
    pen.ellipse((324, 150, 356, 182), outline=ink, width=1)
    if state == "death":
        pen.line((332, 157, 348, 175), fill=ink, width=3)
        pen.line((348, 157, 332, 175), fill=ink, width=3)
    else:
        pen.line((329, 165, 337, 173, 351, 157), fill=ink, width=3)
    text(image, (340, 198), LAYOUT["states"][state]["stamp"], ink, align="center")


def button(theme, label, focused, pressed=False):
    w, h = 174, 32
    image = Image.new("RGBA", (w, h))
    pen = ImageDraw.Draw(image)
    pen.polygon(((0, 5), (5, 0), (w - 7, 0), (w - 1, 6),
                 (w - 1, h - 5), (w - 6, h - 1), (4, h - 1), (0, h - 6)), fill=theme["ink"])
    fill = theme["selected"] if focused else theme["secondary"]
    edge = theme["selectedEdge"] if focused else theme["edge"]
    if pressed:
        fill = tuple(max(0, channel - 14) for channel in fill[:3]) + (255,)
    pen.polygon(((2, 6), (6, 2), (w - 8, 2), (w - 3, 7),
                 (w - 3, h - 6), (w - 7, h - 3), (6, h - 3), (2, h - 7)),
                fill=fill, outline=edge)
    pen.line((8, 3, w - 10, 3), fill=theme["ink"] if pressed else edge)
    fg = theme["selectedText"] if focused else theme["text"]
    shift = 1 if pressed else 0
    if focused:
        pen.polygon(((12, 10 + shift), (18, 15 + shift), (12, 20 + shift)), fill=fg)
    text(image, (w // 2 + (3 if focused else 0), 10 + shift), label, fg, align="center")
    return image


def export(rebuild_source=False):
    from result_parts import make_parts, load_parts, compose_card, export_atlas, asset_preview

    parts, metadata = load_parts(lambda: make_parts(LAYOUT, THEMES, paper, button, stamp, text), rebuild_source)
    export_atlas(parts, metadata, LAYOUT)
    background = Image.open(ROOT / LAYOUT["background"]).convert("RGBA")
    assert background.size == tuple(LAYOUT["canvas"])
    scenes = {}
    for state in ("death", "clear"):
        scene = background.copy()
        scene.alpha_composite(Image.new("RGBA", scene.size, THEMES[state]["shade"]))
        x, y = LAYOUT["panel"]["position"]
        w, h = LAYOUT["panel"]["size"]
        shadow = Image.new("RGBA", scene.size)
        pen = ImageDraw.Draw(shadow)
        pen.polygon(((x + 12, y + 12), (x + w + 8, y + 12), (x + w + 8, y + h + 8),
                     (x + 12, y + h + 8)), fill=(7, 6, 12, 150))
        scene.alpha_composite(shadow)
        scene.alpha_composite(compose_card(state, parts, metadata, LAYOUT, text), (x, y))
        scene.resize((1920, 1080), Image.Resampling.NEAREST).save(ROOT / (state + "-1920.png"), optimize=True)
        scenes[state] = scene
    comparison = Image.new("RGBA", (920, 484), (27, 23, 32, 255))
    for index, (state, label) in enumerate((("death", "사망 화면"), ("clear", "최종 클리어 화면"))):
        x = index * 460 + 5
        text(comparison, (x + 225, 12), label, (227, 207, 185, 255), align="center")
        comparison.alpha_composite(scenes[state].crop((255, 43, 705, 483)), (x, 32))
    comparison.resize((1840, 968), Image.Resampling.NEAREST).save(ROOT / "result-comparison.png", optimize=True)
    asset_preview(parts, metadata, LAYOUT, text)
    print(f"Exported {len(parts)} transparent pixel parts, button states, atlas and 1920x1080 previews.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--rebuild-source", action="store_true", help="Replace the editable source grids from authoring geometry.")
    export(parser.parse_args().rebuild_source)
