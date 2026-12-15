class_name CardChallenges
extends PanelContainer

## Challenging a master to a card match, and answering a challenge. Both need a deck, so both end in this deck
## picker: the context menu opens it to challenge, and the Accept of a challenge in the invitation tray opens it to
## answer. It stands in the group [code]card_challenges[/code] for the context menu to find.
##
## Only playable decks can be picked: the rules allow them and the master owns every card. The master may name a
## default deck, kept on this client only: a challenge is then accepted with it right away, and the picker opens only
## without one. Otherwise the deck played last is picked first.

## The master has no playable deck and wants to build one.
signal deck_builder_requested

const GROUP := &"card_challenges"
const _INVITATION := &"card_match"
## How long a challenge stands on the server.
const _CHALLENGE_SECONDS := 30.0
## The tray prompt runs out first and declines, so a Yes always leaves a few seconds to pick a deck.
const _PROMPT_SECONDS := 25.0
## Default decks, one per master: deck ids are unique across masters, so the set needs no master key.
const _DEFAULTS_FILE := "user://card_decks.cfg"

var invitations: InvitationTray

var _decks: CardDecksSMSG
var _last_deck_id := 0

## The master to challenge, or the challenge to answer; the other one is 0.
var _target_entity_id := 0
var _match_id := 0
var _answer_until_ms := 0
var _default_deck_ids := {}

var _title: Label
var _deck_list: ItemList
var _hint: Label
var _countdown: ProgressBar
var _make_default: CheckBox
var _confirm: Button
var _build_deck: Button


func _ready() -> void:
	add_to_group(GROUP)
	add_to_group("world_blocking_ui")
	visible = false
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 8, 14, UiStyle.ACCENT, 1))
	custom_minimum_size = Vector2(340, 0)
	_load_defaults()
	_build()
	ConnectionManager.card_decks_received.connect(_on_decks)
	ConnectionManager.card_match_challenge_received.connect(_on_challenged)
	ConnectionManager.card_match_view_received.connect(_on_match_started)
	set_process(false)


func _process(_delta: float) -> void:
	var left_ms := _answer_until_ms - Time.get_ticks_msec()
	if left_ms <= 0:
		_close()
		return
	_countdown.value = left_ms


## Opens the picker to challenge the master behind [param entity_id].
func challenge(entity_id: int, master_name: String) -> void:
	_target_entity_id = entity_id
	_match_id = 0
	_title.text = tr("CARD_CHALLENGE_TITLE").format({"name": master_name})
	_confirm.text = tr("CARD_CHALLENGE_SEND")
	_countdown.visible = false
	set_process(false)
	_open()


func _on_challenged(challenge: CardMatchChallengeSMSG) -> void:
	if invitations == null:
		return
	var text := tr("CARD_CHALLENGE_INVITE").format({"name": challenge.ChallengerName, "rating": challenge.ChallengerRating})
	var received_ms := Time.get_ticks_msec()
	var decline := func() -> void: _send_answer(challenge.MatchId, false, 0)
	invitations.offer(_INVITATION, text, _PROMPT_SECONDS, func(accepted: bool) -> void:
		if accepted:
			_answer(challenge, received_ms)
		else:
			decline.call(), decline)
	# Fresh decks for the Yes: the default deck must still be playable.
	if ConnectionManager.is_ready_to_send():
		ConnectionManager.get_card_decks()


## With a playable default deck the Yes accepts at once; without one it opens the picker.
func _answer(challenge: CardMatchChallengeSMSG, received_ms: int) -> void:
	var default_deck := _default_deck()
	if default_deck != 0:
		_last_deck_id = default_deck
		_send_answer(challenge.MatchId, true, default_deck)
		return
	_target_entity_id = 0
	_match_id = challenge.MatchId
	_answer_until_ms = received_ms + int(_CHALLENGE_SECONDS * 1000)
	_title.text = tr("CARD_CHALLENGE_ACCEPT_TITLE").format({"name": challenge.ChallengerName})
	_confirm.text = tr("CARD_CHALLENGE_PLAY")
	_countdown.max_value = maxi(1, _answer_until_ms - Time.get_ticks_msec())
	_countdown.value = _countdown.max_value
	_countdown.visible = true
	set_process(true)
	_open()


func _on_match_started(_view: CardMatchViewSMSG) -> void:
	if invitations != null:
		invitations.withdraw(_INVITATION)
	visible = false
	set_process(false)


func _open() -> void:
	visible = true
	_fill()
	if ConnectionManager.is_ready_to_send():
		ConnectionManager.get_card_decks()


func _on_decks(decks: CardDecksSMSG) -> void:
	_decks = decks
	if visible:
		_fill()


