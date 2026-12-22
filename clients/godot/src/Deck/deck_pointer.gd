class_name DeckPointer
extends CanvasLayer

## A mouse pointer moved by the pad: the D-pad jumps from one clickable thing to the next, the left stick moves it freely.
## It speaks to the interface in mouse events, so every window that works with a mouse works with the pad.

## Marks this pointer's events, to tell them from a real mouse's.
const DEVICE_ID := 1000

## In pixels a second at full stick, and how much slower over something clickable, so it is easier to hit.
const _SPEED := 950.0
const _SPEED_OVER_STOP := 0.55

const _HOP_AGAIN_AFTER_SEC := 0.35
const _HOP_AGAIN_EVERY_SEC := 0.11

const _SCROLL_FROM := 0.3
const _SCROLL_SLOWEST_SEC := 0.22
const _SCROLL_FASTEST_SEC := 0.05

## A window that just opened is laid out, and has placed itself, after this many frames.
const _LAYOUT_FRAMES := 3
const _NOWHERE := Vector2(-10000.0, -10000.0)

const HOPS: Dictionary[int, Vector2] = {
	JOY_BUTTON_DPAD_LEFT: Vector2.LEFT,
	JOY_BUTTON_DPAD_RIGHT: Vector2.RIGHT,
	JOY_BUTTON_DPAD_UP: Vector2.UP,
	JOY_BUTTON_DPAD_DOWN: Vector2.DOWN,
}

@export var windows: DeckWindows
@export var cursor: TextureRect

## The tip, in screen pixels.
var at := Vector2.ZERO

## Takes the system's mouse along, for what asks where the mouse is instead of listening to it: tooltips and drag
## previews. Off for a test that shares the desktop with somebody.
var moves_system_mouse := true

## Jumps to anything on screen, though a window is open.
var roams := false

var _is_resting := true
var _is_holding := false
var _is_shift := false
## The stick is still held from walking, and moves nothing here until it was let go.
var _is_stick_carried_over := false
var _hop_direction := Vector2.ZERO
var _hop_again_in := 0.0
var _scroll_in := 0.0
var _jump_target: Node = null
var _jump_in_frames := 0
## A click may have taken away what it was on, such as a dialog's answer or an item carried across.
var _look_again_in_frames := 0


func _ready() -> void:
	cursor.texture = MouseCursor.resolve(DefaultAction.Kind.NONE, false)[&"texture"]
	hide()
	at = _screen().get_center()


## One frame with the pad in charge of the pointer. [param scroll] is up where negative.
func work(delta: float, stick: Vector2, scroll: float, is_shift: bool) -> void:
	_is_shift = is_shift
	if _is_resting:
		_is_resting = false
		_is_stick_carried_over = true
		show()
		_move_to(at)

	_jump_when_laid_out()
	_stay_on_something()

	if stick.is_zero_approx():
		_is_stick_carried_over = false
	elif not _is_stick_carried_over:
		var speed := _SPEED * (_SPEED_OVER_STOP if _is_over_stop() and not _is_holding else 1.0)
		_move_to(at + stick * stick.length() * speed * delta)

	if _hop_direction != Vector2.ZERO:
		_hop_again_in -= delta
		if _hop_again_in <= 0.0:
			_hop_again_in = _HOP_AGAIN_EVERY_SEC
			_hop(_hop_direction)

	_scroll(delta, scroll)


## The pad is wanted elsewhere: lets go of everything and leaves nothing hovered.
func rest() -> void:
	if _is_resting:
		return
	_hop_direction = Vector2.ZERO
	if _is_holding:
		_click(MOUSE_BUTTON_LEFT, false)
	_is_resting = true
	hide()
	_send(InputEventMouseMotion.new(), _NOWHERE)


func press(button: JoyButton) -> void:
	match button:
		JOY_BUTTON_A:
			_click(MOUSE_BUTTON_LEFT, true)
		JOY_BUTTON_X:
			_double_click()
		JOY_BUTTON_Y:
			_click(MOUSE_BUTTON_RIGHT, true)
			_click(MOUSE_BUTTON_RIGHT, false)
		_ when button in HOPS:
			_hop_direction = HOPS[button]
			_hop_again_in = _HOP_AGAIN_AFTER_SEC
			_hop(_hop_direction)


func _double_click() -> void:
	# What it means to a list entry, a button would take for being pressed twice.
	var is_button := get_viewport().gui_get_hovered_control() is BaseButton
	_click(MOUSE_BUTTON_LEFT, true)
	_click(MOUSE_BUTTON_LEFT, false)
	if not is_button:
		# The first click shows an item's details, which lays the window out anew.
		await get_tree().process_frame
		await get_tree().process_frame
		if _is_resting:
			return
		_click(MOUSE_BUTTON_LEFT, true, true)
		_click(MOUSE_BUTTON_LEFT, false)
	_look_again_in_frames = _LAYOUT_FRAMES


func release(button: JoyButton) -> void:
	if button == JOY_BUTTON_A and _is_holding:
		_click(MOUSE_BUTTON_LEFT, false)
		_look_again_in_frames = _LAYOUT_FRAMES
	elif button in HOPS and HOPS[button] == _hop_direction:
		_hop_direction = Vector2.ZERO


## Goes to the first entry in [param target] once it has been laid out, or to its first button where it has none. In a
## question that is the answer Enter gives, so A never picks the other one by accident.
func jump_into(target: Node) -> void:
	_jump_target = target
	_jump_in_frames = _LAYOUT_FRAMES


