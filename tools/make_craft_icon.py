"""Draws the icon of the Craft app: a crafting grid with a pickaxe laid out in it.

Same style as the other icons, whose helper it uses.
Run: python tools/make_craft_icon.py   (needs Pillow)
"""
import sys

sys.dont_write_bytecode = True

from make_textures import icon  # noqa: E402

# The pickaxe pattern: three heads on top, two sticks down the middle.
HEAD = {(0, 0), (0, 1), (0, 2)}
STICK = {(1, 1), (2, 1)}


def g_craft(d, n):
    cell, gap = n * .19, n * .035
    start = (n - cell * 3 - gap * 2) / 2
    for row in range(3):
        for col in range(3):
            x, y = start + col * (cell + gap), start + row * (cell + gap)
            d.rounded_rectangle((x, y, x + cell, y + cell), n * .035, fill=(244, 226, 196, 255))
            if (row, col) in HEAD:
                color = (70, 200, 214, 255)
            elif (row, col) in STICK:
                color = (139, 94, 52, 255)
            else:
                continue
            pad = cell * .17
            d.rounded_rectangle((x + pad, y + pad, x + cell - pad, y + cell - pad), n * .02, fill=color)


if __name__ == "__main__":
    icon("craft", (196, 142, 84), (130, 86, 46), g_craft)
