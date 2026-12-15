"""Models the keychain charms and the headphones and renders them: one model each gives both pictures the mod needs.

Run: blender -b -P tools/make_charms.py            (all)
     blender -b -P tools/make_charms.py -- HEART   (some)

Writes assets/uphone/charms/NAME.bin (the mesh of the phone held in the hand) and
assets/uphone/textures/charm/NAME.png (the picture beside the flat phone and in Settings).
Headphones go to assets/uphone/buds and textures/buds. Their mesh is laid out round a player's head, ten units to a
pixel of the player model, the chin at (0, 0, 0); their picture shows them by themselves.

A charm hangs by the point (0, 0, 0): x goes right, z up (it is all below zero), -y is towards the eye.
"""
import math
import os
import struct
import sys

import bmesh
import bpy
from mathutils import Matrix, Vector

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone")
MESHES = os.path.join(ROOT, "charms")
PICTURES = os.path.join(ROOT, "textures", "charm")
# The picture is a square this many units wide; the hanging point is this far under its top.
FRAME, ABOVE, PIXELS, SMALL = 112.0, 8.0, 192, 64

MATERIALS = {}
GLOSS = {}


def material(name, color, metal=0.0, rough=0.3, coat=0.0, glow=0.0):
    """A named material; color is sRGB '#rrggbb'."""
    if name in MATERIALS:
        return MATERIALS[name]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    rgb = [int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    linear = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in rgb]
    b.inputs["Base Color"].default_value = (*linear, 1)
    b.inputs["Metallic"].default_value = metal
    b.inputs["Roughness"].default_value = rough
    b.inputs["Coat Weight"].default_value = coat
    if glow:
        b.inputs["Emission Color"].default_value = (*linear, 1)
        b.inputs["Emission Strength"].default_value = glow * 0.35
    MATERIALS[name] = m
    GLOSS[m.name] = (rgb, metal, 1 - rough)
    return m


def gold():
    return material("gold", "#f2b42c", metal=0.85, rough=0.28)


def steel():
    return material("steel", "#c3cad6", metal=0.9, rough=0.25)


def add(mesh, mat, smooth=True, name="part"):
    mesh.materials.append(mat)
    for p in mesh.polygons:
        p.use_smooth = smooth
    o = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(o)
    return o


def from_bmesh(bm, mat, smooth=True):
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new("m")
    bm.to_mesh(mesh)
    bm.free()
    return add(mesh, mat, smooth)


def ball(at, size, mat, turn=(0, 0, 0), seg=16, rings=10):
    """An ellipsoid: at is its middle, size its half widths."""
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=seg, v_segments=rings, radius=1)
    o = from_bmesh(bm, mat)
    o.location, o.scale, o.rotation_euler = at, size, [math.radians(a) for a in turn]
    return o


def cone(a, b, ra, rb, mat, seg=18, smooth=True, bevel=0.0):
    """A cone or cylinder from point a (radius ra) to point b (radius rb)."""
    a, b = Vector(a), Vector(b)
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=seg, radius1=ra, radius2=rb, depth=(b - a).length)
    o = from_bmesh(bm, mat, smooth)
    o.location = (a + b) / 2
    o.rotation_euler = Vector((0, 0, 1)).rotation_difference((b - a).normalized()).to_euler()
    if bevel:
        soften(o, bevel, 3)
    return o


def torus(at, radius, thick, mat, turn=(90, 0, 0), seg=22, sides=6):
    """A ring; turned by (90, 0, 0) it faces the eye."""
    bm = bmesh.new()
    grid = []
    for i in range(seg):
        u = math.tau * i / seg
        grid.append([bm.verts.new((math.cos(u) * (radius + thick * math.cos(math.tau * j / sides)),
                                   math.sin(u) * (radius + thick * math.cos(math.tau * j / sides)),
                                   thick * math.sin(math.tau * j / sides))) for j in range(sides)])
    for i in range(seg):
        for j in range(sides):
            bm.faces.new((grid[i][j], grid[(i + 1) % seg][j], grid[(i + 1) % seg][(j + 1) % sides],
                          grid[i][(j + 1) % sides]))
    o = from_bmesh(bm, mat)
    o.location, o.rotation_euler = at, [math.radians(a) for a in turn]
    return o


def soften(o, width, segments=4):
    """Rounds an object's sharp edges."""
    mod = o.modifiers.new("round", "BEVEL")
    mod.width, mod.segments, mod.limit_method, mod.angle_limit = width, segments, "ANGLE", math.radians(40)
    mod.harden_normals = False


def puffy(outline, depth, mat, at=(0, 0, 0), rings=7, flat=0.55):
    """A cushion from an outline in the x-z plane: rings shrink towards its middle as the faces bulge out.
    The outline must be seen whole from the middle given by `at`. flat: below 1 the faces are flatter."""
    n = len(outline)
    bm = bmesh.new()
    sides = {}
    rim = [bm.verts.new((x, 0, z)) for x, z in outline]
    for side in (-1, 1):
        last = rim
        for r in range(1, rings):
            t = r / rings
            k = math.cos(t * math.pi / 2)
            y = side * depth * math.sin(t * math.pi / 2) ** flat
            ring = [bm.verts.new((x * k, y, z * k)) for x, z in outline]
            for i in range(n):
                bm.faces.new((last[i], last[(i + 1) % n], ring[(i + 1) % n], ring[i]))
            last = ring
        middle = bm.verts.new((0, side * depth, 0))
        for i in range(n):
            bm.faces.new((last[i], last[(i + 1) % n], middle))
        sides[side] = middle
    o = from_bmesh(bm, mat)
    o.location = at
    return o


