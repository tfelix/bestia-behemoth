# tools

Helper scripts for development. Client helpers live in `client/`. Backend helpers can go next to them.

Raw art (references, Blender files, downloaded packs, icon candidates) is not in this repo. It lives in
`bestia-assets`, a repository of its own. The scripts look for it beside the main checkout, also when they run in a
worktree. Set `BESTIA_ASSETS` to use another folder.

## client/generate_icons.py

Generates missing item and skill icons with [Pixellab](https://www.pixellab.ai/) (model: pro-flash).
You review every result before it is used.

### Setup

```bash
pip install requests pillow
export PIXELLAB_SECRET=<your token from https://pixellab.ai/account>
```

### Usage

```bash
python3 tools/client/generate_icons.py                      # guided: asks what to do
python3 tools/client/generate_icons.py items --dry-run      # show targets and prompts, no API call
python3 tools/client/generate_icons.py skills --replace     # also redo skills that already have an icon
python3 tools/client/generate_icons.py --only 19,firebolt   # only these ids or identifiers (replaces their icon)
python3 tools/client/generate_icons.py --probe              # one real call (about $0.024), prints the raw reply
```

Run `--probe` first on a new machine or after Pixellab changes. It shows whether the script still finds the image in the reply.

### What happens for each icon

1. The prompt is built from the name and description. You can edit it.
2. Two candidates are generated and shown as one numbered sheet in your image viewer (the system default: the Windows file association, `open` on macOS, `xdg-open` on Linux; set `IMAGE_VIEWER` to override). On Windows set the token with `$env:PIXELLAB_SECRET = "..."` and run `python tools\client\generate_icons.py`.
3. You pick `1`-`4`, or retry, edit the prompt, skip or quit. Nothing is written before you pick.
4. The PNG is saved next to the item or skill `.tres`, and the `icon` line is added to it.

A run can be stopped at any time. The next run starts again from the icons that are still missing.

Every candidate and raw API reply is kept in `bestia-assets/pixellab/`.

### After a run

1. Open the Godot editor once. It creates the `.png.import` files.
2. Set the import options for the new PNGs (see "Icons" in `.claude/skills/skill-system/SKILL.md`).
3. Commit the PNGs, `.import` files and `.tres` files. Run `./gradlew checkItemDb checkSkillDb`.
4. Decide if `clients/godot/ASSETS.md` needs a credit line for generated art.

### Settings

Constants at the top of the script: `IMAGE_SIZE`, `VARIANTS`, `STYLE_PREFIX`, `STYLE_IMAGE`, `SPEND_LIMIT_USD`.

A round of 2 candidates costs about $0.05. Keep it at 2: a larger round needs the project owner's explicit OK. The run stops when `SPEND_LIMIT_USD` is reached, so raise it for a big batch.

### Tests

```bash
cd tools/client && python3 -m unittest
```

## client/generate_sounds.py

Generates candidates for one sound effect with [ElevenLabs](https://elevenlabs.io/). The prompt is given on the command
line and is not kept anywhere:

```bash
pip install elevenlabs
python3 tools/client/generate_sounds.py axe_chop "Single axe chop into a tree trunk, dry, no music" --seconds 0.5
python3 tools/client/generate_sounds.py rain "Steady rain on grass, no thunder" --seconds 15 --loop
```

`--dry-run` shows the cost without an API call.

The key is `ELEVENLABS_API_KEY`, from the environment or from `.env` in the repository root. To get one, run
`npx -y @elevenlabs/cli@latest onboard init` there. A worktree without a `.env` uses the one of the main checkout.

1. A run makes two candidates in `elevenlabs/<name>/` of `bestia-assets`. Each one costs 40 credits per second of
   sound.
2. Listen to them. Copy the one you like next to the scene that plays it, or convert it to `.ogg` with ffmpeg first.
   Loops come as MP3, the rest as WAV.
3. Open the Godot editor once for the `.import` file, and set the sound on the node or resource that plays it.

The [terms](https://elevenlabs.io/sound-effects-terms) allow the sounds inside a game, but not as isolated audio files.
This repository is public, so settle that before you commit one.

## client/build_tree_stumps.py

Cuts each tree model in `clients/godot/src/Game/Terrain/Trees/` down to the stump a removed tree leaves
behind. Runs inside Blender and needs no download:

```bash
blender -b --factory-startup --python tools/client/build_tree_stumps.py
```

It writes `Stump_<Tree>.gltf` and `.bin` next to each tree, and `Stump_EndGrain.png`, the cut face they share.
Each stump keeps its tree's model space, so the client scales it with the tree's natural height. Change a cut
in `CUT_HEIGHTS`. Then run `godot --headless --import` so Godot re-imports the files.

## client/build_pine_tops.py

Closes the top of the five pines in `clients/godot/src/Game/Terrain/Trees/`. The pack hangs the topmost leaf cards
above the end of the trunk, so a camera looking down saw bare trunk between loose leaves. The script drops or lowers
those cards and puts a cap of leaf cards that meet in one point over a solid core. Needs plain Python only:

```bash
python tools/client/build_pine_tops.py
```

It changes the models in place, and a second run replaces the cap of the first. The `CAP_*` constants set its shape.
Then run `godot --headless --import` so Godot re-imports the files.

## client/build_structure_pieces.py

Builds the models of the building pieces (wall, wall with window, doorway, floor, roof, stairs, corner post) from
the Medieval Village MegaKit in `bestia-assets/third_party/`. Needs Pillow:

```bash
python3 tools/client/build_structure_pieces.py
```

It writes `structure_pieces.glb` and two texture sheets to `clients/godot/src/Game/World/Prefabs/Pieces/`. The width
and height of the door are `DOOR_OPENING`. Then run `godot --headless --import`, and look at the result in
`Dev/StructureHarness`.

## client/build_furniture.py

Builds the furniture (bed, chest, table, bookcase and more, see `MODELS`) from the Fantasy Props MegaKit in
`bestia-assets/third_party/`. Needs Pillow:

```bash
python3 tools/client/build_furniture.py
```

It writes the models and their textures to `clients/godot/src/Game/World/Props/Furniture/`. Every model is one surface
with the one material `furniture.tres`, whose textures are layers. Then run `godot --headless --import`.

## client/build_bed_clips.py

Builds the clips that lie down in the bed, idle and get up again, from clips of the master's body:

```bash
python3 tools/client/build_bed_clips.py
```

It writes `clients/godot/src/Game/World/Props/Bed/bed_clips.tres`. The clips start at the `LieSpot` of `Bed.tscn`: move
both or neither.

## client/build_street_torch.py

Builds the street torch of the towns, model and painted texture. Runs inside Blender and needs no download:

```bash
blender -b --factory-startup --python tools/client/build_street_torch.py
```

It writes `street_torch.glb` and `street_torch_albedo.png` to `clients/godot/src/Game/World/Fixtures/StreetTorch/`.
`client/propkit.py` holds what the next prop can use too. The skill `world-props` describes the whole way into the game.

## client/build_novice_dress.py

Builds the novice dress, a shirt and a pair of jeans, for both master bodies: the skinned models and their painted
textures. The cloth is cut from the body models, so run it again when one of them changes. Runs inside Blender and
needs no download:

```bash
blender -b --factory-startup --python tools/client/build_novice_dress.py
```

It writes `novice_dress_<body>.glb` and `novice_dress_<body>_albedo.png` to
`clients/godot/src/Game/Master/Gear/NoviceDress/`. Where the cloth ends on a body is in `FITS`, its colours in
`COLOURS`. Then run `godot --headless --import`.

## client/build_novice_armor.py

Builds the rest of the novice outfit for both bodies: the padded shirt with its wooden staves, belts and trousers, the
boots, and the leather helmet. It shares its cloth and paint tools with the dress in `clothkit.py`. Same requirements
as above:

```bash
blender -b --factory-startup --python tools/client/build_novice_armor.py [-- male|female [shirt|boots|helmet]]
```

Each piece writes `<name>_<body>.glb` and `<name>_<body>_albedo.png` to its folder in
`clients/godot/src/Game/Master/Gear/`. Heights in the script are those of the male body and are fitted to the female
one by its bones. The boots carry a shape `under_trousers`, a slim shaft for garments with `wide_legs`.

## client/build_novice_arms.py

Builds the novice knife and shield to `clients/godot/src/Game/Item/Equipment/`. Both use the shared palette from
`build_equipment_palette.py`, so run that one first after adding a colour.

```bash
blender -b --factory-startup --python tools/client/build_novice_arms.py
```

## client/build_skin_covers.py

Works out which skin each worn piece hides and writes it to `<piece>_<body>_covers.png` beside the model. The client
leaves that skin out. Run it again after every change to a piece or a body, it takes a few seconds:

```bash
blender -b --factory-startup --python tools/client/build_skin_covers.py [-- male|female]
```

The skill `equipment-models` describes the whole way of a piece of equipment into the game.
