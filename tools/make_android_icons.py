"""Draws the app icons of the Android phones: round, flat colours, our own glyphs in the Material manner.

Run: python tools/make_android_icons.py   (needs Pillow)
"""
import math
import os

from PIL import Image, ImageDraw

from make_textures import ICON, ICONS, g_phone

OUT = os.path.join(ICONS, "android")
N = ICON * 4  # supersampling
WHITE = "#ffffff"
BLUE, RED, YELLOW, GREEN = "#1a73e8", "#ea4335", "#fbbc04", "#34a853"
INK, PALE = "#202124", "#e8f0fe"


def p(v):
    """A 100-unit design into pixels."""
    return v * N / 100


def box(d, x0, y0, x1, y1, fill, r=0):
    d.rounded_rectangle((p(x0), p(y0), p(x1), p(y1)), p(r), fill=fill)


def dot(d, x, y, r, fill):
    d.ellipse((p(x - r), p(y - r), p(x + r), p(y + r)), fill=fill)


def ring(d, x, y, r, w, fill):
    d.ellipse((p(x - r), p(y - r), p(x + r), p(y + r)), outline=fill, width=int(p(w)))


def poly(d, pts, fill):
    d.polygon([(p(x), p(y)) for x, y in pts], fill=fill)


def line(d, pts, w, fill):
    """A stroke with round ends and joints."""
    for a, b in zip(pts, pts[1:]):
        d.line((p(a[0]), p(a[1]), p(b[0]), p(b[1])), fill=fill, width=int(p(w)))
    for x, y in pts:
        dot(d, x, y, w / 2, fill)


def phone(d):
    g_phone(d, N)


def store(d):
    line(d, [(40, 36), (40, 28), (45, 23), (55, 23), (60, 28), (60, 36)], 5, BLUE)
    box(d, 24, 34, 76, 78, BLUE, 10)
    for x, c in ((37, RED), (50, YELLOW), (63, GREEN)):
        dot(d, x, 56, 5.5, c)


def messages(d):
    box(d, 22, 25, 78, 68, WHITE, 10)
    poly(d, [(22, 55), (22, 80), (42, 66)], WHITE)
    for y, x in ((37, 68), (46, 68), (55, 55)):
        line(d, [(33, y), (x, y)], 4.5, BLUE)


def video(d):
    box(d, 22, 33, 62, 67, "#00897b", 8)
    poly(d, [(63, 50), (80, 36), (80, 64)], "#00897b")


def contacts(d):
    dot(d, 50, 37, 13, WHITE)
    d.pieslice((p(25), p(54), p(75), p(98)), 180, 360, fill=WHITE)


def settings(d):
    for i in range(8):
        a = math.radians(i * 45)
        poly(d, [(50 + math.cos(a + da) * r, 50 + math.sin(a + da) * r)
                 for da, r in ((-.2, 22), (-.14, 33), (.14, 33), (.2, 22))], "#455a64")
    dot(d, 50, 50, 25, "#455a64")
    dot(d, 50, 50, 11, "#cfd8dc")


def calculator(d):
    box(d, 27, 20, 73, 80, "#d2e3fc", 9)
    box(d, 33, 27, 67, 40, "#174ea6", 3)
    for row in range(3):
        for col in range(3):
            dot(d, 37 + col * 13, 50 + row * 11, 4.2, BLUE if col == 2 else "#174ea6")


def weather(d):
    dot(d, 39, 37, 17, YELLOW)
    for x, y, r in ((45, 62, 13), (59, 55, 17), (68, 63, 12)):
        dot(d, x, y, r, WHITE)
    box(d, 45, 60, 69, 75, WHITE, 6)


def compass(d):
    ring(d, 50, 50, 31, 5, "#8ab4f8")
    poly(d, [(50, 25), (58, 50), (42, 50)], RED)
    poly(d, [(50, 75), (58, 50), (42, 50)], WHITE)
    dot(d, 50, 50, 4, INK)


def camera(d):
    box(d, 20, 33, 80, 74, "#3c4043", 9)
    box(d, 38, 25, 62, 40, "#3c4043", 5)
    dot(d, 50, 53, 15, WHITE)
    dot(d, 50, 53, 10, BLUE)
    dot(d, 71, 41, 3, YELLOW)


