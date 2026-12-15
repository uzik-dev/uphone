"""Models the Wi-Fi routers and the chargers and renders their pictures.

Run: blender -b -P tools/make_devices.py                  (all)
     blender -b -P tools/make_devices.py -- router_cube   (some)

Writes assets/uphone/devices/NAME.bin and NAME_lights.bin (meshes in the format of tools/make_charms.py) and
assets/uphone/textures/device/NAME.png and NAME_small.png, and devices/anchors.json: where the game puts the wire
and the phone.

Units: 160 to a block, ten to a pixel. (0, 0, 0) is the middle of the top of the block a device stands on; x goes
right, z up, -y is its front. The lights are a mesh of their own, so that the game can draw them at full brightness
and leave them out when there is no link. A power bank's lights are four equal ones, the first level first, so that
the game can draw as many as it is charged.

A plug is the one thing that does not stand on a block: its (0, 0, 0) is where it meets the bottom end of the phone,
+z goes into the phone and the wire leaves downwards.
"""
import json
import math
import os
import random
import struct
import sys

import bmesh
import bpy
from mathutils import Matrix, Vector

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone")
MESHES = os.path.join(ROOT, "devices")
PICTURES = os.path.join(ROOT, "textures", "device")

# The family's colours, for the routers and the chargers to come.
WHITE, GRAPHITE, DARK, TEAL, GOLD = "#e9ecf1", "#343844", "#171920", "#14b8a2", "#d9b24c"
LINK, POWER, AMBER = "#3dffe0", "#5dff7a", "#ffb23a"
STEEL = "#c4cad4"
# The pixel style: the frame, the metal between it, the dark lid and the darkest.
FRAME, METAL, LID, DEEP = ("#878f9c", "#7d8592"), ("#c6ccd5", "#bcc3cd", "#d1d6de"), \
    ("#383d4a", "#31353f", "#404654"), (DARK, "#20232c")
# The height of a phone as others see it in the hand: 0.9 of the item's 11/16 of a block (ui/PhoneItemRenderer).
PHONE = 99
# The wire the game draws from a charger to its plug.
WIRE = {"radius": 1.5, "color": TEAL}

COLORS = {}


# ---- shapes ----

def material(color, glow=False):
    name = color + ("*" if glow else "")
    m = bpy.data.materials.get(name)
    if m:
        return m
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    rgb = [int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    linear = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in rgb]
    b.inputs["Base Color"].default_value = (*linear, 1)
    b.inputs["Roughness"].default_value = 0.38
    if glow:
        b.inputs["Emission Color"].default_value = (*linear, 1)
        b.inputs["Emission Strength"].default_value = 1.2
    COLORS[m.name] = rgb
    return m


def link(mesh, mat, light=False):
    mesh.materials.append(mat)
    o = bpy.data.objects.new("part", mesh)
    o["light"] = light
    bpy.context.collection.objects.link(o)
    return o


def solid(bm, color, bevel=0.0, light=False):
    """A closed shape from bmesh: smooth where it curves, sharp at corners, its edges rounded by bevel."""
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new("m")
    bm.to_mesh(mesh)
    bm.free()
    for p in mesh.polygons:
        p.use_smooth = True
    mesh.set_sharp_from_angle(angle=math.radians(40))
    o = link(mesh, material(color, light), light)
    if bevel:
        mod = o.modifiers.new("round", "BEVEL")
        mod.width, mod.segments, mod.limit_method, mod.angle_limit = bevel, 3, "ANGLE", math.radians(40)
        mod.harden_normals = True
    return o


def prism(outline, z0, z1, color, bevel=0.0, light=False, taper=1.0):
    """An outline seen from above, pulled up from z0 to z1; taper narrows the top."""
    bm = bmesh.new()
    low = [bm.verts.new((x, y, z0)) for x, y in outline]
    high = [bm.verts.new((x * taper, y * taper, z1)) for x, y in outline]
    n = len(outline)
    for i in range(n):
        bm.faces.new((low[i], low[(i + 1) % n], high[(i + 1) % n], high[i]))
    bm.faces.new(low[::-1])
    bm.faces.new(high)
    return solid(bm, color, bevel, light)


