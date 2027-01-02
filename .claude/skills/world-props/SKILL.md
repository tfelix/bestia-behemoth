---
name: world-props
description: How a new prop gets into the game world - from a concept image to a low poly model with a painted texture, built by a script in Blender, then wired into the Godot client, the zone server and the world generator. Holds the prompt for the concept image, the order of work, the shared propkit, the rows every new kind needs, how to place props in towns, the checks, and the mistakes that were already made. Read this BEFORE modelling, texturing or exporting a prop, or adding a StaticEntityKind or FixtureKind. Triggers on: prop, props, static entity, StaticEntityKind, FixtureKind, prop-kinds.yml, PropAppearance, set dressing, DressingStage, street torch, lantern, furniture, decoration, concept image, propkit, build_street_torch, PropHarness, low poly model, albedo bake, UV layout, edge highlights.
---

# World Props

The street torch is the worked example: `tools/client/build_street_torch.py` holds only its shape, `tools/client/propkit.py`
everything another prop can use too. Creatures have their own way: [bestia-models](../bestia-models/SKILL.md).

First look for a ready model: [asset-library](../asset-library/SKILL.md).

## Order of work

| Step | Ends with | The user |
| --- | --- | --- |
| 1. Concept image | One picture of the prop | picks it |
| 2. Measure | Radius and height of every part, in metres | |
| 3. Shape and texture | A build script, `.glb` and `_albedo.png` | **sees it beside the concept** |
| 4. Client | Import, material, scene, row, picture from `PropHarness` | **sees it in the game's light** |
| 5. Server | Kind and `prop-kinds.yml` row | |
| 6. Placement | A plan of a town with the props on it | sees the plan |

### 1. Concept image

Ask for one object, whole, on plain grey, seen from the front and a little from above:

> Concept art of a single [prop], game asset, stylized low poly with hand-painted textures, chunky proportions, large
> bevelled shapes, light hand-painted strokes on the edges, few materials: [stone, wood, bronze]. Whole object in frame,
> front view from slightly above, plain light grey background, soft even light, no ground shadow, no text, no [fire].

Name what must **not** be in it. Fire, smoke and light belong to the scene in Godot, never to the model.

### 2. Measure

Decide the real height first, a master is 1.80 m tall. Then read pixel widths and heights off the image and scale them.
Guessed proportions cost more rounds than anything else.

### 3. Shape and texture

Write `tools/client/build_<name>.py` with a `Prop`, call `finish`, and run it:

```bash
blender -b --factory-startup --python tools/client/build_street_torch.py
```

It takes about a minute, nearly all of it the bake. With Blender open you can run the same file through the Blender MCP:
it works in a scene of its own and leaves the rest of the user's file alone.

| Part | Use |
| --- | --- |
| Post, collar, plate | `lathe` |
| One stone | `block`, with `chips` for broken corners |
| Ring of stones | `ring_of_blocks` |
| Coal, rubble | `lumps` |
| Inside of a hole | `hollow`: flat dark, takes no texture space |
| Anything else | `face` with your own UVs in metres |

- **Share the texture.** Build only `own_sides`, `finish` turns the copies round the axis. More symmetry means more
  texels for each side, but the same crack shows up more often. Two was right for the torch.
- **One chart for one surface.** All sides of a post are one plateau in the texture. Blocks unfold like paper models.
  Never use Blender's Smart UV Project: it tears the parts to pieces and lays them on top of each other.
- **No light in the texture.** The strokes on the edges and the dark corners are paint, the sun comes from Godot.
- **Strokes must look like a hand made them.** `edge_strokes` varies width and brightness and leaves gaps. On wood it
  only follows the grain, across it the post looks like plaid.
- Budget: the torch has 2,000 triangles and one 1024 px texture. A smaller or plainer prop needs less.

A new material is a row in `COLOURS`, plus its own look in `paint_material` if it has one.

`finish` warns when a look goes through a hole. Take it seriously: Godot does not draw the back of a face, Blender does,
so a hole that is invisible in Blender shows the ground behind the prop in the game.

### 4. Client

Files go to `clients/godot/src/Game/World/Fixtures/<Name>/`. Copy the setup of `StreetTorch/`:

