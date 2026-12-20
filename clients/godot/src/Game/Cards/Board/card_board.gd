class_name CardBoard
extends Control

## A card match over the whole screen. The opponent sits at the top, the master at the bottom, the chain between
## them. The side panel holds both masters' health, mana and clocks, the phase tracker and the log.
##
## An overlay like the [MapOverlay], drawn under the chat so the masters can still talk. The bottom rows start right
## of the chat for that reason. The world goes on behind the board: being attacked ends the match.
##
## The board only offers moves the view's options allow; the server decides. A move that needs a target is aimed:
## press a card, drag the arrow onto a ringed target and let go - or click the card, then click the target.

## A move for the server: [param kind] is a [code]CardMatchActionCMSG.Kind[/code], [param fields] its other
## properties by name.
signal move_chosen(kind: String, fields: Dictionary)
## The master closed the result screen.
signal closed

const SIDE_WIDTH := 290
## The chat's corner, which the master's own bottom rows keep clear of.
const CHAT_CLEARANCE := 600
const HAND_WIDTH := 112
const BESTIA_WIDTH := 100
const SUPPORT_WIDTH := 76
const CHAIN_WIDTH := 84
const CARD_GAP := 8
const _GUARD_BEAM := Color(1.0, 0.55, 0.2)
const _PACK_BEAM := Color(0.45, 0.95, 0.5)

const _PHASES := ["dawn", "first_main", "attack", "guard", "second_main", "dusk"]
const _LOG_LINES := 60
## A press that moves less than this before the release is a click, which keeps the arrow out until the next click.
const _CLICK_SLOP := 12.0

var _view: CardMatchViewSMSG
## Time left per seat when the last view came, and when that was.
var _clock_ms := [0, 0]
var _clock_since := 0

## What this master has picked but not sent yet.
var _attack_plan: Array[int] = []
## Guard field id to the attacker it blocks.
var _guard_plan := {}
## Arrange: indexes into the view's arrange cards in their new order, and the ones sent to the bottom.
var _arrange_order: Array[int] = []
var _arrange_bottom: Array[int] = []

## The card that aims, the targets as {node, value}, what a pick does, and what a plain click on the source does.
var _aim_source: Control
var _aim_targets: Array = []
var _aim_pick := Callable()
var _aim_click := Callable()
var _aim_color := TargetArrow.SPELL
var _aim_pressed_at := Vector2.ZERO
var _aim_held := false

var _field_cards := {}
var _chain_cards := {}
var _hand_cards := {}

var _opponent_hand: HBoxContainer
var _opponent_support: HBoxContainer
var _opponent_bestias: HBoxContainer
var _chain: HBoxContainer
var _prompt: Label
var _refusal: Label
var _prompt_extra: HBoxContainer
var _own_bestias: HBoxContainer
var _own_support: HBoxContainer
var _own_hand: HBoxContainer
var _opponent_panel: MasterPanel
var _own_panel: MasterPanel
var _turn: Label
var _phase_rows := {}
var _log: RichTextLabel
var _main_button: Button
var _concede: ConfirmationDialog
var _ability_menu: PopupMenu
var _arrow: TargetArrow
var _result: PanelContainer


func _ready() -> void:
	set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	mouse_filter = Control.MOUSE_FILTER_STOP
	_build()


func _process(_delta: float) -> void:
	if _view == null or _view.ClockRunning < 0:
		return
	var running := _view.ClockRunning
	var left: int = maxi(0, _clock_ms[running] - (Time.get_ticks_msec() - _clock_since))
	_panel_of(running).set_clock(left, true)


## Draws the match as [param view] shows it. Picks not sent yet survive a view that still waits for the same thing,
## such as a refused move.
func show_view(view: CardMatchViewSMSG) -> void:
	var new_match := _view == null or _view.MatchId != view.MatchId
	var same_wait := not new_match and _view.AwaitingKind == view.AwaitingKind and _view.AwaitingSeat == view.AwaitingSeat
	_cancel_aim()
	_view = view
	if new_match:
		_log.clear()
	if not same_wait:
		_reset_plans()
	_result.visible = false
	_clock_ms = [view.ClockMs[0], view.ClockMs[1]]
	_clock_since = Time.get_ticks_msec()
	_redraw()
	_log_moves(view.Moves)


