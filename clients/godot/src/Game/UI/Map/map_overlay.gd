class_name MapOverlay
extends Control

## The full map, over the whole screen, opened with M.
##
## An overlay rather than a [WidgetWindow] because a map is worth looking at large - the windows are for
## lists and slots, and this is the one panel whose value is its area. It dims the game behind it rather than
## pausing: the world carries on, and the player marker keeps moving while the map is open.
##
## Opens centred on the player and then stops following, so panning away stays where it was put. Re-opening
## re-centres, which is the behaviour that needs no button - but re-opening keeps the zoom, because a player
## who went out to look at the next valley wants it there again, and the centre is the part that goes stale.
##
## Only openable while a chart is carried, for the reason [Minimap] is only visible then: charts are the only
## source of map knowledge, so a player holding none would get a full screen of fog. A whole screen of it is
## the worse version of the empty panel that argument was about.

## Forwarded from the view, so a listener wires to the widget it can see rather than reaching through
## it for a child. See [MapView] for what each one means.
signal mark_requested(at: Vector2)
signal place_selected(place: Dictionary)
signal service_selected(service: Dictionary)

## The player switched something on or off in the legend. Carries everything now off, as
## [member MapView.hidden_kinds], so a listener can store the answer rather than replay the clicks.
signal hidden_kinds_changed(kinds: Array[String])

## The player switched the grid on or off.
signal grid_overlay_changed(on: bool)

## The player asked to delete, or to rename, one of their own marks; [param index] indexes [MapMarks.all].
signal mark_delete_requested(index: int)
signal mark_rename_requested(index: int)

const _ROUTES := "routes"

## The symbols the tiles of the wider zooms carry for the towns, see [constant MapView.TIERS].
const _TIER_ICONS: Dictionary[String, Texture2D] = {
	"CITY": preload("res://Game/UI/Map/Icons/tier_city.png"),
	"TOWN": preload("res://Game/UI/Map/Icons/tier_town.png"),
	"VILLAGE": preload("res://Game/UI/Map/Icons/tier_village.png"),
	"HAMLET": preload("res://Game/UI/Map/Icons/tier_hamlet.png"),
}

@export var notebook: Notebook

@onready var _view: MapView = $Panel/Margin/Rows/Body/View
@onready var _travel: TravelPanel = $Panel/Margin/Rows/Body/Travel
@onready var _title: Label = $Panel/Margin/Rows/Header/Title
@onready var _scale_label: Label = $Panel/Margin/Rows/Footer/Scale
@onready var _legend: HBoxContainer = $Panel/Margin/Rows/Legend
@onready var _site_legend: HBoxContainer = $Panel/Margin/Rows/SiteLegend

## How often an open overlay re-asks after the services in view. It is being read, so a shop knocked down a
## minute ago should be gone from it.
const _SERVICES_REFRESH_SECONDS := 30.0

## Most lines of a card that lists services.
const _LISTED_SERVICES := 10

## The legend's toggles, by the service kind or the group of sites each one hides.
var _toggles: Dictionary[String, CheckBox] = {}

## The parts of the legend that belong to some zooms only: what the closer ones draw, and what the wider ones do.
var _close_legend: Array[Control] = []
var _wide_legend: Array[Control] = []

## Stored as hidden, but nothing this legend has a toggle for - the web client may be newer. Kept as it is.
var _hidden_elsewhere: Array[String] = []

var _has_chart: bool = false

## Names the species whose habitat is shown, and clears it when pressed. Hidden while none is.
var _habitat_chip: Button

## Takes a grid reference or a place name; see [method _on_search].
var _search: LineEdit
var _grid_toggle: Button

## The places a name search found, offered to pick from when there is more than one.
var _results: PopupMenu
var _found: Array = []

## What a click on the map opens; see [method _on_context].
var _card: MapContextCard

## Puts the map in route mode, where a click adds a stop - see [member MapView.route_mode].
var _route_toggle: Button

## The place the card shows and where it was opened, so its detail can fill the card in when it arrives.
var _card_place_id := ""
var _card_at := Vector2.ZERO


