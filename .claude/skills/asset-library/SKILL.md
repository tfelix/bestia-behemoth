---
name: asset-library
description: Which ready-made art packs are already on disk (the bestia-assets repo next to this one, folder third_party) - keyboard, mouse and controller prompts, cursors, UI borders, line patterns, splats, foliage sprites, particle and prototype textures, weapon, nature and character models, animations - with their licences, how to take a file into the Godot client, and how to add a new pack. Read this BEFORE searching the web for an asset, downloading a pack, or drawing or generating a UI graphic, particle texture or prop. Triggers on: Kenney, KayKit, Quaternius, itch.io, asset pack, third_party, bestia-assets, input prompt, key icon, controller button, cursor, border, frame, pattern, splat, decal, foliage, billboard, particle texture, prototype texture, placeholder texture, free asset, CC0.
---

# Asset Library

Downloaded packs live unchanged in the `bestia-assets` repo, checked out next to this one, not in this repo. The
path also works from a worktree:

```bash
ls "$(git rev-parse --path-format=absolute --git-common-dir)/../../bestia-assets/third_party"
```

Most packs have a preview image in their folder, look at it first. `third_party/README.md` there holds title, author,
source and which client files came from a pack. For a pack without an entry, read the licence file in its folder.

## What is there

| Folder | Content | Good for |
|---|---|---|
| `kenney_input_prompts_1.5` | Keys, mouse, touch and 13 controller families, 64 and 128 px, SVG, also as fonts | Key hints, control settings |
| `kenney_cursor_pack` | 182 cursors, plain or outlined, 32 and 64 px, SVG | Mouse cursors (in use: `Game/Mouse`) |
| `kenney_fantasy_ui_borders_1.0` | Nine-patch borders, panels and dividers, 48 and 96 px | Frames (in use: `Theme/Frames`) |
| `hexany_1bit_ui_panels_1.1.0` | 1-bit nine-patch panels | Frames (in use: `Theme/Frames`) |
| `kenney_pattern_pack_2_1.0` | 30 line patterns, thin and thick, 256 and 512 px, SVG | Panel backgrounds, cloth, banners |
| `kenney_splat_pack_1.0` | 36 splats, 256 and 512 px, SVG | Blood, slime and paint decals, hit effects |
| `kenney_foliage_sprites` | 50 grasses, leaves and flowers, flat and shaded, 1024 px | Billboards, foliage cards, leaf particles |
| `kenney_particle_pack` | 80 smoke, fire, spark, slash and magic textures, 512 px | Particles |
| `kenney_prototype_textures_1.0` | 13 grid textures in 6 colours, 1024 px, SVG | Placeholder surfaces, checking UVs and scale |
| `beast_pixels_crafting_materials` | One pixel art sheet of crafting materials | Item icons |
| `vertexfrog_fantasy_weapons` | 8 weapon models (FBX) with texture and icon | Weapons. **CC BY: credit is required** |
| `quaternius_stylized_nature_megakit` | 68 trees, plants, rocks and paths (glTF) | Vegetation (in use: `Game/Terrain`) |
| `quaternius_universal_animation_library`, `..._2` | Humanoid animations | Master bodies |
| `kaykit_character_animations_1.1` | Humanoid animations | Master bodies |
| `kaykit_adventurers_1.0` | Four characters with gear | Placeholder characters |

All are CC0 except where the table says otherwise.

- The borders, patterns, splats, flat foliage and most prompts are plain white on transparent. Colour them with
  `modulate` or a shader instead of saving a coloured copy. The shaded foliage is grey and takes a tint too.
- The particle pack is white on **black** without transparency. Use additive blending, or the brightness as alpha.
- Console logos and button marks in the input prompts stay trademarks of their owners. Use them only to name a button.

## Taking a file into the client

1. Copy only the files you need, next to the scene or theme that uses them. Never link to `bestia-assets`.
2. Let Godot import them and commit the `.import` file with each one.
3. Add the pack to `clients/godot/src/CREDITS.txt`, one block per pack (skill `attribution`).
4. Write in the pack's entry in `third_party/README.md` which client file came from which pack file, and what you
   changed.

## Adding a pack

1. The licence must allow redistribution, because the game ships the files. Prefer CC0. Check the page **and** the
   licence file in the download.
2. A download needs the user's OK: name the file, its source and its size.
3. itch.io: open `<pack url>/purchase` in the in-app browser, then "No thanks, just take me to the downloads", then
   "Download". The user gets a save dialog, so do not click twice. Never pay, log in or enter an email address.
4. Unpack into `third_party/<author>_<pack>_<version>/`, unchanged and with its licence file. Leave the version out if
   the licence file names none.
5. Add the entry to `third_party/README.md` and a row to the table above.

Models and icons made for this game are not packs. They have their own folders, see the README of `bestia-assets`.
