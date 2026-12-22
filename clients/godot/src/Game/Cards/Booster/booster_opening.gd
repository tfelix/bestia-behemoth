class_name BoosterOpening
extends Control

## Opening a booster over the whole screen: the pack tears, its cards fly out face down, and the master turns them
## one by one, the rare ones in a spotlight.
##
## Only a show: the cards are in the bag before it starts, so it may be closed at any moment. A scene-wide service
## found by group, because an item's use script is no node and cannot be wired to it.

## The show of one pack is over. [param gains] are its cards, as [signal Inventory.items_gained] gave them.
signal closed(gains: Array)

enum Stage { HIDDEN, PACK, DEALT, ALL_TURNED }

const _GROUP := &"booster_opening"
const _CARD_SCENE := preload("res://Game/Cards/Booster/BoosterCard.tscn")
const _TURN_ORDER: Array[String] = ["COMMON", "UNCOMMON", "RARE", "ULTRA_RARE"]
## Cards gained longer than this after the pack was used came from somewhere else.
const _ANSWER_MSEC := 5000

const _GAP := 20
const _SIDE_ROOM := 60
const _FOOTER := 96
const _MAX_CARD_WIDTH := 260
const _SPOTLIGHT_WIDTH := 400
const _SPOTLIGHT_SHARE := 0.62
## How much faster everything runs once the master clicks to skip ahead.
const _SKIP_SPEED := 5.0
const _PACK_LIGHT := Color(1.0, 0.76, 0.36)

var _awaited_until_msec := 0
var _waiting: Array[Array] = []
var _gains: Array = []
var _stage := Stage.HIDDEN
var _cards: Array[BoosterCard] = []
var _card_width := _MAX_CARD_WIDTH
## The card in the spotlight until it is back in its place, and whether it has turned and waits to be put back.
var _lit: BoosterCard
var _lit_turned := false
var _tweens: Array[Tween] = []
var _hurrying := false

@onready var _dim: ColorRect = $Dim
@onready var _motes: CPUParticles2D = $Dim/Motes
@onready var _behind_pack: Control = $BehindPack
@onready var _pack: BoosterPack = $Pack
@onready var _table: Control = $Table
@onready var _shade: ColorRect = $Shade
@onready var _rays: ColorRect = $Rays
@onready var _spotlight: Control = $Spotlight
@onready var _rarity: Label = $Rarity
@onready var _footer: Control = $Footer
@onready var _hint: Label = %Hint
@onready var _turn_all: Button = %TurnAll
@onready var _done: Button = %Done


## Null outside the game scene.
static func get_instance() -> BoosterOpening:
	return (Engine.get_main_loop() as SceneTree).get_first_node_in_group(_GROUP) as BoosterOpening


## Whether a pack is being opened, from the moment it is used.
static func is_playing() -> bool:
	var opening := get_instance()
	return opening != null and (opening.visible or Time.get_ticks_msec() < opening._awaited_until_msec)


func _enter_tree() -> void:
	add_to_group(_GROUP)


func _ready() -> void:
	visible = false
	add_to_group("world_blocking_ui")
	resized.connect(_on_resized)
	_turn_all.pressed.connect(_turn_all_over)
	_done.pressed.connect(close)


## Uses the pack [param player_item_id]. The show starts when its cards arrive; a refused pack never starts it.
func open_pack(player_item_id: int) -> void:
	_awaited_until_msec = Time.get_ticks_msec() + _ANSWER_MSEC
	ItemRequests.use_item(player_item_id)


## Takes the cards of an awaited pack out of [param gains] and returns the rest. A second pack waits for the first.
func claim(gains: Array) -> Array:
	var cards := gains.filter(_is_card)
	if cards.is_empty() or Time.get_ticks_msec() > _awaited_until_msec:
		return gains
	_waiting.append(cards)
	if _stage == Stage.HIDDEN:
		_play_next()
	return gains.filter(func(gain: Dictionary) -> bool: return not _is_card(gain))