func setup(source: MapSource, entities: Node) -> void:
	_view.mark_requested.connect(func(at: Vector2) -> void: mark_requested.emit(at))
	_view.context_requested.connect(_on_context)
	_view.dismissed.connect(_card.close)
	_view.place_selected.connect(func(place: Dictionary) -> void: place_selected.emit(place))
	_view.service_selected.connect(func(service: Dictionary) -> void: service_selected.emit(service))
	_view.interactive = true
	_view.can_travel = true
	_view.services_refresh_seconds = _SERVICES_REFRESH_SECONDS
	_view.setup(source, entities)
	_view.go_to_level(MapSource.OPENING_LEVEL)
	_wire_travel(entities)

	_habitat_chip.pressed.connect(func() -> void: source.set_habitat_species(0))
	source.habitat_species_changed.connect(_show_habitat_chip)
	source.places_found.connect(_on_places_found)
	source.place_detail_ready.connect(_on_place_detail)


## The panel picks who the map's orders go to; the view drafts the stops and draws every journey.
func _wire_travel(entities: EntityManager) -> void:
	_travel.entity_chosen.connect(func(entity_id: int) -> void:
		_view.order_entity_id = entity_id
		_travel.show_journey(entities.get_journey(entity_id))
		_view.queue_redraw()
	)
	_travel.go_pressed.connect(_send_draft)
	_travel.clear_pressed.connect(_leave_route_mode)
	_travel.stop_pressed.connect(func(entity_id: int) -> void:
		var none: Array[Vector3] = []
		MovementPilot.cancel_for(entity_id)
		MoveRequests.send_on_journey(entity_id, none)
	)
	_view.draft_changed.connect(func() -> void: _travel.show_draft(_view.draft, _view.order_entity_metres()))
	_travel.save_draft_pressed.connect(_save_draft_as_route)
	_travel.route_sent.connect(_send_along_route)
	_travel.route_renamed.connect(_rename_route)
	_travel.route_deleted.connect(func(route: Dictionary) -> void:
		notebook.delete(_ROUTES, route["key"], route["revision"])
	)
	notebook.collection_changed.connect(func(collection: String) -> void:
		if collection == _ROUTES:
			_travel.show_routes(notebook.entries(_ROUTES))
	)
	notebook.watch(_ROUTES)
	entities.journey_changed.connect(func(entity_id: int) -> void:
		if entity_id == _travel.chosen_entity_id():
			_travel.show_journey(entities.get_journey(entity_id))
	)
	entities.owned_bestias_changed.connect(func(_bestias: Array[BestiaInfo]) -> void: _show_travellers(entities))
	entities.controlled_entity_changed.connect(func(_previous: int, _now: int) -> void: _show_travellers(entities))


## A route starts where the entity it was planned for stands, so it can be walked back the other way too. Kept in
## map metres, as the web client keeps them; an empty name lets the server make one.
func _save_draft_as_route() -> void:
	var from: Variant = _view.order_entity_metres()
	if from == null or _view.draft.is_empty():
		return

	var points: Array[Vector2] = [from]
	points.append_array(_view.draft)
	notebook.put(_ROUTES, "", {"name": "", "waypoints": _points_json(points)}, 0)
	_leave_route_mode()


## An empty name gives the route its made name back.
func _rename_route(route: Dictionary, new_name: String) -> void:
	var value: Dictionary = route["value"]
	notebook.put(_ROUTES, route["key"], {"name": new_name, "waypoints": value.get("waypoints", [])}, route["revision"])


func _send_along_route(route: Dictionary, backwards: bool) -> void:
	var entity := _view.order_entity()
	if entity == null:
		return

	var points: Array[Vector2] = []
	for point in route["value"].get("waypoints", []):
		points.append(Vector2(float(point.get("east", 0.0)), float(point.get("north", 0.0))))
	if backwards:
		points.reverse()
	var route_name := str(route["value"].get("name", ""))
	MovementPilot.cancel_for(entity.entity_id)
	MoveRequests.send_on_journey(entity.entity_id, _view.waypoints_of(points), false, route_name, route["key"])


