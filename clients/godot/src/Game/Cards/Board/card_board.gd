class_name CardBoard
extends Control

## A card match over the whole screen: the [CardArena] with the cards on it, and the few controls round it. This is
## where the player's picks become moves; the arena only shows cards.
##
## An overlay like the [MapOverlay], drawn under the chat so the masters can still talk. The hand keeps clear of the
## chat's corner for that reason. The world goes on behind the board: being attacked ends the match.
##
## The board only offers moves the view's options allow; the server decides. A move that needs a target is aimed:
## press a card, drag the arrow onto a ringed target and let go - or click the card, then click the target.

## A move for the server: [param kind] is a [code]CardMatchActionCMSG.Kind[/code], [param fields] its other
## properties by name.
signal move_chosen(kind: String, fields: Dictionary)
## The master closed the result screen.
signal closed

## The chat's corner at the lower left and the prompt at the lower right, which the hand stays between.
const _CHAT_CLEARANCE := 600.0
const _PROMPT_CLEARANCE := 335.0
const _GUARD_BEAM := Color(1.0, 0.55, 0.2)
const _PACK_BEAM := Color(0.45, 0.95, 0.5)
const _OPPONENT_BEAM := Color(1.0, 0.45, 0.35)

const _PHASES := ["dawn", "first_main", "attack", "guard", "second_main", "dusk"]
const _LOG_LINES := 60
## A press that moves less than this before the release is a click, which keeps the arrow out until the next click.
const _CLICK_SLOP := 12.0
const _PREVIEW_AFTER_SEC := 0.25
const _PREVIEW_GAP := 14.0
const _LOW_CLOCK_SEC := 60
## The result waits until the loser has fallen.
const _RESULT_AFTER_SEC := 1.3

@export var picture: TextureRect
@export var viewport: SubViewport
@export var arena: CardArena
@export var director: ArenaDirector

@export_group("Controls")
@export var arrow: TargetArrow
@export var chain_arrow: TargetArrow
@export var preview: CardFace
@export var opponent_name: Label
@export var opponent_clock: Label
@export var own_name: Label
@export var own_clock: Label
@export var turn_label: Label
@export var phase_dots: HBoxContainer
@export var prompt: Label
@export var refusal: Label
@export var prompt_extra: HBoxContainer
@export var main_button: Button
@export var log_panel: Control
@export var log_text: RichTextLabel
@export var log_button: Button
@export var concede_button: Button
@export var turn_banner: Label
@export var pile_browser: CardPileBrowser

@export_group("Dialogs")
@export var concede: ConfirmationDialog
@export var ability_menu: PopupMenu
@export var result: CardMatchResult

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
var _aim_source: ArenaCard
var _aim_targets: Array = []
var _aim_pick := Callable()
var _aim_click := Callable()
var _aim_color := TargetArrow.SPELL
var _aim_pressed_at := Vector2.ZERO
var _aim_held := false

var _mouse := Vector2.ZERO
var _hovered_for := 0.0


func _ready() -> void:
	picture.texture = viewport.get_texture()
	for phase in _PHASES:
		var dot := UiStyle.dot(UiStyle.BORDER)
		dot.tooltip_text = tr("CARD_PHASE_" + phase.to_upper())
		phase_dots.add_child(dot)
	resized.connect(_fit_picture)
	visibility_changed.connect(_on_visibility_changed)
	mouse_exited.connect(_look_at.bind(null))
	director.settled.connect(_on_settled)
	main_button.pressed.connect(_on_main_button)
	concede_button.pressed.connect(func() -> void: concede.popup_centered())
	concede.confirmed.connect(func() -> void: move_chosen.emit("concede", {}))
	log_button.toggled.connect(func(shown: bool) -> void: log_panel.visible = shown)
	result.closed.connect(func() -> void: closed.emit())
	_on_visibility_changed()


func _exit_tree() -> void:
	get_viewport().disable_3d = false


func _process(delta: float) -> void:
	_show_clocks()
	_show_preview(delta)
	_show_chain_target()
	if _aim_source != null:
		_update_arrow(_mouse)


## The world behind the board is not seen, so it is not drawn either.
func _on_visibility_changed() -> void:
	var is_shown := is_visible_in_tree()
	get_viewport().disable_3d = is_shown
	viewport.render_target_update_mode = SubViewport.UPDATE_ALWAYS if is_shown else SubViewport.UPDATE_DISABLED
	arena.process_mode = Node.PROCESS_MODE_INHERIT if is_shown else Node.PROCESS_MODE_DISABLED
	_fit_picture()


