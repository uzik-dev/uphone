"""Draws the icons of the web apps, YouTube and the browser: our own art in the style of the other icons.

Run: python tools/make_browser_icons.py   (needs Pillow)
"""
import math

from make_textures import W, icon

RED = (235, 35, 45, 255)
PINK = (255, 70, 120, 255)
CYAN = (60, 220, 225, 255)


def g_youtube(d, n):
    # A round play button on a red tile.
    d.ellipse((n * .19, n * .19, n * .81, n * .81), fill=W)
    d.polygon([(n * .42, n * .34), (n * .68, n * .50), (n * .42, n * .66)], fill=RED)


def g_browser(d, n):
    # USurf: two waves under a sun.
    d.ellipse((n * .58, n * .18, n * .76, n * .36), fill=(255, 224, 120, 255))
    for base, colour in ((.50, W), (.68, CYAN)):
        top = [(n * (.16 + .68 * i / 60), n * (base - .09 * math.sin(2 * math.pi * 1.5 * i / 60))) for i in range(61)]
        d.line(top, fill=colour, width=int(n * .085), joint="curve")
        for x, y in (top[0], top[-1]):
            d.ellipse((x - n * .042, y - n * .042, x + n * .042, y + n * .042), fill=colour)


def main():
    icon("youtube", (255, 80, 70), (210, 20, 45), g_youtube)
    icon("browser", (70, 120, 240), (20, 60, 150), g_browser)


if __name__ == "__main__":
    main()
