"""Builds the novice shirt with its barrel staves, the novice boots and the novice helmet, for both bodies.

    blender -b --factory-startup --python tools/client/build_novice_armor.py [-- male|female] [shirt|boots|helmet]

Writes <piece>_<body>.glb and its albedo to clients/godot/src/Game/Master/Gear/<Piece>/. The shapes are measured off
bestia-assets/master/gear/novice_set/ref/. Every height below is one on the male body; `Body.height` finds the same
place on the other one.
"""
import math
import sys
from pathlib import Path

import bmesh
import bpy
import numpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from mathutils.kdtree import KDTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
import clothkit  # noqa: E402
from clothkit import (  # noqa: E402
    ARM, CLOTH, CUFF, Canvas, LEG, MASTER, RIM, SUPERSAMPLING, bake_occlusion, band, bleed, blobs, border_loops,
    corners_of, cover, cut, export, face_towards, fold, follow_the_shin, hang, keep_to_own_side, mark_seams, points_on,
    relax, report, rigged, save_picture, shrink, smooth, subdivide, thin_out, tidy, trouser_cloth, unwrap)

QUILT, TROUSERS, WOOD, BELT, IRON, LEATHER, SOLE, CORD = range(8)  # the parts, each painted in its own way
HARD = (WOOD, IRON, SOLE)                                          # the ones with sharp edges
FIRST_PIECE = 10  # boards and straps have a zone of their own each, from this number on


class Body(clothkit.Body):
    _MALE = {"foot.l": 0.085, "lowerleg.l": 0.515, "hips": 0.945, "spine": 1.085, "chest": 1.27, "upperarm.l": 1.425,
             "head": 1.545}

    def __init__(self, name):
        super().__init__(name)
        self.name = name
        self.scalp = bpy.data.objects["scalp_bald"]
        self.crown = max((self.scalp.matrix_world @ v.co).z for v in self.scalp.data.vertices)
        self.own_heights = [0.0, *(self.bones[b].z for b in self._MALE), self.crown]

    def height(self, on_male):
        return float(numpy.interp(on_male, [0.0, *self._MALE.values(), 1.80], self.own_heights))

    def nearest_weights(self, wanted):
        """A function that gives a point the weights of the skin below it, out of the corners `wanted(vert)` picks."""
        verts = [v for v in self.bm.verts if wanted(v)]
        tree = KDTree(len(verts))
        for i, v in enumerate(verts):
            tree.insert(v.co, i)
        tree.balance()

        def weights(co):
            total = {}
            for _, i, distance in tree.find_n(co, 4):
                for group, weight in verts[i][self.weights].items():
                    total[group] = total.get(group, 0.0) + weight / (distance + 0.004)
            return settle(total)
        return weights


def settle(weights):
    """The four strongest bones, adding up to one."""
    strongest = sorted(weights.items(), key=lambda w: -w[1])[:4]
    total = sum(w for _, w in strongest)
    return {group: w / total for group, w in strongest if w / total > 0.01}


class Part:
    """A piece that is not cut from the body: faces built by hand, with the same layers as the cloth."""

    def __init__(self):
        self.bm = bmesh.new()
        self.weights = self.bm.verts.layers.deform.verify()
        self.bm.loops.layers.uv.new("UVMap")
        self.zone = self.bm.faces.layers.int.new("zone")
        self.part = self.bm.faces.layers.int.new("part")
        self.piece = FIRST_PIECE

    def vert(self, co, weights):
        v = self.bm.verts.new(co)
        for group, weight in weights.items():
            v[self.weights][group] = weight
        return v

    def face(self, verts, part, outward, zone=None):
        unique = [v for i, v in enumerate(verts) if v not in verts[:i]]
        f = self.bm.faces.new(unique)
        f.normal_update()
        if f.normal.dot(outward) < 0:
            f.normal_flip()
        f[self.part], f[self.zone] = part, self.piece if zone is None else zone
        return f

    def loft(self, rings, part, closed=True, seams=(0,), zone=None, inside_out=False):
        """Skins rings of equally many corners. At the columns `seams` it opens, so that the piece lies flat."""
        count = len(rings[0])
        for below, above in zip(rings, rings[1:]):
            middle = sum((v.co for v in below + above), Vector()) / (2 * count)
            for i in range(count if closed else count - 1):
                j = (i + 1) % count
                corners = [below[i], below[j], above[j], above[i]]
                out = sum((v.co for v in corners), Vector()) / 4 - middle
                self.face(corners, part, -out if inside_out else out, zone)
            if closed:
                for column in seams:
                    edge = self.bm.edges.get((below[column], above[column]))
                    if edge:
                        edge.seam = True

    def open_edges(self, ring):
        for a, b in zip(ring, ring[1:] + ring[:1]):
            edge = self.bm.edges.get((a, b))
            if edge:
                edge.seam = True

    def cord(self, points, radius, weights, part=CORD, sides=3, tips=True):
        """A round string through the points."""
        points = [Vector(p) for p in points]
        rings = []
        up = Vector((0.3, 1, 0.2)).normalized()
        for i, p in enumerate(points):
            along = (points[min(i + 1, len(points) - 1)] - points[max(i - 1, 0)]).normalized()
            across = along.cross(up).normalized()
            other = along.cross(across)
            rings.append([self.vert(p + (across * math.cos(a) + other * math.sin(a)) * radius, weights)
                          for a in (2 * math.pi * k / sides for k in range(sides))])
        for k in range(len(rings) - 1):
            middle = (points[k] + points[k + 1]) / 2
            for i in range(sides):
                j = (i + 1) % sides
                corners = [rings[k][i], rings[k][j], rings[k + 1][j], rings[k + 1][i]]
                self.face(corners, part, sum((v.co for v in corners), Vector()) / 4 - middle)
            self.bm.edges.get((rings[k][0], rings[k + 1][0])).seam = True
        for ring, out in ((rings[0], points[0] - points[1]), (rings[-1], points[-1] - points[-2])) if tips else ():
            self.face(ring, part, out)
            self.open_edges(ring)

    def buckle(self, middle, out, up, half_wide, half_tall, weights, bar=0.011, deep=0.010):
        """A square frame that stands off the strap, and its pin."""
        side = up.cross(out).normalized()

        def at(x, y, z):
            return self.vert(middle + side * x + up * y + out * z, weights)
        corners = [(-1, -1), (1, -1), (1, 1), (-1, 1)]
        outer = [[at(x * half_wide, y * half_tall, z) for z in (-0.002, deep)] for x, y in corners]
        inner = [at(x * (half_wide - bar), y * (half_tall - bar), deep) for x, y in corners]
        for i, (x, y) in enumerate(corners):
            j = (i + 1) % 4
            way = side * (x + corners[j][0]) + up * (y + corners[j][1])
            self.face([outer[i][1], outer[j][1], inner[j], inner[i]], IRON, out)
            self.face([outer[i][0], outer[j][0], outer[j][1], outer[i][1]], IRON, way)
            self.bm.edges.get((outer[i][0], outer[i][1])).seam = True
        low, high = -half_wide + bar * 0.4, half_wide * 0.25
        self.face([at(x, y, deep * 1.1) for x, y in ((low, -0.004), (high, -0.004), (high, 0.004), (low, 0.004))], IRON, out)
        self.piece += 1


def merge(*meshes):
    """One bmesh out of several, all with the layers of the cloth."""
    whole = meshes[0].copy()
    for bm in meshes[1:]:
        step = bpy.data.meshes.new("step")
        bm.to_mesh(step)
        whole.from_mesh(step)
    return whole


def named_part(bm, part):
    layer = bm.faces.layers.int.get("part") or bm.faces.layers.int.new("part")
    for f in bm.faces:
        f[layer] = part


# ---------------------------------------------------------------- shirt and trousers

HEM, SLEEVE_END = 0.905, 0.86
NECK = {"male": (1.482, 1.528), "female": (1.370, 1.428)}  # front and back
NECK_FRONT_Y, NECK_BACK_Y = -0.05, 0.10
DRAPE = {"male": 0.10, "female": 0.20}
BOOT_TOP, TROUSER_END = 0.333, 0.100
LINING = 0.10  # how far the trousers go on above the hem
SHIRT_TRIANGLES, TROUSER_TRIANGLES = 460, 440  # before the borders are sewn on


