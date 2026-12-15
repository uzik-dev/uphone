"""The icons of the Calendar, the Dictaphone and the software update screen, in both looks.

Run: python tools/make_batch_d_icons.py   (needs Pillow)

The phone's own look comes from make_textures.icon and the Android one is drawn the way make_android_icons.main does;
only these three are written, nothing else is touched.
"""
import os

from PIL import Image, ImageDraw

from make_android_icons import BLUE, INK, N, OUT, RED, WHITE, box, dot, line, p, poly, ring
from make_textures import ICON, icon


def calendar(d):
    """A page of a calendar: a red top with two rings, a grid of days and today marked."""
    box(d, 22, 24, 78, 80, WHITE, 7)
    box(d, 22, 24, 78, 40, RED, 7)
    box(d, 22, 33, 78, 40, RED)
    for x in (35, 65):
        box(d, x - 2.5, 17, x + 2.5, 30, INK, 2.5)
    for r in range(3):
        for c in range(4):
            x, y = 31 + c * 12, 49 + r * 9.5
            if r == 1 and c == 2:
                dot(d, x, y, 5, BLUE)
            else:
                box(d, x - 3, y - 2.5, x + 3, y + 2.5, "#c4c7cc", 1)


def dictaphone(d):
    """A microphone with a stand, and a wave on each side."""
    box(d, 40, 18, 60, 54, WHITE, 10)
    d.arc((p(31), p(34), p(69), p(70)), 0, 180, fill=WHITE, width=int(p(5)))
    line(d, [(50, 70), (50, 80)], 5, WHITE)
    line(d, [(40, 80), (60, 80)], 5, WHITE)
    for side in (-1, 1):
        d.arc((p(50 + side * 24 - 10), p(24), p(50 + side * 24 + 10), p(48)), 270 if side > 0 else 90,
              450 if side > 0 else 270, fill=WHITE, width=int(p(3.5)))


def update(d):
    """An arrow down into a ring: new software comes in."""
    ring(d, 50, 50, 25, 6, WHITE)
    line(d, [(50, 33), (50, 56)], 7, WHITE)
    poly(d, [(37, 52), (63, 52), (50, 68)], WHITE)


# name, the phone's tile (top, bottom), the Android tile, the drawing
ART = (
    ("calendar", (90, 170, 250), (30, 110, 235), BLUE, calendar),
    ("dictaphone", (74, 74, 80), (22, 22, 26), "#202124", dictaphone),
    ("update", (156, 158, 168), (98, 100, 112), "#5f6368", update),
)

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for name, top, bottom, tile, glyph in ART:
        icon(name, top, bottom, lambda d, n, glyph=glyph: glyph(d))
        img = Image.new("RGBA", (N, N), tile)
        glyph(ImageDraw.Draw(img))
        mask = Image.new("L", (N, N), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, N - 1, N - 1), fill=255)
        img.putalpha(mask)
        img.resize((ICON, ICON), Image.LANCZOS).save(os.path.join(OUT, name + ".png"))
    print(len(ART), "icons")
