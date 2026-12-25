# The shared scripts

They live in `creatures/scripts/` of `bestia-assets`. Add what a second bestia needs there, not in its own script. Each file says at its
top how to use it, so read that first.

| Script | What it is for |
| --- | --- |
| `sheets.py`, `faces.py`, `tripo_files.py`, `MESHES.md` | From the sheet to a mesh of Tripo |
| `clay.py`, `joints.py`, `parts.py` | Read off joints and loose parts |
| `mend.py`, `tripobody.py` | Repair the mesh, paint it, and put the eyes of the sheet on it |
| `quadruped.py`, `upright.py`, `crawler.py`, `serpent.py` | One kit per kind of body, see [tripo.md](tripo.md) |
| `beastkit.py`, `quadclips.py`, `uprightclips.py` | Rig, gait and clips under those kits |
| `softkit.py` | Simple bodies by hand, see below |
| `bipedkit.py`, `creaturekit.py` | The master's own clips, and the ground floor of everything |
| `build_all.sh`, `wire_client.py`, `readmes.py` | Build, bring into the client, write the READMEs |
| `pose.py`, `measure.py`, `draw_sheets.py`, `overview.py` | Look closer, or at all of them in one picture |

## What a build prints

| Line | Good | Else |
| --- | --- | --- |
| `WALK … slip` | below about .15 | The feet slide. Mostly a last leg bone that is too long, or a joint in the wrong place |
| `WALK … SHORT` | below about .1 | The legs cannot reach that far: a shorter cycle, or more `lift` |
| `STRETCH`, per clip | below about .25 | A point has a wrong weight. A cape or a flap may have more |
| `LOWEST`, per clip | about 0 | Below 0 it goes into the ground, above 0 it floats |

## Route A: `softkit.py`

Places are pixels of the sheet, so the shape is read off, not tried out. `magmaslug` shows bones along a body, `giftbox_mimic` a box with
a lid as its mouth, `rift_crystal` crystals, `triblob` three bodies on one rig, `jellyveil` hanging arms.

- `walk` is `hop`, `slide`, `float`, `rock` or `none`, `death` is `melt`, `topple` or `crumble`. `chains` swing after the body.
- `paint(p)` colours by place: `p.on(where, colour)`, `p.inside(polygon)`, `p.line`, `p.part`.
- A sheet shows the eyes from the front, so the face has to lie where it lies there. `"oval": true` in `face.json` cuts the corners
  off the eyes, if a line of the face runs into them.
- A body with legs can come from here as well: `sand_spiderling` hands its mesh to `crawler`.

## A build script without a kit

