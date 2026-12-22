class_name ArenaBolt
extends Node3D

## A ball of an element's light that flies from a card to its target and leaves a trail.

@export var ball: MeshInstance3D
@export var trail: GPUParticles3D
@export var light: OmniLight3D


func fly(from: Vector3, to: Vector3, color: Color, seconds: float) -> Tween:
	global_position = from
	ball.set_instance_shader_parameter(&"colour", color)
	trail.set_instance_shader_parameter(&"colour", color)
	light.light_color = color
	var arc := Vector3(0, 0.25 * from.distance_to(to), 0)
	var flight := create_tween()
	flight.tween_method(func(t: float) -> void: global_position = from.lerp(to, t) + arc * 4.0 * t * (1.0 - t) * (1.0 - t * 0.5), 0.0, 1.0, seconds)\
			.set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_IN)
	flight.finished.connect(_fade)
	return flight


## The trail outlives the ball.
func _fade() -> void:
	ball.visible = false
	trail.emitting = false
	light.visible = false
	get_tree().create_timer(trail.lifetime).timeout.connect(queue_free)
