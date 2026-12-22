class_name ArenaDirector
extends Node

## Plays what happened between two views of a match. The server only sends how things stand after a move, so the
## events are read out of the difference. Views that arrive meanwhile wait their turn, and the more of them wait the
## faster it plays.

## The table shows the last view, and nothing but resting cards is left on it.
signal settled

const _INVOKE_SECONDS := 0.42
const _LAND_SECONDS := 0.36
const _BOLT_SECONDS := 0.34
const _BURN_SECONDS := 0.6
const _DISCARD_SECONDS := 0.4
const _DRAW_PAUSE := 0.09
const _BEAT := 0.12
const _HURRY_PER_VIEW := 0.7
## A blow of this much shakes the board and frightens the blob.
const _HEAVY_BLOW := 4

const _HURT := Color(1.0, 0.42, 0.34)
const _HEALED := Color(0.5, 1.0, 0.55)
const _BANISHED := Color(0.62, 0.3, 1.0)
const _SOUL := Color(0.75, 0.85, 1.0)
const _STEEL := Color(1.0, 0.82, 0.5)

@export var arena: CardArena

var _shown: CardMatchViewSMSG
var _waiting: Array[CardMatchViewSMSG] = []
var _is_playing := false
var _pace := 1.0

## What the step from the old view to the new one still has to explain, by seat: rules ids that came to a grave or to
## the banished cards, and that left a grave.
var _buried: Array[Array] = [[], []]
var _banished: Array[Array] = [[], []]
var _dug_up: Array[Array] = [[], []]
var _arrived: Array[CardFieldCard] = []


func is_settled() -> bool:
	return not _is_playing


func show_view(view: CardMatchViewSMSG) -> void:
	_waiting.append(view)
	if not _is_playing:
		_play_waiting()


func _play_waiting() -> void:
	_is_playing = true
	while not _waiting.is_empty():
		var next: CardMatchViewSMSG = _waiting.pop_front()
		_pace = 1.0 + _HURRY_PER_VIEW * _waiting.size()
		if _shown == null or _shown.MatchId != next.MatchId:
			arena.deal(next)
		else:
			await _play(_shown, next)
		_shown = next
	_is_playing = false
	settled.emit()


func _play(old: CardMatchViewSMSG, new: CardMatchViewSMSG) -> void:
	_read_changes(old, new)
	await _resolve_chain(old, new)
	if not old.Attackers.is_empty() and new.Attackers.is_empty():
		await _clash(old, new)
	_show_losses(new)
	await _remove_dead(new)
	await _play_cards(new)
	await _settle_hands(new)
	_show_losses(new)
	arena.lay_out(new, CardArena.guards_of(new), new.Attackers)
	if old.Attackers.is_empty() and not new.Attackers.is_empty():
		arena.master_of(new.ActiveSeat).strike()
	if old.ActiveSeat != new.ActiveSeat:
		arena.blob.wake()
		arena.fx.wave(Vector3.ZERO, Color(UiStyle.ACCENT, 0.6), 2.2, 0.8)


func _read_changes(old: CardMatchViewSMSG, new: CardMatchViewSMSG) -> void:
	for seat in 2:
		_buried[seat] = _gone_from(new.Masters[seat].Grave, old.Masters[seat].Grave)
		_dug_up[seat] = _gone_from(old.Masters[seat].Grave, new.Masters[seat].Grave)
		_banished[seat] = _gone_from(new.Masters[seat].Banished, old.Masters[seat].Banished)
	_arrived.clear()
	for field_card in new.Field:
		if not arena.field.has(field_card.Id):
			_arrived.append(field_card)


## What of [param before] is missing in [param after]; both may hold a card several times.
static func _gone_from(before: Array, after: Array) -> Array:
	var gone := before.duplicate()
	for rules_id in after:
		gone.erase(rules_id)
	return gone


static func _take(from: Array, rules_id: int) -> bool:
	var at := from.find(rules_id)
	if at >= 0:
		from.remove_at(at)
	return at >= 0


## A tween, not a timer: it ends with this node.
func _wait(seconds: float) -> void:
	var pause := create_tween()
	pause.tween_interval(seconds / _pace)
	await pause.finished


# --- The chain ------------------------------------------------------------------------------------------------------