def photos(d):
    # A picture: sun and two hills.
    box(d, 22, 24, 78, 76, BLUE, 9)
    dot(d, 62, 38, 6, YELLOW)
    poly(d, [(25, 70), (43, 45), (62, 70)], WHITE)
    poly(d, [(49, 70), (63, 54), (75, 70)], "#c2d7fb")


def maps(d):
    box(d, -5, 58, 105, 72, "#a8dab5")
    line(d, [(10, 92), (92, 10)], 12, "#fdd663")
    dot(d, 50, 40, 20, RED)
    poly(d, [(32, 49), (68, 49), (50, 80)], RED)
    dot(d, 50, 40, 8, WHITE)


def places(d):
    d.polygon([(p(x), p(y)) for x, y in ((29, 22), (71, 22), (71, 79), (50, 62), (29, 79))], fill=WHITE)
    dot(d, 50, 41, 9, "#00796b")


def clock(d):
    dot(d, 50, 50, 31, "#d2e3fc")
    line(d, [(50, 50), (50, 30)], 6, "#174ea6")
    line(d, [(50, 50), (65, 59)], 6, BLUE)
    dot(d, 50, 50, 5, "#174ea6")


def notes(d):
    box(d, 27, 21, 73, 79, WHITE, 6)
    for y, x in ((36, 64), (47, 64), (58, 64), (69, 50)):
        line(d, [(36, y), (x, y)], 4.5, "#f29900")


def music(d):
    for x, y in ((36, 69), (65, 62)):
        dot(d, x, y, 9.5, WHITE)
    box(d, 40, 30, 45.5, 69, WHITE)
    box(d, 69, 23, 74.5, 62, WHITE)
    poly(d, [(40, 30), (74.5, 22), (74.5, 33), (40, 41)], WHITE)


def ideas(d):
    dot(d, 50, 41, 21, YELLOW)
    box(d, 40, 54, 60, 68, YELLOW, 3)
    for y in (73, 80):
        line(d, [(42, y), (58, y)], 4.5, "#5f6368")


def status(d):
    line(d, [(18, 53), (33, 53), (43, 29), (57, 73), (66, 53), (82, 53)], 6.5, GREEN)


def tube(d):
    box(d, 20, 27, 80, 66, WHITE, 8)
    poly(d, [(43, 36), (43, 57), (63, 46.5)], "#7b1fa2")
    line(d, [(37, 76), (63, 76)], 6, WHITE)


def youtube(d):
    box(d, 19, 29, 81, 71, RED, 13)
    poly(d, [(43, 39), (43, 61), (63, 50)], WHITE)


def craft(d):
    # A crafting grid, the middle cell empty.
    for row in range(3):
        for col in range(3):
            if (row, col) != (1, 1):
                x, y = 27 + col * 16.5, 27 + row * 16.5
                box(d, x, y, x + 13, y + 13, "#4fd1e0" if row == 0 else "#ffe0b2", 3)
    box(d, 43.5, 43.5, 56.5, 56.5, "#5d4037", 3)


def g2048(d):
    for x, y, c in ((26, 26, "#eee4da"), (52, 26, "#f2b179"), (26, 52, "#f67c5f"), (52, 52, WHITE)):
        box(d, x, y, x + 22, y + 22, c, 6)


def snake(d):
    line(d, [(27, 70), (50, 70), (50, 42), (62, 42)], 11, WHITE)
    dot(d, 71, 27, 7.5, RED)


def mines(d):
    for a in range(0, 180, 45):
        c, s = math.cos(math.radians(a)) * 30, math.sin(math.radians(a)) * 30
        line(d, [(50 - c, 50 - s), (50 + c, 50 + s)], 6, INK)
    dot(d, 50, 50, 20, INK)
    dot(d, 43, 43, 5, WHITE)


def bird(d):
    dot(d, 47, 51, 24, YELLOW)
    poly(d, [(63, 50), (82, 57), (62, 65)], "#f4511e")
    dot(d, 56, 42, 9, WHITE)
    dot(d, 59, 42, 4, INK)
    d.pieslice((p(24), p(46), p(50), p(68)), 0, 180, fill=WHITE)


