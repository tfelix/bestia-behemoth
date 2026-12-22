class_name EntityFxParticles extends GPUParticles3D
## A one-shot burst an [EntityFx] effect leaves where the body stood. Frees itself once the last particle is gone.

## The share of the body's height from which the burst climbs to the head over the effect. 1 bursts from the whole body.
@export_range(0.0, 1.0, 0.01) var climbs_from := 1.0
## The share of the effect that passes before the first particle leaves.
@export_range(0.0, 1.0, 0.01) var starts_at := 0.0


## [param colour] tints the burst, [param body_size] is the box it rises from, and [param seconds] how long the
## effect it belongs to takes.
func burst(colour: Color, body_size: Vector3, seconds: float) -> void:
	var process := process_material.duplicate() as ParticleProcessMaterial
	process.emission_box_extents = Vector3(body_size.x * 0.35, body_size.y * 0.5, body_size.z * 0.35)
	if climbs_from < 1.0:
		process.emission_box_extents.y = 0.0
		var feet := position.y - body_size.y * 0.5
		position.y = feet + body_size.y * climbs_from
		create_tween().tween_property(self, "position:y", feet + body_size.y, seconds)
	process.color = colour
	process_material = process
	# Emitted over the effect, so streaks keep leaving the body for as long as it dissolves.
	explosiveness = clampf(1.0 - seconds * (1.0 - starts_at) / lifetime, 0.0, 0.9)
	# GPU particles run on the frame clock, so they would ignore a slowed-down game.
	speed_scale = Engine.time_scale
	one_shot = true
	if starts_at > 0.0:
		await get_tree().create_timer(seconds * starts_at).timeout
	emitting = true
	finished.connect(queue_free)
