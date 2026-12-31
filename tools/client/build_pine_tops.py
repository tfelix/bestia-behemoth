"""Closes the top of each pine: a cap of leaf cards that meet in one point, over a solid core.

    python tools/client/build_pine_tops.py

The pack hangs the topmost cards above the end of the trunk, where they touch neither it nor each other, and a
camera looking down sees the bare trunk between them. Rewrites Pine_1 to Pine_5 in
clients/godot/src/Game/Terrain/Trees/ in place. A second run replaces the cap of the first.
"""
import json
import math
import random
import struct
from pathlib import Path

from glb import GltfFile

REPO_ROOT = Path(__file__).resolve().parents[2]
TREES = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "Terrain" / "Trees"
PINES = ("Pine_1", "Pine_2", "Pine_3", "Pine_4", "Pine_5")

# tree.gdshader reads the part a vertex belongs to off its U.
BARK_FROM_U = 3.0
CORE_BELOW_U = -2.0
CORE_UV = (-3.0, 0.5)
WHITE = (1.0, 1.0, 1.0, 1.0)

# A floating card shorter than this is dropped for the cap, which has to be shorter too so that a second run finds
# it. A longer one belongs to the tier below and is lowered onto the trunk instead.
SHORT_CARD = 1.2
LOWERED_ROOT = 0.05

CAP_CARDS = 5
CAP_APEX = 0.2  # above the end of the trunk, in metres like the rest
CAP_RADIUS = 0.74
CAP_DROP = 0.78
CAP_CARD_HALF_ANGLE = math.radians(62)
# The sides of a card lie further in than its middle, so neighbours cross in a valley instead of lying in one plane.
CAP_SIDE_RADIUS = 0.82

# Where a card's root is on Leaf_Pine.png. Its end is at V 0.
ROOT_UV = (0.5, 1.0)

# V along the card and how far U reaches to each side of its middle. The leaf is narrow at its root, so the upper
# rows stay inside its opaque part: that is what keeps the cap closed around the apex.
CAP_ROWS = ((0.8, 0.08), (0.7, 0.18), (0.6, 0.25), (0.45, 0.33), (0.22, 0.33), (0.0, 0.33))
CAP_ROOT_V = 0.9

CORE_SIDES = 6
# Depth below the end of the trunk and radius of each ring.
CORE_RINGS = ((0.12, 0.1), (0.6, 0.17), (1.15, 0.24))
CORE_APEX_DEPTH = 0.05


def add(a, b):
    return tuple(x + y for x, y in zip(a, b))


def sub(a, b):
    return tuple(x - y for x, y in zip(a, b))


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def unit(a):
    length = math.hypot(*a)
    return tuple(x / length for x in a) if length > 1e-9 else (0.0, 1.0, 0.0)


