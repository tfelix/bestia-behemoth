"""What the generators of worn cloth share: cutting it from a body, letting it hang, unwrapping and painting it.

Runs inside Blender. A piece cut from a body brings the body's bone weights, so it bends with it. See build_novice_dress.py
for a whole garment.
"""
import math
from pathlib import Path

import bmesh
import bpy
import numpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

REPO_ROOT = Path(__file__).resolve().parents[2]
MASTER = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "Master"

SUPERSAMPLING = 2
CLOTH, CUFF, COLLAR, RIM = range(4)  # the zones of a garment
ARM = ("upperarm", "lowerarm", "wrist", "hand", "fingers", "fingertips", "thumb")
LEG = ("upperleg", "lowerleg", "foot", "toes")
# The most triangles of a piece, from content/docs/client/world/render-budget.md in bestia-docs.
BUDGET = {"chest": 1200, "legs": 700, "boots": 300, "gloves": 250, "helmet": 500, "shoulders": 300, "one-hand": 300,
          "two-hand": 500, "shield": 300, "cape": 300}
MOST_PUSHED = 0.015  # in one round, so that two parts close to each other cannot blow each other up


def report(name, model, *kinds):
    """Says how big a finished piece is. One that dresses several regions, like a shirt with trousers, may spend all of theirs."""
    triangles = sum(len(p.vertices) - 2 for p in model.data.polygons)
    most = sum(BUDGET[kind] for kind in kinds)
    print(f"wrote {name}: {triangles} triangles, {'within' if 0 < triangles <= most else 'NOT WITHIN'} the budget of {most}")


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


def cut(bm, faces, at, away):
    """Cuts `faces` straight through at a point and drops what lies on the side `away` points to."""
    geom = set(faces) | {e for f in faces for e in f.edges} | {v for f in faces for v in f.verts}
    bmesh.ops.bisect_plane(bm, geom=list(geom), dist=1e-5, plane_co=at, plane_no=away, clear_outer=True)
    for v in [v for v in bm.verts if not v.link_faces]:
        bm.verts.remove(v)


def trouser_cloth(body, waist, ankle):
    bm = body.bm.copy()
    arms = [f for side in "lr" for f in body.limb_faces(bm, side, ARM)]
    bmesh.ops.delete(bm, geom=arms, context="FACES")
    cut(bm, bm.faces[:], Vector((0, 0, waist)), Vector((0, 0, 1)))
    cut(bm, bm.faces[:], Vector((0, 0, ankle)), Vector((0, 0, -1)))
    return bm


def tidy(bm):
    """A cut leaves slivers beside the edges it passed close by."""
    bmesh.ops.dissolve_degenerate(bm, dist=2e-3, edges=bm.edges)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=4e-3)
    bm.normal_update()


def thin_out(bm, triangles):
    """Merges corners, the least noticeable first and the same on both sides, until so many triangles are left."""
    now = sum(len(f.verts) - 2 for f in bm.faces)
    mesh = bpy.data.meshes.new("step")
    bm.to_mesh(mesh)
    step = bpy.data.objects.new("step", mesh)
    bpy.context.scene.collection.objects.link(step)
    thinner = step.modifiers.new("thinner", "DECIMATE")
    thinner.ratio = min(1.0, triangles / now)
    thinner.use_symmetry = True
    thin = step.evaluated_get(bpy.context.evaluated_depsgraph_get()).to_mesh()
    bm.clear()
    bm.from_mesh(thin)
    bpy.data.objects.remove(step)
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


def rigged(bm, body, name):
    """The finished cloth as an object on the body's own bones."""
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    model = bpy.data.objects.new(name, mesh)
    bpy.context.scene.collection.objects.link(model)
    for group in body.object.vertex_groups:
        model.vertex_groups.new(name=group.name)
    model.parent = body.rig
    model.modifiers.new("Rig", "ARMATURE").object = body.rig
    return model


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

    def __init__(self, model, size, colours):
        self.size, self.colours = size, colours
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
        self.colour += (self.colours[colour] - self.colour) * amount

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


def dashes(along, length=0.008):
    return (numpy.mod(along, length) < length * 0.68).astype(numpy.float32)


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


def bleed(colour, covered, background, rounds=16):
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
    colour[covered == 0] = background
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


def export(model, body, path, name):
    """Only the material's name reaches Godot, which maps it to a material of its own."""
    material = bpy.data.materials.new(name)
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
