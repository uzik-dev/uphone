"""Draws the story camera's masks (own art): python tools/make_masks.py

One head pixel of a skin is 16 texture pixels. Everything is drawn four times as large and scaled down.
The quads these textures sit on are in video/Masks.java.
"""
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/uphone/textures/mask"
S = 4


class Sheet:
    """A canvas measured in texture pixels."""

    def __init__(self, w, h):
        self.size = (w, h)
        self.img = Image.new("RGBA", (w * S, h * S), (0, 0, 0, 0))
        self.d = ImageDraw.Draw(self.img)

    def poly(self, points, fill, outline=None, width=0):
        pts = [(x * S, y * S) for x, y in points]
        self.d.polygon(pts, fill=fill)
        if outline:
            self.d.line(pts + [pts[0], pts[1]], fill=outline, width=int(width * S), joint="curve")

    def oval(self, cx, cy, rx, ry, fill):
        self.d.ellipse([(cx - rx) * S, (cy - ry) * S, (cx + rx) * S, (cy + ry) * S], fill=fill)

    def line(self, points, fill, width):
        pts = [(x * S, y * S) for x, y in points]
        self.d.line(pts, fill=fill, width=int(width * S), joint="curve")
        for x, y in (pts[0], pts[-1]):
            r = width * S / 2
            self.d.ellipse([x - r, y - r, x + r, y + r], fill=fill)

    def done(self):
        return self.img.resize(self.size, Image.LANCZOS)


def curve(a, b, c, d, n=24):
    out = []
    for i in range(n + 1):
        t = i / n
        u = 1 - t
        out.append(tuple(u ** 3 * a[k] + 3 * u * u * t * b[k] + 3 * u * t * t * c[k] + t ** 3 * d[k] for k in (0, 1)))
    return out


def cat_ears():
    s = Sheet(160, 80)
    for side in (1, -1):
        def m(p):
            return (80 + side * (p[0] - 80), p[1])
        outer = curve((10, 76), (8, 50), (14, 18), (22, 4)) + curve((22, 4), (38, 14), (58, 36), (68, 62))
        s.poly([m(p) for p in outer], (58, 46, 52, 255), (30, 22, 26, 255), 3)
        inner = curve((22, 66), (21, 46), (23, 30), (27, 20)) + curve((27, 20), (38, 30), (48, 44), (54, 58))
        s.poly([m(p) for p in inner], (255, 150, 176, 255))
    return s.done()


def cat_face():
    s = Sheet(128, 72)
    ink = (40, 30, 34, 255)
    for side in (1, -1):
        for dy, lift in ((-9, -10), (0, 0), (9, 10)):
            s.line([(64 + side * 17, 36 + dy * 0.6), (64 + side * 36, 36 + dy), (64 + side * 60, 36 + dy + lift * 0.6)],
                   (255, 255, 255, 240), 2.6)
    s.line(curve((64, 36), (64, 50), (56, 54), (49, 46)), ink, 3)
    s.line(curve((64, 36), (64, 50), (72, 54), (79, 46)), ink, 3)
    s.poly(curve((52, 28), (56, 21), (72, 21), (76, 28)) + curve((76, 28), (72, 36), (68, 40), (64, 40))
           + curve((64, 40), (60, 40), (56, 36), (52, 28)), (255, 120, 156, 255), (130, 50, 76, 255), 2.4)
    s.oval(59, 27, 3.5, 2.2, (255, 205, 220, 255))
    return s.done()


def dog_ears():
    s = Sheet(208, 112)
    for side in (1, -1):
        def m(p):
            return (104 + side * (p[0] - 104), p[1])
        ear = curve((62, 8), (30, -6), (6, 30), (6, 76)) + curve((6, 76), (6, 112), (40, 114), (46, 84)) \
            + curve((46, 84), (50, 56), (56, 34), (62, 8))
        s.poly([m(p) for p in ear], (150, 92, 50, 255), (84, 48, 26, 255), 4)
        fold = curve((48, 20), (30, 22), (18, 46), (18, 74)) + curve((18, 74), (20, 96), (32, 98), (36, 78)) \
            + curve((36, 78), (38, 56), (42, 40), (48, 20))
        s.poly([m(p) for p in fold], (112, 66, 36, 255))
    return s.done()


