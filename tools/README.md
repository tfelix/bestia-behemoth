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

## client/build_master_parts.py

Builds the swappable parts of the female master (bald head, faces, hairstyles, and the base body in underwear)
from the free
[KayKit Adventurers 2.0](https://kaylousberg.itch.io/kaykit-adventurers) pack. Runs inside Blender:

```bash
blender -b --factory-startup --python tools/client/build_master_parts.py -- ~/Downloads/KayKit_Adventurers_2.0_FREE
```

It writes `clients/godot/src/Game/Master/Parts/master_parts.glb`. Open the Godot editor once (or run
`godot --headless --import`) so it re-imports the file. New faces and hairstyles go at the end of
`FACE_SOURCES` and `HAIR_SOURCES`, so stored masters keep theirs. The male master does not use these parts: his model
is `clients/godot/src/Game/Master/MaleBody/male_body.glb`.

## client/build_tree_stumps.py

Cuts each tree model in `clients/godot/src/Game/Terrain/Trees/` down to the stump a removed tree leaves
behind. Runs inside Blender and needs no download:

```bash
blender -b --factory-startup --python tools/client/build_tree_stumps.py
```

It writes `Stump_<Tree>.gltf` and `.bin` next to each tree, and `Stump_EndGrain.png`, the cut face they share.
Each stump keeps its tree's model space, so the client scales it with the tree's natural height. Change a cut
in `CUT_HEIGHTS`. Then run `godot --headless --import` so Godot re-imports the files.
