"""Draws the stickers for the back of the phone: die-cut pictures with a white edge.

Run: python tools/make_stickers.py
"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone",
                   "textures", "sticker")
S = 512  # drawn large, saved small


def star(cx, cy, outer, inner, points=5, turn=-90):
    return [(cx + (outer if i % 2 == 0 else inner) * math.cos(math.radians(turn + i * 180 / points)),
             cy + (outer if i % 2 == 0 else inner) * math.sin(math.radians(turn + i * 180 / points)))
            for i in range(points * 2)]


def heart(d):
    pts = [(256 + 11.5 * 16 * math.sin(t) ** 3,
            240 - 11.5 * (13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)))
           for t in (math.tau * i / 200 for i in range(200))]
    d.polygon(pts, fill="#ef3154")
    d.ellipse((130, 130, 200, 175), fill="#ff8aa0")


def gold_star(d):
    d.polygon(star(256, 270, 215, 100), fill="#ffc21f")
    d.polygon(star(256, 270, 130, 62), fill="#ffe16b")


def smile(d):
    d.ellipse((66, 66, 446, 446), fill="#ffd53d")
    for x in (180, 332):
        d.ellipse((x - 26, 170, x + 26, 250), fill="#2b2118")
    d.arc((140, 180, 372, 390), 25, 155, fill="#2b2118", width=28)


def flame(d):
    d.polygon([(256, 50), (318, 160), (372, 130), (424, 290), (380, 420), (256, 466), (132, 420), (92, 300),
               (140, 190), (178, 240), (196, 140)], fill="#ff5a1f")
    d.polygon([(256, 210), (330, 330), (312, 420), (256, 446), (196, 420), (182, 330), (222, 350)], fill="#ffc93d")


def bolt(d):
    d.ellipse((56, 56, 456, 456), fill="#5a3df0")
    d.polygon([(292, 86), (150, 288), (244, 288), (210, 430), (366, 214), (268, 214), (318, 86)], fill="#ffe94a")


def cat(d):
    fur = "#3a3f4c"
    d.polygon([(80, 70), (210, 150), (100, 260)], fill=fur)
    d.polygon([(432, 70), (302, 150), (412, 260)], fill=fur)
    d.ellipse((70, 120, 442, 440), fill=fur)
    for x in (178, 334):
        d.ellipse((x - 44, 226, x + 44, 320), fill="#a8e84c")
        d.ellipse((x - 11, 232, x + 11, 314), fill="#12141a")
    d.polygon([(232, 342), (280, 342), (256, 372)], fill="#f28baa")


def crown(d):
    d.polygon([(70, 170), (166, 270), (256, 110), (346, 270), (442, 170), (404, 400), (108, 400)], fill="#ffbf24")
    d.rectangle((108, 362, 404, 420), fill="#e59a10")
    for x, y, c in ((70, 170, "#ef3154"), (256, 110, "#2f9ef0"), (442, 170, "#ef3154"), (256, 320, "#ef3154")):
        d.ellipse((x - 28, y - 28, x + 28, y + 28), fill=c)


def ghost(d):
    d.pieslice((100, 70, 412, 382), 180, 360, fill="#8fd8ff")
    d.polygon([(100, 225), (100, 440), (152, 396), (204, 444), (256, 396), (308, 444), (360, 396), (412, 440),
               (412, 225)], fill="#8fd8ff")
    for x in (196, 316):
        d.ellipse((x - 30, 190, x + 30, 270), fill="#1d2b3a")
    d.ellipse((230, 292, 282, 344), fill="#1d2b3a")


def word(d, text, y, size, fill, edge):
    """A word as wide as the sticker takes, its middle at height y."""
    font = ImageFont.truetype("ariblk.ttf", size)
    while d.textlength(text, font=font) > 430:
        size -= 4
        font = ImageFont.truetype("ariblk.ttf", size)
    d.text((256, y), text, font=font, fill=fill, anchor="mm", stroke_width=max(6, size // 14), stroke_fill=edge)


def tag_5301(d):
    d.rounded_rectangle((34, 130, 478, 382), 70, fill="#14151c")
    word(d, "#5301", 256, 150, "#ffffff", "#ff2d8a")


def letter(art, text, x, y, size, turn, top, bottom):
    """A fat letter: a slab of depth under it, a dark outline, colour running from top to bottom, turned."""
    font = ImageFont.truetype("ariblk.ttf", size)
    layer = Image.new("RGBA", (S, S))
    d = ImageDraw.Draw(layer)
    for drop in range(22, 0, -2):
        d.text((256, 256 + drop), text, font=font, fill="#1b1036", anchor="mm", stroke_width=16, stroke_fill="#1b1036")
    d.text((256, 256), text, font=font, fill="#1b1036", anchor="mm", stroke_width=16, stroke_fill="#1b1036")
    inside = Image.new("L", (S, S))
    ImageDraw.Draw(inside).text((256, 256), text, font=font, fill=255, anchor="mm")
    box = inside.getbbox()
    fill = Image.new("RGBA", (S, S))
    f = ImageDraw.Draw(fill)
    a, b = Image.new("RGB", (1, 1), top).getpixel((0, 0)), Image.new("RGB", (1, 1), bottom).getpixel((0, 0))
    for row in range(S):
        t = min(1, max(0, (row - box[1]) / (box[3] - box[1])))
        f.line((0, row, S, row), fill=tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3)) + (255,))
    layer.paste(fill, (0, 0), inside)
    art.alpha_composite(layer.rotate(turn, Image.BICUBIC, center=(256, 256)).transform(
        (S, S), Image.AFFINE, (1, 0, 256 - x, 0, 1, 256 - y), Image.BICUBIC))


def beembam(d, art):
    """BB: two fat letters on a burst, with the name on a band across the bottom."""
    d.polygon(star(256, 256, 252, 196, points=14, turn=-83), fill="#7b3ff2")
    d.polygon(star(256, 256, 200, 160, points=14, turn=-70), fill="#9a63ff")
    letter(art, "B", 176, 208, 270, 9, "#fff27a", "#ffb21f")
    letter(art, "B", 338, 228, 270, -9, "#ff8ac0", "#ee2f7b")
    d = ImageDraw.Draw(art)
    d.rounded_rectangle((60, 354, 452, 440), 26, fill="#1b1036")
    word(d, "BEEM BAM", 396, 66, "#ffffff", "#1b1036")
    for x, y, r in ((420, 96, 30), (84, 128, 20), (452, 300, 16)):
        d.polygon(star(x, y, r, r * 0.34, points=4), fill="#ffffff")


def bb_pixel(art):
    """The BB tag as the player drew it: black pixel letters on yellow (tools/bb_sticker.png), in a rounded square."""
    src = Image.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "bb_sticker.png")).convert("RGBA")
    src = src.resize((S, S), Image.NEAREST)
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, S - 1, S - 1), 96, fill=255)
    art.paste(src, (0, 0), mask)


ORDER = [heart, gold_star, smile, flame, bolt, cat, crown, ghost, tag_5301, bb_pixel]


def main():
    os.makedirs(OUT, exist_ok=True)
    for i, draw in enumerate(ORDER, 1):
        art = Image.new("RGBA", (S, S))
        if draw is bb_pixel:  # a picture, not a drawing
            draw(art)
        else:
            draw(ImageDraw.Draw(art))
        art = art.resize((S - 72, S - 72), Image.LANCZOS)
        full = Image.new("RGBA", (S, S))
        full.paste(art, (36, 36))
        # the white edge: the shape grown outwards
        edge = full.getchannel("A").point(lambda a: 255 if a > 40 else 0).filter(ImageFilter.MaxFilter(49))
        sticker = Image.new("RGBA", (S, S), (255, 255, 255, 0))
        sticker.paste((250, 250, 250, 255), (0, 0), edge.filter(ImageFilter.GaussianBlur(2)))
        sticker.alpha_composite(full)
        sticker.resize((96, 96), Image.LANCZOS).save(os.path.join(OUT, f"{i}.png"))


main()
