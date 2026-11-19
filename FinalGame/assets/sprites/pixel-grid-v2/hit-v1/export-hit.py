import json
from pathlib import Path

from PIL import Image, ImageColor


def export(root):
    atlas = json.loads((root / "atlas.json").read_text(encoding="utf-8"))
    width, height = atlas["frameWidth"], atlas["frameHeight"]
    columns, rows = atlas["columns"], atlas["rows"]
    durations = [pose["durationMs"] for pose in atlas["poses"]]
    animations = sorted(atlas["animations"].values(), key=lambda item: item["row"])
    if len(durations) != columns or [item["row"] for item in animations] != list(range(rows)):
        raise ValueError("The atlas does not match the sheet dimensions.")
    if sum(durations) != atlas["totalDurationMs"] or any(ms <= 0 or ms % 10 for ms in durations):
        raise ValueError("Frame durations must be positive multiples of 10 ms and match the total.")

    palette = {symbol: ImageColor.getcolor(color, "RGBA") for symbol, color in atlas["palette"].items()}
    sheet = Image.new("RGBA", (width * columns, height * rows))
    previews = [Image.new("RGBA", (144, 144), "#282734") for _ in durations]
    for animation in animations:
        row = animation["row"]
        source = root / animation["source"]
        poses = source.read_text(encoding="ascii").strip().split("\n\n")
        if len(poses) != columns:
            raise ValueError(f"{source.name} must contain {columns} frames.")
        for col, pose in enumerate(poses):
            lines = pose.splitlines()
            if len(lines) != height or any(len(line) != width for line in lines):
                raise ValueError(f"{source.name} frame {col} must be {width}×{height}.")
            frame = Image.new("RGBA", (width, height))
            frame.putdata([palette[token] for line in lines for token in line])
            sheet.paste(frame, (col * width, row * height))
            previews[col].alpha_composite(frame, (4 + row % 2 * 72, 4 + row // 2 * 72))

    sheet.save(root / atlas["sheet"])
    enlarged = [frame.resize((576, 576), Image.Resampling.NEAREST) for frame in previews]
    durations[-1] += 720  # Hold the recovered pose before replaying the preview.
    enlarged[0].save(
        root / atlas["preview"],
        save_all=True,
        append_images=enlarged[1:],
        duration=durations,
        loop=0,
    )


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