def bricks(d):
    for row, colour in enumerate((RED, YELLOW, GREEN)):
        for col in range(3):
            box(d, 24 + col * 18, 22 + row * 11, 39 + col * 18, 30 + row * 11, colour, 3)
    dot(d, 50, 63, 6, WHITE)
    box(d, 33, 73, 67, 80, WHITE, 3.5)


def blocks(d):
    for x, y, c in ((25, 25, RED), (43, 43, YELLOW), (61, 43, YELLOW), (25, 61, GREEN), (43, 61, GREEN),
                    (61, 61, "#4fc3f7")):
        box(d, x, y, x + 15, y + 15, c, 3)


def stack(d):
    for x, y in ((35, 22), (50, 22), (65, 22), (50, 37)):
        box(d, x - 6.5, y, x + 6.5, y + 13, "#d05ce3", 2.5)
    for x, y, c in ((28, 57, YELLOW), (42, 57, "#4fc3f7"), (56, 57, "#4fc3f7"), (70, 57, "#4fc3f7"),
                    (28, 71, YELLOW), (42, 71, YELLOW), (56, 71, "#4fc3f7")):
        box(d, x - 6.5, y - 4, x + 6.5, y + 9, c, 2.5)


def seabattle(d):
    box(d, 43, 31, 57, 47, WHITE, 2)
    box(d, 34, 45, 66, 57, WHITE, 2)
    poly(d, [(19, 55), (81, 55), (69, 71), (31, 71)], WHITE)
    for x in (31, 50, 69):
        d.arc((p(x - 10), p(66), p(x + 10), p(82)), 20, 160, fill="#81d4fa", width=int(p(4)))


def sling(d):
    line(d, [(36, 80), (36, 56), (25, 36)], 8, "#6d4c41")
    line(d, [(36, 56), (47, 36)], 8, "#6d4c41")
    dot(d, 66, 43, 15, "#fb8c00")
    poly(d, [(52, 38), (54, 21), (66, 29)], "#fb8c00")
    poly(d, [(66, 29), (78, 21), (80, 38)], "#fb8c00")
    for x in (61, 71):
        dot(d, x, 42, 3.2, INK)


def chess(d):
    poly(d, [(34, 70), (37, 54), (48, 46), (34, 51), (29, 45), (43, 28), (48, 20), (53, 28), (66, 35), (70, 52),
             (65, 70)], WHITE)
    box(d, 29, 70, 71, 78, WHITE, 3)
    dot(d, 48, 36, 3, "#5d4037")


def tictactoe(d):
    for v in (40, 60):
        line(d, [(v, 23), (v, 77)], 3.5, "#5f6368")
        line(d, [(23, v), (77, v)], 3.5, "#5f6368")
    for x, y in ((30, 30), (50, 50), (70, 70)):
        line(d, [(x - 5, y - 5), (x + 5, y + 5)], 4.5, RED)
        line(d, [(x - 5, y + 5), (x + 5, y - 5)], 4.5, RED)
    for x, y in ((70, 30), (30, 70)):
        ring(d, x, y, 7.5, 4, BLUE)


def wallet(d):
    box(d, 27, 25, 70, 42, "#fdd663", 4)
    box(d, 21, 33, 79, 75, WHITE, 9)
    box(d, 58, 46, 79, 62, "#ceead6", 5)
    dot(d, 66, 54, 3.5, "#0d652d")


def feed(d):
    box(d, 23, 22, 77, 62, WHITE, 9)
    poly(d, [(28, 57), (43, 39), (59, 57)], "#a142f4")
    poly(d, [(48, 57), (62, 44), (72, 57)], "#c58af9")
    dot(d, 64, 33, 5, YELLOW)
    dot(d, 44, 73, 6.5, WHITE)
    dot(d, 56, 73, 6.5, WHITE)
    poly(d, [(38, 76), (62, 76), (50, 87)], WHITE)


def market(d):
    for i in range(4):
        x = 22 + i * 14
        c = RED if i % 2 == 0 else WHITE
        box(d, x, 25, x + 14, 40, c, 1)
        dot(d, x + 7, 40, 7, c)
    for x in (26, 70):
        box(d, x, 42, x + 4, 70, WHITE)
    box(d, 22, 66, 78, 79, WHITE, 3)
    dot(d, 50, 55, 9, YELLOW)


