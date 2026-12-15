"""Builds the swappable master parts from the KayKit Adventurers 2.0 pack.

    blender -b --factory-startup --python tools/client/build_master_parts.py -- <path to KayKit_Adventurers_2.0_FREE>

Writes clients/godot/src/Game/Master/Parts/master_parts.glb: the pack's rig, which matches the client's Mage rig
bone for bone, with one skinned mesh per part:
- Head (the bald base), Face_1..Face_10 (6 to 10 are feminine) with FacialHair_<n> where a face has a beard,
  and Hair_1..Hair_4 (bald has no Hair part)
- worn gear, named Gear_<Item>, such as Gear_IronHelmet and Gear_IronSword; Gear_NoviceArmor and
  Gear_NoviceBoots have an _F twin
- the base body in underwear: Body, ArmLeft, ArmRight, LegLeft, LegRight, and the same with _F for the female
"""
import json
import math
import struct
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import Matrix, Quaternion, Vector
from mathutils.bvhtree import BVHTree

REPO_ROOT = Path(__file__).resolve().parents[2]
OUTPUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "Master" / "Parts" / "master_parts.glb"
# Holds the rig and the Mannequin, the plain body every KayKit outfit is modelled over.
RIG_SOURCE = Path("Animations") / "gltf" / "Rig_Medium" / "Rig_Medium_General.glb"

# Proto enum order: FACE_1 is index 0 and so on. Appending keeps stored masters on their part.
FACE_SOURCES = ["Knight", "Mage", "Ranger", "Barbarian", "Rogue"]
HAIR_SOURCES = ["Knight", "Ranger", "Mage", "Rogue"]



class GearSource:
    """Where a worn part comes from, and the bone that carries it.

    A character's own gear already sits where it is worn. A loose asset, such as a weapon, is authored for the
    joint that holds it; [seat] turns it the way the Mage file seats its own held items under that joint.
    """

    def __init__(self, file, meshes, bone, seat=None):
        self.file, self.meshes, self.bone, self.seat = file, meshes, bone, seat


# The Mage file's wand and staff hang under the right hand slot turned half around the joint's Y axis.
RIGHT_HAND_SEAT = Matrix.Rotation(math.pi, 4, "Y")


# By part name. An item's client resource names the part it shows when worn.
GEAR_SOURCES = {
    "Gear_IronHelmet": GearSource("Characters/gltf/Knight.glb", ["Knight_Helmet", "Knight_HelmetVisor"], "head"),
    "Gear_IronSword": GearSource("Assets/gltf/sword_1handed.gltf", ["sword_1handed"], "handslot.r", RIGHT_HAND_SEAT),
}

# glTF is Y-up, Blender Z-up.
Y_UP_TO_Z_UP = Matrix(((1, 0, 0, 0), (0, 0, -1, 0), (0, 1, 0, 0), (0, 0, 0, 1)))

# Mage and Rogue share this face shell, and the other hairstyles were modelled around a near copy of it.
SLIM_FACE_SOURCE = "Mage"
# The only head in the pack with a closed skull.
CLOSED_SKULL_SOURCE = "Barbarian"

# KayKit textures are an 8 x 4 grid of vertical gradients. Shading lives only in the vertical position.
PALETTE_COLUMNS = 8
PALETTE_ROWS = 4
ATLAS_CELL_WIDTH = 32
ATLAS_HEIGHT = 256

SKIN_RGB = (0.96, 0.73, 0.57)

HAIR, SKIN, FIXED = "hair", "skin", "fixed"

# Underwear on the base body, in model space metres. The shirt has short sleeves to cover the shoulder seam.
WAISTBAND_TOP = 0.665
WAISTBAND_BOTTOM = 0.625
NECKLINE = 1.235
SLEEVE_END = 0.34
BRIEFS_LEG_OPENING = 0.40
UNDERWEAR_GRADIENTS = {
    "shirt": ((1.0, 1.0, 1.0), (0.84, 0.85, 0.88)),
    "briefs": ((0.86, 0.87, 0.9), (0.7, 0.72, 0.76)),
    "waistband": ((0.62, 0.64, 0.7), (0.48, 0.5, 0.56)),
}
FEMALE_SUFFIX = "_F"


# --- reading the pack ------------------------------------------------------------------------------------


def load_head_parts(pack: Path, character: str):
    """Imports a character and returns its head split into loose parts, each tagged with a 'kind'."""
    before = set(bpy.data.objects)
    bpy.ops.import_scene.gltf(filepath=str(pack / "Characters" / "gltf" / f"{character}.glb"))
    imported = set(bpy.data.objects) - before

    head = next(o for o in imported if o.name.endswith("_Head"))
    for obj in imported:
        if obj is not head and obj.type == "MESH":
            bpy.data.objects.remove(obj)

    bpy.ops.object.select_all(action="DESELECT")
    bpy.context.view_layer.objects.active = head
    head.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.separate(type="LOOSE")
    bpy.ops.object.mode_set(mode="OBJECT")

    parts = [o for o in bpy.data.objects if o.name.startswith(head.name)]
    texture = source_texture(parts[0])
    for part in parts:
        part["kind"] = part_kind(part, texture)
        part["texture"] = texture.name
    return parts


def load_gear(pack: Path, source: GearSource):
    """Copies of the source's meshes in model space. They keep their own colours."""
    before = set(bpy.data.objects)
    bpy.ops.import_scene.gltf(filepath=str(pack / source.file))
    imported = {o.name: o for o in set(bpy.data.objects) - before}
    pieces = []
    for name in source.meshes:
        piece = duplicate(imported[name])
        if source.seat is not None:
            piece.data.transform(joint_rest_frame(pack, source.bone, source.seat))
        piece["texture"] = source_texture(imported[name]).name
        piece["kind"] = "gear"
        pieces.append(piece)
    for obj in imported.values():
        bpy.data.objects.remove(obj)
    return pieces


def joint_rest_frame(pack: Path, joint_name: str, seat):
    """Where a held item sits at rest, in Blender's model space: the joint's rest transform, composed from the
    rig file's glTF nodes, followed by the [seat] under it."""
    data = (pack / RIG_SOURCE).read_bytes()
    json_length = struct.unpack_from("<I", data, 12)[0]
    nodes = json.loads(data[20:20 + json_length])["nodes"]
    parent_of = {child: index for index, node in enumerate(nodes) for child in node.get("children", [])}

    index = next(i for i, node in enumerate(nodes) if node.get("name") == joint_name)
    frame = seat.copy()
    while index is not None:
        frame = node_matrix(nodes[index]) @ frame
        index = parent_of.get(index)
    return Y_UP_TO_Z_UP @ frame @ Y_UP_TO_Z_UP.inverted()