func _resolve_chain(old: CardMatchViewSMSG, new: CardMatchViewSMSG) -> void:
	var still_there := {}
	for spell in new.Chain:
		still_there[spell.Id] = true
	var countered := {}
	for i in range(old.Chain.size() - 1, -1, -1):
		var spell: CardChainSpell = old.Chain[i]
		if still_there.has(spell.Id) or not arena.chain.has(spell.Id):
			continue
		var card := arena.chain[spell.Id]
		arena.chain.erase(spell.Id)
		var place := _arrival(spell.CardRulesId, spell.Seat) if spell.Ability < 0 else null
		if place != null:
			_enter_field(card, place, new)
			await _wait(_LAND_SECONDS)
			continue
		if not countered.has(spell.Id):
			if spell.Target.Kind == "spell":
				countered[spell.Target.Id] = true
			await _strike_with(card, spell, new)
		_retire_spell(card, spell)
		await _remove_dead(new)
		await _wait(_BEAT)


func _arrival(rules_id: int, seat: int) -> CardFieldCard:
	for field_card in _arrived:
		if field_card.CardRulesId == rules_id and field_card.Seat == seat:
			_arrived.erase(field_card)
			return field_card
	return null


func _strike_with(card: ArenaCard, spell: CardChainSpell, new: CardMatchViewSMSG) -> void:
	var color := card.element_color()
	arena.master_of(spell.Seat).cast()
	card.flash(color.lightened(0.4), 0.9)
	var target := arena.node_of(spell.Target)
	if target == null:
		arena.fx.burst(card.global_position, color, 1.0)
		arena.fx.wave(Vector3.ZERO, color, 6.0, 0.6)
		await _wait(_BEAT)
		_show_losses(new)
		await _wait(_BEAT * 2.0)
		return
	await arena.fx.bolt(card.global_position, arena.heart_of(target), color, _BOLT_SECONDS / _pace).finished
	arena.fx.burst(arena.heart_of(target), color, 1.3)
	arena.fx.wave(target.global_position, color, 1.3)
	arena.fx.shake(1.0)
	if target is ArenaCard:
		(target as ArenaCard).flash(color, 0.9)
	_show_losses(new)
	await _wait(_BEAT * 2.0)


## An ability has no card of its own: its copy just fades.
func _retire_spell(card: ArenaCard, spell: CardChainSpell) -> void:
	if spell.Ability >= 0:
		card.burn_away(card.element_color(), _BURN_SECONDS * 0.6)
	else:
		_put_away(card, spell.Seat)


# --- Battle ---------------------------------------------------------------------------------------------------------


func _clash(old: CardMatchViewSMSG, new: CardMatchViewSMSG) -> void:
	var guards_of := CardArena.guards_of(old)
	var attack_of := {}
	for field_card in old.Field:
		attack_of[field_card.Id] = field_card.Attack
	var free_attackers := old.Attackers.filter(func(id: int) -> bool: return arena.field.has(id) and not guards_of.has(id))
	for attacker: int in old.Attackers:
		var card: ArenaCard = arena.field.get(attacker)
		if card == null:
			continue
		if attacker in free_attackers:
			var is_last: bool = attacker == free_attackers.back()
			_ram_master(card, attack_of[attacker], is_last, new)
		else:
			var guards: Array = guards_of[attacker].filter(func(id: int) -> bool: return arena.field.has(id))
			if guards.is_empty():
				continue
			_ram_guards(card, guards, attack_of, new)
		await _wait(0.46)
	await _wait(0.22)


func _ram_master(card: ArenaCard, attack: int, is_last: bool, new: CardMatchViewSMSG) -> void:
	var seat := 1 - card.seat
	var master := arena.master_of(seat)
	var final_health: int = new.Masters[seat].Health
	card.charge(master.heart(), func() -> void:
		var health := final_health if is_last else maxi(final_health, master.health - attack)
		_blow(master.heart(), card.element_color(), attack)
		_change_master(seat, health), _pace)


func _ram_guards(card: ArenaCard, guards: Array, attack_of: Dictionary, new: CardMatchViewSMSG) -> void:
	var first := arena.field[guards[0]]
	card.charge(first.global_position, func() -> void:
		var struck_back := 0
		for guard: int in guards:
			var guard_card := arena.field[guard]
			guard_card.flinch(card.global_position)
			_show_loss(guard, attack_of[card.id], new)
			struck_back += attack_of[guard]
		_show_loss(card.id, struck_back, new)
		_blow((card.global_position + first.global_position) / 2.0, _STEEL, attack_of[card.id]), _pace)


func _blow(at: Vector3, color: Color, power: int) -> void:
	var share := clampf(power / 4.0, 0.5, 2.0)
	arena.fx.burst(at + Vector3.UP * 0.15, color, share)
	arena.fx.wave(at, color, 0.9 + 0.5 * share)
	arena.fx.shake(share)
	if power >= _HEAVY_BLOW:
		arena.blob.startle()