def durak(d):
    box(d, 25, 25, 53, 68, "#cfd8dc", 5)
    box(d, 43, 31, 75, 77, WHITE, 5)
    poly(d, [(59, 41), (49, 55), (69, 55)], INK)
    for x in (54, 64):
        dot(d, x, 55, 5.4, INK)
    poly(d, [(59, 55), (54, 68), (64, 68)], INK)


def uno(d):
    for x, y, c in ((21, 27, GREEN), (36, 24, YELLOW), (51, 27, BLUE)):
        box(d, x, y, x + 24, y + 38, c, 5)
    box(d, 34, 39, 66, 82, WHITE, 6)
    box(d, 38, 43, 62, 78, RED, 4)
    dot(d, 50, 60, 8, WHITE)


def tamagotchi(d):
    dot(d, 50, 57, 25, WHITE)
    d.ellipse((p(50), p(18), p(70), p(33)), fill=GREEN)
    box(d, 48.5, 25, 51.5, 36, GREEN)
    for x in (41, 59):
        dot(d, x, 53, 3.5, INK)
    d.arc((p(42), p(56), p(58), p(69)), 20, 160, fill=INK, width=int(p(3)))


def remind(d):
    poly(d, [(29, 49), (71, 49), (50, 84)], WHITE)
    dot(d, 50, 40, 24, WHITE)
    d.pieslice((p(37), p(27), p(63), p(57)), 180, 360, fill="#e8710a")
    box(d, 37, 41, 63, 47, "#e8710a")
    box(d, 33, 45, 67, 50, "#e8710a", 2)
    dot(d, 50, 53, 3.5, "#e8710a")


def sos(d):
    ring(d, 50, 50, 32, 4, WHITE)
    ring(d, 50, 50, 23, 4, WHITE)
    dot(d, 50, 50, 15, WHITE)
    box(d, 47.5, 40, 52.5, 53, RED, 2)
    dot(d, 50, 58.5, 3, RED)


def todo(d):
    for k, y in enumerate((32, 50, 68)):
        box(d, 24, y - 6, 36, y + 6, GREEN if k < 2 else "#dadce0", 3)
        if k < 2:
            line(d, [(27, y), (29.5, y + 2.5), (33.5, y - 3)], 2.5, WHITE)
        line(d, [(45, y), (74, y)], 4.5, BLUE)


def dice(d):
    box(d, 20, 32, 60, 72, WHITE, 9)
    for x, y in ((30, 42), (40, 52), (50, 62)):
        dot(d, x, y, 4, "#6a1b9a")
    dot(d, 68, 36, 15, YELLOW)
    ring(d, 68, 36, 9, 2.5, "#e8710a")


def browser(d):
    # Goozle: a globe under a magnifying glass.
    ring(d, 44, 44, 23, 6, "#6750a4")
    d.ellipse((p(34), p(23), p(54), p(65)), outline="#00668a", width=int(p(4)))
    line(d, [(24, 44), (64, 44)], 4, "#00668a")
    line(d, [(62, 62), (76, 76)], 10, "#9c4234")


def storage(d):
    # A chest: lid, box and a lock.
    box(d, 22, 30, 78, 46, "#ffcc80", 7)
    box(d, 24, 48, 76, 74, "#ffb74d", 4)
    box(d, 22, 45, 78, 49, "#5d4037")
    box(d, 44, 42, 56, 58, WHITE, 3)
    dot(d, 50, 50, 2.5, "#5d4037")


def debts(d):
    # Two coins passing each other.
    dot(d, 39, 40, 18, YELLOW)
    ring(d, 39, 40, 11, 3, "#e8710a")
    dot(d, 61, 62, 18, WHITE)
    ring(d, 61, 62, 11, 3, "#9aa0a6")
    line(d, [(62, 27), (74, 27), (74, 39)], 4.5, WHITE)
    line(d, [(38, 75), (26, 75), (26, 63)], 4.5, WHITE)


def mods(d):
    # A block with an arrow going down into it: things are fetched into the game.
    line(d, [(50, 20), (50, 52)], 6, WHITE)
    line(d, [(36, 40), (50, 54), (64, 40)], 6, WHITE)
    d.polygon([(p(22), p(60)), (p(78), p(60)), (p(78), p(82)), (p(22), p(82))], fill=WHITE)
    line(d, [(22, 60), (78, 60)], 3, WHITE)