static func _points_json(points: Array[Vector2]) -> Array:
	var json := []
	for point in points:
		json.append({"east": point.x, "north": point.y})
	return json


## Orders go to the entity being driven until the player picks another, and again whenever it changes hands.
func _show_travellers(entities: EntityManager) -> void:
	var chosen := entities.get_controlled_entity_id()
	_view.order_entity_id = chosen
	_travel.show_entities(entities, chosen)


func _ready() -> void:
	add_to_group("world_blocking_ui")
	visible = false
	_build_legend()
	_build_habitat_chip()
	_build_search()
	_card = MapContextCard.new()
	_view.add_child(_card)
	# The view hears nothing while the pointer is on the card, so its hover card would stay over the buttons.
	_card.mouse_entered.connect(_view.clear_hover)
	($Panel/Margin/Rows/Footer/Help as Label).text = tr("MAP_HELP")


## A row with a toggle per service kind, and one with a toggle per group of sites and the symbols of the towns.
##
## Built here rather than laid out in the scene so the legend cannot list a different set of kinds from the one
## the map draws: both read [constant MapView.SERVICE_KINDS] and [constant MapSites.GROUPS].
func _build_legend() -> void:
	for kind in MapView.SERVICE_KINDS:
		var swatch := _swatch(MapView.SERVICE_ICON_PIXELS, func(canvas: Control) -> void:
			MapView.draw_service_glyph(canvas, canvas.size * 0.5, kind, MapView.SERVICE_ICON_PIXELS)
		)
		_legend.add_child(swatch)
		var toggle := _add_toggle(_legend, kind, tr("SERVICE_" + kind))
		if kind not in MapView.LANDMARK_KINDS:
			_close_legend.append_array([swatch, toggle])

	for group in MapSites.GROUPS:
		for kind: String in MapSites.GROUPS[group]:
			_site_legend.add_child(_icon_swatch(MapSites.icon_of(kind), MapSites.ICON_PIXELS, tr("FEATURE_" + kind)))
		_add_toggle(_site_legend, group, tr("MAP_" + group))

	for tier in MapView.TIERS:
		var swatch := _icon_swatch(_TIER_ICONS[tier], MapSites.ICON_PIXELS)
		var caption := Label.new()
		caption.text = tr("SETTLEMENT_TIER_" + tier)
		caption.theme_type_variation = &"SmallLabel"
		_site_legend.add_child(swatch)
		_site_legend.add_child(caption)
		_wide_legend.append_array([swatch, caption])


func _add_toggle(row: Control, hides: String, text: String) -> CheckBox:
	var check := CheckBox.new()
	check.text = text
	check.button_pressed = true
	check.focus_mode = Control.FOCUS_NONE
	check.add_theme_font_size_override("font_size", 12)
	check.toggled.connect(func(_on: bool) -> void: _on_legend_toggled())
	row.add_child(check)
	_toggles[hides] = check
	return check


static func _icon_swatch(icon: Texture2D, edge: float, hint := "") -> Control:
	var swatch := _swatch(edge, func(canvas: Control) -> void: MapView.draw_icon(canvas, icon, canvas.size * 0.5, edge))
	swatch.tooltip_text = hint
	swatch.mouse_filter = Control.MOUSE_FILTER_IGNORE if hint.is_empty() else Control.MOUSE_FILTER_PASS
	return swatch


## A square that [param draw_on] draws the symbol on, called with the square itself.
static func _swatch(edge: float, draw_on: Callable) -> Control:
	var swatch := Control.new()
	swatch.custom_minimum_size = Vector2.ONE * edge
	swatch.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	swatch.mouse_filter = Control.MOUSE_FILTER_IGNORE
	swatch.draw.connect(func() -> void: draw_on.call(swatch))
	return swatch


