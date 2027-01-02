class_name GroundMarker
extends Node3D

## Lays [GroundMark]s on the world's ground.

## Seen from farther away than this a mark grows, or a zoomed-out camera would shrink its lines to nothing.
const _TRUE_SIZE_METRES := 18.0


## How many times its true size [param mark] is drawn. A [param share] of 1 keeps it the same size on screen.
func _growth(mark: GroundMark, share: float) -> float:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return 1.0
	return pow(maxf(1.0, camera.global_position.distance_to(mark.global_position) / _TRUE_SIZE_METRES), share)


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