## The match the board shows; 0 before the first view.
func match_id() -> int:
	return _view.MatchId if _view != null else 0


## The result screen. The board stays behind it until the master closes it.
func show_end(end: CardMatchEndSMSG) -> void:
	_cancel_aim()
	_concede.hide()
	_main_button.disabled = true
	_prompt.text = ""
	_refusal.text = ""
	_clear(_prompt_extra)
	for child in _result.get_children():
		child.queue_free()
	var rows := UiStyle.vbox(10)
	rows.alignment = BoxContainer.ALIGNMENT_CENTER
	_result.add_child(rows)

	var result_color: Color = {"won": UiStyle.ONLINE, "lost": UiStyle.DANGER}.get(end.Result, UiStyle.ACCENT)
	rows.add_child(_centred(tr("CARD_RESULT_" + end.Result.to_upper()), 34, result_color))
	rows.add_child(_centred(tr("CARD_REASON_" + end.Reason.to_upper()), 15, UiStyle.MUTED))
	var change := "%+d" % (end.RatingAfter - end.RatingBefore)
	rows.add_child(_centred(tr("CARD_RESULT_RATING").format({"before": end.RatingBefore, "after": end.RatingAfter, "change": change}), 18, UiStyle.TEXT))
	rows.add_child(_centred(tr("CARD_RESULT_RECORD").format({"wins": end.Wins, "losses": end.Losses, "draws": end.Draws}), 14, UiStyle.MUTED))

	var close := _button("CARD_RESULT_CLOSE", func() -> void: closed.emit())
	close.custom_minimum_size = Vector2(160, 36)
	close.size_flags_horizontal = Control.SIZE_SHRINK_CENTER
	rows.add_child(close)
	_result.visible = true


func _unhandled_key_input(event: InputEvent) -> void:
	if not visible or not event.is_action_pressed("ui_cancel"):
		return
	get_viewport().set_input_as_handled()
	if _aim_source != null:
		_cancel_aim()
	elif _result.visible:
		closed.emit()
	else:
		_concede.popup_centered()


## Runs before the cards' own input, so a click on a target picks it instead of pressing that card.
func _input(event: InputEvent) -> void:
	if _aim_source == null:
		return
	var motion := event as InputEventMouseMotion
	if motion != null:
		_update_arrow(motion.global_position)
		return
	var click := event as InputEventMouseButton
	if click == null:
		return
	if click.button_index == MOUSE_BUTTON_RIGHT and click.pressed:
		get_viewport().set_input_as_handled()
		_cancel_aim()
	elif click.button_index == MOUSE_BUTTON_LEFT:
		_aim_mouse(click)


func _aim_mouse(click: InputEventMouseButton) -> void:
	var target = _target_at(click.global_position)
	if not click.pressed:
		if not _aim_held:
			return
		_aim_held = false
		if target != null:
			get_viewport().set_input_as_handled()
			_pick(target)
		elif click.global_position.distance_to(_aim_pressed_at) < _CLICK_SLOP:
			# A click on the source: its own click move goes now; without one the arrow waits for the next click.
			if _aim_click.is_valid():
				var on_click := _aim_click
				_cancel_aim()
				on_click.call()
		else:
			_cancel_aim()
		return
	get_viewport().set_input_as_handled()
	if target != null:
		_pick(target)
	else:
		_cancel_aim()


# --- Layout ---------------------------------------------------------------------------------------------------------


func _build() -> void:
	var dim := ColorRect.new()
	dim.color = Color(0.03, 0.03, 0.04, 0.92)
	dim.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	add_child(dim)

	var columns := UiStyle.hbox(12)
	var margin := UiStyle.margin(columns, 16, 12, 16, 12)
	add_child(margin)
	margin.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	columns.add_child(_table())
	columns.add_child(_side())

	_concede = ConfirmationDialog.new()
	_concede.dialog_text = tr("CARD_BOARD_CONCEDE_SURE")
	_concede.ok_button_text = tr("CARD_BOARD_CONCEDE")
	_concede.confirmed.connect(func() -> void: move_chosen.emit("concede", {}))
	add_child(_concede)

	_ability_menu = PopupMenu.new()
	add_child(_ability_menu)

	_arrow = TargetArrow.new()
	add_child(_arrow)

	_result = PanelContainer.new()
	_result.add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 10, 24, UiStyle.ACCENT, 2))
	_result.custom_minimum_size = Vector2(420, 260)
	_result.visible = false
	add_child(_result)
	_result.set_anchors_and_offsets_preset(Control.PRESET_CENTER)
	_result.grow_horizontal = Control.GROW_DIRECTION_BOTH
	_result.grow_vertical = Control.GROW_DIRECTION_BOTH


