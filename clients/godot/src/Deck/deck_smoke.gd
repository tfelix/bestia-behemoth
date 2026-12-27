extends "res://Intro/intro_smoke.gd"

## The intro's smoke test with nothing but the Deck's sticks and buttons, from the wake-up to the main menu. Started by
## `--steam-deck --intro --smoke`; `--shot=<file.png>` also saves what the Deck shows along the way.

## The Deck's own.
const _SCREEN := Vector2i(1280, 800)
const _TURN_EVERY_SEC := 0.05
## Close enough to a corner of the way to turn to the next, in tiles.
const _AT_CORNER := 0.8
const _MOST_HOPS := 30
const _ITEM_ROW := "res://Game/UI/Inventory/InventoryItem/InventoryItem.tscn"

const _THROUGH_THE_DOOR: Array[Vector2i] = [Vector2i(206, 203), Vector2i(206, 209)]
const _TO_DOERTHE: Array[Vector2i] = [Vector2i(168, 222)]
const _TO_THE_HOME_EXIT: Array[Vector2i] = [Vector2i(168, 205), Vector2i(136, 205)]

var _controls: DeckControls
var _shots := ""


func _run() -> void:
	# Without a screen a window is too small to point at anything in.
	if DisplayServer.get_name() == "headless":
		get_window().size = _SCREEN

	if not await _world_loaded():
		_fail("the world did not finish loading within %d s" % _LOAD_TIMEOUT_SEC)
		_finish()
		return
	_controls = get_tree().root.find_child("DeckControls", true, false)
	_controls.pointer.moves_system_mouse = false
	var shot := _argument("--shot=")
	_shots = shot.get_basename()
	_note_the_cues()

	await _hear_the_opening("")
	await _answer_the_first_start()
	await _read_on()
	await _empty_the_chest()
	await _eat_the_apple()
	await _put_on_the_gear()

	await _walk_along(_THROUGH_THE_DOOR)
	_check_at("through the door", _THROUGH_THE_DOOR[-1])
	await _run_into_the_closed_gate()
	await _talk_to_doerthe_by_pad()
	await _walk_along(_TO_THE_HOME_EXIT)
	_check_at("out of the home", _TO_THE_HOME_EXIT[-1])
	await _chop_by_pad()

	await _walk_along([_ON_THE_PATH])
	await _settle(3.0)
	await _read_on()
	await _shot("doom")
	await _walk_along([_INTO_THE_HOME] as Array[Vector2i] + _TO_DOERTHE)
	await _read_the_note()

	await _walk_along([_INTO_THE_HOME, _AT_THE_JUNCTION, _NORTH_OF_THE_JUNCTION, _IN_THE_ARENA])
	_check_at("in the arena", _IN_THE_ARENA)
	await _settle(4.0)
	await _read_on()
	await _walk_along([_AT_THE_RING])
	await _settle(_UNTIL_THE_HERALD_SPEAKS_SEC)
	await _shot("herald")
	await _answer_by_pad(_HERALD_ANSWERS, "the Herald")
	# Without a file: _attack() saves the fight.
	await _fight_until_beaten("")
	await _die_and_rise(shot)
	await _watch_the_video(shot)
	await _travel(shot)
	await _wait_for_the_main_menu()
	await _settle(2.0)
	await _shot("main-menu")
	_finish()


## Every step needs the ones before it, so the first failure ends the run, with what the pad was doing.
func _fail(reason: String) -> void:
	if not _failures.is_empty():
		return
	super(reason)
	if _controls == null:
		_finish()
		return
	print("[smoke] windows %s, pointer at %s over %s, aimed at %s" % [_controls.windows.all(), _controls.pointer.at,
			get_viewport().gui_get_hovered_control(), _targets().aimed])
	await _shot("failed")
	_finish()


## Only an unused user folder has the notice on crash reports, which then lies over the story's first dialog.
func _answer_the_first_start() -> void:
	if _controls.windows.question() == null:
		return
	await _shot("first-start")
	await _tap(JOY_BUTTON_A)
	await _settle(0.5)
	if _controls.windows.question() != null:
		_fail("A does not answer the first start's notice")
	elif not SettingsManager.get_instance().send_crash_reports:
		_fail("A turned the crash reports off")
	else:
		print("[smoke] answered the first start's notice")


