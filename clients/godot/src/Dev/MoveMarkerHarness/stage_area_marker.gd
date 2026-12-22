extends AreaMarker

## [AreaMarker] on a stage with no chunk stream to ask for heights: it feels for the ground with rays.

const _RAY_METRES := 100.0

## The height of the stage's pond. Ground below it is under water.
var water_level := -INF


## [param reach] is the tiles aimed at, with [code]+[/code] and the tiles strikes stray beyond them.
func show_area(reach: String, is_harmful: bool) -> void:
	var tiles := reach.split("+")
	var area := SkillArea.new()
	area.Tiles = tiles[0].to_int()
	area.StrayTiles = tiles[1].to_int() if tiles.size() > 1 else 0
	color = GamePalette.current().harmful_cast if is_harmful else GamePalette.current().harmless_cast
	mark_area(area)


## The ground here is built after the marker first lay down.
func lay_again() -> void:
	_laid_at = Vector3.INF


func _corner_heights(corner: Vector3, per_side: int) -> PackedFloat32Array:
	var heights := PackedFloat32Array()
	for row in per_side:
		for column in per_side:
			var over := corner + Vector3(column, _RAY_METRES / 2.0, row)
			var query := PhysicsRayQueryParameters3D.create(over, over + Vector3.DOWN * _RAY_METRES)
			var hit := get_world_3d().direct_space_state.intersect_ray(query)
			heights.append(maxf(hit["position"].y, water_level) if not hit.is_empty() else corner.y)
	return heights
