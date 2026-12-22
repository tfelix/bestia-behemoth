class_name DeckControls
extends Node

## Plays the whole client with the Deck's sticks and buttons: [DeckWorld] while the player walks the world,
## [DeckPointer] in windows and menus. Decides which of the two has the pad, and hands it to nobody while a scene loads.
##
## Added to the root once, by the main menu, because menus and world alike are played with it. There is none off the
## Deck, see [SteamDeck].

const _SCENE := "res://Deck/DeckControls.tscn"

## A mouse that moved less than this, in pixels, was only nudged: the pad stays in use.
const _MOUSE_NUDGE := 4.0

static var _is_installed := false

@export var world: DeckWorld
@export var pointer: DeckPointer
@export var windows: DeckWindows

var _pad := 0
var _is_pad_in_use := false
var _mouse_seen_at := Vector2.INF
## The pointer is at the HUD's buttons, which it reaches only when called there.
var _is_over_hud := false:
	set(value):
		_is_over_hud = value
		pointer.roams = value


static func install(tree: SceneTree) -> void:
	if _is_installed or not SteamDeck.is_active():
		return
	_is_installed = true
	DeckIcons.install()
	tree.root.add_child.call_deferred((load(_SCENE) as PackedScene).instantiate())


func _ready() -> void:
	windows.came_up.connect(_on_window_came_up)
	SceneManager.scene_changed.connect(_on_scene_changed)
	_use_pad()
	_enter_scene()


func _process(delta: float) -> void:
	windows.refresh()

	var hands_on := _is_pad_in_use and not _is_waiting()
	var points := hands_on and _is_pointing()
	if points:
		pointer.work(delta, _stick(JOY_AXIS_LEFT_X, JOY_AXIS_LEFT_Y), Input.get_joy_axis(_pad, JOY_AXIS_RIGHT_Y),
				Input.get_joy_axis(_pad, JOY_AXIS_TRIGGER_LEFT) > 0.5)
	else:
		pointer.rest()

	if hands_on and not points:
		world.work(delta, _stick(JOY_AXIS_LEFT_X, JOY_AXIS_LEFT_Y), _stick(JOY_AXIS_RIGHT_X, JOY_AXIS_RIGHT_Y))
	else:
		world.rest()


func _input(event: InputEvent) -> void:
	if event is InputEventMouse:
		if event.device != DeckPointer.DEVICE_ID:
			_on_mouse(event)
		return

	var motion := event as InputEventJoypadMotion
	var button := event as InputEventJoypadButton
	if motion == null and button == null:
		return

	# Never on to the interface: Godot would walk its own keyboard focus with it.
	get_viewport().set_input_as_handled()
	if button != null or absf(motion.axis_value) > 0.5:
		_pad = event.device
		_use_pad()
	if button != null and not _is_waiting():
		_press(button)


func _press(button: InputEventJoypadButton) -> void:
	# A button let go always reaches the pointer, which may have been holding something with it.
	if not button.pressed:
		pointer.release(button.button_index)
		return

	match button.button_index:
		JOY_BUTTON_START:
			_on_menu_pressed()
		JOY_BUTTON_BACK:
			_push_action(&"toggle_map")
		JOY_BUTTON_B when _is_pointing():
			_step_back()
		_ when _is_pointing():
			pointer.press(button.button_index)
		_:
			world.press(button.button_index)


## To the buttons of the HUD, and from there to the game menu.
func _on_menu_pressed() -> void:
	if MouseManager.get_instance() == null:
		return
	if _is_over_hud or windows.is_game_menu_open():
		_is_over_hud = false
		_push_escape()
		return
	_is_over_hud = true
	pointer.jump_into(windows.hud())


func _step_back() -> void:
	var mouse := MouseManager.get_instance()
	if mouse != null and mouse.is_targeting():
		mouse.cancel_targeting()
	elif _is_over_hud:
		_is_over_hud = false
		if windows.is_any_open():
			pointer.jump_into(windows.all().back())
	elif windows.is_any_open() and windows.close_top():
		pass
	else:
		_push_escape()


## In the menus, in a window, at the HUD's buttons and while aiming, which the mouse does too.
func _is_pointing() -> bool:
	var mouse := MouseManager.get_instance()
	return mouse == null or windows.is_any_open() or _is_over_hud or mouse.is_targeting()


## A scene is on its way, or a popup has the focus: Godot plays those with the pad by itself.
func _is_waiting() -> bool:
	if SceneManager.is_changing_scene() or SceneManager.is_loading_screen_up():
		return true
	return get_viewport().get_embedded_subwindows().any(func(popup: Window) -> bool: return popup.has_focus())


func _on_window_came_up(window: Control) -> void:
	_is_over_hud = false
	if window != null:
		pointer.jump_into(window)
	else:
		_enter_scene()


func _on_scene_changed(_path: String) -> void:
	_is_over_hud = false
	# The new scene takes its place only at the end of the frame that announces it.
	_enter_scene.call_deferred()


func _enter_scene() -> void:
	# A question outlives the scene it came up in.
	var question := windows.question()
	pointer.jump_into(question if question != null else get_tree().current_scene as Control)


func _use_pad() -> void:
	if _is_pad_in_use:
		return
	_is_pad_in_use = true
	Input.mouse_mode = Input.MOUSE_MODE_HIDDEN


func _on_mouse(event: InputEventMouse) -> void:
	if _mouse_seen_at.is_finite() and event.position.distance_to(_mouse_seen_at) < _MOUSE_NUDGE \
			and not event is InputEventMouseButton:
		return
	var is_first := not _mouse_seen_at.is_finite()
	_mouse_seen_at = event.position
	if is_first or event.position.distance_to(pointer.at) < _MOUSE_NUDGE:
		return
	if _is_pad_in_use:
		_is_pad_in_use = false
		Input.mouse_mode = Input.MOUSE_MODE_VISIBLE


func _stick(x: JoyAxis, y: JoyAxis) -> Vector2:
	return DeckStick.shaped(Vector2(Input.get_joy_axis(_pad, x), Input.get_joy_axis(_pad, y)))


func _push_escape() -> void:
	for pressed: bool in [true, false]:
		var key := InputEventKey.new()
		key.keycode = KEY_ESCAPE
		key.physical_keycode = KEY_ESCAPE
		key.pressed = pressed
		get_viewport().push_input(key)


func _push_action(action: StringName) -> void:
	for pressed: bool in [true, false]:
		var event := InputEventAction.new()
		event.action = action
		event.pressed = pressed
		get_viewport().push_input(event)
