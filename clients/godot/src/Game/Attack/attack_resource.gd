extends Resource
class_name AttackResource

## target_type values - kept as spelled-out strings (not an int-backed enum) so they
## stay human-readable in .tres files and match the server's SkillTargetType by name,
## not by ordinal (see buildSrc/src/main/kotlin/SkillDbSyncTask.kt).
const TARGET_TYPE_GROUND := "GROUND"
const TARGET_TYPE_AOE_GROUND := "AOE_GROUND"
const TARGET_TYPE_ENEMY := "ENEMY"
const TARGET_TYPE_FRIENDLY := "FRIENDLY"

## Stand-in for a skill whose art is not authored yet. [member icon] is deliberately left unset in the
## .tres until then (SkillDbSyncTask never writes the field), and every read goes through
## [method get_icon] so an unfinished skill draws something visible instead of an empty box.
const MISSING_ICON: Texture2D = preload("res://Game/UI/Inventory/InventoryItem/item_placeholder.png")

@export var skill_id: int
@export var icon: Texture2D
@export var name: String
@export var description_key: String
@export var mana_cost: int
@export var cooldown: float
## Seconds the caster channels before the skill resolves; 0 means instant. Mirrors the server's
## castTime (skills.yml) and is synced by SkillDbSyncTask. The bar itself is driven by the server's
## Casting component, so this is presentation/prediction only.
@export var cast_time: float = 0.0
@export var max_level: int = 1
@export var attack_script: GDScript
@export_enum("GROUND", "AOE_GROUND", "ENEMY", "FRIENDLY") var target_type: String = TARGET_TYPE_GROUND
@export var aoe_radius: float = 0.0
## Tiles. 0 for a skill without a reach of its own (a self-cast, a passive).
@export var skill_range: int = 0
## The server's Element name, `NORMAL` when the skill has none.
@export var element: String = "NORMAL"
## An ENEMY skill that may also be aimed at an enchanted item on the ground, like Dispel at a sealed sack.
## Hand-authored: the server decides by the skill's script, which skills.yml cannot say.
@export var targets_enchanted_items: bool = false
## A FRIENDLY skill aimed at a body lying dead, like Resurrection. Hand-authored, as above.
@export var targets_fallen: bool = false

## Which skill tree, and inside it which sub-tree, the Skills window groups this skill under. Mirrors
## master_skill_tree.yml and is synced by SkillDbSyncTask; both are empty for a skill outside the master
## tree entirely (a bestia or item-taught one), which the window collects into a tab of its own.
@export var tree: String = ""
@export var sub_tree: String = ""

## The master tree skills this one needs, each at the level at the same index of [member prerequisite_levels].
## Mirrors master_skill_tree.yml's `prerequisites` and is synced by SkillDbSyncTask, so the Skills window can
## draw the tree and say what is missing before the server refuses the point. Empty outside the master tree.
@export var prerequisite_ids: PackedInt32Array = PackedInt32Array()
@export var prerequisite_levels: PackedInt32Array = PackedInt32Array()

## True for a skills.yml SkillType.PASSIVE - an always-on effect the master only invests points into,
## never casts. The server has no cast path for one at all (SkillStrategyFactory throws on a PASSIVE),
## so the client must not offer it either: a passive can't be dragged onto the hotbar and can't be
## activated. Synced by SkillDbSyncTask.
@export var is_passive: bool = false

## What the skill looks like as it takes effect. Hand-authored; none for a skill that shows nothing.
@export var fx: SkillFx
## The colours of [member fx], which several skills share.
@export var fx_palette: VfxPalette

## Cache for instantiated AttackUse objects. Key: GDScript path, Value: AttackUse instance
static var _script_instance_cache: Dictionary = {}


## The texture to draw for this skill. Always prefer this over reading [member icon] directly, so the
## not-authored-yet fallback lives in exactly one place rather than at each of the call sites.
func get_icon() -> Texture2D:
	return icon if icon != null else MISSING_ICON


## The name in the player's language, from `SKILL_<id>_NAME` in skills.csv. Always prefer this over [member name],
## which is only the English fallback until that row exists.
func display_name() -> String:
	var key := "SKILL_%d_NAME" % skill_id
	var text := String(TranslationServer.translate(key))
	return name if text == key else text


## The fixed numbers of an active skill on one line, so its description never has to repeat them. Empty for a
## passive. [param level_cost] is what the server charges at the level shown, for a skill whose script prices its
## levels differently; without one the single values here hold.
func stats_line(potency_band: int = 0, level_cost: SkillLevelCost = null) -> String:
	if is_passive:
		return ""
	var mana: int = level_cost.ManaCost if level_cost != null else mana_cost
	var stamina: int = level_cost.StaminaCost if level_cost != null else 0
	var cast: float = level_cost.CastTimeSeconds if level_cost != null else cast_time
	var cool: float = level_cost.CooldownSeconds if level_cost != null else cooldown
	# A self-cast has no reach to show, though the server prices it at one tile.
	var reach: int = level_cost.RangeTiles if level_cost != null and skill_range > 0 else skill_range
	var parts: PackedStringArray = []
	if potency_band > 0:
		parts.append(TranslationServer.translate("SKILLS_POTENCY") % TranslationServer.translate("POTENCY_BAND_%d" % potency_band))
	if element != "NORMAL":
		parts.append(TranslationServer.translate("ELEMENT_" + element))
	if mana > 0:
		parts.append(TranslationServer.translate("SKILLS_MANA") % mana)
	if stamina > 0:
		parts.append(TranslationServer.translate("SKILLS_STAMINA") % stamina)
	if cast > 0.0:
		parts.append(TranslationServer.translate("SKILLS_CAST_TIME") % String.num(cast, 1))
	if cool > 0.0:
		parts.append(TranslationServer.translate("SKILLS_COOLDOWN") % String.num(cool, 1))
	if reach > 0:
		parts.append(TranslationServer.translate("SKILLS_RANGE") % reach)
	if aoe_radius > 0.0:
		parts.append(TranslationServer.translate("SKILLS_AREA") % String.num(aoe_radius, 1))
	return "  ·  ".join(parts)


## [param max_wheel_level] is the learned level the mouse wheel may raise [param level] to while aiming; 0 keeps it fixed.
func use_skill(level: int, max_wheel_level: int = 0) -> void:
	if attack_script:
		var attack_use_instance: AttackUse = _get_or_create_attack_use_instance()
		if attack_use_instance:
			attack_use_instance.on_skill_activated(self, level, max_wheel_level)
		else:
			printerr("AttackResource: Failed to load or instantiate attack script for skill: %s" % [skill_id])
	else:
		MouseManager.get_instance().enter_skill_targeting(self, level, PackedInt64Array(), Callable(), max_wheel_level)


func _get_or_create_attack_use_instance() -> AttackUse:
	if not attack_script:
		return null

	var script_path: String = attack_script.resource_path

	if _script_instance_cache.has(script_path):
		return _script_instance_cache[script_path]

	var instance = attack_script.new()

	if not instance is AttackUse:
		printerr("AttackResource: Script at '%s' does not extend AttackUse" % [script_path])
		instance.free()
		return null

	_script_instance_cache[script_path] = instance

	return instance