# --- Health ---------------------------------------------------------------------------------------------------------


## Every health that is not yet as [param new] has it. A card that died keeps its numbers until it burns.
func _show_losses(new: CardMatchViewSMSG) -> void:
	for field_card in new.Field:
		var card: ArenaCard = arena.field.get(field_card.Id)
		if card == null or not CardArena.is_bestia(field_card.CardRulesId):
			continue
		var change: int = field_card.Health - card.shown_health()
		# A buff changes the attack too and is no healing.
		if change < 0:
			card.flinch(card.global_position + Vector3(0.0, 1.0, 0.3))
			_number(card.home(), change)
		card.show_strength(field_card.Attack, field_card.Health)
	for seat in 2:
		_change_master(seat, new.Masters[seat].Health)


## [param blow] is what a dying card was hit with; a surviving one shows what it lost.
func _show_loss(id: int, blow: int, new: CardMatchViewSMSG) -> void:
	var card := arena.field[id]
	for field_card in new.Field:
		if field_card.Id == id:
			var change: int = field_card.Health - card.shown_health()
			if change < 0:
				_number(card.home(), change)
			card.show_strength(field_card.Attack, field_card.Health)
			return
	if blow > 0:
		_number(card.home(), -blow)


func _change_master(seat: int, health: int) -> void:
	var master := arena.master_of(seat)
	if master.health == health:
		return
	_number(master.medallion.global_position + Vector3(0.75, 0.0, -0.2), health - master.health)
	master.take_change(health)


func _number(at: Vector3, change: int) -> void:
	arena.fx.number(at + Vector3.UP * 0.35, "%+d" % change, _HURT if change < 0 else _HEALED)


# --- Cards that leave the field -------------------------------------------------------------------------------------


func _remove_dead(new: CardMatchViewSMSG) -> void:
	var living := {}
	for field_card in new.Field:
		living[field_card.Id] = true
	var is_any_dead := false
	for id: int in arena.field.keys():
		if living.has(id):
			continue
		var card := arena.field[id]
		arena.field.erase(id)
		is_any_dead = true
		if _take(_banished[card.seat], card.rules_id) or _take(_banished[1 - card.seat], card.rules_id):
			_banish(card, card.seat)
		elif _buried[card.seat].has(card.rules_id):
			_burn_to_grave(card, card.seat)
		elif _buried[1 - card.seat].has(card.rules_id):
			_burn_to_grave(card, 1 - card.seat)
		elif not _return_to_hand(card, new):
			card.burn_away(card.element_color(), _BURN_SECONDS)
		await _wait(0.07)
	if is_any_dead:
		await _wait(_BURN_SECONDS * 0.8)


## The card burns where it lies and a wisp of it goes to the grave.
func _burn_to_grave(card: ArenaCard, seat: int) -> void:
	_take(_buried[seat], card.rules_id)
	var rules_id := card.rules_id
	var grave := arena.graves[arena.half_of(seat)]
	card.burn_away(card.element_color(), _BURN_SECONDS / _pace)
	arena.fx.bolt(card.global_position, grave.landing(), _SOUL, _BURN_SECONDS / _pace).finished.connect(func() -> void:
		grave.add_card(rules_id))


## A card without a fight in it, such as a spent spell, flies to the grave or falls into the rift.
func _put_away(card: ArenaCard, seat: int) -> void:
	var rules_id := card.rules_id
	if _take(_banished[seat], rules_id):
		_banish(card, seat)
		return
	if not _take(_buried[seat], rules_id):
		card.burn_away(card.element_color(), _BURN_SECONDS)
		return
	var grave := arena.graves[arena.half_of(seat)]
	card.leave()
	card.fly(grave.landing(), grave.facing(), 1.0, _DISCARD_SECONDS / _pace, 0.6).finished.connect(func() -> void:
		grave.add_card(rules_id)
		card.queue_free())


func _banish(card: ArenaCard, seat: int) -> void:
	var rift := arena.rifts[arena.half_of(seat)]
	rift.pull(_BURN_SECONDS / _pace)
	rift.count += 1
	var facing := Quaternion(Vector3.UP, 1.2) * ArenaCard.LYING
	card.burn_away(_BANISHED, _BURN_SECONDS * 1.2 / _pace)
	card.fly(rift.global_position, facing, 0.12, _BURN_SECONDS / _pace, 0.7)


