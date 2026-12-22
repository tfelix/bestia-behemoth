---
name: bestia-models
description: How a bestia gets its 3D body - from the four-view sheet to a textured, rigged and animated GLB in the Godot client. Two routes - simple bodies (blob, wisp, slug) are built by a script in Blender, complex ones start as a Tripo mesh and are refined in Blender. Holds the folder layout, the polygon budget rule, the texture and rig rules, the clip names the client plays, and the checks before a model is done. Read this BEFORE modelling, generating, texturing, rigging, animating or exporting a bestia. Triggers on: bestia model, bestia mesh, creature model, blob, Blender, Tripo, sheet, turnaround, four views, rig, bones, clip, animation, GLB export, albedo, face atlas, polygon budget, triangles.
---

# Bestia Models

| Route | For | State |
| --- | --- | --- |
| **A. Blender script** | One or two swept shapes without jointed limbs: `blob`, `lanternwisp`, `magmaslug` | Worked out with `blob`, from the sheet to the client |
| **B. Tripo, then Blender** | Limbs, snouts, fur, wings, clothes: `fieldrat`, `harpy` | Worked out with `drowned_one`, from the sheet to the client. Four legs or wings are still open |

## Folder

Raw art lives in the `bestia-assets` repo beside the main checkout. Its README has the layout. One folder per bestia,
`creatures/<identifier>/`, named without the id:

- `ref/`: `front`, `back`, `left`, `right`, `sheet` as PNG, copied from the user's sheets
- `generated/`: route B only, the model as downloaded, never edited
- `build_<identifier>.py`: builds the `.blend`. `creatures/scripts/creaturekit.py` holds what these scripts share,
  `bipedkit.py` the rig, weights and clips for a body on two legs
- `<identifier>.blend`, `.glb`, `_albedo.png`, `_faces.png`, `_preview.png`, and a short `README.md`

## Work in the user's open Blender

Build through the Blender MCP (`execute_blender_code`), so the user can watch and correct. For a script:
`runpy.run_path("<...>/build_<identifier>.py")`.

- Look at what is open first. If it was not built by you, ask before you clear it.
- Never load a file or the factory settings from code there. That stops the MCP add-on. `kit.clear_scene` is safe.
- A build overwrites hand edits in the `.blend`. Ask whether there are any.

## 1. Read the sheet

- Compare the four views with each other, they can contradict. The blob's curl points right in the front view and
  back in both side views, so the model leans it diagonally.
- What looks the same in **every** view depends on the camera, not on the skin. The blob's core has a rim in all four
  views, so it is a ball inside a shell and belongs in the shader.
- Measure outline and colours from the pixels with Blender's own Python, it has numpy. The system Python does not.
- Leave out the black outline. No model in the game has one.
- The user's wishes win over the sheet. Write such a change into the README of the bestia.

## 2. Shape

Budget: page `content/docs/client/world/render-budget.md` in `bestia-docs`, by the `size` in the mob YAML. Simple
bodies stay at the low end: the blob has 538 triangles where `SMALL` allows 500 to 1,200.

- Metres, feet at z = 0, facing **-Y** in Blender, which is +Z in Godot.
- One connected mesh with **one material**. Every material is one more draw in each pass.
- Rings around a middle line give clean quads. Halve the sides of a ring where a thin part begins.
- On a tight bend, a ring's radius must stay smaller than the bend's, or the rings cut into each other.

## 3. Texture

- Flat, slightly painted colours. No painted shadows, the game's lights add them.
- **Eyes and mouth are painted flat, never geometry.** They go into a face atlas: one row, one cell per state (`open`,
  `closed`, `hurt`, `attack`), see-through where the skin shows, so no seam can appear.
- The faces of the mesh that carry the face have their place in the cell in a second UV set (`EyeUV`). It is (0, 0)
  everywhere else. The client picks the cell with the instance uniform `eye_cell`.
- Paint the atlas as seen from the front, not along the skin, or round eyes come out skewed.
- A body with many parts is painted by script: `kit.paint_mesh` gives every pixel its place on the body, so a hole or a hem is
  a shape in metres read off the sheet, and seams do not show. `kit.noise` makes the spots. Marks where the face turns away,
  like a cheek line, go there too: in the atlas they smear.
- Every body is drawn by `Game/Entity/Fx/Shader/entity_uber.gdshader`, or weather, hits and fading do not work on it.
  See-through slimes use its `jelly` group. A new need becomes a uniform there that is off by default.
- After a change to that shader, draw a master body with the old and the new one. The pictures must not differ.

## 4. Rig

- As few bones as the motion needs. The blob has 7: `root`, `body`, `mid`, `top` and three for the curl.
- `root` stays still. `body` stands on the ground and carries the whole creature, so scaling it squashes from the feet.
- Squash and stretch keeps the volume: height `h`, sides `1 / sqrt(h)` (`kit.squash`).

## 5. Clips

30 fps, no root motion. A looping clip ends in `_Loop` in Blender. Godot's importer cuts that off and sets the loop.

| Clip | Loops | When the client plays it | Face |
| --- | --- | --- | --- |
| `Idle` | yes | Standing. Starts at a random point, so a group does not breathe in step | open, blinks |
| `Walk` | yes | On the move, at the pace of the current speed | open, blinks |
| `Sleep` | yes | Asleep, and for the emote `LIE` | closed |
| `Attack` | no | A blow or a shot out of standing still. A walking body lunges instead | attack |
| `Cast` | no | When a cast goes off, not while it charges | attack |
| `Hit` | no | Damage taken while idle, never over another clip | hurt |
| `Death` | no | A dead wild bestia fades from second 1.4 on, so keep it shorter. An owned one keeps its last pose | closed |

