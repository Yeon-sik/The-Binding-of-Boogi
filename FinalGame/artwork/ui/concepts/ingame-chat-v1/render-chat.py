"""Render the in-game chat concept from native HUD art and the project's pixel font."""

import argparse
import json
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parent
LAYOUT = json.loads((ROOT / "layout.json").read_text(encoding="utf-8"))
FONT = ImageFont.truetype(str(ROOT / LAYOUT["font"]), LAYOUT["fontPixels"])
COLORS = {
    "ink": (16, 14, 23, 255), "edge": (103, 84, 91, 255),
    "lightEdge": (139, 116, 109, 255), "paper": (47, 36, 46, 247),
    "text": (233, 220, 199, 255), "muted": (162, 143, 139, 255),
    "self": (153, 201, 183, 255), "partner": (222, 177, 127, 255),
    "system": (183, 158, 148, 255), "tab": (170, 139, 111, 255),
    "tabInk": (51, 35, 40, 255), "focus": (191, 154, 112, 255),
}


def text(image, position, value, color="text"):
    mask = Image.new("1", image.size)
    ImageDraw.Draw(mask).text((position[0], position[1] + 11), value,
                             font=FONT, fill=1, anchor="ls")
    image.paste(COLORS.get(color, color), (0, 0), mask)


def speech_icon(active=True):
    image = Image.new("RGBA", (16, 16))
    pen = ImageDraw.Draw(image)
    pen.polygon(((1, 2), (13, 2), (15, 4), (15, 11), (8, 11), (4, 15),
                 (4, 11), (1, 11)), fill=COLORS["tabInk"])
    pen.polygon(((3, 4), (12, 4), (13, 5), (13, 9), (7, 9), (6, 11),
                 (6, 9), (3, 9)), fill=COLORS["tab"] if active else COLORS["muted"])
    for x in (5, 8, 11):
        pen.rectangle((x, 6, x, 7), fill=COLORS["tabInk"])
    return image


def panel(size, passive=False):
    w, h = size
    image = Image.new("RGBA", size)
    pen = ImageDraw.Draw(image)
    if passive:
        pen.polygon(((0, 4), (4, 0), (w - 7, 0), (w - 1, 5), (w - 1, h - 4),
                     (w - 5, h - 1), (4, h - 1), (0, h - 5)), fill=(16, 14, 23, 185))
        pen.line((5, 1, w - 8, 1), fill=(123, 99, 97, 165))
        pen.line((1, 5, 1, h - 7), fill=(123, 99, 97, 165))
        return image
    outline = ((0, 8), (8, 0), (w - 14, 0), (w - 14, 4), (w - 6, 4),
               (w - 6, 10), (w - 1, 10), (w - 1, h - 5),
               (w - 5, h - 1), (4, h - 1), (4, h - 5), (0, h - 5))
    pen.polygon(outline, fill=COLORS["ink"])
    inner = ((2, 9), (9, 2), (w - 16, 2), (w - 16, 6), (w - 8, 6),
             (w - 8, 12), (w - 3, 12), (w - 3, h - 6),
             (w - 6, h - 3), (6, h - 3), (6, h - 7), (2, h - 7))
    pen.polygon(inner, fill=COLORS["paper"], outline=COLORS["edge"])
    pen.line((10, 3, w - 18, 3), fill=COLORS["lightEdge"])
    pen.line((3, 10, 3, h - 9), fill=COLORS["lightEdge"])
    pen.line((9, h - 5, w - 9, h - 5), fill=(32, 24, 35, 255))
    pen.line((w - 17, 3, w - 17, 11, w - 8, 11), fill=(78, 58, 65, 255))
    rng = random.Random(36)
    for _ in range(85):
        x, y = rng.randrange(10, w - 13), rng.randrange(28, h - 8)
        pen.line((x, y, x + rng.randrange(1, 4), y), fill=(87, 65, 73, 85))
    # Header decoration and controls are separate sprites.
    pen.line((14, 27, w - 15, 27), fill=(82, 60, 67, 255))
    pen.line((14, 28, w - 15, 28), fill=(26, 20, 30, 255))
    return image


def input_bar(focused):
    image = Image.new("RGBA", (300, 24))
    pen = ImageDraw.Draw(image)
    pen.polygon(((0, 3), (3, 0), (296, 0), (299, 3), (299, 20), (296, 23),
                 (3, 23), (0, 20)), fill=COLORS["ink"])
    pen.rectangle((2, 2, 297, 21), fill=(25, 21, 30, 255),
                  outline=COLORS["focus"] if focused else (93, 73, 83, 255))
    pen.line((4, 20, 295, 20), fill=(56, 42, 51, 255))
    pen.rectangle((6, 5, 26, 18), fill=(73, 56, 61, 255))
    return image


