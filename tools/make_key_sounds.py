"""Synthesises the phone's keyboard clicks: our own, from a decaying tone and a tick of noise, not recordings of anything.

Run: python tools/make_key_sounds.py   (needs numpy and ffmpeg with libvorbis on the PATH)

Writes assets/uphone/sounds/key_letter.ogg, key_delete.ogg and key_space.ogg; assets/uphone/sounds.json names them
key.letter, key.delete and key.space, which audio/KeySounds plays through the phone's own sound channel.
"""
import os
import subprocess
import tempfile
import wave

import numpy as np

RATE = 44100
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone", "sounds")


def lowpass(sig, cutoff):
    """A gentle one-pole low-pass: takes the thin, bright edge off a click."""
    a = 1 - np.exp(-2 * np.pi * cutoff / RATE)
    out = np.empty_like(sig)
    y = 0.0
    for i, x in enumerate(sig):
        y += a * (x - y)
        out[i] = y
    return out


def click(freq, drop, ring_ms, tick_ms, tick, length_ms, seed, soft=3200):
    """A soft, warm key tap: a low tone that falls a little and dies away, with a muffled thump of noise at the start.

    The body sits at 0.8-1.5 kHz (it used to be 1-2.3 kHz with a bright tick), the upper partial is only a fifth above
    and quiet, the attack is a millisecond and a half, and everything goes through a low-pass at `soft` Hz."""
    n = int(RATE * length_ms / 1000)
    t = np.arange(n) / RATE
    pitch = freq * (1 - drop * np.minimum(1, t / (length_ms / 1000)))
    phase = 2 * np.pi * np.cumsum(pitch) / RATE
    body = np.sin(phase) * np.exp(-t / (ring_ms / 1000)) + 0.18 * np.sin(1.5 * phase) * np.exp(-t / (ring_ms / 2000))
    noise = lowpass(np.random.default_rng(seed).standard_normal(n), 1800) * np.exp(-t / (tick_ms / 1000))
    sig = lowpass(body + tick * noise * 3, soft)
    fade = int(RATE * 0.0015)
    sig[:fade] *= np.linspace(0, 1, fade)
    tail = int(RATE * 0.008)
    sig[-tail:] *= np.linspace(1, 0, tail)
    return sig / np.max(np.abs(sig)) * 0.7


SOUNDS = {
    "key_letter": click(1500, 0.16, 8, 1.6, 0.16, 60, 1),
    "key_delete": click(1100, 0.2, 10, 1.8, 0.15, 65, 2),
    "key_space": click(800, 0.22, 13, 2.0, 0.14, 80, 3, 2600),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, sig in SOUNDS.items():
        with tempfile.TemporaryDirectory() as tmp:
            wav = os.path.join(tmp, name + ".wav")
            with wave.open(wav, "wb") as w:
                w.setnchannels(1)
                w.setsampwidth(2)
                w.setframerate(RATE)
                w.writeframes((sig * 32767).astype("<i2").tobytes())
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "4",
                            os.path.join(OUT, name + ".ogg")], check=True)
    import json
    sounds = os.path.join(OUT, "..", "sounds.json")
    try:
        with open(sounds, encoding="utf-8") as f:
            data = json.load(f)  # keep other entries (charm.purr)
    except FileNotFoundError:
        data = {}
    for n in SOUNDS:
        data["key.%s" % n[4:]] = {"sounds": ["uphone:%s" % n]}
    with open(sounds, "w", newline="\n", encoding="utf-8") as f:
        f.write('{\n' + ',\n'.join('  %s: %s' % (json.dumps(k), json.dumps(v)) for k, v in data.items()) + '\n}\n')
    print("wrote", ", ".join(SOUNDS))


if __name__ == "__main__":
    main()
