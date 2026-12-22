class_name CardArena
extends Node3D

## The table a card match is played on: where every card, pile and master stands, and what the mouse is over. It knows
## nothing of the rules, and shows a view as it is; [ArenaDirector] plays what happened between two views.
##
## The player sits at +z. Lying things are in the world, the hand and the chain hang in front of the camera.

enum Half { OWN, OPPONENT }

const CARD := preload("res://Game/Cards/Arena/ArenaCard.tscn")

const HAND_SIZE := 0.47

const _BESTIA_ROW: Array[float] = [1.12, -0.98]
const _SUPPORT_ROW: Array[float] = [2.6, -2.42]
## An attacker or a guard steps this far out of its row.
const _STEP_FORWARD := 0.3
const _BESTIA_SIZE := 1.2
const _BESTIA_STEP := 1.7
const _BESTIA_ROOM := 11.2
const _SUPPORT_SIZE := 0.9
const _SUPPORT_STEP := 1.26
## Where the support cards start beside the master, and how far they may reach.
const _SUPPORT_START := 1.62
const _SUPPORT_ROOM := 3.75
const _STACK_OFFSET := Vector3(0.09, 0.028, -0.05)
const _STACK_SHOWN := 4
const _CARD_LIFT := 0.02

const _HAND_DISTANCE := 5.0
const _HAND_HEIGHT := -1.61
const _HAND_STEP := 0.4
const _HAND_BEND := 0.011
const _HAND_ROLL := 0.045
const _HOVERED_SIZE := 1.7
const _OPPONENT_HAND := Vector3(0.0, 1.35, -4.75)
const _CHAIN_PLACE := Vector3(2.4, 0.5, -6.2)
const _CHAIN_STEP := Vector3(-0.32, 0.16, 0.12)
const _CHAIN_SIZE := 0.94

## The narrowest view that still shows both piles, as the tangent of half its width.
const _HALF_VIEW := 0.62
const _LEAST_FOV := 36.0

@export var camera: Camera3D
@export var printer: CardPrinter
@export var fx: ArenaFx
@export var emblem: MeshInstance3D
@export var cards: Node3D
@export var blob: ArenaBlob
## Indexed by [enum Half].
@export var masters: Array[ArenaMaster]
@export var decks: Array[ArenaPile]
@export var graves: Array[ArenaPile]
@export var rifts: Array[ArenaRift]

var own_seat := 0
## By field id, by the spell's id and by hand position.
var field: Dictionary[int, ArenaCard] = {}
var chain: Dictionary[int, ArenaCard] = {}
var hand: Dictionary[int, ArenaCard] = {}
var opponent_hand: Array[ArenaCard] = []

var _hovered: Node3D
## Where the cards of the hand rest, to pick them by, in the hand's order.
var _hand_rests: Array[Transform3D] = []
var _hand_order: Array[ArenaCard] = []
## The part of the screen's width the hand may use.
var _hand_room := Vector2(0.0, 1.0)
var _aspect := 16.0 / 9.0
## 1 while it is the player's turn, -1 in the opponent's.
var _turn_side := 1.0
var _shown_turn_side := 1.0

@onready var _eye := camera.transform


func _ready() -> void:
	for pile in decks + graves:
		pile.setup(printer)
	get_viewport().size_changed.connect(_fit_camera)
	_fit_camera()


func _process(delta: float) -> void:
	_shown_turn_side = move_toward(_shown_turn_side, _turn_side, delta * 3.0)
	(emblem.material_override as ShaderMaterial).set_shader_parameter(&"turn_side", _shown_turn_side)
	camera.h_offset = fx.shake_offset.x
	camera.v_offset = fx.shake_offset.y


func _fit_camera() -> void:
	var size := get_viewport().get_visible_rect().size
	_aspect = size.x / maxf(size.y, 1.0)
	camera.fov = maxf(_LEAST_FOV, rad_to_deg(2.0 * atan(_HALF_VIEW / _aspect)))
	_lay_out_hand()


