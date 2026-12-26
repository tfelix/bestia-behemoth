"""Shared parts of the prop generators: shapes, UV layout, painted texture and export.

A prop script builds its shape from a `Prop` and calls `finish`. See build_street_torch.py for a whole one and
.claude/skills/world-props/SKILL.md for the way from a concept image into the game.

The look is painted by a shader and baked into one albedo: light brush strokes on the outer edges, dark corners,
blotchy stone and wood grain. No light source is baked in.
"""
import heapq
import math
import random
from pathlib import Path

import bmesh
import bpy
import numpy
from mathutils import Euler, Matrix, Vector, noise
from mathutils.bvhtree import BVHTree

REPO_ROOT = Path(__file__).resolve().parents[2]
FIXTURES = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "World" / "Fixtures"

STONE, WOOD, BRONZE, COAL, HOLLOW = range(5)
COLOURS = {  # sRGB: the flat of a part, and the strokes on its edges
    STONE: ((154, 127, 104), (207, 178, 146)),
    WOOD: ((114, 65, 41), (172, 108, 67)),
    BRONZE: ((134, 90, 50), (204, 149, 88)),
    COAL: ((52, 50, 50), (96, 94, 93)),
    HOLLOW: ((27, 21, 20), (27, 21, 20)),  # a hole nobody looks into: one flat patch, no paint
}
PAINT_LAYERS = ("flat", "worn", "masks")  # masks: stone, wood, chamfer

GAP_METRES = 0.012      # between two pieces in the texture
SUPERSAMPLING = 2       # a bake has no edge smoothing of its own, so it is baked larger and scaled down


def linear(srgb):
    return tuple((c / 255 / 12.92) if c / 255 <= 0.04045 else ((c / 255 + 0.055) / 1.055) ** 2.4 for c in srgb)


