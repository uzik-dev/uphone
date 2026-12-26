"""The pictures of Block Surfers that are ray traced ahead of time: the far landscape of every stretch and the
billboards standing along the way. Run:  blender -b -P tools/blender/runner_art.py -- <out dir> [name ...]
The sun matches RunnerScene: from the left, above and behind the camera."""
import math
import os
import random
import sys

import bpy
from mathutils import Vector

ARGS = sys.argv[sys.argv.index("--") + 1:]
OUT = ARGS[0]
ONLY = set(ARGS[1:])
TO_SUN = Vector((-0.5, -0.45, 0.75)).normalized()


def linear(rgb):
    return tuple(((c / 255) / 12.92 if c / 255 <= 0.04045 else (((c / 255) + 0.055) / 1.055) ** 2.4) for c in rgb)


def hexa(text):
    return tuple(int(text[i:i + 2], 16) for i in (0, 2, 4))


def mix(a, b, t):
    return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))


def scene(width, height, samples=48):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s = bpy.context.scene
    s.render.engine = "CYCLES"
    s.cycles.samples = samples
    s.cycles.use_denoising = True
    s.cycles.max_bounces = 6
    s.render.resolution_x, s.render.resolution_y = width, height
    s.render.film_transparent = True
    s.render.image_settings.file_format = "PNG"
    s.render.image_settings.color_mode = "RGBA"
    s.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("w")
    s.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    bg.inputs["Color"].default_value = (*linear((150, 190, 255)), 1)
    bg.inputs["Strength"].default_value = 0.75
    sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
    sun.data.energy = 3.6
    sun.data.color = (1.0, 0.93, 0.82)
    sun.data.angle = math.radians(3)
    sun.rotation_euler = TO_SUN.to_track_quat("Z", "Y").to_euler()
    s.collection.objects.link(sun)
    MESHES.clear()
    MATERIALS.clear()
    return s


def camera(s, centre_x, centre_z, width_units, lift=0.0):
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    cam.data.type = "ORTHO"
    cam.data.ortho_scale = width_units * max(1.0, s.render.resolution_y / s.render.resolution_x)
    cam.location = (centre_x, -200, centre_z + 200 * math.tan(lift))
    cam.rotation_euler = (math.pi / 2 - lift, 0, 0)
    s.collection.objects.link(cam)
    s.camera = cam


MESHES, MATERIALS = {}, {}


def material(rgb, glow=0.0, rough=0.9):
    key = (rgb, glow, rough)
    if key not in MATERIALS:
        m = bpy.data.materials.new("m%d" % len(MATERIALS))
        m.use_nodes = True
        b = m.node_tree.nodes["Principled BSDF"]
        b.inputs["Base Color"].default_value = (*linear(rgb), 1)
        b.inputs["Roughness"].default_value = rough
        if glow:
            b.inputs["Emission Color"].default_value = (*linear(rgb), 1)
            b.inputs["Emission Strength"].default_value = glow
        MATERIALS[key] = m
    return MATERIALS[key]


def box(x, y, z, w, d, h, rgb, glow=0.0, bevel=0.06, rough=0.9):
    """A block with its low corner at x, y, z. One mesh per material, shared by every block of it."""
    key = (rgb, glow, rough, bevel > 0)
    if key not in MESHES:
        bpy.ops.mesh.primitive_cube_add(size=1)
        o = bpy.context.active_object
        o.data.materials.append(material(rgb, glow, rough))
        MESHES[key] = o.data
        bpy.data.objects.remove(o)
    o = bpy.data.objects.new("b", MESHES[key])
    o.location = (x + w / 2, y + d / 2, z + h / 2)
    o.scale = (w, d, h)
    if bevel > 0:
        mod = o.modifiers.new("bevel", "BEVEL")
        mod.width = bevel / max(w, d, h)
        mod.segments = 1
    bpy.context.scene.collection.objects.link(o)
    return o


def shade(rgb, rng, by=0.09):
    k = 1 + rng.choice((-by, -by / 2, 0, by / 2, by))
    return tuple(max(0, min(255, int(c * k))) for c in rgb)


