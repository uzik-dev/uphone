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


# Each app: the colour of its round tile and what lies on it.
ART = {
    "phone": (BLUE, phone), "messages": (BLUE, messages), "video": ("#b2dfdb", video), "contacts": ("#4285f4", contacts),
    "settings": ("#cfd8dc", settings), "calculator": ("#174ea6", calculator), "weather": ("#4fa3f7", weather),
    "compass": (INK, compass), "camera": ("#e8eaed", camera), "photos": (WHITE, photos), "maps": ("#e6f4ea", maps),
    "places": ("#00897b", places), "clock": ("#174ea6", clock), "notes": (YELLOW, notes), "music": ("#e8710a", music),
    "ideas": (WHITE, ideas), "status": (WHITE, status), "tube": ("#7b1fa2", tube), "youtube": (WHITE, youtube),
    "craft": ("#8d6e63", craft), "g2048": ("#f9ab00", g2048), "snake": ("#188038", snake), "mines": ("#b0bec5", mines),
    "bird": ("#81d4fa", bird), "bricks": ("#283046", bricks), "blocks": ("#303f9f", blocks), "stack": ("#262b4a", stack),
    "chess": ("#8d6e63", chess), "tictactoe": ("#f1f3f4", tictactoe), "wallet": ("#188038", wallet),
    "feed": ("#d93f7a", feed),
    "market": ("#e8710a", market), "durak": ("#188038", durak), "uno": ("#4527a0", uno),
    "tamagotchi": ("#ec407a", tamagotchi), "remind": ("#f9ab00", remind), "sos": ("#c5221f", sos),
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
