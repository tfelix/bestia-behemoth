"""Builds the novice dress, a shirt and a pair of jeans, for both bodies.

    blender -b --factory-startup --python tools/client/build_novice_dress.py [-- male|female]

Writes novice_dress_<body>.glb and its albedo to clients/godot/src/Game/Master/Gear/NoviceDress/. The cloth is cut
from the body itself and blown up, so it bends with the body's own weights.
"""
import math
import sys
from pathlib import Path

import bmesh
import bpy
import numpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

REPO_ROOT = Path(__file__).resolve().parents[2]
MASTER = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "Master"
OUT = MASTER / "Gear" / "NoviceDress"

TEXTURE = 1024
SUPERSAMPLING = 2

NECK_FRONT_Y, NECK_BACK_Y = -0.05, 0.10
OPEN_WIDTH = 0.042
UNDER_THE_SHIRT = 0.18  # how far the jeans go on above the shirt's hem, as a lining between shirt and skin
SHIRT, JEANS = 0, 1
CLOTH, CUFF, COLLAR, RIM = range(4)


class Fit:
    """Where the cloth ends on one body, in metres. Z is up, the front looks to -Y."""

    def __init__(self, neck_front, neck_back, open_to, hem, sleeve_end, ankle, drape, leg_radius):
        self.neck_front, self.neck_back = neck_front, neck_back
        self.open_to = open_to          # how far down the collar stands open
        self.hem, self.waist, self.ankle = hem, hem + UNDER_THE_SHIRT, ankle
        self.sleeve_end = sleeve_end    # share of the forearm that is covered
        self.drape = drape              # how much of the chest's width the cloth keeps on the way down, per metre
        self.leg_radius = leg_radius    # of the trouser leg at the knee and at its end


FITS = {
    "male": Fit(neck_front=1.486, neck_back=1.532, open_to=1.385, hem=0.945, sleeve_end=0.32, ankle=0.085,
                drape=0.10, leg_radius=(0.078, 0.074)),
    "female": Fit(neck_front=1.372, neck_back=1.432, open_to=1.305, hem=0.915, sleeve_end=0.32, ankle=0.08,
                  drape=0.22, leg_radius=(0.068, 0.066)),
}


def load_body(name):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(MASTER / f"{name.capitalize()}Body" / f"{name}_body.glb"))
    rig = next(o for o in bpy.data.objects if o.type == "ARMATURE")
    rig.data.pose_position = "REST"
    return bpy.data.objects[f"base_{name}"], rig


class Body:
    """The body as one closed skin: the file splits it along the texture's seams."""

    def __init__(self, name):
        self.object, self.rig = load_body(name)
        self.bm = bmesh.new()
        self.bm.from_mesh(self.object.data)
        bmesh.ops.remove_doubles(self.bm, verts=self.bm.verts, dist=1e-4)
        self.bm.normal_update()
        self.weights = self.bm.verts.layers.deform.verify()
        self.bm.faces.layers.int.new("zone")
        self.groups = {g.name: g.index for g in self.object.vertex_groups}
        self.tree = BVHTree.FromBMesh(self.bm)
        self.bones = {b.name: b.head_local.copy() for b in self.rig.data.bones}

    def half_width(self, height):
        """How wide the torso is at a height, from its middle to its side."""
        torso = [v.co.x for v in self.bm.verts
                 if abs(v.co.z - height) < 0.04 and sum(self.share(v, self.weights, f"{b}.l") for b in ARM) < 0.3]
        return max(torso)

    def share(self, vert, layer, *bones):
        return sum(vert[layer].get(self.groups[b], 0.0) for b in bones)

    def limb_faces(self, bm, side, bones):
        layer = bm.verts.layers.deform.active
        names = [f"{b}.{side}" for b in bones]
        return [f for f in bm.faces if sum(self.share(v, layer, *names) for v in f.verts) / len(f.verts) > 0.5]


ARM = ("upperarm", "lowerarm", "wrist", "hand", "fingers", "fingertips", "thumb")
LEG = ("upperleg", "lowerleg", "foot", "toes")


def cut(bm, faces, at, away):
    """Cuts `faces` straight through at a point and drops what lies on the side `away` points to."""
    geom = set(faces) | {e for f in faces for e in f.edges} | {v for f in faces for v in f.verts}
    bmesh.ops.bisect_plane(bm, geom=list(geom), dist=1e-5, plane_co=at, plane_no=away, clear_outer=True)
    for v in [v for v in bm.verts if not v.link_faces]:
        bm.verts.remove(v)


def shirt_cloth(body, fit):
    bm = body.bm.copy()
    for side in "lr":
        elbow, wrist = body.bones[f"lowerarm.{side}"], body.bones[f"wrist.{side}"]
        cut(bm, body.limb_faces(bm, side, ARM), elbow.lerp(wrist, fit.sleeve_end), wrist - elbow)
    cut(bm, bm.faces[:], Vector((0, 0, fit.hem)), Vector((0, 0, -1)))
    along = Vector((0, NECK_BACK_Y - NECK_FRONT_Y, fit.neck_back - fit.neck_front))
    neck_base = Vector((0, NECK_FRONT_Y, fit.neck_front))
    around_neck = [f for f in bm.faces if abs(f.calc_center_median().x) < 0.13 and f.calc_center_median().z > fit.neck_front - 0.08]
    cut(bm, around_neck, neck_base, Vector((0, -along.z, along.y)))
    open_collar(bm, fit)
    return bm


def open_collar(bm, fit):
    """Cuts the V in which the shirt is left unbuttoned."""
    tip = Vector((0, 0, fit.open_to))
    corner = Vector((OPEN_WIDTH, 0, fit.neck_front))
    for x in (1, -1):
        edge = Vector((x * corner.x, 0, corner.z)) - tip
        front = [f for f in bm.faces if f.calc_center_median().y < 0 and f.calc_center_median().z > fit.open_to - 0.05
                 and abs(f.calc_center_median().x) < 0.12]
        geom = set(front) | {e for f in front for e in f.edges} | {v for f in front for v in f.verts}
        bmesh.ops.bisect_plane(bm, geom=list(geom), dist=1e-5, plane_co=tip, plane_no=edge.cross(Vector((0, 1, 0))))

    def in_opening(at):
        return at.y < 0 and at.z > tip.z and abs(at.x) < corner.x * (at.z - tip.z) / (corner.z - tip.z)
    bmesh.ops.delete(bm, geom=[f for f in bm.faces if in_opening(f.calc_center_median())], context="FACES")


