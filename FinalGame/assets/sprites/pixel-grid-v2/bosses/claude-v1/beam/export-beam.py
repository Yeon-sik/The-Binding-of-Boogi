import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from front_motion import (PREVIEW_BACKGROUND, PREVIEW_SHADOW, boss_palette, hover_base,
                          indexed_preview, lift_head, make_boss, read_atlas)


# Follow the same shoulder and sleeve contours as the paper attack.
ARM_CURVES = (
    None,
    (((34, 80), (27, 91), (23, 98)), ((95, 81), (103, 92), (108, 99))),
    (((34, 82), (27, 96), (23, 104)), ((96, 83), (103, 97), (108, 105))),
    (((31, 84), (24, 96), (18, 104)), ((97, 86), (105, 96), (111, 105))),
    (((30, 84), (22, 92), (17, 100)), ((97, 86), (105, 93), (112, 101))),
    (((31, 87), (23, 85), (15, 90)), ((97, 87), (105, 84), (113, 89))),
    (((31, 85), (24, 90), (17, 93)), ((97, 86), (105, 89), (111, 94))),
    (((32, 84), (25, 89), (19, 96)), ((96, 85), (103, 91), (109, 95))),
    (((33, 84), (26, 91), (22, 98)), ((95, 85), (103, 93), (107, 98))),
    (((34, 84), (26, 92), (22, 101)), ((94, 85), (103, 94), (106, 102))),
    (((34, 86), (24, 94), (21, 105)), ((94, 86), (103, 95), (106, 106))),
    None,
)

WARNING_INSETS = (10, 5, 0)
AURA_COLORS = (
    {},
    {"ring": "v", "light": "o", "spark": "a"},
    {"ring": "a", "light": "t", "spark": "o"},
    {"ring": "r", "light": "u", "spark": "t"},
    {"ring": "R", "light": "F", "spark": "u"},
)
# Each cross-section has a different rough edge, with an unbroken central column.
BEAM_PROFILES = (
    (10, 15, 18, 15, 17, 19, 17, 14, 18, 16, 13, 15, 12, 10, 6, 4),
    (9, 13, 15, 13, 14, 15, 14, 12, 15, 15, 12, 14, 11, 8, 6, 3),
    (8, 12, 13, 12, 14, 12, 13, 11, 14, 12, 13, 10, 12, 8, 6, 3),
    (8, 11, 12, 10, 12, 13, 11, 12, 12, 10, 11, 12, 10, 8, 5, 3),
)

# Screen direction, effect rotation, and eye locations in the native head poses.
DIRECTIONS = {
    "down": ((0, 1), None, ((63, 37), (63, 40))),
    "left": ((-1, 0), Image.Transpose.ROTATE_270, ((56, 33), (49, 32))),
    "right": ((1, 0), Image.Transpose.ROTATE_90, ((70, 33), (77, 32))),
    "up": ((0, -1), Image.Transpose.ROTATE_180, ((63, 28), (63, 22))),
}
HEAD_OFFSET = (24, 0)
HEAD_SIZE = (80, 53)
HEAD_TURNS = (0, 1, 2, 2, 2, 2, 2, 2, 2, 2, 1, 0)
BEAM_LENGTH = 190
PREVIEW_OFFSETS = {"down": (72, 149), "left": (151, 6), "right": (277, 6), "up": (333, 306)}


def draw_eye_aura(draw, origin, level, palette):
    if level == 0:
        return
    x, y = origin
    light = AURA_COLORS[level]
    width, height = 3 + 2 * level, 1 + level
    ring = [(x - width, y), (x - width + 4, y - height), (x, y - height - 1),
            (x + width - 4, y - height), (x + width, y),
            (x + width - 4, y + height), (x, y + height + 1),
            (x - width + 4, y + height)]
    draw.line([*ring, ring[0]], fill=palette[light["ring"]], width=2)
    draw.line((x - 3, y, x + 3, y), fill=palette[light["light"]], width=2)
    if level > 1:
        for dx, dy in ((-width - 4, -2), (width + 3, 2), (-5, -height - 4), (6, height + 3))[:level]:
            draw.line((x + dx, y + dy, x + dx + 1, y + dy - 1), fill=palette[light["spark"]])
    if level > 2:
        draw.line((x, y - 3, x, y + 3), fill=palette["F"], width=2)