func _table() -> Control:
	var rows := UiStyle.vbox(8)
	rows.size_flags_horizontal = Control.SIZE_EXPAND_FILL

	_opponent_hand = _row(rows, 0)
	_opponent_support = _row(rows, 0)
	_opponent_bestias = _row(rows, 0)
	rows.add_child(_middle())
	_own_bestias = _row(rows, 0)
	_own_support = _row(rows, CHAT_CLEARANCE)
	_own_hand = _row(rows, CHAT_CLEARANCE)
	_own_hand.add_theme_constant_override("separation", -18)
	return rows


## One row of cards, centred in the room right of [param left_clearance].
func _row(parent: Control, left_clearance: int) -> HBoxContainer:
	var row := UiStyle.hbox(CARD_GAP)
	row.alignment = BoxContainer.ALIGNMENT_CENTER
	row.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	parent.add_child(UiStyle.margin(row, left_clearance, 0, 0, 0))
	return row


## The chain, and the prompt that says what the match waits for.
func _middle() -> Control:
	var strip := UiStyle.hbox(16)
	strip.custom_minimum_size.y = round(CHAIN_WIDTH * CardFace.ASPECT)
	strip.size_flags_vertical = Control.SIZE_EXPAND_FILL

	var prompt_box := UiStyle.vbox(6)
	prompt_box.custom_minimum_size.x = 320
	prompt_box.alignment = BoxContainer.ALIGNMENT_CENTER
	_prompt = UiStyle.label("", 16, UiStyle.ACCENT)
	_prompt.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	prompt_box.add_child(_prompt)
	_refusal = UiStyle.label("", 13, UiStyle.DANGER)
	_refusal.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	prompt_box.add_child(_refusal)
	_prompt_extra = UiStyle.hbox(6)
	prompt_box.add_child(_prompt_extra)
	strip.add_child(prompt_box)

	_chain = UiStyle.hbox(6)
	_chain.alignment = BoxContainer.ALIGNMENT_CENTER
	_chain.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	strip.add_child(_chain)
	return strip


func _side() -> Control:
	var side := UiStyle.vbox(10)
	side.custom_minimum_size.x = SIDE_WIDTH
	var panel := PanelContainer.new()
	panel.add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 8, 10))
	panel.add_child(side)

	_opponent_panel = MasterPanel.new()
	side.add_child(_opponent_panel)
	side.add_child(_tracker())

	_log = RichTextLabel.new()
	_log.bbcode_enabled = true
	_log.scroll_following = true
	_log.size_flags_vertical = Control.SIZE_EXPAND_FILL
	_log.add_theme_font_size_override("normal_font_size", 12)
	side.add_child(_log)

	_own_panel = MasterPanel.new()
	side.add_child(_own_panel)
	_main_button = Button.new()
	_main_button.custom_minimum_size.y = 36
	_main_button.pressed.connect(_on_main_button)
	side.add_child(_main_button)
	var concede := _button("CARD_BOARD_CONCEDE", func() -> void: _concede.popup_centered())
	concede.flat = true
	concede.add_theme_color_override("font_color", UiStyle.MUTED)
	side.add_child(concede)
	return panel


func _tracker() -> Control:
	var tracker := UiStyle.vbox(2)
	_turn = UiStyle.label("", 13, UiStyle.MUTED)
	tracker.add_child(_turn)
	for phase in _PHASES:
		var row := UiStyle.label(tr("CARD_PHASE_" + phase.to_upper()), 13, UiStyle.MUTED)
		row.add_theme_stylebox_override("normal", UiStyle.flat(Color.TRANSPARENT, 4, 4))
		tracker.add_child(row)
		_phase_rows[phase] = row
	return tracker


# --- Drawing the view -----------------------------------------------------------------------------------------------


