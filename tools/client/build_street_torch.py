"""Builds the low poly street torch, a stone and wood brazier post that lights a town.

    blender -b --factory-startup --python tools/client/build_street_torch.py

Writes street_torch.glb and street_torch_albedo.png to clients/godot/src/Game/World/Fixtures/StreetTorch/. The
shapes are measured off a concept image and scaled to 2.2 m from the feet to the rim. The bowl holds cold coal: fire
is the scene's job, not the model's.
"""
import math
import sys
from pathlib import Path

from mathutils import Vector

sys.path.insert(0, str(Path(__file__).resolve().parent))
from propkit import BRONZE, COAL, FIXTURES, STONE, WOOD, Prop, finish  # noqa: E402

NAME = "street_torch"


def base(p):
    for side in p.own_sides[::2]:
        foot(p, side)
    p.lathe([(0.30, 0.0), (0.325, 0.14)], STONE, 0.004, tint=0.72)
    p.ring_of_blocks(0.28, 0.386, 0.366, 0.125, 0.305, 0.016, chips=(0, 2, 3))
    p.ring_of_blocks(0.14, 0.318, 0.228, 0.285, 0.41, 0.013, chips=(1, 3))


def foot(p, side):
    def ring(half_width, outer, z):
        return [p.on_side(side, outer, -half_width, z), p.on_side(side, outer, half_width, z),
                p.on_side(side, 0.27, half_width, z), p.on_side(side, 0.27, -half_width, z)]
    p.block(ring(0.095, 0.435, 0.0) + ring(0.080, 0.405, 0.15), STONE, 0.013, p.out(side), chips=1,
            cut_ends=True)


def post(p):
    p.lathe([(0.166, 0.39), (0.161, 0.56), (0.153, 0.76), (0.145, 0.97), (0.135, 1.2), (0.123, 1.45)],
            WOOD, 0.009, wobble=0.9)
    p.lathe([(0.118, 1.56), (0.123, 1.66), (0.144, 1.765), (0.182, 1.84), (0.226, 1.885)], WOOD, 0.008, wobble=0.5)
    p.lathe([(0.190, 1.866), (0.262, 1.876), (0.262, 1.906), (0.250, 1.917)], WOOD, 0.007, tint=0.82)


def collar(p):
    p.lathe([(0.112, 1.425), (0.141, 1.432), (0.147, 1.442), (0.147, 1.566), (0.137, 1.577), (0.112, 1.580)],
            BRONZE, 0.008)
    emblem(p, side=0, centre_z=1.475, wall=0.140)


def emblem(p, side, centre_z, wall):
    """A diamond plate with a raised rim and a faceted stud."""
    half_width, half_height = 0.064, 0.118
    # Size, how far it stands out, and its size in the texture, where the plate's flank needs room of its own.
    # The flank starts inside the post: the plate is taller than the collar and must not float in front of the wood.
    steps = [(1.0, -0.024, 1.78), (1.0, 0.020, 1.0), (0.90, 0.028, 0.90), (0.68, 0.028, 0.68), (0.60, 0.018, 0.58),
             (0.42, 0.018, 0.42)]
    ways = [(0, -1), (1, 0), (0, 1), (-1, 0)]

    def corner(step, i):
        size, depth, flat_size = step
        x, y = ways[i % 4][0] * half_width, ways[i % 4][1] * half_height
        return p.on_side(side, wall + depth, x * size, centre_z + y * size), (x * flat_size, y * flat_size)

    out, chart = p.out(side), p.new_chart()
    for lower, upper in zip(steps, steps[1:]):
        for i in range(4):
            corners = [corner(lower, i), corner(lower, i + 1), corner(upper, i + 1), corner(upper, i)]
            sideways = corners[0][0] + corners[1][0] - 2 * p.on_side(side, wall + lower[1], 0, centre_z)
            is_flank = lower is steps[0]
            p.face([c for c, _ in corners], [uv for _, uv in corners], BRONZE, sideways if is_flank else out, chart,
                   tint=1.2)
    tip = p.on_side(side, wall + 0.042, 0, centre_z)
    for i in range(4):
        corners = [corner(steps[-1], i), corner(steps[-1], i + 1), (tip, (0, 0))]
        p.face([c for c, _ in corners], [uv for _, uv in corners], BRONZE, out, chart, tint=1.2)


