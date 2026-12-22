class_name DeckStops

## Everything on screen a click does something to, for [DeckPointer] to jump between. Found by looking rather than by
## being told, so a window needs no work to be played with the pad.


class Stop:
	var control: Control
	## In screen pixels, as is [member point].
	var rect: Rect2
	## Where to click it.
	var point: Vector2

	func _init(at_control: Control, local_rect: Rect2, local_point: Vector2) -> void:
		var to_screen := at_control.get_global_transform_with_canvas()
		control = at_control
		rect = to_screen * local_rect
		point = to_screen * local_point

	## One of a window's own things, such as an item, rather than what works on them: a search field, a tab, a button.
	func is_entry() -> bool:
		return not (control is BaseButton or control is LineEdit or control is TextEdit or control is TabBar \
				or control is Slider)


## A pixel beside the way counts as this many ahead, and one between two centres that do face each other.
const _ASIDE_COST := 2.5
const _OFF_CENTRE_COST := 0.3
## Neighbours may share an edge, or a little more, in pixels.
const _OVERLAP := 8.0


## [param root] and all below it, but not what other windows and viewports hold.
static func within(root: Node) -> Array[Stop]:
	var stops: Array[Stop] = []
	_collect(root, stops)
	return stops


static func _collect(node: Node, stops: Array[Stop]) -> void:
	var item := node as CanvasItem
	if item != null and not item.visible:
		return

	var control := node as Control
	if control != null and is_clickable(control):
		# A picture of things to click, such as the card board, names them itself.
		if control.has_method("clickable_rects"):
			for rect: Rect2 in control.clickable_rects():
				stops.append(Stop.new(control, rect, rect.get_center()))
		elif control is TabBar:
			for tab: int in control.tab_count:
				var tab_rect: Rect2 = control.get_tab_rect(tab)
				if not control.is_tab_disabled(tab) and not control.is_tab_hidden(tab):
					stops.append(Stop.new(control, tab_rect, tab_rect.get_center()))
		else:
			stops.append(Stop.new(control, Rect2(Vector2.ZERO, control.size), _point_on(control)))

	# With the internal ones: a TabContainer keeps its tab bar there.
	for child in node.get_children(true):
		if not child is Viewport:
			_collect(child, stops)


static func is_clickable(control: Control) -> bool:
	if control.mouse_filter == Control.MOUSE_FILTER_IGNORE or not control.is_visible_in_tree():
		return false
	if control is BaseButton:
		return not control.disabled
	if control is LineEdit or control is TextEdit or control is Slider:
		return control.editable
	if control is TabBar or control.has_method("_gui_input"):
		return true
	# Text to read, with a finger's scrolling of its own built in.
	if control is RichTextLabel:
		return false
	# A title bar listens too, but only to be dragged.
	return control.gui_input.has_connections() and control.mouse_default_cursor_shape != Control.CURSOR_MOVE


## A slider takes the value it is clicked at, so it is held by its grabber.
static func _point_on(control: Control) -> Vector2:
	if control is HSlider:
		return Vector2(control.size.x * control.ratio, control.size.y / 2.0)
	if control is VSlider:
		return Vector2(control.size.x / 2.0, control.size.y * (1.0 - control.ratio))
	return control.size / 2.0


## The stops that lie wholly on the [param direction] side of [param from], the best one first.
static func ahead(stops: Array[Stop], from: Rect2, direction: Vector2) -> Array[Stop]:
	var costs: Dictionary[Stop, float] = {}
	for stop in stops:
		var gap := _gap(from, stop.rect, direction)
		if gap < -_OVERLAP:
			continue
		var aside := direction.orthogonal().abs()
		var beside := maxf(maxf(_gap(from, stop.rect, aside), _gap(from, stop.rect, -aside)), 0.0)
		var off_centre := absf((stop.point - from.get_center()).dot(aside))
		costs[stop] = maxf(gap, 0.0) + beside * _ASIDE_COST + off_centre * _OFF_CENTRE_COST

	var sorted: Array[Stop] = costs.keys()
	sorted.sort_custom(func(a: Stop, b: Stop) -> bool: return costs[a] < costs[b])
	return sorted


## From the edge of [param a] that looks in [param direction] to the edge of [param b] that looks back.
static func _gap(a: Rect2, b: Rect2, direction: Vector2) -> float:
	var towards := direction.max(Vector2.ZERO)
	var back := (-direction).max(Vector2.ZERO)
	return (b.position - a.end).dot(towards) + (a.position - b.end).dot(back)


static func nearest_first(stops: Array[Stop], to: Vector2) -> Array[Stop]:
	var sorted := stops.duplicate()
	sorted.sort_custom(func(a: Stop, b: Stop) -> bool:
		return a.point.distance_squared_to(to) < b.point.distance_squared_to(to)
	)
	return sorted


## In the order one reads: by rows from the top, each from the left.
static func in_reading_order(stops: Array[Stop]) -> Array[Stop]:
	var sorted := stops.duplicate()
	sorted.sort_custom(func(a: Stop, b: Stop) -> bool:
		if absf(a.point.y - b.point.y) > minf(a.rect.size.y, b.rect.size.y) / 2.0:
			return a.point.y < b.point.y
		return a.point.x < b.point.x
	)
	return sorted
