class_name Bed
extends Node3D

## A bed a body can lie down in. The body gets in from one side.

const _GROUP := &"beds"
## Metres. Somebody asleep in a bed stands on its tile for the server.
const _ON_THE_BED := 0.7

## On the floor beside the bed, facing away from it: where the clips in [code]bed_clips.tres[/code] start and end.
@export var lie_spot: Node3D
## On top of the mattress, for a body that only has a pose for sleeping on the ground.
@export var mattress: Node3D


## The bed [param entity_id] names, or null when it names none that is drawn.
static func find(entity_id: int) -> Bed:
	if entity_id == 0 or ConnectionManager.chunk_stream == null or ConnectionManager.chunk_stream.StaticEntities == null:
		return null
	return ConnectionManager.chunk_stream.StaticEntities.NodeOf(entity_id) as Bed


## The bed whose tile [param body] stands on, or null.
static func under(body: Node3D) -> Bed:
	for bed: Bed in body.get_tree().get_nodes_in_group(_GROUP):
		if bed.global_position.distance_to(body.global_position) < _ON_THE_BED:
			return bed
	return null


func _enter_tree() -> void:
	add_to_group(_GROUP)
