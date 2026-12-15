class_name TownWorksPanel
extends PanelContainer

## A generated town's sign: the town's works, how far each is funded, its plaque, and a donation. Opened by the
## server when the player clicks a sign in reach, closed by walking away, like the city sign. Built in code.

signal works_opened()
signal works_closed()

const _WALK_AWAY_METRES := 8.0

## Set by the UI, which owns the inventory window: a donation never asks for more than the bag holds.
var inventory: Inventory

## The sign the window is open at. Zero while closed. Every request names it.
var _sign_id: int = 0
var _opened_at := Vector3.ZERO
var _window: TownWorksSMSG
var _selected_work := ""

var _title: Label
var _list: VBoxContainer
var _empty: Label
var _detail: VBoxContainer
var _work_title: Label
var _description: Label
var _progress: Label
var _bar: ProgressBar
var _yours: Label
var _plaque_title: Label
var _plaque: GridContainer
var _donate_row: HBoxContainer
var _amount: SpinBox
var _held: Label
var _donate: Button


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 0))
	custom_minimum_size = Vector2(560, 320)
	_build()

	ConnectionManager.town_works_opened.connect(_on_opened)
	visibility_changed.connect(func() -> void: if not visible: close_works())
	set_process(false)


func close_works() -> void:
	if _sign_id == 0:
		return
	_sign_id = 0
	set_process(false)
	works_closed.emit()


func _process(_delta: float) -> void:
	var player := _player()
	if player == null or player.global_position.distance_to(_opened_at) > _WALK_AWAY_METRES:
		close_works()


func _on_opened(msg: TownWorksSMSG) -> void:
	var was_open := _sign_id != 0
	_sign_id = msg.SignEntityId
	_window = msg
	if not was_open:
		var player := _player()
		_opened_at = player.global_position if player != null else Vector3.ZERO
		set_process(player != null)

	_title.text = tr("TOWN_WORKS_TITLE") % msg.TownName
	_refresh_list()

	if not was_open:
		works_opened.emit()


func _refresh_list() -> void:
	for child in _list.get_children():
		child.queue_free()

	for work in _window.Works:
		_list.add_child(_row(work))

	_empty.visible = _window.Works.is_empty()
	_detail.visible = not _window.Works.is_empty()
	var selected = _window.Works.filter(func(work) -> bool: return work.Work == _selected_work)
	if not selected.is_empty():
		_show(selected[0])
	elif not _window.Works.is_empty():
		_show(_window.Works[0])


func _row(work: TownWorkEntry) -> Button:
	var row := Button.new()
	row.flat = true
	row.alignment = HORIZONTAL_ALIGNMENT_LEFT
	row.focus_mode = Control.FOCUS_NONE
	var state := tr("TOWN_WORKS_BUILT") if work.Built else "%d%%" % _percent(work)
	row.text = "%s  %s" % [tr("TOWN_WORK_" + work.Work), state]
	if work.Built:
		row.add_theme_color_override("font_color", UiStyle.ONLINE)
	row.pressed.connect(func() -> void: _show(work))
	return row


func _show(work: TownWorkEntry) -> void:
	_selected_work = work.Work
	_work_title.text = tr("TOWN_WORK_" + work.Work)
	_description.text = tr("TOWN_WORK_%s_DESC" % work.Work) % Array(work.Terms)
	_progress.text = tr("TOWN_WORKS_PROGRESS") % [UiStyle.group_digits(work.Donated), UiStyle.group_digits(work.Goal)]
	UiStyle.set_bar(_bar, work.Donated, work.Goal)

	var honor := mini(work.Yours / maxi(_window.CoinsPerHonor, 1), _window.MaxHonorPerWork)
	_yours.text = tr("TOWN_WORKS_YOURS") % [UiStyle.group_digits(work.Yours), honor, _window.MaxHonorPerWork]
	_yours.visible = work.Yours > 0

	_plaque_title.text = tr("TOWN_WORKS_PLAQUE") if work.Built else tr("TOWN_WORKS_LEADING")
	_show_plaque(work)

	_donate_row.visible = not work.Built
	if not work.Built:
		_fit_amount(work)


