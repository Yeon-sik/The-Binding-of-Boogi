"""Native editable art and atlas export for the chat UI components."""

import json
import math
from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parent
TIMINGS = [360, 120, 360]
STATES = ("idle", "hover", "pressed", "disabled")


def header(colors):
    image = Image.new("RGBA", (104, 18))
    pen = ImageDraw.Draw(image)
    pen.polygon(((0, 3), (4, 0), (102, 0), (100, 17), (2, 17), (0, 14)),
                fill=colors["tab"], outline=(96, 70, 66, 255))
    pen.line((6, 1, 98, 1), fill=(203, 171, 137, 255))
    return image


def button(kind, state, colors):
    image = Image.new("RGBA", (16, 16))
    pen = ImageDraw.Draw(image)
    pressed = state == "pressed"
    if kind == "collapse" or state in ("hover", "pressed"):
        fill = (25, 21, 30, 255) if pressed else (31, 25, 36, 255)
        edge = (153, 119, 103, 255) if state == "hover" else (91, 73, 83, 255)
        if state == "disabled":
            fill, edge = (35, 29, 38, 255), (58, 49, 61, 255)
        pen.rectangle((0, 0, 15, 14), fill=fill, outline=edge)
    ink = colors["focus"] if kind == "send" else (190, 166, 146, 255)
    if state == "hover":
        ink = (234, 204, 163, 255)
    elif state == "disabled":
        ink = (98, 84, 94, 255)
    dy = 1 if pressed else 0
    if kind == "collapse":
        pen.line((4, 7 + dy, 11, 7 + dy), fill=ink, width=2)
    else:
        pen.line((12, 2 + dy, 12, 8 + dy, 3, 8 + dy), fill=ink, width=2)
        pen.line((3, 8 + dy, 7, 4 + dy), fill=ink)
        pen.line((3, 8 + dy, 7, 12 + dy), fill=ink)
    return image


def badge(index):
    image = Image.new("RGBA", (8, 8))
    pen = ImageDraw.Draw(image)
    fills = ((172, 81, 84, 255), (213, 121, 108, 255), (139, 64, 76, 255))
    edges = ((236, 172, 138, 255), (248, 206, 161, 255), (190, 125, 112, 255))
    pen.rectangle((1, 1, 6, 6), fill=fills[index], outline=edges[index])
    if index == 1:
        pen.line((2, 0, 5, 0), fill=(160, 106, 103, 170))
        pen.line((7, 2, 7, 5), fill=(160, 106, 103, 170))
    return image


def make_components(panel, input_bar, toggle, speech, colors):
    parts = {"panel-open": panel((326, 156)), "panel-passive": panel((296, 54), True),
             "header-label": header(colors),
             "input-idle": input_bar(False), "input-focused": input_bar(True)}
    disabled = input_bar(False)
    mapping = {(93, 73, 83, 255): (60, 51, 63, 255),
               (73, 56, 61, 255): (48, 40, 50, 255)}
    disabled.putdata([mapping.get(c, c) for c in disabled.getdata()])
    parts["input-disabled"] = disabled
    for kind in ("send", "collapse"):
        for state in STATES:
            parts[kind + "-" + state] = button(kind, state, colors)
    for state in STATES:
        image = toggle()
        mapping = {}
        if state == "hover":
            mapping = {(47, 35, 44, 235): (62, 45, 54, 245),
                       colors["edge"]: (158, 123, 105, 255),
                       (154, 128, 108, 255): (188, 155, 121, 255)}
        elif state == "pressed":
            mapping = {(47, 35, 44, 235): (31, 25, 35, 245),
                       (154, 128, 108, 255): (128, 102, 92, 255)}
        elif state == "disabled":
            mapping = {(47, 35, 44, 235): (35, 30, 40, 210),
                       colors["edge"]: (67, 57, 71, 255),
                       (154, 128, 108, 255): (88, 74, 81, 255)}
        image.putdata([mapping.get(c, c) for c in image.getdata()])
        parts["toggle-" + state] = image
    for index in range(3):
        drawing = speech()
        if index:
            pen = ImageDraw.Draw(drawing)
            for x in (5, 8, 11):
                pen.rectangle((x, 6, x, 7), fill=colors["tab"])
            shifts = (1, 0, -1) if index == 1 else (-1, 1, 0)
            for x, dy in zip((5, 8, 11), shifts, strict=True):
                pen.rectangle((x, 6 + dy, x, 7 + dy), fill=colors["tabInk"])
        parts["chat-drawing-" + str(index)] = drawing
        parts["unread-badge-" + str(index)] = badge(index)
        cursor = Image.new("RGBA", (2, 12))
        if index < 2:
            color = (242, 221, 187, 255) if index == 0 else (183, 150, 132, 180)
            ImageDraw.Draw(cursor).line((0, 0, 0, 11), fill=color)
        parts["cursor-" + str(index)] = cursor
    track = Image.new("RGBA", (3, 68))
    ImageDraw.Draw(track).rectangle((0, 0, 2, 67), fill=(20, 17, 26, 190))
    ImageDraw.Draw(track).line((2, 1, 2, 66), fill=(83, 64, 76, 120))
    parts["scroll-track"] = track
    thumb = Image.new("RGBA", (3, 18))
    ImageDraw.Draw(thumb).rectangle((0, 0, 2, 17), fill=(64, 47, 59, 255))
    ImageDraw.Draw(thumb).line((1, 1, 1, 16), fill=(151, 120, 107, 255))
    parts["scroll-thumb"] = thumb
    return parts


