import sys
from pathlib import Path
from math import cos, pi, sin
from runpy import run_path

from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from front_motion import (PREVIEW_BACKGROUND, PREVIEW_SHADOW, boss_palette, hover_base,
                          indexed_preview, make_boss, read_atlas)


ARM_CURVES = (
    None,
    (((33, 84), (26, 91), (23, 97)), ((95, 85), (102, 91), (105, 98))),
    (((31, 84), (20, 90), (17, 83)), ((97, 84), (108, 90), (112, 84))),
    (((28, 78), (18, 76), (19, 64)), ((100, 78), (110, 76), (109, 65))),
    (((28, 75), (20, 67), (23, 55)), ((100, 74), (107, 67), (104, 54))),
    (((23, 82), (17, 93), (27, 107)), ((105, 82), (112, 93), (101, 106))),
    (((28, 100), (37, 111), (38, 124)), ((100, 100), (91, 111), (90, 124))),
    (((30, 103), (37, 113), (38, 124)), ((98, 102), (91, 113), (90, 124))),
    (((30, 93), (35, 105), (34, 110)), ((98, 93), (93, 105), (94, 110))),
    (((31, 88), (28, 98), (26, 109)), ((97, 88), (100, 98), (102, 109))),
    (((32, 84), (26, 94), (22, 105)), ((96, 84), (102, 94), (106, 105))),
    None,
)
# Outer and inner floor radii, followed by the height of the rising debris.
SHOCKWAVE = ((13, 5, 20), (24, 12, 41), (34, 21, 26), (40, 29, 13), (44, 37, 5))
PULSE_RADII = ((8, 3, 16), (12, 6, 26), (17, 10, 19), (21, 15, 10), (24, 19, 4))
CRACKS = (
    ((-2, 1), (-12, 4), (-15, 7), (-25, 10), (-27, 14), (-34, 16)),
    ((3, 1), (12, 4), (16, 8), (26, 9), (33, 14)),
    ((-3, 1), (1, 5), (-3, 9), (3, 12), (4, 17), (11, 20)),
    ((-11, 4), (-19, 3), (-25, 4)),
    ((15, 7), (16, 13), (20, 15)),
)
RUBBLE = (
    (-30, -2, 17, 3), (-21, 3, 27, 2), (-12, 8, 35, 4), (-6, -3, 25, 2),
    (3, 3, 37, 3), (14, 8, 31, 4), (23, -2, 23, 3), (32, 2, 19, 2),
)


def floor_ring(draw, center, radius, color, width):
    x, y = center
    depth = max(2, round(radius * 0.48))
    draw.ellipse((x - radius, y - depth, x + radius, y + depth), outline=color, width=width)
    return depth


def draw_warning(draw, center, radius, hand_x, phase, colors):
    x, y = center
    floor_ring(draw, center, radius + 2, colors["c"], 5)
    depth = floor_ring(draw, center, radius, colors[("r", "r", "R", "R")[phase]], 2 + (phase >= 2))
    for angle in (35, 145, 215, 325):
        rad = angle * pi / 180
        dx, dy = round(cos(rad) * (radius - 4)), round(sin(rad) * (depth - 2))
        draw.line((x + dx, y + dy, x + dx + (2 if dx > 0 else -2), y + dy),
                  fill=colors["o"] if phase == 3 else colors["R"], width=2)
    for tx in hand_x:
        shade = colors["o"] if phase == 3 else colors["R"]
        draw.line((tx - 4, y, tx + 4, y), fill=shade, width=2)
        draw.line((tx, y - 3, tx, y + 3), fill=shade)


def draw_cracks(draw, center, phase, colors, spread=1):
    x, y = center
    for line in CRACKS:
        points = [
            (x + round(spread * dx * (phase + 2) / min(phase + 4, 8)),
             y + round(spread * dy * (phase + 3) / 6))
            for dx, dy in line
        ]
        draw.line(points, fill=colors["K"], width=3 if phase < 3 else 2)
        if phase < 3:
            draw.line(points[:4], fill=colors["R"] if phase else colors["o"])
            draw.point(points[1], fill=colors["u"])


def draw_wave(draw, center, phase, outer_radius, inner_radius, colors):
    x, y = center
    depth = max(3, round(outer_radius * 0.48))
    box = (x - outer_radius, y - depth, x + outer_radius, y + depth)
    if phase < 3:
        floor_ring(draw, center, outer_radius, colors["r"], 5)
        draw.arc(box, 9, 173, fill=colors["R"], width=4)
        draw.arc((box[0] + 1, box[1] + 1, box[2] - 1, box[3] - 1), 16, 167,
                 fill=colors["t" if phase == 1 else "o"], width=2)
        floor_ring(draw, center, inner_radius, colors["R" if phase < 2 else "r"], 2)
    elif phase == 3:
        floor_ring(draw, center, inner_radius, colors["r"], 2)
        for start, end in ((9, 67), (78, 134), (144, 174), (203, 244), (286, 342)):
            draw.arc(box, start, end, fill=colors["R"], width=3)
    else:
        floor_ring(draw, center, inner_radius, colors["c"], 2)
        for start, end in ((11, 42), (48, 74), (83, 133), (142, 174), (209, 239), (282, 325)):
            draw.arc(box, start, end, fill=colors["r"], width=2)