func _build() -> void:
	var rows := UiStyle.vbox(8)
	add_child(rows)
	_title = UiStyle.label("", 16, UiStyle.ACCENT)
	rows.add_child(_title)
	rows.add_child(UiStyle.label(tr("CARD_CHALLENGE_PICK_DECK"), 13, UiStyle.MUTED))

	_deck_list = ItemList.new()
	_deck_list.custom_minimum_size = Vector2(0, 160)
	_deck_list.item_selected.connect(func(_index: int) -> void: _update_confirm())
	_deck_list.item_selected.connect(func(_index: int) -> void: _make_default.button_pressed = _default_deck_ids.has(_picked_deck_id()))
	_deck_list.item_activated.connect(func(_index: int) -> void: _on_confirm())
	rows.add_child(_deck_list)

	_hint = UiStyle.label("", 13, UiStyle.MUTED)
	_hint.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	rows.add_child(_hint)
	_make_default = CheckBox.new()
	_make_default.text = tr("CARD_CHALLENGE_MAKE_DEFAULT")
	_make_default.tooltip_text = tr("CARD_CHALLENGE_MAKE_DEFAULT_TOOLTIP")
	rows.add_child(_make_default)
	_countdown = UiStyle.bar(UiStyle.ACCENT, 3)
	rows.add_child(_countdown)

	var buttons := UiStyle.hbox(8)
	buttons.alignment = BoxContainer.ALIGNMENT_END
	rows.add_child(buttons)
	_build_deck = Button.new()
	_build_deck.text = tr("CARD_CHALLENGE_OPEN_DECKS")
	_build_deck.pressed.connect(func() -> void:
		_cancel()
		deck_builder_requested.emit())
	buttons.add_child(_build_deck)
	var cancel := Button.new()
	cancel.text = tr("CARD_CHALLENGE_CANCEL")
	cancel.pressed.connect(_cancel)
	buttons.add_child(cancel)
	_confirm = Button.new()
	_confirm.theme_type_variation = &"PrimaryButton"
	_confirm.pressed.connect(_on_confirm)
	buttons.add_child(_confirm)


## Lists every deck, the unplayable ones greyed out with the reason, and picks the one played last.
func _fill() -> void:
	_deck_list.clear()
	if _decks == null:
		_hint.text = tr("CARD_CHALLENGE_LOADING")
		_hint.visible = true
		_build_deck.visible = false
		_update_confirm()
		return
	var playable := 0
	for deck in _decks.Decks:
		var index := _deck_list.add_item(("★ " if _default_deck_ids.has(deck.DeckId) else "") + deck.Name)
		_deck_list.set_item_metadata(index, deck.DeckId)
		if not deck.Legal or not deck.Owned:
			var reason := tr("CARD_DECKS_DRAFT") if not deck.Legal else tr("CARD_CHALLENGE_NOT_OWNED")
			_deck_list.set_item_text(index, "%s  (%s)" % [deck.Name, reason])
			_deck_list.set_item_disabled(index, true)
			_deck_list.set_item_custom_fg_color(index, UiStyle.MUTED)
			_deck_list.set_item_tooltip(index, tr("CARD_CHALLENGE_DRAFT_TOOLTIP") if not deck.Legal else tr("CARD_CHALLENGE_MISSING_CARDS"))
			continue
		playable += 1
		var preferred: bool = _default_deck_ids.has(deck.DeckId) or (deck.DeckId == _last_deck_id and _default_deck() == 0)
		if preferred or _deck_list.get_selected_items().is_empty():
			_deck_list.select(index)
	_hint.text = tr("CARD_CHALLENGE_NO_DECK") if playable == 0 else ""
	_hint.visible = playable == 0
	_build_deck.visible = playable == 0
	_make_default.visible = playable > 0
	_make_default.button_pressed = _default_deck_ids.has(_picked_deck_id())
	_update_confirm()


func _update_confirm() -> void:
	_confirm.disabled = _picked_deck_id() == 0


func _picked_deck_id() -> int:
	var picked := _deck_list.get_selected_items()
	if picked.is_empty() or _deck_list.is_item_disabled(picked[0]):
		return 0
	return _deck_list.get_item_metadata(picked[0])


func _on_confirm() -> void:
	var deck_id := _picked_deck_id()
	if deck_id == 0 or not ConnectionManager.is_ready_to_send():
		return
	_last_deck_id = deck_id
	_remember_default(deck_id, _make_default.button_pressed)
	if _match_id != 0:
		_send_answer(_match_id, true, deck_id)
	elif _target_entity_id != 0:
		ConnectionManager.challenge_card_match(_target_entity_id, deck_id)
	_close()


## Cancelling an answer declines the challenge, so the challenger does not wait out the half minute.
func _cancel() -> void:
	if _match_id != 0:
		_send_answer(_match_id, false, 0)
	_close()


func _close() -> void:
	visible = false
	set_process(false)
	_match_id = 0
	_target_entity_id = 0


func _send_answer(match_id: int, accept: bool, deck_id: int) -> void:
	if ConnectionManager.is_ready_to_send():
		ConnectionManager.answer_card_match(match_id, accept, deck_id)


## The master's default deck if it is still playable, else 0.
func _default_deck() -> int:
	if _decks == null:
		return 0
	for deck in _decks.Decks:
		if _default_deck_ids.has(deck.DeckId) and deck.Legal and deck.Owned:
			return deck.DeckId
	return 0


## Makes [param deck_id] the default of its master, or takes the default away. Only the master's own decks are
## touched, so the defaults of other masters on this client stay.
func _remember_default(deck_id: int, is_default: bool) -> void:
	if _decks == null or _default_deck_ids.has(deck_id) == is_default:
		return
	for deck in _decks.Decks:
		_default_deck_ids.erase(deck.DeckId)
	if is_default:
		_default_deck_ids[deck_id] = true
	var file := ConfigFile.new()
	for id in _default_deck_ids:
		file.set_value("default", str(id), true)
	file.save(_DEFAULTS_FILE)


func _load_defaults() -> void:
	var file := ConfigFile.new()
	if file.load(_DEFAULTS_FILE) != OK or not file.has_section("default"):
		return
	for key in file.get_section_keys("default"):
		_default_deck_ids[int(key)] = true
