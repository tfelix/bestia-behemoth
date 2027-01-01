class_name PropTooltip
extends PanelContainer

## Names the prop under the cursor that a click gathers, fells or breaks, and says what that takes.

## M_HERBALISM in the server's skills.yml.
const _HERBALISM_SKILL_ID := 20
## The herb levels of each Herbalism rank, as the server's HerbPicking counts them.
const _UNTRAINED_HERB_LEVEL := 10
const _HERB_LEVELS_PER_RANK := 20.0
const _HERBALISM_MAX_RANK := 5

const _FELLING_TOOL := "FELLING"
const _AXES: Array[String] = ["AXE", "GREATAXE"]

## Long enough that sweeping the mouse across a wood does not flash a name per tree.
const _DELAY_SECONDS := 0.25
## Clear of the cursor's art, in pixels.
const _CURSOR_OFFSET := Vector2(22.0, 22.0)

@export var name_label: Label
@export var need_label: Label

## Herbalism by entity id, as the skill lists arrive.
var _herbalism: Dictionary[int, int] = {}
var _target_id: int = 0
var _hovered_seconds: float = 0.0


func _ready() -> void:
	hide()
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)


func _on_entity_received(msg: EntitySMSG) -> void:
	if not msg is SkillListSMSG:
		return
	var rank := 0
	for entry: SkillListEntry in msg.Skills:
		if entry.SkillId == _HERBALISM_SKILL_ID:
			rank = maxi(rank, entry.Level)
	_herbalism[msg.EntityId] = rank


func _process(delta: float) -> void:
	var prop := _hovered_prop()
	if prop == null:
		_target_id = 0
		hide()
		return

	if prop.entity_id != _target_id:
		_target_id = prop.entity_id
		_hovered_seconds = 0.0
		hide()
	_hovered_seconds += delta
	if _hovered_seconds < _DELAY_SECONDS:
		return

	if not visible:
		describe(prop)
		show()
	_follow_cursor()


## Null for anything without a name to tell, and while the cursor is not free to point at the world.
func _hovered_prop() -> PropPicker:
	var mouse := MouseManager.get_instance()
	if mouse == null or not is_instance_valid(mouse.hovered_object):
		return null
	if Input.mouse_mode == Input.MOUSE_MODE_CAPTURED or mouse.is_targeting() or mouse.is_pointer_over_ui():
		return null

	var prop := mouse.hovered_object as PropPicker
	return prop if prop != null and not name_of(prop).is_empty() else null


func describe(prop: PropPicker) -> void:
	name_label.text = name_of(prop)
	match prop.needs:
		&"axe":
			_show_need(tr("PROP_NEEDS_AXE"), _holds_axe())
		&"herbalism":
			var rank := herbalism_rank_for(_item_of(prop).level)
			if rank > 0:
				_show_need(tr("PROP_NEEDS_HERBALISM") % rank, _master_herbalism() >= rank)
			else:
				_show_need(tr("PROP_NEEDS_NOTHING"), true)
		&"forage":
			_show_need(tr("PROP_NEEDS_FORAGE"), true)
		_:
			_show_need(tr("PROP_NEEDS_NOTHING") if prop.collectible else "", true)
	# A container keeps the size of its longest text so far.
	reset_size()


func name_of(prop: PropPicker) -> String:
	if not prop.name_key.is_empty():
		return tr(prop.name_key)
	var item := _item_of(prop)
	return tr(item.name_key) if item != null else ""


## The Herbalism rank that picks a herb of [param herb_level], 0 for one anybody picks.
static func herbalism_rank_for(herb_level: int) -> int:
	if herb_level <= _UNTRAINED_HERB_LEVEL:
		return 0
	return mini(ceili(herb_level / _HERB_LEVELS_PER_RANK), _HERBALISM_MAX_RANK)


func _show_need(text: String, is_met: bool) -> void:
	need_label.text = text
	need_label.visible = not text.is_empty()
	need_label.theme_type_variation = &"SmallMutedLabel" if is_met else &"DangerLabel"


func _item_of(prop: PropPicker) -> ItemResource:
	return ItemDB.get_instance().get_item(prop.yield_item_id)


## A bestia picks with its master's Herbalism.
func _master_herbalism() -> int:
	var entities := EntityManager.get_instance()
	return _herbalism.get(entities.get_owned_master_entity_id(), 0) if entities != null else 0


func _holds_axe() -> bool:
	var entities := EntityManager.get_instance()
	var body := entities.get_controlled_entity() if entities != null else null
	if body == null:
		return false
	var held: EquippedItem = body.get_equipment().get(EquipmentSlot.Slot.RIGHT_HAND)
	var item := ItemDB.get_instance().get_item(held.ItemId) if held != null else null
	return item != null and (item.tool_kind == _FELLING_TOOL or item.weapon_type in _AXES)


## Beside the cursor, flipped to its other side where the screen ends.
func _follow_cursor() -> void:
	var cursor := get_global_mouse_position()
	var at := cursor + _CURSOR_OFFSET
	var screen := get_viewport_rect().size
	if at.x + size.x > screen.x:
		at.x = cursor.x - size.x
	if at.y + size.y > screen.y:
		at.y = cursor.y - size.y
	global_position = at