def quilted_shirt(body, hem):
    bm = body.bm.copy()
    for side in "lr":
        shoulder, elbow = body.bones[f"upperarm.{side}"], body.bones[f"lowerarm.{side}"]
        cut(bm, body.limb_faces(bm, side, ARM), shoulder.lerp(elbow, SLEEVE_END), elbow - shoulder)
    cut(bm, bm.faces[:], Vector((0, 0, hem)), Vector((0, 0, -1)))
    front, back = NECK[body.name]
    along = Vector((0, NECK_BACK_Y - NECK_FRONT_Y, back - front))
    around_neck = [f for f in bm.faces if abs(f.calc_center_median().x) < 0.13 and f.calc_center_median().z > front - 0.08]
    cut(bm, around_neck, Vector((0, NECK_FRONT_Y, front)), Vector((0, -along.z, along.y)))
    return bm


def wide_trousers(body, hem, crotch):
    """Loose on the leg and gathered above the boot, and inside the boot as tight as it goes."""
    bm = trouser_cloth(body, hem + LINING, body.height(TROUSER_END))
    tidy(bm)
    top, knee = body.height(BOOT_TOP), body.height(0.515)

    def clearance(v):
        above = min(1.0, max(0.0, (v.co.z - top) / 0.03))
        puffed = math.exp(-((v.co.z - top - 0.065) / 0.055) ** 2)
        behind_knee = math.exp(-((v.co.z - knee) / 0.07) ** 2)
        return 0.004 + above * (0.009 + 0.010 * puffed + 0.004 * behind_knee)
    relax(bm, body.tree, clearance, 5)
    thin_out(bm, TROUSER_TRIANGLES)
    layer = body.weights
    legs = points_on(body.bm, lambda v: body.height(TROUSER_END) < v.co.z < hem + LINING
                     and sum(body.share(v, layer, f"{b}.{s}") for b in ARM for s in "lr") < 0.3)
    cover(bm, legs, 0.004)
    keep_to_own_side(bm, crotch)
    follow_the_shin(bm, body)
    for loop in list(border_loops(bm)):
        if loop[0].co.z < 0.5:
            turn_in(bm, loop, Vector((0, 0, 1)))
    return bm


def turn_in(bm, loop, up, deep=0.012):
    """The smallest border there is: one strip that goes back in, so that nobody looks through between cloth and skin."""
    centre = sum((v.co for v in loop), Vector()) / len(loop)
    at = {v: v.co.copy() for v in loop}
    rim = band(bm, loop, [lambda v: at[v] + (centre - at[v]).normalized() * 0.008 + up * deep], RIM)
    face_towards(rim, lambda co: centre - co)


def turned_up_cuff(bm, loop, up, height, thick):
    centre = sum((v.co for v in loop), Vector()) / len(loop)
    for v in loop:  # thinning out left the edge ragged
        v.co -= up * (v.co - centre).dot(up)
    out = {v: (v.co - centre).normalized() for v in loop}
    at = {v: v.co.copy() for v in loop}
    cuff = band(bm, loop, [lambda v: at[v] + out[v] * thick + up * height, lambda v: at[v] - out[v] * 0.004 + up * height], CUFF)
    face_towards(cuff, lambda co: (co - centre) - up * (co - centre).dot(up))
    turn_in(bm, loop, up)


def convex(points):
    """The points a string pulled round them would touch, counter-clockwise."""
    points = sorted(set(points))

    def half(line):
        kept = []
        for p in line:
            while len(kept) > 1 and ((kept[-1][0] - kept[-2][0]) * (p[1] - kept[-2][1])
                                     - (kept[-1][1] - kept[-2][1]) * (p[0] - kept[-2][0])) <= 0:
                kept.pop()
            kept.append(p)
        return kept[:-1]
    return half(points) + half(points[::-1])


class Girth:
    """A string pulled round the torso at one height. `at(share)` walks it from the middle of the front (0) over the
    left side to the middle of the back (1), and with a minus sign over the right side."""

    def __init__(self, tree, axis_y, z, turns=96):
        points = []
        for k in range(turns):
            a = 2 * math.pi * k / turns
            out = Vector((math.cos(a), math.sin(a), 0))
            at, _, _, _ = tree.ray_cast(Vector((0, axis_y, z)) + out * 0.5, -out, 0.5)
            if at:
                points += [(round(at.x, 5), round(at.y, 5)), (round(-at.x, 5), round(at.y, 5))]
        hull = convex(points)
        front, back = min(p[1] for p in hull), max(p[1] for p in hull)
        left = sorted([p for p in hull if p[0] > 1e-4], key=lambda p: math.atan2(p[0], axis_y - p[1]))
        self.line = [Vector((0, front, z)), *(Vector((*p, z)) for p in left), Vector((0, back, z))]
        self.far = [0.0]
        for a, b in zip(self.line, self.line[1:]):
            self.far.append(self.far[-1] + (b - a).length)

    def at(self, share):
        along = abs(share) * self.far[-1]
        i = next(k for k in range(1, len(self.far)) if self.far[k] >= along - 1e-9)
        a, b = self.line[i - 1], self.line[i]
        p = a.lerp(b, (along - self.far[i - 1]) / max(self.far[i] - self.far[i - 1], 1e-9))
        return Vector((-p.x if share < 0 else p.x, p.y, p.z))

    def reach(self, way, axis_y):
        """How far the string is from the middle of the body in this direction."""
        way = Vector((abs(way.x), way.y)).normalized()
        for a, b in zip(self.line, self.line[1:]):
            a, b = Vector((a.x, a.y - axis_y)), Vector((b.x, b.y - axis_y))
            along = b - a
            turn = way.x * along.y - way.y * along.x
            if abs(turn) > 1e-9:
                share = (way.y * a.x - way.x * a.y) / turn
                if -1e-3 <= share <= 1 + 1e-3 and (a + along * share).dot(way) > 0:
                    return (a + along * share).length
        return 0.0

    def chord(self, low, high, gap):
        """Both ends of a straight board over this stretch, pushed out until nothing looks through it."""
        a, b = self.at(low), self.at(high)
        out = Vector((b.y - a.y, a.x - b.x, 0)).normalized()
        if out.dot(a + b - 2 * Vector((0, self.line[0].lerp(self.line[-1], 0.5).y, a.z))) < 0:
            out = -out
        deep = max((self.at(low + (high - low) * k / 8) - a).dot(out) for k in range(9))
        return a + out * (deep + gap), b + out * (deep + gap), out


# Each stave of the left side: its stretch of the girth, its lower and upper end, how light its wood is, and how it
# goes on over the shoulder. The stave in the middle of the back stands alone.
STAVES = [
    (0.14, 0.295, 0.985, 1.37, 0.85, "front"),
    (0.305, 0.425, 1.020, 1.375, 0.30, None),
    (0.435, 0.545, 1.032, 1.235, 0.75, None),
    (0.555, 0.655, 1.026, 1.245, 0.40, None),
    (0.665, 0.775, 1.012, 1.37, 0.25, "back"),
    (0.785, 0.905, 0.985, 1.445, 0.85, None),
]
SHOULDER_LANES = {"front": (0.56, 0.98), "back": (0.98, 0.68)}  # where they cross it, in shares of its width
BACK_STAVE = (0.915, 1.0, 0.988, 1.44, 0.20)
STAVE_THICK = 0.011
BELTS = (1.305, 1.145)
BELT_HALF = 0.026