def rrect(width, depth, r, n=7):
    """A rounded rectangle round (0, 0)."""
    r = min(r, width / 2, depth / 2)
    out = []
    for k, (sx, sy) in enumerate(((1, 1), (-1, 1), (-1, -1), (1, -1))):
        for i in range(n + 1):
            a = math.pi / 2 * (k + i / n)
            p = (sx * (width / 2 - r) + r * math.cos(a), sy * (depth / 2 - r) + r * math.sin(a))
            if not out or math.dist(p, out[-1]) > 0.01:
                out.append(p)
    return out


def box(x0, y0, z0, x1, y1, z1, color, bevel=0.0, light=False):
    return prism(((x0, y0), (x1, y0), (x1, y1), (x0, y1)), z0, z1, color, bevel, light)


def cyl(a, b, ra, rb, color, seg=20, bevel=0.0, light=False):
    a, b = Vector(a), Vector(b)
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=seg, radius1=ra, radius2=rb, depth=(b - a).length)
    o = solid(bm, color, bevel, light)
    o.location = (a + b) / 2
    o.rotation_euler = Vector((0, 0, 1)).rotation_difference((b - a).normalized()).to_euler()
    return o


def lathe(profile, color, seg=48, light=False):
    """A profile of (radius, height), turned round the upright axis."""
    bm = bmesh.new()
    rings = [[bm.verts.new((r * math.cos(math.tau * i / seg), r * math.sin(math.tau * i / seg), z))
              for i in range(seg)] for r, z in profile]
    for a, b in zip(rings, rings[1:]):
        for i in range(seg):
            bm.faces.new((a[i], a[(i + 1) % seg], b[(i + 1) % seg], b[i]))
    bm.faces.new(rings[0][::-1])
    bm.faces.new(rings[-1])
    return solid(bm, color, light=light)


def waves(y, z, size, color, light=False):
    """The family's mark, lying flat: a dot and three arcs of radio waves opening to the back."""
    prism(rrect(size * 0.3, size * 0.3, size * 0.15), z, z + 1.2, color, light=light) .location.y = y
    for r in (0.38, 0.69, 1.0):
        outer, inner = r * size, r * size - size * 0.15
        turns = [math.radians(42 + 96 * i / 16) for i in range(17)]
        outline = [(outer * math.cos(a), outer * math.sin(a)) for a in turns]
        outline += [(inner * math.cos(a), inner * math.sin(a)) for a in reversed(turns)]
        prism(outline, z, z + 1.2, color, light=light).location.y = y


def skin(rnd, nx, ny, nz, high, front, back, side, top):
    """The faces of a box of pixels, ten units wide and high units tall, standing on (0, 0, 0). Each of front, back,
    side and top gives the colour, or the shades to pick from, of the pixel u along and v up (or back) of its face."""
    faces = {}

    def pixel(a, step, up, shades):
        color = shades if isinstance(shades, str) else rnd.choice(shades)
        faces.setdefault(color, []).append((a, a + step, a + step + up, a + up))

    x, y, z = 5 * nx, 5 * ny, high * nz
    for start, step, cols, paint in (((-x, -y), (10, 0), nx, front), ((x, y), (-10, 0), nx, back),
                                     ((x, -y), (0, 10), ny, side), ((-x, y), (0, -10), ny, side)):
        step = Vector((*step, 0))
        for u in range(cols):
            for v in range(nz):
                pixel(Vector((*start, high * v)) + step * u, step, Vector((0, 0, high)), paint(u, v))
    for u in range(nx):
        for v in range(ny):
            pixel(Vector((10 * u - x, 10 * v - y, z)), Vector((10, 0, 0)), Vector((0, 10, 0)), top(u, v))
    pixel(Vector((-x, -y, 0)), Vector((0, 2 * y, 0)), Vector((2 * x, 0, 0)), GRAPHITE)
    for color, quads in faces.items():
        mesh = bpy.data.meshes.new("pixels")
        points = [p for q in quads for p in q]
        mesh.from_pydata(points, [], [[4 * i + k for k in range(4)] for i in range(len(quads))])
        link(mesh, material(color))