## Drawn in screen pixels even when the interface is scaled up.
func _fit_picture() -> void:
	if not is_visible_in_tree():
		# A full-size view would keep well over 100 MB of video memory between matches.
		viewport.size = Vector2i.ONE * 2
		return
	viewport.size = Vector2i(size * _sharpness()).max(Vector2i.ONE)
	arena.set_hand_room(_CHAT_CLEARANCE / maxf(size.x, 1.0), 1.0 - _PROMPT_CLEARANCE / maxf(size.x, 1.0))


## Pixels of the arena's view per unit of the interface.
func _sharpness() -> float:
	return get_window().content_scale_factor


# --- The view -------------------------------------------------------------------------------------------------------


## Puts both masters on their plinths, as they stand in the world. Null stands for one who is not in sight.
func seat_masters(own: MasterVisual, opponent: MasterVisual) -> void:
	for half in [CardArena.Half.OWN, CardArena.Half.OPPONENT]:
		var visual := own if half == CardArena.Half.OWN else opponent
		if visual != null:
			arena.masters[half].show_look(visual.look(), visual.held_items())
		else:
			arena.masters[half].show_look(null, [])


## Plays the match on to [param view]. Picks not sent yet survive a view that still waits for the same thing, such as
## a refused move.
func show_view(view: CardMatchViewSMSG) -> void:
	var is_new_match := _view == null or _view.MatchId != view.MatchId
	var is_same_wait := not is_new_match and _view.AwaitingKind == view.AwaitingKind and _view.AwaitingSeat == view.AwaitingSeat
	var is_new_turn := is_new_match or _view.Turn != view.Turn or _view.ActiveSeat != view.ActiveSeat
	_cancel_aim()
	_view = view
	if is_new_match:
		log_text.clear()
		pile_browser.hide()
		result.hide()
	if not is_same_wait:
		_reset_plans()
	_clock_ms = [view.ClockMs[0], view.ClockMs[1]]
	_clock_since = Time.get_ticks_msec()
	own_name.text = view.Masters[view.Seat].Name
	opponent_name.text = view.Masters[1 - view.Seat].Name
	_show_phase()
	_show_prompt()
	_log_moves(view.Moves)
	if is_new_turn and view.AwaitingKind != "mulligan":
		_announce_turn()
	director.show_view(view)


## The match the board shows; 0 before the first view.
func match_id() -> int:
	return _view.MatchId if _view != null else 0


## The result screen, once the last blow has landed. The board stays behind it until the master closes it.
func show_end(end: CardMatchEndSMSG) -> void:
	_cancel_aim()
	concede.hide()
	pile_browser.hide()
	main_button.disabled = true
	prompt.text = ""
	refusal.text = ""
	_clear(prompt_extra)
	if not director.is_settled():
		await director.settled
	var own := arena.masters[CardArena.Half.OWN]
	var opponent := arena.masters[CardArena.Half.OPPONENT]
	match end.Result:
		"won":
			opponent.fall()
			own.cheer()
			arena.blob.cheer()
		"lost":
			own.fall()
			opponent.cheer()
	var pause := create_tween()
	pause.tween_interval(_RESULT_AFTER_SEC)
	pause.tween_callback(result.show_end.bind(end))


func _on_settled() -> void:
	_replan()
	_look_at(arena.pick(_mouse * _sharpness()))


## Moves the cards to what is picked now, and rings what can be used.
func _replan() -> void:
	arena.place(_view, _planned_guards(), _attackers())
	_ring_playable()


func _attackers() -> Array:
	return _attack_plan if _waits_for_me("attackers") else Array(_view.Attackers)


## The guards this master is placing, or the ones the view shows once they are sent.
func _planned_guards() -> Dictionary:
	if not _waits_for_me("guards"):
		return CardArena.guards_of(_view)
	var guards := {}
	for guard in _guard_plan:
		guards.get_or_add(_guard_plan[guard], []).append(guard)
	return guards


