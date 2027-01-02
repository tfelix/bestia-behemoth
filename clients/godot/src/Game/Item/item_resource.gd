extends Resource
class_name ItemResource

enum ItemType {USABLE, EQUIP, ETC, AMMO}

## Stand-in for an item whose art is not authored yet. [member icon] is left unset in the .tres until
## then (ItemDbSyncTask never writes the field), and every read goes through [method get_icon] so an
## unfinished item draws something visible instead of an empty slot.
const MISSING_ICON: Texture2D = preload("res://Game/UI/Inventory/InventoryItem/item_placeholder.png")

## How an item without a mesh of its own lies on the ground: its [member icon] on a billboard.
const ICON_VISUAL: PackedScene = preload("res://Game/Entity/Visual/ItemVisual/Items/ItemBillboard.tscn")

## The last resort for ground art, for an item with neither a mesh nor an icon. Without any visual the
## entity gets no child at all, so there is nothing to see and - because the clickable Area3D lives on the
## visual - nothing to click either, and the item sits on the ground unlootable.
const MISSING_VISUAL: PackedScene = preload("res://Game/Entity/Visual/ItemVisual/Items/MissingItem.tscn")

@export var item_id: int
@export var icon: Texture2D

## The painted 512 x 512 picture the inventory's item detail column shows, from Game/Item/Art; unset for an
## item not painted yet, which shows its [member icon] there instead.
@export var illustration: Texture2D
@export var name_key: String
@export var description_key: String
@export var weight: int

## The item's tier: the reach a crafter needs to make it or work on it; for a material it says which tier of
## work it belongs to. Kept in sync with items.yml by './gradlew syncItemDb'.
##
## An instance's effective tier is this plus its upgrade level, so a well-upgraded item is harder to work on
## than a plain one of the same kind. Only the server does that arithmetic - see Item.effectiveLevel.
@export var level: int = 1

## The level a wearer needs to put this gear on; 1 for anything that is not gear. Set by hand per item and
## independent of [member level], so a lucky roll never raises it. Kept in sync with items.yml by
## './gradlew syncItemDb'.
@export var min_level: int = 1
@export var item_script: GDScript
@export var type: ItemType
@export var item_visual: PackedScene

## Which slot this item is worn in, as an [enum EquipmentSlot.Slot] ordinal [b]+ 1[/b] - 0 means
## "not equipment". Kept in sync with items.yml by './gradlew syncItemDb'; use
## [method EquipmentSlot.from_item_value] to turn it into a real slot.
@export var equip_slot: int = 0

## How heavy this armor is, as the server's ArmorType ordinal [b]+ 1[/b] (CLOTH = 1 to HEAVY = 4) - 0 means
## "not armor", which anyone with the slot may wear. Kept in sync with items.yml by './gradlew syncItemDb'.
@export var armor_type: int = 0

## The server's WeaponType name (SWORD, STAFF, ...), or empty for anything that is not a weapon. It decides which
## professions may hold it. Kept in sync with items.yml by './gradlew syncItemDb'.
@export var weapon_type: String = ""

## The server's ToolKind name (MINING, FELLING, DIGGING, FISHING), or empty for anything that is not a tool. Kept in
## sync with items.yml by './gradlew syncItemDb'.
@export var tool_kind: String = ""

## The First Hunt card this item is, by its id in the rules file, or 0 for anything that is not a card. Only cards go
## into a card album. Kept in sync with items.yml by './gradlew syncItemDb'.
@export var card_rules_id: int = 0

## The server's CardRarity name (COMMON, UNCOMMON, RARE, ULTRA_RARE), or empty for anything that is not a card. Kept
## in sync with items.yml by './gradlew syncItemDb'.
@export var card_rarity: String = ""

## The mob species a species card shows, or empty for any other item. Kept in sync with items.yml by
## './gradlew syncItemDb'.
@export var card_species: String = ""

## How many tiles a ranged weapon shoots; 0 for anything swung. Kept in sync with items.yml by
## './gradlew syncItemDb'.
@export var attack_range: int = 0

## The name of the part a master shows while wearing this item: skinned gear that bends with the body, see
## [method MasterBody.wear]. Empty for held gear and for gear not drawn yet.
@export var worn_part: String = ""

## The scene a hand shows while holding this item, see [HeldGear]. A path rather than a scene, so the item
## database does not load every weapon at boot. Empty for gear not drawn yet.
@export_file("*.glb", "*.tscn") var held_scene: String = ""

## Whether wearing this item hides the hair, so a full helmet cannot clip through it.
@export var hides_hair: bool = false

## Whether the legs of this garment fall over the boots, which then show no shaft, see [method MasterBody.wear].
@export var wide_legs: bool = false

## Whether a Potion Pitcher may throw this item at an ally. Mirrors the server's RestorativeScript.isPotion, which
## ClientPotionsTest pins.
@export var is_potion: bool = false

## The light this item casts around its wearer while it burns in the light-source slot. Hand-authored:
## ItemDbSyncTask leaves these alone. A [member light_range] of 0 means the item gives no light.
@export var light_color: Color = Color(1.0, 0.7, 0.4)
@export var light_range: float = 0.0
@export var light_energy: float = 1.0

## Cache for instantiated ItemUse objects. Key: GDScript path, Value: ItemUse instance
static var _script_instance_cache: Dictionary = {}


func get_held_scene() -> PackedScene:
	return load(held_scene) as PackedScene if held_scene != "" else null


func gives_light() -> bool:
	return light_range > 0.0


## The texture to draw for this item. Always prefer this over reading [member icon] directly, so the
## not-authored-yet fallback lives in exactly one place rather than at each of the call sites.
func get_icon() -> Texture2D:
	return icon if icon != null else MISSING_ICON


## The scene to spawn for this item lying on the ground. Always prefer this over reading
## [member item_visual] directly, for the same reason [method get_icon] exists.
func get_item_visual() -> PackedScene:
	if item_visual != null:
		return item_visual
	return ICON_VISUAL if icon != null else MISSING_VISUAL


## [param player_item_id] names the held pile or copy to use, as InventoryItem.player_item_id does.
func use_item(player_item_id: int) -> void:
	print("ItemResource: Using item: %s" % [tr(name_key)])
	if item_script:
		var item_use_instance: ItemUse = _get_or_create_item_use_instance()
		if item_use_instance:
			item_use_instance.player_item_id = player_item_id
			item_use_instance.on_item_used(self)
		else:
			printerr("ItemResource: Failed to load or instantiate item script for item: %s" % [tr(name_key)])
	elif ConnectionManager.is_ready_to_send():
		ItemRequests.use_item(player_item_id)
	else:
		printerr("ItemResource: No global connection manager found")


func _get_or_create_item_use_instance() -> ItemUse:
	if not item_script:
		return null

	var script_path: String = item_script.resource_path

	# Check if we already have a cached instance
	if _script_instance_cache.has(script_path):
		return _script_instance_cache[script_path]

	# Create new instance from the script
	# Note: Godot's load() function automatically caches the GDScript resource
	var instance = item_script.new()

	# Verify the instance is of correct type
	if not instance is ItemUse:
		printerr("ItemResource: Script at '%s' does not extend ItemUse" % [script_path])
		instance.free()
		return null

	# Cache the instance for future use
	_script_instance_cache[script_path] = instance

	return instance
