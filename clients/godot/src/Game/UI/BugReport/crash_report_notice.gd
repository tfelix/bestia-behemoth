class_name CrashReportNotice extends CanvasLayer
## The first start's notice that crash reports are sent: a modal card over a dimmed screen, in the main menu's
## panel style, so nothing behind it takes a click until it is read.

## Fires once, as the notice starts to fade out. Esc counts as "Got it": an opt-out should not happen by accident.
signal answered(keep_sending: bool)

const _FADE_SECONDS := 0.18

@onready var _root: Control = %Root
@onready var _ok_button: Button = %OkButton
@onready var _turn_off_button: Button = %TurnOffButton


func _ready() -> void:
	_ok_button.pressed.connect(_close.bind(true))
	_turn_off_button.pressed.connect(_close.bind(false))
	_ok_button.grab_focus.call_deferred()
	_root.modulate.a = 0.0
	create_tween().tween_property(_root, "modulate:a", 1.0, _FADE_SECONDS)


## Before a dialog behind it, which Esc closes too.
func _input(event: InputEvent) -> void:
	if event.is_action_pressed("ui_cancel"):
		get_viewport().set_input_as_handled()
		_close(true)


func _close(keep_sending: bool) -> void:
	if _ok_button.disabled:
		return
	_ok_button.disabled = true
	_turn_off_button.disabled = true
	answered.emit(keep_sending)
	var fade := create_tween()
	fade.tween_property(_root, "modulate:a", 0.0, _FADE_SECONDS)
	fade.tween_callback(queue_free)
