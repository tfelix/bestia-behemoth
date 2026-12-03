class_name DevicePanel
extends PanelContainer

## One window for every device the played master loads and comes back to later, such as a Mana Harvester: what
## goes in, what it works on, what waits to be taken out. Drawn from [DeviceStateSMSG] alone, so a new device needs
## no new window. Opened by the server when the owner clicks the device, and kept current by it while open. Built
## in code, like [PostOfficePanel].

## The server opened a device: the window should show, titled [param title].
signal device_opened(title: String)

## Set by the UI, which owns the inventory window. Untyped like [member InventoryItem.inventory], for the same load
## cycle.
var inventory = null

## A pile with this name key is a Bestia egg, whose load button names what the egg holds.
const _BESTIA_EGG_KEY := "BESTIA_EGG"

var _state: DeviceStateSMSG = null
## Ticks when [member _state] arrived, so job progress runs on between two messages.
var _received_msec: int = 0

var _pause: Label
var _inputs: VBoxContainer
var _jobs: VBoxContainer
var _job_bars: Array[ProgressBar] = []
var _job_times: Array[Label] = []
var _output_title: Label
var _output: VBoxContainer
var _take_all: Button


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 0))
	custom_minimum_size = Vector2(380, 320)
	_build()

	ConnectionManager.device_state_received.connect(_on_device_state)
	ConnectionManager.bestia_egg_received.connect(_on_egg_read)
	set_process(false)


func _process(_delta: float) -> void:
	if _state == null:
		return

	var elapsed := Time.get_ticks_msec() - _received_msec
	for i in mini(_state.Jobs.size(), _job_bars.size()):
		var job: DeviceJobInfo = _state.Jobs[i]
		var done := mini(int(job.DoneMillis) + elapsed, int(job.TotalMillis))
		UiStyle.set_bar(_job_bars[i], done, maxi(int(job.TotalMillis), 1))
		_job_times[i].text = BreedingText.duration(maxi(int(job.TotalMillis) - done, 0))


## The title for a device kind: its own text if the localisation has one, else the kind's name.
static func title_of(kind: String) -> String:
	var key := "DEVICE_TITLE_" + kind
	var text := TranslationServer.translate(key)

	return kind.capitalize() if text == key else text


func _on_device_state(msg: DeviceStateSMSG) -> void:
	var same_device := _state != null and _state.StructureId == msg.StructureId
	# An update for another device than the open one must not take the window over.
	if not msg.Opened and not same_device:
		return

	_state = msg
	_received_msec = Time.get_ticks_msec()
	_show()

	if msg.Opened:
		device_opened.emit(title_of(msg.Kind))


func _show() -> void:
	var pause_key := "DEVICE_PAUSE_" + _state.PauseName.to_upper()
	_pause.visible = _state.PauseName != "none"
	_pause.text = tr(pause_key)

	_show_inputs()
	_show_jobs()
	_show_output()
	set_process(not _state.Jobs.is_empty())


func _show_inputs() -> void:
	_clear(_inputs)
	for i in _state.Inputs.size():
		var input: DeviceInputInfo = _state.Inputs[i]
		var row := UiStyle.hbox(8)
		var held_text := tr("DEVICE_INPUT_EMPTY") if input.ItemId == 0 \
			else "%s  %d / %d" % [_item_name(input.ItemId), input.Amount, input.Capacity]
		row.add_child(UiStyle.label(held_text, 12))
		row.add_child(UiStyle.spacer())
		if input.Takeable and input.ItemId != 0:
			var back := Button.new()
			back.text = tr("DEVICE_TAKE_BACK")
			back.pressed.connect(_on_take_input.bind(i))
			row.add_child(back)
		_inputs.add_child(row)
		# An egg says what it holds, as the Incubator's window always did.
		if input.Egg != null:
			var detail := UiStyle.label(BreedingText.egg_detail(input.Egg), 11, UiStyle.MUTED)
			detail.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
			_inputs.add_child(detail)
		_list_loadable(i, input)


## A button for every pile in the master's bag that goes into [param input], loading as much as fits.
func _list_loadable(index: int, input: DeviceInputInfo) -> void:
	var room := int(input.Capacity) - int(input.Amount)
	if room <= 0 or inventory == null:
		return

	var accepts: Array = []
	for item_id in input.Accepts:
		# A pile takes only more of what it already holds.
		if input.ItemId == 0 or int(item_id) == int(input.ItemId):
			accepts.append(int(item_id))

	var held: Array = inventory.held_of(_master_entity_id(), accepts)
	if held.is_empty():
		_inputs.add_child(UiStyle.label(tr("DEVICE_NOTHING_TO_LOAD"), 11, UiStyle.MUTED))
		return

	for pile in held:
		var amount := 1 if pile.unique_id != 0 else mini(int(pile.amount), room)
		var button := Button.new()
		button.text = tr("DEVICE_LOAD") % [amount, tr(pile.item.name_key)]
		button.pressed.connect(_on_load.bind(index, pile.item.item_id, amount, pile.unique_id))
		_inputs.add_child(button)
		# A Bestia egg is named by what it holds once the server has read it.
		if pile.unique_id != 0 and pile.item.name_key == _BESTIA_EGG_KEY and ConnectionManager.is_ready_to_send():
			button.set_meta("unique_id", pile.unique_id)
			ConnectionManager.inspect_egg(pile.unique_id)


