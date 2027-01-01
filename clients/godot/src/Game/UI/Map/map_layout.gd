class_name MapLayout
extends RefCounted

## Which symbols and names one zoom level of the map shows, and where: whoever comes first gets the room, and what
## finds none is left out.
##
## Everything known at the level is laid out at once, in that level's pixels from the corner of the world ("the
## sheet"), so moving the map never changes what is shown or where.

## Services of one kind closer than this many pixels share one icon.
const GROUP_REACH := 34.0

## What a spot stands for, which says how it is drawn.
enum Role { TOWN, SITE, SERVICE, AREA, REGION }

## A symbol on the map, a name, or both.
class Spot:
	var role: Role
	var entry := {}
	## The services behind one icon, when it stands for several.
	var members: Array[Dictionary] = []
	## Where it is on the sheet.
	var at := Vector2.ZERO
	## The lines of its name; empty when it shows none.
	var lines: Array[String] = []
	var font: Font
	var points := 0
	var line_height := 0.0
	## The room the name takes, from [member at].
	var name_box := Rect2()

	func has_name() -> bool:
		return not lines.is_empty()

## Rectangles on the sheet that are taken, by the squares they touch.
class Taken:
	const _SQUARE := 128.0

	var _by_square: Dictionary[Vector2i, Array] = {}

	func is_free(box: Rect2) -> bool:
		for square in _squares_of(box):
			for other: Rect2 in _by_square.get(square, []):
				if other.intersects(box):
					return false
		return true

	func take(box: Rect2) -> void:
		for square in _squares_of(box):
			_by_square.get_or_add(square, []).append(box)

	func _squares_of(box: Rect2) -> Array[Vector2i]:
		var squares: Array[Vector2i] = []
		var last := Vector2i((box.end / _SQUARE).floor())
		var first := Vector2i((box.position / _SQUARE).floor())
		for y in range(first.y, last.y + 1):
			for x in range(first.x, last.x + 1):
				squares.append(Vector2i(x, y))
		return squares

## Free pixels kept round every name, and round the lettering of an area: soft letters close together read as one name.
const _NAME_MARGIN := 2.0
const _LETTERING_MARGIN := 8.0

## How far a group's icon may be moved off its middle to stand clear, and in how many directions it is tried.
const _NUDGE_STEP := 5.0
const _NUDGE_STEPS := 10
const _NUDGE_DIRECTIONS := 12

## Where in its country a region's name is tried, as fractions of the country's width, best first.
const _REGION_SHIFTS: Array[Vector2] = [
	Vector2(0, 0), Vector2(0, -0.09), Vector2(0, 0.09), Vector2(0, -0.18), Vector2(0, 0.18), Vector2(-0.12, 0),
	Vector2(0.12, 0), Vector2(-0.12, -0.12), Vector2(0.12, 0.12), Vector2(0.12, -0.12), Vector2(-0.12, 0.12),
	Vector2(-0.2, -0.2), Vector2(0.2, 0.2), Vector2(0.2, -0.2), Vector2(-0.2, 0.2), Vector2(0, -0.27), Vector2(0, 0.27),
]

## How often the search for the roomiest part of an outline is halved: to a 64th of its width.
const _HEART_STEPS := 6

var metres_per_pixel: float
var spots: Array[Spot] = []

var _taken := Taken.new()


func _init(of_metres_per_pixel: float) -> void:
	metres_per_pixel = of_metres_per_pixel


## [param world] metres on the sheet. Its y grows down, as the screen's does.
func on_sheet(world: Vector2) -> Vector2:
	return Vector2(world.x, -world.y) / metres_per_pixel


## Keeps [param box], in pixels from [param world], clear of everything added later.
func keep_clear(world: Vector2, box: Rect2) -> void:
	_taken.take(Rect2(on_sheet(world) + box.position, box.size))


## Adds a symbol that is shown whatever it covers.
func add_icon(role: Role, entry: Dictionary, world: Vector2, edge: float) -> Spot:
	var spot := _spot_at(role, entry, on_sheet(world))
	_taken.take(_square_round(spot.at, edge))
	return spot


## Adds a symbol where there is room for it, else returns null: one that was moved would lie about where it is.
func try_icon(role: Role, entry: Dictionary, world: Vector2, edge: float) -> Spot:
	if not _taken.is_free(_square_round(on_sheet(world), edge)):
		return null
	return add_icon(role, entry, world, edge)


## Adds one icon for [param members], which covers [param box] round its point: in their middle, or as near to it as it
## stands clear.
func add_group(role: Role, members: Array[Dictionary], box: Rect2) -> Spot:
	var middle := on_sheet(middle_of(members))
	var spot := _spot_at(role, members[0], _clear_point_near(middle, box))
	spot.members = members
	_taken.take(Rect2(spot.at + box.position, box.size))
	return spot


