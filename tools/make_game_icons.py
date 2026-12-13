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


def g_chess(d, n):
    # A knight's head and its base, on a board's corner.
    d.polygon([(n * x, n * y) for x, y in ((.33, .74), (.36, .55), (.49, .45), (.33, .50), (.27, .43), (.42, .24),
                                            (.48, .15), (.53, .24), (.68, .32), (.72, .52), (.66, .74))], fill=W)
    box(d, n, .27, .74, .73, .83, W, .03)
    dot(d, n, .47, .33, .035, DARK)


def g_tictactoe(d, n):
    for v in (.39, .61):
        box(d, n, v - .015, .18, v + .015, .82, DARK, .015)
        box(d, n, .18, v - .015, .82, v + .015, DARK, .015)
    for x, y in ((.27, .27), (.50, .50), (.73, .73)):
        for dx in (-1, 1):
            d.line((n * (x - .065), n * (y - .065 * dx), n * (x + .065), n * (y + .065 * dx)), fill=RED, width=int(n * .04))
    for x, y in ((.73, .27), (.27, .73)):
        d.ellipse((n * (x - .07), n * (y - .07), n * (x + .07), n * (y + .07)), outline=(10, 132, 255, 255), width=int(n * .035))


def g_wallet(d, n):
    box(d, n, .24, .24, .72, .40, GOLD, .04)
    box(d, n, .18, .31, .82, .76, W, .08)
    box(d, n, .58, .45, .82, .62, (230, 230, 236, 255), .04)
    dot(d, n, .66, .535, .035, DARK)


def g_feed(d, n):
    box(d, n, .20, .18, .80, .64, W, .08)
    d.polygon([(n * .25, n * .58), (n * .42, n * .38), (n * .60, n * .58)], fill=(94, 92, 230, 255))
    d.polygon([(n * .48, n * .58), (n * .63, n * .44), (n * .75, n * .58)], fill=(130, 128, 245, 255))
    dot(d, n, .66, .30, .055, GOLD)
    # a heart under the picture
    dot(d, n, .435, .745, .07, W)
    dot(d, n, .565, .745, .07, W)
    d.polygon([(n * .372, n * .775), (n * .628, n * .775), (n * .50, n * .90)], fill=W)


def g_market(d, n):
    # A stall: striped awning over a counter with a coin.
    for i in range(4):
        x = .18 + i * .16
        c = RED if i % 2 == 0 else W
        box(d, n, x, .22, x + .16, .38, c, .01)
        dot(d, n, x + .08, .38, .08, c)
    for x in (.22, .74):
        box(d, n, x, .40, x + .04, .72, W, .01)
    box(d, n, .18, .68, .82, .82, W, .03)
    dot(d, n, .50, .56, .10, GOLD)


def card(img_d, n, x, y, fill, w=.30, h=.46):
    box(img_d, n, x, y, x + w, y + h, fill, .05)


def spade(d, n, x, y, r, fill):
    d.polygon([(n * x, n * (y - 1.6 * r)), (n * (x - 1.5 * r), n * y), (n * (x + 1.5 * r), n * y)], fill=fill)
    for s in (-1, 1):
        dot(d, n, x + s * .75 * r, y, .78 * r, fill)
    d.polygon([(n * x, n * y), (n * (x - .7 * r), n * (y + 1.7 * r)), (n * (x + .7 * r), n * (y + 1.7 * r))], fill=fill)


def g_durak(d, n):
    card(d, n, .20, .22, (225, 228, 236, 255))
    card(d, n, .44, .30, W, .34, .50)
    spade(d, n, .61, .54, .065, DARK)
    dot(d, n, .30, .32, .035, RED)


def g_uno(d, n):
    for x, y, c in ((.16, .24, (48, 209, 88, 255)), (.31, .21, (255, 214, 10, 255)), (.46, .24, (10, 132, 255, 255))):
        card(d, n, x, y, c, .26, .42)
    card(d, n, .34, .38, W, .34, .46)
    box(d, n, .38, .42, .64, .80, RED, .05)
    dot(d, n, .51, .61, .09, W)


def g_tama(d, n):
    # A round creature with a leaf on its head.
    dot(d, n, .50, .58, .27, W)
    d.ellipse((n * .50, n * .16, n * .72, n * .32), fill=(48, 209, 88, 255))
    box(d, n, .485, .24, .515, .36, (48, 209, 88, 255), .01)
    for x in (.40, .60):
        dot(d, n, x, .54, .035, DARK)
    d.arc((n * .42, n * .56, n * .58, n * .70), 20, 160, fill=DARK, width=int(n * .03))
    for x in (.33, .67):
        dot(d, n, x, .64, .04, (255, 140, 170, 255))


