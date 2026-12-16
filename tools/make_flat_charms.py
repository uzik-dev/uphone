"""Draws the flat enamel keychains (the cat hearts and the space creatures) and builds their models from the drawings.

Run: python tools/make_flat_charms.py            (all)
     python tools/make_flat_charms.py CAT_LEFT (some)

Needs Pillow and numpy. For each charm NAME it writes, like tools/make_charms.py,
  assets/uphone/textures/charm/NAME.png and NAME_small.png   (the picture beside the flat phone and in Settings)
  assets/uphone/charms/NAME.bin                              (the model hanging from the phone in the hand: the same
                                                              picture as a thin plate, a block to a pixel)
and the same with the eyes lit as NAME_lit.* (shown while the other of the pair is near).

The picture is a square of 112 units; the charm hangs by the point 8 units under its top, at the middle.
The drawings are our own (a pair of cat halves of a heart); the blue and pink space creatures are 3D, from tools/make_charms.py.
"""
import math
import os
import struct
import sys

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone")
MESHES = os.path.join(ROOT, "charms")
PICTURES = os.path.join(ROOT, "textures", "charm")
FRAME, ABOVE, PIXELS, SMALL = 112.0, 8.0, 192, 64
HI = 896                      # drawn this large, then shrunk
U = HI / FRAME                # drawing pixels to a unit
GRID = 48                     # the plate has this many blocks across
THICK = 6.0                   # and is this thick, in units

SILVER, SILVER_DARK = (222, 226, 236), (150, 156, 170)
GUN, GUN_LIGHT = (44, 46, 54), (88, 92, 104)
INK = (24, 22, 34)


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def mix(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def px(x, y):
    return x * U, y * U


def pts(points):
    return [px(x, y) for x, y in points]


class Sheet:
    """A transparent square to draw on in units, from the top left."""

    def __init__(self):
        self.img = Image.new("RGBA", (HI, HI), (0, 0, 0, 0))
        self.d = ImageDraw.Draw(self.img)

    def poly(self, points, fill, line=None, width=0.9):
        p = pts(points)
        self.d.polygon(p, fill=fill + (255,))
        if line:
            self.d.line(p + [p[0]], fill=line + (255,), width=max(1, round(width * U)), joint="curve")

    def ellipse(self, cx, cy, rx, ry, fill, line=None, width=0.9, turn=0.0):
        n = 48
        a = math.radians(turn)
        points = [(cx + rx * math.cos(math.tau * i / n) * math.cos(a) - ry * math.sin(math.tau * i / n) * math.sin(a),
                   cy + rx * math.cos(math.tau * i / n) * math.sin(a) + ry * math.sin(math.tau * i / n) * math.cos(a))
                  for i in range(n)]
        self.poly(points, fill, line, width)

    def stroke(self, points, color, width, round_ends=True):
        p = pts(points)
        w = max(1, round(width * U))
        self.d.line(p, fill=color + (255,), width=w, joint="curve")
        if round_ends:
            for x, y in (p[0], p[-1]):
                self.d.ellipse((x - w / 2, y - w / 2, x + w / 2, y + w / 2), fill=color + (255,))

    def dot(self, cx, cy, r, fill):
        self.ellipse(cx, cy, r, r, fill)

    def glow(self, cx, cy, r, color, strength=0.7):
        """A soft round glow over what is drawn so far."""
        layer = Image.new("RGBA", (HI, HI), (0, 0, 0, 0))
        ImageDraw.Draw(layer).ellipse(((cx - r) * U, (cy - r) * U, (cx + r) * U, (cy + r) * U), fill=color + (255,))
        layer = layer.filter(ImageFilter.GaussianBlur(r * U * 0.45))
        a = layer.getchannel("A").point(lambda v: round(v * strength))
        layer.putalpha(a)
        self.img = Image.alpha_composite(self.img, layer)
        self.d = ImageDraw.Draw(self.img)

    def rim(self, color, width, behind=True):
        """A line of that colour round everything drawn."""
        a = self.img.getchannel("A")
        size = max(3, round(2 * width * U) | 1)
        grown = a.filter(ImageFilter.MaxFilter(size))
        edge = ImageChops.subtract(grown, a)
        ring = Image.new("RGBA", (HI, HI), color + (255,))
        ring.putalpha(edge)
        self.img = Image.alpha_composite(self.img, ring) if not behind else Image.alpha_composite(ring, self.img)
        self.d = ImageDraw.Draw(self.img)

    def eyelet(self, cx=FRAME / 2, cy=ABOVE + 3.6):
        """The little loop the charm hangs by: a ring of steel."""
        r = 4.3
        self.ellipse(cx, cy, r, r, SILVER_DARK)
        self.ellipse(cx, cy, r - 1.5, r - 1.5, (0, 0, 0))
        hole = Image.new("L", (HI, HI), 0)
        ImageDraw.Draw(hole).ellipse(((cx - r + 1.5) * U, (cy - r + 1.5) * U, (cx + r - 1.5) * U, (cy + r - 1.5) * U), fill=255)
        a = self.img.getchannel("A")
        self.img.putalpha(ImageChops.subtract(a, hole))
        self.d = ImageDraw.Draw(self.img)
        self.ellipse(cx - 0.6, cy - 0.6, r - 0.4, r - 0.4, SILVER)
        a = self.img.getchannel("A")
        hole2 = Image.new("L", (HI, HI), 0)
        ImageDraw.Draw(hole2).ellipse(((cx - r + 1.5) * U, (cy - r + 1.5) * U, (cx + r - 1.5) * U, (cy + r - 1.5) * U), fill=255)
        self.img.putalpha(ImageChops.subtract(self.img.getchannel("A"), hole2))
        self.d = ImageDraw.Draw(self.img)


def leaf(base, angle, length, width, bend=0.0, n=26):
    """An ear: a long leaf from `base` pointing at `angle` degrees (0 is up, clockwise), widest a third of the way."""
    a = math.radians(angle)
    ux, uy = math.sin(a), -math.cos(a)
    nx, ny = -uy, ux
    left, right = [], []
    for i in range(n + 1):
        t = i / n
        half = width / 2 * (math.sin(math.pi * min(1, t * 0.92 + 0.04)) ** 0.8) * (1 - 0.35 * t)
        bx = base[0] + ux * length * t + nx * bend * length * t * t
        by = base[1] + uy * length * t + ny * bend * length * t * t
        left.append((bx + nx * half, by + ny * half))
        right.append((bx - nx * half, by - ny * half))
    return left + right[::-1]


def heart_points(cx, cy, size, n=160):
    s = size / 32
    return [(cx + s * 16 * math.sin(t) ** 3,
             cy - s * (13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t) + 2.5) + s * 6)
            for t in (math.tau * i / n for i in range(n))]