def rim(u, v, cols, rows):
    return u in (0, cols - 1) or v in (0, rows - 1)


BOLT = ("..##",  # the chargers' mark in pixels, the back row first
        ".##.",
        "##..",
        "####",
        "..##",
        ".##.",
        "##..")


def pixel_bolt(x, y, z, cell, high=1.2):
    for row, line in enumerate(reversed(BOLT)):
        for col, ch in enumerate(line):
            if ch == "#":
                left, front = x + (col - 2) * cell, y + (row - 3.5) * cell
                box(left, front, z, left + cell, front + cell, z + high, TEAL)


def bolt(size, z, color=TEAL, y=0.0, high=1.2):
    """The chargers' mark, lying flat."""
    points = ((0.15, 1.0), (-0.55, -0.1), (-0.05, -0.1), (-0.2, -1.0), (0.55, 0.15), (0.05, 0.15), (0.3, 1.0))
    return prism([(px * size, y + py * size) for px, py in points], z, z + high, color)


def ribs(count, radius, thick, z0, z1, gap=None, width=0):
    """Upright ribs round a cylinder, none within width degrees of gap."""
    for i in range(count):
        a = math.tau * i / count
        if gap is not None and abs((math.degrees(a) - gap + 180) % 360 - 180) < width:
            continue
        x, y = radius * math.cos(a), radius * math.sin(a)
        cyl((x, y, z0), (x, y, z1), thick, thick, GRAPHITE, seg=8)


# ---- the routers ----

def router_home():
    """ULink Home: a flat rounded box with three antennas."""
    for x in (-44, 44):
        for y in (-25, 25):
            cyl((x, y, 0), (x, y, 4), 6.5, 8, GRAPHITE)
    prism(rrect(124, 80, 22), 3, 22, WHITE, bevel=4)
    prism(rrect(121, 77, 21), 21.5, 25.5, TEAL)
    prism(rrect(124, 80, 22), 25, 34, GRAPHITE, bevel=4)
    waves(-24, 33.6, 30, TEAL)
    for x in range(-30, 31, 10):
        box(x - 2, 14, 33.6, x + 2, 29, 34.7, DARK)
    # Front: a dark window with the lights in it.
    box(-37, -41.2, 7.5, 37, -38, 19.5, DARK, bevel=1.4)
    for x in (-27, -14, -1, 12):
        box(x - 3.5, -42.2, 11, x + 3.5, -41, 16, POWER, light=True)
    cyl((27, -40, 13.5), (27, -42.4, 13.5), 4, 4, LINK, light=True)
    # Back: three sockets, the power jack and a button.
    for x in (-31, -17, -3):
        box(x - 6, 38, 7.5, x + 6, 40.8, 18.5, DARK, bevel=0.8)
        box(x - 3.5, 40, 15, x + 3.5, 41.2, 17, GOLD)
    cyl((15, 38, 13), (15, 41.6, 13), 6.5, 6.5, GRAPHITE, bevel=0.8)
    cyl((15, 40, 13), (15, 42, 13), 3, 3, DARK)
    cyl((31, 38, 13), (31, 41.8, 13), 4.2, 4.2, AMBER, bevel=0.8)
    for s in (-1, 1):
        for y in (-12, -4, 4, 12):
            box(min(s * 60, s * 62.6), y - 1.7, 8, max(s * 60, s * 62.6), y + 1.7, 18, DARK)
    # Antennas: a knuckle on the lid and a flat stick on it, the outer two leaning out.
    for x, lean in ((-45, -17), (0, 0), (45, 17)):
        cyl((x, 30, 32), (x, 30, 41), 6.5, 6, GRAPHITE, bevel=1.2)
        turn = Matrix.Translation((x, 30, 39)) @ Matrix.Rotation(math.radians(lean), 4, "Y")
        stick = prism(rrect(11, 6, 3), 0, 68, GRAPHITE, bevel=1.6, taper=0.74)
        band = prism(rrect(10, 5.8, 2.9), 52, 57, TEAL)
        stick.matrix_world = band.matrix_world = turn


