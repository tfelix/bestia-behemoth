class_name MapContextCard
extends PanelContainer

## What a click on the map opens: what is there, where it is, and what can be done about it - go, add it to a
## route, mark it. The overlay decides the content; this only lays it out beside the click and keeps it on screen.

const _TITLE_SIZE := 15
const _LINE_SIZE := 12
const _GAP := 22.0
## Half the width of the pointer where it leaves the card, and how far from a corner it may leave.
const _POINTER_HALF_WIDTH := 7.0
const _POINTER_CORNER := 8.0
## How long a copied line says so before it shows its text again.
const _COPIED_SECONDS := 1.2

var _rows: VBoxContainer
## The point the card is about, in the parent's coordinates: the pointer's tip.
var _target := Vector2.ZERO


func _ready() -> void:
	visible = false
	mouse_filter = Control.MOUSE_FILTER_STOP
	theme_type_variation = &"Card"

	_rows = VBoxContainer.new()
	_rows.add_theme_constant_override("separation", 4)
	add_child(_rows)


## Shows [param title] and [param lines] beside [param at], in the parent's coordinates, with one button per
## [code]{label, run}[/code] in [param actions] - each closes the card and then runs. The line equal to
## [param copyable] copies itself to the clipboard on a left click.
func present(at: Vector2, title: String, lines: Array[String], actions: Array[Dictionary], copyable := "") -> void:
	# Taken out at once rather than only freed: a row freed at the end of the frame would still be measured below.
	for child in _rows.get_children():
		_rows.remove_child(child)
		child.queue_free()

	_rows.add_child(_label(title, _TITLE_SIZE, UiStyle.TEXT))
	for line in lines:
		if line.is_empty():
			continue
		var label := _label(line, _LINE_SIZE, UiStyle.MUTED)
		if line == copyable:
			_make_copyable(label)
		_rows.add_child(label)

	for action in actions:
		var button := Button.new()
		button.text = action["label"]
		button.focus_mode = Control.FOCUS_NONE
		button.alignment = HORIZONTAL_ALIGNMENT_LEFT
		button.add_theme_font_size_override("font_size", _LINE_SIZE + 1)
		var run: Callable = action["run"]
		button.pressed.connect(func() -> void:
			close()
			run.call()
		)
		_rows.add_child(button)

	visible = true
	reset_size()
	await get_tree().process_frame
	reset_size()
	_place(at)


func close() -> void:
	visible = false


func _place(at: Vector2) -> void:
	var bounds := get_parent_area_size()
	var spot := at + Vector2(_GAP, _GAP)
	spot.x = minf(spot.x, bounds.x - size.x)
	spot.y = minf(spot.y, bounds.y - size.y)
	position = spot.max(Vector2.ZERO)
	_target = at
	queue_redraw()


## A pointer from the card's nearest edge to the point it is about, in the card's own colours.
func _draw() -> void:
	var tip := _target - position
	var inner := Rect2(Vector2.ONE * _POINTER_CORNER, size - Vector2.ONE * _POINTER_CORNER * 2.0)
	var from := tip.clamp(inner.position, inner.end)
	# Where the pointer leaves the card: the edge nearest the tip, on the same line through the card.
	var base := from
	if tip.x < 0.0 or tip.x > size.x:
		base.x = 0.0 if tip.x < 0.0 else size.x
	elif tip.y < 0.0 or tip.y > size.y:
		base.y = 0.0 if tip.y < 0.0 else size.y
	else:
		return
	if base.distance_to(tip) < 2.0:
		return

	var across := (tip - base).normalized().orthogonal() * _POINTER_HALF_WIDTH
	var style := get_theme_stylebox("panel") as StyleBoxFlat
	var fill := style.bg_color if style else UiStyle.TEXT
	var edge := style.border_color if style else UiStyle.MUTED
	# Edges parallel to the card's own, so the pointer leaves it as a notch rather than a crossing.
	var flat := Vector2(across.length(), 0.0) if base.y == 0.0 or base.y == size.y else Vector2(0.0, across.length())
	var left := base - flat
	var right := base + flat
	draw_colored_polygon(PackedVector2Array([left, tip, right]), fill)
	draw_polyline(PackedVector2Array([left, tip, right]), edge, 1.0, true)


func _make_copyable(label: Label) -> void:
	var text := label.text
	label.mouse_filter = Control.MOUSE_FILTER_STOP
	label.mouse_default_cursor_shape = Control.CURSOR_POINTING_HAND
	label.tooltip_text = tr("MAP_COPY_HINT")
	label.gui_input.connect(func(event: InputEvent) -> void:
		var click := event as InputEventMouseButton
		if click == null or not click.pressed or click.button_index != MOUSE_BUTTON_LEFT:
			return
		label.accept_event()
		DisplayServer.clipboard_set(text)
		label.text = tr("MAP_COPIED")
		await get_tree().create_timer(_COPIED_SECONDS).timeout
		if is_instance_valid(label):
			label.text = text
	)


func _label(text: String, points: int, ink: Color) -> Label:
	var label := Label.new()
	label.text = text
	label.add_theme_font_size_override("font_size", points)
	label.add_theme_color_override("font_color", ink)
	return label