func half_of(seat: int) -> Half:
	return Half.OWN if seat == own_seat else Half.OPPONENT


func master_of(seat: int) -> ArenaMaster:
	return masters[half_of(seat)]


# --- Showing a view -------------------------------------------------------------------------------------------------


## Clears the table and lays out [param view] at once. In a match that has just begun the hands are dealt.
func deal(view: CardMatchViewSMSG) -> void:
	for card: ArenaCard in cards.get_children():
		card.queue_free()
	field.clear()
	chain.clear()
	hand.clear()
	opponent_hand.clear()
	_hovered = null
	own_seat = view.Seat
	for field_card in view.Field:
		field[field_card.Id] = make_card(field_card.CardRulesId, ArenaCard.Look.FIELD, field_card.Seat)
	for spell in view.Chain:
		chain[spell.Id] = make_card(spell.CardRulesId, ArenaCard.Look.FULL, spell.Seat)
	for hand_card in view.Hand:
		hand[hand_card.Position] = make_card(hand_card.CardRulesId, ArenaCard.Look.FULL, own_seat)
	var opponent: CardMatchMaster = view.Masters[1 - own_seat]
	for i in opponent.HandSize:
		opponent_hand.append(make_card(0, ArenaCard.Look.FULL, 1 - own_seat))
	for seat in 2:
		master_of(seat).show_health(view.Masters[seat].Health)
	lay_out(view, {}, [])
	for card: ArenaCard in field.values() + chain.values():
		card.settle()
	for card: ArenaCard in hand.values() + opponent_hand:
		var deck := decks[half_of(card.seat)]
		card.start_from(deck.landing(), deck.facing(), 1.0)


## A new card that belongs to no row yet.
func make_card(rules_id: int, look: ArenaCard.Look, seat: int) -> ArenaCard:
	var card: ArenaCard = CARD.instantiate()
	card.setup(printer, rules_id, look)
	card.seat = seat
	cards.add_child(card)
	return card


## Shows all of [param view]. [param guards] lists the guards of an attacker by field id, and [param attacking] the
## ones that step forward, both with what the player has picked but not sent yet.
func lay_out(view: CardMatchViewSMSG, guards: Dictionary, attacking: Array) -> void:
	for field_card in view.Field:
		dress_field_card(field_card, view)
	place(view, guards, attacking)
	for seat in 2:
		var master: CardMatchMaster = view.Masters[seat]
		var half := half_of(seat)
		masters[half].show_mana(master.Mana)
		masters[half].set_active(view.ActiveSeat == seat)
		show_piles(half, master.DeckSize, master.Grave, master.Banished)
	_turn_side = 1.0 if half_of(view.ActiveSeat) == Half.OWN else -1.0


## Sends every card to where [param view] has it.
func place(view: CardMatchViewSMSG, guards: Dictionary, attacking: Array) -> void:
	for id in field:
		field[id].id = id
	for id in chain:
		chain[id].id = id
	for hand_position in hand:
		hand[hand_position].id = hand_position
	for half: Half in [Half.OWN, Half.OPPONENT]:
		_lay_out_support(view, half)
	_lay_out_bestias(view, guards, attacking)
	_lay_out_chain(view)
	place_hand(view)
	place_opponent_hand()


## The guards of each attacker, by field id, as [param view] has them.
static func guards_of(view: CardMatchViewSMSG) -> Dictionary:
	var guards := {}
	for pair in view.Guards:
		guards.get_or_add(pair.Second, []).append(pair.First)
	return guards


func show_piles(half: Half, deck_size: int, grave: Array, banished: Array) -> void:
	decks[half].show_cards(deck_size)
	graves[half].show_cards(grave.size(), grave.back() if not grave.is_empty() else 0)
	rifts[half].count = banished.size()