def heart_outline(width, n=48):
    s = width / 32
    return [(s * 16 * math.sin(t) ** 3,
             s * (13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t) + 2.5))
            for t in (math.tau * i / n for i in range(n))]


def eyelet(mat=None, z=-4.0):
    """The little loop a charm hangs by."""
    torus((0, 0, z), 4.2, 1.5, mat or steel()).name = "eyelet"


def seat():
    """Slides a charm up into its eyelet where the two do not touch, so that nothing shows between it and the chain."""
    bpy.context.view_layer.update()
    deps = bpy.context.evaluated_depsgraph_get()
    body = [o for o in bpy.context.scene.objects if o.type == "MESH" and not o.name.startswith("eyelet")]
    top = -1000.0
    for o in body:
        e = o.evaluated_get(deps)
        back = e.matrix_world.inverted_safe()
        down = (back.to_3x3() @ Vector((0, 0, -1))).normalized()
        for x in (-3, -1.5, 0, 1.5, 3):
            for y in (-6, -3, 0, 3, 6):
                hit, at, _, _ = e.ray_cast(back @ Vector((x, y, 60)), down)
                if hit:
                    top = max(top, (e.matrix_world @ at).z)
    under = -7.2  # a little up inside the loop, whose lowest point is at -9.7
    if -1000 < top < under:
        for o in body:
            o.location.z += under - top


def block(at, size, mat, turn=(0, 0, 0), round_=1.5):
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=2)
    bmesh.ops.scale(bm, vec=size, verts=bm.verts)
    o = from_bmesh(bm, mat)
    o.location, o.rotation_euler = at, [math.radians(a) for a in turn]
    soften(o, round_, 3)
    return o


def eye(x, z, y, r=4.0, iris=None):
    black = material("black", "#121216", rough=0.15, coat=1)
    white = material("glint", "#ffffff", rough=0.4)
    if iris:
        ball((x, y, z), (r, r * 0.55, r * 0.92), iris)
        ball((x, y - r * 0.45, z), (r * 0.3, r * 0.2, r * 0.75), black)
    else:
        ball((x, y, z), (r, r * 0.6, r * 1.15), black)
    ball((x - r * 0.3, y - r * 0.62, z + r * 0.45), (r * 0.26, r * 0.14, r * 0.26), white, seg=10, rings=6)


# ---- the charms ----

def HEART():
    red = material("red", "#e8294a", rough=0.18, coat=1)
    eyelet()
    puffy(heart_outline(72), 17, red, at=(0, 0, -42), flat=0.8)


def STAR():
    eyelet(gold())
    points = []
    for i in range(10):
        a = math.radians(90 + 36 * i)
        r = 42 if i % 2 == 0 else 20
        points.append((r * math.cos(a), r * math.sin(a)))
    # more points along each side, so that the rings stay even
    outline = [(p[0] + (q[0] - p[0]) * k / 4, p[1] + (q[1] - p[1]) * k / 4)
               for p, q in zip(points, points[1:] + points[:1]) for k in range(4)]
    puffy(outline, 14, gold(), at=(0, 0, -48), flat=0.9)


def CAT():
    fur = material("fur", "#2b2b33", rough=0.55)
    inner = material("pink", "#f28baa", rough=0.45)
    green = material("iris", "#a8e84c", rough=0.15, coat=1)
    pale = material("whisker", "#c9c9d4", rough=0.5)
    eyelet()
    for s in (-1, 1):
        cone((s * 21, 1, -30), (s * 29, 1, -7), 14, 1.2, fur, bevel=1.5)
        cone((s * 21.5, -6, -28), (s * 27.5, -6, -13), 7.5, 0.4, inner)
    ball((0, 0, -48), (35, 24, 29), fur)
    for s in (-1, 1):
        eye(s * 14, -43, -21.5, 8, iris=green)
        ball((s * 6, -21, -58), (8, 6, 6), material("muzzle", "#4a4a56", rough=0.55))
        for k, (dz, end) in enumerate(((1, 4), (-3, -5))):
            cone((s * 13, -25, -57 + dz), (s * 40, -18, -57 + end), 0.6, 0.35, pale, seg=6)
    ball((0, -26.5, -54.5), (3.6, 3, 2.6), inner)


def CLOVER():
    leaf = material("leaf", "#2fae52", rough=0.3, coat=0.6)
    stem = material("stem", "#23713a", rough=0.45)
    eyelet()
    middle = Vector((0, 0, -40))
    for turn in (45, 135, 225, 315):
        o = puffy(heart_outline(33, 36), 7, leaf, flat=0.8)
        d = Vector((math.cos(math.radians(turn)), 0, math.sin(math.radians(turn))))
        o.location = middle + d * 18
        # the heart's point goes to the middle of the clover
        o.rotation_euler = (0, math.radians(90 - turn), 0)
    ball((0, -5, -40), (6, 5, 6), stem)
    path = [(0, 2, -40), (2, 2, -58), (6, 1, -72), (15, 0, -83)]
    for a, b in zip(path, path[1:]):
        cone(a, b, 3.4, 3.2, stem, seg=10)
        ball(b, (3.3, 3.3, 3.3), stem, seg=10, rings=6)
    cone((0, 1, -8), (0, 1, -34), 1.3, 1.3, steel(), seg=8)


