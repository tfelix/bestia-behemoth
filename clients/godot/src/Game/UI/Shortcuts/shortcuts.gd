extends HBoxContainer
class_name Shortcuts

const SHORTCUTS_SAVE_PATH = "user://shortcuts_config.json"
const SHARED_MARK := ShortcutContainer.SHARED_MARK

## The emote bar was edited, another master's was loaded, or the controlled body changed what it can play.
signal emote_bar_changed

signal skills_win_toggled
signal emotes_win_toggled

## Assigned by Game/UI/ui.gd after WidgetWindow instantiates the Inventory content, which
## happens later than this node's own _ready() - so the signal connection can't happen
## inline here and is deferred to the setter instead.
@export var inventory: Inventory = null:
	set(value):
		inventory = value
		if is_node_ready():
			_connect_inventory_signal()

## Off for a bar its scene fills, as the intro does: it starts empty, and nothing on it is saved.
@export var keeps_layout := true

@onready var _rows: VBoxContainer = %Rows
@onready var _pager: VBoxContainer = %PagerButtons
@onready var _skills_button: Button = %Skills
@onready var _emotes_button: Button = %Emotes

var _shortcut_containers: Array[ShortcutContainer] = []
var _layer_label: Label

## The whole save file: master id (as string, JSON object keys always are) -> that master's
## [method ShortcutLayout.to_dict]. Kept in memory so saving the selected master never has to re-read
## the file and can't drop the entries of the masters that aren't currently loaded.
var _all_shortcuts: Dictionary = {}
var _layout := ShortcutLayout.new()
## Whose layers the bar shows: the master's, or those of the bestia the player controls.
var _entity_key := ShortcutLayout.MASTER_KEY
var _controlled_entity_id := 0
## Entity id -> { skill id -> level } from the last skill list of that entity. A shared slot can hold a skill the
## controlled entity does not know, or knows at a lower level.
var _known_skills: Dictionary = {}
## Guild skill id -> the guild's level in it, kept only while this player's rank may cast guild skills.
var _guild_skill_levels: Dictionary[int, int] = {}
## False until the first guild info has arrived. Until then a guild skill slot keeps its own level.
var _guild_synced := false


func _ready() -> void:
	add_to_group("world_blocking_ui")
	_build_pager()
	_wire_window_button(_skills_button, &"toggle_skills", skills_win_toggled)
	_wire_window_button(_emotes_button, &"toggle_emotes", emotes_win_toggled)
	_collect_shortcut_containers()
	_connect_signals()
	load_shortcuts()


## The global Input state, so a key works whichever control has the focus.
func _process(_delta: float) -> void:
	if Input.is_action_just_pressed("toggle_skills"):
		skills_win_toggled.emit()
	if Input.is_action_just_pressed("toggle_emotes"):
		emotes_win_toggled.emit()


## The button shows only an icon, so its tooltip names the key that opens the same window.
func _wire_window_button(button: Button, hotkey_action: StringName, toggled: Signal) -> void:
	button.pressed.connect(func() -> void: toggled.emit())
	var hotkey := Hotkeys.label_of(hotkey_action)
	if not hotkey.is_empty():
		button.tooltip_text = "%s (%s)" % [tr(button.tooltip_text), hotkey]


func tutorial_targets() -> Dictionary[StringName, Control]:
	return {&"shortcuts": self, &"menu_skills": _skills_button}


func _shortcut_input(event: InputEvent) -> void:
	for layer in ShortcutLayout.SHARED_LAYER + 1:
		if event.is_action_pressed(_layer_action(layer), false, true):
			select_layer(layer)
			get_viewport().set_input_as_handled()
			return
	# Answered here and not by the emote window's slots, so the bar works with the window closed.
	for number in ShortcutLayout.EMOTE_SLOT_COUNT:
		if event.is_action_pressed(emote_action(number), false, true):
			trigger_emote_slot(number)
			get_viewport().set_input_as_handled()
			return


static func emote_action(number: int) -> StringName:
	return StringName("emote_%d" % [number + 1])


func get_emote_slot(number: int) -> ShortcutData:
	return _layout.get_emote_slot(number)


