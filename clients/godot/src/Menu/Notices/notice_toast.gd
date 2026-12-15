class_name NoticeToast
extends PanelContainer
## A notice that fades in, stays for its kind's show time and fades out. Hovering holds it; a click dismisses it.

@export_range(0.0, 2.0, 0.05, "suffix:s") var fade_seconds := 0.2

var _tween: Tween

@onready var _stripe: ColorRect = %Stripe
@onready var _icon: TextureRect = %Icon
@onready var _title: Label = %Title
@onready var _body: Label = %Body


func _ready() -> void:
	mouse_entered.connect(func() -> void: if _tween: _tween.pause())
	mouse_exited.connect(func() -> void: if _tween: _tween.play())


## Without a title the text takes the title line, so a short toast is one line rather than a heading and a line.
func present(kind: NoticeKind, title: String, text: String) -> void:
	_stripe.color = kind.accent
	_icon.texture = kind.icon
	_icon.modulate = kind.accent
	_title.text = title if not title.is_empty() else text
	_body.text = text
	_body.visible = not title.is_empty() and not text.is_empty()

	modulate.a = 0.0
	_tween = create_tween()
	_tween.tween_property(self, "modulate:a", 1.0, fade_seconds)
	_tween.tween_interval(kind.show_seconds)
	_tween.tween_property(self, "modulate:a", 0.0, fade_seconds)
	_tween.tween_callback(queue_free)


func _gui_input(event: InputEvent) -> void:
	if event is InputEventMouseButton and event.pressed and event.button_index == MOUSE_BUTTON_LEFT:
		queue_free()
		accept_event()