class Prop:
    """Collects the faces of one prop. Z is up, the front looks to -Y, one unit is a metre.

    Round parts have `sides` sides, side 0 at the front. Build only the first `1 / symmetry` of them (`own_sides`):
    `finish` turns the copies round the axis, and they share the texture, so every texel is spent on something new.
    """

    def __init__(self, name, sides=8, symmetry=2, seed=7):
        self.name, self.sides, self.symmetry = name, sides, symmetry
        self.random = random.Random(seed)
        self.bm = bmesh.new()
        layers = self.bm.faces.layers
        self.kind, self.chart, self.copy = (layers.int.new(n) for n in ("kind", "chart", "copy"))
        self.chamfer = layers.int.new("chamfer")  # a cut edge, which catches more of the light strokes
        self.whole = layers.int.new("whole")      # built all round already, so it is not repeated
        self.tint = layers.float.new("tint")
        self.uv = self.bm.loops.layers.uv.new("UVMap")  # metres within the chart until `lay_out`
        self.charts = 0
        self.nets = {}  # chart -> (front, cut_ends) of the blocks to unfold once the hidden faces are gone

    @property
    def own_sides(self):
        return range(self.sides // self.symmetry)

    def on_side(self, side, apothem, along, z):
        """A point on one of the sides: `apothem` out from the axis and `along` its edge."""
        angle = -math.pi / 2 + side * 2 * math.pi / self.sides
        out = Vector((math.cos(angle), math.sin(angle), 0))
        return out * apothem + Vector((-out.y, out.x, 0)) * along + Vector((0, 0, z))

    def out(self, side):
        return self.on_side(side, 1, 0, 0)

    def half_side(self, apothem):
        return apothem * math.tan(math.pi / self.sides)

    def new_chart(self):
        """A piece of the texture of its own. Faces that share one must not overlap in it."""
        self.charts += 1
        return self.charts

    def face(self, coords, uvs, kind, outward, chart, tint=1.0):
        """Outward is a direction the face must look towards, so corners can come in any winding."""
        verts = [self.bm.verts.new(c) for c in coords]
        face = self.bm.faces.new(verts)
        face.normal_update()
        if face.normal.dot(outward) < 0:
            face.normal_flip()
        face[self.kind], face[self.chart], face[self.tint] = kind, chart, tint
        for loop in face.loops:
            loop[self.uv].uv = uvs[verts.index(loop.vert)]
        return face

    def hollow(self, coords, outward):
        return self.face(coords, [(0, 0)] * len(coords), HOLLOW, outward, chart=0)

    def lathe(self, profile, kind, chamfer, wobble=0.0, tint=1.0):
        """A many-sided shaft through (apothem, z) rows, bottom to top, its corners cut to a thin face."""
        chart = self.new_chart()
        width = 2 * self.half_side(sum(r for r, _ in profile) / len(profile))
        lengths = [0.0]
        for (r0, z0), (r1, z1) in zip(profile, profile[1:]):
            lengths.append(lengths[-1] + math.hypot(r1 - r0, z1 - z0))

        def corner(index, i):
            apothem, z = profile[index]
            side, end = i // 2, -1 if i % 2 == 0 else 1
            own = side % len(self.own_sides)  # the first corner of the copy must meet the last one here
            swing = wobble * noise.noise(Vector((own * 3.1 + end * 0.2, z * 4.7, 2.0))) * 2
            cut = chamfer * max(0.3, 1 + swing)  # below zero the corner face would turn inside out: a hole
            return (self.on_side(side, apothem, end * (self.half_side(apothem) - cut), z),
                    (side * width + width / 2 + end * (width / 2 - cut), lengths[index]))

        for index in range(len(profile) - 1):
            (r0, z0), (r1, z1) = profile[index], profile[index + 1]
            for i in range(2 * len(self.own_sides)):
                corners = [corner(index, i), corner(index, i + 1), corner(index + 1, i + 1), corner(index + 1, i)]
                middle = corners[0][0] + corners[1][0]
                outward = Vector((middle.x, middle.y, 0)).normalized() * (z1 - z0) + Vector((0, 0, r0 - r1))
                self.face([c for c, _ in corners], [uv for _, uv in corners], kind, outward, chart, tint)

    def block(self, corners, kind, bevel, front, chips=0, cut_ends=False, tint_range=0.07):
        """A chamfered stone from its 8 corners: the bottom ring, then the top ring above it.

        It is unfolded like a paper model around the face that looks to `front`. `cut_ends` leaves the two ends out of
        that, for stones in a row whose ends are only seen through a chip.
        """
        part = bmesh.new()
        v = [part.verts.new(c) for c in corners]
        for ring in ((3, 2, 1, 0), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)):
            part.faces.new([v[i] for i in ring])
        bmesh.ops.recalc_face_normals(part, faces=part.faces)
        bmesh.ops.bevel(part, geom=part.edges[:], offset=bevel, segments=1, affect="EDGES", profile=0.5)

        centre = sum(corners, Vector()) / 8
        exposed = [i for i, c in enumerate(corners) if (c - centre).dot(front) > 0]
        for i in self.random.sample(exposed, chips):
            level = i // 4 * 4
            neighbours = [level + (i + 1) % 4, level + (i + 3) % 4, (i + 4) % 8]
            self._chip(part, corners[i], [corners[n] for n in neighbours], bevel)

        part.normal_update()
        chart, tint = self.new_chart(), 1 + self.random.uniform(-tint_range, tint_range)
        self.nets[chart] = (front, cut_ends)
        for source in part.faces:
            coords = [v.co for v in source.verts]
            face = self.face(coords, [(0, 0)] * len(coords), kind, source.normal, chart, tint)
            width = source.calc_area() / max(e.calc_length() for e in source.edges)
            face[self.chamfer] = int(width < 2 * bevel)
        part.free()

    def _chip(self, part, corner, neighbours, bevel):
        """Cuts one corner off, about as deep along each of its three edges."""
        towards = sum(((corner - n).normalized() for n in neighbours), Vector()).normalized()
        wobble = Vector([self.random.uniform(-0.35, 0.35) for _ in range(3)])
        normal = (towards + wobble).normalized()
        cut = bmesh.ops.bisect_plane(part, geom=part.verts[:] + part.edges[:] + part.faces[:], clear_outer=True,
                                     plane_co=corner - towards * bevel * self.random.uniform(1.7, 2.5), plane_no=normal)
        rim = [e for e in cut["geom_cut"] if isinstance(e, bmesh.types.BMEdge)]
        for face in bmesh.ops.contextual_create(part, geom=rim)["faces"]:
            face.normal_update()
            if face.normal.dot(normal) < 0:
                face.normal_flip()

    def ring_of_blocks(self, inner, outer_low, outer_high, z_low, z_high, bevel, chips=(), kind=STONE):
        """Stones with mitred ends, one per side. The chamfers of two neighbours make the groove between."""
        for side in self.own_sides:
            def ring(outer, z):
                a, b = self.half_side(outer), self.half_side(inner)
                return [self.on_side(side, outer, -a, z), self.on_side(side, outer, a, z),
                        self.on_side(side, inner, b, z), self.on_side(side, inner, -b, z)]
            self.block(ring(outer_low, z_low) + ring(outer_high, z_high), kind, bevel, self.out(side),
                       chips.count(side), cut_ends=True)

    def lumps(self, spots, kind, size, shapes=4):
        """Rough lumps at the given places: a few shapes, turned about, that share the texture between them."""
        models = []
        for _ in range(shapes):
            part = bmesh.new()
            bmesh.ops.create_icosphere(part, subdivisions=1, radius=size)
            for vert in part.verts:
                vert.co *= self.random.uniform(0.80, 1.18)
                vert.co.z *= 0.85
            part.normal_update()
            models.append((part, self.new_chart(), self.random.uniform(0.88, 1.12)))

        for index, spot in enumerate(spots):
            part, chart, tint = models[index % shapes]
            turn = Matrix.Rotation(self.random.uniform(0, 2 * math.pi), 3, "Z")
            for source in part.faces:
                if source.normal.z < -0.3:
                    continue  # buried
                coords = [turn @ v.co + spot for v in source.verts]
                uvs = [_from_above(v.co, size) for v in source.verts]
                face = self.face(coords, uvs, kind, turn @ source.normal, chart, tint)
                face[self.copy], face[self.whole] = int(index >= shapes), 1
        for part, _, _ in models:
            part.free()

    def repeat(self, bm):
        """Turns copies of the faces in `bm` round the axis. They use the texture of the original."""
        whole, copy = (bm.faces.layers.int[n] for n in ("whole", "copy"))
        originals = [f for f in bm.faces if not f[whole]]
        for step in range(1, self.symmetry):
            turned = bmesh.ops.duplicate(bm, geom=originals)["geom"]
            faces = [g for g in turned if isinstance(g, bmesh.types.BMFace)]
            for face in faces:
                face[copy] = 1
            verts = list({v for f in faces for v in f.verts})
            bmesh.ops.rotate(bm, verts=verts, matrix=Matrix.Rotation(2 * math.pi * step / self.symmetry, 3, "Z"))

    def cull_unseen(self):
        """Drops the faces no ray can leave from: where stones touch, or a part sits inside another."""
        everything = self.bm.copy()
        self.repeat(everything)
        tree = BVHTree.FromBMesh(everything)
        everything.free()
        self.bm.normal_update()
        bmesh.ops.delete(self.bm, geom=[f for f in self.bm.faces if not _is_seen(f, tree)], context="FACES")

    def unfold_blocks(self):
        """Lays each block flat like a paper model, around the face that looks to its front."""
        bmesh.ops.remove_doubles(self.bm, verts=self.bm.verts, dist=1e-5)
        self.bm.normal_update()
        blocks = {}
        for face in self.bm.faces:
            blocks.setdefault(face[self.chart], []).append(face)
        for chart, (front, cut_ends) in self.nets.items():
            across = Vector((0, 0, 1)).cross(front).normalized()
            left = set(blocks.get(chart, ()))
            ends = {f for f in left if cut_ends and abs(f.normal.dot(across)) > 0.8}
            while left:
                root = max(left - ends or left, key=lambda f: f.calc_area() * max(0.01, f.normal.dot(front)))
                is_front = root.normal.dot(front) > 0.5
                flat = unfold(root, across if is_front else _any_across(root.normal), (left - ends) | {root})
                own = chart if root.normal.dot(front) > 0.5 else self.new_chart()
                for face, places in flat.items():
                    face[self.chart] = own
                    for loop in face.loops:
                        loop[self.uv].uv = places[loop.vert]
                left -= set(flat)


