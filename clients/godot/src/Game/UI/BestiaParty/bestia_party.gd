extends VBoxContainer
class_name BestiaParty

## The master and every bestia slot it has, one row each; clicking an owned row asks the server to hand control
## over. The bar on a row's left is the colour of that entity's dot on the map.
##
## Rows follow EntityManager rather than the wire: it already folds SelfSMSG and OwnedBestiasSMSG into one
## list and knows which entity is being driven.
##
## An owned entity standing close enough to the driven one to swap goods with gets an exchange icon beside its
## row, which opens the inventory on both bags. The inventory decides who that is; see [method show_exchange_partners].

## The exchange icon beside [param entity_id]'s row was clicked.
signal exchange_requested(entity_id: int)
## The orders icon beside a bestia's row was clicked.
signal orders_requested(bestia: BestiaInfo)

## How often the health bars are re-read off the entity cache. Polled for the reason MasterProfile polls its
## position: the rows exist for entities whose component pushes may have arrived before them.
const _REFRESH_SECONDS := 0.25

const _ACTIVE_COLOR := Color(1.0, 0.85, 0.4)
const _IDLE_COLOR := Color(1.0, 1.0, 1.0)

const _ROW_WIDTH := 180.0
const _SLOT_BAR_WIDTH := 4.0
const _HP_BAR_HEIGHT := 4.0
## Small enough that the master and four bestia rows end above the chat.
const _FONT_SIZE := 13
const _STATUS_FONT_SIZE := 11
## Doing one of these, a bestia is back at work, and a problem it had is over.
const _WORKING_KINDS: Array[String] = ["GATHERING", "CRAFTING", "MINING", "HAULING", "GUARDING"]

const _EXCHANGE_ICON := preload("res://Theme/Icons/arrows-exchange.svg")
const _ORDERS_ICON := preload("res://Theme/Icons/flag.svg")
const _EXCHANGE_ICON_WIDTH := 14
## As the server's BestiaRenaming.MAX_NAME_LENGTH.
const _MAX_BESTIA_NAME_LENGTH := 24

## entity id -> {"button": Button, "hp": ProgressBar, "exchange": Button}
var _rows: Dictionary = {}
## Kept across a rebuild, which a newly caught bestia causes while the others stand where they stood.
var _exchange_partners: Array[int] = []
var _since_refresh := 0.0
## Party rows by player bestia id, which the news names a bestia by.
var _entity_of_player_bestia: Dictionary = {}


func _ready() -> void:
	add_to_group("world_blocking_ui")

	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return

	entity_manager.owned_bestias_changed.connect(_on_owned_bestias_changed)
	entity_manager.controlled_entity_changed.connect(_on_controlled_entity_changed)
	ConnectionManager.on(BestiaActivitySMSG).connect(_on_bestia_activity)
	ConnectionManager.on(BestiaNewsSMSG).connect(_on_bestia_news)
	_rebuild()


func _process(delta: float) -> void:
	_since_refresh += delta
	if _since_refresh < _REFRESH_SECONDS:
		return
	_since_refresh = 0.0

	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return

	for entity_id in _rows:
		var health: ConditionPool = entity_manager.get_health_of(entity_id)
		var bar: ProgressBar = _rows[entity_id]["hp"]
		if health == null or health.maximum <= 0:
			bar.value = bar.max_value
			continue
		bar.max_value = health.maximum
		bar.value = health.current


func _on_owned_bestias_changed(_bestias: Array[BestiaInfo]) -> void:
	_rebuild()


func _on_controlled_entity_changed(_previous_id: int, _entity_id: int) -> void:
	_highlight()


## What the bestia is doing, under its HP bar, so the master sees it without opening anything.
func _add_status_line(bestia: BestiaInfo, row: HBoxContainer) -> void:
	var status := Label.new()
	status.add_theme_font_size_override("font_size", _STATUS_FONT_SIZE)
	status.clip_text = true
	status.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	status.mouse_filter = Control.MOUSE_FILTER_IGNORE
	row.get_child(1).add_child(status)

	_rows[bestia.EntityId]["status"] = status
	_rows[bestia.EntityId]["alert"] = false
	_entity_of_player_bestia[bestia.PlayerBestiaId] = bestia.EntityId
	_show_activity(bestia.EntityId, bestia.Activity)


func _on_bestia_activity(message: BestiaActivitySMSG) -> void:
	_show_activity(message.EntityId, message.Activity)