def draw_warning(draw, x, y, reach, width, stage, palette):
    # Broken rails mark both sides of the future beam without covering the eye or the whole cloak.
    outer = palette[("r", "r", "R")[stage]]
    inner = palette[("a", "R", "o")[stage]]
    for sign in (-1, 1):
        border = x + sign * width
        draw.line((x + sign * 4, y + 3, border, y + 16), fill=outer, width=2)
        for offset in range(18 + stage * 6, reach - 8, 18):
            draw.line((border, y + offset, border, y + offset + 8), fill=outer, width=2 + (stage == 2))
            if stage:
                draw.point((border - sign, y + offset + 7), fill=inner)
        draw.line((border, y + reach - 10, border, y + reach), fill=outer, width=2)
        draw.line((border, y + reach, x + sign * 4, y + reach), fill=outer, width=2)
    for distance in (reach - 55, reach - 31, reach - 15)[2 - stage:]:
        tip = y + distance
        draw.line((x - 4, tip - 3, x, tip, x + 4, tip - 3), fill=inner, width=2)
    if stage == 2:
        draw.line((x, y + 14, x, y + reach - 10), fill=palette["r"])


def draw_beam(draw, x, y, length, half_width, stage, palette):
    widths = [min(radius, half_width) for radius in BEAM_PROFILES[stage]]
    positions = [y + round(i * length / (len(widths) - 1)) for i in range(len(widths))]
    for reveal, color in ((0, "r"), (3, "R"), (5, "o"), (7, "t"), (9, "u"), (12, "F")):
        half_widths = [max(1, radius - reveal) for radius in widths]
        half_widths[:2] = min(half_widths[0], 4), min(half_widths[1], 7)
        edge = [(x - radius, height) for height, radius in zip(positions, half_widths)]
        opposite = [(x + radius, height) for height, radius in zip(positions, half_widths)]
        draw.polygon([*edge, *reversed(opposite)], fill=palette[color])
    for spread, distance, direction in ((20, 19, 1), (25, 38, -1), (23, 52, 1),
                                         (21, 69, -1), (25, 96, 1), (22, 127, -1)):
        offset = distance + (stage * 9) % 12
        if offset > length - 4:
            continue
        flank = x + spread * direction
        draw.line((flank, y + offset, flank - direction * 2, y + offset + 5),
                  fill=palette["R"], width=2)
        draw.point((flank, y + offset), fill=palette["u"])


def effect_frame(spec, index, pose, palette, reach=None):
    effects = spec["effects"]
    frame = Image.new("RGBA", (effects["frameWidth"], effects["frameHeight"]))
    pen = ImageDraw.Draw(frame)
    x, y = effects["anchor"]
    warning, beam = spec["warning"], spec["beam"]
    if reach is None:
        reach = beam["endY"] - pose["origin"][1]
    if warning["firstFrame"] <= index <= warning["lastFrame"]:
        stage = index - warning["firstFrame"]
        width = warning["halfWidth"] - WARNING_INSETS[stage]
        draw_warning(pen, x, y, reach, width, stage, palette)
    elif beam["firstFrame"] <= index <= beam["lastFrame"]:
        stage = index - beam["firstFrame"]
        length = min(reach, beam["openingLength"]) if stage == 0 else reach
        draw_beam(pen, x, y, length, beam["halfWidth"], stage, palette)
    elif pose["phase"] == "fade":
        pen.line((x, y + 4, x, y + reach - 9), fill=palette["r"], width=3)
        for offset in (18, 45, 69, 115, 160):
            pen.line((x - 1, y + offset, x + 1, y + offset + 8), fill=palette["o"])
    draw_eye_aura(pen, (x, y), pose["eye"], palette)
    return frame


def save_preview(path, spec, frames, effects, palette):
    preview = spec["previewScene"]
    size = tuple(preview["size"])
    offset_x, offset_y = preview["bodyOffset"]
    x, y = preview["shadow"]
    room = Image.new("RGBA", size, (*PREVIEW_BACKGROUND, 255))
    ImageDraw.Draw(room).ellipse((x - 24, y - 3, x + 24, y + 2), fill=(*PREVIEW_SHADOW, 255))
    colors = [PREVIEW_BACKGROUND, PREVIEW_SHADOW, *(color[:3] for color in palette.values())]
    indices = {color: i for i, color in enumerate(colors)}
    gif_palette = [channel for color in colors for channel in color]
    anchor_x, anchor_y = spec["effects"]["anchor"]
    images = []
    for pose, actor, effect in zip(spec["poses"], frames, effects, strict=True):
        scene = room.copy()
        scene.alpha_composite(actor, (offset_x, offset_y))
        eye_x, eye_y = pose["origin"]
        scene.alpha_composite(effect, (offset_x + eye_x - anchor_x, offset_y + eye_y - anchor_y))
        indexed = Image.new("P", size)
        indexed.putpalette(gif_palette)
        indexed.putdata([indices[color] for color in scene.convert("RGB").getdata()])
        images.append(indexed.resize((size[0] * 3, size[1] * 3), Image.Resampling.NEAREST))
    durations = [pose["durationMs"] for pose in spec["poses"]]
    durations[-1] += preview["holdMs"]
    images[0].save(path, save_all=True, append_images=images[1:], duration=durations, loop=0, optimize=False)