SPHERE_RAYS = 160
HOLE_RAYS = 80  # along each side of the view
JOINT_SLIPS = 30  # looks that may pass a hairline joint between stones before it counts as a hole


def _is_seen(face, tree):
    middle = face.calc_center_median()
    for spot in [middle] + [middle.lerp(v.co, 0.9) for v in face.verts]:
        start = spot + face.normal * 1e-4
        for i in range(SPHERE_RAYS):  # evenly over the sphere, along a golden-angle spiral
            z = 1 - 2 * (i + 0.5) / SPHERE_RAYS
            flat, turn = math.sqrt(1 - z * z), i * 2.39996
            ray = Vector((flat * math.cos(turn), flat * math.sin(turn), z))
            into_ground = start.z + ray.z < 0
            if ray.dot(face.normal) > 0.05 and not into_ground and tree.ray_cast(start, ray)[0] is None:
                return True
    return False


def _any_across(normal):
    across = Vector((0, 0, 1)).cross(normal)
    return across.normalized() if across.length > 0.1 else Vector((1, 0, 0))


def _from_above(point, size):
    """Spreads a lump out like a map of the globe seen from its pole, so its flanks keep some width."""
    down = math.acos(max(-1.0, min(1.0, point.normalized().z)))
    flat = Vector((point.x, point.y)).normalized() if point.xy.length > 1e-6 else Vector((0, 0))
    return flat * down * size


