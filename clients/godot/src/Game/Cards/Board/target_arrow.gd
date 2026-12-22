class_name TargetArrow
extends Control

## The beam from a card to what it aims at, while the player picks a target: a high arc of light with a white core
## and a soft halo, pulses running toward the target, and a ring that flares once it rests on a valid target.
##
## Drawn additively, so the layers brighten where they overlap and the cards underneath stay visible.

const _SEGMENTS := 48
const _ARC := 0.38
const _PULSES := 3
const _PULSE_SPEED := 0.9

## Half widths and strength of the layers, outermost first: halo, glow, core.
const _LAYERS := [
	{"width": 32.0, "alpha": 0.3, "white": 0.0},
	{"width": 11.0, "alpha": 0.55, "white": 0.25},
	{"width": 3.5, "alpha": 0.95, "white": 0.85},
]

## A beam for spells and abilities; the board picks other colours for other uses.
const SPELL := Color(0.35, 0.85, 1.0)

var _from := Vector2.ZERO
var _to := Vector2.ZERO
var _color := SPELL
var _on_target := false
var _time := 0.0


func _init() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	visible = false
	var glow := CanvasItemMaterial.new()
	glow.blend_mode = CanvasItemMaterial.BLEND_MODE_ADD
	material = glow
	set_process(false)


func _ready() -> void:
	set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)


func _process(delta: float) -> void:
	_time += delta
	queue_redraw()


## [param from] and [param to] in global coordinates. A beam on a valid target burns brighter; one that points at
## nothing fades toward grey.
func aim(from: Vector2, to: Vector2, on_target: bool, color: Color = SPELL) -> void:
	var to_local := get_global_transform().affine_inverse()
	_from = to_local * from
	_to = to_local * to
	_on_target = on_target
	_color = color
	visible = true
	set_process(true)
	queue_redraw()


func hide_arrow() -> void:
	visible = false
	set_process(false)


func _draw() -> void:
	if _from.distance_to(_to) < 20.0:
		return
	var color := _color if _on_target else _color.lerp(Color(0.5, 0.55, 0.65), 0.6)
	var strength := 1.0 if _on_target else 0.6
	var points := _curve()
	var normals := _normals(points)
	for layer in _LAYERS:
		var tint := color.lerp(Color.WHITE, layer["white"])
		tint.a = layer["alpha"] * strength
		_draw_band(points, normals, layer["width"], tint)
	_draw_pulses(points, color, strength)
	_draw_head(points, color, strength)
	if _on_target:
		_draw_ring(color)


## A quadratic curve from the card to the target, bent upward by a share of its length.
func _curve() -> PackedVector2Array:
	var direction := (_to - _from).normalized()
	var bend := Vector2(-direction.y, direction.x)
	if bend.y > 0:
		bend = -bend
	var control := (_from + _to) * 0.5 + bend * _from.distance_to(_to) * _ARC
	var points := PackedVector2Array()
	for i in _SEGMENTS + 1:
		var t := float(i) / _SEGMENTS
		points.append(_from.lerp(control, t).lerp(control.lerp(_to, t), t))
	return points


func _normals(points: PackedVector2Array) -> PackedVector2Array:
	var normals := PackedVector2Array()
	for i in points.size():
		var along := (points[mini(i + 1, points.size() - 1)] - points[maxi(i - 1, 0)]).normalized()
		normals.append(Vector2(-along.y, along.x))
	return normals


## A band that fades from its centre line to nothing at both edges. It grows from a thin tail at the card to its full
## width near the target, which is what makes it read as thrown at the target.
func _draw_band(points: PackedVector2Array, normals: PackedVector2Array, half_width: float, tint: Color) -> void:
	var edge := Color(tint, 0.0)
	var corners := PackedVector2Array()
	var colors := PackedColorArray()
	var indices := PackedInt32Array()
	for i in points.size():
		var t := float(i) / (points.size() - 1)
		var width := half_width * _taper(t)
		corners.append_array([points[i] + normals[i] * width, points[i], points[i] - normals[i] * width])
		colors.append_array([edge, tint * Color(1, 1, 1, _fade_in(t)), edge])
		if i == 0:
			continue
		var at := i * 3
		for side: int in [0, 1]:
			indices.append_array([at - 3 + side, at - 2 + side, at + 1 + side, at - 3 + side, at + 1 + side, at + side])
	# As one shape: a polygon per segment costs more than the whole board.
	RenderingServer.canvas_item_add_triangle_array(get_canvas_item(), indices, corners, colors)


func _taper(t: float) -> float:
	return lerpf(0.35, 1.0, smoothstep(0.0, 0.7, t))


func _fade_in(t: float) -> float:
	return smoothstep(0.0, 0.12, t)


## Bright spots that run along the beam toward the target.
func _draw_pulses(points: PackedVector2Array, color: Color, strength: float) -> void:
	for k in _PULSES:
		var t := fposmod(_time * _PULSE_SPEED + float(k) / _PULSES, 1.0)
		var at := _point_at(points, t)
		var dot_size := lerpf(4.0, 9.0, t)
		# Faded out before the end, so they do not pile up on the target.
		var fade := _fade_in(t) * (1.0 - smoothstep(0.8, 0.97, t))
		_draw_glow_dot(at, dot_size, color.lerp(Color.WHITE, 0.6), 0.9 * strength * fade)


func _draw_head(points: PackedVector2Array, color: Color, strength: float) -> void:
	var tip := points[-1]
	var direction := (points[-1] - points[-4]).normalized()
	var side := Vector2(-direction.y, direction.x)
	var back := tip - direction * 22.0
	var chevron := PackedVector2Array([back + side * 14.0, tip, back - side * 14.0])
	var glow := color
	glow.a = 0.35 * strength
	draw_polyline(chevron, glow, 9.0, true)
	var core := color.lerp(Color.WHITE, 0.8)
	core.a = 0.95 * strength
	draw_polyline(chevron, core, 2.5, true)


## A ring at the target that breathes while the beam rests on it.
func _draw_ring(color: Color) -> void:
	var breath := 0.5 + 0.5 * sin(_time * 6.0)
	var radius := 22.0 + 5.0 * breath
	for i in 3:
		var tint := color.lerp(Color.WHITE, 0.3 * i)
		tint.a = [0.18, 0.35, 0.8][i] * (0.7 + 0.3 * breath)
		draw_arc(_to, radius, 0.0, TAU, 48, tint, [12.0, 6.0, 2.0][i], true)


func _draw_glow_dot(at: Vector2, radius: float, color: Color, alpha: float) -> void:
	for i in 4:
		var tint := color
		tint.a = alpha * [0.12, 0.2, 0.35, 0.9][i]
		draw_circle(at, radius * [2.6, 1.8, 1.2, 0.5][i], tint)


func _point_at(points: PackedVector2Array, t: float) -> Vector2:
	var at := t * (points.size() - 1)
	var i := mini(int(at), points.size() - 2)
	return points[i].lerp(points[i + 1], at - i)