The frame below uses `creaturekit` alone, like `blob` and `lanternwisp`. Take it for a body that fits no kit. It runs in the open Blender
and with `blender -b --factory-startup --python build_<identifier>.py`.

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
kit.views(out, "views", height=.6, width=.6)
kit.clip_strip(out, "idle", rig, bpy.data.actions["Idle_Loop"], range(0, 60, 10), .6, .6)
```

## `creaturekit.py`

| Function | What it is for |
| --- | --- |
| `srgb(hex)` | A colour picked from the sheet, in linear values. All colours in the scripts are linear |
| `carried_frames`, `chain_weights` | Rings along a curl without a twist, and soft weights along a chain of bones |
| `smoothstep`, `spline(points, t)` | Soft steps between bones and colours, a smooth middle line for rings |
| `read_pixels(path)` | A picture as numbers, to measure the sheet |
| `clear_scene(own_objects)` | Makes room. Stops if it finds objects that no build made |
| `make_rig(bones)` | name -> (head, tail, parent, direction of the local z axis) |
| `MeshBuilder` | `point(co, uv, weights, tilt)`, `face(*corners, uvs, face_uvs)`, `ring`, `bridge`, `cap`, `build(name, material, rig)` |
| `paint_mesh(ob, size, colour_at, kinds)` | Paints the albedo by the place on the body. Returns the picture and how much of it is used |
| `noise(p, size, seed)`, `outline_distance(x, y, polygon)`, `line_distance` | Spots, and shapes and strokes with a soft edge |
| `save_image(name, rgb, path, alpha)` | Writes a PNG and loads it again |
| `painted_material`, `jelly_material` | What the client's shader does, for the look in Blender. `glow` is the client's `paint_glow`. The jelly has a core in a shell |
| `show_face_of(rig, material)` | Lets the clips switch the face in Blender |
| `make_clip(rig, name, seconds, tracks, loop, faces)` | (bone, `loc`, `rot` or `scale`) -> keys of (second, value). Stops if a loop does not close |
| `squash(height)` | Scale of an upright bone that keeps its volume |
| `open_edges(ob)`, `lowest_points(rig, ob)` | Checks: 0 is a closed body, and below 0 a clip goes into the ground |
| `save_blend`, `export_glb(path, objects)`, `triangles(ob)` | The end of a build |
| `views`, `clip_strip`, `shot`, `contact_sheet` | Check pictures |

## The other `creaturekit.py`

Two copies of `bestia-assets` grew apart. The bodies of `deathbringer_of_doom`, `splashfin`, `bogsnail`, `lanternwisp`, `snowcap`,
`jellyveil`, `sidewinder`, `snapvine`, `vine_constrictor`, `brineserpent`, `dune_devourer`, `blob_queen`, `grinlantern`,
`giftbox_mimic`, `not_a_blob`, `bog_cobra` and `triblob` come from the copy that has `sidewinder/snakekit.py`. Its kit knows more functions:

| Function | What it is for |
| --- | --- |
| `tube`, `ball`, `plate`, `join` | Closed parts: a swept body, an egg, a fin or leaf, two rings joined. `kind` marks a part for the paint and lands in `MeshBuilder.kinds` |
| `unwrap(ob, margin)`, `doubled(ob)` | Gives every spot its own place in the texture, and measures where two spots share one |
| `check_body(ob, rig)` | Stops at open edges, parts inside out and loose weights. Returns triangles, parts, bones and size |
| `face_patch`, `face_atlas`, `FacePen` | Lays the face cell over the skin as seen from the front, then draws the four states in metres |
| `squash(height)`, `heights(*keys)` | Scale of an upright bone that keeps its volume, for one height or as keys |
| `about(axis, *keys)` | Keys for a turn about one axis |
| `late(keys, by, gain, loop)`, `swing(seconds, size, by)`, `smooth(keys, t)` | The same movement a little later, a pendulum for a loop, the value between two keys |
| `finish(rig, ob, folder, name)`, `at_rest(folder, name)` | Saves the `.blend` in `Idle` and exports the GLB. Opens it again out of its clip, for pictures at rest |
| `beside_sheet(out, name, ref, height)` | The sheet above the model above the game camera's view, and the overlap per view |
| `check_clips(ob, rig)` | Measures every clip: lowest point, stretch, first against last frame, when it reaches furthest forward, how fast the ground moves back |

`clip_film.py` renders all seven clips side by side, `clip_page.py` puts the films of many species into one page with slow motion.

Ready to copy there:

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
| `Source(clips)` | The master's bones at rest and in every frame of these clips, read from `male_body.glb`. `BESTIA_CLIENT` names a client that is not in the `bestia-behemoth` beside `bestia-assets`, such as a worktree |
| `Pose` | `mixed` blends two poses, `plus` adds a flinch on top of another stance, `turned` bends one bone |
| `Biped(bones, source, extra)` | The rig: bone -> (head, tail, parent). `.l` is mirrored, names are the master's. `place` poses it, `bake` writes a clip |
| `Skin` | The mesh as numbers. `stand` puts the lowest point on the ground |
| `heat_weights`, `from_surface`, `tidy`, `bind` | Weights from Blender's heat method, from another surface, at most four per point, onto the mesh |
| `Clothes` | `pin` and `fit` keep a part on the clothes in all clips |
| `Strand`, `hang_strands` | Parts that hang and lag behind |
| `hidden`, `stretched` | The two checks for clipping and wrong weights |