def staves(armor, shirt, body):
    """`shirt` is the cloth as it will be and as it was before it was thinned out: between them they have no dents."""
    torso = shirt.copy()
    layer = torso.verts.layers.deform.active
    sleeves = [f for f in torso.faces if sum(body.share(v, layer, *(f"{b}.{s}" for b in ARM for s in "lr")) for v in f.verts) / len(f.verts) > 0.45]
    bmesh.ops.delete(torso, geom=sleeves, context="FACES")
    bare = shirt.copy()
    zone = bare.faces.layers.int["zone"]
    bmesh.ops.delete(bare, geom=[f for f in bare.faces if f[zone] != CLOTH], context="FACES")
    tree, whole = BVHTree.FromBMesh(torso), BVHTree.FromBMesh(bare)
    axis_y = body.bones["spine"].y
    skin = body.nearest_weights(lambda v: sum(body.share(v, body.weights, f"{b}.{s}") for b in ARM + LEG for s in "lr") < 0.6)
    limbs = {body.groups[f"{b}.{s}"] for b in ARM + LEG for s in "lr"}

    def stiff(co):
        """Wood does not follow the arms or the legs."""
        weights = {g: w for g, w in skin(co).items() if g not in limbs}
        return settle(weights) if weights else {body.groups["chest"]: 1.0}

    def girth(z, known={}):
        key = (body.name, round(z, 4))
        if key not in known:
            known[key] = Girth(tree, axis_y, z)
        return known[key]

    def over_shoulder(low, way):
        """Rows from the chest (or the back) up to the top of the shoulder, fanned round a point inside it."""
        z = body.height(1.345)
        ends = [math.copysign(lane * body.bones["upperarm.l"].x, low) for lane in SHOULDER_LANES[way]]
        rows = []
        for angle in (36, 60, 82, 102) if way == "front" else (34, 58, 80):
            a = math.radians(angle)
            out = Vector((0, math.cos(a) * (-1 if way == "front" else 1), math.sin(a)))
            reach = []
            for k in range(5):
                start = Vector((ends[0] + (ends[1] - ends[0]) * k / 4, axis_y, z))
                at, _, _, _ = whole.ray_cast(start + out * 0.4, -out, 0.4)
                reach.append((at - start).dot(out) if at else None)
            on_cloth = [k for k in range(5) if reach[k] is not None]  # the inner end can lie over the neck opening
            reach = [reach[min(on_cloth, key=lambda q: abs(q - k))] for k in range(5)]
            slope = (reach[4] - reach[0]) / 4
            deep = max(r - reach[0] - slope * k for k, r in enumerate(reach))
            gap = 0.003 if way == "back" else 0.012
            rows.append((Vector((ends[0], axis_y, z)) + out * (reach[0] + deep + gap),
                         Vector((ends[1], axis_y, z)) + out * (reach[4] + deep + gap), out))
        return rows

    rng = numpy.random.default_rng(5)
    for low, high, bottom, top, light, way in [*STAVES, (*BACK_STAVE, None)]:
        for side in (1, -1) if high < 1 else (1,):
            shift = rng.uniform(-0.008, 0.008)
            a, b = (low * side, high * side) if high < 1 else (-low, low)
            rows = []
            for k in range(4):
                z = body.height(bottom + shift + (top - bottom) * k / 3)
                if high < 1:
                    left, right, out = girth(z).chord(a, b, 0.004)
                    step = (body.height(top) - body.height(bottom)) / 3
                    bulge = max((girth(z + step * d).chord(a, b, 0.004)[0] - left).dot(out) for d in (-0.66, -0.33, 0, 0.33, 0.66)
                                if body.height(bottom) <= z + step * d <= body.height(top))
                    rows.append((left + out * bulge, right + out * bulge, out))
                else:
                    here = girth(z)
                    p = here.at(low)
                    y = max(p.y, here.at(1).y) + 0.004
                    rows.append((Vector((-p.x, y, z)), Vector((p.x, y, z)), Vector((0, 1, 0))))
            if way:
                rows += over_shoulder(a, way)
            board(armor, rows, stiff, light, closed=2 if way == "front" else 0)
            if way == "front":
                l, r, out = rows[-3]
                rivet(armor, (l + r) / 2 + out * STAVE_THICK, out, 0.0135, stiff((l + r) / 2))
    return stiff


def board(armor, rows, weights, light, closed=0):
    """A tray without a back: the face of the board and its four narrow sides. Only its last `closed` lengths have one."""
    inner, outer = [], []
    for left, right, out in rows:
        w = weights((left + right) / 2)
        inner.append([armor.vert(p - out * 0.003, w) for p in (left, right)])
        outer.append([armor.vert(p + out * STAVE_THICK, w) for p in (left, right)])
    zone = armor.piece
    for k in range(len(rows) - 1):
        out = rows[k][2] + rows[k + 1][2]
        across = rows[k][1] - rows[k][0]
        armor.face([outer[k][0], outer[k][1], outer[k + 1][1], outer[k + 1][0]], WOOD, out)
        for i, way in ((0, -across), (1, across)):
            armor.face([inner[k][i], outer[k][i], outer[k + 1][i], inner[k + 1][i]], WOOD, way)
    for k in range(len(rows) - 1 - closed, len(rows) - 1):
        armor.face([inner[k][0], inner[k][1], inner[k + 1][1], inner[k + 1][0]], WOOD, -rows[k][2] - rows[k + 1][2])
    for k, next_to in ((0, 1), (-1, -2)):
        armor.face([inner[k][0], inner[k][1], outer[k][1], outer[k][0]], WOOD, rows[k][0] - rows[next_to][0])
        for i in (0, 1):
            armor.bm.edges.get((inner[k][i], outer[k][i])).seam = True
    armor.lights[zone] = light
    armor.piece += 1


def rivet(armor, middle, out, radius, weights):
    side = out.orthogonal().normalized()
    other = out.cross(side)
    ring = [armor.vert(middle + (side * math.cos(a) + other * math.sin(a)) * radius, weights) for a in (math.pi / 3 * k for k in range(6))]
    tip = armor.vert(middle + out * 0.008, weights)
    for i in range(6):
        armor.face([ring[i], ring[(i + 1) % 6], tip], IRON, out)
    armor.piece += 1


def belts(armor, shirt_tree_bm, body, stiff):
    """Pulled tight round everything that is there by now."""
    both = merge(shirt_tree_bm, armor.bm)
    tree = BVHTree.FromBMesh(both)
    axis_y = body.bones["spine"].y
    half = 7
    for height in BELTS:
        z = body.height(height)
        rings = {}
        for dz in (-BELT_HALF, BELT_HALF):
            line = Girth(tree, axis_y, z + dz)
            shares = [k / half for k in range(half + 1)] + [-k / half for k in range(half - 1, 0, -1)]
            spots = [line.at(s) for s in shares]
            middle = Vector((0, axis_y, z + dz))
            push = [0.0] * len(spots)
            for k, p in enumerate(spots):  # a corner of a board can lie between two corners of the belt
                after = (k + 1) % len(spots)
                out = Vector((spots[after].y - p.y, p.x - spots[after].x, 0)).normalized()
                out = out if out.dot(p - middle) > 0 else -out
                low = -1 if k == half else shares[k]  # where the left side meets the right one
                high = shares[after]
                deep = max((line.at(low + (high - low) * q / 12) - p).dot(out) for q in range(13))
                push[k], push[after] = max(push[k], deep), max(push[after], deep)
            spots = [p + (p - middle).normalized() * by for p, by in zip(spots, push)]
            for name, gap in (("under", -0.004), ("over", 0.007)):
                rings[dz > 0, name] = [p + Vector(((p - middle).x, (p - middle).y, 0)).normalized() * gap for p in spots]
        weights = [stiff((a + b) / 2) for a, b in zip(rings[False, "over"], rings[True, "over"])]
        rows = [[armor.vert(p, w) for p, w in zip(rings[key], weights)]
                for key in ((False, "under"), (False, "over"), (True, "over"), (True, "under"))]
        count = len(rows[0])
        for (below, above), way in zip(zip(rows, rows[1:]), (Vector((0, 0, -1)), None, Vector((0, 0, 1)))):
            for i in range(count):
                j = (i + 1) % count
                corners = [below[i], below[j], above[j], above[i]]
                out = way or sum((v.co for v in corners), Vector()) / 4 - Vector((0, axis_y, z))
                armor.face(corners, BELT, out)
            for column in (0, half):
                armor.bm.edges.get((below[column], above[column])).seam = True
        front = (rings[False, "over"][0] + rings[True, "over"][0]) / 2
        armor.piece += 1
        up = (rings[True, "over"][0] - rings[False, "over"][0]).normalized()
        armor.buckle(front, up.cross(Vector((1, 0, 0))) * -1 if up.cross(Vector((1, 0, 0))).y > 0 else up.cross(Vector((1, 0, 0))),
                     up, 0.036, 0.036, weights[0], bar=0.0115)


SKIRT = 0.06  # so far above the hem the shirt stops following the body


def sew_skirt(shirt, loop, body, trousers, hem):
    """The last piece of the shirt hangs from it: it spans the legs and the seat, and flares a little."""
    tree = merge_plain(body.bm, trousers, lambda f: f.calc_center_median().z > 0.6 and abs(f.calc_center_median().x) < 0.24)
    axis_y = body.bones["spine"].y
    skin = body.nearest_weights(lambda v: sum(body.share(v, body.weights, f"{b}.{s}") for b in ARM for s in "lr") < 0.1)
    start = loop[0].co.z
    ways = {v: Vector((v.co.x, v.co.y - axis_y, 0)) for v in loop}
    far = {v: ways[v].length for v in loop}
    rings = []
    for share in (1.0,):
        z = start + (hem - start) * share
        below = Girth(tree, axis_y, z)
        far = {v: max(far[v] + 0.003, below.reach(ways[v], axis_y) + 0.012) for v in loop}
        rings.append({v: Vector((0, axis_y, z)) + ways[v].normalized() * far[v] for v in loop})
    faces = band(shirt, loop, [lambda v, ring=ring: ring[v] for ring in rings], CLOTH)
    face_towards(faces, lambda co: Vector((co.x, co.y - axis_y, 0)))
    layer = shirt.verts.layers.deform.active
    for v in {v for f in faces for v in f.verts if v.co.z < start - 1e-4}:
        mixed = dict(v[layer].items())
        for group, weight in skin(v.co).items():
            mixed[group] = mixed.get(group, 0.0) + weight
        v[layer].clear()
        for group, weight in settle(mixed).items():
            v[layer][group] = weight