def node_matrix(node):
    if "matrix" in node:
        return Matrix([node["matrix"][column::4] for column in range(4)])
    x, y, z, w = node.get("rotation", (0, 0, 0, 1))
    return Matrix.LocRotScale(Vector(node.get("translation", (0, 0, 0))), Quaternion((w, x, y, z)),
                              Vector(node.get("scale", (1, 1, 1))))


def source_texture(obj):
    nodes = obj.material_slots[0].material.node_tree.nodes
    return next(n for n in nodes if n.type == "TEX_IMAGE").image


def palette_cell(u: float, v: float):
    return (min(PALETTE_COLUMNS - 1, int(u * PALETTE_COLUMNS)), min(PALETTE_ROWS - 1, int(v * PALETTE_ROWS)))


_pixel_cache = {}


def pixels_of(image):
    """Reading image.pixels copies the whole image, so each source texture is read once."""
    if image.name not in _pixel_cache:
        _pixel_cache[image.name] = image.pixels[:]
    return _pixel_cache[image.name]


def cell_mean_colour(image, cell):
    column, row = cell
    width, height = image.size
    cell_width, cell_height = width // PALETTE_COLUMNS, height // PALETTE_ROWS
    pixels = pixels_of(image)
    total = [0.0, 0.0, 0.0]
    samples = 0
    for y in range(row * cell_height, (row + 1) * cell_height, 8):
        for x in range(column * cell_width, (column + 1) * cell_width, 8):
            i = (y * width + x) * 4
            for c in range(3):
                total[c] += pixels[i + c]
            samples += 1
    return tuple(t / samples for t in total)


def face_cell(mesh, polygon):
    uv_layer = mesh.uv_layers.active.data
    uvs = [uv_layer[i].uv for i in polygon.loop_indices]
    return palette_cell(sum(uv.x for uv in uvs) / len(uvs), sum(uv.y for uv in uvs) / len(uvs))


def dominant_colour(obj, image):
    cells = {}
    for polygon in obj.data.polygons:
        cell = face_cell(obj.data, polygon)
        cells[cell] = cells.get(cell, 0) + 1
    return cell_mean_colour(image, max(cells, key=cells.get))


def is_skin(rgb):
    return all(abs(a - b) < tolerance for a, b, tolerance in zip(rgb, SKIN_RGB, (0.06, 0.08, 0.1)))


def part_kind(obj, image):
    """Sorts a loose part by its colour and where it sits on the head. KayKit heads share one layout."""
    points = [obj.matrix_world @ v.co for v in obj.data.vertices]
    x0, x1 = min(p.x for p in points), max(p.x for p in points)
    y0, y1 = min(p.y for p in points), max(p.y for p in points)
    z0, z1 = min(p.z for p in points), max(p.z for p in points)
    vertex_count = len(points)
    on_face_front = y1 < -0.2

    if is_skin(dominant_colour(obj, image)):
        if x0 > 0.3 or x1 < -0.3:
            return "ear"
        if x0 < -0.3 and x1 > 0.3:
            return "skull"
        return "nose_mouth" if on_face_front else "skin_other"
    if on_face_front and z0 > 1.5 and z1 < 1.71 and vertex_count <= 60:
        return "eye"
    if on_face_front and z0 > 1.64 and z1 < 1.86 and (z1 - z0) < 0.2 and vertex_count <= 80:
        return "brow"
    if z1 < 1.56 and y0 < -0.4 and abs((x0 + x1) / 2) < 0.25:
        return "facial_hair"
    return "hair"


def of_kind(parts, *kinds):
    return [p for p in parts if p["kind"] in kinds]


# --- building the parts ----------------------------------------------------------------------------------


def smoothstep(t: float) -> float:
    t = max(0.0, min(1.0, t))
    return t * t * (3 - 2 * t)


def build_bald_skull(closed_skull, slim_face, tuck=0.012, crown_inset=0.07):
    """The slim face shell in front, the closed skull behind it for the back and crown.

    The closed skull alone is too wide at the jaw: long hair, modelled around the slim face, shows its
    inside through the cheeks. So the skull is fitted onto the slim face and tucked just behind it, and the
    exact slim face stays the visible front. The crown is pulled in so that no hairstyle lets it poke out.
    """
    bm = bmesh.new()
    bm.from_mesh(slim_face.data)
    bm.transform(slim_face.matrix_world)
    slim_surface = BVHTree.FromBMesh(bm)

    skull = duplicate(closed_skull)
    head_centre = Vector((0.0, 0.0, 1.62))
    for vertex in skull.data.vertices:
        p = vertex.co
        face_weight = (1 - smoothstep((p.y - 0.2) / 0.2)) * (1 - smoothstep((p.z - 1.8) / 0.15))
        nearest, normal, _, _ = slim_surface.find_nearest(p)
        p = p.lerp(nearest - normal * tuck, face_weight)
        crown_weight = min(1.0, smoothstep((p.z - 1.75) / 0.2) + smoothstep((p.y - 0.05) / 0.25)) * (1 - face_weight)
        vertex.co = p - (p - head_centre).normalized() * crown_inset * crown_weight
    return [skull, duplicate(slim_face)]


def duplicate(obj):
    """A standalone copy in model space, so parts from different imports can be joined."""
    copy = obj.copy()
    copy.data = obj.data.copy()
    copy.data.transform(obj.matrix_world)
    copy.parent = None
    copy.matrix_world.identity()
    copy.modifiers.clear()
    copy.vertex_groups.clear()
    for key in ("kind", "texture"):
        if key in obj:
            copy[key] = obj[key]
    bpy.context.collection.objects.link(copy)
    return copy


def join(objects, name=None):
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    bpy.ops.object.join()
    joined = bpy.context.view_layer.objects.active
    if name:
        joined.name = name
        joined.data.name = name
    return joined


# --- feminine faces --------------------------------------------------------------------------------------


class FaceRecipe:
    """A face put together from other faces' eyes, brows and nose, plus the touches that soften it."""

    def __init__(self, eyes, brows, nose, eye_scale=1.0, thin_brows=False, lips=False, freckles=False):
        self.eyes, self.brows, self.nose = eyes, brows, nose
        self.eye_scale, self.thin_brows = eye_scale, thin_brows
        self.lips, self.freckles = lips, freckles


