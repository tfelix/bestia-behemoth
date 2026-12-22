extends GPUParticles3D
class_name PrecipitationField

## One thing in the air - rain, snow, sand or motes - spread over what the camera sees and carried by the wind.
##
## The particles are placed and moved by [code]precipitation_process.gdshader[/code]; this feeds it the view and
## the wind. [Precipitation] says how much of it there is.

## Metres per second straight down, before the wind. Negative rises.
@export_range(-5, 40, 0.1) var fall_speed: float = 17.0

## How much of the wind it carries sideways.
@export_range(0, 6, 0.05) var wind_factor: float = 0.9

## Seconds a particle lives at most; the wind shortens it, see [member path_metres].
@export_range(0.1, 30, 0.1) var longest_life: float = 0.6

## How far a particle flies before it is placed anew.
@export_range(1, 60, 0.5) var path_metres: float = 9.0

## The depths it is spread over: from this far in front of the camera to this far past what it looks at.
@export_range(0, 20, 0.5) var near_metres: float = 3.0
@export_range(0, 60, 0.5) var beyond_focus_metres: float = 8.0

## How much of the light in the air it throws back.
@export_range(0, 3, 0.05) var brightness: float = 1.1

## A cool shimmer it has whatever the hour, so it does not vanish at night. Much of it glows in the dark.
@export_range(0, 1, 0.01) var shimmer: float = 0.12

## Its own colour, mixed into the light in the air by its alpha.
@export var tint: Color = Color(1.0, 1.0, 1.0, 0.0)

## Drawn in [member tint] alone, whatever the hour: for motes, which are light themselves.
@export var luminous: bool = false

## The least angle between the fall and the line of sight, in degrees; 0 lets the wind have it. Rain blown away
## from the camera falls along the line of sight and seems to burst out of one point; leant back this far, that
## point lies below the picture and the rain runs down the screen.
@export_range(0, 80, 1) var least_view_angle: float = 0.0

## The distance taken for a camera that is not on a [CameraRig], such as a test scene's.
@export var bare_camera_distance: float = 20.0

const _CUTOFF := 0.02
const _SHIMMER := Color(0.82, 0.91, 1.0)

@onready var _process_shader := process_material as ShaderMaterial
@onready var _draw_shader := material_override as ShaderMaterial


func _ready() -> void:
	visible = false
	_process_shader.set_shader_parameter("count", amount)


## Shows [param rate] of the field, 0 to 1, in [param wind] and lit by [param air_colour].
func drive(rate: float, wind: Vector3, air_colour: Color, camera: Camera3D) -> void:
	# A hidden field is not simulated, so it costs nothing.
	visible = rate >= _CUTOFF
	if not visible:
		return

	var eye := camera.global_transform
	var travel := _travel(wind, eye.basis)
	var size := get_viewport().get_visible_rect().size
	var half_height := tan(deg_to_rad(camera.fov) * 0.5)

	_process_shader.set_shader_parameter("rate", minf(rate, 1.0))
	_process_shader.set_shader_parameter("travel", travel)
	_process_shader.set_shader_parameter("life_seconds",
		minf(longest_life, path_metres / maxf(travel.length(), 0.01)))
	_process_shader.set_shader_parameter("eye", eye.origin)
	_process_shader.set_shader_parameter("view_right", eye.basis.x)
	_process_shader.set_shader_parameter("view_up", eye.basis.y)
	_process_shader.set_shader_parameter("view_forward", -eye.basis.z)
	_process_shader.set_shader_parameter("half_view", Vector2(half_height * size.x / size.y, half_height))
	_process_shader.set_shader_parameter("near_metres", near_metres)
	_process_shader.set_shader_parameter("far_metres",
		ViewFocus.distance(camera, bare_camera_distance) + beyond_focus_metres)

	_draw_shader.set_shader_parameter("travel", travel)
	_draw_shader.set_shader_parameter("colour", tint if luminous else lit(air_colour))

	# The culling box goes with the node, the particles do not.
	global_position = eye.origin


func lit(air_colour: Color) -> Color:
	var colour := (air_colour * brightness + _SHIMMER * shimmer).clamp()
	return colour.lerp(colour * tint, tint.a)


func _travel(wind: Vector3, view: Basis) -> Vector3:
	var travel := Vector3(wind.x * wind_factor, -fall_speed, wind.z * wind_factor)
	var into_screen := travel.dot(-view.z)
	if least_view_angle <= 0.0 or into_screen <= 0.0:
		return travel

	# How fast it has to run down the screen for that angle, with what it runs sideways already counted.
	var across := tan(deg_to_rad(least_view_angle)) * into_screen
	var down := sqrt(maxf(across * across - pow(travel.dot(view.x), 2.0), 0.0))
	var missing := down + travel.dot(view.y)
	if missing <= 0.0:
		return travel

	# Taken off the wind that blows away from the camera, which slows the run into the screen as well.
	var away := Vector3(-view.z.x, 0.0, -view.z.z).normalized()
	var per_metre := away.dot(view.y) + down / into_screen * away.dot(-view.z)

	return travel - away * missing / maxf(per_metre, 0.1)
