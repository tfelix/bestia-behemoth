extends TutorialTriggers
## The first minutes in the world: the HUD, then walking.

## Far enough that a camera turn or a nudge does not count as having walked.
const _WALKED_METRES := 3.0

var _move_shown_at := Vector3.INF


func _on_start() -> void:
	# Both at once: the coach shows them in order and skips whichever this master has closed before.
	coach.offer(&"hud")
	coach.offer(&"move")


func _process(_delta: float) -> void:
	if coach == null or not coach.is_active(&"move"):
		_move_shown_at = Vector3.INF
		return
	var master := _master_entity()
	if master == null:
		return
	if _move_shown_at == Vector3.INF:
		_move_shown_at = master.global_position
	elif master.global_position.distance_to(_move_shown_at) >= _WALKED_METRES:
		coach.complete(&"move")


func _master_entity() -> Node3D:
	var entities := EntityManager.get_instance()
	return entities.get_master_entity() if entities != null else null
