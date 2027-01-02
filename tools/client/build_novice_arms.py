"""Builds the novice knife and the novice shield, coloured from the equipment palette.

    blender -b --factory-startup --python tools/client/build_novice_arms.py

Writes 81_novice_knife.glb and 115_novice_shield.glb to clients/godot/src/Game/Item/Equipment/. The shapes are measured
off bestia-assets/master/gear/novice_set/ref/knife_shield_sheet.png. One mesh each, one material named `equipment`,
flat shaded. The origin is the middle of the grip, which runs along +Z here and +Y in Godot.
"""
import math
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import Matrix, Vector

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_equipment_palette as palette  # noqa: E402
from build_sword import equipment_material  # noqa: E402
from clothkit import REPO_ROOT, report  # noqa: E402

OUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "Item" / "Equipment"


class Builder:
    """Faces get their outward side from a hint, so every part can be written in any vertex order."""

    def __init__(self):
        self.bm = bmesh.new()
        self.uv = self.bm.loops.layers.uv.new("UVMap")

    def face(self, coords, colour, outward, shade=0.5):
        """`shade` is one number, or one for each corner."""
        shades = shade if isinstance(shade, (list, tuple)) else [shade] * len(coords)
        f = self.bm.faces.new([self.bm.verts.new(c) for c in coords])
        for loop, s in zip(f.loops, shades):
            loop[self.uv].uv = palette.uv(colour, s)
        f.normal_update()
        if f.normal.dot(outward) < 0:
            f.normal_flip()

    def tube(self, rings, colour, shade=0.5, caps=(True, True)):
        """Joins rings of equally many points. Each ring has its own shade, if `shade` is a list."""
        shades = shade if isinstance(shade, (list, tuple)) else [shade] * len(rings)
        middles = [sum(ring, Vector()) / len(ring) for ring in rings]
        for k in range(len(rings) - 1):
            middle = (middles[k] + middles[k + 1]) / 2
            for i in range(len(rings[k])):
                j = (i + 1) % len(rings[k])
                corners = [rings[k][i], rings[k][j], rings[k + 1][j], rings[k + 1][i]]
                self.face(corners, colour, sum(corners, Vector()) / 4 - middle,
                          [shades[k], shades[k], shades[k + 1], shades[k + 1]])
        for wanted, end, next_to in zip(caps, (0, -1), (1, -2)):
            if wanted:
                self.face(rings[end], colour, middles[end] - middles[next_to], shades[end])

    def finish(self, name):
        bmesh.ops.remove_doubles(self.bm, verts=self.bm.verts, dist=1e-6)
        mesh = bpy.data.meshes.new(name)
        self.bm.to_mesh(mesh)
        self.bm.free()
        mesh.materials.append(equipment_material())
        model = bpy.data.objects.new(name, mesh)
        bpy.context.scene.collection.objects.link(model)
        return model


def rectangle(centre, half_x, half_y, chamfer=0.0):
    c = chamfer
    corners = [(half_x - c, -half_y), (half_x, -half_y + c), (half_x, half_y - c), (half_x - c, half_y),
               (-half_x + c, half_y), (-half_x, half_y - c), (-half_x, -half_y + c), (-half_x + c, -half_y)]
    return [centre + Vector((x, y, 0)) for x, y in corners]


# ---------------------------------------------------------------- knife: x is the width of the blade, y its thickness

KNIFE_SCALE = 0.35 / 509  # metres per pixel of the sheet: tip to pommel
GRIP_ROW, GRIP_COLUMN = 632, 142


def K(column, row, depth=0.0):
    return Vector(((column - GRIP_COLUMN) * KNIFE_SCALE, depth, (GRIP_ROW - row) * KNIFE_SCALE))


