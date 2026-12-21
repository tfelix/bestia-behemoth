extends PanelContainer
class_name ShortcutContainer

signal shortcut_changed(row: int, number: int, shortcut_data: ShortcutData)
signal item_count_requested( row: int, number: int, item_id: int)
## A shortcut names an item kind, not a pile. The bar picks the pile, because only it knows the inventory.
signal item_use_requested(item_id: int)

@export
var shortcut_row: int = 0

@export
var shortcut_number: int = 0

## The input action that fires this slot. Empty for the shortcut bar's own `shortcut_<row>_<number>`.
@export var action_name: String = ""
## Off for a slot that only shows and edits what a key fires - the emote window's copy of the emote bar, whose keys
## the always-present [Shortcuts] node answers, so a closed window still emotes and an open one does not emote twice.
@export var listens_to_key: bool = true
## Takes emotes and nothing else, as the emote bar does.
@export var emotes_only: bool = false

@onready var shortcut: Label = %Shortcut
@onready var _icon: TextureRect = %Icon
@onready var _count: Label = %Count
@onready var _count_bg: PanelContainer = %ShortcutBg
@onready var _shared_mark: Label = %SharedMark

const DISABLED_MODULATE: Color = Color(0.4, 0.4, 0.4, 0.6)
const SHARED_MARK := "★"

var _prompt_action: String = ""
var _shortcut_data: ShortcutData = ShortcutData.new()
var _is_dragging_self: bool = false
## The left button went down on this slot and has not come up yet.
var _click_pending: bool = false
var _disabled: bool = false
## Shows the shared layer's slot because this layer's own slot is empty. Such a slot is edited on the shared layer
## only, so a drag here cannot move it away.
var _from_shared: bool = false
## The level the controlled entity can cast the slot's skill at. 0 when it does not know the skill.
var _usable_skill_level: int = 1
## The highest level the wheel may pick while this slot's skill is aimed: the learned one, or the slot's own until the
## skill list has arrived.
var _skill_level_cap: int = 1
## Seconds left on a skill that is recovering, over the icon.
var _cooldown: Label
## An emote with no icon yet shows its glyph here instead.
var _glyph: Label


func _ready() -> void:
	# assigning your input action from Project Settings Input Map
	_prompt_action = action_name if not action_name.is_empty() else "shortcut_%s_%s" % [shortcut_row, shortcut_number]
	if not action_name.is_empty():
		# Not a bare key, so the modifier is part of the label: "Alt+1".
		shortcut.text = Hotkeys.label_of(_prompt_action)
	elif InputMap.has_action(_prompt_action):
		# Bindings are physical (US positions), so the label is translated to what the player's own layout prints
		# on that key: the key right of T reads Z on a German keyboard, not Y.
		var key_action = InputMap.action_get_events(_prompt_action)[0]
		var layout_keycode = DisplayServer.keyboard_get_keycode_from_physical(key_action.physical_keycode)
		shortcut.text = OS.get_keycode_string(layout_keycode)

	_cooldown = Label.new()
	_cooldown.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_cooldown.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	_cooldown.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_cooldown.add_theme_font_size_override("font_size", 18)
	_cooldown.add_theme_constant_override("outline_size", 4)
	_cooldown.add_theme_color_override("font_outline_color", Color.BLACK)
	_cooldown.visible = false
	add_child(_cooldown)

	_glyph = Label.new()
	_glyph.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_glyph.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	_glyph.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_glyph.add_theme_font_size_override("font_size", 18)
	_glyph.visible = false
	add_child(_glyph)

	_update_display()


func _process(_delta: float) -> void:
	var left := 0.0
	if _shortcut_data.type == ShortcutData.ShortcutType.SKILL:
		left = SkillCooldowns.remaining_seconds(_shortcut_data.reference_id)

	_cooldown.visible = left > 0.0
	if _cooldown.visible:
		_cooldown.text = "%d" % ceili(left)
	_icon.modulate = DISABLED_MODULATE if _disabled or left > 0.0 else Color.WHITE
	_glyph.modulate = _icon.modulate


func _shortcut_input(event: InputEvent) -> void:
	if not listens_to_key:
		return
	# Exact, so a slot's bare key does not also fire under a modifier: Alt+G opens the guild window, it does not
	# use what sits on G.
	if event.is_action_pressed(_prompt_action, false, true):
		trigger_shortcut()
		get_viewport().set_input_as_handled()


## A left click fires the slot as its key would. On release, like a button, because pressing and moving picks the
## slot up instead: once a drag starts the viewport takes the mouse, and the release never arrives here.
func _gui_input(event: InputEvent) -> void:
	if not listens_to_key:
		return
	var button := event as InputEventMouseButton
	if button == null or button.button_index != MOUSE_BUTTON_LEFT:
		return
	if button.pressed:
		_click_pending = true
		accept_event()
	elif _click_pending:
		_click_pending = false
		accept_event()
		if Rect2(Vector2.ZERO, size).has_point(button.position):
			trigger_shortcut()


