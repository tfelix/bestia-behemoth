class_name ArenaFx
extends Node3D

## The sparks, bolts, rings and numbers of the arena. Every effect removes itself.

const _BURST := preload("res://Game/Cards/Arena/Fx/Burst.tscn")
const _BOLT := preload("res://Game/Cards/Arena/Fx/Bolt.tscn")
const _WAVE := preload("res://Game/Cards/Arena/Fx/Wave.tscn")
const _NUMBER := preload("res://Game/Cards/Arena/Fx/FloatingNumber.tscn")

const _SHAKE_FADE := 7.0

## What the camera adds to its place.
var shake_offset := Vector2.ZERO

var _shake := 0.0


func _process(delta: float) -> void:
	_shake = lerpf(_shake, 0.0, 1.0 - exp(-delta * _SHAKE_FADE))
	var seconds := Time.get_ticks_msec() / 1000.0
	shake_offset = Vector2(sin(seconds * 61.0), sin(seconds * 47.0 + 1.3)) * _shake


## [param power] is 1 for an ordinary blow.
func shake(power: float) -> void:
	_shake = maxf(_shake, 0.03 * power)


## Sparks and a flash of light at [param at].
func burst(at: Vector3, color: Color, power: float = 1.0) -> void:
	var burst_node: ArenaBurst = _BURST.instantiate()
	add_child(burst_node)
	burst_node.global_position = at
	burst_node.go_off(color, power)


## A ring that runs outward over the board.
func wave(at: Vector3, color: Color, radius: float, seconds: float = 0.45) -> void:
	var ring: MeshInstance3D = _WAVE.instantiate()
	add_child(ring)
	ring.global_position = Vector3(at.x, maxf(at.y, 0.06), at.z)
	ring.scale = Vector3.ONE * radius * 2.0
	ring.set_instance_shader_parameter(&"colour", color)
	var running := ring.create_tween()
	running.tween_method(func(t: float) -> void: ring.set_instance_shader_parameter(&"progress", t), 0.0, 1.0, seconds)\
			.set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_OUT)
	running.tween_callback(ring.queue_free)


## Flies in an arc; the tween is done when it arrives.
func bolt(from: Vector3, to: Vector3, color: Color, seconds: float) -> Tween:
	var bolt_node: ArenaBolt = _BOLT.instantiate()
	add_child(bolt_node)
	return bolt_node.fly(from, to, color, seconds)


func number(at: Vector3, text: String, color: Color) -> void:
	var label: Label3D = _NUMBER.instantiate()
	add_child(label)
	label.global_position = at
	label.text = text
	label.modulate = color
	label.scale = Vector3.ONE * 0.4
	var rising := label.create_tween()
	rising.tween_property(label, "scale", Vector3.ONE, 0.16).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	rising.parallel().tween_property(label, "global_position", at + Vector3(0, 0.5, -0.12), 0.9).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_OUT)
	rising.tween_property(label, "modulate:a", 0.0, 0.25)
	rising.parallel().tween_property(label, "outline_modulate:a", 0.0, 0.25)
	rising.tween_callback(label.queue_free)
