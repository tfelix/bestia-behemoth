class_name ViewFocus

## How far in front of the camera the thing it looks at is.


## The player's distance for the game's camera; [param fallback] for a camera that is not on a [CameraRig].
static func distance(camera: Camera3D, fallback: float) -> float:
	var rig := camera.get_parent() as CameraRig
	if rig == null:
		return fallback

	return maxf(camera.global_position.distance_to(rig.global_position), 1.0)
