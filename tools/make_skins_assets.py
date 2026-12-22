"""The picture assets of the "Skins" app: the app's icon and a few made-up example skins (64x64, new layout).

The example skins are drawn here and belong to nobody; the author of the channel's own works replace them (see
src/main/resources/assets/uphone/skins.json, where each work is listed and the examples are marked "demo").

Run: python tools/make_skins_assets.py   (needs Pillow)
"""
import os
import random

from PIL import Image, ImageDraw

import make_textures

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "uphone", "textures", "skins")

GUI = os.path.join(HERE, "..", "src", "main", "resources", "assets", "uphone", "textures", "gui", "skins")

SKIN = (246, 205, 170, 255)


def px(img, x, y, c):
    img.putpixel((x, y), c)


def fill(img, x, y, w, h, c):
    for j in range(h):
        for i in range(w):
            px(img, x + i, y + j, c)


def box(img, ox, oy, w, d, h, c, top=None):
    """All six faces of a box whose net starts at (ox, oy): w wide, d deep, h tall."""
    fill(img, ox + d, oy, w, d, top or c)  # top
    fill(img, ox + d + w, oy, w, d, top or c)  # bottom
    fill(img, ox, oy + d, d, h, c)  # right
    fill(img, ox + d, oy + d, w, h, c)  # front
    fill(img, ox + d + w, oy + d, d, h, c)  # left
    fill(img, ox + 2 * d + w, oy + d, w, h, c)  # back


def head(img, hair, eyes=(255, 255, 255, 255), pupil=(40, 40, 70, 255), fringe=3, bow=None):
    box(img, 0, 0, 8, 8, 8, SKIN, top=hair)
    # hair on the base layer: the fringe on the front, the top of the sides, the whole back
    fill(img, 8, 8, 8, fringe, hair)
    fill(img, 0, 8, 8, 4, hair)
    fill(img, 16, 8, 8, 4, hair)
    fill(img, 24, 8, 8, 8, hair)
    # the face
    for x, p in ((9, eyes), (10, pupil), (13, pupil), (14, eyes)):
        px(img, x, 12, p)
    fill(img, 11, 14, 2, 1, (200, 110, 110, 255))
    # the hat layer: the hair standing off the head
    fill(img, 32, 0, 32, 8, (0, 0, 0, 0))
    fill(img, 40, 8, 8, 2, hair)
    fill(img, 32, 8, 8, 8, hair)
    fill(img, 48, 8, 8, 8, hair)
    fill(img, 56, 8, 8, 8, hair)
    fill(img, 40, 10, 1, 4, hair)
    fill(img, 47, 10, 1, 4, hair)
    if bow:
        fill(img, 41, 8, 2, 2, bow)
        fill(img, 45, 8, 2, 2, bow)


def body(img, c, trim=None, slim=True):
    box(img, 16, 16, 8, 4, 12, c)
    if trim:
        fill(img, 20, 20, 8, 2, trim)
        fill(img, 23, 20, 2, 12, trim)
    arm = 3 if slim else 4
    box(img, 40, 16, arm, 4, 12, c)
    box(img, 32, 48, arm, 4, 12, c)
    for ox, oy in ((40, 16), (32, 48)):
        fill(img, ox, oy + 4 + 10, 4, 2, SKIN)  # the hands
        fill(img, ox + 4, oy + 4 + 10, arm, 2, SKIN)
        fill(img, ox + 4 + arm, oy + 4 + 10, 4, 2, SKIN)
        fill(img, ox + 8 + arm, oy + 4 + 10, arm, 2, SKIN)
    if trim:
        for ox, oy in ((40, 16), (32, 48)):
            fill(img, ox, oy + 4 + 8, 4 + arm * 2 + 4, 2, trim)


def legs(img, c, shoes):
    for ox, oy in ((0, 16), (16, 48)):
        box(img, ox, oy, 4, 4, 12, c)
        fill(img, ox, oy + 4 + 10, 16, 2, shoes)


