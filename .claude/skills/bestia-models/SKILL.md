---
name: bestia-models
description: How a bestia gets its 3D body - from the four-view sheet to a textured, rigged and animated GLB in the Godot client. Two routes - simple bodies (blob, wisp, slug) are built by a script in Blender, complex ones start as a Tripo mesh and are refined in Blender. Holds the order of work, the folder layout, the polygon budget, the texture and rig rules, the clip names the client plays, the wiring in the client, a check script, and the gore setting. Read this BEFORE modelling, generating, texturing, rigging, animating or exporting a bestia. Triggers on: bestia model, bestia mesh, creature model, blob, Blender, Tripo, sheet, turnaround, four views, rig, bones, clip, animation, GLB export, albedo, face atlas, polygon budget, triangles, creaturekit, bipedkit, walk_clip_speed, gore.
---

# Bestia Models

| Route | For | Copy |
| --- | --- | --- |
| **A. By hand** with `softkit` | Swept shapes, balls, crystals, boxes: slug, ghost, pumpkin, blob | `magmaslug`, `grave_wisp` |
| **B. Tripo, then a kit** | Limbs, snouts, fur, clothes | See the table of the kits in [tripo.md](tripo.md) |

Every species of the sheets has a model since 2026-12-23. So a new one is mostly a copy: take the build script of the species that
moves most like it, and change the joints. `generated.md` in `creatures/` lists all meshes of Tripo.

Two files beside this one:

- [scripts.md](scripts.md): the shared scripts, `softkit` for route A, and the bare `creaturekit` below it.
- [tripo.md](tripo.md): route B, the kit for each kind of body, and what goes wrong.

## Order of work

| Step | Ends with | The user |
| --- | --- | --- |
| 0. Look up | The facts of the table below | |
| 1. Read the sheet | Route, height, list of parts, what the views disagree on | decides open points |
| 2. Shape | The mesh within the budget | **sees it beside the sheet** |
| 3. Texture | Albedo and face atlas | **sees it** |
| 4. Rig, 5. Clips | Seven clips | **sees the strips** |
| 6. Export | GLB, README, preview | |
| 7. Client | The checks in step 7 pass | sees the picture of the client |

Shape, colour and motion are the user's call. Show each as soon as it stands, not all at the end.

### 0. Look up

| Fact | Where |
| --- | --- |
| Sheets | `<id>_<identifier>/` in the folder the user names, last `Downloads/bestia-sheets-2026-12-22` |
| Description, `kind`, `size`, `moveSpeed`, `gore` | `data/bestias.yaml` in `bestia-docs`. The description says how it behaves, so read it before the clips |
| Triangles and bones | Table below, from `content/docs/client/world/render-budget.md` in `bestia-docs` |

| `size` | Triangles | Bones |
| --- | --- | --- |
| `SMALL` | 500-1,200 | 20-40 |
| `MEDIUM` | 1,500-3,000 | 30-50 |
| `BIG` | 3,000-6,000 | 40-80 |
| Boss | 8,000-20,000 | up to 80 |

Simple bodies stay at the low end or below: the blob has 538 triangles and 7 bones.

**Height is measured against a master, who is 1.80 m tall.** The blob is 0.80 m, the drowned one 1.65 m as it stands bent.
The sheet gives no scale, so name the height you picked.

## Folder

Raw art lives in the `bestia-assets` repo beside the main checkout. Its README has the layout. One folder per bestia,
`creatures/<identifier>/`, named without the id:

- `ref/`: `front`, `back`, `left`, `right`, `sheet` as PNG, copied from the user's sheets
- `generated/`: route B only, the model as downloaded, never edited
- `build_<identifier>.py`: builds everything below from the sheet or from `generated/`
- `<identifier>.blend`, `.glb`, `.json` (size and speed for the client), `_albedo.png`, `_faces.png`
- `_views.png` and `_clips.png`: the check pictures, every build draws them
- `README.md`, written by `scripts/readmes.py`. What the next one should know goes into its `NOTES`

`species.json` holds id, size and speed of every species, from the zone's `mob/*.yml`.

## Work in the user's open Blender

Build through the Blender MCP (`execute_blender_code`), so the user can watch and correct:
`runpy.run_path("<...>/build_<identifier>.py")`.

- Look at what is open first. If it was not built by you, ask before you clear it.
- Never load a file or the factory settings from code there. That stops the MCP add-on. `kit.clear_scene` is safe.
- A build overwrites hand edits in the `.blend`. Ask whether there are any.

## 1. Read the sheet

- Compare the four views with each other, they can contradict. The blob's curl points right in the front view and
  back in both side views, so the model leans it diagonally.