def unfold(root, across, allowed):
    """Lays the `allowed` faces around `root` flat without any stretching, each hinged on its longest edge."""
    up = root.normal.cross(across).normalized()
    flat = {root: {v: Vector((v.co.dot(across), v.co.dot(up))) for v in root.verts}}
    hinges = []

    def add_hinges(face):
        for edge in face.edges:
            heapq.heappush(hinges, (-edge.calc_length(), edge.index, id(face), edge, face))

    add_hinges(root)
    while hinges:
        *_, edge, parent = heapq.heappop(hinges)
        for child in edge.link_faces:
            if child in flat or child not in allowed:
                continue
            a, b = edge.verts
            flat_a, flat_b = flat[parent][a], flat[parent][b]
            along = (b.co - a.co).normalized()
            inwards = child.normal.cross(along)
            flat_along = (flat_b - flat_a).normalized()
            flat_inwards = Vector((-flat_along.y, flat_along.x))
            flat[child] = {v: flat_a + flat_along * (v.co - a.co).dot(along) + flat_inwards * (v.co - a.co).dot(inwards)
                           for v in child.verts}
            add_hinges(child)
    return flat


def lay_out(prop):
    """Packs the charts into the unit square in shelves, one material after the other, at one scale for all.

    Returns the texture's width in metres and the corner of the patch every hollow face uses.
    """
    pieces = {}
    for face in prop.bm.faces:
        if face[prop.kind] != HOLLOW:
            pieces.setdefault(face[prop.chart], []).append(face)

    boxes = []
    for chart, faces in pieces.items():
        loops = [loop[prop.uv] for face in faces for loop in face.loops]
        if _extent(loops)[1].y > _extent(loops)[1].x:
            for loop in loops:
                loop.uv = (-loop.uv.y, loop.uv.x)
        low, size = _extent(loops)
        boxes.append((faces[0][prop.kind], -round(size.y, 2), chart, low, size, loops))
    boxes.sort(key=lambda box: box[:3])

    def shelves(width):
        x = y = shelf = 0.0
        spots = []
        for *_, size, _ in boxes:
            if x > 0 and x + size.x > width:
                x, y, shelf = 0.0, y + shelf + GAP_METRES, 0.0
            spots.append(Vector((x, y)))
            x, shelf = x + size.x + GAP_METRES, max(shelf, size.y)
        return spots, y + shelf + GAP_METRES + HOLLOW_PATCH

    widest = max(box[4].x for box in boxes)
    width = min((widest * (1 + i / 100) for i in range(300)), key=lambda w: max(w, shelves(w)[1]))
    spots, height = shelves(width)
    metres = max(width, height) + 2 * GAP_METRES
    margin = Vector((GAP_METRES, GAP_METRES))
    for (_, _, _, low, _, loops), spot in zip(boxes, spots):
        for loop in loops:
            loop.uv = (loop.uv - low + spot + margin) / metres

    patch = Vector((GAP_METRES, height - HOLLOW_PATCH + GAP_METRES)) / metres
    for face in prop.bm.faces:
        if face[prop.kind] == HOLLOW:
            for loop in face.loops:
                loop[prop.uv].uv = patch + Vector((HOLLOW_PATCH, HOLLOW_PATCH)) / metres / 2
    return metres, patch