func _redraw() -> void:
	var me := _view.Seat
	var opponent := 1 - me
	_opponent_panel.show_master(_view.Masters[opponent], _clock_ms[opponent], _view.ClockRunning == opponent)
	_own_panel.show_master(_view.Masters[me], _clock_ms[me], _view.ClockRunning == me)
	_fill_backs(_opponent_hand, _view.Masters[opponent].HandSize)
	_field_cards.clear()
	_fill_support(opponent)
	_fill_support(me)
	_fill_bestias()
	_fill_chain()
	_fill_hand()
	_show_phase()
	_show_prompt()
	_ring_playable()


func _fill_backs(row: HBoxContainer, count: int) -> void:
	_clear(row)
	for i in count:
		var back := Panel.new()
		back.custom_minimum_size = Vector2(34, 48)
		back.add_theme_stylebox_override("panel", UiStyle.flat(Color(0.20, 0.15, 0.30), 5, 0, Color(0.55, 0.45, 0.25), 2))
		row.add_child(back)


## Wellsprings, Relics and Sigils, behind the Bestias.
func _fill_support(seat: int) -> void:
	var row := _own_support if seat == _view.Seat else _opponent_support
	_clear(row)
	for field_card in _view.Field:
		if field_card.Seat == seat and not _is_bestia(field_card):
			row.add_child(_field_card(field_card, SUPPORT_WIDTH))


## Both Bestia rows. In a battle each attacker and its guards stand face to face, in the attack's order, ahead of the
## Bestias that sit it out. Both rows are padded to one width so their centred lanes line up.
func _fill_bestias() -> void:
	_clear(_own_bestias)
	_clear(_opponent_bestias)
	var guards_of := _guards_by_attacker()
	var in_battle := {}
	for attacker in _view.Attackers:
		var attacker_card := _field_by_id(attacker)
		if attacker_card == null:
			continue
		var guards: Array = guards_of.get(attacker, [])
		var lane_width := maxi(1, guards.size()) * (BESTIA_WIDTH + CARD_GAP) - CARD_GAP
		_lane(_bestia_row(attacker_card.Seat), lane_width).add_child(_field_card(attacker_card, BESTIA_WIDTH))
		var guard_lane := _lane(_bestia_row(1 - attacker_card.Seat), lane_width)
		for guard in guards:
			var guard_card := _field_by_id(guard)
			if guard_card != null:
				guard_lane.add_child(_field_card(guard_card, BESTIA_WIDTH))
				in_battle[guard] = true
		in_battle[attacker] = true

	var sitting_out := {_own_bestias: 0, _opponent_bestias: 0}
	for field_card in _view.Field:
		if _is_bestia(field_card) and not in_battle.has(field_card.Id):
			var row := _bestia_row(field_card.Seat)
			row.add_child(_field_card(field_card, BESTIA_WIDTH))
			sitting_out[row] += 1
	var spare: int = (sitting_out[_own_bestias] - sitting_out[_opponent_bestias]) * (BESTIA_WIDTH + CARD_GAP)
	if spare != 0:
		var padding := Control.new()
		padding.custom_minimum_size.x = absi(spare) - CARD_GAP
		padding.mouse_filter = Control.MOUSE_FILTER_IGNORE
		(_opponent_bestias if spare > 0 else _own_bestias).add_child(padding)


func _lane(row: HBoxContainer, width: int) -> HBoxContainer:
	var lane := UiStyle.hbox(CARD_GAP)
	lane.alignment = BoxContainer.ALIGNMENT_CENTER
	lane.custom_minimum_size.x = width
	row.add_child(lane)
	return lane


## The guards this master is placing, or the ones the view shows once they are sent.
func _guards_by_attacker() -> Dictionary:
	var guards_of := {}
	if _waits_for_me("guards"):
		for guard in _guard_plan:
			guards_of.get_or_add(_guard_plan[guard], []).append(guard)
	else:
		for pair in _view.Guards:
			guards_of.get_or_add(pair.Second, []).append(pair.First)
	return guards_of


func _field_card(field_card: CardFieldCard, width: int) -> BoardCard:
	var board_card := BoardCard.new(field_card.CardRulesId, width)
	board_card.id = field_card.Id
	board_card.pressed.connect(_on_field_pressed)
	_field_cards[field_card.Id] = board_card
	board_card.show_state(field_card.Exhausted, field_card.Drowsy, field_card.Venomed)
	if _is_bestia(field_card):
		var printed_health := int(CardCatalog.card(field_card.CardRulesId).get("health", 0))
		board_card.ready.connect(board_card.show_numbers.bind(field_card.Attack, field_card.Health, printed_health))
	return board_card


