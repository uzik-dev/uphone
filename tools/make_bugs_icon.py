"""The icons of the Bugs app, both shapes. Run: python tools/make_bugs_icon.py   (needs Pillow)"""
import os

from PIL import Image, ImageDraw

from make_android_icons import ICON, N, OUT
from make_textures import icon

BLACK, WHITE, RED = (32, 33, 36, 255), (255, 255, 255, 255), (232, 66, 56, 255)


def beetle(d, n):
    """A ladybird seen from above: what one files here."""
    w = int(n * .035)
    for y, out in ((.47, .42), (.60, .60), (.71, .78)):
        for x, to in ((.30, .15), (.70, .85)):
            d.line([(n * x, n * y), (n * to, n * out)], fill=BLACK, width=w)
    for x, to in ((.43, .35), (.57, .65)):
        d.line([(n * x, n * .28), (n * to, n * .14)], fill=BLACK, width=w)
    d.ellipse((n * .36, n * .20, n * .64, n * .46), fill=BLACK)
    d.ellipse((n * .25, n * .32, n * .75, n * .84), fill=RED)
    d.line([(n * .5, n * .34), (n * .5, n * .84)], fill=BLACK, width=w)
    for x, y in ((.37, .48), (.63, .48), (.35, .66), (.65, .66)):
        d.ellipse((n * (x - .055), n * (y - .055), n * (x + .055), n * (y + .055)), fill=BLACK)


icon("bugs", (255, 244, 214), (255, 222, 150), beetle)

img = Image.new("RGBA", (N, N), WHITE)
beetle(ImageDraw.Draw(img), N)
mask = Image.new("L", (N, N), 0)
ImageDraw.Draw(mask).ellipse((0, 0, N - 1, N - 1), fill=255)
img.putalpha(mask)
img.resize((ICON, ICON), Image.LANCZOS).save(os.path.join(OUT, "bugs.png"))
