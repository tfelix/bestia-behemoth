"""Builds the low poly iron sword, coloured from the equipment palette.

    blender -b --factory-startup --python tools/client/build_sword.py

Writes clients/godot/src/Game/Item/Equipment/18_iron_sword.glb. The shapes are measured off a concept image (front
view, 2000 px): every number below is a pixel of that image. One mesh, one material named `equipment`, flat
shaded, 282 triangles. Like every held item, the origin is the middle of the grip, the blade points up and its
flats face front and back.
"""
import math
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import Vector

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_equipment_palette as palette  # noqa: E402

OUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "Item" / "Equipment" / "18_iron_sword.glb"

METRES_PER_PIXEL = 0.9 / 1874.0  # tip (row 66) to pommel bottom (row 1940) is 0.9 m
GRIP_ROW = 1645                  # where the hand closes: the origin

COLOURS = {  # palette column and shade per part; None: the blade lightens towards the tip
    "blade": ("steel_blue", None),
    "fuller": ("iron", 0.4),
    "iron": ("iron", 0.5),
    "leather": ("leather", 0.5),
    "seam": ("leather", 0.15),
    "rim": ("steel", 0.5),
}
BLADE_SHADE = (0.42, 0.62)
BLADE_BASE_ROW, TIP_ROW = 1440, 66


def P(x, row, depth=0.0):
    """x and depth in pixels from the centre line; row is the image row."""
    return Vector((x * METRES_PER_PIXEL, depth * METRES_PER_PIXEL, (GRIP_ROW - row) * METRES_PER_PIXEL))


def radial(centre):
    return Vector((centre.x, centre.y, 0.0))


class Builder:
    """Faces get their outward side from a hint, so every part can be written in any vertex order."""

    def __init__(self):
        self.bm = bmesh.new()
        self.part = self.bm.faces.layers.string.new("part")

    def face(self, coords, part, outward):
        f = self.bm.faces.new([self.bm.verts.new(c) for c in coords])
        f.normal_update()
        hint = outward(f.calc_center_median()) if callable(outward) else outward
        if f.normal.dot(hint) < 0:
            f.normal_flip()
        f[self.part] = part.encode()

    def box(self, x0, x1, row0, row1, depth, part, skip=()):
        centre = P((x0 + x1) / 2, (row0 + row1) / 2)
        v = {ix + iy + iz: P(x, row, d) for ix, x in (("l", x0), ("r", x1))
             for iy, row in (("t", row0), ("b", row1)) for iz, d in (("f", -depth), ("k", depth))}
        quads = {"front": ["ltf", "rtf", "rbf", "lbf"], "back": ["ltk", "rtk", "rbk", "lbk"],
                 "top": ["ltf", "rtf", "rtk", "ltk"], "bottom": ["lbf", "rbf", "rbk", "lbk"],
                 "left": ["ltf", "lbf", "lbk", "ltk"], "right": ["rtf", "rbf", "rbk", "rtk"]}
        for side, quad in quads.items():
            if side not in skip:
                self.face([v[k] for k in quad], part, lambda c: c - centre)


def blade(b):
    """A ridge down the middle, bevelled edges, a faceted tip, and a fuller with a pointed top on both flats."""
    ridge, bevel, apex = 17, 8, 10            # half thickness
    half_width, bevel_x = 97, 67
    fuller_outer, fuller_inner, fuller_floor = 22, 13, 9
    tip, apex_row, edge_row, bevel_row, ridge_row = TIP_ROW, 157, 287, 302, 325
    fuller_top, fuller_inner_top, fuller_full = 525, 538, 550
    base = BLADE_BASE_ROW                     # hidden inside the guard

    def facet_depth(x):
        return bevel + (ridge - bevel) * (1 - abs(x) / bevel_x)

    for side in (-1, 1):
        T, A = P(0, tip), P(0, apex_row, side * apex)
        for sx in (-1, 1):
            E, B, R = P(sx * half_width, edge_row), P(sx * bevel_x, bevel_row, side * bevel), P(0, ridge_row, side * ridge)
            E_base, B_base = P(sx * half_width, base), P(sx * bevel_x, base, side * bevel)
            F_top, F_inner_top = P(0, fuller_top, side * ridge), P(0, fuller_inner_top, side * fuller_floor)
            F_outer = P(sx * fuller_outer, fuller_full, side * facet_depth(fuller_outer))
            F_outer_base = P(sx * fuller_outer, base, side * facet_depth(fuller_outer))
            F_inner = P(sx * fuller_inner, fuller_full, side * fuller_floor)
            F_inner_base = P(sx * fuller_inner, base, side * fuller_floor)
            out = Vector((sx * 0.3, side, 0))
            b.face([T, A, B, E], "blade", out)
            b.face([A, R, B], "blade", out)
            b.face([E, B, B_base, E_base], "blade", out)
            b.face([B, R, F_top, F_outer, F_outer_base, B_base], "blade", out)
            b.face([F_top, F_inner_top, F_inner, F_inner_base, F_outer_base, F_outer], "fuller", out)
        b.face([P(0, fuller_inner_top, side * fuller_floor),
                P(-fuller_inner, fuller_full, side * fuller_floor), P(-fuller_inner, base, side * fuller_floor),
                P(fuller_inner, base, side * fuller_floor), P(fuller_inner, fuller_full, side * fuller_floor)],
               "fuller", Vector((0, side, 0)))