def dog_face():
    s = Sheet(96, 80)
    tongue = curve((34, 40), (28, 66), (34, 77), (48, 77)) + curve((48, 77), (62, 77), (68, 66), (62, 40))
    s.poly(tongue, (255, 112, 130, 255), (168, 50, 72, 255), 3)
    s.line([(48, 44), (48, 66)], (196, 66, 90, 255), 2.4)
    s.line(curve((48, 26), (46, 44), (30, 46), (24, 34)), (40, 26, 22, 255), 3.4)
    s.line(curve((48, 26), (50, 44), (66, 46), (72, 34)), (40, 26, 22, 255), 3.4)
    s.poly(curve((28, 14), (30, 0), (66, 0), (68, 14)) + curve((68, 14), (66, 28), (54, 32), (48, 32))
           + curve((48, 32), (42, 32), (30, 28), (28, 14)), (34, 26, 28, 255), (16, 10, 12, 255), 2.4)
    s.oval(39, 10, 8, 4, (255, 255, 255, 150))
    return s.done()


def crown():
    s = Sheet(138, 56)
    gold, dark, light = (255, 196, 46, 255), (176, 116, 12, 255), (255, 232, 140, 255)
    top = [(2, 54), (2, 10), (20, 30), (35, 3), (52, 28), (69, 0), (86, 28), (103, 3), (118, 30), (136, 10), (136, 54)]
    s.poly(top, gold, dark, 3)
    s.line([(6, 40), (132, 40)], light, 3)
    s.line([(6, 50), (132, 50)], dark, 3)
    for x, y in ((4, 10), (35, 4), (69, 3), (103, 4), (134, 10)):
        s.oval(x, y, 4, 4, light)
    for x, color in ((24, (60, 160, 255, 255)), (69, (236, 52, 80, 255)), (114, (50, 208, 110, 255))):
        s.oval(x, 45, 8, 6.5, dark)
        s.oval(x, 45, 6, 4.8, color)
        s.oval(x - 2, 43, 2, 1.6, (255, 255, 255, 220))
    return s.done()


def glasses():
    s = Sheet(148, 46)
    frame = (18, 18, 22, 255)
    for side in (1, -1):
        def m(p):
            return (74 + side * (p[0] - 74), p[1])
        lens = curve((10, 8), (30, 3), (56, 4), (68, 10)) + curve((68, 10), (66, 34), (52, 44), (36, 44)) \
            + curve((36, 44), (18, 44), (10, 30), (10, 8))
        s.poly([m(p) for p in lens], (26, 30, 44, 245), frame, 4)
    s.line(curve((66, 12), (70, 6), (78, 6), (82, 12)), frame, 4.5)
    for x0 in (20, 94):
        s.line([(x0, 30), (x0 + 16, 12)], (255, 255, 255, 170), 5)
        s.line([(x0 + 14, 30), (x0 + 22, 21)], (255, 255, 255, 110), 3)
    s.line([(2, 9), (12, 9)], frame, 5)
    s.line([(136, 9), (146, 9)], frame, 5)
    return s.done()


def temple():
    s = Sheet(72, 10)
    s.line([(4, 5), (68, 5)], (18, 18, 22, 255), 7)
    return s.done()


def mustache():
    s = Sheet(96, 32)
    for side in (1, -1):
        def m(p):
            return (48 + side * (p[0] - 48), p[1])
        half = curve((48, 6), (36, 0), (22, 8), (18, 16)) + curve((18, 16), (14, 22), (6, 20), (4, 10)) \
            + curve((4, 10), (-2, 26), (18, 34), (30, 24)) + curve((30, 24), (38, 18), (44, 18), (48, 20))
        s.poly([m(p) for p in half], (52, 32, 20, 255))
        s.line([m(p) for p in curve((45, 10), (36, 7), (27, 11), (21, 19))], (112, 76, 48, 255), 2)
    return s.done()


def clown():
    s = Sheet(128, 48)
    for x in (20, 108):
        for r, a in ((19, 40), (15, 60), (10, 80)):
            s.oval(x, 27, r, r * 0.62, (255, 80, 120, a))
    s.oval(64, 24, 19, 19, (150, 8, 20, 255))
    s.oval(63, 23, 17, 17, (232, 26, 40, 255))
    s.oval(58, 17, 8, 6.5, (255, 120, 126, 255))
    s.oval(56, 15, 4, 3, (255, 255, 255, 235))
    return s.done()


