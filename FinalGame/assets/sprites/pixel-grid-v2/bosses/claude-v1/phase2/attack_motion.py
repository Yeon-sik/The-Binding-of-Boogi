"""Native pose, layer and preview export for Claude's second-phase attacks."""

import math
from pathlib import Path
from runpy import run_path

from PIL import Image, ImageDraw

from front_motion import PREVIEW_BACKGROUND, PREVIEW_SHADOW, read_atlas


ROOT = Path(__file__).resolve().parent
BOSS = ROOT.parent
ORBIT_ANCHOR = [80, 148]


def starts(durations):
    result, elapsed = [], 0
    for duration in durations:
        result.append(elapsed)
        elapsed += duration
    return result


def timeline(durations, hold=400):
    elapsed = 0
    for index, duration in enumerate(durations):
        remaining = duration + (hold if index == len(durations) - 1 else 0)
        while remaining:
            step = min(40, remaining)
            yield index, elapsed, step
            elapsed += step
            remaining -= step


def attack_orbit(model, atlas, save_sheet):
    backs, fronts = [], []
    for index in range(16):
        back, front = model.orbit(index * math.tau / 16)
        backs.append(back)
        fronts.append(front)
    save_sheet("attack-orbit-back", backs, 4, [100] * 16, True)
    save_sheet("attack-orbit-front", fronts, 4, [100] * 16, True)
    atlas["attackOrbit"] = {
        "backSheet": "attack-orbit-back-sheet.png",
        "frontSheet": "attack-orbit-front-sheet.png",
        "frameWidth": 160, "frameHeight": 176, "anchor": ORBIT_ANCHOR,
        "columns": 4, "rows": 4, "frames": 16, "durationsMs": [100] * 16,
        "loop": True, "clock": "independent", "frameDurationMs": 100,
        "drawOrder": ["orbitBack", "boss", "orbitFront", "attackEffects"],
    }
    return backs, fronts


def orbit_metadata(atlas, offsets):
    return {**atlas["attackOrbit"], "bodyOffsets": [list(offset) for offset in offsets]}


def compose(body, orbit, time, offset, *, size, board=(0, 0), floor=None, debris=None):
    room = Image.new("RGBA", size, (*PREVIEW_BACKGROUND, 255))
    ox, oy = board
    ImageDraw.Draw(room).ellipse((ox + 45, oy + 145, ox + 115, oy + 153),
                                fill=(*PREVIEW_SHADOW, 255))
    index = time // 100 % 16
    back, front = orbit[0][index], orbit[1][index]
    placement = ox + offset[0], oy + offset[1]
    room.alpha_composite(back, placement)
    if floor is not None:
        room.alpha_composite(floor, (ox + 28, oy + 100))
    room.alpha_composite(body, (ox + 16, oy + 16))
    room.alpha_composite(front, placement)
    if debris is not None:
        room.alpha_composite(debris, (ox + 28, oy + 100))
    return room


