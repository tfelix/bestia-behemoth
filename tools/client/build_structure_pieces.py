"""Builds the models of the building pieces from Quaternius' Medieval Village MegaKit.

    python3 tools/client/build_structure_pieces.py

Reads bestia-assets/third_party/quaternius_medieval-village-megakit_standard and writes, next to each other in
clients/godot/src/Game/World/Prefabs/Pieces/:

- structure_pieces.glb, one mesh per piece, in the frame of StructurePieceVisual: the origin is the bottom centre of
  the piece's first cell, y is up, and the outside of a wall faces +x
- structure_pieces_albedo.webp and structure_pieces_normal.webp, the kit's textures as layers stacked on each other

Every mesh has one surface, so all pieces share one material. The second UV is the texture layer and the quarter of the
piece, which is what the weather reaches or not.
"""
import math
import struct
from pathlib import Path

from PIL import Image

from glb import GlbWriter, GltfFile
from raw_assets import raw_assets_root

REPO_ROOT = Path(__file__).resolve().parents[2]
KIT = raw_assets_root(REPO_ROOT) / "third_party" / "quaternius_medieval-village-megakit_standard" / "glTF"
OUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "World" / "Prefabs" / "Pieces"

# The order is the layer index. RoofShell and StructurePieceModels know it too.
PLASTER, WOOD, BRICK, TILES, GLASS = range(5)
LAYER_TEXTURES = ["T_Plaster", "T_WoodTrim", "T_Brick", "T_RoundTiles", None]
LAYER_SIZE = 1024
GLASS_COLOUR = (46, 62, 78)
FLAT_NORMAL = (128, 128, 255)

LAYER_OF_MATERIAL = {
    "MI_Plaster": PLASTER,
    "MI_WoodTrim": WOOD,
    "MI_Brick": BRICK,
    "MI_RockTrim": BRICK,
    "MI_WindowGlass": GLASS,
}

# The wood texture is a trim sheet: strips of v, with the grain along u.
LIGHT_WOOD = (0.02, 0.29)
DARK_WOOD = (0.33, 0.60)
IRON = (0.81, 0.93)
TEXTURE_REPEATS_PER_METRE = 0.5
PLANK_ROW = 0.5

STOREY = 3.0
SLAB_INSET = 0.01

# The kit's door is one metre wide. A doorway piece is open over its whole two metres, so the frame moves out until its
# posts stand on the piece's ends, and up until a body on a half-metre floor fits under it.
KIT_WALL_HOLE = (0.65, 2.15)
KIT_FRAME_OPENING = (0.56, 2.14)
DOOR_OPENING = (0.78, 2.50)
# Inwards, out of the way: a doorway never blocks a step.
OPEN_LEAF_ANGLE = math.radians(100)

# The kit's wall is two sheets of plaster with a beam along the top of each and nothing between them. A plank closes the
# gap just under the beams' tops. It falls inwards, so where two walls meet their planks meet in a mitre.
WALL_BACK, WALL_FRONT = -0.2, 0.0
TOP_PLANK_FRONT, TOP_PLANK_BACK = 3.11, 3.10
# As high as the beams that end at it.
POST_TOP = 3.125


