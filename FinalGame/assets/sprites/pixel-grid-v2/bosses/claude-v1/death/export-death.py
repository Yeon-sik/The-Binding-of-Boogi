import sys
from pathlib import Path

from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from front_motion import (PREVIEW_BACKGROUND, PREVIEW_SHADOW, boss_palette,
                          indexed_preview, read_atlas)


def read_pose(path, size, palette):
    width, height = size
    rows = path.read_text(encoding="ascii").splitlines()
    if len(rows) != height or any(len(row) != width for row in rows):
        raise ValueError(f"{path.name} does not match the death frame dimensions.")

    paint = {".": (0, 0, 0, 0), **palette}
    frame = Image.new("RGBA", size)
    try:
        frame.putdata([paint[symbol] for row in rows for symbol in row])
    except KeyError as error:
        raise ValueError(f"{path.name} uses an unknown palette symbol.") from error

    bounds = frame.getbbox()
    if bounds is None or bounds[0] < 4 or bounds[1] < 4 or bounds[2] > width - 4 or bounds[3] > height - 4:
        raise ValueError(f"{path.name} is empty or leaves its transparent padding.")
    return frame


def save_preview(root, atlas, actors, palette, durations):
    preview = atlas["previewScene"]
    hover_path = root / atlas["hoverAtlas"]
    hover = read_atlas(hover_path)
    width, height = actors[0].size
    idle_index = preview["hoverFrame"]
    x = idle_index % hover["columns"] * width
    y = idle_index // hover["columns"] * height
    with Image.open(hover_path.parent / hover["sheet"]) as sheet:
        idle = sheet.crop((x, y, x + width, y + height)).convert("RGBA")

    room = Image.new("RGBA", (width, height), (*PREVIEW_BACKGROUND, 255))
    x, y = atlas["anchor"]
    ImageDraw.Draw(room).ellipse((x - 39, y - 4, x + 39, y + 5), fill=(*PREVIEW_SHADOW, 255))
    frames = []
    for actor in [idle, *actors]:
        scene = room.copy()
        scene.alpha_composite(actor)
        frames.append(indexed_preview(scene, palette, preview["scale"]))
    delays = [preview["idleHoldMs"], *durations]
    delays[-1] += preview["finalHoldMs"]
    frames[0].save(root / atlas["preview"], save_all=True, append_images=frames[1:],
                   duration=delays, loop=0, optimize=False)


def export(root):
    atlas = read_atlas(root / "atlas.json")
    poses = atlas["poses"]
    durations = [pose["durationMs"] for pose in poses]
    if not poses or len(poses) != atlas["frames"] or atlas["columns"] != len(poses) or atlas["rows"] != 1:
        raise ValueError("The death atlas must contain one strip of poses.")
    if sum(durations) != atlas["totalDurationMs"] or any(delay <= 0 or delay % 10 for delay in durations):
        raise ValueError("The pose timing must match the death atlas.")

    width, height = atlas["frameWidth"], atlas["frameHeight"]
    palette = boss_palette(read_atlas(root.parent / "atlas.json"))
    actors = [read_pose(root / pose["source"], (width, height), palette) for pose in poses]
    sheet = Image.new("RGBA", (width * len(actors), height))
    for index, actor in enumerate(actors):
        sheet.paste(actor, (index * width, 0))

    sheet.save(root / atlas["sheet"])
    save_preview(root, atlas, actors, palette, durations)


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