def GEM():
    shades = [material("gem%d" % i, c, metal=0.6, rough=0.06, coat=1)
              for i, c in enumerate(("#35cbe8", "#8ae9fb", "#1690bd", "#57dcf2", "#c9f8ff", "#22aed4"))]
    eyelet()
    cone((0, 0, -8), (0, 0, -16), 3, 6, steel(), seg=8)
    bm = bmesh.new()

    def ring(r, z, n, half=0):
        return [bm.verts.new((r * math.cos(math.tau * (i + half) / n), 0.62 * r * math.sin(math.tau * (i + half) / n), z))
                for i in range(n)]

    table, crown, girdle = ring(22, -16, 8, 0.5), ring(34, -26, 8), ring(40, -36, 16)
    lower, tip = ring(22, -62, 8, 0.5), bm.verts.new((0, 0, -90))
    bm.faces.new(table)
    for i in range(8):
        j = (i + 1) % 8
        bm.faces.new((table[i], crown[j], table[j]))
        bm.faces.new((table[i], crown[i], crown[j]))
        g0, g1, g2 = girdle[2 * i], girdle[2 * i + 1], girdle[(2 * i + 2) % 16]
        bm.faces.new((crown[i], g0, g1))
        bm.faces.new((crown[i], g1, crown[j]))
        bm.faces.new((crown[j], g1, g2))
        bm.faces.new((g0, lower[i], g1))
        bm.faces.new((g1, lower[i], g2))
        bm.faces.new((g2, lower[i], lower[j]))
        bm.faces.new((lower[i], tip, lower[j]))
    bm.faces.ensure_lookup_table()
    for i, f in enumerate(bm.faces):
        f.material_index = 0 if i == 0 else 1 + (i * 7) % 5
    o = from_bmesh(bm, shades[0], smooth=False)
    for m in shades[1:]:
        o.data.materials.append(m)


def SKULL():
    bone = material("bone", "#e9e5d8", rough=0.4, coat=0.3)
    hole = material("hole", "#17151c", rough=0.7)
    ruby = material("ruby", "#ff3b47", rough=0.1, coat=1)
    eyelet()
    ball((0, 0, -38), (34, 25, 30), bone)
    block((0, -3, -66), (19, 17, 12), bone, round_=7)
    for s in (-1, 1):
        ball((s * 13.5, -21, -45), (10.5, 6, 10), hole)
        ball((s * 12.5, -26.5, -46), (2.6, 2, 2.6), ruby, seg=12, rings=8)
    cone((0, -25, -54), (0, -23, -61), 0.6, 4.6, hole, seg=3, smooth=False)
    block((0, -19.5, -69.5), (15, 1.6, 4.6), hole, round_=1)
    for x in (-10.5, -3.5, 3.5, 10.5):
        block((x, -20.8, -69.5), (2.9, 1.6, 4.2), bone, round_=1.2)


def MOON():
    moon = material("moon", "#ffcb3d", metal=0.35, rough=0.28)
    eyelet(gold())
    # A crescent: the circle's left side out, a smaller bite back.
    n, r = 30, 38.0
    top, bottom = math.radians(68), math.radians(292)
    outer = [(r * math.cos(top + (bottom - top) * i / n), r * math.sin(top + (bottom - top) * i / n)) for i in range(n + 1)]
    a, b = Vector(outer[0]), Vector(outer[-1])
    inner = [a + (b - a) * (i / n) + Vector((-24 * math.sin(math.pi * i / n), 0)) for i in range(n + 1)]
    bm = bmesh.new()
    spine = [((Vector(outer[i]) + inner[i]) / 2) for i in range(n + 1)]
    around = 14
    grid = []
    for i in range(n + 1):
        half = (Vector(outer[i]) - inner[i]) / 2
        thick = min(12.0, half.length * 0.9) + 0.6
        grid.append([bm.verts.new((spine[i].x + half.x * math.cos(math.tau * j / around),
                                   thick * math.sin(math.tau * j / around),
                                   spine[i].y + half.y * math.cos(math.tau * j / around))) for j in range(around)])
    for i in range(n):
        for j in range(around):
            bm.faces.new((grid[i][j], grid[i + 1][j], grid[i + 1][(j + 1) % around], grid[i][(j + 1) % around]))
    bm.faces.new(grid[0])
    bm.faces.new(grid[-1])
    o = from_bmesh(bm, moon)
    # hung by its upper horn
    horn = Vector((spine[0].x, 0, spine[0].y))
    o.location = Vector((0, 0, -9)) - horn
    cone((17, 0, -12), (17, 0, -36), 0.7, 0.7, gold(), seg=6)
    pts = []
    for i in range(10):
        ang = math.radians(90 + 36 * i)
        rr = 13 if i % 2 == 0 else 6
        pts.append((rr * math.cos(ang), rr * math.sin(ang)))
    puffy(pts, 4.5, material("starlight", "#ffe58a", metal=0.4, rough=0.25), at=(17, 0, -48), rings=5)
    cone((0, 0, -6), (17, 0, -12), 0.7, 0.7, gold(), seg=6)


def KEY():
    eyelet(gold())
    torus((0, 0, -26), 17, 5.2, gold())
    torus((0, 0, -26), 8, 1.8, gold())
    for a in (0, 90, 180, 270):
        ball((11 * math.cos(math.radians(a)), 0, -26 + 11 * math.sin(math.radians(a))), (2.4, 2.4, 2.4), gold(), seg=10, rings=6)
    torus((0, 0, -48), 5.6, 2.4, gold(), turn=(0, 0, 0))
    cone((0, 0, -44), (0, 0, -90), 4.6, 4.6, gold(), bevel=1.6)
    block((10, 0, -72), (8, 3.6, 3.4), gold(), round_=1.4)
    block((8, 0, -83), (6, 3.6, 3.4), gold(), round_=1.4)
    block((13, 0, -87), (3, 3.6, 4), gold(), round_=1.4)