func _fill_chain() -> void:
	_clear(_chain)
	_chain_cards.clear()
	for spell in _view.Chain:
		var board_card := BoardCard.new(spell.CardRulesId, CHAIN_WIDTH)
		board_card.id = spell.Id
		_chain.add_child(board_card)
		_chain_cards[spell.Id] = board_card


func _fill_hand() -> void:
	_clear(_own_hand)
	_hand_cards.clear()
	for hand_card in _view.Hand:
		var board_card := BoardCard.new(hand_card.CardRulesId, HAND_WIDTH)
		board_card.id = hand_card.Position
		board_card.pressed.connect(_on_hand_pressed)
		_own_hand.add_child(board_card)
		_hand_cards[hand_card.Position] = board_card


func _show_phase() -> void:
	_turn.text = tr("CARD_BOARD_TURN").format({"turn": _view.Turn, "name": _view.Masters[_view.ActiveSeat].Name})
	for phase in _phase_rows:
		var row: Label = _phase_rows[phase]
		var current: bool = phase == _view.Phase
		row.add_theme_color_override("font_color", UiStyle.ACCENT if current else UiStyle.MUTED)
		row.add_theme_stylebox_override("normal", UiStyle.flat(UiStyle.ROW_HOVER_BG if current else Color.TRANSPARENT, 4, 4))


## The prompt line, its extra controls, and the label of the main button.
func _show_prompt() -> void:
	_clear(_prompt_extra)
	_refusal.text = tr("CARD_BOARD_REFUSED") if not _view.Refusal.is_empty() else ""
	_refusal.tooltip_text = _view.Refusal
	_main_button.text = tr("CARD_BOARD_PASS")
	_main_button.disabled = true
	var kind := _view.AwaitingKind
	if kind.is_empty() or kind == "unspecified":
		_prompt.text = ""
		return
	if _view.AwaitingSeat != _view.Seat:
		_prompt.text = tr("CARD_BOARD_OPPONENT_THINKS").format({"name": _view.Masters[_view.AwaitingSeat].Name})
		return

	_prompt.text = tr("CARD_AWAIT_" + kind.to_upper())
	_main_button.disabled = false
	match kind:
		"attackers":
			_main_button.text = tr("CARD_BOARD_ATTACK_WITH").format({"count": _attack_plan.size()}) if not _attack_plan.is_empty() else tr("CARD_BOARD_NO_ATTACK")
		"guards":
			_main_button.text = tr("CARD_BOARD_GUARD_WITH").format({"count": _guard_plan.size()}) if not _guard_plan.is_empty() else tr("CARD_BOARD_NO_GUARDS")
		"mulligan":
			_main_button.text = tr("CARD_BOARD_KEEP")
			_prompt_extra.add_child(_button("CARD_BOARD_MULLIGAN", func() -> void: move_chosen.emit("mulligan", {})))
		"upkeep":
			_show_upkeep()
		"arrange":
			_main_button.text = tr("CARD_BOARD_ARRANGE_DONE")
			_show_arrange()
		"discard", "mill":
			_main_button.disabled = true


func _show_upkeep() -> void:
	var upkeep: CardUpkeepOption = _view.Options.Upkeep
	_main_button.text = tr("CARD_BOARD_UPKEEP_PAY")
	if upkeep == null:
		_main_button.disabled = true
		return
	_prompt.text = tr("CARD_AWAIT_UPKEEP_OF").format({"card": CardCatalog.card(upkeep.CardRulesId).get("name", ""), "cost": upkeep.Cost})
	_main_button.disabled = not upkeep.CanPay
	_prompt_extra.add_child(_button("CARD_BOARD_UPKEEP_SKIP", func() -> void: move_chosen.emit("skip_upkeep", {})))


## The cards to order, top first, then the ones sent to the bottom.
func _show_arrange() -> void:
	if _arrange_order.is_empty() and _arrange_bottom.is_empty():
		for i in _view.Arrange.size():
			_arrange_order.append(i)
	for index in _arrange_order + _arrange_bottom:
		var board_card := BoardCard.new(_view.Arrange[index], 60)
		board_card.id = index
		board_card.pressed.connect(_on_arrange_pressed)
		board_card.show_sent_down(_arrange_bottom.has(index))
		_prompt_extra.add_child(board_card)