def knife():
    b = Builder()
    spine, thick = 186, 0.0055
    # Row by row from the guard to the tip: where the edge is, and where the ground bevel begins.
    rows = [(545, 91, 118), (400, 91, 121), (350, 99, 128), (305, 120, 144), (272, 148, 163)]
    for side in (-1, 1):
        out = Vector((0, side, 0))
        for (low, edge0, bevel0), (high, edge1, bevel1) in zip(rows, rows[1:]):
            up0, up1 = (545 - low) / 302, (545 - high) / 302
            b.face([K(edge0, low), K(bevel0, low, side * thick), K(bevel1, high, side * thick), K(edge1, high)], "silver",
                   out, 0.45 + 0.25 * up1)
            b.face([K(bevel0, low, side * thick), K(spine, low, side * thick), K(spine, high, side * thick),
                    K(bevel1, high, side * thick)], "steel", out, [0.22 + 0.2 * up0] * 2 + [0.22 + 0.2 * up1] * 2)
        row, edge, bevel = rows[-1]
        b.face([K(edge, row), K(bevel, row, side * thick), K(spine, 243)], "silver", out, 0.75)
        b.face([K(bevel, row, side * thick), K(spine, row, side * thick), K(spine, 243)], "steel", out, 0.45)
    b.face([K(spine, 545, -thick), K(spine, 545, thick), K(spine, 272, thick), K(spine, 272, -thick)], "steel",
           Vector((1, 0, 0)), 0.65)
    b.face([K(spine, 272, -thick), K(spine, 272, thick), K(spine, 243)], "steel", Vector((1, 0, 0)), 0.65)

    b.tube([rectangle(K(140, row), 64 * KNIFE_SCALE, 0.018, 0.004) for row in (563, 538)], "bronze", [0.35, 0.75])
    # Four wraps, each a little wider at its lower end, so the step between two reads as the seam.
    wraps = 4
    for i in range(wraps):
        top, bottom = (563 + 137 * k / wraps for k in (i, i + 1))
        b.tube([rectangle(K(142, bottom), 28 * KNIFE_SCALE, 0.0135, 0.006),
                rectangle(K(142, top), 24 * KNIFE_SCALE, 0.0115, 0.005)], "leather", [0.62, 0.3], caps=(True, False))
    rings = []
    for row, radius in ((700, 20), (710, 33), (727, 37), (743, 29), (752, 14)):
        rings.append([K(142, row) + Vector((math.cos(a), math.sin(a), 0)) * radius * KNIFE_SCALE
                      for a in (math.pi / 4 * k for k in range(8))])
    b.tube(rings, "iron", [0.95, 0.85, 0.65, 0.45, 0.35])
    return b.finish("NoviceKnife")


# ---------------------------------------------------------------- shield: round in x and z, built with its face to -y

RADIUS, RIM = 0.30, 0.048
SEGMENTS = 16
PLATE = 0.064   # from the middle of the grip to the back of the planks
THICK, DOME = 0.014, 0.022


def dome(x, z):
    """How far the planks bulge forwards."""
    return DOME * max(0.0, 1 - (x * x + z * z) / RADIUS ** 2)


def around(radius, depth, segments=SEGMENTS, centre=(0, 0)):
    turn = math.pi / segments
    return [Vector((centre[0] + radius * math.cos(2 * turn * i + turn), -depth, centre[1] + radius * math.sin(2 * turn * i + turn)))
            for i in range(segments)]


def planks(b):
    inner = RADIUS - RIM + 0.018  # the ends are hidden under the rim
    edges = [-0.158, -0.055, 0.058, 0.162]
    tints = [0.34, 0.56, 0.46, 0.60, 0.38]
    groove = 0.0035

    def at(x, share, front, sunk=0.0):
        z = share * math.sqrt(max(0.0, inner ** 2 - x * x))
        return Vector((x, -PLATE - (dome(x, z) + THICK - sunk if front else 0), z))
    for front in (True, False):
        way = Vector((0, -1 if front else 1, 0))
        shares = (-1, 0, 1) if front else (-1, 1)  # only the front bulges
        dim = 0.0 if front else -0.14
        for edge, side, tint in ((edges[0] - groove, -1, tints[0]), (edges[-1] + groove, 1, tints[-1])):
            bend = side * 0.222  # so that the outer planks follow the curve of the rim
            b.face([at(edge, -1, front), at(bend, -1, front), at(side * inner, 0, front), at(bend, 1, front), at(edge, 1, front)],
                   "pine", way, tint + dim)
        for left, right, tint in zip(edges, edges[1:], tints[1:]):
            for low, high in zip(shares, shares[1:]):
                worn = [tint + dim - 0.08 * abs(s) for s in (low, low, high, high)]
                b.face([at(left + groove, low, front), at(right - groove, low, front), at(right - groove, high, front),
                        at(left + groove, high, front)], "pine", way, worn)
        for x in edges:
            for low, high in zip(shares, shares[1:]):
                b.face([at(x - groove, low, front), at(x + groove, low, front), at(x + groove, high, front),
                        at(x - groove, high, front)], "wood_dark", way, 0.12)