def MUSHROOM():
    cap = material("cap", "#e02f36", rough=0.2, coat=1)
    spot = material("spot", "#fff6ea", rough=0.35)
    stem = material("cream", "#f3deba", rough=0.45)
    gill = material("gill", "#d9bb8c", rough=0.6)
    eyelet()
    # The dome: the upper part of a ball.
    bm = bmesh.new()
    seg, rings = 32, 10
    loops = [[bm.verts.new((40 * math.cos(math.tau * i / seg) * math.cos(a), 32 * math.sin(math.tau * i / seg) * math.cos(a),
                            34 * math.sin(a))) for i in range(seg)]
             for a in (math.radians(85 * k / rings) for k in range(rings))]
    tip = bm.verts.new((0, 0, 34))
    for k in range(rings - 1):
        for i in range(seg):
            bm.faces.new((loops[k][i], loops[k][(i + 1) % seg], loops[k + 1][(i + 1) % seg], loops[k + 1][i]))
    for i in range(seg):
        bm.faces.new((loops[-1][i], loops[-1][(i + 1) % seg], tip))
    under = bm.verts.new((0, 0, 3))
    for i in range(seg):
        bm.faces.new((loops[0][(i + 1) % seg], loops[0][i], under))
    o = from_bmesh(bm, cap)
    o.location = (0, 0, -46)
    soften(o, 2.5, 3)
    cone((0, 0, -47), (0, 0, -43.5), 32, 34, gill, seg=28)
    # spots lie on the dome
    for yaw, up, size in ((-90, 62, 8.5), (-55, 26, 6.5), (-130, 30, 7), (-20, 45, 6), (-165, 52, 5.5), (-92, 12, 4.5),
                          (60, 40, 7), (140, 25, 6)):
        cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
        cu, su = math.cos(math.radians(up)), math.sin(math.radians(up))
        at = Vector((40 * cy * cu, 32 * sy * cu, 34 * su))
        normal = Vector((at.x / 1600, at.y / 1024, at.z / 1156)).normalized()
        b = ball(at + Vector((0, 0, -46)) - normal * 0.6, (size, size, 2.2), spot, seg=14, rings=8)
        b.rotation_euler = Vector((0, 0, 1)).rotation_difference(normal).to_euler()
    cone((0, 0, -45), (0, 0, -84), 14, 18, stem, seg=24, bevel=6)
    for s in (-1, 1):
        eye(s * 6.5, -60, -15.5, 3)
        ball((s * 11, -15, -66), (3.4, 1.6, 2.2), material("blush", "#f5a0a0", rough=0.5), seg=10, rings=6)
    torus((0, -16.4, -65), 3, 0.8, material("black", "#121216", rough=0.15, coat=1), seg=16, sides=6)
    block((0, -16.4, -62.6), (4.4, 1.4, 2.4), stem, round_=0.8)


def PAW():
    skin = material("tan", "#f0c795", rough=0.45, coat=0.4)
    pad = material("pad", "#f2849e", rough=0.25, coat=0.8)
    eyelet()
    outline = []
    for i in range(48):
        t = math.tau * i / 48
        r = 36 + 4 * math.cos(2 * t) - 2 * math.sin(t)
        outline.append((r * math.cos(t), r * math.sin(t) * 1.02))
    puffy(outline, 15, skin, at=(0, 0, -47), flat=0.6)
    main = []
    for i in range(36):
        t = math.tau * i / 36
        r = 16 + 3.2 * max(0, -math.sin(3 * t)) + 1.5 * math.cos(2 * t)
        main.append((r * math.cos(t) * 1.15, r * math.sin(t) * 0.9))
    puffy(main, 7, pad, at=(0, -12, -58), rings=6, flat=0.7)
    for x, z, a in ((-24, -38, 25), (-9, -26, 8), (9, -26, -8), (24, -38, -25)):
        ball((x, -12.5, z), (7, 6, 9), pad, turn=(0, a, 0))


def FLOWER():
    petal = material("petal", "#ff86b4", rough=0.35, coat=0.6)
    core = material("pollen", "#ffc928", rough=0.4)
    dot = material("pollen2", "#e08a10", rough=0.5)
    green = material("leaf", "#2fae52", rough=0.3, coat=0.6)
    eyelet()
    cone((0, 0, -8), (0, 0, -16), 2.2, 2.2, green, seg=8)
    z = -46
    for s, x in ((-1, -22), (1, 22)):
        ball((x, 6, z - 26), (17, 3.5, 8), green, turn=(0, s * 35, 0))
    for i in range(6):
        a = math.radians(90 + 60 * i)
        ball((math.cos(a) * 21, 0, z + math.sin(a) * 21), (19, 7, 13.5), petal, turn=(0, -math.degrees(a), 0))
    ball((0, -5, z), (13, 8, 13), core)
    for i in range(7):
        a = math.tau * i / 7
        ball((math.cos(a) * 6.5, -12, z + math.sin(a) * 6.5), (1.8, 1.4, 1.8), dot, seg=8, rings=6)