func _return_to_hand(card: ArenaCard, new: CardMatchViewSMSG) -> bool:
	if card.seat != arena.own_seat:
		if arena.opponent_hand.size() >= new.Masters[card.seat].HandSize:
			return false
		card.lift_off()
		arena.opponent_hand.append(card)
		return true
	for hand_card in new.Hand:
		if hand_card.CardRulesId == card.rules_id and not arena.hand.has(hand_card.Position):
			card.lift_off()
			arena.hand[hand_card.Position] = card
			return true
	return false


# --- Cards that are played ------------------------------------------------------------------------------------------


## What went onto the chain, and what came to the field without it: a Wellspring, or a Bestia an ability made.
func _play_cards(new: CardMatchViewSMSG) -> void:
	var is_any_new := false
	for spell in new.Chain:
		if arena.chain.has(spell.Id):
			continue
		var card: ArenaCard = null
		if spell.Ability >= 0:
			card = arena.make_card(spell.CardRulesId, ArenaCard.Look.FULL, spell.Seat)
			var source: ArenaCard = arena.field.get(spell.Source)
			if source != null:
				source.flash(source.element_color(), 0.8)
				card.start_from(source.global_position, source.quaternion, 0.8)
		else:
			card = _from_hand(spell.CardRulesId, spell.Seat, new)
		arena.chain[spell.Id] = card
		# Printed now, so that it is there when the card lands.
		arena.printer.field(spell.CardRulesId, CardKeywords.printed(spell.CardRulesId))
		arena.master_of(spell.Seat).cast()
		is_any_new = true
	if is_any_new:
		arena.place(new, CardArena.guards_of(new), new.Attackers)
		for spell in new.Chain:
			arena.chain[spell.Id].fly_home(_INVOKE_SECONDS / _pace, 0.5)
		await _wait(_INVOKE_SECONDS)

	for field_card: CardFieldCard in _arrived.duplicate():
		if _was_played(field_card, new):
			_enter_field(_from_hand(field_card.CardRulesId, field_card.Seat, new), field_card, new)
		else:
			_appear(field_card, new)
		await _wait(_LAND_SECONDS * 0.6)
	_arrived.clear()


func _was_played(field_card: CardFieldCard, new: CardMatchViewSMSG) -> bool:
	for move in new.Moves:
		if move.Seat == field_card.Seat and move.CardRulesId == field_card.CardRulesId and move.Kind == "play_wellspring":
			return true
	return false


## The card of the hand that was played. The opponent's is turned face up.
func _from_hand(rules_id: int, seat: int, new: CardMatchViewSMSG) -> ArenaCard:
	if seat == arena.own_seat:
		var still_held := {}
		for hand_card in new.Hand:
			still_held[hand_card.Position] = true
		for hand_position: int in arena.hand.keys():
			if arena.hand[hand_position].rules_id == rules_id and not still_held.has(hand_position):
				var card := arena.hand[hand_position]
				arena.hand.erase(hand_position)
				return card
	elif not arena.opponent_hand.is_empty():
		@warning_ignore("integer_division")
		var card: ArenaCard = arena.opponent_hand.pop_at(arena.opponent_hand.size() / 2)
		card.reveal(rules_id)
		return card
	var stranger := arena.make_card(rules_id, ArenaCard.Look.FULL, seat)
	var deck := arena.decks[arena.half_of(seat)]
	stranger.start_from(deck.landing(), deck.facing(), 1.0)
	return stranger


func _enter_field(card: ArenaCard, field_card: CardFieldCard, new: CardMatchViewSMSG) -> void:
	arena.field[field_card.Id] = card
	card.change_look(ArenaCard.Look.FIELD)
	arena.place(new, CardArena.guards_of(new), new.Attackers)
	arena.dress_field_card(field_card, new)
	card.flash(card.element_color(), 0.8)
	card.fly_home(_LAND_SECONDS / _pace, 0.35).finished.connect(func() -> void:
		arena.fx.wave(card.global_position, card.element_color(), 1.5)
		if CardArena.is_bestia(field_card.CardRulesId) and not card.is_flying:
			arena.fx.shake(clampf(field_card.Attack / 4.0, 0.3, 1.5)))


## Out of nothing: a Bestia another card made.
func _appear(field_card: CardFieldCard, new: CardMatchViewSMSG) -> void:
	var card := arena.make_card(field_card.CardRulesId, ArenaCard.Look.FIELD, field_card.Seat)
	arena.field[field_card.Id] = card
	arena.place(new, CardArena.guards_of(new), new.Attackers)
	arena.dress_field_card(field_card, new)
	card.settle()
	card.scale = Vector3.ONE * 0.05
	arena.fx.burst(card.global_position, card.element_color(), 1.0)
	arena.fx.wave(card.global_position, card.element_color(), 1.5)


