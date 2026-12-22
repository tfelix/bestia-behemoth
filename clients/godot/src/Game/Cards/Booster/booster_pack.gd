class_name BoosterPack
extends Control

## The sealed pack of a [BoosterOpening]: [member tear] runs a slit across it, and [method tear_off] throws the upper
## strip away.

## booster_pack.gdshader's `part`.
enum Part { SEALED, BODY, STRIP }

var tear := 0.0:
	set(value):
		tear = value
		(_body.material as ShaderMaterial).set_shader_parameter("tear", value)
		_tear_sparks.position.x = size.x * value
		_tear_sparks.emitting = value > 0.0 and value < 1.0

@onready var _body: ColorRect = $Body
@onready var _strip: ColorRect = $Strip
@onready var _scraps: CPUParticles2D = $Scraps
@onready var _confetti: CPUParticles2D = $Confetti
@onready var _tear_sparks: CPUParticles2D = $TearSparks
@onready var _gather: CPUParticles2D = $Gather


func _ready() -> void:
	seal()


func seal() -> void:
	tear = 0.0
	gather(false)
	_strip.visible = false
	_strip.position = Vector2.ZERO
	_strip.rotation = 0.0
	_strip.modulate.a = 1.0
	_show_part(_body, Part.SEALED)
	_show_part(_strip, Part.STRIP)


## Where the cards come out, in the space of this node's parent.
func mouth() -> Vector2:
	return position + Vector2(size.x * 0.5, size.y * 0.12)


## Light streams into the pack while it holds its breath.
func gather(on: bool) -> void:
	_gather.emitting = on


func tear_off() -> void:
	gather(false)
	_confetti.restart()
	_show_part(_body, Part.BODY)
	_strip.visible = true
	_scraps.restart()
	var tween := create_tween().set_parallel()
	tween.tween_property(_strip, "position", Vector2(size.x * 0.9, -size.y * 0.55), 0.7)\
			.set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_OUT)
	tween.tween_property(_strip, "rotation", 1.4, 0.7)
	tween.tween_property(_strip, "modulate:a", 0.0, 0.3).set_delay(0.4)


func _show_part(rect: ColorRect, part: Part) -> void:
	(rect.material as ShaderMaterial).set_shader_parameter("part", part)
