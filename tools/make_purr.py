"""Synthesises the charm purr: a soft, muffled cat purr, our own, from a low rumble pulsed about 25 times a second.

Run: python tools/make_purr.py   (needs numpy and ffmpeg with libvorbis on the PATH)

Writes assets/uphone/sounds/charm_purr.ogg and adds "charm.purr" to assets/uphone/sounds.json (other entries stay).
ui/CharmLink plays it, quietly, while the other half of a cat heart is within 3 blocks.
"""
import json
import os
import subprocess
import tempfile
import wave

import numpy as np

RATE = 44100
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone")


def lowpass(sig, cutoff):
    a = 1 - np.exp(-2 * np.pi * cutoff / RATE)
    out = np.empty_like(sig)
    y = 0.0
    for i, x in enumerate(sig):
        y += a * (x - y)
        out[i] = y
    return out


def purr(seconds=2.4, seed=7):
    n = int(RATE * seconds)
    t = np.arange(n) / RATE
    rng = np.random.default_rng(seed)
    # the rumble: a low, slightly wandering tone with a few harmonics, plus a little breathy noise
    wander = 1 + 0.03 * np.sin(2 * np.pi * 0.7 * t) + 0.015 * np.sin(2 * np.pi * 1.9 * t)
    phase = 2 * np.pi * np.cumsum(92 * wander) / RATE
    tone = sum(np.sin(k * phase + k) / k ** 0.8 for k in range(1, 7))
    breath = lowpass(rng.standard_normal(n), 420) * 3.0
    # the purr itself: the rumble is switched on and off about 24 times a second, with a little jitter
    rate = 24 * (1 + 0.04 * np.sin(2 * np.pi * 0.5 * t))
    pulse = np.cumsum(rate) / RATE
    gate = 0.5 + 0.5 * np.sin(2 * np.pi * pulse - 1.2)
    gate = gate ** 1.6
    sig = (tone * 0.8 + breath) * (0.25 + 0.75 * gate)
    # breathing in and out: swells twice over the clip, silent at both ends so it can repeat
    swell = np.sin(np.pi * t / seconds) ** 2 * (0.75 + 0.25 * np.sin(2 * np.pi * 2 * t / seconds - 1.5))
    sig = lowpass(lowpass(sig * swell, 520), 640)  # muffled, as if heard through a pocket
    return sig / np.max(np.abs(sig)) * 0.8


def main():
    sig = purr()
    out = os.path.join(ROOT, "sounds")
    os.makedirs(out, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "charm_purr.wav")
        with wave.open(wav, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes((sig * 32767).astype("<i2").tobytes())
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "3",
                        os.path.join(out, "charm_purr.ogg")], check=True)
    path = os.path.join(ROOT, "sounds.json")
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    data["charm.purr"] = {"sounds": ["uphone:charm_purr"]}
    with open(path, "w", newline="\n", encoding="utf-8") as f:
        f.write('{\n' + ',\n'.join('  %s: %s' % (json.dumps(k), json.dumps(v)) for k, v in data.items()) + '\n}\n')
    print("wrote charm_purr.ogg")


if __name__ == "__main__":
    main()
