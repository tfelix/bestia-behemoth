class_name MapSource
extends Node

## Fetches the map from the api-server and keeps it, see [MapTileCache]. Shared by every view of the map, so panning
## the overlay warms the minimap and the other way round.
##
## Asked with the ticket the zone hands over in [code]AuthenticationSuccess[/code], which lives as long as the
## connection, under the selected master's id. See [method ConnectionManager.http_ticket].
##
## A chart is an item, so the inventory already says when the player's charts change: [code]ui.gd[/code] calls
## [method set_charts].
##
## Beside what the views show, this walks everything charted down to [constant OPENING_LEVEL] in the background and
## keeps it on disk. That is what lets the map open with the api-server down.

## [method picture] has something new for [param key].
signal tile_ready(key: String)

## The player has charted none of the ground of [param key].
signal tile_absent(key: String)

## What stands on [param keys], or the markers over them, changed.
signal layers_changed(keys: Array[String])

## The names of the country and the seas arrived or changed; see [method regions].
signal regions_changed

## World geometry and the level range, from the map's [code]/meta[/code]. Nothing can be addressed before it.
signal meta_ready(meta: Dictionary)

## A habitat overlay for [param key] arrived, for the species set with [method set_habitat_species].
signal habitat_ready(key: String)
## The species whose habitat is shown changed; 0 when none is.
signal habitat_species_changed(species_id: int)

## The answer to [method find] for [param text]: place entries like [method places_at]'s, best first.
signal places_found(text: String, places: Array)

## The answer to [method place_detail]: [code]{place, region, services}[/code], or empty on any failure - an
## uncharted place among them.
signal place_detail_ready(place_id: String, detail: Dictionary)

## The server refused this client's ticket, so nothing more will be asked for.
signal map_unavailable()

## The level the overlay first opens at, and the finest one the background fill keeps whole, so that what opens is
## there wherever the player has charted.
##
## A fully charted 128 km world is about 5,300 tiles from here up, some 120 MB. Level 2 would be 16,000 more and
## level 0 250,000: finer tiles are kept as they are looked at, and a view enlarges a coarser one until then.
const OPENING_LEVEL := 3

## The finest level the names of the country and the seas are lettered at.
const REGIONS_MIN_LEVEL := 4

## Concurrent requests. Godot's HTTPRequest is one-at-a-time per node, so this is literally a node count.
const _POOL_SIZE := 6

## How many of the pool's connections [method prefetch] and the fill may hold at once, so that a view which starts
## drawing is never queued behind tiles nobody looks at.
const _BACKGROUND_SLOTS := 2

## Most of the world is uncharted, so what is absent is remembered like what is there. Capped for a player panning
## across an empty world, and well above what the views show at once.
const _MAX_ABSENT := 4096

## How long a request that failed, or was turned away by a busy server, is left alone.
const _RETRY_AFTER_SECONDS := 5.0

## How long an answer may take. A connection that went dead says nothing, and would hold its request for the session.
const _TIMEOUT_SECONDS := 30.0

## Most tiles one request for the layers may name.
const _LAYER_TILES := 64

## Most habitat overlays kept, the oldest that is off screen dropped first. A large window may show more than this.
const _MAX_HABITAT := 120

## Attempts at the map's [code]/meta[/code], and the wait between them. Without it nothing can be addressed, and the
## api-server or the zone behind it may still be starting.
const _META_ATTEMPTS := 10
const _META_RETRY_SECONDS := 1.5

## How often [code]/meta[/code] is re-asked once the quick attempts are spent, for the rest of the session.
const _META_PATIENT_SECONDS := 30.0

## How long one [code]/meta[/code] may take before it counts as failed. Godot on Windows takes 30 s to give up on a
## refused connection (measured), which would be how long the map kept on disk takes to appear.
const _META_TIMEOUT_SECONDS := 5.0

const _CACHE_ROOT := "user://mapcache/"

## The last [code]/meta[/code] that answered, for a session that cannot reach the api-server.
const _META_FILE := "meta.json"

const _PNG_SIGNATURE := [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]

enum Kind { PICTURE, HABITAT, LAYERS, REGIONS }

## One request.
class Ask:
	var kind: Kind
	## The tile, or for the layers the tiles as the query names them.
	var key := ""
	var tiles: Array[Vector2i] = []
	var level := 0
	## The charts held when it was sent: an answer from before a change says nothing about after it.
	var charts := ""
	var marker_revision := 0
	var is_for_fill := false

	func _init(of_kind: Kind, of_key := "") -> void:
		kind = of_kind
		key = of_key

	func id() -> String:
		return id_of(kind, key)

	## What a failure is remembered under. The layers as one, since the next request names other tiles.
	static func id_of(of_kind: Kind, of_key: String) -> String:
		return "%d:%s" % [of_kind, "" if of_kind == Kind.LAYERS else of_key]

## What one view is looking at.
class Shown:
	var level := 0
	var window := Rect2i()
	var middle := Vector2i()
	## The tiles in the window, nearest its middle first.
	var keys: Array[String] = []
	## The same and one more all round, in rows, for the names that reach into the window.
	var around: Array[Vector2i] = []
	## Layers confirmed before this are asked for again, on the [method Time.get_ticks_msec] clock.
	var confirmed_since := 0