1. `<name>.tres`: a `ShaderMaterial` with `prop.gdshader` and the albedo, specular 0.2, roughness 0.95. See
   [One shader for solid props](#one-shader-for-solid-props).
2. Both `.import` files from `StreetTorch/`, with the names replaced and the `uid`, `path` and `dest_files` lines
   removed. They hold the external material and the VRAM compression with mipmaps.
3. `<Name>.tscn`: the model, and a `Marker3D` where an effect will sit (`FlameAnchor` on the torch).
4. A row at the end of `Kinds` in `PropAppearance.cs`, at the kind's ordinal. `NaturalHeight` is the height of the model.
   A prop with one surface and no child nodes that stands around in masses can use `MeshPath` instead: it is batched.

Then `dotnet build`, `godot --headless --path clients/godot/src --import`, and look at it:

```bash
DISPLAY=:0 godot --path clients/godot/src --resolution 1600x900 res://Dev/PropHarness/PropHarness.tscn -- --kind=128 --height=2.2 --out=/tmp/prop.png
```

`--kind` is the ordinal of the `StaticEntityKind`. Also take one with `--distance=3` and one with `--hour=23`.

`--wet=1` and `--snow` show it in the weather. `Dev/StructureHarness` takes both too, for houses.

#### One shader for solid props

Everything solid is drawn with `Game/World/Shader/prop.gdshader`: it draws rain and snow in the same pass. A
`StandardMaterial3D` works too, but gets the weather as an overlay, which is a second draw. Only what is see-through or
unshaded, like a flame, keeps one.

- **One mesh, one surface.** Every surface is a draw of its own. A model that needs several textures names a layer of a
  texture array per vertex in its second UV, like the furniture (`build_furniture.py`, `furniture.tres`).
- **One material for many.** A prop in one plain colour uses `Props/prop.tres` and sets its colour on the node:
  `instance_shader_parameters/prop_colour`. `prop_glow` lets it glow. Never duplicate a material for a colour.
- **`prop_dry`** is for what stands under a roof. `Indoors` and `KeptDry` in `PropAppearance` set it.
- Set these on a node only where they differ: each node that has one takes a block of a buffer of limited size.
- Houses use the same code as `structure_piece.gdshader`, which also dissolves the storeys over the player.

### 5. Server

1. `StaticEntityKind`: append the kind **at the end**. The ordinal goes over the wire.
2. `prop-kinds.yml`: a row with HP and collider. The boot fails without it.
3. Only if the world generator places it: append it to `FixtureKind` in worldgen too. The server finds
   `FixtureKind.X` as `StaticEntityKind.FIXTURE_X`.

Two branches that both append a kind get a merge conflict and a wrong ordinal in one of them. Check all three lists
after a rebase.

### 6. Placement

Set dressing is placed in `DressingStage`, a marker per prop. For dense things, thousands to a town, see `FixtureProps`,
which derives them per chunk. Read [worldgen](../worldgen/SKILL.md) and [world-versioning](../world-versioning/SKILL.md)
first: raise the stage's `version`, add a new parameter to `digest()`, and pin `WorldParamsTest` again.

- The chunk tier silently drops a fixture that stands on paving or in a house. Test how many survive, as
  `DressingStageTest` does for the torches.
- A town's main street lies on top of a road that is wider than it. Measure from the wider one, or exactly the main
  streets stay empty (`widestKerbAt`).
- Draw a plan of one town, streets, houses and props, and look at it. A count per town looked fine while the main
  street had no torch at all.

## Mistakes already made

| What you see | Why | Fix |
| --- | --- | --- |
| Slit in a post, only in Godot | The random width of a cut corner went below zero and the face turned inside out | Keep a lower limit, see `lathe` |
| Jagged borders in the texture | A bake has no edge smoothing | Bake at twice the size and scale down |
| Bright blotches on large stones | Large faces counted as chamfers | Tell them by width, not by area |
| A plate shows a gap from below | It starts outside the part it sits on | Let parts reach a little into each other |
| The default cube is in the `.glb` | The export takes every scene | `use_active_scene=True` |
| `layer is from another mesh` | A layer handle does not survive a copy of the mesh | Get the layer by name again |
