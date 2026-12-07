class_name PostOfficePanel
extends PanelContainer

## The post office: parcels waiting or on the road, sending one, the route board for couriers, and the home
## office. Letters need no office and live in [LetterPanel].
##
## Opened by the server when the player talks to a postmaster at work, and closed by walking away, like the
## shop. Built in code, like [AuctionHousePanel].

signal post_office_opened()
signal post_office_closed()
signal notice(text: String)

## How far the player may wander from where the window opened before it closes. The shop's distance: the
## postmaster stands behind a counter, not in a hall.
const _WALK_AWAY_METRES := 10.0

## Hours between coaches, by office level. Must match the server's CoachTimetable and the design docs.
const _COACH_HOURS := {1: 6, 2: 3, 3: 2}

## Must match the server's Freight: 10 kg, in item weight units.
const _UNITS_PER_KG := 100.0

## Waits for typing to settle before weighing again, so a name is not quoted a letter at a time.
const _QUOTE_DELAY := 0.4

enum Tab { MAILBOX, SEND, ROUTES }

var _drop_amount_dialog := preload("res://Game/UI/Inventory/DropAmountDialog/DropAmountDialog.tscn")

## The postmaster the window is open at. Zero while closed. Every request names them.
var _postmaster_id: int = 0
var _opened_at := Vector3.ZERO

## The parcel being packed: player item id to [code]{item_id, amount}[/code].
var _packed: Dictionary = {}

var _office: Label
var _coach: Label
var _home: Label
var _make_home: Button
var _upgrade_box: VBoxContainer
var _upgrade_text: Label
var _upgrade: Button
var _tabs: TabContainer
var _parcels: VBoxContainer
var _no_parcels: Label
var _recipient: LineEdit
var _drop_zone: PanelContainer
var _lines: VBoxContainer
var _coach_only: CheckBox
var _gold: SpinBox
var _cod: SpinBox
var _quote: Label
var _send: Button
var _quote_timer: Timer
var _routes: VBoxContainer
var _no_routes: Label


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 0))
	custom_minimum_size = Vector2(560, 420)
	_build()

	ConnectionManager.post_office_opened.connect(_on_opened)
	ConnectionManager.parcels_received.connect(_on_parcels)
	ConnectionManager.parcel_quote_received.connect(_on_quote)
	ConnectionManager.parcel_sent.connect(_on_sent)
	ConnectionManager.route_board_received.connect(_on_route_board)
	ConnectionManager.operation_error.connect(func(_msg: OperationError) -> void: _update_send())
	visibility_changed.connect(_on_visibility_changed)
	set_process(false)


func is_open() -> bool:
	return _postmaster_id != 0


func close_office() -> void:
	if not is_open():
		return

	_postmaster_id = 0
	set_process(false)
	post_office_closed.emit()


func _process(_delta: float) -> void:
	var player := _player()
	if player == null or player.global_position.distance_to(_opened_at) > _WALK_AWAY_METRES:
		close_office()


func _on_opened(msg: PostOfficeOpenSMSG) -> void:
	var was_open := is_open()
	_postmaster_id = msg.PostmasterEntityId

	var player := _player()
	if not was_open:
		_opened_at = player.global_position if player != null else Vector3.ZERO
	set_process(player != null)

	_office.text = tr("POST_OFFICE_TITLE") % msg.OfficeName
	_coach.text = tr("POST_OFFICE_LEVEL") % [msg.Level, _COACH_HOURS.get(msg.Level, 3)]
	_show_upgrade(msg.Upgrade)
	_home.text = tr("POST_OFFICE_HOME") % msg.HomeOfficeName if not msg.HomeOfficeName.is_empty() else tr("POST_OFFICE_NO_HOME")
	_make_home.disabled = msg.IsHome
	_make_home.text = tr("POST_OFFICE_IS_HOME") if msg.IsHome else tr("POST_OFFICE_MAKE_HOME")

	if not was_open:
		_tabs.current_tab = Tab.MAILBOX
		post_office_opened.emit()


## The window's own close button only hides it.
func _on_visibility_changed() -> void:
	if not is_visible_in_tree():
		close_office()