# FACE_6 to FACE_10. Only the Mage's and the Rogue's eyes have lashes, so every feminine face uses one of them.
FEMININE_FACES = [
    FaceRecipe(eyes="Rogue", brows="Rogue", nose="Rogue", lips=True),
    FaceRecipe(eyes="Mage", brows="Rogue", nose="Mage"),
    FaceRecipe(eyes="Rogue", brows="Knight", nose="Mage", eye_scale=1.15, thin_brows=True, lips=True),
    FaceRecipe(eyes="Mage", brows="Ranger", nose="Rogue", thin_brows=True),
    FaceRecipe(eyes="Rogue", brows="Rogue", nose="Rogue", freckles=True),
]
LIPS_GRADIENT = ((0.88, 0.62, 0.62), (0.76, 0.5, 0.52))
FRECKLE_GRADIENT = ((0.74, 0.55, 0.48), (0.68, 0.5, 0.44))
# Left cheek, mirrored for the right.
FRECKLE_SPOTS = [(0.16, 1.47), (0.2, 1.49), (0.185, 1.515), (0.225, 1.465)]
MOUTH_HEIGHT = 1.415


def feminine_face(recipe, parts_of, slim_face, atlas, materials):
    eyes = parts_of(recipe.eyes, "eye")
    brows = parts_of(recipe.brows, "brow")
    parts = eyes + brows + parts_of(recipe.nose, "nose_mouth")
    for eye in eyes:
        scale_about(eye, eye_centre(eyes, eye), recipe.eye_scale)
    if recipe.thin_brows:
        for brow in brows:
            thin(brow)
    surface = face_surface(slim_face)
    if recipe.lips:
        parts.append(skin_dot(surface, (0.0, MOUTH_HEIGHT), (0.065, 0.012, 0.015), "lips", LIPS_GRADIENT, atlas, materials))
    if recipe.freckles:
        for x, z in FRECKLE_SPOTS:
            for side in (1, -1):
                parts.append(skin_dot(surface, (side * x, z), (0.009, 0.003, 0.009), "freckle", FRECKLE_GRADIENT, atlas, materials))
    return parts


def centroid(obj):
    return sum((v.co for v in obj.data.vertices), Vector()) / len(obj.data.vertices)


def eye_centre(eyes, eye):
    """An eye and its highlight scale about the same point, so the highlight stays on the eye."""
    side = [e for e in eyes if (centroid(e).x > 0) == (centroid(eye).x > 0)]
    return centroid(max(side, key=lambda e: len(e.data.vertices)))


def scale_about(obj, centre, factor):
    for vertex in obj.data.vertices:
        vertex.co = centre + (vertex.co - centre) * factor


def thin(brow, height=0.55, width=0.92, lift=0.012):
    middle = centroid(brow)
    for vertex in brow.data.vertices:
        offset = vertex.co - middle
        vertex.co = middle + Vector((offset.x * width, offset.y, offset.z * height + lift))


def face_surface(slim_face):
    bm = bmesh.new()
    bm.from_mesh(slim_face.data)
    bm.transform(slim_face.matrix_world)
    surface = BVHTree.FromBMesh(bm)
    bm.free()
    return surface


def skin_dot(surface, position, size, name, gradient, atlas, materials):
    """A small lens on the face, such as lips or a freckle. It is skin-tinted, so it suits every skin colour."""
    x, z = position
    hit, _, _, _ = surface.ray_cast(Vector((x, -1, z)), Vector((0, 1, 0)))
    if hit is None:
        # The shell is open at the mouth, where each face brings its own; the shell's depth around it serves.
        nearest, _, _, _ = surface.find_nearest(Vector((x, -0.6, z)))
        hit = Vector((x, nearest.y, z))
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=12, v_segments=6, radius=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    bmesh.ops.translate(bm, vec=hit + Vector((0, size[1] * 0.3, 0)), verts=bm.verts)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    dot = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(dot)
    dot.data.materials.append(materials[SKIN])
    cell = atlas.synthetic(name, gradient)
    for uv in dot.data.uv_layers.new(name="UVMap").data:
        uv.uv = (cell, 0.6)
    for polygon in dot.data.polygons:
        polygon.use_smooth = True
    return dot


# --- the base body ---------------------------------------------------------------------------------------


AXES = {"x": 0, "y": 1, "z": 2}


class BodyPart:
    """A part of the base body: lofted along one axis through cross-sections of a Mannequin part.

    The Mannequin has the right volume but a plated surface. Fitting a rounded section to each slice and
    smoothing the profile keeps the volume and drops the plates.
    """

    def __init__(self, name, source, axis, start, end, rings, sides, smoothing, roundness=2.6, cap_start=0.0, cap_end=0.0, reshape=None):
        self.name, self.source, self.axis = name, source, axis
        self.start, self.end, self.rings, self.sides = start, end, rings, sides
        self.smoothing, self.roundness = smoothing, roundness
        self.cap_start, self.cap_end = cap_start, cap_end
        self.reshape = reshape

    def feminine(self):
        reshape = {"Body": feminine_torso, "Arm": slimmer(0.9), "Leg": slimmer_above_feet(0.92)}
        kind = next(k for k in reshape if self.name.startswith(k))
        return BodyPart(self.name + FEMALE_SUFFIX, self.source, self.axis, self.start, self.end, self.rings, self.sides,
                        self.smoothing, self.roundness, self.cap_start, self.cap_end, reshape[kind])


BODY_PARTS = [
    BodyPart("Body", "Mannequin_Body", "z", 0.40, 1.20, 22, 16, 3, cap_start=0.03, cap_end=0.07),
    BodyPart("ArmLeft", "Mannequin_ArmLeft", "x", 0.10, 0.94, 24, 12, 1, cap_start=0.02, cap_end=0.05),
    BodyPart("ArmRight", "Mannequin_ArmRight", "x", -0.10, -0.94, 24, 12, 1, cap_start=0.02, cap_end=0.05),
    BodyPart("LegLeft", "Mannequin_LegLeft", "z", 0.015, 0.50, 20, 12, 2, roundness=2.4, cap_start=0.012, cap_end=0.03),
    BodyPart("LegRight", "Mannequin_LegRight", "z", 0.015, 0.50, 20, 12, 2, roundness=2.4, cap_start=0.012, cap_end=0.03),
]


def bump(level, centre, width):
    return math.exp(-((level - centre) / width) ** 2)


