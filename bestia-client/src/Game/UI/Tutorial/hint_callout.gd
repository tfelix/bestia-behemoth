class_name HintCallout
extends Control
## A one-line label beside the hint's target, with a small arrow pointing at it. Sits below the target, or above it
## when there is no room below; held on screen with its arrow on its side when the target is at the screen's edge.

const _GAP := 14.0
const _SCREEN_MARGIN := 8.0
const _ARROW_SIZE := 8.0
## The panel's corner radius: an arrow keeps clear of the rounding, where it would stand off the edge.
const _CORNER := 4
const _BOB_PIXELS := 3.0
const _BOB_SECONDS := 0.9

var _target: Control
var _time := 0.0
var _points_down := false

@onready var _panel: PanelContainer = %Panel
@onready var _label: Label = %Label


func _ready() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	_panel.add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.ACCENT, _CORNER, 8))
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
	# Whole pixels, so the arrow drawn against the panel's edge meets it rather than a pixel off it.
	var bob := roundf(sin(_time * TAU / _BOB_SECONDS) * _BOB_PIXELS)
	var panel_size := _panel.size

	var below_y := target_rect.end.y + _GAP
	_points_down = below_y + panel_size.y > size.y
	var y := target_rect.position.y - _GAP - panel_size.y - bob if _points_down else below_y + bob

	var x := clampf(target_rect.get_center().x - panel_size.x / 2.0, _SCREEN_MARGIN, size.x - panel_size.x - _SCREEN_MARGIN)
	_panel.position = Vector2(x, y).round()


func _draw() -> void:
	if not _panel.visible:
		return
	var panel_rect := Rect2(_panel.position, _panel.size)
	var target_x := TutorialCoach.rect_in(self, _target).get_center().x
	# Past the panel's end, as the panel is held on screen while its target is at the edge: the arrow goes on that
	# side, at the top, and points out to it. Above or below the target the arrow would only point at nothing.
	var side_from := panel_rect.position.x + _CORNER + _ARROW_SIZE
	var side_to := panel_rect.end.x - _CORNER - _ARROW_SIZE
	if target_x < side_from or target_x > side_to:
		_draw_side_arrow(panel_rect, target_x < side_from)
		return

	# Its base reaches a pixel into the panel, so no seam shows between them.
	var base_y := panel_rect.end.y - 1.0 if _points_down else panel_rect.position.y + 1.0
	var tip_y := base_y + (_ARROW_SIZE + 1.0 if _points_down else -_ARROW_SIZE - 1.0)
	draw_colored_polygon(PackedVector2Array([
		Vector2(target_x - _ARROW_SIZE, base_y),
		Vector2(target_x + _ARROW_SIZE, base_y),
		Vector2(target_x, tip_y),
	]), UiStyle.ACCENT)


func _draw_side_arrow(panel_rect: Rect2, left: bool) -> void:
	var base_x := panel_rect.position.x + 1.0 if left else panel_rect.end.x - 1.0
	var tip_x := base_x + (-_ARROW_SIZE - 1.0 if left else _ARROW_SIZE + 1.0)
	var middle_y := panel_rect.position.y + _CORNER + _ARROW_SIZE
	draw_colored_polygon(PackedVector2Array([
		Vector2(base_x, middle_y - _ARROW_SIZE),
		Vector2(base_x, middle_y + _ARROW_SIZE),
		Vector2(tip_x, middle_y),
	]), UiStyle.ACCENT)