static func is_bestia(rules_id: int) -> bool:
	return CardCatalog.card(rules_id).get("kind", "") == "bestia"


func dress_field_card(field_card: CardFieldCard, view: CardMatchViewSMSG) -> void:
	var card: ArenaCard = field.get(field_card.Id)
	if card == null:
		return
	card.show_state(field_card.Exhausted, field_card.Drowsy, field_card.Venomed)
	card.show_count(0)
	if is_bestia(field_card.CardRulesId):
		card.set_keywords(CardKeywords.on_field(field_card, view.Field))
		card.show_strength(field_card.Attack, field_card.Health)


## Wellsprings to the left of the master, Relics and Sigils to the right. Like Wellsprings share a stack.
func _lay_out_support(view: CardMatchViewSMSG, half: Half) -> void:
	var stacks: Dictionary[String, Array] = {}
	var others: Array[Array] = []
	for field_card in view.Field:
		var card: ArenaCard = field.get(field_card.Id)
		if card == null or half_of(field_card.Seat) != half or is_bestia(field_card.CardRulesId):
			continue
		if CardCatalog.card(field_card.CardRulesId).get("kind", "") == "wellspring":
			stacks.get_or_add("%05d %s" % [field_card.CardRulesId, field_card.Exhausted], []).append(card)
		else:
			others.append([card])
	stacks.sort()
	_place_stacks(stacks.values(), -1.0, half)
	_place_stacks(others, 1.0, half)


func _place_stacks(stacks: Array, direction: float, half: Half) -> void:
	var step := _SUPPORT_STEP
	if stacks.size() > 1:
		step = minf(step, _SUPPORT_ROOM / (stacks.size() - 1))
	for k in stacks.size():
		var stack: Array = stacks[k]
		var foot := Vector3(direction * (_SUPPORT_START + k * step), _CARD_LIFT + k * 0.004, _SUPPORT_ROW[half])
		for i in stack.size():
			var card: ArenaCard = stack[i]
			var shown := mini(i, _STACK_SHOWN - 1)
			card.rest_at(foot + _STACK_OFFSET * shown, ArenaCard.LYING, _SUPPORT_SIZE)
			card.is_attacking = false
			card.show_count(stack.size() if i == stack.size() - 1 else 0)


## The attackers keep their places in the row and step forward. The guards stand opposite them, and the Bestias that
## sit the battle out take what room is left.
func _lay_out_bestias(view: CardMatchViewSMSG, guards: Dictionary, attacking: Array) -> void:
	var rows: Array[Array] = [[], []]
	for field_card in view.Field:
		if field.has(field_card.Id) and is_bestia(field_card.CardRulesId):
			rows[half_of(field_card.Seat)].append(field_card.Id)
	var home_x: Dictionary[int, float] = {}
	for row in rows:
		var places := _spread(row.size(), _BESTIA_STEP, _BESTIA_ROOM)
		for i in row.size():
			home_x[row[i]] = places[i]

	var guard_x: Dictionary[int, float] = {}
	for attacker: int in guards:
		var opposite: Array = guards[attacker]
		var places := _spread(opposite.size(), 0.85, 1.7)
		for i in opposite.size():
			guard_x[opposite[i]] = home_x.get(attacker, 0.0) + places[i]

	for half: Half in [Half.OWN, Half.OPPONENT]:
		var towards_middle := -signf(_BESTIA_ROW[half])
		var taken: Array[float] = []
		var layer := 0
		for id: int in rows[half]:
			if guard_x.has(id):
				taken.append(guard_x[id])
		for id: int in rows[half]:
			var x: float = guard_x.get(id, home_x[id])
			if not guard_x.has(id) and not taken.is_empty():
				x = _free_place(x, taken)
				taken.append(x)
			var is_in_battle := guard_x.has(id) or id in attacking
			var z := _BESTIA_ROW[half] + (towards_middle * _STEP_FORWARD if is_in_battle else 0.0)
			layer += 1
			field[id].is_attacking = is_in_battle
			field[id].rest_at(Vector3(x, _CARD_LIFT + layer * 0.004 + (layer * 0.03 if guard_x.has(id) else 0.0), z), ArenaCard.LYING, _BESTIA_SIZE)


