from itertools import accumulate
from pathlib import Path
import sys

from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from front_motion import (INK, PREVIEW_BACKGROUND, PREVIEW_SHADOW, boss_palette, hover_base,
                          make_boss, read_atlas, seal_and_check)


# Two control points and a wrist for each continuous shoulder-to-wrist curve.
ARM_CURVES = (
    None,
    (((32, 84), (25, 92), (23, 99)), ((96, 85), (103, 93), (105, 100))),
    (((28, 85), (24, 100), (34, 92)), ((100, 87), (104, 101), (94, 93))),
    (((29, 85), (28, 98), (45, 86)), ((99, 87), (100, 99), (83, 87))),
    (((30, 85), (31, 97), (46, 87)), ((98, 87), (97, 98), (82, 88))),
    (((32, 89), (32, 103), (49, 91)), ((96, 90), (96, 104), (79, 92))),
    (((31, 87), (23, 85), (15, 90)), ((97, 87), (105, 84), (113, 89))),
    (((31, 86), (23, 95), (19, 101)), ((98, 87), (106, 94), (110, 100))),
    None,
)

PROJECTILE_GRID = (
    "........................",
    "........................",
    "...............KK.......",
    "...........KKKKKKK......",
    "........KKKiiiiiibKK....",
    ".....KKKiiFFFFiibbbKK...",
    "...KKiiirRFFFFFFFFbK....",
    "..KKpFFFrribpppqqbbK....",
    "..KbbbiiKrrKiiiiibbK....",
    "...KbbbKiKKrRiibbbK.....",
    "....KKbKbiKKrribbK......",
    "......KKbbiKRRRKK.......",
    ".......KbbbKrrK.........",
    "........KbbKKK..........",
    ".........KKKK...........",
    "........................",
    "........................",
    "........................",
)

def draw_charge_bits(scene, x, y, charge, palette):
    if not charge:
        return
    draw = ImageDraw.Draw(scene)
    for dx, dy in ((-15, 3), (14, -5), (-13, -8), (18, 7))[:charge]:
        draw.line((x + dx, y + dy, x + dx + 1, y + dy - 1), fill=palette["a"])
        if charge >= 3:
            draw.point((x + dx, y + dy), fill=palette["u"])


def charge_frame(card, mirrored_card, palette, effect, projectile_anchor, pose):
    size = effect["width"], effect["height"]
    frame = Image.new("RGBA", size)
    if not pose["glow"]:
        return frame
    x, y = effect["anchor"]
    left, top = x - projectile_anchor[0], y - projectile_anchor[1]
    spread = pose["spread"]
    if spread:
        frame.alpha_composite(card, (left - spread, top + 6))
        frame.alpha_composite(mirrored_card, (left + spread, top + 6))
    frame.alpha_composite(card, (left, top))
    draw_charge_bits(frame, x, y, pose["glow"], palette)
    return frame