def g_remind(d, n):
    # A map pin with a bell in it.
    d.polygon([(n * .27, n * .50), (n * .73, n * .50), (n * .50, n * .86)], fill=W)
    dot(d, n, .50, .40, .26, W)
    d.pieslice((n * .36, n * .26, n * .64, n * .58), 180, 360, fill=(255, 159, 10, 255))
    box(d, n, .36, .41, .64, .48, (255, 159, 10, 255), .01)
    box(d, n, .32, .46, .68, .50, (255, 159, 10, 255), .02)
    dot(d, n, .50, .53, .035, (255, 159, 10, 255))


def g_sos(d, n):
    for r, w in ((.34, .035), (.25, .035)):
        d.ellipse((n * (.5 - r), n * (.5 - r), n * (.5 + r), n * (.5 + r)), outline=W, width=int(n * w))
    dot(d, n, .50, .50, .16, W)
    box(d, n, .478, .40, .522, .53, RED, .015)
    dot(d, n, .50, .585, .027, RED)


def g_list(d, n):
    box(d, n, .20, .16, .80, .84, W, .08)
    for k, y in enumerate((.30, .50, .70)):
        box(d, n, .28, y - .06, .40, y + .06, (48, 209, 88, 255) if k < 2 else (214, 216, 224, 255), .03)
        if k < 2:
            d.line((n * .30, n * y, n * .33, n * (y + .03), n * .38, n * (y - .035)), fill=W, width=int(n * .025))
        box(d, n, .46, y - .022, .72, y + .022, DARK, .02)


def g_dice(d, n):
    box(d, n, .17, .30, .60, .73, W, .09)
    for x, y in ((.27, .40), (.385, .515), (.50, .63)):
        dot(d, n, x, y, .042, DARK)
    dot(d, n, .69, .34, .16, GOLD)
    d.ellipse((n * .59, n * .24, n * .79, n * .44), outline=(214, 160, 30, 255), width=int(n * .025))


def g_solitaire(d, n):
    for i, x in enumerate((.20, .32, .44)):
        box(d, n, x, .20 + i * .09, x + .34, .66 + i * .09, (248, 246, 240, 255) if i == 2 else (205, 210, 220, 255), .05)
    spade(d, n, .61, .60, .07, DARK)


def g_nim(d, n):
    for y, count in ((.30, 1), (.50, 2), (.70, 3)):
        for i in range(count):
            x = .50 + (i - (count - 1) / 2) * .22
            dot(d, n, x, y, .09, (236, 226, 210, 255))
            dot(d, n, x - .025, y - .025, .025, (255, 255, 255, 255))


def g_bracket(d, n):
    white = (255, 255, 255, 255)
    for y in (.22, .40, .60, .78):
        box(d, n, .18, y - .03, .38, y + .03, white, .02)
    for a, b in ((.22, .40), (.60, .78)):
        box(d, n, .36, a - .03, .40, b + .03, white, .01)
        box(d, n, .38, (a + b) / 2 - .03, .58, (a + b) / 2 + .03, white, .02)
    box(d, n, .56, .28, .60, .72, white, .01)
    box(d, n, .58, .47, .68, .53, white, .02)
    dot(d, n, .76, .50, .09, GOLD)


def g_guide(d, n):
    paper = (248, 244, 232, 255)
    box(d, n, .18, .24, .48, .76, paper, .04)
    box(d, n, .52, .24, .82, .76, paper, .04)
    for y in (.36, .48, .60):
        box(d, n, .24, y - .02, .42, y + .02, DARK, .01)
        box(d, n, .58, y - .02, .76, y + .02, DARK, .01)


def main():
    icon("market", (255, 170, 60), (220, 100, 30), g_market)
    icon("solitaire", (40, 140, 110), (14, 70, 62), g_solitaire)
    icon("nim", (190, 140, 100), (110, 70, 48), g_nim)
    icon("bracket", (90, 120, 220), (40, 50, 130), g_bracket)
    icon("guide", (200, 120, 70), (110, 56, 30), g_guide)
    icon("durak", (40, 150, 90), (14, 80, 52), g_durak)
    icon("uno", (90, 70, 190), (44, 32, 110), g_uno)
    icon("tamagotchi", (255, 190, 215), (230, 110, 160), g_tama)
    icon("remind", (255, 190, 70), (240, 120, 20), g_remind)
    icon("sos", (255, 90, 80), (190, 20, 30), g_sos)
    icon("list", (110, 200, 250), (40, 120, 220), g_list)
    icon("dice", (170, 110, 230), (100, 60, 180), g_dice)
    icon("chess", (150, 112, 80), (92, 64, 44), g_chess)
    icon("tictactoe", (245, 245, 248), (220, 222, 230), g_tictactoe)
    icon("wallet", (46, 190, 150), (14, 120, 100), g_wallet)
    icon("feed", (255, 120, 140), (140, 90, 230), g_feed)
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