class Tree:
    """One pine as vertex rows (position, normal, uv, colour) and triangles. Y is up."""

    def __init__(self, path):
        self.path = path
        self.gltf = GltfFile(path)
        primitive = self.gltf.document["meshes"][0]["primitives"][0]
        attributes = primitive["attributes"]
        self.accessors = [attributes[name] for name in ("POSITION", "NORMAL", "TEXCOORD_0", "COLOR_0")]
        self.accessors.append(primitive["indices"])
        self.vertices = list(zip(*(self.gltf.read(index) for index in self.accessors[:4])))
        indices = [row[0] for row in self.gltf.read(self.accessors[4])]
        self.triangles = list(zip(indices[::3], indices[1::3], indices[2::3]))

    def position(self, vertex):
        return self.vertices[vertex][0]

    def u(self, triangle):
        return self.vertices[triangle[0]][2][0]

    def leaf_cards(self):
        return self.pieces([t for t in self.triangles if CORE_BELOW_U <= self.u(t) <= BARK_FROM_U])

    def pieces(self, triangles):
        """The triangles, grouped by what hangs together."""
        parent = {}

        def root(key):
            while parent.setdefault(key, key) != key:
                key = parent[key]
            return key

        # Joined by place rather than by index, because the glTF splits vertices where normals differ.
        def place(vertex):
            return tuple(round(x, 4) for x in self.position(vertex))

        for a, b, c in triangles:
            parent[root(place(b))] = root(place(a))
            parent[root(place(c))] = root(place(a))
        pieces = {}
        for triangle in triangles:
            pieces.setdefault(root(place(triangle[0])), []).append(triangle)
        return list(pieces.values())

    def trunk_line(self, ring_height=0.15, ring_gap=0.25, reach=0.45):
        """The middle of the trunk from its end down, one point per ring of its vertices."""
        def places(piece):
            return {self.position(v) for t in piece for v in t}

        def height(piece):
            heights = [p[1] for p in places(piece)]
            return max(heights) - min(heights)

        trunk = places(max(self.pieces([t for t in self.triangles if self.u(t) > BARK_FROM_U]), key=height))
        line = [max(trunk, key=lambda p: p[1])]
        while True:
            x, y, z = line[-1]
            lower = [p for p in trunk if p[1] < y - ring_gap and math.hypot(p[0] - x, p[2] - z) < reach]
            if not lower:
                return line
            top = max(p[1] for p in lower)
            ring = [p for p in lower if p[1] > top - ring_height]
            line.append(tuple(sum(axis) / len(ring) for axis in zip(*ring)))

    def remove(self, triangles):
        gone = set(triangles)
        self.triangles = [t for t in self.triangles if t not in gone]
        used = sorted({v for t in self.triangles for v in t})
        moved = {old: new for new, old in enumerate(used)}
        self.vertices = [self.vertices[v] for v in used]
        self.triangles = [tuple(moved[v] for v in t) for t in self.triangles]

    def lower(self, card, by):
        for vertex in {v for t in card for v in t}:
            (x, y, z), *rest = self.vertices[vertex]
            self.vertices[vertex] = ((x, y - by, z), *rest)

    def append(self, places, uvs, triangles):
        """Adds a smooth shaded piece."""
        normals = [(0.0, 0.0, 0.0)] * len(places)
        for a, b, c in triangles:
            face = cross(sub(places[b], places[a]), sub(places[c], places[a]))
            for vertex in (a, b, c):
                normals[vertex] = add(normals[vertex], face)
        first = len(self.vertices)
        self.vertices += [(p, unit(n), uv, WHITE) for p, n, uv in zip(places, normals, uvs)]
        self.triangles += [tuple(first + v for v in t) for t in triangles]

    def write(self):
        document = self.gltf.document
        columns = list(zip(*self.vertices))
        chunks = [struct.pack(f"<{sum(map(len, rows))}f", *(x for row in rows for x in row)) for rows in columns[:3]]
        colours = [round(x * 65535) for row in columns[3] for x in row]
        chunks.append(struct.pack(f"<{len(colours)}H", *colours))
        chunks.append(struct.pack(f"<{3 * len(self.triangles)}H", *(v for t in self.triangles for v in t)))

        data = b""
        for index, chunk in zip(self.accessors, chunks):
            accessor = document["accessors"][index]
            accessor["count"] = 3 * len(self.triangles) if accessor["type"] == "SCALAR" else len(self.vertices)
            view = document["bufferViews"][accessor["bufferView"]]
            view["byteOffset"], view["byteLength"] = len(data), len(chunk)
            data += chunk + b"\0" * (-len(chunk) % 4)
        position = document["accessors"][self.accessors[0]]
        position["min"] = [min(axis) for axis in zip(*columns[0])]
        position["max"] = [max(axis) for axis in zip(*columns[0])]
        document["buffers"][0]["byteLength"] = len(data)

        self.path.with_suffix(".bin").write_bytes(data)
        text = json.dumps(document, indent="\t", separators=(",", ":"))
        self.path.write_text(text + "\n", encoding="utf-8", newline="\n")


def clear_top(tree, tip):
    """Drops or lowers every card that hangs above the end of the trunk."""
    dropped, lowered = [], 0
    for card in tree.leaf_cards():
        vertices = {v for t in card for v in t}
        root = min(vertices, key=lambda v: math.dist(tree.vertices[v][2], ROOT_UV))
        length = max(math.dist(tree.position(root), tree.position(v)) for v in vertices)
        above = tree.position(root)[1] - tip[1]
        if above <= 0.0:
            continue
        if length < SHORT_CARD:
            dropped += card
        else:
            tree.lower(card, above + LOWERED_ROOT)
            lowered += 1
    dropped += [t for t in tree.triangles if tree.u(t) < CORE_BELOW_U]
    tree.remove(dropped)
    return lowered


