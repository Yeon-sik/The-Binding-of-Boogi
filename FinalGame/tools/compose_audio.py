"""Render the original Boogi score and foley. Run with Python 3 and NumPy.

All sounds are synthesized here. The game ships the WAVs and needs no synthesizer.
"""

from pathlib import Path
import wave

import numpy as np


RATE = 24_000
TAU = 2 * np.pi
OUTPUT = Path(__file__).resolve().parents[1] / "assets" / "audio"


def timeline(seconds):
    return np.arange(round(RATE * seconds)) / RATE


def envelope(t, attack, decay, release=0.020):
    return np.minimum(t / attack, 1) * np.exp(-t / decay) * np.clip((t[-1] - t) / release, 0, 1)


def pitch(note):
    return 440 * 2 ** ((note - 69) / 12)


def bell(note, length, decay):
    t = timeline(length)
    phase = TAU * pitch(note) * t
    # A wooden tine with two short, slightly inharmonic overtones.
    tone = np.sin(phase) + 0.39 * np.exp(-t * 12) * np.sin(2.014 * phase)
    tone += 0.19 * np.exp(-t * 24) * np.sin(3.92 * phase)
    return tone * envelope(t, 0.004, decay)


def brushed_noise(t, seed, width):
    noise = np.random.default_rng(seed).uniform(-1, 1, len(t))
    smooth = np.convolve(noise, np.ones(width) / width, mode="same")
    return smooth - np.roll(smooth, width * 2)


class Take:
    def __init__(self, seconds, loop=False):
        self.samples = np.zeros((round(seconds * RATE), 2))
        self.loop = loop

    def add(self, seconds, mono, level=1.0, pan=0.0):
        angle = (pan + 1) * np.pi / 4
        gains = level * np.array([np.cos(angle), np.sin(angle)])
        start = round(seconds * RATE)
        if self.loop:
            start %= len(self.samples)
        length = min(len(mono), len(self.samples) - start)
        if length > 0:
            self.samples[start:start + length] += mono[:length, None] * gains
        if self.loop and length < len(mono):
            # Let the final note and its room reflections ring across the loop seam.
            self.samples[:len(mono) - length] += mono[length:, None] * gains

    def save(self, name, peak):
        stereo = self.samples * (peak / np.max(np.abs(self.samples)))
        pcm = np.rint(stereo * 32767).astype("<i2")
        with wave.open(str(OUTPUT / (name + ".wav")), "wb") as out:
            out.setparams((2, 2, RATE, 0, "NONE", "not compressed"))
            out.writeframes(pcm.tobytes())


