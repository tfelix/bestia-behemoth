extends Control
## The card board with a made-up view from the server: turn 6, Fire against Water, the first master's attack under
## way and a Cinder Bolt on the chain, waiting for this master to pick guards. [code]--pose=guarding[/code] places
## one guard and drags another; [code]--pose=ended[/code] shows the result screen.
##
## Interactive:
##   godot --path bestia-client/src res://Dev/CardBoardHarness/CardBoardHarness.tscn
## One screenshot, then quit:
##   DISPLAY=:0 godot --path bestia-client/src --resolution 1600x900 res://Dev/CardBoardHarness/CardBoardHarness.tscn -- --out=/tmp/board.png

const _ME := 1
const _OPPONENT := 0


func _ready() -> void:
	var world := ColorRect.new()
	world.color = Color(0.25, 0.32, 0.22)
	world.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	add_child(world)

	var board := CardBoard.new()
	add_child(board)
	board.move_chosen.connect(func(kind: String, fields: Dictionary) -> void: print("[card-board-harness] move ", kind, " ", fields))
	var view := _view()
	board.show_view(view)
	if _arg("pose") == "guarding":
		_pose_guarding(board, view)
	elif _arg("pose") == "ended":
		var end := CardMatchEndSMSG.new()
		end.Result = "won"
		end.Reason = "played_out"
		end.RatingBefore = 1000
		end.RatingAfter = 1016
		end.Wins = 4
		end.Losses = 1
		board.show_end(end)

	var out := _arg("out")
	if out != "":
		await get_tree().create_timer(1.5).timeout
		get_viewport().get_texture().get_image().save_png(out)
		print("[card-board-harness] wrote ", out)
		get_tree().quit()


func _view() -> CardMatchViewSMSG:
	var view := CardMatchViewSMSG.new()
	view.MatchId = 7
	view.Seat = _ME
	view.Turn = 6
	view.ActiveSeat = _OPPONENT
	view.Phase = "guard"
	view.AwaitingKind = "guards"
	view.AwaitingSeat = _ME
	view.Masters.append(_master("Anna", 14, {"fire": 2}, 41, 3, [7, 74, 14], []))
	view.Masters.append(_master("Bert", 17, {"water": 1}, 40, 5, [16, 23], [108]))

	var next_id := [1]
	var place := func(seat: int, rules_id: int, exhausted := false, drowsy := false, damage := 0) -> int:
		var card := CardFieldCard.new()
		card.Id = next_id[0]
		next_id[0] += 1
		card.CardRulesId = rules_id
		card.Seat = seat
		card.Exhausted = exhausted
		card.Drowsy = drowsy
		var rules := CardCatalog.card(rules_id)
		card.Attack = int(rules.get("attack", 0))
		card.Health = int(rules.get("health", 0)) - damage
		view.Field.append(card)
		return card.Id

	for i in 4:
		place.call(_OPPONENT, 1, i < 3)
	var hound: int = place.call(_OPPONENT, 76, true)
	var drake: int = place.call(_OPPONENT, 88, true)
	place.call(_OPPONENT, 81)
	place.call(_OPPONENT, 67)
	for i in 5:
		place.call(_ME, 2, i < 1)
	place.call(_ME, 115)
	place.call(_ME, 116, false, false, 2)
	place.call(_ME, 113, false, true)
	place.call(_ME, 65)
	view.Attackers.append(hound)
	view.Attackers.append(drake)
	for card in view.Field:
		if card.Seat == _ME and card.Attack > 0:
			for attacker in [hound, drake]:
				view.Options.Guards.append(_pair(card.Id, attacker))

	var bolt := CardChainSpell.new()
	bolt.Id = 1
	bolt.Seat = _OPPONENT
	bolt.CardRulesId = 14
	view.Chain.append(bolt)

	for rules_id in [21, 25, 117, 2, 24]:
		var hand_card := CardHandCard.new()
		hand_card.Position = 30 + view.Hand.size()
		hand_card.CardRulesId = rules_id
		view.Hand.append(hand_card)

	for move in [[_OPPONENT, "play_wellspring", 1], [_OPPONENT, "invoke", 88], [_OPPONENT, "attack", 0], [_OPPONENT, "invoke", 14]]:
		var logged := CardMove.new()
		logged.Seat = move[0]
		logged.Kind = move[1]
		logged.CardRulesId = move[2]
		view.Moves.append(logged)
	view.ClockMs.append(312000)
	view.ClockMs.append(47000)
	view.ClockRunning = _ME
	return view


## Coral Sentinel already guards the Blaze Hound, and Brine Serpent is being dragged onto the Volcano Drake.
func _pose_guarding(board: CardBoard, view: CardMatchViewSMSG) -> void:
	var hound: int = view.Attackers[0]
	var drake: int = view.Attackers[1]
	board._guard_plan[_id_of(view, 115)] = hound
	board._redraw()
	await get_tree().process_frame
	await get_tree().process_frame
	# The real pointer would move the beam and open hover previews in the screenshot.
	Input.warp_mouse(Vector2(1, 1))
	board.set_process_input(false)
	var serpent: BoardCard = board._field_cards[_id_of(view, 116)]
	var drake_card: BoardCard = board._field_cards[drake]
	board._begin_aim(serpent, [{"node": drake_card, "value": drake}, {"node": board._field_cards[hound], "value": hound}], func(_v) -> void: pass, Callable(), CardBoard._GUARD_BEAM)
	board._update_arrow(drake_card.get_global_rect().get_center() + Vector2(10, 20))


func _pair(first: int, second: int) -> CardPair:
	var pair := CardPair.new()
	pair.First = first
	pair.Second = second
	return pair


func _id_of(view: CardMatchViewSMSG, rules_id: int) -> int:
	for card in view.Field:
		if card.CardRulesId == rules_id and card.Seat == _ME:
			return card.Id
	return 0


func _master(master_name: String, health: int, mana: Dictionary, deck: int, hand: int, grave: Array, banished: Array) -> CardMatchMaster:
	var master := CardMatchMaster.new()
	master.Name = master_name
	master.Health = health
	var pool: Dictionary[String, int] = {}
	for element in mana:
		pool[element] = mana[element]
	master.Mana = pool
	master.DeckSize = deck
	master.HandSize = hand
	for rules_id in grave:
		master.Grave.append(rules_id)
	for rules_id in banished:
		master.Banished.append(rules_id)
	return master


func _arg(key: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.split("=", true, 1)[1]
	return ""