## Rings what this master can use now, so the moves can be found without reading every card.
func _ring_playable() -> void:
	for attacker in _view.Attackers:
		_ring_field(attacker, BoardCard.Ring.ATTACKING)
	if _view.AwaitingSeat != _view.Seat:
		return
	var options: CardMatchOptions = _view.Options
	match _view.AwaitingKind:
		"initiative":
			for wellspring in options.Wellsprings:
				_ring_hand(wellspring, BoardCard.Ring.PLAYABLE)
			for invoke in options.Invokes:
				_ring_hand(invoke.Position, BoardCard.Ring.PLAYABLE)
			for source in options.Channels:
				_ring_field(source, BoardCard.Ring.PLAYABLE)
			for activate in options.Activations:
				_ring_field(activate.Source, BoardCard.Ring.PLAYABLE)
		"attackers":
			for attacker in options.Attackers:
				_ring_field(attacker, BoardCard.Ring.ATTACKING if _attack_plan.has(attacker) else BoardCard.Ring.PLAYABLE)
		"guards":
			for pair in options.Guards:
				_ring_field(pair.First, BoardCard.Ring.SELECTED if _guard_plan.has(pair.First) else BoardCard.Ring.PLAYABLE)
		"discard":
			for hand_position in _hand_cards:
				_ring_hand(hand_position, BoardCard.Ring.PLAYABLE)


func _log_moves(moves: Array) -> void:
	for move in moves:
		var master_name: String = _view.Masters[move.Seat].Name
		var card: String = CardCatalog.card(move.CardRulesId).get("name", "") if move.CardRulesId != 0 else ""
		var line := tr("CARD_MOVE_" + move.Kind.to_upper()).format({"name": master_name, "card": card})
		var color := UiStyle.SELF_BORDER if move.Seat == _view.Seat else UiStyle.MUTED
		_log.append_text("[color=#%s]%s[/color]\n" % [color.to_html(false), line])
	while _log.get_paragraph_count() > _LOG_LINES:
		_log.remove_paragraph(0)


# --- Choosing moves -------------------------------------------------------------------------------------------------


func _on_main_button() -> void:
	match _view.AwaitingKind:
		"initiative":
			move_chosen.emit("pass", {})
		"attackers":
			move_chosen.emit("attack", {"Ids": _attack_plan.duplicate()})
		"guards":
			var guards: Array[CardPair] = []
			for guard in _guard_plan:
				var pair := CardPair.new()
				pair.First = guard
				pair.Second = _guard_plan[guard]
				guards.append(pair)
			move_chosen.emit("guard", {"Guards": guards})
		"mulligan":
			move_chosen.emit("keep", {})
		"upkeep":
			move_chosen.emit("pay_upkeep", {})
		"arrange":
			move_chosen.emit("arrange", {"Ids": _arrange_order.duplicate(), "Bottom": _arrange_bottom.duplicate()})


func _on_hand_pressed(card: BoardCard, button: MouseButton) -> void:
	if button != MOUSE_BUTTON_LEFT or _aim_source != null:
		return
	var hand_position := card.id
	if _waits_for_me("discard"):
		move_chosen.emit("discard", {"Position": hand_position})
		return
	if not _waits_for_me("initiative"):
		return
	if _view.Options.Wellsprings.has(hand_position):
		move_chosen.emit("play_wellspring", {"Position": hand_position})
		return
	for invoke in _view.Options.Invokes:
		if invoke.Position != hand_position:
			continue
		var targets := _aimable(invoke.Targets)
		if targets.is_empty():
			_invoke_untargeted(invoke)
		else:
			_begin_aim(card, targets, func(target: CardTargetRef) -> void:
				move_chosen.emit("invoke", {"Position": hand_position, "Target": target}))
		return


