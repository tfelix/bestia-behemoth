class_name CompendiumPanel
extends PanelContainer

## The Bestia Compendium: every species the master or one of its bestias has seen, by number. A species never
## seen is not listed at all. The species come from the local [BestiaDB]; the server only says which of them
## this master knows.
##
## Built in code, like [PartyPanel].

## Something the player should be told, in the chat's notice colour.
signal notice(text: String)
## The player wants the map to show where [param species_id] lives, or nothing for 0.
signal habitat_requested(species_id: int)

const PARCHMENT := Color(0.91, 0.86, 0.74)

const _DETAIL_PORTRAIT_SIZE := 150
const _DROP_ICON_SIZE := 24

var _searcher := CompendiumSearcher.new()
var _drop_finder := DropFinder.new()
## Every species the compendium lists, by number.
var _species: Array[BestiaResource] = []
## species id -> CompendiumEntry, for each species this master has seen
var _known: Dictionary[int, CompendiumEntry] = {}
## False until the first book arrives, so the entries already in it are not announced as new.
var _has_book := false
var _rows: Dictionary[int, CompendiumRow] = {}
var _selected_id := 0
var _has_chart := false
## The species the map shows the habitat of, or 0.
var _habitat_species := 0

var _search: LineEdit
var _tabs: TabBar
var _counter: Label
var _no_match: Label
## The right-hand column, hidden while no species is selected.
var _detail: Control
## The portrait, and beside it the live model.
var _pictures: HBoxContainer
var _model_view: CompendiumModelView
var _detail_portrait: TextureRect
var _detail_name: Label
var _detail_subtitle: Label
## Body size and weight, such as "Medium · 60 kg".
var _detail_body: Label
## How it meets a player, and when it is awake if it keeps hours, such as "Fights back · Active by day".
var _detail_temperament: Label
var _detail_caught: Label
var _detail_habitat: Label
## The comfort window, and the weather it likes and dislikes when it cares.
var _detail_weather: Label
var _detail_description: Label
var _detail_drops: VBoxContainer
var _habitat_button: Button


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 0))
	custom_minimum_size = Vector2(640, 580)
	_species = BestiaDB.get_instance().listed_species()
	_build()
	_refresh_rows()
	_show_detail()

	ConnectionManager.compendium_received.connect(_on_compendium)
	visibility_changed.connect(_on_visibility_changed)
	# Asked once loaded, like the party: a book pushed while the game scene was coming up reached nobody.
	if ConnectionManager.is_ready_to_send():
		ConnectionManager.request_compendium()


func _build() -> void:
	var body := UiStyle.vbox(8)
	add_child(UiStyle.margin(body, 10, 8, 10, 10))

	var header := UiStyle.hbox(8)
	body.add_child(header)

	_search = LineEdit.new()
	_search.placeholder_text = tr("COMPENDIUM_SEARCH")
	_search.clear_button_enabled = true
	_search.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_search.text_changed.connect(func(_text: String) -> void: _refresh_rows())
	header.add_child(_search)

	_tabs = TabBar.new()
	_tabs.clip_tabs = false
	_tabs.add_tab(tr("COMPENDIUM_TAB_ALL"))
	_tabs.add_tab(tr("COMPENDIUM_TAB_CAUGHT"))
	_tabs.tab_changed.connect(func(_tab: int) -> void: _refresh_rows())
	header.add_child(_tabs)

	_counter = UiStyle.label("", 11, UiStyle.MUTED)
	body.add_child(_counter)

	var columns := UiStyle.hbox(10)
	columns.size_flags_vertical = Control.SIZE_EXPAND_FILL
	body.add_child(columns)

	var scroll := ScrollContainer.new()
	scroll.custom_minimum_size = Vector2(230, 0)
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	columns.add_child(scroll)

	var list := UiStyle.vbox(3)
	list.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.add_child(list)
	for species in _species:
		var row := CompendiumRow.new()
		row.picked.connect(_select)
		list.add_child(row)
		_rows[species.bestia_id] = row

	_no_match = UiStyle.label("", 12, UiStyle.MUTED)
	_no_match.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	list.add_child(_no_match)

	_detail = _build_detail()
	columns.add_child(_detail)


