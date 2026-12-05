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
              turn=0, facing="down", head_lift=0, hem=0, flash=False):
        frame = Image.new("RGBA", SIZE)
        ox, oy = x, 8 + y
        cloak = self.cloak
        if hem:
            cloak = self.cloak.copy()
            start = 99
            for row in range(start, 128):
                sample = min(127, row + max(0, hem))
                cloak.paste(self.cloak.crop((0, sample, 128, sample + 1)), (0, row))
            if hem > 0:
                cloak.paste((0,0,0,0), (0, 128-hem, 128, 128))
        frame.alpha_composite(cloak, (ox, oy))
        curves = IDLE_ARMS if arms is None else arms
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

    def orbit(self, phase, *, progress=1, x=0, y=0):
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
            for row in range(paper.height):
                drift = round(math.sin(phase*1.7 + index*1.2) * min(1, row/9))
                card.paste(paper.crop((0,row,18,row+1)),(3+drift,2+row))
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
        actor,_=model.actor(phase,y=y,hem=1 if i in (3,4,5,11,12,13) else 0)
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
    moving,move_scenes=[],[]
    for direction in (-1,1):
        for i in range(16):
            phase=i*TAU/16
            x=direction*2
            y=round(-2*math.cos(phase))
            actor,_=model.actor(phase,x=x,y=y,hem=1)
            moving.append(actor)
            move_scenes.append(model.scene(actor,phase,x=x,y=y))
    glide=save_sheet("glide",moving,8,[90]*32,True,
                     clips={"left":{"firstFrame":0,"frames":16,"totalDurationMs":1440},
                            "right":{"firstFrame":16,"frames":16,"totalDurationMs":1440}})
    glide["preview"]=model.gif("glide",move_scenes,[90]*32)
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
            actor,_=model.actor(phase,y=(0,4,2,0,-2,-1,0)[i-5],charge=4 if i<=7 else 2,flash=i==5)
            scene=model.scene(actor,phase,progress=progress)
            back,front=model.orbit(phase,progress=progress)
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
    palette=model.palette
    paper=run_path(str(BOSS / "attack/export-attack.py"))
    spec=read_atlas(BOSS / "attack/atlas.json")
    card=Image.open(BOSS / "attack/torn-note.png").convert("RGBA")
    frames,scenes=[],[]
    for i,(pose,arms) in enumerate(zip(spec["poses"],paper["ARM_CURVES"])):
        phase=i*.45
        actor,_=model.actor(phase,y=pose["y"],arms=arms,charge=2+min(2,pose["eye"]))
        frame=model.scene(actor,phase)
        if i>=spec["releaseFrame"]:
            age=sum(p["durationMs"] for p in spec["poses"][spec["releaseFrame"]:i])
            distance=12+age*.12
            for angle in (-32,-16,0,16,32):
                radians=math.radians(angle)
                x=80+round(math.sin(radians)*distance)-12
                y=94+round(math.cos(radians)*distance)-8
                frame.alpha_composite(card,(x,y))
        frames.append(actor)
        scenes.append(frame)
    duration=[pose["durationMs"] for pose in spec["poses"]]
    rec=save_sheet("paper-attack",frames,3,duration,False,
                   releaseFrame=spec["releaseFrame"],releaseAtMs=spec["releaseAtMs"],
                   origin=[64,78],projectile="../attack/torn-note.png",
                   aimAnglesDegrees=[-32,-16,0,16,32])
    rec["preview"]=model.gif("paper-attack",scenes,duration,hold=420)
    atlas["animations"]["paperVolley"]=rec
    slam=run_path(str(BOSS / "slam/export-slam.py"))
    spec=read_atlas(BOSS / "slam/atlas.json")
    ground=spec["groundEffects"]
    frames,scenes=[],[]
    for i,(pose,arms) in enumerate(zip(spec["poses"],slam["ARM_CURVES"])):
        phase=i*.4
        if i in (6,7):
            arms=(((30,95),(38,104),(38,110)),((98,95),(90,104),(90,110)))
        actor,_=model.actor(phase,y=pose["y"],arms=arms,charge=2+min(2,pose["eye"]),
                            fist=pose.get("fist",False),hem=min(3,len(pose.get("hemCuts",[]))))
        floor,debris=slam["make_ground"](ground,spec["impactPoints"],palette,i)
        scene=model.scene(actor,phase,floor=floor,debris=debris)
        frames.append(actor)
        scenes.append(scene)
    durations=[pose["durationMs"] for pose in spec["poses"]]
    rec=save_sheet("slam",frames,4,durations,False,
                   impactFrame=spec["impactFrame"],groundEffects="../slam/atlas.json",
                   impactAtMs=spec["impactAtMs"],impactPoints=spec["impactPoints"],
                   wavePatterns="../slam/patterns/atlas.json")
    rec["preview"]=model.gif("slam",scenes,durations,hold=350)
    atlas["animations"]["groundSlam"]=rec
    export_beam(model,atlas)
    frames,scenes=[],[]
    for i,(y,charge) in enumerate(((0,4),(-1,3),(0,2))):
        actor,_=model.actor(i*.12,y=y,charge=charge)
        frames.append(actor)
        scenes.append(model.scene(actor,i*.12))
    rec=save_sheet("hit",frames,3,[50,60,70],False)
    rec["preview"]=model.gif("hit",scenes,[50,60,70],hold=500)
    atlas["animations"]["hit"]=rec