## World geometry, empty until [signal meta_ready].
var meta: Dictionary = {}

## The species whose habitat the map shows, or 0.
var habitat_species: int = 0

## Counts the changes to what each level has standing on it, and to what holds for all of them.
var _level_changes: Dictionary[int, int] = {}
var _common_changes := 0

var _cache := MapTileCache.new()

## The services and markers on each tile, by level and then by tile key. Memory only: both are the world as it is now.
var _services: Dictionary[int, Dictionary] = {}
var _markers: Dictionary[int, Dictionary] = {}

## When each tile's layers were last confirmed, and at which marker revision.
var _layers_confirmed: Dictionary[String, int] = {}
var _markers_confirmed: Dictionary[String, int] = {}
var _layers_in_flight: Dictionary[String, bool] = {}

## The ETag of each set of tiles asked for as one, by level and then by the set as the query names it.
var _layers_etags: Dictionary[int, Dictionary] = {}

## The marker revision the zone last named.
var _marker_revision := 0

## Habitat overlays, as "species/level/x/y" -> [Texture2D].
var _habitat: Dictionary[String, Texture2D] = {}

## Requests by [method Ask.id] that found nothing charted, and those that failed with the earliest millisecond they
## may be sent again.
var _absent: Dictionary[String, bool] = {}
var _retry_after: Dictionary[String, int] = {}

var _idle: Array[HTTPRequest] = []
var _in_flight: Dictionary[String, Ask] = {}

## What each view shows, by its instance id.
var _shown: Dictionary[int, Shown] = {}

## Tiles asked for ahead of need, by [method prefetch], next one last.
var _ahead: Array[String] = []

## The tiles the fill has still to visit, as (level, x, y), coarsest first, and how far it has got.
var _fill: Array[Vector3i] = []
var _fill_at := 0

## Tiles the fill waits to hear about: their answer goes to disk only and carries the walk on underneath.
var _fill_waiting: Dictionary[String, Vector3i] = {}

## Tiles the fill passed whose places are not kept yet, by level.
var _fill_places: Dictionary[int, Array] = {}

## The worker task deleting old worlds, or -1.
var _discarding := -1

## Set once the server has refused our ticket. Nothing clears it: a reconnect gets a fresh ticket and, with a fresh
## Game scene, a fresh one of these.
var _refused: bool = false

## Set while [member meta] is the one kept on disk. Nothing but [code]/meta[/code] is requested meanwhile: a tile's URL
## names no world, so those of a regenerated one would be filed under the old one's directory.
var _offline: bool = false


## The zoom levels [param of_meta] has tiles for, finest first. A view rests on these and no others.
static func levels_of(of_meta: Dictionary) -> Array[int]:
	var levels: Array[int] = []
	for level: Variant in of_meta.get("levels", []):
		levels.append(int(level))
	levels.sort()
	return levels


## The one of [param levels] nearest [param wanted], the finer of two equally near ones: a map a step too close still
## shows where the player stands.
static func nearest_level(levels: Array[int], wanted: int) -> int:
	var nearest: int = levels[0]
	for served in levels:
		if absi(served - wanted) < absi(nearest - wanted):
			nearest = served
	return nearest


static func key_of(level: int, tx: int, ty: int) -> String:
	return "%d/%d/%d" % [level, tx, ty]


## What makes two service entries the same service. The kind as well as the id, because a building's id and a
## ward stone's are numbered by different things and are not promised not to meet.
static func service_identity(service: Dictionary) -> String:
	return "%s:%s" % [service.get("kind"), service.get("id")]


func _ready() -> void:
	for i in _POOL_SIZE:
		var request := HTTPRequest.new()
		request.name = "TileRequest%d" % i
		request.timeout = _TIMEOUT_SECONDS
		add_child(request)
		_idle.append(request)


func _exit_tree() -> void:
	_cache.close()
	if _discarding >= 0:
		WorkerThreadPool.wait_for_task_completion(_discarding)


func _process(_delta: float) -> void:
	if not _cache.is_decoding():
		return

	var broken: Array[String] = []
	for key in _cache.finish_decoding(broken):
		tile_ready.emit(key)
	for key in broken:
		push_warning("MapSource: tile %s was not a readable PNG" % key)
		_back_off(Ask.new(Kind.PICTURE, key))


## Asks for the world geometry, retrying until it answers. Safe to call more than once.
func fetch_meta() -> void:
	if meta.is_empty() and _may_ask_meta():
		_fetch_meta_once(1)


## Says what [param view] shows now: the tiles of [param level] in [param window], with [param middle] of them in the
## centre. What is missing or out of date is fetched nearest the centre first, and what the view showed before and no
## longer does is dropped. Layers confirmed before [param confirmed_since] are asked for again.
func show(view: Object, level: int, window: Rect2i, middle: Vector2i, confirmed_since: int) -> void:
	var shown: Shown = _shown.get(view.get_instance_id())
	if shown == null:
		shown = Shown.new()
		_shown[view.get_instance_id()] = shown

	shown.confirmed_since = confirmed_since
	if shown.level != level or shown.window != window or shown.middle != middle:
		shown.level = level
		shown.window = window
		shown.middle = middle
		_list_tiles(shown)
	_pump()