def feminine_torso(section):
    """Narrower shoulders and waist, wider hips, a flatter belly and a bust pushed forward (the front is -y)."""
    level, x_min, x_max, y_min, y_max = section
    width = 1 - 0.12 * bump(level, 1.16, 0.08) - 0.26 * bump(level, 0.8, 0.14) + 0.1 * bump(level, 0.5, 0.1)
    x_mid = (x_min + x_max) / 2
    belly = 0.04 * bump(level, 0.78, 0.12)
    bust = 0.085 * bump(level, 1.04, 0.085)
    return [level, x_mid + (x_min - x_mid) * width, x_mid + (x_max - x_mid) * width,
            y_min + belly - bust, y_max - belly / 2]


def slimmer(factor):
    def reshape(section):
        level, first_min, first_max, second_min, second_max = section
        first_mid, second_mid = (first_min + first_max) / 2, (second_min + second_max) / 2
        return [level, first_mid + (first_min - first_mid) * factor, first_mid + (first_max - first_mid) * factor,
                second_mid + (second_min - second_mid) * factor, second_mid + (second_max - second_mid) * factor]
    return reshape


def slimmer_above_feet(factor, ankle=0.16):
    """The feet keep their size, so both bodies stand the same."""
    def reshape(section):
        blend = smoothstep((section[0] - ankle + 0.04) / 0.08)
        return slimmer(1 - (1 - factor) * blend)(section)
    return reshape


def watertight(obj, voxel_size=0.02):
    """The plates are separate shells with gaps between them; slicing needs one closed surface."""
    copy = duplicate(obj)
    remesh = copy.modifiers.new("remesh", "REMESH")
    remesh.mode = "VOXEL"
    remesh.voxel_size = voxel_size
    bpy.context.view_layer.objects.active = copy
    bpy.ops.object.modifier_apply(modifier=remesh.name)
    return copy


def cross_sections(obj, part):
    """Per level along the axis: the section's extent on the two other axes, each side measured apart."""
    axis = AXES[part.axis]
    first, second = [i for i in range(3) if i != axis]
    normal = Vector((0, 0, 0))
    normal[axis] = 1
    sections = []
    for ring in range(part.rings):
        level = part.start + (part.end - part.start) * ring / (part.rings - 1)
        bm = bmesh.new()
        bm.from_mesh(obj.data)
        origin = Vector((0, 0, 0))
        origin[axis] = level
        cut = bmesh.ops.bisect_plane(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:], plane_co=origin, plane_no=normal)
        points = [g.co.copy() for g in cut["geom_cut"] if isinstance(g, bmesh.types.BMVert)]
        bm.free()
        sections.append([level, min(p[first] for p in points), max(p[first] for p in points),
                         min(p[second] for p in points), max(p[second] for p in points)])
    sections = smoothed(sections, part.smoothing)
    if part.reshape:
        sections = [part.reshape(section) for section in sections]
    return sections, axis, first, second


def smoothed(sections, passes):
    """Irons out the plates' ridges. The end sections stay, so the part keeps its length."""
    for _ in range(passes):
        sections = [sections[0]] + [
            [here[0]] + [(before[k] + 2 * here[k] + after[k]) / 4 for k in range(1, 5)]
            for before, here, after in zip(sections, sections[1:], sections[2:])
        ] + [sections[-1]]
    return sections