func _show_upgrade(upgrade: OfficeUpgradeEntry) -> void:
	_upgrade_box.visible = upgrade != null
	if upgrade == null:
		return

	var parts: Array[String] = []
	for i in upgrade.ItemIds.size():
		var item := ItemDB.get_instance().get_item(upgrade.ItemIds[i])
		var name := tr(item.name_key) if item != null else "?"
		parts.append("%s %s/%s" % [name, UiStyle.group_digits(upgrade.Held[i]), UiStyle.group_digits(upgrade.Needed[i])])
	var minutes := "%d/%d min" % [int(upgrade.WorkDoneSeconds / 60.0), int(upgrade.WorkSeconds / 60.0)]
	_upgrade_text.text = tr("POST_OFFICE_UPGRADE") % [upgrade.ToLevel, ", ".join(parts), minutes]
	if not upgrade.TownIsReady:
		_upgrade_text.text += " " + tr("POST_OFFICE_UPGRADE_NEEDS") % tr("SETTLEMENT_TIER_" + upgrade.NeedsLevel)
	_upgrade.disabled = not upgrade.TownIsReady


func _on_make_home_pressed() -> void:
	if is_open():
		_make_home.disabled = true
		ConnectionManager.set_home_post_office(_postmaster_id)


func _player() -> Entity:
	var manager := EntityManager.get_instance()
	return manager.get_controlled_entity() if manager != null else null


# ----------------------------------------------------------------- mailbox

func _on_parcels(msg: ParcelsSMSG) -> void:
	for row in _parcels.get_children():
		row.queue_free()

	_no_parcels.visible = msg.Parcels.is_empty()
	for parcel in msg.Parcels:
		_parcels.add_child(_parcel_row(parcel))


func _parcel_row(parcel: ParcelEntry) -> Control:
	var row := UiStyle.hbox(8)

	for goods in parcel.Goods:
		var icon := _goods_icon(goods.ItemId, goods.Amount)
		if parcel.CollectableHere:
			row.add_child(_take_one_button(parcel.ParcelId, goods.SlotId, icon))
		else:
			row.add_child(icon)

	var where: String
	if not parcel.Arrived:
		where = tr("PARCEL_ON_THE_ROAD") % [parcel.DestinationName, AuctionFormat.time_left(parcel.LatestArrivalEpochSeconds)]
	elif parcel.CollectableHere:
		where = tr("PARCEL_HERE")
	else:
		where = tr("PARCEL_WAITS_AT") % parcel.DestinationName

	var text := UiStyle.vbox(0)
	var sender := tr("PARCEL_RETURNED") % parcel.SenderName if parcel.Returning else tr("PARCEL_FROM") % parcel.SenderName
	text.add_child(UiStyle.label(sender, 13))
	text.add_child(UiStyle.label(where, 11, UiStyle.MUTED))
	text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	row.add_child(text)

	if parcel.Refusable:
		var refuse := Button.new()
		refuse.text = tr("PARCEL_REFUSE")
		refuse.pressed.connect(func() -> void: ConnectionManager.refuse_parcel(_postmaster_id, parcel.ParcelId))
		row.add_child(refuse)

	if parcel.Arrived and not parcel.CollectableHere:
		var forward := Button.new()
		forward.text = tr("PARCEL_FORWARD")
		forward.tooltip_text = tr("PARCEL_FORWARD_TIP")
		forward.pressed.connect(func() -> void: ConnectionManager.forward_parcel(_postmaster_id, parcel.ParcelId, false))
		row.add_child(forward)

	if parcel.CollectableHere:
		var collect := Button.new()
		collect.text = tr("PARCEL_COLLECT_PAY") % UiStyle.group_digits(parcel.CodDue) if parcel.CodDue > 0 else tr("PARCEL_COLLECT")
		collect.pressed.connect(func() -> void: ConnectionManager.collect_parcel(_postmaster_id, parcel.ParcelId))
		row.add_child(collect)

	return row


## One line taken on its own, so a full bag can still take the light things.
func _take_one_button(parcel_id: int, slot_id: int, icon: Control) -> Control:
	var button := Button.new()
	button.flat = true
	button.custom_minimum_size = icon.custom_minimum_size
	button.tooltip_text = tr("PARCEL_TAKE_ONE") % icon.tooltip_text
	icon.mouse_filter = Control.MOUSE_FILTER_IGNORE
	icon.set_anchors_preset(Control.PRESET_FULL_RECT)
	button.add_child(icon)
	button.pressed.connect(func() -> void:
		var only: Array[int] = [slot_id]
		ConnectionManager.collect_parcel(_postmaster_id, parcel_id, only))
	return button


func _goods_icon(item_id: int, amount: int) -> Control:
	var item := ItemDB.get_instance().get_item(item_id)
	var icon := TextureRect.new()
	icon.custom_minimum_size = Vector2(28, 28)
	icon.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	icon.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	if item != null:
		icon.texture = item.get_icon()
		icon.tooltip_text = "%d × %s" % [amount, tr(item.name_key)]
	return icon


# ----------------------------------------------------------------- sending

