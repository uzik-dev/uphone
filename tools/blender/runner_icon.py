"""The figure of the Block Surfers icon, ray traced over nothing: our own blocky runner in an orange cap and a violet
hoodie leaning on a glowing board, with an emerald. tools/make_runner_icon.py lays it on the tiles. Run:
blender -b -P tools/blender/runner_icon.py -- <out.png>"""
import math
import sys

import bpy
from mathutils import Matrix, Vector

OUT = sys.argv[sys.argv.index("--") + 1]


def linear(text):
    return tuple(((c / 255) / 12.92 if c / 255 <= 0.04045 else (((c / 255) + 0.055) / 1.055) ** 2.4)
                 for c in (int(text[i:i + 2], 16) for i in (0, 2, 4)))


bpy.ops.wm.read_factory_settings(use_empty=True)
S = bpy.context.scene
MATERIALS = {}


def material(rgb, glow=0.0, rough=0.5):
    key = (rgb, glow, rough)
    if key not in MATERIALS:
        m = bpy.data.materials.new(rgb)
        m.use_nodes = True
        b = m.node_tree.nodes["Principled BSDF"]
        b.inputs["Base Color"].default_value = (*linear(rgb), 1)
        b.inputs["Roughness"].default_value = rough
        if glow:
            b.inputs["Emission Color"].default_value = (*linear(rgb), 1)
            b.inputs["Emission Strength"].default_value = glow
        MATERIALS[key] = m
    return MATERIALS[key]


def box(centre, size, rgb, turn=Matrix.Identity(4), glow=0.0, bevel=0.09, rough=0.5):
    bpy.ops.mesh.primitive_cube_add(size=1)
    o = bpy.context.active_object
    o.data.transform(Matrix.Diagonal((*size, 1)))
    o.matrix_world = turn @ Matrix.Translation(centre)
    o.data.materials.append(material(rgb, glow, rough))
    mod = o.modifiers.new("bevel", "BEVEL")
    mod.width, mod.segments = bevel, 3
    return o


def about(point, x=0.0, y=0.0, z=0.0):
    """A turn about a point."""
    turn = Matrix.Rotation(z, 4, "Z") @ Matrix.Rotation(y, 4, "Y") @ Matrix.Rotation(x, 4, "X")
    return Matrix.Translation(point) @ turn @ Matrix.Translation(-Vector(point))


# The runner faces -y, towards the camera; x is to the picture's right, z up. One unit is a skin pixel.
# Legs apart, knees to the sides.
for side in (-1, 1):
    hip = (side * 2.2, 0, 12)
    lean = about(hip, y=-side * 0.38, x=side * 0.22)
    box((side * 2.2, 0, 8), (3.9, 3.9, 8), "2b3150", lean)
    box((side * 2.2, -0.3, 2.6), (4.1, 4.8, 2.8), "f4f4f8", lean)
    box((side * 2.2, -0.4, 1.5), (4.3, 5.1, 0.9), "ff7a1a", lean)
body = about((0, 0, 12), x=0.14, y=-0.06)
box((0, 0, 18), (8.4, 4.6, 12), "7b3fe4", body)
box((0, -2.4, 15.4), (5.4, 0.5, 3.2), "6a31cc", body)
box((0, -2.4, 20.4), (8.5, 0.4, 1.6), "ffd23f", body)
for side, raised, forward in ((-1, 2.05, -0.2), (1, 1.15, -0.45)):
    shoulder = (side * 5.9, 0, 22.6)
    swing = body @ about(shoulder, y=-side * raised, x=forward)
    box((side * 6.1, 0, 19), (3.5, 3.8, 8), "7b3fe4", swing)
    box((side * 6.1, 0, 13.8), (3.3, 3.6, 3), "c98a5e", swing)
head = body @ about((0, 0, 24), z=-0.22, y=0.09)
box((0, 0, 28.5), (9, 8.6, 9), "c98a5e", head)
box((0, 0.5, 30.6), (9.6, 9.2, 5.4), "3a2417", head)
box((0, 0, 33.4), (9.9, 9.6, 2.8), "ff7a1a", head)
box((0, -6.2, 32.6), (8.2, 3.6, 0.8), "ff7a1a", head)
box((0, -4.9, 33.6), (2.6, 0.3, 1.4), "ffffff", head)
for x in (-2.1, 2.1):
    box((x, -4.4, 28.6), (1.9, 0.4, 2.1), "ffffff", head, bevel=0.03)
    box((x + 0.35, -4.65, 28.4), (1.05, 0.3, 1.6), "1d1b2a", head, bevel=0.03)
box((0.2, -4.4, 25.9), (3.4, 0.4, 0.8), "6d2f2a", head, bevel=0.03)

# The board and the light under it.
deck = about((0, 0, 0), y=-0.05)
box((0, -0.5, -0.9), (19, 8, 1.6), "1d1b2a", deck, bevel=0.6)
box((0, -0.5, 0.05), (16.6, 6.6, 0.5), "ff7a1a", deck, bevel=0.2)
box((0, -0.5, -1.95), (15.5, 6, 0.7), "46e0ff", deck, glow=5, bevel=0.3)
for x, z, size in ((-11.6, -1.5, 1.6), (-13.8, 0.4, 1.0), (11.4, -2.6, 1.2)):
    box((x, 0, z), (size, size, size), "46e0ff", about((x, 0, z), y=0.7), glow=4)

# An emerald by the raised hand's side: a stretched block on its corner.
gem = Matrix.Translation((11.4, -2, 29)) @ Matrix.Rotation(math.radians(45), 4, "Y") @ Matrix.Translation((-11.4, 2, -29))
box((11.4, -2, 29), (4.2, 2.4, 4.2), "0fbf55", gem, glow=0.12, bevel=0.9, rough=0.15)

world = bpy.data.worlds.new("w")
S.world = world
world.use_nodes = True
bg = world.node_tree.nodes["Background"]
bg.inputs["Color"].default_value = (*linear("b98cd8"), 1)
bg.inputs["Strength"].default_value = 0.7


def sun(direction, energy, rgb, angle=12):
    light = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
    light.data.energy, light.data.color, light.data.angle = energy, linear(rgb), math.radians(angle)
    light.rotation_euler = Vector(direction).normalized().to_track_quat("Z", "Y").to_euler()
    S.collection.objects.link(light)


sun((-0.55, -0.7, 0.6), 3.4, "fff0d8")
sun((0.9, 0.5, 0.35), 4.5, "ff9a5c", 4)  # the rim of the sunset
sun((-0.7, 0.6, 0.1), 2.0, "46e0ff", 4)

cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
cam.data.lens = 90
target = Vector((0, 0, 16.6))
cam.location = target + Vector((0.12, -1, 0.14)).normalized() * 108
cam.rotation_euler = (cam.location - target).to_track_quat("Z", "Y").to_euler()
S.collection.objects.link(cam)
S.camera = cam

S.render.engine = "CYCLES"
S.cycles.samples = 96
S.cycles.use_denoising = True
S.render.resolution_x = S.render.resolution_y = 768
S.render.film_transparent = True
S.render.image_settings.file_format = "PNG"
S.render.image_settings.color_mode = "RGBA"
S.view_settings.view_transform = "AgX"
S.view_settings.look = "AgX - Medium High Contrast"
S.render.filepath = OUT
bpy.ops.render.render(write_still=True)