func set_emote_slot(number: int, data: ShortcutData) -> void:
	_layout.set_emote_slot(number, data)
	save_shortcuts()
	emote_bar_changed.emit()


func trigger_emote_slot(number: int) -> void:
	var slot := _layout.get_emote_slot(number)
	if slot.type != ShortcutData.ShortcutType.EMOTE or slot.is_empty():
		return
	var emote := EmoteDB.get_instance().get_emote(slot.emote_kind)
	if emote != null and EmoteDB.controlled_can_play(emote):
		PlayerRequests.send_emote(emote.kind)


## Puts a skill on the master's first bar and returns its slot.
func put_skill(row: int, number: int, skill_id: int) -> ShortcutContainer:
	var data := ShortcutData.new()
	data.type = ShortcutData.ShortcutType.SKILL
	data.reference_id = skill_id
	_layout.set_slot(ShortcutLayout.MASTER_KEY, 0, row, number, data)
	_show_active_layer()
	return _find_container(row, number)


func select_layer(layer: int) -> void:
	_layout.set_active_layer(_entity_key, layer)
	_show_active_layer()
	save_shortcuts()


func _cycle_layer(step: int) -> void:
	select_layer(posmod(_active_layer() + step, ShortcutLayout.SHARED_LAYER + 1))


func _active_layer() -> int:
	return _layout.active_layer_of(_entity_key)


func _build_pager() -> void:
	var up := _pager_button("▲", tr("SHORTCUTS_NEXT_BAR"), 1)
	_layer_label = UiStyle.label("", 16, UiStyle.TEXT)
	_layer_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_layer_label.mouse_filter = Control.MOUSE_FILTER_PASS
	var down := _pager_button("▼", tr("SHORTCUTS_PREVIOUS_BAR"), -1)
	for control in [up, _layer_label, down]:
		_pager.add_child(control)


func _pager_button(glyph: String, tooltip: String, step: int) -> Button:
	var button := UiStyle.glyph_button(glyph, tooltip)
	button.add_theme_color_override("font_hover_color", UiStyle.TEXT)
	button.pressed.connect(_cycle_layer.bind(step))
	return button


func _update_pager() -> void:
	var shared_hotkey := Hotkeys.label_of(_layer_action(ShortcutLayout.SHARED_LAYER))
	if _active_layer() == ShortcutLayout.SHARED_LAYER:
		_layer_label.text = SHARED_MARK
		_layer_label.add_theme_color_override("font_color", UiStyle.ACCENT)
		_layer_label.tooltip_text = tr("SHORTCUTS_SHARED_BAR_TIP") % [shared_hotkey]
		return

	var first := Hotkeys.label_of(_layer_action(0))
	var last := Hotkeys.label_of(_layer_action(ShortcutLayout.LAYER_COUNT - 1))
	_layer_label.text = str(_active_layer() + 1)
	_layer_label.add_theme_color_override("font_color", UiStyle.TEXT)
	_layer_label.tooltip_text = tr("SHORTCUTS_BAR_TIP") % [
		_active_layer() + 1, ShortcutLayout.LAYER_COUNT, first, last, SHARED_MARK, shared_hotkey]


static func _layer_action(layer: int) -> StringName:
	if layer == ShortcutLayout.SHARED_LAYER:
		return &"shortcut_layer_shared"
	return StringName("shortcut_layer_%d" % [layer + 1])


func _collect_shortcut_containers() -> void:
	_shortcut_containers.clear()
	_find_shortcut_containers()


func _find_shortcut_containers() -> void:
	for row in _rows.get_children():
		for child in row.get_children():
			if child.get_script() and child.get_script().get_global_name() == "ShortcutContainer":
				_shortcut_containers.append(child)


func _connect_signals() -> void:
	for container in _shortcut_containers:
		if not container.shortcut_changed.is_connected(_on_shortcut_changed):
			container.shortcut_changed.connect(_on_shortcut_changed)
		if not container.item_count_requested.is_connected(_on_item_count_requested):
			container.item_count_requested.connect(_on_item_count_requested)
		if not container.item_use_requested.is_connected(_on_item_use_requested):
			container.item_use_requested.connect(_on_item_use_requested)
	_connect_inventory_signal()

	var entity_manager := EntityManager.get_instance()
	if entity_manager != null:
		entity_manager.controlled_entity_changed.connect(_on_controlled_entity_changed)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(GuildSMSG).connect(_on_guild_message)