func stop_showing(view: Object) -> void:
	_shown.erase(view.get_instance_id())


func _list_tiles(shown: Shown) -> void:
	var tiles: Array[Vector2i] = []
	for ty in range(shown.window.position.y, shown.window.end.y):
		for tx in range(shown.window.position.x, shown.window.end.x):
			tiles.append(Vector2i(tx, ty))
	tiles.sort_custom(func(a: Vector2i, b: Vector2i) -> bool:
		return a.distance_squared_to(shown.middle) < b.distance_squared_to(shown.middle)
	)
	shown.keys.clear()
	for tile in tiles:
		shown.keys.append(key_of(shown.level, tile.x, tile.y))

	shown.around.clear()
	var wide := shown.window.grow(1).intersection(Rect2i(Vector2i.ZERO, _tiles_across(shown.level)))
	for ty in range(wide.position.y, wide.end.y):
		for tx in range(wide.position.x, wide.end.x):
			shown.around.append(Vector2i(tx, ty))


## The picture of [param key], or null while there is none to draw; [signal tile_ready] says when that changes.
func picture(key: String) -> Texture2D:
	return _cache.texture(key)


## Like [method picture], without fetching one from disk: for a picture that would only be a nicety.
func picture_in_memory(key: String) -> Texture2D:
	return _cache.texture_in_memory(key)


## Whether the player is known to have charted none of [param key].
func is_absent(key: String) -> bool:
	return _absent.has(Ask.id_of(Kind.PICTURE, key))


## Changes whenever [method places_at], [method services_at], [method markers_at] or [method regions] would answer
## something else for [param level].
func layers_version(level: int) -> int:
	return _common_changes + _level_changes.get(level, 0)


## Everything known to stand on the ground of [param level]. Each entry carries [code]id[/code], [code]kind[/code],
## [code]x[/code] and [code]y[/code] in world metres, and [code]name[/code], [code]tier[/code] and [code]poi[/code],
## any of which may be JSON null. A name is generated and English; kinds, tiers and pois are enum names.
func places_at(level: int) -> Array:
	return _entries_of(_cache.places_at(level))


## The services known at [param level]: [code]id[/code], [code]kind[/code] (a [code]MapService[/code] enum name),
## [code]x[/code], [code]y[/code], and [code]business[/code], [code]settlement[/code], [code]openFrom[/code] and
## [code]openTo[/code], any of which may be JSON null. The hours are in-game hours of the day.
func services_at(level: int) -> Array:
	return _entries_of(_services.get(level, {}))


## The same for the one tile [param key].
func services_on(key: String) -> Array:
	return _services.get(int(key.get_slice("/", 0)), {}).get(key, [])


## The markers known at [param level], each once however many tiles it touches: [code]id[/code], [code]style[/code],
## [code]label[/code] and a circle's [code]east, north, radius[/code] or a polygon's [code]points[/code].
func markers_at(level: int) -> Array:
	var once := {}
	for marker: Dictionary in _entries_of(_markers.get(level, {})):
		once[str(marker.get("id"))] = marker
	return once.values()


## The country and the seas the player has charted some of: [code]{id, name, x, y, water, spanMetres}[/code].
func regions() -> Array:
	return _cache.regions


static func _entries_of(by_tile: Dictionary) -> Array:
	var all: Array = []
	for key in by_tile:
		all.append_array(by_tile[key])
	return all


## Places within [param radius] metres of [param at], nearest first, at most [param limit] of them, out of what is
## already here.
func places_near(at: Vector2, radius: float, limit: int) -> Array:
	var distance_of := {}
	for level in levels_of(meta):
		var span := _tile_span(level)
		var by_tile := _cache.places_at(level)
		for ty in range(floori((at.y - radius) / span), floori((at.y + radius) / span) + 1):
			for tx in range(floori((at.x - radius) / span), floori((at.x + radius) / span) + 1):
				for place: Dictionary in by_tile.get(key_of(level, tx, ty), []):
					var distance := Vector2(float(place["x"]), float(place["y"])).distance_to(at)
					if distance <= radius:
						# Every level lists it again, so by its id.
						distance_of[place["id"]] = [distance, place]

	var found := distance_of.values()
	found.sort_custom(func(a: Array, b: Array) -> bool: return a[0] < b[0])
	return found.slice(0, limit).map(func(near: Array) -> Dictionary: return near[1])


## Shows where [param species_id] lives on the map, or nothing for 0. The server answers only for a species
## the master has seen.
func set_habitat_species(species_id: int) -> void:
	if species_id == habitat_species:
		return

	habitat_species = species_id
	_habitat.clear()
	habitat_species_changed.emit(species_id)
	_pump()


## The habitat overlay for [param key], or null when there is none yet or no species is shown.
func habitat_of(key: String) -> Texture2D:
	return _habitat.get(_habitat_key(key))


func _habitat_key(key: String) -> String:
	return "%d/%s" % [habitat_species, key]


## The zone says the markers are at [param revision] now, so every tile's are asked for again.
func set_marker_revision(revision: int) -> void:
	_marker_revision = revision
	_pump()