func _build_detail() -> Control:
	var detail := UiStyle.vbox(6)
	detail.size_flags_horizontal = Control.SIZE_EXPAND_FILL

	_pictures = UiStyle.hbox(8)
	detail.add_child(_pictures)

	var frame := PanelContainer.new()
	frame.add_theme_stylebox_override("panel", UiStyle.flat(PARCHMENT, 6, 6))
	_detail_portrait = TextureRect.new()
	_detail_portrait.custom_minimum_size = Vector2(_DETAIL_PORTRAIT_SIZE, _DETAIL_PORTRAIT_SIZE)
	_detail_portrait.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	_detail_portrait.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	frame.add_child(_detail_portrait)
	_pictures.add_child(frame)

	_model_view = CompendiumModelView.new()
	_model_view.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_pictures.add_child(_model_view)

	_detail_name = UiStyle.label("", 18, UiStyle.ACCENT)
	detail.add_child(_detail_name)

	_detail_subtitle = UiStyle.label("", 11, UiStyle.MUTED)
	detail.add_child(_detail_subtitle)

	_detail_body = UiStyle.label("", 11, UiStyle.MUTED)
	detail.add_child(_detail_body)

	_detail_temperament = UiStyle.label("", 11, UiStyle.MUTED)
	detail.add_child(_detail_temperament)

	var status := UiStyle.hbox(8)
	detail.add_child(status)

	_detail_caught = UiStyle.label("", 12)
	_detail_caught.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	status.add_child(_detail_caught)

	_habitat_button = Button.new()
	_habitat_button.toggle_mode = true
	_habitat_button.focus_mode = Control.FOCUS_NONE
	_habitat_button.add_theme_font_size_override("font_size", 12)
	_habitat_button.text = tr("COMPENDIUM_SHOW_HABITAT")
	_habitat_button.toggled.connect(_on_habitat_toggled)
	status.add_child(_habitat_button)

	var text_scroll := ScrollContainer.new()
	text_scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	text_scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	detail.add_child(text_scroll)

	var text := UiStyle.vbox(6)
	text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	text_scroll.add_child(text)

	_detail_habitat = UiStyle.label("", 12)
	_detail_habitat.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	text.add_child(_detail_habitat)

	_detail_weather = UiStyle.label("", 12)
	_detail_weather.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	text.add_child(_detail_weather)

	_detail_description = UiStyle.label("", 12, UiStyle.TEXT)
	_detail_description.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	text.add_child(_detail_description)

	# As far below the description as "First seen" is.
	text.add_child(UiStyle.margin(UiStyle.label(tr("COMPENDIUM_DROPS"), 12, UiStyle.ACCENT), 0, 10, 0, 0))
	_detail_drops = UiStyle.vbox(2)
	# Clears the scroll bar, which would cover the chance column.
	text.add_child(UiStyle.margin(_detail_drops, 0, 0, 12, 0))

	return detail


## Whether a map is carried: the habitat can only be shown on one.
func set_has_chart(has_chart: bool) -> void:
	_has_chart = has_chart
	_show_detail()


## What the map shows now, which the map itself can also clear.
func show_habitat_species(species_id: int) -> void:
	_habitat_species = species_id
	_show_detail()


func _on_habitat_toggled(on: bool) -> void:
	if on != (_habitat_species == _selected_id):
		habitat_requested.emit(_selected_id if on else 0)


func _on_visibility_changed() -> void:
	if is_visible_in_tree() and ConnectionManager.is_ready_to_send():
		ConnectionManager.request_compendium()


func _on_compendium(message: CompendiumSMSG) -> void:
	var known: Dictionary[int, CompendiumEntry] = {}
	for entry in message.Entries:
		known[entry.SpeciesId] = entry

	if _has_book:
		_announce_new(known)
	_known = known
	_has_book = true

	_refresh_rows()
	var first := _first_listed_id()
	if not _known.has(_selected_id) and first != 0:
		_select(first)
	_show_detail()


## The lowest-numbered species this master has seen.
func _first_listed_id() -> int:
	for species in _species:
		if _known.has(species.bestia_id):
			return species.bestia_id
	return 0


func _announce_new(known: Dictionary[int, CompendiumEntry]) -> void:
	for species_id in known:
		if _known.has(species_id):
			continue
		var species := BestiaDB.get_instance().get_bestia(species_id)
		if species != null:
			notice.emit(tr("COMPENDIUM_NEW_ENTRY") % tr(species.name_key))


func _refresh_rows() -> void:
	var query := _search.text
	var tab := _tabs.current_tab
	var any_shown := false

	for species in _species:
		var row := _rows[species.bestia_id]
		var entry: CompendiumEntry = _known.get(species.bestia_id)
		var seen := entry != null
		var caught := seen and entry.Caught
		var number_label := _searcher.NumberLabel(species.bestia_id)

		row.show_species(species, number_label, caught)
		row.visible = _searcher.Matches(species.bestia_id, tr(species.name_key), seen, caught, tab, query)
		any_shown = any_shown or row.visible

	_no_match.visible = not any_shown
	_no_match.text = tr("COMPENDIUM_EMPTY") if _known.is_empty() else tr("COMPENDIUM_NO_MATCH")
	_counter.text = tr("COMPENDIUM_COUNT") % [_known.size(), _caught_count(), _species.size()]


func _caught_count() -> int:
	var caught := 0
	for entry: CompendiumEntry in _known.values():
		if entry.Caught:
			caught += 1
	return caught


func _select(species_id: int) -> void:
	if _rows.has(_selected_id):
		_rows[_selected_id].set_selected(false)
	_selected_id = species_id
	_rows[species_id].set_selected(true)
	_show_detail()