class Model:
    """Triangles with a normal, a UV and a texture layer per corner, in metres, y up."""

    def __init__(self):
        self.corners = []

    def add_triangle(self, points, normal, uvs, layer):
        self.corners += [(p, normal, uv, layer) for p, uv in zip(points, uvs)]

    def add_quad(self, points, uvs, layer):
        """Corners counter-clockwise seen from the front."""
        normal = normalized(cross(subtract(points[1], points[0]), subtract(points[2], points[0])))
        self.add_triangle([points[0], points[1], points[2]], normal, [uvs[0], uvs[1], uvs[2]], layer)
        self.add_triangle([points[0], points[2], points[3]], normal, [uvs[0], uvs[2], uvs[3]], layer)

    def add_planks(self, start, along, across, length, width, strip=DARK_WOOD):
        """A face of planks: the grain runs `along`, rows are stacked `across`, the front is along x across."""
        rows = max(1, math.ceil(width / PLANK_ROW - 1e-6))
        for row in range(rows):
            low, high = row * width / rows, (row + 1) * width / rows
            v_low = strip[1]
            v_high = strip[1] - min(1.0, (high - low) / PLANK_ROW) * (strip[1] - strip[0])
            u_start = 0.37 * row
            u_end = u_start + length * TEXTURE_REPEATS_PER_METRE
            corner = lambda a, b: add(start, add(scaled(along, a), scaled(across, b)))
            self.add_quad(
                [corner(0, low), corner(length, low), corner(length, high), corner(0, high)],
                [(u_start, v_low), (u_end, v_low), (u_end, v_high), (u_start, v_high)], WOOD)

    def add_box(self, low, high, strip, grain):
        """A beam or board with its grain along the axis `grain` (0 to 2)."""
        size = subtract(high, low)
        for axis in range(3):
            others = [a for a in range(3) if a != axis]
            along = grain if grain in others else max(others, key=lambda a: size[a])
            across = next(a for a in others if a != along)
            for side in (0, 1):
                start = list(low)
                start[axis] = high[axis] if side else low[axis]
                along_vector, across_vector = unit(along), unit(across)
                # Turned round where the front would look into the box.
                if (cross(along_vector, across_vector)[axis] > 0) != bool(side):
                    start[along] = high[along]
                    along_vector = scaled(along_vector, -1)
                self.add_planks(tuple(start), along_vector, across_vector, size[along], size[across], strip)

    def add(self, other, move=lambda p: p, turn=lambda n: n):
        self.corners += [(move(p), turn(n), uv, layer) for p, n, uv, layer in other.corners]
        return self


def add(a, b):
    return tuple(x + y for x, y in zip(a, b))


def subtract(a, b):
    return tuple(x - y for x, y in zip(a, b))


def scaled(a, factor):
    return tuple(x * factor for x in a)


def cross(a, b):
    return a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]


def normalized(a):
    return scaled(a, 1 / math.sqrt(sum(x * x for x in a)))


def unit(axis):
    return tuple(1.0 if a == axis else 0.0 for a in range(3))


def turned_y(point, angle):
    """Counter-clockwise seen from above: +z goes to +x."""
    c, s = math.cos(angle), math.sin(angle)
    return point[0] * c + point[2] * s, point[1], point[2] * c - point[0] * s


def load_kit(name):
    kit = GltfFile(KIT / f"{name}.gltf")
    model = Model()
    for mesh in kit.document["meshes"]:
        for primitive in mesh["primitives"]:
            layer = LAYER_OF_MATERIAL[kit.document["materials"][primitive["material"]]["name"]]
            attributes = primitive["attributes"]
            positions, normals, uvs = (kit.read(attributes[a]) for a in ("POSITION", "NORMAL", "TEXCOORD_0"))
            model.corners += [(positions[i], normals[i], uvs[i], layer) for (i,) in kit.read(primitive["indices"])]

    return model


def closed(kit_wall):
    """Without a storey on top, or a wall beside it, the kit's wall can be looked into."""
    model = Model().add(kit_wall)
    depth = WALL_FRONT - WALL_BACK
    inwards = (0, (TOP_PLANK_BACK - TOP_PLANK_FRONT) / depth, -1)
    model.add_planks((-1, TOP_PLANK_FRONT, WALL_FRONT), unit(0), inwards, 2, depth, LIGHT_WOOD)

    side = lambda z, y: ((z - WALL_BACK) * TEXTURE_REPEATS_PER_METRE, 1 - y * TEXTURE_REPEATS_PER_METRE)
    for x, start, end in ((-1, WALL_BACK, WALL_FRONT), (1, WALL_FRONT, WALL_BACK)):
        corners = [(start, 0), (end, 0), (end, TOP_PLANK_BACK), (start, TOP_PLANK_BACK)]
        model.add_quad([(x, y, z) for z, y in corners], [side(z, y) for z, y in corners], PLASTER)

    return model


def as_wall(kit_model):
    """From the kit's frame, where a wall is centred on x and looks to +z, onto the x+ border of the two cells."""
    return Model().add(
        kit_model,
        move=lambda p: add(turned_y(p, math.pi / 2), (0.5, 0, 0.5)),
        turn=lambda n: turned_y(n, math.pi / 2))


