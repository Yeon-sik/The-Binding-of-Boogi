"""Export native room doors and matching dungeon map parts; no game logic."""

import argparse
import json
import math
import random
import string
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parent
ASSETS = ROOT.parents[2]
MAP = ASSETS / "ui/concepts/dungeon-map-v1"
FONT = ImageFont.truetype(str(ASSETS / "fonts/galmuri/Galmuri11-Bold.ttf"), 11)
INK = (25, 23, 30, 255)
TEXT = (231, 213, 190, 255)
MUTED = (170, 143, 132, 255)
TYPES = ("entrance", "gold", "shop", "boss")
LABELS = {"entrance": "일반 입구", "gold": "황금방", "shop": "상점방", "boss": "보스방"}
STATES = ("closed", "opening", "open")
DIRECTIONS = ("north", "east", "south", "west")
GLYPHS = {
    "entrance": ("....####.", "....#..#.", "..#.#..#.", "###.#..#.", "..###..#.", "..#.#..#.", "....#..#.", "....####."),
    "gold": ("#...#...#", "##.###.##", ".#######.", ".#######.", "..#####..", "..#####..", ".#######.", ".#.....#."),
    "shop": ("..#####..", "...###...", "..#####..", ".#######.", ".##...##.", ".###.###.", "..#####..", "...###..."),
    "boss": ("..#####..", ".#######.", "###.#.###", "##..#..##", ".#######.", "..#.#.#..", "..#####..", "...#.#..."),
    "normal": (".........", ".........", "...###...", "...###...", "...###...", ".........", ".........", "........."),
    "unknown": ("...###...", "..#...#..", "......#..", ".....#...", "....#....", ".........", "....#....", "........."),
    "check": (".........", ".......#.", "......##.", ".#...##..", ".##.##...", "..###....", "...#.....", "........."),
}
MARK_COLORS = {"entrance": (193, 205, 182, 255), "gold": (223, 181, 92, 255),
               "shop": (190, 165, 203, 255), "boss": (225, 172, 143, 255),
               "normal": (181, 160, 144, 255), "unknown": (181, 160, 144, 255), "check": (156, 185, 143, 255)}
THEMES = {
    "entrance": {"stone": (89, 77, 83, 255), "light": (125, 112, 112, 255), "mid": (109, 97, 100, 255),
                 "shade": (59, 48, 57, 255), "wood": (69, 48, 48, 255), "woodLight": (100, 70, 61, 255),
                 "woodDark": (44, 32, 38, 255), "metal": (143, 136, 127, 255), "accent": (155, 174, 148, 255)},
    "gold": {"stone": (135, 98, 53, 255), "light": (218, 180, 104, 255), "mid": (176, 134, 69, 255),
             "shade": (83, 62, 44, 255), "wood": (43, 59, 57, 255), "woodLight": (62, 83, 73, 255),
             "woodDark": (26, 35, 37, 255), "metal": (220, 182, 99, 255), "accent": (241, 210, 136, 255)},
    "shop": {"stone": (113, 83, 69, 255), "light": (158, 123, 93, 255), "mid": (138, 103, 81, 255),
             "shade": (69, 49, 48, 255), "wood": (81, 61, 47, 255), "woodLight": (118, 87, 59, 255),
             "woodDark": (51, 39, 36, 255), "metal": (176, 147, 96, 255), "accent": (189, 160, 200, 255)},
    "boss": {"stone": (61, 52, 62, 255), "light": (113, 94, 99, 255), "mid": (82, 69, 81, 255),
             "shade": (39, 32, 43, 255), "wood": (51, 35, 44, 255), "woodLight": (94, 68, 76, 255),
             "woodDark": (31, 24, 34, 255), "metal": (140, 112, 116, 255), "accent": (181, 73, 80, 255)},
}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def text(image, pos, value, color=TEXT, scale=1, align="left"):
    width = round(FONT.getlength(value)) + 2
    mask = Image.new("1", (width, 14))
    ImageDraw.Draw(mask).text((0, 11), value, font=FONT, anchor="ls", fill=1)
    if scale != 1:
        mask = mask.resize((width * scale, 14 * scale), Image.Resampling.NEAREST)
    x, y = pos
    x -= width * scale // 2 if align == "center" else width * scale if align == "right" else 0
    image.paste(color, (int(x), int(y)), mask)


def marker(kind):
    image = Image.new("RGBA", (9, 8))
    rows = GLYPHS[kind]
    assert len(rows) == 8 and all(len(row) == 9 for row in rows)
    image.putdata([MARK_COLORS[kind] if c == "#" else (0, 0, 0, 0) for row in rows for c in row])
    return image


