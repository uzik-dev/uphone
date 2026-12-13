"""Draws UPhone's own textures: app icons, wallpapers, phone cases and the mod icon.

Everything is drawn at 4x and scaled down, which gives smooth edges.
Run: python tools/make_textures.py   (needs Pillow and numpy)
Only some cases: python tools/make_textures.py wood marble
"""
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "uphone")
ICONS = os.path.join(ROOT, "textures", "gui", "icons")
WALLS = os.path.join(ROOT, "textures", "gui", "wallpapers")
CASE_DIR = os.path.join(ROOT, "textures", "case")  # not textures/item: that folder goes into the item atlas
S = 4  # supersampling
ICON = 96
W = (255, 255, 255, 255)


def gradient(size, top, bottom):
    w, h = size
    img = Image.new("RGBA", size)
    px = img.load()
    for y in range(h):
        t = y / max(1, h - 1)
        c = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,)
        for x in range(w):
            px[x, y] = c
    return img


def squircle_mask(n):
    """iOS-like rounded square: a superellipse with exponent 5."""
    mask = Image.new("L", (n, n), 0)
    px = mask.load()
    r = n / 2
    for y in range(n):
        for x in range(n):
            dx = abs((x + 0.5 - r) / r)
            dy = abs((y + 0.5 - r) / r)
            if dx ** 5 + dy ** 5 <= 1:
                px[x, y] = 255
    return mask


def icon(name, top, bottom, glyph, rotate=0):
    n = ICON * S
    img = gradient((n, n), top, bottom)
    layer = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    glyph(ImageDraw.Draw(layer), n)
    if rotate:
        layer = layer.rotate(rotate, resample=Image.BICUBIC)
    img.alpha_composite(layer)
    out = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    out.paste(img, (0, 0), squircle_mask(n))
    out = out.resize((ICON, ICON), Image.LANCZOS)
    out.save(os.path.join(ICONS, name + ".png"))


def g_store(d, n):
    """A shopping bag with an arrow down into it: things are fetched from here."""
    d.arc((n * .37, n * .17, n * .63, n * .46), 180, 360, fill=W, width=int(n * .05))
    d.rounded_rectangle((n * .23, n * .32, n * .77, n * .81), n * .09, fill=W)
    blue = (30, 110, 235, 255)
    d.rectangle((n * .465, n * .41, n * .535, n * .59), fill=blue)
    d.polygon([(n * .37, n * .56), (n * .63, n * .56), (n * .50, n * .71)], fill=blue)


def g_messages(d, n):
    d.ellipse((n * .18, n * .22, n * .82, n * .70), fill=W)
    d.polygon([(n * .28, n * .58), (n * .22, n * .80), (n * .42, n * .66)], fill=W)


def bezier(p0, p1, p2, p3, steps=24):
    out = []
    for i in range(steps + 1):
        t = i / steps
        u = 1 - t
        out.append(tuple(u ** 3 * p0[k] + 3 * u * u * t * p1[k] + 3 * u * t * t * p2[k] + t ** 3 * p3[k] for k in (0, 1)))
    return out


def g_phone(d, n):
    # The classic handset, upright: the ear piece top left, the mouth piece bottom right, drawn as one outline.
    curves = [
        ((27, 20), (31, 17), (35, 19), (37, 23)),   # top of the ear piece
        ((37, 23), (40, 30), (42, 34), (43, 37)),
        ((43, 37), (45, 41), (42, 44), (37, 48)),   # inner side of the ear piece
        ((37, 48), (42, 59), (50, 66), (60, 71)),   # inner side of the grip
        ((60, 71), (64, 66), (66, 63), (70, 64)),
        ((70, 64), (76, 66), (80, 69), (84, 71)),   # inner side of the mouth piece
        ((84, 71), (88, 74), (86, 79), (83, 83)),
        ((83, 83), (78, 90), (68, 90), (57, 85)),   # the back of the handset
        ((57, 85), (41, 77), (27, 62), (19, 47)),
        ((19, 47), (14, 36), (15, 29), (27, 20)),
    ]
    pts = []
    for c in curves:
        pts += bezier(*c)
    # 100-unit design, a little smaller than the tile and centred
    d.polygon([(n * (.5 + (x - 51) / 100 * .86), n * (.5 + (y - 52) / 100 * .86)) for x, y in pts], fill=W)


def g_video(d, n):
    d.rounded_rectangle((n * .16, n * .32, n * .62, n * .68), n * .07, fill=W)
    d.polygon([(n * .66, n * .46), (n * .84, n * .34), (n * .84, n * .66), (n * .66, n * .54)], fill=W)


def g_contacts(d, n):
    d.ellipse((n * .36, n * .20, n * .64, n * .48), fill=W)
    d.pieslice((n * .22, n * .52, n * .78, n * 1.06), 180, 360, fill=W)


def g_settings(d, n):
    c = n / 2
    for i in range(8):
        a = math.radians(i * 45)
        pts = []
        for da, rr in ((-.16, .25), (-.11, .37), (.11, .37), (.16, .25)):
            pts.append((c + math.cos(a + da) * n * rr, c + math.sin(a + da) * n * rr))
        d.polygon(pts, fill=(230, 230, 235, 255))
    d.ellipse((c - n * .27, c - n * .27, c + n * .27, c + n * .27), fill=(230, 230, 235, 255))
    d.ellipse((c - n * .12, c - n * .12, c + n * .12, c + n * .12), fill=(120, 120, 128, 255))


def g_calc(d, n):
    for row in range(3):
        for col in range(3):
            x = n * (.24 + col * .19)
            y = n * (.24 + row * .19)
            colr = (255, 159, 10, 255) if col == 2 else (165, 165, 170, 255)
            d.ellipse((x, y, x + n * .14, y + n * .14), fill=colr)


def g_weather(d, n):
    d.ellipse((n * .20, n * .18, n * .54, n * .52), fill=(255, 214, 10, 255))
    d.ellipse((n * .30, n * .46, n * .58, n * .74), fill=W)
    d.ellipse((n * .46, n * .38, n * .80, n * .72), fill=W)
    d.rounded_rectangle((n * .30, n * .58, n * .80, n * .74), n * .08, fill=W)


def g_compass(d, n):
    c = n / 2
    d.ellipse((n * .16, n * .16, n * .84, n * .84), outline=W, width=int(n * .05))
    d.polygon([(c, n * .24), (c + n * .08, c), (c - n * .08, c)], fill=(255, 69, 58, 255))
    d.polygon([(c, n * .76), (c + n * .08, c), (c - n * .08, c)], fill=W)


def g_tube(d, n):
    # A small TV with a play triangle: our own video app, not any brand's logo.
    d.rounded_rectangle((n * .18, n * .26, n * .82, n * .70), n * .06, outline=W, width=int(n * .06))
    d.polygon([(n * .44, n * .37), (n * .60, n * .48), (n * .44, n * .59)], fill=W)
    d.rounded_rectangle((n * .36, n * .74, n * .64, n * .79), n * .02, fill=W)


def g_camera(d, n):
    d.rounded_rectangle((n * .16, n * .32, n * .84, n * .76), radius=n * .08, fill=(60, 60, 66, 255))
    d.rounded_rectangle((n * .36, n * .24, n * .58, n * .36), radius=n * .03, fill=(60, 60, 66, 255))
    d.ellipse((n * .34, n * .38, n * .66, n * .70), fill=(25, 25, 28, 255))
    d.ellipse((n * .40, n * .44, n * .60, n * .64), fill=(70, 110, 170, 255))
    d.ellipse((n * .45, n * .48, n * .51, n * .54), fill=(220, 235, 255, 255))
    d.ellipse((n * .72, n * .38, n * .78, n * .44), fill=(255, 200, 60, 255))