def read_head_poses(path, palette):
    frames = path.read_text(encoding="ascii").strip().split("\n\n")
    if len(frames) != 2:
        raise ValueError(f"{path.name} needs a halfway pose and an aiming pose.")
    heads = []
    for frame in frames:
        rows = frame.splitlines()
        width, height = HEAD_SIZE
        if len(rows) != height or any(len(row) != width for row in rows):
            raise ValueError(f"{path.name} is not an {width}×{height} head grid.")
        head = Image.new("RGBA", HEAD_SIZE)
        head.putdata([palette[token] if token != "." else (0, 0, 0, 0) for row in rows for token in row])
        heads.append(head)
    return heads


def aim_head(base, pose, turn, heads, eye_positions):
    y = max(-2, min(pose["y"], 2))
    # Hold the eye on the marked lane while the shoulders and cloak recoil below it.
    lift = y + 2 if turn == 2 else 0
    x, eye_y = 63, 34
    if turn:
        base.paste(heads[turn - 1], HEAD_OFFSET)
        x, eye_y = eye_positions[turn - 1]
    origin = x, eye_y + 8 + y - lift
    return lift_head(base, lift), dict(pose, y=y, headLift=lift, eye=0), origin


def save_direction_preview(path, spec, scenes, palette):
    size = 554, 454
    room = Image.new("RGBA", size, (*PREVIEW_BACKGROUND, 255))
    shadow = ImageDraw.Draw(room)
    for x, y in PREVIEW_OFFSETS.values():
        shadow.ellipse((x + 40, y + 137, x + 88, y + 142), fill=(*PREVIEW_SHADOW, 255))
    images = []
    for index in range(spec["frames"]):
        frame = room.copy()
        for direction, frames in scenes.items():
            actor, effect, origin, anchor = frames[index]
            x, y = PREVIEW_OFFSETS[direction]
            frame.alpha_composite(actor, (x, y))
            frame.alpha_composite(effect, (x + origin[0] - anchor[0], y + origin[1] - anchor[1]))
        images.append(indexed_preview(frame, palette, 2))
    durations = [pose["durationMs"] for pose in spec["poses"]]
    durations[-1] += spec["previewScene"]["holdMs"]
    images[0].save(path, save_all=True, append_images=images[1:], duration=durations, loop=0, optimize=False)


def render_directions(root, spec, hover, hover_sheet, palette):
    columns, rows = spec["columns"], spec["rows"]
    width, height = spec["frameWidth"], spec["frameHeight"]
    row_count = rows * len(DIRECTIONS)
    effect = spec["effects"]
    effect_width, effect_height = effect["frameWidth"], effect["frameHeight"]
    size = max(effect_width, effect_height)
    ax, ay = effect["anchor"]
    # Rotate the effect and its eye anchor by the same quarter turn.
    anchors = {
        "down": (ax, ay), "left": (effect_height - 1 - ay, ax),
        "right": (ay, effect_width - 1 - ax), "up": (effect_width - 1 - ax, effect_height - 1 - ay),
    }
    body_sheet = Image.new("RGBA", (width * columns, height * row_count))
    effect_sheet = Image.new("RGBA", (size * columns, size * row_count))
    clips, scenes = {}, {}
    for order, (direction, (aim, rotation, eyes)) in enumerate(DIRECTIONS.items()):
        source = f"source/head-{direction}.grid.txt"
        heads = read_head_poses(root / source, palette)
        first_row = order * rows
        anchor = anchors[direction]
        frames, origins = [], []
        for index, (pose, arms, turn) in enumerate(zip(spec["poses"], ARM_CURVES, HEAD_TURNS, strict=True)):
            base = hover_base(hover_sheet, hover, pose["hoverFrame"])
            aimed, motion, origin = aim_head(base, pose, turn, heads, eyes)
            actor = make_boss(aimed, motion, arms, (width, height), palette)
            ray = effect_frame(spec, index, pose, palette, reach=BEAM_LENGTH)
            if rotation is not None:
                ray = ray.transpose(rotation)
            if (bounds := ray.getbbox()) and (
                    bounds[0] == 0 or bounds[1] == 0 or bounds[2] == ray.width or bounds[3] == ray.height):
                raise ValueError(f"{direction} frame {index}: a beam effect reaches the edge of its cell.")
            col, row = index % columns, first_row + index // columns
            body_sheet.paste(actor, (width * col, height * row))
            effect_sheet.paste(ray, (size * col, size * row))
            frames.append((actor, ray, origin, anchor))
            origins.append(origin)
        locked = spec["warning"]["firstFrame"]
        active_end = spec["beam"]["lastFrame"] + 1
        if any(origin != origins[locked] for origin in origins[locked:active_end]):
            raise ValueError(f"The {direction} warning and beam must share the same firing position.")
        clips[direction] = {"firstRow": first_row, "aim": aim, "effectAnchor": anchor,
                            "eyeOrigins": origins, "headSource": source}
        scenes[direction] = frames

    atlas = {
        "schemaVersion": 1, "id": "claude-eye-beam-4dir", "frameWidth": width, "frameHeight": height,
        "columns": columns, "rows": row_count, "framesPerDirection": spec["frames"],
        "anchor": spec["anchor"], "loop": spec["loop"], "totalDurationMs": spec["totalDurationMs"],
        "sheet": "beam-4dir-sheet.png", "preview": "beam-4dir-preview.gif",
        "poses": [{"phase": pose["phase"], "durationMs": pose["durationMs"]} for pose in spec["poses"]],
        "warning": spec["warning"],
        "beam": {key: value for key, value in spec["beam"].items() if key not in ("aim", "endY")},
        "effects": {"sheet": "beam-4dir-effects-sheet.png", "frameWidth": size, "frameHeight": size},
        "clips": clips,
    }
    atlas["beam"]["range"] = BEAM_LENGTH
    body_sheet.save(root / atlas["sheet"])
    effect_sheet.save(root / atlas["effects"]["sheet"])
    save_direction_preview(root / atlas["preview"], spec, scenes, palette)
    (root / spec["directionalAtlas"]).write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")


