extends Control
## The card board with made-up views instead of a server: turn 6, Fire against Water, the first master's attack under
## way and a Cinder Bolt on the chain, waiting for this master to pick guards.
##
## [code]--pose=guarding[/code] places one guard and drags another, [code]--pose=ended[/code] shows the result, and
## [code]--pose=match[/code] plays a stretch of a match, one view a second.
##
## [code]--fps=1[/code] prints how fast it is drawn, for which [code]--disable-vsync[/code] goes before the scene.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/CardBoardHarness/CardBoardHarness.tscn -- --pose=match
## One screenshot after [code]--after=[/code] seconds, then quit:
##   godot --path clients/godot/src --resolution 1600x900 res://Dev/CardBoardHarness/CardBoardHarness.tscn -- --out=/tmp/board.png
## A picture every [code]--every=[/code] seconds while the match plays, as board_000.jpg and so on:
##   godot ... -- --pose=match --every=0.1 --out=/tmp/board.png

const _ME := 1
const _OPPONENT := 0
const _VIEW_EVERY_SEC := 1.5

@export var board: CardBoard

var _view: CardMatchViewSMSG
var _next_field_id := 1
var _next_spell_id := 1
var _is_over := false


func _ready() -> void:
	board.move_chosen.connect(func(kind: String, fields: Dictionary) -> void: print("[card-board-harness] move ", kind, " ", fields))
	board.seat_masters(null, null)
	_view = _first_view()
	board.show_view(_view)
	match _arg("pose"):
		"guarding":
			_pose_guarding()
		"ended":
			board.show_end(_end())
		"match":
			_play_match()
	if _arg("fps") != "":
		_print_speed()
	if _arg("out") != "":
		_take_pictures(_arg("out"))


func _print_speed() -> void:
	var table := board.viewport.get_viewport_rid()
	RenderingServer.viewport_set_measure_render_time(table, true)
	while true:
		await get_tree().create_timer(1.0).timeout
		print("[card-board-harness] %d fps, the table takes %.1f ms on the CPU and %.1f ms on the GPU, scripts %.1f ms" % [Engine.get_frames_per_second(),
				RenderingServer.viewport_get_measured_render_time_cpu(table), RenderingServer.viewport_get_measured_render_time_gpu(table),
				Performance.get_monitor(Performance.TIME_PROCESS) * 1000.0])


func _take_pictures(out: String) -> void:
	var every := float(_arg("every", "0"))
	if every <= 0.0:
		await get_tree().create_timer(float(_arg("after", "2.5"))).timeout
		get_viewport().get_texture().get_image().save_png(out)
		get_tree().quit()
		return
	var tasks: Array[int] = []
	while not _is_over:
		await get_tree().create_timer(every).timeout
		var picture := get_viewport().get_texture().get_image()
		var path := "%s_%03d.jpg" % [out.get_basename(), tasks.size()]
		tasks.append(WorkerThreadPool.add_task(func() -> void: picture.save_jpg(path)))
	for task in tasks:
		WorkerThreadPool.wait_for_task_completion(task)
	get_tree().quit()


# --- A stretch of a match -------------------------------------------------------------------------------------------


func _play_match() -> void:
	var steps: Array[Callable] = [
		_guards_are_sent, _bolt_resolves, _blows_fall, _my_turn_begins, _a_wellspring_comes, _a_spell_goes_up,
		_the_spell_resolves, _a_bestia_goes_up, _the_bestia_lands, _it_attacks, _it_comes_through,
		_bestias_are_banished_and_cards_fall,
	]
	await get_tree().create_timer(_VIEW_EVERY_SEC).timeout
	for step in steps:
		_view = _copy(_view)
		step.call()
		print("[card-board-harness] ", step.get_method())
		board.show_view(_view)
		await get_tree().create_timer(_VIEW_EVERY_SEC).timeout
	board.show_end(_end())
	await get_tree().create_timer(2.5).timeout
	_is_over = true


func _guards_are_sent() -> void:
	_view.Guards.append(_pair(_on_field(115), _on_field(76)))
	_wait_for("initiative", _ME)


func _bolt_resolves() -> void:
	_view.Chain.clear()
	_bury(_on_field(116))
	_view.Masters[_OPPONENT].Grave.append(14)


## The Hound dies on the Sentinel, the Drake comes through.
func _blows_fall() -> void:
	_field_card(_on_field(115)).Health -= 3
	_bury(_on_field(76))
	_view.Masters[_ME].Health -= 5
	_view.Attackers.clear()
	_view.Guards.clear()
	_view.Phase = "second_main"


