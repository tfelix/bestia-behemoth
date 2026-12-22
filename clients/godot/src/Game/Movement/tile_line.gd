class_name TileLine
extends RefCounted

## A straight line over the ground as neighbouring tiles, for a body steered in a direction rather than to a place.
## The tiles stay within half of one from the true line however far it goes.

## Tiles looked along for one a walk is said to stand on, see [method starting_at].
const _LOOK_AHEAD := 16

var _origin: Vector2
## One tile along the longer axis.
var _step: Vector2


func _init(origin: Vector2, direction: Vector2) -> void:
	_origin = origin
	_step = direction / maxf(absf(direction.x), absf(direction.y))


func tile(index: int) -> Vector2:
	return (_origin + _step * index).round()


## The same line from [param on_tile] on, or null when the line does not cross that tile ahead.
func starting_at(on_tile: Vector2) -> TileLine:
	for index in _LOOK_AHEAD:
		if tile(index) == on_tile:
			return TileLine.new(_origin + _step * index, _step)
	return null
