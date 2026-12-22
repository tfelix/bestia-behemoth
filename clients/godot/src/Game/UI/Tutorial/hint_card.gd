class_name HintCard
extends PanelContainer
## A hint's words, at the side of the screen. It looks like parchment, not like the game's window chrome, so it never
## reads as a window the player has to work in.

signal read_confirmed
signal dismissed
## The answer to [method ask].
signal answered(yes: bool)

const _PARCHMENT := Color(0.95, 0.90, 0.78)
const INK := Color(0.24, 0.17, 0.10)
const _EDGE := Color(0.78, 0.58, 0.24)
const _BUTTON_LINE := Color(0.45, 0.27, 0.10)
const _SLIDE_SECONDS := 0.25
const _SLIDE_DISTANCE := 40.0
const _ASK_ICON := preload("res://Theme/Icons/book.svg")

@onready var _icon: TextureRect = %Icon
@onready var _title: Label = %Title
@onready var _text: Label = %Text
@onready var _step: Label = %Step
@onready var _got_it: Button = %GotIt
@onready var _close: Button = %Close
@onready var _no: Button = %No

var _asking := false


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(_PARCHMENT, 6, 12, _EDGE, 2))
	for label: Label in [_title, _text, _step]:
		label.add_theme_color_override("font_color", INK)
	_close.add_theme_color_override("font_color", INK)
	_icon.modulate = INK
	_style_button(_got_it)
	_style_button(_no)
	_got_it.pressed.connect(_on_got_it_pressed)
	_close.pressed.connect(_on_close_pressed)
	_no.pressed.connect(_on_close_pressed)
	hide()


func _style_button(button: Button) -> void:
	button.add_theme_stylebox_override("normal", UiStyle.framed(_EDGE, _BUTTON_LINE, 10))
	button.add_theme_stylebox_override("hover", UiStyle.framed(_EDGE.lightened(0.15), _BUTTON_LINE, 10))
	button.add_theme_stylebox_override("pressed", UiStyle.framed(_EDGE.darkened(0.15), _BUTTON_LINE, 10))
	button.add_theme_stylebox_override("focus", StyleBoxEmpty.new())
	for state in ["font_color", "font_hover_color", "font_pressed_color"]:
		button.add_theme_color_override(state, INK)


func present(title: String, text: String, icon: Texture2D, step: int, step_count: int, closes_on_read: bool) -> void:
	_title.text = title
	_text.text = text
	_icon.texture = icon
	_icon.visible = icon != null
	_step.text = "%d / %d" % [step + 1, step_count]
	_step.visible = step_count > 1
	_got_it.visible = closes_on_read
	_got_it.text = tr("TUTORIAL_GOT_IT")
	_no.hide()
	_asking = false
	if not visible:
		_slide_in()


## A yes/no question in the card's place, answered through [signal answered].
func ask(title: String, text: String) -> void:
	_title.text = title
	_text.text = text
	_icon.texture = _ASK_ICON
	_icon.show()
	_step.hide()
	_got_it.text = tr("TUTORIAL_ASK_YES")
	_got_it.show()
	_no.text = tr("TUTORIAL_ASK_NO")
	_no.show()
	_asking = true
	if not visible:
		_slide_in()


func _slide_in() -> void:
	show()
	modulate.a = 0.0
	var rest_x := position.x
	position.x = rest_x + _SLIDE_DISTANCE
	var tween := create_tween().set_parallel().set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_OUT)
	tween.tween_property(self, "modulate:a", 1.0, _SLIDE_SECONDS)
	tween.tween_property(self, "position:x", rest_x, _SLIDE_SECONDS)


func _on_got_it_pressed() -> void:
	if _asking:
		answered.emit(true)
	else:
		read_confirmed.emit()


func _on_close_pressed() -> void:
	if _asking:
		answered.emit(false)
	else:
		dismissed.emit()
