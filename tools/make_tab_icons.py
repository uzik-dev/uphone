"""Draws the little phones beside the names in the player list (a GUI sprite each, 16x16, shown at 8x8 in the text).

phone_same: the player has UPhone, the same version; phone_old: an older version; phone_new: a newer one;
phone_wait: the version is not known yet.
Run: python tools/make_tab_icons.py   (needs Pillow)
"""
import os

from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "uphone",
                   "textures", "gui", "sprites", "tab")
EDGE = (24, 26, 32, 255)


def rect(img, x0, y0, x1, y1, color):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            img.putpixel((x, y), color)


def phone(body, screen, badge=None, arrow=None):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    rect(img, 3, 0, 10, 15, EDGE)  # body, round corners
    for x, y in ((3, 0), (10, 0), (3, 15), (10, 15)):
        img.putpixel((x, y), (0, 0, 0, 0))
    rect(img, 4, 1, 9, 14, body)
    rect(img, 5, 3, 8, 11, screen)
    rect(img, 6, 13, 7, 13, EDGE)  # the home button
    if badge:
        rect(img, 9, 8, 15, 15, EDGE)  # a badge on the corner with an arrow in it
        for x, y in ((9, 8), (15, 8), (9, 15), (15, 15)):
            img.putpixel((x, y), (0, 0, 0, 0))
        rect(img, 10, 9, 14, 14, badge)
        white = (255, 255, 255, 255)
        cells = ((12, 10), (11, 11), (13, 11), (12, 11), (12, 12), (12, 13)) if arrow == "up" \
            else ((12, 10), (12, 11), (12, 12), (11, 12), (13, 12), (12, 13))
        for x, y in cells:
            img.putpixel((x, y), white)
    return img


def main():
    os.makedirs(OUT, exist_ok=True)
    phone((233, 237, 242, 255), (47, 128, 237, 255)).save(os.path.join(OUT, "phone_same.png"))
    phone((255, 176, 70, 255), (90, 58, 18, 255), (226, 64, 52, 255), "down").save(os.path.join(OUT, "phone_old.png"))
    phone((120, 235, 190, 255), (18, 90, 70, 255), (52, 160, 90, 255), "up").save(os.path.join(OUT, "phone_new.png"))
    phone((150, 154, 162, 255), (70, 74, 82, 255)).save(os.path.join(OUT, "phone_wait.png"))


if __name__ == "__main__":
    main()