func _empty_the_chest() -> void:
	var chest: int = _intro().ChestEntityId
	var chest_at = ConnectionManager.chunk_stream.StaticEntities.PositionOf(chest)
	await _walk_along([Vector2i(floori(chest_at.x) + 1, floori(chest_at.z) + 1)])
	await _shot("chest")
	if not await _aims_at(func(object: Node3D) -> bool: return object is PropPicker and object.entity_id == chest, "the chest"):
		return
	await _tap(JOY_BUTTON_A)
	await _settle(1.0)
	await _shot("chest-open")
	for item: int in _CHEST_ITEMS:
		await _point_at(func() -> Control: return _item_row(item), "chest item %d" % item)
		await _tap(JOY_BUTTON_X)
		await _settle(0.4)
	await _shot("chest-empty")
	await _close_windows()


func _eat_the_apple() -> void:
	await _walk_along([Vector2i(209, 200)])
	if not await _aims_at(func(object: Node3D) -> bool: return object is ItemVisual, "the apple"):
		return
	await _shot("apple")
	await _tap(JOY_BUTTON_X)
	await _settle(1.0)
	await _open_window(&"menu_items", "InventoryWin")
	await _point_at(func() -> Control: return _item_row(_APPLE_ITEM), "the apple in the bag")
	await _shot("bag")
	await _tap(JOY_BUTTON_X)
	await _settle(0.6)
	if _item_row(_APPLE_ITEM) != null:
		_fail("the apple is still in the bag")
	await _close_windows()


func _put_on_the_gear() -> void:
	await _open_window(&"menu_character", "EquipmentWin")
	await _open_window(&"menu_items", "InventoryWin")
	await _open_gear_tab()
	for item: int in _CHEST_ITEMS:
		await _point_at(func() -> Control: return _item_row(item), "gear %d" % item)
		await _tap(JOY_BUTTON_X)
		await _settle(0.4)
	await _shot("gear")
	await _close_windows()
	if _player().get_equipment().is_empty():
		_fail("nothing was put on")


## The bag opens on the tab of what came in last, which was the apple. The gear is on the next one.
func _open_gear_tab() -> void:
	var tabs: TabContainer = get_tree().current_scene.find_child("ItemTabs", true, false)
	await _point_at(func() -> Control: return tabs.get_tab_bar(), "the bag's tabs")
	for _i in tabs.get_tab_count():
		await _tap(JOY_BUTTON_A)
		await _settle(0.2)
		if tabs.current_tab == 1:
			return
		await _tap(JOY_BUTTON_DPAD_RIGHT if tabs.current_tab < 1 else JOY_BUTTON_DPAD_LEFT)
	_fail("the gear's tab does not open")


func _run_into_the_closed_gate() -> void:
	await _walk_along(_TO_THE_HOME_EXIT, 1.5, false)
	var at := _tile_of(_player())
	if at.x < _AT_THE_HOME_EXIT.x:
		_fail("the stick walked through the closed gate, to %s" % at)
	await _settle(0.5)
	if not DialogManager.is_showing():
		_fail("nobody says why the gate is closed")
	await _shot("gate")
	await _read_on()


func _talk_to_doerthe_by_pad() -> void:
	await _walk_along(_TO_DOERTHE)
	var doerthe: int = _intro().DoertheEntityId
	await _aims_at(func(object: Node3D) -> bool: return object is Visual and object.get_bestia_entity_id() == doerthe, "Dörthe")
	await _shot("doerthe")
	await _tap(JOY_BUTTON_A)
	await _settle(1.0)
	await _shot("doerthe-talks")
	await _answer_by_pad(_DOERTHE_ANSWERS, "Dörthe")
	await _read_on()


