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

sys.path.insert(0, str(Path(__file__).resolve().parent))
from clothkit import (  # noqa: E402
    ARM, Body, CLOTH, COLLAR, CUFF, Canvas, MASTER, RIM, SUPERSAMPLING, bake_occlusion, bleed, blobs,
    border_loops, corners_of, cover, cut, dashes, export, face_towards, fold, follow_the_shin, hang,
    keep_to_own_side, mark_seams, points_on, relax, report, rigged, save_picture, shrink, smooth, subdivide,
    thin_out, tidy, trouser_cloth, turn_in, turned_up_cuff, unwrap)

OUT = MASTER / "Gear" / "NoviceDress"

TEXTURE = 1024

NECK_FRONT_Y, NECK_BACK_Y = -0.05, 0.10
OPEN_WIDTH = 0.042
UNDER_THE_SHIRT = 0.18  # how far the jeans go on above the shirt's hem, as a lining between shirt and skin
SHIRT, JEANS = 0, 1
SHIRT_TRIANGLES, JEANS_TRIANGLES = 740, 650  # before the borders are sewn on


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

    jeans = trouser_cloth(body, fit.waist, fit.ankle)
    tidy(jeans)
    relax(jeans, body.tree, lambda v: 0.008, 4)
    straighten_legs(jeans, body, fit)
    thin_out(jeans, JEANS_TRIANGLES)
    legs = points_on(body.bm, lambda v: fit.ankle < v.co.z < fit.waist
                     and sum(body.share(v, layer, f"{b}.{s}") for b in ARM for s in "lr") < 0.3)
    cover(jeans, legs, 0.006)
    keep_to_own_side(jeans, crotch)
    follow_the_shin(jeans, body)

    shirt = shirt_cloth(body, fit)
    tidy(shirt)
    hang(shirt, body, fit, body.bones["chest"].z + 0.06)
    chest = body.bones["chest"].z

    def clearance(v):
        """More below the chest, where the body folds when it bends."""
        return 0.012 + 0.012 * min(1.0, max(0.0, (chest + 0.02 - v.co.z) / 0.08))
    mark_neckline(shirt, fit)
    relax(shirt, body.tree, clearance, 6)
    thin_out(shirt, SHIRT_TRIANGLES)
    jeans.normal_update()
    cover(shirt, [p for bm in (body.bm, jeans) for p in corners_of(bm, lambda v: v.co.z > fit.hem)], 0.008)
    sew_collar(shirt, body, fit)

    for loop in list(border_loops(jeans)):
        if loop[0].co.z < 0.5:
            turned_up_cuff(jeans, loop, Vector((0, 0, 1)), 0.055, 0.009)
    for loop in list(border_loops(shirt)):
        middle = sum((v.co for v in loop), Vector()) / len(loop)
        if abs(middle.x) > 0.1:
            side = "l" if middle.x > 0 else "r"
            up = (body.bones[f"lowerarm.{side}"] - body.bones[f"wrist.{side}"]).normalized()
            turned_up_cuff(shirt, loop, up, 0.04, 0.008)
        elif middle.z < body.bones["chest"].z:
            for v in loop:  # thinning out left the edge ragged
                v.co.z = fit.hem
            turn_in(shirt, loop, Vector((0, 0, 1)))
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
    return rigged(bm, body, "novice_dress")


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


def paint(model, body, fit):
    size = TEXTURE * SUPERSAMPLING
    canvas = Canvas(model, size, COLOURS)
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
    return shrink(bleed(canvas.colour, canvas.covered, COLOURS["denim"]))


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
        export(model, body, OUT / f"novice_dress_{name}.glb", "novice_dress")
        report(f"novice_dress_{name}", model, "chest", "legs")


if __name__ == "__main__":
    main()
