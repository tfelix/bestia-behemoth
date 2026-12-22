extends MeshInstance3D
class_name Haze

## Feeds the drifting mist of [code]haze.gdshader[/code] from the weather, and hides it when the air is clear.

## The distance taken for a camera that is not on a [CameraRig], such as a test scene's.
@export var bare_camera_distance: float = 20.0

## The light in the air, set by [code]environment.gd[/code] with the hour, the weather and the lightning.
var air_colour: Color = Color.WHITE

var _weather: Node = null

@onready var _material := material_override as ShaderMaterial


func _ready() -> void:
	_weather = ConnectionManager.weather


func _process(_delta: float) -> void:
	var camera := get_viewport().get_camera_3d()
	if _weather == null or camera == null:
		visible = false
		return

	var mist: float = _weather.Mist
	visible = mist > 0.005
	if not visible:
		return

	var focus := camera.global_position \
		- camera.global_basis.z * ViewFocus.distance(camera, bare_camera_distance)
	_material.set_shader_parameter("density", mist)
	_material.set_shader_parameter("focus", focus)
	_material.set_shader_parameter("colour", air_colour)
