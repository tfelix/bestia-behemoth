class_name VfxBeam extends VfxScene
## A beam that stands between two points. Its [member shaft] is built one metre long.

@export var shaft: Node3D
@export var tip: Node3D


## Call it before adding the beam to the tree.
func span(from: Vector3, to: Vector3) -> void:
	var length := from.distance_to(to) / size
	look_at_from_position(from, to, Vector3.FORWARD if absf(from.direction_to(to).y) > 0.98 else Vector3.UP)
	shaft.scale.z = length
	tip.position.z = -length