## Fetches [param tiles] of [param level] while nothing on screen is waiting, the first ones first. Takes the place of
## what an earlier call asked for.
func prefetch(level: int, tiles: Array[Vector2i]) -> void:
	_ahead.clear()
	for tile in tiles:
		var key := key_of(level, tile.x, tile.y)
		if _needs_picture(key) or _needs_check(key):
			_ahead.append(key)
	_ahead.reverse()
	_pump()


## The charts the player holds now, as anything that names each one.
##
## What is already here stays on screen and is asked about again: for a chart gained nearly every tile is still the
## same, and for a chart lost the server answers that the ground is not there.
func set_charts(held: Array[String]) -> void:
	_cache.set_charts(PackedStringArray(held))
	_habitat.clear()
	_absent.clear()
	_retry_after.clear()
	_layers_confirmed.clear()
	_start_fill()


## Whether there is any point sending a request at all: not before the zone has authenticated the connection, nor
## before a master is selected.
func _may_request() -> bool:
	return not _offline and not meta.is_empty() and _may_ask_meta()


func _may_ask_meta() -> bool:
	return not _refused and not ConnectionManager.http_ticket().is_empty() and _master_id() >= 0


func _fetch_meta_once(attempt: int) -> void:
	var request := HTTPRequest.new()
	request.timeout = _META_TIMEOUT_SECONDS
	add_child(request)
	request.request_completed.connect(
		func(result: int, code: int, _response_headers: PackedStringArray, body: PackedByteArray) -> void:
			request.queue_free()
			if not _accept_meta(result, code, body):
				_retry_meta(attempt)
	)

	var err := request.request(_map_base() + "/meta", _headers())
	if err != OK:
		push_warning("MapSource: could not start /meta request: %s" % err)
		request.queue_free()
		_retry_meta(attempt)


## Whether the answer was usable. Warns about what it rejected, so a retried failure is still visible.
func _accept_meta(result: int, code: int, body: PackedByteArray) -> bool:
	if code == 401:
		_refuse()
		return false

	if result != HTTPRequest.RESULT_SUCCESS or code != 200:
		push_warning("MapSource: /meta failed (result=%s, code=%s)" % [result, code])
		return false

	var answer: Variant = JSON.parse_string(body.get_string_from_utf8())
	if not answer is Dictionary or levels_of(answer).is_empty():
		push_warning("MapSource: /meta was not an object with levels")
		return false

	_offline = false
	_use_meta(answer)

	var file := FileAccess.open(_cache_root() + _META_FILE, FileAccess.WRITE)
	if file != null:
		file.store_buffer(body)
		file.close()
	_discard_old_worlds()
	return true


## Draws from the [code]/meta[/code] kept by the last session that reached the api-server, if there is one and
## nothing better has arrived.
func _use_stored_meta() -> void:
	var path := _cache_root() + _META_FILE
	if not meta.is_empty() or not FileAccess.file_exists(path):
		return

	var stored: Variant = JSON.parse_string(FileAccess.get_file_as_string(path))
	if not stored is Dictionary or levels_of(stored).is_empty():
		return

	push_warning(
		"MapSource: the api-server is not answering; drawing the map cached for %s" % stored.get("worldMapVersion")
	)
	_offline = true
	_use_meta(stored)


## The version names the directory, so a regenerated world or a restyled map never shows an older one's pictures.
func _use_meta(answer: Dictionary) -> void:
	var is_same_world := str(answer.get("worldMapVersion")) == str(meta.get("worldMapVersion"))
	meta = answer
	if not is_same_world:
		_cache.open(_world_dir() + "m%d/" % _master_id())
		for remembered: Dictionary in [
			_services, _markers, _markers_confirmed, _layers_confirmed, _layers_etags, _absent, _retry_after,
		]:
			remembered.clear()
		_ahead.clear()
	_common_changes += 1
	meta_ready.emit(meta)
	_start_fill()


## Asks for the charted places whose names contain [param text]; answered by [signal places_found], an empty
## list on any failure. Outside the pool: a search is one request the player is waiting on, not a tile.
func find(text: String) -> void:
	_ask_json("/find?q=" + text.uri_encode(), func(found: Variant) -> void:
		places_found.emit(text, found if found is Array else [])
	)


## Asks for one place, the region it lies in and every standing service it has; see [signal place_detail_ready].
func place_detail(place_id: String) -> void:
	_ask_json("/places/" + place_id.uri_encode(), func(detail: Variant) -> void:
		place_detail_ready.emit(place_id, detail if detail is Dictionary else {})
	)


## One request of its own; [param on_answer] gets the parsed answer, or null on any failure.
func _ask_json(path: String, on_answer: Callable) -> void:
	var request := HTTPRequest.new()
	request.timeout = _TIMEOUT_SECONDS
	add_child(request)
	request.request_completed.connect(
		func(result: int, code: int, _response_headers: PackedStringArray, body: PackedByteArray) -> void:
			request.queue_free()
			var succeeded := result == HTTPRequest.RESULT_SUCCESS and code == 200
			on_answer.call(JSON.parse_string(body.get_string_from_utf8()) if succeeded else null)
	)

	if request.request(_map_base() + path, _headers()) != OK:
		request.queue_free()
		on_answer.call(null)