HOLLOW_PATCH = 0.03  # metres


def _extent(loops):
    low = Vector((min(l.uv.x for l in loops), min(l.uv.y for l in loops)))
    high = Vector((max(l.uv.x for l in loops), max(l.uv.y for l in loops)))
    return low, high - low


def paint_layers(mesh):
    """Hands each face's colours and material to the paint shader."""
    kind, tint, chamfer = (mesh.attributes[n].data for n in ("kind", "tint", "chamfer"))
    layers = [mesh.color_attributes.new(name, "FLOAT_COLOR", "CORNER") for name in PAINT_LAYERS]
    for polygon in mesh.polygons:
        part = kind[polygon.index].value
        flat, worn = (linear(c) for c in COLOURS[part])
        # Light from above, as a painter would lay it in: tops lighter, undersides darker.
        up = polygon.normal.z
        shade = tint[polygon.index].value * (1 + (0.16 * up if up > 0 else 0.35 * up))
        values = ([c * shade for c in flat], [c * shade for c in worn], (part == STONE, part == WOOD, chamfer[polygon.index].value))
        for loop in polygon.loop_indices:
            for layer, value in zip(layers, values):
                layer.data[loop].color = (*value, 1)


class Nodes:
    """Thin helper, so the paint shader below reads as a list of brush strokes."""

    def __init__(self, tree):
        self.tree = tree

    def add(self, kind, inputs=None, **settings):
        node = self.tree.nodes.new(kind)
        for key, value in settings.items():
            setattr(node, key, value)
        for key, value in (inputs or {}).items():
            if isinstance(value, bpy.types.NodeSocket):
                self.tree.links.new(value, node.inputs[key])
            else:
                node.inputs[key].default_value = value
        return node

    def math(self, operation, a, b=0.0):
        return self.add("ShaderNodeMath", {0: a, 1: b}, operation=operation).outputs[0]

    def times(self, *factors):
        product = factors[0]
        for factor in factors[1:]:
            product = self.math("MULTIPLY", product, factor)
        return product

    def between(self, value, low, high):
        """A 0..1 value moved to low..high."""
        return self.math("ADD", self.math("MULTIPLY", value, high - low), low)

    def step(self, value, low, high):
        """0 below `low`, 1 above `high`, smooth between."""
        return self.add("ShaderNodeMapRange", {"Value": value, "From Min": low, "From Max": high},
                        interpolation_type="SMOOTHSTEP").outputs["Result"]

    def noise(self, scale, stretch=(1, 1, 1), detail=2.0, distortion=0.0, offset=0.0):
        position = self.add("ShaderNodeTexCoord").outputs["Object"]
        mapping = self.add("ShaderNodeMapping", {"Vector": position, "Scale": stretch, "Location": (offset,) * 3})
        return self.add("ShaderNodeTexNoise", {"Vector": mapping.outputs[0], "Scale": scale, "Detail": detail,
                                               "Distortion": distortion}).outputs[0]

    def crack_lines(self, scale, width, shift=0.0):
        """Thin wobbly lines where the cells of a Voronoi pattern meet."""
        position = self.add("ShaderNodeTexCoord").outputs["Object"]
        wobble = self.add("ShaderNodeTexNoise", {"Vector": position, "Scale": 14.0, "Detail": 2.0}).outputs[1]
        bent = self.add("ShaderNodeVectorMath", {0: wobble, "Scale": 0.09}, operation="SCALE").outputs[0]
        moved = self.add("ShaderNodeVectorMath", {0: position, 1: bent}, operation="ADD").outputs[0]
        moved = self.add("ShaderNodeVectorMath", {0: moved, 1: (0, 0, shift)}, operation="ADD").outputs[0]
        cells = self.add("ShaderNodeTexVoronoi", {"Vector": moved, "Scale": scale}, feature="DISTANCE_TO_EDGE")
        return self.math("SUBTRACT", 1.0, self.step(cells.outputs["Distance"], width * 0.5, width))

    def brighten(self, colour, factor):
        return self.add("ShaderNodeVectorMath", {0: colour, "Scale": factor}, operation="SCALE").outputs[0]

    def mix(self, factor, a, b):
        node = self.add("ShaderNodeMix", data_type="RGBA")
        self.tree.links.new(factor, node.inputs[0])
        for socket, value in ((node.inputs[6], a), (node.inputs[7], b)):
            if isinstance(value, bpy.types.NodeSocket):
                self.tree.links.new(value, socket)
            else:
                socket.default_value = (*value, 1)
        return node.outputs[2]


