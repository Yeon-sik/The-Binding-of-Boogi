import json
import math
import sys
from pathlib import Path
from runpy import run_path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent
BOSS = ROOT.parent
sys.path.insert(0, str(BOSS))
from front_motion import (
    PREVIEW_BACKGROUND, PREVIEW_SHADOW, boss_palette, draw_arm, hover_base,
    indexed_preview, make_boss, read_atlas, seal_and_check,
)


SIZE = (128, 144)
ANCHOR = (64, 132)
FX_SIZE = (160, 176)
FX_ANCHOR = (80, 148)
TAU = math.tau
IDLE_ARMS = (
    ((30, 77), (18, 86), (14, 96)),
    ((99, 77), (109, 86), (114, 96)),
)
ATTACHMENTS = ((49, 63), (83, 66), (60, 76), (74, 88), (45, 97), (87, 104), (63, 114))


def read_grid(path, palette):
    rows = path.read_text(encoding="ascii").splitlines()
    if not rows:
        raise ValueError(f"Empty native grid {path}")
    width = len(rows[0])
    if any(len(row) != width for row in rows):
        raise ValueError(f"Invalid native grid {path}")
    image = Image.new("RGBA", (width, len(rows)))
    image.putdata([palette[c] if c != "." else (0, 0, 0, 0) for row in rows for c in row])
    return image


def write_grid(path, image, palette):
    symbols = {color: symbol for symbol, color in palette.items()}
    pixels = image.load()
    rows = [
        "".join(symbols[pixels[x, y]] if pixels[x, y][3] else "." for x in range(image.width))
        for y in range(image.height)
    ]
    path.write_text("\n".join(rows) + "\n", encoding="ascii")