def render(s, name):
    s.render.filepath = os.path.join(OUT, name + ".png")
    bpy.ops.render.render(write_still=True)


# ---- billboards: a box of 6 by 8 units, standing on z = 0 ----

def billboard(name, build, width=96, height=128, units=6.0):
    if ONLY and name not in ONLY:
        return
    s = scene(width, height, 64)
    camera(s, 0, units * height / width / 2, units, lift=math.radians(8))
    build(random.Random(name))
    render(s, name)


def crown(rng, centre, radius, rgb, block=0.62, holes=0.16):
    cx, cy, cz = centre
    n = int(radius / block) + 1
    for i in range(-n, n + 1):
        for j in range(-n, n + 1):
            for k in range(-n, n + 1):
                x, y, z = i * block, j * block, k * block
                d = math.sqrt(x * x + y * y + (z * 1.15) ** 2)
                if d <= radius and rng.random() > (holes if d > radius - block else 0):
                    box(cx + x - block / 2, cy + y - block / 2, cz + z - block / 2, block, block, block, shade(rgb, rng, 0.14))


def trunk(rng, height, rgb, thick=0.6):
    for k in range(int(height / thick) + 1):
        box(-thick / 2, -thick / 2, k * thick, thick, thick, thick, shade(rgb, rng, 0.12))


def oak(rng):
    trunk(rng, 3.4, hexa("7a5a34"))
    crown(rng, (0, 0, 4.7), 2.35, hexa("4f9b32"))
    crown(rng, (1.3, -0.6, 3.6), 1.2, hexa("5cae3a"))


def birch(rng):
    for k in range(9):
        box(-0.27, -0.27, k * 0.55, 0.54, 0.54, 0.55, hexa("d8d8cf") if k % 3 else hexa("4a4a44"))
    crown(rng, (0, 0, 5.6), 1.75, hexa("8fbf4a"), 0.55)
    crown(rng, (-0.6, -0.4, 4.3), 1.2, hexa("7fae3e"), 0.55)


def spruce(rng, snow=False):
    trunk(rng, 1.6, hexa("5a3d22"), 0.55)
    z, width = 1.4, 4.4
    while width > 0.5:
        for layer, w in enumerate((width, width * 0.7)):
            n = max(1, int(w / 0.55))
            for i in range(n):
                for j in range(n):
                    if (i in (0, n - 1)) and (j in (0, n - 1)) and n > 2:
                        continue
                    x, y = -w / 2 + i * w / n, -w / 2 + j * w / n
                    top = snow and layer == 1
                    box(x, y, z, w / n, w / n, 0.5, shade(hexa("e8f2f8") if top else hexa("2f6b3c"), rng, 0.08))
            z += 0.5
        width -= 0.75
    box(-0.28, -0.28, z, 0.56, 0.56, 0.56, hexa("e8f2f8") if snow else hexa("2f6b3c"))


def cactus(rng):
    green = hexa("5c9a3c")
    for k in range(9):
        box(-0.45, -0.45, k * 0.6, 0.9, 0.9, 0.6, shade(green, rng))
    for side, start in ((-1, 2.2), (1, 3.1)):
        box(side * 0.45 if side > 0 else -1.45, -0.35, start, 1.0, 0.7, 0.65, shade(green, rng))
        for k in range(3):
            box(side * 1.45 - 0.35, -0.35, start + 0.65 + k * 0.55, 0.7, 0.7, 0.55, shade(green, rng))
    box(-0.2, -0.2, 5.4, 0.4, 0.4, 0.3, hexa("e8598b"))


def rock(rng):
    for _ in range(46):
        x, y = rng.uniform(-2, 1.4), rng.uniform(-1, 0.6)
        h = max(0.4, 2.6 - abs(x) * 1.2 - rng.random())
        box(x, y, 0, 0.75, 0.75, h, shade(hexa("8d8f94"), rng, 0.12), bevel=0.12)


