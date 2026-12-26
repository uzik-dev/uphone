"""The icon of Tik-Tak (short videos; the app id is loops), in both looks: the phone's squircle and the Android circle.

Run: python tools/make_loops_icons.py   (needs Pillow)

Only loops.png is written, here and in the android folder; nothing else is touched. The mark is a ticking dial with a
play sign in it: the app's own, nothing of another service's logo.
"""
import os

from PIL import Image, ImageDraw

from make_android_icons import N, OUT, WHITE, box, p, poly
from make_textures import ICON, icon

YELLOW, INK = "#ffd60a", "#0b5563"


def loops(d):
    """A round dial with a play sign for its face, a button on top, and two marks either side: tick, tock."""
    box(d, 45, 14, 55, 24, WHITE, 3)
    d.ellipse((p(26), p(22), p(74), p(70)), fill=WHITE)
    poly(d, [(43, 34), (43, 58), (63, 46)], INK)
    for side in (-1, 1):
        for r, colour in ((31, YELLOW), (39, YELLOW)):
            span = (p(50 - r), p(46 - r), p(50 + r), p(46 + r))
            d.arc(span, -24 if side > 0 else 156, 24 if side > 0 else 204, fill=colour, width=int(p(4.5)))
    box(d, 30, 76, 70, 82, YELLOW, 3)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    icon("loops", (20, 160, 170), (8, 78, 104), lambda d, n: loops(d))
    img = Image.new("RGBA", (N, N), "#0e6e82")
    loops(ImageDraw.Draw(img))
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, N - 1, N - 1), fill=255)
    img.putalpha(mask)
    img.resize((ICON, ICON), Image.LANCZOS).save(os.path.join(OUT, "loops.png"))
    print("loops icon")
