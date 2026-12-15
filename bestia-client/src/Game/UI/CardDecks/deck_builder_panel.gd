class_name DeckBuilderPanel
extends PanelContainer

## Builds First Hunt decks from the cards the master owns: the collection on the left, the deck on the right. A
## click on a card adds a copy, a right click takes one out. A deck may be saved as a draft; the server says which
## decks can be played.
##
## The counts and warnings here are hints. The server checks the rules and the ownership again.
## Built in code, like [CardAlbumPanel].

const MIN_CARDS := 60
const MAX_COPIES := 4
const NAME_LENGTH := 32
const CELL_WIDTH := 116

const _ELEMENTS := ["fire", "water", "earth", "wind", "holy", "shadow", "normal"]
const _KINDS := ["bestia", "quick", "ritual", "relic", "sigil", "wellspring"]
const _RARITIES := ["COMMON", "UNCOMMON", "RARE", "ULTRA_RARE"]

## The last list the server sent; null until one arrives.
var _decks: CardDecksSMSG
## The deck being edited: 0 for a new one.
var _deck_id := 0
## Copies by rules card id.
var _cards: Dictionary[int, int] = {}
var _dirty := false
## Delete asks once more before it sends.
var _delete_armed := false

var _deck_picker: OptionButton
var _name: LineEdit
var _save: Button
var _delete: Button
var _element: OptionButton
var _kind: OptionButton
var _rarity: OptionButton
var _search: LineEdit
var _owned_only: CheckBox
var _grid: GridContainer
## Collection cells by rules id, built once: the catalog does not change, so a filter only hides them.
var _cells := {}
var _count: Label
var _status: Label
var _deck_rows: VBoxContainer
var _warnings: Label
var _standing: Label


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 0))
	_build()
	ConnectionManager.card_decks_received.connect(show_decks)
	visibility_changed.connect(_on_visibility_changed)


func _on_visibility_changed() -> void:
	if is_visible_in_tree() and ConnectionManager.is_ready_to_send():
		ConnectionManager.get_card_decks()


## Shows the server's list. The deck being edited stays open; a fresh save selects the deck it made.
func show_decks(msg: CardDecksSMSG) -> void:
	var known_ids := _decks.Decks.map(func(deck: CardDeck) -> int: return deck.DeckId) if _decks != null else []
	_decks = msg
	_standing.text = tr("CARD_DECKS_STANDING").format({"rating": msg.Rating, "wins": msg.Wins, "losses": msg.Losses, "draws": msg.Draws})
	if _deck_id == 0 and not _dirty and _cards.size() > 0:
		# A new deck was just saved: it is the one the last list did not have.
		for deck in msg.Decks:
			if not known_ids.has(deck.DeckId):
				_deck_id = deck.DeckId
	if _deck_id != 0 and _deck_of(_deck_id) == null:
		_load_deck(null)
	_fill_picker()
	if _cells.is_empty():
		_build_cells()
	else:
		_apply_filters()
	_render_deck()


func _build() -> void:
	var root := UiStyle.vbox(8)
	add_child(UiStyle.margin(root, 10, 8, 10, 10))
	root.add_child(_deck_bar())

	var body := UiStyle.hbox(10)
	body.size_flags_vertical = Control.SIZE_EXPAND_FILL
	root.add_child(body)
	body.add_child(_collection())
	body.add_child(_deck_column())


func _deck_bar() -> Control:
	var bar := UiStyle.hbox(6)
	_deck_picker = OptionButton.new()
	_deck_picker.custom_minimum_size.x = 180
	_deck_picker.item_selected.connect(_on_deck_picked)
	bar.add_child(_deck_picker)

	_name = LineEdit.new()
	_name.max_length = NAME_LENGTH
	_name.placeholder_text = tr("CARD_DECKS_NAME")
	_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_name.text_changed.connect(func(_text: String) -> void: _mark_dirty())
	bar.add_child(_name)

	_save = Button.new()
	_save.text = tr("CARD_DECKS_SAVE")
	_save.pressed.connect(_on_save)
	bar.add_child(_save)

	_delete = Button.new()
	_delete.text = tr("CARD_DECKS_DELETE")
	_delete.pressed.connect(_on_delete)
	bar.add_child(_delete)

	_standing = UiStyle.label("", 13, UiStyle.MUTED)
	_standing.tooltip_text = tr("CARD_DECKS_STANDING_TOOLTIP")
	_standing.mouse_filter = Control.MOUSE_FILTER_PASS
	bar.add_child(UiStyle.margin(_standing, 12, 0, 0, 0))
	return bar