def heart():
    s = Sheet(32, 32)
    shape = curve((16, 29), (-6, 15), (1, 2), (9, 3)) + curve((9, 3), (13, 3), (15, 6), (16, 9)) \
        + curve((16, 9), (17, 6), (19, 3), (23, 3)) + curve((23, 3), (31, 2), (38, 15), (16, 29))
    s.poly(shape, (255, 56, 100, 255), (255, 255, 255, 255), 2)
    s.oval(9.5, 9, 3, 2.4, (255, 190, 205, 255))
    return s.done()


def bunny_ears():
    s = Sheet(144, 160)
    for side in (1, -1):
        def m(p):
            return (72 + side * (p[0] - 72), p[1])
        ear = curve((26, 156), (2, 90), (0, 6), (24, 4)) + curve((24, 4), (48, 6), (58, 90), (62, 150))
        s.poly([m(p) for p in ear], (246, 244, 248, 255), (176, 168, 184, 255), 3)
        inner = curve((30, 138), (16, 86), (14, 26), (26, 22)) + curve((26, 22), (40, 28), (46, 86), (48, 132))
        s.poly([m(p) for p in inner], (255, 168, 190, 255))
    return s.done()


def bunny_face():
    s = Sheet(112, 64)
    for side in (1, -1):
        for dy in (-7, 3):
            s.line([(56 + side * 14, 26), (56 + side * 52, 26 + dy)], (255, 255, 255, 235), 2.4)
    s.poly([(48, 18), (64, 18), (56, 28)], (255, 128, 162, 255), (150, 60, 90, 255), 2)
    for x in (46, 57):
        s.poly([(x, 34), (x + 9, 34), (x + 9, 56), (x, 56)], (255, 255, 255, 255), (150, 140, 150, 255), 2)
    return s.done()


def fox_ears():
    s = Sheet(176, 88)
    for side in (1, -1):
        def m(p):
            return (88 + side * (p[0] - 88), p[1])
        outer = curve((8, 84), (6, 56), (10, 20), (14, 2)) + curve((14, 2), (36, 14), (60, 40), (74, 66))
        s.poly([m(p) for p in outer], (236, 122, 36, 255), (130, 60, 14, 255), 3)
        s.poly([m(p) for p in [(14, 2), (11, 26), (32, 15)]], (40, 26, 22, 255))
        inner = curve((24, 74), (20, 54), (22, 40), (25, 32)) + curve((25, 32), (38, 42), (50, 54), (58, 68))
        s.poly([m(p) for p in inner], (255, 236, 214, 255))
    return s.done()


def fox_face():
    s = Sheet(128, 72)
    for side in (1, -1):
        def m(p):
            return (64 + side * (p[0] - 64), p[1])
        cheek = curve((64, 30), (44, 24), (20, 14), (4, 10)) + curve((4, 10), (10, 46), (34, 68), (64, 70))
        s.poly([m(p) for p in cheek], (255, 246, 232, 245), (232, 140, 60, 255), 3)
        for dy in (0, 9):
            s.line([(64 + side * 16, 38 + dy), (64 + side * 40, 36 + dy * 1.6)], (110, 70, 50, 255), 2)
    s.oval(64, 30, 11, 8, (34, 24, 24, 255))
    s.oval(60, 27, 3.5, 2, (255, 255, 255, 170))
    s.line(curve((64, 38), (64, 50), (58, 54), (50, 50)), (60, 36, 30, 255), 2.6)
    s.line(curve((64, 38), (64, 50), (70, 54), (78, 50)), (60, 36, 30, 255), 2.6)
    return s.done()


def panda_ears():
    s = Sheet(192, 80)
    for x in (36, 156):
        s.oval(x, 40, 34, 34, (28, 26, 30, 255))
        s.oval(x, 45, 18, 18, (66, 60, 70, 255))
    return s.done()