## The place nearest to [param wanted] where a card overlaps none of [param taken].
func _free_place(wanted: float, taken: Array[float]) -> float:
	var edge := _BESTIA_ROOM / 2.0
	for try in 90:
		var offset := ceilf(try / 2.0) * 0.12 * (1.0 if try % 2 == 0 else -1.0)
		var x := wanted + offset
		if absf(x) <= edge and taken.all(func(other: float) -> bool: return absf(other - x) >= _BESTIA_STEP - 0.05):
			return x
	return wanted


## [param count] places round 0, [param step] apart or closer where they would need more than [param room].
static func _spread(count: int, step: float, room: float) -> PackedFloat32Array:
	var places := PackedFloat32Array()
	var used := minf(step, room / maxi(count - 1, 1))
	for i in count:
		places.append((i - (count - 1) / 2.0) * used)
	return places


## The newest spell, which resolves first, is in front.
func _lay_out_chain(view: CardMatchViewSMSG) -> void:
	for i in view.Chain.size():
		var card: ArenaCard = chain.get(view.Chain[i].Id)
		if card != null:
			card.set_casts_shadow(false)
			var from_newest := view.Chain.size() - 1 - i
			card.rest_at(_eye * (_CHAIN_PLACE - _CHAIN_STEP * from_newest), _eye.basis.get_rotation_quaternion(), _CHAIN_SIZE)


func place_hand(view: CardMatchViewSMSG) -> void:
	_hand_order.clear()
	for hand_card in view.Hand:
		if hand.has(hand_card.Position):
			_hand_order.append(hand[hand_card.Position])
	_lay_out_hand()


## The share of the screen's width, from the left, that the hand may use.
func set_hand_room(from: float, to: float) -> void:
	_hand_room = Vector2(from, to)
	_lay_out_hand()


func _lay_out_hand() -> void:
	_hand_rests.clear()
	if _hand_order.is_empty():
		return
	var half_width := _half_width_at(_HAND_DISTANCE)
	var middle := ((_hand_room.x + _hand_room.y) - 1.0) * half_width
	var room := (_hand_room.y - _hand_room.x) * 2.0 * half_width - HAND_SIZE
	var places := _spread(_hand_order.size(), _HAND_STEP, maxf(room, 0.2))
	var facing := _eye.basis.get_rotation_quaternion()
	var hovered_at := _hand_order.find(hovered() as ArenaCard)
	for i in _hand_order.size():
		var card := _hand_order[i]
		var from_middle := i - (_hand_order.size() - 1) / 2.0
		var place := Vector3(middle + places[i], _HAND_HEIGHT - _HAND_BEND * from_middle * from_middle, -_HAND_DISTANCE + i * 0.012)
		var roll := Quaternion(Vector3.BACK, -_HAND_ROLL * from_middle)
		_hand_rests.append(_eye * Transform3D(Basis(roll).scaled(Vector3.ONE * HAND_SIZE), place))
		card.set_casts_shadow(false)
		if i == hovered_at:
			var size := HAND_SIZE * _HOVERED_SIZE
			# Its lower edge rests on the edge of the screen.
			var bottom := -_half_height_at(_HAND_DISTANCE - 0.4)
			card.rest_at(_eye * Vector3(place.x, bottom + size * 0.72, -_HAND_DISTANCE + 0.4), facing, size)
		else:
			if hovered_at >= 0:
				place.x += signf(i - hovered_at) * 0.22 / absf(i - hovered_at)
			card.rest_at(_eye * place, facing * roll, HAND_SIZE)