def toggle(unread=False):
    image = Image.new("RGBA", (98, 20))
    pen = ImageDraw.Draw(image)
    pen.polygon(((0, 4), (4, 0), (92, 0), (97, 5), (97, 18), (3, 18), (0, 15)),
                fill=(47, 35, 44, 235), outline=COLORS["edge"])
    pen.rectangle((5, 3, 40, 15), fill=(154, 128, 108, 255))
    if unread:
        pen.rectangle((88, 2, 93, 7), fill=(172, 81, 84, 255), outline=(236, 172, 138, 255))
    return image


def message(image, origin, row, sender, body, color):
    x, y = origin[0] + 14, origin[1] + row
    text(image, (x, y), sender, color)
    text(image, (origin[0] + 51, y), body, "system" if color == "system" else "text")


def decorate_open(image, origin, parts, motion_frame=0):
    x, y = origin
    image.alpha_composite(parts["header-label"], (x + 13, y + 5))
    image.alpha_composite(parts["chat-drawing-" + str(motion_frame)], (x + 18, y + 6))
    image.alpha_composite(parts["collapse-idle"], (x + 297, y + 8))
    text(image, (x + 38, y + 9), "팀 대화", "tabInk")
    text(image, (x + 262, y + 10), "2인", "muted")
    for row, item in zip(LAYOUT["open"]["messageRows"], LAYOUT["messages"], strict=True):
        message(image, origin, row, item["sender"], item["text"], item["color"])
    ix, iy, _, _ = LAYOUT["open"]["input"]
    image.alpha_composite(parts["input-focused"], (x + ix, y + iy))
    image.alpha_composite(parts["send-idle"], (x + ix + 274, y + iy + 4))
    text(image, (x + ix + 11, y + iy + 6), "팀", "text")
    text(image, (x + ix + 35, y + iy + 6), LAYOUT["inputText"], "text")
    cursor_x = x + ix + 36 + round(FONT.getlength(LAYOUT["inputText"]))
    image.alpha_composite(parts["cursor-" + str(motion_frame)], (cursor_x, y + iy + 6))
    text(image, (x + 14, y + 140), "Enter 전송   Esc 닫기", "muted")


def export(rebuild_source=False):
    from chat_parts import make_components, load_parts, export_sheet, asset_preview

    base = Image.open(ROOT / LAYOUT["source"]).convert("RGBA")
    assert base.size == tuple(LAYOUT["canvas"])
    parts = load_parts(lambda: make_components(panel, input_bar, toggle, speech_icon, COLORS), rebuild_source)
    export_sheet(parts, LAYOUT)
    opened, passive = parts["panel-open"], parts["panel-passive"]
    open_scene = base.copy()
    open_scene.alpha_composite(opened, tuple(LAYOUT["open"]["position"]))
    decorate_open(open_scene, LAYOUT["open"]["position"], parts)
    passive_scene = base.copy()
    passive_scene.alpha_composite(passive, tuple(LAYOUT["passive"]["position"]))
    tx, ty = LAYOUT["passive"]["togglePosition"]
    passive_scene.alpha_composite(parts["toggle-idle"], (tx, ty))
    text(passive_scene, (tx + 8, ty + 4), "Enter", "tabInk")
    text(passive_scene, (tx + 48, ty + 4), "대화", "text")
    for row, item in zip(LAYOUT["passive"]["messageRows"], LAYOUT["messages"][-2:], strict=True):
        message(passive_scene, LAYOUT["passive"]["position"], row,
                item["sender"], item["text"], item["color"])
    for name, scene in (("chat-open", open_scene), ("chat-passive", passive_scene)):
        scene.resize((1920, 1080), Image.Resampling.NEAREST).save(ROOT / (name + "-1920.png"), optimize=True)
    x, y = LAYOUT["open"]["position"]
    w, h = LAYOUT["open"]["size"]
    open_scene.crop((x - 3, y - 3, x + w + 3, y + h + 3)).resize(((w + 6) * 4, (h + 6) * 4),
                                                               Image.Resampling.NEAREST).save(ROOT / "chat-detail-4x.png", optimize=True)
    asset_preview(parts, text, decorate_open)
    print(f"Exported {len(parts)} native chat components, button states and three-frame UI animations.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--rebuild-source", action="store_true",
                        help="Replace editable native grids from the geometry authoring functions.")
    export(parser.parse_args().rebuild_source)