func _retry_meta(attempt: int) -> void:
	if _refused:
		return

	# At the first failure rather than the last: the stored answer is as good now as it will be in fifteen seconds.
	_use_stored_meta()

	if attempt == _META_ATTEMPTS:
		push_warning(
			"MapSource: /meta failed %d times; asking every %d s from now on" % [attempt, int(_META_PATIENT_SECONDS)]
		)

	var wait := _META_RETRY_SECONDS if attempt < _META_ATTEMPTS else _META_PATIENT_SECONDS
	await get_tree().create_timer(wait).timeout

	# Another attempt may have landed - or the ticket been refused - while this one was waiting.
	if (meta.is_empty() or _offline) and not _refused:
		_fetch_meta_once(attempt + 1)


func _pump() -> void:
	while not _idle.is_empty() and _may_request():
		var ask := _next_for_views()
		if ask == null and _idle.size() > _POOL_SIZE - _BACKGROUND_SLOTS:
			ask = _next_in_background()
		if ask == null:
			return
		_send(ask)


## What the views need most: one request brings every name on screen, then come the pictures that are missing, and
## last those that only might have changed.
func _next_for_views() -> Ask:
	for shown: Shown in _shown.values():
		var due := _layers_due(shown)
		if not due.is_empty():
			return _layers_ask(shown.level, due)

	if _shown.values().any(func(shown: Shown) -> bool: return shown.level >= REGIONS_MIN_LEVEL):
		if _needs_regions():
			return Ask.new(Kind.REGIONS)

	var needs: Array[Callable] = [_needs_picture, _needs_habitat, _needs_check]
	for need in needs:
		var longest := 0
		for shown: Shown in _shown.values():
			longest = maxi(longest, shown.keys.size())
		# In turns, so that the minimap does not wait for the whole overlay.
		for rank in longest:
			for shown: Shown in _shown.values():
				if rank < shown.keys.size() and need.call(shown.keys[rank]):
					var is_habitat := need == _needs_habitat
					return Ask.new(
						Kind.HABITAT if is_habitat else Kind.PICTURE,
						_habitat_key(shown.keys[rank]) if is_habitat else shown.keys[rank]
					)
	return null


## The ground around the player first: it is what is about to be looked at.
func _next_in_background() -> Ask:
	while not _ahead.is_empty():
		var key: String = _ahead.pop_back()
		if _needs_picture(key) or _needs_check(key):
			return Ask.new(Kind.PICTURE, key)

	if not _fill.is_empty() and _needs_regions():
		return Ask.new(Kind.REGIONS)
	return _next_fill()


func _needs_picture(key: String) -> bool:
	return not _cache.holds(key) and _may_send(Kind.PICTURE, key)


## Whether a picture that is here has not been confirmed since the charts changed.
func _needs_check(key: String) -> bool:
	return _cache.holds(key) and not _cache.is_current(key) and _may_send(Kind.PICTURE, key)


func _needs_habitat(key: String) -> bool:
	return habitat_species != 0 and habitat_of(key) == null and not is_absent(key) \
			and _may_send(Kind.HABITAT, _habitat_key(key))


func _needs_regions() -> bool:
	return not _cache.has_current_regions() and _may_send(Kind.REGIONS)


func _may_send(kind: Kind, key := "") -> bool:
	var id := Ask.id_of(kind, key)
	return not _absent.has(id) and not _in_flight.has(id) and not _is_backing_off(id)


func _is_backing_off(id: String) -> bool:
	return Time.get_ticks_msec() < _retry_after.get(id, 0)


## The tiles [param shown] needs the layers of, at most [constant _LAYER_TILES].
##
## New ground is asked for by itself. When any of the rest is due, all of it is asked for again, in the same sets as
## the last time: an ETag stands for one set of tiles, and that is what makes the usual answer a 304.
func _layers_due(shown: Shown) -> Array[Vector2i]:
	if _is_backing_off(Ask.id_of(Kind.LAYERS, "")):
		return []

	var unknown: Array[Vector2i] = []
	for from in range(0, shown.around.size(), _LAYER_TILES):
		var part := shown.around.slice(from, from + _LAYER_TILES)
		var is_due := false
		var is_waiting := false
		for tile in part:
			var key := key_of(shown.level, tile.x, tile.y)
			if _layers_in_flight.has(key):
				is_waiting = true
			elif not _layers_confirmed.has(key):
				unknown.append(tile)
			elif _layers_confirmed[key] < shown.confirmed_since or _markers_confirmed.get(key) != _marker_revision:
				is_due = true
		if is_due and not is_waiting:
			return part
	return unknown.slice(0, _LAYER_TILES)


func _layers_ask(level: int, tiles: Array[Vector2i]) -> Ask:
	var ask := Ask.new(Kind.LAYERS, ",".join(tiles.map(func(tile: Vector2i) -> String: return "%d.%d" % [tile.x, tile.y])))
	ask.level = level
	ask.tiles = tiles
	return ask


