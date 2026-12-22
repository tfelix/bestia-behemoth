---
name: icon-generation
description: How to generate item and skill icons for the Godot client with Pixellab (pixellab.ai) - the script tools/client/generate_icons.py, how its prompt is built, a worked prompt, the shared-PNG trap, and the import/cleanup after a run. Read this BEFORE generating, regenerating or replacing any item or skill icon. Hard rule inside: at most 2 variants per generation round; more needs the user's explicit OK. Triggers on: icon, item icon, skill icon, Pixellab, pixellab.ai, generate_icons, generate an icon, new icon, regenerate icon, PIXELLAB_SECRET, pixel art icon.
---

# Generating Icons with Pixellab

## The rule: at most 2 variants per round

Generate **at most 2 candidates per round**. Every round costs real money (about $0.024 per image).
More than 2 in one round, or starting another round on your own, needs the user's **explicit OK in chat**.
`VARIANTS = 2` in the script enforces it; never raise it, and never patch it higher from a wrapper script,
without that OK. When neither candidate fits, show both, say what is off, and ask before the next round.

## The tool

`tools/client/generate_icons.py` (usage and setup in `tools/README.md`). Model `pro-flash`, endpoint
`POST https://api.pixellab.ai/v2/create-image-pro-flash`, 64x64, `no_background`, then polling
`/v2/background-jobs/<id>`. The token is in `$PIXELLAB_SECRET` (usually already set on this machine).
Every candidate and raw reply lands in `pixellab/` of the `bestia-assets` repo beside the main checkout
(`$BESTIA_ASSETS` overrides it), whichever worktree the script runs in.

The script's review loop needs a real terminal (`input()`), so from a Bash tool call it cannot run
interactively. Drive it from Python instead, importing the module:

```python
import sys; sys.path.insert(0, "<repo>/tools/client")
import generate_icons as g
asset = next(a for a in g.discover_items() if a.id == 950)   # discover_skills() for skills
client = g.Pixellab(os.environ["PIXELLAB_SECRET"])
images = client.generate_round(prompt)                       # VARIANTS images, i.e. 2
print(g.save_candidates(asset, images))                      # path of the numbered contact sheet
```

Read the sheet PNG to look at it, send it to the user (SendUserFile, display render), and let them pick.
Then copy `bestia-assets/pixellab/<kind>/<stem>_<stamp>_<n>.png` to the asset's PNG.

`--dry-run --only <id>` prints the prompt the script would use, at no cost.

## Prompt

`build_prompt` = prefix + `<name> (<hint>).` + the first paragraph of the English description from
`items.csv` / `skills.csv`. Prefixes (constants at the top of the script):

- items: `ITEM_PREFIX` - "...no monsters, no characters. It is an inanimate item:" (without it the model
  drifts to creatures)
- master/guild skills: `STYLE_PREFIX`; bestia skills (id >= 2000): `BESTIA_SKILL_PREFIX` (no people)

Game-rules text (card counts, rarities, stats) does not help the model. When the generated prompt would
leave the object ambiguous, replace the description part with a purely visual one: shape, material,
colours, and what it is **not**. Worked example, item 950 First Hunt Booster (first round picked, 2026-12-21):

> `ITEM_PREFIX` + " a sealed trading card booster pack: a tall glossy foil wrapper bag with crimped, serrated
> seal strips at the top and bottom edges, slightly puffy and wrinkled, shiny metallic red and gold foil with
> a small emblem in the middle. Not a single flat card, a closed foil packet."

## Trap: shared PNGs

`install_icon` writes to the PNG the `.tres` already points at. Several items share one placeholder
(all `*_card.tres` use `Game/Item/DB/card.png`), so a normal run on one of them would overwrite the icon of
every card. Before installing, check the `.tres` `ext_resource ... Texture2D path=`. If it is not
`<id>_<name>.png`, give the asset its own PNG named after the `.tres` and repoint that path line. Leave the
shared file alone.

## After installing

1. Create the `.import`: in a worktree where the user's editor is not open, run
   `<godot console exe> --headless --path clients/godot/src --import`. If the user's editor is open on that
   project, let the editor do it instead. The first run can segfault while reimporting the translation
   CSVs and leave `Localization/*.translation*.tmp` files behind: delete them and run it again.
2. The import rewrites ~hundreds of tracked `.import` files with CRLF only. List the real changes with
   `git diff --ignore-cr-at-eol` per file, then `git checkout --` everything else.
3. Import options for item icons stay at the defaults the other item icons use (lossless, no mipmaps).
   Skill icons have their own settings: see "Icons" in `.claude/skills/skill-system/SKILL.md`.
4. Commit the PNG, its `.import` and the `.tres`. `./gradlew checkItemDb` / `checkSkillDb` lists
   "`_DESC` ... missing/stale" lines that are unrelated CRLF noise.
