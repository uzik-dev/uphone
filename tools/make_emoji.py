"""Draws the phone's own emoji sheet and its font file: our own art.

Run: python tools/make_emoji.py   (needs Pillow). The order here is the order in ui/Emoji.ALL.
"""
from PIL import Image, ImageDraw
import json, math, os, sys

S, N = 8, 18  # supersample, cell size
OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "uphone")

Y, YD, K, W, R, B = (255, 204, 40, 255), (214, 150, 0, 255), (60, 36, 8, 255), (255, 255, 255, 255), (232, 48, 56, 255), (74, 170, 255, 255)

def canvas():
    im = Image.new("RGBA", (N * S, N * S), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)

def p(*v):  # cell units (0..18) to pixels
    return [x * S for x in v]

def face(color=Y, edge=YD):
    im, d = canvas()
    d.ellipse(p(0.5, 0.5, 17.5, 17.5), fill=color, outline=edge, width=S)
    return im, d

def eye(d, x, y, r=1.5):
    d.ellipse(p(x - r * 0.8, y - r, x + r * 0.8, y + r), fill=K)

def arc(d, box, a, b, w=1.4, c=K):
    d.arc(p(*box), a, b, fill=c, width=int(w * S))

def grin():
    im, d = face(); eye(d, 6, 6.5); eye(d, 12, 6.5)
    d.chord(p(3.5, 5, 14.5, 15), 0, 180, fill=K); d.chord(p(5, 7, 13, 12), 0, 180, fill=W); return im

def joy():
    im, d = face()
    arc(d, (4, 5, 8, 9), 190, 350); arc(d, (10, 5, 14, 9), 190, 350)
    d.chord(p(3.5, 5, 14.5, 15.5), 0, 180, fill=K); d.chord(p(5, 7.5, 13, 12), 0, 180, fill=W)
    d.ellipse(p(0.3, 8, 4, 12.5), fill=B); d.ellipse(p(14, 8, 17.7, 12.5), fill=B); return im

def wink():
    im, d = face(); eye(d, 6, 6.5); arc(d, (10, 5.5, 14, 9), 195, 345)
    arc(d, (4.5, 5, 13.5, 13.5), 25, 155); return im

def cool():
    im, d = face()
    d.rectangle(p(2, 5, 16, 6.2), fill=K)
    d.rounded_rectangle(p(3, 5, 8.4, 9.4), radius=2 * S, fill=K); d.rounded_rectangle(p(9.6, 5, 15, 9.4), radius=2 * S, fill=K)
    arc(d, (4.5, 6, 13.5, 14), 30, 150); return im

def cry():
    im, d = face(); eye(d, 6, 7); eye(d, 12, 7)
    arc(d, (5, 11.5, 13, 17), 205, 335)
    d.polygon(p(5.5, 8.5, 3.8, 12.5, 7.2, 12.5), fill=B); d.ellipse(p(3.8, 10.8, 7.2, 14.2), fill=B); return im

def angry():
    im, d = face((240, 80, 50, 255), (170, 40, 20, 255))
    d.line(p(3.5, 4.5, 8, 7), fill=K, width=int(1.4 * S)); d.line(p(14.5, 4.5, 10, 7), fill=K, width=int(1.4 * S))
    eye(d, 6, 8.2, 1.3); eye(d, 12, 8.2, 1.3); arc(d, (5, 11, 13, 17), 210, 330); return im

def hearts():
    im, d = face()
    for cx in (5.6, 12.4):
        heart_shape(d, cx, 6.8, 5.4, R)
    d.chord(p(4.5, 6, 13.5, 15), 0, 180, fill=K); return im

def scream():
    im, d = face((255, 214, 80, 255))
    d.chord(p(0.5, 0.5, 17.5, 17.5), 180, 360, fill=(120, 170, 255, 255))
    d.ellipse(p(4, 5, 8, 9.5), fill=W); d.ellipse(p(10, 5, 14, 9.5), fill=W); eye(d, 6, 7.3, 0.9); eye(d, 12, 7.3, 0.9)
    d.ellipse(p(6.5, 10, 11.5, 16), fill=K); return im