func close() -> void:
	if _stage == Stage.HIDDEN:
		return
	_clear()
	_stage = Stage.HIDDEN
	visible = false
	closed.emit(_gains)
	if not _waiting.is_empty():
		_play_next()


func _is_card(gain: Dictionary) -> bool:
	return (gain["item"] as ItemResource).card_rules_id != 0


# --- Input ----------------------------------------------------------------------------------------------------------


## Takes every key while the show runs, so none of them reaches the windows and shortcuts below. A release goes
## through: whatever was held when the show began still has to be let go.
func _input(event: InputEvent) -> void:
	var key := event as InputEventKey
	if _stage == Stage.HIDDEN or key == null or not key.pressed:
		return
	get_viewport().set_input_as_handled()
	if key.echo:
		return
	if key.is_action("ui_cancel"):
		close()
	elif key.is_action("ui_accept"):
		if _stage == Stage.ALL_TURNED and _lit == null:
			close()
		else:
			_go_on()


func _gui_input(event: InputEvent) -> void:
	var click := event as InputEventMouseButton
	if click != null and click.pressed and click.button_index == MOUSE_BUTTON_LEFT:
		accept_event()
		_go_on()


func _on_card_pressed(card: BoosterCard) -> void:
	if _stage == Stage.DEALT and _lit == null and not card.is_revealed:
		_reveal(card)
	else:
		_go_on()


## The next step, whatever that is: hurry what is running, put the lit card back, or turn the next one.
func _go_on() -> void:
	if _stage == Stage.PACK or (_lit != null and not _lit_turned):
		_hurry()
	elif _lit != null:
		_put_back()
	elif _stage == Stage.DEALT:
		var hidden := _hidden_cards()
		if not hidden.is_empty():
			_reveal(hidden.front())


func _hidden_cards() -> Array[BoosterCard]:
	return _cards.filter(func(card: BoosterCard) -> bool: return not card.is_revealed)


# --- The pack -------------------------------------------------------------------------------------------------------


func _play_next() -> void:
	_gains = _waiting.pop_front()
	_stage = Stage.PACK
	_hurrying = false
	visible = true
	# A chat line left open would otherwise go on taking the keys.
	get_viewport().gui_release_focus()
	_footer.visible = false
	_rarity.visible = false
	_shade.color.a = 0.0
	_set_rays(0.0)
	_set_flash(0.0)
	_set_ring(1.0)
	_spread_motes()
	_motes.emitting = true

	_pack.seal()
	_pack.visible = true
	_pack.modulate.a = 1.0
	_pack.rotation = -0.25
	var rest := (size - _pack.size) / 2.0 + Vector2(0, 40)
	_pack.position = Vector2(rest.x, -_pack.size.y)
	_aim_rays(rest + _pack.size * Vector2(0.5, 0.12), _PACK_LIGHT)
	move_child(_rays, _dim.get_index() + 1)

	var tween := _tween()
	_dim.modulate.a = 0.0
	tween.tween_property(_dim, "modulate:a", 1.0, 0.3)
	tween.parallel().tween_property(_pack, "position", rest, 0.6).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	tween.parallel().tween_property(_pack, "rotation", 0.0, 0.6).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	tween.tween_callback(_pack.gather.bind(true))
	tween.tween_interval(0.35)
	tween.tween_property(_pack, "tear", 1.0, 0.7).set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_IN)
	tween.parallel().tween_method(_shake.bind(_pack, rest), 1.0, 7.0, 0.7)
	tween.parallel().tween_method(_set_rays, 0.0, 0.8, 0.7).set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_CUBIC)
	tween.tween_callback(_pack.tear_off)
	tween.tween_callback(_blast.bind(14.0))
	tween.tween_method(_set_flash, 0.9, 0.0, 0.5)
	tween.parallel().tween_callback(_deal).set_delay(0.12)


func _shake(strength: float, node: Control, rest: Vector2) -> void:
	node.position = rest + Vector2(randf_range(-strength, strength), randf_range(-strength, strength) * 0.5)


# --- Dealing --------------------------------------------------------------------------------------------------------