def save_source(parts):
    colors = sorted({c for image in parts.values() for c in image.getdata() if c[3]})
    ink = (16, 14, 23, 255)
    colors.remove(ink)
    colors.insert(0, ink)
    symbols = "K" + "".join(chr(n) for n in range(33, 127) if chr(n) not in ".K")
    if len(colors) > len(symbols):
        raise ValueError("The chat palette exceeds its native grid symbols")
    paint = dict(zip(colors, symbols, strict=False))
    folder = ROOT / "source/parts"
    folder.mkdir(parents=True, exist_ok=True)
    spec = {"schemaVersion": 1, "pixelFormat": "one-character-per-native-pixel",
            "transparent": ".", "palette": {paint[c]: list(c) for c in colors}, "parts": {}}
    for name, image in parts.items():
        px = image.load()
        rows = ["".join(paint[px[x, y]] if px[x, y][3] else "." for x in range(image.width))
                for y in range(image.height)]
        filename = "parts/" + name + ".grid.txt"
        (ROOT / "source" / filename).write_text("\n".join(rows) + "\n", encoding="ascii")
        spec["parts"][name] = {"grid": filename, "size": list(image.size)}
    (ROOT / "source/parts.json").write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")


def load_parts(build, rebuild=False):
    path = ROOT / "source/parts.json"
    if rebuild or not path.exists():
        save_source(build())
    spec = json.loads(path.read_text(encoding="utf-8"))
    palette = {key: tuple(c) for key, c in spec["palette"].items()}
    palette["."] = (0, 0, 0, 0)
    parts = {}
    for name, meta in spec["parts"].items():
        w, h = meta["size"]
        rows = (ROOT / "source" / meta["grid"]).read_text(encoding="ascii").splitlines()
        if len(rows) != h or any(len(row) != w for row in rows):
            raise ValueError(f"{name} has invalid native grid dimensions")
        image = Image.new("RGBA", (w, h))
        image.putdata([palette[c] for row in rows for c in row])
        parts[name] = image
    unread = parts["toggle-idle"].copy()
    unread.alpha_composite(parts["unread-badge-0"], (87, 1))
    parts["toggle-unread"] = unread
    return parts


