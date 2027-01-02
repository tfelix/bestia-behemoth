class_name WorkBurst extends Node3D
## One burst of particles from somebody's work: chips, leaves, sparks, a puff of smoke. Plays when it enters the tree
## and frees itself afterwards.

## 1 is as built. Set it, and everything below, before adding the burst to the tree.
@export_range(0.1, 20.0, 0.05) var size := 1.0
## Multiplies how many particles there are.
@export_range(0.1, 5.0, 0.1) var density := 1.0
## The particles that are drawn in [member tint]. The others keep the colours they were built with.
@export var tinted: Array[GPUParticles3D] = []
@export var tint := Color.WHITE
## Half the size of the box the particles start in, before [member size]. Zero keeps the one they were built with.
@export var reach := Vector3.ZERO


func _ready() -> void:
	scale = Vector3.ONE * size
	for particles in tinted:
		particles.set_instance_shader_parameter(&"tint", tint)

	var seconds := 0.0
	for particles: GPUParticles3D in find_children("*", "GPUParticles3D"):
		if reach != Vector3.ZERO:
			var motion: ParticleProcessMaterial = particles.process_material.duplicate()
			motion.emission_box_extents = reach
			particles.process_material = motion
		particles.amount = maxi(roundi(particles.amount * density), 1)
		particles.restart()
		seconds = maxf(seconds, particles.lifetime * (2.0 - particles.explosiveness))
	get_tree().create_timer(seconds + 0.1, false).timeout.connect(queue_free)