def g_photos(d, n):
    c = n / 2
    colors = [(255, 69, 58), (255, 159, 10), (255, 214, 10), (48, 209, 88), (100, 210, 255), (10, 132, 255), (94, 92, 230), (191, 90, 242)]
    for i, col in enumerate(colors):
        a = math.radians(i * 45)
        x, y = c + math.cos(a) * n * .17, c + math.sin(a) * n * .17
        r = n * .14
        d.ellipse((x - r, y - r, x + r, y + r), fill=col + (215,))


def g_notes(d, n):
    d.rectangle((0, 0, n, n * .26), fill=(255, 196, 40, 255))
    for i in range(4):
        y = n * (.42 + i * .13)
        d.line((n * .18, y, n * .82, y), fill=(210, 210, 214, 255), width=int(n * .025))


def g_clock(d, n):
    c = n / 2
    d.ellipse((n * .14, n * .14, n * .86, n * .86), fill=W)
    for i in range(12):
        a = math.radians(i * 30)
        r1, r2 = n * .30, n * .34
        d.line((c + math.cos(a) * r1, c + math.sin(a) * r1, c + math.cos(a) * r2, c + math.sin(a) * r2), fill=(30, 30, 30, 255), width=int(n * .02))
    d.line((c, c, c, n * .26), fill=(30, 30, 30, 255), width=int(n * .035))
    d.line((c, c, n * .68, c + n * .06), fill=(30, 30, 30, 255), width=int(n * .035))
    d.line((c, c + n * .12, c, n * .22), fill=(255, 149, 0, 255), width=int(n * .015))
    d.ellipse((c - n * .03, c - n * .03, c + n * .03, c + n * .03), fill=(255, 149, 0, 255))


def g_ideas(d, n):
    c = n / 2
    d.ellipse((n * .30, n * .18, n * .70, n * .58), fill=W)
    d.polygon([(n * .36, n * .48), (n * .64, n * .48), (n * .60, n * .66), (n * .40, n * .66)], fill=W)
    d.rounded_rectangle((n * .40, n * .68, n * .60, n * .73), radius=n * .02, fill=(255, 255, 255, 230))
    d.rounded_rectangle((n * .42, n * .75, n * .58, n * .80), radius=n * .02, fill=(255, 255, 255, 230))
    for i in range(5):
        a = math.radians(-160 + i * 35)
        r1, r2 = n * .27, n * .34
        d.line((c + math.cos(a) * r1, n * .38 + math.sin(a) * r1, c + math.cos(a) * r2, n * .38 + math.sin(a) * r2), fill=W, width=int(n * .03))


def wallpaper(name, colors, blobs):
    w, h = 300 * 2, 650 * 2
    img = gradient((w, h), colors[0], colors[1])
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for (x, y, r, c) in blobs:
        d.ellipse(((x - r) * w, (y - r) * w + 0, (x + r) * w, (y + r) * w), fill=c + (200,))
    layer = layer.filter(ImageFilter.GaussianBlur(w * .09))
    img.alpha_composite(layer)
    img = img.resize((300, 650), Image.LANCZOS)
    img.save(os.path.join(WALLS, name + ".png"))


def g_music(d, n):
    d.ellipse((n * .26, n * .56, n * .46, n * .74), fill=W)
    d.ellipse((n * .54, n * .50, n * .74, n * .68), fill=W)
    d.rectangle((n * .42, n * .26, n * .47, n * .65), fill=W)
    d.rectangle((n * .70, n * .20, n * .75, n * .59), fill=W)
    d.polygon([(n * .42, n * .26), (n * .75, n * .18), (n * .75, n * .30), (n * .42, n * .38)], fill=W)


def g_places(d, n):
    c = n / 2
    d.ellipse((n * .30, n * .16, n * .70, n * .56), fill=W)
    d.polygon([(n * .31, n * .46), (n * .69, n * .46), (c, n * .84)], fill=W)
    d.ellipse((n * .42, n * .28, n * .58, n * .44), fill=(40, 150, 90, 255))


def g_status(d, n):
    pts = [(n * .14, n * .52), (n * .34, n * .52), (n * .42, n * .30), (n * .54, n * .72), (n * .62, n * .46), (n * .70, n * .52), (n * .86, n * .52)]
    d.line(pts, fill=(255, 59, 48, 255), width=int(n * .05), joint="curve")


