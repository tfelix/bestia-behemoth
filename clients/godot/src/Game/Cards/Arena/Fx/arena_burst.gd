class_name ArenaBurst
extends Node3D

## Sparks that fly off a blow, with a short flash of light.

const _LIGHT_SECONDS := 0.35

@export var sparks: GPUParticles3D
@export var light: OmniLight3D
@export var flare: MeshInstance3D


func go_off(color: Color, power: float) -> void:
	sparks.amount = int(26 * power)
	sparks.set_instance_shader_parameter(&"colour", color)
	sparks.restart()
	light.light_color = color
	light.light_energy = 5.0 * power
	flare.set_instance_shader_parameter(&"colour", color)
	flare.scale = Vector3.ONE * (0.5 + 0.7 * power)
	var fading := create_tween()
	fading.tween_property(light, "light_energy", 0.0, _LIGHT_SECONDS)
	fading.parallel().tween_method(func(a: float) -> void: flare.set_instance_shader_parameter(&"strength", a), 1.0, 0.0, 0.22)
	fading.tween_interval(sparks.lifetime)
	fading.tween_callback(queue_free)