def rim(b):
    back, face = PLATE - 0.008, PLATE + THICK + 0.010
    profile = [(RADIUS - RIM, PLATE + 0.002), (RADIUS - 0.004, back), (RADIUS, face - 0.003), (RADIUS - RIM, PLATE + THICK + 0.004)]
    shades = [0.4, 0.35, 0.6]
    rings = [around(r, d) for r, d in profile]
    for k, shade in enumerate(shades):
        for i in range(SEGMENTS):
            j = (i + 1) % SEGMENTS
            radial = (rings[0][i] + rings[0][j]).normalized()
            radial.y = 0
            across = profile[k + 1][0] - profile[k][0], profile[k + 1][1] - profile[k][1]
            out = radial * across[1] + Vector((0, across[0], 0))  # the profile runs round with the outside on its right
            b.face([rings[k][i], rings[k][j], rings[k + 1][j], rings[k + 1][i]], "iron", out,
                   shade + 0.07 * ((i * 7) % 3 - 1))
    for i in range(8):
        a = math.pi / 4 * i
        middle = (RADIUS - RIM / 2) * math.cos(a), (RADIUS - RIM / 2) * math.sin(a)
        corners = around(0.015, face - 0.006, 4, middle)
        tip = Vector((middle[0], -face - 0.007, middle[1]))
        for k in range(4):
            b.face([corners[k], corners[(k + 1) % 4], tip], "steel", corners[k] + corners[(k + 1) % 4] - 2 * tip + Vector((0, -0.05, 0)),
                   [0.3, 0.3, 0.85])


def boss(b):
    base = PLATE + THICK + DOME
    b.tube([around(r, d, 10) for r, d in ((0.106, base - 0.008), (0.088, base + 0.006))], "iron", [0.3, 0.75], caps=(False, False))
    b.tube([around(r, base + d, 10) for r, d in ((0.088, 0.004), (0.066, 0.038), (0.022, 0.056))], "steel", [0.08, 0.3, 0.65],
           caps=(False, True))


def grip(b):
    for z in (-0.092, 0.092):
        half_x, half_z, thick = 0.20, 0.028, 0.016

        def at(x, y, dz):
            return Vector((x, -PLATE + 0.004 - dome(0, z) + y, z + dz))
        ends = [[at(x, 0, -half_z), at(x, thick, -half_z + 0.004), at(x, thick, half_z - 0.004), at(x, 0, half_z)] for x in (-half_x, half_x)]
        for i in range(3):  # no back, it lies on the planks
            corners = [ends[0][i], ends[1][i], ends[1][i + 1], ends[0][i + 1]]
            b.face(corners, "pine", sum(corners, Vector()) / 4 - at(0, 0, 0), 0.12)
        for end in ends:
            b.face(end, "pine", end[0] - at(0, 0, -half_z), 0.2)
    path = [(-0.088, -PLATE), (-0.062, 0.001), (0.062, 0.001), (0.088, -PLATE)]
    rings = []
    for k, (z, y) in enumerate(path):
        before, after = path[max(k - 1, 0)], path[min(k + 1, len(path) - 1)]
        along = Vector((0, after[1] - before[1], after[0] - before[0])).normalized()
        up = Vector((1, 0, 0)).cross(along)
        rings.append([Vector((x, y, z)) + up * u for x, u in ((-0.016, -0.006), (0.016, -0.006), (0.016, 0.006), (-0.016, 0.006))])
    b.tube(rings, "leather", [0.15, 0.55, 0.55, 0.15], caps=(False, False))


def shield():
    b = Builder()
    planks(b)
    rim(b)
    boss(b)
    grip(b)
    bmesh.ops.rotate(b.bm, verts=b.bm.verts, matrix=Matrix.Rotation(math.pi, 3, "Z"))  # +y is away from a left hand's arm
    return b.finish("NoviceShield")


def main():
    for build, file, kind in ((knife, "81_novice_knife.glb", "one-hand"), (shield, "115_novice_shield.glb", "shield")):
        model = build()
        for other in bpy.context.view_layer.objects:
            other.select_set(other == model)
        bpy.ops.export_scene.gltf(filepath=str(OUT / file), use_selection=True, export_format="GLB",
                                  export_image_format="NONE", export_yup=True)
        report(file, model, kind)


if __name__ == "__main__":
    main()