func _show_detail() -> void:
	var species := BestiaDB.get_instance().get_bestia(_selected_id)
	var entry: CompendiumEntry = _known.get(_selected_id)
	_detail.visible = species != null and entry != null
	if not _detail.visible:
		_model_view.clear()
		return

	var number_label := _searcher.NumberLabel(_selected_id)
	_detail_portrait.texture = species.get_portrait()

	_habitat_button.disabled = not _has_chart
	_habitat_button.tooltip_text = "" if _has_chart else tr("COMPENDIUM_HABITAT_NEEDS_CHART")
	_habitat_button.set_pressed_no_signal(_habitat_species == _selected_id)

	if _model_view.shown_species_id() != _selected_id:
		_model_view.show_species(species)
	_detail_name.text = tr(species.name_key)
	_detail_subtitle.text = "%s · %s" % [number_label, tr("BESTIA_KIND_" + species.kind)]
	_detail_body.text = "%s · %d kg" % [tr("BESTIA_SIZE_" + species.size), species.weight_kg]
	_detail_temperament.text = _temperament_text(species)
	_detail_temperament.add_theme_color_override("font_color", UiStyle.DANGER if species.is_hostile() else UiStyle.MUTED)
	_detail_caught.text = tr("COMPENDIUM_CAUGHT") if entry.Caught else tr("COMPENDIUM_NOT_CAUGHT")
	_detail_caught.add_theme_color_override("font_color", UiStyle.ACCENT if entry.Caught else UiStyle.MUTED)
	_detail_habitat.text = "%s: %s" % [tr("COMPENDIUM_HABITAT"), _habitat_text(species)]
	_detail_weather.text = _weather_text(species)
	_show_drops(species)
	_detail_description.text = "%s\n\n%s" % [
		tr(species.description_key),
		tr("COMPENDIUM_FIRST_SEEN") % Time.get_date_string_from_unix_time(entry.FirstSeenUnix),
	]


## The temperament, and the hours it keeps when it keeps any: a species with no rhythm says nothing about
## them, rather than every entry reading "any time".
func _temperament_text(species: BestiaResource) -> String:
	var temperament := tr("BESTIA_TEMPERAMENT_" + species.temperament)
	if species.activity_cycle == "CATHEMERAL":
		return temperament
	return "%s · %s" % [temperament, tr("BESTIA_ACTIVITY_" + species.activity_cycle)]


func _habitat_text(species: BestiaResource) -> String:
	var biomes := species.get_habitat()
	if biomes.is_empty():
		return tr("COMPENDIUM_HABITAT_ANYWHERE")

	var names: PackedStringArray = []
	for biome in biomes:
		names.append(tr("BIOME_" + biome))
	return ", ".join(names)


func _weather_text(species: BestiaResource) -> String:
	var lines: PackedStringArray = []
	if species.has_comfort_window:
		lines.append(tr("COMPENDIUM_COMFORT") % [species.comfort_min, species.comfort_max])
	else:
		lines.append(tr("COMPENDIUM_COMFORT_MASTER"))
	var likes := species.get_weather_likes()
	if not likes.is_empty():
		lines.append("%s: %s" % [tr("COMPENDIUM_WEATHER_LIKES"), _weather_names(likes)])
	var dislikes := species.get_weather_dislikes()
	if not dislikes.is_empty():
		lines.append("%s: %s" % [tr("COMPENDIUM_WEATHER_DISLIKES"), _weather_names(dislikes)])
	return "\n".join(lines)


func _weather_names(kinds: PackedStringArray) -> String:
	var names: PackedStringArray = []
	for kind in kinds:
		names.append(tr("WEATHER_KIND_" + kind))
	return ", ".join(names)


func _show_drops(species: BestiaResource) -> void:
	for row in _detail_drops.get_children():
		row.queue_free()

	var drops := _drop_finder.DropsOf(species)
	if drops.is_empty():
		_detail_drops.add_child(UiStyle.label(tr("COMPENDIUM_DROPS_NONE"), 12, UiStyle.MUTED))
	for drop in drops:
		var item := ItemDB.get_instance().get_item(drop["id"])
		if item != null:
			_detail_drops.add_child(_drop_row(item, drop["chance"]))


func _drop_row(item: ItemResource, chance: int) -> Control:
	var row := UiStyle.hbox(6)

	var icon := TextureRect.new()
	icon.texture = item.get_icon()
	icon.custom_minimum_size = Vector2(_DROP_ICON_SIZE, _DROP_ICON_SIZE)
	icon.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	icon.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	row.add_child(icon)

	var item_name := UiStyle.label(tr(item.name_key), 12)
	item_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	row.add_child(item_name)

	row.add_child(UiStyle.label(_drop_finder.ChanceLabel(chance), 12, UiStyle.MUTED))
	return row
