class_name HintCallout
extends Control
## A one-line label beside the hint's target, with a small arrow pointing at it. Sits below the target, or above it
## when there is no room below.

const _GAP := 14.0
const _SCREEN_MARGIN := 8.0
const _ARROW_SIZE := 8.0
const _BOB_PIXELS := 3.0
const _BOB_SECONDS := 0.9

var _target: Control
var _time := 0.0
var _points_down := false

@onready var _panel: PanelContainer = %Panel
@onready var _label: Label = %Label


func _ready() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	_panel.add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.ACCENT, 4, 8))
	_label.add_theme_color_override("font_color", HintCard.INK)
	_hide_callout()


## An empty text, or a null target, hides it.
func point_at(target: Control, text: String) -> void:
	_target = target
	_label.text = text
	if target == null or text.is_empty():
		_hide_callout()
		return
	_panel.reset_size()
	show()
	set_process(true)


func _hide_callout() -> void:
	_target = null
	hide()
	set_process(false)


func _process(delta: float) -> void:
	_time += delta
	_panel.visible = TutorialCoach.is_on_screen(_target)
	if _panel.visible:
		_place_panel()
	queue_redraw()


func _place_panel() -> void:
	var target_rect := TutorialCoach.rect_in(self, _target)
	var bob := sin(_time * TAU / _BOB_SECONDS) * _BOB_PIXELS
	var panel_size := _panel.size

	var below_y := target_rect.end.y + _GAP
	_points_down = below_y + panel_size.y > size.y
	var y := target_rect.position.y - _GAP - panel_size.y - bob if _points_down else below_y + bob

	var x := clampf(target_rect.get_center().x - panel_size.x / 2.0, _SCREEN_MARGIN, size.x - panel_size.x - _SCREEN_MARGIN)
	_panel.position = Vector2(x, y)


func _draw() -> void:
	if not _panel.visible:
		return
	var panel_rect := Rect2(_panel.position, _panel.size)
	var tip_x := clampf(TutorialCoach.rect_in(self, _target).get_center().x, panel_rect.position.x + _ARROW_SIZE,
			panel_rect.end.x - _ARROW_SIZE)
	var base_y := panel_rect.end.y if _points_down else panel_rect.position.y
	var tip_y := base_y + (_ARROW_SIZE if _points_down else -_ARROW_SIZE)
	draw_colored_polygon(PackedVector2Array([
		Vector2(tip_x - _ARROW_SIZE, base_y),
		Vector2(tip_x + _ARROW_SIZE, base_y),
		Vector2(tip_x, tip_y),
	]), UiStyle.ACCENT)