func _my_turn_begins() -> void:
	_view.Turn = 7
	_view.ActiveSeat = _ME
	_view.Phase = "first_main"
	for card in _view.Field:
		if card.Seat == _ME:
			card.Exhausted = false
			card.Drowsy = false
	_draw_card(23)
	_view.Masters[_OPPONENT].DeckSize -= 1
	_view.Masters[_OPPONENT].HandSize += 1


func _a_wellspring_comes() -> void:
	_play_from_hand(2)
	_place(_ME, 2)
	_log(_ME, "play_wellspring", 2)


func _a_spell_goes_up() -> void:
	_play_from_hand(25)
	_invoke(_ME, 25, _on_field(88))
	_view.Masters[_ME].Mana = _mana({"water": 3})


func _the_spell_resolves() -> void:
	_view.Chain.clear()
	_field_card(_on_field(88)).Exhausted = true
	_view.Masters[_ME].Grave.append(25)


func _a_bestia_goes_up() -> void:
	_play_from_hand(21)
	_invoke(_ME, 21, 0)


func _the_bestia_lands() -> void:
	_view.Chain.clear()
	_place(_ME, 21)


func _it_attacks() -> void:
	_view.Phase = "attack"
	_view.Attackers.append(_on_field(21))


func _it_comes_through() -> void:
	_view.Attackers.clear()
	_view.Phase = "second_main"
	_field_card(_on_field(21)).Exhausted = true
	_view.Masters[_OPPONENT].Health -= 4


func _bestias_are_banished_and_cards_fall() -> void:
	var guardian := _on_field(81)
	_view.Field.erase(_field_card(guardian))
	_view.Masters[_OPPONENT].Banished.append(81)
	_view.Masters[_OPPONENT].Grave.append_array([1, 88])
	_view.Masters[_OPPONENT].DeckSize -= 2
	_view.Masters[_OPPONENT].Health = 0


# --- Making views ---------------------------------------------------------------------------------------------------


func _first_view() -> CardMatchViewSMSG:
	_view = CardMatchViewSMSG.new()
	_view.MatchId = 7
	_view.Seat = _ME
	_view.Turn = 6
	_view.ActiveSeat = _OPPONENT
	_view.Phase = "guard"
	_view.Masters.append(_master("Anna", 14, {"fire": 2}, 41, 3, [7, 74, 14], []))
	_view.Masters.append(_master("Bert", 17, {"water": 1}, 40, 5, [16, 23], [108]))

	for i in 4:
		_place(_OPPONENT, 1, i < 3)
	var hound := _place(_OPPONENT, 76, true)
	var drake := _place(_OPPONENT, 88, true)
	_place(_OPPONENT, 81)
	_place(_OPPONENT, 67)
	for i in 5:
		_place(_ME, 2, i < 1)
	_place(_ME, 115)
	_place(_ME, 116, false, false, 2)
	_place(_ME, 113, false, true)
	_place(_ME, 65)
	_view.Attackers.append(hound)
	_view.Attackers.append(drake)
	_invoke(_OPPONENT, 14, _on_field(116))
	for rules_id in [21, 25, 117, 2, 24]:
		_hold(rules_id)

	for move in [[_OPPONENT, "play_wellspring", 1], [_OPPONENT, "invoke", 88], [_OPPONENT, "attack", 0], [_OPPONENT, "invoke", 14]]:
		_log(move[0], move[1], move[2])
	_view.ClockMs.append(312000)
	_view.ClockMs.append(47000)
	_wait_for("guards", _ME)
	for card in _view.Field:
		if card.Seat == _ME and card.Attack > 0:
			for attacker in [hound, drake]:
				_view.Options.Guards.append(_pair(card.Id, attacker))
	return _view


## A view is shown for as long as the next one plays, so each step works on its own copy.
func _copy(view: CardMatchViewSMSG) -> CardMatchViewSMSG:
	var copy := CardMatchViewSMSG.new()
	for property in ["MatchId", "Seat", "Turn", "ActiveSeat", "Phase", "AwaitingKind", "AwaitingSeat", "ClockRunning"]:
		copy.set(property, view.get(property))
	for property in ["Attackers", "Guards", "Hand", "Chain", "ClockMs"]:
		copy.set(property, view.get(property).duplicate())
	for master in view.Masters:
		copy.Masters.append(_master(master.Name, master.Health, master.Mana, master.DeckSize, master.HandSize, master.Grave, master.Banished))
	for card in view.Field:
		var twin := CardFieldCard.new()
		for property in ["Id", "CardRulesId", "Seat", "Exhausted", "Drowsy", "Attack", "Health", "Venomed"]:
			twin.set(property, card.get(property))
		copy.Field.append(twin)
	return copy


