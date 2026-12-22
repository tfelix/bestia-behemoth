class_name CameraShaker extends Node
## Lets its camera feel the shakes that effects send out with [method shake_at]. An effect needs no camera for that:
## the shakers listen in a group, only the one whose camera is in use answers, and without one nothing happens.
## Nor does anything happen when the player turned [member ClientSettings.camera_shake] off.
##
## Moves the camera by its offsets and its roll alone, so its position and heading stay true for whatever reads them.

const _GROUP := &"camera_shaker"
const _ATTACK_SECONDS := 0.04

@export var camera: Camera3D
## Where the distance to a blow is measured from: what the camera looks at, since zooming out is not walking away.
@export var listener: Node3D
## The hardest the view is ever shaken, however many blows land at once. See [member CameraShake.strength].
@export_range(0.0, 0.1, 0.001) var max_strength := 0.025
@export_range(0.0, 5.0, 0.05, "suffix:°") var max_roll_degrees := 0.8

var _running: Array[Tremor] = []


## Sends a blow at [param at] to the camera in use. A blow twice the [param size] is twice as hard and felt twice as far.
static func shake_at(at: Vector3, shake: CameraShake, size := 1.0) -> void:
	(Engine.get_main_loop() as SceneTree).call_group(_GROUP, &"_feel_at", at, shake, size)


## Shakes the camera in use wherever it is, as an earthquake does.
static func shake_everywhere(shake: CameraShake) -> void:
	(Engine.get_main_loop() as SceneTree).call_group(_GROUP, &"_feel", shake, 1.0)


func _enter_tree() -> void:
	add_to_group(_GROUP)


func _ready() -> void:
	set_process(false)


func _feel_at(at: Vector3, shake: CameraShake, size: float) -> void:
	_feel(shake, shake.felt_at(listener.global_position.distance_to(at), size))


func _feel(shake: CameraShake, felt: float) -> void:
	if felt <= 0.0 or not camera.current or not SettingsManager.get_instance().camera_shake:
		return
	_running.append(Tremor.new(shake, felt))
	set_process(true)


func _process(delta: float) -> void:
	var shift := Vector2.ZERO
	var roll := 0.0
	for tremor in _running:
		tremor.age += delta
		shift += tremor.shift()
		roll += tremor.roll_degrees()
	_running = _running.filter(func(tremor: Tremor) -> bool: return not tremor.is_over())

	shift = shift.limit_length(max_strength) * _view_height()
	camera.h_offset = shift.x
	camera.v_offset = shift.y
	camera.rotation.z = deg_to_rad(clampf(roll, -max_roll_degrees, max_roll_degrees))
	set_process(not _running.is_empty())


## In metres, at the distance of the [member listener].
func _view_height() -> float:
	var distance := camera.global_position.distance_to(listener.global_position)
	return 2.0 * distance * tan(deg_to_rad(camera.fov) * 0.5)


## One blow, as it dies away.
class Tremor:
	var age := 0.0
	var _shake: CameraShake
	var _felt: float
	var _phase := Vector3(randf(), randf(), randf()) * TAU

	func _init(shake: CameraShake, felt: float) -> void:
		_shake = shake
		_felt = felt

	func is_over() -> bool:
		return age >= _shake.seconds

	func shift() -> Vector2:
		return Vector2(_wave(_phase.x), _wave(_phase.y)) * _shake.strength * _level()

	func roll_degrees() -> float:
		return _wave(_phase.z) * _shake.roll_degrees * _level()

	func _level() -> float:
		var left := clampf(1.0 - age / _shake.seconds, 0.0, 1.0)
		return _felt * left * left * minf(age / _ATTACK_SECONDS, 1.0)

	## Two sines rather than a random jump per frame, so it looks the same at every frame rate.
	func _wave(phase: float) -> float:
		var turn := TAU * _shake.frequency * age
		return 0.65 * sin(turn + phase) + 0.35 * sin(turn * 1.73 + phase * 2.3)