func _deal() -> void:
	var rules_ids := _rules_ids(_gains)
	_choose_width(rules_ids.size())
	var homes := _homes(rules_ids.size())
	var start := _pack.position + _pack.size * Vector2(0.5, 0.58)
	var start_scale := minf(_pack.size.x * 0.8 / _card_width, _pack.size.y * 0.7 / (_card_width * CardFace.ASPECT))
	var above := _pack.mouth() - Vector2(0, _pack.size.y * 0.42)

	var last: Tween
	for i in rules_ids.size():
		var card: BoosterCard = _CARD_SCENE.instantiate()
		_behind_pack.add_child(card)
		card.setup(rules_ids[i], _card_width)
		card.home = homes[i]
		card.center = start
		card.scale = Vector2.ONE * start_scale
		card.pressed.connect(_on_card_pressed)
		_cards.append(card)
		card.is_flying = true

		var lean := randf_range(-0.22, 0.22)
		last = _tween()
		last.tween_interval(i * 0.075)
		last.tween_property(card, "center", above + Vector2(lean * 260.0, 0), 0.24).set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_QUAD)
		last.parallel().tween_property(card, "rotation", lean, 0.24)
		last.tween_callback(card.reparent.bind(_table, false))
		last.tween_property(card, "center", card.home, 0.55).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_IN_OUT)
		last.parallel().tween_property(card, "rotation", 0.0, 0.55).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
		last.parallel().tween_property(card, "scale", Vector2.ONE, 0.55).set_trans(Tween.TRANS_CUBIC)
		last.tween_callback(card.set.bind("is_flying", false))
	last.tween_callback(_on_dealt)

	var leave := _tween()
	leave.tween_interval(rules_ids.size() * 0.075 + 0.2)
	leave.tween_property(_pack, "position:y", size.y + 40.0, 0.45).set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_IN)
	leave.parallel().tween_property(_pack, "modulate:a", 0.0, 0.45)
	leave.parallel().tween_method(_set_rays, 0.8, 0.0, 0.45)


func _on_dealt() -> void:
	_stage = Stage.DEALT
	_hurrying = false
	_pack.visible = false
	_place_cards()
	for card in _cards:
		card.kindle()
		if card.is_foil():
			_tween().tween_property(card, "glow", 0.75, 0.6)
	_footer.visible = true
	_hint.visible = true
	_turn_all.visible = true
	_done.visible = false


## One entry per copy, the rarest last.
func _rules_ids(gains: Array) -> Array[int]:
	var sorted := gains.duplicate()
	sorted.sort_custom(func(a: Dictionary, b: Dictionary) -> bool:
		var rank_a := _TURN_ORDER.find(a["item"].card_rarity)
		var rank_b := _TURN_ORDER.find(b["item"].card_rarity)
		return rank_a < rank_b if rank_a != rank_b else a["item"].card_rules_id < b["item"].card_rules_id
	)
	var rules_ids: Array[int] = []
	for gain: Dictionary in sorted:
		for copy in int(gain["amount"]):
			rules_ids.append(gain["item"].card_rules_id)
	return rules_ids


# --- Layout ---------------------------------------------------------------------------------------------------------


## The widest cards that fit the window, over every number of columns.
func _choose_width(count: int) -> void:
	_card_width = 0
	for columns in range(1, count + 1):
		_card_width = maxi(_card_width, _width_in(columns, count))


func _width_in(columns: int, count: int) -> int:
	var rows := ceili(float(count) / columns)
	var across := (size.x - _SIDE_ROOM * 2 - _GAP * (columns - 1)) / columns
	var down := (size.y - _SIDE_ROOM - _FOOTER - _GAP * (rows - 1)) / rows / CardFace.ASPECT
	return int(clampf(minf(across, down), 1.0, _MAX_CARD_WIDTH))


