"""Works out which skin each worn piece hides, so that the client can leave it out.

    blender -b --factory-startup --python tools/client/build_skin_covers.py [-- male|female]

Writes <piece>_<body>_covers.png beside every clients/godot/src/Game/Master/Gear/*/<piece>_<body>.glb: white where a
triangle of the body cannot be seen, in the UV layout of the body. It reads the finished models, so it does not matter
how a piece was made. Run it again after a change to a piece or to a body.
"""
import math
import sys
from pathlib import Path

import bpy
import numpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from clothkit import MASTER, save_picture  # noqa: E402

SIZE = 512
WAYS = 90            # directions a triangle is looked at from
SEEN_FROM = 0.04     # of them, at most, for it to count as hidden
SUNK = 0.008         # skin that pokes this far through a piece still counts as being under it


def triangles_of(model):
    """Corners and UVs of each triangle of an imported model, in world space."""
    mesh = model.data
    mesh.calc_loop_triangles()
    at = [model.matrix_world @ v.co for v in mesh.vertices]
    uv = mesh.uv_layers[0].data
    return [([at[v] for v in t.vertices], [uv[l].uv.copy() for l in t.loops]) for t in mesh.loop_triangles]


def imported(path):
    before = set(bpy.data.objects)
    bpy.ops.import_scene.gltf(filepath=str(path))
    models = []
    for o in set(bpy.data.objects) - before:
        if o.type == "ARMATURE":
            o.data.pose_position = "REST"
        elif o.type == "MESH" and not o.name.startswith("Icosphere"):  # the importer's picture of a bone
            models.append(o)
    bpy.context.view_layer.update()
    return models


def half_sphere(normal):
    """Evenly spread directions on the outer side of a triangle, without those that only graze it."""
    golden = math.pi * (3 - math.sqrt(5))
    for k in range(2 * WAYS):
        z = 1 - (2 * k + 1) / (2 * WAYS)
        r = math.sqrt(1 - z * z)
        way = Vector((r * math.cos(golden * k), r * math.sin(golden * k), z))
        if way.dot(normal) > 0.1:
            yield way


def is_blocked(tree, start, way):
    """Only the outside of a piece hides something: the client does not draw the back of a face."""
    for _ in range(8):
        at, normal, _, _ = tree.ray_cast(start, way, 0.6)
        if at is None:
            return False
        if normal.dot(way) > 0:
            return True
        start = at + way * 1e-4
    return False


def is_hidden(tree, corners):
    normal = (corners[1] - corners[0]).cross(corners[2] - corners[0]).normalized()
    ways = list(half_sphere(normal))
    for spot in (*corners, sum(corners, Vector()) / 3):
        start = spot - normal * SUNK
        seen = 0
        for way in ways:
            seen += not is_blocked(tree, start, way)
            if seen > SEEN_FROM * len(ways):
                return False
    return True


def pixel(uv):
    return int((uv[1] % 1) * SIZE), int((uv[0] % 1) * SIZE)


def paint(mask, uvs):
    """Every pixel whose middle is in the triangle, and the one in the triangle's middle, which the client reads."""
    a, b, c = (numpy.array(uv) * SIZE for uv in uvs)
    low, high = numpy.floor(numpy.minimum(numpy.minimum(a, b), c)).astype(int), numpy.ceil(numpy.maximum(numpy.maximum(a, b), c)).astype(int)
    area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    if abs(area) > 1e-9:
        x, y = numpy.meshgrid(numpy.arange(low[0], high[0]) + 0.5, numpy.arange(low[1], high[1]) + 0.5)
        s = ((b[0] - x) * (c[1] - y) - (b[1] - y) * (c[0] - x)) / area
        t = ((c[0] - x) * (a[1] - y) - (c[1] - y) * (a[0] - x)) / area
        inside = (s >= 0) & (t >= 0) & (s + t <= 1)
        mask[y[inside].astype(int) % SIZE, x[inside].astype(int) % SIZE] = 1
    mask[pixel(sum(uvs, Vector((0, 0))) / 3)] = 1


def main():
    asked = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    for body in asked or ("male", "female"):
        bpy.ops.wm.read_factory_settings(use_empty=True)
        skin = [t for model in imported(MASTER / f"{body.capitalize()}Body" / f"{body}_body.glb") for t in triangles_of(model)]
        for path in sorted(MASTER.glob(f"Gear/*/*_{body}.glb")):
            piece = [corners for model in imported(path) for corners, _ in triangles_of(model)]
            tree = BVHTree.FromPolygons([c for corners in piece for c in corners],
                                        [(3 * i, 3 * i + 1, 3 * i + 2) for i in range(len(piece))])
            hidden = [is_hidden(tree, corners) for corners, _ in skin]
            mask = numpy.zeros((SIZE, SIZE), numpy.float32)
            for (_, uvs), is_out in zip(skin, hidden):
                if is_out:
                    paint(mask, uvs)
            wrong = sum(mask[pixel(sum(uvs, Vector((0, 0))) / 3)] != is_out for (_, uvs), is_out in zip(skin, hidden))
            save_picture(numpy.repeat(mask[..., None], 3, 2), path.with_name(f"{path.stem}_covers.png"))
            print(f"wrote {path.stem}_covers.png: hides {sum(hidden)} of {len(skin)} triangles, {wrong} share a pixel with another")


if __name__ == "__main__":
    main()