def panda_face():
    s = Sheet(128, 96)
    ink = (28, 26, 30, 255)
    for side in (1, -1):
        def m(p):
            return (64 + side * (p[0] - 64), p[1])
        patch_ = curve((48, 16), (24, 8), (2, 40), (12, 58)) + curve((12, 58), (26, 70), (52, 46), (48, 16))
        s.poly([m(p) for p in patch_], ink)
        x = 64 + side * 31
        s.oval(x, 35, 9, 9, (255, 255, 255, 255))
        s.oval(x, 36, 5.5, 5.5, ink)
        s.oval(x - 2, 33, 2.2, 2.2, (255, 255, 255, 255))
    s.oval(64, 64, 11, 8, ink)
    s.line(curve((64, 70), (64, 82), (56, 86), (48, 80)), ink, 3)
    s.line(curve((64, 70), (64, 82), (72, 86), (80, 80)), ink, 3)
    return s.done()


def pig_ears():
    s = Sheet(176, 64)
    for side in (1, -1):
        def m(p):
            return (88 + side * (p[0] - 88), p[1])
        ear = curve((14, 60), (2, 30), (4, 6), (12, 2)) + curve((12, 2), (40, 4), (62, 28), (66, 56))
        s.poly([m(p) for p in ear], (255, 160, 176, 255), (184, 84, 108, 255), 3)
        s.poly([m(p) for p in [(20, 50), (16, 16), (48, 46)]], (232, 112, 138, 255))
    return s.done()


def pig_snout():
    s = Sheet(64, 42)
    s.oval(32, 21, 30, 19, (176, 76, 100, 255))
    s.oval(32, 21, 27, 16, (255, 150, 170, 255))
    for x in (22, 42):
        s.oval(x, 23, 4.5, 7, (140, 50, 74, 255))
    s.oval(20, 11, 7, 3, (255, 215, 224, 230))
    return s.done()


def devil_horns():
    s = Sheet(160, 72)
    for side in (1, -1):
        def m(p):
            return (80 + side * (p[0] - 80), p[1])
        horn = curve((52, 70), (20, 66), (2, 40), (8, 2)) + curve((8, 2), (20, 28), (40, 36), (62, 52))
        s.poly([m(p) for p in horn], (214, 30, 40, 255), (96, 6, 16, 255), 3)
        s.line([m(p) for p in curve((46, 62), (28, 56), (14, 40), (12, 18))], (255, 110, 110, 255), 3.5)
    return s.done()


def halo():
    s = Sheet(176, 176)
    for r, a in ((84, 50), (80, 90)):
        s.d.ellipse([(88 - r) * S, (88 - r) * S, (88 + r) * S, (88 + r) * S], outline=(255, 236, 140, a), width=26 * S)
    s.d.ellipse([12 * S, 12 * S, 164 * S, 164 * S], outline=(255, 210, 60, 255), width=14 * S)
    s.d.ellipse([16 * S, 16 * S, 160 * S, 160 * S], outline=(255, 250, 200, 255), width=4 * S)
    return s.done()


def hat_side():
    s = Sheet(102, 84)
    s.poly([(0, 0), (102, 0), (102, 84), (0, 84)], (30, 28, 36, 255))
    s.poly([(0, 58), (102, 58), (102, 74), (0, 74)], (190, 34, 56, 255))
    s.line([(14, 6), (14, 54)], (84, 80, 98, 255), 7)
    return s.done()


def hat_top():
    s = Sheet(102, 102)
    s.poly([(0, 0), (102, 0), (102, 102), (0, 102)], (44, 40, 52, 255), (22, 20, 28, 255), 6)
    return s.done()


def hat_brim():
    s = Sheet(192, 192)
    s.oval(96, 96, 95, 95, (24, 22, 30, 255))
    s.d.ellipse([10 * S, 10 * S, 182 * S, 182 * S], outline=(70, 64, 84, 255), width=4 * S)
    s.oval(96, 96, 52, 52, (0, 0, 0, 0))
    return s.done()