func _send(ask: Ask) -> void:
	ask.charts = _cache.charts()
	ask.marker_revision = _marker_revision

	var etag := ""
	var path := ""
	match ask.kind:
		Kind.PICTURE:
			path = "/t/%s.png" % ask.key
			etag = _cache.etag_of(ask.key)
		Kind.HABITAT:
			path = "/h/%s.png" % ask.key
		Kind.LAYERS:
			path = "/layers/%d?tiles=%s&rev=%d" % [ask.level, ask.key, ask.marker_revision]
			etag = _layers_etags.get(ask.level, {}).get(ask.key, "")
			for tile in ask.tiles:
				_layers_in_flight[key_of(ask.level, tile.x, tile.y)] = true
		Kind.REGIONS:
			path = "/regions"
			etag = _cache.regions_etag()

	var headers := _headers()
	if not etag.is_empty():
		headers.append("If-None-Match: " + etag)

	var request: HTTPRequest = _idle.pop_back()
	# The layers by what carries them, since a view and the fill may ask for the same tiles at the same time.
	var slot := ask.id() + (str(request.name) if ask.kind == Kind.LAYERS else "")
	_in_flight[slot] = ask
	var handler := func(
		result: int, code: int, response_headers: PackedStringArray, body: PackedByteArray
	) -> void:
		_free(slot, request)
		_on_answer(ask, result, code, response_headers, body)
		_pump()

	# One shot, because the node is reused and would otherwise answer every request it ever carried.
	request.request_completed.connect(handler, CONNECT_ONE_SHOT)
	if request.request(_map_base() + path, headers) != OK:
		request.request_completed.disconnect(handler)
		_back_off(ask)
		_free(slot, request)


func _free(slot: String, request: HTTPRequest) -> void:
	var ask := _in_flight[slot]
	_in_flight.erase(slot)
	for tile in ask.tiles:
		_layers_in_flight.erase(key_of(ask.level, tile.x, tile.y))
	_idle.append(request)


func _on_answer(ask: Ask, result: int, code: int, headers: PackedStringArray, body: PackedByteArray) -> void:
	if result != HTTPRequest.RESULT_SUCCESS:
		_back_off(ask)
		return

	match code:
		200:
			_accept(ask, headers, body)
		304:
			_accept_unchanged(ask)
		401:
			_refuse()
		404 when ask.kind in [Kind.PICTURE, Kind.HABITAT]:
			_accept_absent(ask)
		_:
			push_warning("MapSource: %s returned %s" % [ask.id(), code])
			_back_off(ask)


func _accept(ask: Ask, headers: PackedStringArray, body: PackedByteArray) -> void:
	match ask.kind:
		Kind.PICTURE:
			_accept_picture(ask, headers, body)
		Kind.HABITAT:
			_accept_habitat(ask, body)
		Kind.LAYERS:
			_accept_layers(ask, headers, body)
		Kind.REGIONS:
			var answer: Variant = JSON.parse_string(body.get_string_from_utf8())
			if not answer is Dictionary or not answer.get("regions") is Array:
				push_warning("MapSource: /regions was not an object with regions")
				_back_off(ask)
				return
			_cache.set_regions(answer["regions"], _header(headers, "etag"), ask.charts)
			_common_changes += 1
			regions_changed.emit()


func _accept_unchanged(ask: Ask) -> void:
	match ask.kind:
		Kind.PICTURE:
			_cache.confirm(ask.key, ask.charts)
			_carry_fill_on(ask.key)
		Kind.LAYERS:
			_note_layers_confirmed(ask)
		Kind.REGIONS:
			_cache.confirm_regions(ask.charts)


## Uncharted ground, which is most of the world. It takes away what an older set of charts showed there.
func _accept_absent(ask: Ask) -> void:
	if ask.charts != _cache.charts():
		_walk_again(ask.key)
		return

	_absent[ask.id()] = true
	if _absent.size() > _MAX_ABSENT:
		_absent.erase(_absent.keys()[0])
	if ask.kind == Kind.PICTURE:
		_forget_ground(ask.key)


func _forget_ground(key: String) -> void:
	_cache.forget(key)
	_fill_waiting.erase(key)
	_note_change(int(key.get_slice("/", 0)))
	tile_absent.emit(key)


func _note_change(level: int) -> void:
	_level_changes[level] = _level_changes.get(level, 0) + 1


func _accept_picture(ask: Ask, headers: PackedStringArray, body: PackedByteArray) -> void:
	if body.slice(0, _PNG_SIGNATURE.size()) != PackedByteArray(_PNG_SIGNATURE):
		push_warning("MapSource: tile %s was not a PNG" % ask.key)
		_back_off(ask)
		return

	# The fill's own go to disk only: a decoded tile is a quarter of a megabyte that may never be looked at.
	var to_show := _is_shown(ask.key) or not _fill_waiting.has(ask.key)
	_cache.store(ask.key, body, _header(headers, "etag"), _is_wholly_charted(headers), ask.charts, to_show)
	_carry_fill_on(ask.key)


## Dropped when it belongs to a species the map no longer shows: the player switched while it was in flight.
func _accept_habitat(ask: Ask, body: PackedByteArray) -> void:
	var tile_key := ask.key.substr(ask.key.find("/") + 1)
	if ask.key != _habitat_key(tile_key):
		return

	var image := Image.new()
	if image.load_png_from_buffer(body) != OK:
		push_warning("MapSource: habitat %s was not a readable PNG" % ask.key)
		_back_off(ask)
		return

	_habitat[ask.key] = ImageTexture.create_from_image(image)
	_drop_old_habitat()
	habitat_ready.emit(tile_key)


