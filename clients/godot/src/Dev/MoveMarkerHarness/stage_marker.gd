extends MoveMarker

## [MoveMarker] without a game around it: it follows the mouse over the stage or [member pointed_at], and every walk
## takes [constant _WALK_SECONDS].

signal ordered(at: Vector3)

const _WALK_SECONDS := 2.0
const _RAY_METRES := 200.0

## The tile the brackets lie on instead of the one under the mouse, or null.
var pointed_at: Variant = null

## The height of the stage's pond. Ground below it is under water.
var water_level := -INF


func order(tile: Vector3) -> void:
	_order = WalkOrder.new(tile)
	_begin(_order)
	ordered.emit(TileSpace.tile_centre(tile))


func _unhandled_input(event: InputEvent) -> void:
	if event is InputEventMouseButton and event.pressed and event.button_index == MOUSE_BUTTON_LEFT:
		var tile: Variant = _tile_under_mouse()
		if tile != null:
			order(tile)


func _follow_orders(delta: float) -> void:
	_order_age += delta
	_is_under_way = _order_age < _WALK_SECONDS


func _tile_under_mouse() -> Variant:
	if pointed_at != null:
		return pointed_at

	var camera := get_viewport().get_camera_3d()
	var mouse := get_viewport().get_mouse_position()
	var hit := _ground_hit(camera.project_ray_origin(mouse), camera.project_ray_normal(mouse))
	return TileSpace.world_to_tile(hit["position"]) if not hit.is_empty() else null


func _ground_y(at: Vector3) -> float:
	var hit := _ground_hit(at + Vector3.UP * _RAY_METRES / 2.0, Vector3.DOWN)
	return hit["position"].y if not hit.is_empty() else at.y


func _ground_hit(from: Vector3, direction: Vector3) -> Dictionary:
	var query := PhysicsRayQueryParameters3D.create(from, from + direction * _RAY_METRES)
	return get_world_3d().direct_space_state.intersect_ray(query)


func _cover_top(ground: Vector3) -> float:
	return water_level if ground.y < water_level else NAN