def render(root):
    spec = read_atlas(root / "atlas.json")
    boss = read_atlas(root.parent / "atlas.json")
    hover_path = root / spec["hoverAtlas"]
    hover = read_atlas(hover_path)
    cols, rows = spec["columns"], spec["rows"]
    width, height = spec["frameWidth"], spec["frameHeight"]
    size = width, height
    phases = spec["poses"]
    delays = [pose["durationMs"] for pose in phases]
    effects = spec["chargeEffect"]
    effect_size = effects["width"], effects["height"]
    if (len(phases) != cols * rows or len(phases) != spec["frames"]
            or len(effects["poses"]) != len(phases)
            or sum(delays) != spec["totalDurationMs"] or any(ms <= 0 or ms % 10 for ms in delays)):
        raise ValueError("Attack or charge sheet dimensions and timing must match the poses.")
    release = spec["releaseFrame"]
    if not (0 <= release < len(phases)) or phases[release]["phase"] != "release" or sum(delays[:release]) != spec["releaseAtMs"]:
        raise ValueError("Projectile release does not match the attack timeline.")
    if spec["origin"] != effects["origin"]:
        raise ValueError("Charge effect and projectile release must use the same origin.")
    palette = boss_palette(boss)
    sheet = Image.new("RGBA", (width * cols, height * rows))
    actors = []
    with Image.open(hover_path.parent / hover["sheet"]) as image:
        hover_sheet = image.convert("RGBA")
    for index, (pose, arms) in enumerate(zip(phases, ARM_CURVES, strict=True)):
        base = hover_base(hover_sheet, hover, pose["hoverFrame"])
        actor = make_boss(base, pose, arms, size, palette)
        sheet.paste(actor, (index % cols * width, index // cols * height))
        actors.append(actor)
    projectile = spec["projectile"]
    if len(PROJECTILE_GRID) != projectile["height"] or any(len(row) != projectile["width"] for row in PROJECTILE_GRID):
        raise ValueError("Paper grid does not match the projectile size.")
    card = Image.new("RGBA", (projectile["width"], projectile["height"]))
    card.putdata([palette[token] if token != "." else (0, 0, 0, 0) for row in PROJECTILE_GRID for token in row])
    seal_and_check(card, palette[INK], "paper projectile")
    mirrored_card = card.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
    sheet.save(root / spec["sheet"])
    card.save(root / projectile["file"])

    effect_frames = [
        charge_frame(card, mirrored_card, palette, effects, projectile["anchor"], pose)
        for pose in effects["poses"]
    ]
    effect_sheet = Image.new("RGBA", (effect_size[0] * cols, effect_size[1] * rows))
    for index, frame in enumerate(effect_frames):
        effect_sheet.paste(frame, (index % cols * effect_size[0], index // cols * effect_size[1]))
    effect_sheet.save(root / effects["sheet"])

    scenes = []
    preview = spec["previewScene"]
    scene_width, scene_height = preview["size"]
    left, top = (scene_width - width) // 2, 6
    origin_x, origin_y = spec["origin"]
    x, y = left + origin_x, top + origin_y
    cx, floor = left + width // 2, top + spec["anchor"][1] + 6
    shadow = Image.new("RGBA", (scene_width, scene_height), (*PREVIEW_BACKGROUND, 255))
    ImageDraw.Draw(shadow).ellipse((cx - 23, floor - 3, cx + 23, floor + 2), fill=(*PREVIEW_SHADOW, 255))
    # Give every frame the same exact colors, even where cloth and background tones are close.
    preview_colors = [PREVIEW_BACKGROUND, PREVIEW_SHADOW, *(color[:3] for color in palette.values())]
    color_indices = {color: index for index, color in enumerate(preview_colors)}
    gif_palette = [channel for color in preview_colors for channel in color]

    first_centers = projectile["emissionOffsets"]
    motion = projectile["aimVectors"]
    variants = (card, card, mirrored_card)
    times = [0, *accumulate(delays)]
    release_at = times[release]
    step_ms = preview["stepMs"]
    preview_times = sorted(set(times) | set(range(release_at, times[-1], step_ms)))
    preview_delays = []
    for start, end in zip(preview_times, preview_times[1:]):
        index = next(i for i, limit in enumerate(times[1:]) if start < limit)
        scene = shadow.copy()
        scene.alpha_composite(actors[index], (left, top))
        scene.alpha_composite(effect_frames[index], (x - effects["anchor"][0], y - effects["anchor"][1]))
        if start >= release_at:
            age = start - release_at
            distance = age * preview["projectileSpeedPxPerSecond"] / 1000
            for aim, offset, variant in zip(motion, first_centers, variants, strict=True):
                shot_left = x + offset[0] + round(distance * aim[0]) - projectile["anchor"][0]
                shot_top = y + offset[1] + round(distance * aim[1]) - projectile["anchor"][1]
                scene.alpha_composite(variant, (shot_left, shot_top))
            if age < 60:
                draw_charge_bits(scene, x, y, 4, palette)
        indexed = Image.new("P", scene.size)
        indexed.putpalette(gif_palette)
        indexed.putdata([color_indices[color] for color in scene.convert("RGB").getdata()])
        scenes.append(indexed.resize((scene_width * 3, scene_height * 3), Image.Resampling.NEAREST))
        preview_delays.append(end - start)
    preview_delays[-1] += preview["holdMs"]
    scenes[0].save(root / spec["preview"], save_all=True, append_images=scenes[1:],
                   duration=preview_delays, loop=0, optimize=False)


if __name__ == "__main__":
    render(Path(__file__).resolve().parent)