func _show_plaque(work: TownWorkEntry) -> void:
	for child in _plaque.get_children():
		child.queue_free()
	_plaque_title.visible = not work.DonorNames.is_empty()

	for i in work.DonorNames.size():
		var colour := UiStyle.ACCENT if i == 0 else UiStyle.TEXT
		_plaque.add_child(UiStyle.label("%d. %s" % [i + 1, work.DonorNames[i]], 12, colour))
		var coins := UiStyle.label(UiStyle.group_digits(work.DonorCoins[i]), 12)
		coins.horizontal_alignment = HORIZONTAL_ALIGNMENT_RIGHT
		_plaque.add_child(coins)


## The sign takes no less than its smallest donation and no more than the work still needs; the bag caps it too.
func _fit_amount(work: TownWorkEntry) -> void:
	var missing := work.Goal - work.Donated
	var held := inventory.gold() if inventory != null else 0
	var lowest := mini(_window.MinDonation, missing)
	var highest := mini(missing, held)

	_amount.min_value = lowest
	_amount.max_value = maxi(highest, lowest)
	_amount.value = clampi(int(_amount.value), lowest, maxi(highest, lowest))
	_held.text = tr("TOWN_WORKS_HELD") % UiStyle.group_digits(held)
	_donate.disabled = highest < lowest


func _percent(work: TownWorkEntry) -> int:
	return int(100.0 * work.Donated / maxf(work.Goal, 1.0))


func _on_donate_pressed() -> void:
	if _sign_id == 0 or _selected_work.is_empty():
		return

	var args = ConnectionManager.ScriptArgsCls.new()
	args.SetText(ScriptArgKeys.ACTION, "donate")
	args.SetText(ScriptArgKeys.WORK, _selected_work)
	args.SetInt(ScriptArgKeys.AMOUNT, int(_amount.value))
	ConnectionManager.interact_entity(_sign_id, args)


func _player() -> Entity:
	var manager := EntityManager.get_instance()
	return manager.get_controlled_entity() if manager != null else null


func _build() -> void:
	var body := UiStyle.vbox(8)
	add_child(UiStyle.margin(body, 10, 8, 10, 10))

	_title = UiStyle.label("", 16, UiStyle.ACCENT)
	body.add_child(_title)

	var columns := UiStyle.hbox(10)
	columns.size_flags_vertical = Control.SIZE_EXPAND_FILL
	body.add_child(columns)

	var left := UiStyle.vbox(3)
	left.custom_minimum_size = Vector2(220, 0)
	columns.add_child(left)
	_list = UiStyle.vbox(3)
	left.add_child(_list)
	_empty = UiStyle.label(tr("TOWN_WORKS_NONE"), 12, UiStyle.MUTED)
	_empty.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	left.add_child(_empty)

	columns.add_child(VSeparator.new())
	_detail = _build_detail()
	columns.add_child(_detail)


func _build_detail() -> VBoxContainer:
	var detail := UiStyle.vbox(6)
	detail.size_flags_horizontal = Control.SIZE_EXPAND_FILL

	_work_title = UiStyle.label("", 15)
	detail.add_child(_work_title)
	_description = UiStyle.label("", 11, UiStyle.MUTED)
	_description.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	detail.add_child(_description)
	_progress = UiStyle.label("", 12)
	detail.add_child(_progress)
	_bar = UiStyle.bar(UiStyle.EXP_FILL, 8)
	detail.add_child(_bar)
	_yours = UiStyle.label("", 12, UiStyle.MUTED)
	detail.add_child(_yours)

	_plaque_title = UiStyle.label("", 11, UiStyle.MUTED)
	detail.add_child(_plaque_title)
	_plaque = GridContainer.new()
	_plaque.columns = 2
	_plaque.add_theme_constant_override("h_separation", 16)
	detail.add_child(_plaque)

	var push_down := Control.new()
	push_down.size_flags_vertical = Control.SIZE_EXPAND_FILL
	detail.add_child(push_down)

	_donate_row = UiStyle.hbox(6)
	detail.add_child(_donate_row)
	_amount = SpinBox.new()
	_amount.rounded = true
	_amount.custom_minimum_size = Vector2(120, 0)
	_donate_row.add_child(_amount)
	_held = UiStyle.label("", 12, UiStyle.MUTED)
	_held.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_donate_row.add_child(_held)
	_donate = Button.new()
	_donate.text = tr("TOWN_WORKS_DONATE")
	_donate.pressed.connect(_on_donate_pressed)
	_donate_row.add_child(_donate)

	detail.visible = false
	return detail
