"""Builds the wings, the feather and the sunburst crown of the level up effect.

    blender -b --factory-startup --python tools/client/build_level_up_fx.py [-- --preview=DIR]

Writes into clients/godot/src/Game/VFX/LevelUp/Models. All are drawn as light, so they carry no material and no
texture: the shaders beside them read the UV and, for the wings, where each feather is hinged (UV2) and which one it is
(vertex colour). Everything faces -Y here, which is +Z in Godot, and is seen from the front only.
"""
import math
import random
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import Vector

REPO_ROOT = Path(__file__).resolve().parents[2]
OUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "VFX" / "LevelUp" / "Models"

FEATHER_STEPS = 9
VANES = (-0.42, 0.0, 0.58)  # the leading vane of a flight feather is the narrow one


def lerp(a, b, t):
    return a + (b - a) * t


def curve(points, t):
    """Smooth through (t, value) points."""
    for (t0, v0), (t1, v1) in zip(points, points[1:]):
        if t <= t1:
            share = (t - t0) / (t1 - t0)
            return lerp(v0, v1, share * share * (3 - 2 * share) * 0.5 + share * 0.5)
    return points[-1][1]


def bezier(p0, p1, p2, p3, t):
    s = 1 - t
    return p0 * s ** 3 + p1 * 3 * s * s * t + p2 * 3 * s * t * t + p3 * t ** 3


# ---------------------------------------------------------------------------------------------------------- feathers

class FeatherMesh:
    """Feathers as strips of three vertices, with UV: x across, y from root to tip."""

    def __init__(self):
        self.verts, self.faces, self.uv, self.hinge, self.colour = [], [], [], [], []

    def feather(self, root, angle, length, width, curl, depth, order=0.0, layer=0.0, pointed=0.65, side=1.0, bow=0.0):
        """side -1 mirrors it for the other wing. The angle is in radians, counted from +X towards +Z."""
        tint = random.random()
        first = len(self.verts)
        at = Vector(root)
        for step in range(FEATHER_STEPS + 1):
            along = step / FEATHER_STEPS
            turned = angle + curl * along ** 1.4
            forward = Vector((math.cos(turned), math.sin(turned)))
            across = Vector((-forward.y, forward.x))
            half = width * max(math.sin(math.pi * min(along * 0.985 + 0.015, 1.0) ** pointed), 0.0) ** 0.62
            for vane in VANES:
                p = at + across * half * vane * -1.0
                # Arched across and along, so light runs over it.
                back = depth + abs(vane) * width * 0.35 + bow * math.sin(along * math.pi)
                self.verts.append((p.x * side, back, p.y))
                self.uv.append((vane - VANES[0], along))
                self.hinge.append((root[0] * side, root[1]))
                self.colour.append((order, layer, tint, 1.0))
            at += forward * length / FEATHER_STEPS
        for step in range(FEATHER_STEPS):
            for column in range(2):
                a = first + step * 3 + column
                quad = (a, a + 1, a + 4, a + 3)
                self.faces.append(quad if side > 0 else quad[::-1])

    def tube(self, points, radii, depth, side, ring=8):
        """The arm of the wing. It hinges at the shoulder, so it only folds with the whole wing."""
        first = len(self.verts)
        for index, (p, r) in enumerate(zip(points, radii)):
            ahead = points[min(index + 1, len(points) - 1)] - points[max(index - 1, 0)]
            across = Vector((-ahead.y, ahead.x)).normalized()
            along = index / (len(points) - 1)
            for corner in range(ring):
                a = corner / ring * math.tau
                q = p + across * r * math.cos(a)
                self.verts.append((q.x * side, depth + r * math.sin(a), q.y))
                self.uv.append((0.5 + 0.3 * math.cos(a), along * 0.25))
                self.hinge.append((q.x * side, q.y))
                self.colour.append((along, 1.0, 0.5, 1.0))
        for index in range(len(points) - 1):
            for corner in range(ring):
                a, b = first + index * ring + corner, first + index * ring + (corner + 1) % ring
                quad = (a, b, b + ring, a + ring)
                self.faces.append(quad if side < 0 else quad[::-1])

    def to_object(self, name):
        mesh = bpy.data.meshes.new(name)
        mesh.from_pydata(self.verts, [], self.faces)
        for layer_name, values in (("UVMap", self.uv), ("Hinge", self.hinge)):
            layer = mesh.uv_layers.new(name=layer_name)
            for loop in mesh.loops:
                layer.data[loop.index].uv = values[loop.vertex_index]
        order = mesh.color_attributes.new("Order", "FLOAT_COLOR", "POINT")
        for index, value in enumerate(self.colour):
            order.data[index].color = value
        mesh.color_attributes.active_color = order
        mesh.shade_smooth()
        return link(bpy.data.objects.new(name, mesh))


# ------------------------------------------------------------------------------------------------------------- wings

# A raised wing, shoulder at the origin, about one metre from shoulder to the furthest tip.
ARM = [Vector(p) for p in ((0.035, 0.0), (0.10, 0.30), (0.26, 0.50), (0.52, 0.55))]
ANGLES = [(0.0, -98.0), (0.35, -74.0), (0.7, -38.0), (0.88, -4.0), (1.0, 34.0)]
LENGTHS = [(0.0, 0.26), (0.35, 0.40), (0.7, 0.62), (0.9, 0.74), (1.0, 0.72)]