def edge_strokes(n, colour, worn, is_wood, is_chamfer, is_open):
    """Light brush strokes along the outer edges, as if by hand: thick and thin, bright and faint, with gaps.

    The Bevel node bends the normal near an edge, so how far it bends tells how close the edge is.
    """
    normal = n.add("ShaderNodeNewGeometry").outputs["Normal"]
    bent = n.add("ShaderNodeBevel", {"Radius": 0.026}, samples=16).outputs[0]
    bend = n.add("ShaderNodeVectorMath", {0: bent, 1: normal}, operation="DISTANCE").outputs["Value"]
    # On wood only the edges along the grain count. They are blunt and bend the normal much less than a stone's.
    round_the_post = n.add("ShaderNodeVectorMath", {0: (0, 0, 1), 1: normal}, operation="CROSS_PRODUCT").outputs[0]
    along_grain = n.math("ABSOLUTE", n.add("ShaderNodeVectorMath", {0: bent, 1: round_the_post},
                                           operation="DOT_PRODUCT").outputs["Value"])
    closeness = n.math("ADD", n.times(bend, n.between(is_wood, 1.7, 0.0)), n.times(along_grain, is_wood, 4.9))
    closeness = n.math("MAXIMUM", closeness, n.times(is_chamfer, 0.58))

    # Slow noise swells and thins the stroke, fast noise frays its border.
    swell = n.step(n.noise(9.0, detail=1.0, offset=21.0), 0.30, 0.70)
    fray = n.times(n.math("SUBTRACT", n.noise(60.0, detail=2.0, offset=4.0), 0.5), 0.45)
    border = n.math("ADD", n.between(swell, 0.86, 0.33), fray)
    stroke = n.step(n.math("SUBTRACT", closeness, border), -0.035, 0.035)

    pressure = n.between(n.step(n.noise(6.5, detail=2.0, offset=31.0), 0.32, 0.62), 0.35, 1.0)
    lifted = n.step(n.noise(12.0, detail=1.0, offset=41.0), 0.35, 0.41)
    colour = n.mix(n.times(stroke, pressure, lifted, is_open), colour, worn)

    # A second, brighter touch on the sharpest part of some strokes.
    touch = n.step(n.math("SUBTRACT", closeness, n.math("ADD", border, 0.22)), -0.04, 0.04)
    where = n.step(n.noise(8.0, detail=1.0, offset=51.0), 0.47, 0.55)
    return n.mix(n.times(touch, where, is_open, 0.6), colour, n.brighten(worn, 1.3))