def overlay_clothes(img, c, slim=True):
    """The jacket layer a little lighter than the body, so the layers can be told apart."""
    light = tuple(min(255, v + 18) for v in c[:3]) + (255,)
    box(img, 16, 32, 8, 4, 12, light)
    fill(img, 16, 32 + 4 + 10, 24, 2, (0, 0, 0, 0))
    arm = 3 if slim else 4
    box(img, 40, 32, arm, 4, 12, light)
    box(img, 48, 48, arm, 4, 12, light)
    fill(img, 40, 32 + 4 + 10, 16, 2, (0, 0, 0, 0))
    fill(img, 48, 48 + 4 + 10, 16, 2, (0, 0, 0, 0))


def make(name, hair, clothes, trim, pants, shoes, slim, bow=None):
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    head(img, hair, bow=bow)
    body(img, clothes, trim, slim)
    legs(img, pants, shoes)
    # the clothes layer is left empty: only the hair stands off the body
    grain(img, name)
    os.makedirs(OUT, exist_ok=True)
    img.save(os.path.join(OUT, name + ".png"))


def grain(img, seed):
    """A little pixel noise, as hand-painted skins have: flat colours look like plastic on a turning model."""
    r = random.Random(seed)
    for y in range(64):
        for x in range(64):
            red, green, blue, a = img.getpixel((x, y))
            if a:
                d = r.choice((-10, -5, 0, 0, 0, 5, 8))
                img.putpixel((x, y), tuple(max(0, min(255, v + d)) for v in (red, green, blue)) + (a,))


def rounded(w, h, radius, paint):
    """A w by h picture with smooth round corners, painted by paint(x, y) with both from 0 to 1."""
    img = Image.new("RGBA", (w, h))
    img.putdata([paint(x / (w - 1), y / (h - 1)) for y in range(h) for x in range(w)])
    mask = Image.new("L", (w * 4, h * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, w * 4 - 1, h * 4 - 1), radius * 4, fill=255)
    img.putalpha(mask.resize((w, h), Image.LANCZOS))
    return img


def studio(x, y):
    """The backdrop a model stands before: light in the middle, darker to the edges."""
    far = min(1.0, ((x - .5) ** 2 * 1.5 + (y - .34) ** 2) ** .5 / .85)
    inner, outer = (205, 204, 212), (78, 77, 86)
    return tuple(round(a + (b - a) * far) for a, b in zip(inner, outer)) + (255,)


def pink_violet(x, y):
    left, right = (255, 141, 178), (176, 124, 255)
    return tuple(round(a + (b - a) * x) for a, b in zip(left, right)) + (255,)


def shadow():
    w, h = 128, 40
    img = Image.new("RGBA", (w, h))
    for y in range(h):
        for x in range(w):
            far = ((x / (w - 1) * 2 - 1) ** 2 + (y / (h - 1) * 2 - 1) ** 2) ** .5
            img.putpixel((x, y), (0, 0, 0, round(120 * max(0, 1 - far) ** .7)))
    return img


def tab_icon(kind):
    """Grid, plus in a circle, paper plane: white, tinted in the game."""
    n = 128
    img = Image.new("RGBA", (n, n), (255, 255, 255, 0))
    d = ImageDraw.Draw(img)
    white, line = (255, 255, 255, 255), 11
    if kind == "shop":
        for x in (16, 72):
            for y in (16, 72):
                d.rounded_rectangle((x, y, x + 40, y + 40), 12, outline=white, width=line)
    elif kind == "order":
        d.ellipse((12, 12, 116, 116), outline=white, width=line)
        d.line((64, 36, 64, 92), fill=white, width=line)
        d.line((36, 64, 92, 64), fill=white, width=line)
    else:
        d.line([(14, 58), (114, 18), (92, 108), (58, 80), (14, 58)], fill=white, width=line, joint="curve")
        d.line((58, 80, 114, 18), fill=white, width=line)
    return img.resize((32, 32), Image.LANCZOS)


def gui():
    os.makedirs(GUI, exist_ok=True)
    rounded(264, 312, 30, studio).save(os.path.join(GUI, "tile.png"))      # 88 x 104 on the phone
    rounded(528, 336, 42, studio).save(os.path.join(GUI, "hero.png"))      # 176 x 112
    rounded(528, 576, 48, studio).save(os.path.join(GUI, "view.png"))      # 176 x 192
    rounded(528, 78, 33, pink_violet).save(os.path.join(GUI, "button.png"))  # 176 x 26
    shadow().save(os.path.join(GUI, "shadow.png"))
    for kind in ("shop", "order", "channel"):
        tab_icon(kind).save(os.path.join(GUI, "tab_" + kind + ".png"))