def router_tower():
    """ULink Tower: a round one like a little lighthouse, a ring of light under its cap."""
    lathe(((28, 0), (31.5, 2), (31.5, 7), (28, 9)), GRAPHITE)
    lathe(((27, 8), (27, 58)), DARK)
    for i in range(36):
        a = math.tau * i / 36
        if abs(math.degrees(a) - 90) < 32:
            continue  # the flat place for the sockets
        x, y = 28.6 * math.cos(a), 28.6 * math.sin(a)
        cyl((x, y, 9), (x, y, 57), 2.1, 2.1, GRAPHITE, seg=8)
    box(-15, 24, 8, 15, 31, 57, GRAPHITE, bevel=2.5)
    box(-6.5, 30, 36, 6.5, 32, 47, DARK, bevel=0.8)
    box(-4, 31, 43.5, 4, 32.4, 45.5, GOLD)
    cyl((0, 29, 20), (0, 32.6, 20), 6.5, 6.5, WHITE, bevel=0.8)
    cyl((0, 31, 20), (0, 33, 20), 3, 3, DARK)
    lathe(((29, 56), (32, 59), (32, 69), (30, 72)), WHITE)
    lathe(((29.5, 71.5), (29.5, 80.5)), LINK, light=True)
    for i in range(4):
        a = math.tau * (i + 0.5) / 4
        x, y = 30 * math.cos(a), 30 * math.sin(a)
        cyl((x, y, 70), (x, y, 82), 2.6, 2.6, WHITE, seg=12)
    lathe(((30, 80), (32.5, 83), (31.5, 89), (28, 93.5), (23, 95.5)), WHITE)
    lathe(((23, 95), (22, 96.5)), GRAPHITE)
    waves(-9, 96.2, 22, TEAL)
    for x in (-10, 0, 10):
        cyl((x, -30, 64), (x, -32.8, 64), 2.8, 2.8, POWER, light=True)


def router_cube():
    """ULink Cube: built of pixels like a block of the game, ten units to a pixel."""
    mark = ["...##...",  # the waves on the lid, the front row first
            "........",
            ".#....#.",
            "..####..",
            "#......#",
            ".######."]
    skin(random.Random(5), 10, 8, 5, 10,
         front=lambda u, v: FRAME if rim(u, v, 10, 5) else DEEP,
         back=lambda u, v: FRAME if rim(u, v, 10, 5) else DEEP if v in (1, 2) and u in (1, 3, 5, 7, 8) else METAL,
         side=lambda u, v: FRAME if rim(u, v, 8, 5) else DEEP if u in (2, 4) else METAL,
         top=lambda u, v: FRAME if rim(u, v, 10, 8) else TEAL if mark[v - 1][u - 1] == "#" else LID)
    # Lights on the front, pins in the sockets behind.
    for u, color in ((2, POWER), (3, POWER), (4, POWER), (5, AMBER), (7, LINK)):
        x = -50 + 10 * u
        box(x + 2, -42, 22, x + 8, -40, 28, color, light=True)
    for u in (1, 3, 5):
        x = 50 - 10 * u
        box(x - 8, 40, 24, x - 2, 41, 28, GOLD)
    box(-35, 40, 16, -25, 42, 24, GOLD)  # the power jack, two pixels wide
    box(-33, 42, 18, -27, 42.6, 22, DARK)
    # Two antennas of single pixels, each with a lit head.
    for x in (-40, 40):  # on the back rim, clear of the waves
        box(x - 8, 28, 50, x + 8, 42, 54, "#878f9c")
        for i in range(5):
            box(x - 4, 31, 54 + 10 * i, x + 4, 39, 64 + 10 * i, GRAPHITE if i % 2 else "#4a505e")
        box(x - 7, 28, 104, x + 7, 42, 118, LINK, light=True)


# ---- the chargers: the block the wire comes out of ----
# Each returns its anchors, in Blender's axes.

def boot(port):
    """The end of the wire where it is plugged into a round block; returns where the wire itself starts."""
    x, y, z = port
    cyl((x, y + 0.5, z), (x, y - 8, z), 3.2, 1.9, GRAPHITE)
    return {"wire": (x, y - 8, z)}


