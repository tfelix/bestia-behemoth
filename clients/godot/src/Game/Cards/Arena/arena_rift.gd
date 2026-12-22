class_name ArenaRift
extends MeshInstance3D

## Where a master's banished cards went: a crack in the board that is hardly there until the mouse is on it or a card
## falls through.

const _TRACE_WITH_CARDS := 0.3
const _HOVERED_OPEN := 0.4

var count := 0
var is_hovered := false

var _open := 0.0
var _trace := 0.0
var _pull := 0.0


func _process(delta: float) -> void:
	_open = lerpf(_open, maxf(_pull, _HOVERED_OPEN if is_hovered else 0.0), 1.0 - exp(-delta * 7.0))
	_trace = move_toward(_trace, _TRACE_WITH_CARDS if count > 0 else 0.0, delta)
	visible = _open > 0.005 or _trace > 0.0
	set_instance_shader_parameter(&"open", _open)
	set_instance_shader_parameter(&"trace", _trace)


## Tears open for [param seconds].
func pull(seconds: float) -> void:
	var opening := create_tween()
	opening.tween_property(self, "_pull", 1.0, 0.15)
	opening.tween_interval(seconds)
	opening.tween_property(self, "_pull", 0.0, 0.4)


func hit_distance(from: Vector3, direction: Vector3) -> float:
	var hit = Plane(Vector3.UP, global_position).intersects_ray(from, direction)
	if hit == null:
		return INF
	var away: Vector3 = (hit as Vector3) - global_position
	return from.distance_to(hit) if absf(away.x) < 0.6 and absf(away.z) < 0.35 else INF