func _show_clocks() -> void:
	if _view == null:
		return
	for seat in 2:
		var is_running: bool = _view.ClockRunning == seat
		var left: int = _clock_ms[seat]
		if is_running:
			left = maxi(0, left - (Time.get_ticks_msec() - _clock_since))
		var seconds := int(ceil(left / 1000.0))
		var clock := own_clock if seat == _view.Seat else opponent_clock
		@warning_ignore("integer_division")
		clock.text = "%d:%02d" % [seconds / 60, seconds % 60]
		clock.theme_type_variation = &"MutedLabel"
		if is_running:
			clock.theme_type_variation = &"DangerLabel" if seconds < _LOW_CLOCK_SEC else &"AccentBodyLabel"


func _show_phase() -> void:
	var phase_name := tr("CARD_PHASE_" + _view.Phase.to_upper())
	turn_label.text = "%s · %s" % [tr("CARD_BOARD_TURN").format({"turn": _view.Turn, "name": _view.Masters[_view.ActiveSeat].Name}), phase_name]
	for i in _PHASES.size():
		UiStyle.set_dot(phase_dots.get_child(i), UiStyle.ACCENT if _PHASES[i] == _view.Phase else UiStyle.BORDER)


func _announce_turn() -> void:
	var is_own := _view.ActiveSeat == _view.Seat
	turn_banner.text = tr("CARD_BOARD_YOUR_TURN") if is_own else tr("CARD_BOARD_TURN_OF").format({"name": _view.Masters[_view.ActiveSeat].Name})
	turn_banner.modulate.a = 0.0
	turn_banner.show()
	var fading := turn_banner.create_tween()
	fading.tween_property(turn_banner, "modulate:a", 1.0, 0.2)
	fading.tween_interval(0.9)
	fading.tween_property(turn_banner, "modulate:a", 0.0, 0.4)
	fading.tween_callback(turn_banner.hide)


# --- What to do now -------------------------------------------------------------------------------------------------


## The prompt line, its extra controls, and the label of the main button.
func _show_prompt() -> void:
	_clear(prompt_extra)
	refusal.text = tr("CARD_BOARD_REFUSED") if not _view.Refusal.is_empty() else ""
	refusal.tooltip_text = _view.Refusal
	refusal.visible = not refusal.text.is_empty()
	main_button.text = tr("CARD_BOARD_PASS")
	main_button.disabled = true
	var kind := _view.AwaitingKind
	if kind.is_empty() or kind == "unspecified":
		prompt.text = ""
		return
	if _view.AwaitingSeat != _view.Seat:
		prompt.text = tr("CARD_BOARD_OPPONENT_THINKS").format({"name": _view.Masters[_view.AwaitingSeat].Name})
		return

	prompt.text = tr("CARD_AWAIT_" + kind.to_upper())
	main_button.disabled = false
	match kind:
		"attackers":
			main_button.text = tr("CARD_BOARD_ATTACK_WITH").format({"count": _attack_plan.size()}) if not _attack_plan.is_empty() else tr("CARD_BOARD_NO_ATTACK")
		"guards":
			main_button.text = tr("CARD_BOARD_GUARD_WITH").format({"count": _guard_plan.size()}) if not _guard_plan.is_empty() else tr("CARD_BOARD_NO_GUARDS")
		"mulligan":
			main_button.text = tr("CARD_BOARD_KEEP")
			prompt_extra.add_child(_button("CARD_BOARD_MULLIGAN", func() -> void: move_chosen.emit("mulligan", {})))
		"upkeep":
			_show_upkeep()
		"arrange":
			main_button.text = tr("CARD_BOARD_ARRANGE_DONE")
			_show_arrange()
		"discard", "mill":
			main_button.disabled = true


func _show_upkeep() -> void:
	var upkeep: CardUpkeepOption = _view.Options.Upkeep
	main_button.text = tr("CARD_BOARD_UPKEEP_PAY")
	if upkeep == null:
		main_button.disabled = true
		return
	prompt.text = tr("CARD_AWAIT_UPKEEP_OF").format({"card": CardCatalog.card(upkeep.CardRulesId).get("name", ""), "cost": upkeep.Cost})
	main_button.disabled = not upkeep.CanPay
	prompt_extra.add_child(_button("CARD_BOARD_UPKEEP_SKIP", func() -> void: move_chosen.emit("skip_upkeep", {})))


## The cards to order, top first, then the ones sent to the bottom.
func _show_arrange() -> void:
	if _arrange_order.is_empty() and _arrange_bottom.is_empty():
		for i in _view.Arrange.size():
			_arrange_order.append(i)
	for index in _arrange_order + _arrange_bottom:
		var board_card := BoardCard.new(_view.Arrange[index], 72)
		board_card.id = index
		board_card.pressed.connect(_on_arrange_pressed)
		board_card.show_sent_down(_arrange_bottom.has(index))
		prompt_extra.add_child(board_card)


