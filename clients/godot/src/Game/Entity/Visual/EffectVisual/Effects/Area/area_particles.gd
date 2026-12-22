class_name AreaParticles extends AreaPart
## Particles all over the footprint. They keep their own size however wide it is.

@export_range(1, 160) var amount := 32
## None keeps the motion the scene was built with. It emits within one metre, which the width then stretches.
@export var motion: ParticleProcessMaterial


func _ready() -> void:
	var particles: GPUParticles3D = drawn
	if motion != null:
		particles.process_material = motion
	var process: ParticleProcessMaterial = particles.process_material
	process.emission_shape_scale *= Vector3(width / size, 1.0, width / size)
	particles.amount = amount
	particles.visibility_aabb = AABB(Vector3(-width, -1.0, -width), Vector3(width * 2.0, 8.0, width * 2.0))
	super()
