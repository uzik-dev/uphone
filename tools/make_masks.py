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