def render(root):
    spec = read_atlas(root / "atlas.json")
    hover_path = root / spec["hoverAtlas"]
    hover = read_atlas(hover_path)
    palette = boss_palette(read_atlas(root.parent / "atlas.json"))
    size = (spec["frameWidth"], spec["frameHeight"])
    cols, rows = spec["columns"], spec["rows"]
    durations = [pose["durationMs"] for pose in spec["poses"]]
    if (spec["frames"] != cols * rows or len(durations) != spec["frames"]
            or sum(durations) != spec["totalDurationMs"] or any(ms <= 0 or ms % 10 for ms in durations)):
        raise ValueError("Beam timings or dimensions do not match the poses.")
    for key in ("warning", "beam"):
        window = spec[key]
        first, last = window["firstFrame"], window["lastFrame"]
        if (not 0 <= first <= last < spec["frames"] or sum(durations[:first]) != window["startAtMs"]
                or sum(durations[first:last + 1]) != window["durationMs"]):
            raise ValueError(f"Invalid {key} timing.")
    if spec["warning"]["lastFrame"] + 1 != spec["beam"]["firstFrame"]:
        raise ValueError("The beam must start at the end of its warning.")

    sheet = Image.new("RGBA", (size[0] * cols, size[1] * rows))
    effect_width, effect_height = spec["effects"]["frameWidth"], spec["effects"]["frameHeight"]
    effect_sheet = Image.new("RGBA", (effect_width * cols, effect_height * rows))
    with Image.open(hover_path.parent / hover["sheet"]) as image:
        hover_sheet = image.convert("RGBA")
    frames, effects = [], []
    for index, (pose, arm) in enumerate(zip(spec["poses"], ARM_CURVES, strict=True)):
        lift = pose.get("headLift", 0)
        if pose["origin"] != [63, 42 + pose["y"] - lift]:
            raise ValueError("Eye origin does not follow the head.")
        base = hover_base(hover_sheet, hover, pose["hoverFrame"])
        actor = make_boss(lift_head(base, lift), pose, arm, size, palette)
        effect = effect_frame(spec, index, pose, palette)
        box = effect.getbbox()
        if box and (box[0] == 0 or box[1] == 0 or box[2] == effect_width or box[3] == effect_height):
            raise ValueError("A beam effect reaches the edge of its frame.")
        col, row = index % cols, index // cols
        sheet.paste(actor, (col * size[0], row * size[1]))
        effect_sheet.paste(effect, (col * effect_width, row * effect_height))
        frames.append(actor)
        effects.append(effect)
    sheet.save(root / spec["sheet"])
    effect_sheet.save(root / spec["effects"]["sheet"])
    save_preview(root / spec["preview"], spec, frames, effects, palette)
    render_directions(root, spec, hover, hover_sheet, palette)


if __name__ == "__main__":
    render(Path(__file__).resolve().parent)