def sudoku(d):
    # A grid of nine with a heavier line between thirds and a few digits.
    for i in range(4):
        w = 3 if i in (0, 3) else 1.5
        line(d, [(20 + i * 20, 20), (20 + i * 20, 80)], w, WHITE)
        line(d, [(20, 20 + i * 20), (80, 20 + i * 20)], w, WHITE)
    for x, y in ((30, 30), (70, 50), (50, 70)):
        dot(d, x, y, 4, WHITE)


def nonogram(d):
    # A grid with a few cells filled in and numbers' ticks along two edges.
    for i in range(5):
        line(d, [(30 + i * 12, 30), (30 + i * 12, 78)], 1.5, WHITE)
        line(d, [(30, 30 + i * 12), (78, 30 + i * 12)], 1.5, WHITE)
    for cx, cy in ((36, 36), (48, 36), (60, 48), (48, 60), (72, 72)):
        d.rectangle((p(cx - 5), p(cy - 5), p(cx + 5), p(cy + 5)), fill=WHITE)
    for i in range(4):
        dot(d, 36 + i * 12, 22, 2, WHITE)
        dot(d, 22, 36 + i * 12, 2, WHITE)


def radio(d):
    # A mast that sends out waves.
    line(d, [(50, 46), (37, 80)], 5, WHITE)
    line(d, [(50, 46), (63, 80)], 5, WHITE)
    line(d, [(43, 66), (57, 66)], 4, WHITE)
    dot(d, 50, 41, 7, WHITE)
    for r in (17, 28):
        for a, b in ((-40, 40), (140, 220)):
            d.arc((p(50 - r), p(41 - r), p(50 + r), p(41 + r)), a, b, fill=WHITE, width=int(p(5)))


def health(d):
    # A heart with a pulse across it.
    dot(d, 38, 41, 15, RED)
    dot(d, 62, 41, 15, RED)
    poly(d, [(25, 49), (75, 49), (50, 79)], RED)
    line(d, [(21, 52), (38, 52), (45, 40), (54, 64), (60, 52), (79, 52)], 4.5, WHITE)


def ender(d):
    # A dark chest with a green eye for a lock.
    box(d, 22, 28, 78, 46, "#1f4d4a", 7)
    box(d, 24, 48, 76, 74, "#163b39", 4)
    box(d, 22, 45, 78, 49, "#0b1f1e")
    dot(d, 50, 48, 9, "#5fe0a8")
    box(d, 48, 42, 52, 54, "#0b1f1e", 2)


def rename(d):
    # An anvil with a name tag over it.
    poly(d, [(20, 52), (80, 52), (80, 60), (64, 62), (58, 70), (68, 72), (68, 80), (32, 80), (32, 72), (42, 70), (38, 62),
             (26, 60)], WHITE)
    poly(d, [(32, 30), (42, 20), (72, 20), (72, 40), (42, 40)], YELLOW)
    dot(d, 42, 30, 3, "#455a64")
    line(d, [(50, 27), (65, 27)], 4, "#455a64")
    line(d, [(50, 34), (60, 34)], 4, "#455a64")


def villagers(d):
    # An emerald, the thing they trade in.
    poly(d, [(50, 18), (72, 33), (72, 67), (50, 82), (28, 67), (28, 33)], "#2fbf71")
    poly(d, [(50, 28), (63, 38), (63, 62), (50, 72), (37, 62), (37, 38)], "#7ee2a8")
    poly(d, [(50, 28), (37, 38), (37, 50), (50, 40)], WHITE)


def portal(d):
    # A dark frame with the purple of the other side in it.
    box(d, 27, 18, 73, 82, "#1b1230", 4)
    box(d, 37, 28, 63, 72, "#9c4dff", 2)
    line(d, [(43, 40), (52, 36), (57, 42)], 4, "#d7b8ff")
    line(d, [(42, 60), (48, 66), (57, 60)], 4, "#d7b8ff")