def heart_eye(sh, cx, cy, size):
    """A glowing pink heart for an eye."""
    sh.glow(cx, cy, size * 1.25, rgb("#ff5c9a"), 0.75)
    sh.poly(heart_points(cx, cy - size * 0.1, size), rgb("#ff2f7e"), rgb("#ffd0e4"), 0.4)
    sh.dot(cx - size * 0.16, cy - size * 0.22, size * 0.09, rgb("#ffffff"))


# ---- the cat halves of a heart ----

HEART_W, HC = 80.0, (56.0, 50.0)
RING_AT = {-1: (-23.0, -22.0), 1: (23.0, -22.0)}  # where each half hangs, from the middle of the whole heart


def crack_x(y):
    """The wavy split from the notch at the top to the point, as an offset from the middle: it bulges to the right low
    down and to the left higher up, and both halves follow it."""
    u = (y - (HC[1] - 26)) / 62.0  # 0 at the notch, 1 at the point
    u = max(0.0, min(1.0, u))
    return 6.5 * math.sin(math.tau * u * 0.95) * math.sin(math.pi * u) ** 0.55


def cat(sh, x, y, s, body, detail, eyes, lit, flip=1):
    """A sitting cat seen from the front: round head, pointed ears, a body with a curling tail. (x, y) is the middle of
    the head; s the scale; flip -1 turns the tail the other way."""
    k = s
    sh.ellipse(x + flip * 6 * k, y + 16 * k, 8.5 * k, 10.5 * k, body)                      # the body
    sh.stroke([(x + flip * 12 * k, y + 22 * k), (x + flip * 19 * k, y + 20 * k), (x + flip * 20 * k, y + 12 * k),
               (x + flip * 15 * k, y + 8 * k)], body, 3.4 * k)                                # the tail
    sh.ellipse(x + flip * 0.5 * k, y + 22 * k, 3 * k, 2 * k, body)
    for e in (-1, 1):                                                                       # ears
        sh.poly([(x + e * 9 * k, y - 3 * k), (x + e * 9.6 * k, y - 16 * k), (x + e * 1.8 * k, y - 8.5 * k)], body)
        sh.poly([(x + e * 7.8 * k, y - 5.5 * k), (x + e * 8.4 * k, y - 12 * k), (x + e * 3.6 * k, y - 8 * k)], detail)
    sh.ellipse(x, y, 10.5 * k, 8.8 * k, body)                                               # the head
    for e in (-1, 1):
        if lit:
            heart_eye(sh, x + e * 4.6 * k, y - 0.8 * k, 4.3 * k)
        else:
            sh.ellipse(x + e * 4.6 * k, y - 0.6 * k, 1.9 * k, 2.5 * k, eyes, turn=e * 18)
            sh.dot(x + e * 4.1 * k, y - 1.5 * k, 0.55 * k, (255, 255, 255))
    sh.poly([(x - 1.2 * k, y + 2.6 * k), (x + 1.2 * k, y + 2.6 * k), (x, y + 4.1 * k)], rgb("#f28baa"))
    for e in (-1, 1):                                                                       # whiskers
        for dy in (-0.4, 1.6):
            sh.stroke([(x + e * 6.2 * k, y + (3.4 + dy) * k), (x + e * 14.5 * k, y + (2.8 + dy * 2.4) * k)], detail, 0.55 * k)