def variant(source, name, paint):
    img = Image.open(os.path.join(OUT, source + ".png")).convert("RGBA")
    paint(img)
    img.save(os.path.join(OUT, name + ".png"))


def santa(img):
    """A New Year hat on the second layer of the head."""
    red, white = (214, 40, 52, 255), (244, 244, 248, 255)
    fill(img, 40, 0, 8, 8, red)
    fill(img, 43, 2, 2, 2, white)  # the bobble, seen from above
    for x in (32, 40, 48, 56):
        fill(img, x, 8, 8, 2, red)
        fill(img, x, 10, 8, 1, white)


def plain(img):
    """The same figure before the rework: flat colours, no grain, no hair standing off."""
    fill(img, 32, 0, 32, 16, (0, 0, 0, 0))
    q = img.quantize(colors=6, method=Image.Quantize.FASTOCTREE).convert("RGBA")
    grey = q.convert("LA").convert("RGBA")
    img.paste(Image.blend(q, grey, 0.45), (0, 0))


def heart(full):
    n = 128
    img = Image.new("RGBA", (n, n), (255, 255, 255, 0))
    d = ImageDraw.Draw(img)

    def shape(k, colour):
        c = n / 2
        for box_ in ((-48, -40, 4, 12), (-4, -40, 48, 12)):
            d.ellipse([c + v * k for v in box_], fill=colour)
        d.polygon([(c - 45.5 * k, c - 2 * k), (c + 45.5 * k, c - 2 * k), (c, c + 46 * k)], fill=colour)

    shape(1.15, (255, 255, 255, 255))
    if not full:
        shape(0.82, (255, 255, 255, 0))
    return img.resize((32, 32), Image.LANCZOS)


def head_icon(d, n):
    """The icon's picture: a pink-haired block head."""
    cell = n / 12
    hair, skin = (255, 156, 196, 255), SKIN
    d.rectangle((n * .20, n * .16, n * .80, n * .84), fill=(0, 0, 0, 40))
    for y in range(8):
        for x in range(8):
            c = skin
            if y < 3 or x == 0 or x == 7 and y < 6:
                c = hair
            if y == 4 and x in (1, 6):
                c = (255, 255, 255, 255)
            if y == 4 and x in (2, 5):
                c = (60, 50, 110, 255)
            if y == 6 and x in (3, 4):
                c = (214, 110, 120, 255)
            d.rectangle((n * .20 + x * cell, n * .17 + y * cell, n * .20 + (x + 1) * cell, n * .17 + (y + 1) * cell), fill=c)


if __name__ == "__main__":
    c = lambda h: tuple(int(h[i:i + 2], 16) for i in (1, 3, 5)) + (255,)
    make("demo_sakura", c("#ff8fbd"), c("#f4f1f6"), c("#ff6fa8"), c("#6a3b8e"), c("#ff7eb2"), True)
    make("demo_cosmo", c("#5a3a26"), c("#e6edf4"), c("#ff8a2a"), c("#e6edf4"), c("#ff8a2a"), False)
    make("demo_elf", c("#e8c55a"), c("#3f9a4c"), c("#e8d27a"), c("#7a5230"), c("#4a3322"), True)
    make("demo_mage", c("#d9dce8"), c("#5b3aa5"), c("#f2c94c"), c("#33264f"), c("#f2c94c"), True)
    make("demo_bow", c("#1d1b22"), c("#b3262e"), c("#f2f2f2"), c("#2a2d3a"), c("#f2f2f2"), True, bow=c("#ff5a7a"))
    variant("demo_bow", "demo_santa", santa)
    variant("demo_elf", "demo_elf_old", plain)
    gui()
    heart(True).save(os.path.join(GUI, "heart_full.png"))
    heart(False).save(os.path.join(GUI, "heart.png"))
    make_textures.icon("skins", (255, 128, 190), (140, 82, 230), head_icon)
    print("ok")