def draw_debris(draw, center, phase, height, colors, spread=1):
    x, y = center
    for i, (dx, dy, reach, size) in enumerate(RUBBLE):
        offset = round(spread * dx * (3 + phase) / 5)
        lift = round(height * reach / 37)
        tx, ty = x + offset, y + dy - lift
        if phase < 4 or i % 2:
            tip = ty - size - (i % 3)
            draw.polygon([(tx - size, ty + 1), (tx - 1, tip), (tx + size, tip + 3),
                          (tx + size, ty + size - 1), (tx + 1, ty + size)],
                         fill=colors["K" if phase < 4 else "r"])
            if phase < 4:
                draw.polygon([(tx - size + 1, ty + 1), (tx - 1, tip + 1), (tx + size - 1, tip + 3),
                              (tx + 1, ty + size - 1)], fill=colors["p" if i % 3 == 1 else "i"])
                if size >= 3 and phase < 3:
                    draw.line((tx - 1, tip + 3, tx + size - 2, tip + 4),
                              fill=colors["f" if i % 2 else "t"])
        if phase < 2 and i % 2 == 0:
            draw.line((tx - 1, ty + size + 4, tx - 2, ty + size + 6), fill=colors["R"])


def draw_burst(draw, x, y, colors):
    outer = ((-12, 0), (-7, -2), (-9, -11), (-4, -8), (0, -14), (3, -7),
             (10, -11), (8, -3), (13, 0), (7, 3), (-5, 4))
    inner = ((-7, 0), (-3, -2), (-4, -6), (0, -4), (2, -9), (4, -4),
             (7, -6), (5, -1), (8, 0), (3, 2), (-3, 2))
    draw.polygon([(x + dx, y + dy) for dx, dy in outer], fill=colors["R"])
    draw.polygon([(x + dx, y + dy) for dx, dy in inner], fill=colors["t"])
    draw.line((x - 4, y, x + 5, y - 1), fill=colors["F"], width=2)


def make_ground(meta, impact_points, colors, index):
    size = meta["frameWidth"], meta["frameHeight"]
    back, front = Image.new("RGBA", size), Image.new("RGBA", size)
    center = tuple(meta["anchor"])
    warning = meta["warning"]
    wave = meta["shockwave"]
    phase = index - wave["firstFrame"]
    x, y = center
    points = [(x + px - meta["origin"][0], y + py - meta["origin"][1]) for px, py in impact_points]
    if warning["firstFrame"] <= index < wave["firstFrame"]:
        draw_warning(ImageDraw.Draw(back), center, meta["footprint"]["radius"], [px for px, py in points],
                     index - warning["firstFrame"], colors)
    elif 0 <= phase < wave["frames"]:
        outer_radius, inner_radius, height = SHOCKWAVE[phase]
        background = ImageDraw.Draw(back)
        foreground = ImageDraw.Draw(front)
        draw_cracks(background, center, phase, colors)
        if phase == 0:
            for hx, hy in points:
                draw_burst(foreground, hx, hy, colors)
        draw_wave(background, center, phase, outer_radius, inner_radius, colors)
        draw_debris(foreground, center, phase, height, colors)
    return back, front


def export_pulse(atlas_path, colors):
    pulse = read_atlas(atlas_path)["pulse"]
    width, height = pulse["frameWidth"], pulse["frameHeight"]
    center = tuple(pulse["anchor"])
    warning, shockwave = pulse["warning"], pulse["shockwave"]
    if (warning["frames"] != 2 or shockwave["frames"] != len(PULSE_RADII)
            or pulse["footprint"]["radius"] != PULSE_RADII[-1][0]):
        raise ValueError("The pulse atlas must match its warning and ring poses.")
    sheet = Image.new("RGBA", (width * pulse["columns"], 2 * height))
    for i, phase in enumerate((0, 3), start=warning["firstFrame"]):
        frame = Image.new("RGBA", (width, height))
        draw_warning(ImageDraw.Draw(frame), center, pulse["footprint"]["radius"], [center[0]], phase, colors)
        sheet.paste(frame, (width * i, 0))
    for phase, (outer, inner, rise) in enumerate(PULSE_RADII):
        floor = Image.new("RGBA", (width, height))
        debris = Image.new("RGBA", (width, height))
        floor_pen, debris_pen = ImageDraw.Draw(floor), ImageDraw.Draw(debris)
        draw_cracks(floor_pen, center, phase, colors, spread=0.6)
        draw_wave(floor_pen, center, phase, outer, inner, colors)
        if phase == 0:
            draw_burst(debris_pen, *center, colors)
        draw_debris(debris_pen, center, phase, rise, colors, spread=0.5)
        x = (shockwave["firstFrame"] + phase) * width
        sheet.paste(floor, (x, 0))
        sheet.paste(debris, (x, height))
    sheet.save(atlas_path.parent / pulse["sheet"])


