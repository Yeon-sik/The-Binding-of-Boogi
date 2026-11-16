import json
from collections import deque
from math import hypot

from PIL import Image, ImageDraw


# At these rows the hanging arms are already a separate span from the body.
CLOAK_EDGES = {
    79: (43, 89), 80: (44, 89), 81: (44, 89), 82: (43, 89), 83: (39, 90),
    84: (34, 89), 85: (35, 88), 86: (37, 87), 87: (37, 87), 88: (36, 88),
    89: (36, 88), 90: (36, 88), 91: (36, 88), 92: (35, 88), 93: (35, 89),
    94: (34, 89), 95: (33, 90), 96: (33, 90), 97: (32, 91), 98: (32, 92),
    99: (32, 92), 100: (32, 89), 101: (32, 90), 102: (32, 90),
    103: (34, 91), 104: (34, 91), 105: (34, 91),
}

INK = "K"
PREVIEW_BACKGROUND = (40, 39, 52)
PREVIEW_SHADOW = (31, 32, 43)


def read_atlas(path):
    return json.loads(path.read_text(encoding="utf-8"))


def opaque_pixels(image):
    return {
        (x, y)
        for y in range(image.height)
        for x in range(image.width)
        if image.getpixel((x, y))[3]
    }


def seal_and_check(frame, ink, label, padding=2):
    pixels = frame.load()
    points = opaque_pixels(frame)
    if not points or any(
        not (padding <= x < frame.width - padding and padding <= y < frame.height - padding)
        for x, y in points
    ):
        raise ValueError(f"{label} leaves its transparent padding.")
    for x, y in points:
        if any(point not in points for point in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1))):
            pixels[x, y] = ink
    first = next(iter(points))
    visited, queue = {first}, deque([first])
    while queue:
        x, y = queue.popleft()
        for neighbor in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
            if neighbor in points and neighbor not in visited:
                visited.add(neighbor)
                queue.append(neighbor)
    if points != visited:
        raise ValueError(f"{label} has pixels detached from its silhouette.")


def clear_arms(image, ox, oy):
    draw = ImageDraw.Draw(image)
    for y, (left, right) in CLOAK_EDGES.items():
        draw.line((0, oy + y, ox + left - 1, oy + y), fill=(0, 0, 0, 0))
        draw.line((ox + right + 1, oy + y, image.width - 1, oy + y), fill=(0, 0, 0, 0))


def sleeve_profile(shoulder, control_a, control_b, wrist):
    # Sample the silhouette directly at the native resolution. The cuff tapers toward the wrist.
    for sample in range(17):
        t = sample / 16
        u = 1 - t
        center = tuple(u ** 3 * a + 3 * u ** 2 * t * b + 3 * u * t ** 2 * c + t ** 3 * d
                       for a, b, c, d in zip(shoulder, control_a, control_b, wrist))
        dx, dy = (u ** 2 * (b - a) + 2 * u * t * (c - b) + t ** 2 * (d - c)
                  for a, b, c, d in zip(shoulder, control_a, control_b, wrist))
        length = hypot(dx, dy)
        yield center, (dx / length, dy / length), 2.9 - 0.75 * t


def draw_arm(frame, shoulder, curve, colors, label, fist=False):
    profile = list(sleeve_profile(shoulder, *curve))
    (x, y), (dx, dy), _ = profile[-1]

    def hand_point(along, side):
        return round(x + dx * along + dy * side), round(y + dy * along - dx * side)

    near, far, crease = [], [], []
    for (cx, cy), (tx, ty), radius in profile:
        near.append((round(cx + ty * radius), round(cy - tx * radius)))
        far.append((round(cx - ty * radius), round(cy + tx * radius)))
        crease.append((round(cx + ty * 0.4), round(cy - tx * 0.4)))
    sleeve = Image.new("RGBA", frame.size)
    pen = ImageDraw.Draw(sleeve)
    pen.polygon([*near, *reversed(far)], fill=colors["c"])
    pen.line(crease, fill=colors["s"], width=2)
    if fist:
        pen.polygon([hand_point(-2, -2), hand_point(1, -4), hand_point(5, -4),
                     hand_point(8, -2), hand_point(8, 2), hand_point(5, 4),
                     hand_point(1, 4), hand_point(-2, 2)], fill=colors["s"])
        pen.line((hand_point(2, -3), hand_point(4, -2), hand_point(4, 2)), fill=colors["m"])
        pen.line((hand_point(4, 3), hand_point(6, 2), hand_point(6, -2)), fill=colors["c"])
        pen.point(hand_point(5, -2), fill=colors["g"])
        pen.point(hand_point(5, 1), fill=colors["m"])
    else:
        pen.polygon([hand_point(-2, -2), hand_point(1, -3), hand_point(4, -2),
                     hand_point(5, 0), hand_point(3, 3), hand_point(0, 3), hand_point(-2, 2)],
                    fill=colors["s"])
        pen.line([hand_point(1, -2), hand_point(4, -5), hand_point(6, -4)],
                 fill=colors["s"], width=2)
        pen.line([hand_point(3, 0), hand_point(7, -1), hand_point(9, 0)],
                 fill=colors["s"], width=2)
        pen.line([hand_point(2, 2), hand_point(5, 4), hand_point(6, 4), hand_point(6, 3)],
                 fill=colors["c"], width=2)
        pen.line([hand_point(0, -1), hand_point(2, -1), hand_point(4, 0)], fill=colors["m"])
        pen.point(hand_point(2, -1), fill=colors["g"])
    seal_and_check(sleeve, colors[INK], label)
    frame.alpha_composite(sleeve)