func _build_habitat_chip() -> void:
	_habitat_chip = Button.new()
	_habitat_chip.visible = false
	_habitat_chip.focus_mode = Control.FOCUS_NONE
	_habitat_chip.add_theme_font_size_override("font_size", 12)
	_habitat_chip.tooltip_text = tr("MAP_HABITAT_CLEAR")
	_title.get_parent().add_child(_habitat_chip)
	_title.get_parent().move_child(_habitat_chip, _title.get_index() + 1)


## The search box and the grid toggle, in the header before the close button.
func _build_search() -> void:
	var header := _title.get_parent()
	var close_button := header.get_node("Close")

	_search = LineEdit.new()
	_search.placeholder_text = tr("MAP_SEARCH_HINT")
	_search.custom_minimum_size = Vector2(260, 0)
	_search.add_theme_font_size_override("font_size", 13)
	_search.text_submitted.connect(_on_search)
	header.add_child(_search)
	header.move_child(_search, close_button.get_index())

	_grid_toggle = Button.new()
	_grid_toggle.text = tr("MAP_GRID")
	_grid_toggle.tooltip_text = tr("MAP_GRID_TIP")
	_grid_toggle.toggle_mode = true
	_grid_toggle.focus_mode = Control.FOCUS_NONE
	_grid_toggle.add_theme_font_size_override("font_size", 12)
	_grid_toggle.toggled.connect(func(on: bool) -> void:
		_view.show_grid = on
		grid_overlay_changed.emit(on)
	)
	header.add_child(_grid_toggle)
	header.move_child(_grid_toggle, close_button.get_index())

	_route_toggle = Button.new()
	_route_toggle.text = tr("MAP_ROUTE")
	_route_toggle.tooltip_text = tr("MAP_ROUTE_TIP")
	_route_toggle.toggle_mode = true
	_route_toggle.focus_mode = Control.FOCUS_NONE
	_route_toggle.add_theme_font_size_override("font_size", 12)
	_route_toggle.toggled.connect(_set_route_mode)
	header.add_child(_route_toggle)
	header.move_child(_route_toggle, close_button.get_index())

	_results = PopupMenu.new()
	_results.id_pressed.connect(func(index: int) -> void: _go_to_place(_found[index]))
	add_child(_results)


## A grid reference is answered here at once; anything else is asked of the server as a place name.
func _on_search(text: String) -> void:
	var wanted := text.strip_edges()
	if wanted.is_empty():
		_view.pin = null
		return

	var world := _view.world_size()
	var point := GridRef.parse(wanted, world.x, world.y)
	if not point.is_empty():
		_show_pin(Vector2(point["east"], point["north"]))
		return

	_view.source.find(wanted)


func _on_places_found(text: String, places: Array) -> void:
	if text != _search.text.strip_edges():
		return

	_found = places
	if places.is_empty():
		_search.text = ""
		_search.placeholder_text = tr("MAP_SEARCH_NONE") % text
		return

	if places.size() == 1:
		_go_to_place(places[0])
		return

	_results.clear()
	for i in places.size():
		_results.add_item("%s  ·  %s" % [_view.label_of(places[i]), _view.grid_ref_of(_position_of(places[i]))], i)
	_results.popup(Rect2i(Vector2i(_search.global_position + Vector2(0, _search.size.y)), Vector2i(int(_search.size.x), 0)))


func _go_to_place(place: Dictionary) -> void:
	_search.placeholder_text = tr("MAP_SEARCH_HINT")
	_view.select_place(place)
	_show_pin(_position_of(place))


static func _position_of(place: Dictionary) -> Vector2:
	return Vector2(float(place.get("x", 0.0)), float(place.get("y", 0.0)))


func _show_pin(at: Vector2) -> void:
	_view.pin = at
	_view.centre_on(at)
	_search.release_focus()


func _show_habitat_chip(species_id: int) -> void:
	var species := BestiaDB.get_instance().get_bestia(species_id) if species_id != 0 else null
	_habitat_chip.visible = species != null
	if species != null:
		_habitat_chip.text = tr("MAP_HABITAT_CHIP") % tr(species.name_key)