## A card with X in its cost asks how much X first.
func _invoke_untargeted(invoke: CardInvokeOption) -> void:
	if invoke.MaxX <= 0:
		move_chosen.emit("invoke", {"Position": invoke.Position})
		return
	_clear(_prompt_extra)
	_prompt.text = tr("CARD_BOARD_CHOOSE_X").format({"card": CardCatalog.card(invoke.CardRulesId).get("name", "")})
	var amount := SpinBox.new()
	amount.min_value = 0
	amount.max_value = invoke.MaxX
	amount.value = invoke.MaxX
	_prompt_extra.add_child(amount)
	_prompt_extra.add_child(_button("CARD_BOARD_INVOKE", func() -> void:
		move_chosen.emit("invoke", {"Position": invoke.Position, "X": int(amount.value)})))


func _on_field_pressed(card: BoardCard, button: MouseButton) -> void:
	if _aim_source != null:
		return
	var id := card.id
	if button == MOUSE_BUTTON_RIGHT:
		if _waits_for_me("guards") and _guard_plan.erase(id):
			_redraw()
		return
	if _waits_for_me("attackers") and _view.Options.Attackers.has(id):
		_press_attacker(card)
	elif _waits_for_me("guards"):
		_press_guard(card)
	elif _waits_for_me("initiative"):
		_press_field_initiative(card)


## A click marks or unmarks the attacker. Dragging it onto another of the master's Bestias forms a pack, where the
## rules allow one.
func _press_attacker(card: BoardCard) -> void:
	var toggle := func() -> void:
		if _attack_plan.has(card.id):
			_attack_plan.erase(card.id)
		else:
			_attack_plan.append(card.id)
		_redraw()
	var partners := []
	for pack in _view.Options.Packs:
		if pack.First == card.id and _field_cards.has(pack.Second):
			partners.append({"node": _field_cards[pack.Second], "value": pack.Second})
	if partners.is_empty():
		toggle.call()
		return
	_begin_aim(card, partners, func(behind: int) -> void:
		move_chosen.emit("form_pack", {"Source": card.id, "Behind": behind}), toggle, _PACK_BEAM)


## Hold a Bestia and let go over an attacker it may guard. A click, or a right click, on a placed guard takes it back.
func _press_guard(card: BoardCard) -> void:
	var attackers := []
	for pair in _view.Options.Guards:
		if pair.First == card.id and _field_cards.has(pair.Second):
			attackers.append({"node": _field_cards[pair.Second], "value": pair.Second})
	if attackers.is_empty():
		return
	var take_back := func() -> void:
		if _guard_plan.erase(card.id):
			_redraw()
	_begin_aim(card, attackers, func(attacker: int) -> void:
		_guard_plan[card.id] = attacker
		_redraw(), take_back, _GUARD_BEAM)


func _press_field_initiative(card: BoardCard) -> void:
	if _view.Options.Channels.has(card.id):
		move_chosen.emit("channel", {"Source": card.id})
		return
	var abilities: Array[CardActivateOption] = []
	for activate in _view.Options.Activations:
		if activate.Source == card.id:
			abilities.append(activate)
	if abilities.size() == 1:
		_activate(card, abilities[0])
	elif abilities.size() > 1:
		_ability_menu.clear()
		for i in abilities.size():
			_ability_menu.add_item(abilities[i].Text, i)
		for connection in _ability_menu.id_pressed.get_connections():
			_ability_menu.id_pressed.disconnect(connection["callable"])
		_ability_menu.id_pressed.connect(func(i: int) -> void: _activate(card, abilities[i]), CONNECT_ONE_SHOT)
		_ability_menu.popup(Rect2i(Vector2i(get_global_mouse_position()), Vector2i.ZERO))


func _activate(card: BoardCard, activate: CardActivateOption) -> void:
	var targets := _aimable(activate.Targets)
	if targets.is_empty():
		move_chosen.emit("activate", {"Source": activate.Source, "Ability": activate.Ability})
		return
	_begin_aim(card, targets, func(target: CardTargetRef) -> void:
		move_chosen.emit("activate", {"Source": activate.Source, "Ability": activate.Ability, "Target": target}))


## A click moves a card to the top; a right click sends it to the bottom, or back.
func _on_arrange_pressed(card: BoardCard, button: MouseButton) -> void:
	var index := card.id
	if button == MOUSE_BUTTON_RIGHT:
		if _arrange_bottom.has(index):
			_arrange_bottom.erase(index)
			_arrange_order.append(index)
		else:
			_arrange_order.erase(index)
			_arrange_bottom.append(index)
	elif _arrange_order.has(index):
		_arrange_order.erase(index)
		_arrange_order.push_front(index)
	_show_prompt()


