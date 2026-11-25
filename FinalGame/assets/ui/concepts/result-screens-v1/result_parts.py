"""Editable, native-pixel parts and atlas for the approved result screens."""

import json
import math
import string
from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "source/parts.json"


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def make_parts(layout, themes, paper, button, stamp, text):
    parts, compositions, controls, dynamic_text = {}, {}, {}, {}
    size = tuple(layout["panel"]["size"])

    def add_trimmed(name, image, layers):
        bounds = image.getbbox()
        assert bounds, name
        parts[name] = image.crop(bounds)
        layers.append({"frame": name, "position": list(bounds[:2])})

    for state, data in layout["states"].items():
        theme = themes[state]
        layers = compositions[state] = []
        controls[state] = {}
        panel = paper(theme)
        pen = ImageDraw.Draw(panel)
        for y in (38, 220):
            pen.line((30, y, 394, y), fill=theme["edge"])
        for row in range(len(data["stats"])):
            y = 252 + row * 30
            for x in range(34, 392, 8):
                pen.line((x, y, min(x + 4, 392), y), fill=theme["line"])
        parts[state + "-panel"] = panel
        layers.append({"frame": state + "-panel", "position": [0, 0]})

        title = Image.new("RGBA", size)
        text(title, (213, 55), data["title"], theme["accent"] if state == "death" else theme["text"],
             scale=3, align="center")
        add_trimmed(state + "-title", title, layers)

        labels = Image.new("RGBA", size)
        text(labels, (32, 17), "탐험 기록", theme["muted"])
        text(labels, (394, 17), "BOOGI", theme["muted"], align="right")
        if data["subtitle"]:
            text(labels, (213, 98), data["subtitle"], theme["muted"], align="center")
        text(labels, (60, 148), "탐험자", theme["muted"], align="center")
        text(labels, (60, 168), "P1 + P2", theme["text"], align="center")
        for index, x in enumerate((148, 214)):
            text(labels, (x + 32, 198), "P1 나" if index == 0 else "P2 동료",
                 theme["muted"] if state == "death" else theme["text"], align="center")
        for row, item in enumerate(data["stats"]):
            text(labels, (34, 235 + row * 30), item["label"], theme["muted"])
        if data["note"]:
            text(labels, (213, 327), data["note"], theme["muted"], align="center")
        text(labels, (213, 394), "A / D 선택   Enter 확인", theme["muted"], align="center")
        add_trimmed(state + "-labels", labels, layers)

        portrait_name = state + "-portrait"
        parts[portrait_name] = Image.open(ROOT / data["portrait"]).convert("RGBA")
        for index, x in enumerate((148, 214)):
            ring_name = "death-ring" if state == "death" else "clear-ring-" + ("self" if index == 0 else "partner")
            if ring_name not in parts:
                ring = Image.new("RGBA", (47, 10))
                color = ((105, 67, 74, 255) if state == "death"
                         else (82, 121, 99, 255) if index == 0 else (145, 106, 64, 255))
                ImageDraw.Draw(ring).ellipse((0, 0, 46, 9), outline=color)
                parts[ring_name] = ring
            layers.append({"frame": ring_name, "position": [x + 9, 184]})
            layers.append({"frame": portrait_name, "position": [x, 127]})

        seal = Image.new("RGBA", size)
        stamp(seal, state, theme)
        add_trimmed(state + "-stamp", seal, layers)

        for meta, rect in zip(data["buttons"], layout["buttonRects"], strict=True):
            variants = {}
            for visual in ("idle", "focused", "pressed"):
                name = state + "-" + meta["id"] + "-" + visual
                parts[name] = button(theme, meta["label"], focused=visual != "idle", pressed=visual == "pressed")
                variants[visual] = name
            default = "focused" if meta["focused"] else "idle"
            layers.append({"frame": variants[default], "position": rect[:2]})
            controls[state][meta["id"]] = {
                "label": meta["label"], "positionInPanel": rect[:2],
                "hitBox": [0, 0, rect[2], rect[3]], "states": variants, "defaultState": default,
            }
        dynamic_text[state] = [
            {"key": key, "positionInPanel": [392, 235 + row * 30],
             "align": "right", "color": list(theme["text"]), "sampleIndex": row}
            for row, key in enumerate(("stage", "elapsed", "gold"))
        ]
    return parts, {"composition": compositions, "controls": controls, "dynamicText": dynamic_text}