def jeans_cloth(body, fit):
    bm = body.bm.copy()
    arms = [f for side in "lr" for f in body.limb_faces(bm, side, ARM)]
    bmesh.ops.delete(bm, geom=arms, context="FACES")
    cut(bm, bm.faces[:], Vector((0, 0, fit.waist)), Vector((0, 0, 1)))
    cut(bm, bm.faces[:], Vector((0, 0, fit.ankle)), Vector((0, 0, -1)))
    return bm


def tidy(bm):
    """A cut leaves slivers beside the edges it passed close by."""
    bmesh.ops.dissolve_degenerate(bm, dist=2e-3, edges=bm.edges)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=4e-3)
    bm.normal_update()


def relax(bm, tree, clearance, rounds, strength=0.5):
    """Lets the cloth span the muscles under it: smooths it, but never closer to the skin than `clearance(v)`."""
    border = {v for v in bm.verts if v.is_boundary}
    for _ in range(rounds):
        moved = {}
        for v in bm.verts:
            near = [e.other_vert(v) for e in v.link_edges if v not in border or e.is_boundary]
            moved[v] = v.co.lerp(sum((n.co for n in near), Vector()) / len(near), strength)
        for v, co in moved.items():
            v.co = co
        keep_off(bm, tree, clearance)


def keep_off(bm, tree, clearance):
    for v in bm.verts:
        at, normal, _, _ = tree.find_nearest(v.co)
        gap = clearance(v)
        if (v.co - at).dot(normal) < gap:
            v.co = at + normal * gap


def corners_of(bm, wanted):
    """The corners of a skin that `wanted(vert)` picks, each with its normal."""
    return [(v.co.copy(), v.normal.copy()) for v in bm.verts if wanted(v)]


def points_on(bm, wanted):
    """Its corners, edges and faces. Too dense for an armpit, where rib and arm push against each other."""
    points = corners_of(bm, wanted)
    for e in bm.edges:
        if all(wanted(v) for v in e.verts):
            points.append(((e.verts[0].co + e.verts[1].co) / 2, (e.verts[0].normal + e.verts[1].normal).normalized()))
    return points + [(f.calc_center_median(), f.normal.copy()) for f in bm.faces if all(wanted(v) for v in f.verts)]


MOST_PUSHED = 0.015  # in one round, so that two parts close to each other cannot blow each other up


def cover(bm, inner, gap, rounds=20):
    """Pushes the cloth out until no point of what is under it looks through one of its faces."""
    for _ in range(rounds):
        bm.normal_update()
        bm.faces.ensure_lookup_table()
        tree = BVHTree.FromBMesh(bm)
        push = {}
        for co, normal in inner:
            at, outside, face, distance = tree.find_nearest(co, 0.05)
            if at is None:
                continue
            on_edge = any(e.is_boundary for e in bm.faces[face].edges)
            deep = gap - (at - co).dot(normal)
            if outside.dot(normal) > 0.5:  # not the sleeve, seen from the ribs
                deep = max(deep, gap + (co - at).dot(outside))
            if deep <= 1e-4 or on_edge and distance > gap * 2:
                continue
            for corner in bm.faces[face].verts:
                if deep > push.get(corner, Vector()).length:
                    push[corner] = normal * min(deep, MOST_PUSHED)
        for v, by in push.items():
            v.co += by * 0.8
        if not push:
            break


def widest_above(tree, axis_y, top, bottom, steps=40, turns=48):
    """For a ring of directions, how far the torso reaches at each height."""
    table = numpy.zeros((steps, turns))
    for i in range(steps):
        z = top + (bottom - top) * i / (steps - 1)
        for j in range(turns):
            a = 2 * math.pi * j / turns
            out = Vector((math.cos(a), math.sin(a), 0))
            at, _, _, reach = tree.ray_cast(Vector((0, axis_y, z)) + out * 0.5, -out, 0.5)
            table[i, j] = 0.5 - reach if at else 0
    return table


def hang(bm, body, fit, top):
    """Below the chest the shirt falls instead of following the waist."""
    torso = body.bm.copy()
    bmesh.ops.delete(torso, geom=[f for s in "lr" for f in body.limb_faces(torso, s, ARM)], context="FACES")
    tree = BVHTree.FromBMesh(torso)
    axis_y = body.bones["spine"].y
    steps, turns = 40, 48
    reach = widest_above(tree, axis_y, top, fit.hem, steps, turns)
    drop = (top - fit.hem) / (steps - 1)
    falling = reach.copy()
    for i in range(1, steps):
        falling[i] = numpy.maximum(reach[i], falling[i - 1] - fit.drape * drop)
    layer = bm.verts.layers.deform.active
    for v in bm.verts:
        if v.co.z > top or sum(body.share(v, layer, f"{b}.{s}") for b in ARM for s in "lr") > 0.3:
            continue
        across = Vector((v.co.x, v.co.y - axis_y))
        turn = (math.atan2(across.y, across.x) / (2 * math.pi) * turns) % turns
        i = min(int(round((top - v.co.z) / drop)), steps - 1)
        j = int(turn)
        wide = falling[i, j] * (1 - turn + j) + falling[i, (j + 1) % turns] * (turn - j)
        if across.length < wide:
            across *= wide / across.length
            v.co.x, v.co.y = across.x, across.y + axis_y


def straighten_legs(bm, body, fit):
    """From the thigh down the leg of the jeans is a tube that no longer follows the calf."""
    for v in bm.verts:
        side = "l" if v.co.x > 0 else "r"
        knee, foot = body.bones[f"lowerleg.{side}"], body.bones[f"foot.{side}"]
        if v.co.z > knee.z + 0.12:
            continue
        down = min(1.0, max(0.0, (knee.z - v.co.z) / (knee.z - foot.z)))
        middle = knee.lerp(foot, down) + Vector((0, 0.022 * (1 - abs(2 * down - 1)), 0))
        wide = fit.leg_radius[0] + (fit.leg_radius[1] - fit.leg_radius[0]) * down
        across = Vector((v.co.x - middle.x, v.co.y - middle.y))
        blend = min(1.0, (knee.z + 0.12 - v.co.z) / 0.14)
        across *= 1 + blend * (max(wide, across.length) / across.length - 1)
        v.co.x, v.co.y = middle.x + across.x, middle.y + across.y


