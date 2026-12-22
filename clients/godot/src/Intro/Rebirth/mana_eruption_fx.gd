class_name ManaEruptionFx
extends Node3D
## Mana Eruption: a shell of raw mana bursts out of the master, a pillar of it stands over them, and crystals break out
## of the ground as the shell passes.

@export var wave: MeshInstance3D
@export var pillar: MeshInstance3D
@export var light: OmniLight3D
@export var crystal_material: Material
@export var shake: CameraShake

@export var wave_metres := 26.0
@export var wave_seconds := 1.1
## Metres from the master to each ring of crystals.
@export var rings: Array[float] = [2.2, 3.8, 5.8, 8.4]
## Metres between two crystals of a ring.
@export var crystal_spacing := 1.5

const _CRYSTAL_RISES_SEC := 0.16

@onready var _light_energy := light.light_energy


func _ready() -> void:
	CameraShaker.shake_everywhere(shake)
	_send_the_wave()
	for ring in rings:
		_break_out_crystals(ring)


func _send_the_wave() -> void:
	wave.scale = Vector3.ONE * 0.2
	pillar.scale = Vector3(0.1, 1.0, 0.1)
	light.light_energy = 0.0

	var bursting := create_tween().set_parallel()
	bursting.tween_property(wave, "scale", Vector3.ONE * wave_metres, wave_seconds).set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_IN)
	bursting.tween_property(pillar, "scale", Vector3(2.4, 1.0, 2.4), wave_seconds).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	bursting.tween_property(light, "light_energy", _light_energy, wave_seconds * 0.3)


## Each leans away from the master, broken end in the ground.
func _break_out_crystals(ring: float) -> void:
	var count := roundi(TAU * ring / crystal_spacing)
	# When the wave, which speeds up from the master, reaches the ring.
	var delay := wave_seconds * sqrt(ring / wave_metres)
	for i in count:
		var angle := TAU * (i + randf_range(-0.3, 0.3)) / count
		var outwards := Vector3(cos(angle), 0.0, sin(angle))
		var height := randf_range(0.9, 1.9) + ring * 0.12

		var crystal := MeshInstance3D.new()
		crystal.mesh = ManaShard.mesh(height, height * 0.34, height * 0.24)
		crystal.material_override = crystal_material
		var up := (Vector3.UP + outwards * randf_range(0.35, 0.8)).normalized()
		crystal.basis = Basis(Quaternion(Vector3.DOWN, up))
		var grown := outwards * ring + up * height * 0.85
		crystal.position = outwards * ring - up * height * 0.3
		add_child(crystal)

		var rising := crystal.create_tween().set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
		rising.tween_interval(delay)
		rising.tween_property(crystal, "position", grown, _CRYSTAL_RISES_SEC)