def santa_hat():
    s = Sheet(141, 132)
    red = (214, 32, 44, 255)
    s.poly(curve((8, 104), (26, 50), (60, 6), (96, 10)) + curve((96, 10), (130, 16), (136, 44), (132, 66))
           + curve((132, 66), (118, 40), (110, 44), (133, 104)), red, (130, 10, 20, 255), 3)
    s.oval(127, 68, 13, 13, (255, 255, 255, 255))
    s.poly([(0, 100), (141, 100), (141, 132), (0, 132)], (248, 248, 252, 255))
    rnd = random.Random(5)
    for _ in range(46):
        s.oval(rnd.uniform(4, 137), rnd.choice((101, 129)) + rnd.uniform(-2, 2), 4, 4, (255, 255, 255, 255))
    return s.done()


def flowers():
    s = Sheet(144, 45)
    s.line(curve((0, 30), (40, 16), (104, 44), (144, 30)), (60, 130, 50, 255), 7)
    for i, x in enumerate((8, 32, 56, 80, 104, 128)):
        y = 28 + 4 * math.sin(i * 1.9)
        s.oval(x + 11, y + 8, 8, 4, (80, 168, 66, 255))
        color = [(255, 110, 150, 255), (255, 240, 245, 255), (176, 120, 255, 255)][i % 3]
        for k in range(5):
            a = k * math.tau / 5 + i
            s.oval(x + 8 * math.cos(a), y + 8 * math.sin(a), 7, 7, color)
        s.oval(x, y, 5, 5, (255, 200, 40, 255))
    return s.done()


def love_glasses():
    s = Sheet(154, 64)
    for x in (40, 114):
        shape = curve((0, 28), (-44, 0), (-34, -30), (-14, -26)) + curve((-14, -26), (-6, -24), (-2, -18), (0, -12)) \
            + curve((0, -12), (2, -18), (6, -24), (14, -26)) + curve((14, -26), (34, -30), (44, 0), (0, 28))
        s.poly([(x + p[0], 32 + p[1]) for p in shape], (255, 70, 120, 225), (180, 16, 70, 255), 4)
        s.line([(x - 18, 26), (x - 8, 14)], (255, 255, 255, 200), 5)
    s.line(curve((68, 18), (74, 12), (80, 12), (86, 18)), (180, 16, 70, 255), 5)
    return s.done()


def love_temple():
    s = Sheet(72, 10)
    s.line([(4, 5), (68, 5)], (180, 16, 70, 255), 7)
    return s.done()


def phones_band():
    s = Sheet(173, 102)
    s.line(curve((10, 98), (6, -26), (167, -26), (163, 98)), (26, 26, 32, 255), 13)
    s.line(curve((14, 88), (16, -14), (157, -14), (159, 88)), (110, 112, 126, 255), 3)
    for x in (14, 159):  # the cups as seen from the front
        s.oval(x, 80, 13, 21, (26, 26, 32, 255))
        s.oval(x, 80, 7, 14, (236, 52, 90, 255))
    return s.done()


def phones_cup():
    s = Sheet(70, 70)
    s.oval(35, 35, 34, 34, (26, 26, 32, 255))
    s.oval(35, 35, 25, 25, (236, 52, 90, 255))
    s.oval(35, 35, 15, 15, (50, 50, 60, 255))
    s.oval(24, 22, 7, 5, (255, 170, 190, 220))
    return s.done()


def star():
    s = Sheet(32, 32)
    pts = [(16 + r * math.sin(i * math.pi / 5), 17 - r * math.cos(i * math.pi / 5))
           for i in range(10) for r in [15 if i % 2 == 0 else 6.5]]
    s.poly(pts, (255, 214, 50, 255), (255, 255, 255, 255), 2)
    return s.done()


def creeper(face):
    """A green head of 8 by 8 big pixels; the front one has the face."""
    rnd = random.Random({"front": 1, "side": 2, "back": 3, "top": 4}[face])
    greens = [(62, 142, 52), (78, 168, 62), (96, 186, 74), (48, 116, 42), (120, 200, 96), (70, 154, 56)]
    img = Image.new("RGBA", (8, 8))
    for y in range(8):
        for x in range(8):
            img.putpixel((x, y), rnd.choice(greens) + (255,))
    if face == "front":
        rows = ["........", "........", ".##..##.", ".##..##.", "...##...", "..####..", "..####..", "..#..#.."]
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c == "#":
                    img.putpixel((x, y), (10, 18, 10, 255) if rnd.random() < 0.75 else (26, 44, 24, 255))
    return img.resize((64, 64), Image.NEAREST)


