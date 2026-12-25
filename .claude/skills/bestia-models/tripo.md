# Route B: Tripo, then Blender

Read the skill `tripo-studio-mcp` first. Generating, texturing, rigging and retargeting cost credits, uploading and
exporting do not. **Name the paid steps with their credits and get the user's OK before each one.**

`creatures/scripts/MESHES.md` in `bestia-assets` lists every step with its settings. In short:

1. Read off the eyes with `faces.py` and write `ref/face.json`. The eyes come from the sheet, not from Tripo.
2. `sheets.py <id>` cleans the views. Look at all four.
   - **A tail that shows in the front or the back view comes back twice**, or three times. Hide it with `hide`, or mirror the clean half
     with `mirror`, both in `face.json`. This was the reason for nearly every mesh that had to be made again.
   - The same goes for smoke, loose cloth and seaweed. Build what hangs loose in Blender.
3. `tripo_multiview_to_model`, **Smart Mesh P1 with texture, 45 credits**, one or two minutes.
   P2 (110 with texture) gives quads and no better shape, and HD (20) gave holes and lost the tufts.
4. Export as FBX, free, into `generated/<identifier>_p1.fbx`, and a line in `generated.md`.
5. `clay.py` draws the mesh with a grid. Read off the joints there and write the build script with the kit of the table below.
6. `build_all.sh <identifier>`, look at both pictures, go on with step 6 of the skill.

## The kits

| Kit | For | Copy | Joints are read from |
| --- | --- | --- | --- |
| `quadruped` | Four legs, also with wings (`wing`) or more than one head | `cackler`, `frost_wyvern`, `hydra` | `joints.py`: pixels of `ref/tripo/left.png` |
| `upright` | Two legs, stubs, robes, trees, birds | `pecklet`, `hill_ogre`, `banshee`, `storm_heron` | `joints.py`, or `clay.py` with `grid=True` |
| `crawler` | Any number of pairs of legs, claws, feelers, wings | `stingtail`, `hive_queen`, `rafflesia_queen` | `clay.py` |
| `serpent` | No legs: snakes, fish, a head on a stem | `sidewinder`, `leviathan`, `snapvine` | `clay.py` |
| `bipedkit` | A body as tall and slim as a master, with the master's own clips | `drowned_one` | see below |

All of them take the options of `tripobody`:

| Option | When |
| --- | --- |
| `mend=[…]` | A second arm beside the one with the staff, a blade without thickness, a splinter. `parts.py` lists the loose parts |
| `trust=1.` | Tripo's paint is blotchy. The sheet alone decides then |
| `dye=…` | The sheet does not show a place, such as the top of a back. `tripobody.calm` clears speckles of two colours, see `puffcap` |
| `plain=[…]` | A small part of one colour is blotchy, because Tripo gives it hardly any room in the texture, see `lurelight` |
| `most=…` | The build prints more triangles than the budget. Up to 250 of them are the cells of the eyes, cut in afterwards |
| `repaint`, `centre` | See the top of `tripobody.py` |
| `held=…` (`upright`) | A weapon follows the hand and nothing else |

What went wrong more than once:

- **A walk slides or a leg kinks.** The joint does not lie inside the leg, or the last bone is long. Move the joint, not the clip.
- **A cape or a robe bends like skin.** Give it bones of its own (`cape`), or widen the skull and chest with `skull` and `stiff`.
- **An eye lands on the snout or is drawn twice.** The box in `face.json` is wrong, or the face is turned in the front view.
- **A death leaves something upright**: a tail or a crest needs a pose in `limp`.

## A body on two legs

`creatures/scripts/bipedkit.py` does the work, `drowned_one/drowned_motion.py` is the example to copy: `BONES`, the list of
clips, `weigh`, `walk` and `animate`.

- `Biped` takes the head and tail of each bone in the bestia and gives it the axes of the master's bone. A pose is then
  the master's rotation of that bone. Leave out what the budget does not need, like single fingers.
- The clips are those of the client's `Game/Master/MaleBody/male_body.glb`. Look there before you make one by hand.
- `walk()` mixes jogging into the legs until a foot on the ground moves back at the `moveSpeed` of the species.
- Heat weights are only a start. They gave the collar to the head and the sides of the shirt to the arms. Set loose parts
  by hand: long hair on the back follows the shirt, not the head.
- **What lies on clothes is pinned to them.** The same weights are not enough, because the large triangles of the clothes
  bend in another way. `Clothes.pin` ties each point to the triangle under it, `Clothes.fit` finds the weights that follow
  it in all clips, and `hang_strands` moves the free ends. They may only swing away from the clothes.
- A body on the ground: no lean, no swing (`sway=0`), and the lowest point sinks in a little, or it seems to float.

The build prints a summary. Read it after every run:

| Value | Good | Else |
| --- | --- | --- |
| `stretched`, the edge that grows most | below about 0.25 m | A point there has a wrong weight |
| `hidden`, parts of the strands under the clothes, per clip | up to 2 %, an arm pressed against the body | It shows in the game |
| Places of loose parts under the clothes at rest | 0 | Lay them on again |