def CROWN():
    ruby = material("ruby", "#ff3b47", rough=0.08, coat=1)
    blue = material("sapphire", "#2f9ef0", rough=0.08, coat=1)
    eyelet(gold())
    r, low, high = 34.0, -74.0, -52.0
    seg, spikes = 50, 5
    bm = bmesh.new()

    def top(a):
        # five points, the first facing the eye
        t = ((a + math.pi / 2) / (math.tau / spikes)) % 1
        return high + 26 * abs(1 - 2 * t) ** 1.7

    loops = []
    for i in range(seg):
        a = math.tau * i / seg
        c, s = math.cos(a), math.sin(a)
        h = top(a)
        loops.append([bm.verts.new((r * c, r * 0.62 * s, low)), bm.verts.new(((r + 3) * c, (r + 3) * 0.62 * s, h)),
                      bm.verts.new(((r - 2) * c, (r - 2) * 0.62 * s, h)), bm.verts.new(((r - 5) * c, (r - 5) * 0.62 * s, low))])
    for i in range(seg):
        j = (i + 1) % seg
        for k in range(4):
            bm.faces.new((loops[i][k], loops[j][k], loops[j][(k + 1) % 4], loops[i][(k + 1) % 4]))
    from_bmesh(bm, gold(), smooth=False)
    for z in (low, low + 11):
        o = torus((0, 0, z), r + 0.6, 2.4, gold(), turn=(0, 0, 0), seg=48)
        o.scale = (1, 0.62, 1)
    for i in range(spikes):
        a = -math.pi / 2 + math.tau * i / spikes
        ball(((r + 1) * math.cos(a), (r + 1) * 0.62 * math.sin(a), top(a) + 2.5), (4.6, 4.6, 4.6), ruby if i == 0 else gold())
    for i in range(10):
        a = -math.pi / 2 + math.tau * i / 10
        big = i % 2 == 0
        ball(((r + 1.6) * math.cos(a), (r + 1.6) * 0.62 * math.sin(a), low + 5.5),
             (5.2, 3, 4.2) if big else (2.8, 2.2, 2.8), ruby if big else blue, turn=(0, 0, math.degrees(a) + 90))
    for s in (-1, 1):
        cone((0, 0, -7), (s * 24, 0, -44), 0.8, 0.8, gold(), seg=6)


def SWORD():
    blade = material("blade", "#cfe0f2", metal=0.9, rough=0.18)
    grip = material("grip", "#7a4a28", rough=0.55)
    ruby = material("ruby", "#ff3b47", rough=0.08, coat=1)
    eyelet(gold())
    ball((0, 0, -10), (5.5, 5, 5.5), gold())
    ball((0, -4.6, -10), (2.6, 1.6, 2.6), ruby, seg=10, rings=6)
    cone((0, 0, -14), (0, 0, -30), 3.6, 3.6, grip, seg=14)
    for z in (-17, -21, -25, -29):
        torus((0, 0, z), 3.5, 0.9, gold(), turn=(0, 0, 0), seg=18, sides=6)
    block((0, 0, -34), (17, 4.5, 3.6), gold(), round_=2.2)
    for s in (-1, 1):
        ball((s * 18, 0, -33), (4.4, 4.4, 4.4), gold())
    ball((0, -4.8, -34), (3, 2, 3), ruby, seg=10, rings=6)
    bm = bmesh.new()

    def cross(z, w, d):
        return [bm.verts.new(p) for p in ((w, 0, z), (0, -d, z), (-w, 0, z), (0, d, z))]

    a, b, tip = cross(-37, 8.5, 3.2), cross(-86, 7, 2.6), bm.verts.new((0, 0, -101))
    for i in range(4):
        j = (i + 1) % 4
        bm.faces.new((a[i], a[j], b[j], b[i]))
        bm.faces.new((b[i], b[j], tip))
    bm.faces.new(a)
    from_bmesh(bm, blade, smooth=False)


def BEAR():
    fur = material("brown", "#b57a45", rough=0.6)
    soft = material("beige", "#f0d6ae", rough=0.6)
    black = material("black", "#121216", rough=0.15, coat=1)
    eyelet()
    for s in (-1, 1):
        ball((s * 25, 2, -23), (15, 9, 15), fur)
        ball((s * 25, -5.5, -23), (8, 3.5, 8), soft)
    ball((0, 0, -50), (34, 25, 31), fur)
    ball((0, -21, -60), (16, 10, 12), soft)
    ball((0, -31, -55), (6, 3.6, 4.2), black)
    block((0, -30.6, -61), (0.8, 0.8, 3.4), black, round_=0.3)
    torus((-2.9, -30, -64), 3, 0.7, black, seg=14, sides=6)
    torus((2.9, -30, -64), 3, 0.7, black, seg=14, sides=6)
    block((0, -30.2, -61.4), (6.5, 1, 2.6), soft, round_=0.6)
    for s in (-1, 1):
        eye(s * 14, -45, -23, 4.4)
        ball((s * 23, -18.5, -57), (5, 2.4, 3.4), material("blush", "#e89aa6", rough=0.6), turn=(0, 0, s * 35), seg=10, rings=6)


def XMAS_BALL():
    glass = material("bauble", "#d8263c", metal=0.35, rough=0.12, coat=1)
    white = material("snow", "#f4f8ff", rough=0.4)
    eyelet(gold())
    cone((0, 0, -8), (0, 0, -19), 9, 9, gold(), seg=20, bevel=1.5)
    ball((0, 0, -50), (33, 33, 33), glass, seg=24, rings=16)
    torus((0, 0, -50), 33, 2.2, white, turn=(0, 0, 0), seg=40)
    for k in range(6):  # a snowflake on the front
        a = math.radians(60 * k)
        cone((0, -33.5, -50), (math.cos(a) * 15, -30, -50 + math.sin(a) * 15), 1.4, 1.2, white, seg=6)
        ball((math.cos(a) * 15, -30, -50 + math.sin(a) * 15), (2.4, 1.8, 2.4), white, seg=8, rings=6)