## A problem marks the row with "!" until the bestia is back at work.
func _on_bestia_news(message: BestiaNewsSMSG) -> void:
	var entity_id: int = _entity_of_player_bestia.get(message.PlayerBestiaId, 0)
	if not _rows.has(entity_id) or not BestiaWords.is_problem(message.Kind):
		return
	_rows[entity_id]["alert"] = true
	_rows[entity_id]["status"].text = "! " + BestiaWords.news_line(message)
	_rows[entity_id]["status"].modulate = UiStyle.DANGER


func _show_activity(entity_id: int, activity: BestiaActivityInfo) -> void:
	if not _rows.has(entity_id) or not _rows[entity_id].has("status"):
		return
	var row: Dictionary = _rows[entity_id]
	var paused := activity != null and not activity.Pause.is_empty()
	if activity != null and activity.Kind in _WORKING_KINDS and not paused:
		row["alert"] = false
	if row["alert"] and not paused:
		return

	var line := BestiaWords.activity_line(activity)
	row["status"].text = ("! " + line) if paused else line
	row["status"].modulate = UiStyle.DANGER if paused else UiStyle.MUTED


## Empty slots show from the start, so a new player learns there is room for bestia before they catch one.
func _rebuild() -> void:
	# Removed before freed, so the old rows do not take up layout space for one more frame.
	for child in get_children():
		remove_child(child)
		child.queue_free()
	_rows.clear()
	_entity_of_player_bestia.clear()

	var entity_manager := EntityManager.get_instance()
	if entity_manager.get_owned_master_entity_id() == 0:
		# No SelfSMSG yet, so there is no master to list.
		return

	var bestias := entity_manager.get_owned_bestias()

	var master_name: String = tr("BESTIA_PARTY_MASTER")
	if ConnectionManager.session.selected_master_info != null:
		master_name = ConnectionManager.session.selected_master_info.Name
	_add_owned_row(entity_manager.get_owned_master_entity_id(), master_name, master_name, OwnedSlots.color_of(0))

	for i in bestias.size():
		var bestia := bestias[i]
		var label := "%s  %s" % [OwnedSlots.name_of(bestia), tr("PARTY_LEVEL") % bestia.Level]
		var row := _add_owned_row(bestia.EntityId, label, OwnedSlots.name_of(bestia), OwnedSlots.color_of(i + 1))
		var slot_button: Button = _rows[bestia.EntityId]["button"]
		_add_side_button(row, _make_orders_button(bestia, OwnedSlots.color_of(i + 1)), slot_button)
		_add_status_line(bestia, row)
		slot_button.tooltip_text = tr("BESTIA_PARTY_ROW_HINT")
		slot_button.gui_input.connect(_on_bestia_row_input.bind(bestia))
		# Dragged onto the trade window, it is offered there.
		slot_button.set_drag_forwarding(_bestia_drag_data.bind(bestia, slot_button), Callable(), Callable())

	for i in maxi(entity_manager.get_bestia_slot_count() - bestias.size(), 0):
		_add_empty_row()

	_highlight()
	show_exchange_partners(_exchange_partners)


## Shows the exchange icon on the rows of [param entity_ids] and hides it on every other.
func show_exchange_partners(entity_ids: Array[int]) -> void:
	_exchange_partners = entity_ids
	for entity_id in _rows:
		_rows[entity_id]["exchange"].visible = entity_id in entity_ids


func _add_owned_row(entity_id: int, label: String, entity_name: String, slot_color: Color) -> HBoxContainer:
	var button := _make_slot_button(label)
	button.pressed.connect(_on_row_pressed.bind(entity_id))

	var hp := ProgressBar.new()
	hp.show_percentage = false
	hp.custom_minimum_size = Vector2(0, _HP_BAR_HEIGHT)
	hp.modulate = Color(0.85, 0.25, 0.25)

	var row := _add_row(slot_color, button, hp)
	var exchange := _make_exchange_button(entity_name, slot_color)
	exchange.pressed.connect(func() -> void: exchange_requested.emit(entity_id))
	_add_side_button(row, exchange, button)

	_rows[entity_id] = {"button": button, "hp": hp, "exchange": exchange}
	return row


## Outside the row rather than on it, so the row's own click still means "take control".
func _make_exchange_button(entity_name: String, slot_color: Color) -> Button:
	var button := Button.new()
	button.icon = _EXCHANGE_ICON
	button.icon_alignment = HORIZONTAL_ALIGNMENT_CENTER
	button.add_theme_constant_override("icon_max_width", _EXCHANGE_ICON_WIDTH)
	OwnedSlots.tint_icon(button, slot_color)
	button.tooltip_text = tr("EXCHANGE_WITH") % entity_name
	button.visible = false
	return button