- **Where views disagree, the back and the top win.** The game camera looks down on the creature from behind as often as
  from the front. The drowned one has the long hair of the back view, not the short hair of the side views.
- What looks the same in **every** view depends on the camera, not on the skin. The blob's core has a rim in all four
  views, so it is a ball inside a shell and belongs in the shader.
- Measure outline and colours from the pixels (`kit.read_pixels`), do not guess them.
- A coil, a vine or a curl is often mirrored between two views, and eyes sit further round in the side views than the front
  allows. The front view decides about the face.
- Leave out the black outline. No model in the game has one.
- The user's wishes win over the sheet. Write such a change into the README of the bestia.

## 2. Shape

- Metres, feet at z = 0, facing **-Y** in Blender, which is +Z in Godot. The left side of the creature is +X.
- One mesh with **one material**. Every material is one more draw in each pass.
- Close the mesh where you can. A closed body comes apart in solid chunks at a violent death, an open sheet stays open.
- Rings around a middle line give clean quads. Halve the sides of a ring where a thin part begins.
- On a tight bend, a ring's radius must stay smaller than the bend's, or the rings cut into each other.
- Build a body of several closed parts that overlap, instead of joining them.
- Holes, hems, necklines and stains are paint, not geometry.

## 3. Texture

- Flat, slightly painted colours. No painted shadows, the game's lights add them.
- **Eyes and mouth are painted flat, never geometry.** They go into a face atlas: one row, one cell per state in the order
  `open`, `closed`, `hurt`, `attack`, see-through where the skin shows, so no seam can appear.
- The faces of the mesh that carry the face have their place in the cell in a second UV set (`EyeUV`). Everywhere else it
  points at a corner of the cell, so the edge of every cell must stay empty. The client picks the cell with the instance uniform `eye_cell`.
- Paint the atlas as seen from the front, not along the skin, or round eyes come out skewed.
- A body with many parts is painted by script: `kit.paint_mesh` gives every pixel its place on the body, so a hole or a hem
  is a shape in metres read off the sheet, and seams do not show. `kit.noise` makes the spots. Marks where the face turns
  away, like a cheek line, go there too: in the atlas they smear.
- Every body is drawn by `Game/Entity/Fx/Shader/entity_uber.gdshader`, or weather, hits and fading do not work on it.
  See-through slimes use its `jelly` group. A new need becomes a uniform there that is off by default.
- After a change to that shader, draw a master body with the old and the new one. The pictures must not differ.

## 4. Rig

- As few bones as the motion needs. The blob has 7: `root`, `body`, `mid`, `top` and three for the curl.
- `root` stays still. `body` stands on the ground and carries the whole creature, so scaling it squashes from the feet.
- Squash and stretch keeps the volume: height `h`, sides `1 / sqrt(h)` (`kit.squash`).
- A body on two legs takes rig and clips from the master, see [tripo.md](tripo.md).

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

- **`Walk` is made for the `moveSpeed` of the species.** Pick the length of the cycle by the step: speed × seconds is the way
  of one cycle, and a foot on the ground moves back at exactly that speed. The client plays the clip at
  `current speed / walk_clip_speed`, so buffs and slows need no new clip, and neither does a later change of the base speed:
  the blob hops 2 m in 0.5 seconds for 4 m/s and simply plays slower at its 2.8.
- An attack hits within 0.2 seconds, because the damage number appears at once.
- `SHOT` plays `Attack` too. A species whose default attack is ranged needs an `Attack` that spits or throws, not a bite.
- Thin parts follow late: give each bone further out its keys 0.02 to 0.1 seconds later.
- A stiff part on a soft body (crown, shell, plate) gets its own bone and is keyed by where the soft body goes. Otherwise it is
  squashed with it.
- The face of a clip is not in the GLB. In the `.blend` the rig's property `face` shows it.
- Check loose parts, hair and weights in **every** clip. Most mistakes of the drowned one did not show at rest.

## 6. Export

The kits do all of it at the end of a build: `scripts/build_all.sh <identifier>…`, four at a time, 10 seconds each.

1. `_views.png` shows the four views of the sheet and four from the height of the game camera. Compare with the sheet.
2. `_clips.png` has one row per clip. Look at each. `scripts/pose.py` draws a single moment large.
3. The log prints what the eye misses, see [scripts.md](scripts.md).
4. README of the bestia: files, height, triangles, the speed `Walk` is made for, where it differs from the sheet and why,
   where clips and other foreign parts come from.

## 7. Client

