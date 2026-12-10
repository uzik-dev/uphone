"""Draws the icon of the web app, YouTube: our own art in the style of the other icons.

Run: python tools/make_browser_icons.py   (needs Pillow)
"""
from make_textures import W, icon

RED = (235, 35, 45, 255)
PINK = (255, 70, 120, 255)
CYAN = (60, 220, 225, 255)


def g_youtube(d, n):
    # A round play button on a red tile.
    d.ellipse((n * .19, n * .19, n * .81, n * .81), fill=W)
    d.polygon([(n * .42, n * .34), (n * .68, n * .50), (n * .42, n * .66)], fill=RED)


def main():
    icon("youtube", (255, 80, 70), (210, 20, 45), g_youtube)


if __name__ == "__main__":
    main()