func _collection() -> Control:
	var column := UiStyle.vbox(6)
	column.size_flags_horizontal = Control.SIZE_EXPAND_FILL

	var filters := UiStyle.hbox(6)
	_element = _filter(filters, "CARD_DECKS_ALL_ELEMENTS", _ELEMENTS.map(_element_name))
	_kind = _filter(filters, "CARD_DECKS_ALL_KINDS", _KINDS.map(func(kind: String) -> String: return tr("CARD_KIND_" + kind.to_upper())))
	_rarity = _filter(filters, "CARD_DECKS_ALL_RARITIES", _RARITIES.map(func(rarity: String) -> String: return tr("CARD_RARITY_" + rarity)))
	_search = LineEdit.new()
	_search.placeholder_text = tr("CARD_ALBUM_SEARCH")
	_search.clear_button_enabled = true
	_search.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_search.text_changed.connect(func(_text: String) -> void: _apply_filters())
	filters.add_child(_search)
	_owned_only = CheckBox.new()
	_owned_only.text = tr("CARD_DECKS_OWNED_ONLY")
	_owned_only.button_pressed = true
	_owned_only.toggled.connect(func(_on: bool) -> void: _apply_filters())
	filters.add_child(_owned_only)
	column.add_child(filters)

	var scroll := ScrollContainer.new()
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	column.add_child(scroll)
	_grid = GridContainer.new()
	_grid.add_theme_constant_override("h_separation", 6)
	_grid.add_theme_constant_override("v_separation", 6)
	scroll.add_child(_grid)
	scroll.resized.connect(func() -> void: _grid.columns = maxi(1, int(scroll.size.x / (CELL_WIDTH + 6))))
	return column


func _filter(parent: Control, all_key: String, names: Array) -> OptionButton:
	var picker := OptionButton.new()
	picker.add_item(tr(all_key))
	for entry in names:
		picker.add_item(entry)
	picker.item_selected.connect(func(_index: int) -> void: _apply_filters())
	parent.add_child(picker)
	return picker


func _deck_column() -> Control:
	var column := UiStyle.vbox(6)
	column.custom_minimum_size.x = 250

	var head := UiStyle.hbox(6)
	_count = UiStyle.label("", 15, UiStyle.TEXT)
	head.add_child(_count)
	head.add_child(UiStyle.spacer())
	_status = UiStyle.label("", 13, UiStyle.MUTED)
	head.add_child(_status)
	column.add_child(head)

	var scroll := ScrollContainer.new()
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	column.add_child(scroll)
	_deck_rows = UiStyle.vbox(2)
	_deck_rows.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.add_child(_deck_rows)

	_warnings = UiStyle.label("", 12, UiStyle.DANGER)
	_warnings.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	_warnings.custom_minimum_size.x = 250
	column.add_child(_warnings)
	return column


func _fill_picker() -> void:
	_deck_picker.clear()
	_deck_picker.add_item(tr("CARD_DECKS_NEW"), 0)
	for deck in _decks.Decks:
		var mark := "" if deck.Legal and deck.Owned else " ✎"
		_deck_picker.add_item(deck.Name + mark, deck.DeckId)
	_deck_picker.select(_deck_picker.get_item_index(_deck_id))


func _on_deck_picked(index: int) -> void:
	_load_deck(_deck_of(_deck_picker.get_item_id(index)))


func _load_deck(deck: CardDeck) -> void:
	_deck_id = deck.DeckId if deck != null else 0
	_cards.clear()
	if deck != null:
		for card in deck.Cards:
			_cards[card] = deck.Cards[card]
	_name.text = deck.Name if deck != null else ""
	_dirty = false
	_delete_armed = false
	if not _cells.is_empty():
		_apply_filters()
	_render_deck()


