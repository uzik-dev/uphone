"""The art of the owner's own things: two cases of the boutique, and the icons of the boutique and the stashes."""
import math

import numpy as np

from make_textures import (CS, CW, CH, W, blend, cases, emblem, flat, fractal, grid, icon, lit, noise, rng_for,
                           to_image)
import make_textures


def gold():
    """Brushed gold with the mark pressed into it."""
    rng = rng_for("gold")
    x, y = grid()
    brush = np.repeat(noise(rng, 2 * CS)[:, ::7 * CS], 7 * CS, axis=1)[:, :x.shape[1]] - 0.5
    rgb = flat((206, 166, 78)) + (brush * 34 + (fractal(rng, 110 * CS, 3) - 0.5) * 30)[..., None]
    rgb = blend(rgb, (255, 238, 180), np.exp(-((x * 0.8 + y * 0.6 - 190) / 46) ** 2) * 0.55)
    img = to_image(rgb)
    emblem(img, (120, 88, 30, 255))
    return lit(img, 1.3)


def onyx():
    """Black stone with gold veins."""
    rng = rng_for("onyx")
    x, y = grid()
    warp = fractal(rng, 70 * CS, 4) - 0.5
    rgb = flat((20, 19, 24)) + ((fractal(rng, 40 * CS, 4) - 0.5) * 26)[..., None]
    for period, angle, width, strength in ((150.0, 0.9, 0.05, 1.0), (95.0, -0.5, 0.025, 0.6)):
        along = (x * math.cos(angle) + y * math.sin(angle)) / period + warp * 1.9
        vein = np.clip(1 - np.abs(along - np.round(along)) / width, 0, 1) ** 1.5
        rgb = blend(rgb, (224, 182, 92), vein * strength)
    img = to_image(rgb)
    emblem(img, (224, 182, 92, 255))
    return lit(img, 1.4)


def bag(d, n):
    """A crown: the owner's own shop."""
    d.polygon([(n * .22, n * .68), (n * .18, n * .32), (n * .36, n * .49), (n * .50, n * .24), (n * .64, n * .49),
               (n * .82, n * .32), (n * .78, n * .68)], fill=(255, 214, 110, 255))
    d.rounded_rectangle((n * .22, n * .71, n * .78, n * .80), n * .02, fill=(255, 214, 110, 255))


def mask(d, n):
    """A pin in the dark: a place only some know of."""
    purple = (176, 120, 255, 255)
    d.ellipse((n * .29, n * .17, n * .71, n * .59), fill=purple)
    d.polygon([(n * .32, n * .48), (n * .68, n * .48), (n * .50, n * .82)], fill=purple)
    d.ellipse((n * .41, n * .29, n * .59, n * .47), fill=(16, 14, 22, 255))


make_textures.case_owner_gold = gold
make_textures.case_owner_onyx = onyx
cases(("owner_gold", "owner_onyx"))
icon("boutique", (44, 38, 30), (14, 12, 10), bag)
icon("stash", (40, 32, 58), (12, 10, 18), mask)
