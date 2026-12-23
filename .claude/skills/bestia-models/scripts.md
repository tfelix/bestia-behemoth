# The shared scripts

They live in `creatures/scripts/` of `bestia-assets`. Add what a second bestia needs there, not in its own script.

## A build script

Copy the frame below. `blob/build_blob.py` is the full example for route A, `drowned_one/build_drowned_one.py` for route B.
It runs in the open Blender and with `blender -b --factory-startup --python build_<identifier>.py`.

```python
"""Builds the wisp, in an open Blender or in the background. Overwrites changes made by hand."""
import bpy, importlib, math, os, sys
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "..", "scripts"))
import creaturekit as kit
importlib.reload(kit)                                   # an open Blender keeps the old one

NAME, SIDES = "wisp", 12
RINGS = [(.02, .10), (.12, .24), (.28, .30), (.44, .22), (.54, .08)]        # height, radius, measured on the sheet
FACE_RINGS, FACE_SIDES = (1, 3), (4, 8)                                     # the skin that carries the face

kit.clear_scene({NAME})
front = (0, -1, 0)                                      # local z of a bone: turning about x then leans forward
rig = kit.make_rig({"root": ((0, 0, 0), (0, 0, .1), None, front), "body": ((0, 0, 0), (0, 0, .3), "root", front)})

m = kit.MeshBuilder(); rows = []
for height, radius in RINGS:
    turns = [2 * math.pi * k / SIDES + math.pi / 2 for k in range(SIDES)]    # side 0 is the back
    rows.append([m.point((radius * math.cos(a), radius * math.sin(a), height), (.5, height / .6), {"body": 1}) for a in turns])
def in_cell(ring, side): return (side - FACE_SIDES[0]) / (FACE_SIDES[1] - FACE_SIDES[0]), (ring - FACE_RINGS[0]) / (FACE_RINGS[1] - FACE_RINGS[0])
for i, (low, high) in enumerate(zip(rows, rows[1:])):
    for k in range(SIDES):
        n = (k + 1) % SIDES; carries = FACE_RINGS[0] <= i < FACE_RINGS[1] and FACE_SIDES[0] <= k < FACE_SIDES[1]
        m.face(low[k], low[n], high[n], high[k], face_uvs=[in_cell(i, k), in_cell(i, k + 1), in_cell(i + 1, k + 1), in_cell(i + 1, k)] if carries else None)
m.face(*reversed(rows[0])); m.face(*rows[-1])

albedo = np.broadcast_to(kit.srgb("F2D27A"), (64, 16, 3))                   # linear, the first row at the top
colour, alpha = np.zeros((64, 256, 3)), np.zeros((64, 256))                 # four cells side by side
for cell in range(4): alpha[24:34, cell * 64 + 18:cell * 64 + 24] = alpha[24:34, cell * 64 + 40:cell * 64 + 46] = 1
path = lambda end: os.path.join(HERE, NAME + end)
material = kit.painted_material(NAME, kit.save_image(NAME + "_albedo", albedo, path("_albedo.png")), kit.save_image(NAME + "_faces", colour, path("_faces.png"), alpha), 4, .6)
kit.show_face_of(rig, material)
body = m.build(NAME, material, rig)

sizes = lambda *keys: [(t, kit.squash(h)) for t, h in keys]
kit.make_clip(rig, "Idle", 2, {("body", "scale"): sizes((0, 1), (1, 1.06), (2, 1))}, loop=True)
kit.make_clip(rig, "Death", 1, {("body", "scale"): sizes((0, 1), (1, .2))}, loop=False, faces=((0, 2), (.4, 1)))

rig.animation_data.action = bpy.data.actions["Idle_Loop"]; bpy.context.scene.frame_set(0)
kit.save_blend(path(".blend")); kit.export_glb(path(".glb"), [rig, body])
print("TRIANGLES", kit.triangles(body), "SIZE", [round(x, 2) for x in body.dimensions])
```

The check pictures are not part of the build. Draw them afterwards from the MCP, into the scratchpad:

```python
print(kit.check_body(body, rig), kit.beside_sheet(out, "beside", os.path.join(HERE, "ref"), height=.6))
kit.views(out, "views", height=.6, width=.6)
kit.clip_strip(out, "idle", rig, bpy.data.actions["Idle_Loop"], range(0, 60, 10), .6, .6)
```

## `creaturekit.py`

