extends Node

## Plays the intro's first minute without a player and quits with exit code 0 or 1: the part of the intro that the
## xunit tests cannot reach, because it is GDScript running in the engine. Started by `--intro --smoke`;
## `--shot=<file.png>` also saves what the screen shows once the world has loaded, and `<file>-edge.png` at the foot of
## the mountains.

const _LOAD_TIMEOUT_SEC := 60.0
const _WALK_SLACK_SEC := 2.0
## IntroMaster.Speed.
const _TILES_PER_SECOND := 4.0
## How far a walk may move away from its goal in one go before it counts as snapped back, in tiles.
const _SNAP_TILES := 0.6

const _MEADOW_TILE := Vector2i(90, 80)
const _MOUNTAIN_TILE := Vector2i(90, 5)
## Where the walk towards the mountain has to stop: the last meadow tile below it.
const _MEADOW_EDGE_TILE := Vector2i(90, 30)

const _MAIN_MENU := "res://Menu/Main/Main.tscn"
const _LOGOUT_TIMEOUT_SEC := 10.0

var _failures: PackedStringArray = []


func _ready() -> void:
	_run.call_deferred()


func _run() -> void:
	if not await _world_loaded():
		_fail("the world did not finish loading within %d s" % _LOAD_TIMEOUT_SEC)
		_finish()
		return

	var shot := _argument("--shot=")
	await _save_shot(shot)

	await _walk_to(_MEADOW_TILE, _MEADOW_TILE)
	await _walk_to(_MOUNTAIN_TILE, _MEADOW_EDGE_TILE)
	await _save_shot(shot.get_basename() + "-edge.png" if not shot.is_empty() else "")
	await _leave_through_the_escape_menu()
	_finish()


func _world_loaded() -> bool:
	var waited := 0.0
	while waited < _LOAD_TIMEOUT_SEC:
		if SceneManager.is_loading_screen_up() == false and _player() != null:
			return true
		await get_tree().process_frame
		waited += get_process_delta_time()
	return false


## Clicks [param click] and checks the walk ends on [param expected] without ever turning back.
func _walk_to(click: Vector2i, expected: Vector2i) -> void:
	var player := _player()
	var start := _tile_of(player)
	ConnectionManager.move_to(Vector3(click.x, player.get_logical_position().y, click.y))

	var budget := Vector2(expected - start).length() / _TILES_PER_SECOND + _WALK_SLACK_SEC
	var closest := INF
	var waited := 0.0
	while waited < budget:
		await get_tree().process_frame
		waited += get_process_delta_time()

		var left := _flat(player.get_logical_position()).distance_to(Vector2(expected))
		if left > closest + _SNAP_TILES:
			_fail("walking to %s the player turned back at %s" % [expected, _tile_of(player)])
			return
		closest = minf(closest, left)

	var reached := _tile_of(player)
	if reached != expected:
		_fail("clicked %s, expected to stop on %s, stopped on %s" % [click, expected, reached])
	else:
		print("[smoke] clicked %s, stopped on %s" % [click, reached])


func _leave_through_the_escape_menu() -> void:
	var button: Button = get_tree().current_scene.find_child("DisconnectButton", true, false)
	button.pressed.emit()

	var waited := 0.0
	while waited < _LOGOUT_TIMEOUT_SEC:
		await get_tree().process_frame
		waited += get_process_delta_time()
		var scene := get_tree().current_scene
		if scene != null and scene.scene_file_path == _MAIN_MENU:
			print("[smoke] logged out to the main menu")
			return
	_fail("logging out did not reach the main menu within %d s" % _LOGOUT_TIMEOUT_SEC)


func _player() -> Entity:
	var entity_manager := EntityManager.get_instance()
	return entity_manager.get_controlled_entity() if entity_manager != null else null


func _tile_of(entity: Entity) -> Vector2i:
	var logical := entity.get_logical_position()
	return Vector2i(roundi(logical.x), roundi(logical.z))


func _flat(logical: Vector3) -> Vector2:
	return Vector2(logical.x, logical.z)


func _save_shot(path: String) -> void:
	if path.is_empty():
		return
	await _settle(1.5)
	get_viewport().get_texture().get_image().save_png(path)
	print("[smoke] saved ", path)


func _settle(seconds: float) -> void:
	await get_tree().create_timer(seconds).timeout


func _argument(prefix: String) -> String:
	for argument in OS.get_cmdline_user_args():
		if argument.begins_with(prefix):
			return argument.substr(prefix.length())
	return ""


func _fail(reason: String) -> void:
	_failures.append(reason)
	printerr("[smoke] FAIL ", reason)


func _finish() -> void:
	print("[smoke] %s" % ("passed" if _failures.is_empty() else "failed: %d" % _failures.size()))
	get_tree().quit(0 if _failures.is_empty() else 1)
