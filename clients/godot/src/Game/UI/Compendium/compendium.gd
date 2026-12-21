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

const _LIST_WIDTH := 330
const _PICTURE_HEIGHT := 248
const _DETAIL_PORTRAIT_SIZE := _PICTURE_HEIGHT - 8
const _DISPLAY_FONT: Font = preload("res://Theme/LilitaOne-Regular.ttf")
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
var _tab_caught: Button
var _seen: Label
var _caught_total: Label
var _progress: ProgressBar
var _no_match: Label
## The right-hand column, hidden while no species is selected.
var _detail: Control
var _model_view: CompendiumModelView
var _detail_portrait: TextureRect
var _detail_name: Label
var _detail_subtitle: Label
## Levels, body, temperament and whether it is caught, each as a small coloured chip.
var _detail_chips: HFlowContainer
var _detail_description: Label
var _detail_habitat: Label
## The comfort window, and the weather it likes and dislikes when it cares.
var _detail_weather: Label
var _detail_drops: GridContainer
var _detail_first_seen: Label
var _habitat_button: Button


func _ready() -> void:
	theme_type_variation = &"WindowBody"
	custom_minimum_size = Vector2(960, 640)
	_species = BestiaDB.get_instance().listed_species()
	_build()
	_refresh_rows()
	_show_detail()

	ConnectionManager.on(CompendiumSMSG).connect(_on_compendium)
	visibility_changed.connect(_on_visibility_changed)
	# Asked once loaded, like the party: a book pushed while the game scene was coming up reached nobody.
	if ConnectionManager.is_ready_to_send():
		BestiaRequests.request_compendium()


func _build() -> void:
	var columns := UiStyle.hbox(0)
	add_child(columns)
	columns.add_child(_build_list())
	_detail = _build_detail()
	columns.add_child(_detail)


## Search, the All/Caught filter, how far the book is filled, and the seen species.
func _build_list() -> Control:
	var panel := PanelContainer.new()
	var background := UiStyle.flat(UiStyle.BAR_BG, 0, 10, UiStyle.BORDER)
	background.border_width_right = 1
	background.content_margin_bottom = 0
	# Follows the window's rounded corner, which this flush background would otherwise square off.
	background.corner_radius_bottom_left = 5
	panel.add_theme_stylebox_override("panel", background)
	panel.custom_minimum_size = Vector2(_LIST_WIDTH, 0)

	var column := UiStyle.vbox(8)
	panel.add_child(column)

	_search = LineEdit.new()
	_search.placeholder_text = tr("COMPENDIUM_SEARCH")
	_search.clear_button_enabled = true
	_search.text_changed.connect(func(_text: String) -> void: _refresh_rows())
	column.add_child(_search)

	var tabs := UiStyle.hbox(4)
	column.add_child(tabs)
	var group := ButtonGroup.new()
	var tab_all := _filter_tab("COMPENDIUM_TAB_ALL", group)
	tab_all.set_pressed_no_signal(true)
	tabs.add_child(tab_all)
	_tab_caught = _filter_tab("COMPENDIUM_TAB_CAUGHT", group)
	tabs.add_child(_tab_caught)

	var counts := UiStyle.hbox(8)
	column.add_child(counts)
	_seen = UiStyle.label("", 11, UiStyle.MUTED)
	_seen.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	counts.add_child(_seen)
	_caught_total = UiStyle.label("", 11, UiStyle.MUTED)
	counts.add_child(_caught_total)
	_progress = UiStyle.bar(UiStyle.ACCENT, 4)
	# The bar's own background is the list's, so it gets the rows' colour to be seen.
	_progress.add_theme_stylebox_override("background", UiStyle.flat(UiStyle.ROW_BG, 2, 0))
	column.add_child(_progress)

	var scroll := ScrollContainer.new()
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	column.add_child(scroll)

	var list := UiStyle.vbox(4)
	list.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	# Clears the scroll bar, which would cover the caught marks.
	var list_margin := UiStyle.margin(list, 0, 0, 10, 10)
	list_margin.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.add_child(list_margin)
	for species in _species:
		var row := CompendiumRow.new()
		row.picked.connect(_select)
		list.add_child(row)
		_rows[species.bestia_id] = row

	_no_match = UiStyle.label("", 12, UiStyle.MUTED)
	_no_match.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	list.add_child(_no_match)
	return panel


func _filter_tab(key: String, group: ButtonGroup) -> Button:
	var tab := Button.new()
	tab.theme_type_variation = &"ChipButton"
	tab.text = tr(key)
	tab.toggle_mode = true
	tab.button_group = group
	tab.focus_mode = Control.FOCUS_NONE
	tab.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	tab.toggled.connect(func(_on: bool) -> void: _refresh_rows())
	return tab