## One that is on screen stays: it would be asked for again at once.
func _drop_old_habitat() -> void:
	for key: String in _habitat.keys():
		if _habitat.size() <= _MAX_HABITAT:
			return
		if not _is_shown(key.substr(key.find("/") + 1)):
			_habitat.erase(key)


func _is_shown(key: String) -> bool:
	return _shown.values().any(func(shown: Shown) -> bool: return key in shown.keys)


func _accept_layers(ask: Ask, headers: PackedStringArray, body: PackedByteArray) -> void:
	var answer: Variant = JSON.parse_string(body.get_string_from_utf8())
	if not answer is Dictionary or not answer.get("tiles") is Array:
		push_warning("MapSource: layers of level %d were not an object with tiles" % ask.level)
		_back_off(ask)
		return

	var changed: Array[String] = []
	for tile: Dictionary in _dictionaries(answer["tiles"]):
		var key := key_of(ask.level, int(tile.get("x", -1)), int(tile.get("y", -1)))
		var differs := _replace(_services, ask.level, key, _dictionaries(tile.get("services")))
		if _replace(_markers, ask.level, key, _dictionaries(tile.get("markers"))):
			differs = true
		if tile.get("charted", false):
			if _cache.set_places(key, _dictionaries(tile.get("places")), tile.get("shared", false), ask.charts):
				differs = true
		elif not is_absent(key):
			# The same news as a 404 for its picture, which is then never asked for.
			var picture_ask := Ask.new(Kind.PICTURE, key)
			picture_ask.charts = ask.charts
			_accept_absent(picture_ask)
		if differs:
			changed.append(key)

	if not changed.is_empty():
		_layers_etags.erase(ask.level)
	_layers_etags.get_or_add(ask.level, {})[ask.key] = _header(headers, "etag")
	_note_layers_confirmed(ask)
	if not changed.is_empty():
		_note_change(ask.level)
		layers_changed.emit(changed)


## Puts [param entries] in place of what [param key] had; false when that was the same.
static func _replace(by_level: Dictionary[int, Dictionary], level: int, key: String, entries: Array) -> bool:
	var by_tile: Dictionary = by_level.get_or_add(level, {})
	if by_tile.get(key, []) == entries:
		return false
	by_tile[key] = entries
	return true


## Only the objects in [param entries]: a malformed one costs a symbol, not an error per frame.
static func _dictionaries(entries: Variant) -> Array:
	return (entries as Array).filter(func(entry: Variant) -> bool: return entry is Dictionary) if entries is Array else []


func _note_layers_confirmed(ask: Ask) -> void:
	if ask.charts != _cache.charts():
		return
	for tile in ask.tiles:
		var key := key_of(ask.level, tile.x, tile.y)
		_layers_confirmed[key] = Time.get_ticks_msec()
		_markers_confirmed[key] = ask.marker_revision


## The value of the response header [param wanted] (lower case), or "" when it was not sent.
static func _header(headers: PackedStringArray, wanted: String) -> String:
	for header in headers:
		var colon := header.find(":")
		if colon > 0 and header.substr(0, colon).strip_edges().to_lower() == wanted:
			return header.substr(colon + 1).strip_edges()
	return ""


## The server marks a tile with nothing left to chart as the same for everybody and for ever.
static func _is_wholly_charted(headers: PackedStringArray) -> bool:
	return _header(headers, "cache-control").contains("immutable")


## Walks the whole charted map again from the top of the pyramid, for a new world or new charts.
func _start_fill() -> void:
	_fill.clear()
	_fill_at = 0
	_fill_waiting.clear()
	_fill_places.clear()
	if meta.is_empty() or not _cache.has_charts():
		return

	var top: int = levels_of(meta).back()
	var across := _tiles_across(top)
	for ty in across.y:
		for tx in across.x:
			_fill.append(Vector3i(top, tx, ty))
	_pump()


## The next thing the fill has to ask for, or null when there is nothing for now.
##
## Goes level by level, so the coarse ones are complete before the fine ones are begun, and descends only under tiles
## that exist: a 404 is ground with nothing charted in it, and neither is anything finer inside it.
func _next_fill() -> Ask:
	while _fill_at < _fill.size():
		var tile := _fill[_fill_at]
		var key := key_of(tile.x, tile.y, tile.z)
		var ask := Ask.new(Kind.PICTURE, key)

		if _cache.is_current(key):
			_fill_at += 1
			_descend(tile)
			var owed := _places_owed(tile.x)
			if owed != null:
				return owed
			continue

		# Waited out rather than passed over: a tile that failed is nearly always a server that is not answering, and
		# one request that keeps finding out whether it is back is the right amount.
		if _is_backing_off(ask.id()):
			return null

		_fill_at += 1
		if _absent.has(ask.id()):
			continue

		_fill_waiting[key] = tile
		# A view asked for it first. Its answer carries the fill on all the same.
		if not _in_flight.has(ask.id()):
			return ask

	for level: int in _fill_places.keys():
		var owed := _places_owed(level, true)
		if owed != null:
			return owed
	return null