def bush(rng):
    crown(rng, (-1.0, 0, 0.8), 1.35, hexa("4f9b32"), 0.45, 0.25)
    crown(rng, (0.9, -0.3, 0.6), 1.15, hexa("5cae3a"), 0.45, 0.25)
    for _ in range(14):
        x, z = rng.uniform(-2, 1.8), rng.uniform(0.5, 1.6)
        box(x, -1.5, z, 0.2, 0.2, 0.2, rng.choice((hexa("ffe34d"), hexa("ff6b6b"), hexa("ffffff"))), glow=0.2)


def crystal(rng):
    rock(rng)
    for x, h, tilt in ((-1.1, 3.4, -0.3), (0.1, 4.8, 0.05), (1.2, 2.9, 0.35), (-0.3, 2.2, 0.55)):
        o = box(x - 0.3, -0.9, 0.5, 0.6, 0.6, h, hexa("49e0d0"), glow=1.1, bevel=0.14, rough=0.2)
        o.rotation_euler = (0, tilt, 0.6)


def deadbush(rng):
    brown = hexa("8a6436")
    for x, tilt, h in ((-0.2, -0.7, 2.0), (0, 0.1, 2.6), (0.2, 0.65, 2.1), (0, -0.3, 1.6), (0, 0.4, 1.4)):
        o = box(x - 0.08, -0.08, 0, 0.16, 0.16, h, shade(brown, rng), bevel=0.0)
        o.rotation_euler = (0, tilt, 0)
        o.location = (x + math.sin(tilt) * h / 2, 0, math.cos(tilt) * h / 2)


def cloud(name, seed):
    if ONLY and name not in ONLY:
        return
    s = scene(192, 80, 64)
    camera(s, 0, 2.2, 14)
    rng = random.Random(seed)
    for cx, cz, r in ((-3.4, 1.6, 1.7), (-0.8, 2.3, 2.3), (2.0, 1.9, 2.0), (4.2, 1.2, 1.2)):
        for _ in range(int(r * 16)):
            x, z = rng.uniform(-r, r), rng.uniform(-r * 0.6, r * 0.6)
            if x * x + (z * 1.6) ** 2 <= r * r:
                box(cx + x - 0.45, rng.uniform(-0.8, 0.4), max(0.4, cz + z) - 0.45, 0.9, 0.9, 0.9, hexa("f7f9ff"), glow=0.12)
    render(s, name)


# ---- backdrops: 112 by 40 units, ground at z = 0, farther layers paler ----

def backdrop(name, build):
    if ONLY and name not in ONLY:
        return
    s = scene(560, 200, 32)
    camera(s, 0, 20, 112)
    build(random.Random(name))
    render(s, name)


def ridge(rng, depth, rgb, base, amp, step=2.0, sky=None, fade=0.0, cap=None, cap_from=99.0, freq=0.11):
    """A row of block columns of rolling height, its colour drifting to the sky's by {@code fade}."""
    colour = mix(rgb, sky, fade) if sky else rgb
    phase = rng.random() * 6
    x = -60.0
    while x < 60:
        h = base + amp * (0.6 * math.sin(x * freq + phase) + 0.3 * math.sin(x * freq * 2.7 + phase * 2) + 0.15 * rng.random())
        h = max(0.5, round(h / step) * step)
        box(x, depth + rng.uniform(-0.7, 0.7), 0, step, 3, h, tuple(int(c) for c in shade(tuple(int(c) for c in colour), rng, 0.05)))
        if cap and h >= cap_from:
            snow = mix(cap, sky, fade * 0.6) if sky else cap
            box(x, depth - 1, max(cap_from, h - step * 1.5), step, 3, h - max(cap_from, h - step * 1.5) + 0.3,
                tuple(int(c) for c in snow))
        x += step


def little_tree(rng, x, depth, z, rgb, pine=False):
    box(x + 0.35, depth, z, 0.4, 0.4, 1.4, hexa("6b4a2c"))
    if pine:
        for k, w in enumerate((2.2, 1.6, 1.0, 0.5)):
            box(x + 0.55 - w / 2, depth - w / 2, z + 1 + k * 0.8, w, w, 0.8, shade(rgb, rng))
    else:
        box(x - 0.5, depth - 1, z + 1.2, 2.1, 2, 1.5, shade(rgb, rng))
        box(x, depth - 0.7, z + 2.7, 1.1, 1.4, 0.9, shade(rgb, rng))


