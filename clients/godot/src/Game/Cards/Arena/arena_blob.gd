class_name ArenaBlob
extends Node3D

## The blob that watches the match from the rim of the board. It hops about, gets startled by hard hits and dozes off
## when nothing happens.

const _IDLE := &"Idle"
const _WALK := &"Walk"
const _SLEEP := &"Sleep"
const _HIT := &"Hit"
const _CHEER := &"Attack"
const _HOP_SPEED := 0.75
## The walk clip is made for this many metres a second at the size the blob has in the world.
const _WALK_CLIP_SPEED := 4.0
const _TURN_PACE := 7.0
const _DOZE_AFTER_SEC := 45.0
const _BLINK_SEC := 0.12

@export var clips: AnimationPlayer
@export var face_mesh: MeshInstance3D
## The places it hops between.
@export var spots: Array[Marker3D]

var _goal: Marker3D
var _rest_left := 4.0
var _quiet_for := 0.0
var _blink_in := 2.0


func _ready() -> void:
	clips.play(_IDLE)
	_goal = spots[0]
	global_position = _goal.global_position
	rotation.y = _goal.global_rotation.y


func _process(delta: float) -> void:
	_quiet_for += delta
	_blink(delta)
	if clips.current_animation == _HIT or clips.current_animation == _CHEER:
		return
	var way := _goal.global_position - global_position
	way.y = 0.0
	if way.length() > 0.04:
		_turn_to(atan2(way.x, way.z), delta)
		global_position += way.normalized() * minf(_HOP_SPEED * delta, way.length())
		return
	_turn_to(_goal.global_rotation.y, delta)
	if clips.current_animation == _WALK:
		clips.play(_IDLE, 0.2)
	_rest_left -= delta
	if _quiet_for > _DOZE_AFTER_SEC:
		if clips.current_animation != _SLEEP:
			clips.play(_SLEEP, 0.4)
	elif _rest_left <= 0.0:
		_rest_left = randf_range(7.0, 16.0)
		_goal = spots.pick_random()
		if _goal.global_position.distance_to(global_position) > 0.1:
			clips.play(_WALK, 0.2, _HOP_SPEED / (_WALK_CLIP_SPEED * scale.x))


## Something happened on the board.
func wake() -> void:
	_quiet_for = 0.0
	if clips.current_animation == _SLEEP:
		clips.play(_IDLE, 0.3)


func startle() -> void:
	_react(_HIT)


func cheer() -> void:
	_react(_CHEER)


func _react(clip: StringName) -> void:
	_quiet_for = 0.0
	clips.stop(true)
	clips.play(clip, 0.05)
	clips.queue(_IDLE)


func _turn_to(yaw: float, delta: float) -> void:
	rotation.y = lerp_angle(rotation.y, yaw, 1.0 - exp(-delta * _TURN_PACE))


func _blink(delta: float) -> void:
	_blink_in -= delta
	if _blink_in <= 0.0:
		_blink_in = randf_range(2.0, 6.0)
	var face := BestiaModelVisual.Face.OPEN
	match clips.current_animation:
		_SLEEP:
			face = BestiaModelVisual.Face.CLOSED
		_HIT:
			face = BestiaModelVisual.Face.HURT
		_CHEER:
			face = BestiaModelVisual.Face.ATTACK
		_:
			if _blink_in < _BLINK_SEC:
				face = BestiaModelVisual.Face.CLOSED
	face_mesh.set_instance_shader_parameter(&"eye_cell", Vector2(face, 0))


func hit_distance(from: Vector3, direction: Vector3) -> float:
	var hit = (global_transform * AABB(Vector3(-0.45, 0, -0.45), Vector3(0.9, 0.8, 0.9))).intersects_ray(from, direction)
	return from.distance_to(hit) if hit != null else INF