def stand_collar(bm, loop, up, height, thick):
    """Round the neck, with an inner wall, as the cloth does not touch the skin there."""
    centre = sum((v.co for v in loop), Vector()) / len(loop)
    out = {v: ((v.co - centre) - up * (v.co - centre).dot(up)).normalized() for v in loop}
    at = {v: v.co.copy() for v in loop}
    wall = band(bm, loop, [lambda v: at[v] + out[v] * thick + up * height], CUFF)
    face_towards(wall, lambda co: co - centre)
    top = wall[-1].verts[:]
    edge = next(loop for loop in border_loops(bm) if top[-1] in loop or top[-2] in loop)
    inside = band(bm, edge, [lambda v: v.co - up * (height + 0.020) - (v.co - centre).normalized() * 0.012], RIM)
    face_towards(inside, lambda co: centre - co)


def build_shirt(body):
    hem = body.height(HEM)
    crotch = min(v.co.z for v in body.bm.verts if abs(v.co.x) < 0.01 and 0.7 < v.co.z < 1.1)
    trousers = wide_trousers(body, hem, crotch)

    shirt = quilted_shirt(body, hem + SKIRT)
    tidy(shirt)

    class Fall:
        drape = DRAPE[body.name]
    Fall.hem = hem
    chest = body.bones["chest"].z
    hang(shirt, body, Fall, chest + 0.06)
    relax(shirt, body.tree, lambda v: 0.011 + 0.011 * min(1.0, max(0.0, (chest + 0.02 - v.co.z) / 0.08)), 7)
    before = shirt.copy()
    thin_out(shirt, SHIRT_TRIANGLES)
    trousers.normal_update()
    cover(shirt, [p for bm in (body.bm, trousers) for p in corners_of(bm, lambda v: v.co.z > hem)], 0.008)
    front, back = NECK[body.name]
    neck_up = Vector((0, -(back - front), NECK_BACK_Y - NECK_FRONT_Y)).normalized()
    for loop in list(border_loops(shirt)):
        middle = sum((v.co for v in loop), Vector()) / len(loop)
        if abs(middle.x) > 0.1:
            side = "l" if middle.x > 0 else "r"
            up = (body.bones[f"upperarm.{side}"] - body.bones[f"lowerarm.{side}"]).normalized()
            turned_up_cuff(shirt, loop, up, 0.020, 0.006)
        elif middle.z < chest:
            sew_skirt(shirt, loop, body, trousers, hem)
            lower = next(edge for edge in border_loops(shirt) if max(v.co.z for v in edge) < hem + 0.01)
            turn_in(shirt, lower, Vector((0, 0, 1)))
        else:
            stand_collar(shirt, loop, neck_up, 0.026, 0.008)
    shirt.normal_update()

    armor = Part()
    armor.lights = {}
    named_part(shirt, QUILT)
    named_part(trousers, TROUSERS)
    full = merge(shirt, before)
    stiff = staves(armor, full, body)
    torso = full.copy()
    layer = torso.verts.layers.deform.active
    bmesh.ops.delete(torso, geom=[f for f in torso.faces if sum(body.share(v, layer, *(f"{b}.{s}" for b in ARM for s in "lr")) for v in f.verts) / len(f.verts) > 0.3], context="FACES")
    belts(armor, torso, body, stiff)
    return merge(shirt, trousers, armor.bm), armor.lights


# ---------------------------------------------------------------- boots