## The middle of every card, in centred rows.
func _homes(count: int) -> Array[Vector2]:
	var columns := 1
	while columns < count and _width_in(columns, count) < _card_width:
		columns += 1
	var rows := ceili(float(count) / columns)
	var step := Vector2(_card_width + _GAP, roundf(_card_width * CardFace.ASPECT) + _GAP)
	var middle := Vector2(size.x / 2.0, (size.y - _FOOTER + _SIDE_ROOM) / 2.0)

	var homes: Array[Vector2] = []
	for i in count:
		var row := i / columns
		var in_row := mini(columns, count - row * columns)
		homes.append(middle + step * Vector2(i % columns - (in_row - 1) / 2.0, row - (rows - 1) / 2.0))
	return homes


func _on_resized() -> void:
	_spread_motes()
	if _stage == Stage.DEALT or _stage == Stage.ALL_TURNED:
		_place_cards()


func _place_cards() -> void:
	_choose_width(_cards.size())
	var homes := _homes(_cards.size())
	for i in _cards.size():
		_cards[i].home = homes[i]
		if _cards[i] != _lit:
			_cards[i].fit(_card_width)
			_cards[i].center = homes[i]


# --- Turning --------------------------------------------------------------------------------------------------------


func _reveal(card: BoosterCard) -> void:
	if card.is_foil():
		_light_up(card)
	else:
		_turn_in_place(card, 0.0)


func _turn_in_place(card: BoosterCard, delay: float) -> void:
	# Marked now, so a second click during the delay picks another card.
	card.is_revealed = true
	card.move_to_front()
	var tween := _tween()
	tween.tween_interval(maxf(delay, 0.001))
	tween.tween_callback(func() -> void: _track(card.turn_over(1, 0.45, _card_width)))
	tween.tween_property(card, "scale", Vector2.ONE * 1.14, 0.2).set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_QUAD)
	tween.tween_callback(card.burst)
	if card.rarity != "COMMON":
		tween.tween_property(card, "glow", 1.6 if card.is_foil() else 1.0, 0.12)
	tween.tween_property(card, "scale", Vector2.ONE, 0.28).set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_BACK)
	tween.tween_callback(card.settle)
	if card.rarity != "COMMON":
		tween.tween_property(card, "glow", _resting_glow(card), 0.5)
	tween.tween_callback(_check_all_turned)


func _resting_glow(card: BoosterCard) -> float:
	return 1.0 if card.is_foil() else 0.3


func _light_up(card: BoosterCard) -> void:
	_hurrying = false
	_lit = card
	_lit_turned = false
	_footer.visible = false
	card.reparent(_spotlight, false)

	var middle := Vector2(size.x / 2.0, size.y * 0.47)
	var width := int(minf(_SPOTLIGHT_WIDTH, size.y * _SPOTLIGHT_SHARE / CardFace.ASPECT))
	var color: Color = CardFace.RARITY_COLORS[card.rarity]
	_aim_rays(middle, color)
	move_child(_rays, _shade.get_index())
	_rarity.text = tr("CARD_RARITY_" + card.rarity)
	_rarity.add_theme_color_override("font_color", color)
	_rarity.modulate.a = 0.0
	_rarity.visible = true
	_rarity.position.y = middle.y + width * CardFace.ASPECT / 2.0 + 24.0

	var tween := _tween()
	tween.tween_property(card, "center", middle, 0.5).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_IN_OUT)
	tween.parallel().tween_property(card, "scale", Vector2.ONE * width / card.size.x, 0.5).set_trans(Tween.TRANS_CUBIC)
	tween.parallel().tween_property(_shade, "color:a", 0.8, 0.5)
	# The light gathers while the card trembles.
	tween.tween_callback(card.set.bind("is_gathering", true))
	tween.tween_property(card, "glow", 2.0, 0.8).set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_QUAD)
	tween.parallel().tween_method(_set_rays, 0.0, 0.7, 0.8)
	tween.parallel().tween_method(_shake.bind(card, middle - card.size / 2.0), 0.0, 6.0, 0.8)
	tween.tween_callback(card.set.bind("is_gathering", false))
	tween.tween_property(card, "center", middle, 0.05)
	tween.tween_callback(func() -> void: _track(card.turn_over(3, 1.0, width)))
	# The card slows into its last half turn here, and its face comes round.
	tween.tween_interval(0.45)
	tween.tween_callback(card.burst)
	tween.tween_callback(_blast.bind(18.0 if card.rarity == "ULTRA_RARE" else 10.0))
	tween.tween_method(_set_flash, 1.0, 0.0, 0.7)
	tween.parallel().tween_method(_set_rays, 1.4, 0.8, 0.7)
	tween.parallel().tween_property(_rarity, "modulate:a", 1.0, 0.3)
	tween.tween_callback(func() -> void: _lit_turned = true)