def charge_frame(model, card, index, release):
    frame = Image.new("RGBA", (96, 64))
    if index < 2 or index > release:
        return frame
    pen, colors = ImageDraw.Draw(frame), model.palette
    radius = min(28, 13 + index * 2)
    light = colors["u" if index >= 5 else "o"]
    pen.ellipse((48 - radius - 1, 30 - radius // 2 - 1,
                 48 + radius + 1, 30 + radius // 2 + 1), outline=colors["K"], width=3)
    pen.ellipse((48 - radius, 30 - radius // 2,
                 48 + radius, 30 + radius // 2), outline=light, width=2)
    if index == release:
        pen.line((30, 30, 66, 30), fill=colors["F"], width=3)
        pen.line((48, 23, 48, 37), fill=colors["u"], width=2)
        return frame
    count = 1 if index == 2 else 3 if index == 3 else 5
    for number in range(count):
        angle = (number - (count - 1) / 2) * .27
        x = 48 + round(math.sin(angle) * 25) - 12
        y = 28 + round(math.cos(angle) * 9) - 8
        frame.alpha_composite(card, (x, y))
    return frame


def export_paper(model, atlas, save_sheet, motion, orbit):
    poses = motion["poses"]
    durations = [pose["durationMs"] for pose in poses]
    times, release = starts(durations), motion["releaseFrame"]
    card = Image.open(BOSS / "attack/torn-note.png").convert("RGBA")
    bodies, charges, origins, offsets = [], [], [], []
    for index, pose in enumerate(poses):
        body, _ = model.actor(times[index] * math.tau / 1600, y=pose["y"],
                              arms=pose["arms"], charge=pose["eye"], hem=pose.get("hem", 0))
        wrists = [curve[-1] for curve in pose["arms"]] if pose["arms"] else [(14, 96), (114, 96)]
        origins.append([64, round(sum(wrist[1] for wrist in wrists) / 2) + 8 + pose["y"]])
        offsets.append((0, pose["y"]))
        bodies.append(body)
        charges.append(charge_frame(model, card, index, release))
    record = save_sheet("paper-attack", bodies, 4, durations, False,
                        releaseFrame=release, releaseAtMs=times[release],
                        origin=origins[release], projectile="../attack/torn-note.png",
                        projectileAnchor=[12, 8], aimAnglesDegrees=motion["aimAnglesDegrees"],
                        orbit=orbit_metadata(atlas, offsets), poseNames=[p["phase"] for p in poses])
    save_sheet("paper-charge", charges, 4, durations, False, anchor=[48, 30])
    record["charge"] = {"sheet": "paper-charge-sheet.png", "frameWidth": 96,
                        "frameHeight": 64, "anchor": [48, 30], "origins": origins,
                        "columns": 4, "rows": 3, "frames": len(poses), "sync": "animation-frame"}
    scenes, delays = [], []
    for index, time, delay in timeline(durations):
        scene = compose(bodies[index], orbit, time, offsets[index], size=(320, 272), board=(80, 0))
        cx, cy = origins[index]
        scene.alpha_composite(charges[index], (80 + 16 + cx - 48, 16 + cy - 30))
        if time >= times[release]:
            distance = 12 + (time - times[release]) * .20
            cx, cy = origins[release]
            for angle in motion["aimAnglesDegrees"]:
                radians = math.radians(angle)
                px = 80 + 16 + cx + round(math.sin(radians) * distance) - 12
                py = 16 + cy + round(math.cos(radians) * distance) - 8
                scene.alpha_composite(card, (px, py))
        scenes.append(scene)
        delays.append(delay)
    record["preview"] = model.gif("paper-attack", scenes, delays, scale=2)
    record["previewHoldMs"] = 400
    record["previewScene"] = {"nativeSize": [320, 272], "scale": 2,
                              "bodyOffset": [96, 16], "projectileSpeedPixelsPerMs": .20}
    atlas["animations"]["paperVolley"] = record
    return scenes, delays


def export_slam(model, atlas, save_sheet, motion, orbit):
    source = read_atlas(BOSS / "slam/atlas.json")
    renderer = run_path(str(BOSS / "slam/export-slam.py"))
    poses = motion["poses"]
    durations = [pose["durationMs"] for pose in poses]
    times, impact = starts(durations), motion["impactFrame"]
    ground = dict(source["groundEffects"])
    ground["sheet"] = "slam-ground-sheet.png"
    ground["patternAtlas"] = "../slam/patterns/atlas.json"
    ground["warning"] = {**ground["warning"], "frames": impact - 2, "startAtMs": times[2],
                         "durationMs": times[impact] - times[2]}
    ground["shockwave"] = {**ground["shockwave"], "firstFrame": impact, "startAtMs": times[impact],
                           "durationMs": sum(durations[impact:impact + 5])}
    ground.update(columns=4, rows=6, framesPerLayer=12,
                  layerRows={"floor": 0, "debris": 3}, sync="animation-frame")
    bodies, floors, debris, offsets = [], [], [], []
    for index, pose in enumerate(poses):
        body, _ = model.actor(times[index] * math.tau / 1600, y=pose["y"],
                              arms=pose["arms"], charge=pose["eye"],
                              fist=pose.get("fist", False), hem=pose.get("hem", 0))
        floor, pieces = renderer["make_ground"](ground, motion["impactPoints"], model.palette, index)
        bodies.append(body)
        floors.append(floor)
        debris.append(pieces)
        offsets.append((0, pose["y"]))
    save_sheet("slam-ground", floors + debris, 4, durations * 2, False, anchor=ground["anchor"])
    record = save_sheet("slam", bodies, 4, durations, False,
                        impactFrame=impact, impactAtMs=times[impact],
                        impactPoints=motion["impactPoints"], groundEffects=ground,
                        orbit=orbit_metadata(atlas, offsets),
                        wavePatterns="../slam/patterns/atlas.json",
                        drawOrder=["orbitBack", "groundFloor", "boss", "orbitFront", "groundDebris"],
                        poseNames=[p["phase"] for p in poses])
    scenes, delays = [], []
    for index, time, delay in timeline(durations):
        scenes.append(compose(bodies[index], orbit, time, offsets[index], size=(208, 208),
                              board=(24, 0), floor=floors[index], debris=debris[index]))
        delays.append(delay)
    record["preview"] = model.gif("slam", scenes, delays, scale=3)
    record["previewHoldMs"] = 400
    record["previewScene"] = {"nativeSize": [208, 208], "scale": 3,
                              "bodyOffset": [40, 16]}
    atlas["animations"]["groundSlam"] = record
    return scenes, delays


def export_beam(model, atlas, save_sheet, motion, orbit):
    spec = read_atlas(BOSS / "beam/atlas.json")
    poses = motion["poses"]
    durations = [pose["durationMs"] for pose in poses]
    times = starts(durations)
    warning_start, warning_end = motion["warningFirstFrame"], motion["warningLastFrame"]
    beam_start, beam_end = motion["beamFirstFrame"], motion["beamLastFrame"]
    spec["warning"].update(firstFrame=warning_start, lastFrame=warning_end,
                           startAtMs=times[warning_start],
                           durationMs=sum(durations[warning_start:warning_end + 1]))
    spec["beam"].update(firstFrame=beam_start, lastFrame=beam_end,
                        startAtMs=times[beam_start],
                        durationMs=sum(durations[beam_start:beam_end + 1]))
    beam = model.beam
    bodies, effects, offsets, clips = [], [], [], {}
    for order, (direction, (aim, rotation, _)) in enumerate(beam["DIRECTIONS"].items()):
        origins = []
        for index, (pose, turn) in enumerate(zip(poses, beam["HEAD_TURNS"], strict=True)):
            y = pose["y"]
            lift = y + 2 if turn == 2 else 0
            body, origin = model.actor(times[index] * math.tau / 1600, y=y,
                                       arms=pose["arms"], charge=max(2, pose["eye"]),
                                       turn=turn, facing=direction, head_lift=lift)
            ray = beam["effect_frame"](spec, index, pose, model.palette, reach=190)
            if rotation is not None:
                ray = ray.transpose(rotation)
            square = Image.new("RGBA", (224, 224))
            square.paste(ray, (0, 0))
            bodies.append(body)
            effects.append(square)
            offsets.append((0, y))
            origins.append(list(origin))
        ax, ay = spec["effects"]["anchor"]
        anchors = {"down": [ax, ay], "left": [223 - ay, ax],
                   "right": [ay, 71 - ax], "up": [71 - ax, 223 - ay]}
        clips[direction] = {"firstFrame": order * 12, "frames": 12, "aim": list(aim),
                            "durationsMs": durations, "totalDurationMs": sum(durations),
                            "eyeOrigins": origins, "effectAnchor": anchors[direction]}
    record = save_sheet("beam-4dir", bodies, 4, durations * 4, False, clips=clips,
                        framesPerDirection=12, durationPerDirectionMs=sum(durations),
                        warning=spec["warning"], beam=spec["beam"],
                        orbit=orbit_metadata(atlas, offsets),
                        effects={"sheet": "beam-effects-sheet.png", "frameWidth": 224,
                                 "frameHeight": 224, "columns": 4, "rows": 12, "frames": 48},
                        poseNames=[p["phase"] for p in poses])
    save_sheet("beam-effects", effects, 4, durations * 4, False, anchor=[0, 0])
    scenes, down_scenes, delays = [], [], []
    for index, time, delay in timeline(durations):
        scene = Image.new("RGBA", (554, 454), (*PREVIEW_BACKGROUND, 255))
        for order, direction in enumerate(beam["DIRECTIONS"]):
            frame = order * 12 + index
            x, y = beam["PREVIEW_OFFSETS"][direction]
            layer = Image.new("RGBA", (160, 176))
            orbit_frame = time // 100 % 16
            layer.alpha_composite(orbit[0][orbit_frame], offsets[frame])
            layer.alpha_composite(bodies[frame], (16, 16))
            layer.alpha_composite(orbit[1][orbit_frame], offsets[frame])
            scene.alpha_composite(layer, (x - 16, y - 16))
            origin, anchor = clips[direction]["eyeOrigins"][index], clips[direction]["effectAnchor"]
            scene.alpha_composite(effects[frame], (x + origin[0] - anchor[0], y + origin[1] - anchor[1]))
        down = compose(bodies[index], orbit, time, offsets[index], size=(224, 320), board=(32, 0))
        origin, anchor = clips["down"]["eyeOrigins"][index], clips["down"]["effectAnchor"]
        down.alpha_composite(effects[index], (48 + origin[0] - anchor[0], 16 + origin[1] - anchor[1]))
        scenes.append(scene)
        down_scenes.append(down)
        delays.append(delay)
    record["preview"] = model.gif("beam-4dir", scenes, delays, scale=2)
    record["singleDirectionPreview"] = model.gif("beam-down", down_scenes, delays, scale=2)
    record["previewHoldMs"] = 400
    record["singleDirectionScene"] = {"nativeSize": [224, 320], "scale": 2,
                                      "bodyOffset": [48, 16], "direction": "down"}
    atlas["animations"]["eyeBeam"] = record
    return down_scenes, delays


def export_attacks(model, atlas, save_sheet):
    motions = read_atlas(ROOT / "source/attack-poses.json")
    for name in ("paperVolley", "eyeBeam", "groundSlam"):
        poses = motions[name]["poses"]
        if len(poses) != 12 or any(p["durationMs"] <= 0 or p["durationMs"] % 10 for p in poses):
            raise ValueError(f"{name} needs twelve native poses and positive 10ms timings")
    atlas["attackSource"] = "source/attack-poses.json"
    orbit = attack_orbit(model, atlas, save_sheet)
    paper = export_paper(model, atlas, save_sheet, motions["paperVolley"], orbit)
    beam = export_beam(model, atlas, save_sheet, motions["eyeBeam"], orbit)
    slam = export_slam(model, atlas, save_sheet, motions["groundSlam"], orbit)
    combined, delays, segments, elapsed = [], [], [], 0
    for name, (scenes, timings) in zip(("paperVolley", "eyeBeam", "groundSlam"),
                                      (paper, beam, slam), strict=True):
        segments.append({"animation": name, "startAtMs": elapsed, "durationMs": sum(timings)})
        elapsed += sum(timings)
        for scene in scenes:
            panel = Image.new("RGBA", (320, 320), (*PREVIEW_BACKGROUND, 255))
            panel.alpha_composite(scene, ((320 - scene.width) // 2, 0))
            combined.append(panel)
        delays.extend(timings)
    atlas["attackPreview"] = {
        "preview": model.gif("attacks", combined, delays, scale=2),
        "segments": segments, "nativeSize": [320, 320], "scale": 2,
    }
