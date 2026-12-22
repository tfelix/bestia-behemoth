class_name VfxMissile extends VfxScene
## A thing that is thrown, tumbling as it flies and leaving a trail. [SkillFxPlayer] moves it.

const _TRAIL_FADES_SECONDS := 0.6

## Turned around its own middle.
@export var model: Node3D
## Turns per second around each axis of the flight: x tumbles forward, z spins like a drill.
@export var turns := Vector3(1.5, 0.0, 0.0)


func _begin() -> void:
	model.rotation = Vector3(randf(), randf(), randf()) * TAU * turns.sign().abs()


func _process(delta: float) -> void:
	super(delta)
	model.rotate_x(turns.x * TAU * delta * speed)
	model.rotate_y(turns.y * TAU * delta * speed)
	model.rotate_z(turns.z * TAU * delta * speed)


## Gone at once, but its trail stays until it has faded.
func stop() -> void:
	if _is_stopping:
		return
	_is_stopping = true
	set_process(false)
	model.hide()
	if light != null:
		light.hide()
	finished.emit()
	for particles: GPUParticles3D in find_children("*", "GPUParticles3D", true, false):
		particles.emitting = false
	await get_tree().create_timer(_TRAIL_FADES_SECONDS).timeout
	queue_free()
