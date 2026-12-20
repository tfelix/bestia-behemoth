class_name CardAlbumPanel
extends PanelContainer

## A card album: one row per species with how many copies it holds, and a search box. Cards dragged from the bag
## onto the window, or the take-all button, put them in; Take puts one copy back into the bag. A row opens to its
## copies and where each was found.
##
## Opened by every CardAlbumSMSG: double-clicking the album asks for one, and each change sends a fresh one.
## Built in code, like [BestiaStoragePanel].

signal album_opened()

const _TAKE_ALL_ICON := preload("res://Theme/Icons/stack-push.svg")

## The bag the take-all button empties of cards. Assigned by Game/UI/ui.gd, since this panel lives inside a
## WidgetWindow that only instantiates it in _ready().
var inventory: Inventory:
	set(value):
		inventory = value
		inventory.inventory_updated.connect(_update_take_all)
		_update_take_all()

## The last album the server sent; null until one arrives.
var _album: CardAlbumSMSG
## The species rows a player opened, by item id, so a refresh keeps them open.
var _expanded: Dictionary = {}

var _take_all: Button
var _count: Label
var _search: LineEdit
var _rows: VBoxContainer
var _empty: Label


func _ready() -> void:
	theme_type_variation = &"WindowBody"
	_build()
	ConnectionManager.on(CardAlbumSMSG).connect(_on_album)


func _on_album(msg: CardAlbumSMSG) -> void:
	var was_shown := _album != null and is_visible_in_tree()
	_album = msg
	_render()

	if not was_shown:
		album_opened.emit()


func _build() -> void:
	var root := UiStyle.vbox(8)
	add_child(UiStyle.margin(root, 10, 8, 10, 10))

	var header := UiStyle.hbox(8)
	_search = LineEdit.new()
	_search.placeholder_text = tr("CARD_ALBUM_SEARCH")
	_search.clear_button_enabled = true
	_search.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_search.text_changed.connect(func(_text: String) -> void: _render())
	header.add_child(_search)
	_count = UiStyle.label("", 13, UiStyle.MUTED)
	header.add_child(_count)
	_take_all = Button.new()
	_take_all.icon = _TAKE_ALL_ICON
	_take_all.icon_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_take_all.theme_type_variation = &"IconButton"
	_take_all.custom_minimum_size = Vector2(24, 24)
	_take_all.tooltip_text = tr("CARD_ALBUM_TAKE_ALL_TOOLTIP")
	_take_all.disabled = true
	_take_all.pressed.connect(_put_all_from_bag)
	header.add_child(_take_all)
	root.add_child(header)

	var scroll := ScrollContainer.new()
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	# A card dropped anywhere on the list lands on the panel, which takes it in.
	scroll.mouse_filter = Control.MOUSE_FILTER_PASS
	root.add_child(scroll)
	_rows = UiStyle.vbox(3)
	_rows.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.add_child(_rows)

	_empty = UiStyle.label(tr("CARD_ALBUM_EMPTY"), 13, UiStyle.MUTED)
	_empty.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	root.add_child(_empty)


func _render() -> void:
	for child in _rows.get_children():
		_rows.remove_child(child)
		child.queue_free()
	_update_take_all()
	if _album == null:
		return

	_count.text = tr("CARD_ALBUM_COUNT").format({"count": _album.Cards.size(), "capacity": _album.Capacity})
	_empty.visible = _album.Cards.is_empty()

	var query := _search.text.strip_edges().to_lower()
	var by_species := _copies_by_item()
	var item_ids: Array = by_species.keys()
	item_ids.sort_custom(func(a: int, b: int) -> bool: return _name_of(a) < _name_of(b))
	for item_id in item_ids:
		if query.is_empty() or _name_of(item_id).to_lower().contains(query):
			_add_species_row(item_id, by_species[item_id])


## {item_id: Array[AlbumCard]}, so one row stands for every copy of a species.
func _copies_by_item() -> Dictionary:
	var by_item := {}
	for card in _album.Cards:
		if not by_item.has(card.ItemId):
			by_item[card.ItemId] = []
		by_item[card.ItemId].append(card)

	return by_item