## Rings what this master can use now, so the moves can be found without reading every card.
func _ring_playable() -> void:
	for card: ArenaCard in arena.field.values() + arena.hand.values() + arena.chain.values():
		card.set_ring(BoardCard.Ring.NONE)
	if not director.is_settled():
		return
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
			for hand_position in arena.hand:
				_ring_hand(hand_position, BoardCard.Ring.PLAYABLE)


func _log_moves(moves: Array) -> void:
	for move in moves:
		var master_name: String = _view.Masters[move.Seat].Name
		var card: String = CardCatalog.card(move.CardRulesId).get("name", "") if move.CardRulesId != 0 else ""
		var line := tr("CARD_MOVE_" + move.Kind.to_upper()).format({"name": master_name, "card": card})
		var color := UiStyle.SELF_BORDER if move.Seat == _view.Seat else UiStyle.MUTED
		log_text.append_text("[color=#%s]%s[/color]\n" % [color.to_html(false), line])
	while log_text.get_paragraph_count() > _LOG_LINES:
		log_text.remove_paragraph(0)


# --- The mouse ------------------------------------------------------------------------------------------------------


func _gui_input(event: InputEvent) -> void:
	if event is InputEventMouse:
		_mouse = event.position
	if _aim_source != null or _view == null:
		return
	var click := event as InputEventMouseButton
	if click == null:
		_look_at(arena.pick(_mouse * _sharpness()))
	elif click.pressed and (click.button_index == MOUSE_BUTTON_LEFT or click.button_index == MOUSE_BUTTON_RIGHT):
		var node := arena.pick(_mouse * _sharpness())
		_look_at(node)
		_press(node, click.button_index)
		accept_event()


func _press(node: Node3D, button: MouseButton) -> void:
	if node is ArenaPile or node is ArenaRift:
		_open_pile(node)
	elif node is ArenaBlob:
		(node as ArenaBlob).cheer()
	elif node is ArenaCard and director.is_settled():
		var card := node as ArenaCard
		if arena.hand.get(card.id) == card:
			_on_hand_pressed(card, button)
		elif arena.field.get(card.id) == card:
			_on_field_pressed(card, button)


func _look_at(node: Node3D) -> void:
	if node != arena.hovered():
		_hovered_for = 0.0
		preview.hide()
	arena.hover(node)
	var is_usable := node is ArenaBlob or (node is ArenaPile and (node as ArenaPile).kind == ArenaPile.Kind.GRAVE) \
			or (node is ArenaRift and (node as ArenaRift).count > 0) or (node is ArenaCard and (node as ArenaCard).is_ringed())
	mouse_default_cursor_shape = Control.CURSOR_POINTING_HAND if is_usable else Control.CURSOR_ARROW


func _open_pile(node: Node3D) -> void:
	for half in [CardArena.Half.OWN, CardArena.Half.OPPONENT]:
		var master: CardMatchMaster = _view.Masters[_view.Seat if half == CardArena.Half.OWN else 1 - _view.Seat]
		if node == arena.graves[half]:
			pile_browser.open(tr("CARD_BOARD_GRAVE_OF").format({"name": master.Name}), master.Grave)
		elif node == arena.rifts[half] and not master.Banished.is_empty():
			pile_browser.open(tr("CARD_BOARD_BANISHED_OF").format({"name": master.Name}), master.Banished)


## A card on the board shows only its name and picture, so the whole card appears beside it.
func _show_preview(delta: float) -> void:
	var card := arena.hovered() as ArenaCard
	if card == null or card.rules_id == 0 or arena.hand.get(card.id) == card or _aim_source != null or card.is_leaving:
		preview.hide()
		return
	_hovered_for += delta
	if _hovered_for < _PREVIEW_AFTER_SEC or preview.visible:
		return
	if preview.rules_id != card.rules_id:
		preview.rules_id = card.rules_id
	var beside := _rect_of(card)
	var room := preview.custom_minimum_size
	var x := beside.end.x + _PREVIEW_GAP
	if x + room.x > size.x:
		x = beside.position.x - _PREVIEW_GAP - room.x
	preview.position = Vector2(x, clampf(beside.get_center().y - room.y / 2.0, 8.0, maxf(8.0, size.y - room.y - 8.0)))
	preview.show()


