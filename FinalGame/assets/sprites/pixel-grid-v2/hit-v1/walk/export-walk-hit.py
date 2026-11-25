import json
from pathlib import Path

from PIL import Image, ImageColor


# Remove these two torso rows as the hood dips. The arms stay attached and feet keep their coordinates.
CROUCH_ROWS = {
    "down": ((44, 46), (45, 47), (44, 46), (45, 47)),
    "left": ((42, 44), (42, 45), (41, 44), (42, 45)),
    "right": ((41, 43), (43, 47), (42, 46), (43, 45)),
    "up": ((44, 46), (45, 47), (44, 46), (45, 47)),
}
FACE_REGIONS = {
    "down": (25, 25, 44, 35),
    "left": (20, 25, 25, 34),
    "right": (41, 24, 46, 34),
}
UP_OUTLINE = {1: ((41, 53), (41, 54)), 3: ((41, 54),)}


def read_atlas(path):
    return json.loads(path.read_text(encoding="utf-8"))


def read_expressions(frame_source, region, palette):
    left, top, right, bottom = region
    grids = frame_source.read_text(encoding="ascii").split("\n\n")
    expressions = []
    for pose, dip in enumerate((2, 1)):
        rows = grids[pose].splitlines()
        pixels = "".join(row[left:right] for row in rows[top + dip:bottom + dip])
        expression = Image.new("RGBA", (right - left, bottom - top))
        # The standing impact pose has a warmer skin color. Recover the regular skin tone.
        expression.putdata([palette["F" if token == "P" else token] for token in pixels])
        expressions.append(expression)
    return expressions


def crouch(frame, removed):
    result = Image.new("RGBA", frame.size)
    next_y = len(removed)
    for y in range(frame.height):
        if y in removed:
            continue
        result.paste(frame.crop((0, y, frame.width, y + 1)), (0, next_y))
        next_y += 1
    return result


def save_preview(path, walks, reactions, walk_ms, impact_ms, recoil_ms, flash_colors):
    steps = len(walks[0])
    hit_at = 2 * walk_ms + 40
    recoil_at = hit_at + impact_ms
    recover_at = recoil_at + recoil_ms
    timeline = sorted(set(range(0, steps * walk_ms * 2 + 1, walk_ms)) | {hit_at, recoil_at, recover_at})
    frames, delays = [], []
    for start, end in zip(timeline, timeline[1:]):
        step = start // walk_ms % steps
        canvas = Image.new("RGBA", (144, 144), "#282734")
        for row, walk in enumerate(walks):
            frame = walk[step]
            if hit_at <= start < recoil_at:
                impact = reactions[row][0][step]
                frame = Image.new("RGBA", impact.size)
                frame.putdata([flash_colors.get(color, color) for color in impact.getdata()])
            elif recoil_at <= start < recover_at:
                frame = reactions[row][1][step]
            canvas.alpha_composite(frame, (4 + row % 2 * 72, 4 + row // 2 * 72))
        frames.append(canvas.resize((576, 576), Image.Resampling.NEAREST))
        delays.append(end - start)
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=delays, loop=0)


def export(root):
    atlas = read_atlas(root / "atlas.json")
    walk_atlas_path = root / atlas["walkAtlas"]
    walk_atlas = read_atlas(walk_atlas_path)
    standing = read_atlas(root.parent / "atlas.json")
    palette = {symbol: ImageColor.getcolor(color, "RGBA") for symbol, color in standing["palette"].items()}
    flash_colors = {palette[normal]: palette[flash] for normal, flash in zip("NSHBFf", "jquvPt")}
    width, height = atlas["frameWidth"], atlas["frameHeight"]
    sheet = Image.new("RGBA", (width * atlas["columns"], height * atlas["rows"]))
    walks, reactions = [], []
    ordered = sorted(atlas["animations"], key=lambda direction: atlas["animations"][direction]["row"])
    for row, direction in enumerate(ordered):
        base_frames = walk_atlas["animations"][direction]["frames"]
        walk = [Image.open(walk_atlas_path.parent / frame["file"]).convert("RGBA") for frame in base_frames]
        if any(frame.size != (width, height) for frame in walk):
            raise ValueError(f"Invalid walking frame size for {direction}.")
        walks.append(walk)
        direction_reactions = []
        region = FACE_REGIONS.get(direction)
        if region:
            source = root.parent / standing["animations"][direction]["source"]
            expressions = read_expressions(source, region, palette)

        for phase, pose in enumerate(atlas["poses"][:2]):
            phase_frames = []
            for step, base_frame in enumerate(walk):
                removed = CROUCH_ROWS[direction][step][phase:]
                frame = crouch(base_frame, removed)
                if region:
                    left, top, _, _ = region
                    frame.paste(expressions[phase], (left, top + step % 2 + len(removed)))
                if direction == "up":
                    for point in UP_OUTLINE.get(step, ()):
                        frame.putpixel(point, palette["K"])
                phase_frames.append(frame)
                sheet.paste(frame, ((pose["firstColumn"] + step) * width, row * height))
            direction_reactions.append(phase_frames)
        reactions.append(direction_reactions)

    sheet.save(root / atlas["sheet"])
    impact, recoil = atlas["poses"][:2]
    save_preview(root / atlas["preview"], walks, reactions, walk_atlas["frameDurationMs"],
                 impact["durationMs"], recoil["durationMs"], flash_colors)


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
