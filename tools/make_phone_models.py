"""Builds what the phone item needs. The phone's shape itself is drawn by code (ui/PhoneMesh).

Writes into src/main/resources/assets/uphone: textures/item/screen.png (the home screen others see), the two base
models with the poses in the hand (models/item/phone_base.json, phone_up_base.json) and items/phone_M_C.json,
phone_up_M_C.json, phone_side_M_C.json. M = make (the order of PhoneModel: UPhone 16, Samsuzh S25, UPhone 6s, Goozle Pix, UPhone 18, Duo, Flip, Craft), C = colour (0..5, PhoneModel.COLORS).
"""
import json
import os
import random

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "uphone")
TEX = os.path.join(ROOT, "textures", "item")
MOD = os.path.join(ROOT, "models", "item")
ITEMS = os.path.join(ROOT, "items")
for d in (TEX, MOD, ITEMS):
    os.makedirs(d, exist_ok=True)

ICONS = ["camera", "photos", "clock", "weather", "notes", "compass", "calculator", "tube"]
DOCK = ["phone", "messages", "video", "contacts"]
SW, SH = 100, 217  # the display's shape, 200 by 434


def screen():
    img = Image.open(os.path.join(ROOT, "textures", "gui", "wallpapers", "aurora.png")).convert("RGBA").resize((SW, SH), Image.LANCZOS)
    d = ImageDraw.Draw(img, "RGBA")
    try:
        font = ImageFont.load_default(size=14)
    except TypeError:
        font = ImageFont.load_default()
    d.text((SW // 2, 22), "9:41", fill=(255, 255, 255, 255), font=font, anchor="mm")

    def put(name, x, y, size):
        ic = Image.open(os.path.join(ROOT, "textures", "gui", "icons", name + ".png")).convert("RGBA")
        img.alpha_composite(ic.resize((size, size), Image.LANCZOS), (x, y))

    for i, n in enumerate(ICONS):
        put(n, 7 + (i % 4) * 23, 40 + (i // 4) * 27, 18)
    dock = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(dock).rounded_rectangle([4, SH - 36, SW - 5, SH - 8], radius=9, fill=(255, 255, 255, 60))
    img.alpha_composite(dock)
    for i, n in enumerate(DOCK):
        put(n, 7 + i * 23, SH - 31, 18)
    return img


def cases():
    """The patterned cases, our own drawings. The picture covers the back as seen from the front."""
    w, h = 64, 128
    rnd = random.Random(7)  # the same pictures every run

    img = Image.new("RGBA", (w, h), (36, 38, 43, 255))  # carbon: a weave of small squares
    d = ImageDraw.Draw(img)
    for y in range(0, h, 4):
        for x in range(0, w, 4):
            if (x // 4 + y // 4) % 2:
                d.rectangle([x, y, x + 3, y + 1], fill=(62, 66, 74, 255))
            else:
                d.rectangle([x, y, x + 1, y + 3], fill=(54, 57, 64, 255))
    img.save(os.path.join(TEX, "case_carbon.png"))

    img = Image.new("RGBA", (w, h), (244, 166, 188, 255))
    d = ImageDraw.Draw(img)
    heart = [".X.X.", "XXXXX", "XXXXX", ".XXX.", "..X.."]
    for row in range(9):
        for col in range(4):
            ox, oy = col * 18 + (row % 2) * 9 - 4, row * 15 + 2
            for j, line in enumerate(heart):
                for i, ch in enumerate(line):
                    if ch == "X":
                        d.rectangle([ox + i * 2, oy + j * 2, ox + i * 2 + 1, oy + j * 2 + 1], fill=(214, 51, 108, 255))
    img.save(os.path.join(TEX, "case_hearts.png"))

    img = Image.new("RGBA", (w, h), (94, 107, 63, 255))
    d = ImageDraw.Draw(img)
    for color in ((58, 68, 40, 255), (150, 140, 96, 255), (40, 42, 32, 255)):
        for _ in range(26):
            x, y = rnd.randrange(-6, w), rnd.randrange(-6, h)
            for _ in range(4):
                bx, by = x + rnd.randrange(-6, 7) // 2 * 2, y + rnd.randrange(-6, 7) // 2 * 2
                d.rectangle([bx, by, bx + rnd.choice((3, 5, 7)), by + rnd.choice((3, 5))], fill=color)
    img.save(os.path.join(TEX, "case_camo.png"))

    img = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / (h - 1)
        d.line([(0, y), (w, y)], fill=(int(24 + 70 * t), int(18 + 16 * t), int(60 + 70 * (1 - abs(2 * t - 1))), 255))
    for _ in range(150):
        x, y = rnd.randrange(w), rnd.randrange(h)
        v = rnd.choice((150, 190, 245))
        d.point((x, y), fill=(v, v, 255 if v < 245 else 246, 255))
    img.save(os.path.join(TEX, "case_galaxy.png"))


screen().save(os.path.join(TEX, "screen.png"))
cases()

WORLD_DISPLAY = {
    "thirdperson_righthand": {"rotation": [90, 0, 0], "translation": [0, 0, -2], "scale": [0.9, 0.9, 0.9]},
    "thirdperson_lefthand": {"rotation": [90, 180, 0], "translation": [0, 0, -3], "scale": [1.1, 1.1, 1.1]},
    "gui": {"rotation": [25, 160, 0], "translation": [0, 0, 0], "scale": [0.9, 0.9, 0.9]},
    "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.6, 0.6, 0.6]},
    "firstperson_righthand": {"rotation": [-8, 150, 0], "translation": [-1, 4, -4], "scale": [0.8, 0.8, 0.8]},
}
WORLD_DISPLAY["firstperson_lefthand"] = WORLD_DISPLAY["firstperson_righthand"]
# On the arm raised in front of the chest (HumanoidModelMixin): upright, screen to the face, the hand low on it.
UP_DISPLAY = dict(WORLD_DISPLAY)
for hand_side in ("thirdperson_righthand", "thirdperson_lefthand"):
    UP_DISPLAY[hand_side] = {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [0.9, 0.9, 0.9]}


def dump(path, obj):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, indent=1)


# The selfie arm points forward at the camera, a bit up (xRot about -1.92 in HumanoidModelMixin): 160 undoes that, so
# that the screen faces the player, and 90 about z lays the phone down. The game mirrors translation x and rotation z
# for the left hand, so both entries move the phone towards the body and the hand holds its outer end.
SIDE_DISPLAY = dict(UP_DISPLAY)
SIDE_DISPLAY["thirdperson_righthand"] = {"rotation": [160, 0, 90], "translation": [-1, 0, 0], "scale": [0.9] * 3}
SIDE_DISPLAY["thirdperson_lefthand"] = {"rotation": [160, 0, -90], "translation": [-1, 0, 0], "scale": [0.9] * 3}

for base, display in (("phone_base", WORLD_DISPLAY), ("phone_up_base", UP_DISPLAY), ("phone_side_base", SIDE_DISPLAY)):
    dump(os.path.join(MOD, base + ".json"), {"textures": {"particle": "uphone:item/screen"}, "display": display})
for m in range(8):
    for c in range(6):
        for kind, base in (("", "phone_base"), ("up_", "phone_up_base"), ("side_", "phone_side_base")):
            model = {"type": "uphone:phone", "make": m, "color": c}
            if m == 5 and kind:  # others see the Duo in the hand opened out
                model["open"] = True
            dump(os.path.join(ITEMS, f"phone_{kind}{m}_{c}.json"), {"model": {
                "type": "minecraft:special", "base": "uphone:item/" + base, "model": model}})
print("ok")