def loft(part, sections, axis, first, second):
    bm = bmesh.new()
    rings = [section_ring(bm, part, section, axis, first, second) for section in sections]
    for lower, upper in zip(rings, rings[1:]):
        bridge(bm, lower, upper)
    toward_start = -1 if part.end > part.start else 1
    dome(bm, rings[0], axis, part.cap_start * toward_start)
    dome(bm, rings[-1], axis, -part.cap_end * toward_start)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(part.name)
    bm.to_mesh(mesh)
    for polygon in mesh.polygons:
        polygon.use_smooth = True
    obj = bpy.data.objects.new(part.name, mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def section_ring(bm, part, section, axis, first, second):
    return [bm.verts.new(section_point(section, 2 * math.pi * side / part.sides, part.roundness, axis, first, second))
            for side in range(part.sides)]


def section_point(section, angle, roundness, axis, first, second, grow=0.0):
    """A point on the rounded rectangle (superellipse) through the section's four extents, [grow] further out.
    The angle runs from the first axis towards the second."""
    level, first_min, first_max, second_min, second_max = section
    first_min, second_min, first_max, second_max = first_min - grow, second_min - grow, first_max + grow, second_max + grow
    first_mid, second_mid = (first_min + first_max) / 2, (second_min + second_max) / 2
    c, s = math.cos(angle), math.sin(angle)
    co = Vector((0, 0, 0))
    co[axis] = level
    co[first] = first_mid + math.copysign(abs(c) ** (2 / roundness), c) * ((first_max - first_mid) if c > 0 else (first_mid - first_min))
    co[second] = second_mid + math.copysign(abs(s) ** (2 / roundness), s) * ((second_max - second_mid) if s > 0 else (second_mid - second_min))
    return co


def section_at(sections, level):
    """The section at any height, interpolated between the two lofted ones around it."""
    for below, above in zip(sections, sections[1:]):
        if below[0] <= level <= above[0]:
            t = (level - below[0]) / (above[0] - below[0])
            return [b + (a - b) * t for b, a in zip(below, above)]
    return list(sections[0] if level < sections[0][0] else sections[-1])


def bridge(bm, lower, upper):
    sides = len(lower)
    for side in range(sides):
        bm.faces.new([lower[side], lower[(side + 1) % sides], upper[(side + 1) % sides], upper[side]])


def dome(bm, ring, axis, depth, steps=3):
    """Closes an open end with a rounded cap, so hands, feet and shoulders are not cut off flat."""
    centre = sum((v.co for v in ring), Vector()) / len(ring)
    previous = ring
    for step in range(1, steps):
        angle = math.pi / 2 * step / steps
        next_ring = []
        for vertex in ring:
            co = centre + (vertex.co - centre) * math.cos(angle)
            co[axis] += depth * math.sin(angle)
            next_ring.append(bm.verts.new(co))
        bridge(bm, previous, next_ring)
        previous = next_ring
    tip = centre.copy()
    tip[axis] += depth
    tip_vertex = bm.verts.new(tip)
    for side in range(len(previous)):
        bm.faces.new([previous[side], previous[(side + 1) % len(previous)], tip_vertex])


def build_body_part(part, sources):
    """The lofted part, and the sections it was lofted through, for gear that has to fit it."""
    sections, axis, first, second = cross_sections(watertight(sources[part.source]), part)
    return loft(part, sections, axis, first, second), sections


def underwear_region(part_name, centre):
    """Which piece of underwear, if any, covers a face of the base body."""
    if part_name.startswith("Body"):
        if centre.z > NECKLINE:
            return None
        if centre.z > WAISTBAND_TOP:
            return "shirt"
        return "waistband" if centre.z > WAISTBAND_BOTTOM else "briefs"
    if part_name.startswith("Arm"):
        return "shirt" if abs(centre.x) < SLEEVE_END else None
    return "briefs" if centre.z > BRIEFS_LEG_OPENING else None


def paint_body_part(obj, atlas, materials):
    """Skin or underwear per face. The gradient runs from the part's top (light) to its bottom (dark)."""
    obj.data.materials.clear()
    obj.data.materials.append(materials[SKIN])
    obj.data.materials.append(materials[FIXED])
    z_values = [v.co.z for v in obj.data.vertices]
    bottom, top = min(z_values), max(z_values)
    uv_layer = obj.data.uv_layers.new(name="UVMap").data
    for polygon in obj.data.polygons:
        region = underwear_region(obj.name, polygon.center)
        polygon.material_index = 0 if region is None else 1
        atlas_index = atlas.cell_for(SKIN, None, None) if region is None else atlas.synthetic(region, UNDERWEAR_GRADIENTS[region])
        for loop, vertex in zip(polygon.loop_indices, polygon.vertices):
            shade = 0.3 + 0.65 * (obj.data.vertices[vertex].co.z - bottom) / max(top - bottom, 1e-6)
            uv_layer[loop].uv = (atlas_index, shade)


# --- novice armor ----------------------------------------------------------------------------------------


# Improvised armor: barrel staves strapped to the torso with two leather bands, nailed where they cross.
STAVE_ARMOR = "Gear_NoviceArmor"
# Front and back arcs, leaving the sides open for the arms. The angle runs from +x towards +y; the front is -y.
STAVE_ARCS = [(math.radians(208), math.radians(332)), (math.radians(28), math.radians(152))]
# Odd, so one stave covers the centre line.
STAVES_PER_ARC = 7
STAVE_GAP = 0.12  # of each stave's share of the arc
STAVE_BOTTOM, STAVE_TOP = 0.69, 1.12
STAVE_STANDOFF, STAVE_THICKNESS = 0.012, 0.03
BAND_LEVELS = [0.79, 1.0]
BAND_HEIGHT, BAND_THICKNESS = 0.04, 0.012
NAIL_SIZE = 0.011
WOOD_GRADIENTS = [
    ((0.74, 0.54, 0.33), (0.56, 0.39, 0.23)),
    ((0.66, 0.46, 0.28), (0.48, 0.32, 0.19)),
    ((0.8, 0.62, 0.4), (0.62, 0.45, 0.28)),
]
LEATHER_GRADIENT = ((0.38, 0.25, 0.16), (0.26, 0.17, 0.11))
NAIL_GRADIENT = ((0.62, 0.62, 0.64), (0.4, 0.4, 0.43))
# The same "random" staves every build, and on both bodies.
STAVE_SEED = 7


def build_stave_armor(sections, roundness, atlas, materials):
    import random
    rng = random.Random(STAVE_SEED)
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")

    def cell(name, gradient):
        return atlas.synthetic(name, gradient)

    middle_section = section_at(sections, (STAVE_BOTTOM + STAVE_TOP) / 2)
    for first_angle, last_angle in STAVE_ARCS:
        bounds = equal_width_angles(middle_section, roundness, first_angle, last_angle, STAVES_PER_ARC)
        for stave in range(STAVES_PER_ARC):
            share = bounds[stave + 1] - bounds[stave]
            start = bounds[stave] + share * STAVE_GAP / 2
            end = bounds[stave + 1] - share * STAVE_GAP / 2
            # Sawn by hand: each stave a little longer or shorter, its top cut a little askew, and leaning.
            bottom = STAVE_BOTTOM + rng.uniform(-0.02, 0.015)
            top_left, top_right = (STAVE_TOP + rng.uniform(-0.03, 0.02) for _ in range(2))
            lean = rng.uniform(-0.04, 0.04)
            wood = rng.randrange(len(WOOD_GRADIENTS))
            shell_patch(bm, uv, sections, roundness, start, end, lambda u, v: (bottom + (top_left + (top_right - top_left) * u - bottom) * v),
                        STAVE_STANDOFF, STAVE_STANDOFF + STAVE_THICKNESS, cell(f"wood_{wood}", WOOD_GRADIENTS[wood]),
                        columns=2, rows=6, lean=lean)

            for band in BAND_LEVELS:
                middle = (start + end) / 2 + lean * (band - STAVE_BOTTOM) / (STAVE_TOP - STAVE_BOTTOM)
                nail_reach = NAIL_SIZE / 0.3  # an angle, roughly the nail's width on the torso
                shell_patch(bm, uv, sections, roundness, middle - nail_reach / 2, middle + nail_reach / 2,
                            lambda u, v, band=band: band - NAIL_SIZE / 2 + NAIL_SIZE * v,
                            STAVE_STANDOFF + STAVE_THICKNESS + BAND_THICKNESS,
                            STAVE_STANDOFF + STAVE_THICKNESS + BAND_THICKNESS + 0.006,
                            cell("nail", NAIL_GRADIENT), columns=1, rows=1)

    for band in BAND_LEVELS:
        shell_patch(bm, uv, sections, roundness, 0.0, 2 * math.pi, lambda u, v, band=band: band - BAND_HEIGHT / 2 + BAND_HEIGHT * v,
                    STAVE_STANDOFF + STAVE_THICKNESS, STAVE_STANDOFF + STAVE_THICKNESS + BAND_THICKNESS,
                    cell("leather", LEATHER_GRADIENT), columns=32, rows=1)

    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(STAVE_ARMOR)
    bm.to_mesh(mesh)
    bm.free()
    armor = bpy.data.objects.new(STAVE_ARMOR, mesh)
    bpy.context.collection.objects.link(armor)
    armor.data.materials.append(materials[FIXED])
    return armor


def equal_width_angles(section, roundness, first_angle, last_angle, count, samples=400):
    """Angles that cut the arc into [count] pieces of equal width around the torso. Equal angles would not:
    the rounded section stretches the angles near the front and back into much wider pieces."""
    angles = [first_angle + (last_angle - first_angle) * i / samples for i in range(samples + 1)]
    points = [section_point(section, a, roundness, 2, 0, 1) for a in angles]
    lengths = [0.0]
    for before, after in zip(points, points[1:]):
        lengths.append(lengths[-1] + (after - before).length)
    bounds, i = [], 0
    for piece in range(count + 1):
        wanted = lengths[-1] * piece / count
        while i < samples and lengths[i + 1] < wanted:
            i += 1
        bounds.append(angles[min(i + 1, samples)] if piece else first_angle)
    bounds[-1] = last_angle
    return bounds


def shell_patch(bm, uv, sections, roundness, start_angle, end_angle, height, inner, outer, atlas_cell,
                columns, rows, lean=0.0, closed=False):
    """A slab that follows a body part: between [inner] and [outer] off its surface, over an arc of angles and
    the heights height(u, v) gives for u across and v up the slab, both 0..1. [lean] turns it as it rises.

    [atlas_cell] is a cell, or a function of a face's centre that picks one. A [closed] slab goes all the
    way round, so it has no side walls. Returns the outer grid, rows of vertices from the bottom up."""
    def point(u, v, grow):
        level = height(u, v)
        angle = start_angle + (end_angle - start_angle) * u + lean * v
        return section_point(section_at(sections, level), angle, roundness, 2, 0, 1, grow)

    def grid(grow):
        return [[bm.verts.new(point(c / columns, r / rows, grow)) for c in range(columns + 1)] for r in range(rows + 1)]

    def face(corners, shades):
        f = bm.faces.new(corners)
        f.smooth = False
        cell = atlas_cell(f.calc_center_median()) if callable(atlas_cell) else atlas_cell
        for loop, shade in zip(f.loops, shades):
            loop[uv].uv = (cell, 0.15 + 0.8 * shade)

    outside, inside = grid(outer), grid(inner)
    for r in range(rows):
        for c in range(columns):
            shades = [r / rows, r / rows, (r + 1) / rows, (r + 1) / rows]
            face([outside[r][c], outside[r][c + 1], outside[r + 1][c + 1], outside[r + 1][c]], shades)
            face([inside[r][c + 1], inside[r][c], inside[r + 1][c], inside[r + 1][c + 1]], shades)

    def walls(edge_outside, edge_inside, v):
        for i in range(len(edge_outside) - 1):
            face([edge_outside[i + 1], edge_outside[i], edge_inside[i], edge_inside[i + 1]], [v] * 4)

    if closed:
        walls(outside[0], inside[0], 0.0)
        walls(outside[rows][::-1], inside[rows][::-1], 1.0)
        return outside
    rim = ([outside[0][c] for c in range(columns + 1)] + [outside[r][columns] for r in range(1, rows + 1)]
           + [outside[rows][c] for c in range(columns - 1, -1, -1)] + [outside[r][0] for r in range(rows - 1, 0, -1)])
    rim_inside = ([inside[0][c] for c in range(columns + 1)] + [inside[r][columns] for r in range(1, rows + 1)]
                  + [inside[rows][c] for c in range(columns - 1, -1, -1)] + [inside[r][0] for r in range(rows - 1, 0, -1)])
    for i in range(len(rim)):
        j = (i + 1) % len(rim)
        face([rim[j], rim[i], rim_inside[i], rim_inside[j]], [0.5] * 4)
    return outside


# --- novice boots ----------------------------------------------------------------------------------------


# Soft leather boots, worn pale at the toes: a shell over each foot and shin, with a sole and a turned-down cuff.
NOVICE_BOOTS = "Gear_NoviceBoots"
BOOT_TOP = 0.25
BOOT_STANDOFF, BOOT_THICKNESS = 0.006, 0.012
CUFF_HEIGHT, CUFF_THICKNESS = 0.05, 0.016
SOLE_HEIGHT = 0.022
# Where the leather is worn pale: the front of the foot, this far ahead of the shin (the front is -y).
TOE_REACH = 0.1
BOOT_LEATHER = ((0.56, 0.39, 0.25), (0.41, 0.27, 0.17))
BOOT_LEATHER_PALE = ((0.74, 0.58, 0.42), (0.6, 0.45, 0.31))
BOOT_CUFF = ((0.48, 0.33, 0.21), (0.35, 0.23, 0.15))
BOOT_SOLE = ((0.27, 0.2, 0.15), (0.19, 0.14, 0.1))


def build_boot(sections, roundness, atlas, materials):
    """One boot, fitted to the leg whose [sections] are given."""
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")
    leather, pale = atlas.synthetic("boot_leather", BOOT_LEATHER), atlas.synthetic("boot_leather_pale", BOOT_LEATHER_PALE)
    sole = atlas.synthetic("boot_sole", BOOT_SOLE)

    def shaft_height(u, v):
        return BOOT_TOP * v

    shin_front = section_at(sections, BOOT_TOP)[3]

    def worn_toes(centre):
        if centre.z < SOLE_HEIGHT:
            return sole
        return pale if centre.y < shin_front - TOE_REACH else leather

    outside = shell_patch(bm, uv, sections, roundness, 0.0, 2 * math.pi, shaft_height, BOOT_STANDOFF,
                          BOOT_STANDOFF + BOOT_THICKNESS, worn_toes, columns=24, rows=10, closed=True)
    sole_centre = bm.verts.new(sum((v.co for v in outside[0]), Vector()) / len(outside[0]))
    for a, b in zip(outside[0], outside[0][1:]):
        face = bm.faces.new([b, a, sole_centre])
        for loop in face.loops:
            loop[uv].uv = (sole, 0.2)

    shell_patch(bm, uv, sections, roundness, 0.0, 2 * math.pi, lambda u, v: BOOT_TOP - CUFF_HEIGHT + (CUFF_HEIGHT + 0.006) * v,
                BOOT_STANDOFF + BOOT_THICKNESS, BOOT_STANDOFF + BOOT_THICKNESS + CUFF_THICKNESS,
                atlas.synthetic("boot_cuff", BOOT_CUFF), columns=24, rows=2, closed=True)

    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(NOVICE_BOOTS)
    bm.to_mesh(mesh)
    bm.free()
    boot = bpy.data.objects.new(NOVICE_BOOTS, mesh)
    bpy.context.collection.objects.link(boot)
    boot.data.materials.append(materials[FIXED])
    return boot


# --- skinning --------------------------------------------------------------------------------------------


def rig_to_bone(obj, rig, bone="head"):
    """Rigid on one bone: every vertex follows it fully, as the pack's heads and held items do."""
    group = obj.vertex_groups.new(name=bone)
    group.add(range(len(obj.data.vertices)), 1.0, "REPLACE")
    attach(obj, rig)


def rig_like(obj, source, rig):
    """Copies the Mannequin part's weights onto the lofted part, which sits where the Mannequin's does."""
    transfer = obj.modifiers.new("weights", "DATA_TRANSFER")
    transfer.object = source
    transfer.use_vert_data = True
    transfer.data_types_verts = {"VGROUP_WEIGHTS"}
    transfer.vert_mapping = "POLYINTERP_NEAREST"
    bpy.ops.object.select_all(action="DESELECT")
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    bpy.ops.object.datalayout_transfer(modifier=transfer.name)
    bpy.ops.object.modifier_apply(modifier=transfer.name)
    # The Mannequin's plates are weighted one bone each, so weights step at every plate edge and the
    # lofted surface creases there when posed.
    smooth_weights(obj, passes=6)
    bpy.ops.object.vertex_group_limit_total(limit=4)
    bpy.ops.object.vertex_group_normalize_all(lock_active=False)
    attach(obj, rig)


def smooth_weights(obj, passes):
    """Averages each vertex's weights with its neighbours', half and half."""
    groups = range(len(obj.vertex_groups))
    weights = [[0.0] * len(obj.vertex_groups) for _ in obj.data.vertices]
    for vertex in obj.data.vertices:
        for element in vertex.groups:
            weights[vertex.index][element.group] = element.weight
    neighbours = [[] for _ in obj.data.vertices]
    for edge in obj.data.edges:
        a, b = edge.vertices
        neighbours[a].append(b)
        neighbours[b].append(a)
    for _ in range(passes):
        weights = [
            [0.5 * own[g] + 0.5 * sum(weights[n][g] for n in near) / len(near) for g in groups] if near else own
            for own, near in zip(weights, neighbours)
        ]
    for group in obj.vertex_groups:
        for index, row in enumerate(weights):
            group.add([index], row[group.index], "REPLACE")


def attach(obj, rig):
    obj.parent = rig
    obj.matrix_parent_inverse = rig.matrix_world.inverted()
    obj.modifiers.new("rig", "ARMATURE").object = rig


# --- texture atlas ---------------------------------------------------------------------------------------


class Atlas:
    """Hair and skin get one neutral gradient each, tinted by the client. Everything else keeps its colour.

    Each atlas cell is a whole KayKit cell squeezed to a narrow column. Every UV is moved to the column's
    centre: the gradient only runs vertically, and the centre keeps mipmaps from bleeding neighbours in.
    """

    def __init__(self):
        self.cells = []  # a function per cell that returns its gradient
        self.index = {}

    def cell_for(self, role, image, cell):
        """The hair or skin cell is created from the first part that asks for it."""
        key = role if role in (HAIR, SKIN) else (image.name, cell)
        if key not in self.index:
            neutral = role != FIXED
            self.index[key] = len(self.cells)
            self.cells.append(lambda: neutralised(vertical_gradient(image, cell)) if neutral else vertical_gradient(image, cell))
        return self.index[key]

    def synthetic(self, key, top_and_bottom):
        """A cell for a colour the pack does not have, such as the underwear."""
        if key not in self.index:
            top, bottom = top_and_bottom
            self.index[key] = len(self.cells)
            self.cells.append(lambda: [tuple(b + (t - b) * y / (ATLAS_HEIGHT - 1) for t, b in zip(top, bottom)) for y in range(ATLAS_HEIGHT)])
        return self.index[key]

    def finish_uvs(self, objects):
        """UVs hold the bare cell index until every cell is known, then move to that cell's centre."""
        for obj in objects:
            for uv in obj.data.uv_layers.active.data:
                uv.uv.x = (round(uv.uv.x) + 0.5) / len(self.cells)

    def bake(self, name):
        width = ATLAS_CELL_WIDTH * len(self.cells)
        atlas = bpy.data.images.new(name, width, ATLAS_HEIGHT, alpha=False)
        pixels = [1.0] * (width * ATLAS_HEIGHT * 4)
        for index, make_gradient in enumerate(self.cells):
            gradient = make_gradient()
            for y in range(ATLAS_HEIGHT):
                for x in range(index * ATLAS_CELL_WIDTH, (index + 1) * ATLAS_CELL_WIDTH):
                    i = (y * width + x) * 4
                    pixels[i:i + 3] = gradient[y]
        atlas.pixels[:] = pixels
        atlas.pack()
        return atlas


def vertical_gradient(image, cell):
    """The cell's colour down its centre line, resampled to the atlas height."""
    column, row = cell
    width, height = image.size
    cell_width, cell_height = width // PALETTE_COLUMNS, height // PALETTE_ROWS
    x = column * cell_width + cell_width // 3
    pixels = pixels_of(image)
    gradient = []
    for y in range(ATLAS_HEIGHT):
        source_y = row * cell_height + int(y * cell_height / ATLAS_HEIGHT)
        i = (source_y * width + x) * 4
        gradient.append(tuple(pixels[i:i + 3]))
    return gradient


def neutralised(gradient):
    """Brightness only, scaled so the lightest shade is white: the tint is then the lightest shade."""
    luminance = [0.2126 * r + 0.7152 * g + 0.0722 * b for r, g, b in gradient]
    brightest = max(luminance)
    return [(l / brightest,) * 3 for l in luminance]


# --- roles and materials ---------------------------------------------------------------------------------


def face_role(part_kind_, cell_colour, hair_colour):
    if part_kind_ in ("skull", "ear", "nose_mouth", "skin_other"):
        return SKIN
    if part_kind_ in ("eye", "gear"):
        return FIXED
    # Hair can carry trinkets, such as the Rogue's earring. They keep their own colour.
    distance = math.dist(cell_colour, hair_colour)
    return HAIR if distance < 0.15 else FIXED


def hair_reference_colour(parts):
    hairy = of_kind(parts, "hair", "facial_hair") or of_kind(parts, "brow")
    largest = max(hairy, key=lambda p: len(p.data.vertices))
    return dominant_colour(largest, bpy.data.images[largest["texture"]])


def assign_roles(obj, atlas, materials, hair_colour):
    """Gives every face a hair, skin or fixed material and moves its UVs into the atlas.

    Runs per loose part, before parts are joined, because the role depends on the part's kind.
    """
    image = bpy.data.images[obj["texture"]]
    obj.data.materials.clear()
    for role in (HAIR, SKIN, FIXED):
        obj.data.materials.append(materials[role])
    slot = {HAIR: 0, SKIN: 1, FIXED: 2}

    uv_layer = obj.data.uv_layers.active.data
    for polygon in obj.data.polygons:
        cell = face_cell(obj.data, polygon)
        role = face_role(obj["kind"], cell_mean_colour(image, cell), hair_colour)
        polygon.material_index = slot[role]
        atlas_index = atlas.cell_for(role, image, cell)
        for loop in polygon.loop_indices:
            local_v = uv_layer[loop].uv.y * PALETTE_ROWS - cell[1]
            uv_layer[loop].uv = (atlas_index, max(0.0, min(1.0, local_v)))


def make_material(name):
    material = bpy.data.materials.new(name)
    material.use_nodes = True
    nodes = material.node_tree.nodes
    shader = nodes["Principled BSDF"]
    shader.inputs["Roughness"].default_value = 0.5  # KayKit's value
    shader.inputs["Metallic"].default_value = 0.0
    texture = nodes.new("ShaderNodeTexImage")
    material.node_tree.links.new(texture.outputs["Color"], shader.inputs["Base Color"])
    return material


# --- main ------------------------------------------------------------------------------------------------


def main(pack: Path):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(pack / RIG_SOURCE))
    rig = next(o for o in bpy.data.objects if o.type == "ARMATURE")
    rig.animation_data_clear()
    mannequin = {o.name: o for o in bpy.data.objects if o.type == "MESH"}

    characters = sorted(set(FACE_SOURCES + HAIR_SOURCES + [SLIM_FACE_SOURCE, CLOSED_SKULL_SOURCE]))
    heads = {c: load_head_parts(pack, c) for c in characters}
    hair_colours = {c: hair_reference_colour(parts) for c, parts in heads.items()}

    atlas = Atlas()
    materials = {role: make_material(f"master_{role}") for role in (HAIR, SKIN, FIXED)}

    def prepared(copies, character):
        for copy in copies:
            assign_roles(copy, atlas, materials, hair_colours[character])
        return copies

    def parts_of(character, *kinds):
        return prepared([duplicate(p) for p in of_kind(heads[character], *kinds)], character)

    closed_skull = of_kind(heads[CLOSED_SKULL_SOURCE], "skull")[0]
    slim_face = of_kind(heads[SLIM_FACE_SOURCE], "skull")[0]
    skull = prepared(build_bald_skull(closed_skull, slim_face), SLIM_FACE_SOURCE)
    head_parts = [join(skull + parts_of(SLIM_FACE_SOURCE, "ear"), "Head")]
    for number, character in enumerate(FACE_SOURCES, start=1):
        head_parts.append(join(parts_of(character, "eye", "brow", "nose_mouth"), f"Face_{number}"))
        # Its own part, so a helmet can hide it together with the hair.
        if of_kind(heads[character], "facial_hair"):
            head_parts.append(join(parts_of(character, "facial_hair"), f"FacialHair_{number}"))
    for number, recipe in enumerate(FEMININE_FACES, start=len(FACE_SOURCES) + 1):
        head_parts.append(join(feminine_face(recipe, parts_of, slim_face, atlas, materials), f"Face_{number}"))
    for number, character in enumerate(HAIR_SOURCES, start=1):
        head_parts.append(join(parts_of(character, "hair"), f"Hair_{number}"))
    gear_parts = {}
    for part_name, source in GEAR_SOURCES.items():
        pieces = load_gear(pack, source)
        for piece in pieces:
            assign_roles(piece, atlas, materials, hair_colour=None)
        gear_parts[join(pieces, part_name)] = source.bone

    all_body_parts = BODY_PARTS + [part.feminine() for part in BODY_PARTS]
    built = [build_body_part(part, mannequin) for part in all_body_parts]
    body_parts = [obj for obj, _ in built]
    for obj in body_parts:
        paint_body_part(obj, atlas, materials)

    # Body armor is made per body, so it fits the female body's waist and bust too.
    armor_parts = {}
    boots = {"": [], FEMALE_SUFFIX: []}  # by body suffix: (boot, the leg it fits)
    for (torso, sections), part in zip(built, all_body_parts):
        if part.name.startswith("Body"):
            armor = build_stave_armor(sections, part.roundness, atlas, materials)
            armor.name = armor.data.name = STAVE_ARMOR + part.name.removeprefix("Body")
            armor_parts[armor] = torso
        elif part.name.startswith("Leg"):
            boots[part.name.removeprefix("LegLeft").removeprefix("LegRight")].append(
                (build_boot(sections, part.roundness, atlas, materials), torso))

    for obj in head_parts:
        rig_to_bone(obj, rig)
    for obj, bone in gear_parts.items():
        rig_to_bone(obj, rig, bone)
    for obj, part in zip(body_parts, all_body_parts):
        rig_like(obj, mannequin[part.source], rig)
    for armor, torso in armor_parts.items():
        rig_like(armor, torso, rig)
    # A boot is fitted and weighted per leg, but worn as a pair.
    for suffix, fitted in boots.items():
        for boot, leg in fitted:
            rig_like(boot, leg, rig)
        armor_parts[join([boot for boot, _ in fitted], NOVICE_BOOTS + suffix)] = None

    kept = set(head_parts + list(gear_parts) + body_parts + list(armor_parts) + [rig])
    for obj in list(bpy.data.objects):
        if obj not in kept:
            bpy.data.objects.remove(obj)

    atlas.finish_uvs(head_parts + list(gear_parts) + body_parts + list(armor_parts))
    baked = atlas.bake("master_parts")
    for material in materials.values():
        material.node_tree.nodes["Image Texture"].image = baked

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    bpy.ops.object.select_all(action="DESELECT")
    for obj in kept:
        obj.select_set(True)
    bpy.ops.export_scene.gltf(
        filepath=str(OUTPUT),
        export_format="GLB",
        use_selection=True,
        export_animations=False,
        export_skins=True,
        export_morph=False,
    )
    print(f"Wrote {OUTPUT} with {len(kept) - 1} parts and {len(atlas.cells)} atlas cells")


if __name__ == "__main__":
    main(Path(sys.argv[sys.argv.index("--") + 1]).expanduser())