func _rect_of(node: Node3D) -> Rect2:
	var rect := arena.rect_of(node)
	return Rect2(rect.position / _sharpness(), rect.size / _sharpness())


## What a click does something to, for the pad to jump between.
func clickable_rects() -> Array[Rect2]:
	var nodes: Array[Node3D] = []
	if _aim_source != null:
		for target in _aim_targets:
			nodes.append(target["node"])
	else:
		nodes.append_array(arena.field.values())
		nodes.append_array(arena.hand.values())
		nodes.append_array(arena.chain.values())
		nodes.append_array(arena.graves)
	var rects: Array[Rect2] = []
	for node in nodes:
		rects.append(_rect_of(node))
	return rects


func _unhandled_key_input(event: InputEvent) -> void:
	if not visible or not event.is_action_pressed("ui_cancel"):
		return
	get_viewport().set_input_as_handled()
	if _aim_source != null:
		_cancel_aim()
	elif pile_browser.visible:
		pile_browser.hide()
	elif result.visible:
		closed.emit()
	else:
		concede.popup_centered()


## Runs before the board's own input, so a click on a target picks it instead of pressing that card.
func _input(event: InputEvent) -> void:
	if _aim_source == null or event is not InputEventMouse:
		return
	_mouse = make_input_local(event).position
	var click := event as InputEventMouseButton
	if click == null:
		return
	if click.button_index == MOUSE_BUTTON_RIGHT and click.pressed:
		get_viewport().set_input_as_handled()
		_cancel_aim()
	elif click.button_index == MOUSE_BUTTON_LEFT:
		_aim_mouse(click.pressed)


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


func _on_hand_pressed(card: ArenaCard, button: MouseButton) -> void:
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
	_clear(prompt_extra)
	prompt.text = tr("CARD_BOARD_CHOOSE_X").format({"card": CardCatalog.card(invoke.CardRulesId).get("name", "")})
	var amount := SpinBox.new()
	amount.min_value = 0
	amount.max_value = invoke.MaxX
	amount.value = invoke.MaxX
	prompt_extra.add_child(amount)
	prompt_extra.add_child(_button("CARD_BOARD_INVOKE", func() -> void:
		move_chosen.emit("invoke", {"Position": invoke.Position, "X": int(amount.value)})))


func _on_field_pressed(card: ArenaCard, button: MouseButton) -> void:
	if _aim_source != null:
		return
	var id := card.id
	if button == MOUSE_BUTTON_RIGHT:
		if _waits_for_me("guards") and _guard_plan.erase(id):
			_show_prompt()
			_replan()
		return
	if _waits_for_me("attackers") and _view.Options.Attackers.has(id):
		_press_attacker(card)
	elif _waits_for_me("guards"):
		_press_guard(card)
	elif _waits_for_me("initiative"):
		_press_field_initiative(card)


## A click marks or unmarks the attacker. Dragging it onto another of the master's Bestias forms a pack, where the
## rules allow one.
func _press_attacker(card: ArenaCard) -> void:
	var toggle := func() -> void:
		if _attack_plan.has(card.id):
			_attack_plan.erase(card.id)
		else:
			_attack_plan.append(card.id)
		_show_prompt()
		_replan()
	var partners := []
	for pack in _view.Options.Packs:
		if pack.First == card.id and arena.field.has(pack.Second):
			partners.append({"node": arena.field[pack.Second], "value": pack.Second})
	if partners.is_empty():
		toggle.call()
		return
	_begin_aim(card, partners, func(behind: int) -> void:
		move_chosen.emit("form_pack", {"Source": card.id, "Behind": behind}), toggle, _PACK_BEAM)


## Hold a Bestia and let go over an attacker it may guard. A click, or a right click, on a placed guard takes it back.
func _press_guard(card: ArenaCard) -> void:
	var attackers := []
	for pair in _view.Options.Guards:
		if pair.First == card.id and arena.field.has(pair.Second):
			attackers.append({"node": arena.field[pair.Second], "value": pair.Second})
	if attackers.is_empty():
		return
	var take_back := func() -> void:
		if _guard_plan.erase(card.id):
			_show_prompt()
			_replan()
	_begin_aim(card, attackers, func(attacker: int) -> void:
		_guard_plan[card.id] = attacker
		_show_prompt()
		_replan(), take_back, _GUARD_BEAM)