def trunk_at(line, depth):
    """The middle of the trunk `depth` below its end."""
    y = line[0][1] - depth
    for above, below in zip(line, line[1:]):
        if below[1] <= y <= above[1]:
            share = (above[1] - y) / (above[1] - below[1])
            return tuple(a + share * (b - a) for a, b in zip(above, below))
    return line[0]


def frame(axis):
    side = unit(cross(axis, (0.0, 0.0, 1.0)))
    return side, cross(side, axis)


def around(apex, axis, angle, radius, depth):
    side, front = frame(axis)
    return tuple(apex[i] + radius * (math.cos(angle) * side[i] + math.sin(angle) * front[i]) - depth * axis[i]
                 for i in range(3))


def add_cap(tree, apex, axis, rng):
    turn = rng.uniform(0, math.tau)
    for i in range(CAP_CARDS):
        middle = turn + math.tau * i / CAP_CARDS + rng.uniform(-0.1, 0.1)
        size = (1.0 if i % 2 else 0.86) * rng.uniform(0.95, 1.03)
        places, uvs = [apex], [(0.5, CAP_ROOT_V)]
        for v, reach in CAP_ROWS:
            t = 1 - v / CAP_ROOT_V
            # Steep at the apex and flaring towards the end, as the tiers below hang.
            radius = size * CAP_RADIUS * (0.5 * t + 0.5 * t * t)
            depth = size * CAP_DROP * (1.3 * t - 0.3 * t * t)
            for side in (-1, 0, 1):
                angle = middle + side * CAP_CARD_HALF_ANGLE
                places.append(around(apex, axis, angle, radius * (CAP_SIDE_RADIUS if side else 1.0), depth))
                uvs.append((0.5 + side * reach, v))
        triangles = [(0, 2, 1), (0, 3, 2)]
        for row in range(len(CAP_ROWS) - 1):
            for column in (0, 1):
                a = 1 + 3 * row + column
                triangles += [(a, a + 1, a + 4), (a, a + 4, a + 3)]
        tree.append(places, uvs, triangles)


def add_core(tree, apex, axis, trunk):
    """A tube around the end of the trunk, in the shader's inner crown colour."""
    places = [around(apex, axis, 0.0, 0.0, CORE_APEX_DEPTH)]
    for depth, radius in CORE_RINGS:
        middle = trunk_at(trunk, depth)
        places += [around(middle, axis, math.tau * i / CORE_SIDES, radius, 0.0) for i in range(CORE_SIDES)]
    triangles = []
    for i in range(CORE_SIDES):
        j = (i + 1) % CORE_SIDES
        triangles.append((0, 1 + j, 1 + i))
        for ring in range(len(CORE_RINGS) - 1):
            a, b = 1 + ring * CORE_SIDES + i, 1 + ring * CORE_SIDES + j
            triangles += [(a, b, b + CORE_SIDES), (a, b + CORE_SIDES, a + CORE_SIDES)]
    tree.append(places, [CORE_UV] * len(places), triangles)


def close_top(name):
    tree = Tree(TREES / f"{name}.gltf")
    before = len(tree.triangles)
    trunk = tree.trunk_line()
    tip = trunk[0]
    # Half way between the lean of the trunk and upright, so a bent trunk does not lay the cap on its side.
    axis = unit(add(unit(sub(tip, trunk_at(trunk, CAP_DROP))), (0.0, 1.0, 0.0)))
    lowered = clear_top(tree, tip)
    apex = tuple(tip[i] + CAP_APEX * axis[i] for i in range(3))
    add_core(tree, apex, axis, trunk)
    add_cap(tree, apex, axis, random.Random(name))
    tree.write()
    print(f"{name}: {before} -> {len(tree.triangles)} triangles, {lowered} cards lowered")


if __name__ == "__main__":
    for pine in PINES:
        close_top(pine)
