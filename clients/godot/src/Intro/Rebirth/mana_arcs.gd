class_name ManaArcs
extends Node3D
## Mana lightning that leaps from one body to another without end, and crackles around the one it holds.

## Strands from the one to the other, and short ones around the one held.
@export var strands := 4
@export var coils := 6
@export var width := 0.08
## A new channel this often.
@export var leap_seconds := 0.06
@export var ribbons: MeshInstance3D
@export var light: OmniLight3D

## How far off the held body's middle the lightning runs, as a share of its width.
@export var around := 0.6

## Where the lightning comes from, and how far above its feet.
var from: Node3D
var from_height := 1.2
var held: Entity

var _until_leap := 0.0

@onready var _light_energy := light.light_energy


func _process(delta: float) -> void:
	_until_leap -= delta
	if _until_leap > 0.0:
		return
	_until_leap = leap_seconds
	if is_instance_valid(from) and is_instance_valid(held):
		_leap()
	else:
		ribbons.mesh = null
		light.light_energy = 0.0


func _leap() -> void:
	var viewer := get_viewport().get_camera_3d().global_position
	var start := from.global_position + Vector3.UP * from_height
	var body := _bounds_of(held)

	var surface := SurfaceTool.new()
	surface.begin(Mesh.PRIMITIVE_TRIANGLES)
	for strand in strands:
		var end := _on(body)
		var channel := LightningBolt.jagged(start, end, start.distance_to(end) * 0.12, Vector3.ONE)
		LightningBolt.add_ribbon(surface, channel, viewer, width * randf_range(0.5, 1.4), randf_range(0.5, 1.0))
	for coil in coils:
		var crackle := LightningBolt.jagged(_on(body), _on(body), 0.5, Vector3.ONE)
		LightningBolt.add_ribbon(surface, crackle, viewer, width * randf_range(0.4, 0.9), randf_range(0.4, 0.9))
	ribbons.mesh = surface.commit()

	light.global_position = body.get_center()
	light.light_energy = _light_energy * randf_range(0.6, 1.3)


## Whatever the body looks like, its lightning has to run around the outside of it.
func _bounds_of(entity: Entity) -> AABB:
	var bounds := AABB(entity.global_position, Vector3.ZERO)
	for mesh: MeshInstance3D in entity.get_visual().find_children("*", "MeshInstance3D", true, false):
		bounds = bounds.merge(mesh.global_transform * mesh.get_aabb())
	return bounds


func _on(body: AABB) -> Vector3:
	var angle := randf() * TAU
	var outwards := Vector3(cos(angle), randf_range(-1.0, 1.0), sin(angle)) * around
	return body.get_center() + outwards * body.size * Vector3(1.0, 0.5, 1.0)