`BestiaModelVisual` (`Game/Entity/Visual/BestiaModelVisual/`) plays the clips, picks the face, blinks and paces the walk.
A species only brings data, in `Game/Bestia/<Name>/`. `scripts/wire_client.py <id>…` writes all of it, with `BESTIA_CLIENT` set to the
`clients/godot/src` of your worktree. It skips
`MADE_ELSEWHERE`: `blob`, `drowned_one` and 17 more have a body from other scripts, see [scripts.md](scripts.md). What it writes:

1. The GLB, the albedo and the face atlas, the pictures packed without loss. The `.import` files are those of the lanternwisp.
2. `<identifier>.tres`: the material with `entity_uber.gdshader`. `has_look`, `eye_texture` and `eye_grid` for the face.
   `has_shell` and `shell_colour` only for a jelly. Two settings make it glow in its own paint: `paint_glow` for the whole
   body (lava .6, ghost .3; dark paint stays dark), `eye_glow` for the lines of the face (a yellow grin 1.2, red eyes 1.5).
   Above that a colour washes out in daylight. The glow of the face needs the lines in the face atlas, not in the albedo.
3. `<identifier>.glb.import`: `_subresources` hands the GLB's material over to that `.tres`. Its key is the name of the
   material in Blender.
4. `<Name>Visual.tscn`: inherits `BestiaModelVisual.tscn` and hangs the GLB under `Body`. Set `clip_player`, `face_mesh`,
   `walk_clip_speed`, the shape under `PickArea`, and the height of `NameTag` and `DamageTagAnchor`. A body wider than a
   metre also needs `footprint_metres`, or it stands in tall grass, and a `LightAnchor` beside it. The pick shape turns
   with the body, so a long one gets a box.
5. `bestia_visual` in `Game/Bestia/DB/<id>_<identifier>.tres`.

Every foreign clip, mesh or texture goes into `clients/godot/src/CREDITS.txt` by hand, CC0 too.

### Check it

On Linux [check.sh](check.sh) does steps 1, 2 and 4 for any number of species: `check.sh <folder for the pictures> <id>…`. Never run
it twice at the same time, both would use the folder `_probe`.

Godot is in the `godot` folder beside the main checkout: `Godot_v4.7.2-stable_mono_win64_console.exe`, on Linux
`Godot_v4.7.2-stable_mono_linux.x86_64`. Give it a folder of its own as `APPDATA`, on Linux as `XDG_DATA_HOME` and
`XDG_CONFIG_HOME`, or it writes into the settings and logs of the user's game.

1. `<godot> --headless --path clients/godot/src --import`, **twice**. The first run logs "Failed loading resource" for the
   textures of a new model, the second must be clean.
2. `<godot> --headless --path clients/godot/src --editor --quit-after 200`: no `ERROR`, no `Parse Error`.
3. `dotnet build` in `clients/godot/src`.
4. The model check. Copy [probe/](probe/) to `clients/godot/src/_probe/`, run it, look at both pictures
   of each species, delete the folder:

   ```
   <godot> --path clients/godot/src res://_probe/check_model.tscn -- --id=<id>,<id> --out=<folder>
   ```

   It checks triangles, material, UV2, clip names, loops and the length of `Death`. It draws every clip as a row of
   moments beside a post of a master's height, and the body 10, 20 and 45 m away in the pixels of a full screen. Not with
   `--headless`: that draws nothing. A body squashed flat gets a dark top: Godot turns the normals with the bone and
   forgets its scale. Every blob does that.
5. `./gradlew :zone-server:checkBestiaDb`.
6. The compendium and the profile portrait show the same scene. Look at the model there too.

The import touches the line endings of other `.import` files, in a new worktree of all of them. Reset those whose
`git diff` is empty. Commit the new `.import` and `.uid` files.

## Gore

A violent blow tears the body apart. `Game/Entity/Gore/` cuts any mesh in its current pose, so the model needs nothing for
it. The species only names its style:

- `gore`: `FLESH`, `SLIME`, `MACHINE`, `BRITTLE` or `NONE`, and an optional `goreColour`, what comes out of the body. Take the
  colour from the finished model.
- Its source is `data/bestias.yaml` in `bestia-docs`. `tools/bestia_export.py gore <this repo>` writes it into
  `mob/<identifier>.yml` as `gore` and `gore-colour`, `./gradlew :zone-server:syncBestiaDb` into the client.
- Look at it once, a click blows the next one up:
  `<godot> --path clients/godot/src res://Dev/GoreHarness/GoreHarness.tscn -- --ids=<id>`.

The page `content/docs/client/world/entity-effects.md` in `bestia-docs` describes the styles.