## Drops count only over the packing area of the Send tab, as the trade window counts only its own column.
func _can_drop_data(_at_position: Vector2, data: Variant) -> bool:
	if not is_open() or _tabs.current_tab != Tab.SEND:
		return false
	if typeof(data) != TYPE_DICTIONARY or data.get("source") != "inventory_item":
		return false
	return _drop_zone.get_global_rect().has_point(get_global_mouse_position())


func _drop_data(_at_position: Vector2, data: Variant) -> void:
	var item_id: int = data.get("id")
	var player_item_id: int = data.get("player_item_id", 0)
	var held: int = data.get("amount", 0)
	if held <= 0:
		return

	if held == 1:
		_pack(player_item_id, item_id, 1)
		return

	var dialog = _drop_amount_dialog.instantiate() as DropAmountDialog
	add_child(dialog)
	dialog.amount_confirmed.connect(func(_id: int, amount: int) -> void: _pack(player_item_id, item_id, amount))
	dialog.confirmed.connect(dialog.queue_free)
	dialog.canceled.connect(dialog.queue_free)
	dialog.open_for(ItemDB.get_instance().get_item(item_id), held, tr("PARCEL_PACK_HOW_MANY"))


func _pack(player_item_id: int, item_id: int, amount: int) -> void:
	_packed[player_item_id] = {"item_id": item_id, "amount": amount}
	_show_packed()


func _unpack(player_item_id: int) -> void:
	_packed.erase(player_item_id)
	_show_packed()


func _show_packed() -> void:
	for line in _lines.get_children():
		line.queue_free()

	for player_item_id in _packed:
		var line := UiStyle.hbox(6)
		var packed: Dictionary = _packed[player_item_id]
		line.add_child(_goods_icon(packed["item_id"], packed["amount"]))
		var item := ItemDB.get_instance().get_item(packed["item_id"])
		var label := UiStyle.label("%d × %s" % [packed["amount"], tr(item.name_key) if item != null else "?"], 13)
		label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		line.add_child(label)
		var remove := UiStyle.glyph_button("×", tr("PARCEL_UNPACK"))
		remove.pressed.connect(_unpack.bind(player_item_id))
		line.add_child(remove)
		_lines.add_child(line)

	_quote.text = ""
	_update_send()
	_quote_timer.start()


func _ask_quote() -> void:
	if not is_open() or not _has_something_to_send() or _recipient.text.strip_edges().is_empty():
		return

	var ids: Array[int] = []
	var amounts: Array[int] = []
	for player_item_id in _packed:
		ids.append(player_item_id)
		amounts.append(_packed[player_item_id]["amount"])
	ConnectionManager.quote_parcel(_postmaster_id, _recipient.text.strip_edges(), ids, amounts, int(_gold.value))


func _on_quote(msg: ParcelQuoteSMSG) -> void:
	if msg.ForwardParcelId != 0:
		_confirm_forward(msg)
		return

	if _packed.is_empty():
		_quote.text = tr("PARCEL_NOTE_QUOTE") % [UiStyle.group_digits(msg.NoteFee), msg.DestinationName]
		return

	_quote.text = tr("PARCEL_QUOTE") % [
		msg.WeightUnits / _UNITS_PER_KG, UiStyle.group_digits(msg.Fee), msg.DestinationName,
		AuctionFormat.time_left(msg.LatestArrivalEpochSeconds),
	]
	if msg.NoteFee > 0:
		_quote.text += " " + tr("PARCEL_NOTE_FEE") % UiStyle.group_digits(msg.NoteFee)


func _confirm_forward(msg: ParcelQuoteSMSG) -> void:
	var parcel_id := msg.ForwardParcelId
	var dialog := ConfirmationDialog.new()
	dialog.dialog_text = tr("PARCEL_FORWARD_CONFIRM") % [
		UiStyle.group_digits(msg.Fee), AuctionFormat.time_left(msg.LatestArrivalEpochSeconds),
	]
	dialog.confirmed.connect(func() -> void: ConnectionManager.forward_parcel(_postmaster_id, parcel_id, true))
	dialog.visibility_changed.connect(func() -> void:
		if not dialog.visible:
			dialog.queue_free()
	)
	add_child(dialog)
	dialog.popup_centered()


## Disabled until the answer, so a double click cannot pay twice. Chat reports a refusal.
func _on_send_pressed() -> void:
	var ids: Array[int] = []
	var amounts: Array[int] = []
	for player_item_id in _packed:
		ids.append(player_item_id)
		amounts.append(_packed[player_item_id]["amount"])

	_send.disabled = true
	ConnectionManager.send_parcel(
		_postmaster_id, _recipient.text.strip_edges(), ids, amounts, _coach_only.button_pressed, int(_gold.value),
		int(_cod.value)
	)