| Function | What it is for |
| --- | --- |
| `srgb(hex)` | A colour picked from the sheet, in linear values. All colours in the scripts are linear |
| `smoothstep`, `spline(points, t)` | Soft steps between bones and colours, a smooth middle line for rings |
| `read_pixels(path)` | A picture as numbers, to measure the sheet |
| `clear_scene(own_objects)` | Makes room. Stops if it finds objects that no build made |
| `make_rig(bones)` | name -> (head, tail, parent, direction of the local z axis) |
| `MeshBuilder` | `point(co, uv, weights, tilt)`, `face(*corners, uvs, face_uvs)`, `build(name, material, rig)` |
| `tube`, `ball`, `plate`, `join` | Closed parts: a swept body, an egg, a fin or leaf, two rings joined. `kind` marks a part for the paint and lands in `MeshBuilder.kinds` |
| `unwrap(ob, margin)`, `doubled(ob)` | Gives every spot its own place in the texture, and measures where two spots share one |
| `check_body(ob, rig)` | Stops at open edges, parts inside out and loose weights. Returns triangles, parts, bones and size |
| `face_patch`, `face_atlas`, `FacePen` | Lays the face cell over the skin as seen from the front, then draws the four states in metres |
| `paint_mesh(ob, size, colour_at, kinds)` | Paints the albedo by the place on the body. Returns the picture and how much of it is used |
| `noise(p, size, seed)`, `outline_distance(x, y, polygon)` | Spots, and shapes with a soft edge, for `colour_at` |
| `save_image(name, rgb, path, alpha)` | Writes a PNG and loads it again |
| `painted_material`, `jelly_material` | What the client's shader does, for the look in Blender. The jelly has a core in a shell |
| `show_face_of(rig, material)` | Lets the clips switch the face in Blender |
| `make_clip(rig, name, seconds, tracks, loop, faces)` | (bone, `loc`, `rot` or `scale`) -> keys of (second, value). Stops if a loop does not close or a length is no whole number of frames |
| `squash(height)`, `heights(*keys)` | Scale of an upright bone that keeps its volume, for one height or as keys |
| `about(axis, *keys)` | Keys for a turn about one axis |
| `late(keys, by, gain, loop)`, `swing(seconds, size, by)`, `smooth(keys, t)` | The same movement a little later, a pendulum for a loop, the value between two keys |
| `finish(rig, ob, folder, name)`, `at_rest(folder, name)` | Saves the `.blend` in `Idle` and exports the GLB. Opens it again out of its clip, for pictures at rest |
| `save_blend`, `export_glb(path, objects)`, `triangles(ob)` | The end of a build |
| `beside_sheet(out, name, ref, height)` | The sheet above the model above the game camera's view, and the overlap per view |
| `views`, `clip_strip`, `clip_sheet`, `shot`, `contact_sheet` | Check pictures. `clip_sheet` has a row for each of the seven clips |
| `check_clips(ob, rig)` | Measures every clip: lowest point, stretch, first against last frame, when it reaches furthest forward, how fast the ground moves back |

`clip_film.py` renders all seven clips of a bestia side by side, `clip_page.py` puts the films of many into one page with
slow motion. That page is what the user approves the clips by, because stills hide the timing.

## Built once, ready to copy

These are kits of a family. Import one from its folder when the next bestia is of that kind, and move a function to
`creaturekit.py` when a third one needs it.

| Need | Where |
| --- | --- |
| Slimes: rings that lean, curls, hems, a brow that cuts the eye | `not_a_blob/blob_body.py` |
| Several bodies melted into one skin, with soft hollows, colour and weights by distance | `Melted` in `triblob/build_triblob.py` |
| Snakes: a body along a spine, fins, vines, eyes at the sides of the head, `unwrap` for coils | `sidewinder/snakekit.py` |
| Clips of slimes: hops with a true stride, late followers, a stiff part that rides on the jelly | `not_a_blob/blob_motion.py` |
| Clips of floating bodies: a pose per second, threads that lie down on the ground | `lanternwisp/drift.py` |
| Clips of snakes: pose by the line of the spine, a travelling wave, the belly on the ground | `Spine` in `sidewinder/snakekit.py` |
| Snails and slugs: a creeping foot, eyes on stalks that share one mirrored cell | `bogsnail/slugkit.py` |
| Plates of rock with a rim, and a face with hard edges | `magmaslug/build_magmaslug.py` |
| Overlapping armour on a long body, a jaw | `dune_devourer/build_dune_devourer.py` |
| A cloak with a hood, a collar and an inside, corners that strike (`arms_apart`) | `deathbringer_of_doom/build_deathbringer_of_doom.py` |
| A mouth with teeth that opens, leaves, a leaf that holds the ground (`leaf_to`) | `snapvine/build_snapvine.py` |
| A box with slanted edges, a lid | `giftbox_mimic/build_giftbox_mimic.py` |

## `bipedkit.py`

For a body on two legs. [tripo.md](tripo.md) says how to use it.

| Name | What it is for |
| --- | --- |
| `Source(clips)` | The master's bones at rest and in every frame of these clips |
| `Pose` | `mixed` blends two poses, `plus` adds a flinch on top of another stance |
| `Biped(bones, source, extra)` | The rig: bone -> (head, tail, parent). `.l` is mirrored, names are the master's. `place` poses it, `bake` writes a clip |
| `Skin` | The mesh as numbers. `stand` puts the lowest point on the ground |
| `heat_weights`, `from_surface`, `tidy`, `bind` | Weights from Blender's heat method, from another surface, at most four per point, onto the mesh |
| `Clothes` | `pin` and `fit` keep a part on the clothes in all clips |
| `Strand`, `hang_strands` | Parts that hang and lag behind |
| `hidden`, `stretched` | The two checks for clipping and wrong weights |
