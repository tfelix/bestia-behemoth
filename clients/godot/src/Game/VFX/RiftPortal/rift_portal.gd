class_name RiftPortal extends Node3D
## A rift torn open in the air. It opens when it enters the tree, by the "open" animation, and keeps turning to the
## camera: it is flat, and its depth is only drawn.

func _process(_delta: float) -> void:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return

	var to_camera := camera.global_position - global_position
	global_rotation.y = atan2(to_camera.x, to_camera.z)
