extends Panel
class_name EquipSlot

## One equipment slot in the [Equipment] window.
##
## Accepts items dragged out of the inventory (the same `inventory_item` drag payload
## [GroundDropZone] consumes) and unequips on double click. Both are only *requests*: the server
## decides and answers with a fresh EquipmentComponentSMSG, so this node never mutates its own state
## optimistically - it only ever renders what [Equipment] tells it to.

signal equip_requested(item_id: int, player_item_id: int, slot: int)
signal unequip_requested(slot: int)

## Which slot this is, as an [enum EquipmentSlot.Slot].
@export var slot: int = 0

@onready var _icon: TextureRect = %Icon
@onready var _label: Label = %SlotLabel
@onready var _wear: WearBar = %Wear

## False when the wearer's species simply has no such slot - the slot then renders dimmed and
## refuses every drop.
var _available: bool = true
## The armor types the wearer's body carries, as [member BestiaResource.armor_types]; armor of any other weight
## is refused at the drop. Set by [Equipment] on every render.
var armor_mask: int = EquipmentSlot.ALL_ARMOR_TYPES
var _item: ItemResource = null
var _unique_id: int = 0
## The worn copy, written out by [ItemDetail]. Empty for an empty slot.
var _detail: String = ""
var _durability: int = 0
var _max_durability: int = 0


func _ready() -> void:
	_refresh()


## Called by [Equipment] whenever the worn item (or the wearer) changes. Pass null to empty the slot.
## A torch burns down while worn, so the wear bar is shown here as well as in the bag.
func set_item(item: ItemResource, unique_id: int, detail: String = "", durability: int = 0, max_durability: int = 0) -> void:
	_item = item
	_unique_id = unique_id
	_detail = detail
	_durability = durability
	_max_durability = max_durability
	if is_node_ready():
		_refresh()


func set_available(available: bool) -> void:
	_available = available
	if is_node_ready():
		_refresh()


func _refresh() -> void:
	_icon.texture = _item.get_icon() if _item != null else null
	_icon.visible = _item != null
	_label.visible = _item == null
	_wear.show_wear(_durability if _item != null else 0, _max_durability if _item != null else 0)
	_label.text = EquipmentSlot.display_name(slot)
	modulate = Color(1, 1, 1, 1) if _available else Color(1, 1, 1, 0.35)
	if _item == null:
		tooltip_text = EquipmentSlot.display_name(slot)
	else:
		tooltip_text = _detail if not _detail.is_empty() else tr(_item.name_key)


## The same BBCode tooltip the inventory uses, so a worn copy reads the way it did in the bag.
func _make_custom_tooltip(for_text: String) -> Object:
	if _item == null:
		return null

	var label := RichTextLabel.new()
	label.bbcode_enabled = true
	label.fit_content = true
	label.scroll_active = false
	label.custom_minimum_size = Vector2(320, 0)
	label.text = ItemEnchantmentText.with_time_left(for_text)

	var panel := PanelContainer.new()
	panel.add_child(label)
	return panel


func _can_drop_data(_at_position: Vector2, data: Variant) -> bool:
	if not _available or typeof(data) != TYPE_DICTIONARY or data.get("source") != "inventory_item":
		return false

	var item_resource := ItemDB.get_instance().get_item(data.get("id", 0)) as ItemResource
	if item_resource == null:
		return false

	return EquipmentSlot.fits(item_resource, slot) and EquipmentSlot.wears_armor_type(armor_mask, item_resource)


func _drop_data(_at_position: Vector2, data: Variant) -> void:
	equip_requested.emit(data.get("id", 0), data.get("player_item_id", 0), slot)


func _gui_input(event: InputEvent) -> void:
	if event is InputEventMouseButton \
			and event.button_index == MOUSE_BUTTON_LEFT \
			and event.double_click \
			and _item != null:
		unequip_requested.emit(slot)
