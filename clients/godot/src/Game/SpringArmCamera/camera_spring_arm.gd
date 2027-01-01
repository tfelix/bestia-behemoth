extends Node3D
class_name CameraRig

# Inspired by https://www.youtube.com/watch?v=ZCb12AHKMfE

@export var mouse_sensibility :=  0.0035
@export_range(-90.0, 0.0, 0.1, "radians_as_degrees") var min_vertical_angle: float = deg_to_rad(-80.0)
@export_range(-90.0, 0.0, 0.1, "radians_as_degrees") var max_vertical_angle: float = deg_to_rad(-35.0)
@export_range(1, 20, 0.5, "suffix:m") var min_cam_distance: float = 10.0
@export_range(15, 80, 0.5, "suffix:m") var max_cam_distance: float = 45.0
## Each wheel notch scales the distance by this factor, so a notch feels the same up close and far out.
@export_range(1.01, 1.5, 0.01) var zoom_factor: float = 1.1
## The pitch the camera leans towards at the nearest and the farthest zoom: shallow up close to see the
## world, steep far out to read the field. Zooming moves the pitch by the difference between the two
## points on this line, so a pitch the player dragged to keeps its offset rather than snapping back.
@export_range(-90.0, 0.0, 0.1, "radians_as_degrees") var near_zoom_pitch: float = deg_to_rad(-35.0)
@export_range(-90.0, 0.0, 0.1, "radians_as_degrees") var far_zoom_pitch: float = deg_to_rad(-70.0)


@export_group("Indoors")
## How near the view may come in a building.
@export_range(1, 20, 0.5, "suffix:m") var indoor_min_cam_distance: float = 5.0
## Where the view goes when the player enters one: over the walls and into the room.
@export_range(1, 40, 0.5, "suffix:m") var indoor_cam_distance: float = 9.0
@export_range(-90.0, 0.0, 0.1, "radians_as_degrees") var indoor_pitch: float = deg_to_rad(-65.0)
@export_range(0, 5, 0.05, "suffix:s") var indoor_glide_seconds: float = 0.9

@onready var spring_arm := $SpringArm3D

const CAMERA_SAVE_PATH = "user://camera_config.json"

const _RMB_DRAG_THRESHOLD_PX: float = 5.0

var _rmb_pressed: bool = false
var _rmb_dragged: bool = false
var _rmb_press_position: Vector2 = Vector2.ZERO
## Set by [method frame]: a cutscene holds the view, so the player can neither turn it nor have it saved.
var _framed: bool = false
var _framing: Tween

var _is_leaning_in: bool = false
var _gliding: Tween
## The view the player had outside, as pitch and distance. Only means something while leaning in or gliding back.
var _outdoor_view: Vector2


func _ready() -> void:
	# The scene leaves the pivot level, which is outside the pitch limits; without a saved camera this is
	# where it starts.
	rotation.x = _zoom_pitch(spring_arm.spring_length)
	load_camera()


## Runs when the game scene is left as well as on shutdown, since the engine frees
## the scene tree on quit.
func _exit_tree() -> void:
	save_camera()


## Holds the view [param length] metres away at [param pitch] for a cutscene, at the player's yaw unless another is
## given. It gets there in [param seconds].
func frame(pitch: float, length: float, yaw: float = rotation.y, seconds: float = 0.0) -> void:
	_framed = true
	_rmb_pressed = false
	_rmb_dragged = false
	_stop_gliding()
	if _framing != null:
		_framing.kill()

	var turned := rotation.y + angle_difference(rotation.y, yaw)
	if seconds <= 0.0:
		rotation = Vector3(pitch, turned, 0.0)
		spring_arm.spring_length = length
		return

	_framing = create_tween().set_parallel().set_trans(Tween.TRANS_SINE)
	_framing.tween_property(self, "rotation", Vector3(pitch, turned, 0.0), seconds)
	_framing.tween_property(spring_arm, "spring_length", length, seconds)


