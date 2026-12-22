class_name ManaBlade
extends Node3D
## The Herald's blade: a long mana crystal that takes shape in the air, drives into the master's chest and is absorbed
## there. It belongs to no model, so whatever the Herald looks like, it fits him.
##
## The node lies at the blade's tip, and the blade points along -Y.

## In metres.
@export var length := 1.7
@export var width := 0.34
@export var thickness := 0.14

@export var crystal: MeshInstance3D
@export var light: OmniLight3D
## The mana that streams off it.
@export var motes: GPUParticles3D

@onready var _light_energy := light.light_energy

## 1 as the Herald forms it, 0 once all its mana is gone.
var glow := 1.0:
	set(value):
		glow = value
		crystal.material_override.set_shader_parameter("glow", value)
		light.light_energy = _light_energy * value
		motes.amount_ratio = clampf(value, 0.0, 1.0)


func _ready() -> void:
	crystal.mesh = ManaShard.mesh(length, width, thickness)


## Takes shape [param tip_metres] short of [param target], aimed at it from [param direction].
func form(target: Vector3, direction: Vector3, tip_metres: float, seconds: float) -> void:
	aim(direction)
	global_position = target - direction.normalized() * tip_metres
	crystal.scale = Vector3(0.02, 1.0, 0.02)
	glow = 3.0
	var forming := create_tween().set_parallel().set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	forming.tween_property(crystal, "scale", Vector3.ONE, seconds)
	forming.tween_property(self, "glow", 1.0, seconds).set_trans(Tween.TRANS_SINE)


func aim(direction: Vector3) -> void:
	global_basis = Basis(Quaternion(Vector3.DOWN, direction.normalized()))


func thrust(target: Vector3, seconds: float) -> void:
	var flight := create_tween().set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_IN)
	flight.tween_property(self, "global_position", target, seconds)
	await flight.finished


## Stands in a chest at [param wound], leaning with [param direction].
func stick_in(wound: Vector3, direction: Vector3) -> void:
	aim(direction)
	global_position = wound
	crystal.scale = Vector3.ONE


## The chest draws it in: what is left of it is [param remaining], from 1 down to 0.
func be_absorbed(remaining: float, seconds: float) -> void:
	var sinking := create_tween().set_parallel().set_trans(Tween.TRANS_SINE)
	sinking.tween_property(crystal, "scale", Vector3(lerpf(0.4, 1.0, remaining), maxf(remaining, 0.001), lerpf(0.4, 1.0, remaining)), seconds)
	sinking.tween_property(self, "glow", remaining, seconds)