def draw_eye(frame, ox, oy, charge, colors):
    if charge == 0:
        return
    pen = ImageDraw.Draw(frame)
    # The eye stays in the same eye socket and opens into a vertical ember.
    pen.rectangle((ox + 64, oy + 33, ox + 67, oy + 35), fill=colors[INK])
    glint = {1: ("v", "t", "o", "v"), 2: ("a", "u", "t", "a"),
             3: ("o", "F", "t", "o"), 4: ("t", "F", "u", "t")}[charge]
    for dy, color in enumerate(glint):
        pen.point((ox + 63, oy + 32 + dy), fill=colors[color])
    if charge >= 3:
        pen.point((ox + 64, oy + 33), fill=colors["u"])
        pen.point((ox + 62, oy + 34), fill=colors["t"])

def draw_boss_arms(frame, ox, oy, pose, arms, palette):
    clear_arms(frame, ox, oy)
    cuts = pose.get("hemCuts", [])
    if cuts:
        # Fold the trailing cloth at spaced rows under the arm attachment.
        start = oy + cuts[0]
        hem = frame.crop((0, start, frame.width, frame.height))
        frame.paste((0, 0, 0, 0), (0, start, frame.width, frame.height))
        target = start
        for y in range(start, frame.height):
            if y - oy in cuts:
                continue
            row = y - start
            frame.paste(hem.crop((0, row, frame.width, row + 1)), (0, target))
            target += 1

    mantle = frame.crop((ox + 25, oy + 71, ox + 103, oy + 79))
    for shoulder_x, curve in zip((39, 89), arms, strict=True):
        draw_arm(frame, (ox + shoulder_x, oy + 77), curve, palette, f"{pose['phase']} sleeve",
                 fist=pose.get("fist", False))
    # The frayed shoulder cloth sits over the sleeve roots.
    frame.alpha_composite(mantle, (ox + 25, oy + 71))


def make_boss(base, pose, arms, size, palette):
    frame = Image.new("RGBA", size)
    ox, oy = (size[0] - base.width) // 2, 8 + pose["y"]
    frame.alpha_composite(base, (ox, oy))
    if arms is not None:
        draw_boss_arms(frame, ox, oy, pose, arms, palette)
    draw_eye(frame, ox, oy - pose.get("headLift", 0), pose["eye"], palette)
    seal_and_check(frame, palette[INK], pose["phase"], padding=4)
    return frame


def boss_palette(atlas):
    return {
        entry["symbol"]: tuple(bytes.fromhex(entry["hex"][1:])) + (255,)
        for entry in atlas["palette"]
    }


def hover_base(sheet, atlas, index):
    width, height = atlas["frameWidth"], atlas["frameHeight"]
    x = index % atlas["columns"] * width
    y = index // atlas["columns"] * height
    motion = atlas["poses"][index]
    base = Image.new("RGBA", (128, 128))
    base.paste(sheet.crop((x, y, x + width, y + height)), (-motion["x"], -8 - motion["y"]))
    return base


def lift_head(base, pixels, *, include_ray_tips=False):
    # Move the upper silhouette as one piece, extending the narrow neck under it.
    if not pixels:
        return base
    seam = 49
    result = base.copy()
    result.paste(base.crop((0, 0, base.width, seam)), (0, -pixels))
    neck = base.crop((0, seam - 1, base.width, seam))
    for y in range(seam - pixels, seam):
        result.paste(neck, (0, y))
    if include_ray_tips:
        # The two lower star rays extend past the neck seam.
        for left, right in ((0, 48), (78, base.width)):
            tips = base.crop((left, seam, right, 53))
            result.paste((0, 0, 0, 0), (left, seam - pixels, right, 53))
            result.paste(tips, (left, seam - pixels))
    return result


def indexed_preview(scene, palette, scale):
    colors = [PREVIEW_BACKGROUND, PREVIEW_SHADOW, *(color[:3] for color in palette.values())]
    indices = {color: index for index, color in enumerate(colors)}
    indexed = Image.new("P", scene.size)
    indexed.putpalette([channel for color in colors for channel in color])
    indexed.putdata([indices[color] for color in scene.convert("RGB").getdata()])
    return indexed.resize((scene.width * scale, scene.height * scale), Image.Resampling.NEAREST)