func _on_sent(msg: ParcelSentSMSG) -> void:
	notice.emit(tr("PARCEL_SENT") % [msg.RecipientName, AuctionFormat.time_left(msg.LatestArrivalEpochSeconds)])
	_packed.clear()
	_recipient.text = ""
	_gold.value = 0
	_cod.value = 0
	_show_packed()


func _update_send() -> void:
	_send.disabled = not _has_something_to_send() or _recipient.text.strip_edges().is_empty()


func _has_something_to_send() -> bool:
	return not _packed.is_empty() or _gold.value > 0


# ----------------------------------------------------------------- route board

func _on_route_board(msg: RouteBoardSMSG) -> void:
	if msg.DeliveredParcels > 0:
		notice.emit(tr("ROUTE_DELIVERED") % [msg.DeliveredParcels, UiStyle.group_digits(msg.DeliveredPay)])

	for row in _routes.get_children():
		row.queue_free()

	_no_routes.visible = msg.Parcels.is_empty()
	var by_destination := {}
	for parcel in msg.Parcels:
		if not by_destination.has(parcel.DestinationName):
			by_destination[parcel.DestinationName] = []
		by_destination[parcel.DestinationName].append(parcel)
	for destination in by_destination:
		_routes.add_child(_route_group(destination, by_destination[destination]))


## One sack goes to one office, so the parcels are grouped by where they go.
func _route_group(destination: String, parcels: Array) -> Control:
	var group := UiStyle.vbox(4)

	var header := UiStyle.hbox(8)
	var title := UiStyle.label(tr("ROUTE_TO") % destination, 14, UiStyle.ACCENT)
	title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	header.add_child(title)
	var danger: int = parcels[0].DangerLevel
	var danger_label := UiStyle.label(tr("ROUTE_DANGER") % danger, 12)
	danger_label.add_theme_color_override("font_color", QuestStyle.level_colour(danger))
	danger_label.tooltip_text = tr("ROUTE_DANGER_TIP")
	header.add_child(danger_label)
	if parcels.size() > 1:
		var all_ids: Array[int] = []
		for parcel in parcels:
			all_ids.append(parcel.ParcelId)
		header.add_child(_take_button(tr("ROUTE_TAKE_ALL"), all_ids))
	group.add_child(header)

	for parcel in parcels:
		var row := UiStyle.hbox(8)
		var text := UiStyle.label(tr("ROUTE_PARCEL") % [
			parcel.Weight / _UNITS_PER_KG, UiStyle.group_digits(parcel.Pay),
			AuctionFormat.time_left(parcel.LatestArrivalEpochSeconds),
		], 12, UiStyle.MUTED)
		text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		row.add_child(text)
		var one: Array[int] = [parcel.ParcelId]
		row.add_child(_take_button(tr("ROUTE_TAKE"), one))
		group.add_child(row)

	return group


func _take_button(text: String, parcel_ids: Array[int]) -> Button:
	var take := Button.new()
	take.text = text
	take.pressed.connect(func() -> void:
		take.disabled = true
		ConnectionManager.take_parcels(_postmaster_id, parcel_ids))
	return take


# ----------------------------------------------------------------- layout

func _build() -> void:
	var body := UiStyle.vbox(8)
	add_child(UiStyle.margin(body, 12, 10, 12, 12))

	_office = UiStyle.label("", 16, UiStyle.ACCENT)
	body.add_child(_office)
	_coach = UiStyle.label("", 11, UiStyle.MUTED)
	body.add_child(_coach)

	var home_row := UiStyle.hbox(8)
	_home = UiStyle.label("", 13)
	home_row.add_child(_home)
	home_row.add_child(UiStyle.spacer())
	_make_home = Button.new()
	_make_home.pressed.connect(_on_make_home_pressed)
	home_row.add_child(_make_home)
	body.add_child(home_row)

	_upgrade_box = UiStyle.vbox(4)
	_upgrade_text = UiStyle.label("", 12, UiStyle.MUTED)
	_upgrade_text.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	_upgrade_box.add_child(_upgrade_text)
	_upgrade = Button.new()
	_upgrade.text = tr("POST_OFFICE_UPGRADE_WORK")
	_upgrade.tooltip_text = tr("POST_OFFICE_UPGRADE_WORK_TIP")
	_upgrade.pressed.connect(func() -> void:
		if is_open():
			ConnectionManager.upgrade_office(_postmaster_id))
	_upgrade_box.add_child(_upgrade)
	_upgrade_box.visible = false
	body.add_child(_upgrade_box)

	_tabs = TabContainer.new()
	_tabs.size_flags_vertical = Control.SIZE_EXPAND_FILL
	body.add_child(_tabs)
	_tabs.add_child(_build_mailbox())
	_tabs.add_child(_build_send())
	_tabs.add_child(_build_routes())
	_tabs.set_tab_title(Tab.MAILBOX, tr("POST_OFFICE_TAB_MAILBOX"))
	_tabs.set_tab_title(Tab.SEND, tr("POST_OFFICE_TAB_SEND"))
	_tabs.set_tab_title(Tab.ROUTES, tr("POST_OFFICE_TAB_ROUTES"))

	_quote_timer = Timer.new()
	_quote_timer.one_shot = true
	_quote_timer.wait_time = _QUOTE_DELAY
	_quote_timer.timeout.connect(_ask_quote)
	add_child(_quote_timer)