## A thing drawn elsewhere, such as a town in the tile itself, to give a name to.
func add_nameless(role: Role, entry: Dictionary, world: Vector2) -> Spot:
	return _spot_at(role, entry, on_sheet(world))


## Names [param spot] in the first of the places round a symbol of [param radius] pixels that is free: above, below,
## right, left. With [param always] it is named above when none is. Returns whether it has its name.
func try_name(spot: Spot, lines: Array[String], font: Font, points: int, radius: float, always := false) -> bool:
	var extent := _extent_of(lines, font, points)
	var beside := radius + 3.0
	var boxes: Array[Rect2] = [
		Rect2(Vector2(-extent.x * 0.5, -beside - extent.y), extent),
		Rect2(Vector2(-extent.x * 0.5, beside), extent),
		Rect2(Vector2(beside + 1.0, -extent.y * 0.5), extent),
		Rect2(Vector2(-beside - 1.0 - extent.x, -extent.y * 0.5), extent),
	]
	for box in boxes:
		if _taken.is_free(Rect2(spot.at + box.position, box.size).grow(_NAME_MARGIN)):
			return _give_name(spot, lines, font, points, box)
	return _give_name(spot, lines, font, points, boxes[0]) if always else false


## Letters [param text] across the middle of an area [param across] pixels wide if it fits there, in two lines when it
## is too long for one, or a little beside the middle when something else stands there.
func try_lettering(
	role: Role, entry: Dictionary, world: Vector2, text: String, font: Font, points: int, across: float
) -> Spot:
	for lines: Array[String] in [[text] as Array[String], _in_two_lines(text)]:
		var extent := _extent_of(lines, font, points)
		if lines.is_empty() or extent.x > across or extent.y > across * 0.6:
			continue
		for shift in _REGION_SHIFTS:
			var at := on_sheet(world) + shift * across
			if _taken.is_free(Rect2(at - extent * 0.5, extent).grow(_LETTERING_MARGIN)):
				var spot := _spot_at(role, entry, at)
				_give_name(spot, lines, font, points, Rect2(-extent * 0.5, extent))
				return spot
	return null


## Letters [param text] in the roomiest part of [param outline], all of it inside and clear of [param holes], all of
## them in world metres. Like [method try_lettering] in two lines if need be, or a little to the side.
func try_lettering_inside(
	role: Role, entry: Dictionary, outline: PackedVector2Array, holes: Array[PackedVector2Array], text: String,
	font: Font, points: int
) -> Spot:
	var border := _outline_on_sheet(outline)
	var holes_on_sheet := holes.map(_outline_on_sheet)
	var bounds := _bounds_of(border)
	var heart := Vector2.INF
	for lines: Array[String] in [[text] as Array[String], _in_two_lines(text)]:
		var extent := _extent_of(lines, font, points)
		if lines.is_empty() or extent.x > bounds.size.x or extent.y > bounds.size.y:
			continue
		if heart == Vector2.INF:
			heart = _heart_of(border, bounds)
		for shift in _REGION_SHIFTS:
			var at := heart + shift * bounds.size.x
			var room := Rect2(at - extent * 0.5, extent).grow(_LETTERING_MARGIN)
			if _taken.is_free(room) and _is_inside(room, border, holes_on_sheet):
				var spot := _spot_at(role, entry, at)
				_give_name(spot, lines, font, points, Rect2(-extent * 0.5, extent))
				return spot
	return null


## Sorts [param services] into groups of one kind in one settlement that would cover each other at
## [param of_metres_per_pixel]. The same services make the same groups in whatever order they come.
static func grouped(services: Array, of_metres_per_pixel: float) -> Array[Array]:
	var by_kind := {}
	for service: Dictionary in services:
		by_kind.get_or_add("%s in %s" % [service.get("kind"), service.get("settlement")], []).append(service)

	var reach := GROUP_REACH * of_metres_per_pixel
	var groups: Array[Array] = []
	for alike: Array in by_kind.values():
		alike.sort_custom(func(a: Dictionary, b: Dictionary) -> bool: return str(a.get("id")) < str(b.get("id")))
		var clusters: Array[Array] = []
		for service: Dictionary in alike:
			clusters.append([service] as Array[Dictionary])
		while _merge_nearest(clusters, reach):
			pass
		groups.append_array(clusters)

	# A single one keeps its spot before a group does, which stands in the middle of several anyway.
	groups.sort_custom(func(a: Array, b: Array) -> bool:
		return a.size() < b.size() if a.size() != b.size() else _name_of_group(a) < _name_of_group(b)
	)
	return groups