func _press_field_initiative(card: ArenaCard) -> void:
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
		ability_menu.clear()
		for i in abilities.size():
			ability_menu.add_item(abilities[i].Text, i)
		for connection in ability_menu.id_pressed.get_connections():
			ability_menu.id_pressed.disconnect(connection["callable"])
		ability_menu.id_pressed.connect(func(i: int) -> void: _activate(card, abilities[i]), CONNECT_ONE_SHOT)
		ability_menu.popup(Rect2i(Vector2i(get_screen_transform() * _mouse), Vector2i.ZERO))


func _activate(card: ArenaCard, activate: CardActivateOption) -> void:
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


func _aim_mouse(is_pressed: bool) -> void:
	var target = _target_at(_mouse)
	if not is_pressed:
		if not _aim_held:
			return
		_aim_held = false
		if target != null:
			get_viewport().set_input_as_handled()
			_pick(target)
		elif _mouse.distance_to(_aim_pressed_at) < _CLICK_SLOP:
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


## Targets as {node, value} for the ones the table shows. A target of kind "none" is not aimed at.
func _aimable(targets: Array) -> Array:
	var aimable := []
	for target in targets:
		var node := arena.node_of(target)
		if node != null:
			aimable.append({"node": node, "value": target})
	return aimable


func _begin_aim(source: ArenaCard, targets: Array, on_pick: Callable, on_click := Callable(), color := TargetArrow.SPELL) -> void:
	_aim_source = source
	_aim_color = color
	_aim_targets = targets
	_aim_pick = on_pick
	_aim_click = on_click
	_aim_pressed_at = _mouse
	_aim_held = true
	_look_at(null)
	for target in targets:
		_mark_target(target["node"], true)
	_update_arrow(_mouse)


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
	arrow.hide_arrow()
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
	var end := mouse if target == null else _point_of(target["node"])
	arrow.aim(_on_screen(_point_of(_aim_source)), _on_screen(end), target != null, _aim_color)


## The spell that resolves next points at what it will hit.
func _show_chain_target() -> void:
	var target: Node3D = null
	var card: ArenaCard = null
	var spell: CardChainSpell = _view.Chain.back() if _view != null and not _view.Chain.is_empty() else null
	if spell != null and director.is_settled() and _aim_source == null:
		card = arena.chain.get(spell.Id)
		target = arena.node_of(spell.Target)
	if card == null or target == null:
		chain_arrow.hide_arrow()
		return
	chain_arrow.aim(_on_screen(_point_of(card)), _on_screen(_point_of(target)), true, TargetArrow.SPELL if spell.Seat == _view.Seat else _OPPONENT_BEAM)


## In this control's coordinates.
func _point_of(node: Node3D) -> Vector2:
	return arena.point_of(node) / _sharpness()


func _on_screen(point: Vector2) -> Vector2:
	return get_global_transform() * point


func _target_at(point: Vector2):
	var nodes := _aim_targets.map(func(target: Dictionary) -> Node3D: return target["node"]).filter(is_instance_valid)
	var node := arena.pick_among(point * _sharpness(), nodes)
	for target in _aim_targets:
		if node != null and target["node"] == node:
			return target
	return null


func _mark_target(node: Node3D, is_marked: bool) -> void:
	if node is ArenaCard:
		(node as ArenaCard).set_ring(BoardCard.Ring.TARGET if is_marked else BoardCard.Ring.NONE)
	elif node is ArenaMaster:
		(node as ArenaMaster).set_targeted(is_marked)


# --- Helpers --------------------------------------------------------------------------------------------------------


func _reset_plans() -> void:
	_attack_plan.clear()
	_guard_plan.clear()
	_arrange_order.clear()
	_arrange_bottom.clear()


func _waits_for_me(kind: String) -> bool:
	return _view != null and _view.AwaitingSeat == _view.Seat and _view.AwaitingKind == kind


func _ring_hand(hand_position: int, ring: BoardCard.Ring) -> void:
	if arena.hand.has(hand_position):
		arena.hand[hand_position].set_ring(ring)


func _ring_field(id: int, ring: BoardCard.Ring) -> void:
	if arena.field.has(id):
		arena.field[id].set_ring(ring)


func _button(key: String, on_press: Callable) -> Button:
	var button := Button.new()
	button.text = tr(key)
	button.pressed.connect(on_press)
	return button


func _clear(container: Container) -> void:
	for child in container.get_children():
		container.remove_child(child)
		child.queue_free()
