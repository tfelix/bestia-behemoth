class_name NoticePopup
extends Control
## A notice the player has to answer: a dimmed screen, a window, one or two buttons.
##
## Takes every key while it is up, so nothing behind it - the ESC menu, a hotkey - reacts to a key meant for it.
## Enter confirms; Escape picks the secondary button when there is one.

## Fires once, as the popup starts to fade out.
signal answered(accepted: bool)

@export_range(0.0, 2.0, 0.05, "suffix:s") var fade_seconds := 0.15

var _answered := false

@onready var _icon: TextureRect = %Icon
@onready var _title: Label = %Title
@onready var _accent: ColorRect = %Accent
@onready var _body: Label = %Body
@onready var _confirm: Button = %ConfirmButton
@onready var _secondary: Button = %SecondaryButton


func _ready() -> void:
	_confirm.pressed.connect(_answer.bind(true))
	_secondary.pressed.connect(_answer.bind(false))


func present(kind: NoticeKind, title: String, text: String, confirm_label: String, secondary_label: String) -> void:
	_icon.texture = kind.icon
	_icon.modulate = kind.accent
	_accent.color = kind.accent
	_title.text = title
	_body.text = text
	_confirm.text = confirm_label
	_secondary.text = secondary_label
	_secondary.visible = not secondary_label.is_empty()

	modulate.a = 0.0
	create_tween().tween_property(self, "modulate:a", 1.0, fade_seconds)
	_confirm.grab_focus.call_deferred()


func _input(event: InputEvent) -> void:
	if not event is InputEventKey:
		return
	get_viewport().set_input_as_handled()
	if _answered or not event.pressed or event.echo:
		return
	if event.is_action("ui_accept"):
		_answer(true)
	elif event.is_action("ui_cancel") and _secondary.visible:
		_answer(false)


func _answer(accepted: bool) -> void:
	if _answered:
		return
	_answered = true
	answered.emit(accepted)

	var fade := create_tween()
	fade.tween_property(self, "modulate:a", 0.0, fade_seconds)
	fade.tween_callback(queue_free)