func _on_legend_toggled() -> void:
	var hidden_kinds := _hidden_elsewhere.duplicate()
	for kind in _toggles:
		if not _toggles[kind].button_pressed:
			hidden_kinds.append(kind)

	_view.hidden_kinds = hidden_kinds
	hidden_kinds_changed.emit(hidden_kinds)


## Shows what the player had switched off, as stored. Sets the toggles without them reporting back, so loading the
## setting does not also save it again.
func set_hidden_kinds(kinds: Array[String]) -> void:
	for kind in _toggles:
		_toggles[kind].set_pressed_no_signal(kind not in kinds)

	_hidden_elsewhere = kinds.filter(func(kind: String) -> bool: return not _toggles.has(kind))
	_view.hidden_kinds = kinds.duplicate()


## Shows the grid as the notebook has it, without reporting back, so loading the setting does not save it again.
func set_grid_overlay(on: bool) -> void:
	_grid_toggle.set_pressed_no_signal(on)
	_view.show_grid = on


## Called whenever the inventory changes, like [method Minimap.set_has_chart].
##
## Closes an open map rather than leaving it to the next keypress: the charts can go while it is being read -
## dropped, traded, or the last one used up - and what is on screen would otherwise stay there as a picture of
## ground the player can no longer see.
func set_gm_mana_layer(layer: GmManaLayerSMSG) -> void:
	_view.gm_mana_layer = layer


func set_has_chart(has_chart: bool) -> void:
	_has_chart = has_chart
	if not has_chart and visible:
		close()


## Warms the tiles the overlay will open onto, so the first press of M does not wait for the network.
##
## Returns the tile the player stands on at the overlay's zoom, or null when nothing was asked - no chart, an
## overlay already open and asking for itself, or no player yet. Sized from the window rather than from this
## control, which has no layout while it is hidden.
func warm() -> Variant:
	if not _has_chart or visible:
		return null

	return _view.prefetch_around_player(Vector2(get_viewport_rect().size))


func toggle() -> void:
	if visible:
		close()
	else:
		open()


## Opens the map centred on [param at] world metres rather than on the player - a click on the minimap.
func open_at(at: Vector2) -> void:
	open()
	if visible:
		_view.centre_on(at)


func open() -> void:
	if not _has_chart:
		return

	visible = true
	var entities := EntityManager.get_instance()
	if entities != null:
		_show_travellers(entities)
	# The zoom is deliberately left alone: [method setup] sets it once, and it is the view's own from then on.
	_view.centre_on_player()
	# Deliberately after centring: it follows for exactly one frame, so a player who opens the map while
	# running gets it centred on where they are rather than where they were when the scene loaded.
	_view.follow_player = false
	# The services on screen may be from before the player last walked away from this ground, and the moment
	# the map opens is the moment they are about to be read.
	_view.revalidate_services()
	_update_scale()
	_update_legend()
	_update_title()


func close() -> void:
	_card.close()
	_route_toggle.button_pressed = false
	visible = false


## Route mode keeps the draft only while it is on: leaving it is how a half-planned route is dropped.
func _set_route_mode(on: bool) -> void:
	_card.close()
	_view.route_mode = on
	if not on:
		_view.clear_draft()


## Clearing, saving and sending the draft each finish the plan, so the next click asks about the map again.
## The draft is cleared here too: with route mode already off the toggle does not fire.
func _leave_route_mode() -> void:
	_route_toggle.button_pressed = false
	_view.clear_draft()


func _send_draft() -> void:
	_view.send_draft()
	_route_toggle.button_pressed = false