def charger_home():
    prism(rrect(36, 30, 9), 0, 20, WHITE, bevel=3)
    prism(rrect(34, 28, 8), 19.5, 22.5, TEAL)
    prism(rrect(36, 30, 9), 22, 28, GRAPHITE, bevel=3)
    bolt(9, 27.7)
    box(-9, -16, 5, 3, -14, 14, DARK, bevel=0.8)
    cyl((7.5, -14.5, 10), (7.5, -16, 10), 2, 2, POWER, light=True)
    return boot((-3, -16, 9.5))


def charger_tower():
    lathe(((15, 0), (17, 1.5), (17, 4), (15, 5)), GRAPHITE)
    lathe(((14.5, 4), (14.5, 22)), DARK)
    ribs(24, 15.2, 1.5, 5, 21.5, gap=270, width=40)
    box(-7, -17, 5, 7, -11, 16, GRAPHITE, bevel=1.5)
    lathe(((16, 21), (17.5, 23), (17.5, 27), (16, 29)), WHITE)
    lathe(((16, 28.5), (16, 32)), LINK, light=True)
    for i in range(4):
        a = math.tau * (i + 0.5) / 4
        cyl((16 * math.cos(a), 16 * math.sin(a), 28), (16 * math.cos(a), 16 * math.sin(a), 32.5), 1.6, 1.6, WHITE, seg=10)
    lathe(((16.5, 31.5), (17.5, 34), (15, 37.5), (11, 38.5)), WHITE)
    lathe(((11, 38), (10.5, 39.5)), GRAPHITE)
    bolt(8, 39.2)
    return boot((0, -17, 10))


def charger_cube():
    skin(random.Random(11), 4, 4, 3, 10,
         front=lambda u, v: DEEP if v == 1 and u in (1, 2) else FRAME if rim(u, v, 4, 3) else METAL,
         back=lambda u, v: FRAME if rim(u, v, 4, 3) else METAL,
         side=lambda u, v: FRAME if rim(u, v, 4, 3) else DEEP,
         top=lambda u, v: FRAME if rim(u, v, 4, 4) else LID)
    pixel_bolt(0, 0, 30, 4.5)
    box(13, -21.5, 23, 17, -20, 27, POWER, light=True)
    box(-3, -28, 12, 3, -20, 18, GRAPHITE)  # the wire's end, a square one
    return {"wire": (0, -28, 15)}


# ---- the plugs at the phone's end of the wire ----

def tongue():
    box(-2.75, -0.8, -0.8, 2.75, 0.8, 4, STEEL)


def plug_home():
    prism(rrect(11, 5.6, 2.7), -12, -0.3, WHITE, bevel=1.2)
    prism(rrect(11.4, 6, 2.9), -3.2, -1.6, TEAL)
    tongue()
    cyl((0, 0, -11.5), (0, 0, -18), 2.6, 1.8, GRAPHITE)
    cyl((0, -2.6, -7.5), (0, -3.1, -7.5), 1.1, 1.1, POWER, light=True)
    return {"wire": (0, 0, -18)}


def plug_tower():
    prism(rrect(11, 5.6, 2.8), -13, -0.3, DARK)
    for z in (-11.5, -9, -6.5):
        prism(rrect(11.6, 6.2, 3.1), z, z + 1.4, GRAPHITE)
    prism(rrect(11.6, 6.2, 3.1), -3.6, -1.8, LINK, light=True)
    prism(rrect(11.2, 5.8, 2.9), -1.8, -0.2, WHITE)
    tongue()
    cyl((0, 0, -12.5), (0, 0, -18), 2.6, 1.8, GRAPHITE)
    return {"wire": (0, 0, -18)}


def plug_cube():
    box(-6, -3, -12, 6, 3, -0.2, FRAME[0])
    box(-4, -3.2, -10, 4, 3.2, -2.5, LID[0])
    tongue()
    box(-3, -2.5, -18, 3, 2.5, -12, GRAPHITE)
    box(-1.5, -3.8, -7.5, 1.5, -3.1, -4.5, LINK, light=True)
    return {"wire": (0, 0, -18)}


# ---- the stands: the phone lies on them ----
# "phone" is where the middle of the bottom end of the phone's back rests, "tilt" how far its top is raised.

