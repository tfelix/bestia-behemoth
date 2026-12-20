class_name PulseRing
extends Control
## Rings that grow out of a control and fade, so the eye finds it. Takes no clicks, so the control under it still
## works.

const _PERIOD_SECONDS := 1.4
const _GROWTH := 14.0
const _GAP := 3.0
static var _COLOUR := UiStyle.ACCENT

var _target: Control
var _phase := 0.0
var _outline := _ring_style(3)
var _pulse := _ring_style(2)


func _ready() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	set_process(false)


## Null stops the ring.
func follow(target: Control) -> void:
	_target = target
	set_process(target != null)
	queue_redraw()


func _process(delta: float) -> void:
	_phase = fmod(_phase + delta / _PERIOD_SECONDS, 1.0)
	queue_redraw()


func _draw() -> void:
	if not TutorialCoach.is_on_screen(_target):
		return
	var rect := TutorialCoach.rect_in(self, _target).grow(_GAP)

	_outline.border_color = _COLOUR
	draw_style_box(_outline, rect)

	# Two pulses half a period apart, so one is always on its way out.
	for offset in [0.0, 0.5]:
		var t := fmod(_phase + offset, 1.0)
		_pulse.border_color = Color(_COLOUR, 1.0 - t)
		draw_style_box(_pulse, rect.grow(t * _GROWTH))


static func _ring_style(width: int) -> StyleBoxFlat:
	var style := StyleBoxFlat.new()
	style.draw_center = false
	style.set_border_width_all(width)
	style.set_corner_radius_all(6)
	return style