func _wait_for(kind: String, seat: int) -> void:
	_view.AwaitingKind = kind
	_view.AwaitingSeat = seat
	_view.ClockRunning = seat


func _place(seat: int, rules_id: int, exhausted := false, drowsy := false, damage := 0) -> int:
	var card := CardFieldCard.new()
	card.Id = _next_field_id
	_next_field_id += 1
	card.CardRulesId = rules_id
	card.Seat = seat
	card.Exhausted = exhausted
	card.Drowsy = drowsy
	var rules := CardCatalog.card(rules_id)
	card.Attack = int(rules.get("attack", 0))
	card.Health = int(rules.get("health", 0)) - damage
	_view.Field.append(card)
	return card.Id


func _invoke(seat: int, rules_id: int, target: int) -> void:
	var spell := CardChainSpell.new()
	spell.Id = _next_spell_id
	_next_spell_id += 1
	spell.Seat = seat
	spell.CardRulesId = rules_id
	spell.Target.Kind = "bestia" if target != 0 else "none"
	spell.Target.Id = target
	_view.Chain.append(spell)
	_log(seat, "invoke", rules_id)


func _hold(rules_id: int) -> void:
	var hand_card := CardHandCard.new()
	hand_card.Position = 30 + _view.Hand.size() + _view.Turn
	hand_card.CardRulesId = rules_id
	_view.Hand.append(hand_card)


func _draw_card(rules_id: int) -> void:
	_hold(rules_id)
	_view.Masters[_ME].DeckSize -= 1


func _play_from_hand(rules_id: int) -> void:
	for hand_card in _view.Hand:
		if hand_card.CardRulesId == rules_id:
			_view.Hand.erase(hand_card)
			return


func _bury(id: int) -> void:
	var card := _field_card(id)
	_view.Field.erase(card)
	_view.Masters[card.Seat].Grave.append(card.CardRulesId)


func _log(seat: int, kind: String, rules_id: int) -> void:
	var move := CardMove.new()
	move.Seat = seat
	move.Kind = kind
	move.CardRulesId = rules_id
	_view.Moves.append(move)


func _field_card(id: int) -> CardFieldCard:
	for card in _view.Field:
		if card.Id == id:
			return card
	return null


func _on_field(rules_id: int) -> int:
	for card in _view.Field:
		if card.CardRulesId == rules_id:
			return card.Id
	return 0


func _pair(first: int, second: int) -> CardPair:
	var pair := CardPair.new()
	pair.First = first
	pair.Second = second
	return pair


func _master(master_name: String, health: int, mana: Dictionary, deck: int, hand: int, grave: Array, banished: Array) -> CardMatchMaster:
	var master := CardMatchMaster.new()
	master.Name = master_name
	master.Health = health
	master.Mana = _mana(mana)
	master.DeckSize = deck
	master.HandSize = hand
	for rules_id in grave:
		master.Grave.append(rules_id)
	for rules_id in banished:
		master.Banished.append(rules_id)
	return master


func _mana(amounts: Dictionary) -> Dictionary[String, int]:
	var pool: Dictionary[String, int] = {}
	for element in amounts:
		pool[element] = amounts[element]
	return pool


func _end() -> CardMatchEndSMSG:
	var end := CardMatchEndSMSG.new()
	end.Result = "won"
	end.Reason = "played_out"
	end.RatingBefore = 1000
	end.RatingAfter = 1016
	end.Wins = 4
	end.Losses = 1
	return end


## Coral Sentinel already guards the Blaze Hound, and Brine Serpent is being dragged onto the Volcano Drake.
func _pose_guarding() -> void:
	var hound := _on_field(76)
	var drake := _on_field(88)
	board._guard_plan[_on_field(115)] = hound
	board._show_prompt()
	board._replan()
	await get_tree().create_timer(1.0).timeout
	# The real pointer would move the beam and open hover previews in the screenshot.
	board.set_process_input(false)
	var field := board.arena.field
	var targets := [{"node": field[drake], "value": drake}, {"node": field[hound], "value": hound}]
	board._begin_aim(field[_on_field(116)], targets, func(_v) -> void: pass, Callable(), CardBoard._GUARD_BEAM)
	board._mouse = board._point_of(field[drake]) + Vector2(10, 20)


func _arg(key: String, otherwise := "") -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.split("=", true, 1)[1]
	return otherwise
