extends Control
## The deck builder with a made-up answer from the server: the Fire starter owned and saved, and a draft that breaks
## the rules open for editing.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/DeckBuilderHarness/DeckBuilderHarness.tscn
## One screenshot, then quit:
##   DISPLAY=:0 godot --path clients/godot/src --resolution 1280x800 res://Dev/DeckBuilderHarness/DeckBuilderHarness.tscn -- --out=/tmp/decks.png

const _PANEL := preload("res://Game/UI/CardDecks/DeckBuilderPanel.tscn")
const _FIRE_STARTER := { 1: 24, 14: 2, 74: 2, 92: 2, 98: 2, 102: 2, 104: 2, 67: 2, 71: 2, 75: 2, 76: 2, 77: 2, 81: 2, 83: 2, 99: 2, 78: 2, 79: 2, 82: 2, 80: 2 }
## Five Cinder Bolts, two Inferno Wurms nobody owns, and too few cards.
const _DRAFT := {1: 12, 14: 5, 74: 2, 89: 2}


func _ready() -> void:
	var background := ColorRect.new()
	background.color = Color(0.07, 0.07, 0.08)
	background.set_anchors_preset(Control.PRESET_FULL_RECT)
	add_child(background)

	var panel: Control = _PANEL.instantiate()
	panel.position = Vector2(20, 20)
	panel.size = Vector2(1240, 760)
	add_child(panel)

	var answer := CardDecksSMSG.new()
	answer.MaxDecks = 10
	answer.Rating = 1016
	answer.Wins = 4
	answer.Losses = 1
	var owned: Dictionary[int, int] = {}
	for card in _FIRE_STARTER:
		owned[card] = _FIRE_STARTER[card]
	owned[97] = 1
	answer.Owned = owned
	answer.Decks.append(_deck(1, "Fire Starter", _FIRE_STARTER, true))
	answer.Decks.append(_deck(2, "Big fire", _DRAFT, false))
	panel.show_decks(answer)
	# As if the player picked the draft.
	panel._deck_picker.select(2)
	panel._on_deck_picked(2)

	var out := _arg("out")
	if out != "":
		await get_tree().create_timer(1.5).timeout
		get_viewport().get_texture().get_image().save_png(out)
		print("[deck-builder-harness] wrote ", out)
		get_tree().quit()


func _deck(deck_id: int, deck_name: String, cards: Dictionary, playable: bool) -> CardDeck:
	var deck := CardDeck.new()
	deck.DeckId = deck_id
	deck.Name = deck_name
	var copies: Dictionary[int, int] = {}
	for card in cards:
		copies[card] = cards[card]
	deck.Cards = copies
	deck.Legal = playable
	deck.Owned = playable
	return deck


func _arg(key: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return ""
