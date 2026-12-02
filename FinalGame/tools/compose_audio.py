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
    def __init__(self, seconds):
        self.samples = np.zeros((round(seconds * RATE), 2))

    def add(self, seconds, mono, level=1.0, pan=0.0):
        start = round(seconds * RATE)
        length = min(len(mono), len(self.samples) - start)
        if length > 0:
            angle = (pan + 1) * np.pi / 4
            self.samples[start:start + length] += mono[:length, None] * level * np.array([np.cos(angle), np.sin(angle)])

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


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    effects()