def stand_home():
    """A sloped one: the phone leans on its back and stands on the ledge."""
    tilt = 62
    at = Vector((0, -6, 16))
    up = Vector((0, math.cos(math.radians(tilt)), math.sin(math.radians(tilt))))  # along the phone
    front = Vector((0, -up.z, up.y))  # out of its screen

    def place(s, f, x=0.0):
        return at + up * s + front * f + Vector((x, 0, 0))

    def side(points, half, color, bevel=0.0):
        """A side view, (y, z) points, made 2 * half wide."""
        bm = bmesh.new()
        ends = [[bm.verts.new((x, y, z)) for y, z in points] for x in (-half, half)]
        for i in range(len(points)):
            j = (i + 1) % len(points)
            bm.faces.new((ends[0][i], ends[0][j], ends[1][j], ends[1][i]))
        bm.faces.new(ends[0][::-1])
        bm.faces.new(ends[1])
        return solid(bm, color, bevel)

    def yz(s, f):
        return tuple(place(s, f))[1:]

    for z0, z1, width, depth, color, bevel in ((0, 7, 60, 52, WHITE, 2.5), (6.6, 8.8, 58, 50, TEAL, 0),
                                                (8.4, 11, 60, 52, GRAPHITE, 1.2)):
        prism([(x, y + 2) for x, y in rrect(width, depth, 14)], z0, z1, color, bevel=bevel)
    # The back, the ledge and its lip in one piece.
    side([yz(s, f) for s, f in ((-3, -6), (52, -6), (52, 0), (0, 0), (0, 14), (3, 14), (3, 17), (-3, 17))],
         23, GRAPHITE, bevel=1)
    side([(-17, 10.5), (-2, 10.5), yz(-3, 1), yz(-3, 13)], 14, WHITE, bevel=1)  # under the ledge
    side([(4, 10.5), (27, 10.5), yz(34, -5)], 6, WHITE, bevel=1)  # the prop behind
    cyl(place(0, 16.4), place(0, 17.7), 1.7, 1.7, POWER, light=True)
    for x in (-23.4, 23.4):
        cyl(place(8, -3, x), place(46, -3, x), 1.3, 1.3, TEAL, seg=8)
    mark = bolt(8, 0, high=1.4)  # on the back, read from behind
    mark.matrix_world = (Matrix((Vector((-1, 0, 0)), up, -front)).transposed().to_4x4())
    mark.matrix_world.translation = place(43.5, -5.8)
    return {"phone": tuple(at + (up + front) * 0.3), "tilt": tilt}  # clear of the rounding where ledge meets back


def stand_tower():
    """A round pad: the phone lies flat on it, the light ring shows round it."""
    lathe(((29, 0), (32, 1.5), (32, 3.5), (30, 5)), GRAPHITE)
    lathe(((29, 4.5), (29, 9)), DARK)
    ribs(40, 29.8, 1.3, 4.5, 9)
    lathe(((31, 8.5), (32.5, 10), (31.5, 11.3)), WHITE)
    lathe(((31.2, 11), (31.2, 12.8)), LINK, light=True)
    lathe(((31.5, 12.5), (32, 13), (30, 14)), WHITE)
    lathe(((26, 13.5), (25, 14.2)), GRAPHITE)
    bolt(13, 13.8, high=0.45)
    for x in (-6, 0, 6):
        cyl((x, -31.5, 9.8), (x, -33.2, 9.8), 1.8, 1.8, POWER, light=True)
    return {"phone": (0, -30, 14.3), "tilt": 0}


def stand_cube():
    """A flat pad of pixels, lit at the corners."""
    skin(random.Random(13), 8, 7, 1, 10,
         front=lambda u, v: DEEP if u in (3, 4) else FRAME,
         back=lambda u, v: FRAME, side=lambda u, v: FRAME,
         top=lambda u, v: FRAME if rim(u, v, 8, 7) else LID)
    pixel_bolt(0, 0, 9.9, 6, high=0.25)
    for x in (-35, 35):
        for y in (-30, 30):
            box(x - 3, y - 3, 10, x + 3, y + 3, 11.6, LINK, light=True)
    box(-6, -35.8, 3, 6, -35, 7, POWER, light=True)
    return {"phone": (0, -30, 10.2), "tilt": 0}


