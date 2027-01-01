class_name MoveMarker
extends Node3D

## Shows where a click on the ground walks to: brackets around the tile under the mouse, a ring that closes on the
## tile a walk was ordered to, and a small ring that stays there until the walk is over.
##
## It only promises a walk: the brackets hide while the cursor is on something a click acts on - a chest, loot, a
## creature - and all three stay off ground the body we drive cannot walk to, such as a cliff.
##
## It raycasts after everything else has moved this frame - the entities, and the camera that follows one - so
## the ray leaves from where the camera is drawn, not from where it stood a frame ago.

## The widths are those of whole pictures, whose lines end a little inside. The brackets' lines frame one tile.
const _BRACKETS_METRES := 1.2
const _RING_FROM_METRES := 2.4
const _RING_TO_METRES := 0.6
const _GOAL_METRES := 0.72

## Seen from farther away than this the marks grow, or a zoomed-out camera would shrink their lines to nothing. The
## brackets grow the least, since they stand for one tile.
const _TRUE_SIZE_METRES := 18.0
const _BRACKETS_GROWTH := 0.5
const _RING_GROWTH := 0.85

const _GLIDE_PER_SECOND := 22.0
const _FADE_SECONDS := 0.08

const _CLOSE_SECONDS := 0.4
## How much smaller the brackets come back after a click.
const _SQUEEZE := 0.18
const _GRASS_PRESS_METRES := 0.8

const _GOAL_DELAY_SECONDS := 0.25
const _GOAL_FADE_SECONDS := 0.2
## How long a body that has not set off yet may still be waiting for the server to plan its way.
const _SET_OFF_SECONDS := 1.5
const _ARRIVED_TILES := 0.5

var _brackets_at := Vector3.ZERO
var _brackets_shown := 0.0

var _order: WalkOrder = null
var _order_age := INF
var _has_set_off := false
var _is_under_way := false
var _goal_shown := 0.0

@onready var _brackets: GroundMark = $Brackets
@onready var _closing_ring: GroundMark = $ClosingRing
@onready var _goal_ring: GroundMark = $GoalRing


## The colour the player chose in the settings.
static func color() -> Color:
	var palette := GamePalette.current()
	return palette.move_marker_colors.get(SettingsManager.get_instance().move_marker_color, palette.gold)


func _ready() -> void:
	process_priority = 1000


func _process(delta: float) -> void:
	_follow_orders(delta)

	var shade := color()
	_draw_brackets(shade, delta)
	_draw_closing_ring(shade)
	_draw_goal_ring(shade, delta)


func _draw_brackets(shade: Color, delta: float) -> void:
	var tile: Variant = _tile_under_mouse()
	if tile != null:
		var centre := _on_ground(TileSpace.tile_centre(tile))
		var is_hidden := _brackets_shown <= 0.0
		_brackets_at = centre if is_hidden else _brackets_at.lerp(centre, 1.0 - exp(-_GLIDE_PER_SECOND * delta))
		_brackets.lie_at(_brackets_at, _slope_at(centre), _cover_top(centre))

	_brackets_shown = move_toward(_brackets_shown, 0.0 if tile == null else 1.0, delta / _FADE_SECONDS)
	# Gone while the ring runs through them, or their corners would look like dents in it.
	var closed := _closed()
	var width := _BRACKETS_METRES * lerpf(1.0 - _SQUEEZE, 1.0, closed) * _growth(_brackets, _BRACKETS_GROWTH)
	_brackets.paint(width, shade, _brackets_shown * pow(closed, 3.0))


func _draw_closing_ring(shade: Color) -> void:
	var closed := _closed()
	var width := lerpf(_RING_FROM_METRES, _RING_TO_METRES, 1.0 - pow(1.0 - closed, 3.0))
	var opacity := minf(closed * 5.0, 1.0) * minf((1.0 - closed) * 2.0, 1.0)
	_closing_ring.paint(width * _growth(_closing_ring, _RING_GROWTH), shade, opacity)


## How far the ring has closed since the last click, from 0 to 1.
func _closed() -> float:
	return minf(_order_age / _CLOSE_SECONDS, 1.0)