def half_heart(side, lit):
    """One half of the pair: side -1 is the silver one with a black cat, side 1 the dark one with a silver cat."""
    cx, cy = HC
    heart = heart_points(cx, cy, HEART_W)
    mask = Image.new("L", (HI, HI), 0)
    ImageDraw.Draw(mask).polygon(pts(heart), fill=255)
    ys = (np.arange(HI) + 0.5) / U
    xs = (np.arange(HI) + 0.5) / U
    cut = np.array([crack_x(y) for y in ys]) + cx
    gap = 0.55
    inside = (xs[None, :] < (cut[:, None] - gap)) if side < 0 else (xs[None, :] > (cut[:, None] + gap))
    piece = ImageChops.multiply(mask, Image.fromarray((inside * 255).astype("uint8")))
    # Field and rim: the rim is the other metal.
    field_c, rim_c = (SILVER, GUN) if side < 0 else (GUN, SILVER)
    size = round(2 * 2.1 * U) | 1
    field = piece.filter(ImageFilter.MinFilter(size))
    img = Image.new("RGBA", (HI, HI), (0, 0, 0, 0))
    rim = Image.new("RGBA", (HI, HI), rim_c + (255,))
    rim.putalpha(piece)
    img = Image.alpha_composite(img, rim)
    # a gentle sheen on the field: lighter towards the top left
    grad = np.zeros((HI, HI, 3), dtype=np.float32)
    shade = (1 - 0.22 * ((np.arange(HI)[None, :] + np.arange(HI)[:, None]) / (2.0 * HI))).clip(0, 1)
    for c in range(3):
        grad[:, :, c] = field_c[c] * (shade if side < 0 else 0.8 + 0.6 * (1 - shade) * 0.9)
    fld = Image.fromarray(grad.clip(0, 255).astype("uint8"), "RGB").convert("RGBA")
    fld.putalpha(field)
    img = Image.alpha_composite(img, fld)
    sh = Sheet()
    sh.img = img
    sh.d = ImageDraw.Draw(img)
    # the cat, clipped to the field afterwards
    layer = Sheet()
    if side < 0:
        cat(layer, cx - 15.5, cy - 8, 1.3, rgb("#1c1b22"), rgb("#f28baa"), rgb("#ff3b57"), lit)
    else:
        cat(layer, cx + 15.5, cy - 6, 1.3, rgb("#e9ecf4"), rgb("#f28baa"), rgb("#2a2b33"), lit, flip=-1)
    la = layer.img.getchannel("A")
    clipped = ImageChops.multiply(la, field)
    layer.img.putalpha(clipped)
    sh.img = Image.alpha_composite(sh.img, layer.img)
    sh.d = ImageDraw.Draw(sh.img)
    def hung(base):
        # the two halves hang by their own loops, each over its upper lobe: move the half so that loop is under the hang point
        ax, ay = RING_AT[side]
        dx, dy = FRAME / 2 - (cx + ax), (ABOVE + 11) - (cy + ay)
        moved = Image.new("RGBA", (HI, HI), (0, 0, 0, 0))
        moved.paste(base, (round(dx * U), round(dy * U)), base)
        out = Sheet()
        out.img = moved
        out.d = ImageDraw.Draw(moved)
        # a small ring hole near the top of the lobe, and the eyelet above it
        out.ellipse(FRAME / 2, ABOVE + 11, 1.7, 1.7, (0, 0, 0))
        hole = Image.new("L", (HI, HI), 255)
        ImageDraw.Draw(hole).ellipse(((FRAME / 2 - 1.7) * U, (ABOVE + 11 - 1.7) * U, (FRAME / 2 + 1.7) * U, (ABOVE + 11 + 1.7) * U), fill=0)
        out.img.putalpha(ImageChops.multiply(out.img.getchannel("A"), hole))
        out.d = ImageDraw.Draw(out.img)
        out.eyelet(FRAME / 2, ABOVE + 3.4)
        return out.img

    return hung(sh.img)


