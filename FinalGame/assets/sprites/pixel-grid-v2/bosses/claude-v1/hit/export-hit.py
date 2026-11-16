import sys
from pathlib import Path

from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from front_motion import (PREVIEW_BACKGROUND, PREVIEW_SHADOW, boss_palette, hover_base,
                          indexed_preview, lift_head, make_boss, read_atlas)


# Native pixel spans within the eye and its lids. The star rays keep their original shading.
EYE_SPANS = {
    "impact": (
        (60, 31, "vvaavvc"),
        (59, 32, "KKrRRRRrKK"),
        (58, 33, "rRtutFFFFutRr"),
        (57, 34, "crRtufFFuftRrc"),
        (58, 35, "KcrrRttRrrcKK"),
        (59, 36, "vccKKKKKcva"),
        (61, 37, "vvcccv"),
    ),
    "settle": (
        (61, 31, "avvccv"),
        (59, 32, "vccKKKKccv"),
        (62, 33, "KKrRRKK"),
        (62, 34, "KrrttrK"),
        (64, 35, "KrrKK"),
    ),
}


def paint_lids(base, phase, palette):
    for left, y, span in EYE_SPANS.get(phase, ()):
        for x, symbol in enumerate(span, start=left):
            if not base.getpixel((x, y))[3]:
                raise ValueError("The eye detail leaves the head silhouette.")
            base.putpixel((x, y), palette[symbol])


def save_preview(path, atlas, actors, palette):
    width, height = actors[0].size
    room = Image.new("RGBA", (width, height + 10), (*PREVIEW_BACKGROUND, 255))
    x, y = atlas["anchor"]
    ImageDraw.Draw(room).ellipse((x - 20, y + 5, x + 20, y + 10), fill=(*PREVIEW_SHADOW, 255))
    preview = atlas["previewScene"]
    frames = []
    for actor in [actors[-1], *actors]:
        frame = room.copy()
        frame.alpha_composite(actor)
        frames.append(indexed_preview(frame, palette, preview["scale"]))
    durations = [preview["idleHoldMs"], *(pose["durationMs"] for pose in atlas["poses"])]
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=durations, loop=0, optimize=False)


def export(root):
    atlas = read_atlas(root / "atlas.json")
    poses = atlas["poses"]
    if len(poses) != atlas["frames"] or atlas["columns"] != len(poses) or atlas["rows"] != 1:
        raise ValueError("The hit atlas must contain one strip of poses.")
    durations = [pose["durationMs"] for pose in poses]
    if sum(durations) != atlas["totalDurationMs"] or any(delay <= 0 or delay % 10 for delay in durations):
        raise ValueError("The pose timing must match the hit atlas.")

    hover_path = root / atlas["hoverAtlas"]
    hover = read_atlas(hover_path)
    palette = boss_palette(read_atlas(root.parent / "atlas.json"))
    with Image.open(hover_path.parent / hover["sheet"]) as image:
        hover_sheet = image.convert("RGBA")

    width, height = atlas["frameWidth"], atlas["frameHeight"]
    sheet = Image.new("RGBA", (width * len(poses), height))
    actors = []
    for index, pose in enumerate(poses):
        base = hover_base(hover_sheet, hover, pose["hoverFrame"])
        paint_lids(base, pose["phase"], palette)
        head = lift_head(base, pose["headLift"], include_ray_tips=True)
        actor = make_boss(head, dict(pose, eye=0), None, (width, height), palette)
        sheet.paste(actor, (index * width, 0))
        actors.append(actor)
    sheet.save(root / atlas["sheet"])
    save_preview(root / atlas["preview"], atlas, actors, palette)


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
