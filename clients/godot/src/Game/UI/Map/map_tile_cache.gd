class_name MapTileCache
extends RefCounted

## The map of one master in one world as this client has it: the tile pictures in memory and on disk, and the places
## on each. Asks nobody anything, see [MapSource].
##
## A tile is [i]current[/i] while the server has confirmed it for the charts held now. Any other is still shown, and
## asked for again with its ETag. A directory per master, since what one has charted is not another's to see.

## Most pictures kept in memory, the least recently drawn dropped first. A quarter of a megabyte each; a 4K screen
## shows about 170.
const _MAX_TEXTURES := 400

## One line per event, the last one about a tile counts:
## [codeblock lang=text]
## C <chart set> <chart,chart,...>
## T <tile> <chart set> <1 when wholly charted> <etag>
## P <tile> <chart set> <1 when wholly charted> <places as JSON>
## X <tile>
## [/codeblock]
const _JOURNAL := "tiles.tsv"
const _REGIONS := "regions.json"

## Lines the journal may have beyond the ones that count before it is written anew.
const _JOURNAL_SLACK := 500

## What the server last said about one thing on a tile, and for which charts.
class Confirmation:
	var charts: String
	## Everything on the tile is charted, so more charts cannot change it.
	var whole: bool
	## The ETag of a picture, the JSON of a tile's places.
	var text: String

	func _init(of_charts: String, is_whole: bool, of_text: String) -> void:
		charts = of_charts
		whole = is_whole
		text = of_text

## A picture being decoded on a worker thread.
class Decoding:
	var task := -1
	var path := ""
	var png := PackedByteArray()
	var image: Image = null

	func run() -> void:
		var decoded := Image.new()
		var failed := decoded.load(path) if png.is_empty() else decoded.load_png_from_buffer(png)
		if failed == OK:
			image = decoded

var _dir := ""
var _charts := ""
var _held: PackedStringArray = []

## The charts behind each chart set named in the journal, and whether all of them are still held.
var _chart_sets: Dictionary[String, PackedStringArray] = {}
var _still_held: Dictionary[String, bool] = {}

var _pictures: Dictionary[String, Confirmation] = {}
var _on_disk: Dictionary[String, bool] = {}
var _decoding: Dictionary[String, Decoding] = {}

## In the order they were last drawn.
var _textures: Dictionary[String, Texture2D] = {}

var _place_answers: Dictionary[String, Confirmation] = {}
## The places of each level read so far, by tile.
var _places: Dictionary[int, Dictionary] = {}

var _journal: FileAccess = null

var regions: Array = []
var _regions_etag := ""
var _regions_charts := ""


func _init() -> void:
	set_charts([])


## Points this at [param dir], for one master in one world, and reads what an earlier session left there.
func open(dir: String) -> void:
	close()
	_dir = dir
	DirAccess.make_dir_recursive_absolute(dir)

	for file in DirAccess.get_files_at(dir):
		var key := _key_of_file(file)
		if not key.is_empty():
			_on_disk[key] = true
	_read_journal()
	_read_regions()
	_judge_chart_sets()


## Lets go of everything in memory. Waits for the pictures being decoded, which a worker thread writes into.
func close() -> void:
	for key in _decoding:
		WorkerThreadPool.wait_for_task_completion(_decoding[key].task)
	_decoding.clear()
	_journal = null
	_dir = ""
	for held: Dictionary in [_chart_sets, _pictures, _on_disk, _textures, _place_answers, _places]:
		held.clear()
	regions = []
	_regions_etag = ""
	_regions_charts = ""


## The charts held now, as anything that names each one.
func set_charts(held: PackedStringArray) -> void:
	_held = held
	_charts = ",".join(held).sha256_text().left(16)
	_judge_chart_sets()


func has_charts() -> bool:
	return not _held.is_empty()


## The set of charts held now, to hand back with an answer to a question asked under it.
func charts() -> String:
	return _charts


## The picture of [param key], or null while there is none in memory. One on disk is read on a worker thread and is
## here once [method finish_decoding] has named it.
func texture(key: String) -> Texture2D:
	var held := texture_in_memory(key)
	if held == null and _on_disk.has(key) and not _decoding.has(key):
		_decode(key, _path_of(key), PackedByteArray())
	return held


func texture_in_memory(key: String) -> Texture2D:
	var held: Texture2D = _textures.get(key)
	if held != null:
		_textures.erase(key)
		_textures[key] = held
	return held


func holds(key: String) -> bool:
	return _textures.has(key) or _on_disk.has(key) or _decoding.has(key)


func is_current(key: String) -> bool:
	return holds(key) and _counts_now(_pictures.get(key))


## What to send as [code]If-None-Match[/code] for a picture, or "" when a whole answer is needed.
func etag_of(key: String) -> String:
	var confirmed: Confirmation = _pictures.get(key)
	return confirmed.text if confirmed != null and holds(key) else ""