## Queues the tiles under [param tile] at the next level that has tiles, if the fill goes that deep.
func _descend(tile: Vector3i) -> void:
	if not _cache.has_current_places(key_of(tile.x, tile.y, tile.z)):
		_fill_places.get_or_add(tile.x, []).append(Vector2i(tile.y, tile.z))

	var levels := levels_of(meta)
	var at := levels.find(tile.x)
	if at <= 0 or levels[at - 1] < nearest_level(levels, OPENING_LEVEL):
		return

	# Two levels may be more than one step apart, and then a tile has more than four under it.
	var level := levels[at - 1]
	var each := 1 << (tile.x - level)
	var across := _tiles_across(level)
	for ty in range(tile.z * each, mini((tile.z + 1) * each, across.y)):
		for tx in range(tile.y * each, mini((tile.y + 1) * each, across.x)):
			_fill.append(Vector3i(level, tx, ty))


## A request for the names of tiles the fill has passed, once there are enough for a full one or with [param all].
func _places_owed(level: int, all := false) -> Ask:
	var owed: Array = _fill_places.get(level, [])
	if owed.is_empty() or (owed.size() < _LAYER_TILES and not all):
		return null
	if _is_backing_off(Ask.id_of(Kind.LAYERS, "")):
		return null

	var tiles: Array[Vector2i] = []
	tiles.assign(owed.slice(0, _LAYER_TILES))
	_fill_places[level] = owed.slice(_LAYER_TILES)
	var ask := _layers_ask(level, tiles)
	ask.is_for_fill = true
	return ask


## The answer about [param key] is in, so if the fill waited for it the walk goes on underneath. One from before the
## charts changed does not count.
func _carry_fill_on(key: String) -> void:
	if not _cache.is_current(key):
		_walk_again(key)
	elif _fill_waiting.has(key):
		var tile := _fill_waiting[key]
		_fill_waiting.erase(key)
		_descend(tile)


## Puts [param key] back into the walk if the fill waited for it: passing it over would pass over all that is under it.
func _walk_again(key: String) -> void:
	if _fill_waiting.has(key):
		_fill_at -= 1
		_fill[_fill_at] = _fill_waiting[key]
		_fill_waiting.erase(key)


## How many tiles the world has across and up at [param level] - the server's [code]TileId.tilesAcross[/code].
func _tiles_across(level: int) -> Vector2i:
	var span := _tile_span(level)
	return Vector2i(
		maxi(ceili(float(meta.get("worldWidthMetres", 0.0)) / span), 1),
		maxi(ceili(float(meta.get("worldHeightMetres", 0.0)) / span), 1)
	)


## Edge of a tile in metres.
func _tile_span(level: int) -> float:
	return float(meta.get("tileSize", 256)) * pow(2.0, level)


## Stops asking, once: everything else would come back with the same refusal.
func _refuse() -> void:
	if _refused:
		return

	_refused = true
	push_warning("MapSource: the map server refused this session's ticket; asking for nothing further")
	map_unavailable.emit()


## Leaves a failed request alone for a while and then sees again what is needed, since a map nobody moves has no
## other reason to ask.
func _back_off(ask: Ask) -> void:
	_retry_after[ask.id()] = Time.get_ticks_msec() + int(_RETRY_AFTER_SECONDS * 1000.0)

	if ask.kind == Kind.PICTURE:
		_walk_again(ask.key)
	if ask.is_for_fill:
		_fill_places[ask.level] = ask.tiles + _fill_places.get(ask.level, [])

	# A little late, so the engine's clock cannot be ahead of the one the wait is measured on.
	get_tree().create_timer(_RETRY_AFTER_SECONDS + 0.1, true, false, true).timeout.connect(_pump)


## Per login server: two of them can run a world of the same version, and [constant _META_FILE] names only one world.
func _cache_root() -> String:
	return _CACHE_ROOT + LoginServer.cache_key() + "/"


func _world_dir() -> String:
	# The version is the server's word, so nothing in it may lead out of the cache.
	return _cache_root() + str(meta.get("worldMapVersion", "")).validate_filename().replace("..", "_") + "/"


## Deletes what is kept of this server's earlier worlds, and of worlds from before there was a directory per server.
## On a worker thread: it can be thousands of files.
func _discard_old_worlds() -> void:
	var current := _world_dir().trim_suffix("/").get_file()
	var old: Array[String] = []
	for root: String in [_CACHE_ROOT, _cache_root()]:
		for named in DirAccess.get_directories_at(root):
			if named != current and named != LoginServer.cache_key():
				old.append(root + named)

	if not old.is_empty() and _discarding < 0:
		_discarding = WorkerThreadPool.add_task(func() -> void:
			for path in old:
				if MapTileCache.is_world_dir(path):
					MapTileCache.delete_world_dir(path)
		)


## The selected master's map on the api-server. The master is in the path, as for the web client, and the
## api-server checks it is the ticket's account's.
func _map_base() -> String:
	return "%s/v1/web-client/masters/%d/map" % [ConnectionManager.session.api_url(), _master_id()]


## The selected master's id, or -1 before one is selected.
func _master_id() -> int:
	var master = ConnectionManager.session.selected_master_info
	return -1 if master == null else int(master.MasterId)


func _headers() -> PackedStringArray:
	return PackedStringArray(["Authorization: Ticket " + ConnectionManager.http_ticket()])