def export_sheet(parts, layout):
    folder = ROOT / "parts"
    folder.mkdir(exist_ok=True)
    x, y, row_height = 2, 2, 0
    frames = {}
    for name in sorted(parts, key=lambda key: (-parts[key].height, -parts[key].width, key)):
        image = parts[name]
        if x + image.width + 2 > 640:
            x, y, row_height = 2, y + row_height + 4, 0
        frames[name] = [x, y, image.width, image.height]
        image.save(folder / (name + ".png"), optimize=True)
        x += image.width + 4
        row_height = max(row_height, image.height)
    height = math.ceil((y + row_height + 2) / 16) * 16
    sheet = Image.new("RGBA", (640, height))
    for name, (x, y, _, _) in frames.items():
        sheet.paste(parts[name], (x, y))
    sheet.save(ROOT / "chat-sheet.png", optimize=True)
    frames["chat-icon"] = frames["chat-drawing-0"]
    animations = {}
    for name, prefix in (("typing-drawing", "chat-drawing"),
                         ("new-message", "unread-badge"), ("cursor-blink", "cursor")):
        animations[name] = {"frames": [prefix + "-" + str(i) for i in range(3)],
                            "durationsMs": TIMINGS, "loop": True, "clock": "independent"}
    atlas = {
        "schemaVersion": 1, "id": layout["id"], "status": "asset-draft",
        "sheet": "chat-sheet.png", "sheetSize": list(sheet.size), "frames": frames,
        "frameFormat": ["x", "y", "width", "height"],
        "files": {**{name: "parts/" + name + ".png" for name in parts},
                  "chat-icon": "parts/chat-drawing-0.png"},
        "aliases": {"chat-icon": "chat-drawing-0"},
        "nativeCanvas": layout["canvas"], "displayScale": 2, "layout": "layout.json",
        "source": "source/parts.json", "textIsSeparate": True, "scaleFilter": "nearest-neighbor",
        "font": layout["font"], "fontPixels": 11, "animations": animations,
        "textColors": {"normal": [233, 220, 199, 255], "self": [153, 201, 183, 255],
                       "partner": [222, 177, 127, 255], "system": [183, 158, 148, 255],
                       "muted": [162, 143, 139, 255]},
        "controls": {
            "send": {"states": {s: "send-" + s for s in STATES}, "positionInInput": [274, 4],
                     "hitBox": [0, 0, 16, 16]},
            "collapse": {"states": {s: "collapse-" + s for s in STATES},
                         "positionInPanel": [297, 8], "hitBox": [0, 0, 16, 16]},
            "toggle": {"states": {s: "toggle-" + s for s in STATES},
                       "hitBox": [0, 0, 98, 20], "unreadPosition": [87, 1]},
            "input": {"states": {"idle": "input-idle", "focused": "input-focused",
                                   "disabled": "input-disabled"},
                      "textPosition": [35, 6], "textClip": [35, 5, 231, 14],
                      "nineSliceInsets": [32, 5, 8, 5]},
        },
        "composition": {
            "panel": "panel-open", "header": {"frame": "header-label", "position": [13, 5]},
            "drawing": {"idleFrame": "chat-drawing-0", "animation": "typing-drawing", "position": [18, 6]},
            "titleText": {"position": [38, 9], "color": [51, 35, 40, 255]},
            "messageClip": [14, 33, 294, 70],
            "scrollTrack": {"frame": "scroll-track", "position": [313, 34]},
            "scrollThumb": {"frame": "scroll-thumb", "anchor": "bottom"},
        },
    }
    (ROOT / "atlas.json").write_text(json.dumps(atlas, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return atlas


def asset_preview(parts, text, decorate):
    canvas = Image.new("RGBA", (704, 472), (29, 26, 35, 255))
    text(canvas, (16, 12), "인게임 팀 대화 · 도트 에셋")
    text(canvas, (16, 38), "펼친 창", "muted")
    canvas.alpha_composite(parts["panel-open"], (16, 58))
    decorate(canvas, (16, 58), parts)
    text(canvas, (16, 238), "접힌 창", "muted")
    canvas.alpha_composite(parts["panel-passive"], (16, 258))
    text(canvas, (30, 268), "P2", "partner")
    text(canvas, (67, 268), "좋아, 내려찍기 조심해!")
    text(canvas, (30, 288), "P1", "self")
    text(canvas, (67, 288), "신호 주면 같이 피하자")
    for row, (kind, label) in enumerate((("send", "전송 버튼"), ("collapse", "접기 버튼"))):
        y = 54 + row * 80
        text(canvas, (368, y), label, "muted")
        for i, (state, caption) in enumerate(zip(STATES, ("기본", "올림", "누름", "비활성"), strict=True)):
            x = 376 + i * 64
            canvas.alpha_composite(parts[kind + "-" + state], (x, y + 24))
            text(canvas, (x - 3, y + 47), caption, "muted")
    text(canvas, (368, 220), "입력칸 · 기본 / 입력 / 비활성", "muted")
    for i, name in enumerate(("input-idle", "input-focused", "input-disabled")):
        canvas.alpha_composite(parts[name], (368, 242 + i * 30))
    text(canvas, (16, 330), "대화 탭 · 기본 / 올림 / 누름 / 비활성", "muted")
    for i, state in enumerate(STATES):
        x = 16 + 108 * i
        canvas.alpha_composite(parts["toggle-" + state], (x, 352))
        color = "muted" if state == "disabled" else "text"
        text(canvas, (x + 8, 356), "Enter", "tabInk" if state != "disabled" else "muted")
        text(canvas, (x + 48, 356), "대화", color)
    for group, (prefix, label) in enumerate((("unread-badge", "새 메시지"),
                                             ("chat-drawing", "입력 중 그림"), ("cursor", "커서"))):
        x = 16 + group * 188
        text(canvas, (x, 400), label + " · 3프레임", "muted")
        for index in range(3):
            canvas.alpha_composite(parts[prefix + "-" + str(index)], (x + index * 40, 426))
            if prefix == "cursor":
                text(canvas, (x + index * 40, 448), ("켜짐", "흐림", "꺼짐")[index], "muted")
    canvas.resize((1408, 944), Image.Resampling.NEAREST).save(ROOT / "chat-assets-preview.png", optimize=True)
    previews = []
    for i in range(3):
        frame = Image.new("RGBA", (342, 196), (29, 26, 35, 255))
        frame.alpha_composite(parts["panel-open"], (8, 8))
        decorate(frame, (8, 8), parts, i)
        frame.alpha_composite(parts["toggle-idle"], (8, 169))
        frame.alpha_composite(parts["unread-badge-" + str(i)], (95, 170))
        text(frame, (16, 173), "Enter", "tabInk")
        text(frame, (56, 173), "대화")
        previews.append(frame.convert("RGB").resize((684, 392), Image.Resampling.NEAREST))
    previews[0].save(ROOT / "chat-controls-preview.gif", save_all=True,
                     append_images=previews[1:], duration=TIMINGS, loop=0, optimize=False, disposal=2)