def effects():
    # One page-tab click with a quick rising reply.
    cue = Take(0.16)
    cue.add(0, bell(74, 0.083, 0.028))
    cue.add(0.040, bell(81, 0.116, 0.044), 0.68, 0.13)
    cue.save("menu-select", 0.39)

    # Folded paper flick: two short, differently textured air bursts.
    cue = Take(0.15)
    t = timeline(0.105)
    cue.add(0, brushed_noise(t, 11, 3) * envelope(t, 0.005, 0.032), 1.0, -0.16)
    cue.add(0.034, brushed_noise(t, 12, 6) * envelope(t, 0.002, 0.021), 0.68, 0.17)
    cue.save("paper-shot", 0.30)

    # A dry, pitched wooden knock cuts through the paper shot.
    cue = Take(0.17)
    t = timeline(0.16)
    knock = np.sin(TAU * (213 * t + 3.1 * (1 - np.exp(-t * 63))))
    click = brushed_noise(t, 21, 2) * np.exp(-t * 90)
    cue.add(0, (knock + 0.56 * click) * envelope(t, 0.002, 0.039))
    cue.add(0.019, bell(68, 0.105, 0.025), 0.27, -0.17)
    cue.save("enemy-hit", 0.62)

    # The player's shell resonates lower and longer than an enemy impact.
    cue = Take(0.37)
    t = timeline(0.36)
    shell = TAU * (84 * t + 4.3 * (1 - np.exp(-t * 28)))
    cue.add(0, (np.sin(shell) + 0.29 * np.sin(2.71 * shell)) * envelope(t, 0.004, 0.094))
    cue.add(0.048, bell(48, 0.29, 0.085), 0.5)
    cue.save("player-hurt", 0.73)

    cue = Take(0.34)
    cue.add(0, bell(83, 0.18, 0.051), 0.78, -0.13)
    cue.add(0.069, bell(90, 0.26, 0.080), 1, 0.16)
    cue.save("coin", 0.46)

    cue = Take(0.51)
    for i, note in enumerate((62, 69, 74)):
        t = timeline(0.27)
        bubble = np.sin(TAU * (pitch(note) * t - 2.1 * (1 - np.exp(-t * 32))))
        cue.add(i * 0.092, bubble * envelope(t, 0.011, 0.071), 1 - i * 0.11, (i - 1) * 0.2)
    cue.save("potion", 0.49)

    cue = Take(0.64)
    for i, note in enumerate((55, 50, 43)):
        cue.add(i * 0.126, bell(note, 0.35, 0.094), 1 - i * 0.09, (1 - i) * 0.23)
    cue.save("stairs", 0.48)

    # The editor boss boots in fifths, charges its cable, then releases one of three attacks.
    cue = Take(0.69)
    for i, note in enumerate((38, 45, 50)):
        cue.add(i * 0.085, pluck(note, 0.46, 0.18), 1 - i * 0.13, (i-1) * 0.22)
    cue.save("boss-wake", 0.56)

    cue = Take(0.35)
    t = timeline(0.35)
    phase = TAU * (170*t + 500*t*t)
    cue.add(0, np.sin(phase + 1.4*np.sin(2*phase)) * envelope(t, 0.08, 0.45, 0.05))
    cue.save("boss-charge", 0.37)

    cue = Take(0.33)
    t = timeline(0.19)
    chirp = np.sin(TAU * (210*t + 14*(1-np.exp(-34*t)))) * envelope(t, 0.004, 0.055)
    for i, pan in enumerate((-0.5, 0, 0.5)):
        cue.add(i * 0.054, chirp, 1-i*0.1, pan)
    cue.save("boss-volley", 0.52)

    cue = Take(0.60)
    t = timeline(0.48)
    cue.add(0, drum(0.56, 49, 4.5, 0.14))
    for i in range(3):
        cue.add(i * 0.053, brushed_noise(t, 401+i, 17) * envelope(t, 0.004, 0.09), 0.75, (i-1)*0.48)
    cue.save("boss-slam", 0.69)

    cue = Take(0.40)
    t = timeline(0.30)
    for i, pan in enumerate((-0.66, -0.12, 0.63)):
        whip = brushed_noise(t, 420+i, 3+i*2) * envelope(t, 0.034, 0.055)
        cue.add(i*0.04, whip, 1, pan)
    cue.add(0.13, bell(53, 0.23, 0.055), 0.45, 0.6)
    cue.save("boss-sweep", 0.55)

    cue = Take(0.73)
    for i, note in enumerate((69, 64, 58, 50, 38)):
        cue.add(i * 0.081, pluck(note, 0.39, 0.12), 0.8+i*0.05, 0.22*(-1)**i)
    cue.save("boss-defeat", 0.57)

    # Claude's beam drops in pitch, with a flickering overtone while the eye is open.
    cue = Take(0.54)
    t = timeline(0.50)
    phase = TAU * (185*t + 17*(1-np.exp(-23*t)))
    beam = np.sin(phase + 1.8*np.sin(2.01*phase)) * (0.78 + 0.22*np.cos(TAU*24*t))
    cue.add(0, beam * envelope(t, 0.006, 0.38, 0.09))
    cue.save("boss-beam", 0.49)

    cue = Take(0.72)
    cue.add(0, drum(0.50, 44, 3.8, 0.24))
    for i, note in enumerate((50, 57, 62, 65, 69)):
        cue.add(i*0.075, bell(note, 0.39, 0.17), 0.7, (i-2)*0.22)
    cue.save("boss-shift", 0.57)


def pluck(note, length, decay):
    t = timeline(length)
    phase = TAU * pitch(note) * t
    strings = np.sin(phase) + 0.32 * np.sin(2 * phase) + 0.20 * np.exp(-t * 4) * np.sin(3 * phase)
    return strings * envelope(t, 0.009, decay, 0.065)


def felt(note, length):
    t = timeline(length)
    phase = TAU * pitch(note) * t
    reed = 0.68 * np.sin(phase) + 0.24 * np.sin(phase * 1.003 + 0.1) + 0.08 * np.sin(phase * 3)
    return reed * envelope(t, 0.22, length * 1.5, 0.34)


def melody(take, at, note, length, level, pan):
    tine = bell(note, length, length * 0.34)
    take.add(at, tine, level, pan)
    take.add(at + 0.123, tine, level * 0.19, -0.5)
    take.add(at + 0.248, tine, level * 0.10, 0.55)