## Moves the view out to at least [param length] metres and lifts it to at least [param pitch], for something too tall
## to see from close by. Unlike [method frame] it leaves the view to the player afterwards.
func pull_back(pitch: float, length: float, seconds: float) -> void:
	if _framed:
		return

	_stop_gliding()
	var pulling := create_tween().set_parallel().set_trans(Tween.TRANS_SINE)
	pulling.tween_property(self, "rotation:x", maxf(rotation.x, pitch), seconds)
	pulling.tween_property(spring_arm, "spring_length", maxf(spring_arm.spring_length, length), seconds)


## Leans in over the room the player has entered, if they want that, and goes back to their view from outside when they
## leave. To be told every frame, so that the setting applies at once.
func set_indoors(is_indoors: bool) -> void:
	var leans_in := is_indoors and SettingsManager.get_instance().indoor_zoom
	if leans_in == _is_leaning_in or _framed:
		return

	_is_leaning_in = leans_in
	if not leans_in:
		_glide_to(_outdoor_view)
		return

	if not _is_gliding():
		_outdoor_view = _view()
	_glide_to(Vector2(minf(_outdoor_view.x, indoor_pitch), minf(_outdoor_view.y, indoor_cam_distance)))


func _view() -> Vector2:
	return Vector2(rotation.x, spring_arm.spring_length)


func _glide_to(view: Vector2) -> void:
	_stop_gliding()
	_gliding = create_tween().set_parallel().set_trans(Tween.TRANS_SINE).set_ease(Tween.EASE_IN_OUT)
	_gliding.tween_property(self, "rotation:x", view.x, indoor_glide_seconds)
	_gliding.tween_property(spring_arm, "spring_length", view.y, indoor_glide_seconds)


func _is_gliding() -> bool:
	return _gliding != null and _gliding.is_running()


## Where the view has got to is where it stays: the player has taken over.
func _stop_gliding() -> void:
	if _gliding != null:
		_gliding.kill()


func _unhandled_input(event: InputEvent) -> void:
	if _framed:
		return

	if event is InputEventMouseMotion and Input.mouse_mode == Input.MOUSE_MODE_CAPTURED:
		_stop_gliding()
		rotation.y -= event.relative.x * mouse_sensibility
		rotation.y = wrapf(rotation.y, 0.0, TAU) # between 0 and 360 degree.
		rotation.x -= event.relative.y * mouse_sensibility
		rotation.x = clamp(rotation.x, min_vertical_angle, max_vertical_angle)

	# RMB doesn't capture the mouse immediately: a "clean" press+release (no
	# drag past the threshold) is a right-click for MouseManager's context
	# menu, only a drag beyond the threshold starts the camera-look capture.
	if event is InputEventMouseMotion and _rmb_pressed and not _rmb_dragged:
		if event.position.distance_to(_rmb_press_position) > _RMB_DRAG_THRESHOLD_PX:
			_rmb_dragged = true
			Input.set_mouse_mode(Input.MOUSE_MODE_CAPTURED)

	# The wheel turns a placement ghost or picks the aimed skill's level instead of zooming, and it belongs to whatever
	# panel it is over: Godot hands on a wheel event no Control claimed, so a list scrolled to its end would
	# otherwise zoom the world. Asked rather than raced for: both nodes take this through _unhandled_input,
	# and neither can rely on running first.
	var zoom_suppressed := false
	var mouse_manager := MouseManager.get_instance()
	if mouse_manager != null:
		zoom_suppressed = mouse_manager.is_placing() or mouse_manager.is_choosing_skill_level() \
				or mouse_manager.is_pointer_over_ui()

	if event.is_action_pressed("camera_zoom_in") and not zoom_suppressed:
		_zoom_to(spring_arm.spring_length / zoom_factor)
	if event.is_action_pressed("camera_zoom_out") and not zoom_suppressed:
		_zoom_to(spring_arm.spring_length * zoom_factor)

	if event.is_action_pressed("camera_mouse_capture"):
		var mouse := MouseManager.get_instance()
		if mouse != null and mouse.is_targeting():
			mouse.cancel_targeting()
			return
		_rmb_pressed = true
		_rmb_dragged = false
		_rmb_press_position = get_viewport().get_mouse_position()

	if event.is_action_released("camera_mouse_capture") and _rmb_pressed:
		_rmb_pressed = false
		if _rmb_dragged:
			_rmb_dragged = false
			if Input.mouse_mode == Input.MOUSE_MODE_CAPTURED:
				Input.set_mouse_mode(Input.MOUSE_MODE_VISIBLE)
				# Capturing parks the pointer at the window centre; put it back where the drag began.
				get_viewport().warp_mouse(_rmb_press_position)
		else:
			MouseManager.get_instance().right_clicked(get_viewport().get_mouse_position())