def SNOWMAN():
    snow = material("snow", "#f4f8ff", rough=0.45, coat=0.3)
    coal = material("black", "#121216", rough=0.3)
    carrot = material("carrot", "#ff8a1f", rough=0.4)
    scarf = material("scarf", "#2f9e4f", rough=0.6)
    hat = material("hat", "#23232c", rough=0.4)
    eyelet()
    cone((0, 0, -9), (0, 0, -22), 11, 11, hat, seg=18, bevel=1.5)
    cone((0, 0, -21), (0, 0, -25), 18, 18, hat, seg=22, bevel=1)
    torus((0, 0, -20), 11.3, 2, material("red", "#e8294a", rough=0.4), turn=(0, 0, 0), seg=24)
    ball((0, 0, -38), (19, 17, 17), snow)
    ball((0, 0, -72), (27, 23, 25), snow)
    torus((0, 0, -52), 14, 4.5, scarf, turn=(0, 0, 0), seg=28)
    block((11, -17, -62), (4.5, 2.5, 11), scarf, turn=(0, -12, 0), round_=2)
    for s in (-1, 1):
        ball((s * 7, -16, -35), (2.8, 2, 3.2), coal, seg=10, rings=6)
    cone((0, -15, -41), (3, -33, -43), 3.6, 0.4, carrot, seg=10)
    for z in (-66, -76):
        ball((0, -23, z), (3, 2, 3), coal, seg=10, rings=6)


def GIFT():
    box = material("box", "#e0324a", rough=0.3, coat=0.7)
    ribbon = material("ribbon", "#ffcf4a", metal=0.5, rough=0.3)
    eyelet(gold())
    cone((0, 0, -8), (0, 0, -20), 1.2, 1.2, gold(), seg=8)
    block((0, 0, -58), (28, 22, 25), box, round_=4)
    block((0, 0, -33), (31, 25, 6), box, round_=2.5)
    block((0, 0, -58), (6, 22.8, 25.8), ribbon, round_=1)
    block((0, 0, -58), (28.8, 6, 25.8), ribbon, round_=1)
    for s in (-1, 1):
        o = torus((s * 10, -4, -22), 7.5, 3, ribbon, turn=(90, s * 28, 0), seg=24)
        o.scale = (1.25, 0.8, 1)
        block((s * 7, -24, -37), (3.5, 1.2, 9), ribbon, turn=(0, -s * 30, 0), round_=1)
    ball((0, -5, -25), (5, 5, 5), ribbon)


def GOLD_CAT():
    CAT()
    # the same cat, cast in gold with emerald eyes
    swap = {"fur": gold(), "muzzle": material("pale_gold", "#ffdf8a", metal=0.7, rough=0.3),
            "whisker": material("pale_gold", "#ffdf8a", metal=0.7, rough=0.3),
            "pink": material("ruby", "#ff3b47", rough=0.08, coat=1),
            "iris": material("emerald", "#18c77a", metal=0.3, rough=0.05, coat=1)}
    recolor(swap)


def GLOW_SKULL():
    SKULL()
    swap = {"bone": material("glowbone", "#a8ffd0", rough=0.35, coat=0.4, glow=1.1),
            "ruby": material("glowfire", "#eaffff", rough=0.1, glow=3.0)}
    recolor(swap)


def recolor(swap):
    for o in bpy.context.scene.objects:
        if o.type == "MESH":
            for i, m in enumerate(o.data.materials):
                if m.name in swap:
                    o.data.materials[i] = swap[m.name]


def half_heart(side):
    """Half of a heart broken in two; side -1 is the left one."""
    mat = material("half" if side < 0 else "half2", "#e8294a" if side < 0 else "#ff6f9a", rough=0.18, coat=1)
    full = heart_outline(72, 72)
    top, bottom = max(z for x, z in full if abs(x) < 2 and z > 0), min(z for x, z in full)
    curve = [(x, z) for x, z in full if x * side > 1.5]
    curve.sort(key=lambda p: math.atan2(p[0] * side, p[1]))  # from the notch round to the point
    crack = [(0, bottom), (side * -8, bottom + 14), (side * 5, bottom + 26), (side * -8, bottom + 38), (0, top)]
    outline = [(0, top)] + curve + crack[:-1]
    middle = side * 17
    silver = steel() if side < 0 else gold()
    eyelet(silver)
    puffy([(x - middle, z) for x, z in outline], 13, mat, at=(0, 0, -36), flat=0.75)


def HEART_LEFT():
    half_heart(-1)


def HEART_RIGHT():
    half_heart(1)


def half_shape(full, side, mat, at, silver):
    """Half of any outline, broken along a zigzag crack; side -1 is the left one. The two halves of a pair hang from the
    same spot and fit together when put side by side."""
    top, bottom = max(z for x, z in full if abs(x) < 2 and z > 0), min(z for x, z in full)
    curve = [(x, z) for x, z in full if x * side > 1.5]
    curve.sort(key=lambda p: math.atan2(p[0] * side, p[1]))  # from the notch round to the point
    unit = (top - bottom) / 72
    crack = [(0, bottom), (side * -8 * unit, bottom + 14 * unit), (side * 5 * unit, bottom + 26 * unit),
             (side * -8 * unit, bottom + 38 * unit), (0, top)]
    outline = [(0, top)] + curve + crack[:-1]
    middle = side * max(abs(x) for x, z in full) / 2
    eyelet(silver)
    puffy([(x - middle, z) for x, z in outline], 13, mat, at=at, flat=0.75)