func _deck_of(deck_id: int) -> CardDeck:
	if _decks == null:
		return null
	for deck in _decks.Decks:
		if deck.DeckId == deck_id:
			return deck
	return null


## One cell per card the collection can show: a small face with its counts.
func _build_cells() -> void:
	var ids := CardCatalog.all_ids()
	ids.sort_custom(_sorts_before)
	for rules_id in ids:
		var cell := UiStyle.vbox(2)
		var face := CardFace.new()
		face.rules_id = rules_id
		face.width = CELL_WIDTH
		face.preview_on_hover = true
		face.gui_input.connect(_on_cell_input.bind(rules_id))
		cell.add_child(face)
		var counts := UiStyle.label("", 11, UiStyle.MUTED)
		counts.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
		cell.add_child(counts)
		_grid.add_child(cell)
		_cells[rules_id] = cell
	_apply_filters()


## Element, then cost, then name: the order a player looks for a card in.
func _sorts_before(a: int, b: int) -> bool:
	var card_a := CardCatalog.card(a)
	var card_b := CardCatalog.card(b)
	var element_a := _ELEMENTS.find(card_a.get("element", "normal"))
	var element_b := _ELEMENTS.find(card_b.get("element", "normal"))
	if element_a != element_b:
		return element_a < element_b
	if _cost_of(card_a) != _cost_of(card_b):
		return _cost_of(card_a) < _cost_of(card_b)
	return str(card_a.get("name", "")) < str(card_b.get("name", ""))


func _cost_of(card: Dictionary) -> int:
	var total := 0
	for pips in card.get("cost", {}).values():
		total += int(pips)
	return total


func _apply_filters() -> void:
	var query := _search.text.strip_edges().to_lower()
	for rules_id in _cells:
		var card := CardCatalog.card(rules_id)
		var shown := (not _owned_only.button_pressed or _owned(rules_id) > 0 or _cards.has(rules_id)) \
			and _matches(_element, _ELEMENTS, card.get("element", "")) \
			and _matches(_kind, _KINDS, card.get("kind", "")) \
			and _matches(_rarity, _RARITIES, CardCatalog.rarity(rules_id)) \
			and (query.is_empty() or str(card.get("name", "")).to_lower().contains(query))
		_cells[rules_id].visible = shown
		if shown:
			_update_cell(rules_id)


## Index 0 is "all".
func _matches(picker: OptionButton, values: Array, value: String) -> bool:
	return picker.selected <= 0 or values[picker.selected - 1] == value


func _update_cell(rules_id: int) -> void:
	var counts: Label = _cells[rules_id].get_child(1)
	counts.text = tr("CARD_DECKS_CELL_COUNTS").format({"deck": _cards.get(rules_id, 0), "owned": _owned(rules_id)})
	counts.add_theme_color_override("font_color", UiStyle.ACCENT if _cards.has(rules_id) else UiStyle.MUTED)


func _on_cell_input(event: InputEvent, rules_id: int) -> void:
	var click := event as InputEventMouseButton
	if click == null or not click.pressed:
		return
	if click.button_index == MOUSE_BUTTON_LEFT:
		_change(rules_id, 1)
	elif click.button_index == MOUSE_BUTTON_RIGHT:
		_change(rules_id, -1)


func _change(rules_id: int, by: int) -> void:
	var copies: int = _cards.get(rules_id, 0) + by
	if copies <= 0:
		_cards.erase(rules_id)
	else:
		_cards[rules_id] = copies
	_mark_dirty()
	if _cells.has(rules_id) and _cells[rules_id].visible:
		_update_cell(rules_id)
	_render_deck()


func _mark_dirty() -> void:
	_dirty = true
	_delete_armed = false
	_update_buttons()