# ---- the power banks ----

def bank_home():
    prism(rrect(40, 64, 11), 0, 11, WHITE, bevel=3.5)
    prism(rrect(37, 61, 10), 10.5, 12, TEAL)
    prism(rrect(34, 58, 9), 11.8, 13.6, GRAPHITE, bevel=0.8)
    bolt(11, 13.4, y=8)
    for x in (-10.5, -3.5, 3.5, 10.5):
        cyl((x, -20, 13), (x, -20, 14.4), 2.2, 2.2, POWER, light=True)
    box(-6, -32.8, 3.5, 6, -31, 8.5, DARK, bevel=0.6)
    return {"wire": (0, -32.8, 6), "leds": 4}


def bank_tower():
    lathe(((13, 0), (15, 1.5), (15, 4), (13, 5)), GRAPHITE)
    lathe(((13, 4.5), (13, 34)), DARK)
    ribs(22, 13.6, 1.4, 5, 33.5, gap=270, width=35)
    box(-6, -15.4, 6, 6, -10, 18, GRAPHITE, bevel=1.5)
    box(-3.5, -16, 10, 3.5, -15, 14, DARK)
    lathe(((14, 33), (15, 35), (13.5, 37.2)), WHITE)
    for i in range(4):  # the charge, a ring for each quarter, from below
        z = 37 + 3.8 * i
        lathe(((13.5, z), (13.5, z + 2.8)), LINK, light=True)
        lathe(((13.9, z + 2.6), (13.9, z + 3.9)), WHITE)
    lathe(((14, 52), (15, 54.5), (13, 58), (9, 59)), WHITE)
    lathe(((9, 58.5), (8.5, 60)), GRAPHITE)
    bolt(6.5, 59.7)
    return {"wire": (0, -16, 12), "leds": 4}


def bank_cube():
    skin(random.Random(17), 4, 6, 2, 7,
         front=lambda u, v: DEEP if v == 0 and u in (1, 2) else FRAME,
         back=lambda u, v: FRAME, side=lambda u, v: DEEP if v == 0 and u in (1, 2, 3, 4) else FRAME,
         top=lambda u, v: FRAME if rim(u, v, 4, 6) else LID)
    pixel_bolt(0, 9, 14, 4)
    for x in (-15, -5, 5, 15):
        box(x - 3, -23, 14, x + 3, -17, 15.5, POWER, light=True)
    return {"wire": (0, -30, 3.5), "leds": 4}


DEVICES = {make.__name__: make for make in (
    router_home, router_tower, router_cube, charger_home, charger_tower, charger_cube, plug_home, plug_tower, plug_cube,
    stand_home, stand_tower, stand_cube, bank_home, bank_tower, bank_cube)}


def in_game(p):
    """Blender's axes to the game's: x right, y up, z to the front."""
    return [round(p[0], 2), round(p[2], 2), round(-p[1], 2) + 0.0]


# ---- out ----

def clear():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    COLORS.clear()


def export(name, lights):
    """Triangles as x, y, z (shorts, hundredths of a unit), normal and colour (bytes), in the game's axes:
    x right, y up, z towards the front."""
    deps = bpy.context.evaluated_depsgraph_get()
    data = bytearray()
    count = 0
    for o in bpy.context.scene.objects:
        if o.type != "MESH" or bool(o["light"]) != lights:
            continue
        e = o.evaluated_get(deps)
        mesh = e.to_mesh()
        mesh.calc_loop_triangles()
        normals = mesh.corner_normals
        turn = e.matrix_world.to_3x3().inverted_safe().transposed()
        rgb = [round(255 * c) for c in COLORS[mesh.materials[0].name]]
        for t in mesh.loop_triangles:
            for vertex, corner in zip(t.vertices, t.loops):
                p = e.matrix_world @ mesh.vertices[vertex].co
                n = (turn @ Vector(normals[corner].vector)).normalized()
                data += struct.pack(">3h3b3B", *(round(v * 100) for v in (p.x, p.z, -p.y)),
                                    *(round(v * 127) for v in (n.x, n.z, -n.y)), *rgb)
            count += 3
        e.to_mesh_clear()
    os.makedirs(MESHES, exist_ok=True)
    with open(os.path.join(MESHES, name + ".bin"), "wb") as f:
        f.write(struct.pack(">i", count) + data)
    return count // 3