def icon(layers):
    """A round button's picture: layers of (image, centre x, centre y, width) on a 64 px square."""
    out = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    for img, cx, cy, w in layers:
        h = round(img.height * w / img.width)
        small = img.resize((w, h), Image.LANCZOS)
        out.alpha_composite(small, (round(cx - w / 2), round(cy - h / 2)))
    return out


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    art = {
        "cat_ears": cat_ears(), "cat_face": cat_face(), "dog_ears": dog_ears(), "dog_face": dog_face(),
        "crown": crown(), "glasses": glasses(), "temple": temple(), "mustache": mustache(), "clown": clown(),
        "heart": heart(), "creeper_front": creeper("front"), "creeper_side": creeper("side"),
        "creeper_back": creeper("back"), "creeper_top": creeper("top"),
        "bunny_ears": bunny_ears(), "bunny_face": bunny_face(), "fox_ears": fox_ears(), "fox_face": fox_face(), "panda_ears": panda_ears(), "panda_face": panda_face(), "pig_ears": pig_ears(), "pig_snout": pig_snout(), "devil_horns": devil_horns(), "halo": halo(),
        "hat_side": hat_side(), "hat_top": hat_top(), "hat_brim": hat_brim(), "santa_hat": santa_hat(), "flowers": flowers(), "love_glasses": love_glasses(), "love_temple": love_temple(), "phones_band": phones_band(), "phones_cup": phones_cup(), "star": star(),
    }
    icons = {
        "cat": [(art["cat_ears"], 32, 20, 56), (art["cat_face"], 32, 46, 56)],
        "dog": [(art["dog_ears"], 32, 26, 62), (art["dog_face"], 32, 44, 30)],
        "crown": [(art["crown"], 32, 32, 52)],
        "glasses": [(art["glasses"], 32, 32, 58)],
        "mustache": [(art["mustache"], 32, 32, 52)],
        "clown": [(art["clown"], 32, 32, 62)],
        "hearts": [(art["heart"], 18, 36, 24), (art["heart"], 40, 18, 20), (art["heart"], 46, 44, 28)],
        "creeper": [(art["creeper_front"], 32, 32, 42)],
        "bunny": [(art["bunny_ears"], 32, 24, 42), (art["bunny_face"], 32, 50, 40)],
        "fox": [(art["fox_ears"], 32, 20, 56), (art["fox_face"], 32, 44, 46)],
        "panda": [(art["panda_ears"], 32, 18, 58), (art["panda_face"], 32, 40, 44)],
        "pig": [(art["pig_ears"], 32, 20, 58), (art["pig_snout"], 32, 42, 34)],
        "devil": [(art["devil_horns"], 32, 32, 60)],
        "halo": [(art["halo"].resize((176, 70)), 32, 32, 60)],
        "tophat": [(art["hat_brim"].resize((192, 50)), 32, 50, 60), (art["hat_side"], 32, 28, 38)],
        "santa": [(art["santa_hat"], 32, 32, 58)],
        "flowers": [(art["flowers"], 32, 32, 62)],
        "love": [(art["love_glasses"], 32, 32, 60)],
        "headphones": [(art["phones_band"], 32, 28, 52), (art["phones_cup"], 11, 45, 18), (art["phones_cup"], 53, 45, 18)],
        "stars": [(art["star"], 18, 36, 26), (art["star"], 40, 16, 20), (art["star"], 46, 44, 30)],
    }
    for name, img in art.items():
        img.save(OUT / f"{name}.png")
    for name, layers in icons.items():
        icon(layers).save(OUT / f"icon_{name}.png")

    # Everything at once, to look at.
    every = list(art.values()) + [icon(v) for v in icons.values()]
    cell, cols = 220, 6
    sheet = Image.new("RGBA", (cell * cols, 130 * math.ceil(len(every) / cols)), (120, 130, 150, 255))
    for i, img in enumerate(every):
        sheet.alpha_composite(img, (cell * (i % cols) + (cell - img.width) // 2, 130 * (i // cols) + (130 - img.height) // 2))
    import sys
    if len(sys.argv) > 1:
        sheet.save(sys.argv[1])


if __name__ == "__main__":
    main()