func _answer_by_pad(topics: Array, speaker: String) -> void:
	for topic: int in topics:
		if not DialogManager.is_showing():
			_fail("%s stopped talking before answer %d" % [speaker, topic])
			return
		await _point_at(func() -> Control: return _answer_button(topic), "answer %d" % topic)
		await _tap(JOY_BUTTON_A)
		await _settle(0.5)


func _read_the_note() -> void:
	await _settle(0.5)
	if not is_instance_valid(_targets().loot):
		_fail("Dörthe's note is not there to pick up")
		return
	await _tap(JOY_BUTTON_X)
	await _settle(0.8)
	await _shot("note")
	await _close_windows()
	await _read_on()
	print("[smoke] read the note")


func _attack(crawler: Entity) -> void:
	await _aims_at(func(object: Node3D) -> bool:
		return object is Visual and object.get_bestia_entity_id() == crawler.entity_id, "a crawler")
	await _tap(JOY_BUTTON_A)
	await _shot("fight")


func _choose(topic: int) -> void:
	await _answer_by_pad([topic], "the Herald")


## As the hint tells the Deck's player: over the HUD's buttons to the skill on the bar.
func _use_mana_eruption() -> void:
	await _tap(JOY_BUTTON_START)
	await _settle(0.2)
	await _point_at(_first_slot, "Mana Eruption")
	await _tap(JOY_BUTTON_A)


func _chop_by_pad() -> void:
	var tree_id: int = _intro().HintTreeEntityId
	var tree = ConnectionManager.chunk_stream.StaticEntities.PositionOf(tree_id)
	await _walk_along([Vector2i(floori(tree.x) + 2, floori(tree.z))])
	if not await _aims_at(func(object: Node3D) -> bool: return object is PropPicker, "a tree"):
		return
	await _shot("tree")
	await _tap(JOY_BUTTON_A)
	await _settle(_FELLING_SEC + 2.0)
	await _read_on()
	await _shot("logs")
	for _i in 2:
		if not is_instance_valid(_targets().loot):
			_fail("no log to pick up")
			return
		await _tap(JOY_BUTTON_X)
		await _settle(1.5)
	print("[smoke] chopped a tree and picked up two logs with the pad")


# --- The pad -----------------------------------------------------------------------------------------------------------


func _tap(button: JoyButton) -> void:
	for pressed: bool in [true, false]:
		var event := InputEventJoypadButton.new()
		event.button_index = button
		event.pressed = pressed
		Input.parse_input_event(event)
		await _settle(0.08)


func _push_stick(stick: Vector2) -> void:
	for axis: Array in [[JOY_AXIS_LEFT_X, stick.x], [JOY_AXIS_LEFT_Y, stick.y]]:
		var event := InputEventJoypadMotion.new()
		event.axis = axis[0]
		event.axis_value = axis[1]
		Input.parse_input_event(event)


## Holds the stick towards one corner after the other, the way a thumb does: looking, correcting, never quite exact.
func _walk_along(corners: Array[Vector2i], slack_sec := 4.0, reads := true) -> void:
	for corner in corners:
		var budget := (Vector2(corner) - _flat(_player().get_logical_position())).length() / _TILES_PER_SECOND + slack_sec
		while budget > 0.0:
			# The story talks to the player on the way.
			if reads and DialogManager.is_showing():
				_push_stick(Vector2.ZERO)
				await _read_on()
			var way := Vector2(corner) - _flat(_player().get_logical_position())
			if way.length() < _AT_CORNER:
				break
			var right := get_viewport().get_camera_3d().global_basis.x
			_push_stick(way.normalized().rotated(-Vector2(right.x, right.z).angle()))
			await _settle(_TURN_EVERY_SEC)
			budget -= _TURN_EVERY_SEC
	_push_stick(Vector2.ZERO)
	await _settle(0.5)


func _check_at(what: String, tile: Vector2i) -> void:
	var at := _tile_of(_player())
	if Vector2(at - tile).length() > 2.0:
		_fail("%s: expected to stand by %s, stands on %s" % [what, tile, at])
	else:
		print("[smoke] %s, on %s" % [what, at])