def house(rng, x, depth, z, wall, roof):
    box(x, depth, z, 3.2, 2.5, 2.4, wall)
    for k in range(3):
        box(x - 0.4 + k * 0.6, depth - 0.3, z + 2.4 + k * 0.6, 4 - k * 1.2, 3, 0.6, shade(roof, rng))
    box(x + 0.5, depth - 0.1, z + 0.8, 0.7, 0.1, 0.8, hexa("ffd873"), glow=1.2)
    box(x + 2.0, depth - 0.1, z + 0.8, 0.7, 0.1, 0.8, hexa("ffd873"), glow=1.2)


SKY_DAY = hexa("c4e6ff")


def village(rng):
    ridge(rng, 60, hexa("5d7fa8"), 15, 9, 1.5, SKY_DAY, 0.45, hexa("eef4ff"), 19, 0.11)
    ridge(rng, 35, hexa("5f9a58"), 9, 4, 2.0, SKY_DAY, 0.3)
    for i in range(70):
        x = rng.uniform(-56, 56)
        little_tree(rng, x, 28 + rng.random() * 4, rng.uniform(3, 8), mix(hexa("2f7a3a"), SKY_DAY, 0.2), rng.random() < 0.4)
    ridge(rng, 12, hexa("6cae45"), 3.2, 1.6, 2.0)
    for x in (-44, -27, -12, 16, 33, 47):
        house(rng, x, 6, 3.0 + rng.random(), hexa("d8c29a"), hexa("a4483a"))
    for i in range(34):
        little_tree(rng, rng.uniform(-56, 56), 3, rng.uniform(1.6, 3.4), hexa("3f8f34"), rng.random() < 0.3)
    # a windmill
    box(24, 5, 3, 2.2, 2.2, 8, hexa("cfc4b0"))
    for a in range(4):
        o = box(0, 0, 0, 0.5, 0.4, 5.5, hexa("f2ead8"), bevel=0.0)
        angle = a * math.pi / 2 + 0.4
        o.location = (25.1 + math.sin(angle) * 2.9, 4.4, 10.6 + math.cos(angle) * 2.9)
        o.rotation_euler = (0, angle, 0)


def station(rng):
    dusk = hexa("ff9e70")
    for depth, fade, lo, hi, base in ((60, 0.6, 12, 30, "3a3566"), (35, 0.3, 8, 24, "39305a"), (14, 0.05, 4, 15, "342a4c")):
        x = -58.0
        while x < 56:
            w, h = rng.uniform(3, 7), rng.uniform(lo, hi)
            colour = tuple(int(c) for c in mix(hexa(base), dusk, fade))
            box(x, depth, 0, w, 3, h, colour)
            if rng.random() < 0.35:
                box(x + w * 0.3, depth, h, w * 0.4, 2, rng.uniform(1, 3), colour)
            if rng.random() < 0.2:
                box(x + w / 2, depth, h, 0.25, 0.25, 4, colour, bevel=0.0)
                box(x + w / 2 - 0.2, depth - 0.2, h + 4, 0.65, 0.65, 0.65, hexa("ff4a4a"), glow=4)
            for i in range(int((w - 1) / 1.3)):
                for k in range(int((h - 1) / 1.6)):
                    if rng.random() < 0.3:
                        box(x + 0.7 + i * 1.3, depth - 0.15, 0.8 + k * 1.6, 0.55, 0.1, 0.75,
                            rng.choice((hexa("ffd873"), hexa("ffeeb0"), hexa("9fe8ff"))), glow=1.6, bevel=0.0)
            x += w + rng.uniform(0.2, 1.5)


