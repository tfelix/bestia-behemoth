"""Builds the clips of a master lying down in the bed of build_furniture.py.

    python3 tools/client/build_bed_clips.py

Writes clients/godot/src/Game/World/Props/Bed/bed_clips.tres, an animation library both bodies play. The body stands
beside the bed on its +x side with its back to it, sits down on the edge, swings its legs up and lies back. Standing up
is the way back.

The clips are put together from the body's own ones, so change BODY_CLIPS or the timing below rather than the keys.
"""
import math
from pathlib import Path

from glb import GltfFile

REPO_ROOT = Path(__file__).resolve().parents[2]
SRC = REPO_ROOT / "clients" / "godot" / "src"
OUT = SRC / "Game" / "World" / "Props" / "Bed" / "bed_clips.tres"
# The female body has the same skeleton and turns its bones the same way.
BODY = SRC / "Game" / "Master" / "MaleBody" / "male_body.glb"

FPS = 15
SIT_SECONDS = 1.1
SWING_SECONDS = 0.9
LIE_BACK_SECONDS = 0.8
BREATH_SECONDS = 4.0
BREATH_DEGREES = {"spine": -0.7, "chest": -0.9, "head": 1.4}

# From the middle of the bed to where the body stands, as the LieSpot of Bed.tscn.
SPOT_TO_MIDDLE = 1.02
# How deep the mattress lets the body sink in is part of it: the cloth's top is at 0.55.
LYING_HEIGHT = 0.47
# LayToIdle starts flat on the back and gets up; here it is propped on an arm with the knees bent.
PROPPED_AT = 0.42
# The legs have to clear the rail while the body turns.
LEG_LIFT_DEGREES = 35
# The pillow is thicker than the body's own clip expects.
PILLOW_DEGREES = {"chest": 8, "head": 5}

BODY_CLIPS = ("Sitting_Enter", "Sitting_Exit", "LayToIdle")