def stretched(value, old, new, limit):
    """Moves the edge of an opening from `old` to `new`, and what lies between it and `limit` in proportion."""
    if value >= limit:
        return value
    if value <= old:
        return value * new / old
    return limit - (limit - value) * (limit - new) / (limit - old)


def wide_door_wall():
    hole = (DOOR_OPENING[0] + 0.09, DOOR_OPENING[1] + 0.03)

    def widen(p):
        x = math.copysign(stretched(abs(p[0]), KIT_WALL_HOLE[0], hole[0], 1.0), p[0])
        # Only the hole's own edge moves up: the brick base and the timber keep their height.
        y = hole[1] if KIT_WALL_HOLE[1] - 0.01 <= p[1] <= KIT_WALL_HOLE[1] + 0.06 else p[1]
        return x, y, p[2]

    return Model().add(load_kit("Wall_Plaster_Door_Flat"), move=widen)


def wide_door_frame():
    out = DOOR_OPENING[0] - KIT_FRAME_OPENING[0]
    up = DOOR_OPENING[1] - KIT_FRAME_OPENING[1]

    return Model().add(
        load_kit("DoorFrame_Flat_WoodDark"),
        move=lambda p: (p[0] + math.copysign(out, p[0]), p[1] + (up if p[1] > 1 else 0), p[2]))


def door_leaf():
    """Half of the double door, hinged at the origin and reaching along +x."""
    width, height, half_thick = DOOR_OPENING[0], DOOR_OPENING[1] - 0.04, 0.03
    leaf = Model()
    leaf.add_box((0, 0.04, -half_thick), (width, height, half_thick), DARK_WOOD, grain=1)
    for y in (0.35, 1.25, height - 0.4):
        leaf.add_box((0.03, y, -0.055), (width - 0.05, y + 0.14, 0.055), LIGHT_WOOD, grain=0)
        leaf.add_box((0, y + 0.045, -0.065), (width * 0.6, y + 0.095, 0.065), IRON, grain=0)

    return leaf


def doorway(leaf_angle):
    model = closed(wide_door_wall()).add(wide_door_frame())
    leaf = door_leaf()
    for side in (-1, 1):
        angle = leaf_angle if side < 0 else math.pi - leaf_angle
        model.add(
            leaf,
            move=lambda p: add(turned_y(p, angle), (side * DOOR_OPENING[0], 0, -0.12)),
            turn=lambda n: turned_y(n, angle))

    return as_wall(model)


def slab(thickness, planks, beam):
    """Two by two metres from the first cell's corner, planks on top and beams under it."""
    # Drawn in by a centimetre: a wall's plaster stands on the same border, and the edge would flicker through it.
    low, high = -0.5 + SLAB_INSET, 1.5 - SLAB_INSET
    size = high - low
    top = lambda p: (0.5 + p[0] * size / 2, p[1] + thickness - 0.01, 0.5 + p[2] * size / 2)
    model = Model().add(load_kit(planks), move=top)

    model.add_planks((low, beam, low), unit(0), unit(2), size, size, LIGHT_WOOD)
    for z in (0.0, 1.0):
        model.add_box((low, 0, z - 0.09), (high, beam, z + 0.09), DARK_WOOD, grain=0)

    for start, along in (
        ((low, beam, high), unit(0)), ((high, beam, high), scaled(unit(2), -1)),
        ((high, beam, low), scaled(unit(0), -1)), ((low, beam, low), unit(2)),
    ):
        model.add_planks(start, along, unit(1), size, thickness - beam, DARK_WOOD)

    return model


