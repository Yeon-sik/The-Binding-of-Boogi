import json
from argparse import ArgumentParser
from bisect import bisect_right
from itertools import accumulate
from pathlib import Path

from PIL import Image, ImageDraw


BACKGROUND = (42, 46, 52)
SHADOW = (31, 35, 43)


def read_atlas(path):
    return json.loads(path.read_text(encoding="utf-8"))


def read_cells(path, spec, columns, rows, layers=1):
    width, height = spec["frameWidth"], spec["frameHeight"]
    with Image.open(path) as source:
        if source.size != (width * columns, height * rows * layers):
            raise ValueError(f"{path.name} does not match its atlas.")
        sheet = source.convert("RGBA")
    frames = []
    for y in range(0, height * rows, height):
        for x in range(0, sheet.width, width):
            upper = sheet.crop((x, y, x + width, y + height))
            lower = None
            if layers == 2:
                layer_y = y + height * rows
                lower = sheet.crop((x, layer_y, x + width, layer_y + height))
            frames.append((upper, lower))
    return frames


def repeatable_effects(folder, source, atlas, ground):
    pulse = atlas.get("pulse", ground)
    warning, wave = pulse["warning"], pulse["shockwave"]
    if "pulse" in atlas:
        cells = read_cells(folder / pulse["sheet"], pulse, pulse["columns"], 1, len(pulse["layerOrder"]))
        start = warning["firstFrame"]
        warning_frames = cells[start:start + warning["frames"]]
        start = wave["firstFrame"]
        wave_frames = cells[start:start + wave["frames"]]
    else:
        warning_frames = read_cells(source / warning["sheet"], pulse, len(warning["source"]), 1)
        wave_frames = read_cells(source / wave["sheet"], pulse, len(wave["source"]), 1)
    return pulse["anchor"], warning_frames, wave_frames


def aim_fan(atlas, directions):
    if atlas["aim"] != [0, 1]:
        raise ValueError("The source fan must aim down.")
    for name, aim in directions.items():
        if tuple(aim) not in ((0, -1), (0, 1), (-1, 0), (1, 0)):
            raise ValueError(f"{name} must have a cardinal aim vector.")

    return {
        name: [
            {
                "delayMs": band["delayMs"],
                "offsets": [(dx * uy + dy * ux, dy * uy - dx * ux) for dx, dy in band["offsets"]],
            }
            for band in atlas["patterns"]["fan"]
        ]
        for name, (ux, uy) in directions.items()
    }


def ordered_events(patterns, impact_at):
    variants = []
    for name, bands in patterns.items():
        events = [(impact_at + band["delayMs"], x, y) for band in bands for x, y in band["offsets"]]
        if not events or min(events) != (impact_at, 0, 0) or len(events) != len({(x, y) for _, x, y in events}):
            raise ValueError(f"{name} needs one initial impact and distinct offsets.")
        if any(time % 10 or time < impact_at for time, _, _ in events):
            raise ValueError(f"{name} wave timing must use whole centiseconds after impact.")
        variants.append((name, sorted(events, key=lambda event: event[2])))
    return variants


def draw_arrow(pen, center, aim, color):
    x, y = center
    dx, dy = aim
    tip_x, tip_y = x + 6 * dx, y + 6 * dy
    pen.line((x - 6 * dx, y - 6 * dy, tip_x, tip_y), fill=color, width=2)
    for side in (-1, 1):
        end_x = tip_x - 4 * dx + side * 4 * dy
        end_y = tip_y - 4 * dy - side * 4 * dx
        pen.line((tip_x, tip_y, end_x, end_y), fill=color, width=2)


def make_room(size, panel_size, panels, shadow_position, label_color, directions):
    room = Image.new("RGBA", size, (*BACKGROUND, 255))
    pen = ImageDraw.Draw(room)
    width, height = panel_size
    sx, sy = shadow_position
    for name, (left, top), _ in panels:
        pen.ellipse((left + sx - 24, top + sy - 3, left + sx + 24, top + sy + 3), fill=(*SHADOW, 255))
        label = left + 14
        if name in directions:
            draw_arrow(pen, (label + 4, top + 18), directions[name], label_color)
        elif name == "plus":
            pen.line((label, top + 14, label + 8, top + 14), fill=label_color, width=2)
            pen.line((label + 4, top + 10, label + 4, top + 18), fill=label_color, width=2)
        elif name == "x":
            pen.line((label, top + 10, label + 8, top + 18), fill=label_color, width=2)
            pen.line((label + 8, top + 10, label, top + 18), fill=label_color, width=2)
        if left:
            pen.line((left, top, left, top + height - 1), fill=(*SHADOW, 255))
        if top:
            pen.line((left, top, left + width - 1, top), fill=(*SHADOW, 255))
    return room


