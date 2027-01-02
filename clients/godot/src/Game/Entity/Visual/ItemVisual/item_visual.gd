extends Visual
class_name ItemVisual


var _entity_id: int = 0
var _item_id: int = 0


## The glow of each item tier by the lowest item level it starts at, highest first. The tiers are the item level table
## of the docs.
const _GLOW_FROM_LEVEL: Dictionary[int, PackedScene] = {
	101: preload("res://Game/VFX/LootGlow/EpicGlow.tscn"),
	81: preload("res://Game/VFX/LootGlow/LegendaryGlow.tscn"),
	51: preload("res://Game/VFX/LootGlow/RareGlow.tscn"),
	21: preload("res://Game/VFX/LootGlow/SuperiorGlow.tscn"),
	0: preload("res://Game/VFX/LootGlow/MundaneGlow.tscn"),
}

## The glow of an item that carries an enchantment, a seal for now. No tier has a colour close to it.
const _ENCHANTED_TINT := Color(0.55, 0.25, 1.0)
## How see-through a drop is while only other players may pick it up.
const _CLAIMED_BY_OTHERS_TRANSPARENCY := 0.5

## Shows the item's inventory icon, for a drop drawn as a billboard rather than a mesh of its own.
## Its material_override carries the item_billboard shader.
@export var icon_billboard: MeshInstance3D

@onready var player = $AnimationPlayer
@onready var _claim_glitter: GPUParticles3D = $ClaimGlitter
@onready var _countdown_ring: CountdownRing = $CountdownRing

var _glow: LootGlow = null

## One material per item for all its drops, so drops of a kind are drawn together.
static var _icon_materials: Dictionary[int, ShaderMaterial] = {}


func setup_visual(msg: VisualComponentSMSG) -> void:
	_entity_id = msg.EntityId
	_item_id = msg.VisualId
	_glow = _glow_for(msg.ItemLevel).instantiate()
	add_child(_glow)
	if icon_billboard != null:
		icon_billboard.material_override = _icon_material_of(_item_id)


func _icon_material_of(item_id: int) -> ShaderMaterial:
	if not _icon_materials.has(item_id):
		var material := icon_billboard.material_override.duplicate() as ShaderMaterial
		material.set_shader_parameter("icon", ItemDB.get_instance().get_item(item_id).get_icon())
		_icon_materials[item_id] = material
	return _icon_materials[item_id]


func _ready() -> void:
	player.play("appear")


func _glow_for(item_level: int) -> PackedScene:
	for lowest_level: int in _GLOW_FROM_LEVEL:
		if item_level >= lowest_level:
			return _GLOW_FROM_LEVEL[lowest_level]
	return null


## Null when the item carries none. The enchantment that ends first draws the ring.
func set_item_enchantments(msg: ItemEnchantmentsComponentSMSG) -> void:
	if msg == null:
		_glow.clear_tint()
		_countdown_ring.stop()
		return

	_glow.tint(_ENCHANTED_TINT)
	var soonest := -1
	for i in msg.EnchantmentIds.size():
		if msg.RemainingSeconds[i] > 0.0 and (soonest < 0 or msg.RemainingSeconds[i] < msg.RemainingSeconds[soonest]):
			soonest = i
	if soonest < 0:
		_countdown_ring.stop()
	else:
		_countdown_ring.start(msg.RemainingSeconds[soonest], msg.TotalSeconds[soonest])


## Null when anybody may pick the item up. A holder sees it glitter; everyone else sees it faded.
func set_loot_claim(msg: LootClaimComponentSMSG) -> void:
	var held_for_me := msg != null and msg.HolderAccountIds.has(ConnectionManager.session.account_id)
	_claim_glitter.visible = held_for_me
	_claim_glitter.emitting = held_for_me
	_fade(msg != null and not held_for_me)


func _fade(faded: bool) -> void:
	_glow.visible = not faded
	for node: GeometryInstance3D in find_children("*", "GeometryInstance3D", true, false):
		if node is GPUParticles3D or _countdown_ring.is_ancestor_of(node):
			continue
		node.transparency = _CLAIMED_BY_OTHERS_TRANSPARENCY if faded else 0.0


func get_item_entity_id() -> int:
	return _entity_id


func _on_area_3d_input_event(_camera: Node, event: InputEvent, event_position: Vector3, _normal: Vector3, _shape_idx: int) -> void:
	if not MouseManager.is_click_event(event):
		return

	MouseManager.get_instance().object_clicked(self, event, event_position)


func _on_area_3d_mouse_entered() -> void:
	MouseManager.get_instance().on_object_hover(self, true)


func _on_area_3d_mouse_exited() -> void:
	MouseManager.get_instance().on_object_hover(self, false)
