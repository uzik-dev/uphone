"""Draws the icons of the small games: our own art in the style of the other icons.

Run: python tools/make_game_icons.py   (needs Pillow)
"""
from make_textures import W, icon

DARK = (40, 44, 56, 255)
RED = (255, 69, 58, 255)
GOLD = (255, 210, 63, 255)


def box(d, n, x0, y0, x1, y1, fill, r=.04):
    d.rounded_rectangle((n * x0, n * y0, n * x1, n * y1), n * r, fill=fill)


def dot(d, n, x, y, r, fill):
    d.ellipse((n * (x - r), n * (y - r), n * (x + r), n * (y + r)), fill=fill)


def g_merge(d, n):
    # Four tiles of the board, the fourth one lit.
    for x, y, c in ((.18, .18, (238, 228, 218, 255)), (.52, .18, (242, 177, 121, 255)),
                    (.18, .52, (246, 124, 95, 255)), (.52, .52, W)):
        box(d, n, x, y, x + .30, y + .30, c, .06)


def g_snake(d, n):
    for x, y in ((.20, .68), (.34, .68), (.48, .68), (.48, .54), (.48, .40), (.62, .40)):
        box(d, n, x, y, x + .14, y + .14, W)
    dot(d, n, .72, .24, .08, RED)


def g_mines(d, n):
    for a, b, c, e in ((.47, .14, .53, .86), (.14, .47, .86, .53)):
        box(d, n, a, b, c, e, DARK, .02)
    d.line((n * .26, n * .26, n * .74, n * .74), fill=DARK, width=int(n * .05))
    d.line((n * .74, n * .26, n * .26, n * .74), fill=DARK, width=int(n * .05))
    dot(d, n, .5, .5, .24, DARK)
    dot(d, n, .42, .42, .06, W)


def g_bird(d, n):
    # The game's bird in its pixels.
    rows = ("...ooooooo...", ".ooyyyyoowwo.", "oyyyyyyowwwwo", "oyllllyowwwko", "ollllllyowwwo", "oyyyyyyyooooo",
            "odyyyyyorrrro", ".oddddorooooo", "..oooooorrro.", "........ooo..")
    ink = {"o": (83, 56, 70, 255), "y": (255, 138, 91, 255), "d": (224, 96, 60, 255), "l": (255, 241, 201, 255),
           "w": W, "k": DARK, "r": (255, 201, 60, 255)}
    cell = .058
    for r, row in enumerate(rows):
        for c, ch in enumerate(row):
            if ch in ink:
                x, y = .12 + c * cell, .21 + r * cell
                d.rectangle((n * x, n * y, n * (x + cell), n * (y + cell)), fill=ink[ch])


def g_battle(d, n):
    # A ship on the waves under the crosshair.
    d.polygon([(n * .16, n * .56), (n * .84, n * .56), (n * .72, n * .72), (n * .28, n * .72)], fill=W)
    box(d, n, .36, .42, .62, .56, W, .02)
    box(d, n, .46, .28, .52, .44, W, .01)
    for i in range(4):
        d.arc((n * (.14 + i * .18), n * .70, n * (.32 + i * .18), n * .86), 20, 160, fill=W, width=int(n * .035))
    d.ellipse((n * .62, n * .14, n * .86, n * .38), outline=RED, width=int(n * .035))
    box(d, n, .725, .10, .755, .42, RED, .005)
    box(d, n, .58, .245, .90, .275, RED, .005)


def g_sling(d, n):
    wood = (107, 68, 35, 255)
    for a, b in (((.34, .86), (.34, .60)), ((.34, .62), (.20, .38)), ((.34, .62), (.48, .38))):
        d.line((n * a[0], n * a[1], n * b[0], n * b[1]), fill=wood, width=int(n * .09))
    cat = (245, 154, 50, 255)
    for ex in (.58, .76):
        d.polygon([(n * ex, n * .30), (n * (ex + .05), n * .16), (n * (ex + .12), n * .30)], fill=cat)
    dot(d, n, .72, .40, .17, cat)
    for ex in (.66, .78):
        dot(d, n, ex, .37, .045, W)
        dot(d, n, ex + .008, .375, .022, DARK)
    dot(d, n, .72, .45, .025, (232, 113, 141, 255))


def g_bricks(d, n):
    for row, c in enumerate((RED, (255, 159, 10, 255), (48, 209, 88, 255))):
        for col in range(3):
            x, y = .17 + col * .23, .18 + row * .13
            box(d, n, x, y, x + .20, y + .10, c, .025)
    dot(d, n, .58, .64, .06, W)
    box(d, n, .30, .76, .70, .84, W)


def g_stack(d, n):
    colors = ((255, 214, 10, 255), (100, 210, 255, 255), (191, 90, 242, 255), (255, 69, 58, 255))
    cells = (((0, 2), (0, 3), (1, 3), (2, 3)), ((1, 2), (2, 2), (3, 2), (3, 3)),
             ((1, 0), (2, 0), (3, 0), (2, 1)))
    for k, shape in enumerate(cells):
        for x, y in shape:
            box(d, n, .18 + x * .16, .18 + y * .16, .33 + x * .16, .33 + y * .16, colors[k], .03)


def main():
    icon("g2048", (250, 200, 60), (232, 140, 30), g_merge)
    icon("snake", (80, 200, 100), (20, 120, 70), g_snake)
    icon("mines", (190, 198, 214), (120, 130, 150), g_mines)
    icon("bird", (110, 200, 245), (40, 130, 210), g_bird)
    icon("bricks", (60, 60, 96), (20, 20, 40), g_bricks)
    icon("stack", (70, 80, 120), (28, 32, 56), g_stack)
    icon("seabattle", (50, 130, 210), (14, 50, 110), g_battle)
    icon("sling", (170, 224, 250), (90, 180, 230), g_sling)


if __name__ == "__main__":
    main()