## Always shown, unlike the exchange icon: orders matter most while the bestia is out of sight.
func _make_orders_button(bestia: BestiaInfo, slot_color: Color) -> Button:
	var button := Button.new()
	button.icon = _ORDERS_ICON
	button.icon_alignment = HORIZONTAL_ALIGNMENT_CENTER
	button.add_theme_constant_override("icon_max_width", _EXCHANGE_ICON_WIDTH)
	OwnedSlots.tint_icon(button, slot_color)
	button.tooltip_text = tr("ORDERS_OPEN") % OwnedSlots.name_of(bestia)
	button.pressed.connect(func() -> void: orders_requested.emit(bestia))
	return button


## A square as tall as the row's name button, at its top, rather than stretched over the bars below it.
func _add_side_button(row: HBoxContainer, button: Button, slot_button: Button) -> void:
	var height := slot_button.get_combined_minimum_size().y
	button.custom_minimum_size = Vector2(height, height)
	button.size_flags_vertical = Control.SIZE_SHRINK_BEGIN
	row.add_child(button)


## Disabled rather than a plain label so it has the same height and frame as an owned row, only greyed out.
func _add_empty_row() -> void:
	var button := _make_slot_button(tr("BESTIA_PARTY_EMPTY_SLOT"))
	button.disabled = true
	button.tooltip_text = tr("BESTIA_PARTY_EMPTY_SLOT_HINT")

	var no_hp := Control.new()
	no_hp.custom_minimum_size = Vector2(0, _HP_BAR_HEIGHT)

	_add_row(OwnedSlots.EMPTY_COLOR, button, no_hp)


func _make_slot_button(label: String) -> Button:
	var button := Button.new()
	button.text = label
	button.alignment = HORIZONTAL_ALIGNMENT_LEFT
	button.add_theme_font_size_override("font_size", _FONT_SIZE)
	return button


func _add_row(slot_color: Color, button: Button, below_button: Control) -> HBoxContainer:
	var slot_bar := ColorRect.new()
	slot_bar.color = slot_color
	slot_bar.custom_minimum_size = Vector2(_SLOT_BAR_WIDTH, 0)
	slot_bar.mouse_filter = Control.MOUSE_FILTER_IGNORE

	var stack := VBoxContainer.new()
	stack.add_theme_constant_override("separation", 1)
	stack.custom_minimum_size = Vector2(_ROW_WIDTH - _SLOT_BAR_WIDTH, 0)
	stack.add_child(button)
	stack.add_child(below_button)

	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 0)
	row.add_child(slot_bar)
	row.add_child(stack)
	add_child(row)
	return row


func _highlight() -> void:
	var entity_manager := EntityManager.get_instance()
	var active_id: int = entity_manager.get_controlled_entity_id() if entity_manager else 0
	for entity_id in _rows:
		var button: Button = _rows[entity_id]["button"]
		button.add_theme_color_override("font_color", _ACTIVE_COLOR if entity_id == active_id else _IDLE_COLOR)


## What a bestia row carries when dragged: the trade window reads it.
func _bestia_drag_data(_at_position: Vector2, bestia: BestiaInfo, source: Button) -> Variant:
	var preview := Label.new()
	preview.text = OwnedSlots.name_of(bestia)
	source.set_drag_preview(preview)
	return {"source": "party_bestia", "entity_id": bestia.EntityId, "player_bestia_id": bestia.PlayerBestiaId}


## A right click names the bestia.
func _on_bestia_row_input(event: InputEvent, bestia: BestiaInfo) -> void:
	var click := event as InputEventMouseButton
	if click == null or not click.pressed or click.button_index != MOUSE_BUTTON_RIGHT:
		return
	accept_event()
	_open_rename(bestia)


## Built here rather than in the scene: it lives only until it is answered.
func _open_rename(bestia: BestiaInfo) -> void:
	var dialog := ConfirmationDialog.new()
	dialog.title = tr("BESTIA_RENAME_TITLE")
	var field := LineEdit.new()
	field.text = bestia.Name
	field.placeholder_text = OwnedSlots.name_of(bestia)
	field.max_length = _MAX_BESTIA_NAME_LENGTH
	field.select_all_on_focus = true
	dialog.add_child(field)
	dialog.register_text_enter(field)
	dialog.confirmed.connect(func() -> void: BestiaRequests.rename_bestia(bestia.EntityId, field.text))
	dialog.visibility_changed.connect(func() -> void:
		if not dialog.visible:
			dialog.queue_free())
	add_child(dialog)
	dialog.popup_centered(Vector2i(280, 0))
	field.grab_focus()


func _on_row_pressed(entity_id: int) -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null or entity_id == entity_manager.get_controlled_entity_id():
		return

	PlayerRequests.select_active_entity(entity_id)