## A fan of backs behind the opponent.
func place_opponent_hand() -> void:
	var facing := _eye.basis.get_rotation_quaternion() * ArenaCard.FACE_DOWN
	var places := _spread(opponent_hand.size(), 0.42, 3.6)
	for i in opponent_hand.size():
		var from_middle := i - (opponent_hand.size() - 1) / 2.0
		var place := _OPPONENT_HAND + Vector3(places[i], -0.012 * from_middle * from_middle, i * 0.014)
		opponent_hand[i].set_casts_shadow(false)
		opponent_hand[i].rest_at(place, facing * Quaternion(Vector3.BACK, 0.05 * from_middle), 0.62)


func _half_height_at(distance: float) -> float:
	return tan(deg_to_rad(camera.fov) / 2.0) * distance


func _half_width_at(distance: float) -> float:
	return _half_height_at(distance) * _aspect


# --- The mouse ------------------------------------------------------------------------------------------------------


## What lies under [param point] of the view: a card, a master, a pile, a rift, the blob or null.
func pick(point: Vector2) -> Node3D:
	var from := camera.project_ray_origin(point)
	var direction := camera.project_ray_normal(point)
	for i in range(_hand_rests.size() - 1, -1, -1):
		if ArenaCard.plate_hit(_hand_rests[i], ArenaCard.SIZES[ArenaCard.Look.FULL], from, direction) < INF:
			return _hand_order[i]
	var pickable: Array[Node3D] = [blob]
	pickable.append_array(masters)
	pickable.append_array(decks)
	pickable.append_array(graves)
	pickable.append_array(rifts)
	pickable.append_array(field.values())
	pickable.append_array(chain.values())
	var held := hovered() as ArenaCard
	if held != null and held in _hand_order:
		pickable.append(held)
	return pick_among(point, pickable)


func hovered() -> Node3D:
	return _hovered if is_instance_valid(_hovered) else null


func hover(node: Node3D) -> void:
	var before := hovered()
	if node == before:
		return
	if before != null and "is_hovered" in before:
		before.is_hovered = false
	_hovered = node
	if node != null and "is_hovered" in node:
		node.is_hovered = true
	_lay_out_hand()


## The nearest of [param nodes] under [param point], or null.
func pick_among(point: Vector2, nodes: Array) -> Node3D:
	var from := camera.project_ray_origin(point)
	var direction := camera.project_ray_normal(point)
	var nearest: Node3D = null
	var distance := INF
	for node: Node3D in nodes:
		var hit: float = node.hit_distance(from, direction)
		if hit < distance:
			distance = hit
			nearest = node
	return nearest


## Null for a target of kind "none" and for one that is not on the table.
func node_of(target: CardTargetRef) -> Node3D:
	match target.Kind:
		"master":
			return master_of(target.Seat)
		"bestia", "fixture":
			return field.get(target.Id)
		"spell":
			return chain.get(target.Id)
	return null


## Where a blow against [param node] lands.
func heart_of(node: Node3D) -> Vector3:
	if node is ArenaMaster:
		return (node as ArenaMaster).heart()
	if node is ArenaCard:
		return (node as ArenaCard).body.global_position
	return node.global_position


## Where the middle of [param node] is in the view.
func point_of(node: Node3D) -> Vector2:
	return camera.unproject_position(heart_of(node))


## The part of the view that [param node] covers.
func rect_of(node: Node3D) -> Rect2:
	var middle := heart_of(node)
	var size := Vector2(0.9, 1.2)
	if node is ArenaCard:
		size = ArenaCard.SIZES[(node as ArenaCard).look] * node.scale.x
	var right := camera.global_basis.x * size.x / 2.0
	var up := camera.global_basis.y * size.y / 2.0
	var low := camera.unproject_position(middle - right - up)
	var rect := Rect2(low, Vector2.ZERO)
	return rect.expand(camera.unproject_position(middle + right + up))