# --- Aiming ---------------------------------------------------------------------------------------------------------


## Targets as {node, value} for the ones the board shows. A target of kind "none" is not aimed at.
func _aimable(targets: Array) -> Array:
	var aimable := []
	for target in targets:
		var node: Control = _node_of(target)
		if node != null:
			aimable.append({"node": node, "value": target})
	return aimable


func _node_of(target: CardTargetRef) -> Control:
	match target.Kind:
		"master":
			return _panel_of(target.Seat)
		"bestia", "fixture":
			return _field_cards.get(target.Id)
		"spell":
			return _chain_cards.get(target.Id)
	return null


func _begin_aim(source: Control, targets: Array, on_pick: Callable, on_click := Callable(), color := TargetArrow.SPELL) -> void:
	_aim_source = source
	_aim_color = color
	_aim_targets = targets
	_aim_pick = on_pick
	_aim_click = on_click
	_aim_pressed_at = get_global_mouse_position()
	_aim_held = true
	for target in targets:
		_mark_target(target["node"], true)
	_update_arrow(_aim_pressed_at)


func _cancel_aim() -> void:
	var was_aiming := _aim_source != null
	for target in _aim_targets:
		if is_instance_valid(target["node"]):
			_mark_target(target["node"], false)
	_aim_source = null
	_aim_targets = []
	_aim_pick = Callable()
	_aim_click = Callable()
	_aim_held = false
	_arrow.hide_arrow()
	if was_aiming and _view != null:
		_ring_playable()


func _pick(target: Dictionary) -> void:
	var on_pick := _aim_pick
	_cancel_aim()
	on_pick.call(target["value"])


func _update_arrow(mouse: Vector2) -> void:
	if not is_instance_valid(_aim_source):
		_cancel_aim()
		return
	var target = _target_at(mouse)
	var end: Vector2 = mouse if target == null else (target["node"] as Control).get_global_rect().get_center()
	_arrow.aim(_aim_source.get_global_rect().get_center(), end, target != null, _aim_color)


func _target_at(point: Vector2):
	for target in _aim_targets:
		var node: Control = target["node"]
		if is_instance_valid(node) and node.get_global_rect().has_point(point):
			return target
	return null


func _mark_target(node: Control, on: bool) -> void:
	if node is BoardCard:
		(node as BoardCard).set_ring(BoardCard.Ring.TARGET if on else BoardCard.Ring.NONE)
	elif node is MasterPanel:
		(node as MasterPanel).set_targeted(on)


# --- Helpers --------------------------------------------------------------------------------------------------------


func _reset_plans() -> void:
	_attack_plan.clear()
	_guard_plan.clear()
	_arrange_order.clear()
	_arrange_bottom.clear()


func _waits_for_me(kind: String) -> bool:
	return _view != null and _view.AwaitingSeat == _view.Seat and _view.AwaitingKind == kind


func _is_bestia(field_card: CardFieldCard) -> bool:
	return CardCatalog.card(field_card.CardRulesId).get("kind", "") == "bestia"


func _field_by_id(id: int) -> CardFieldCard:
	for field_card in _view.Field:
		if field_card.Id == id:
			return field_card
	return null


func _bestia_row(seat: int) -> HBoxContainer:
	return _own_bestias if seat == _view.Seat else _opponent_bestias


func _ring_hand(hand_position: int, ring: BoardCard.Ring) -> void:
	if _hand_cards.has(hand_position):
		_hand_cards[hand_position].set_ring(ring)


func _ring_field(id: int, ring: BoardCard.Ring) -> void:
	if _field_cards.has(id):
		_field_cards[id].set_ring(ring)


func _panel_of(seat: int) -> MasterPanel:
	return _own_panel if seat == _view.Seat else _opponent_panel


func _centred(text: String, font_size: int, color: Color) -> Label:
	var label := UiStyle.label(text, font_size, color)
	label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	return label


func _button(key: String, on_press: Callable) -> Button:
	var button := Button.new()
	button.text = tr(key)
	button.pressed.connect(on_press)
	return button


func _clear(container: Container) -> void:
	for child in container.get_children():
		container.remove_child(child)
		child.queue_free()