def star_outline():
    points = []
    for i in range(10):
        a = math.radians(90 + 36 * i)
        r = 42 if i % 2 == 0 else 20
        points.append((r * math.cos(a), r * math.sin(a)))
    return [(p[0] + (q[0] - p[0]) * k / 4, p[1] + (q[1] - p[1]) * k / 4)
            for p, q in zip(points, points[1:] + points[:1]) for k in range(4)]


def disc_outline(r, n=64):
    return [(r * math.sin(math.tau * i / n), r * math.cos(math.tau * i / n)) for i in range(n)]


def STAR_LEFT():
    half_shape(star_outline(), -1, material("star_l", "#ffc233", metal=0.8, rough=0.3), (0, 0, -48), steel())


def STAR_RIGHT():
    half_shape(star_outline(), 1, material("star_r", "#e4e8f4", metal=0.85, rough=0.28), (0, 0, -48), gold())


def SUN_HALF():
    half_shape(disc_outline(36), -1, material("sun", "#ff9f1c", rough=0.2, coat=1), (0, 0, -42), steel())


def MOON_HALF():
    half_shape(disc_outline(36), 1, material("moon", "#6c7be0", rough=0.2, coat=1), (0, 0, -42), gold())


# ---- headphones ----
# Laid out round a head: x to the player's left, -y the face, z up from the chin; ten units to a skin pixel. The head is
# 80 wide and its second skin layer 90. What is worn is set a little into the head, so that it does not float beside it:
# ear is how far the two are from the middle.

def vox(at, half, mat):
    """A box with sharp edges: the headphones are built of cubes, like everything else in the game."""
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=2)
    bmesh.ops.scale(bm, vec=half, verts=bm.verts)
    o = from_bmesh(bm, mat, smooth=False)
    o.location = at
    return o


def stem_buds(ear, shell, dark, tip, stem, blade=False):
    for s in (-1, 1):
        x = s * ear
        vox((x + s * 2, 0, 40), (6, 8, 8), shell)
        vox((x - s * 4, -2, 40), (3, 5, 5), tip)
        vox((x + s * 8.5, -1, 41), (1, 4, 4), dark)
        # The stem goes down and forwards in two steps.
        half = stem / 4
        vox((x + s * 3, -3, 36 - half), (3, 3, half + 1), shell)
        vox((x + s * 3, -6, 36 - 3 * half), (2 if blade else 3, 3, half), shell)
        if blade:
            vox((x + s * 5.4, -6, 36 - 2 * half), (0.6, 1, half), dark)
        vox((x + s * 3, -6, 34 - 4 * half), (3, 3, 2), steel())


def WIRED(ear):
    # the wire is drawn by the game, from under the stems to the pocket
    white = material("white", "#f5f6f8", rough=0.5)
    stem_buds(ear, white, material("grille", "#3a3d45", rough=0.5), white, 24)


def cable(ear):
    """The wire of the wired pair, for its picture alone."""
    white = material("white", "#f5f6f8", rough=0.5)
    for s in (-1, 1):
        x = s * (ear + 3)
        vox((x, -6, 4), (1.3, 1.3, 7), white)
        vox((x / 2, -6, -2), (abs(x) / 2 + 1.3, 1.3, 1.3), white)
    vox((0, -6, -13), (1.3, 1.3, 12), white)


def UPODS(ear):
    white = material("white", "#f5f6f8", rough=0.5)
    stem_buds(ear, white, material("grille", "#3a3d45", rough=0.5), white, 24)


def UPODS_PRO2(ear):
    white = material("white", "#f5f6f8", rough=0.5)
    stem_buds(ear, white, material("black", "#121216", rough=0.4),
              material("silicone", "#c9ccd4", rough=0.7), 16)


def BUDS3(ear):
    silver = material("silver3", "#b9c0cc", metal=0.75, rough=0.4)
    stem_buds(ear, silver, material("black", "#121216", rough=0.4),
              material("silicone", "#d9dbe0", rough=0.7), 24, blade=True)


def GOOZLE_BUDS(ear):
    shell = material("hazel", "#7d9477", rough=0.5)
    face = material("porcelain", "#f2ece0", rough=0.45)
    for s in (-1, 1):
        x = s * ear
        vox((x + s * 2, 0, 40), (6, 10, 10), shell)
        vox((x + s * 8.5, 0, 40), (1.5, 7, 7), face)
        vox((x + s * 2, 6, 52), (3, 3, 2), shell)
        vox((x + s * 2, 2, 56), (3, 3, 2), shell)


def UPODS_MAX(ear, worn=False):
    shell = material("space", "#8fa7c4", metal=0.7, rough=0.45)
    cushion = material("cushion", "#4a5670", rough=0.8)
    band = material("band", "#c9d4e6", rough=0.6)
    top = ear + 2
    for s in (-1, 1):
        x = s * (ear + 3)
        vox((x, 0, 40), (7, 18, 22), shell)
        vox((x - s * 9, 0, 40), (3, 15, 19), cushion)
        vox((x + s * 7, -7, 59), (2, 3, 3), steel())
        vox((x + s * 1, 0, 68), (2.5, 3, 7), steel())
        if worn:
            vox((s * (top - 2), 0, 81), (4, 5, 7), band)
        else:
            vox((s * (top - 2), 0, 82), (4, 5, 9), band)
            vox((s * (top - 10), 0, 93), (6, 5, 4), band)
    # On a head the band lies flat on its square top; alone it is a stepped arch.
    if worn:
        vox((0, 0, 87), (top - 6, 5, 4), band)
    else:
        vox((0, 0, 99), (top - 16, 5, 4), band)