def product(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (
        aw * bx + ax * bw + ay * bz - az * by,
        aw * by - ax * bz + ay * bw + az * bx,
        aw * bz + ax * by - ay * bx + az * bw,
        aw * bw - ax * bx - ay * by - az * bz)


def about(axis, degrees):
    half = math.radians(degrees) / 2
    return tuple(math.sin(half) if i == "xyz".index(axis) else 0.0 for i in range(3)) + (math.cos(half),)


def slerp(a, b, weight):
    dot = sum(x * y for x, y in zip(a, b))
    if dot < 0:
        b, dot = tuple(-x for x in b), -dot
    if dot > 0.9995:
        mixed = lerp(a, b, weight)
    else:
        angle = math.acos(dot)
        mixed = tuple(
            (math.sin((1 - weight) * angle) * x + math.sin(weight * angle) * y) / math.sin(angle) for x, y in zip(a, b))
    length = math.sqrt(sum(x * x for x in mixed))
    return tuple(x / length for x in mixed)


def lerp(a, b, weight):
    return tuple(x + (y - x) * weight for x, y in zip(a, b))


def smooth(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


class Pose:
    """The turn of every bone in its parent's frame, and where the hips are."""

    def __init__(self, turns, hips):
        self.turns = turns
        self.hips = hips

    def towards(self, other, weight):
        turns = {bone: slerp(turn, other.turns[bone], weight) for bone, turn in self.turns.items()}
        return Pose(turns, lerp(self.hips, other.hips, weight))

    def turned(self, bone, turn):
        """`turn` is added in the bone's own frame."""
        return Pose({**self.turns, bone: product(self.turns[bone], turn)}, self.hips)


class BodyClip:
    def __init__(self, body, name):
        clip = next(a for a in body.document["animations"] if a["name"] == name)
        self.turns = {}
        for channel in clip["channels"]:
            sampler = clip["samplers"][channel["sampler"]]
            bone = body.document["nodes"][channel["target"]["node"]]["name"]
            keys = list(zip((t for (t,) in body.read(sampler["input"])), body.read(sampler["output"])))
            if channel["target"]["path"] == "rotation":
                self.turns[bone] = keys
            elif channel["target"]["path"] == "translation" and bone == "hips":
                self.hips = keys
        self.seconds = max(keys[-1][0] for keys in self.turns.values())

    def pose(self, progress):
        seconds = progress * self.seconds
        turns = {bone: self._at(keys, seconds, slerp) for bone, keys in self.turns.items()}
        return Pose(turns, self._at(self.hips, seconds, lerp))

    @staticmethod
    def _at(keys, seconds, mix):
        for (start, value), (end, following) in zip(keys, keys[1:]):
            if seconds <= end:
                return mix(value, following, max(0.0, seconds - start) / (end - start))
        return keys[-1][1]


def in_bed(pose, lying_hips):
    """LayToIdle lies with the head behind the body. Here the head is to its left, and the hips are level with the seat."""
    quarter = about("y", -90)
    x, y, z = pose.hips
    away = (x - lying_hips[0], z - lying_hips[2])
    hips = (-away[1], y + LYING_HEIGHT, away[0] - SPOT_TO_MIDDLE)
    return Pose({**pose.turns, "hips": product(quarter, pose.turns["hips"])}, hips)


def swing_and_lie_back(seated, getting_up):
    """Poses from sitting on the edge to lying, by seconds."""
    lying_hips = getting_up.pose(0).hips

    def at(seconds):
        swung = smooth(seconds / SWING_SECONDS)
        leaning_back = smooth((seconds - SWING_SECONDS * 0.6) / (LIE_BACK_SECONDS + SWING_SECONDS * 0.4))
        propped = in_bed(getting_up.pose(PROPPED_AT * (1 - leaning_back)), lying_hips)
        pose = seated.towards(propped, swung)
        raised = math.sin(math.pi * swung)
        for side in ("l", "r"):
            pose = pose.turned(f"upperleg.{side}", about("x", -LEG_LIFT_DEGREES * raised))
        for bone, degrees in PILLOW_DEGREES.items():
            pose = pose.turned(bone, about("x", degrees * leaning_back))
        return pose

    return at


def breathing(lying):
    def at(seconds):
        breath = (1 - math.cos(2 * math.pi * seconds / BREATH_SECONDS)) / 2
        pose = lying
        for bone, degrees in BREATH_DEGREES.items():
            pose = pose.turned(bone, about("x", degrees * breath))
        return pose

    return at


def sampled(pose_at, seconds):
    count = round(seconds * FPS)
    return [(i * seconds / count, pose_at(i * seconds / count)) for i in range(count + 1)]


def then(first, second):
    """`second` starts on the pose `first` ends with."""
    offset = first[-1][0]
    return first + [(offset + seconds, pose) for seconds, pose in second[1:]]


def build_clips():
    body = GltfFile(BODY)
    sitting_down, standing_up, getting_up = (BodyClip(body, name) for name in BODY_CLIPS)

    to_bed = swing_and_lie_back(sitting_down.pose(1), getting_up)
    in_bed_seconds = SWING_SECONDS + LIE_BACK_SECONDS
    sit = sampled(lambda s: sitting_down.pose(s / SIT_SECONDS), SIT_SECONDS)
    lie_back = sampled(to_bed, in_bed_seconds)
    sit_up = sampled(lambda s: to_bed(in_bed_seconds - s), in_bed_seconds)
    stand = sampled(lambda s: standing_up.pose(s / standing_up.seconds), standing_up.seconds)

    return {
        "Lie_Down": then(sit, lie_back),
        "Lie_Idle": sampled(breathing(to_bed(in_bed_seconds)), BREATH_SECONDS),
        "Lie_StandUp": then(sit_up, stand),
    }


def number(x):
    text = f"{x:.4f}".rstrip("0").rstrip(".")
    return "0" if text == "-0" else text


def write_library(clips, path):
    """As text, because a .glb without a skinned mesh does not import as a skeleton's clips."""
    resources, names = [], []
    for name, keys in clips.items():
        tracks = [("position_3d", "hips", [pose.hips for _, pose in keys])]
        tracks += [("rotation_3d", bone, [pose.turns[bone] for _, pose in keys]) for bone in sorted(keys[0][1].turns)]
        lines = [
            f'[sub_resource type="Animation" id="{name}"]', f'resource_name = "{name}"',
            f"length = {number(keys[-1][0])}", f"step = {number(1 / FPS)}"]
        for index, (kind, bone, values) in enumerate(tracks):
            moves = any(max(abs(a - b) for a, b in zip(value, values[0])) > 1e-4 for value in values)
            timed = zip((seconds for seconds, _ in keys), values) if moves else [(0.0, values[0])]
            flat = ", ".join(number(x) for seconds, value in timed for x in (seconds, 1.0, *value))
            lines += [
                f'tracks/{index}/type = "{kind}"', f"tracks/{index}/imported = false", f"tracks/{index}/enabled = true",
                f'tracks/{index}/path = NodePath("Rig/Skeleton3D:{bone}")', f"tracks/{index}/interp = 1",
                f"tracks/{index}/loop_wrap = true", f"tracks/{index}/keys = PackedFloat32Array({flat})"]
        resources.append("\n".join(lines))
        names.append(f'&"{name}": SubResource("{name}")')

    header = f'[gd_resource type="AnimationLibrary" load_steps={len(clips) + 1} format=3]'
    library = "[resource]\n_data = {\n" + ",\n".join(names) + "\n}"
    path.write_text("\n\n".join([header, *resources, library]) + "\n")
    print(f"{path.name} {path.stat().st_size // 1024} KiB")


def main():
    write_library(build_clips(), OUT)


if __name__ == "__main__":
    main()