def lobby():
    # "등잔 아래": 48 bars of waltz. Theme, answering phrase, low-register trio, then a varied return.
    beat = 60 / 90
    chords = [(50, 57, 65, 69), (46, 53, 62, 65), (53, 60, 64, 69), (45, 52, 61, 67),
              (50, 57, 65, 72), (48, 55, 64, 67), (43, 50, 58, 65), (45, 52, 62, 67),
              (46, 53, 62, 69), (53, 57, 64, 69), (45, 52, 61, 67), (50, 57, 62, 65)]
    tune = [[(0, 74), (1.5, 69), (2, 72)], [(0, 77), (2, 74)],
            [(0.5, 72), (1.5, 69)], [(0, 73), (1.5, 76), (2.5, 67)],
            [(0, 74), (1, 77), (2, 81)], [(0, 79), (1.5, 76)],
            [(0.5, 77), (1.5, 74), (2.5, 70)], [(0, 69), (2, 73)],
            [(0, 74), (1.5, 69), (2, 72)], [(0, 77), (1, 76), (2.5, 72)],
            [(0, 73), (1.5, 69), (2, 67)], [(0, 74), (2.5, 69)]]
    bridge_chords = [(53,60,65,69), (48,55,64,67), (50,57,65,69), (46,53,62,65),
                     (43,50,58,62), (48,55,64,70), (53,60,64,69), (52,59,62,68),
                     (45,52,60,67), (46,53,62,69), (43,50,58,65), (45,52,61,67)]
    bridge = [[(0,77),(1,79),(2.5,81)], [(0,79),(2,76)], [(0.5,77),(1.5,74),(2.5,72)],
              [(0,70),(2,74)], [(0,74),(1,70),(2,67)], [(1,72),(1.75,76),(2.5,79)],
              [(0,81),(2,79)], [(0.5,80),(2,76)], [(0,72),(1.5,69)], [(0.5,70),(1.5,74),(2.5,77)],
              [(0,79),(2,77)], [(0,76),(2,73)]]
    trio_chords = [chords[i] for i in (6,1,2,0,5,6,9,3,4,8,10,11)]
    trio = [[(0,67),(2,65)], [(0,62),(1.5,65)], [(0,69),(2.5,67)], [(0,65)],
            [(1,64),(2,67)], [(0,70),(2,67)], [(0.5,69),(1.5,72)], [(0,73),(2,69)],
            [(0,74),(1.5,72),(2,69)], [(0,70),(2.5,74)], [(0,73),(2,76)], [(0,77),(2,72)]]
    reprise = [list(bar) for bar in tune]
    reprise[1] = [(0,77),(1.5,81),(2.5,77)]
    reprise[5] = [(0,79),(1,76),(2.5,72)]
    reprise[9] = [(0,81),(1.5,77),(2.5,76)]
    reprise[11] = [(0,74),(2,65),(2.5,69)]
    chords = chords + bridge_chords + trio_chords + chords
    tune = tune + bridge + trio + reprise
    song = Take(len(chords) * 3 * beat, loop=True)
    for bar, (root, fifth, third, colour) in enumerate(chords):
        down = bar * 3 * beat
        song.add(down, pluck(root - 12, 2.45 * beat, 0.65), 0.66, -0.10)
        in_trio = 24 <= bar < 36
        song.add(down + beat, pluck(third, 1.18, 0.33), 0.15 if in_trio else 0.26, -0.33)
        song.add(down + 2 * beat, pluck(fifth, 0.96, 0.26), 0.23, 0.28)
        song.add(down + 1.53 * beat, bell(colour, 0.52, 0.14), 0.13, 0.48)
        song.add(down, felt(third - 12, 3.2 * beat), 0.16, -0.41)
        song.add(down + 0.031, felt(colour - 12, 3.14 * beat), 0.13, 0.44)
        for offset, note in tune[bar]:
            if in_trio:
                song.add(down + offset * beat, pluck(note, 1.35, 0.48), 0.69, -0.16)
            else:
                melody(song, down + offset * beat, note, 1.35 if offset == 0 else 0.92,
                       0.66 if offset == 0 else 0.51, 0.10)
        if in_trio or bar >= 36:
            # A distant tine answers the trio's strings, then stays on for the return.
            answer = (third, fifth + 12) if bar % 2 == 0 else (colour, third)
            for offset, note in zip((0.75, 2.25), answer):
                melody(song, down + offset * beat, note, 0.85, 0.20, 0.39)
    song.save("lobby", 0.63)


def drum(length, base, bend, decay):
    t = timeline(length)
    phase = TAU * (base * t + bend * (1 - np.exp(-t * 35)))
    return np.sin(phase) * envelope(t, 0.003, decay)