def export(atlas_path):
    atlas_path = Path(atlas_path).resolve()
    folder = atlas_path.parent
    atlas = read_atlas(atlas_path)
    slam_path = folder / atlas["sourceAtlas"]
    source = slam_path.parent
    slam = read_atlas(slam_path)
    ground = slam["groundEffects"]
    impact_at = slam["impactAtMs"]
    warning_at = ground["warning"]["startAtMs"]
    pulse = atlas.get("pulse", ground)
    warning_ms = pulse["warning"]["frameDurationMs"]
    wave_ms = pulse["shockwave"]["frameDurationMs"]
    (ax, ay), warnings, waves = repeatable_effects(folder, source, atlas, ground)
    wave_duration = len(waves) * wave_ms
    actors = [art for art, _ in read_cells(source / slam["sheet"], slam, slam["columns"], slam["rows"])]
    ground_point = ground["origin"] if "origin" in ground else slam["impactPoint"]
    animation_variants = {None: (actors, ground_point)}
    for name, spec in slam.get("variants", {}).items():
        poses = [art for art, _ in read_cells(source / spec["sheet"], slam, slam["columns"], slam["rows"])]
        animation_variants[name] = poses, spec["impactPoint"]
    variant_by_direction = atlas.get("variantByDirection", {})
    center = None
    if atlas.get("centerUsesSourceGround"):
        center = read_cells(source / ground["sheet"], ground, slam["columns"], slam["rows"],
                            len(ground["layerOrder"]))
    spark = None
    if "effect" in slam:
        with Image.open(source / slam["effect"]["file"]) as image:
            spark = image.convert("RGBA")

    directions = atlas.get("directions", {})
    patterns = aim_fan(atlas, directions) if directions else atlas["patterns"]
    variants = ordered_events(patterns, impact_at)
    actor_ends = list(accumulate(pose["durationMs"] for pose in slam["poses"]))
    moments = {0, *actor_ends, *range(warning_at, impact_at, warning_ms)}
    for _, events in variants:
        for emit_at, dx, dy in events:
            if center is None or (dx, dy) != (0, 0):
                moments.update(range(emit_at, emit_at + wave_duration + 1, wave_ms))
    preview = atlas["previewScene"]
    timeline = sorted(moments | {max(moments) + preview["holdMs"]})

    width, height = preview["panelSize"]
    columns = preview.get("panelColumns", len(variants))
    rows = (len(variants) + columns - 1) // columns
    panels = [
        (name, (index % columns * width, index // columns * height), events)
        for index, (name, events) in enumerate(variants)
    ]
    x, y = preview["impactPosition"]
    ground_x, ground_y = ground_point
    body_x, body_y = x - ground_x, y - ground_y
    size = width * columns, height * rows
    paint = {entry["symbol"]: tuple(bytes.fromhex(entry["hex"][1:]))
             for entry in read_atlas(source / "../atlas.json")["palette"]}
    room = make_room(size, (width, height), panels, (body_x + slam["anchor"][0], y + 3),
                     (*paint["g"], 255), directions)
    colors = [BACKGROUND, SHADOW, *paint.values()]
    indices = {color: index for index, color in enumerate(colors)}
    palette = [channel for color in colors for channel in color]
    scale = preview["scale"]
    frames, delays = [], []

    for time, next_time in zip(timeline, timeline[1:]):
        frame = room.copy()
        actor = min(bisect_right(actor_ends, time), len(actors) - 1)
        for name, (left, top), events in panels:
            poses, (impact_x, impact_y) = animation_variants[variant_by_direction.get(name)]
            origin_x = left + body_x + impact_x
            origin_y = top + body_y + impact_y
            front = []
            if center is not None:
                ca, cb = ground["anchor"]
                position = origin_x - ca, origin_y - cb
                floor, debris = center[actor]
                frame.alpha_composite(floor, position)
                front.append((debris, position))
            for emit_at, dx, dy in events:
                if center is not None and (dx, dy) == (0, 0):
                    continue
                position = origin_x + dx - ax, origin_y + dy - ay
                age = time - emit_at
                if age < 0 and time >= warning_at:
                    warning = min((time - warning_at) // warning_ms, len(warnings) - 1)
                    frame.alpha_composite(warnings[warning][0], position)
                elif 0 <= age < wave_duration:
                    floor, debris = waves[age // wave_ms]
                    if debris is not None:
                        frame.alpha_composite(floor, position)
                    else:
                        debris = floor
                    if dy < 0:
                        frame.alpha_composite(debris, position)
                    else:
                        front.append((debris, position))
            frame.alpha_composite(poses[actor], (left + body_x, top + body_y))
            for debris, position in front:
                frame.alpha_composite(debris, position)
            if spark is not None and actor == slam["impactFrame"]:
                sx, sy = slam["effect"]["anchor"]
                frame.alpha_composite(spark, (origin_x - sx, origin_y - sy))

        indexed = Image.new("P", size)
        indexed.putpalette(palette)
        indexed.putdata([indices[color] for color in frame.convert("RGB").getdata()])
        frames.append(indexed.resize((size[0] * scale, size[1] * scale), Image.Resampling.NEAREST))
        delays.append(next_time - time)
    frames[0].save(folder / atlas["preview"], save_all=True, append_images=frames[1:],
                   duration=delays, loop=0, optimize=False)


if __name__ == "__main__":
    parser = ArgumentParser(description="Preview the slam spread from its sprite sheets and timing atlas.")
    parser.add_argument("atlas", type=Path)
    export(parser.parse_args().atlas)
