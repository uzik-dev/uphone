"""Lays the ray traced Block Surfers figure on a sunset with rails: the iPhone-like tile and the round Android one.

Run: blender -b -P tools/blender/runner_icon.py -- build/runner_figure.png
     python tools/make_runner_icon.py build/runner_figure.png   (needs Pillow)
"""
import os
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

from make_textures import ICON, ICONS, gradient, squircle_mask

N = 768


def tile(figure):
    img = gradient((N, N), (58, 30, 130), (255, 138, 72))
    d = ImageDraw.Draw(img)
    # The sun, low behind the runner, and its glow.
    glow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse((N * .16, N * .34, N * .84, N * 1.02), fill=(255, 214, 120, 200))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(N * .09)))
    d.ellipse((N * .28, N * .47, N * .72, N * .91), fill=(255, 232, 150, 255))
    # The ground and three tracks running to the horizon.
    horizon = N * .70
    d.rectangle((0, horizon, N, N), fill=(44, 24, 70, 255))
    for centre in (-.62, 0, .62):
        for rail in (-.17, .17):
            d.polygon([(N * (.5 + (centre + rail) * .12), horizon), (N * (.5 + (centre + rail) * .13), horizon),
                       (N * (.5 + (centre + rail) * 1.02), N), (N * (.5 + (centre + rail) * .98 - .012), N)],
                      fill=(255, 176, 110, 255))
    for t in (.06, .2, .42, .72):
        y, half = horizon + (N - horizon) * t, .12 + .88 * t
        for centre in (-.62, 0, .62):
            d.line((N * (.5 + (centre - .24) * half), y, N * (.5 + (centre + .24) * half), y),
                   fill=(138, 78, 104, 255), width=max(2, int(N * .022 * half)))
    # The figure with a soft shadow of its own shape.
    big = figure.resize((int(N * 1.04), int(N * 1.04)), Image.LANCZOS)
    at = ((N - big.width) // 2, (N - big.height) // 2 + int(N * .015))
    shadow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    shadow.paste((20, 6, 46, 150), (at[0], at[1] + int(N * .025)), big.getchannel("A"))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(N * .022)))
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    layer.paste(big, at)
    img.alpha_composite(layer)
    # Bloom: what is brightest shines past its edges.
    bright = img.convert("RGB").point(lambda v: max(0, v - 175) * 2)
    bloom = bright.filter(ImageFilter.GaussianBlur(N * .025)).point(lambda v: v * 2 // 5)
    out = ImageChops.screen(img.convert("RGB"), bloom).convert("RGBA")
    return out


def cut(img, mask, path):
    out = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    out.resize((ICON, ICON), Image.LANCZOS).save(path)


def main():
    img = tile(Image.open(sys.argv[1]).convert("RGBA"))
    cut(img, squircle_mask(N), os.path.join(ICONS, "runner.png"))
    circle = Image.new("L", (N, N), 0)
    ImageDraw.Draw(circle).ellipse((0, 0, N - 1, N - 1), fill=255)
    # The round tile cuts the corners off, so the picture is drawn in a little from the edge.
    small = img.resize((int(N * .94), int(N * .94)), Image.LANCZOS)
    padded = img.resize((N, N)).filter(ImageFilter.GaussianBlur(N * .02))
    padded.paste(small, ((N - small.width) // 2, (N - small.height) // 2))
    cut(padded, circle, os.path.join(ICONS, "android", "runner.png"))
    if len(sys.argv) > 2:
        img.save(sys.argv[2])


if __name__ == "__main__":
    main()