## Keeps the picture the server sent for the chart set [param for_charts], in memory too when [param to_show].
func store(key: String, png: PackedByteArray, etag: String, whole: bool, for_charts: String, to_show: bool) -> void:
	var file := FileAccess.open(_path_of(key), FileAccess.WRITE) if not _dir.is_empty() else null
	if file != null:
		file.store_buffer(png)
		file.close()
		_on_disk[key] = true

	# An older picture stays until this one is decoded.
	if to_show or file == null:
		_decode(key, "", png)
	else:
		_textures.erase(key)
	_note_picture(key, Confirmation.new(for_charts, whole, etag))


## The server says the picture is still the one held.
func confirm(key: String, for_charts: String) -> void:
	var confirmed: Confirmation = _pictures.get(key)
	if confirmed != null and confirmed.charts != for_charts:
		_note_picture(key, Confirmation.new(for_charts, confirmed.whole, confirmed.text))


## Drops everything about a tile: the player has none of its ground charted.
func forget(key: String) -> void:
	if not (holds(key) or _pictures.has(key) or _place_answers.has(key)):
		return

	if _decoding.has(key):
		WorkerThreadPool.wait_for_task_completion(_decoding[key].task)
		_decoding.erase(key)
	_drop_picture(key)
	_place_answers.erase(key)
	_places_on(_level_of(key)).erase(key)
	_write_line(["X", key])


func _drop_picture(key: String) -> void:
	_textures.erase(key)
	_pictures.erase(key)
	if _on_disk.erase(key):
		DirAccess.remove_absolute(_path_of(key))


## Takes over the pictures decoded since the last call and returns their tiles. One that would not read is dropped and
## in [param broken]; what stands on its tile is still true.
func finish_decoding(broken: Array[String]) -> Array[String]:
	var ready: Array[String] = []
	for key: String in _decoding.keys():
		var decoding := _decoding[key]
		if not WorkerThreadPool.is_task_completed(decoding.task):
			continue

		WorkerThreadPool.wait_for_task_completion(decoding.task)
		_decoding.erase(key)
		if decoding.image == null:
			_drop_picture(key)
			broken.append(key)
			continue
		_textures[key] = ImageTexture.create_from_image(decoding.image)
		ready.append(key)

	while _textures.size() > _MAX_TEXTURES:
		_textures.erase(_textures.keys()[0])
	return ready


func is_decoding() -> bool:
	return not _decoding.is_empty()


## The places on every tile of [param level] known so far, as tile key -> [Array] of [Dictionary].
func places_at(level: int) -> Dictionary:
	return _places_on(level)


## Whether [param key]'s places need not be asked for again while the same charts are held.
func has_current_places(key: String) -> bool:
	return _counts_now(_place_answers.get(key))


## Keeps what the server says stands on [param key]; false when that is what was held.
func set_places(key: String, places: Array, whole: bool, for_charts: String) -> bool:
	var json := JSON.stringify(places)
	var held: Confirmation = _place_answers.get(key)
	var changed := held == null or held.text != json
	if changed or held.charts != for_charts or held.whole != whole:
		_name_chart_set(for_charts)
		_place_answers[key] = Confirmation.new(for_charts, whole, json)
		_write_line(["P", key, for_charts, str(int(whole)), json])
	if changed:
		_places_on(_level_of(key))[key] = places
	return changed


func regions_etag() -> String:
	return _regions_etag


func has_current_regions() -> bool:
	return _regions_charts == _charts


func confirm_regions(for_charts: String) -> void:
	set_regions(regions, _regions_etag, for_charts)


func set_regions(named: Array, etag: String, for_charts: String) -> void:
	regions = named
	_regions_etag = etag
	_regions_charts = for_charts
	var file := FileAccess.open(_dir + _REGIONS, FileAccess.WRITE) if not _dir.is_empty() else null
	if file != null:
		file.store_string(JSON.stringify({"charts": for_charts, "etag": etag, "regions": named}))


## Whether [param path] holds nothing but what a map world's directory does: tiles, and directories of tiles.
static func is_world_dir(path: String) -> bool:
	for inner in DirAccess.get_directories_at(path):
		var inner_path := path.path_join(inner)
		if not _is_tile_dir(inner_path) or not DirAccess.get_directories_at(inner_path).is_empty():
			return false
	return _is_tile_dir(path)


static func delete_world_dir(path: String) -> void:
	for inner in DirAccess.get_directories_at(path):
		_delete_files(path.path_join(inner))
	_delete_files(path)


static func _is_tile_dir(path: String) -> bool:
	return Array(DirAccess.get_files_at(path)).all(
		func(file: String) -> bool: return file in [_JOURNAL, _REGIONS] or not _key_of_file(file).is_empty()
	)


static func _delete_files(path: String) -> void:
	for file in DirAccess.get_files_at(path):
		DirAccess.remove_absolute(path.path_join(file))
	DirAccess.remove_absolute(path)