def follow_the_shin(bm, body):
    """The end of the leg hangs from the shin: with the foot's weights it would tip over with every step."""
    layer = bm.verts.layers.deform.active
    for side in "lr":
        shin = body.groups[f"lowerleg.{side}"]
        for v in bm.verts:
            for bone in ("foot", "toes"):
                group = body.groups[f"{bone}.{side}"]
                if group in v[layer]:
                    v[layer][shin] = v[layer].get(shin, 0.0) + v[layer][group]
                    del v[layer][group]


def keep_to_own_side(bm, crotch):
    for v in bm.verts:
        if v.co.z < crotch - 0.01 and abs(v.co.x) < 0.004:
            v.co.x = math.copysign(0.004, v.co.x)


def border_loops(bm):
    left = {e for e in bm.edges if e.is_boundary}
    while left:
        edge = left.pop()
        loop, vert = [edge.verts[0]], edge.verts[1]
        while vert is not loop[0]:
            loop.append(vert)
            edge = next(e for e in vert.link_edges if e in left)
            left.remove(edge)
            vert = edge.other_vert(vert)
        yield loop


def band(bm, loop, rings, zone):
    """Sews strips onto a border: each ring is a function from a border vertex to its place."""
    rows = [loop]
    layer = bm.verts.layers.deform.active
    for ring in rings:
        row = []
        for v in loop:
            new = bm.verts.new(ring(v))
            for group, weight in v[layer].items():
                new[layer][group] = weight
            row.append(new)
        rows.append(row)
    faces = []
    for a, b in zip(rows, rows[1:]):
        for i in range(len(loop)):
            j = (i + 1) % len(loop)
            faces.append(bm.faces.new((a[i], a[j], b[j], b[i])))
            faces[-1][bm.faces.layers.int["zone"]] = zone
        bm.edges.get((a[0], b[0])).seam = True  # opens the ring, so it lies flat in the texture
    return faces


def face_towards(faces, way):
    """A sewn-on strip is wound as its border happened to run. Turns it so that its outside looks `way(centre)`."""
    for f in faces:
        f.normal_update()
    if sum(f.normal.dot(way(f.calc_center_median())) * f.calc_area() for f in faces) < 0:
        for f in faces:
            f.normal_flip()


def finish_border(bm, loop, up, height, thick, inside=0.012):
    """A turned-up cuff, or with no height a plain hem: a rim that shows how thick the cloth is."""
    centre = sum((v.co for v in loop), Vector()) / len(loop)
    out = {v: ((v.co - centre) - up * (v.co - centre).dot(up)).normalized() for v in loop}
    at = {v: v.co.copy() for v in loop}

    def outward(co):
        return (co - centre) - up * (co - centre).dot(up)
    if height:
        cuff = band(bm, loop, [
            lambda v: at[v] + out[v] * thick - up * 0.002,
            lambda v: at[v] + out[v] * (thick + 0.002) + up * height,
            lambda v: at[v] - out[v] * 0.004 + up * (height - 0.002)], CUFF)
        face_towards(cuff, outward)
    rim = band(bm, loop, [lambda v: at[v] - out[v] * 0.007 + up * 0.002, lambda v: at[v] - out[v] * 0.008 + up * inside], RIM)
    face_towards(rim, lambda co: -outward(co))


def sew_collar(bm, body, fit):
    """A band that stands up round the neck and folds down over the shoulders, open at the front."""
    marked = bm.verts.layers.int["neckline"]
    line = [e for e in bm.edges if e.is_boundary and all(v[marked] for v in e.verts)]
    ends = [v for e in line for v in e.verts if sum(v in o.verts for o in line) == 1]
    row, left = [min(ends, key=lambda v: v.co.x)], set(line)
    while left:
        edge = next((e for e in left if row[-1] in e.verts), None)
        if edge is None:
            break
        left.remove(edge)
        row.append(edge.other_vert(row[-1]))
    middle = sum((v.co for v in row), Vector()) / len(row)
    shell = BVHTree.FromBMesh(bm)
    layer = bm.verts.layers.deform.active

    def place(v, share):
        out = Vector((v.co.x - middle.x, v.co.y - middle.y, 0)).normalized()
        at_front = max(0.0, 1 - share * 3.2)
        rise, fall = 0.020 - 0.008 * at_front, 0.036 + 0.020 * at_front
        stand = v.co + Vector((0, 0, rise)) - out * 0.002
        crest = stand + out * 0.007 + Vector((0, 0, 0.002))
        tip = crest + out * fall * 0.62 + Vector((0, -0.012 * at_front, -fall * 0.85))
        half = crest.lerp(tip, 0.5) + Vector((0, 0, 0.004))
        resting = []
        for co in (half, tip):
            at, normal, _, _ = shell.find_nearest(co)
            resting.append(at + normal * 0.007 if (co - at).dot(normal) < 0.007 else co)
        return [stand, crest, *resting]

    rows = [row]
    places = [place(v, min(i, len(row) - 1 - i) / (len(row) - 1)) for i, v in enumerate(row)]
    for ring in range(len(places[0])):
        new_row = []
        for v, at in zip(row, places):
            new = bm.verts.new(at[ring])
            for group, weight in v[layer].items():
                new[layer][group] = weight
            new_row.append(new)
        rows.append(new_row)
    faces = []
    for a, b in zip(rows, rows[1:]):
        for i in range(len(row) - 1):
            faces.append(bm.faces.new((a[i], a[i + 1], b[i + 1], b[i])))
            faces[-1][bm.faces.layers.int["zone"]] = COLLAR
    face_towards(faces[-(len(row) - 1):], lambda _: Vector((0, 0, 1)))
    face_towards(faces[:len(row) - 1], lambda co: middle - co)
    face_towards(faces[len(row) - 1:-(len(row) - 1)], lambda _: Vector((0, 0, 1)))


def mark_neckline(bm, fit):
    marked = bm.verts.layers.int.new("neckline")
    along = Vector((0, NECK_BACK_Y - NECK_FRONT_Y, fit.neck_back - fit.neck_front))
    normal = Vector((0, -along.z, along.y)).normalized()
    for v in bm.verts:
        off = (v.co - Vector((0, NECK_FRONT_Y, fit.neck_front))).dot(normal)
        v[marked] = v.is_boundary and abs(v.co.x) < 0.14 and abs(off) < 2e-3