def think():
    im, d = face(); eye(d, 6, 7.5); eye(d, 12, 7.5)
    arc(d, (9.5, 3, 14.5, 7), 200, 340, 1.2); d.line(p(3.8, 4.6, 8, 5), fill=K, width=int(1.2 * S))
    d.line(p(6.5, 12.8, 12, 11.8), fill=K, width=int(1.4 * S))
    d.rounded_rectangle(p(5, 13.5, 12, 17.5), radius=1.6 * S, fill=YD); d.rounded_rectangle(p(5, 11.5, 7, 15), radius=S, fill=YD); return im

def sleep():
    im, d = face()
    d.line(p(4, 7.5, 8, 7.5), fill=K, width=int(1.3 * S)); d.line(p(10, 7.5, 14, 7.5), fill=K, width=int(1.3 * S))
    d.ellipse(p(7.5, 11, 10.5, 14), fill=K)
    d.line(p(11, 1.5, 15, 1.5, 11, 5, 15, 5), fill=B, width=int(1.1 * S)); return im

def heart_shape(d, cx, cy, size, color):
    r = size / 4
    d.ellipse(p(cx - size / 2, cy - r * 1.5, cx, cy + r * 0.5), fill=color)
    d.ellipse(p(cx, cy - r * 1.5, cx + size / 2, cy + r * 0.5), fill=color)
    d.polygon(p(cx - size / 2 + 0.15, cy, cx + size / 2 - 0.15, cy, cx, cy + size / 2), fill=color)

def heart():
    im, d = canvas(); heart_shape(d, 9, 7.8, 17, R); d.ellipse(p(3.5, 4.5, 6, 7), fill=(255, 140, 140, 255)); return im

def fire():
    im, d = canvas()
    d.polygon(p(9, 0.5, 13, 5.5, 14, 4, 16, 9.5, 15.5, 14, 12.5, 17.5, 5.5, 17.5, 2.5, 14, 2, 9.5, 5, 5, 6.5, 7.5), fill=(240, 90, 30, 255))
    d.polygon(p(9, 7, 12.5, 12, 12, 15, 10.5, 17.5, 7.5, 17.5, 6, 15, 5.8, 12), fill=(255, 196, 40, 255)); return im

def thumb(down=False):
    im, d = canvas()
    d.rounded_rectangle(p(1, 8, 4.5, 16.5), radius=S, fill=B)
    d.rounded_rectangle(p(5, 7.5, 16, 17), radius=2.5 * S, fill=Y, outline=YD, width=S)
    d.rounded_rectangle(p(6.5, 1, 10.5, 11), radius=2 * S, fill=Y, outline=YD, width=S)
    d.rectangle(p(7.3, 7, 9.8, 12), fill=Y)
    for y in (10.5, 13.5):
        d.line(p(11, y, 15.5, y), fill=YD, width=int(0.8 * S))
    return im.transpose(Image.FLIP_TOP_BOTTOM) if down else im

