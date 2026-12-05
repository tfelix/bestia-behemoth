class_name MiningShaftPanel
extends PanelContainer

## The window of a mining shaft the played master owns: how much ore is left within its reach, and which bestia digs
## it. Drawn from [MiningShaftSMSG] alone. Opened by the server when the owner clicks the shaft, and counted down by
## it after every dig. Built in code, like [DevicePanel].

## The server opened a shaft: the window should show.
signal shaft_opened

var _state: MiningShaftSMSG = null

var _note: Label
var _ore: VBoxContainer
var _worker_picker: OptionButton


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 0))
	custom_minimum_size = Vector2(300, 220)
	_build()

	ConnectionManager.mining_shaft_received.connect(_on_mining_shaft)


func _on_mining_shaft(msg: MiningShaftSMSG) -> void:
	var same_shaft := _state != null and _state.StructureId == msg.StructureId
	# An update for another shaft than the open one must not take the window over.
	if not msg.Opened and not same_shaft:
		return

	_state = msg
	_show()

	if msg.Opened:
		shaft_opened.emit()


func _show() -> void:
	_clear(_ore)
	_note.visible = _state.CannotMine or _state.Ore.is_empty()
	_note.text = tr("MINING_SHAFT_CANNOT_MINE") if _state.CannotMine else tr("MINING_SHAFT_NOTHING_LEFT")

	for item_id in _state.Ore:
		var row := UiStyle.hbox(8)
		row.add_child(_icon(int(item_id)))
		row.add_child(UiStyle.label(_item_name(int(item_id)), 12))
		row.add_child(UiStyle.spacer())
		row.add_child(UiStyle.label(str(_state.Ore[item_id]), 12, UiStyle.ACCENT))
		_ore.add_child(row)

	_fill_worker_picker(int(_state.WorkerEntityId))


## Any free miner of the owner, or one of their bestias. The master never digs a shaft themself.
func _fill_worker_picker(worker_entity_id: int) -> void:
	_worker_picker.clear()
	_worker_picker.add_item(tr("MINING_SHAFT_ANY_FREE_MINER"))
	_worker_picker.set_item_metadata(0, 0)
	_worker_picker.select(0)

	var entities := EntityManager.get_instance()
	for bestia in entities.get_owned_bestias() if entities else []:
		_worker_picker.add_item(OwnedSlots.name_of(bestia))
		var index := _worker_picker.item_count - 1
		_worker_picker.set_item_metadata(index, int(bestia.EntityId))
		if int(bestia.EntityId) == worker_entity_id:
			_worker_picker.select(index)


func _on_worker_selected(index: int) -> void:
	if _state != null and ConnectionManager.is_ready_to_send():
		ConnectionManager.set_station_worker(_state.StructureId, int(_worker_picker.get_item_metadata(index)))


func _item_name(item_id: int) -> String:
	var item := ItemDB.get_instance().get_item(item_id)
	return tr(item.name_key) if item != null else str(item_id)


func _icon(item_id: int) -> Control:
	var item := ItemDB.get_instance().get_item(item_id)
	var icon := TextureRect.new()
	icon.custom_minimum_size = Vector2(24, 24)
	icon.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	icon.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	if item != null:
		icon.texture = item.get_icon()
	return icon


func _clear(box: Container) -> void:
	for child in box.get_children():
		box.remove_child(child)
		child.queue_free()


func _build() -> void:
	var body := UiStyle.vbox(8)
	add_child(UiStyle.margin(body, 12, 10, 12, 12))

	body.add_child(UiStyle.label(tr("MINING_SHAFT_ORE_LEFT"), 13, UiStyle.ACCENT))
	_note = UiStyle.label("", 12, UiStyle.MUTED)
	_note.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	body.add_child(_note)
	_ore = UiStyle.vbox(4)
	body.add_child(_ore)
	body.add_child(UiStyle.spacer())

	var worker_row := UiStyle.hbox(8)
	worker_row.add_child(UiStyle.label(tr("MINING_SHAFT_WORKER"), 12))
	_worker_picker = OptionButton.new()
	_worker_picker.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_worker_picker.item_selected.connect(_on_worker_selected)
	worker_row.add_child(_worker_picker)
	body.add_child(worker_row)