`Idle` and `Death` are required. Without `Attack` or `Cast` the body lunges, without the others it stays in `Idle`.

- **`Walk` is made for one speed**, 4 m/s for the blob, the default of `Speed.kt`. The client plays it at
  `current speed / that speed`, so buffs, slows and a new base speed need no new clip. Pick the length of the cycle by
  the step: the blob hops 2 m in 0.5 seconds. Write the speed into the README of the bestia
  and into `walk_clip_speed` of its scene.
- An attack hits within 0.2 seconds, because the damage number appears at once.
- Thin parts follow late: give each bone further out its keys 0.02 to 0.1 seconds later.
- The face of a clip is not in the GLB. In the `.blend` the rig's property `face` shows it.

## 6. Export and check

1. `kit.views` draws the four views of the sheet and four from the height of the game camera. Compare with the sheet.
2. `kit.clip_strip` draws the frames of a clip side by side. Look at each clip, also from above.
3. `kit.export_glb` writes the GLB without textures.
4. Load it in a small throwaway Godot project with the real shader, its includes and the `[shader_globals]` of the
   client. Check triangles, one surface, UV2, clip names and loops, then look at it 10, 20 and 45 m away.

Send the user a picture after steps 2, 3 and 5. Shape and colour are their call.

## 7. Client

`BestiaModelVisual` (`Game/Entity/Visual/BestiaModelVisual/`) plays the clips, picks the face, blinks and paces the walk.
A species only brings data, in `Game/Bestia/<Name>/`. Copy `Game/Bestia/Blob/` and change:

1. The GLB, the albedo and the face atlas from the art repo.
2. `<identifier>.tres`: the material with `entity_uber.gdshader`. `has_look`, `eye_texture` and `eye_grid` for the face.
3. `<identifier>.glb.import`: `_subresources` hands the GLB's material over to that `.tres`. Its key is the name of the
   material in Blender.
4. `<Name>Visual.tscn`: inherits `BestiaModelVisual.tscn` and hangs the GLB under `Body`. Set `clip_player`, `face_mesh`,
   `walk_clip_speed`, the shape under `PickArea`, and the height of `NameTag` and `DamageTagAnchor`.
5. `bestia_visual` in `Game/Bestia/DB/<id>_<identifier>.tres`.

Then run `dotnet build`, one `--headless --import` and the `--editor` pass, look at every clip in a throwaway scene in the
real project, and run `./gradlew :zone-server:checkBestiaDb`. The import touches the line endings of about 30 other
`.import` files. Reset those whose `git diff` is empty.

The compendium and the profile portrait take the same scene, so look at the model there too.

## Route B: Tripo

Read the skill `tripo-studio-mcp` first. Generating, texturing, rigging and retargeting cost credits, uploading and
exporting do not. Name the paid steps with their credits and get the user's OK before the first one.

1. Check by eye which side each view shows. On the blob's sheets a face that looks to the left of the picture is the
   creature's left side.
2. Clean the views in `ref/tripo/` with a script beside them: the same ground line and height in all four, and nothing that
   hangs loose. Tripo would melt seaweed or rags into the body, so build those in Blender. Clean the edges well: a rest of
   seaweed at the hair came back as a ball beside the cheek. `drowned_one` has an example.
   Lay such parts on from outside (a ray towards the body) and count the places that end up under the clothes: it must be 0.
3. `tripo_multiview_to_model`, Smart Mesh P2, quads, symmetry, **no texture**: 100 credits, half a minute. The face
   limit counts quads, and 2.2 to 2.3 triangles come out per face: 1,000 gave 2,190. Leave room for what you add.
4. Export as FBX for Blender into `generated/`, with a text file that names the settings, the model id and the result.
   The masters came 1 m tall and facing +X.
5. In Blender, by a `build_<identifier>.py` that starts from the file in `generated/`: scale, ground, facing, the flaws, the
   loose parts. Lay the outline over the cleaned views first, 90 % overlap is good. Tripo keeps hair, arms and feet as
   parts of their own, which makes colours and weights easy. Show the user the shape beside the sheet before you go on.
6. Texture: UVs, flat colours and a face atlas (step 3 above). Tripo's texture would bring the sheet's black lines.
7. Rig and clips of a body on two legs come from the master, by `creatures/scripts/bipedkit.py`, for free.
   `drowned_one/drowned_motion.py` is the example. Tripo's rig (20 credits) and its clips (10 each) are for what that does
   not fit.
8. Go on with step 6 above.

### A body on two legs

- `Biped` takes the head and tail of each bone in the bestia and gives it the axes of the master's bone. A pose is then
  the master's rotation of that bone. Leave out what the budget does not need, like single fingers.
- Every clip used needs its source in `clients/godot/src/CREDITS.txt`, also CC0.
- The walk has to fit `move-speed` in the mob YAML. `walk()` mixes jogging into the legs until a foot on the ground moves
  back at that speed.
- Heat weights are only a start. They gave the collar to the head and the sides of the shirt to the arms. Set loose parts
  by hand, and read `stretched` in the summary: an edge that grows by more than about 0.25 m has a wrong weight.
- **What lies on clothes is pinned to them.** The same weights are not enough, because the large triangles of the clothes
  bend in another way. `Clothes.pin` ties each point to the triangle under it, `Clothes.fit` finds the weights that follow
  it in all clips, and `hang_strands` moves the free ends. They may only swing away from the clothes.
- `hidden` in the summary counts the faces of the strands with their middle under the clothes, per clip. Up to 2 % is
  what an arm pressed against the body gives. More than that shows.
- A body on the ground: no lean, no swing (`free`), and the lowest point sinks in a little, or it seems to float.
- Mark parts with an attribute on the points, not with a range of indices. Deleted points shift the indices.
