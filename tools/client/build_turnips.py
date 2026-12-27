"""Builds the turnips on the intro's field: one in the ground, one pulled out, and one pulled out and bitten.

    python3 tools/client/build_turnips.py

Writes clients/godot/src/Intro/Field/turnips.glb with one mesh each, coloured per vertex, which turnip.tres shows. Y is up and the origin lies
where the leaves leave the bulb, and on the ground for the planted one.
"""
import math
import random
from pathlib import Path

from glb import GlbWriter

REPO_ROOT = Path(__file__).resolve().parents[2]
TARGET = REPO_ROOT / "clients" / "godot" / "src" / "Intro" / "Field" / "turnips.glb"

# Three times a real one, or nobody would see them from the game's camera.
RADIUS = 0.17
HEIGHT = 0.145
TAIL = 0.16

PURPLE, CREAM, EARTH = (0.50, 0.12, 0.34), (0.90, 0.80, 0.66), (0.33, 0.21, 0.13)  # sRGB, as all colours here
FLESH, RIND = (0.97, 0.93, 0.80), (0.86, 0.72, 0.62)
LEAF, LEAF_RIB, STALK = (0.27, 0.47, 0.16), (0.52, 0.66, 0.30), (0.66, 0.70, 0.42)

# Mouthfuls out of the side of the bulb: centre and radius, in bulb radii. The small ones are the marks of the teeth.
BITES = [((1.05, 0.30, 0.0), 0.62), ((0.80, 0.55, 0.60), 0.50), ((0.95, -0.15, 0.42), 0.42)]
TEETH = [((0.62 + 0.05 * i, 0.72 - 0.17 * i, -0.52 + 0.06 * i), 0.17) for i in range(4)]


def linear(colour):
    return tuple(c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in colour)


def mix(a, b, t):
    t = min(max(t, 0.0), 1.0)
    return tuple(x + (y - x) * t for x, y in zip(a, b))