def ok():
    im, d = canvas()
    for x, top in ((9, 2), (12, 3), (14.5, 5)):
        d.rounded_rectangle(p(x, top, x + 2.8, 12), radius=1.4 * S, fill=Y, outline=YD, width=S // 2)
    d.ellipse(p(4, 8, 16.5, 17.5), fill=Y)
    d.ellipse(p(1, 4, 10, 13), outline=Y, width=int(2.8 * S)); return im

def skull():
    im, d = canvas(); c = (236, 236, 240, 255)
    d.ellipse(p(1.5, 0.5, 16.5, 13.5), fill=c); d.rounded_rectangle(p(5, 10, 13, 17.5), radius=1.5 * S, fill=c)
    d.ellipse(p(4, 6, 8, 10.5), fill=K); d.ellipse(p(10, 6, 14, 10.5), fill=K); d.polygon(p(9, 10, 7.8, 12.4, 10.2, 12.4), fill=K)
    for x in (7.2, 9, 10.8):
        d.line(p(x, 14, x, 17.5), fill=K, width=int(0.7 * S))
    return im

def party():
    im, d = canvas()
    d.polygon(p(1, 17, 6, 6, 12, 12), fill=(255, 190, 40, 255))
    d.line(p(3.5, 12, 7.5, 15), fill=R, width=int(1.2 * S)); d.line(p(5, 8.5, 10.5, 13), fill=R, width=int(1.2 * S))
    for x, y, c in ((10, 2, R), (15, 4, B), (13, 8, (80, 200, 90, 255)), (6, 2, B), (16, 12, R), (13, 1.5, (255, 190, 40, 255))):
        d.ellipse(p(x - 1.2, y - 1.2, x + 1.2, y + 1.2), fill=c)
    arc(d, (7, 4, 17, 16), 190, 280, 1.1, (170, 90, 220, 255)); return im

def star():
    im, d = canvas()
    pts = []
    for i in range(10):
        r = 9 if i % 2 == 0 else 4
        a = math.radians(-90 + i * 36)
        pts += [9 + r * math.cos(a), 9.6 + r * math.sin(a)]
    d.polygon(p(*pts), fill=Y, outline=YD); return im

def sweat():
    im, d = face(); arc(d, (4, 5, 8, 9), 190, 350); arc(d, (10, 5, 14, 9), 190, 350)
    d.chord(p(4, 6, 14, 15), 0, 180, fill=K); d.chord(p(5.5, 8, 12.5, 12.5), 0, 180, fill=W)
    d.polygon(p(15, 0.8, 13.2, 4.6, 16.8, 4.6), fill=B); d.ellipse(p(13.2, 3, 16.8, 6.8), fill=B); return im

def rofl():
    return joy().rotate(25, resample=Image.BICUBIC)

def blush():
    im, d = face(); arc(d, (4, 5.5, 8, 9.5), 190, 350); arc(d, (10, 5.5, 14, 9.5), 190, 350)
    d.ellipse(p(2, 9, 5.5, 12), fill=(255, 120, 110, 255)); d.ellipse(p(12.5, 9, 16, 12), fill=(255, 120, 110, 255))
    arc(d, (5.5, 7, 12.5, 14), 30, 150); return im

def kiss():
    im, d = face(); eye(d, 6, 6.5); arc(d, (10, 5.5, 14, 9), 195, 345)
    arc(d, (7, 10, 10.5, 12.5), 270, 90, 1.2); arc(d, (7, 12.3, 10.5, 14.8), 270, 90, 1.2)
    heart_shape(d, 13.6, 13, 6.4, R); return im

def tongue():
    im, d = face(); eye(d, 6, 6.5); eye(d, 12, 6.5)
    d.chord(p(4, 5, 14, 14), 0, 180, fill=K)
    d.rounded_rectangle(p(7, 11.5, 11, 16.5), radius=2 * S, fill=(240, 90, 110, 255)); return im

def sob():
    im, d = face()
    for x in (4, 11):
        d.rectangle(p(x, 7, x + 3, 15.5), fill=B)
    arc(d, (3.5, 5, 7.5, 9), 20, 160); arc(d, (10.5, 5, 14.5, 9), 20, 160)
    d.chord(p(5.5, 10.5, 12.5, 17), 180, 360, fill=K); return im

def roll():
    im, d = face()
    for x in (3.5, 10):
        d.ellipse(p(x, 4, x + 4.5, 9), fill=W); d.ellipse(p(x + 1.3, 4.2, x + 3.3, 6.4), fill=K)
    d.line(p(5.5, 13, 12.5, 13), fill=K, width=int(1.4 * S)); return im

def smirk():
    im, d = face()
    for x in (3.8, 9.8):
        d.line(p(x, 6, x + 4.4, 6), fill=K, width=int(1.1 * S)); d.ellipse(p(x + 2.2, 6, x + 4.2, 8.4), fill=K)
    arc(d, (5, 7.5, 15, 13.5), 30, 120); return im

def flushed():
    im, d = face()
    for x in (3.5, 10):
        d.ellipse(p(x, 4.5, x + 4.5, 9.5), fill=W); eye(d, x + 2.25, 7, 1.0)
    d.ellipse(p(1.8, 10, 6, 13), fill=(240, 90, 90, 255)); d.ellipse(p(12, 10, 16.2, 13), fill=(240, 90, 90, 255))
    d.line(p(7, 13.5, 11, 13.5), fill=K, width=int(1.3 * S)); return im

def clown():
    im, d = face((245, 245, 245, 255), (180, 180, 190, 255))
    d.ellipse(p(0, 5, 4, 11), fill=(240, 90, 30, 255)); d.ellipse(p(14, 5, 18, 11), fill=(240, 90, 30, 255))
    eye(d, 6.5, 6.5); eye(d, 11.5, 6.5); d.chord(p(4, 7, 14, 15.5), 0, 180, fill=R)
    d.ellipse(p(7, 8, 11, 12), fill=R); return im

def poop():
    im, d = canvas(); c, e = (150, 90, 40, 255), (105, 60, 24, 255)
    for box in ((1.5, 11, 16.5, 17.5), (3.5, 7, 14.5, 13), (5.5, 3.5, 12.5, 9)):
        d.rounded_rectangle(p(*box), radius=3 * S, fill=c, outline=e, width=S // 2)
    d.polygon(p(8, 4, 11, 0.5, 11, 4.5), fill=c)
    for x in (6.8, 11.2):
        d.ellipse(p(x - 1.6, 8.4, x + 1.6, 11.8), fill=W); eye(d, x, 10.1, 0.9)
    arc(d, (6, 10, 12, 15.5), 30, 150, 1.1, W); return im

def ghost():
    im, d = canvas(); c = (236, 236, 244, 255)
    d.ellipse(p(2.5, 0.5, 15.5, 13.5), fill=c); d.rectangle(p(2.5, 7, 15.5, 14.5), fill=c)
    for x in (2.5, 6.8, 11.1):
        d.ellipse(p(x, 12.5, x + 4.4, 17.5), fill=c)
    d.ellipse(p(5, 5, 8, 9), fill=K); d.ellipse(p(10, 5, 13, 9), fill=K); d.ellipse(p(7.5, 10, 10.5, 13), fill=K); return im

def gem():
    im, d = canvas()
    d.polygon(p(4.5, 2.5, 13.5, 2.5, 17.5, 7, 9, 17, 0.5, 7), fill=(90, 200, 245, 255))
    d.polygon(p(5.5, 7, 12.5, 7, 9, 17), fill=(150, 230, 255, 255))
    d.line(p(0.5, 7, 17.5, 7), fill=W, width=int(0.6 * S)); d.line(p(4.5, 2.5, 5.5, 7, 9, 2.5, 12.5, 7, 13.5, 2.5), fill=W, width=int(0.6 * S)); return im

def money():
    im, d = canvas(); c, e = (190, 150, 90, 255), (130, 96, 50, 255)
    d.ellipse(p(2, 5.5, 16, 17.5), fill=c, outline=e, width=S // 2)
    d.polygon(p(6, 1, 12, 1, 10.5, 5, 11.5, 6.5, 6.5, 6.5, 7.5, 5), fill=c, outline=e)
    d.line(p(6.5, 6, 11.5, 6), fill=e, width=int(1.2 * S))
    g = (30, 130, 60, 255)
    arc(d, (6.5, 8.5, 11.5, 12), 90, 330, 1.3, g); arc(d, (6.5, 11.8, 11.5, 15.3), 270, 150, 1.3, g)
    d.line(p(9, 7.8, 9, 16), fill=g, width=int(0.8 * S)); return im

def swords():
    im, d = canvas(); steel, hilt = (160, 172, 196, 255), (150, 95, 40, 255)
    for a, b in ((1.5, 1.5), (16.5, 1.5)):
        mx = 18 - a
        d.line(p(a, b, mx - (2 if mx > 9 else -2), 14), fill=steel, width=int(2.2 * S))
    for x, s in ((13.5, 1), (4.5, -1)):
        d.line(p(x - 2.8, 14.5 + 1.8, x + 2.8, 14.5 - 1.8) if s > 0 else p(x - 2.8, 14.5 - 1.8, x + 2.8, 14.5 + 1.8), fill=hilt, width=int(1.6 * S))
        d.line(p(x, 14.5, x + 2.5 * s, 17), fill=hilt, width=int(2 * S))
    return im

def bomb():
    im, d = canvas(); c = (60, 62, 72, 255)
    d.ellipse(p(1, 5, 14, 17.8), fill=c); d.ellipse(p(3.5, 7.5, 6.5, 10.5), fill=(150, 155, 170, 255))
    d.rounded_rectangle(p(9, 3.5, 13.5, 7.5), radius=S, fill=c)
    arc(d, (11, 1.5, 17, 7), 180, 300, 1.1, (190, 150, 90, 255))
    d.ellipse(p(13.5, 0, 17.5, 4), fill=(255, 150, 30, 255)); d.ellipse(p(14.7, 1.2, 16.3, 2.8), fill=(255, 230, 90, 255)); return im

def check():
    im, d = canvas()
    d.rounded_rectangle(p(1, 1, 17, 17), radius=3 * S, fill=(52, 190, 80, 255))
    d.line(p(4, 9.5, 7.5, 13, 14, 5.5), fill=W, width=int(2.4 * S), joint="curve"); return im

def cross():
    im, d = canvas()
    d.line(p(3, 3, 15, 15), fill=R, width=int(3.4 * S)); d.line(p(15, 3, 3, 15), fill=R, width=int(3.4 * S)); return im

LIST = [(0x1F600, grin), (0x1F602, joy), (0x1F609, wink), (0x1F60E, cool), (0x1F622, cry), (0x1F621, angry), (0x1F60D, hearts), (0x1F631, scream), (0x1F914, think),
        (0x1F634, sleep), (0x2764, heart), (0x1F525, fire), (0x1F44D, thumb), (0x1F44E, lambda: thumb(True)), (0x1F44C, ok), (0x1F480, skull), (0x1F389, party), (0x2B50, star),
        (0x1F605, sweat), (0x1F923, rofl), (0x1F60A, blush), (0x1F618, kiss), (0x1F61B, tongue), (0x1F62D, sob), (0x1F644, roll), (0x1F60F, smirk), (0x1F633, flushed),
        (0x1F921, clown), (0x1F4A9, poop), (0x1F47B, ghost), (0x1F48E, gem), (0x1F4B0, money), (0x2694, swords), (0x1F4A3, bomb), (0x2705, check), (0x274C, cross)]


def main():
    rows = len(LIST) // 9
    sheet = Image.new("RGBA", (9 * N, rows * N), (0, 0, 0, 0))
    for i, (cp, draw) in enumerate(LIST):
        sheet.paste(draw().resize((N, N), Image.LANCZOS), ((i % 9) * N, (i // 9) * N))
    sheet.save(os.path.join(OUT, "textures", "font", "emoji.png"))
    if "--preview" in sys.argv:
        sheet.resize((9 * N * 8, rows * N * 8), Image.NEAREST).save(sys.argv[-1])
    chars = ["".join(chr(cp) for cp, _ in LIST[r * 9:r * 9 + 9]) for r in range(rows)]
    json.dump({"providers": [{"type": "bitmap", "file": "uphone:font/emoji.png", "height": 9, "ascent": 8, "chars": chars}]},
              open(os.path.join(OUT, "font", "emoji.json"), "w", encoding="utf-8"), ensure_ascii=True, indent=2)


if __name__ == "__main__":
    main()
