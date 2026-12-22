class_name WalkOrder
extends RefCounted

## A walk the player ordered with a click on the ground. See [member MovementPilot.walk_order].

## The tile walked to, at the height of the ground that was clicked.
var tile: Vector3


func _init(ordered_tile: Vector3) -> void:
	tile = ordered_tile
