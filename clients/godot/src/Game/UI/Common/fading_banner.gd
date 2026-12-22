class_name FadingBanner
extends Control
## Large words over the world that fade in, stay for a few seconds and fade out again.

const _FADE_IN_SECONDS := 0.6
const _HOLD_SECONDS := 2.6
const _FADE_OUT_SECONDS := 1.2

var _tween: Tween = null


func _ready() -> void:
	modulate.a = 0.0
	visible = false


## Starts over when the banner is already up.
func appear() -> void:
	if _tween != null:
		_tween.kill()
	visible = true
	modulate.a = 0.0

	_tween = create_tween()
	_tween.tween_property(self, "modulate:a", 1.0, _FADE_IN_SECONDS)
	_tween.tween_interval(_HOLD_SECONDS)
	_tween.tween_property(self, "modulate:a", 0.0, _FADE_OUT_SECONDS)
	_tween.tween_callback(func() -> void: visible = false)