class Mesh:
    def __init__(self):
        self.positions, self.colours, self.normals, self.triangles = [], [], [], []

    def vertex(self, position, colour):
        self.positions.append(position)
        self.colours.append(linear(colour))
        self.normals.append([0.0, 0.0, 0.0])
        return len(self.positions) - 1

    def triangle(self, a, b, c):
        p, q, r = (self.positions[i] for i in (a, b, c))
        u, v = [y - x for x, y in zip(p, q)], [y - x for x, y in zip(p, r)]
        normal = (u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
        if math.hypot(*normal) < 1e-12:
            return
        self.triangles += [a, b, c]
        for i in (a, b, c):
            self.normals[i] = [n + m for n, m in zip(self.normals[i], normal)]

    def store(self, writer, name):
        normals = [tuple(x / (math.hypot(*n) or 1.0) for x in n) for n in self.normals]
        writer.add_mesh(name, [{
            "attributes": {
                "POSITION": writer.store_vertices(self.positions, bounds=True),
                "NORMAL": writer.store_vertices(normals),
                "COLOR_0": writer.store_vertices(self.colours),
            },
            "indices": writer.store_indices(self.triangles),
        }])


def bulb_radius(polar):
    """How far the skin is from the bulb's middle, from 0 at the leaves to pi at the tail."""
    bulb = 1.0 / math.hypot(math.sin(polar) / RADIUS, math.cos(polar) / HEIGHT)
    dimple = 0.02 * math.exp(-(polar / 0.35) ** 2)
    tail = TAIL * math.exp(-((math.pi - polar) / 0.16) ** 2)
    shoulder = 0.03 * math.exp(-((math.pi - polar) / 0.55) ** 2)
    return bulb - dimple + tail + shoulder


def distance_to_bite(direction, bites):
    """How far along a direction from the bulb's middle the first bite begins."""
    nearest = math.inf
    for centre, radius in bites:
        centre, radius = [c * RADIUS for c in centre], radius * RADIUS
        along = sum(c * d for c, d in zip(centre, direction))
        inside = along * along - sum(c * c for c in centre) + radius * radius
        if inside > 0.0 and along > 0.0:
            nearest = min(nearest, along - math.sqrt(inside))
    return nearest


def add_bulb(mesh, sides, rings, middle_y, bites=(), until=math.pi, rng=random.Random(4)):
    ragged = [rng.uniform(-0.12, 0.12) for _ in range(sides)]
    skin, flesh, is_bitten = [], [], []
    for ring in range(rings + 1):
        polar = until * ring / rings
        for side in range(sides):
            turn = math.tau * side / sides
            direction = (math.sin(polar) * math.cos(turn), math.cos(polar), math.sin(polar) * math.sin(turn))
            whole = bulb_radius(polar)
            left = min(whole, distance_to_bite(direction, bites))
            at = tuple(left * d + (middle_y if axis == 1 else 0.0) for axis, d in enumerate(direction))
            purple = mix(PURPLE, CREAM, (polar - 1.45 + ragged[side]) / 0.35)
            skin.append(mesh.vertex(at, mix(purple, EARTH, (polar - 2.2) / 1.1 * 0.7)))
            is_bitten.append(left < whole - 1e-6)
            if bites:
                flesh.append(mesh.vertex(at, mix(RIND, FLESH, (whole - left) / 0.018)))

    for ring in range(rings):
        for side in range(sides):
            a, b = ring * sides + side, ring * sides + (side + 1) % sides
            c, d = a + sides, b + sides
            for corners in ((a, b, d), (a, d, c)):
                surface = flesh if bites and sum(is_bitten[i] for i in corners) >= 2 else skin
                mesh.triangle(*(surface[i] for i in corners))


def add_leaves(mesh, count, length, lift, foot_y, seed):
    """Leaves in a rosette. lift is how steeply they rise, from 0, which lies flat, to 1."""
    rng = random.Random(seed)
    for leaf in range(count):
        turn = math.tau * (leaf + rng.uniform(-0.25, 0.25)) / count
        out, side = (math.cos(turn), math.sin(turn)), (-math.sin(turn), math.cos(turn))
        reach, rise = length * rng.uniform(0.8, 1.15), lift * rng.uniform(0.8, 1.1)
        rows = []
        steps = 9
        for step in range(steps + 1):
            t = step / steps
            along = reach * (0.34 * t + 0.42 * t * t)
            height = foot_y + reach * rise * (1.45 * t - 0.75 * t * t * t)
            blade = max(0.0, (t - 0.28) / 0.72)
            width = 0.008 + 0.13 * reach * math.sin(math.pi * blade ** 0.75) * (1.0 + 0.22 * (step % 2)) if blade else 0.008
            fold = 0.25 * width
            row = []
            for across, colour in ((-1, LEAF), (0, LEAF_RIB if blade else STALK), (1, LEAF)):
                at = (out[0] * along + side[0] * across * width, height + abs(across) * fold,
                      out[1] * along + side[1] * across * width)
                shade = mix(colour if blade else STALK, (0.16, 0.30, 0.10), 0.35 * (1.0 - t) if blade else 0.0)
                row.append(mesh.vertex(at, shade))
            rows.append(row)
        for low, high in zip(rows, rows[1:]):
            for i in (0, 1):
                mesh.triangle(low[i], high[i], high[i + 1])
                mesh.triangle(low[i], high[i + 1], low[i + 1])


def main():
    writer = GlbWriter("build_turnips.py")
    planted = Mesh()
    # The shoulders look out of the earth, the rest is in it and not drawn.
    add_bulb(planted, sides=18, rings=8, middle_y=-0.055, until=1.9)
    add_leaves(planted, count=7, length=0.46, lift=0.95, foot_y=HEIGHT - 0.085, seed=2)
    planted.store(writer, "Planted")

    pulled = Mesh()
    add_bulb(pulled, sides=20, rings=20, middle_y=-HEIGHT + 0.02)
    add_leaves(pulled, count=7, length=0.40, lift=1.0, foot_y=0.0, seed=5)
    pulled.store(writer, "Pulled")

    bitten = Mesh()
    add_bulb(bitten, sides=44, rings=44, middle_y=-HEIGHT + 0.02, bites=BITES + TEETH)
    add_leaves(bitten, count=6, length=0.36, lift=1.0, foot_y=0.0, seed=8)
    bitten.store(writer, "Bitten")

    TARGET.parent.mkdir(parents=True, exist_ok=True)
    writer.write(TARGET)


if __name__ == "__main__":
    main()
