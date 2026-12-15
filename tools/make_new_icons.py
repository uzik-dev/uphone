"""The iPhone-like icons of the apps drawn since 1.4.0; the Android ones come from make_android_icons.py.

Run: python tools/make_new_icons.py   (needs Pillow)
"""
from make_android_icons import (nonogram, sudoku, mods, dark, runner, debts, elytra, ender, health, match, portal, potions, radio, rename, storage, taxi, courier,
                                villagers, wheel)
from make_textures import icon

for name, top, bottom, glyph in (
        ("storage", (168, 128, 108), (109, 76, 65), storage),
        ("debts", (70, 190, 108), (22, 122, 62), debts),
        ("radio", (140, 98, 220), (81, 45, 168), radio),
        ("health", (255, 255, 255), (236, 236, 242), health),
        ("ender", (84, 104, 114), (44, 56, 62), ender),
        ("rename", (116, 140, 152), (69, 90, 100), rename),
        ("villagers", (232, 248, 236), (196, 232, 208), villagers),
        ("portal", (112, 78, 184), (58, 34, 122), portal),
        ("elytra", (132, 196, 250), (58, 132, 224), elytra),
        ("potions", (244, 238, 252), (220, 206, 242), potions),
        ("taxi", (255, 214, 64), (240, 176, 0), taxi),
        ("courier", (214, 150, 84), (150, 94, 40), courier),
        ("wheel", (255, 255, 255), (230, 232, 236), wheel),
        ("match", (255, 118, 152), (236, 48, 100), match),
        ("dark", (84, 48, 140), (22, 12, 40), dark),
        ("runner", (78, 58, 42), (24, 17, 12), runner),
        ("mods", (70, 190, 108), (22, 122, 62), mods),
        ("sudoku", (60, 130, 230), (24, 80, 190), sudoku),
        ("nonogram", (255, 170, 60), (232, 113, 10), nonogram)):
    icon(name, top, bottom, lambda d, n, glyph=glyph: glyph(d))