func _render_deck() -> void:
	for child in _deck_rows.get_children():
		_deck_rows.remove_child(child)
		child.queue_free()

	var ids := _cards.keys()
	ids.sort_custom(_sorts_before)
	var total := 0
	for rules_id in ids:
		total += _cards[rules_id]
		_deck_rows.add_child(_deck_row(rules_id))

	_count.text = tr("CARD_DECKS_COUNT").format({"count": total, "min": MIN_CARDS})
	_count.add_theme_color_override("font_color", UiStyle.TEXT if total >= MIN_CARDS else UiStyle.ACCENT)
	_warnings.text = "\n".join(_hints(total))
	_status.text = _server_status()
	_update_buttons()


func _deck_row(rules_id: int) -> Control:
	var card := CardCatalog.card(rules_id)
	var copies: int = _cards[rules_id]
	var row := UiStyle.hbox(4)
	var less := UiStyle.glyph_button("−", tr("CARD_DECKS_LESS"))
	less.pressed.connect(_change.bind(rules_id, -1))
	row.add_child(less)

	var color := UiStyle.TEXT
	if _breaks_copy_limit(rules_id) or copies > _owned(rules_id):
		color = UiStyle.DANGER
	row.add_child(UiStyle.label("%d×" % copies, 13, color))
	var title := UiStyle.label(card.get("name", "?"), 13, color)
	title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	title.clip_text = true
	title.tooltip_text = card.get("text", "")
	title.mouse_filter = Control.MOUSE_FILTER_PASS
	row.add_child(title)
	row.add_child(UiStyle.label(card.get("cost_text", ""), 11, UiStyle.MUTED))

	var more := UiStyle.glyph_button("+", tr("CARD_DECKS_MORE"))
	more.pressed.connect(_change.bind(rules_id, 1))
	row.add_child(more)
	return row


## What keeps the deck from being played, as far as the client can tell.
func _hints(total: int) -> Array[String]:
	var hints: Array[String] = []
	if total < MIN_CARDS:
		hints.append(tr("CARD_DECKS_TOO_FEW").format({"missing": MIN_CARDS - total}))
	for rules_id in _cards:
		var name: String = CardCatalog.card(rules_id).get("name", "?")
		if _breaks_copy_limit(rules_id):
			hints.append(tr("CARD_DECKS_TOO_MANY_COPIES").format({"card": name, "max": MAX_COPIES}))
		if _cards[rules_id] > _owned(rules_id):
			hints.append(tr("CARD_DECKS_NOT_OWNED").format({"card": name, "owned": _owned(rules_id)}))
	return hints


## Wellsprings may be played in any number.
func _breaks_copy_limit(rules_id: int) -> bool:
	return _cards.get(rules_id, 0) > MAX_COPIES and CardCatalog.card(rules_id).get("kind", "") != "wellspring"


func _owned(rules_id: int) -> int:
	if _decks == null:
		return 0
	return _decks.Owned.get(rules_id, 0)


## The server's word on the saved deck; edits since are not judged until saved.
func _server_status() -> String:
	var deck := _deck_of(_deck_id)
	if deck == null or _dirty:
		return tr("CARD_DECKS_UNSAVED") if _dirty else ""
	return tr("CARD_DECKS_PLAYABLE") if deck.Legal and deck.Owned else tr("CARD_DECKS_DRAFT")


func _update_buttons() -> void:
	var full := _decks != null and _deck_id == 0 and _decks.Decks.size() >= _decks.MaxDecks
	_save.disabled = not _dirty or _name.text.strip_edges().is_empty() or _cards.is_empty() or full
	_save.tooltip_text = tr("CARD_DECKS_FULL").format({"max": _decks.MaxDecks}) if full else ""
	_delete.disabled = _deck_id == 0
	_delete.text = tr("CARD_DECKS_DELETE_SURE") if _delete_armed else tr("CARD_DECKS_DELETE")


func _on_save() -> void:
	ConnectionManager.save_card_deck(_deck_id, _name.text.strip_edges(), _cards)
	_dirty = false
	_update_buttons()


func _on_delete() -> void:
	if not _delete_armed:
		_delete_armed = true
		_update_buttons()
		return
	ConnectionManager.delete_card_deck(_deck_id)
	_load_deck(null)


static func _element_name(element: String) -> String:
	return TranslationServer.translate("CARD_COLORLESS" if element == "normal" else "ELEMENT_" + element.to_upper())
