# Route B: Tripo, then Blender

Read the skill `tripo-studio-mcp` first. Generating, texturing, rigging and retargeting cost credits, uploading and
exporting do not. **Name the paid steps with their credits and get the user's OK before each one.**

1. Check by eye which side each view shows. On the blob's sheets a face that looks to the left of the picture is the
   creature's left side.
2. Clean the views in `ref/tripo/` with a script beside them. `drowned_one/ref/tripo/prepare_views.py` is the example, run it
   with `blender -b --factory-startup --python`.
   - The same ground line and height in all four, the creature in the middle. `ashpelt_wolf/ref/tripo/prepare_views.py` does
     only that. The sheet drew the wolf's side views 7 % smaller, and in the back view the tail hangs below the paws, so
     measure from the ears to the soles.
   - Paint over what hangs loose and what lies on the clothes. Tripo melts seaweed or rags into the body, so build those
     in Blender.
   - Clean the edges well: a rest of seaweed at the hair came back as a ball beside the cheek.
   - A side view that is worse than the other is replaced by its mirror image.
3. `tripo_multiview_to_model` with **Smart Mesh P1** (`Nexus-v1.0-20260214`), **no texture**: 35 credits, a few seconds. The
   face limit counts triangles: 3,000 gave 3,204. P1 knows neither quads nor symmetry. The wolf came out closed, with
   tips on the fur and toes on the paws.
   - Smart Mesh P2 costs 100 credits and gives quads, 2.2 to 2.3 triangles per face of the limit. Only for a body that P1
     gets wrong.
   - HD v3.1 with quads costs 20 credits. Do not use it: at 3,000 triangles it melted fur, toes and ears.
   - Leave room in the budget for what you add.
4. Export as FBX for Blender into `generated/`, with a text file that names the settings, the model id and the result.
   Models come 1 m tall and facing +X, without UVs.
5. In Blender, by a `build_<identifier>.py` that starts from the file in `generated/`: scale, ground, facing, the flaws, the
   loose parts. Lay the outline over the cleaned views first, 90 % overlap is good. Tripo keeps hair, arms and feet as
   parts of their own, which makes colours and weights easy.
   - A part you replace has to go completely. The drowned one's old hair stuck through the new one.
   - Lay loose parts on from outside (a ray towards the body) and count the places that end up under the clothes: it must
     be 0.
   - Mark parts with an attribute on the points, not with a range of indices. Deleted points shift the indices.
6. Texture: UVs, flat colours and a face atlas (step 3 of the skill). Tripo's texture would bring the sheet's black lines.
7. Rig and clips of a body on two legs come from the master, for free, see below. Tripo's rig (20 credits) and its clips
   (10 each) are for what that does not fit.
8. Go on with step 6 of the skill.

## A body on two legs

`creatures/scripts/bipedkit.py` does the work, `drowned_one/drowned_motion.py` is the example to copy: `BONES`, the list of
clips, `weigh`, `walk` and `animate`.

- `Biped` takes the head and tail of each bone in the bestia and gives it the axes of the master's bone. A pose is then
  the master's rotation of that bone. Leave out what the budget does not need, like single fingers.
- The clips are those of `master/base_male/base_male.blend`. Look there before you make one by hand.
- `walk()` mixes jogging into the legs until a foot on the ground moves back at the `moveSpeed` of the species.
- Heat weights are only a start. They gave the collar to the head and the sides of the shirt to the arms. Set loose parts
  by hand: long hair on the back follows the shirt, not the head.
- **What lies on clothes is pinned to them.** The same weights are not enough, because the large triangles of the clothes
  bend in another way. `Clothes.pin` ties each point to the triangle under it, `Clothes.fit` finds the weights that follow
  it in all clips, and `hang_strands` moves the free ends. They may only swing away from the clothes.
- A body on the ground: no lean, no swing (`free`), and the lowest point sinks in a little, or it seems to float.

The build prints a summary. Read it after every run:

| Value | Good | Else |
| --- | --- | --- |
| `stretched`, the edge that grows most | below about 0.25 m | A point there has a wrong weight |
| `hidden`, parts of the strands under the clothes, per clip | up to 2 %, an arm pressed against the body | It shows in the game |
| Places of loose parts under the clothes at rest | 0 | Lay them on again |