def elytra(d):
    # Two spread wings.
    poly(d, [(47, 26), (20, 34), (16, 56), (30, 80), (40, 58), (47, 52)], WHITE)
    poly(d, [(53, 26), (80, 34), (84, 56), (70, 80), (60, 58), (53, 52)], "#dfe7ee")
    dot(d, 50, 30, 6, "#f4511e")


def potions(d):
    # A round flask, half full.
    box(d, 43, 20, 57, 45, WHITE, 3)
    box(d, 39, 18, 61, 25, "#8d6e63", 2)
    dot(d, 50, 60, 22, WHITE)
    d.pieslice((p(33), p(43), p(67), p(77)), 0, 180, fill="#e83e8c")
    dot(d, 42, 66, 3.5, "#ffd1e6")
    dot(d, 55, 70, 2.5, "#ffd1e6")


def taxi(d):
    # A car from the side, the sign on its roof.
    box(d, 43, 25, 57, 34, WHITE, 2)
    poly(d, [(30, 50), (37, 34), (63, 34), (70, 50)], INK)
    box(d, 18, 48, 82, 68, INK, 7)
    poly(d, [(39, 39), (48, 39), (48, 48), (35, 48)], "#c2d7fb")
    poly(d, [(52, 39), (61, 39), (65, 48), (52, 48)], "#c2d7fb")
    for x in (32, 68):
        dot(d, x, 68, 9, INK)
        dot(d, x, 68, 4, WHITE)


def courier(d):
    """A parcel with a ribbon and a label, and an arrow over it: something carried to a friend."""
    box(d, 22, 40, 78, 78, WHITE, 5)
    box(d, 22, 40, 78, 52, "#e8d3b0", 5)
    box(d, 45, 40, 55, 78, "#b8864b")
    box(d, 60, 62, 72, 70, "#f4b183", 1.5)
    line(d, [(26, 28), (62, 28)], 5, WHITE)
    poly(d, [(60, 17), (77, 28), (60, 39)], WHITE)


def dark(d):
    """A domino mask: the darknet's."""
    d.rounded_rectangle((N * .19, N * .36, N * .81, N * .66), N * .15, fill=WHITE)
    for x in (.35, .65):
        d.ellipse((N * (x - .08), N * .45, N * (x + .08), N * .57), fill=(48, 24, 84, 255))
    d.polygon([(N * .44, N * .66), (N * .56, N * .66), (N * .50, N * .57)], fill=(48, 24, 84, 255))


def runner(d):
    """Three rails running into the distance with an emerald over them: Mine Rush."""
    for x, far in ((.18, .42), (.50, .50), (.82, .58)):
        d.line((N * x, N * .86, N * far, N * .46), fill=(200, 204, 212, 255), width=int(N * .045))
    for y, half in ((.80, .34), (.68, .24), (.58, .16)):
        d.line((N * (.5 - half), N * y, N * (.5 + half), N * y), fill=(120, 82, 46, 255), width=int(N * .04))
    d.polygon([(N * .50, N * .13), (N * .66, N * .25), (N * .50, N * .45), (N * .34, N * .25)], fill=(46, 214, 120, 255))
    d.polygon([(N * .50, N * .13), (N * .57, N * .25), (N * .50, N * .45), (N * .43, N * .25)], fill=(150, 245, 190, 255))


def wheel(d):
    for i, c in enumerate((RED, YELLOW, GREEN, BLUE, "#a142f4", "#fb8c00")):
        d.pieslice((p(20), p(24), p(80), p(84)), i * 60, i * 60 + 60, fill=c)
    dot(d, 50, 54, 7, WHITE)
    poly(d, [(42, 14), (58, 14), (50, 32)], INK)


def match(d):
    for x in (37, 63):
        dot(d, x, 41, 16, WHITE)
    poly(d, [(23, 49), (77, 49), (50, 81)], WHITE)


# Each app: the colour of its round tile and what lies on it.
def solitaire(d):
    box(d, 24, 22, 52, 62, "#cfd8dc", 5)
    box(d, 40, 34, 74, 80, WHITE, 5)
    poly(d, [(57, 43), (47, 57), (67, 57)], INK)
    for x in (52, 62):
        dot(d, x, 57, 5.4, INK)
    poly(d, [(57, 57), (52, 70), (62, 70)], INK)


def nim(d):
    for y, count in ((30, 1), (50, 2), (70, 3)):
        for i in range(count):
            dot(d, 50 + (i - (count - 1) / 2) * 21, y, 9, WHITE)


