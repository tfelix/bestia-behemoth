extends Node3D

## Ground-tile cursor shown in MouseStateDefault ("click to move"). Tracks the
## floor raycast every frame (same source MouseStateSkillTargeting uses for
## the AOE cast indicator) and snaps to the center of the 1m tile under the
## mouse. Lives as a permanent node in Game.tscn instead of being instantiated
## per-state, since it should be visible for most of a play session rather
## than only for the lifetime of one cast.
##
## Its material skips the depth test: grass blades stand taller than the marker
## and are drawn opaque, so a depth-tested marker vanishes in a meadow. The
## marker only shows when the floor is the first collider under the mouse, so
## what it draws over is what has no collision: grass and foliage.
##
## It only promises a walk: it hides while the cursor is on something a click acts on - a chest, loot, a creature -
## and on ground the body we drive cannot walk to, such as a cliff.
##
## It raycasts after everything else has moved this frame - the entities, and the camera that follows one - so
## the ray leaves from where the camera is drawn, not from where it stood a frame ago.


func _ready() -> void:
	process_priority = 1000


func _process(_delta: float) -> void:
	# Hidden, the mouse points at nothing: a stick is playing.
	if Input.mouse_mode == Input.MOUSE_MODE_HIDDEN:
		visible = false
		return

	var mouse := MouseManager.get_instance()
	if mouse == null or not (mouse.current_state is MouseStateDefault) or is_instance_valid(mouse.hovered_object):
		visible = false
		return

	var hit = mouse.get_standing_floor_hit_at_mouse()
	if hit == null:
		visible = false
		return

	# Snaps to the tile's min corner - MoverMarker's own local offset (0.5, y, 0.5) centers the mesh
	# within that tile visually, which is TileSpace.CENTRE_OFFSET expressed in the scene rather than
	# in code. The square therefore covers exactly the cell PathCalculator will walk to.
	var tile := TileSpace.world_to_tile(hit)
	visible = _can_walk_to(Vector3(tile.x, hit.y, tile.z))
	global_position = Vector3(tile.x, hit.y, tile.z)


func _can_walk_to(tile: Vector3) -> bool:
	var stream = ConnectionManager.chunk_stream
	var entity_manager := EntityManager.get_instance()
	var walker: Entity = entity_manager.get_controlled_entity() if entity_manager != null else null
	if stream == null or walker == null:
		return true

	return stream.CanReach(walker.get_logical_position(), tile)
