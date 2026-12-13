"""Makes the two cases that come from photos of real designs (tools/art/).

The camera module of the photographed phone is painted over with the fabric (the mod draws each make's own camera),
and so is the thumb at the edge. A mark that belongs to someone else is covered by a patch of our own.
Run: python tools/make_photo_cases.py   (needs Pillow and numpy)
"""
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ART = os.path.join(HERE, "art")
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "uphone", "textures", "case")
W, H = 384, 792  # larger than the drawn cases: these have lettering


def paste(img, patch, at, mask=None, soft=0):
    if mask is None:
        mask = Image.new("L", patch.size, 0)
        ImageDraw.Draw(mask).rectangle((soft, soft, patch.width - 1 - soft, patch.height - 1 - soft), fill=255)
        mask = mask.filter(ImageFilter.GaussianBlur(soft / 2)) if soft else mask
    img.paste(patch, at, mask)


def run_up(img, band, box, seed=3):
    """Carries the stripes of a clean band straight up through the box, with the weave of the cloth on them."""
    x0, y0, x1, y1 = box
    colours = np.median(np.asarray(img.crop((x0, band[0], x1, band[1])), np.float32), axis=0)
    y, x = np.mgrid[y0:y1, x0:x1]
    weave = np.where((x + y) % 7 < 3, 9.0, -6.0) + (np.random.default_rng(seed).random(x.shape) - 0.5) * 22
    rgb = colours[None, :, :] + weave[..., None]
    img.paste(Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8)), (x0, y0))


def tile_across(img, band, box):
    x0, y0, x1, y1 = box
    strip = img.crop((band[0], y0, band[1], y1))
    x = x0
    while x < x1:
        w = min(strip.width, x1 - x)
        img.paste(strip.crop((0, 0, w, strip.height)), (x, y0))
        x += w


def blue_fabric(img, size, seed=7):
    """Tie-dyed twill in the colours of the case itself."""
    a = np.asarray(img.convert("RGB"), np.float32).reshape(-1, 3)
    blue = a[(a[:, 2] > 150) & (a[:, 0] < 140)]
    light = np.percentile(blue, 82, axis=0)
    dark = np.percentile(blue, 22, axis=0)
    rng = np.random.default_rng(seed)
    w, h = size
    noise = Image.fromarray((rng.random((h // 38 + 2, w // 38 + 2)) * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)
    t = np.clip((np.asarray(noise, np.float32) / 255 - 0.5) * 1.6 + 0.4, 0, 1)[..., None]
    rgb = dark + (light - dark) * t
    y, x = np.mgrid[0:h, 0:w]
    twill = (((x + y * 1.0) % 7) < 3).astype(np.float32) * 14 - 6
    rgb = rgb + twill[..., None] + (rng.random((h, w)) - 0.5)[..., None] * 14
    return Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8))


def font(size, name="arialbd.ttf"):
    return ImageFont.truetype(os.path.join(os.environ.get("WINDIR", "C:/Windows"), "Fonts", name), size)


def patch(img, box):
    """Our own sewn-on label."""
    x0, y0, x1, y1 = box
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(box, 10, fill=(18, 18, 20))
    d.rounded_rectangle((x0 + 7, y0 + 7, x1 - 7, y1 - 7), 6, outline=(190, 190, 192), width=3)
    mid, w = (x0 + x1) / 2, x1 - x0
    d.text((mid, y0 + 34), "SWAG CHECK", font=font(30), fill=(238, 238, 236), anchor="mm")
    d.rectangle((x0 + 20, y0 + 56, x0 + w - 20, y1 - 56), fill=(236, 236, 232))
    d.text((mid, (y0 + y1) / 2), "#5301", font=font(56, "ariblk.ttf"), fill=(18, 18, 20), anchor="mm")
    d.text((mid, y1 - 33), "REAL ONES ONLY", font=font(24), fill=(238, 238, 236), anchor="mm")


def finish(img, box, radius, name, inset=7):
    """Crops to the case. The phone's own shape cuts the corners, so the picture must reach every one of them: what
    lies outside the case's rounded outline in the photo (the table, a finger) is replaced by the rim mirrored into it."""
    a = np.asarray(img.crop(box))
    h, w = a.shape[:2]
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    edge = inset + radius
    cx, cy = np.clip(x, edge, w - 1 - edge), np.clip(y, edge, h - 1 - edge)
    dx, dy = x - cx, y - cy
    far = np.maximum(np.hypot(dx, dy), 1e-3)
    pull = np.where(far > radius, np.maximum(2 * radius - far, 0.5 * radius) / far, 1.0)  # mirrored: no streaks
    base = Image.fromarray(a[np.rint(cy + dy * pull).astype(int), np.rint(cx + dx * pull).astype(int)])
    base.resize((W, H), Image.LANCZOS).convert("RGBA").save(os.path.join(OUT, name + ".png"))
    with open(os.path.join(OUT, name + ".png.mcmeta"), "w", encoding="utf-8", newline="\n") as f:
        f.write('{"texture": {"blur": true, "clamp": true}}\n')


def chhoko():
    img = Image.open(os.path.join(ART, "case_chhoko.webp")).convert("RGB")
    left, top, right, bottom = 194, 41, 883, 1442
    # The camera: fabric over it, then the sewn edge back along the top and the side.
    corner = img.crop((right - 110, bottom - 96, right, bottom)).rotate(180)
    side = img.crop((left, 800, left + 34, 1040))
    fill = blue_fabric(img, (right - left, 420 - top))
    area = Image.new("L", img.size, 0)
    ImageDraw.Draw(area).rounded_rectangle((200, 50, 574, 407), 92, fill=255)
    sheet = img.copy()
    sheet.paste(fill, (left, top))
    img.paste(sheet, (0, 0), area.filter(ImageFilter.GaussianBlur(4)))
    tile_across(img, (600, 760), (left + 90, top, 470, top + 34))
    for y in (130, 360, 590):  # also where the thumb lies over the edge
        paste(img, side, (left, y), soft=3)
    paste(img, corner, (left, top), soft=5)
    patch(img, (550, 1172, 838, 1350))
    finish(img, (left, top, right, bottom), 135, "chhoko")


def denim():
    img = Image.open(os.path.join(ART, "case_5301.webp")).convert("RGB")
    left, top, right, bottom = 207, 41, 877, 1392
    corner = img.crop((right - 105, top, right, top + 105)).transpose(Image.FLIP_LEFT_RIGHT)
    side = img.crop((left, 900, left + 44, 1100))
    # The stripes run on up under the camera, as they look just below it.
    run_up(img, (374, 402), (left, top, 540, 374))
    tile_across(img, (560, 760), (left + 60, top, 560, top + 30))
    for y in (110, 300, 500, 700):
        paste(img, side, (left, y), soft=3)
    paste(img, corner, (left, top), soft=6)
    finish(img, (left, top, right, bottom), 135, "denim")


def main():
    chhoko()
    denim()


if __name__ == "__main__":
    main()