def dungeon():
    # "먹빛 계단": 48 bars of broken pulse, a half-time passage and a more urgent return.
    beat = 60 / 112
    roots = (38, 38, 34, 36, 38, 41, 39, 33, 38, 36, 34, 33, 43, 39, 33, 33)
    figures = [[(0.5, 62), (2, 57), (2.75, 60)], [], [(0, 65), (2.5, 62)], [(3, 60)],
               [(0.5, 62), (1.25, 65), (2.75, 69)], [(1, 67), (3, 64)], [(0, 63), (2, 62)], [(2.5, 61)],
               [(0.5, 74), (2, 69), (2.75, 72)], [(0, 67), (3, 64)], [(0, 65), (1.5, 62)], [],
               [(0, 67), (1.75, 65), (3, 62)], [(1, 63), (2.5, 58)], [(0.5, 61), (2, 64)], [(1, 61), (3.5, 57)]]
    passage_roots = (34, 36, 38, 38, 43, 41, 39, 33, 38, 41, 43, 36, 34, 39, 33, 33)
    passage = [[(0,65),(2.5,62)], [(1.5,64),(3.5,67)], [(0,69)], [(2,65),(3,62)],
               [(0.5,70),(2,67)], [(1,69),(3,65)], [(0,67),(1.75,63)], [(2,61),(3,64)],
               [(0,62),(1.5,65),(3,69)], [(0.75,72),(2.5,69)], [(1,70),(3,67)], [(0,64),(2.5,60)],
               [(0,62),(1.5,65)], [(0.5,63),(3,58)], [(1,61),(2,64),(3,67)], [(0.5,69),(3.5,61)]]
    return_roots = (38, 38, 34, 36, 43, 41, 39, 33, 38, 36, 34, 41, 43, 39, 33, 38)
    reprise = [list(bar) for bar in figures]
    reprise[1] = [(1.75,65),(3,62)]
    reprise[4] = [(0.5,67),(1.25,70),(2.75,74)]
    reprise[9] = [(0,72),(2,67),(3.5,64)]
    reprise[11] = [(1,69),(2.5,72)]
    reprise[15] = [(0,62),(2,57),(3.5,60)]
    roots = roots + passage_roots + return_roots
    figures = figures + passage + reprise
    song = Take(len(roots) * 4 * beat, loop=True)
    kick = drum(0.23, 56, 2.9, 0.055)
    rim = drum(0.12, 181, 1.1, 0.025)
    for bar, root in enumerate(roots):
        down = bar * 4 * beat
        # A lopsided bass pattern with a shorter answering phrase in alternate bars.
        half_time = 16 <= bar < 32
        bass = [(0, 0, 0.86), (1.5, 7, 0.37), (2, 0, 0.63), (2.75 if bar % 2 == 0 else 3.5, 12, 0.42)]
        if half_time:
            bass = [(0, 0, 1.65), (1.75, 12, 0.35), (2.5, 7, 0.90)]
        for offset, interval, span in bass:
            song.add(down + offset * beat, pluck(root + interval, span * beat, 0.24), 0.72, -0.09)
        song.add(down, kick, 0.73)
        song.add(down + (3.5 if half_time else 2.5 if bar % 4 == 3 else 2) * beat, kick, 0.49)
        for offset in ((2,) if half_time else (1, 3)):
            song.add(down + offset * beat, rim, 0.35, 0.17)
            t = timeline(0.12)
            brush = brushed_noise(t, 100 + bar * 4 + offset, 5) * envelope(t, 0.002, 0.035)
            song.add(down + offset * beat, brush, 0.49, -0.25)
        for eighth in (1, 3, 5, 7):
            t = timeline(0.11 if eighth == 7 else 0.058)
            hat = brushed_noise(t, 200 + bar * 8 + eighth, 2) * envelope(t, 0.003, 0.014)
            song.add(down + eighth * beat / 2, hat, 0.16, 0.35 if eighth % 4 == 1 else -0.35)
        song.add(down, felt(root + 19, 4.2 * beat), 0.14, 0.46)
        if bar % 4 == 3:
            song.add(down + 3.25 * beat, drum(0.25, 102, 2.4, 0.06), 0.31, -0.3)
        if half_time:
            song.add(down + beat, felt(root + 24, 3.2 * beat), 0.22, -0.39)
        if bar >= 32:
            for offset, interval in ((0.75, 19), (2.25, 12), (3.25, 19)):
                song.add(down + offset * beat, pluck(root+interval, 0.31, 0.087), 0.25, 0.33)
        for offset, note in figures[bar]:
            melody(song, down + offset * beat, note, 0.85, 0.48, 0.03)
    song.save("dungeon", 0.69)


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    effects()
    lobby()
    dungeon()