def stairs():
    """Six metres towards +x. Two steps to a cell, so they follow the half metre a body rises per cell."""
    steps, run, rise = 12, 0.5, STOREY / 12
    left, right, back = -0.46, 0.46, 5.5
    model = Model()

    for step in range(steps):
        x, top = -0.5 + step * run, (step + 1) * rise
        model.add_planks((x, top - rise, left), unit(2), unit(1), right - left, rise, DARK_WOOD)
        model.add_box((x - 0.04, top - 0.05, -0.5), (x + run, top, 0.5), LIGHT_WOOD, grain=2)

    # The sides, a row of planks to every half metre: whole under the steps above it, half under the one beside it.
    for row in range(steps // 2):
        y = row * PLANK_ROW
        for x_from, x_to, height in ((float(row), back, PLANK_ROW), (row - 0.5, float(row), rise)):
            model.add_planks((x_from, y, right), unit(0), unit(1), x_to - x_from, height, DARK_WOOD)
            model.add_planks((x_to, y, left), scaled(unit(0), -1), unit(1), x_to - x_from, height, DARK_WOOD)

    model.add_planks((back, 0, right), scaled(unit(2), -1), unit(1), right - left, STOREY, DARK_WOOD)

    return model


def windowed_wall():
    return as_wall(closed(load_kit("Wall_Plaster_Window_Wide_Flat2")).add(load_kit("Window_Wide_Flat1")))


def build_models():
    return {
        "wall": as_wall(closed(load_kit("Wall_Plaster_Straight"))),
        "wall_window": windowed_wall(),
        "doorway": doorway(OPEN_LEAF_ANGLE),
        "doorway_shut": doorway(leaf_angle=0),
        "floor": slab(0.5, "Floor_WoodDark", beam=0.14),
        "roof": slab(0.25, "Floor_WoodLight", beam=0.1),
        "stairs": stairs(),
        # Stands where walls meet or end, centred on the corner between four cells.
        "post": Model().add(load_kit("Corner_Exterior_Wood"), move=lambda p: (p[0], POST_TOP if p[1] > 1 else p[1], p[2])),
    }


# Where the x+ and the z+ half of a piece begin: between the two faces of a wall, and between its two cells.
WALL_MIDDLE = (0.4, 0.5)
MIDDLES = {
    "wall": WALL_MIDDLE, "wall_window": WALL_MIDDLE, "doorway": WALL_MIDDLE, "doorway_shut": WALL_MIDDLE,
    "floor": (0.5, 0.5), "roof": (0.5, 0.5), "stairs": (2.5, 0.0), "post": (0.0, 0.0)}


def quarter_of(name, position):
    """PieceSky.CellOfQuarter says which cell each of them belongs to."""
    middle_x, middle_z = MIDDLES[name]
    return (position[0] > middle_x) + 2 * (position[2] > middle_z)


def write_glb(models, path):
    glb = GlbWriter("build_structure_pieces.py")
    for name, model in models.items():
        index_of, vertices, indices = {}, [], []
        for position, normal, uv, layer in model.corners:
            vertex = tuple(round(x, 5) for x in (*position, *normal, *uv, layer, quarter_of(name, position)))
            if vertex not in index_of:
                index_of[vertex] = len(vertices)
                vertices.append(vertex)
            indices.append(index_of[vertex])

        attributes = {
            "POSITION": glb.store_vertices([struct.unpack("<3f", struct.pack("<3f", *v[0:3])) for v in vertices], bounds=True),
            "NORMAL": glb.store_vertices([v[3:6] for v in vertices]),
            "TEXCOORD_0": glb.store_vertices([v[6:8] for v in vertices]),
            "TEXCOORD_1": glb.store_vertices([v[8:10] for v in vertices]),
        }
        glb.add_mesh(name, [{"attributes": attributes, "indices": glb.store_indices(indices)}])
        print(f"{name:12s} {len(indices) // 3:4d} triangles {len(vertices):4d} vertices")

    glb.write(path)


def write_layers(kind, plain_colour, path):
    sheet = Image.new("RGB", (LAYER_SIZE, LAYER_SIZE * len(LAYER_TEXTURES)), plain_colour)
    for layer, texture in enumerate(LAYER_TEXTURES):
        if texture is not None:
            image = Image.open(KIT / f"{texture}_{kind}.png").convert("RGB")
            sheet.paste(image.resize((LAYER_SIZE, LAYER_SIZE), Image.LANCZOS), (0, layer * LAYER_SIZE))
    sheet.save(path, quality=90, method=6)
    print(f"{path.name} {path.stat().st_size // 1024} KiB")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    write_glb(build_models(), OUT / "structure_pieces.glb")
    write_layers("BaseColor", GLASS_COLOUR, OUT / "structure_pieces_albedo.webp")
    write_layers("Normal", FLAT_NORMAL, OUT / "structure_pieces_normal.webp")


if __name__ == "__main__":
    main()