## Tries the targets in reach until [param fits] says it is the one, as a player switching with R1 does.
func _aims_at(fits: Callable, what: String) -> bool:
	await _settle(0.3)
	for _i in 8:
		if is_instance_valid(_targets().aimed) and fits.call(_targets().aimed):
			print("[smoke] aims at %s" % what)
			return true
		await _tap(JOY_BUTTON_RIGHT_SHOULDER)
	_fail("the pad does not aim at %s" % what)
	return false


## Jumps with the D-pad until the pointer is on what [param find] gives.
func _point_at(find: Callable, what: String) -> void:
	for _i in _MOST_HOPS:
		var control: Control = find.call()
		if control == null:
			_fail("%s is not on screen" % what)
			return
		if control.get_global_rect().has_point(_controls.pointer.at):
			print("[smoke] points at %s" % what)
			return
		var button := _way_to(control)
		if button == JOY_BUTTON_INVALID:
			break
		await _tap(button)
	_fail("the pointer does not get to %s" % what)


## The first D-pad press of the shortest way to [param control], as a player who sees the screen finds it.
func _way_to(control: Control) -> JoyButton:
	var stops: Array[DeckStops.Stop] = _controls.pointer.stops()
	var ways: Array[Dictionary] = [{"rect": _controls.pointer.standing_on(stops), "press": JOY_BUTTON_INVALID}]
	var seen: Array[DeckStops.Stop] = []
	while not ways.is_empty():
		var way: Dictionary = ways.pop_front()
		for button: JoyButton in DeckPointer.HOPS:
			var next := DeckStops.ahead(stops, way["rect"], DeckPointer.HOPS[button])
			if next.is_empty() or next[0] in seen:
				continue
			seen.append(next[0])
			var first: JoyButton = button if way["press"] == JOY_BUTTON_INVALID else way["press"]
			if next[0].control == control or control.is_ancestor_of(next[0].control):
				return first
			ways.append({"rect": next[0].rect, "press": first})
	return JOY_BUTTON_INVALID


func _open_window(button: StringName, window_name: String) -> void:
	await _tap(JOY_BUTTON_START)
	await _settle(0.2)
	await _point_at(func() -> Control: return _hud_button(button), "%s" % button)
	await _shot(String(button))
	await _tap(JOY_BUTTON_A)
	await _settle(0.4)
	if not get_tree().current_scene.find_child(window_name, true, false).visible:
		_fail("%s did not open" % window_name)


func _close_windows() -> void:
	for _i in 6:
		if not _controls.windows.is_any_open():
			return
		await _tap(JOY_BUTTON_B)
		await _settle(0.2)
	_fail("a window stays open: %s" % [_controls.windows.all()])


## Presses A on every thought on screen or waiting.
func _read_on() -> void:
	for _i in 12:
		if not DialogManager.is_showing():
			return
		await _tap(JOY_BUTTON_A)
		await _settle(0.3)
	_fail("a dialog does not close")


# --- What is on screen --------------------------------------------------------------------------------------------------


func _targets() -> DeckTargets:
	return _controls.world.targets


func _intro() -> RefCounted:
	return ConnectionManager.session.intro_connector


func _item_row(player_item_id: int) -> Control:
	for row in get_tree().current_scene.find_children("*", "Control", true, false):
		if row.scene_file_path == _ITEM_ROW and row.player_item_id == player_item_id and row.is_visible_in_tree():
			return row
	return null


func _hud_button(target_id: StringName) -> Control:
	var profile: MasterProfile = get_tree().current_scene.find_child("MasterProfile", true, false)
	return profile.tutorial_targets().get(target_id)


func _first_slot() -> Control:
	var shortcuts: Shortcuts = get_tree().current_scene.find_child("Shortcuts", true, false)
	return shortcuts.find_children("*", "ShortcutContainer", true, false).front()


func _answer_button(topic: int) -> Control:
	for button: Button in _dialog().find_children("*", "Button", true, false):
		for connection in button.pressed.get_connections():
			if connection["callable"].get_bound_arguments() == [topic]:
				return button
	return null


func _shot(shot_name: String) -> void:
	if not _shots.is_empty():
		await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png("%s-%s.png" % [_shots, shot_name])