func _draw_goal_ring(shade: Color, delta: float) -> void:
	var is_due := _is_under_way and _order_age > _GOAL_DELAY_SECONDS
	_goal_shown = move_toward(_goal_shown, 1.0 if is_due else 0.0, delta / _GOAL_FADE_SECONDS)
	_goal_ring.paint(_GOAL_METRES * _growth(_goal_ring, _RING_GROWTH), shade, _goal_shown)


## How many times its true size [param mark] is drawn. A [param share] of 1 keeps it the same size on screen.
func _growth(mark: GroundMark, share: float) -> float:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return 1.0
	return pow(maxf(1.0, camera.global_position.distance_to(mark.global_position) / _TRUE_SIZE_METRES), share)


func _follow_orders(delta: float) -> void:
	_order_age += delta

	var pilot := MovementPilot.get_instance()
	var order := pilot.walk_order if pilot != null else null
	if order != _order:
		_order = order
		_is_under_way = order != null and _can_walk_to(order.tile)
		if _is_under_way:
			_begin(order)

	_is_under_way = _is_under_way and not _is_walk_over()


func _begin(order: WalkOrder) -> void:
	_order_age = 0.0
	_has_set_off = false
	_goal_shown = 0.0

	var centre := _on_ground(TileSpace.tile_centre(order.tile))
	for ring: GroundMark in [_closing_ring, _goal_ring]:
		ring.lie_at(centre, _slope_at(centre), _cover_top(centre))

	if ConnectionManager.chunk_stream != null:
		ConnectionManager.chunk_stream.BrushGrass(centre, centre, _GRASS_PRESS_METRES)


func _is_walk_over() -> bool:
	var walker := _walker()
	if walker == null:
		return true

	if not walker.is_moving() and walker.is_server_walk_over():
		return _has_set_off or _order_age > _SET_OFF_SECONDS
	_has_set_off = true

	var gap := walker.get_logical_position() - _order.tile
	return Vector2(gap.x, gap.z).length() < _ARRIVED_TILES and not TileSpace.is_storey_apart(gap.y, 0.0)


## The tile a click would walk to, at the height of the ground under the mouse, or null.
func _tile_under_mouse() -> Variant:
	# Hidden, the mouse points at nothing: a stick is playing.
	if Input.mouse_mode == Input.MOUSE_MODE_HIDDEN:
		return null

	var mouse := MouseManager.get_instance()
	if mouse == null or not (mouse.current_state is MouseStateDefault) or is_instance_valid(mouse.hovered_object):
		return null

	var hit: Variant = mouse.get_walk_target_at_mouse()
	if hit == null:
		return null

	var tile := TileSpace.world_to_tile(hit)
	return tile if _can_walk_to(tile) else null


func _can_walk_to(tile: Vector3) -> bool:
	var stream: Node = ConnectionManager.chunk_stream
	var walker := _walker()
	if stream == null or walker == null:
		return true

	return stream.CanReach(walker.get_logical_position(), tile)


## [param at] moved up or down onto the ground there. A click's height is that of the spot hit, not of its tile's middle.
func _on_ground(at: Vector3) -> Vector3:
	return Vector3(at.x, _ground_y(at), at.z)


## How far the ground around [param at] rises per metre along x and z.
func _slope_at(at: Vector3) -> Vector2:
	return Vector2(
		_ground_y(at + Vector3(0.5, 0, 0)) - _ground_y(at - Vector3(0.5, 0, 0)),
		_ground_y(at + Vector3(0, 0, 0.5)) - _ground_y(at - Vector3(0, 0, 0.5))
	)


func _ground_y(at: Vector3) -> float:
	var stream: Node = ConnectionManager.chunk_stream
	var height: float = stream.GroundYAt(at.x, at.z, at.y) if stream != null else NAN
	return at.y if is_nan(height) else height


## The height of the built floor or the water over [param ground], or NAN where it is bare.
func _cover_top(ground: Vector3) -> float:
	var stream: Node = ConnectionManager.chunk_stream
	if stream == null:
		return NAN

	var floor_top: float = stream.BuiltFloorYAt(ground)
	return stream.WaterTopYAt(ground.x, ground.z, ground.y) if is_nan(floor_top) else floor_top


func _walker() -> Entity:
	var entity_manager := EntityManager.get_instance()
	return entity_manager.get_controlled_entity() if entity_manager != null else null