func _put_back() -> void:
	var card := _lit
	_lit_turned = false
	_hurrying = false
	var tween := _tween()
	tween.tween_property(card, "center", card.home, 0.4).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_IN_OUT)
	tween.parallel().tween_property(card, "scale", Vector2.ONE * _card_width / card.size.x, 0.4).set_trans(Tween.TRANS_CUBIC)
	tween.parallel().tween_property(card, "glow", _resting_glow(card), 0.4)
	tween.parallel().tween_property(_shade, "color:a", 0.0, 0.4)
	tween.parallel().tween_property(_rarity, "modulate:a", 0.0, 0.2)
	tween.parallel().tween_method(_set_rays, 0.8, 0.0, 0.4)
	tween.tween_callback(func() -> void:
		card.reparent(_table, false)
		card.scale = Vector2.ONE
		card.fit(_card_width)
		card.center = card.home
		card.settle()
		_lit = null
		_footer.visible = true
		_check_all_turned()
	)


func _turn_all_over() -> void:
	if _stage != Stage.DEALT or _lit != null:
		return
	_turn_all.visible = false
	_hint.visible = false
	var hidden := _hidden_cards()
	for i in hidden.size():
		_turn_in_place(hidden[i], i * 0.09)


func _check_all_turned() -> void:
	if _stage != Stage.DEALT or not _cards.all(func(card: BoosterCard) -> bool: return card.is_settled()):
		return
	_stage = Stage.ALL_TURNED
	for card in _cards:
		card.allow_preview()
	_hint.visible = false
	_turn_all.visible = false
	_done.visible = true


# --- Light and time -------------------------------------------------------------------------------------------------


func _aim_rays(at: Vector2, color: Color) -> void:
	_set_ray_parameter("centre", (at - _rays.position) / _rays.size)
	_set_ray_parameter("colour", color)


func _set_rays(strength: float) -> void:
	_set_ray_parameter("strength", strength)


func _set_flash(strength: float) -> void:
	_set_ray_parameter("flash", strength)


func _set_ring(spread: float) -> void:
	_set_ray_parameter("ring", spread)


## A shock wave from where the rays start, which shakes the whole screen.
func _blast(strength: float) -> void:
	_tween().tween_method(_set_ring, 0.0, 1.0, 0.9).set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_OUT)
	_tween().tween_method(_shake.bind(self, Vector2.ZERO), strength, 0.0, 0.45)


func _spread_motes() -> void:
	_motes.position = _dim.size / 2.0
	_motes.emission_rect_extents = _dim.size / 2.0


func _set_ray_parameter(parameter: StringName, value: Variant) -> void:
	(_rays.material as ShaderMaterial).set_shader_parameter(parameter, value)


## A tween the show can hurry or drop.
func _tween() -> Tween:
	_tweens = _tweens.filter(func(running: Tween) -> bool: return running.is_valid())
	return _track(create_tween())


func _track(tween: Tween) -> Tween:
	_tweens.append(tween)
	if _hurrying:
		tween.set_speed_scale(_SKIP_SPEED)
	return tween


## Speeds up the running step and what it still starts, until the next step begins.
func _hurry() -> void:
	_hurrying = true
	for tween in _tweens:
		if tween.is_valid():
			tween.set_speed_scale(_SKIP_SPEED)


func _clear() -> void:
	for tween in _tweens:
		tween.kill()
	_tweens.clear()
	_motes.emitting = false
	position = Vector2.ZERO
	for card in _cards:
		card.queue_free()
	_cards.clear()
	_lit = null
