extends Node3D
class_name Precipitation

## Says how much rain, snow, sand and mana is in the air, for the fields in this scene to draw.

## Share of the motes left in full daylight.
@export_range(0, 1, 0.05) var mote_daylight_share: float = 0.5

@export var rain: PrecipitationField
@export var snow: PrecipitationField
@export var dust: PrecipitationField
@export var motes: PrecipitationField
@export var splash: GPUParticles3D

## What rain and snow land on, seen from above. Shown only while something falls: it costs a depth pass.
@export var ground: GPUParticlesCollisionHeightField3D

## The light in the air, set by [code]environment.gd[/code] with the hour, the weather and the lightning.
var air_colour: Color = Color.WHITE

var _weather: Node = null
var _clock: Node = null

@onready var _splash_material := splash.material_override as ShaderMaterial


func _ready() -> void:
	_weather = ConnectionManager.weather
	if _weather == null:
		push_warning("[precipitation] no WeatherState; nothing will fall.")

	_clock = ConnectionManager.world_clock
	rain.sub_emitter = rain.get_path_to(splash)


func _process(_delta: float) -> void:
	if _weather == null:
		return

	var camera := get_viewport().get_camera_3d()
	if camera == null:
		for field: PrecipitationField in [rain, snow, dust, motes]:
			field.visible = false
		return

	var wind: Vector3 = _weather.Wind
	var rain_rate: float = _weather.RainRate
	var snow_rate: float = _weather.SnowRate
	var dust_rate: float = _weather.DustRate
	var mote_rate: float = _weather.MoteRate

	rain.drive(rain_rate, wind, air_colour, camera)
	snow.drive(snow_rate, wind, air_colour, camera)
	dust.drive(dust_rate, wind, air_colour, camera)
	motes.drive(mote_rate * _darkness(), wind, air_colour, camera)

	ground.visible = rain.visible or snow.visible
	_splash_material.set_shader_parameter("colour", rain.lit(air_colour))
	# Its particles live in world space, but its culling box goes with the node.
	splash.global_position = camera.global_position


## 1 at night, [member mote_daylight_share] in full daylight.
func _darkness() -> float:
	if _clock == null:
		return 1.0
	var daylight: float = _clock.Daylight
	return lerpf(1.0, mote_daylight_share, daylight)
