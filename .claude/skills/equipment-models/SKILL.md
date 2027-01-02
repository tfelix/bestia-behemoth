---
name: equipment-models
description: How a piece of equipment gets its 3D model - from the concept sheet to armour, clothes, boots, helmets, weapons and shields that a master wears or holds in the Godot client. Holds the triangle budget per piece and for the whole dressed master, the check for it, how worn gear is fitted to both bodies, how the skin under it is left out, the wiring in the client, and the mistakes that were already made. Read this BEFORE modelling, generating, fitting, trimming or exporting equipment, and when equipped gear does not show on a character or skin pokes through it. Triggers on: equipment model, armor, armour, clothes, garment, boots, helmet, shield, weapon, sword, knife, gear, worn_part, held_scene, worn_parts, WornPiece, covers, VisibleSkin, clothkit, build_novice_armor, triangle budget, polygon budget, clipping, skin poking through, gear not visible.
---

# Equipment Models

There are two kinds of gear:

| | Worn | Held |
| --- | --- | --- |
| What | Clothes, armour, boots, helmets | Weapons, shields, torches |
| Model | One skinned mesh **per body**, on the body's bones | One rigid mesh for both bodies |
| Texture | Its own painted albedo | The shared palette, material `equipment` |
| Item field | `worn_part` | `held_scene` |
| Example | `tools/client/build_novice_armor.py` | `tools/client/build_novice_arms.py`, `build_sword.py` |

Creatures: [bestia-models](../bestia-models/SKILL.md). Props: [world-props](../world-props/SKILL.md).

## Triangle budget

**Read this before you model, and check it before you show anything.** The numbers come from
`content/docs/client/world/render-budget.md` in `bestia-docs`, which also says why.

| Piece | Triangles |
| --- | --- |
| Chest | 600-1,200 |
| Legs | 400-700 |
| Boots, pair | 150-300 |
| Gloves, pair | 100-250 |
| Helmet | 200-500 |
| Shoulders, pair | 100-300 |
| One-hand weapon | 100-300 |
| Two-hand weapon, staff, bow | 200-500 |
| Shield, cape | 100-300 |
| **Dressed master with everything** | **3,000-4,500** |

- A piece that dresses two regions, like a shirt with trousers, may spend both budgets.
- A generator ends with `clothkit.report(name, model, *kinds)`. It prints `NOT WITHIN the budget` if the piece is too big.
  A model from somewhere else needs the same check by hand.
- Check the **whole master** too, in Godot: add up the index counts of every visible `MeshInstance3D` under the
  `MasterVisual`. The full novice set is 4,256 on both bodies.
- At the default zoom a master is about 105 pixels tall. Rivet heads, straps, seams, stitches and folds belong into the
  texture.

What saves triangles without being seen:

| Part | Do |
| --- | --- |
| Cloth cut from the body | `thin_out` right after `relax`, before any border is sewn on: a border gets its columns from the edge |
| Borders | One strip that goes back in (`turn_in`). No lip, no hem with a thickness |
| Boot shaft, strap, belt | 8 columns for a boot, 14 for a belt. A strap that lies flat is paint |
| Boards and plates | A tray without a back. Close the back only where someone can look under it |
| Round things | 16 segments for a shield, 10 for its boss |

## Order of work

1. **Concept sheet.** Front, side and back of the bare game body wearing the piece, orthographic, plain grey. Give the
   image generator a picture of the real body, or the proportions will not fit. Held items: front, side and back.
2. **Raw files** go to `bestia-assets/master/gear/<set>/ref/` or `items/<identifier>/ref/`.
3. **Model**, male first. Heights are written for the male body, `Body.height` finds the same place on the female one.
4. **Budget check**, see above.
5. **Show the user** the renders beside the sheet before it goes into the client.
6. **Skin covers**, see below.
7. **Client**, then look at it there on both bodies: standing, walking, striking, from behind, and with every piece it
   can be combined with.

Run generators in the background (`blender -b`). `load_body` resets the whole Blender file, so never run them in the
user's open Blender. Load the finished `.glb` there instead, in a scene of its own.

## Skin under the gear is not drawn

`VisibleSkin` removes every triangle of the body that a worn piece hides. That keeps the master within budget and
stops skin from poking through clothes. Which triangles these are is in `<piece>_<body>_covers.png`, white in the UV
layout of the body:

```bash
blender -b --factory-startup --python tools/client/build_skin_covers.py
```

- It reads the finished `.glb` files, so it works for any piece, however it was made.
- **Run it after every change to a piece or to a body**, or there will be holes or skin in the wrong place.
- Only the outside of a face hides skin, as the client does not draw the back. A piece that hides less than you expect
  has faces that are turned the wrong way.
- It only removes skin. Two garments can still poke through each other, for example wide trousers and boots.

## Client

Worn gear, in `clients/godot/src/Game/Master/Gear/<Piece>/`, for each body:

1. `<piece>_<body>.glb`, `_albedo.png`, `_covers.png`, and a `.tres` material. Copy the material and all `.import` files
   from `NoviceArmor/`, replace the names and remove the lines `uid`, `path` and `dest_files`.
2. `<piece>_<body>_piece.tres`: a `WornPiece` with the model and the covers.
3. An entry in `worn_parts` of `MaleBody.tscn` and `FemaleBody.tscn`.
4. On the item in `Game/Item/DB/`: `worn_part`, and if it applies `hides_hair` (the whole hairstyle disappears) or
   `wide_legs` (trousers that fall over the boots).

Boots need the shape key `under_trousers`, a slim shaft for garments with `wide_legs`.

Held gear, in `clients/godot/src/Game/Item/Equipment/`: `<id>_<name>.glb` with the `.import` of `18_iron_sword.glb`, and
`held_scene` on the item. The origin is the middle of the grip and the blade points along +Z in Blender. The face of a
shield looks to +Y in Blender, away from the arm.

Then `dotnet build` and `godot --headless --path clients/godot/src --import`.

## Gear does not show on a character

Nothing is logged for a piece without a model. Check in this order:

1. The item has `worn_part` or `held_scene`.
2. The part is in `worn_parts` of **both** bodies.
3. The `.glb` holds a mesh. One of about 130 bytes is empty: nothing was selected at the export.

## Mistakes already made

| What you see | Why | Fix |
| --- | --- | --- |
| Three of five pieces far over budget | Modelled first, looked up the budget afterwards | Budget table first |
| Boards or belts with dents, sunk into the cloth | They were fitted to the thinned out cloth | Fit them to the cloth before and after thinning, merged |
| Cloth pokes through a board between two of its rows | The board was only fitted at its rows | Look at the heights between them too |
| Boards poke through a belt | The belt cuts the corner between two of its columns | Push both columns out by what lies between them |
| Shaft of the boot is gone, in Blender only | A new shape key starts switched on | `slim.value = 0` |
| A gap shows the ground through the model | Faces have no back in the client | Share the corners of both parts, or let them overlap |
| Shield faces the body | The grip is turned by 180 degrees in the hand | Face to +Y in Blender |
| Arm pokes through the shield | Grip too close to the boards | 6 cm between them |
| Wrong hand or foot moves | Mirrored corners kept their bones | Swap `.l` and `.r`, see `add_mirrored` |