## Turns the view by [param yaw] radians, for an input that is not the mouse.
func turn(yaw: float) -> void:
	if not _framed:
		rotation.y = wrapf(rotation.y + yaw, 0.0, TAU)


## Zooms by [param notches] of the wheel, out where positive.
func zoom(notches: float) -> void:
	if not _framed:
		_zoom_to(spring_arm.spring_length * pow(zoom_factor, notches))


func _zoom_to(length: float) -> void:
	_stop_gliding()
	var nearest := indoor_min_cam_distance if _is_leaning_in else min_cam_distance
	var old_length: float = spring_arm.spring_length
	var new_length: float = clamp(length, nearest, max_cam_distance)
	spring_arm.spring_length = new_length
	rotation.x = clamp(
		rotation.x + _zoom_pitch(new_length) - _zoom_pitch(old_length),
		min_vertical_angle,
		max_vertical_angle
	)


func _zoom_pitch(length: float) -> float:
	var t: float = clamp(inverse_lerp(min_cam_distance, max_cam_distance, length), 0.0, 1.0)
	return lerp(near_zoom_pitch, far_zoom_pitch, t)


func save_camera() -> void:
	if _framed:
		return

	var view := _outdoor_view if _is_leaning_in or _is_gliding() else _view()
	var config = {
		"yaw": rotation.y,
		"pitch": view.x,
		"spring_length": view.y,
	}

	var file = FileAccess.open(CAMERA_SAVE_PATH, FileAccess.WRITE)
	if not file:
		push_error("Failed to save camera configuration")
		return

	file.store_string(JSON.stringify(config, "\t"))
	file.close()


func load_camera() -> void:
	if not FileAccess.file_exists(CAMERA_SAVE_PATH):
		print("No camera configuration found, using scene defaults")
		return

	var file = FileAccess.open(CAMERA_SAVE_PATH, FileAccess.READ)
	if not file:
		push_error("Failed to load camera configuration")
		return

	var json_string = file.get_as_text()
	file.close()

	var json = JSON.new()
	var error = json.parse(json_string)
	if error != OK:
		push_error("Failed to parse camera JSON: ", json.get_error_message())
		return

	var config = json.data
	if typeof(config) != TYPE_DICTIONARY:
		push_error("Invalid camera data format")
		return

	# Re-apply the same wrap/clamp as the input handling: the saved values might come
	# from a build with different angle or distance limits.
	rotation.y = wrapf(_read_float(config, "yaw", rotation.y), 0.0, TAU)
	rotation.x = clamp(_read_float(config, "pitch", rotation.x), min_vertical_angle, max_vertical_angle)
	spring_arm.spring_length = clamp(
		_read_float(config, "spring_length", spring_arm.spring_length),
		min_cam_distance,
		max_cam_distance
	)


func _read_float(config: Dictionary, key: String, fallback: float) -> float:
	var value = config.get(key, fallback)
	if typeof(value) != TYPE_FLOAT and typeof(value) != TYPE_INT:
		return fallback
	return float(value)