func _drop_data(_at_position: Vector2, data: Variant) -> void:
	var source_container = data.get("source_container", null)

	# Dragged from another shortcut slot: move it here, swapping if this slot
	# is already occupied, instead of leaving a copy behind.
	if source_container is ShortcutContainer and source_container != self:
		var previous_data: ShortcutData = _shortcut_data.duplicate()
		var previous_was_shared := _from_shared
		set_shortcut(data)

		if previous_data.is_empty() or previous_was_shared:
			source_container.clear_shortcut()
		else:
			source_container.set_shortcut(_to_shortcut_dict(previous_data))
	else:
		set_shortcut(data)


# Accepts items as well as skills, except for passive ones - those are always on and have no
# activation to bind a key to. Checked here and not only at the drag source (the Skills window) because a
# shortcut assigned before a skill became passive can still be dragged from slot to slot.
func _can_drop_data(_at_position: Vector2, data: Variant) -> bool:
	if typeof(data) != TYPE_DICTIONARY:
		return false

	if data["type"] == "emote":
		return true
	if emotes_only:
		return false

	if data["type"] == "skill":
		return not _is_passive_skill(data["id"])

	return data["type"] == "item"


# A skill missing from the Attack DB is not treated as passive: it already reports itself loudly in
# _update_display(), and refusing the drop on top of that would just hide the actual problem.
func _is_passive_skill(skill_id: int) -> bool:
	var attack: AttackResource = AttackDB.get_instance().get_attack(skill_id)
	return attack != null and attack.is_passive


# Allows an assigned shortcut to be picked up and dragged elsewhere.
func _get_drag_data(_at_position: Vector2) -> Variant:
	if _shortcut_data.is_empty() or _from_shared:
		return null

	if _icon.texture == null and _glyph.visible:
		var glyph_preview := Label.new()
		glyph_preview.text = _glyph.text
		glyph_preview.add_theme_font_size_override("font_size", 18)
		set_drag_preview(glyph_preview)
	else:
		var preview: TextureRect = TextureRect.new()
		preview.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
		preview.size = Vector2(50, 50)
		preview.pivot_offset = preview.size / 2.0
		preview.texture = _icon.texture
		set_drag_preview(preview)

	_is_dragging_self = true

	var drag_data := _to_shortcut_dict(_shortcut_data)
	if drag_data.is_empty():
		return null

	drag_data["source_container"] = self
	return drag_data


# Converts shortcut data into the dictionary format used both for drag data
# and for set_shortcut(), so a slot's contents can be handed off to another.
func _to_shortcut_dict(data: ShortcutData) -> Dictionary:
	match data.type:
		ShortcutData.ShortcutType.ITEM:
			return {"type": "item", "id": data.reference_id}
		ShortcutData.ShortcutType.SKILL:
			return {"type": "skill", "id": data.reference_id, "level": data.skill_level}
		ShortcutData.ShortcutType.EMOTE:
			return {"type": "emote", "kind": data.emote_kind}

	return {}


# NOTIFICATION_DRAG_END is broadcast to every control in the viewport, so only
# react when this container was the one that started the drag. If it wasn't
# dropped onto a valid target (e.g. dropped on the game background), remove it.
func _notification(what: int) -> void:
	if what == NOTIFICATION_DRAG_BEGIN:
		_click_pending = false
	if what == NOTIFICATION_DRAG_END and _is_dragging_self:
		_is_dragging_self = false
		if not get_viewport().gui_is_drag_successful():
			clear_shortcut()


func trigger_shortcut() -> void:
	if _shortcut_data.is_empty():
		return

	# Precondition no longer met (e.g. item left the inventory while offline).
	# Keep the assignment so it lights back up if the player gets the item
	# again, but don't let it fire.
	if _disabled:
		return

	# Default handling based on type
	match _shortcut_data.type:
		ShortcutData.ShortcutType.ITEM:
			_use_item()
		ShortcutData.ShortcutType.SKILL:
			_use_skill()
		ShortcutData.ShortcutType.EMOTE:
			PlayerRequests.send_emote(_shortcut_data.emote_kind)


# Sets the shortcut depending on the dropped class.
func set_shortcut(data: Dictionary) -> void:
	_shortcut_data.clear()

	if data["type"] == "emote":
		_shortcut_data.type = ShortcutData.ShortcutType.EMOTE
		_shortcut_data.emote_kind = data["kind"]
	elif data["type"] == "item":
		_shortcut_data.type = ShortcutData.ShortcutType.ITEM
		_shortcut_data.reference_id = data["id"]
	elif data["type"] == "skill":
		_shortcut_data.type = ShortcutData.ShortcutType.SKILL
		_shortcut_data.reference_id = data["id"]
		_shortcut_data.skill_level = data.get("level", 1)
		_usable_skill_level = _shortcut_data.skill_level
		_skill_level_cap = _shortcut_data.skill_level

	_update_display()
	shortcut_changed.emit(shortcut_row, shortcut_number, _shortcut_data)