def add_wing(mesh, side):
    random.seed(7)

    def row(count, start, end, length_share, width, depth, layer, curl, set_back):
        for index in range(count):
            # Denser towards the hand, where the fan spreads widest.
            t = lerp(start, end, (index / (count - 1)) ** 0.8)
            root = bezier(*ARM, t)
            angle = math.radians(curve(ANGLES, t) + random.uniform(-2.0, 2.0))
            root = root + Vector((math.cos(angle), math.sin(angle))) * set_back
            length = curve(LENGTHS, t) * length_share * random.uniform(0.95, 1.05)
            mesh.feather((root.x, root.y), angle, length, width * lerp(0.85, 1.1, t), math.radians(curl) * lerp(0.6, 1.0, t),
                         depth - 0.0012 * index, order=t, layer=layer, side=side, bow=0.03 * length_share)

    row(21, 0.04, 1.0, 1.0, 0.105, 0.045, 0.0, 22.0, 0.0)
    row(17, 0.02, 0.97, 0.56, 0.095, 0.0, 0.4, 16.0, 0.0)
    row(16, 0.0, 0.95, 0.30, 0.08, -0.035, 0.75, 10.0, -0.005)
    steps = 14
    points = [bezier(*ARM, i / steps) for i in range(steps + 1)]
    radii = [lerp(0.034, 0.013, i / steps) * (0.55 if i == 0 else 1.0) for i in range(steps + 1)]
    mesh.tube(points, radii, -0.03, side)


def build_wings():
    mesh = FeatherMesh()
    add_wing(mesh, 1.0)
    add_wing(mesh, -1.0)
    return mesh.to_object("wings")


def build_feather():
    """One metre long and centred, so a particle turns around its middle."""
    random.seed(3)
    mesh = FeatherMesh()
    mesh.feather((-0.49, -0.04), math.radians(-12.0), 1.0, 0.23, math.radians(34.0), 0.0, pointed=0.85, bow=-0.10)
    return mesh.to_object("feather")


# ------------------------------------------------------------------------------------------------------------- crown

CROWN_REACH = math.radians(100.0)  # how far the rays come down on each side, from the top
CROWN_RAYS = 11                    # long and short in turn, a long one in the middle
CROWN_FOOT = 0.72                  # where the rays start, so the head covers their feet. light_crown.gdshader has it too


def ray(bm, uv, out, length, half_width):
    """A blade with a ridge down its front, so one half is lit and the other shaded, which reads from far away."""
    across = Vector((out.z, 0, -out.x))
    front = Vector((0, -1, 0))
    stations = [(0.0, 0.05, 0.0), (0.36, 1.0, 0.36), (1.0, 0.03, 1.0)]  # share of length, of width, UV.y
    rings = [[bm.verts.new(out * (CROWN_FOOT + length * along) + across * half_width * wide * x + front * half_width * wide * 0.7 * y)
              for x, y in ((1, 0), (0, 1), (-1, 0), (0, -1))] for along, wide, _ in stations]
    for index, (one, two) in enumerate(zip(rings, rings[1:])):
        for c in range(4):
            face = bm.faces.new((one[c], one[(c + 1) % 4], two[(c + 1) % 4], two[c]))
            face.smooth = False
            for loop, station in zip(face.loops, (index, index, index + 1, index + 1)):
                loop[uv].uv = (0.5, stations[station][2])


def build_crown():
    """Loose rays around the origin, pointed at both ends. The shader fans them out from the top, so they need no hinges.
    UV.y runs from 0 at the foot to 1 at the tip of a ray."""
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")
    for index in range(CROWN_RAYS):
        share = index / (CROWN_RAYS - 1) * 2 - 1
        angle = share * CROWN_REACH
        is_long = index % 2 == (CROWN_RAYS // 2) % 2
        ray(bm, uv, Vector((math.sin(angle), 0, math.cos(angle))), (2.4 if is_long else 1.5) * lerp(1.0, 0.85, share * share),
            0.21 if is_long else 0.165)

    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new("crown")
    bm.to_mesh(mesh)
    bm.free()
    return link(bpy.data.objects.new("crown", mesh))


# ------------------------------------------------------------------------------------------------------------ output

def link(obj):
    bpy.context.scene.collection.objects.link(obj)
    return obj


def export(obj):
    for other in bpy.context.scene.objects:
        other.select_set(other == obj)
    bpy.ops.export_scene.gltf(filepath=str(OUT / f"{obj.name}.glb"), use_selection=True, export_materials="NONE",
                              export_vertex_color="ACTIVE", export_animations=False)
    print(obj.name, len(obj.data.vertices), "vertices", sum(len(p.vertices) - 2 for p in obj.data.polygons), "triangles")


def preview(obj, folder):
    scene = bpy.context.scene
    for other in scene.objects:
        other.hide_render = other != obj and other.type == "MESH"
    corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
    middle = sum(corners, Vector()) / 8
    camera = bpy.data.objects.new("camera", bpy.data.cameras.new("camera"))
    link(camera)
    camera.data.type = "ORTHO"
    camera.data.ortho_scale = max(max(c.x for c in corners) - min(c.x for c in corners), (max(c.z for c in corners) - min(c.z for c in corners)) * 11 / 9) * 1.08
    camera.location = middle + Vector((0, -5, 0))
    camera.rotation_euler = (math.pi / 2, 0, 0)
    scene.camera = camera
    scene.render.engine = "BLENDER_WORKBENCH"
    scene.display.shading.show_cavity = True
    scene.render.resolution_x, scene.render.resolution_y = 1100, 900
    scene.render.filepath = str(Path(folder) / f"{obj.name}.png")
    bpy.ops.render.render(write_still=True)


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    if bpy.context.scene.world is None:
        bpy.context.scene.world = bpy.data.worlds.new("World")
    OUT.mkdir(parents=True, exist_ok=True)
    folder = next((a.split("=", 1)[1] for a in sys.argv if a.startswith("--preview=")), None)
    for build in (build_wings, build_feather, build_crown):
        obj = build()
        export(obj)
        if folder:
            preview(obj, folder)


main()