CHARMS = [HEART, STAR, CAT, CLOVER, GEM, SKULL, MOON, KEY, MUSHROOM, PAW, FLOWER, CROWN, SWORD, BEAR,
          XMAS_BALL, SNOWMAN, GIFT, GOLD_CAT, GLOW_SKULL, HEART_LEFT, HEART_RIGHT, STAR_LEFT, STAR_RIGHT, SUN_HALF, MOON_HALF]
# name, how far from the middle of the head each side sits, and how wide the picture of them alone is
BUDS = [(WIRED, 41, 70), (UPODS, 41, 70), (UPODS_PRO2, 41, 62), (UPODS_MAX, 43, 150), (BUDS3, 41, 70), (GOOZLE_BUDS, 41, 62)]


# ---- out ----

def clear():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    MATERIALS.clear()
    GLOSS.clear()


def export(name, folder=MESHES):
    """Triangles as x, y, z (shorts, hundredths of a unit), normal (bytes) and colour (bytes), in the game's axes:
    x right, y up, z towards the eye."""
    deps = bpy.context.evaluated_depsgraph_get()
    data = bytearray()
    count = 0
    glow = Vector((-0.45, -0.75, 0.55)).normalized()  # where the baked glint comes from
    for o in bpy.context.scene.objects:
        if o.type != "MESH":
            continue
        e = o.evaluated_get(deps)
        mesh = e.to_mesh()
        mesh.calc_loop_triangles()
        normals = mesh.corner_normals
        turn = e.matrix_world.to_3x3().inverted_safe().transposed()
        mirrored = e.matrix_world.determinant() < 0
        for t in mesh.loop_triangles:
            rgb, metal, shine = GLOSS[mesh.materials[t.material_index].name]
            corners = list(zip(t.vertices, t.loops))
            if mirrored:
                corners.reverse()
            for vertex, loop in corners:
                p = e.matrix_world @ mesh.vertices[vertex].co
                n = (turn @ Vector(normals[loop].vector)).normalized()
                glint = max(0.0, n.dot(glow)) ** (6 + 30 * shine) * (0.25 + 0.55 * shine)
                shade = 1 - 0.28 * metal * (1 - max(0.0, n.dot(glow)))  # metal is darker where it turns away
                color = [min(255, max(0, round(255 * (c * shade + (1 - c * shade) * glint)))) for c in rgb]
                data += struct.pack(">3h3b3B", *(round(v * 100) for v in (p.x, p.z, -p.y)),
                                    *(round(v * 127) for v in (n.x, n.z, -n.y)), *color)
            count += 3
        e.to_mesh_clear()
    os.makedirs(folder, exist_ok=True)
    with open(os.path.join(folder, name + ".bin"), "wb") as f:
        f.write(struct.pack(">i", count) + data)
    return count // 3


def render(name, folder=PICTURES, frame=FRAME, middle=ABOVE - FRAME / 2):
    scene = bpy.context.scene
    # turned a little, so that it is seen to be solid
    spin = Matrix.Rotation(math.radians(16), 4, "Z")
    bpy.context.view_layer.update()
    for o in list(scene.objects):
        if o.type == "MESH":
            o.matrix_world = spin @ o.matrix_world
    camera = bpy.data.cameras.new("camera")
    camera.type, camera.ortho_scale = "ORTHO", frame
    cam = bpy.data.objects.new("camera", camera)
    cam.location, cam.rotation_euler = (0, -400, middle), (math.radians(90), 0, 0)
    scene.collection.objects.link(cam)
    scene.camera = cam
    for direction, strength, angle in (((-0.5, -0.7, 0.6), 3.0, 25), ((0.8, -0.5, 0.1), 1.0, 60), ((0.2, 0.7, 0.8), 2.2, 10)):
        sun = bpy.data.lights.new("sun", "SUN")
        sun.energy, sun.angle = strength, math.radians(angle)
        o = bpy.data.objects.new("sun", sun)
        o.rotation_euler = Vector(direction).normalized().to_track_quat("Z", "Y").to_euler()
        scene.collection.objects.link(o)
    world = bpy.data.worlds.new("world")
    scene.world = world
    world.use_nodes = True
    back = world.node_tree.nodes["Background"]
    back.inputs["Color"].default_value = (0.55, 0.6, 0.7, 1)
    back.inputs["Strength"].default_value = 0.8
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 96
    scene.cycles.use_denoising = True
    scene.render.film_transparent = True
    scene.view_settings.view_transform = "Standard"
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    os.makedirs(folder, exist_ok=True)
    # Two sizes: the game does not average pixels away when it draws a picture small.
    for suffix, pixels in (("", PIXELS), ("_small", SMALL)):
        scene.render.resolution_x = scene.render.resolution_y = pixels
        scene.render.filepath = os.path.join(folder, name + suffix + ".png")
        bpy.ops.render.render(write_still=True)


def main():
    wanted = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    for make in CHARMS:
        name = make.__name__
        if wanted and name not in wanted:
            continue
        clear()
        make()
        seat()
        triangles = export(name.lower())
        render(name.lower())
        print("CHARM", name, triangles, "triangles")
    for make, ear, wide in BUDS:
        name = make.__name__
        if wanted and name not in wanted:
            continue
        big = make is UPODS_MAX
        clear()
        make(ear, worn=True) if big else make(ear)
        triangles = export(name.lower(), os.path.join(ROOT, "buds"))
        # Alone, the two are brought close together.
        clear()
        make(47 if big else wide * 0.2)
        if make is WIRED:
            cable(wide * 0.2)
        render(name.lower(), os.path.join(ROOT, "textures", "buds"), 96 if make is WIRED else wide, 55 if big else 20 if make is WIRED else 33)
        print("BUDS", name, triangles, "triangles")


main()