## Name and chips on top, the painting beside the live model, then the text and the drops.
func _build_detail() -> Control:
	var detail := UiStyle.vbox(12)
	detail.size_flags_horizontal = Control.SIZE_EXPAND_FILL

	var title := UiStyle.hbox(12)
	detail.add_child(title)
	_detail_name = UiStyle.label("", 30, PARCHMENT)
	_detail_name.add_theme_font_override("font", _DISPLAY_FONT)
	title.add_child(_detail_name)
	_detail_subtitle = UiStyle.label("", 12, UiStyle.MUTED)
	# Sits on the name's baseline rather than its middle.
	_detail_subtitle.size_flags_vertical = Control.SIZE_SHRINK_END
	title.add_child(UiStyle.margin(_detail_subtitle, 0, 0, 0, 4))

	_detail_chips = HFlowContainer.new()
	_detail_chips.add_theme_constant_override("h_separation", 6)
	_detail_chips.add_theme_constant_override("v_separation", 6)
	detail.add_child(_detail_chips)

	var pictures := UiStyle.hbox(12)
	detail.add_child(pictures)

	_detail_portrait = TextureRect.new()
	_detail_portrait.custom_minimum_size = Vector2(_DETAIL_PORTRAIT_SIZE, _DETAIL_PORTRAIT_SIZE)
	_detail_portrait.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	_detail_portrait.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	pictures.add_child(parchment_frame(_detail_portrait, 4))
	pictures.add_child(_build_model())

	var text_scroll := ScrollContainer.new()
	text_scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	text_scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	detail.add_child(text_scroll)

	var text := UiStyle.vbox(12)
	text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	# Clears the scroll bar, which would cover the chance column.
	var text_margin := UiStyle.margin(text, 0, 0, 12, 0)
	text_margin.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	text_scroll.add_child(text_margin)

	_detail_description = UiStyle.label("", 13)
	_detail_description.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	var quote := UiStyle.flat(Color.TRANSPARENT, 0, 0, PARCHMENT)
	quote.border_width_left = 3
	quote.content_margin_left = 10
	text.add_child(_framed(_detail_description, quote))

	var facts := UiStyle.hbox(10)
	text.add_child(facts)
	_detail_habitat = _wrapping_label()
	facts.add_child(_card("COMPENDIUM_HABITAT", _detail_habitat))
	_detail_weather = _wrapping_label()
	facts.add_child(_card("COMPENDIUM_WEATHER", _detail_weather))

	_detail_drops = GridContainer.new()
	_detail_drops.columns = 2
	_detail_drops.add_theme_constant_override("h_separation", 14)
	_detail_drops.add_theme_constant_override("v_separation", 4)
	text.add_child(_card("COMPENDIUM_DROPS", _detail_drops))

	var footer := UiStyle.hbox(8)
	detail.add_child(footer)
	_detail_first_seen = UiStyle.label("", 11, UiStyle.MUTED)
	_detail_first_seen.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	footer.add_child(_detail_first_seen)

	_habitat_button = Button.new()
	_habitat_button.theme_type_variation = &"AccentButton"
	_habitat_button.toggle_mode = true
	_habitat_button.focus_mode = Control.FOCUS_NONE
	_habitat_button.add_theme_font_size_override("font_size", 12)
	_habitat_button.text = tr("COMPENDIUM_SHOW_HABITAT")
	_habitat_button.toggled.connect(_on_habitat_toggled)
	footer.add_child(_habitat_button)

	var framed := UiStyle.margin(detail, 18, 16, 18, 14)
	framed.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	return framed


## The turning model, with a hint that it can be turned by hand.
func _build_model() -> Control:
	var holder := Control.new()
	holder.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	holder.custom_minimum_size = Vector2(0, _PICTURE_HEIGHT)
	holder.clip_contents = true

	_model_view = CompendiumModelView.new()
	_model_view.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	holder.add_child(_model_view)

	var hint := UiStyle.label(tr("COMPENDIUM_DRAG_HINT"), 10, UiStyle.PANEL_BG)
	hint.add_theme_stylebox_override("normal", UiStyle.flat(Color(1, 1, 1, 0.6), 3, 5))
	hint.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	hint.size_flags_vertical = Control.SIZE_SHRINK_END
	var corner := UiStyle.margin(hint, 8, 0, 0, 6)
	corner.mouse_filter = Control.MOUSE_FILTER_IGNORE
	corner.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	holder.add_child(corner)
	return holder