def load_parts(factory, rebuild=False):
    if rebuild or not SOURCE.exists():
        parts, metadata = factory()
        colors = sorted({pixel for image in parts.values() for pixel in image.getdata() if pixel[3]})
        symbols = string.digits + string.ascii_letters + "!#$%&()*+,-/:;<=>?@[]^_{|}~"
        assert len(colors) <= len(symbols), "Pixel palette exceeds the editable grid alphabet"
        palette = {".": [0, 0, 0, 0], **{key: list(color) for key, color in zip(symbols, colors)}}
        encode = {tuple(color): key for key, color in palette.items()}
        grids = ROOT / "source/parts"
        grids.mkdir(parents=True, exist_ok=True)
        entries = {}
        for name, image in parts.items():
            pixels, (w, h) = list(image.getdata()), image.size
            rows = ["".join(encode[pixel] if pixel[3] else "." for pixel in pixels[y * w:(y + 1) * w]) for y in range(h)]
            (grids / (name + ".grid.txt")).write_text("\n".join(rows) + "\n", encoding="utf-8")
            entries[name] = {"size": [w, h], "grid": "parts/" + name + ".grid.txt"}
        write_json(SOURCE, {"schemaVersion": 1, "palette": palette, "parts": entries, **metadata})
    document = json.loads(SOURCE.read_text(encoding="utf-8"))
    palette = {key: tuple(value) for key, value in document["palette"].items()}
    parts = {}
    for name, entry in document["parts"].items():
        rows = (SOURCE.parent / entry["grid"]).read_text(encoding="utf-8").splitlines()
        w, h = entry["size"]
        assert len(rows) == h and all(len(row) == w for row in rows), name
        image = Image.new("RGBA", (w, h))
        image.putdata([palette[key] for row in rows for key in row])
        parts[name] = image
    return parts, {key: document[key] for key in ("composition", "controls", "dynamicText")}


def compose_card(state, parts, metadata, layout, text):
    card = Image.new("RGBA", tuple(layout["panel"]["size"]))
    for layer in metadata["composition"][state]:
        card.alpha_composite(parts[layer["frame"]], tuple(layer["position"]))
    for value in metadata["dynamicText"][state]:
        sample = layout["states"][state]["stats"][value["sampleIndex"]]["value"]
        text(card, value["positionInPanel"], sample, tuple(value["color"]), align=value["align"])
    return card


def export_atlas(parts, metadata, layout):
    output = ROOT / "parts"
    output.mkdir(exist_ok=True)
    frames, x, y, row_height = {}, 2, 2, 0
    width, padding = 1024, 2
    for name in sorted(parts, key=lambda key: (-parts[key].height, -parts[key].width, key)):
        image = parts[name]
        w, h = image.size
        if x + w + padding > width:
            x, y, row_height = padding, y + row_height + padding * 2, 0
        frames[name] = [x, y, w, h]
        x += w + padding * 2
        row_height = max(row_height, h)
    height = math.ceil((y + row_height + padding) / 16) * 16
    sheet = Image.new("RGBA", (width, height))
    for name, image in parts.items():
        # Copy transparent pixels too; the atlas crop must equal the individual PNG.
        sheet.paste(image, tuple(frames[name][:2]))
        image.save(output / (name + ".png"), optimize=True)
    sheet.save(ROOT / "result-sheet.png", optimize=True)
    write_json(ROOT / "atlas.json", {
        "schemaVersion": 1, "id": "boogi-result-screens-v1", "status": "asset-draft",
        "sheet": "result-sheet.png", "sheetSize": [width, height],
        "frames": frames, "frameFormat": ["x", "y", "width", "height"],
        "files": {name: "parts/" + name + ".png" for name in parts},
        "source": "source/parts.json", "layout": "layout.json",
        "nativeCanvas": layout["canvas"], "panelPosition": layout["panel"]["position"],
        "panelSize": layout["panel"]["size"], "displayScale": layout["displayScale"],
        "scaleFilter": "nearest-neighbor", "font": layout["font"], "fontPixels": layout["fontPixels"],
        "textMaskHeight": 14, "textBaselineInMask": 11, "dynamicTextIsSeparate": True,
        "animations": {}, **metadata,
    })


def asset_preview(parts, metadata, layout, text):
    image = Image.new("RGBA", (920, 666), (27, 23, 32, 255))
    pen = ImageDraw.Draw(image)
    for index, (state, label) in enumerate((("death", "사망 도트"), ("clear", "클리어 도트"))):
        origin = 18 + index * 460
        text(image, (origin + 213, 12), label, (227, 207, 185, 255), align="center")
        # Checkerboard shows the transparent paper contour without changing native art.
        for cy in range(416):
            for cx in range(426):
                pen.point((origin + cx, 34 + cy), fill=(38, 33, 43, 255) if (cx // 8 + cy // 8) % 2 else (33, 28, 38, 255))
        image.alpha_composite(compose_card(state, parts, metadata, layout, text), (origin, 34))
        text(image, (origin, 466), "버튼  ·  기본 / 선택 / 누름", (227, 207, 185, 255))
        for row, control in enumerate(metadata["controls"][state].values()):
            for col, visual in enumerate(("idle", "focused", "pressed")):
                part = parts[control["states"][visual]]
                # Native buttons fit in two columns, so put the pressed state on the next row.
                bx = origin + (col % 2) * 204
                by = 488 + row * 78 + (col // 2) * 36
                image.alpha_composite(part, (bx, by))
    image.resize((1840, 1332), Image.Resampling.NEAREST).save(ROOT / "result-assets-preview.png", optimize=True)