def paint_material(name, image):
    material = bpy.data.materials.new(name + "_paint")
    material.use_nodes = True
    material.node_tree.nodes.clear()
    n = Nodes(material.node_tree)
    flat, worn, masks = (n.add("ShaderNodeVertexColor", layer_name=layer).outputs["Color"] for layer in PAINT_LAYERS)
    is_stone, is_wood, is_chamfer = n.add("ShaderNodeSeparateColor", {"Color": masks}).outputs

    # A little darker towards the ground.
    height = n.add("ShaderNodeSeparateXYZ", {0: n.add("ShaderNodeTexCoord").outputs["Generated"]}).outputs["Z"]
    colour = n.brighten(flat, n.between(height, 0.88, 1.06))

    # Broad brush dabs: patches of slightly lighter and darker paint with a fairly hard border. Fainter on metal.
    dabs = n.step(n.noise(8.0, detail=3.0, distortion=0.6), 0.44, 0.56)
    fine_dabs = n.step(n.noise(24.0, detail=2.0, distortion=0.4, offset=5.0), 0.46, 0.54)
    patches = n.math("ADD", n.times(dabs, 0.20), n.times(fine_dabs, 0.09))
    colour = n.brighten(colour, n.math("ADD", n.times(patches, n.between(is_stone, 0.4, 1.0)), 0.90))

    # A few hairline cracks in the stone, each with a light lower lip.
    where = n.times(n.step(n.noise(5.0, detail=1.0, offset=11.0), 0.52, 0.60), is_stone)
    colour = n.mix(n.times(n.crack_lines(7.0, 0.030, shift=0.0035), where, 0.45), colour, worn)
    colour = n.mix(n.times(n.crack_lines(7.0, 0.024), where, 0.75), colour, linear((70, 55, 46)))

    # Wood grain: long streaks along the post, and a few deep cracks beside a light lip.
    streaks = n.step(n.noise(24.0, (1, 1, 0.07), detail=3.0, distortion=0.5), 0.42, 0.60)
    colour = n.brighten(colour, n.math("ADD", n.times(streaks, 0.46, is_wood), 0.86))
    crack = n.noise(17.0, (1, 1, 0.11), detail=1.0, distortion=1.0, offset=2.0)
    colour = n.mix(n.times(n.step(crack, 0.645, 0.655), is_wood, 0.55), colour, linear(COLOURS[WOOD][1]))
    colour = n.mix(n.times(n.step(crack, 0.665, 0.675), is_wood, 0.85), colour, linear((58, 29, 19)))

    around = n.add("ShaderNodeAmbientOcclusion", {"Distance": 0.12}, samples=32).outputs["AO"]
    colour = edge_strokes(n, colour, worn, is_wood, is_chamfer, n.step(around, 0.50, 0.80))

    # Dark, warm corners where parts meet, and a hard dark line down in the grooves.
    shadow = n.math("SUBTRACT", 1.0, n.step(around, 0.15, 0.92))
    colour = n.mix(n.times(shadow, 0.72), colour, linear((40, 27, 24)))
    groove = n.add("ShaderNodeAmbientOcclusion", {"Distance": 0.012}, samples=32).outputs["AO"]
    line = n.math("SUBTRACT", 1.0, n.step(groove, 0.62, 0.86))
    colour = n.mix(n.times(line, 0.80), colour, linear((52, 38, 32)))

    emission = n.add("ShaderNodeEmission", {"Color": colour})
    n.add("ShaderNodeOutputMaterial", {"Surface": emission.outputs[0]})
    material.node_tree.nodes.active = n.add("ShaderNodeTexImage", image=image)
    return material


def game_material(name, image):
    """Only the name reaches Godot, which maps it to the prop's .tres. The texture is for Blender."""
    material = bpy.data.materials.new(name)
    material.use_nodes = True
    shader = next(node for node in material.node_tree.nodes if node.type == "BSDF_PRINCIPLED")
    shader.inputs["Roughness"].default_value = 0.95
    texture = material.node_tree.nodes.new("ShaderNodeTexImage")
    texture.image = image
    material.node_tree.links.new(texture.outputs["Color"], shader.inputs["Base Color"])
    return material


def fresh_scene(name):
    """A scene of its own, rebuilt on every run. The rest of an open Blender file is left alone."""
    for collection in (bpy.data.objects, bpy.data.meshes, bpy.data.materials, bpy.data.images):
        for block in [d for d in collection if d.name.startswith(name)]:
            collection.remove(block)
    scene = bpy.data.scenes.get(name) or bpy.data.scenes.new(name)
    bpy.context.window.scene = scene
    return scene


def _to_object(prop, scene):
    mesh = bpy.data.meshes.new(prop.name)
    prop.bm.to_mesh(mesh)
    prop.bm.free()
    paint_layers(mesh)
    for polygon in mesh.polygons:
        polygon.use_smooth = False
    model = bpy.data.objects.new(prop.name, mesh)
    scene.collection.objects.link(model)
    bpy.context.view_layer.objects.active = model
    model.select_set(True)
    return model


def _move_copies(mesh, by):
    """Moves the UVs of the copies out of the baked square and back, so only the originals are painted."""
    copy, uv = mesh.attributes["copy"].data, mesh.uv_layers[0].uv
    for polygon in mesh.polygons:
        if copy[polygon.index].value:
            for loop in polygon.loop_indices:
                uv[loop].vector.x += by