def guard(b):
    outer, inner = 289, 223
    b.box(-inner, inner, 1418, 1505, 38, "iron", skip=("left", "right"))  # the bar's ends are inside the blocks
    b.box(-outer, -inner, 1388, 1528, 50, "iron")
    b.box(inner, outer, 1388, 1528, 50, "iron")
    # The dark V under the bar: an upside-down pyramid that sinks into the grip.
    top = [P(-72, 1505, -46), P(72, 1505, -46), P(72, 1505, 46), P(-72, 1505, 46)]
    for i in range(4):
        b.face([top[i], top[(i + 1) % 4], P(0, 1572)], "iron", radial)


def grip(b):
    """Five slanted leather wraps. Each widens downwards and overlaps the next: that step is the dark seam."""
    def ring(row, scale, tilt=math.radians(14)):
        a, c, d = 63 * scale, 36 * scale, 48 * scale
        return [P(x, row - x * math.tan(tilt), z) for x, z in [(a, 0), (c, d), (-c, d), (-a, 0), (-c, -d), (c, -d)]]

    first_row, last_row, wraps, narrow = 1538, 1785, 5, 0.86
    step = (last_row - first_row) / wraps
    above = None
    for k in range(wraps):
        taper = 1.0 - 0.10 * k / (wraps - 1)
        top, bottom = ring(first_row + k * step, narrow * taper), ring(first_row + (k + 1) * step, taper)
        for i in range(6):
            j = (i + 1) % 6
            b.face([top[i], top[j], bottom[j], bottom[i]], "leather", radial)
            if above:
                b.face([above[i], above[j], top[j], top[i]], "seam", Vector((0, 0, -1)))
        if k == 0:
            b.face(top, "leather", Vector((0, 0, 1)))
        above = bottom


def pommel(b):
    """A ten-sided disc, its faces to the front and back, with a light chamfer round each face."""
    sides, centre_row, apothem, face_apothem, depth, chamfer_depth = 10, 1852, 88.5, 79, 50, 43
    half = math.pi / sides

    def ngon(apo, d):
        r = apo / math.cos(half)
        return [P(r * math.cos(half + 2 * half * i), centre_row - r * math.sin(half + 2 * half * i), d) for i in range(sides)]

    centre = P(0, centre_row)
    for side in (-1, 1):
        rim, cap = ngon(apothem, side * chamfer_depth), ngon(face_apothem, side * depth)
        b.face(cap, "iron", Vector((0, side, 0)))
        for i in range(sides):
            j = (i + 1) % sides
            b.face([rim[i], rim[j], cap[j], cap[i]], "rim", lambda c: c - centre)
    front, back = ngon(apothem, -chamfer_depth), ngon(apothem, chamfer_depth)
    for i in range(sides):
        j = (i + 1) % sides
        b.face([front[i], front[j], back[j], back[i]], "iron", lambda c: c - centre)


def unwrap(b):
    """Every face sits in the middle of its palette column; only the shade varies."""
    uv = b.bm.loops.layers.uv.new("UVMap")
    z_base, z_tip = P(0, BLADE_BASE_ROW).z, P(0, TIP_ROW).z
    for f in b.bm.faces:
        column, shade = COLOURS[f[b.part].decode()]
        for loop in f.loops:
            s = shade
            if s is None:
                along = (loop.vert.co.z - z_base) / (z_tip - z_base)
                s = BLADE_SHADE[0] + (BLADE_SHADE[1] - BLADE_SHADE[0]) * along
            loop[uv].uv = palette.uv(column, s)


def equipment_material():
    """Only the name reaches Godot, which maps it to Game/Item/Equipment/equipment.tres. The texture is for Blender."""
    material = bpy.data.materials.get("equipment") or bpy.data.materials.new("equipment")
    material.use_nodes = True
    nodes = material.node_tree.nodes
    nodes.clear()
    output = nodes.new("ShaderNodeOutputMaterial")
    shader = nodes.new("ShaderNodeBsdfPrincipled")
    shader.inputs["Roughness"].default_value = 0.5  # the uber shader's default
    texture = nodes.new("ShaderNodeTexImage")
    texture.image = bpy.data.images.load(str(REPO_ROOT / palette.OUT), check_existing=True)
    material.node_tree.links.new(texture.outputs["Color"], shader.inputs["Base Color"])
    material.node_tree.links.new(shader.outputs["BSDF"], output.inputs["Surface"])
    return material


def build(name="IronSword"):
    b = Builder()
    blade(b)
    guard(b)
    grip(b)
    pommel(b)
    bmesh.ops.remove_doubles(b.bm, verts=b.bm.verts, dist=1e-6)
    unwrap(b)

    old = bpy.data.objects.get(name)
    if old:
        bpy.data.objects.remove(old)
    mesh = bpy.data.meshes.new(name)
    b.bm.to_mesh(mesh)
    b.bm.free()
    if "part" in mesh.attributes:
        mesh.attributes.remove(mesh.attributes["part"])
    for polygon in mesh.polygons:
        polygon.use_smooth = False
    mesh.materials.append(equipment_material())
    sword = bpy.data.objects.new(name, mesh)
    bpy.context.scene.collection.objects.link(sword)
    return sword


def main():
    sword = build()
    for obj in bpy.context.view_layer.objects:
        obj.select_set(obj == sword)
    bpy.ops.export_scene.gltf(filepath=str(OUT), use_selection=True, export_format="GLB",
                              export_image_format="NONE", export_yup=True)
    triangles = sum(len(p.vertices) - 2 for p in sword.data.polygons)
    print(f"wrote {OUT.relative_to(REPO_ROOT)}: {triangles} triangles")


if __name__ == "__main__":
    main()