def save_preview(path, spec, actors, ground, palette):
    preview = spec["previewScene"]
    size = tuple(preview["size"])
    body_x, body_y = preview["bodyOffset"]
    x, y = spec["anchor"]
    room = Image.new("RGBA", size, (*PREVIEW_BACKGROUND, 255))
    ImageDraw.Draw(room).ellipse((body_x + x - 26, body_y + y - 6, body_x + x + 26, body_y + y + 4),
                                fill=(*PREVIEW_SHADOW, 255))
    effects = spec["groundEffects"]
    gx, gy = effects["origin"]
    ax, ay = effects["anchor"]
    placement = body_x + gx - ax, body_y + gy - ay
    frames = []
    for actor, (floor, debris) in zip(actors, ground, strict=True):
        scene = room.copy()
        scene.alpha_composite(floor, placement)
        scene.alpha_composite(actor, (body_x, body_y))
        scene.alpha_composite(debris, placement)
        frames.append(indexed_preview(scene, palette, preview["scale"]))
    delays = [pose["durationMs"] for pose in spec["poses"]]
    delays[-1] += preview["holdMs"]
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=delays, loop=0, optimize=False)


def export(root):
    spec = read_atlas(root / "atlas.json")
    cols, rows = spec["columns"], spec["rows"]
    width, height = spec["frameWidth"], spec["frameHeight"]
    poses = spec["poses"]
    durations = [pose["durationMs"] for pose in poses]
    floor = spec["groundEffects"]
    if (cols * rows != spec["frames"] or len(poses) != spec["frames"]
            or sum(durations) != spec["totalDurationMs"] or any(delay <= 0 or delay % 10 for delay in durations)):
        raise ValueError("Slam frames, sheet size and duration must agree.")
    impact = spec["impactFrame"]
    if poses[impact]["phase"] != "impact" or sum(durations[:impact]) != spec["impactAtMs"]:
        raise ValueError("The impact frame must start when the hit occurs.")
    for key in ("warning", "shockwave"):
        effect = floor[key]
        first, end = effect["firstFrame"], effect["firstFrame"] + effect["frames"]
        if effect["startAtMs"] != sum(durations[:first]) or effect["durationMs"] != sum(durations[first:end]):
            raise ValueError(f"{key} timing must follow the poses.")
    if (floor["warning"]["firstFrame"] + floor["warning"]["frames"] != impact
            or floor["shockwave"]["firstFrame"] != impact
            or floor["shockwave"]["frames"] != len(SHOCKWAVE)
            or floor["footprint"]["radius"] != SHOCKWAVE[-1][0]):
        raise ValueError("The marked area and ring must match the impact.")

    palette = boss_palette(read_atlas(root.parent / "atlas.json"))
    hover_path = root / spec["hoverAtlas"]
    hover = read_atlas(hover_path)
    with Image.open(hover_path.parent / hover["sheet"]) as image:
        hover_sheet = image.convert("RGBA")

    frame_w, frame_h = floor["frameWidth"], floor["frameHeight"]
    art = Image.new("RGBA", (cols * width, rows * height))
    effects = Image.new("RGBA", (cols * frame_w, rows * frame_h * len(floor["layerOrder"])))
    actors, ground = [], []
    for i, (pose, arms) in enumerate(zip(poses, ARM_CURVES, strict=True)):
        src = hover_base(hover_sheet, hover, pose["hoverFrame"])
        actor = make_boss(src, pose, arms, (width, height), palette)
        layers = make_ground(floor, spec["impactPoints"], palette, i)
        col, row = i % cols, i // cols
        art.paste(actor, (col * width, row * height))
        for level, layer in enumerate(layers):
            bound = layer.getbbox()
            if bound and (bound[0] == 0 or bound[1] == 0 or bound[2] == frame_w or bound[3] == frame_h):
                raise ValueError(f"Floor effect {i} reaches its frame edge.")
            effects.paste(layer, (col * frame_w, (row + level * rows) * frame_h))
        actors.append(actor)
        ground.append(layers)

    impact_pose = actors[impact]
    for x, y in spec["impactPoints"]:
        hand = impact_pose.crop((x - 4, y - 7, x + 5, y + 3))
        contact = hand.getbbox()
        if not contact or contact[3] != 8:
            raise ValueError("A hand misses its marked point on the floor.")
    art.save(root / spec["sheet"])
    effects.save(root / floor["sheet"])
    save_preview(root / spec["preview"], spec, actors, ground, palette)
    pattern_atlas = root / floor["patternAtlas"]
    export_pulse(pattern_atlas, palette)
    run_path(str(root.parents[1] / "export-slam-patterns.py"))["export"](pattern_atlas)


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