func _jump_when_laid_out() -> void:
	if _jump_in_frames <= 0:
		return
	_jump_in_frames -= 1
	if _jump_in_frames > 0 or not is_instance_valid(_jump_target):
		return

	# Not to the window's own close button, which stands above all it holds.
	var root: Node = _jump_target.get_content() if _jump_target is WidgetWindow else _jump_target
	var stops := DeckStops.in_reading_order(DeckStops.within(root))
	var is_question := _jump_target == windows.question()
	var first := stops.filter(func(stop: DeckStops.Stop) -> bool:
		return stop.control.has_focus() if is_question else stop.is_entry()
	)
	for stop: DeckStops.Stop in first + stops:
		if _screen().has_point(stop.point) and _reaches(stop):
			return
	if _jump_target is Control:
		_move_to(_jump_target.get_global_rect().get_center())


## Goes to what is nearest when a click left the pointer over nothing.
func _stay_on_something() -> void:
	if _look_again_in_frames <= 0:
		return
	_look_again_in_frames -= 1
	if _look_again_in_frames > 0 or _jump_in_frames > 0 or not windows.is_any_open():
		return
	# Hovering is only worked out anew when the mouse moves.
	_move_to(at)
	if _is_over_stop():
		return

	var came_from := at
	for stop in DeckStops.nearest_first(stops(), at):
		if _screen().has_point(stop.point) and _reaches(stop):
			return
	_move_to(came_from)


func _hop(direction: Vector2) -> void:
	var there := stops()
	var came_from := at
	for stop in DeckStops.ahead(there, standing_on(there), direction):
		var scroller := _scroller_hiding(stop)
		if scroller != null:
			scroller.ensure_control_visible(stop.control)
			await get_tree().process_frame
			if not is_instance_valid(stop.control):
				return
			stop = DeckStops.Stop.new(stop.control, Rect2(Vector2.ZERO, stop.control.size), stop.control.size / 2.0)
		if _screen().has_point(stop.point) and _reaches(stop):
			return
	_move_to(came_from)


## Points at [param stop] and says whether it is really there to be clicked, rather than behind something.
func _reaches(stop: DeckStops.Stop) -> bool:
	_move_to(stop.point)
	return _is_hovering(stop.control)


func _is_hovering(control: Control) -> bool:
	var hovered := get_viewport().gui_get_hovered_control()
	return hovered != null and (hovered == control or control.is_ancestor_of(hovered))


func _is_over_stop() -> bool:
	var hovered := get_viewport().gui_get_hovered_control()
	return hovered != null and DeckStops.is_clickable(hovered)


## The extent of the one of [param there] the pointer is on, or just its tip between them.
func standing_on(there: Array[DeckStops.Stop]) -> Rect2:
	for stop in there:
		if stop.rect.has_point(at) and _is_hovering(stop.control):
			return stop.rect
	return Rect2(at, Vector2.ZERO)


## What the D-pad jumps between: the open windows and the hint beside them, or without a window all there is.
func stops() -> Array[DeckStops.Stop]:
	if roams or not windows.is_any_open():
		return DeckStops.within(get_tree().root)

	var there: Array[DeckStops.Stop] = []
	for window in windows.all():
		there.append_array(DeckStops.within(window))
	var coach := TutorialCoach.get_instance()
	if coach != null:
		there.append_array(DeckStops.within(coach))
	return there


func _scroller_hiding(stop: DeckStops.Stop) -> ScrollContainer:
	var node := stop.control.get_parent()
	while node != null:
		var scroller := node as ScrollContainer
		if scroller != null:
			var shown := scroller.get_global_transform_with_canvas() * Rect2(Vector2.ZERO, scroller.size)
			if not shown.has_point(stop.rect.position + Vector2.ONE) or not shown.has_point(stop.rect.end - Vector2.ONE):
				return scroller
		node = node.get_parent()
	return null


func _scroll(delta: float, strength: float) -> void:
	_scroll_in -= delta
	if absf(strength) < _SCROLL_FROM or _scroll_in > 0.0:
		return
	_scroll_in = remap(absf(strength), _SCROLL_FROM, 1.0, _SCROLL_SLOWEST_SEC, _SCROLL_FASTEST_SEC)
	var wheel := MOUSE_BUTTON_WHEEL_DOWN if strength > 0.0 else MOUSE_BUTTON_WHEEL_UP
	_click(wheel, true)
	_click(wheel, false)


func _move_to(point: Vector2) -> void:
	var to := point.clamp(_screen().position, _screen().end - Vector2.ONE)
	var motion := InputEventMouseMotion.new()
	motion.relative = to - at
	at = to
	cursor.position = at - MouseCursor.resolve(DefaultAction.Kind.NONE, false)[&"hotspot"]
	_send(motion, at)
	if moves_system_mouse and get_window().has_focus():
		get_viewport().warp_mouse(at)


func _click(button: MouseButton, is_pressed: bool, is_double := false) -> void:
	if button == MOUSE_BUTTON_LEFT:
		_is_holding = is_pressed
	var click := InputEventMouseButton.new()
	click.button_index = button
	click.pressed = is_pressed
	click.double_click = is_double
	click.factor = 1.0
	_send(click, at)


func _send(event: InputEventMouse, where: Vector2) -> void:
	event.device = DEVICE_ID
	event.position = where
	event.global_position = where
	event.button_mask = MOUSE_BUTTON_MASK_LEFT if _is_holding else 0
	event.shift_pressed = _is_shift
	get_viewport().push_input(event, true)


func _screen() -> Rect2:
	return get_viewport().get_visible_rect()