func _decode(key: String, path: String, png: PackedByteArray) -> void:
	if _decoding.has(key):
		WorkerThreadPool.wait_for_task_completion(_decoding[key].task)
	var decoding := Decoding.new()
	decoding.path = path
	decoding.png = png
	decoding.task = WorkerThreadPool.add_task(decoding.run)
	_decoding[key] = decoding


## A wholly charted tile outlives a change of charts that took none away.
func _counts_now(confirmed: Confirmation) -> bool:
	return confirmed != null and (
		confirmed.charts == _charts or (confirmed.whole and _still_held.get(confirmed.charts, false))
	)


func _judge_chart_sets() -> void:
	for named in _chart_sets:
		_still_held[named] = Array(_chart_sets[named]).all(func(chart: String) -> bool: return chart in _held)


func _name_chart_set(named: String) -> void:
	# Only the set held now can be spelled out; an answer to a question asked under an older one names it already.
	if named != _charts or _chart_sets.has(named):
		return
	_chart_sets[named] = _held
	_still_held[named] = true
	_write_line(["C", named, ",".join(_held)])


func _note_picture(key: String, confirmed: Confirmation) -> void:
	_name_chart_set(confirmed.charts)
	_pictures[key] = confirmed
	_write_line(["T", key, confirmed.charts, str(int(confirmed.whole)), confirmed.text])


func _places_on(level: int) -> Dictionary:
	if not _places.has(level):
		var read := {}
		for key in _place_answers:
			if _level_of(key) == level:
				var parsed: Variant = JSON.parse_string(_place_answers[key].text)
				read[key] = parsed if parsed is Array else []
		_places[level] = read
	return _places[level]


func _read_journal() -> void:
	var path := _dir + _JOURNAL
	var lines := FileAccess.get_file_as_string(path).split("\n", false)
	for line in lines:
		var parts := line.split("\t")
		match [parts[0], parts.size()]:
			["C", 3]:
				_chart_sets[parts[1]] = parts[2].split(",", false)
			["T", 5]:
				_pictures[parts[1]] = Confirmation.new(parts[2], parts[3] == "1", parts[4])
			["P", 5]:
				_place_answers[parts[1]] = Confirmation.new(parts[2], parts[3] == "1", parts[4])
			["X", 2]:
				_pictures.erase(parts[1])
				_place_answers.erase(parts[1])

	if lines.size() > _pictures.size() + _place_answers.size() + _chart_sets.size() + _JOURNAL_SLACK:
		_rewrite_journal(path)
	_journal = FileAccess.open(path, FileAccess.READ_WRITE if FileAccess.file_exists(path) else FileAccess.WRITE)
	if _journal != null:
		_journal.seek_end()


func _rewrite_journal(path: String) -> void:
	_journal = FileAccess.open(path, FileAccess.WRITE)
	var used := {}
	for key in _pictures:
		used[_pictures[key].charts] = true
	for key in _place_answers:
		used[_place_answers[key].charts] = true
	for named: String in _chart_sets.keys():
		if used.has(named):
			_write_line(["C", named, ",".join(_chart_sets[named])])
		else:
			_chart_sets.erase(named)
	for key in _pictures:
		var confirmed := _pictures[key]
		_write_line(["T", key, confirmed.charts, str(int(confirmed.whole)), confirmed.text])
	for key in _place_answers:
		var confirmed := _place_answers[key]
		_write_line(["P", key, confirmed.charts, str(int(confirmed.whole)), confirmed.text])


## Flushed at once: a picture whose line is lost is only asked for again, but a journal without its end would have
## that happen to a whole session's.
func _write_line(parts: PackedStringArray) -> void:
	if _journal != null:
		_journal.store_line("\t".join(parts))
		_journal.flush()


func _read_regions() -> void:
	if not FileAccess.file_exists(_dir + _REGIONS):
		return
	var stored: Variant = JSON.parse_string(FileAccess.get_file_as_string(_dir + _REGIONS))
	if stored is Dictionary and stored.get("regions") is Array:
		regions = stored["regions"]
		_regions_etag = str(stored.get("etag", ""))
		_regions_charts = str(stored.get("charts", ""))


static func _level_of(key: String) -> int:
	return int(key.get_slice("/", 0))


func _path_of(key: String) -> String:
	var parts := key.split("/")
	return "%sL%02d_%06d_%06d.png" % [_dir, int(parts[0]), int(parts[1]), int(parts[2])]


## The tile a file holds: "L06_000012_000009.png" is "6/12/9". Empty for a file that is no tile.
static func _key_of_file(file: String) -> String:
	var parts := file.trim_prefix("L").trim_suffix(".png").split("_")
	if not file.begins_with("L") or not file.ends_with(".png") or parts.size() != 3:
		return ""
	if not Array(parts).all(func(part: String) -> bool: return part.is_valid_int()):
		return ""
	return "%d/%d/%d" % [int(parts[0]), int(parts[1]), int(parts[2])]