# From the ground up: height, then where the boot begins and ends between heel (0) and toe (1), then its width.
FOOT = [(0.029, 0.0, 0.99, 1.0), (0.072, 0.01, 0.95, 0.96), (0.110, 0.04, 0.665, 0.84), (0.150, 0.06, 0.50, 0.86)]
CUFF_FROM = 0.250
STRAP = (0.222, 0.246)
COLUMNS = 8
HALVES = (0, COLUMNS // 2)  # front and back
SOLE_WIDTH = ([0.0, 0.12, 0.40, 0.70, 0.90, 1.0], [0.70, 0.78, 0.76, 1.0, 0.86, 0.66])


def build_boots(body):
    boots = Part()
    boots.lights = {}
    trousers = wide_trousers(body, body.height(HEM), 0.8)
    boot(boots, body, trousers, "l")
    return boots.bm, boots.lights


def boot(boots, body, trousers, side):
    ankle, toes = body.bones[f"foot.{side}"], body.bones[f"toes.{side}"]
    ahead = Vector((toes.x - ankle.x, toes.y - ankle.y, 0)).normalized()
    outwards = Vector((-ahead.y, ahead.x, 0))
    if outwards.x * ankle.x < 0:
        outwards = -outwards
    mine = [v for v in body.bm.verts if v.co.z < body.height(0.42) and v.co.x * ankle.x > 0
            and sum(body.share(v, body.weights, f"{b}.{side}") for b in LEG) > 0.5]
    weights = body.nearest_weights(lambda v: v in set(mine))
    low = [v.co for v in mine if v.co.z < 0.06]
    forward = [p.dot(ahead) for p in low]
    across = [p.dot(outwards) for p in low]
    heel, length = min(forward) - 0.012, max(forward) - min(forward) + 0.030
    middle, wide = (min(across) + max(across)) / 2, (max(across) - min(across)) / 2 + 0.009
    skin = merge_plain(body.bm, trousers, lambda f: f.calc_center_median().x * ankle.x > 0)

    def ring(z, back, front, width, grown=0.0):
        """One slice of the foot, seen from above."""
        spots = []
        for k in range(COLUMNS):
            a = 2 * math.pi * k / COLUMNS
            t = (back + front) / 2 + (front - back) / 2 * math.cos(a)
            half = wide * width * float(numpy.interp(t, *SOLE_WIDTH))
            round_off = math.copysign(abs(math.sin(a)) ** 0.75, math.sin(a))
            spots.append(ahead * (heel + length * t + grown * math.cos(a)) + outwards * (middle + (half + grown) * round_off)
                         + Vector((0, 0, z)))
        return spots

    def leg_ring(z, gap):
        """One slice of the shaft, round what it has to hold."""
        knee = body.bones[f"lowerleg.{side}"]
        core = ankle.lerp(knee, (z - ankle.z) / (knee.z - ankle.z))
        reach = {}
        for name, way in (("front", ahead), ("back", -ahead), ("out", outwards), ("in", -outwards)):
            far = []
            for tilt in (-0.4, 0, 0.4):
                for dz in (-0.02, 0, 0.02):
                    ray = (way + Vector((-way.y, way.x, 0)) * tilt).normalized()
                    at, _, _, _ = skin.ray_cast(core + Vector((0, 0, dz)) + ray * 0.2, -ray, 0.2)
                    far.append((at - core).dot(way) if at else 0.0)
            reach[name] = max(far) + gap
        spots = []
        for k in range(COLUMNS):
            a = 2 * math.pi * k / COLUMNS
            c, s = math.cos(a), math.sin(a)
            spots.append(core + ahead * (c * reach["front" if c > 0 else "back"]) + outwards * (s * reach["out" if s > 0 else "in"]))
        return spots

    def corners(spots):
        return [boots.vert(p, weights(p)) for p in spots]

    def holding(spots, gap=0.005):
        """Pushes a slice out where the foot would look through it, also between two of its corners."""
        centre = sum(spots, Vector()) / len(spots)
        push = [0.0] * len(spots)
        for k in range(len(spots)):
            for share in (0, 0.25, 0.5, 0.75):
                p = spots[k].lerp(spots[(k + 1) % len(spots)], share)
                out = Vector((p.x - centre.x, p.y - centre.y, 0))
                for dz in (-0.012, 0.0, 0.012):
                    start = Vector((centre.x, centre.y, max(0.004, p.z + dz)))
                    at, _, _, _ = skin.ray_cast(start + out.normalized() * 0.3, -out.normalized(), 0.3)
                    deep = (at - start).length + gap - out.length if at else 0.0
                    for q in (k, (k + 1) % len(spots)) if share else (k,):
                        push[q] = max(push[q], deep)
        return [p + Vector((p.x - centre.x, p.y - centre.y, 0)).normalized() * by for p, by in zip(spots, push)]

    foot = [holding(ring(z, back, front, width), 0.009) for z, back, front, width in FOOT]
    centre = ahead * (heel + length / 2) + outwards * middle
    lowest = [holding(ring(z, 0.02, 0.97, 0.95)) for z in (0.010, 0.022)]
    outline = [max(slices, key=lambda p: Vector((p.x - centre.x, p.y - centre.y)).length) for slices in zip(foot[0], *lowest)]
    core = sum(outline, Vector()) / COLUMNS
    sole_top = FOOT[0][0]
    foot[0] = [Vector((p.x, p.y, sole_top)) for p in outline]

    def sole_ring(z, by):
        return corners([p + Vector((p.x - core.x, p.y - core.y, 0)).normalized() * by + Vector((0, 0, z - p.z)) for p in outline])
    bottom, edge = sole_ring(-0.008, 0.005), sole_ring(sole_top, 0.0)
    foot = [corners(spots) for spots in foot]
    for k in range(COLUMNS // 2):  # in strips across, so that it bends with the toes
        boots.face([bottom[k], bottom[k + 1], bottom[-k - 1], bottom[-k % COLUMNS]], SOLE, Vector((0, 0, -1)))
    boots.loft([bottom, edge], SOLE, seams=HALVES)
    boots.open_edges(bottom)
    boots.piece += 1

    top = body.height(BOOT_TOP)
    upper = foot + [corners(leg_ring(body.height(CUFF_FROM), 0.010))]
    boots.loft(upper, LEATHER, seams=HALVES)
    boots.piece += 1

    def wider(spots, by):
        centre = sum(spots, Vector()) / len(spots)
        return [p + Vector(((p - centre).x, (p - centre).y, 0)).normalized() * by for p in spots]
    low_cuff, high_cuff = leg_ring(body.height(CUFF_FROM) - 0.004, 0.018), leg_ring(top, 0.016)
    for p, q in zip(low_cuff, high_cuff):
        flat = q - p
        if Vector((flat.x, flat.y, 0)).dot(p - sum(low_cuff, Vector()) / COLUMNS) < 0:
            q.x, q.y = p.x, p.y
    high_cuff = wider(high_cuff, 0.003)
    cuff = [corners(low_cuff), corners(high_cuff)]
    boots.loft(cuff, LEATHER, seams=HALVES)
    inside = [cuff[1], corners([p - Vector((0, 0, 0.035)) for p in leg_ring(top, -0.016)])]  # down to what is in the boot
    boots.loft(inside, LEATHER, seams=HALVES, zone=RIM, inside_out=True)
    boots.open_edges(cuff[1])
    boots.piece += 1
    at_side = COLUMNS // 4
    spot = sum((leg_ring(body.height(z), 0.013)[at_side] for z in STRAP), Vector()) / 2
    boots.buckle(spot, outwards, Vector((0, 0, 1)), 0.022, 0.024, weights(spot), bar=0.007, deep=0.006)


def add_mirrored(model, body):
    """The right one of a pair: same texture, bones of the other side."""
    bm = bmesh.new()
    bm.from_mesh(model.data)
    layer = bm.verts.layers.deform.active
    other = {i: body.groups.get(name[:-2] + ".r", i) if name.endswith(".l") else i for name, i in body.groups.items()}
    copied = bmesh.ops.duplicate(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:])["geom"]
    for v in (g for g in copied if isinstance(g, bmesh.types.BMVert)):
        v.co.x = -v.co.x
        weights = dict(v[layer].items())
        v[layer].clear()
        for group, weight in weights.items():
            v[layer][other[group]] = weight
    bmesh.ops.reverse_faces(bm, faces=[g for g in copied if isinstance(g, bmesh.types.BMFace)])
    bm.to_mesh(model.data)


def add_slim_shaft(model, body):
    """A shape for wide trousers, which fall over the boot: the shaft with cuff and strap goes inside the leg."""
    model.shape_key_add(name="Basis")
    slim = model.shape_key_add(name="under_trousers", from_mix=False)
    slim.value = 0
    for v, to in zip(model.data.vertices, slim.data):
        side = "l" if v.co.x > 0 else "r"
        ankle, knee = body.bones[f"foot.{side}"], body.bones[f"lowerleg.{side}"]
        if v.co.z > body.height(0.150):
            core = ankle.lerp(knee, (v.co.z - ankle.z) / (knee.z - ankle.z))
            to.co = core + (v.co - core) * 0.45


def merge_plain(a, b, wanted):
    """A search tree over the faces of both that `wanted(face)` picks."""
    verts, faces = [], []
    for bm in (a, b):
        for f in bm.faces:
            if wanted(f):
                faces.append(range(len(verts), len(verts) + len(f.verts)))
                verts += [v.co[:] for v in f.verts]
    return BVHTree.FromPolygons(verts, [list(f) for f in faces])


# ---------------------------------------------------------------- helmet

# Degrees from the face round to the back of the head, and how far below the crown the edge runs there.
EDGE = [(0, 0.083), (20, 0.084), (38, 0.088), (50, 0.100), (58, 0.140), (66, 0.196), (78, 0.220), (94, 0.216),
        (112, 0.200), (134, 0.190), (158, 0.187), (180, 0.187)]
ROWS = 6
HELMET_GAP = 0.011


def build_helmet(body):
    helmet = Part()
    helmet.lights = {}
    head = {body.groups["head"]: 1.0}
    skin = bmesh.new()
    skin.from_mesh(body.object.data)
    scalp = body.scalp.data.copy()
    scalp.transform(body.scalp.matrix_world)
    skin.from_mesh(scalp)
    tree = BVHTree.FromBMesh(skin)
    crown = body.crown
    middle_y = body.bones["head"].y - 0.006

    def reach(az, el, z):
        out = Vector((math.sin(az) * math.cos(el), -math.cos(az) * math.cos(el), math.sin(el)))
        start = Vector((0, middle_y, z))
        at, _, _, _ = tree.ray_cast(start + out * 0.35, -out, 0.35)
        return (at - start).length if at else 0.0, out

    turns = [math.radians(a) for a, _ in EDGE]
    drops = [d for _, d in EDGE]
    columns = [(a, d) for a, d in zip(turns, drops)] + [(-a, d) for a, d in list(zip(turns, drops))[-2:0:-1]]
    centre_z = crown - 0.115
    grid = []
    for az, drop in columns:
        line, widest = [], 0.0
        for row in range(ROWS):
            # The upper rows fan out from the middle of the head, the lower ones go straight down to the edge.
            share = row / (ROWS - 1)
            z_edge = crown - drop
            tilt = math.radians(68) * (1 - share) if z_edge < centre_z else math.radians(68) + (math.asin(min(1, (z_edge - centre_z) / 0.10)) - math.radians(68)) * share
            z = centre_z if z_edge >= centre_z else centre_z + (z_edge - centre_z) * share ** 1.6
            far, out = reach(az, tilt, z)
            if share > 0.5 and 52 < abs(math.degrees(az)) < 125:  # an ear is narrower than the columns are apart
                far = max(far, *(reach(az + math.radians(turn), tilt, z + dz)[0] for turn in (-9, -5, 5, 9) for dz in (-0.010, 0, 0.010)))
            level = far * math.cos(tilt)
            widest = max(widest, level)
            if share > 0.5 and abs(math.degrees(az)) > 52:  # the flap hangs down and does not follow the jaw
                far = max(far, widest * 0.93 / max(math.cos(tilt), 0.3))
            line.append([Vector((0, middle_y, z)), out, far + HELMET_GAP])
        grid.append(line)
    for _ in range(2):  # leather spans the ears instead of following them
        before = [[spot[2] for spot in line] for line in grid]
        for c, line in enumerate(grid):
            for r in range(ROWS):
                near = [before[c - 1][r], before[(c + 1) % len(grid)][r]] + [before[c][q] for q in (r - 1, r + 1) if 0 <= q < ROWS]
                line[r][2] = max(before[c][r] * 0.45 + 0.55 * sum(near) / len(near), before[c][r] - 0.003)
    rings = [[helmet.vert(start + out * far, head) for start, out, far in (line[r] for line in grid)] for r in range(ROWS)]
    top = helmet.vert(Vector((0, middle_y + 0.004, crown + HELMET_GAP)), head)
    count = len(columns)
    for i in range(count):
        j = (i + 1) % count
        helmet.face([top, rings[0][i], rings[0][j]], LEATHER, Vector((0, 0, 1)))
    helmet.loft(rings, LEATHER, seams=(0, count // 2))
    for upper, lower in zip([[top] * count, *rings], rings):  # opens along the lacing, front and back
        for column in (0, count // 2):
            edge = helmet.bm.edges.get((upper[column], lower[column])) if upper[column] is not lower[column] else None
            if edge:
                edge.seam = True
    helmet.piece += 1

    # A piping round the edge: over the outside, under, and a little way in again.
    hull = sum((v.co for v in rings[-1]), Vector()) / count
    rows = [[], [], [], []]
    for i, v in enumerate(rings[-1]):
        out = Vector((v.co.x - hull.x, v.co.y - hull.y, 0)).normalized()
        along = (rings[-1][(i + 1) % count].co - rings[-1][i - 1].co).normalized()
        down = along.cross(out).normalized()
        if down.dot(v.co - rings[-2][i].co) < 0:
            down = -down
        for row, (o, d) in zip(rows, ((0.0045, -0.007), (0.0065, 0.003), (-0.003, 0.0075), (-0.010, -0.002))):
            row.append(helmet.vert(v.co + out * o + down * d, head))
    for below, above in zip(rows, rows[1:]):
        for i in range(count):
            j = (i + 1) % count
            quad = [below[i], below[j], above[j], above[i]]
            core = (rings[-1][i].co + rings[-1][j].co) / 2 - (rows[1][i].co - rings[-1][i].co).normalized() * 0.003
            helmet.face(quad, CORD, sum((v.co for v in quad), Vector()) / 4 - core)
        helmet.bm.edges.get((below[count // 2], above[count // 2])).seam = True
    helmet.piece += 1

    # The laces meet in front of the throat, clear of the chin.
    flap = next(i for i, (a, _) in enumerate(EDGE) if a == 66)
    chin_y = min(v.co.y for v in body.bm.verts if abs(v.co.x) < 0.02 and crown - 0.245 < v.co.z < crown - 0.20)
    knot = Vector((0, chin_y * 0.55 + body.bones["head"].y * 0.45 - 0.012, crown - 0.268))
    for side in (1, -1):
        start = rings[-1][flap if side > 0 else count - flap].co.copy()
        bend = start.lerp(knot, 0.5) + Vector((side * 0.012, 0, -0.010))
        helmet.cord([start, bend, knot], 0.0032, head, tips=False)
        for path in (((0, 0, 0), (0.022, -0.006, -0.004), (0.030, -0.005, -0.022), (0.014, -0.004, -0.014)),
                     ((0.002, -0.002, 0), (0.007, -0.006, -0.022), (0.010, -0.004, -0.046))):
            helmet.cord([knot + Vector((x * side, y, z)) for x, y, z in path], 0.0029, head)
    helmet.cord([knot + Vector((0, -0.001, 0.008)), knot + Vector((0, -0.005, 0)), knot + Vector((0, -0.002, -0.008))], 0.0065, head)
    return helmet.bm, helmet.lights


# ---------------------------------------------------------------- paint

COLOURS = {  # sRGB
    "quilt": (64, 80, 124), "quilt_dark": (40, 50, 92), "quilt_light": (92, 112, 164), "quilt_line": (26, 30, 62),
    "linen": (176, 150, 112), "linen_dark": (124, 98, 72), "linen_light": (206, 184, 146), "linen_line": (92, 70, 52),
    "wood": (190, 124, 62), "wood_deep": (112, 66, 42), "wood_light": (226, 168, 98), "wood_line": (70, 40, 26),
    "belt": (84, 56, 44), "belt_dark": (48, 32, 28), "belt_light": (130, 92, 70),
    "iron": (150, 150, 152), "iron_dark": (78, 78, 84), "iron_light": (214, 214, 214),
    "leather": (146, 82, 52), "leather_dark": (92, 48, 34), "leather_light": (188, 122, 82), "leather_line": (62, 32, 24),
    "worn": (212, 180, 136), "sole": (78, 66, 60), "sole_light": (118, 104, 94), "sole_dark": (44, 36, 34),
    "cord": (180, 112, 66), "cord_light": (224, 176, 122), "cord_dark": (110, 62, 38),
}
COLOURS = {name: numpy.array(rgb, dtype=numpy.float32) / 255 for name, rgb in COLOURS.items()}


def edge_marks(canvas, parts, degrees=30):
    """Two masks along the sharp edges of these parts: where the edge itself is, and a wider one beside it."""
    mesh = canvas.mesh
    part = mesh.attributes["part"].data
    faces_at = {}
    for p in mesh.polygons:
        for l in p.loop_indices:
            faces_at.setdefault(mesh.loops[l].edge_index, []).append(p)
    edges = {e for e, faces in faces_at.items() if part[faces[0].index].value in parts
             and (len(faces) == 1 or faces[0].normal.angle(faces[1].normal, 0) > math.radians(degrees))}
    on = numpy.isin(canvas.part, parts)
    return canvas.line_mask(edges, 0.0026, 0.7) * on, canvas.line_mask(edges, 0.007, 0.9) * on


def grain(canvas, pieces, seed):
    """Long streaks down the board, different on every board."""
    stretched = numpy.zeros_like(canvas.at)
    for piece in pieces:
        here = canvas.zone == piece
        facing = canvas.normal[here].mean(0)
        across = numpy.array([facing[1], -facing[0], 0]) / max(math.hypot(facing[0], facing[1]), 1e-6)
        at = canvas.at[here]
        stretched[here] = numpy.stack([at @ across + piece * 0.37, at[:, 2] * 0.03 + piece * 0.21, at[:, 1] * 0.03], -1)
    fine = blobs(stretched, 0.006, seed)
    broad = blobs(stretched, 0.018, seed + 1)
    return fine, broad


def paint_wood(canvas, lights):
    wood = (canvas.part == WOOD).astype(numpy.float32)
    if not wood.any():
        return
    light = numpy.zeros_like(wood)
    for piece, value in lights.items():
        light[canvas.zone == piece] = value
    canvas.lay("wood", wood)
    canvas.lay("wood_deep", wood * (1 - light))
    fine, broad = grain(canvas, lights, 21)
    canvas.lay("wood_line", wood * smooth(0.60, 0.85, fine) * 0.42)
    canvas.lay("wood_light", wood * smooth(0.55, 0.9, broad) * (0.16 + 0.22 * light))
    sharp, _ = edge_marks(canvas, [WOOD])
    worn = smooth(0.25, 0.7, blobs(canvas.at, 0.05, 31))
    canvas.lay("wood_light", sharp * worn * (0.45 + 0.35 * light))


def paint_quilt(canvas, body):
    at = canvas.at
    quilt = (canvas.part == QUILT).astype(numpy.float32)
    if not quilt.any():
        return
    cloth = quilt * (canvas.zone == CLOTH)
    canvas.lay("quilt", quilt)
    canvas.lay("quilt_light", cloth * 0.25 * smooth(0.5, 0.9, blobs(at, 0.25, 11)))
    spine = body.bones["spine"]
    shoulder, elbow = body.bones["upperarm.l"], body.bones["lowerarm.l"]
    # On the trunk the quilting runs round the body, on a sleeve round the arm.
    x = numpy.abs(at[..., 0])
    round_trunk = numpy.arctan2(at[..., 0], spine.y - at[..., 1]) * 0.15
    limb = (elbow - shoulder).normalized()
    off = numpy.stack([x - shoulder.x, at[..., 1] - shoulder.y, at[..., 2] - shoulder.z], -1)
    down = off @ numpy.array(limb[:], numpy.float32)
    side = Vector((0, 1, 0)).cross(limb)
    round_arm = numpy.arctan2(off @ numpy.array(side[:], numpy.float32), off[..., 1]) * 0.07
    sleeve = smooth(shoulder.x - 0.012, shoulder.x + 0.004, x - 0.12 * (at[..., 2] - shoulder.z)) * (at[..., 2] > shoulder.z - 0.30)
    sleeve = sleeve * (x > shoulder.x - 0.02) * (down > -0.02)
    u, v = numpy.where(sleeve > 0.5, round_arm, round_trunk), numpy.where(sleeve > 0.5, down, at[..., 2])
    wobble = (blobs(at, 0.11, 13) - 0.5) * 0.030
    wide, tall = 0.046, 0.062
    lines = [numpy.abs(numpy.mod((u + wobble) / wide + s * (v + wobble) / tall, 1.0) - 0.5) for s in (1, -1)]
    near = numpy.minimum(lines[0], lines[1])
    canvas.lay("quilt_dark", cloth * smooth(0.14, 0.02, near) * 0.42)
    canvas.lay("quilt_light", cloth * smooth(0.18, 0.42, near) * 0.22)
    canvas.lay("quilt_line", cloth * smooth(0.040, 0.012, near) * (0.25 + 0.5 * smooth(0.3, 0.7, blobs(at, 0.05, 14))))
    # The placket down the front, the armhole, and the slits at the hem.
    front = cloth * (canvas.normal[..., 1] < 0) * (1 - sleeve)
    canvas.lay("quilt_line", front * smooth(0.0035, 0.0015, x) * 0.9)
    canvas.lay("quilt_light", front * smooth(0.0035, 0.0015, numpy.abs(at[..., 0] - 0.007)) * 0.5)
    hem = body.height(HEM)
    slit = cloth * (at[..., 2] < hem + 0.075) * (x > 0.06)
    canvas.lay("quilt_line", slit * smooth(0.0055, 0.0025, numpy.abs(at[..., 1] - spine.y)) * 0.95)
    armhole = numpy.abs(x - 0.12 * (at[..., 2] - shoulder.z) - shoulder.x + 0.004)
    canvas.lay("quilt_line", cloth * (at[..., 2] > shoulder.z - 0.12) * smooth(0.0035, 0.0012, armhole) * 0.6)
    canvas.lay("quilt_light", quilt * (canvas.zone == CUFF) * 0.18)
    canvas.lay("quilt_dark", quilt * (canvas.zone == RIM) * 0.8)


def paint_trousers(canvas, body):
    at = canvas.at
    on = (canvas.part == TROUSERS).astype(numpy.float32)
    if not on.any():
        return
    cloth = on * (canvas.zone == CLOTH)
    canvas.lay("linen", on)
    canvas.lay("linen_light", cloth * 0.45 * smooth(0.45, 0.9, blobs(at, 0.28, 41)))
    canvas.lay("linen_dark", cloth * 0.28 * smooth(0.5, 0.9, blobs(at, 0.20, 42)))
    hip, knee, foot = (body.bones[f"{b}.l"] for b in ("upperleg", "lowerleg", "foot"))
    along = [foot.z, knee.z, hip.z, 1.2]
    middle_x = numpy.interp(at[..., 2], along, [foot.x, knee.x, hip.x, hip.x])
    middle_y = numpy.interp(at[..., 2], along, [foot.y, knee.y, hip.y, hip.y])
    outward = numpy.abs(at[..., 0]) - middle_x
    seam = smooth(0.003, 0.0012, numpy.abs(at[..., 1] - middle_y))
    canvas.lay("linen_line", cloth * (numpy.abs(outward) > 0.03) * seam * 0.55)
    canvas.lay("linen_line", cloth * (at[..., 2] > hip.z - 0.08) * smooth(0.003, 0.0012, numpy.abs(at[..., 0])) * 0.6)
    shade = trouser_folds(canvas, body)
    canvas.lay("linen_dark", on * numpy.clip(-shade, 0, 1))
    canvas.lay("linen_light", on * numpy.clip(shade, 0, 1) * 1.1)


def trouser_folds(canvas, body):
    shade = numpy.zeros(canvas.part.shape, numpy.float32)
    mesh = canvas.mesh
    part = mesh.attributes["part"].data
    surface = BVHTree.FromPolygons([v.co[:] for v in mesh.vertices],
                                   [p.vertices[:] for p in mesh.polygons if part[p.index].value == TROUSERS])
    rng = numpy.random.default_rng(6)
    hip, knee = body.bones["upperleg.l"], body.bones["lowerleg.l"]
    top = body.height(BOOT_TOP)
    shin = knee.lerp(body.bones["foot.l"], (knee.z - top) / (knee.z - body.bones["foot.l"].z))
    f, b, r = -0.2, 0.25, 0.08
    for points, wide, strength in (
            (((0.015, f, hip.z - 0.06), (hip.x * 0.7, f, hip.z - 0.035), (hip.x * 1.5, f, hip.z + 0.0)), 0.008, 0.45),
            (((0.02, f, hip.z - 0.09), (hip.x * 0.8, f, hip.z - 0.10), (hip.x * 1.4, f, hip.z - 0.14)), 0.008, 0.40),
            (((0.02, b, hip.z - 0.14), (hip.x, b, hip.z - 0.17), (hip.x * 1.6, b / 2, hip.z - 0.14)), 0.009, 0.40),
            (((knee.x + r, 0, knee.z + 0.10), (knee.x + 0.03, f, knee.z + 0.06), (knee.x - 0.04, f, knee.z + 0.07)), 0.007, 0.42),
            (((knee.x - r, 0, knee.z + 0.0), (knee.x - 0.02, f, knee.z - 0.03), (knee.x + 0.05, f, knee.z - 0.01)), 0.007, 0.48),
            (((knee.x + r, 0.03, knee.z + 0.03), (knee.x, b, knee.z + 0.015), (knee.x - r, 0.03, knee.z + 0.035)), 0.008, 0.55),
            (((knee.x + r, 0.03, knee.z - 0.025), (knee.x, b, knee.z - 0.035), (knee.x - r, 0.03, knee.z - 0.015)), 0.008, 0.45),
            # It bags over the top of the boot.
            (((shin.x + r, 0.03, top + 0.085), (shin.x, f, top + 0.045), (shin.x - r, 0.02, top + 0.065)), 0.008, 0.60),
            (((shin.x - r, 0.03, top + 0.125), (shin.x - 0.01, f, top + 0.10), (shin.x + 0.05, f / 2, top + 0.12)), 0.008, 0.45),
            (((shin.x + r, 0.05, top + 0.05), (shin.x, b, top + 0.075), (shin.x - r, 0.05, top + 0.04)), 0.008, 0.55),
            (((shin.x, f, top + 0.005), (shin.x + 0.02, f, top + 0.035), (shin.x + 0.05, f / 2, top + 0.05)), 0.006, 0.45)):
        for side in (1, -1):
            jitter = rng.uniform(-0.007, 0.007, 3)
            placed = [surface.find_nearest(Vector(((p[0] + jitter[0]) * side, p[1] + jitter[1], p[2] + jitter[2])))[0][:]
                      for p in subdivide(points)]
            fold(canvas, shade, placed, wide * rng.uniform(0.85, 1.15), strength * rng.uniform(0.85, 1.15), TROUSERS)
    return shade


def paint_straps(canvas):
    at = canvas.at
    belt = (canvas.part == BELT).astype(numpy.float32)
    canvas.lay("belt", belt)
    canvas.lay("belt_light", belt * 0.35 * smooth(0.5, 0.9, blobs(at, 0.05, 51)))
    canvas.lay("belt_dark", belt * 0.35 * smooth(0.5, 0.9, blobs(at, 0.035, 52)))
    sharp, wide = edge_marks(canvas, [BELT])
    canvas.lay("belt_dark", wide * belt * 0.55)
    canvas.lay("belt_light", sharp * belt * 0.75 * smooth(0.2, 0.6, blobs(at, 0.04, 53)))
    iron = (canvas.part == IRON).astype(numpy.float32)
    canvas.lay("iron", iron)
    canvas.lay("iron_dark", iron * 0.5 * smooth(0.45, 0.9, blobs(at, 0.014, 54)))
    sharp, _ = edge_marks(canvas, [IRON])
    canvas.lay("iron_light", sharp * 0.85)


def belt_holes(canvas, body):
    belt = (canvas.part == BELT).astype(numpy.float32) * (canvas.normal[..., 1] < 0)
    for height in BELTS:
        z = canvas.at[..., 2] - body.height(height)
        for x in (0.062, 0.082, 0.102):
            hole = numpy.hypot(canvas.at[..., 0] - x, z)
            canvas.lay("belt_dark", belt * smooth(0.0052, 0.0036, hole))
            canvas.lay("belt_light", belt * smooth(0.0014, 0.0004, numpy.abs(hole - 0.0058)) * (z < 0) * 0.6)


def paint_leather(canvas):
    at = canvas.at
    hide = (canvas.part == LEATHER).astype(numpy.float32)
    canvas.lay("leather", hide)
    canvas.lay("leather_dark", hide * 0.40 * smooth(0.45, 0.9, blobs(at, 0.06, 61)))
    canvas.lay("leather_light", hide * 0.38 * smooth(0.5, 0.9, blobs(at, 0.045, 62)))
    canvas.lay("leather_light", hide * 0.16 * smooth(0.55, 0.8, blobs(at * numpy.array([1, 1, 2.2], numpy.float32), 0.018, 63)))
    cord = (canvas.part == CORD).astype(numpy.float32)
    canvas.lay("cord", cord)
    canvas.lay("cord_dark", cord * 0.5 * smooth(0.5, 0.9, blobs(at, 0.012, 64)))
    canvas.lay("cord_light", cord * 0.5 * smooth(0.5, 0.85, blobs(at, 0.016, 65)))
    sole = (canvas.part == SOLE).astype(numpy.float32)
    canvas.lay("sole", sole)
    canvas.lay("sole_dark", sole * 0.4 * smooth(0.5, 0.9, blobs(at, 0.03, 66)))
    sharp, _ = edge_marks(canvas, [SOLE], 50)
    canvas.lay("sole_light", sharp * 0.8)


def paint_boots(canvas, body):
    at, hide = canvas.at, (canvas.part == LEATHER).astype(numpy.float32)
    x = numpy.abs(at[..., 0])
    ankle, toes = body.bones["foot.l"], body.bones["toes.l"]
    ahead = Vector((toes.x - ankle.x, toes.y - ankle.y, 0)).normalized()
    low = [v.co for v in body.bm.verts if v.co.z < 0.06 and v.co.x > 0]
    heel, tip = min(p.dot(ahead) for p in low), max(p.dot(ahead) for p in low)
    along = (x * ahead.x + at[..., 1] * ahead.y - heel) / (tip - heel)
    z = at[..., 2]
    strap = hide * (canvas.zone != FIRST_PIECE + 2) * (z > body.height(STRAP[0])) * (z < body.height(STRAP[1]))
    ragged = (blobs(at, 0.022, 71) - 0.5) * 0.09
    cap = hide * smooth(0.70, 0.745, along + ragged) * (z < body.height(0.12))
    canvas.lay("worn", cap * (0.74 + 0.14 * smooth(0.2, 0.8, blobs(at, 0.045, 73))))
    canvas.lay("leather_dark", hide * smooth(0.035, 0.0, numpy.abs(along + ragged - 0.70)) * (z < body.height(0.12)) * 0.30)
    canvas.lay("leather_light", cap * 0.15 * smooth(0.5, 0.9, blobs(at, 0.03, 72)))
    canvas.lay("leather_dark", hide * smooth(0.016, 0.0, z - 0.034) * 0.55)
    # Creases: stacked over the ankle, and bent across the instep.
    for height, strength, tilt in ((0.118, 0.5, 0.10), (0.142, 0.6, 0.16), (0.166, 0.5, 0.05), (0.192, 0.45, -0.08)):
        line = z - body.height(height) - tilt * (along - 0.35) * 0.25 - (blobs(at, 0.07, int(height * 1000)) - 0.5) * 0.018
        reach = smooth(0.15, 0.5, blobs(at, 0.11, int(height * 999) + 5))
        here = hide * (along < 0.72) * (z < body.height(0.215)) * reach
        canvas.lay("leather_dark", here * numpy.exp(-(line / 0.0042) ** 2) * strength)
        canvas.lay("leather_light", here * numpy.exp(-((line - 0.007) / 0.004) ** 2) * strength * 0.8)
    counter = along - 0.17 - 0.06 * numpy.sin(z * 20)
    canvas.lay("leather_line", hide * (z < body.height(0.13)) * smooth(0.008, 0.003, numpy.abs(counter)) * 0.55)
    canvas.lay("belt", strap)
    canvas.lay("belt_dark", strap * 0.35 * smooth(0.5, 0.9, blobs(at, 0.035, 52)))
    canvas.lay("leather_line", strap * smooth(0.0035, 0.001, z - body.height(STRAP[0])))
    rim = hide * (canvas.zone != RIM) * smooth(body.height(BOOT_TOP) - 0.006, body.height(BOOT_TOP) - 0.002, z)
    canvas.lay("leather_light", rim * 0.7)
    fold = body.height(CUFF_FROM) - 0.004
    canvas.lay("leather_light", hide * (z > fold - 0.001) * smooth(fold + 0.005, fold + 0.001, z) * 0.6)
    canvas.lay("leather_line", hide * (canvas.zone == RIM) * 0.75)


def paint_helmet(canvas, body):
    at, hide = canvas.at, (canvas.part == LEATHER).astype(numpy.float32)
    x, z = at[..., 0], at[..., 2] - body.crown
    middle = body.bones["head"].y
    lacing(canvas, hide, x, numpy.arctan2(z + 0.115, at[..., 1] - middle) * 0.115)
    behind = at[..., 1] - middle
    level = z + 0.128 + 0.16 * numpy.maximum(0, 0.05 - behind) * 0.35
    lacing(canvas, hide * smooth(-0.045, -0.035, behind), level, numpy.arctan2(x, behind) * 0.10)
    edge = hide * smooth(0.014, 0.0, numpy.abs(edge_distance(canvas)))
    canvas.lay("leather_dark", edge * 0.5)


def edge_distance(canvas):
    """Metres to the piping, by the nearest corner of it."""
    mesh = canvas.mesh
    part = mesh.attributes["part"].data
    spots = [p.center[:] for p in mesh.polygons if part[p.index].value == CORD]
    rows, columns = numpy.nonzero(canvas.part == LEATHER)
    at = canvas.at[rows, columns]
    spots = numpy.array(spots, numpy.float32)
    nearest = numpy.full(len(at), 1.0, numpy.float32)
    for spot in spots:
        numpy.minimum(nearest, numpy.linalg.norm(at - spot, axis=1), out=nearest)
    far = numpy.ones(canvas.part.shape, numpy.float32)
    far[rows, columns] = nearest
    return far


def lacing(canvas, where, off, along):
    """A strip of hide with a thong wound round it in short stitches."""
    canvas.lay("leather_line", where * smooth(0.0115, 0.0085, numpy.abs(off)) * 0.75)
    canvas.lay("cord", where * smooth(0.0052, 0.0040, numpy.abs(off)))
    beat = numpy.mod(along, 0.023) / 0.023
    stitch = smooth(0.0, 0.05, beat) * smooth(0.66, 0.61, beat)
    canvas.lay("cord_light", where * stitch * smooth(0.0088, 0.0078, numpy.abs(off)))
    gap = smooth(0.64, 0.70, beat) * smooth(1.0, 0.94, beat)
    canvas.lay("leather_line", where * gap * smooth(0.0085, 0.0065, numpy.abs(off)) * 0.45)


DARK = {QUILT: "quilt_dark", TROUSERS: "linen_dark", WOOD: "wood_line", BELT: "belt_dark", IRON: "iron_dark",
        LEATHER: "leather_line", SOLE: "sole_dark", CORD: "cord_dark"}


def paint(piece, model, body, lights, texture):
    canvas = Canvas(model, texture * SUPERSAMPLING, COLOURS)
    paint_leather(canvas)
    paint_straps(canvas)
    if piece == "shirt":
        paint_quilt(canvas, body)
        paint_trousers(canvas, body)
        paint_wood(canvas, lights)
        belt_holes(canvas, body)
    elif piece == "boots":
        paint_boots(canvas, body)
    else:
        paint_helmet(canvas, body)
    occlusion = bake_occlusion(model, texture).repeat(SUPERSAMPLING, 0).repeat(SUPERSAMPLING, 1)
    hollow = numpy.clip(1 - occlusion, 0, 1) ** 1.2
    for part, dark in DARK.items():
        canvas.lay(dark, (canvas.part == part) * hollow * 0.8)
    return shrink(bleed(canvas.colour, canvas.covered, COLOURS["leather_dark"]))


PIECES = {"shirt": ("NoviceArmor", "novice_armor", build_shirt, 1024, ("chest", "legs")),
          "boots": ("NoviceBoots", "novice_boots", build_boots, 512, ("boots",)),
          "helmet": ("NoviceHelmet", "novice_helmet", build_helmet, 512, ("helmet",))}


def main():
    asked = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    for body_name in [b for b in NECK if b in asked] or NECK:
        for piece in [p for p in PIECES if p in asked] or PIECES:
            folder, name, build, texture, kinds = PIECES[piece]
            out = MASTER / "Gear" / folder
            out.mkdir(parents=True, exist_ok=True)
            body = Body(body_name)
            bm, lights = build(body)
            mark_seams(bm)
            part = bm.faces.layers.int["part"]
            bm.normal_update()
            for e in bm.edges:
                e.smooth = not (e.link_faces and e.link_faces[0][part] in HARD and e.calc_face_angle(0) > math.radians(30))
            model = rigged(bm, body, name)
            unwrap(model)
            for p in model.data.polygons:
                p.use_smooth = True
            save_picture(paint(piece, model, body, lights, texture), out / f"{name}_{body_name}_albedo.png")
            if piece == "boots":
                add_mirrored(model, body)
                add_slim_shaft(model, body)
            export(model, body, out / f"{name}_{body_name}.glb", name)
            report(f"{name}_{body_name}", model, *kinds)


if __name__ == "__main__":
    main()