func _add_species_row(item_id: int, copies: Array) -> void:
	var item := ItemDB.get_instance().get_item(item_id)
	var row := UiStyle.hbox(8)

	var icon := TextureRect.new()
	icon.custom_minimum_size = Vector2(28, 28)
	icon.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	icon.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	icon.texture = item.icon if item != null else null
	icon.mouse_filter = Control.MOUSE_FILTER_IGNORE
	row.add_child(icon)

	var name_button := Button.new()
	name_button.flat = true
	name_button.alignment = HORIZONTAL_ALIGNMENT_LEFT
	name_button.text = _name_of(item_id)
	name_button.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	name_button.pressed.connect(_toggle_expanded.bind(item_id))
	_pass_drops_on(name_button)
	row.add_child(name_button)

	row.add_child(UiStyle.label("×%d" % copies.size(), 13, UiStyle.MUTED))

	var take := Button.new()
	take.text = tr("CARD_ALBUM_TAKE")
	take.tooltip_text = tr("CARD_ALBUM_TAKE_TOOLTIP")
	take.pressed.connect(_take.bind(copies.back().UniqueId))
	_pass_drops_on(take)
	row.add_child(take)
	_rows.add_child(row)

	if _expanded.get(item_id, false):
		for card in copies:
			_add_copy_line(card)


func _add_copy_line(card: AlbumCard) -> void:
	var line := UiStyle.hbox(8)
	var note := tr("CARD_ALBUM_ORIGIN_UNKNOWN")
	if card.HasOrigin:
		note = tr("ITEM_FOUND_BY").format({
			"finder": card.FoundBy,
			"world": card.FoundIn,
			"date": Time.get_date_string_from_unix_time(card.FoundAtUnix),
		})
	var label := UiStyle.label(note, 12, UiStyle.MUTED)
	label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	line.add_child(UiStyle.margin(label, 36, 0, 0, 0))
	var take := UiStyle.glyph_button("↩", tr("CARD_ALBUM_TAKE_TOOLTIP"))
	take.pressed.connect(_take.bind(card.UniqueId))
	_pass_drops_on(take)
	line.add_child(take)
	_rows.add_child(line)


func _toggle_expanded(item_id: int) -> void:
	_expanded[item_id] = not _expanded.get(item_id, false)
	_render()


func _take(unique_id: int) -> void:
	if not ConnectionManager.is_ready_to_send():
		return
	var ids: Array[int] = [unique_id]
	CardRequests.take_cards_from_album(_album.AlbumPlayerItemId, ids)


## The cards in the master's bag, as many as the album still has sleeves for: the server refuses a put that does
## not fit as a whole.
func _put_all_from_bag() -> void:
	var cards: Array[int] = _bag_cards().slice(0, _free_sleeves())
	if cards.is_empty() or not ConnectionManager.is_ready_to_send():
		return
	CardRequests.put_cards_in_album(_album.AlbumPlayerItemId, cards)


func _update_take_all() -> void:
	if _take_all != null:
		_take_all.disabled = _free_sleeves() <= 0 or _bag_cards().is_empty()


## The server takes cards from the master's bag, whoever is driven.
func _bag_cards() -> Array[int]:
	var entities := EntityManager.get_instance()
	if inventory == null or entities == null:
		return []

	return inventory.cards_held(entities.get_owned_master_entity_id())


func _free_sleeves() -> int:
	return _album.Capacity - _album.Cards.size() if _album != null else 0


## A button takes the drop for itself and keeps it from the panel, so the rows' buttons hand theirs on.
func _pass_drops_on(button: Button) -> void:
	button.set_drag_forwarding(Callable(), _can_drop_data, _drop_data)


func _name_of(item_id: int) -> String:
	var item := ItemDB.get_instance().get_item(item_id)

	return tr(item.name_key) if item != null else str(item_id)


func _can_drop_data(_at_position: Vector2, data: Variant) -> bool:
	if _album == null or not (data is Dictionary) or data.get("source") != "inventory_item":
		return false
	var item := ItemDB.get_instance().get_item(data.get("id", 0))

	return item != null and item.card_rules_id > 0


func _drop_data(_at_position: Vector2, data: Variant) -> void:
	if not ConnectionManager.is_ready_to_send():
		return
	var ids: Array[int] = [data["player_item_id"]]
	CardRequests.put_cards_in_album(_album.AlbumPlayerItemId, ids)