def shoot(path, pixels, yaw, pitch, middle, frame):
    """Renders what is in the scene, seen from yaw degrees round from the front and pitch degrees above."""
    scene = bpy.context.scene
    for o in [o for o in scene.objects if o.type in ("CAMERA", "LIGHT")]:
        bpy.data.objects.remove(o)
    round_ = Matrix.Rotation(math.radians(yaw), 3, "Z")
    to_eye = round_ @ Vector((0, -math.cos(math.radians(pitch)), math.sin(math.radians(pitch))))
    camera = bpy.data.cameras.new("camera")
    camera.type, camera.ortho_scale = "ORTHO", frame
    cam = bpy.data.objects.new("camera", camera)
    cam.location = Vector(middle) + to_eye * 700
    cam.rotation_euler = to_eye.to_track_quat("Z", "Y").to_euler()
    scene.collection.objects.link(cam)
    scene.camera = cam
    for direction, strength, angle in (((-0.5, -0.6, 0.7), 2.6, 25), ((0.8, -0.5, 0.2), 0.9, 60), ((0.2, 0.7, 0.8), 1.8, 10)):
        sun = bpy.data.lights.new("sun", "SUN")
        sun.energy, sun.angle = strength, math.radians(angle)
        o = bpy.data.objects.new("sun", sun)
        o.rotation_euler = (round_ @ Vector(direction)).normalized().to_track_quat("Z", "Y").to_euler()
        scene.collection.objects.link(o)
    if not scene.world:
        scene.world = bpy.data.worlds.new("world")
        scene.world.use_nodes = True
        back = scene.world.node_tree.nodes["Background"]
        back.inputs["Color"].default_value = (0.55, 0.6, 0.7, 1)
        back.inputs["Strength"].default_value = 0.7
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 64
    scene.cycles.use_denoising = True
    scene.render.film_transparent = True
    scene.view_settings.view_transform = "Standard"
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.resolution_x = scene.render.resolution_y = pixels
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)


def fit(yaw, pitch):
    """The middle and the width of a view that just holds what is in the scene."""
    turn = (Matrix.Rotation(math.radians(yaw), 3, "Z") @ Matrix.Rotation(math.radians(90 - pitch), 3, "X"))
    deps = bpy.context.evaluated_depsgraph_get()
    seen = [turn.transposed() @ (o.matrix_world @ v.co) for o in bpy.context.scene.objects if o.type == "MESH"
            for v in o.evaluated_get(deps).data.vertices]
    low = Vector([min(p[i] for p in seen) for i in range(3)])
    high = Vector([max(p[i] for p in seen) for i in range(3)])
    return turn @ ((low + high) / 2), max(high.x - low.x, high.y - low.y) * 1.06


def main():
    wanted = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    os.makedirs(PICTURES, exist_ok=True)
    anchors = {}
    for name, make in DEVICES.items():
        clear()
        points = make()
        if points:
            anchors[name] = {key: in_game(value) if key in ("wire", "phone") else value for key, value in points.items()}
        if wanted and name not in wanted:
            continue
        bpy.context.view_layer.update()
        body, lit = export(name, False), export(name + "_lights", True)
        # Two sizes: the game does not average pixels away when it draws a picture small.
        middle, frame = fit(26, 24)
        for suffix, pixels in (("", 192), ("_small", 64)):
            shoot(os.path.join(PICTURES, name + suffix + ".png"), pixels, 26, 24, middle, frame)
        print("DEVICE", name, body, "+", lit, "triangles")
    with open(os.path.join(MESHES, "anchors.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump({"units": "160 to a block; x right, y up, z to the front", "phone_height": PHONE, "wire": WIRE,
                   "devices": anchors}, f, indent=1)
        f.write("\n")


if __name__ == "__main__":
    main()