def build(name):
    fit, body = FITS[name], Body(name)
    crotch = min(v.co.z for v in body.bm.verts if abs(v.co.x) < 0.01 and 0.7 < v.co.z < 1.1)
    layer = body.weights

    jeans = jeans_cloth(body, fit)
    tidy(jeans)
    relax(jeans, body.tree, lambda v: 0.008, 4)
    straighten_legs(jeans, body, fit)
    legs = points_on(body.bm, lambda v: fit.ankle < v.co.z < fit.waist
                     and sum(body.share(v, layer, f"{b}.{s}") for b in ARM for s in "lr") < 0.3)
    cover(jeans, legs, 0.006)
    keep_to_own_side(jeans, crotch)
    follow_the_shin(jeans, body)

    shirt = shirt_cloth(body, fit)
    tidy(shirt)
    mark_neckline(shirt, fit)
    hang(shirt, body, fit, body.bones["chest"].z + 0.06)
    chest = body.bones["chest"].z

    def clearance(v):
        """More below the chest, where the body folds when it bends."""
        return 0.012 + 0.012 * min(1.0, max(0.0, (chest + 0.02 - v.co.z) / 0.08))
    relax(shirt, body.tree, clearance, 6)
    jeans.normal_update()
    cover(shirt, [p for bm in (body.bm, jeans) for p in corners_of(bm, lambda v: v.co.z > fit.hem)], 0.008)
    sew_collar(shirt, body, fit)

    for loop in list(border_loops(jeans)):
        if loop[0].co.z < 0.5:
            finish_border(jeans, loop, Vector((0, 0, 1)), 0.055, 0.007)
    for loop in list(border_loops(shirt)):
        middle = sum((v.co for v in loop), Vector()) / len(loop)
        if abs(middle.x) > 0.1:
            side = "l" if middle.x > 0 else "r"
            up = (body.bones[f"lowerarm.{side}"] - body.bones[f"wrist.{side}"]).normalized()
            finish_border(shirt, loop, up, 0.04, 0.006)
        elif middle.z < body.bones["chest"].z:
            finish_border(shirt, loop, Vector((0, 0, 1)), 0, 0)
    return body, shirt, jeans



COLOURS = {  # sRGB
    "linen": (232, 221, 196), "linen_dark": (176, 146, 120), "linen_light": (250, 243, 226),
    "linen_line": (122, 92, 76),
    "denim": (72, 98, 146), "denim_dark": (38, 50, 88), "denim_light": (134, 160, 198), "denim_line": (28, 34, 62),
    "denim_inside": (148, 168, 198), "stitch": (206, 158, 92), "button": (128, 86, 56), "button_line": (74, 46, 32),
}
COLOURS = {name: numpy.array(rgb, dtype=numpy.float32) / 255 for name, rgb in COLOURS.items()}


def join(shirt, jeans, body):
    """One mesh with one material. Faces remember which garment they are."""
    bm = shirt.copy()
    part = bm.faces.layers.int.new("part")
    for f in bm.faces:
        f[part] = SHIRT
    lower = bpy.data.meshes.new("jeans")
    jeans.to_mesh(lower)
    count = len(bm.faces)
    bm.from_mesh(lower)
    bm.faces.ensure_lookup_table()
    for f in bm.faces[count:]:
        f[part] = JEANS
    mark_seams(bm)
    mesh = bpy.data.meshes.new("novice_dress")
    bm.to_mesh(mesh)
    model = bpy.data.objects.new("novice_dress", mesh)
    bpy.context.scene.collection.objects.link(model)
    for group in body.object.vertex_groups:
        model.vertex_groups.new(name=group.name)
    model.parent = body.rig
    model.modifiers.new("Rig", "ARMATURE").object = body.rig
    return model


def mark_seams(bm):
    """The cloth keeps the cuts of the body's texture, and every strip that was sewn on is a piece of its own."""
    uv, zone = bm.loops.layers.uv.active, bm.faces.layers.int["zone"]
    for e in bm.edges:
        faces = e.link_faces
        if len(faces) != 2:
            e.seam = True
        elif faces[0][zone] != faces[1][zone]:
            e.seam = True
        elif faces[0][zone] == CLOTH:
            corners = [{l.vert: l[uv].uv for l in f.loops} for f in faces]
            e.seam = any((corners[0][v] - corners[1][v]).length > 1e-3 for v in e.verts)


def unwrap(model):
    bpy.context.view_layer.objects.active = model
    model.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.unwrap(method="ANGLE_BASED", margin=0.004)
    bpy.ops.uv.average_islands_scale()
    bpy.ops.uv.pack_islands(rotate=True, margin=0.006)
    bpy.ops.object.mode_set(mode="OBJECT")


