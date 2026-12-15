extends Control
## A challenge from Anna in the invitation tray, already accepted, so the deck picker asks which deck to play.
## One deck is playable, one is a draft and one names cards the master does not own.
##
## One screenshot, then quit:
##   DISPLAY=:0 godot --path clients/godot/src --resolution 1280x800 res://Dev/CardChallengeHarness/CardChallengeHarness.tscn -- --out=/tmp/challenge.png

const _TRAY := preload("res://Game/UI/Invitation/InvitationTray.tscn")


func _ready() -> void:
	var background := ColorRect.new()
	background.color = Color(0.25, 0.32, 0.22)
	background.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	add_child(background)

	var tray: InvitationTray = _TRAY.instantiate()
	add_child(tray)
	var challenges := CardChallenges.new()
	add_child(challenges)
	challenges.set_anchors_and_offsets_preset(Control.PRESET_CENTER)
	challenges.grow_horizontal = Control.GROW_DIRECTION_BOTH
	challenges.grow_vertical = Control.GROW_DIRECTION_BOTH
	challenges.invitations = tray

	var challenge := CardMatchChallengeSMSG.new()
	challenge.MatchId = 7
	challenge.ChallengerName = "Anna"
	challenge.ChallengerRating = 1048
	challenges._on_challenged(challenge)

	var decks := CardDecksSMSG.new()
	decks.Decks.append(_deck(1, "Fire Starter", true, true))
	decks.Decks.append(_deck(2, "Big fire", false, true))
	decks.Decks.append(_deck(3, "Borrowed water", true, false))
	challenges._answer(challenge, Time.get_ticks_msec() - 8000)
	challenges._on_decks(decks)

	var out := _arg("out")
	if out != "":
		await get_tree().create_timer(1.5).timeout
		get_viewport().get_texture().get_image().save_png(out)
		print("[card-challenge-harness] wrote ", out)
		get_tree().quit()


func _deck(deck_id: int, deck_name: String, legal: bool, owned: bool) -> CardDeck:
	var deck := CardDeck.new()
	deck.DeckId = deck_id
	deck.Name = deck_name
	deck.Legal = legal
	deck.Owned = owned
	return deck


func _arg(key: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return ""