func _on_controlled_entity_changed(_previous_id: int, entity_id: int) -> void:
	_controlled_entity_id = entity_id
	SkillCooldowns.controlled_entity_id = entity_id
	_entity_key = ShortcutLayout.entity_key_of(entity_id, EntityManager.get_instance().get_owned_master_entity_id())
	_show_active_layer()
	emote_bar_changed.emit()
	# The server answers for the controlled entity, so this fetches the skills of the one just switched to.
	if ConnectionManager.is_ready_to_send():
		SkillRequests.get_skills()


func _on_entity_received(msg: EntitySMSG) -> void:
	if not msg is SkillListSMSG:
		return
	var levels := {}
	# A spell copied with Plagiarism may also be listed as a tree node the master never learned.
	for entry in msg.Skills:
		levels[entry.SkillId] = maxi(levels.get(entry.SkillId, 0), entry.Level)
	_known_skills[msg.EntityId] = levels
	if msg.EntityId == _controlled_entity_id:
		_show_active_layer()


## Until the controlled entity's skill list has arrived, every skill counts as known at the slot's level.
func _usable_skill_level(slot: ShortcutData) -> int:
	if _is_guild_skill(slot):
		return _guild_skill_level(slot)
	if not _known_skills.has(_controlled_entity_id):
		return slot.skill_level
	return mini(slot.skill_level, _known_skills[_controlled_entity_id].get(slot.reference_id, 0))


## The highest level the controlled entity may cast the slot's skill at, which the wheel may pick while aiming it. The
## slot's own level until the skill list arrives.
func _learned_skill_level(slot: ShortcutData) -> int:
	if _is_guild_skill(slot):
		return _guild_skill_level(slot)
	if not _known_skills.has(_controlled_entity_id):
		return slot.skill_level
	return _known_skills[_controlled_entity_id].get(slot.reference_id, 0)


## A guild skill is on no entity's skill list. The master casts it at the guild's current level, not at the level the
## slot was dragged at, and only while its rank allows it, the same rule as GuildSkillGrant on the server. A bestia
## never may.
func _guild_skill_level(slot: ShortcutData) -> int:
	if not _guild_synced:
		return slot.skill_level
	if _entity_key != ShortcutLayout.MASTER_KEY:
		return 0
	return _guild_skill_levels.get(slot.reference_id, 0)


func _on_guild_message(message: GuildSMSG) -> void:
	if message is GuildInfoSMSG:
		_guild_skill_levels.clear()
		if message.MayUseGuildSkills():
			for skill in message.Skills:
				_guild_skill_levels[skill.SkillId] = skill.Level
	elif message is GuildLeftSMSG:
		_guild_skill_levels.clear()
	else:
		return
	_guild_synced = true
	_show_active_layer()


func _is_guild_skill(slot: ShortcutData) -> bool:
	if slot.type != ShortcutData.ShortcutType.SKILL:
		return false
	var attack: AttackResource = AttackDB.get_instance().get_attack(slot.reference_id)
	return attack != null and attack.tree == "GUILD"


func _connect_inventory_signal() -> void:
	if inventory and not inventory.inventory_updated.is_connected(_on_inventory_updated):
		inventory.inventory_updated.connect(_on_inventory_updated)
		print_debug("Shortcuts: Inventory update signal connected")


func _on_shortcut_changed(row: int, number: int, data: ShortcutData) -> void:
	_layout.set_slot(_entity_key, _active_layer(), row, number, data)
	# A cleared slot may now show the shared slot below it.
	_show_slot(_find_container(row, number))
	save_shortcuts()


func _on_item_count_requested(_row: int, _number: int, _item_id: int) -> void:
	var container = _find_container(_row, _number)
	if container:
		var item_count = _get_item_count_from_inventory(_item_id)
		container.update_item_count(item_count)