class Canvas:
    """The texture while it is painted: every texel knows where on the cloth it lies."""

    def __init__(self, model, size):
        self.size = size
        mesh = model.data
        mesh.calc_loop_triangles()
        zone, part = mesh.attributes["zone"].data, mesh.attributes["part"].data
        uv = mesh.uv_layers.active.data
        self.at = numpy.zeros((size, size, 3), numpy.float32)
        self.normal = numpy.zeros((size, size, 3), numpy.float32)
        self.part = numpy.full((size, size), -1, numpy.int8)
        self.zone = numpy.zeros((size, size), numpy.int8)
        self.mesh = mesh
        for t in mesh.loop_triangles:
            corners = numpy.array([uv[l].uv[:] for l in t.loops]) * size
            box = self._box(corners)
            if box is None:
                continue
            (rows, columns), weights, inside = box
            target = (slice(*rows), slice(*columns))
            place = numpy.array([mesh.vertices[v].co[:] for v in t.vertices])
            facing = numpy.array([mesh.vertices[v].normal[:] for v in t.vertices])
            self.at[target][inside] = (weights @ place)[inside]
            self.normal[target][inside] = (weights @ facing)[inside]
            self.part[target][inside] = part[t.polygon_index].value
            self.zone[target][inside] = zone[t.polygon_index].value
        self.covered = self.part >= 0
        self.colour = numpy.zeros((size, size, 3), numpy.float32)

    def _box(self, corners):
        low = numpy.maximum(numpy.floor(corners.min(0)).astype(int) - 1, 0)
        high = numpy.minimum(numpy.ceil(corners.max(0)).astype(int) + 1, self.size)
        (ax, ay), (bx, by), (cx, cy) = corners
        area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
        if abs(area) < 1e-9 or (high <= low).any():
            return None
        x, y = numpy.meshgrid(numpy.arange(low[0], high[0]) + 0.5, numpy.arange(low[1], high[1]) + 0.5)
        w1 = ((x - ax) * (cy - ay) - (cx - ax) * (y - ay)) / area
        w2 = ((bx - ax) * (y - ay) - (x - ax) * (by - ay)) / area
        weights = numpy.stack([1 - w1 - w2, w1, w2], -1)
        return ((low[1], high[1]), (low[0], high[0])), weights, (weights > -0.02).all(-1)

    def lay(self, colour, amount):
        """Paints a named colour over the cloth, as strong as `amount` says texel by texel."""
        amount = numpy.clip(amount, 0, 1)[..., None]
        self.colour += (COLOURS[colour] - self.colour) * amount

    def line_mask(self, edges, metres, soft=0.4):
        """How much each texel belongs to a line of the given width along edges of the mesh, drawn on both sides."""
        uv, mesh, size = self.mesh.uv_layers.active.data, self.mesh, self.size
        mask = numpy.zeros((size, size), numpy.float32)
        for polygon in mesh.polygons:
            loops = list(polygon.loop_indices)
            for i, l in enumerate(loops):
                if mesh.loops[l].edge_index not in edges:
                    continue
                a, b = (numpy.array(uv[k].uv[:]) * size for k in (l, loops[(i + 1) % len(loops)]))
                p, q = (mesh.vertices[mesh.loops[k].vertex_index].co for k in (l, loops[(i + 1) % len(loops)]))
                length = max((p - q).length, 1e-6)
                wide = metres * numpy.linalg.norm(b - a) / length
                self._stamp(mask, a, b, wide, soft)
        return mask

    def _stamp(self, mask, a, b, wide, soft):
        reach = int(wide * 1.5) + 2
        low = numpy.maximum(numpy.minimum(a, b).astype(int) - reach, 0)
        high = numpy.minimum(numpy.maximum(a, b).astype(int) + reach, self.size)
        x, y = numpy.meshgrid(numpy.arange(low[0], high[0]) + 0.5, numpy.arange(low[1], high[1]) + 0.5)
        along = b - a
        t = numpy.clip(((x - a[0]) * along[0] + (y - a[1]) * along[1]) / max(along @ along, 1e-9), 0, 1)
        off = numpy.hypot(x - a[0] - t * along[0], y - a[1] - t * along[1])
        area = mask[low[1]:high[1], low[0]:high[0]]
        numpy.maximum(area, numpy.clip((wide - off) / max(wide * soft, 1e-6), 0, 1), out=area)


def smooth(low, high, x):
    t = numpy.clip((x - low) / (high - low), 0, 1)
    return t * t * (3 - 2 * t)


def blobs(at, cell, seed):
    """Soft random blotches, 0 to 1, that cover the cloth without a seam."""
    rng = numpy.random.default_rng(seed)
    total = numpy.zeros(at.shape[:2], numpy.float32)
    for _ in range(5):
        way = rng.normal(size=3)
        way *= 2 * math.pi / cell / numpy.linalg.norm(way) * rng.uniform(0.7, 1.3)
        total += numpy.sin(at @ way.astype(numpy.float32) + rng.uniform(0, 6.3))
    return total / 5 * 0.5 + 0.5


def fold(canvas, shade, points, wide, strength, part, only=None):
    """One brush stroke for a crease: dark in the middle, a light ridge above it, thin at both ends."""
    points = numpy.array(points, numpy.float32)
    reach = wide * 3
    near = (canvas.part == part) & (canvas.zone == CLOTH)
    near &= ((canvas.at > points.min(0) - reach) & (canvas.at < points.max(0) + reach)).all(-1)
    rows, columns = numpy.nonzero(near)
    if not len(rows):
        return
    at = canvas.at[rows, columns]
    lengths = numpy.linalg.norm(points[1:] - points[:-1], axis=1)
    total, gone = lengths.sum(), 0.0
    best = numpy.full(len(at), 1e9, numpy.float32)
    share, above = numpy.zeros_like(best), numpy.zeros_like(best)
    for a, b, length in zip(points, points[1:], lengths):
        along = b - a
        t = numpy.clip((at - a) @ along / max(along @ along, 1e-9), 0, 1)
        off = at - a - t[:, None] * along
        distance = numpy.linalg.norm(off, axis=1)
        closer = distance < best
        best[closer] = distance[closer]
        share[closer] = ((gone + t * length) / total)[closer]
        above[closer] = off[closer, 2]
        gone += length
    taper = numpy.clip(numpy.sin(share * math.pi), 0, 1) ** 0.6 * 0.85 + 0.15
    taper *= smooth(-0.02, 0.12, share) * smooth(-0.02, 0.25, 1 - share)
    core = numpy.exp(-(best / (wide * (0.35 + 0.65 * taper))) ** 2)
    ridge = numpy.exp(-((best - wide * 1.5) / (wide * 0.8)) ** 2) * (above > 0)
    shade[rows, columns] += strength * taper * (ridge * 0.55 - core)