## Names the load button of the egg the server has just read.
func _on_egg_read(message: BestiaEggSMSG) -> void:
	if message.Egg == null:
		return
	for child in _inputs.get_children():
		if child is Button and child.has_meta("unique_id") and child.get_meta("unique_id") == message.Egg.UniqueId:
			child.text = "%s: %s" % [child.text, BreedingText.egg_title(message.Egg)]
			child.tooltip_text = BreedingText.egg_detail(message.Egg)


func _show_jobs() -> void:
	_clear(_jobs)
	_job_bars.clear()
	_job_times.clear()
	for job in _state.Jobs:
		var row := UiStyle.hbox(8)
		var what := tr("DEVICE_WORKING") if job.ItemId == 0 else _item_name(job.ItemId)
		row.add_child(UiStyle.label(what, 12))
		row.add_child(UiStyle.spacer())
		var time := UiStyle.label("", 12, UiStyle.ACCENT)
		row.add_child(time)
		_jobs.add_child(row)
		var bar := UiStyle.bar(UiStyle.EXP_FILL, 8)
		UiStyle.set_bar(bar, int(job.DoneMillis), maxi(int(job.TotalMillis), 1))
		_jobs.add_child(bar)
		_job_bars.append(bar)
		_job_times.append(time)


func _show_output() -> void:
	_clear(_output)
	var has_output := _state.OutputCapacity > 0
	_output_title.visible = has_output
	_take_all.visible = has_output and not _state.Output.is_empty()
	if not has_output:
		return

	var waiting := 0
	for stack in _state.Output:
		waiting += int(stack.Amount)
	_output_title.text = tr("DEVICE_OUTPUT") % [waiting, _state.OutputCapacity]

	for i in _state.Output.size():
		var stack: DeviceStackInfo = _state.Output[i]
		var row := UiStyle.hbox(8)
		row.add_child(_icon(stack.ItemId))
		row.add_child(UiStyle.label("%d × %s" % [stack.Amount, _item_name(stack.ItemId)], 12))
		row.add_child(UiStyle.spacer())
		var take := Button.new()
		take.text = tr("DEVICE_TAKE")
		take.pressed.connect(_on_take_output.bind(i))
		row.add_child(take)
		_output.add_child(row)


func _on_load(input: int, item_id: int, amount: int, unique_id: int) -> void:
	if _state != null and ConnectionManager.is_ready_to_send():
		ConnectionManager.device_load(_state.StructureId, input, item_id, amount, unique_id)


func _on_take_input(input: int) -> void:
	if _state != null and ConnectionManager.is_ready_to_send():
		ConnectionManager.device_take_input(_state.StructureId, input)


func _on_take_output(stack: int) -> void:
	if _state != null and ConnectionManager.is_ready_to_send():
		ConnectionManager.device_take_output(_state.StructureId, stack)


func _on_take_all() -> void:
	if _state != null and ConnectionManager.is_ready_to_send():
		ConnectionManager.device_take_output(_state.StructureId)


## The played master, whose bag loads the device; 0 before the world is up.
func _master_entity_id() -> int:
	var entities = EntityManager.get_instance()
	return entities.get_owned_master_entity_id() if entities != null else 0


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

	_pause = UiStyle.label("", 12, UiStyle.DANGER)
	_pause.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	body.add_child(_pause)

	body.add_child(UiStyle.label(tr("DEVICE_INPUTS"), 13, UiStyle.ACCENT))
	_inputs = UiStyle.vbox(4)
	body.add_child(_inputs)

	_jobs = UiStyle.vbox(4)
	body.add_child(_jobs)

	_output_title = UiStyle.label("", 13, UiStyle.ACCENT)
	body.add_child(_output_title)
	_output = UiStyle.vbox(4)
	body.add_child(_output)
	body.add_child(UiStyle.spacer())

	_take_all = Button.new()
	_take_all.text = tr("DEVICE_TAKE_ALL")
	_take_all.pressed.connect(_on_take_all)
	body.add_child(_take_all)