def g_blocks(d, n):
    cells = [(0, 0, (255, 90, 95)), (0, 1, (255, 90, 95)), (1, 1, (255, 210, 63)), (1, 2, (255, 210, 63)),
             (2, 0, (61, 220, 132)), (2, 1, (61, 220, 132)), (2, 2, (53, 198, 255))]
    for row, col, c in cells:
        x, y = n * (.18 + col * .22), n * (.18 + row * .22)
        dark = tuple(v * 7 // 10 for v in c)
        d.rounded_rectangle((x, y, x + n * .20, y + n * .20), n * .035, fill=dark + (255,))
        d.rounded_rectangle((x + n * .025, y + n * .025, x + n * .175, y + n * .165), n * .025, fill=c + (255,))


def g_maps(d, n):
    # A town from above: a park, water, white streets, a yellow motorway and the blue "you are here" arrow.
    d.rectangle((0, 0, n, n), fill=(242, 239, 230, 255))
    d.polygon([(n * .52, 0), (n, 0), (n, n * .46), (n * .70, n * .38)], fill=(150, 214, 120, 255))
    d.polygon([(0, n * .72), (n * .30, n), (0, n)], fill=(138, 200, 250, 255))
    for y0, y1 in ((.30, .14), (.66, .50)):
        d.line((0, n * y0, n, n * y1), fill=W, width=int(n * .075))
    d.line((n * .26, 0, n * .40, n), fill=W, width=int(n * .075))
    d.line((n * .86, 0, n * .10, n), fill=(214, 160, 40, 255), width=int(n * .20))
    d.line((n * .86, 0, n * .10, n), fill=(255, 208, 70, 255), width=int(n * .16))
    d.ellipse((n * .46, n * .46, n * .92, n * .92), fill=W)
    d.ellipse((n * .49, n * .49, n * .89, n * .89), fill=(10, 122, 255, 255))
    d.polygon([(n * .69, n * .55), (n * .80, n * .81), (n * .69, n * .75), (n * .58, n * .81)], fill=W)


# ---- phone cases ----
# One picture per case, laid over the whole back of the case (PhoneStyle.TEX_W by TEX_H, about the phone's shape).
# The camera covers the top left corner, so what matters sits in the middle and lower down. Rounded corners are cut
# by the code, so the pictures are plain rectangles. All art is drawn here: nothing is taken from anywhere else.
CW, CH = 256, 528
CS = 2  # supersampling of the cases


def rng_for(name):
    return random.Random("uphone-case-" + name)


def noise(rng, cell):
    """Smooth value noise in 0..1, one random value every `cell` pixels."""
    w, h = CW * CS, CH * CS
    small = (max(2, w // cell + 2), max(2, h // cell + 2))
    img = Image.frombytes("L", small, bytes(rng.randrange(256) for _ in range(small[0] * small[1])))
    img = img.resize((small[0] * cell, small[1] * cell), Image.BICUBIC).crop((0, 0, w, h))
    return np.asarray(img, dtype=np.float32) / 255


def fractal(rng, cell, octaves=4):
    total, amp, sum_amp = 0, 1.0, 0.0
    for _ in range(octaves):
        total = total + noise(rng, max(1, cell)) * amp
        sum_amp += amp
        amp *= 0.5
        cell //= 2
    return total / sum_amp


def grid():
    """x and y of every pixel, in final texture pixels."""
    y, x = np.mgrid[0:CH * CS, 0:CW * CS].astype(np.float32)
    return x / CS, y / CS


def to_image(rgb, alpha=None):
    rgb = np.clip(rgb, 0, 255)
    a = np.full(rgb.shape[:2], 255, np.float32) if alpha is None else np.clip(alpha, 0, 255)
    return Image.fromarray(np.dstack([rgb, a]).astype(np.uint8), "RGBA")


def flat(color):
    return np.zeros((CH * CS, CW * CS, 3), np.float32) + np.array(color, np.float32)


def blend(rgb, color, t):
    """Mixes the colour in where t (0..1, per pixel) says."""
    t = np.clip(t, 0, 1)[..., None]
    return rgb * (1 - t) + np.array(color, np.float32) * t


def lit(img, sheen=1.0, edge=1.0):
    """The light on a case: brighter top left, darker towards the edges, a soft diagonal gloss. Keeps alpha."""
    a = np.asarray(img, dtype=np.float32)
    rgb, alpha = a[..., :3], a[..., 3]
    x, y = grid()
    top = 1 - (x / CW * 0.5 + y / CH * 0.5)  # 1 top left .. 0 bottom right
    rgb = rgb * (0.90 + 0.18 * top)[..., None]
    near = np.minimum(np.minimum(x, CW - x), np.minimum(y, CH - y))
    rgb = rgb * (1 - 0.30 * edge * np.clip(1 - near / 22, 0, 1) ** 2)[..., None]
    d = x * 0.88 + y * 0.47
    gloss = np.exp(-((d - 175) / 34) ** 2) * 0.12 + np.exp(-((d - 232) / 9) ** 2) * 0.08
    rgb = rgb + (255 - rgb) * (gloss * sheen)[..., None]
    return to_image(rgb, alpha)


def layer():
    img = Image.new("RGBA", (CW * CS, CH * CS), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def shadowed(base, top, dx=3, dy=5, blur=4, strength=110):
    """Puts a layer on the picture with its soft shadow under it."""
    moved = Image.new("L", top.size, 0)
    moved.paste(top.getchannel("A"), (dx * CS, dy * CS))
    shade = Image.new("RGBA", top.size, (0, 0, 0, 0))
    shade.paste(Image.new("RGBA", top.size, (0, 0, 0, strength)), (0, 0), moved)
    base.alpha_composite(shade.filter(ImageFilter.GaussianBlur(blur * CS)))
    base.alpha_composite(top)


def glow_dot(d, x, y, r, color):
    d.ellipse(((x - r) * CS, (y - r) * CS, (x + r) * CS, (y + r) * CS), fill=color)


def sparkle(d, x, y, r, color):
    """A four-pointed glint."""
    k = r * 0.16
    d.polygon([((x + px) * CS, (y + py) * CS) for px, py in
               ((0, -r), (k, -k), (r, 0), (k, k), (0, r), (-k, k), (-r, 0), (-k, -k))], fill=color)


def scatter(rng, count, gap, margin=6):
    """Points that keep their distance from each other."""
    pts = []
    for _ in range(4000):
        p = (rng.uniform(margin, CW - margin), rng.uniform(margin, CH - margin))
        if all(math.dist(p, q) >= gap for q in pts):
            pts.append(p)
            if len(pts) == count:
                break
    return pts


def emboss(height, strength):
    """Light from the top left on a bumpy surface: positive where it faces the light."""
    gy, gx = np.gradient(height)
    return (gx + gy) * strength


def cells(xx, yy, points):
    """Distances to the nearest and second nearest point."""
    first = np.full(xx.shape, 1e9, np.float32)
    second = np.full(xx.shape, 1e9, np.float32)
    for px, py in points:
        d = np.sqrt((xx - px) ** 2 + (yy - py) ** 2)
        second = np.where(d < first, first, np.minimum(second, d))
        first = np.minimum(first, d)
    return first, second


def emblem(base, color):
    """Our own mark in the middle of the plain cases: a U in a ring, pressed into the material."""
    r = 24
    cx, cy = CW / 2, CH * 0.52
    for dx, dy, c in ((1.4, 1.8, (255, 255, 255, 60)), (0, 0, color)):
        top, d = layer()
        d.ellipse(((cx - r + dx) * CS, (cy - r + dy) * CS, (cx + r + dx) * CS, (cy + r + dy) * CS), outline=c, width=3 * CS)
        x0, x1 = (cx - 10 + dx) * CS, (cx + 10 + dx) * CS
        y0, y1 = (cy - 12 + dy) * CS, (cy + 12 + dy) * CS
        mid, w = (cy + 3 + dy) * CS, 4 * CS
        d.rounded_rectangle((x0, y0, x0 + w, mid), w / 2, fill=c)
        d.rounded_rectangle((x1 - w, y0, x1, mid), w / 2, fill=c)
        d.arc((x0, (cy - 7 + dy) * CS, x1, y1), 0, 180, fill=c, width=w)
        base.alpha_composite(top)


def silicone(name, color, mark):
    rng = rng_for(name)
    grain = noise(rng, 2 * CS) - 0.5
    soft = fractal(rng, 90 * CS, 3) - 0.5
    img = to_image(flat(color) + (grain * 9 + soft * 10)[..., None])
    emblem(img, mark)
    return lit(img, 0.8)


def case_black():
    return silicone("black", (40, 40, 45), (98, 98, 106, 255))


def case_white():
    return silicone("white", (230, 230, 234), (166, 166, 176, 255))


def case_red():
    return silicone("red", (192, 40, 52), (240, 128, 134, 255))


def case_sky():
    return silicone("sky", (126, 188, 232), (230, 246, 255, 255))


def case_clear():
    x, y = grid()
    near = np.minimum(np.minimum(x, CW - x), np.minimum(y, CH - y))
    alpha = 34 + 90 * np.clip(1 - near / 20, 0, 1) ** 1.5
    d = x * 0.88 + y * 0.47
    glare = np.exp(-((d - 150) / 20) ** 2) * 90 + np.exp(-((d - 196) / 6) ** 2) * 70 + np.exp(-((d - 400) / 30) ** 2) * 40
    rgb = blend(flat((214, 232, 250)), (255, 255, 255), glare / 90)
    img = to_image(rgb, alpha + glare)
    top, dr = layer()
    cx, cy = CW / 2 * CS, CH * 0.52 * CS
    for r, w, a in ((62, 10, 150), (47, 1.5, 90)):
        dr.ellipse((cx - r * CS, cy - r * CS, cx + r * CS, cy + r * CS), outline=(250, 252, 255, a), width=int(w * CS))
    dr.rounded_rectangle((cx - 5 * CS, cy + 70 * CS, cx + 5 * CS, cy + 106 * CS), 5 * CS, fill=(250, 252, 255, 150))
    img.alpha_composite(top)
    return img


def case_carbon():
    x, y = grid()
    cell = 13.0
    # A two by two twill: tows running across and down take turns, shifted by one cell on every row.
    u, v = x / cell, y / cell
    across = ((np.floor(u) + np.floor(v)) % 4) < 2
    cross = np.where(across, v - np.floor(v), u - np.floor(u))
    round_ = np.clip(np.sin(cross * math.pi), 0, 1) ** 0.6
    length = np.where(across, ((u + np.floor(v)) % 2) / 2, ((v - np.floor(u)) % 2) / 2)
    shine = 0.5 + 0.5 * np.sin(length * 2 * math.pi)
    value = 14 + round_ * (18 + shine * np.where(across, 44, 20))
    strands = 0.5 + 0.5 * np.sin(cross * math.pi * 8)
    value = value + strands * 5 * round_ + (noise(rng_for("carbon"), CS) - 0.5) * 8
    return lit(to_image(np.dstack([value * 0.96, value, value * 1.08])), 1.5)


def heart_points(cx, cy, r, angle):
    pts = []
    ca, sa = math.cos(angle), math.sin(angle)
    for i in range(60):
        t = i / 60 * 2 * math.pi
        px = math.sin(t) ** 3
        py = -(13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)) / 16
        pts.append(((cx + (px * ca - py * sa) * r) * CS, (cy + (px * sa + py * ca) * r) * CS))
    return pts


def case_hearts():
    rng = rng_for("hearts")
    x, y = grid()
    rgb = blend(flat((250, 188, 206)), (238, 140, 174), y / CH)
    img = to_image(rgb + ((noise(rng, 2 * CS) - 0.5) * 7)[..., None])
    small, d = layer()
    for (px, py) in scatter(rng, 90, 30):
        d.polygon(heart_points(px, py, rng.uniform(5, 8), rng.uniform(-.5, .5)), fill=(255, 236, 242, 200))
    img.alpha_composite(small)
    big, d = layer()
    colors = [(226, 42, 82), (250, 92, 130), (255, 255, 255), (198, 30, 90)]
    for i, (px, py) in enumerate(scatter(rng, 16, 74, 28)):
        r, a, c = rng.uniform(18, 28), rng.uniform(-.45, .45), colors[i % 4]
        d.polygon(heart_points(px, py, r, a), fill=tuple(v * 8 // 10 for v in c) + (255,))
        d.polygon(heart_points(px - r * .05, py - r * .07, r * .87, a), fill=c + (255,))
        d.ellipse(((px - r * .62) * CS, (py - r * .55) * CS, (px - r * .22) * CS, (py - r * .24) * CS), fill=(255, 255, 255, 205))
    shadowed(img, big, 3, 5, 3, 80)
    return lit(img)


def case_camo():
    rng = rng_for("camo")
    rgb = flat((112, 122, 74))
    for color, cell, level in (((158, 146, 100), 62, .56), ((72, 88, 50), 54, .57), ((44, 42, 32), 46, .64)):
        rgb = blend(rgb, color, (fractal(rng, cell * CS, 3) - level) * 90)
    x, y = grid()
    weave = np.sin(x * math.pi / 2) * np.sin(y * math.pi / 2)
    img = to_image(rgb + (weave * 7 + (noise(rng, CS) - 0.5) * 16)[..., None])
    top, d = layer()
    # A sewn-on name tape.
    d.rounded_rectangle((CW * .24 * CS, CH * .70 * CS, CW * .76 * CS, CH * .76 * CS), 5 * CS, fill=(54, 62, 40, 255))
    for i in range(14):
        px = CW * .26 + i * CW * .48 / 14
        for py in (CH * .707, CH * .753):
            d.line((px * CS, py * CS, (px + 5) * CS, py * CS), fill=(170, 164, 126, 255), width=CS)
    star = []
    for i in range(10):
        a, r = math.radians(-90 + i * 36), 11 if i % 2 == 0 else 4.6
        star.append(((CW * .5 + math.cos(a) * r) * CS, (CH * .73 + math.sin(a) * r) * CS))
    d.polygon(star, fill=(196, 188, 142, 255))
    shadowed(img, top, 1, 2, 2, 120)
    return lit(img, 0.45)


def case_galaxy():
    rng = rng_for("galaxy")
    x, y = grid()
    rgb = blend(flat((18, 12, 48)), (6, 6, 22), y / CH)
    band = np.exp(-(((x - CW / 2) * 0.80 + (y - CH * 0.55) * 0.48) / 70) ** 2)
    n1, n2 = fractal(rng, 90 * CS, 5), fractal(rng, 70 * CS, 5)
    rgb = blend(rgb, (118, 50, 168), np.clip((n1 - .36) * 2.6, 0, 1) * (0.35 + band * 0.75))
    rgb = blend(rgb, (36, 128, 214), np.clip((n2 - .50) * 3.0, 0, 1) * (0.25 + band * 0.7))
    rgb = blend(rgb, (255, 128, 190), np.clip((n1 * n2 - .30) * 4, 0, 1) * band)
    rgb = blend(rgb, (255, 226, 214), np.clip((fractal(rng, 30 * CS, 4) - .62) * 3, 0, 1) * band * 0.8)
    img = to_image(rgb)
    stars, d = layer()
    for _ in range(520):
        px, py = rng.uniform(0, CW), rng.uniform(0, CH)
        glow_dot(d, px, py, rng.choice((.5, .6, .8, 1.1)), (255, 255, 255, rng.randrange(90, 255)))
    glows, g = layer()
    for (px, py) in scatter(rng, 14, 66, 14):
        c = rng.choice(((255, 255, 255), (190, 220, 255), (255, 220, 180)))
        r = rng.uniform(1.6, 2.6)
        glow_dot(g, px, py, r * 3, c + (110,))
        glow_dot(d, px, py, r, c + (255,))
        for dx, dy in ((r * 5, 0), (0, r * 5)):
            d.line(((px - dx) * CS, (py - dy) * CS, (px + dx) * CS, (py + dy) * CS), fill=c + (170,), width=CS)
    img.alpha_composite(glows.filter(ImageFilter.GaussianBlur(4 * CS)))
    img.alpha_composite(stars)
    # A ringed planet, lit from the top left.
    px, py, r = CW * .60, CH * .68, 34
    planet = np.sqrt((x - px) ** 2 + (y - py) ** 2)
    light = np.clip(1 - np.sqrt((x - px + 14) ** 2 + (y - py + 14) ** 2) / (r * 1.9), 0, 1)
    body = blend(flat((62, 34, 92)), (255, 176, 108), light * 1.5)
    body = blend(body, (214, 100, 120), (np.sin((y - py) / 4.2 + (x - px) / 19) > .45) * 0.5)
    img.alpha_composite(to_image(body, np.clip((r - planet) * CS, 0, 1) * 255))
    u, v = (x - px) * 0.94 + (y - py) * 0.34, -(x - px) * 0.34 + (y - py) * 0.94
    ring = np.sqrt(u ** 2 + (v / 0.27) ** 2)
    a = ((ring > r * 1.28) & (ring < r * 1.72)) * (1 - ((ring > r * 1.48) & (ring < r * 1.54)) * 0.8)
    a = a * ((v > 0) | (planet > r))
    img.alpha_composite(to_image(blend(flat((232, 206, 176)), (150, 120, 160), (ring - r * 1.28) / (r * .44)), a * 235))
    return lit(img, 0.7)


def case_leather():
    rng = rng_for("leather")
    # Pebbles: the ridges between random cells.
    w, h = CW * CS, CH * CS
    cell = 9 * CS
    cols, rows = w // cell + 3, h // cell + 3
    px = np.array([[(i - 1 + rng.random()) * cell for i in range(cols)] for _ in range(rows)], np.float32)
    py = np.array([[(j - 1 + rng.random()) * cell for _ in range(cols)] for j in range(rows)], np.float32)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    xx = xx + (noise(rng, 6 * CS) - 0.5) * 8 * CS
    yy = yy + (noise(rng, 6 * CS) - 0.5) * 8 * CS
    ci, cj = (xx // cell).astype(int) + 1, (yy // cell).astype(int) + 1
    first = np.full((h, w), 1e9, np.float32)
    second = np.full((h, w), 1e9, np.float32)
    for dj in (-1, 0, 1):
        for di in (-1, 0, 1):
            i, j = np.clip(ci + di, 0, cols - 1), np.clip(cj + dj, 0, rows - 1)
            d = np.sqrt((xx - px[j, i]) ** 2 + (yy - py[j, i]) ** 2)
            second = np.where(d < first, first, np.minimum(second, d))
            first = np.minimum(first, d)
    bumps = np.clip((second - first) / (cell * 0.55), 0, 1) ** 0.5
    light = emboss(bumps, 30 * CS)
    tone = fractal(rng, 80 * CS, 3) - 0.5
    rgb = flat((142, 84, 46)) + (tone * 38)[..., None] + (light * 3.4)[..., None]
    rgb = rgb * (0.82 + 0.18 * bumps)[..., None] + ((noise(rng, CS) - 0.5) * 7)[..., None]
    img = to_image(rgb)
    # A pressed groove with a row of stitches round the edge.
    inset, r = 15, 30
    groove, d = layer()
    d.rounded_rectangle((inset * CS, inset * CS, (CW - inset) * CS, (CH - inset) * CS), r * CS,
                        outline=(60, 30, 14, 200), width=4 * CS)
    img.alpha_composite(groove.filter(ImageFilter.GaussianBlur(CS)))
    thread, d = layer()
    path = []
    for cx, cy, a0 in ((CW - inset - r, inset + r, -90), (CW - inset - r, CH - inset - r, 0),
                       (inset + r, CH - inset - r, 90), (inset + r, inset + r, 180)):
        path += [(cx + math.cos(math.radians(a0 + k * 6)) * (r - 2),
                  cy + math.sin(math.radians(a0 + k * 6)) * (r - 2)) for k in range(16)]
    path.append(path[0])
    walked, dash, gap = 0.0, 8.0, 5.0
    for a, b in zip(path, path[1:]):
        length = math.dist(a, b)
        t = 0.0
        while t < length - 1e-6:
            phase = walked % (dash + gap)
            step = (dash - phase) if phase < dash else (dash + gap - phase)
            step = max(min(length - t, step), 0.05)
            if phase < dash:
                p0 = [a[i] + (b[i] - a[i]) * t / length for i in (0, 1)]
                p1 = [a[i] + (b[i] - a[i]) * (t + step) / length for i in (0, 1)]
                d.line((p0[0] * CS, p0[1] * CS, p1[0] * CS, p1[1] * CS), fill=(238, 208, 160, 255), width=int(2.6 * CS))
            t += step
            walked += step
    shadowed(img, thread, 1, 1, 1, 160)
    stamp, d = layer()
    d.rounded_rectangle((CW * .36 * CS, CH * .80 * CS, CW * .64 * CS, CH * .835 * CS), 4 * CS,
                        outline=(84, 44, 22, 220), width=2 * CS)
    for i in range(3):
        glow_dot(d, CW * .45 + i * CW * .05, CH * .8175, 2, (84, 44, 22, 220))
    img.alpha_composite(stamp)
    return lit(img, 0.55)


def case_wood():
    rng = rng_for("wood")
    x, y = grid()
    warp = (fractal(rng, 150 * CS, 2) - 0.5) * 52 + np.sin(y / 88) * 7
    knots = [(CW * .70, CH * .40, 17.0), (CW * .24, CH * .74, 12.0)]
    t = x + warp
    for kx, ky, r in knots:
        dx, dy = x - kx, (y - ky) / 2.4
        dist = np.sqrt(dx ** 2 + dy ** 2)
        t = t + np.tanh(dx / 6) * r * 1.6 * np.exp(-(dist / (r * 1.7)) ** 2)
    ring = (t / 19 + fractal(rng, 70 * CS, 2) * 1.2) % 1
    line = np.clip((ring - 0.55) / 0.3, 0, 1) * np.clip((0.97 - ring) / 0.08, 0, 1)
    rgb = blend(flat((190, 132, 78)), (158, 100, 54), fractal(rng, 60 * CS, 4) * 1.6 - .4)
    rgb = blend(rgb, (104, 60, 30), line * 0.85)
    small = (CW, CH // 8)
    fibres = Image.frombytes("L", small, bytes(rng.randrange(256) for _ in range(small[0] * small[1])))
    fibres = np.asarray(fibres.resize((CW * CS, CH * CS), Image.BICUBIC), np.float32) / 255 - 0.5
    rgb = rgb + (fibres * 30)[..., None]
    for kx, ky, r in knots:
        dist = np.sqrt((x - kx) ** 2 + ((y - ky) / 1.9) ** 2)
        rgb = blend(rgb, (88, 48, 24), np.clip((r - dist) / 4, 0, 1) * 0.9)
        rgb = blend(rgb, (58, 30, 14), np.clip(1 - np.abs(dist - r * .55) / 2.5, 0, 1))
        rgb = blend(rgb, (52, 28, 12), np.clip(1 - np.abs(dist - r * 1.02) / 2, 0, 1) * 0.8)
    return lit(to_image(rgb), 1.0)


def case_marble():
    rng = rng_for("marble")
    x, y = grid()
    rgb = blend(flat((240, 238, 236)), (196, 196, 204), (fractal(rng, 110 * CS, 5) - 0.45) * 2.2)
    turb = fractal(rng, 90 * CS, 6)
    turb2 = fractal(rng, 70 * CS, 6)
    for phase, width, color, power in (
            ((x * 0.9 + y * 0.45) / 132 + turb * 3.4, 0.050, (104, 106, 118), 0.85),
            ((x * -0.6 + y * 0.8) / 96 + turb2 * 3.8, 0.026, (140, 142, 152), 0.65)):
        d = np.abs((phase % 1) - 0.5)
        rgb = blend(rgb, color, np.clip(1 - d / width, 0, 1) ** 1.3 * power)
        rgb = blend(rgb, color, np.clip(1 - d / (width * 5), 0, 1) ** 2 * power * 0.28)
    gold = (x * 0.75 - y * 0.55) / 300 + fractal(rng, 120 * CS, 6) * 2.2
    d = np.abs((gold % 1) - 0.5)
    glint = 0.5 + noise(rng, 4 * CS)
    rgb = blend(rgb, (190, 146, 62), np.clip(1 - d / 0.016, 0, 1) * np.clip(glint * 1.3, 0, 1))
    rgb = blend(rgb, (255, 226, 148), np.clip(1 - d / 0.005, 0, 1) * np.clip(glint - 0.4, 0, 1) * 2)
    rgb = rgb + ((noise(rng, CS) - 0.5) * 5)[..., None]
    return lit(to_image(rgb), 1.2, 0.7)


def neon_lines(base, lines, width):
    """Glowing tubes: a wide soft halo, a narrower one and a near-white core."""
    for blur, w, a in ((9, width * 3.2, 170), (3, width * 1.8, 210), (0, width, 255)):
        top, d = layer()
        for pts, c in lines:
            col = c if blur else tuple(v + (255 - v) * 6 // 10 for v in c)
            d.line([(px * CS, py * CS) for px, py in pts], fill=col + (a,), width=max(1, int(w * CS)), joint="curve")
        base.alpha_composite(top.filter(ImageFilter.GaussianBlur(blur * CS)) if blur else top)


def case_neon():
    rng = rng_for("neon")
    x, y = grid()
    horizon = CH * 0.60
    sky = blend(flat((10, 8, 24)), (60, 14, 78), np.clip(y / horizon, 0, 1) ** 2)
    ground = blend(flat((26, 8, 46)), (8, 6, 18), (y - horizon) / (CH - horizon))
    img = to_image(np.where((y > horizon)[..., None], ground, sky))
    stars, d = layer()
    for _ in range(110):
        glow_dot(d, rng.uniform(0, CW), rng.uniform(0, horizon - 60), rng.choice((.6, .9, 1.2)),
                 (255, 255, 255, rng.randrange(80, 220)))
    img.alpha_composite(stars)
    # The striped setting sun.
    cx, cy, r = CW / 2, horizon - 62, 66
    dist = np.sqrt((x - cx) ** 2 + (y - cy) ** 2)
    img.alpha_composite(to_image(flat((255, 60, 150)), np.clip(1 - (dist - r) / 46, 0, 1) ** 2 * 120 * (y < horizon)))
    sun = blend(flat((255, 222, 90)), (255, 46, 150), (y - (cy - r)) / (2 * r))
    cut = np.zeros_like(x)
    top_y = cy - 6
    for i in range(7):
        cut = np.maximum(cut, ((y >= top_y) & (y < top_y + 2 + i * 1.3)).astype(np.float32))
        top_y += 11 + i * 0.4
    img.alpha_composite(to_image(sun, np.clip((r - dist) * CS, 0, 1) * 255 * (1 - cut) * (y < horizon)))
    cyan, pink = (40, 224, 255), (255, 48, 170)
    lines = [([(0, horizon), (CW, horizon)], pink)]
    for i in range(-6, 7):
        lines.append(([(CW / 2 + i * 14, horizon), (CW / 2 + i * 74, CH)], cyan))
    gap = 9.0
    gy = horizon + gap
    while gy < CH:
        lines.append(([(0, gy), (CW, gy)], cyan))
        gap *= 1.38
        gy += gap
    neon_lines(img, lines, 1.3)
    ridge = [(0, horizon), (26, horizon - 34), (46, horizon - 14), (70, horizon - 46), (104, horizon)]
    neon_lines(img, [(ridge, cyan), ([(CW - px, py) for px, py in ridge], cyan)], 1.8)
    return lit(img, 0.5)


def gem(d, rng, cx, cy, r, angle):
    """A cut crystal seen from above: a table in the middle and facets round it, each catching the light its own way."""
    n = 7
    outer, inner = [], []
    for i in range(n):
        a = angle + i * 2 * math.pi / n
        k = r * rng.uniform(0.88, 1.12) * (1.18 if i % 4 == 0 else 1)
        outer.append(((cx + math.cos(a) * k) * CS, (cy + math.sin(a) * k) * CS))
        inner.append(((cx - r * .08 + math.cos(a) * k * .5) * CS, (cy - r * .1 + math.sin(a) * k * .5) * CS))
    dark, mid, high = (20, 108, 150), (66, 200, 228), (214, 252, 255)
    for i in range(n):
        j = (i + 1) % n
        a = angle + (i + 0.5) * 2 * math.pi / n
        facing = (math.cos(a + math.pi * 0.75) + 1) / 2  # 1 towards the top left
        low, up, t = (dark, mid, facing * 2) if facing <= .5 else (mid, high, (facing - .5) * 2)
        c = tuple(int(low[k] + (up[k] - low[k]) * t) for k in range(3))
        d.polygon([outer[i], outer[j], inner[j], inner[i]], fill=c + (255,))
    d.polygon(inner, fill=(112, 224, 244, 255))
    d.polygon(inner[:4], fill=(86, 206, 234, 255))
    for i in range(n):
        d.line([outer[i], inner[i]], fill=(220, 255, 255, 120), width=CS)
    d.line(inner + [inner[0]], fill=(235, 255, 255, 170), width=CS)
    d.line(outer + [outer[0]], fill=(12, 62, 90, 255), width=int(1.6 * CS), joint="curve")


def case_diamond():
    rng = rng_for("diamond")
    rock = fractal(rng, 46 * CS, 5)
    light = emboss(rock, 900 * CS / 8)
    rgb = flat((84, 88, 100)) + ((rock - 0.5) * 70)[..., None] + (light * 1.4)[..., None]
    img = to_image(rgb + ((noise(rng, CS) - 0.5) * 18)[..., None])
    cracks, d = layer()
    for _ in range(16):
        px, py = rng.uniform(0, CW), rng.uniform(0, CH)
        a = rng.uniform(0, 2 * math.pi)
        pts = [(px * CS, py * CS)]
        for _ in range(5):
            a += rng.uniform(-.8, .8)
            px, py = px + math.cos(a) * 12, py + math.sin(a) * 12
            pts.append((px * CS, py * CS))
        d.line(pts, fill=(38, 40, 50, 190), width=int(1.4 * CS))
    img.alpha_composite(cracks)
    spots = [(150, 214, 34), (76, 300, 28), (180, 372, 26), (92, 168, 17), (206, 128, 15), (60, 428, 21), (150, 464, 17),
             (214, 276, 14), (128, 336, 12), (50, 232, 11), (124, 96, 11), (208, 450, 12), (34, 360, 9), (112, 408, 9)]
    glow, g = layer()
    for px, py, r in spots:
        glow_dot(g, px, py, r * 1.55, (80, 226, 255, 120))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(8 * CS)))
    gems, d = layer()
    for px, py, r in spots:
        if r > 20:
            for _ in range(3):
                a = rng.uniform(0, 2 * math.pi)
                gem(d, rng, px + math.cos(a) * r, py + math.sin(a) * r, r * .38, rng.uniform(0, 6))
        gem(d, rng, px, py, r, rng.uniform(0, 6))
    shadowed(img, gems, 2, 4, 3, 170)
    sparks, d = layer()
    for px, py, r in spots[:7]:
        sparkle(d, px - r * .35, py - r * .4, r * .55, (255, 255, 255, 240))
    img.alpha_composite(sparks)
    return lit(img, 0.6)


def case_nether():
    rng = rng_for("nether")
    x, y = grid()
    rock = fractal(rng, 40 * CS, 5)
    rgb = flat((74, 22, 24)) + ((rock - 0.5) * 82)[..., None] + (emboss(rock, 100 * CS) * 1.2)[..., None]
    # Cracks: the borders between big warped cells, glowing like lava.
    seeds = scatter(rng, 26, 82, 0) + [(-30, 100), (CW + 30, 300), (60, CH + 30), (200, -30)]
    wx = x + (fractal(rng, 40 * CS, 3) - 0.5) * 46
    wy = y + (fractal(rng, 40 * CS, 3) - 0.5) * 46
    first, second = cells(wx, wy, seeds)
    edge = second - first
    heat = np.clip(y / CH * 0.6 + fractal(rng, 100 * CS, 3) - 0.05, 0.15, 1)
    rgb = blend(rgb, (28, 6, 8), np.clip(1 - edge / 20, 0, 1) * 0.65)
    rgb = blend(rgb, (206, 44, 12), np.clip(1 - edge / 12, 0, 1) * heat * 1.4)
    rgb = blend(rgb, (255, 126, 20), np.clip(1 - edge / 6, 0, 1) * heat * 1.5)
    rgb = blend(rgb, (255, 228, 120), np.clip(1 - edge / 2.6, 0, 1) * heat * 1.3)
    img = to_image(rgb + ((noise(rng, CS) - 0.5) * 14)[..., None])
    embers, d = layer()
    glow, g = layer()
    for _ in range(70):
        px, py = rng.uniform(0, CW), rng.uniform(0, CH)
        r = rng.uniform(.6, 1.8)
        glow_dot(g, px, py, r * 3.4, (255, 110, 20, 130))
        glow_dot(d, px, py, r, (255, rng.randrange(170, 240), 80, 255))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(3 * CS)))
    img.alpha_composite(embers)
    return lit(img, 0.45)


def blossom(d, x, y, r, angle):
    for i in range(5):
        a = angle + i * 2 * math.pi / 5
        for scale, color in ((1.0, (236, 140, 172, 255)), (0.84, (255, 190, 208, 255)), (0.52, (255, 220, 230, 255))):
            pts = []
            # A petal with a notch at its tip.
            for u, v in ((0, 0), (.34, -.34), (.72, -.43), (1.0, -.24), (.86, 0), (1.0, .24), (.72, .43), (.34, .34)):
                u, v = u * r * scale, v * r * scale * 1.12
                pts.append(((x + math.cos(a) * u - math.sin(a) * v) * CS, (y + math.sin(a) * u + math.cos(a) * v) * CS))
            d.polygon(pts, fill=color)
    glow_dot(d, x, y, r * .22, (206, 62, 108, 255))
    for i in range(7):
        a = angle + i * 2 * math.pi / 7 + .3
        px, py = x + math.cos(a) * r * .4, y + math.sin(a) * r * .4
        d.line((x * CS, y * CS, px * CS, py * CS), fill=(196, 70, 108, 255), width=CS)
        glow_dot(d, px, py, r * .065, (255, 216, 90, 255))


def case_sakura():
    rng = rng_for("sakura")
    x, y = grid()
    rgb = blend(flat((34, 40, 80)), (104, 66, 124), y / CH)
    rgb = blend(rgb, (228, 130, 160), np.clip((y / CH - 0.55) * 1.6, 0, 1))
    img = to_image(rgb + ((noise(rng, 2 * CS) - 0.5) * 7)[..., None])
    # The moon behind the branch.
    mx, my, mr = CW * .36, CH * .36, 50
    dist = np.sqrt((x - mx) ** 2 + (y - my) ** 2)
    img.alpha_composite(to_image(flat((255, 236, 220)), np.clip(1 - (dist - mr) / 50, 0, 1) ** 2 * 90))
    moon = blend(flat((255, 246, 224)), (255, 214, 196), (y - my + mr) / (2 * mr))
    img.alpha_composite(to_image(moon, np.clip((mr - dist) * CS, 0, 1) * 255))
    branch, d = layer()
    wood = (58, 30, 36, 255)

    def limb(p0, p1, p2, p3, w0, w1):
        pts = bezier(p0, p1, p2, p3, 40)
        for i, (a, b) in enumerate(zip(pts, pts[1:])):
            w = w0 + (w1 - w0) * i / 40
            d.line((a[0] * CS, a[1] * CS, b[0] * CS, b[1] * CS), fill=wood, width=int(w * CS))
            glow_dot(d, b[0], b[1], w / 2, wood)

    limb((CW + 12, 190), (196, 236), (150, 214), (108, 268), 17, 7)
    limb((108, 268), (80, 304), (74, 330), (36, 342), 7, 2.5)
    limb((178, 220), (160, 180), (134, 168), (104, 150), 8, 3)
    limb((140, 235), (144, 284), (176, 306), (186, 354), 7, 2.5)
    for px, py, r in ((104, 150, 24), (140, 174, 18), (190, 218, 29), (140, 240, 24), (108, 272, 30), (64, 322, 20),
                      (36, 343, 24), (186, 354, 27), (162, 310, 17), (230, 196, 22), (80, 286, 13), (214, 252, 15)):
        blossom(d, px, py, r, rng.uniform(0, 6.3))
    for px, py in ((124, 156), (166, 238), (88, 330), (196, 334), (92, 140), (232, 228), (62, 348)):
        glow_dot(d, px, py, 6, (214, 88, 128, 255))
        glow_dot(d, px - 1, py - 1.5, 4, (248, 146, 176, 255))
    shadowed(img, branch, 3, 5, 3, 90)
    petals, d = layer()
    for px, py in scatter(rng, 26, 52, 12):
        if py < 330 and px > 60:
            py += 190
        a, r = rng.uniform(0, 6.3), rng.uniform(6, 11)
        pts = []
        for u, v in ((-1, 0), (-.5, -.55), (.4, -.62), (1, -.28), (.7, 0), (1, .28), (.4, .62), (-.5, .55)):
            u, v = u * r, v * r * 0.8
            pts.append(((px + math.cos(a) * u - math.sin(a) * v) * CS, (py + math.sin(a) * u + math.cos(a) * v) * CS))
        d.polygon(pts, fill=(255, 196, 214, rng.randrange(200, 256)))
    shadowed(img, petals, 2, 4, 2, 70)
    return lit(img, 0.7)


def case_glitter():
    rng = rng_for("glitter")
    x, y = grid()
    # Liquid glitter: nearly clear at the top, a settled sparkling pool below a wavy surface.
    surface = CH * 0.56 + np.sin(x / 31) * 10 + np.sin(x / 13 + 1) * 4
    deep = np.clip((y - surface) / (CH - surface), 0, 1)
    under = np.clip((y - surface) * CS, 0, 1)
    rgb = blend(flat((236, 232, 255)), (214, 150, 240), under * 0.85)
    rgb = blend(rgb, (140, 120, 240), deep)
    alpha = 36 + under * (62 + deep * 80)
    alpha = alpha + np.exp(-((y - surface) / 2.2) ** 2) * 110
    near = np.minimum(np.minimum(x, CW - x), np.minimum(y, CH - y))
    img = to_image(rgb, alpha + 80 * np.clip(1 - near / 18, 0, 1) ** 1.5)
    flakes, d = layer()
    colors = ((255, 214, 90), (255, 130, 196), (240, 244, 255), (126, 224, 255), (196, 150, 255))
    for _ in range(1100):
        px = rng.uniform(0, CW)
        py = CH - abs(rng.gauss(0, CH * 0.24))
        if py < 0 or rng.random() < 0.16:
            py = rng.uniform(0, CH)
        r = rng.uniform(1.6, 4.4)
        a = rng.uniform(0, 6.3)
        c = rng.choice(colors)
        squash = rng.uniform(.6, 1)
        pts = [((px + math.cos(a + i * math.pi / 3) * r) * CS, (py + math.sin(a + i * math.pi / 3) * r * squash) * CS)
               for i in range(6)]
        d.polygon(pts, fill=c + (rng.randrange(190, 256),))
    img.alpha_composite(flakes)
    stars, d = layer()
    for (px, py) in scatter(rng, 18, 62, 14):
        sparkle(d, px, py, rng.uniform(7, 14), (255, 255, 255, 245))
    img.alpha_composite(stars)
    diag = x * 0.88 + y * 0.47
    a = np.asarray(img, np.float32)
    glare = np.exp(-((diag - 160) / 18) ** 2) * 0.45 + np.exp(-((diag - 200) / 6) ** 2) * 0.35
    return to_image(blend(a[..., :3], (255, 255, 255), glare), a[..., 3] + glare * 120)


def flame_shell(color, name):
    """A cut-out case: a rim, and flames growing across it from the sides; between them the phone shows."""
    x, y = grid()
    u, v = x / CW, y / CH
    mask = Image.new("L", (CW * CS, CH * CS), 0)
    d = ImageDraw.Draw(mask)

    def tongue(p0, p1, p2, width):
        # A curved flame: wide at its root, a point at the end.
        for i in range(81):
            t = i / 80
            px = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t ** 2 * p2[0]
            py = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t ** 2 * p2[1]
            r = width * (1 - t) ** 0.9 + 0.8
            d.ellipse(((px - r) * CS, (py - r) * CS, (px + r) * CS, (py + r) * CS), fill=255)

    W_, H_ = CW, CH
    for root, bend, tip, w in (
            ((0, H_), (W_ * 0.05, H_ * 0.62), (W_ * 0.55, H_ * 0.50), 26), ((W_ * 0.35, H_), (W_ * 0.95, H_ * 0.80), (W_ * 0.50, H_ * 0.66), 22),
            ((W_, H_ * 0.92), (W_ * 0.55, H_ * 0.62), (W_ * 0.86, H_ * 0.36), 24), ((0, H_ * 0.70), (W_ * 0.50, H_ * 0.56), (W_ * 0.22, H_ * 0.30), 20),
            ((W_, H_ * 0.55), (W_ * 0.35, H_ * 0.46), (W_ * 0.62, H_ * 0.16), 22), ((0, H_ * 0.42), (W_ * 0.45, H_ * 0.34), (W_ * 0.30, H_ * 0.18), 18),
            ((W_, H_ * 0.28), (W_ * 0.60, H_ * 0.24), (W_ * 0.78, H_ * 0.05), 16), ((W_ * 0.42, H_ * 0.52), (W_ * 0.80, H_ * 0.42), (W_ * 0.55, H_ * 0.33), 12),
            ((W_ * 0.30, H_ * 0.80), (W_ * 0.02, H_ * 0.66), (W_ * 0.28, H_ * 0.55), 11)):
        tongue(root, bend, tip, w)
    # The rim is solid out to the picture's very corners: each make cuts them by its own radius.
    rim = 17
    frame = Image.new("L", mask.size, 255)
    ImageDraw.Draw(frame).rounded_rectangle((rim * CS, rim * CS, (CW - rim) * CS - 1, (CH - rim) * CS - 1),
                                            (52 - rim) * CS, fill=0)
    mask.paste(255, (0, 0), frame)
    # The part round the camera stays whole.
    d.rounded_rectangle((0, 0, int(CW * 0.57) * CS, int(CH * 0.26) * CS), 48 * CS, fill=255)
    m = np.asarray(mask, np.float32) / 255
    soft = np.asarray(mask.filter(ImageFilter.GaussianBlur(3 * CS)), np.float32) / 255
    rgb = flat(color) + emboss(soft * 255, 0.9)[..., None] + (noise(rng_for(name), 2 * CS) - 0.5)[..., None] * 7
    rgb = rgb + (1 - (u * 0.5 + v * 0.5))[..., None] * 22 - 10
    return to_image(rgb, m * 255)


def case_flame_black():
    return flame_shell((38, 38, 42), "flame_black")


def case_flame_pink():
    return flame_shell((224, 166, 170), "flame_pink")


def case_custom():
    """What a custom case looks like until its owner's picture is there."""
    x, y = grid()
    t = (x / CW + y / CH) / 2
    rgb = blend(flat((88, 86, 214)), (255, 55, 95), t)
    img = to_image(rgb)
    top, d = layer()
    cx, cy = CW / 2, CH * 0.55
    for box in ((cx - 7, cy - 34, cx + 7, cy + 34), (cx - 34, cy - 7, cx + 34, cy + 7)):
        d.rounded_rectangle(tuple(v * CS for v in box), 7 * CS, fill=(255, 255, 255, 235))
    img.alpha_composite(top)
    return lit(img, 0.8)


CASES = ("black", "white", "red", "sky", "clear", "carbon", "hearts", "camo", "galaxy",
         "leather", "wood", "marble", "neon", "diamond", "nether", "sakura", "glitter", "flame_black", "flame_pink", "custom")


def cases(only=()):
    os.makedirs(CASE_DIR, exist_ok=True)
    for name in only or CASES:
        img = globals()["case_" + name]()
        img.resize((CW, CH), Image.LANCZOS).save(os.path.join(CASE_DIR, name + ".png"))
        # Smooth sampling: the pictures are shown smaller than they are.
        with open(os.path.join(CASE_DIR, name + ".png.mcmeta"), "w", encoding="utf-8", newline="\n") as f:
            f.write('{"texture": {"blur": true, "clamp": true}}\n')


def main():
    if len(sys.argv) > 1:  # only the named cases
        cases(sys.argv[1:])
        return
    cases()
    os.makedirs(ICONS, exist_ok=True)
    os.makedirs(WALLS, exist_ok=True)
    green = ((101, 220, 110), (40, 180, 70))
    icon("store", (70, 175, 255), (20, 95, 225), g_store)
    icon("blocks", (70, 90, 160), (40, 52, 100), g_blocks)
    icon("maps", (150, 220, 140), (90, 180, 110), g_maps)
    icon("messages", *green, g_messages)
    icon("phone", *green, g_phone)
    icon("video", (60, 210, 120), (20, 160, 90), g_video)
    icon("contacts", (200, 200, 206), (150, 150, 158), g_contacts)
    icon("settings", (150, 150, 158), (95, 95, 102), g_settings)
    icon("calculator", (60, 60, 64), (25, 25, 28), g_calc)
    icon("weather", (80, 170, 255), (30, 110, 230), g_weather)
    icon("compass", (40, 40, 44), (10, 10, 12), g_compass)
    icon("tube", (255, 120, 80), (230, 50, 90), g_tube)
    icon("camera", (200, 200, 206), (140, 140, 148), g_camera)
    icon("photos", (255, 255, 255), (238, 238, 242), g_photos)
    icon("notes", (255, 255, 255), (245, 245, 247), g_notes)
    icon("clock", (30, 30, 32), (8, 8, 10), g_clock)
    icon("ideas", (255, 190, 50), (255, 130, 20), g_ideas)
    icon("music", (255, 100, 120), (235, 40, 80), g_music)
    icon("places", (90, 210, 150), (30, 160, 120), g_places)
    icon("status", (255, 255, 255), (240, 240, 244), g_status)

    wallpaper("aurora", ((20, 20, 60), (90, 30, 110)),
              [(.2, .3, .35, (60, 120, 255)), (.8, .9, .4, (255, 80, 160)), (.4, 1.6, .45, (120, 60, 255))])
    wallpaper("sunset", ((255, 120, 60), (120, 40, 120)),
              [(.8, .2, .35, (255, 210, 90)), (.2, 1.0, .45, (255, 70, 110)), (.7, 1.7, .4, (60, 40, 140))])
    wallpaper("ocean", ((10, 60, 110), (5, 20, 50)),
              [(.3, .4, .4, (40, 200, 220)), (.8, 1.2, .45, (30, 90, 220)), (.2, 1.8, .35, (20, 160, 140))])
    wallpaper("forest", ((30, 70, 40), (10, 25, 20)),
              [(.7, .3, .4, (120, 200, 90)), (.2, 1.1, .4, (40, 140, 90)), (.8, 1.7, .35, (200, 220, 120))])

    # Mod icon: the messages bubble on a phone-like squircle, 512 px.
    n = 512 * S // 4 * 4
    img = gradient((n, n), (40, 40, 60), (10, 10, 20))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((n * .30, n * .10, n * .70, n * .90), n * .08, fill=(235, 235, 240, 255))
    d.rounded_rectangle((n * .325, n * .14, n * .675, n * .86), n * .06, fill=(60, 120, 255, 255))
    d.rounded_rectangle((n * .44, n * .16, n * .56, n * .19), n * .015, fill=(10, 10, 10, 255))
    d.ellipse((n * .38, n * .36, n * .62, n * .56), fill=W)
    d.polygon([(n * .42, n * .51), (n * .39, n * .60), (n * .48, n * .54)], fill=W)
    out = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    out.paste(img, (0, 0), squircle_mask(n))
    out.resize((512, 512), Image.LANCZOS).save(os.path.join(ROOT, "icon.png"))


if __name__ == "__main__":
    main()