def denim(canvas, body, fit):
    at, normal = canvas.at, canvas.normal
    x, y, z = at[..., 0], at[..., 1], at[..., 2]
    jeans = (canvas.part == JEANS).astype(numpy.float32)
    leg = jeans * (canvas.zone == CLOTH)
    canvas.lay("denim", jeans)
    canvas.lay("denim_dark", leg * 0.22 * smooth(0.45, 0.8, blobs(at, 0.35, 3)))

    side = numpy.sign(x)
    hip, knee, foot = (body.bones[f"{b}.l"] for b in ("upperleg", "lowerleg", "foot"))
    along = [foot.z, knee.z, hip.z, 1.2]
    middle_x = numpy.interp(z, along, [foot.x, knee.x, hip.x, hip.x]) * side
    middle_y = numpy.interp(z, along, [foot.y, knee.y, hip.y, hip.y])
    outward = (x - middle_x) * side
    front = smooth(0.0, 0.8, -normal[..., 1])

    # Worn pale where a leg bends and rubs.
    for height, tall, amount in ((knee.z + 0.03, 0.10, 0.75), (hip.z - 0.17, 0.17, 0.6)):
        worn = numpy.exp(-((z - height) / tall) ** 2) * numpy.exp(-((x - middle_x) / 0.045) ** 2) * front
        canvas.lay("denim_light", leg * worn * amount * (0.7 + 0.5 * blobs(at, 0.06, 5)))
    seat = numpy.exp(-((z - hip.z + 0.05) / 0.08) ** 2) * numpy.exp(-((numpy.abs(x) - 0.07) / 0.05) ** 2)
    canvas.lay("denim_light", leg * seat * smooth(0.1, 0.8, normal[..., 1]) * 0.35)

    weave = numpy.sin((z + (x - y) * 0.6) * 2 * math.pi / 0.006) * 0.5 + 0.5
    canvas.lay("denim_light", leg * weave * 0.07)

    off = numpy.abs(y - middle_y)
    outer = leg * (outward > 0.03)
    canvas.lay("denim_line", outer * smooth(0.0035, 0.0015, off) * 0.8)
    for shift in (0.007, 0.012):
        canvas.lay("stitch", outer * dashes(z) * smooth(0.0019, 0.0009, numpy.abs(off - shift) + (y > middle_y) * 1.0) * 0.9)
    canvas.lay("denim_line", leg * (outward < -0.03) * smooth(0.0035, 0.0015, off) * 0.7)
    # The seam between the legs, front and back.
    canvas.lay("denim_line", leg * (z > hip.z - 0.08) * smooth(0.003, 0.0012, numpy.abs(x)) * 0.8)
    pocket(canvas, leg * (normal[..., 1] > 0.15), fit)


def dashes(along, length=0.008):
    return (numpy.mod(along, length) < length * 0.68).astype(numpy.float32)


def pocket(canvas, where, fit):
    """A patch on each side of the seat, stitched along its rim."""
    top, wide, tall = fit.hem + 0.015, 0.056, 0.13
    x, z = numpy.abs(canvas.at[..., 0]) - 0.075, canvas.at[..., 2] - top
    rim = numpy.maximum(numpy.abs(x) - wide * (1 + z * 0.8), z)
    rim = numpy.maximum(rim, -z - tall + numpy.abs(x) * 0.45)
    canvas.lay("denim_dark", where * smooth(0.004, 0.0, numpy.abs(rim - 0.002)) * 0.65)
    canvas.lay("denim_light", where * (rim < 0) * 0.10)
    canvas.lay("stitch", where * smooth(0.0017, 0.0008, numpy.abs(rim + 0.006)) * dashes(x + z) * 0.9)


def linen(canvas, body, fit):
    at, normal = canvas.at, canvas.normal
    x, y, z = at[..., 0], at[..., 1], at[..., 2]
    shirt = (canvas.part == SHIRT).astype(numpy.float32)
    cloth = shirt * (canvas.zone == CLOTH)
    canvas.lay("linen", shirt)
    canvas.lay("linen_light", cloth * 0.5 * smooth(0.5, 0.9, blobs(at, 0.3, 11)))
    canvas.lay("linen_dark", cloth * 0.10 * smooth(0.5, 0.9, blobs(at, 0.22, 12)))

    front = cloth * (normal[..., 1] < 0)
    below_opening = smooth(fit.open_to + 0.002, fit.open_to - 0.004, z)
    canvas.lay("linen_line", front * below_opening * smooth(0.0026, 0.001, numpy.abs(numpy.abs(x) - 0.017)) * 0.55)
    canvas.lay("linen_light", front * below_opening * (numpy.abs(x) < 0.016) * 0.35)
    for height in numpy.arange(fit.open_to - 0.035, fit.hem + 0.03, -0.082):
        button(canvas, front, height)

    canvas.lay("linen_line", cloth * smooth(0.0022, 0.001, numpy.abs(z - fit.hem - 0.016)) * dashes(x + y, 0.007) * 0.4)
    shoulder = body.bones["upperarm.l"]
    armhole = numpy.abs((numpy.abs(x) - shoulder.x) - 0.12 * (z - shoulder.z))
    canvas.lay("linen_line", cloth * (z > shoulder.z - 0.13) * smooth(0.003, 0.001, armhole) * 0.5)
    hips = body.bones["spine"]
    flank = cloth * (z < body.bones["chest"].z) * (numpy.abs(x) > 0.06)
    canvas.lay("linen_line", flank * smooth(0.0028, 0.001, numpy.abs(y - hips.y)) * 0.4)
    yoke = cloth * (normal[..., 1] > 0) * (numpy.abs(x) < shoulder.x)
    canvas.lay("linen_line", yoke * smooth(0.0026, 0.001, numpy.abs(z - shoulder.z + 0.02)) * 0.4)


def button(canvas, front, height):
    x, z = canvas.at[..., 0], canvas.at[..., 2] - height
    off = numpy.hypot(x, z)
    canvas.lay("linen_dark", front * smooth(0.0125, 0.006, numpy.hypot(x, z + 0.003)) * 0.55)
    canvas.lay("button_line", front * smooth(0.0088, 0.0078, off))
    canvas.lay("button", front * smooth(0.0072, 0.0062, off))
    canvas.lay("linen_light", front * smooth(0.0028, 0.001, numpy.hypot(x + 0.0025, z - 0.003)) * 0.6)
    for hole in (-0.0022, 0.0022):
        canvas.lay("button_line", front * smooth(0.0014, 0.0007, numpy.hypot(x - hole, z)))