## A raised box with a small accent heading over its content.
func _card(heading_key: String, content: Control) -> Control:
	var box := UiStyle.vbox(5)
	box.add_child(UiStyle.label(tr(heading_key).to_upper(), 11, UiStyle.ACCENT))
	box.add_child(content)
	var card := _framed(box, UiStyle.flat(UiStyle.ROW_BG, 6, 10))
	card.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	return card


func _framed(content: Control, style: StyleBox) -> PanelContainer:
	var panel := PanelContainer.new()
	panel.add_theme_stylebox_override("panel", style)
	panel.add_child(content)
	return panel


func _wrapping_label() -> Label:
	var text := UiStyle.label("", 12)
	text.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	text.vertical_alignment = VERTICAL_ALIGNMENT_TOP
	return text


## [param content] on a parchment card, as the paintings are framed in the list and the detail.
static func parchment_frame(content: Control, padding: int) -> PanelContainer:
	var box := UiStyle.flat(PARCHMENT, padding + 2, padding)
	box.content_margin_top = padding
	box.content_margin_bottom = padding
	var frame := PanelContainer.new()
	frame.add_theme_stylebox_override("panel", box)
	frame.mouse_filter = Control.MOUSE_FILTER_IGNORE
	frame.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	frame.add_child(content)
	return frame


## A small rounded tag in [param color], such as the levels in a list row.
static func chip(text: String, color: Color) -> PanelContainer:
	var tag := PanelContainer.new()
	tag.mouse_filter = Control.MOUSE_FILTER_IGNORE
	tag.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	tag.add_child(UiStyle.label("", 11, color))
	set_chip(tag, text, color)
	return tag


static func set_chip(tag: PanelContainer, text: String, color: Color) -> void:
	var box := UiStyle.flat(Color(color, 0.1), 9, 7, Color(color, 0.35), 1)
	box.content_margin_top = 0
	box.content_margin_bottom = 1
	tag.add_theme_stylebox_override("panel", box)
	var tag_label := tag.get_child(0) as Label
	tag_label.text = text
	tag_label.add_theme_color_override("font_color", color)


## The levels a wild one spawns at, such as "Lv. 62–72".
static func levels_text(species: BestiaResource) -> String:
	if species.level_min == species.level_max:
		return TranslationServer.translate("COMPENDIUM_LEVEL") % species.level_min
	return TranslationServer.translate("COMPENDIUM_LEVELS") % [species.level_min, species.level_max]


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
		BestiaRequests.request_compendium()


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
	var tab := 1 if _tab_caught.button_pressed else 0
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
	_seen.text = tr("COMPENDIUM_SEEN_OF") % [_known.size(), _species.size()]
	_caught_total.text = tr("COMPENDIUM_CAUGHT_COUNT") % _caught_count()
	UiStyle.set_bar(_progress, _known.size(), _species.size())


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
	_show_chips(species, entry.Caught)
	_detail_description.text = tr(species.description_key)
	_detail_habitat.text = _habitat_text(species)
	_detail_weather.text = _weather_text(species)
	_show_drops(species)
	_detail_first_seen.text = tr("COMPENDIUM_FIRST_SEEN") % Time.get_date_string_from_unix_time(entry.FirstSeenUnix)


func _show_chips(species: BestiaResource, caught: bool) -> void:
	for tag in _detail_chips.get_children():
		tag.queue_free()
	_detail_chips.add_child(chip(levels_text(species), UiStyle.GOLD))
	_detail_chips.add_child(chip("%s · %d kg" % [tr("BESTIA_SIZE_" + species.size), species.weight_kg], UiStyle.TEXT))
	_detail_chips.add_child(chip(_temperament_text(species), UiStyle.DANGER if species.is_hostile() else UiStyle.TEXT))
	if caught:
		_detail_chips.add_child(chip("◆ " + tr("COMPENDIUM_CAUGHT"), UiStyle.ACCENT))
	else:
		_detail_chips.add_child(chip(tr("COMPENDIUM_NOT_CAUGHT"), UiStyle.MUTED))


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
	row.size_flags_horizontal = Control.SIZE_EXPAND_FILL

	var icon := TextureRect.new()
	icon.texture = item.get_icon()
	icon.custom_minimum_size = Vector2(_DROP_ICON_SIZE, _DROP_ICON_SIZE)
	icon.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	icon.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	row.add_child(icon)

	var item_name := UiStyle.label(tr(item.name_key), 12)
	item_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	item_name.clip_text = true
	item_name.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	item_name.tooltip_text = item_name.text
	item_name.mouse_filter = Control.MOUSE_FILTER_PASS
	row.add_child(item_name)

	row.add_child(UiStyle.label(_drop_finder.ChanceLabel(chance), 12, UiStyle.MUTED))
	return row