## The context card for [param hit] - see [method MapView.hit_at] - with what can be done there.
func _on_context(hit: Dictionary, at: Vector2, services: Array = []) -> void:
	var world: Vector2 = hit["world"]
	var entry: Dictionary = hit.get("entry", {})
	var title := tr("MAP_GROUND")
	var lines: Array[String] = []
	var actions: Array[Dictionary] = [{"label": tr("MAP_GO"), "run": func() -> void: _view.travel_to(world)}]
	actions.append({"label": tr("MAP_ADD_TO_ROUTE"), "run": func() -> void: _add_to_route(world)})

	_card_place_id = ""
	match hit["kind"]:
		"place":
			var what := _view.kind_of(entry)
			title = _view.label_of(entry)
			if title.is_empty():
				title = what
			elif what != title:
				lines.append(what)
			if entry.get("region") != null:
				lines.append(str(entry["region"]))
			# What the view has drawn at once, and the whole town from the server a moment later - see
			# [method _on_place_detail] - since at coarse zooms no service is drawn at all.
			if services.is_empty():
				services = _view.services_of_settlement(title)
				_card_place_id = str(entry.get("id", ""))
				_card_at = at
				_view.source.place_detail(_card_place_id)
			for service: Dictionary in _nearest_of_each(services, world):
				var at_service := _position_of(service)
				actions.append({
					"label": tr("MAP_GO_TO") % _view.service_label(service),
					"run": func() -> void: _view.travel_to(at_service),
				})
		"group":
			title = tr("MAP_HOVER_GROUP") % [_view.service_label(entry), hit["members"].size()]
			actions = _choices_among(hit["members"], at)
			if hit["members"].size() > actions.size():
				lines.append(tr("MAP_GROUP_MORE") % (hit["members"].size() - actions.size()))
		"service":
			title = _view.service_label(entry)
			lines.append(_view.service_hours(entry))
		"mark":
			title = str(entry["name"])
			lines.append(tr("MAP_HOVER_MARK"))
			var index: int = hit["index"]
			actions.append({"label": tr("MAP_RENAME"), "run": func() -> void: mark_rename_requested.emit(index)})
			actions.append({"label": tr("MAP_DELETE"), "run": func() -> void: mark_delete_requested.emit(index)})
		"bestia":
			title = tr("MAP_HOVER_BESTIA")
		_:
			actions.append({"label": tr("MAP_MARK_HERE"), "run": func() -> void: mark_requested.emit(world)})
			var scry := ScryView.get_instance()
			if scry != null and scry.scry_level() > 0 and not scry.is_open():
				actions.append({"label": tr("MAP_SCRY_HERE"), "run": func() -> void: scry.scry_at(_view.tile_of_metres(world))})

	var grid_ref := _view.grid_ref_of(world)
	lines.append(grid_ref)
	var from: Variant = _view.order_entity_metres()
	if from != null:
		lines.append(tr("MAP_DISTANCE") % _distance_text(world.distance_to(from)))

	_card.present(at, title, lines, actions, grid_ref)


## One button per service of a group, the nearest first, each opening the card of that one.
func _choices_among(members: Array[Dictionary], at: Vector2) -> Array[Dictionary]:
	var from: Vector2 = _view.order_entity_metres() if _view.order_entity_metres() != null else _view.centre
	var by_distance := members.duplicate()
	by_distance.sort_custom(func(a: Dictionary, b: Dictionary) -> bool:
		return _position_of(a).distance_squared_to(from) < _position_of(b).distance_squared_to(from)
	)
	var choices: Array[Dictionary] = []
	for member: Dictionary in by_distance.slice(0, _LISTED_SERVICES):
		choices.append({
			"label": "%s  ·  %s" % [_view.service_label(member), _distance_text(_position_of(member).distance_to(from))],
			"run": func() -> void:
				_view.select_service(member)
				_on_context({"kind": "service", "world": _position_of(member), "entry": member}, at),
		})
	return choices


## Of [param services] the one nearest [param to] of everything that reads the same: a city has dozens of merchants.
func _nearest_of_each(services: Array, to: Vector2) -> Array:
	var nearest := {}
	for service: Dictionary in services:
		var label := _view.service_label(service)
		var distance := _position_of(service).distance_squared_to(to)
		if not nearest.has(label) or distance < _position_of(nearest[label]).distance_squared_to(to):
			nearest[label] = service
	return nearest.values()