def _fill_patch(image, corner, side):
    """The hollow faces share one flat patch, which no bake reaches."""
    size = image.size[0]
    pixels = numpy.empty(size * size * 4, dtype=numpy.float32)
    image.pixels.foreach_get(pixels)
    pixels = pixels.reshape(size, size, 4)
    x, y, w = (int(v * size) for v in (corner.x, corner.y, side))
    pixels[y:y + w, x:x + w] = [c / 255 for c in COLOURS[HOLLOW][0]] + [1]
    image.pixels.foreach_set(pixels.ravel())


def _bake(model, name, scene, texture_size, patch, patch_side):
    size = texture_size * SUPERSAMPLING
    image = bpy.data.images.new(name + "_albedo", size, size, alpha=False)
    model.data.materials.append(paint_material(name, image))
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 8  # per texel before the picture is scaled down, which averages four of them
    scene.cycles.use_denoising = False
    scene.render.bake.margin = 8 * SUPERSAMPLING
    _move_copies(model.data, 1)
    bpy.ops.object.bake(type="EMIT")
    _move_copies(model.data, -1)
    _fill_patch(image, patch, patch_side)
    image.scale(texture_size, texture_size)

    model.data.materials.clear()
    model.data.materials.append(game_material(name, image))
    for layer in PAINT_LAYERS:
        model.data.color_attributes.remove(model.data.color_attributes[layer])
    for layer in ("kind", "chart", "copy", "chamfer", "whole", "tint"):
        model.data.attributes.remove(model.data.attributes[layer])
    return image


def holes(bm):
    """Spots where a look from outside lands on the back of a face, which the game does not draw."""
    bm.normal_update()
    tree = BVHTree.FromBMesh(bm)
    corners = [Vector([pick(v.co[axis] for v in bm.verts) for axis in range(3)]) for pick in (min, max)]
    middle, reach = (corners[0] + corners[1]) / 2, (corners[1] - corners[0]).length / 2
    found = []
    for tilt in (0, 25, 50):
        for turn in range(0, 360, 10):
            towards = -Vector((1, 0, 0))
            towards.rotate(Euler((0, -math.radians(tilt), math.radians(turn))))
            across = towards.cross(Vector((0, 0, 1))).normalized()
            up = across.cross(towards)
            for i in range(HOLE_RAYS ** 2):
                x, y = (2 * (k + 0.5) / HOLE_RAYS - 1 for k in divmod(i, HOLE_RAYS))
                spot, normal, _, _ = tree.ray_cast(middle + (across * x + up * y - towards * 2) * reach, towards)
                if spot is not None and normal.dot(towards) > 0.1:  # flatter hits are rays along an edge
                    found.append(spot)
    return found


def finish(prop, out_dir, texture_size=1024):
    """Culls, lays out, paints and exports the prop: <name>.glb and <name>_albedo.png in `out_dir`."""
    out_dir.mkdir(parents=True, exist_ok=True)
    scene = fresh_scene(prop.name)
    prop.cull_unseen()
    prop.unfold_blocks()
    metres, patch = lay_out(prop)
    prop.repeat(prop.bm)
    bmesh.ops.remove_doubles(prop.bm, verts=prop.bm.verts, dist=1e-5)
    gaps = holes(prop.bm)
    if len(gaps) > JOINT_SLIPS:
        print(f"WARNING: {len(gaps)} looks go through a hole, the first at {[round(c, 2) for c in gaps[0]]}")
    model = _to_object(prop, scene)
    image = _bake(model, prop.name, scene, texture_size, patch, HOLLOW_PATCH / metres)
    image.filepath_raw = str(out_dir / (prop.name + "_albedo.png"))
    image.file_format = "PNG"
    image.save()

    path = out_dir / (prop.name + ".glb")
    bpy.ops.export_scene.gltf(filepath=str(path), use_selection=True, use_active_scene=True, export_format="GLB",
                              export_image_format="NONE", export_yup=True)
    triangles = sum(len(p.vertices) - 2 for p in model.data.polygons)
    size = " x ".join(f"{d:.2f}" for d in model.dimensions)
    print(f"wrote {path.relative_to(REPO_ROOT)}: {triangles} triangles, {size} m, {texture_size / metres:.0f} px/m")
    return model