func _on_item_use_requested(item_id: int) -> void:
	var item_res = ItemDB.get_instance().get_item(item_id)
	if item_res == null:
		printerr("Shortcuts: Can not use item, no item returned for ID: %s" % [item_id])
		return

	var player_item_id := inventory.first_held(item_id) if inventory else 0
	# A tool with a use script, like a shovel, is used from the hand as well as from the bag.
	if player_item_id == 0 and inventory and item_res.item_script:
		player_item_id = inventory.first_worn(item_id)
	if player_item_id == 0:
		return

	item_res.use_item(player_item_id)


func _on_inventory_updated() -> void:
	# Update all item counts when inventory changes
	for container in _shortcut_containers:
		var data = container.get_shortcut_data()
		if data.type == ShortcutData.ShortcutType.ITEM:
			var count = _get_item_count_from_inventory(data.reference_id)
			container.update_item_count(count)


func _get_item_count_from_inventory(item_id: int) -> int:
	if not inventory:
		print_debug("Shortcuts: Item count updated too early, inventory not set yet")
		return 0
	if inventory.is_initialized_for_current_entity() == false:
		print_debug("Shortcuts: Item count updated too early, inventory not initialized yet")
		pass
	return inventory.get_item_count(item_id)


func _find_container(row: int, number: int) -> ShortcutContainer:
	for container in _shortcut_containers:
		if container.shortcut_row == row and container.shortcut_number == number:
			return container
	return null


func save_shortcuts() -> void:
	if not keeps_layout:
		return
	var master_key = ConnectionManager.session.current_master_key()
	if master_key.is_empty():
		push_warning("Shortcuts: no master selected, not persisting the bar")
		return

	_all_shortcuts[master_key] = _layout.to_dict()

	var json_string = JSON.stringify(_all_shortcuts, "\t")
	var file = FileAccess.open(SHORTCUTS_SAVE_PATH, FileAccess.WRITE)
	if file:
		file.store_string(json_string)
		file.close()
		print("Shortcuts of master %s saved to: %s" % [master_key, SHORTCUTS_SAVE_PATH])
	else:
		push_error("Failed to save shortcuts configuration")


func load_shortcuts() -> void:
	if keeps_layout:
		_read_store_from_disk()
		_layout = ShortcutLayout.from_dict(_all_shortcuts.get(ConnectionManager.session.current_master_key()))
	_show_active_layer()
	emote_bar_changed.emit()


func _read_store_from_disk() -> void:
	_all_shortcuts = {}

	if not FileAccess.file_exists(SHORTCUTS_SAVE_PATH):
		print("No shortcuts configuration found, starting fresh")
		return

	var file = FileAccess.open(SHORTCUTS_SAVE_PATH, FileAccess.READ)
	if not file:
		push_error("Failed to load shortcuts configuration")
		return

	var json_string = file.get_as_text()
	file.close()

	var json = JSON.new()
	var error = json.parse(json_string)

	if error != OK:
		push_error("Failed to parse shortcuts JSON: ", json.get_error_message())
		return

	if typeof(json.data) != TYPE_DICTIONARY:
		# Pre-per-master files were a bare array shared by every master. There is no way to tell
		# which master built it, so it is dropped rather than handed to an arbitrary one.
		push_warning("Discarding shortcuts configuration in the old, master-agnostic format")
		return

	_all_shortcuts = json.data
	print("Shortcuts loaded from: %s" % [SHORTCUTS_SAVE_PATH])


func _show_active_layer() -> void:
	# Through set_shortcut_data() rather than set_shortcut(): the latter emits shortcut_changed, which would
	# write every slot shown straight back into the layout.
	for container in _shortcut_containers:
		_show_slot(container)
	_update_pager()


func _show_slot(container: ShortcutContainer) -> void:
	var layer := _active_layer()
	var row := container.shortcut_row
	var number := container.shortcut_number
	var slot := _layout.resolve(_entity_key, layer, row, number)
	container.set_shortcut_data(slot, _layout.shows_shared(_entity_key, layer, row, number))
	container.set_usable_skill_level(_usable_skill_level(slot), _learned_skill_level(slot))


func clear_all_shortcuts() -> void:
	for container in _shortcut_containers:
		container.clear_shortcut()
	save_shortcuts()
