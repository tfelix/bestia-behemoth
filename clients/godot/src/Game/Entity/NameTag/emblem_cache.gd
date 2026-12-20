class_name EmblemCache
extends Node

## Guild emblems by the hash that names them: in memory, then on disk under [constant CACHE_DIR], then asked of
## the api-server once. A hash names one picture forever, so no copy is ever checked again.
##
## One node in [code]Game.tscn[/code], shared by every name tag and the guild window, so that a crowd of one guild
## asks once. Found with [method get_instance], like [EntityManager].

## Emitted once the emblem named [param hash] is here; [method texture_of] then has it.
signal emblem_ready(hash: String)

const CACHE_DIR := "user://emblems/"
const _PARALLEL_REQUESTS := 2
const _GROUP := "emblem_cache"

var _textures: Dictionary[String, ImageTexture] = {}
var _queued: Array[String] = []
## Asked or queued; also hashes that failed, which are not asked again while this world lasts.
var _asked: Dictionary[String, bool] = {}
var _idle: Array[HTTPRequest] = []


## The one in the world, or null outside it.
static func get_instance() -> EmblemCache:
	return (Engine.get_main_loop() as SceneTree).get_first_node_in_group(_GROUP) as EmblemCache


## In _enter_tree, not _ready: the name tags and the guild window ask from their own _ready.
func _enter_tree() -> void:
	add_to_group(_GROUP)


func _ready() -> void:
	DirAccess.make_dir_recursive_absolute(CACHE_DIR)
	for i in _PARALLEL_REQUESTS:
		var request := HTTPRequest.new()
		request.request_completed.connect(_on_completed.bind(request))
		add_child(request)
		_idle.append(request)


## The emblem, or null while it is being fetched - wait for [signal emblem_ready]. Null for an empty hash.
func texture_of(emblem_hash: String) -> ImageTexture:
	if emblem_hash.is_empty() or not _is_hash(emblem_hash):
		return null
	if _textures.has(emblem_hash):
		return _textures[emblem_hash]

	var from_disk := _load(_path_of(emblem_hash))
	if from_disk != null:
		_textures[emblem_hash] = from_disk
		return from_disk

	if not _asked.has(emblem_hash):
		_asked[emblem_hash] = true
		_queued.append(emblem_hash)
	# Also here, not only when a request ends: the ticket arrives after the first name tags ask.
	_pump()
	return null


func _pump() -> void:
	while not _queued.is_empty() and not _idle.is_empty() and ConnectionManager.http_ticket() != "":
		var emblem_hash: String = _queued.pop_front()
		var request: HTTPRequest = _idle.pop_back()
		request.set_meta("hash", emblem_hash)
		var url := "%s/v1/web-client/emblems/%s.png" % [SettingsManager.get_instance().api_server_url, emblem_hash]
		var headers := PackedStringArray(["Authorization: Ticket " + ConnectionManager.http_ticket()])
		if request.request(url, headers) != OK:
			_idle.append(request)


func _on_completed(result: int, code: int, _headers: PackedStringArray, body: PackedByteArray, request: HTTPRequest) -> void:
	var emblem_hash: String = request.get_meta("hash")
	_idle.append(request)

	if result == HTTPRequest.RESULT_SUCCESS and code == 200:
		var texture := EmblemPicture.texture_of(body)
		if texture != null:
			FileAccess.open(_path_of(emblem_hash), FileAccess.WRITE).store_buffer(body)
			_textures[emblem_hash] = texture
			emblem_ready.emit(emblem_hash)
	_pump()


func _load(path: String) -> ImageTexture:
	if not FileAccess.file_exists(path):
		return null
	return EmblemPicture.texture_of(FileAccess.get_file_as_bytes(path))


func _path_of(emblem_hash: String) -> String:
	return CACHE_DIR + emblem_hash + ".png"


## Keeps a hash from the server from naming a path outside [constant CACHE_DIR].
func _is_hash(emblem_hash: String) -> bool:
	if emblem_hash.length() != 64:
		return false
	for c in emblem_hash:
		if not "0123456789abcdef".contains(c):
			return false
	return true