# --- Hands, decks and graves ----------------------------------------------------------------------------------------


func _settle_hands(new: CardMatchViewSMSG) -> void:
	var is_any_moved := false
	for seat in 2:
		var is_own := seat == arena.own_seat
		var thrown := _drop_own(new) if is_own else _drop_opponents(new)
		for card: ArenaCard in thrown:
			_throw_away(card, seat)
			await _wait(_DRAW_PAUSE)
		var drawn := _draw_own(new) if is_own else _draw_opponents(new)
		for i in drawn:
			is_any_moved = true
			if is_own:
				_draw_next_own(new)
			else:
				_draw_next_opponents()
			await _wait(_DRAW_PAUSE)
		await _show_other_burials(seat)
		is_any_moved = is_any_moved or not thrown.is_empty()
	if is_any_moved:
		await _wait(0.2)


func _drop_own(new: CardMatchViewSMSG) -> Array[ArenaCard]:
	var held := {}
	for hand_card in new.Hand:
		held[hand_card.Position] = true
	var dropped: Array[ArenaCard] = []
	for hand_position: int in arena.hand.keys():
		if not held.has(hand_position):
			dropped.append(arena.hand[hand_position])
			arena.hand.erase(hand_position)
	return dropped


func _drop_opponents(new: CardMatchViewSMSG) -> Array[ArenaCard]:
	var dropped: Array[ArenaCard] = []
	var seat := 1 - arena.own_seat
	while arena.opponent_hand.size() > new.Masters[seat].HandSize:
		var card: ArenaCard = arena.opponent_hand.pop_back()
		if not _buried[seat].is_empty():
			card.reveal(_buried[seat][0])
		dropped.append(card)
	return dropped


## To the grave if it turned up there; a hand that is taken back goes into the deck.
func _throw_away(card: ArenaCard, seat: int) -> void:
	if _buried[seat].has(card.rules_id) or _banished[seat].has(card.rules_id):
		_put_away(card, seat)
		return
	var deck := arena.decks[arena.half_of(seat)]
	card.leave()
	card.fly(deck.landing(), deck.facing(), 1.0, _DISCARD_SECONDS / _pace, 0.5).finished.connect(card.queue_free)


func _draw_own(new: CardMatchViewSMSG) -> int:
	return new.Hand.size() - arena.hand.size()


func _draw_opponents(new: CardMatchViewSMSG) -> int:
	return new.Masters[1 - arena.own_seat].HandSize - arena.opponent_hand.size()


func _draw_next_own(new: CardMatchViewSMSG) -> void:
	for hand_card in new.Hand:
		if not arena.hand.has(hand_card.Position):
			var card := arena.make_card(hand_card.CardRulesId, ArenaCard.Look.FULL, arena.own_seat)
			arena.hand[hand_card.Position] = card
			_start_draw(card, _take(_dug_up[arena.own_seat], hand_card.CardRulesId))
			arena.place_hand(new)
			card.fly_home(0.45 / _pace, 0.5)
			return


func _draw_next_opponents() -> void:
	var seat := 1 - arena.own_seat
	var card := arena.make_card(0, ArenaCard.Look.FULL, seat)
	arena.opponent_hand.append(card)
	_start_draw(card, not _dug_up[seat].is_empty() and _take(_dug_up[seat], _dug_up[seat][0]))
	arena.place_opponent_hand()
	card.fly_home(0.45 / _pace, 0.5)


func _start_draw(card: ArenaCard, is_from_grave: bool) -> void:
	var half := arena.half_of(card.seat)
	var pile := arena.graves[half] if is_from_grave else arena.decks[half]
	card.start_from(pile.landing(), pile.facing(), 1.0)
	pile.remove_card()


## Cards that turned up in the grave from nowhere fell off the deck; banished ones came out of the grave.
func _show_other_burials(seat: int) -> void:
	var half := arena.half_of(seat)
	for rules_id: int in _buried[seat].duplicate():
		var card := arena.make_card(rules_id, ArenaCard.Look.FULL, seat)
		card.start_from(arena.decks[half].landing(), arena.decks[half].facing(), 1.0)
		arena.decks[half].remove_card()
		_put_away(card, seat)
		await _wait(_DRAW_PAUSE * 1.5)
	for rules_id: int in _banished[seat].duplicate():
		_take(_banished[seat], rules_id)
		var card := arena.make_card(rules_id, ArenaCard.Look.FULL, seat)
		card.start_from(arena.graves[half].landing(), arena.graves[half].facing(), 1.0)
		_banish(card, seat)
		await _wait(_DRAW_PAUSE * 1.5)