def mine(rng):
    for depth, rgb in ((50, "241c2a"), (30, "33282f"), (12, "463740")):
        ridge(rng, depth, hexa(rgb), 8 if depth > 30 else 4 if depth > 12 else 2, 5, 2.0, freq=0.19)
        x = -60.0
        while x < 60:  # the roof of the cave, hanging down
            h = rng.uniform(4, 9) if depth > 30 else rng.uniform(2, 7)
            box(x, depth, 40 - h, 2.0, 3, h, shade(hexa(rgb), rng, 0.1))
            if rng.random() < 0.22:
                box(x + 0.6, depth - 0.2, 40 - h - 2.5, 0.8, 0.8, 2.5, shade(hexa(rgb), rng, 0.1))
            x += 2.0
    for _ in range(26):
        x, z = rng.uniform(-55, 55), rng.uniform(1, 13)
        colour = rng.choice((hexa("49e0d0"), hexa("c78bff"), hexa("ffb545")))
        for k in range(3):
            o = box(x + k * 0.8, rng.uniform(8, 28), z, 1.0, 1.0, rng.uniform(2, 4.5), colour, glow=1.4, bevel=0.3)
            o.rotation_euler = (0, (k - 1) * 0.35, 0.6)


def desert(rng):
    sky = hexa("ffe2b0")
    for x, w, h in ((-52, 14, 15), (-30, 9, 10), (27, 12, 18), (45, 16, 12)):  # mesas
        for k in range(int(h / 2)):
            inset = 0 if k < h / 2 - 2 else 1.2
            colour = hexa("c4713f") if k % 3 else hexa("e09a5a")
            box(x + inset, 55, k * 2, w - inset * 2, 4, 2, tuple(int(c) for c in mix(colour, sky, 0.35)))
    for k in range(9):  # a pyramid
        box(-14 + k * 1.5, 34, k * 1.6, 27 - k * 3, 4, 1.6, tuple(int(c) for c in mix(shade(hexa("e8c478"), rng, 0.05), sky, 0.2)))
    ridge(rng, 22, hexa("e2bd72"), 4.5, 2.4, 1.5, sky, 0.15)
    ridge(rng, 8, hexa("eccb80"), 2.4, 1.3, 1.5)
    for x in (-41, -22, 9, 38, 51):
        for k in range(5):
            box(x, 3, 1.5 + k * 0.7, 0.8, 0.8, 0.7, hexa("4f8a35"))
        box(x - 0.9, 3, 3.4, 0.9, 0.7, 0.6, hexa("4f8a35"))
        box(x - 0.9, 3, 4.0, 0.6, 0.7, 1.0, hexa("4f8a35"))


def snow(rng):
    sky = hexa("d9ecff")
    ridge(rng, 70, hexa("5b7397"), 22, 10, 2.5, sky, 0.4, hexa("ffffff"), 20, 0.09)
    ridge(rng, 45, hexa("5f7488"), 13, 7, 2.0, sky, 0.25, hexa("ffffff"), 12, 0.13)
    ridge(rng, 18, hexa("dfeaf5"), 5, 2.4, 2.0, sky, 0.1)
    for _ in range(80):
        little_tree(rng, rng.uniform(-56, 56), rng.uniform(6, 14), rng.uniform(2, 5.5), hexa("2c5c46"), True)
    ridge(rng, 3, hexa("eef5fc"), 2.2, 1.1, 2.0)
    house(rng, -20, -1, 2.4, hexa("8a5a3a"), hexa("f4f8fd"))
    house(rng, 30, -1, 2.4, hexa("8a5a3a"), hexa("f4f8fd"))


os.makedirs(OUT, exist_ok=True)
for kind, build in (("oak", oak), ("birch", birch), ("spruce", spruce), ("snowpine", lambda r: spruce(r, True)),
                    ("cactus", cactus), ("rock", rock), ("bush", bush), ("crystal", crystal), ("deadbush", deadbush)):
    billboard(kind, build)
cloud("cloud1", 3)
cloud("cloud2", 11)
for kind, build in (("back_village", village), ("back_station", station), ("back_mine", mine), ("back_desert", desert),
                    ("back_snow", snow)):
    backdrop(kind, build)