def bowl(p):
    chart = p.new_chart()
    for side in p.own_sides:
        cup_side(p, side, chart)
    p.lathe([(0.225, 1.905), (0.252, 1.912)], STONE, 0.004, tint=0.8)
    p.ring_of_blocks(0.292, 0.376, 0.390, 2.070, 2.200, 0.014, chips=(0, 1, 2, 2))

    wall_r, low_r, wall_z, floor_z = 0.300, 0.27, 2.12, 2.085
    for side in p.own_sides:
        a, c = p.half_side(wall_r), p.half_side(low_r)
        low = [p.on_side(side, low_r, c, floor_z), p.on_side(side, low_r, -c, floor_z)]
        p.hollow([p.on_side(side, wall_r, -a, wall_z), p.on_side(side, wall_r, a, wall_z)] + low, -p.out(side))
        p.hollow(low + [Vector((0, 0, floor_z))], Vector((0, 0, 1)))


def cup_side(p, side, chart):
    """One sloped side of the cup, with a three-cornered air hole."""
    low_z, high_z, low_r, high_r = 1.912, 2.078, 0.252, 0.366
    slope = math.hypot(high_z - low_z, high_r - low_r)
    out = (p.out(side) * (high_z - low_z) + Vector((0, 0, low_r - high_r))).normalized()
    low, high = p.half_side(low_r), p.half_side(high_r)

    def at(along, up, depth=0.0):
        point = p.on_side(side, low_r + (high_r - low_r) * up, along, low_z + (high_z - low_z) * up) - out * depth
        return point, (side * 2 * high + along, up * slope)

    def hole(grow, depth):
        return [at(-0.062 - grow, 0.80 + grow * 3, depth), at(0.062 + grow, 0.80 + grow * 3, depth),
                at(0, 0.16 - grow * 8, depth)]

    def stone(*corners):
        p.face([c for c, _ in corners], [uv for _, uv in corners], STONE, out, chart)

    top_left, top_right, low_right, low_left = at(-high, 1), at(high, 1), at(low, 0), at(-low, 0)
    rim, lip, floor = hole(0.010, 0), hole(0, 0.006), hole(-0.004, 0.045)
    stone(top_left, top_right, rim[1], rim[0])
    stone(top_right, low_right, rim[2], rim[1])
    stone(low_left, top_left, rim[0], rim[2])
    stone(low_right, low_left, rim[2])

    middle = sum((c for c, _ in lip), Vector()) / 3
    for i in range(3):
        j = (i + 1) % 3
        stone(rim[i], rim[j], lip[j], lip[i])
        p.hollow([lip[i][0], lip[j][0], floor[j][0], floor[i][0]], middle - (lip[i][0] + lip[j][0]) / 2)
    p.hollow([c for c, _ in floor], out)


def coals(p):
    """Rings round the middle, a little higher towards it."""
    spots = []
    for radius, count, start in ((0.105, 6, 0), (0.205, 11, 0.5), (0.0, 1, 0)):
        for i in range(count):
            angle = 2 * math.pi * (i + start) / count + p.random.uniform(-0.12, 0.12)
            spots.append(Vector((radius * math.cos(angle), radius * math.sin(angle), 2.122 - radius * 0.14)))
    p.lumps(spots, COAL, size=0.064)


def main():
    p = Prop(NAME)
    base(p)
    post(p)
    collar(p)
    bowl(p)
    coals(p)
    return finish(p, FIXTURES / "StreetTorch")


if __name__ == "__main__":
    main()