func get_shortcut_data() -> ShortcutData:
	return _shortcut_data


func set_shortcut_data(data: ShortcutData, from_shared: bool = false) -> void:
	_shortcut_data = data
	_usable_skill_level = data.skill_level
	_skill_level_cap = data.skill_level
	_from_shared = from_shared
	_shared_mark.visible = from_shared
	tooltip_text = tr("SHORTCUTS_SHARED_SLOT_TIP") % [SHARED_MARK] if from_shared else ""
	_update_display()


func update_item_count(count: int) -> void:
	if _shortcut_data.type == ShortcutData.ShortcutType.ITEM:
		_count.text = str(count)
		_count_bg.visible = count > 0
		set_disabled(count <= 0)


## [param cap] is the level the wheel may raise a cast to while aiming, see MouseStateSkillTargeting.max_skill_level.
func set_usable_skill_level(level: int, cap: int = 0) -> void:
	if _shortcut_data.type == ShortcutData.ShortcutType.SKILL:
		_usable_skill_level = level
		_skill_level_cap = maxi(cap, level)
		set_disabled(level <= 0)


# Grays out the icon and blocks trigger_shortcut() while keeping the
# assignment, drag/drop, and clearing fully functional.
func set_disabled(disabled: bool) -> void:
	_disabled = disabled
	_icon.modulate = DISABLED_MODULATE if disabled else Color.WHITE
	_glyph.modulate = _icon.modulate


func clear_shortcut() -> void:
	_shortcut_data.clear()
	_update_display()
	shortcut_changed.emit(shortcut_row, shortcut_number, _shortcut_data)


func _update_display() -> void:
	_glyph.visible = false
	if _shortcut_data.is_empty():
		_icon.texture = null
		_icon.visible = false
		_count_bg.visible = false
		set_disabled(false)
		return

	_icon.visible = true

	match _shortcut_data.type:
		ShortcutData.ShortcutType.EMOTE:
			_show_emote()
		ShortcutData.ShortcutType.ITEM:
			var item = ItemDB.get_instance().get_item(_shortcut_data.reference_id)
			if item:
				_icon.texture = item.get_icon()
				# Request initial count update, which also refreshes the disabled state
				item_count_requested.emit(shortcut_row, shortcut_number, _shortcut_data.reference_id)
				_count.visible = true
			else:
				printerr("Item ID %s not found in item_db, can not display it" % [_shortcut_data.reference_id])
		ShortcutData.ShortcutType.SKILL:
			var attack = AttackDB.get_instance().get_attack(_shortcut_data.reference_id)
			if attack:
				_icon.texture = attack.get_icon()
			else:
				printerr("Attack ID %s not found in AttackDB, can not display it" % [_shortcut_data.reference_id])
			_count.visible = false
			set_disabled(false)


## A skill names itself and the level a press casts it at: the slot's, or the lower one the body has learned. A
## shared slot's note follows on the next line.
func _get_tooltip(_at_position: Vector2) -> String:
	if _shortcut_data.type != ShortcutData.ShortcutType.SKILL:
		return tooltip_text
	var attack: AttackResource = AttackDB.get_instance().get_attack(_shortcut_data.reference_id)
	if attack == null:
		return tooltip_text
	var level := _usable_skill_level if _usable_skill_level > 0 else _shortcut_data.skill_level
	var tip := tr("SHORTCUTS_SKILL_TIP") % [attack.display_name(), level]
	if _from_shared:
		tip += "\n" + tr("SHORTCUTS_SHARED_SLOT_TIP") % [SHARED_MARK]
	return tip


## Greyed out while the body the player controls has no clips for it - a bestia cannot cheer yet.
func _show_emote() -> void:
	var emote := EmoteDB.get_instance().get_emote(_shortcut_data.emote_kind)
	_count_bg.visible = false
	if emote == null:
		printerr("Emote %s not found in EmoteDB, can not display it" % [_shortcut_data.emote_kind])
		_icon.texture = null
		return

	_icon.texture = emote.icon
	_glyph.text = emote.glyph
	_glyph.visible = emote.icon == null
	if not _from_shared:
		tooltip_text = "%s (/%s)" % [tr(emote.label_key), emote.command()]
	set_disabled(not EmoteDB.controlled_can_play(emote))


func _use_item() -> void:
	item_use_requested.emit(_shortcut_data.reference_id)


func _use_skill() -> void:
	var attack = AttackDB.get_instance().get_attack(_shortcut_data.reference_id)
	if attack == null:
		printerr("ShortcutContainer: Can not use skill, no attack returned for ID: %s" % [_shortcut_data.reference_id])
		return
	attack.use_skill(_usable_skill_level, _skill_level_cap)