def clipped(image, layer, mask):
    image.paste(layer, (0, 0), mask)


def door(kind, state):
    theme = THEMES[kind]
    image = Image.new("RGBA", (96, 96))
    pen = ImageDraw.Draw(image)
    # Floor-facing threshold stays fixed in all three opening poses.
    pen.polygon(((9, 79), (86, 79), (93, 91), (2, 91)), fill=INK)
    pen.polygon(((11, 80), (84, 80), (89, 87), (6, 87)), fill=theme["shade"])
    pen.line((10, 83, 85, 83), fill=theme["mid"], width=2)
    pen.line((7, 88, 88, 88), fill=theme["stone"], width=2)
    pen.line((15, 84, 78, 84), fill=theme["light"])
    for x in (18, 36, 57, 76):
        pen.line((x, 85, x - 1, 87), fill=INK)
    outer = ((4, 84), (4, 31), (6, 23), (12, 16), (21, 10), (32, 6),
             (63, 6), (74, 10), (83, 16), (89, 23), (91, 31), (91, 84))
    inner = ((12, 82), (12, 33), (14, 28), (20, 23), (30, 19), (39, 17),
             (56, 17), (65, 19), (75, 23), (81, 28), (83, 33), (83, 82))
    aperture = Image.new("L", image.size)
    ImageDraw.Draw(aperture).polygon(inner, fill=255)
    frame_mask = Image.new("L", image.size)
    fm = ImageDraw.Draw(frame_mask)
    fm.polygon(outer, fill=255)
    fm.polygon(inner, fill=0)
    masonry = Image.new("RGBA", image.size, theme["stone"])
    mason = ImageDraw.Draw(masonry)
    rng = random.Random(446)
    for row, y in enumerate(range(5, 85, 13)):
        offset = -9 if row % 2 else 3
        for x in range(offset, 96, 23):
            color = (theme["stone"], theme["mid"], theme["stone"], theme["shade"])[rng.randrange(4)]
            mason.rectangle((x + 1, y + 1, x + 21, y + 11), fill=color)
            mason.line((x + 2, y + 2, x + 20, y + 2), fill=theme["light"])
            mason.line((x, y, x + 22, y), fill=INK, width=2)
            mason.line((x, y, x, y + 12), fill=INK, width=2)
    clipped(image, masonry, frame_mask)
    pen.line(outer + (outer[0],), fill=INK, width=2)
    pen.line(inner + (inner[0],), fill=INK, width=2)
    pen.line((7, 32, 7, 78), fill=theme["light"])
    pen.line((88, 32, 88, 78), fill=theme["shade"], width=2)
    pen.line((23, 11, 33, 8, 62, 8, 72, 11), fill=theme["light"])
    for x, y in ((8, 43), (86, 70), (22, 16), (72, 15)):
        pen.line((x, y, x + 2, y + 2, x + 1, y + 5), fill=theme["shade"])
    # Opaque darkness is the passage, not stray transparent holes through the wall.
    passage = Image.new("RGBA", image.size, (16, 15, 23, 255))
    inside = ImageDraw.Draw(passage)
    inside.polygon(inner, outline=(31, 25, 35, 255), width=3)
    inside.line((18, 78, 77, 78), fill=theme["woodDark"], width=2)
    inside.line((22, 80, 73, 80), fill=theme["shade"])
    if kind == "boss":
        inside.line((14, 77, 14, 33, 21, 25, 31, 21, 64, 21, 74, 25, 81, 33, 81, 77),
                    fill=(83, 35, 47, 255), width=2)
        bottom = (82, 51, 24)[state]
        for x in range(18, 82, 10):
            inside.rectangle((x, 16, x + 3, bottom), fill=theme["metal"])
            inside.line((x + 3, 17, x + 3, bottom), fill=theme["shade"])
        for y in (35, 55, 75):
            if y <= bottom:
                inside.rectangle((12, y, 83, y + 4), fill=theme["woodLight"])
                inside.line((13, y, 82, y), fill=theme["metal"])
        if state == 0:
            inside.rectangle((43, 50, 52, 62), fill=INK)
            inside.rectangle((45, 51, 50, 60), fill=theme["accent"])
            inside.rectangle((47, 54, 48, 57), fill=INK)
    else:
        end = (47, 32, 17)[state]
        for mirror in (False, True):
            leaf = Image.new("RGBA", image.size)
            lp = ImageDraw.Draw(leaf)
            lp.polygon(((12, 15), (end, 22 if state else 15), (max(14, end - state * 2), 82), (12, 82)), fill=theme["wood"])
            lp.line((end - 1, 24 if state else 18, max(14, end - state * 2) - 1, 81), fill=INK, width=2)
            for x in range(14, end, 8):
                lp.line((x, 18, x, 81), fill=theme["woodDark"], width=2)
                lp.line((x + 2, 24, x + 2, 78), fill=theme["woodLight"])
            for y in (40, 66):
                lp.rectangle((12, y, min(end - 2, 33), y + 3), fill=theme["woodDark"])
                lp.line((13, y, min(end - 2, 32), y), fill=theme["metal"])
                for x in range(15, end - 2, 12):
                    lp.rectangle((x, y + 1, x + 1, y + 2), fill=theme["metal"])
            if state == 0:
                lp.rectangle((39, 50, 43, 57), outline=theme["metal"], width=1)
                lp.point((41, 49), fill=theme["metal"])
            # Only copy the leaf itself; transparent pixels keep the tunnel dark.
            if mirror:
                leaf = leaf.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
            passage.alpha_composite(leaf)
    clipped(image, passage, aperture)
    # Fixed architectural badges are shared with map symbols.
    pen.rectangle((35, 5, 60, 26), fill=INK)
    pen.rectangle((37, 7, 58, 24), fill=theme["shade"])
    pen.line((38, 7, 57, 7), fill=theme["mid"])
    badge = marker(kind).resize((18, 16), Image.Resampling.NEAREST)
    image.alpha_composite(badge, (39, 8))
    if kind == "gold":
        pen.polygon(((27, 12), (24, 3), (30, 7), (35, 3), (39, 9), (48, 2),
                     (56, 9), (61, 3), (66, 7), (71, 3), (68, 13)), fill=INK)
        pen.polygon(((30, 10), (28, 7), (35, 6), (40, 12), (48, 5), (55, 12),
                     (61, 6), (67, 7), (65, 10)), fill=theme["metal"])
        pen.line((30, 13, 65, 13), fill=theme["light"], width=2)
        for x in (9, 86):
            pen.rectangle((x, 40, x + 1, 75), fill=theme["metal"])
    elif kind == "shop":
        awning = Image.new("RGBA", image.size)
        ap = ImageDraw.Draw(awning)
        outline = ((8, 25), (87, 25), (91, 36), (87, 41), (82, 41), (78, 37),
                   (74, 41), (67, 41), (63, 37), (59, 41), (52, 41), (48, 37),
                   (44, 41), (37, 41), (33, 37), (29, 41), (22, 41), (18, 37), (14, 41), (8, 40), (4, 36))
        ap.polygon(outline, fill=(108, 55, 62, 255))
        awning_mask = awning.getchannel("A")
        stripes = Image.new("RGBA", image.size, (108, 55, 62, 255))
        sp = ImageDraw.Draw(stripes)
        for i, x in enumerate(range(5, 92, 14)):
            color = (160, 130, 102, 255) if i % 2 else (132, 67, 69, 255)
            sp.polygon(((x + 3, 26), (x + 12, 26), (x + 14, 41), (x, 41)), fill=color)
            sp.line((x + 4, 27, x + 11, 27), fill=(189, 156, 117, 255) if i % 2 else (164, 91, 85, 255))
        clipped(awning, stripes, awning_mask)
        ap.line(outline + (outline[0],), fill=INK, width=2)
        image.alpha_composite(awning)
    elif kind == "boss":
        for points in (((23, 12), (18, 3), (15, 5), (18, 20)), ((72, 12), (77, 3), (80, 5), (77, 20))):
            pen.polygon(points, fill=theme["metal"], outline=INK)
        for x in (7, 85):
            pen.rectangle((x, 39, x + 3, 69), fill=(102, 45, 57, 255))
            pen.line((x + 1, 41, x + 1, 63), fill=theme["accent"])
        pen.line((28, 87, 68, 87), fill=(93, 40, 50, 255), width=2)
    return image


