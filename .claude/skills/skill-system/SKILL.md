---
name: skill-system
description: Explains how zone-server's skill catalog (skills.yml), the master skill tree (master_skill_tree.yml), and the Godot client's Attack DB (clients/godot/src/Game/Attack/DB/*.tres) relate to and must stay in sync with each other, including the description -> skills.csv translation pipeline. Read this BEFORE adding/renumbering a skill, changing a master's learnable skill tree, adding/editing a skill description, or investigating why a skill shows up wrong (or not at all) in the client Skills window. Triggers on: skills.yml, master_skill_tree.yml, AttackResource, AttackDB, skill_id, description_key, skills.csv, MasterSkillTreeRegistry, MasterSkillTreeNode, GetSkillsHandler, SkillListSMSG, skill tree, learnable skill, max_level.
---

# Bestia skill system: catalog, master skill tree, and the client DB

Three files define one skill, and they are **not** loaded from each other at runtime —
each is parsed independently at boot (server) or at editor/runtime load (client), so
nothing fails loudly if they drift. Keeping them aligned is a manual discipline, not an
enforced invariant.

## 1. `servers/zone-server/src/main/resources/skills.yml` — the skill catalog

The single source of truth for skill _identity_. Every skill that exists anywhere in the
game (master-castable, bestia-species, item-taught) gets one entry here, loaded by
`servers/zone-server/.../boot/SkillImporterBootRunner.kt` into the `skill` table (`Skill.kt`):

- `id` (Long) — the numeric id used **everywhere downstream**, including the wire
  protocol (`SkillListSMSG.SkillListEntry.skillId`) and the client. Ids are
  hand-assigned in the YML and never reassigned by the DB.
- `identifier` — string name (e.g. `M_BLESSING`), used to cross-reference from
  `master_skill_tree.yml` (below) instead of hardcoding ids there.
- `script` / `needsLineOfSight` / `manaCost` / `range` / `targetType` — behaviour. **`script`
  is also what decides whether the skill can be cast at all**; there is no `type` field. See
  "Castable, passive, unimplemented" below.
- `strength` — vestigial. Nothing reads it: a skill's damage comes out of its script, and a
  basic attack's comes from the weapon.
- `requiredLevel` — **not** used by the master skill tree; per-bestia-species skill
  unlocks are a third, separate mechanism.
- `description` (optional) — flavor plus technical section in BBCode, English only (§5 has the shape). When present,
  it's the authoritative source for the skill's English description and gets synced by
  `syncSkillDb` into `clients/godot/src/Localization/skills.csv` (see the translation
  pipeline below). Skills without a `description` here are still hand-authored directly
  in `skills.csv` until someone backfills one.

**A master skill's identifier starts with `M_`** (`M_BLESSING`, `M_HEAL`), so the plain name stays free for a
bestia skill. It is not cosmetic: the `skill` table's unique key on `identifier` is case-insensitive in MariaDB,
so a master `BLESSING` and a bestia `blessing` cannot coexist. The importers refuse such a pair at boot.
The `SkillId` constant carries the prefix too, and so does the client file (`6_m_blessing.tres`).

**Four id ranges, and the file is in id order**: master skills are `1`-`999` (`# MASTER SKILLS`, first),
guild skills `1000`-`1499` (`# GUILD SKILLS`), Order skills `1500`-`1999` (`# ORDER SKILLS`), and every
bestia-species/item skill is `2000` and up (`# BESTIA SKILLS`, last, because it is the range that keeps growing;
the docs' `data/attacks.yaml` assigns those ids). Within a range the ids are contiguous with no gaps (master 1-168,
guild 1000-1020, Order 1500-1518, bestia 2000-2162) and assigned in file order, so a new skill takes the next free id at
the end of its range and the file stays ascending. Master, guild and Order skills are not expected to outgrow
their ranges. Not enforced by code
(apart from `SkillDbSyncTask.BESTIA_SKILL_IDS`, `>= 2000`), just keep following it. The ranges were last
closed up on 2026-11-15: a removed skill's id is not left as a hole any more, so a branch that adds a skill
or names one by number has to re-map (see `docs/mechanics/master/` for the master skill trees design).

**Order skills are 1500-1999.** A master sworn to an Order holds them through `FactionSkillGrant`, a
`SkillGrant`, and they are listed with `from_order` in the master's skill list.

**Guild skills are 1000-1499.** The guild learns them, not a master:
`guild_skill_tree.yml` is their tree (loaded into `GuildSkillTree`), the guild's levels live in
`guild_skill_level`, and a master casts an active one through the `SkillGrant` port when its rank may use guild
skills. `syncSkillDb` reads that tree too and puts their Attack DB entries under `tree = "GUILD"`, which the
master's Skills window never lists; the guild window's Skills tab draws them.

**Two ids are load-bearing outside the content files, so renumbering is no longer free:**

- `M_BASIC_SKILL` is **pinned at id 1**. The Skills window has to name it to draw the tree
  gate (`skills.gd`'s `BASIC_SKILL_ID`), and an id is the only handle the client has —
  the wire carries ids and the Attack DB is keyed by them. Moving it means editing that
  constant too.
- `MultiPlayerJourneyScenario` hardcodes real ids from this file
  (`BLESSING_ID`, `HEAL_ID`, `MAGIC_SENSE_ID`) to drive an end-to-end investment.
- The client names a few by number: `scry_view.gd` (`M_SCRY`), `resource_sonar.gd` (`M_RESOURCE_SONAR`),
  `emblem_picture.gd` (`GUILD_EMBLEM`), and the guild tree's `CELLS` grid and `NEEDS_STRONGHOLD` list in
  `UI/Guild/`. Each names its skill in a comment; grep the old number when ids move.

Everywhere else, code resolves a skill by `identifier` through `SkillRepository`, and the
identifier itself comes from the **`SkillId` enum** (`servers/zone-server/.../skill/SkillId.kt`) —
`skills.findByIdentifier(SkillId.M_CARPENTRY)`, via the typed overload in `SkillRepository.kt`.
Prefer that; never a string literal. And note that renumbering an **existing** id needs a
database wipe: `YmlImporterBootRunner` matches rows by identifier and
`Skill.updateContentFrom` deliberately does not copy `id`, so an edit here silently leaves
the old id in the `skill` table while every other file says the new one.

### `SkillId` — the identifiers code names

`SkillId` holds one constant per skill that *code* has to name (15 today: `M_BASIC_SKILL`, the
eleven crafting skills `MasterCraftBonusService` reads, the two weather skills, and
`MEDITATION`). It carries **no numeric id** — unlike `DialogId` and `StatusEffectId`, which do —
because a skill's id is content owned by this file and copying it into code would give a
renumbering a second place to be right.

`SkillCatalogBootValidator` fails the boot if a `SkillId` constant names no row in `skills.yml`,
and `SkillCatalogBootValidatorTest` fails the build for the same drift without needing a
database. Worth a dead boot because the failure is otherwise silent: every call site resolves
the identifier lazily and degrades to "nobody knows this skill", so a renamed skill turns a
crafting bonus or a permission gate inert with nothing saying so (`BasicSkillGate` even fails
*open* by design).

**The check runs in one direction only** — the reverse of `DialogCatalogBootValidator` and
`StatusEffectCatalogBootValidator`. A catalogued skill with no `SkillId` constant is the normal
case for most of the file, so **adding a skill stays a content-only edit**. Add a constant only
when code has to name the skill; `PassiveSkillScript.skill` (typed `SkillId`) is the one API that
requires one.

### Castable, passive, unimplemented — and why there is no `type`

`skills.yml` used to carry a `type` (`MELEE_PHYSICAL`, `NO_DAMAGE`, `PASSIVE`, ...). It is gone,
because it meant two unrelated things at once: how damage is calculated, and whether the entry may
be activated. The one question that survives is answered by `script` alone:

| `script` in `skills.yml` | meaning |
| --- | --- |
| names a `SkillStrategy` bean (`casting/scripts/`) | **castable** — an active skill |
| absent | not castable: a passive, or a skill nobody has written yet |
| present but no such bean | not implemented; `SkillScriptBootValidator` warns at boot |

`SkillStrategyFactory.isCastable` is the single place that answers it.

A passive that *does* have a stat effect still leaves this column empty: a `PassiveSkillScript`
declares its own `skill` (a `SkillId`) on the bean rather than being named from the YAML, so `script`
stays one vocabulary — see that interface's KDoc for the full argument. This is what makes
`syncSkillDb`'s `is_passive = (script == null)` exact, since a Gradle task cannot see Spring beans.

A skill must never be castable *and* named by a `PassiveSkillScript` —
`PassiveSkillScriptRegistry.bind` fails the boot if it is, because the two would read the same
invested level with nothing deciding which one a point bought.

### A basic attack is not a skill

A sword swing, an arrow, a mob's bite has **no entry in this file at all**. It is a `BattleAttack`
(`battle/attack/BattleAttack.kt`) resolved by `AttackStrategyFactory` → `AttackStrategy` and run by
`AttackExecutionService` — no catalogue row, no script, no mana, no cast bar. That split is why
`AttackType` still exists (it selects the melee/ranged/magic formula) but no longer appears in
`skills.yml`.

Both sides of the game reach it the same way: a mob through the `BasicAttack` behaviour-tree leaf, a
player through `AttackEntityHandler` (the `AttackEntityCMSG` a click sends). That message carries a
target and nothing else — the `used_attack_id`/`skill_level` it used to carry are reserved field
numbers now, because there is no id to send. Casting a skill is `ActivateSkillCMSG`, a different
message down a different pathway.

The old `tackle` row (id 1001 at the time) was exactly this mistake and has been removed, along with the
`0`-valued `skillId` mobs used to be seeded with — an id `skills.yml` never had. A mob's basic attack
is its species' `default-attack` (`MELEE`, `RANGED` or `BOTH` in the mob YAML) at the species' `aspd`,
never an AI profile entry. A profile's `attacks:` lists attack skills only, each with a `skill_id`; the creature must know
that skill via `KnownSkills`, and falls back to its default attack when it cannot use it.

**How hard it hits** is `battle/damage/BaseDamageCalculator.kt`, whose KDoc carries the formula and
what is still missing from it. Don't restate it anywhere else — it is one template with three
subclasses (melee, ranged, magic) differing only in which attribute feeds the attack and how armour
bites, and it follows Ragnarok Online pre-renewal, as `DefenseValues`, `DerivedStatusValues` and
`ElementModifier` already did. A skill script that wants its *own* number computes it itself
(`Firebolt`, `Ember`, `Heal` all do); one that wants the shared formula can use these calculators.

### How a cast is resolved, and the execution budget

`SkillExecutionService.execute` **posts** the resolution to the tick thread and returns; casts resolve
between two ticks, in the order they were posted. This is what lets a script do its own world
manipulation — spawn a patch, place a station, mint a chart — instead of returning a spec for a
service to enact.

A cast holds the tick while it resolves, so a script reaches the world only through
`SkillContext.world` (a `SkillWorld`), whose
every operation is charged against a per-cast `SkillBudget`. Overrunning it fizzles the cast and logs
at ERROR. The ceilings are the `skill:` block in `application.yml`.

**A script must never inject `World` or `WorldView`.** It would reach the world without being charged,
and the budget is what keeps one cast from holding the tick. A service that touches the world goes
behind `SkillWorld` (`offerRecipes`, `survey`); a service that needs none (a config, a calculator) a
script may inject itself.

### What a cast costs, and when

Four moments, and mixing them up is how a player ends up watching a five-second bar that was always
going to be refused — or losing a reagent to a cast they cancelled:

| moment | what is settled | where |
| --- | --- | --- |
| **activation** (before the cast bar) | is the reagent there — **checked only** | `SkillStrategy.checkCastStart`, from `ActivateSkillHandler` |
| **resolution** | range, line of sight, an eligible target | `SkillStrategy.isCastPossible` |
| **resolution**, after that check | mana | `SkillExecutionService` |
| **resolution**, in the script | the reagent — **checked again and taken** | the script, or the service it hands the work to |

`checkCastStart` defaults to checking nothing; `Cartography` is the one skill that overrides it, asking
`SurveyService.checkBlank` whether a sheet of blank vellum is in the live `Inventory`. It runs on the
message thread inside the caster's own `modify` scope, so it is handed the `World` directly (there is no
budget and no snapshot yet) and it may only read — it does no relational work and takes nothing. A
refusal comes back as an `OpError` and is sent as an `OperationErrorSMSG`, so the player reads it in
chat instead of watching a bar.

**The early check never replaces the late one.** It is there for the player, not for correctness: the
reagent is spent where it can be spent transactionally alongside the effect (`ChartService.mint` for a
survey), and the seconds in between are long enough to drop, trade or use up what was counted. Checking
at the start and taking at the end is exactly what `CraftingService.start`/`resolve` does — and it is
what makes an interrupted, cancelled or walked-out-of cast cost nothing.

## 2. `servers/zone-server/src/main/resources/master_skill_tree.yml` — the learnable subset

A **master** (the player, not a bestia) spends skill points to invest levels into a
subset of `skills.yml` entries. This file lists exactly that subset, referencing skills
by `identifier`.

```yaml
- skill: M_BLESSING
  maxLevel: 5
  prerequisites:
    - skill: M_HEAL
      level: 3
```

- `maxLevel` — highest level a master can invest in this node.
- `prerequisites` — a DAG edge list (`MasterSkillPrerequisite`): this node can't receive
  points until every listed prerequisite skill is invested to at least `level`.
  Enforced entirely server-side in `MasterSkillTreeService` — **the client never receives or
  evaluates the prerequisite graph**, it just follows its own cataloge generated from this file.
  The service checks a spend on the tick against the master's `KnownSkills` and `SkillPoints`; the
  master's write-behind (`MasterEntityPersister`) then saves the points and the `learned_skill` rows
  together. `KnownSkills` is the authority while the master is online, so `SkillListSMSG` is built
  from it, not from the database.
- A skill in `skills.yml` with no entry here (e.g. bestia skills 2000+, `ember`,
  `tackle`) is not master-investable at all — masters never see a level-up option for
  it.
- Two gates beyond `prerequisites` are enforced in `MasterSkillTreeService` and have **no
  representation in this file** — they are code, read off `tree`/`subTree`:
  - **Basic Skill 5 opens every tree but Novice** (`TREE_UNLOCK_BASIC_SKILL_LEVEL`). The
    Novice tree is always investable; anything else needs `M_BASIC_SKILL` maxed first. Checked
    per level, not once per batch, so one request can take Basic Skill to 5 and then spend
    into another tree.
  - **5+ points anywhere in a tree open its sub-trees** (`SUB_TREE_UNLOCK_THRESHOLD`), but
    only for a tree that has a trunk skill at all, so a tree made only of sub-trees keeps them
    reachable.

  `master.md`'s remaining "tree mastery" idea (a master capping out at 3 tree masteries) is
  still unimplemented, in this file and in code.
- The client mirrors both gates in `skills.gd` (`_is_tree_unlocked`), deriving them from the
  `SkillListSMSG` it already receives rather than from a flag of its own — so the tabs
  unlock on the list the server pushes right after an investment, not at the next login.
  The constants there are marked as mirrors; change one side and the other drifts silently.

**Every** `master_skill_tree.yml` node must have a corresponding `skills.yml` entry, but not vice versa.

## 3. `clients/godot/src/Game/Attack/DB/*.tres` — the client mirror

One `AttackResource` (`clients/godot/src/Game/Attack/attack_resource.gd`) per file,
auto-loaded by `AttackDB` (`clients/godot/src/Game/Attack/attack_db.gd`) from every
`.tres` in that folder, keyed by `skill_id` — named to match `skills.yml`'s `id` and
`SkillListSMSG.SkillListEntry.skillId` on the wire, instead of the older, inconsistent
`attack_id`. `skills.gd` (the Skills window) looks up an incoming `SkillListSMSG` entry's
`skillId` via `AttackDB.get_instance().get_attack(id)`; a skill missing there shows in the Other
tab under its bare id with a placeholder icon - so an unsynced skill shows up wrong
instead of failing loudly.

File naming convention: `<id>_<identifier lowercased>.tres` (e.g. `2000_ember.tres`),
matching `skills.yml`'s `id`/`identifier` — not required by any loader code (only
`skill_id` inside the file matters), but keep it for greppability.

Field provenance — the fields `SkillDbSyncTask` mirrors from the server are `skill_id`,
`max_level`, `description_key`, `target_type`, `aoe_radius`, `cast_time`, `skill_range`, `element`, `tree`, `sub_tree`,
`is_passive`, `mana_cost`/`cooldown` (only when `skills.yml` names one: a guild skill's `cooldownSeconds`, which
lives in code, stays hand-set on the resource) and
`prerequisite_ids`/`prerequisite_levels` (master tree only; the window lays the
tree out and names missing requirements from them). `is_passive` is derived from whether `skills.yml` gives the skill a `script`,
which is the server's own definition of castable: a skill the client cannot activate is refused
by the Skills window as a hotbar drag (`skills.gd`) and by `ShortcutContainer` as a drop.
The build cannot see Spring beans, so a script name with no bean behind it still reads as
castable here while the server refuses the cast — that is the unimplemented case, and
`SkillScriptBootValidator` is what reports it. `icon` and `name` are client-only presentation, hand-authored by
whoever adds the skill (a bestia skill's `name` excepted, which follows `skills.yml`). The Skills window shows
mana, cast time, cooldown, range, area and element beside the description (`AttackResource.stats_line`), so those
numbers must be right here, and the description never repeats them.

**A script that prices its levels itself** (overrides `SkillStrategy.costOf`: First Aid, Heal, the four bolts, Charge,
Juggernaut, Second Wind, Shadow Step, Sprint) is not mirrored into the `.tres` at all: the build cannot run a script.
The server sends the cost of every level instead, as `SkillListEntry.level_costs` (`SkillLevelCostTable`, called from
`MasterSkillListBuilder` and `SkillListService`), and only for a skill whose cost differs from `skills.yml` at some
level, so the list stays small. `skills.gd` hands `stats_line` the entry for the level shown (learned plus queued, Lv. 1
before the first point). So a new `costOf` override needs no client work, and its numbers live in exactly one place.

A `.tres` is normally edited straight in Godot's inspector, which rewrites the whole file on
save and **drops every property still equal to its script default** — one save can remove
`max_level = 1`, `target_type = "GROUND"`, `mana_cost = 0` and `cooldown = 0.0` outright.
That is not drift: the sync task reads a missing line as the resource default, and `stubTres`
omits those same lines for the same reason. Don't put them back by hand.

### Icons

`icon` is a plain `Texture2D` export, so authoring one is drag-and-drop in the inspector, the
same as `ItemResource.icon`. The PNG lives in the DB folder beside its `.tres` and is named
after it (`40_mining.tres` ← `40_mining.png`); attribution goes in `clients/godot/ASSETS.md`.

Never read `icon` directly — `AttackResource.get_icon()` falls back to a shared placeholder so
a skill with no art yet draws a box instead of an empty hole (`ItemResource.get_icon()` does the
same for items). `checkSkillDb` reports how many skills still lack one: a to-do list, never a
build failure, since the field is deliberately hand-authored.

Source art can be any size; the importer scales it, so nothing needs pre-scaling externally.
Select the PNGs together in the FileSystem dock and set four options in the Import dock once:

| Option | Value |
| --- | --- |
| `process/size_limit` | `128` — 2x the 64x64 box the row draws. Downscale-only, longest dimension, aspect preserved. |
| `mipmaps/generate` | off |
| `compress/mode` | `Lossless` |
| `detect_3d/compress_to` | `Disabled` — left enabled, Godot silently switches the texture to VRAM-compressed + mipmaps if it ever shows up in a 3D scene. |

An atlas is deliberately not used. `ResourceImporterTextureAtlas` supports only `atlas_file`,
`import_mode`, `crop_to_region` and `trim_alpha_border_from_region` — no resize and no
compression — so it would force hand-scaling every source, and `AttackDB` loads every `.tres`
(and therefore every icon) on the first Skills-window open regardless, so it would save nothing.

## 4. `clients/godot/src/Localization/skills.csv` — the English description, and its translations

`description_key` on an `AttackResource` (e.g. `SKILL_1_DESC`, always `SKILL_<id>_DESC`)
is a lookup key into this Godot CSV translation source, resolved at display time via
`tr(description_key)` — the same mechanism `ItemResource.description_key`/`name_key`
already use against `Localization/items.csv`. The `.tres` file never holds description
text directly.

`skills.csv` has two rows per skill, `SKILL_<id>_NAME` then `SKILL_<id>_DESC`, and one column per locale:
`keys,en,de`. German is supported, so **every skill needs its `de` name and description**; `checkSkillDb` fails on an
empty cell in any language column. The name is read through `AttackResource.display_name()`, never `name` directly.

The workflow for a skill's text:

1. A dev writes (or edits) the English `description` on the skill in `skills.yml`, following "Writing a skill
   description" below.
2. `./gradlew syncSkillDb` copies that English text into `skills.csv`'s `en` column for `SKILL_<id>_DESC`, and the
   resource's `name` into `SKILL_<id>_NAME`. **`en` is the only column the sync task ever writes.**
3. In the same change, write the `de` cells of both rows by hand. When the English changes, the German changes with
   it: the task cannot tell a stale translation from a current one.
4. Godot's `csv_translation` importer compiles `skills.csv` into `skills.en.translation` and
   `skills.de.translation` on next editor load. Both binaries are tracked: commit them with the csv (an editor pass,
   `--editor --quit-after`, regenerates them).

## 5. Writing a skill description

Every skill — master, guild, Order and bestia — has the same shape:

```
[i]One or two sentences of flavor.[/i]

Technical section.
```

**Flavor** is in-world: what the skill looks, sounds or feels like, or its place in the world. Usually a short
description of the effect ("A faint light shines from every wound and closes it."). Now and then — roughly one skill
in eight, and mostly where there is nothing visible to describe — it is a quote from a scholar, a chronicle or a guild
saying, with an invented source ("— Magister Orlen, *Notes for the Unlit*" is written as `— Magister Orlen, Notes for
the Unlit`). Vary the voice by tree: Priests liturgical, crafters workshop wisdom, Orders their own conviction. No
numbers and no rules in the flavor.

**Technical** is short, and what it says matches the code (code wins over any older text). In this order:

1. **One or two sentences on what the skill does**: the effect, its target and what it costs beyond mana (a
   reagent). Not how it does it.
2. **A table of what changes per level**, right after that line. When the table has no room left for one more
   value, that value becomes one short line under it instead: `Cast time reduced by 0.1 s / Lv.` (German
   `Wirkzeit um 0,1 s / St. verkürzt`). Never a vague "with each level". A value that grows per level goes in a column
   (`Lv.` | `Damage` | `Duration`); a skill with a single level or nothing that changes has no table. A formula that is
   hard to read inline (`12 × [(BaseLv + INT) / 8]`) becomes a column of multipliers under one short lead-in line
   ("Heals a multiple of (BaseLv + INT) / 8:"). The pane is 236 px wide, so keep to three or four short columns.
3. **At most one or two short lines of what a player must know** to use it: a special effect on Undead, "Hold Shift
   to aim at a monster", "Not in effect yet: ...". Nothing else.

Leave out:
- **Core game mechanics** every player knows: that MATK includes the weapon, that damage goes through the element
  table and MDEF, that moving or a hit breaks a cast, that a strike can miss or crit, rounding.
- **Interactions with other skills** (Aspersio replaces Endow, Dispel lifts it, a new mark ends the old one, several
  hunters may mark the same prey) and edge cases.
- What the Skills window already shows beside the text (`AttackResource.stats_line`): mana, cast time, cooldown,
  range, area radius, element. A value that changes per level (Heal's mana, a bolt's cast time) is a table column.
- BBCode only, no markdown: the client renders a `RichTextLabel`. Backticks show up literally.

```
[i]A warm light gathers in the Priest's palm and sinks into the wound.[/i]

Heals a friend, or yourself, by a multiple of (BaseLv + INT) / 8:

[table=3]
[cell][b]Lv.[/b][/cell][cell][b]Heal[/b][/cell][cell][b]Mana[/b][/cell]
[cell]1[/cell][cell]× 12[/cell][cell]13[/cell]
...
[/table]

Deals half as much Holy damage to an Undead foe. Hold Shift to aim at a monster.
```

A blank line goes before and after every table, so it stands apart from the text. The theme sets
`table_h_separation`, so cells need no padding of their own. Write `×` for multiplication; `/` stays.
In the technical section a number and its unit are joined by a no-break space (U+00A0: `1,5 s`, `30 %`), or the
narrow pane wraps the unit onto its own line; the bestia exporter does this itself. A table cell must hold one short
word or number: a long item name in a narrow column breaks mid-word, so give such a column more room by dropping
another one.

Bestia skills (2001+) are generated: their flavor is `flavor` / `flavor_de` (and the German name `name_de`) in
bestia-docs `data/attacks.yaml`, and `tools/bestia_export.py` adds the technical section from the row's script and
mechanics, in English into `skills.yml` and in German into `skills.csv`. Edit them there, never in `skills.yml`.

### German

The same structure, BBCode, tables and numbers as the English. Stat and formula abbreviations stay as the game shows
them (`STR`, `AGI`, `VIT`, `INT`, `DEX`, `WIL`, `ATK`, `MATK`, `DEF`, `MDEF`, `HIT`, `FLEE`, `HP`, `BaseLv`). German
number format: `1,5 s`, `120 %`. Per-level lines read `Stufe 1: ...`; a table's level column is headed `St.`.
Descriptive skill names are translated (Heal -> Heilung); proper nouns stay.

| English | Deutsch | English | Deutsch |
| --- | --- | --- | --- |
| Master | Meister | Bestia / bestias | Bestia / Bestien |
| skill | Fertigkeit | skill point | Fertigkeitspunkt |
| level (skill, character) | Stufe | tile | Feld |
| Mana / stamina | Mana / Ausdauer | damage / heal | Schaden / Heilung |
| cooldown / cast time | Abklingzeit / Wirkzeit | range / area | Reichweite / Fläche |
| status effect | Zustand | buff / debuff | Stärkung / Schwächung |
| physical / magic | physisch / magisch | critical hit | kritischer Treffer |
| Fire, Water, Wind, Earth | Feuer, Wasser, Wind, Erde | Neutral, Poison, Holy | Neutral, Gift, Heilig |
| Shadow, Ghost, Undead | Schatten, Geist, Untot | Demon | Dämon |
| Stunned, Frozen, Stone | Betäubt, Gefroren, Versteinert | Blind, Poisoned, Bleeding | Geblendet, Vergiftet, Blutend |
| Burning, Slowed, Feared | Brennend, Verlangsamt, Verängstigt | Confused, Immobilized | Verwirrt, Festgehalten |
| Hidden, Cloaked | Verborgen, Getarnt | Sick, Withered | Krank, Verdorrt |
| Novice, Craftsman | Novize, Handwerker | Survival, Scholar, Warrior | Überleben, Gelehrter, Krieger |
| Alchemist, Artificer | Alchemist, Artefaktbauer | Blacksmith, Miner | Schmied, Bergmann |
| Forester, Prospector | Förster, Prospektor | Trader, Sage | Händler, Weiser |
| Priest, Wizard, Bard | Priester, Zauberer, Barde | Assassin, Knight, Brawler, Hunter | Assassine, Ritter, Raufbold, Jäger |
| guild / guild master | Gilde / Gildenmeister | Guild Stronghold | Gildenfestung |
| steward / watcher | Verwalter / Wächter | party | Gruppe |
| Order / rank | Orden / Rang | Order of Chaos / of the Circle / of Eternity | Orden des Chaos / des Kreises / der Ewigkeit |
| rift / seal stone | Riss / Siegelstein | seal window | Siegelfenster |
| ritual / temple / citadel | Ritual / Tempel / Zitadelle | deed | Tat |
| Rift Salt / Sigil Shard | Risssalz / Siegelsplitter | Seer's Candle | Seherkerze |
| recipe / station | Rezept / Werkstation | workbench / campfire | Werkbank / Lagerfeuer |
| item level / success chance | Gegenstandsstufe / Erfolgschance | ore / vein / deposit | Erz / Ader / Lagerstätte |
| bandage / Empty Paper | Verband / Leeres Papier | chart / map | Karte / Landkarte |
| "X Bolt" (skill name) | X-bolzen (Feuerbolzen) | friend / ally (as a target) | Gefährte / Verbündeter |
| Blessing / Dispel | Segen / Entzauberung | beast-tamer | Bestienbändiger |
| kit / rune slot | Bausatz / Runensockel | Potency | Potenz |
| save point / spell scroll | Speicherpunkt / Zauberrolle | reagent / ward | Reagenz / Schild |
| knockback / off hand | Rückstoß / Nebenhand | attack speed / movement speed | Angriffsgeschwindigkeit / Bewegungsgeschwindigkeit |
| Silenced, Stoning | Verstummt, Versteinernd | Sheltered | Abgeschirmt |
| quiver / thrown ammo | Köcher / Wurfmunition | durability wear | Abnutzung |
| trade post / street stall | Handelsposten / Straßenstand | stasis / ritual charge | Stase / Ritualladung |
| stage (of a rift) | Phase (not Stufe, which is level) | Covenant | Bund |
| rift seed / ward pillar | Risskeim / Schutzpfeiler | calm / stirring / uneasy / ominous | ruhig / regsam / unruhig / unheilvoll |

Add a row here when a new term needs a fixed German word, so the next skill uses the same one.

The player is addressed as `du`. A text that names another skill uses that skill's German name from its
`SKILL_<id>_NAME` row, never a fresh translation; an item or creature it names uses the `de` name from `items.csv` or
`bestias.csv`. Every client csv has a `de` column now, and a new row needs its German too.

## Work EXP: which skills pay EXP, and why

A master earns EXP from job work as well as kills, through `workexp/WorkExpService.award`. It is **not** keyed to
casts, mana or skill rank: a cast has no success signal, Heal/Blessing have no cooldown and can target self, and a
caster may cast at any rank up to the learned one. What pays is *effort seconds*: today the run time of a craft that
**succeeded**, called from `CraftingService.succeed` (hands-on and station queue alike, paid to the master behind
the worker and only while that master plays).

- The level curve is time-first (`exp-curve:` in `application.yml`, `ExpCurveConfig`): a level takes 24 h of constant
  play at level 97, growing with level^2.5. `LevelUpExperienceCalculator` derives the EXP a level costs from that time
  at the EXP rate of an on-level kill (`4*lv+5` per 25 s), so fighting is on the curve by construction. To change how
  fast anyone levels, change the curve, never a mob's `experience:`.
- `WorkExpCalculator` turns effort into the share of that level time it is worth (`work-exp:`, pace 0.75). Craft time
  grows with ilvl^2 and level time with level^2.5, so crafts per level keep rising.
- `WorkExpLedger` (persisted as `master.work_exp_paid_until`) caps the total at one effort-second per second, banking
  at most an hour, so no amount of skills or stations beats the curve and relogging gains nothing.
- Never pays: attacks, self-only buffs, movement and detection skills, and the Proclaim set; they have no work
  product and are cheap to spam. Support skills (heal on another target that needed it) and master gathering are the
  next candidates; bestia skills wait until a bestia's EXP survives a respawn.

## Granting everything: `/allskills`

A GM chat command (`Authority.SKILLS`, `chat/net/AllSkillsChatCommand.kt`) for testing without the points or
levels a skill costs. It acts on the active entity and then pushes a fresh `SkillListSMSG`:

- **Master:** `MasterSkillTreeService.grantAll` takes every node of the tree to `maxLevel`. No point is spent;
  it persists through the master's write-behind exactly like a spend.
- **Bestia:** `PlayerBestiaSkillService.learnWholeLearnset` writes a level-1 custom `learned_skill` row for each
  skill of the species learnset up to level 100, whatever the bestia's own level, then the command raises the live
  `KnownSkills`. That service is the only writer of a bestia's custom rows.
- `SkillListService` (shared with `GetSkillsHandler`) lists a species skill as learned when the level gate passes
  **or** a custom row exists, at the higher of the two. A bestia's level-gated skills are not stored: they are
  derived at spawn and are not refreshed on level-up, so only a respawn picks up a newly unlocked one.

## Forgetting everything: the respec

A town priest sells a respec (`master/skill/respec/`, rules on the docs page `mechanics/master/basics`, Respec).
`MasterSkillTreeService.forgetAll` removes every tree node from `KnownSkills` in place and refunds the points; the
write-behind then deletes the `learned_skill` rows of tree skills the entity no longer knows. Mutate `KnownSkills`,
never replace it: `CrafterProfiles` holds the instance for absent masters. Order skills, essence tricks and bestia
skills are not tree nodes and stay.

## The docs' Attack Database

bestia-docs lists every Master skill and shows the client's skill icons. `./gradlew :zone-server:exportAttackDocs
-PdocsRepo=<bestia-docs checkout>` (`AttackDocsTask.kt`) writes its `data/master_skills.yaml` and
`static/attacks/game/<identifier>.png`; the `docs-attack-database.yml` workflow runs it on main and opens a docs PR,
so neither is edited by hand.

## Adding a new skill end-to-end

1. Add the entry to `skills.yml` with the next free `id` of its range (see above), at the end of that range's
   block, plus an English `description` if you have flavor text ready.
2. If it's master-investable, add a node to `master_skill_tree.yml` referencing it by
   `identifier`, with `maxLevel` and any `prerequisites`. Skip this step for
   bestia-species/item-taught skills.
3. Add `clients/godot/src/Game/Attack/DB/<id>_<identifier>.tres`: `skill_id` = the new
   id, `max_level` = the `master_skill_tree.yml` value (or `1` if step 2 was skipped),
   `description_key` = `SKILL_<id>_DESC`, plus hand-authored `name`/`mana_cost`/`cooldown`.
   `syncSkillDb` will create the file as a stub for you if you'd rather start from that.
   For `icon`, drop `<id>_<identifier>.png` in the same folder and assign it in the inspector
   (see Icons above) — leaving it unset is fine, the skill just shows the placeholder.
   `fx` and `fx_palette` are what the cast looks like: pick a shape from `Game/VFX/SkillFx/Shapes/` and the element's
   palette from `Palettes/`, and look at it in `Dev/SkillFxHarness`. The docs page `client/world/skill-effects` has
   the rest. Unset, the cast shows nothing.
4. Restart zone-server once to confirm boot doesn't throw (duplicate id, unresolved
   `master_skill_tree.yml` identifier, or an `aoeRadius` that disagrees with `targetType`), and
   to see whether the new skill shows up in `SkillScriptBootValidator`'s "no skill script found"
   warning — if it does, it can be learned but will do nothing when cast.
5. Cross check the skill consistence (see below).

## Cross-checking consistency: `checkSkillDb` / `syncSkillDb`

Two Gradle tasks, registered on the `zone-server` subproject (`servers/zone-server/build.gradle`)
and backed by `buildSrc/src/main/kotlin/SkillDbSyncTask.kt`, automate exactly the checks
described above. They live on `zone-server` (not the root build) since this is
conceptually a zone-server concern, but `clientDbDir`/`skillsCsv` still point at
`clients/godot/` via `rootProject.layout.projectDirectory` — a sibling module, not
under `servers/zone-server/`. `./gradlew checkSkillDb`/`syncSkillDb` from the repo root still
work unqualified (Gradle resolves task names project-wide); the task itself just runs
as `:zone-server:checkSkillDb`/`:zone-server:syncSkillDb`.

- `./gradlew checkSkillDb` — read-only. Fails the build with a listed diff if any
  `skills.yml` id is missing a `.tres`, or if `max_level`/`description_key`/the
  `skills.csv` English text disagree with `skills.yml`/`master_skill_tree.yml`.
- `./gradlew syncSkillDb` — same check, but patches `max_level`/`description_key` in
  place on existing `.tres` files, syncs the English text into `skills.csv` (creating
  the row/file if needed) whenever `skills.yml` declares a `description`, and creates a
  stub `.tres` + placeholder `skills.csv` row (`mana_cost: 0`, `cooldown: 0.0`, `"TODO:
  describe <identifier>"`) for any missing id, printing what it did.

Neither task ever touches a non-`en` locale column in `skills.csv` — those stay
hand/LLM-translated.