## The middle of [param members] in world metres.
static func middle_of(members: Array) -> Vector2:
	var sum := Vector2.ZERO
	for member: Dictionary in members:
		sum += Vector2(float(member.get("x", 0.0)), float(member.get("y", 0.0)))
	return sum / members.size()


## Joins the two clusters nearest each other if they are within [param reach] metres; false when none are.
static func _merge_nearest(clusters: Array[Array], reach: float) -> bool:
	var nearest := reach
	var pair := Vector2i(-1, -1)
	for a in clusters.size():
		var middle := middle_of(clusters[a])
		for b in range(a + 1, clusters.size()):
			var distance := middle.distance_to(middle_of(clusters[b]))
			if distance < nearest:
				nearest = distance
				pair = Vector2i(a, b)
	if pair.x < 0:
		return false

	clusters[pair.x].append_array(clusters[pair.y])
	clusters.remove_at(pair.y)
	return true


static func _name_of_group(members: Array) -> String:
	return "%s:%s" % [members[0].get("kind"), members[0].get("id")]


func _outline_on_sheet(outline: PackedVector2Array) -> PackedVector2Array:
	var points := PackedVector2Array()
	for point in outline:
		points.append(on_sheet(point))
	return points


static func _bounds_of(outline: PackedVector2Array) -> Rect2:
	var bounds := Rect2(outline[0], Vector2.ZERO)
	for point in outline:
		bounds = bounds.expand(point)
	return bounds


## The point of [param outline] furthest from its border: what is left of it after shrinking it as far as it goes.
static func _heart_of(outline: PackedVector2Array, bounds: Rect2) -> Vector2:
	var heart := bounds.get_center()
	var shrunk_by := 0.0
	var step := minf(bounds.size.x, bounds.size.y) * 0.5
	for _i in _HEART_STEPS:
		step *= 0.5
		var left := Geometry2D.offset_polygon(outline, -(shrunk_by + step))
		if not left.is_empty():
			shrunk_by += step
			heart = _bounds_of(left[0]).get_center()
	return heart


static func _is_inside(box: Rect2, outline: PackedVector2Array, holes: Array) -> bool:
	var corners := PackedVector2Array([
		box.position, Vector2(box.end.x, box.position.y), box.end, Vector2(box.position.x, box.end.y),
	])
	return Geometry2D.clip_polygons(corners, outline).is_empty() \
			and holes.all(func(hole: PackedVector2Array) -> bool: return Geometry2D.intersect_polygons(corners, hole).is_empty())


func _spot_at(role: Role, entry: Dictionary, at: Vector2) -> Spot:
	var spot := Spot.new()
	spot.role = role
	spot.entry = entry
	spot.at = at
	spots.append(spot)
	return spot


static func _square_round(at: Vector2, edge: float) -> Rect2:
	return Rect2(at - Vector2.ONE * edge * 0.5, Vector2.ONE * edge)


func _clear_point_near(middle: Vector2, box: Rect2) -> Vector2:
	if _taken.is_free(Rect2(middle + box.position, box.size)):
		return middle
	for step in range(1, _NUDGE_STEPS + 1):
		for direction in _NUDGE_DIRECTIONS:
			var at := middle + Vector2.from_angle(TAU * direction / _NUDGE_DIRECTIONS) * step * _NUDGE_STEP
			if _taken.is_free(Rect2(at + box.position, box.size)):
				return at
	return middle


func _give_name(spot: Spot, lines: Array[String], font: Font, points: int, box: Rect2) -> bool:
	spot.lines = lines
	spot.font = font
	spot.points = points
	spot.line_height = box.size.y / lines.size()
	spot.name_box = box
	_taken.take(Rect2(spot.at + box.position, box.size).grow(_NAME_MARGIN))
	return true


static func _extent_of(lines: Array[String], font: Font, points: int) -> Vector2:
	var width := 0.0
	for line in lines:
		width = maxf(width, font.get_string_size(line, HORIZONTAL_ALIGNMENT_LEFT, -1, points).x)
	return Vector2(width, line_height_of(points) * lines.size())


## Room for the letters themselves. A font's own height has a third of air in it.
static func line_height_of(points: int) -> float:
	return points * 1.15


## [param text] broken at the space nearest its middle, or nothing when it has none.
static func _in_two_lines(text: String) -> Array[String]:
	var middle := text.length() / 2.0
	var at := -1
	for i in text.length():
		if text[i] == " " and (at < 0 or absf(i - middle) < absf(at - middle)):
			at = i
	var lines: Array[String] = []
	if at > 0:
		lines.assign([text.left(at), text.substr(at + 1)])
	return lines
