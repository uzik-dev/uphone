"""The icon of Loops (short videos), in both looks: the phone's squircle and the Android circle.

Run: python tools/make_loops_icons.py   (needs Pillow)

Only loops.png is written, here and in the android folder; nothing else is touched. The mark is a tall card with a
play sign in it, and a ring of arrow running round it: a video that goes round, and a card to swipe away.
"""
import math
import os

from PIL import Image, ImageDraw

from make_android_icons import N, OUT, WHITE, box, p, poly
from make_textures import ICON, icon

YELLOW = "#ffd60a"


def loops(d):
    """A tall card with a play sign, and an open ring with an arrowhead going round it."""
    box(d, 36, 22, 64, 78, WHITE, 7)
    poly(d, [(45, 40), (45, 60), (58, 50)], "#6a3fd8")
    # The ring: most of a circle, open at the top right, ending in an arrowhead.
    box_c = (p(50 - 36), p(50 - 36), p(50 + 36), p(50 + 36))
    d.arc(box_c, 300, 250 + 360, fill=YELLOW, width=int(p(5)))
    a = math.radians(300)
    x, y = 50 + 36 * math.cos(a), 50 + 36 * math.sin(a)
    # the head points along the ring, clockwise on the screen
    tx, ty = -math.sin(a), math.cos(a)
    nx, ny = math.cos(a), math.sin(a)
    tip = (x + tx * 9, y + ty * 9)
    poly(d, [(x + nx * 8, y + ny * 8), (x - nx * 8, y - ny * 8), tip], YELLOW)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    icon("loops", (150, 96, 250), (86, 44, 200), lambda d, n: loops(d))
    img = Image.new("RGBA", (N, N), "#4527a0")
    loops(ImageDraw.Draw(img))
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, N - 1, N - 1), fill=255)
    img.putalpha(mask)
    img.resize((ICON, ICON), Image.LANCZOS).save(os.path.join(OUT, "loops.png"))
    print("loops icon")
