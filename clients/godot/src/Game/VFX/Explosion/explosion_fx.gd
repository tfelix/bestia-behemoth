class_name ExplosionFx extends Node3D
## A one-shot explosion about five metres wide. Plays when it enters the tree and frees itself afterwards.
## What bursts when is laid out in the "explode" animation.

## 1 is as built. Set it before adding the explosion to the tree.
@export_range(0.2, 5.0, 0.05) var size := 1.0
@export var shake: CameraShake

@onready var _animation: AnimationPlayer = $AnimationPlayer
@onready var _light: OmniLight3D = $Light
@onready var _arcs: MeshInstance3D = $Arcs
@onready var _chunks: GPUParticles3D = $Chunks
@onready var _trails: GPUParticles3D = $Trails


func _ready() -> void:
	scale = Vector3.ONE * size
	# A light's range ignores the scale of its node.
	_light.omni_range *= size
	_arcs.set_instance_shader_parameter(&"seed", randf())
	# The same seed on the same process material, so every chunk flies at the head of its trail.
	_trails.seed = randi()
	_chunks.seed = _trails.seed

	_animation.animation_finished.connect(func(_name: StringName) -> void: queue_free())
	_animation.play(&"explode")


## Called by the "explode" animation.
func shake_cameras() -> void:
	CameraShaker.shake_at(global_position, shake, size)