## Fills the open card in with every service of its town, once the server has said what they are.
func _on_place_detail(place_id: String, detail: Dictionary) -> void:
	if place_id != _card_place_id or not _card.visible or detail.is_empty():
		return

	var place: Dictionary = detail.get("place", {}).duplicate()
	place["region"] = detail.get("region")
	var services: Array = detail.get("services", [])
	if services.is_empty():
		return
	_on_context({"kind": "place", "world": _position_of(place), "entry": place}, _card_at, services)


func _add_to_route(world: Vector2) -> void:
	_route_toggle.button_pressed = true
	_view.add_stop(world)


static func _distance_text(metres: float) -> String:
	return "%.1f km" % (metres / 1000.0) if metres >= 1000.0 else "%d m" % int(metres)


func _process(_delta: float) -> void:
	if visible:
		_update_scale()
		_update_legend()
		_travel.show_origin(_view.order_entity_metres())


## Shows only what this zoom draws, so the legend never offers toggles for icons the map is not showing.
##
## The entries are hidden rather than a row: the rows keep their height, so zooming across the boundary does
## not resize the map under the cursor and shift the ground the player was zooming towards.
func _update_legend() -> void:
	for entry in _close_legend:
		entry.visible = _view.draws_services()
	for entry in _wide_legend:
		entry.visible = _view.draws_town_symbols()


## The scale, and the grid reference under the cursor - or of the middle of the map while the cursor is off it.
func _update_scale() -> void:
	var metres_per_pixel := pow(2.0, _view.level)
	var under: Variant = _view.world_under_mouse()
	var ref := _view.grid_ref_of(under if under != null else _view.centre)
	_scale_label.text = "%d m / px  -  L%d    %s" % [int(metres_per_pixel), _view.level, ref]


func _input(event: InputEvent) -> void:
	if not visible:
		return

	if not event is InputEventKey or not event.pressed:
		return

	# Typing in the search box is not a shortcut.
	var typing := _search.has_focus()
	match event.keycode:
		KEY_G when not typing:
			_grid_toggle.button_pressed = not _grid_toggle.button_pressed
		KEY_R when not typing:
			_route_toggle.button_pressed = not _route_toggle.button_pressed
		KEY_ENTER, KEY_KP_ENTER when _view.route_mode and not typing:
			_send_draft()
		# Escape undoes one thing at a time - the card, then route mode, then the map - and is consumed so it
		# does not also reach whatever else listens for it.
		KEY_ESCAPE:
			if _card.visible:
				_card.close()
			elif _view.route_mode:
				_route_toggle.button_pressed = false
			else:
				close()
		_:
			return
	get_viewport().set_input_as_handled()


## Names the map after wherever the player is standing.
##
## Read when the map opens rather than kept in step with a signal: the map re-centres on the player every
## time it opens and does not follow them afterwards, so the name and the view are captured at the same
## moment and cannot drift apart while it is being panned.
##
## Falls back to the static title against a server that sends no place - the same reason
## [code]location_panel.gd[/code] stays hidden rather than showing "Unknown".
func _update_title() -> void:
	var entity_manager := EntityManager.get_instance()
	var player: Entity = entity_manager.get_controlled_entity() if entity_manager else null
	if player == null:
		return

	var place: PlaceComponentSMSG = player.get_place()
	if place == null or place.Name.is_empty():
		return

	_title.text = place.Name


## The player's own marks. Editable here, unlike on the minimap: this is the view with room to aim in.
func set_marks(marks: MapMarks) -> void:
	_view.marks = marks


## What the map prints for a place, so a caller putting one on the compass labels it the same way.
func label_of(place: Dictionary) -> String:
	return _view.label_of(place)


## What the map prints for a service, for the same reason as [method label_of].
func service_label(service: Dictionary) -> String:
	return _view.service_label(service)


## [param world] metres in the viewport's coordinates, as the map shows them now.
func viewport_position_of(world: Vector2) -> Vector2:
	return _view.viewport_position_of(world)


func redraw() -> void:
	_view.queue_redraw()