def export_beam(model,atlas):
    spec=read_atlas(BOSS / "beam/atlas.json")
    palette=model.palette
    beam=model.beam
    bodies,effects,clips=[],[],{}
    durations=[pose["durationMs"] for pose in spec["poses"]]
    for order,(direction,(aim,rotation,eyes)) in enumerate(beam["DIRECTIONS"].items()):
        origins=[]
        for i,(pose,arms,turn) in enumerate(zip(spec["poses"],beam["ARM_CURVES"],beam["HEAD_TURNS"])):
            y=max(-2,min(pose["y"],2))
            lift=y+2 if turn==2 else 0
            actor,origin=model.actor(i*.35,y=y,arms=arms,charge=2+min(2,pose["eye"]),
                                     turn=turn,facing=direction,head_lift=lift)
            ray=beam["effect_frame"](spec,i,pose,palette,reach=190)
            if rotation is not None:
                ray=ray.transpose(rotation)
            square=Image.new("RGBA",(224,224))
            square.paste(ray,(0,0))
            bodies.append(actor)
            effects.append(square)
            origins.append(list(origin))
        ax,ay=spec["effects"]["anchor"]
        anchors={"down":[ax,ay],"left":[223-ay,ax],"right":[ay,71-ax],"up":[71-ax,223-ay]}
        clips[direction]={"firstFrame":order*12,"frames":12,"aim":list(aim),
                          "durationsMs":durations,"totalDurationMs":sum(durations),
                          "eyeOrigins":origins,"effectAnchor":anchors[direction]}
    record=save_sheet("beam-4dir",bodies,4,durations*4,False,clips=clips,
                       framesPerDirection=12,durationPerDirectionMs=sum(durations),
                       warning=spec["warning"],beam=spec["beam"],
                       effects={"sheet":"beam-effects-sheet.png","frameWidth":224,"frameHeight":224})
    save_sheet("beam-effects",effects,4,durations*4,False)
    scene_frames=[]
    scene_size=(554,454)
    placements=beam["PREVIEW_OFFSETS"]
    for i in range(12):
        scene=Image.new("RGBA",scene_size,(*PREVIEW_BACKGROUND,255))
        for order,direction in enumerate(beam["DIRECTIONS"]):
            body=bodies[order*12+i]
            ray=effects[order*12+i]
            origin=clips[direction]["eyeOrigins"][i]
            anchor=clips[direction]["effectAnchor"]
            x,y=placements[direction]
            scene.alpha_composite(body,(x,y))
            scene.alpha_composite(ray,(x+origin[0]-anchor[0],y+origin[1]-anchor[1]))
        scene_frames.append(scene)
    record["preview"]=model.gif("beam-4dir",scene_frames,durations,hold=350,scale=2)
    atlas["animations"]["eyeBeam"]=record


if __name__ == "__main__":
    model,atlas=export()
    print("Exported Claude phase-two native sprites, transition, hovering papers and attack sheets.")