def bracket(d):
    for y in (24, 40, 60, 76):
        line(d, [(22, y), (38, y)], 5, WHITE)
    for a, b in ((24, 40), (60, 76)):
        line(d, [(38, a), (38, b)], 5, WHITE)
        line(d, [(38, (a + b) / 2), (56, (a + b) / 2)], 5, WHITE)
    line(d, [(56, 32), (56, 68)], 5, WHITE)
    line(d, [(56, 50), (66, 50)], 5, WHITE)
    dot(d, 73, 50, 8, YELLOW)


def guide(d):
    box(d, 20, 27, 47, 74, WHITE, 4)
    box(d, 53, 27, 80, 74, WHITE, 4)
    for y in (38, 50, 62):
        line(d, [(27, y), (40, y)], 3.5, "#5d4037")
        line(d, [(60, y), (73, y)], 3.5, "#5d4037")


ART = {
    "guide": ("#a1562f", guide),
    "solitaire": ("#00695c", solitaire), "nim": ("#8d6e63", nim), "bracket": ("#3949ab", bracket),
    "store": (WHITE, store), "phone": (BLUE, phone), "messages": (BLUE, messages), "video": ("#b2dfdb", video), "contacts": ("#4285f4", contacts),
    "settings": ("#cfd8dc", settings), "calculator": ("#174ea6", calculator), "weather": ("#4fa3f7", weather),
    "compass": (INK, compass), "camera": ("#e8eaed", camera), "photos": (WHITE, photos), "maps": ("#e6f4ea", maps),
    "places": ("#00897b", places), "clock": ("#174ea6", clock), "notes": (YELLOW, notes), "music": ("#e8710a", music),
    "ideas": (WHITE, ideas), "status": (WHITE, status), "tube": ("#7b1fa2", tube), "youtube": (WHITE, youtube), "browser": ("#ece6f6", browser),
    "craft": ("#8d6e63", craft), "g2048": ("#f9ab00", g2048), "snake": ("#188038", snake), "mines": ("#b0bec5", mines),
    "bird": ("#81d4fa", bird), "bricks": ("#283046", bricks), "blocks": ("#303f9f", blocks), "stack": ("#262b4a", stack),
    "chess": ("#8d6e63", chess), "tictactoe": ("#f1f3f4", tictactoe), "wallet": ("#188038", wallet),
    "feed": ("#d93f7a", feed),
    "market": ("#e8710a", market), "durak": ("#188038", durak), "uno": ("#4527a0", uno),
    "tamagotchi": ("#ec407a", tamagotchi), "remind": ("#f9ab00", remind), "sos": ("#c5221f", sos),
    "storage": ("#8d6e63", storage), "debts": ("#188038", debts), "radio": ("#5e35b1", radio), "mods": ("#188038", mods), "sudoku": ("#1a73e8", sudoku), "nonogram": ("#e8710a", nonogram), "health": (WHITE, health),
    "ender": ("#37474f", ender), "rename": ("#546e7a", rename),
    "villagers": ("#e6f4ea", villagers), "portal": ("#4527a0", portal), "elytra": ("#4fa3f7", elytra),
    "courier": ("#a1662f", courier), "potions": ("#ece6f6", potions), "taxi": (YELLOW, taxi), "wheel": ("#f1f3f4", wheel), "match": ("#ff4f7b", match),
    "dark": ("#301854", dark), "runner": ("#2b2018", runner),
    "list": (WHITE, todo), "dice": ("#7b1fa2", dice), "seabattle": ("#0b57a4", seabattle), "sling": ("#b3e5fc", sling),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, (tile, glyph) in ART.items():
        img = Image.new("RGBA", (N, N), tile)
        glyph(ImageDraw.Draw(img))
        mask = Image.new("L", (N, N), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, N - 1, N - 1), fill=255)
        img.putalpha(mask)
        img.resize((ICON, ICON), Image.LANCZOS).save(os.path.join(OUT, name + ".png"))
    missing = [f for f in os.listdir(ICONS) if f.endswith(".png") and f[:-4] not in ART]
    print(len(ART), "icons; missing:", missing)


if __name__ == "__main__":
    main()
