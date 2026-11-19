import json
from pathlib import Path

from PIL import Image


# Torso rows absorb the hood dip above the feet. Each list starts with idle, then walk 0–3.
IMPACT_ROWS = {
    "down": ((39, 40, 41, 42, 47), (39, 40, 41, 42, 44), (40, 41, 42, 43, 45),
             (39, 40, 41, 42, 44), (40, 41, 42, 43, 45)),
    "left": ((37, 38, 40, 41, 44), (37, 38, 39, 40, 50), (38, 39, 41, 42, 45),
             (37, 38, 39, 40, 50), (38, 39, 40, 41, 44)),
    "right": ((37, 38, 39, 40, 43), (37, 38, 39, 41, 45), (38, 39, 40, 41, 44),
              (37, 38, 39, 40, 43), (38, 39, 40, 41, 51)),
    "up": ((37, 39, 40, 42, 43), (37, 39, 41, 48, 50), (38, 40, 41, 43, 44),
           (37, 39, 41, 43, 50), (38, 40, 41, 42, 44)),
}
RECOIL_ROWS = {
    "down": ((39, 47), (39, 43), (40, 42), (39, 43), (40, 44)),
    "left": ((38, 44), (38, 40), (39, 45), (38, 40), (39, 42)),
    "right": ((38, 43), (38, 45), (39, 44), (38, 43), (39, 41)),
    "up": ((38, 43), (38, 48), (39, 44), (38, 41), (39, 42)),
}
SIDE_RECOIL = {"left": 2, "right": -2}
INK = (10, 15, 30, 255)
FACE_ORIGINS = {"down": (24, 22), "left": (19, 22), "right": (40, 21)}
FACE_COLORS = {"K": INK, "F": (255, 237, 216, 255), "R": (111, 42, 62, 255)}
BACK_OUTLINE = {0: ((41, 52), (41, 53)), 2: ((41, 53), (41, 54)), 4: ((41, 54),)}


def read_atlas(path):
    return json.loads(path.read_text(encoding="utf-8"))


def paint_expression(frame, grid, left, top):
    for y, row in enumerate(grid, top):
        for x, token in enumerate(row, left):
            if token != ".":
                if frame.getpixel((x, y)) not in (INK, FACE_COLORS["F"], (220, 193, 171, 255)):
                    raise ValueError(f"Expression at ({x}, {y}) leaves the face.")
                frame.putpixel((x, y), FACE_COLORS[token])


def flinch(base, cuts, hood_height, shift_x):
    frame = Image.new("RGBA", base.size)
    dest_y = len(cuts)
    for y in range(base.height):
        if y in cuts:
            continue
        row = base.crop((0, y, base.width, y + 1))
        frame.paste(row, (shift_x if y < hood_height else 0, dest_y))
        dest_y += 1
    return frame


def save_preview(path, walking, impact_at, delays, frames, reactions):
    step_ms = walking["frameDurationMs"]
    cycle = walking["columns"] * step_ms
    bounce_at = impact_at + delays[0]
    recover_at = bounce_at + delays[1]
    moments = sorted(set(range(0, cycle * 2 + 1, step_ms)) | {impact_at, bounce_at, recover_at})
    previews, durations = [], []
    for start, end in zip(moments, moments[1:]):
        step = 1 + start // step_ms % walking["columns"]
        poses = frames
        if impact_at <= start < bounce_at:
            poses = reactions[0]
        elif bounce_at <= start < recover_at:
            poses = reactions[1]
        scene = Image.new("RGBA", (288, 144), "#282734")
        for row, facing in enumerate(poses):
            x, y = 4 + row % 2 * 72, 4 + row // 2 * 72
            scene.alpha_composite(facing[0], (x, y))
            scene.alpha_composite(facing[step], (x + 144, y))
        previews.append(scene.resize((1152, 576), Image.Resampling.NEAREST))
        durations.append(end - start)
    previews[0].save(path, save_all=True, append_images=previews[1:], duration=durations, loop=0)


def export(root):
    atlas = read_atlas(root / "atlas.json")
    walk_path = root / atlas["walkAtlas"]
    walk = read_atlas(walk_path)
    width, height = atlas["frameWidth"], atlas["frameHeight"]
    phases = atlas["poses"]
    delays = [pose["durationMs"] for pose in phases]
    sheet = Image.new("RGBA", (width * atlas["columns"], height * atlas["rows"]))
    directions = sorted(atlas["animations"], key=lambda name: atlas["animations"][name]["row"])
    frames = []
    reactions = [[] for _ in phases]
    for row, direction in enumerate(directions):
        names = [walk["idle"][direction], *(entry["file"] for entry in walk["animations"][direction]["frames"])]
        bases = [Image.open(walk_path.parent / name).convert("RGBA") for name in names]
        if len(bases) != len(IMPACT_ROWS[direction]) or any(frame.size != (width, height) for frame in bases):
            raise ValueError(f"Invalid movement frames for {direction}.")
        frames.append(bases)

        origin = FACE_ORIGINS.get(direction)
        expressions = []
        if origin is not None:
            source = root / "source" / f"{direction}.grid.txt"
            expressions = [grid.splitlines() for grid in source.read_text(encoding="ascii").strip().split("\n\n")]
            if len(expressions) != len(phases):
                raise ValueError(f"{source.name} must include an expression for each phase.")

        for phase, pose in enumerate(phases):
            torso_rows = (IMPACT_ROWS, RECOIL_ROWS)[phase][direction]
            shift_x = SIDE_RECOIL.get(direction, 0) if phase == 0 else 0
            result = []
            columns = [pose["idleColumn"], *pose["walkColumns"]]
            for index, (col, base) in enumerate(zip(columns, bases, strict=True)):
                bob = max(0, index - 1) % 2
                cuts = torso_rows[index]
                sprite = flinch(base, cuts, 37 + bob, shift_x)
                if expressions:
                    left, top = origin
                    paint_expression(sprite, expressions[phase], left + shift_x, top + bob + len(cuts))
                if direction == "up":
                    for point in BACK_OUTLINE.get(index, ()):
                        sprite.putpixel(point, INK)
                result.append(sprite)
                sheet.paste(sprite, (col * width, row * height))
            reactions[phase].append(result)

    sheet.save(root / atlas["sheet"])
    # Start partway through walk frame 2 so the next footfall happens during the flinch.
    impact_at = 3 * walk["frameDurationMs"] - 50
    save_preview(root / atlas["preview"], walk, impact_at, delays, frames, reactions)


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
