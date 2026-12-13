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


def beembam(d):
    d.polygon(star(256, 256, 250, 190, points=12, turn=-75), fill="#2fc4ff")
    word(d, "Beem", 196, 160, "#ffe94a", "#1b1036")
    word(d, "Bam", 330, 176, "#ff5a9d", "#1b1036")


ORDER = [heart, gold_star, smile, flame, bolt, cat, crown, ghost, tag_5301, beembam]


def main():
    os.makedirs(OUT, exist_ok=True)
    for i, draw in enumerate(ORDER, 1):
        art = Image.new("RGBA", (S, S))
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