def save_sheet(name, frames, columns, durations, loop, **extra):
    width, height = frames[0].size
    if len(frames) != len(durations) or any(ms <= 0 or ms % 10 for ms in durations):
        raise ValueError(f"{name} has invalid frame timing")
    rows = math.ceil(len(frames) / columns)
    sheet = Image.new("RGBA", (width * columns, height * rows))
    for index, frame in enumerate(frames):
        if frame.size != (width, height):
            raise ValueError(f"{name} has mismatched cells")
        sheet.paste(frame, (index % columns * width, index // columns * height))
    filename = f"{name}-sheet.png"
    sheet.save(ROOT / filename, optimize=True)
    return {
        "sheet": filename, "frameWidth": width, "frameHeight": height,
        "columns": columns, "rows": rows, "frames": len(frames),
        "anchor": list(ANCHOR if (width, height) == SIZE else FX_ANCHOR),
        "durationsMs": durations, "totalDurationMs": sum(durations), "loop": loop,
        **extra,
    }


def eye_glint(image, center, facing, charge, palette):
    x, y = center
    pen = ImageDraw.Draw(image)
    if facing in ("left", "right"):
        span = 2
    else:
        span = 3
    pen.line((x, y - span, x, y + span), fill=palette["F" if charge >= 2 else "u"], width=2)
    pen.point((x + 1, y), fill=palette["F"])
    if charge >= 3:
        pen.point((x - 2, y), fill=palette["o"])
        pen.point((x + 2, y), fill=palette["t"])


def aimed_head(image, origin, facing, palette):
    result = image.copy()
    mask = image.getchannel("A")
    overlay = Image.new("RGBA", image.size)
    pen = ImageDraw.Draw(overlay)
    x, y = origin
    for points in (
        ((x - 18, y - 12), (x - 13, y - 7), (x - 8, y - 5)),
        ((x + 18, y - 12), (x + 12, y - 7), (x + 8, y - 4)),
        ((x - 16, y + 12), (x - 10, y + 8), (x - 7, y + 4)),
        ((x + 15, y + 13), (x + 10, y + 8), (x + 7, y + 3)),
    ):
        pen.line(points, fill=palette["v"], width=2)
        pen.line([(px + 1, py) for px, py in points], fill=palette["R"])
    rx = 4 if facing in ("left", "right") else 8
    ry = 5
    pen.polygon([(x-rx,y), (x-rx+3,y-ry+1), (x,y-ry),
                 (x+rx-2,y-ry+2), (x+rx,y), (x+rx-3,y+ry-1),
                 (x,y+ry), (x-rx+2,y+ry-2)], fill=palette["v"])
    pen.polygon([(x-rx+1,y), (x-rx+3,y-ry+2), (x,y-ry+1),
                 (x+rx-2,y-ry+3), (x+rx-1,y), (x+rx-3,y+ry-2),
                 (x,y+ry-1), (x-rx+3,y+ry-2)], fill=palette["K"])
    pen.ellipse((x-2,y-3,x+2,y+3), fill=palette["R"])
    eye_glint(overlay, origin, facing, 2, palette)
    orange = {palette[c] for c in "otajvuK"}
    for py in range(image.height):
        for px in range(image.width):
            color = overlay.getpixel((px, py))
            if mask.getpixel((px, py)) and color[3] and image.getpixel((px, py)) in orange:
                result.putpixel((px, py), color)
    return result


class PhaseTwo:
    def __init__(self):
        self.palette = boss_palette(read_atlas(BOSS / "atlas.json"))
        self.cloak = read_grid(ROOT / "source/cloak.grid.txt", self.palette)
        self.head = read_grid(ROOT / "source/head-front.grid.txt", self.palette)
        self.papers = [read_grid(ROOT / f"source/paper-{i}.grid.txt", self.palette) for i in range(7)]
        self.heads = {}
        self.beam = run_path(str(BOSS / "beam/export-beam.py"))
        for direction, (_, _, eyes) in self.beam["DIRECTIONS"].items():
            old_heads = self.beam["read_head_poses"](BOSS / f"beam/source/head-{direction}.grid.txt", self.palette)
            pieces = []
            for index, (old, (x, y)) in enumerate(zip(old_heads, eyes)):
                path = ROOT / f"source/head-{direction}-{index}.grid.txt"
                if not path.exists():
                    write_grid(path, aimed_head(old, (x-24, y), direction, self.palette), self.palette)
                pieces.append(read_grid(path, self.palette))
            self.heads[direction] = pieces

    def actor(self, phase, *, x=0, y=0, arms=None, charge=2, fist=False,
              turn=0, facing="down", head_lift=0, hem=0, flash=False, lean=0):
        frame = Image.new("RGBA", SIZE)
        ox, oy = x, 8 + y
        cloak = self.cloak_pose(phase, hem, lean)
        frame.alpha_composite(cloak, (ox, oy))
        curves = self.relaxed_arms(phase, lean) if arms is None else arms
        for shoulder_x, curve in zip((39, 89), curves):
            adjusted = tuple((cx + ox, cy + oy) for cx, cy in curve)
            draw_arm(frame, (shoulder_x + ox, 77 + oy), adjusted, self.palette, "phase2 sleeve", fist=fist)
        mantle = cloak.crop((24, 68, 104, 79))
        frame.alpha_composite(mantle, (24 + ox, 68 + oy))
        head = self.head.copy()
        eye = (63, 34)
        if turn:
            tile = self.heads[facing][turn-1]
            head.paste((0,0,0,0), (24,0,104,53))
            head.alpha_composite(tile, (24,0))
            eye = self.beam["DIRECTIONS"][facing][2][turn-1]
        eye_glint(head, eye, facing, charge, self.palette)
        frame.alpha_composite(head, (ox, oy - head_lift))
        pen = ImageDraw.Draw(frame)
        if charge >= 2:
            top = 86 + round(math.sin(phase) * 2)
            pen.line((ox+64,oy+top,ox+64,oy+top+4),fill=self.palette["t" if charge<4 else "u"])
        seal_and_check(frame, self.palette["K"], "phase2 body", padding=4)
        if flash:
            pixels = frame.load()
            for py in range(frame.height):
                for px in range(frame.width):
                    if pixels[px,py][3] and pixels[px,py] != self.palette["K"]:
                        pixels[px,py] = self.palette["F"]
        return frame, (eye[0]+ox, eye[1]+oy-head_lift)

    def cloak_pose(self, phase, hem, lean):
        # Keep the neck and shoulders fixed; cloth follows with a delayed sway.
        # Every sample stays on the native grid and uses the existing palette.
        cloak = self.cloak.copy()
        cloak.paste((0, 0, 0, 0), (0, 79, 128, 128))
        pen = ImageDraw.Draw(cloak)
        previous_sample, previous_drift = 78, 0
        for row in range(79, 128 - hem):
            depth = (row - 79) / 48
            sample = min(127, row + hem) if row >= 99 else row
            drift = round(2.2 * depth * math.sin(phase - depth * 1.3)
                          - 2 * lean * depth)
            strip = self.cloak.crop((0, sample, 128, sample + 1))
            cloak.paste(strip, (drift, row))
            if drift != previous_drift:
                # Preserve each vertical native-pixel join when rows shift a pixel.
                for sx in range(128):
                    color = self.cloak.getpixel((sx, sample))
                    if color[3] and self.cloak.getpixel((sx, previous_sample))[3]:
                        pen.line((sx + previous_drift, row, sx + drift, row), fill=color)
            previous_sample, previous_drift = sample, drift
        return cloak

    def relaxed_arms(self, phase, lean):
        curves = []
        for side, base in enumerate(IDLE_ARMS):
            lag = phase - .65 + side * .8
            dx = round(math.sin(lag) - lean * 1.5)
            dy = round(1.5 * math.cos(lag))
            a, b, wrist = base
            curves.append((a, (b[0] + dx, b[1] + round(dy / 2)),
                           (wrist[0] + dx, wrist[1] + dy)))
        return tuple(curves)

    def orbit(self, phase, *, progress=1, x=0, y=0):
        phase %= TAU
        back, front = Image.new("RGBA", FX_SIZE), Image.new("RGBA", FX_SIZE)
        for index, paper in enumerate(self.papers):
            angle = phase + index * TAU / 7
            cx = 80 + round(57 * math.cos(angle)) + x
            cy = 111 + round(24 * math.sin(angle)) + y
            if progress < 1:
                sx, sy = ATTACHMENTS[index]
                cx = round((sx+16)*(1-progress) + cx*progress)
                cy = round((sy+24)*(1-progress) + cy*progress)
            card = Image.new("RGBA", (24,20))
            pen = ImageDraw.Draw(card)
            previous_drift = 0
            for row in range(paper.height):
                depth = row / max(1, paper.height - 1)
                # Integer harmonics close the loop; each sheet folds on its own beat.
                drift = round(1.6 * depth * math.sin(phase * 2 + index * 1.2 - depth * .6))
                card.paste(paper.crop((0,row,18,row+1)),(3+drift,2+row))
                if row and drift != previous_drift:
                    for sx in range(paper.width):
                        color = paper.getpixel((sx, row))
                        if color[3] and paper.getpixel((sx, row - 1))[3]:
                            pen.line((3 + sx + previous_drift, 2 + row,
                                      3 + sx + drift, 2 + row), fill=color)
                previous_drift = drift
            seal_and_check(card,self.palette["K"],"orbiting paper",padding=1)
            target = back if math.sin(angle) < 0 else front
            target.alpha_composite(card,(cx-12,cy-10))
        return back, front

    def scene(self, actor, phase, *, progress=1, orbit=True, x=0, y=0, floor=None, debris=None):
        room=Image.new("RGBA",FX_SIZE,(*PREVIEW_BACKGROUND,255))
        ImageDraw.Draw(room).ellipse((45,145,115,153),fill=(*PREVIEW_SHADOW,255))
        if orbit:
            back,front=self.orbit(phase,progress=progress,x=x,y=y)
            room.alpha_composite(back)
        if floor is not None:
            room.alpha_composite(floor, (28,100))
        room.alpha_composite(actor,(16,16))
        if debris is not None:
            room.alpha_composite(debris, (28,100))
        if orbit:
            room.alpha_composite(front)
        return room

    def gif(self, name, scenes, durations, hold=0, scale=3):
        frames=[indexed_preview(scene,self.palette,scale) for scene in scenes]
        delays=list(durations)
        delays[-1]+=hold
        frames[0].save(ROOT / f"{name}-preview.gif",save_all=True,append_images=frames[1:],
                       duration=delays,loop=0,optimize=False,disposal=2)
        return f"{name}-preview.gif"


def export():
    model=PhaseTwo()
    palette=model.palette
    atlas={
        "schemaVersion":1,"id":"claude-phase-two","phase":2,
        "frameWidth":128,"frameHeight":144,"anchor":list(ANCHOR),
        "palette":"../atlas.json#palette","source":"source/idle-front.grid.txt",
        "orbit":{"frameWidth":160,"frameHeight":176,"anchor":list(FX_ANCHOR),
                 "paperCount":7,"backSheet":"orbit-back-sheet.png","frontSheet":"orbit-front-sheet.png",
                 "columns":4,"rows":4,"frames":16,"durationsMs":[100]*16,
                 "drawOrder":["orbitBack","boss","attackEffects","orbitFront"]},
        "animations":{},
    }
    idle,_=model.actor(0)
    idle.save(ROOT / "idle-front.png",optimize=True)
    write_grid(ROOT / "source/idle-front.grid.txt",idle,palette)
    idle.resize((512,576),Image.Resampling.NEAREST).save(ROOT / "idle-front-4x.png",optimize=True)
    frames,scenes,backs,fronts=[],[],[],[]
    for i in range(16):
        phase=i*TAU/16
        y=round(-3*math.cos(phase))
        actor,_=model.actor(phase,y=y)
        frames.append(actor)
        scenes.append(model.scene(actor,phase,y=y))
        back,front=model.orbit(phase,y=y)
        backs.append(back)
        fronts.append(front)
    hover=save_sheet("hover",frames,4,[100]*16,True)
    hover["preview"]=model.gif("hover",scenes,[100]*16)
    atlas["animations"]["hover"]=hover
    save_sheet("orbit-back",backs,4,[100]*16,True)
    save_sheet("orbit-front",fronts,4,[100]*16,True)
    hover["orbit"]={"backSheet":"orbit-back-sheet.png","frontSheet":"orbit-front-sheet.png",
                    "frameWidth":160,"frameHeight":176,"anchor":list(FX_ANCHOR),
                    "columns":4,"rows":4,"frames":16,"sync":"animation-frame"}
    moving,move_scenes,move_backs,move_fronts=[],[],[],[]
    for direction in (-1,1):
        for i in range(16):
            phase=i*TAU/16
            x=direction*2
            y=round(-2*math.cos(phase))
            actor,_=model.actor(phase,x=x,y=y,lean=direction)
            moving.append(actor)
            move_scenes.append(model.scene(actor,phase,x=x,y=y))
            back,front=model.orbit(phase,x=x,y=y)
            move_backs.append(back)
            move_fronts.append(front)
    glide=save_sheet("glide",moving,8,[90]*32,True,
                     clips={"left":{"firstFrame":0,"frames":16,"totalDurationMs":1440},
                            "right":{"firstFrame":16,"frames":16,"totalDurationMs":1440}})
    glide["preview"]=model.gif("glide",move_scenes,[90]*32)
    save_sheet("glide-orbit-back",move_backs,8,[90]*32,True)
    save_sheet("glide-orbit-front",move_fronts,8,[90]*32,True)
    glide["orbit"]={"backSheet":"glide-orbit-back-sheet.png",
                    "frontSheet":"glide-orbit-front-sheet.png",
                    "frameWidth":160,"frameHeight":176,"anchor":list(FX_ANCHOR),
                    "columns":8,"rows":4,"frames":32,"sync":"animation-frame"}
    atlas["animations"]["glide"]=glide
    old_hover=read_atlas(BOSS / "hover/atlas.json")
    old_sheet=Image.open(BOSS / "hover" / old_hover["sheet"]).convert("RGBA")
    old_base=hover_base(old_sheet,old_hover,12)
    transition,transition_scenes=[],[]
    transition_backs,transition_fronts=[],[]
    delays=[160,160,170,170,180,70,120,140,140,140,120,130]
    raising=run_path(str(BOSS / "slam/export-slam.py"))["ARM_CURVES"]
    for i in range(12):
        phase=i*.32
        if i<5:
            pose={"phase":"phase2 transition","y":(0,1,2,1,-2)[i],"eye":i}
            actor=make_boss(old_base,pose,raising[min(i,4)],SIZE,palette)
            if i>=3:
                actor.alpha_composite(model.head,(0,8+pose["y"]))
                seal_and_check(actor,palette["K"],"transition body",padding=4)
            scene=model.scene(actor,phase,orbit=False)
            back,front=Image.new("RGBA",FX_SIZE),Image.new("RGBA",FX_SIZE)
        else:
            progress=min(1,(i-4)/4)
            y=(0,4,2,0,-2,-1,0)[i-5]
            actor,_=model.actor(phase,y=y,charge=4 if i<=7 else 2,flash=i==5)
            scene=model.scene(actor,phase,progress=progress,y=y)
            back,front=model.orbit(phase,progress=progress,y=y)
        transition.append(actor)
        transition_scenes.append(scene)
        transition_backs.append(back)
        transition_fronts.append(front)
    record=save_sheet("transition",transition,4,delays,False)
    save_sheet("transition-orbit-back",transition_backs,4,delays,False)
    save_sheet("transition-orbit-front",transition_fronts,4,delays,False)
    record["orbit"]={
        "backSheet":"transition-orbit-back-sheet.png",
        "frontSheet":"transition-orbit-front-sheet.png",
        "frameWidth":160,"frameHeight":176,"anchor":list(FX_ANCHOR)
    }
    record["preview"]=model.gif("transition",transition_scenes+scenes,delays+[100]*16,hold=350)
    atlas["animations"]["transition"]=record
    export_attacks(model,atlas)
    (ROOT / "atlas.json").write_text(json.dumps(atlas,indent=2,ensure_ascii=False)+"\n",encoding="utf-8")
    return model,atlas


def export_attacks(model,atlas):
    exporter = run_path(str(ROOT / "attack_motion.py"))["export_attacks"]
    exporter(model, atlas, save_sheet)
    frames, scenes = [], []
    for i, (y, charge) in enumerate(((0,4),(-1,3),(0,2))):
        actor, _ = model.actor(i*.12, y=y, charge=charge)
        frames.append(actor)
        scenes.append(model.scene(actor,i*.12))
    record = save_sheet("hit", frames, 3, [50,60,70], False)
    record["preview"] = model.gif("hit", scenes, [50,60,70], hold=500)
    atlas["animations"]["hit"] = record


if __name__ == "__main__":
    model,atlas=export()
    print("Exported Claude phase-two native sprites, transition, hovering papers and attack sheets.")