# ---- the space creatures ----


CHARMS = {
    "CAT_LEFT": lambda lit: half_heart(-1, lit),
    "CAT_RIGHT": lambda lit: half_heart(1, lit),
}


# ---- out ----

def picture(img, name):
    os.makedirs(PICTURES, exist_ok=True)
    for suffix, size in (("", PIXELS), ("_small", SMALL)):
        img.resize((size, size), Image.LANCZOS).save(os.path.join(PICTURES, name + suffix + ".png"))


def plate(img, name):
    """The picture as a thin plate: a block to a pixel of a coarse grid, coloured like the picture, with a dark back."""
    small = img.convert("RGBa").resize((GRID, GRID), Image.BOX).convert("RGBA")
    a = np.array(small)
    solid = a[:, :, 3] >= 110
    each = FRAME / GRID
    half = THICK / 2
    data = bytearray()
    corners = 0

    def tri(p, n, color):
        nonlocal corners
        for x, y, z in p:
            data.extend(struct.pack(">3h3b3B", round(x * 100), round(y * 100), round(z * 100),
                                    round(n[0] * 127), round(n[1] * 127), round(n[2] * 127), *color))
            corners += 1

    def quad(p, n, color):
        tri((p[0], p[1], p[2]), n, color)
        tri((p[0], p[2], p[3]), n, color)

    def has(i, j):
        return 0 <= i < GRID and 0 <= j < GRID and solid[j, i]

    for j in range(GRID):
        for i in range(GRID):
            if not solid[j, i]:
                continue
            r, g, b = (int(v) for v in a[j, i, :3])
            x0, x1 = (i - GRID / 2) * each, (i - GRID / 2 + 1) * each
            y1 = ABOVE - j * each
            y0 = y1 - each
            quad(((x0, y0, half), (x1, y0, half), (x1, y1, half), (x0, y1, half)), (0, 0, 1), (r, g, b))
            back = mix((r, g, b), (40, 42, 52), 0.55)
            quad(((x1, y0, -half), (x0, y0, -half), (x0, y1, -half), (x1, y1, -half)), (0, 0, -1), back)
            side = mix((r, g, b), (30, 30, 40), 0.45)
            if not has(i - 1, j):
                quad(((x0, y0, -half), (x0, y0, half), (x0, y1, half), (x0, y1, -half)), (-1, 0, 0), side)
            if not has(i + 1, j):
                quad(((x1, y0, half), (x1, y0, -half), (x1, y1, -half), (x1, y1, half)), (1, 0, 0), side)
            if not has(i, j - 1):
                quad(((x0, y1, half), (x1, y1, half), (x1, y1, -half), (x0, y1, -half)), (0, 1, 0), side)
            if not has(i, j + 1):
                quad(((x0, y0, -half), (x1, y0, -half), (x1, y0, half), (x0, y0, half)), (0, -1, 0), side)
    os.makedirs(MESHES, exist_ok=True)
    with open(os.path.join(MESHES, name + ".bin"), "wb") as f:
        f.write(struct.pack(">i", corners) + data)
    return corners // 3


def main():
    wanted = sys.argv[1:]
    for name, make in CHARMS.items():
        if wanted and name not in wanted:
            continue
        for lit in (False, True):
            img = make(lit)
            file = name.lower() + ("_lit" if lit else "")
            picture(img, file)
            print("CHARM", file, plate(img, file), "triangles")


if __name__ == "__main__":
    main()