def paper(size):
    w, h = size
    image = Image.new("RGBA", size)
    p = ImageDraw.Draw(image)
    p.polygon(((0, 7), (7, 0), (w - 13, 0), (w - 13, 5), (w - 5, 5), (w - 5, 10),
               (w - 1, 10), (w - 1, h - 9), (w - 8, h - 1), (8, h - 1), (8, h - 4), (0, h - 4)), fill=INK)
    p.polygon(((3, 9), (9, 3), (w - 16, 3), (w - 16, 8), (w - 8, 8), (w - 8, 13),
               (w - 4, 13), (w - 4, h - 12), (w - 11, h - 4), (11, h - 4), (11, h - 7), (3, h - 7)),
              fill=(75, 56, 57, 255), outline=(116, 90, 82, 255))
    p.line((10, 4, w - 18, 4), fill=(154, 128, 109, 255))
    p.line((4, 11, 4, h - 12), fill=(154, 128, 109, 255))
    rng = random.Random(2611)
    for _ in range(w * h // 115):
        x, y = rng.randrange(13, w - 16), rng.randrange(15, h - 12)
        p.line((x, y, x + rng.randrange(1, 4), y), fill=(87, 64, 65, 255))
    p.line((12, 32, w - 13, 32), fill=(116, 90, 82, 255))
    return image


def room_cell(state, phase=0):
    image = Image.new("RGBA", (20, 16))
    p = ImageDraw.Draw(image)
    colors = {
        "unvisited": ((72, 61, 67, 255), (110, 91, 91, 255)),
        "visited": ((109, 85, 74, 255), (178, 144, 110, 255)),
        "cleared": ((74, 82, 66, 255), (137, 151, 108, 255)),
        "current": ((72, 103, 88, 255), ((148, 186, 153, 255), (194, 216, 176, 255), (164, 199, 158, 255))[phase]),
    }
    fill, edge = colors[state]
    p.polygon(((1, 0), (18, 0), (19, 1), (19, 14), (18, 15), (1, 15), (0, 14), (0, 1)), fill=INK)
    p.rectangle((1, 1, 18, 14), fill=edge)
    p.rectangle((2, 2, 17, 13), fill=fill)
    p.line((3, 3, 16, 3), fill=(57, 46, 53, 255))
    if state == "current":
        p.rectangle((2, 2, 17, 13), outline=edge)
    if state == "cleared":
        p.line((13, 11, 15, 13, 18, 10), fill=(188, 199, 147, 255))
    return image


def make_map_parts():
    hud = Image.open(ASSETS / "ui/concepts/game-hud-v1/hud-sheet.png").convert("RGBA")
    atlas = json.loads((ASSETS / "ui/concepts/game-hud-v1/atlas.json").read_text(encoding="utf-8"))
    x, y, w, h = atlas["frames"]["minimap-paper"]
    parts = {"paper-compact": hud.crop((x, y, x + w, y + h)), "paper-expanded": paper((320, 272))}
    parts.update({"room-" + s: room_cell(s) for s in ("unvisited", "visited", "cleared")})
    parts.update({"room-current-" + str(i): room_cell("current", i) for i in range(3)})
    for orientation, size in (("horizontal", (7, 3)), ("vertical", (3, 7))):
        image = Image.new("RGBA", size, INK)
        p = ImageDraw.Draw(image)
        p.line((0, 1, 6, 1) if orientation == "horizontal" else (1, 0, 1, 6), fill=(151, 124, 103, 255))
        parts["link-" + orientation] = image
    parts.update({"marker-" + kind: marker(kind) for kind in GLYPHS})
    return parts


def native_sources(path, factory, rebuild):
    if rebuild or not path.is_file():
        parts = factory()
        colors = sorted({pixel for im in parts.values() for pixel in im.getdata() if pixel[3]})
        symbols = string.digits + string.ascii_letters + "!#$%&()*+,-/:;<=>?@[]^_{|}~"
        assert len(colors) <= len(symbols), len(colors)
        palette = {".": [0, 0, 0, 0], **{key: list(color) for key, color in zip(symbols, colors)}}
        encode = {tuple(value): key for key, value in palette.items()}
        source = {}
        for name, im in parts.items():
            pixels = list(im.getdata())
            rows = ["".join(encode[c] if c[3] else "." for c in pixels[y * im.width:(y + 1) * im.width]) for y in range(im.height)]
            source[name] = {"size": list(im.size), "rows": rows}
        write_json(path, {"schemaVersion": 1, "format": "one-character-per-pixel", "palette": palette, "parts": source})
    document = json.loads(path.read_text(encoding="utf-8"))
    palette = {key: tuple(value) for key, value in document["palette"].items()}
    parts = {}
    for name, data in document["parts"].items():
        w, h = data["size"]
        assert len(data["rows"]) == h and all(len(row) == w for row in data["rows"]), name
        image = Image.new("RGBA", (w, h))
        image.putdata([palette[c] for row in data["rows"] for c in row])
        parts[name] = image
    return parts


def rotate(image, direction):
    return image.copy() if direction == "north" else image.transpose({
        "east": Image.Transpose.ROTATE_270, "south": Image.Transpose.ROTATE_180,
        "west": Image.Transpose.ROTATE_90,
    }[direction])


def pack(parts, directory, width, filename):
    frames, x, y, row_height = {}, 2, 2, 0
    for name in sorted(parts, key=lambda n: (-parts[n].height, -parts[n].width, n)):
        im = parts[name]
        if x + im.width + 2 > width:
            x, y, row_height = 2, y + row_height + 4, 0
        frames[name] = [x, y, im.width, im.height]
        x += im.width + 4
        row_height = max(row_height, im.height)
    height = math.ceil((y + row_height + 2) / 16) * 16
    sheet = Image.new("RGBA", (width, height))
    (directory / "parts").mkdir(parents=True, exist_ok=True)
    for name, im in parts.items():
        sheet.paste(im, tuple(frames[name][:2]))
        im.save(directory / ("parts/" + name + ".png"), optimize=True)
    sheet.save(directory / filename, optimize=True)
    return {"sheet": filename, "sheetSize": list(sheet.size), "frameFormat": ["x", "y", "width", "height"],
            "frames": frames, "files": {name: "parts/" + name + ".png" for name in parts}}


SAMPLE = (
    {"id": "START", "kind": "entrance", "x": 0, "y": 2, "state": "cleared", "parent": None},
    {"id": "FIGHT_1", "kind": "normal", "x": 1, "y": 2, "state": "cleared", "parent": "START"},
    {"id": "FIGHT_2", "kind": "normal", "x": 2, "y": 2, "state": "current", "parent": "FIGHT_1"},
    {"id": "BOSS", "kind": "boss", "x": 3, "y": 2, "state": "unvisited", "parent": "FIGHT_2"},
    {"id": "GOLD", "kind": "gold", "x": 2, "y": 1, "state": "unvisited", "parent": "FIGHT_2"},
    {"id": "SHOP", "kind": "shop", "x": 1, "y": 3, "state": "visited", "parent": "FIGHT_1"},
    {"id": "FIGHT_3", "kind": "normal", "x": 2, "y": 3, "state": "visited", "parent": "FIGHT_2"},
)


def compose_map(parts, expanded=False, phase=0):
    image = parts["paper-expanded" if expanded else "paper-compact"].copy()
    scale = 2 if expanded else 1
    origin = (48, 43) if expanded else (14, 30)
    text(image, (14, 12) if expanded else (14, 8), "탐험 지도" if expanded else "지하 1층")
    if expanded:
        text(image, (305, 12), "지하 1층", MUTED, align="right")
    by_id = {r["id"]: r for r in SAMPLE}

    def paste(name, position):
        frame = parts[name]
        if scale == 2:
            frame = frame.resize((frame.width * 2, frame.height * 2), Image.Resampling.NEAREST)
        image.alpha_composite(frame, (origin[0] + position[0] * scale, origin[1] + position[1] * scale))

    for room in SAMPLE:
        if room["parent"] is None:
            continue
        parent = by_id[room["parent"]]
        dx, dy = room["x"] - parent["x"], room["y"] - parent["y"]
        assert abs(dx) + abs(dy) == 1
        if dx:
            paste("link-horizontal", (min(room["x"], parent["x"]) * 23 + 17, room["y"] * 18 + 6))
        else:
            paste("link-vertical", (room["x"] * 23 + 8, min(room["y"], parent["y"]) * 18 + 13))
    for room in SAMPLE:
        x, y = room["x"] * 23, room["y"] * 18
        state = "current-" + str(phase) if room["state"] == "current" else room["state"]
        paste("room-" + state, (x, y))
        kind = "unknown" if room["state"] == "unvisited" else room["kind"]
        paste("marker-" + kind, (x + 5, y + 4))
    if expanded:
        for i, (kind, label) in enumerate((("entrance", "입구"), ("gold", "황금방"), ("shop", "상점"), ("boss", "보스"))):
            x = 21 + i * 74
            image.alpha_composite(parts["marker-" + kind], (x, 244))
            text(image, (x + 13, 242), label, TEXT)
        text(image, (160, 226), "밝은 테두리 : 현재 위치", MUTED, align="center")
    return image


def indexed_gif(path, frames, durations):
    colors = sorted({pixel[:3] for im in frames for pixel in im.getdata()})
    assert len(colors) <= 256, len(colors)
    lookup = {color: i for i, color in enumerate(colors)}
    palette = [channel for color in colors for channel in color] + [0] * (768 - len(colors) * 3)
    images = []
    for frame in frames:
        image = Image.new("P", frame.size)
        image.putpalette(palette)
        image.putdata([lookup[pixel[:3]] for pixel in frame.getdata()])
        images.append(image)
    images[0].save(path, save_all=True, append_images=images[1:], duration=durations, loop=0, disposal=2, optimize=False)


def door_board(parts):
    image = Image.new("RGBA", (600, 405), (27, 23, 32, 255))
    text(image, (300, 12), "방 문 4종", TEXT, align="center")
    for column, kind in enumerate(TYPES):
        x = 78 + column * 127
        text(image, (x + 48, 35), LABELS[kind], MARK_COLORS[kind], align="center")
        for row, state in enumerate(STATES):
            image.alpha_composite(parts[kind + "-north-" + state], (x, 58 + row * 112))
    for row, label in enumerate(("닫힘", "반열림", "열림")):
        text(image, (37, 96 + row * 112), label, MUTED, align="center")
    return image


def map_board(parts, phase=0):
    image = Image.new("RGBA", (520, 305), (27, 23, 32, 255))
    text(image, (88, 15), "미니맵", TEXT, align="center")
    image.alpha_composite(compose_map(parts, phase=phase), (18, 43))
    text(image, (88, 185), "현재 · 탐험 · 미탐험", MUTED, align="center")
    text(image, (88, 205), "방 종류별 표식 분리", MUTED, align="center")
    image.alpha_composite(compose_map(parts, True, phase), (181, 16))
    return image


def make_wall_bases():
    sheet = Image.open(ROOT.parent / "dungeon-room-v1/room-tiles.png").convert("RGBA")
    north = sheet.crop((42, 42, 84, 76))
    west = rotate(north, "west")
    thickness = north.height
    corner = Image.new("RGBA", (thickness, thickness))
    # Miter the existing stone texture so both adjoining strips keep their pixel scale.
    for y in range(thickness):
        for x in range(thickness):
            if x + y < 8:
                continue
            color = north.getpixel(((x - thickness) % north.width, y)) if x >= y else west.getpixel((x, (y - thickness) % west.height))
            corner.putpixel((x, y), color)
    pen = ImageDraw.Draw(corner)
    pen.line((0, 8, 8, 0), fill=INK, width=2)
    pen.line((2, 9, 9, 2), fill=(125, 112, 112, 255))
    pen.line((7, 7, 31, 31), fill=(59, 48, 55, 255))
    pen.line((8, 7, 31, 30), fill=(109, 97, 100, 255))
    return {"wall-face-north": north, "wall-corner-northwest": corner}


def wall_board(parts):
    image = Image.new("RGBA", (352, 172), (27, 23, 32, 255))
    for index, (direction, label) in enumerate(zip(DIRECTIONS, ("위", "오른쪽", "아래", "왼쪽"))):
        x = 44 + index * 88
        text(image, (x, 8), label, TEXT, align="center")
        frame = parts["wall-face-" + direction]
        image.alpha_composite(frame, (x - frame.width // 2, 30))
    for index, (corner, label) in enumerate((("northwest", "왼쪽 위"), ("northeast", "오른쪽 위"),
                                            ("southeast", "오른쪽 아래"), ("southwest", "왼쪽 아래"))):
        x = 44 + index * 88
        text(image, (x, 91), label, MUTED, align="center")
        image.alpha_composite(parts["wall-corner-" + corner], (x - 17, 113))
    return image


def perimeter(image, walls, floor_box):
    ox, oy, w, h = floor_box
    tile, thickness = 42, 34
    assert w % tile == 0 and h % tile == 0
    for x in range(ox, ox + w, tile):
        image.alpha_composite(walls["wall-face-north"], (x, oy - thickness))
        image.alpha_composite(walls["wall-face-south"], (x, oy + h))
    for y in range(oy, oy + h, tile):
        image.alpha_composite(walls["wall-face-west"], (ox - thickness, y))
        image.alpha_composite(walls["wall-face-east"], (ox + w, y))
    for corner, position in (("northwest", (ox - thickness, oy - thickness)),
                              ("northeast", (ox + w, oy - thickness)),
                              ("southeast", (ox + w, oy + h)),
                              ("southwest", (ox - thickness, oy + h))):
        image.alpha_composite(walls["wall-corner-" + corner], position)


def room_preview(doors, map_parts, walls, expanded=False):
    image = Image.new("RGBA", (960, 540), (25, 22, 29, 255))
    sheet = Image.open(ROOT.parent / "dungeon-room-v1/room-tiles.png").convert("RGBA")
    # Placement study: reserve wall space outside the floor while retaining 42px tiles.
    # These preview bounds do not change the game's 19x11 room or its collision grid.
    ox, oy, columns, rows = 102, 123, 18, 7
    w, h = columns * 42, rows * 42
    for row in range(rows):
        for column in range(columns):
            variant = ((column * 7 + row * 3) % 13) // 3
            image.alpha_composite(sheet.crop((variant * 42, 0, variant * 42 + 42, 42)), (ox + column * 42, oy + row * 42))
    pen = ImageDraw.Draw(image)
    perimeter(image, walls, (ox, oy, w, h))
    for kind, direction, pos in (("entrance", "north", (ox + w // 2 - 48, oy - 91)),
                                 ("gold", "east", (ox + w - 1 - 4, oy + h // 2 - 48)),
                                 ("shop", "south", (ox + w // 2 - 47, oy + h - 1 - 4)),
                                 ("boss", "west", (ox - 91, oy + h // 2 - 47))):
        image.alpha_composite(doors[kind + "-" + direction + "-open"], pos)
    player = Image.open(ROOT.parent / "boogi-idle-64.png").convert("RGBA")
    for x, y in ((438, 225), (518, 291)):
        pen.ellipse((x + 14, y + 55, x + 50, y + 63), fill=(34, 27, 37, 255))
        image.alpha_composite(player, (x, y))
    hud_sheet = Image.open(ASSETS / "ui/concepts/game-hud-v1/hud-sheet.png").convert("RGBA")
    image.alpha_composite(hud_sheet.crop((2, 2, 172, 45)), (29, 23))
    portrait = hud_sheet.crop((354, 136, 383, 162))
    image.alpha_composite(portrait, (38, 31))
    text(image, (76, 30), "P1 나", (156, 195, 169, 255))
    for i in range(5):
        frame = (2, 191, 18, 209) if i < 4 else (44, 191, 60, 209)
        image.alpha_composite(hud_sheet.crop(frame), (78 + i * 22, 44))
    image.alpha_composite(compose_map(map_parts), (790, 23))
    if expanded:
        image.alpha_composite(Image.new("RGBA", image.size, (16, 12, 21, 170)))
        image.alpha_composite(compose_map(map_parts, True), (320, 134))
    return image


def export(rebuild=False):
    wall_bases = native_sources(ROOT / "source/perimeter-walls.json", make_wall_bases, rebuild)
    walls = {"wall-face-" + direction: rotate(wall_bases["wall-face-north"], direction) for direction in DIRECTIONS}
    walls.update({"wall-corner-" + name: rotate(wall_bases["wall-corner-northwest"], direction)
                  for name, direction in zip(("northwest", "northeast", "southeast", "southwest"), DIRECTIONS)})
    wall_atlas = pack(walls, ROOT, 256, "perimeter-wall-sheet.png")
    wall_atlas.update({"schemaVersion": 1, "id": "boogi-room-perimeter-v1", "tileSize": 42, "wallThickness": 34,
                       "source": "source/perimeter-walls.json", "scaleFilter": "nearest-neighbor",
                       "placement": "outside-floor", "floorGapPixels": 0,
                       "drawOrder": ["floor", "perimeterWalls", "door", "actors", "hud"],
                       "faces": {d: "wall-face-" + d for d in DIRECTIONS},
                       "corners": {d: "wall-corner-" + d for d in ("northwest", "northeast", "southeast", "southwest")}})
    write_json(ROOT / "perimeter-walls.json", wall_atlas)
    wall_board(walls).resize((704, 344), Image.Resampling.NEAREST).save(ROOT / "perimeter-walls-preview.png", optimize=True)
    bases = native_sources(ROOT / "source/doors.json", lambda: {kind + "-" + state: door(kind, index)
                            for kind in TYPES for index, state in enumerate(STATES)}, rebuild)
    doors = {kind + "-" + direction + "-" + state: rotate(bases[kind + "-" + state], direction)
             for kind in TYPES for direction in DIRECTIONS for state in STATES}
    atlas = pack(doors, ROOT, 400, "door-sheet.png")
    atlas.update({"schemaVersion": 1, "id": "boogi-room-doors-v1", "nativeCell": [96, 96], "tileSize": 42,
                  "physicalPassageWidth": 72, "source": "source/doors.json", "scaleFilter": "nearest-neighbor",
                  "perimeterWalls": "perimeter-walls.json",
                  "states": list(STATES), "directions": list(DIRECTIONS),
                  "gameDirections": {"UP": "north", "RIGHT": "east", "DOWN": "south", "LEFT": "west"},
                  "roomKinds": {"START": "entrance", "NORMAL": "entrance", "GOLD": "gold", "SHOP": "shop", "BOSS": "boss"},
                  "anchors": {"north": [48, 91], "east": [4, 48], "south": [47, 4], "west": [91, 47]},
                  "placement": {"align": "visible-threshold-edge-to-floor-boundary", "gapPixels": 0,
                                "doorBody": "outside-floor", "wallThickness": 34,
                                "previewFloor": {"origin": [102, 123], "tiles": [18, 7]},
                                "gameRoomGrid": [19, 11], "previewOnly": True},
                  "animations": {kind + "-" + direction: {"frames": [kind + "-" + direction + "-" + s for s in STATES],
                                  "durationsMs": [180, 110, 270], "loop": False, "holdLastFrame": True}
                                  for kind in TYPES for direction in DIRECTIONS}})
    write_json(ROOT / "atlas.json", atlas)
    map_parts = native_sources(MAP / "source/parts.json", make_map_parts, rebuild)
    map_atlas = pack(map_parts, MAP, 512, "map-sheet.png")
    map_atlas.update({"schemaVersion": 1, "id": "boogi-dungeon-map-v1", "source": "source/parts.json",
                      "nativeCanvas": [960, 540], "displayScale": 2, "scaleFilter": "nearest-neighbor",
                      "font": "../../../fonts/galmuri/Galmuri11-Bold.ttf", "fontPixels": 11,
                      "gridSize": [5, 5], "maximumRooms": 9, "cellSize": [20, 16], "cellStep": [23, 18],
                      "markerOffset": [5, 4], "textIsSeparate": True,
                      "linkOffsets": {"horizontal": [17, 6], "vertical": [8, 13]},
                      "drawOrder": ["links", "roomStates", "kindMarkers", "text"],
                      "unvisitedFrame": "marker-unknown",
                      "kindFrames": {"START": "marker-entrance", "NORMAL": "marker-normal", "GOLD": "marker-gold",
                                     "SHOP": "marker-shop", "BOSS": "marker-boss"},
                      "layout": {"compact": {"position": [790, 23], "gridOrigin": [14, 30], "scale": 1},
                                 "expanded": {"position": [320, 134], "gridOrigin": [48, 43], "scale": 2}},
                      "animations": {"current-room": {"frames": ["room-current-0", "room-current-1", "room-current-2"],
                                                       "durationsMs": [360, 180, 420], "loop": True}},
                      "sampleRooms": list(SAMPLE)})
    write_json(MAP / "atlas.json", map_atlas)
    door_board(doors).resize((1200, 810), Image.Resampling.NEAREST).save(ROOT / "doors-preview.png", optimize=True)
    board = map_board(map_parts)
    board.resize((1040, 610), Image.Resampling.NEAREST).save(MAP / "map-preview.png", optimize=True)
    indexed_gif(MAP / "map-current-preview.gif", [map_board(map_parts, i).resize((1040, 610), Image.Resampling.NEAREST)
                                                for i in range(3)], [360, 180, 420])
    opening = []
    for state in STATES:
        scene = Image.new("RGBA", (520, 146), (27, 23, 32, 255))
        for i, kind in enumerate(TYPES):
            text(scene, (65 + i * 130, 12), LABELS[kind], MARK_COLORS[kind], align="center")
            scene.alpha_composite(doors[kind + "-north-" + state], (17 + i * 130, 36))
        opening.append(scene.resize((1040, 292), Image.Resampling.NEAREST))
    indexed_gif(ROOT / "opening-preview.gif", opening, [700, 180, 1100])
    room_preview(doors, map_parts, walls).resize((1920, 1080), Image.Resampling.NEAREST).save(MAP / "ingame-preview-1920.png", optimize=True)
    room_preview(doors, map_parts, walls, True).resize((1920, 1080), Image.Resampling.NEAREST).save(MAP / "expanded-preview-1920.png", optimize=True)
    print(f"Exported {len(doors)} door frames, {len(walls)} perimeter walls/corners, {len(map_parts)} map parts and 1920x1080 previews.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--rebuild-source", action="store_true", help="Replace editable source grids from authoring geometry.")
    export(parser.parse_args().rebuild_source)