def creases(canvas, body, fit, surface):
    """The folds, as strokes from joint to joint. Both sides get the same ones, each a little off."""
    shade = numpy.zeros(canvas.part.shape, numpy.float32)
    rng = numpy.random.default_rng(4)
    bones = body.bones
    arm, elbow, wrist = (bones[f"{b}.l"] for b in ("upperarm", "lowerarm", "wrist"))
    hip, knee, foot = (bones[f"{b}.l"] for b in ("upperleg", "lowerleg", "foot"))
    chest, waist = bones["chest"].z, bones["spine"].z
    across, girth = arm.x, body.half_width(waist)

    def stroke(points, wide, strength, part):
        for side in (1, -1):
            jitter = rng.uniform(-0.008, 0.008, 3)
            placed = []
            for p in subdivide(points):
                at, _, _, _ = surface.find_nearest(Vector((p[0] * side + jitter[0], p[1] + jitter[1], p[2] + jitter[2])))
                placed.append(at[:])
            fold(canvas, shade, placed, wide * rng.uniform(0.85, 1.15), strength * rng.uniform(0.85, 1.15), part)

    f, b = -0.2, 0.25   # well in front of and behind the body; the nearest cloth is taken
    pit = arm.z - 0.10
    for points, wide, strength in (
            # From the armpit over the chest and the back.
            (((across - 0.01, f / 3, pit), (across * 0.66, f, pit + 0.03), (across * 0.42, f, pit + 0.055)), 0.008, 0.38),
            (((across - 0.005, f / 3, pit - 0.03), (across * 0.7, f, pit - 0.045), (across * 0.5, f, pit - 0.075)), 0.008, 0.34),
            (((across - 0.01, b / 2, pit), (across * 0.62, b, pit - 0.03), (across * 0.36, b, pit - 0.09)), 0.009, 0.34),
            (((across - 0.01, b / 2, pit + 0.035), (across * 0.6, b, pit + 0.03), (across * 0.36, b, pit + 0.0)), 0.008, 0.28),
            # Falling from the chest.
            (((across * 0.40, f, chest - 0.03), (girth * 0.44, f, waist + 0.04), (girth * 0.56, f, fit.hem + 0.045)), 0.010, 0.26),
            (((across * 0.30, b, chest - 0.02), (girth * 0.34, b, waist + 0.03), (girth * 0.48, b, fit.hem + 0.035)), 0.010, 0.28),
            # Gathered at the waist.
            (((girth, -0.02, waist + 0.09), (girth * 0.82, f, waist + 0.05), (girth * 0.6, f, waist + 0.035)), 0.007, 0.34),
            (((girth, -0.01, waist + 0.03), (girth * 0.85, f, waist + 0.0), (girth * 0.68, f, waist - 0.01)), 0.007, 0.30),
            (((girth, 0.08, waist + 0.09), (girth * 0.8, b, waist + 0.055), (girth * 0.55, b, waist + 0.045)), 0.008, 0.34),
            (((girth, 0.08, waist + 0.04), (girth * 0.82, b, waist + 0.005), (girth * 0.64, b, waist - 0.005)), 0.007, 0.28)):
        stroke(points, wide, strength, SHIRT)

    limb = (wrist - elbow).normalized()
    inner = Vector((-limb.z, 0, limb.x)) * -1
    for down, tilt, wide, strength in ((-0.035, 0.02, 0.006, 0.45), (0.0, -0.012, 0.006, 0.5), (0.028, 0.012, 0.005, 0.4), (-0.10, 0.045, 0.007, 0.35)):
        mid = elbow + limb * down
        stroke([(mid + Vector((0, -0.09, 0)) + limb * tilt)[:], (mid + inner * 0.09)[:], (mid + Vector((0, 0.09, 0)) - limb * tilt)[:]],
               wide, strength, SHIRT)
        if down < 0:
            stroke([(mid - inner * 0.09 + limb * tilt)[:], (mid + Vector((0, -0.09, 0)) - limb * tilt * 1.5)[:]], wide, strength * 0.8, SHIRT)

    for points, wide, strength in (
            (((0.015, f, hip.z - 0.055), (hip.x * 0.7, f, hip.z - 0.02), (hip.x * 1.4, f, hip.z + 0.03)), 0.007, 0.5),
            (((0.02, f, hip.z - 0.085), (hip.x * 0.8, f, hip.z - 0.075), (hip.x * 1.5, f, hip.z - 0.04)), 0.007, 0.42),
            (((0.025, f / 2, hip.z - 0.13), (hip.x, f, hip.z - 0.14)), 0.007, 0.32),
            (((0.02, b, hip.z - 0.155), (hip.x, b, hip.z - 0.175), (hip.x * 1.7, b / 2, hip.z - 0.15)), 0.009, 0.42),
            (((knee.x + 0.07, 0, knee.z + 0.07), (knee.x + 0.03, f, knee.z + 0.045), (knee.x - 0.03, f, knee.z + 0.055)), 0.006, 0.38),
            (((knee.x - 0.07, 0, knee.z - 0.03), (knee.x - 0.02, f, knee.z - 0.045), (knee.x + 0.04, f, knee.z - 0.03)), 0.006, 0.42),
            (((knee.x + 0.07, 0.03, knee.z + 0.03), (knee.x, b, knee.z + 0.015), (knee.x - 0.07, 0.03, knee.z + 0.035)), 0.007, 0.55),
            (((knee.x + 0.07, 0.03, knee.z - 0.02), (knee.x, b, knee.z - 0.03), (knee.x - 0.07, 0.03, knee.z - 0.01)), 0.007, 0.45),
            # The leg is a little too long and stacks up on the cuff.
            (((foot.x + 0.08, 0.03, fit.ankle + 0.115), (foot.x, f, fit.ankle + 0.085), (foot.x - 0.08, 0.02, fit.ankle + 0.10)), 0.007, 0.55),
            (((foot.x + 0.08, 0.0, fit.ankle + 0.165), (foot.x + 0.01, f, fit.ankle + 0.15), (foot.x - 0.05, f / 2, fit.ankle + 0.135)), 0.007, 0.45),
            (((foot.x + 0.08, 0.05, fit.ankle + 0.10), (foot.x, b, fit.ankle + 0.12), (foot.x - 0.08, 0.05, fit.ankle + 0.09)), 0.007, 0.5),
            (((foot.x + 0.08, 0.06, fit.ankle + 0.19), (foot.x, b, fit.ankle + 0.165), (foot.x - 0.07, 0.05, fit.ankle + 0.18)), 0.007, 0.4)):
        stroke(points, wide, strength, JEANS)
    return shade


def subdivide(points, steps=6):
    """A smooth line through the points."""
    points = [Vector(p) for p in points]
    ends = [points[0] * 2 - points[1], *points, points[-1] * 2 - points[-2]]
    line = []
    for p0, p1, p2, p3 in zip(ends, ends[1:], ends[2:], ends[3:]):
        for i in range(steps):
            t = i / steps
            line.append(0.5 * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t
                               + (3 * p1 - p0 - 3 * p2 + p3) * t ** 3))
    return line + [points[-1]]