func _build_mailbox() -> Control:
	var scroll := ScrollContainer.new()
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED

	var stack := UiStyle.vbox(6)
	stack.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	var padded := UiStyle.margin(stack, 4, 6, 4, 4)
	padded.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.add_child(padded)

	_parcels = UiStyle.vbox(6)
	_parcels.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	stack.add_child(_parcels)
	_no_parcels = UiStyle.label(tr("POST_OFFICE_NO_PARCELS"), 13, UiStyle.MUTED)
	stack.add_child(_no_parcels)
	return scroll


func _build_routes() -> Control:
	var scroll := ScrollContainer.new()
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED

	var stack := UiStyle.vbox(10)
	stack.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	var padded := UiStyle.margin(stack, 4, 6, 4, 4)
	padded.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.add_child(padded)

	var hint := UiStyle.label(tr("ROUTE_BOARD_HINT"), 11, UiStyle.MUTED)
	hint.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	stack.add_child(hint)
	_routes = UiStyle.vbox(10)
	_routes.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	stack.add_child(_routes)
	_no_routes = UiStyle.label(tr("ROUTE_BOARD_EMPTY"), 13, UiStyle.MUTED)
	stack.add_child(_no_routes)
	return scroll


func _build_send() -> Control:
	var page := UiStyle.vbox(8)

	_recipient = LineEdit.new()
	_recipient.placeholder_text = tr("PARCEL_TO")
	_recipient.text_changed.connect(func(_text: String) -> void:
		_update_send()
		_quote_timer.start())
	page.add_child(_recipient)

	_drop_zone = PanelContainer.new()
	_drop_zone.size_flags_vertical = Control.SIZE_EXPAND_FILL
	_drop_zone.mouse_filter = Control.MOUSE_FILTER_PASS
	_drop_zone.add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.ROW_BG, 4, 8))
	var zone := UiStyle.vbox(4)
	zone.mouse_filter = Control.MOUSE_FILTER_IGNORE
	zone.add_child(UiStyle.label(tr("PARCEL_DROP_HERE"), 11, UiStyle.MUTED))
	_lines = UiStyle.vbox(4)
	zone.add_child(_lines)
	_drop_zone.add_child(zone)
	page.add_child(_drop_zone)

	var gold_line := UiStyle.hbox(8)
	gold_line.add_child(UiStyle.label(tr("PARCEL_GOLD"), 12))
	_gold = SpinBox.new()
	_gold.min_value = 0
	_gold.max_value = 1_000_000_000
	_gold.rounded = true
	_gold.tooltip_text = tr("PARCEL_GOLD_TIP")
	_gold.value_changed.connect(func(_value: float) -> void:
		_quote.text = ""
		_update_send()
		_quote_timer.start())
	gold_line.add_child(_gold)
	gold_line.add_child(UiStyle.label(tr("PARCEL_COD"), 12))
	_cod = SpinBox.new()
	_cod.min_value = 0
	_cod.max_value = 1_000_000_000
	_cod.rounded = true
	_cod.tooltip_text = tr("PARCEL_COD_TIP")
	gold_line.add_child(_cod)
	page.add_child(gold_line)

	_coach_only = CheckBox.new()
	_coach_only.text = tr("PARCEL_COACH_ONLY")
	_coach_only.tooltip_text = tr("PARCEL_COACH_ONLY_TIP")
	page.add_child(_coach_only)

	var actions := UiStyle.hbox(8)
	_quote = UiStyle.label("", 12, UiStyle.MUTED)
	_quote.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_quote.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	actions.add_child(_quote)
	_send = Button.new()
	_send.text = tr("PARCEL_SEND")
	_send.disabled = true
	_send.pressed.connect(_on_send_pressed)
	actions.add_child(_send)
	page.add_child(actions)
	return page