def bake_occlusion(model, size):
    """Where the cloth lies close to more cloth or to the body, without any light in it."""
    image = bpy.data.images.new("occlusion", size, size, alpha=False, float_buffer=True)
    material = bpy.data.materials.new("bake")
    material.use_nodes = True
    node = material.node_tree.nodes.new("ShaderNodeTexImage")
    node.image = image
    material.node_tree.nodes.active = node
    model.data.materials.clear()
    model.data.materials.append(material)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 24
    scene.world = bpy.data.worlds.new("bake")
    scene.world.light_settings.distance = 0.10
    scene.render.bake.margin = 8
    bpy.ops.object.select_all(action="DESELECT")
    model.select_set(True)
    bpy.context.view_layer.objects.active = model
    bpy.ops.object.bake(type="AO")
    values = numpy.empty(size * size * 4, numpy.float32)
    image.pixels.foreach_get(values)
    return values.reshape(size, size, 4)[..., 0]


def paint(model, body, fit):
    size = TEXTURE * SUPERSAMPLING
    canvas = Canvas(model, size)
    linen(canvas, body, fit)
    denim(canvas, body, fit)

    mesh = model.data
    zone, part = mesh.attributes["zone"].data, mesh.attributes["part"].data
    faces_at = {}
    for p in mesh.polygons:
        for l in p.loop_indices:
            faces_at.setdefault(mesh.loops[l].edge_index, []).append(p.index)

    def edges_of(wanted, garment):
        return {e for e, faces in faces_at.items() if part[faces[0]].value == garment and wanted(sorted(zone[f].value for f in faces))}
    for garment, line, light in ((SHIRT, "linen_line", "linen_light"), (JEANS, "denim_line", "denim_light")):
        cuffs = (canvas.part == garment) & (canvas.zone == CUFF)
        if garment == JEANS:
            canvas.lay("denim_inside", cuffs * 1.0)
            canvas.lay("denim", cuffs * 0.35 * blobs(canvas.at, 0.03, 8))
        rims = edges_of(lambda z: z in ([CLOTH], [COLLAR], [CLOTH, RIM], [CLOTH, CUFF], [CLOTH, CUFF, RIM], [CLOTH, COLLAR]), garment)
        canvas.lay(line, canvas.line_mask(rims, 0.0042, 0.5) * (canvas.part == garment) * 0.85)
        canvas.lay(light.replace("light", "dark"), ((canvas.part == garment) & (canvas.zone == RIM)) * 0.7)

    surface = BVHTree.FromPolygons([v.co[:] for v in mesh.vertices], [p.vertices[:] for p in mesh.polygons])
    shade = creases(canvas, body, fit, surface)
    for garment, dark, light in ((SHIRT, "linen_dark", "linen_light"), (JEANS, "denim_dark", "denim_light")):
        on = canvas.part == garment
        canvas.lay(dark, on * numpy.clip(-shade, 0, 1) * 1.3)
        canvas.lay(light, on * numpy.clip(shade, 0, 1) * 1.1)

    occlusion = bake_occlusion(model, TEXTURE).repeat(SUPERSAMPLING, 0).repeat(SUPERSAMPLING, 1)
    hollow = numpy.clip(1 - occlusion, 0, 1) ** 1.2
    canvas.lay("linen_dark", (canvas.part == SHIRT) * hollow * 0.8)
    canvas.lay("denim_dark", (canvas.part == JEANS) * hollow * 0.75)
    # Where a body bends far, the lining looks through the shirt. In the shirt's colour nobody sees it.
    canvas.lay("linen", (canvas.part == JEANS) * (canvas.at[..., 2] > fit.hem + 0.012))
    return shrink(bleed(canvas.colour, canvas.covered))


def bleed(colour, covered, rounds=16):
    """Carries the paint past the borders of each piece, so no gap shows in a smaller mipmap."""
    colour, covered = colour * covered[..., None], covered.astype(numpy.float32)
    for _ in range(rounds):
        total, count = numpy.zeros_like(colour), numpy.zeros_like(covered)
        for shift in ((0, 1), (0, -1), (1, 0), (-1, 0)):
            total += numpy.roll(colour * covered[..., None], shift, (0, 1))
            count += numpy.roll(covered, shift, (0, 1))
        fresh = (covered == 0) & (count > 0)
        colour[fresh] = total[fresh] / count[fresh][..., None]
        covered[fresh] = 1
    colour[covered == 0] = COLOURS["denim"]
    return colour


def shrink(colour):
    size = colour.shape[0] // SUPERSAMPLING
    return colour.reshape(size, SUPERSAMPLING, size, SUPERSAMPLING, 3).mean((1, 3))


def save_picture(colour, path):
    size = colour.shape[0]
    image = bpy.data.images.new(path.stem, size, size, alpha=False)
    pixels = numpy.ones((size, size, 4), numpy.float32)
    pixels[..., :3] = colour
    image.pixels.foreach_set(pixels.ravel())
    image.filepath_raw = str(path)
    image.file_format = "PNG"
    image.save()


def export(model, body, path):
    material = bpy.data.materials.new("novice_dress")
    model.data.materials.clear()
    model.data.materials.append(material)
    material.use_backface_culling = False
    for name in ("zone", "part", "neckline"):
        if name in model.data.attributes:
            model.data.attributes.remove(model.data.attributes[name])
    for layer in model.data.uv_layers[1:]:  # the body's eye band
        model.data.uv_layers.remove(layer)
    bpy.ops.object.select_all(action="DESELECT")
    model.select_set(True)
    body.rig.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(path), use_selection=True, export_format="GLB", export_yup=True,
                              export_image_format="NONE", export_animations=False)


def main():
    asked = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    OUT.mkdir(parents=True, exist_ok=True)
    for name in asked or FITS:
        body, shirt, jeans = build(name)
        model = join(shirt, jeans, body)
        unwrap(model)
        for p in model.data.polygons:
            p.use_smooth = True
        save_picture(paint(model, body, FITS[name]), OUT / f"novice_dress_{name}_albedo.png")
        export(model, body, OUT / f"novice_dress_{name}.glb")
        print(f"wrote {name}: {sum(len(p.vertices) - 2 for p in model.data.polygons)} triangles")


if __name__ == "__main__":
    main()
