class_name Weather
extends PanelContainer

## The weather and the compass, top centre of the HUD.
##
## Two readings that belong together: the wind is drawn on the same strip as north, so "north-westerly" and
## "north-west of here" are one glance rather than two.
##
## Visible only once there is a camera to take a heading from. The camera is instantiated at runtime under the
## owned entity, so before the player is standing somewhere there is nothing to point at - and a compass that
## defaults to north while the master-select screen is up is not a compass at rest, it is a wrong one. The
## first WeatherSMSG lands within a frame or two of that same moment, so one test covers both.
##
## Polled rather than driven by a signal, because [code]WeatherState[/code] has none: its values are smoothed
## per frame, so a signal would fire every frame and save nobody anything. The same reason
## [code]environment.gd[/code] polls it.

## Kind name keys, indexed by [code]WeatherSMSG.Kind[/code]. Capitalised labels, unlike the lower-case
## [code]WEATHER_KIND_*[/code] keys that sit inside sentences.
const KIND_NAMES := [
	"WEATHER_SKY_CLEAR", "WEATHER_SKY_CLOUDY", "WEATHER_SKY_FOG", "WEATHER_SKY_RAIN", "WEATHER_SKY_HEAVY_RAIN",
	"WEATHER_SKY_THUNDERSTORM", "WEATHER_SKY_SNOW", "WEATHER_SKY_BLIZZARD", "WEATHER_SKY_SANDSTORM",
	"WEATHER_SKY_MANA_STORM", "WEATHER_SKY_TORNADO",
]

## Cool, against a strip that is otherwise entirely warm: the wind is the one mark on it that is weather
## rather than geometry.
const _WIND_COLOUR := Color(0.55, 0.78, 0.95)

## Below this the wind has no direction worth drawing, in metres per second. Without it a dead calm points the
## marker due north - [code]atan2(0, 0)[/code] is zero - and the readout says "N 0 m/s", which reads as a
## measurement rather than as the absence of one.
const _CALM_SPEED := 0.5

## Wind bearing change too small to rebuild the mark for, in radians - about half a degree. The wind takes
## twelve seconds to swing round, so nothing is lost, and this is what keeps the widget from allocating a
## dictionary every frame.
const _WIND_EPSILON := 0.0087

## Weather Sense's mana pointers: violet towards stronger mana, grey towards weaker.
const _STRONGER_MANA_COLOUR := Color(0.72, 0.52, 1.0)
const _WEAKER_MANA_COLOUR := Color(0.6, 0.6, 0.66)

@onready var _compass: CompassStrip = $Margin/Rows/Compass
@onready var _temperature_label: Label = $Margin/Rows/Bottom/Temp
@onready var _sky_label: Label = $Margin/Rows/Bottom/Right/Sky
@onready var _wind_label: Label = $Margin/Rows/Bottom/Right/Wind
@onready var _sense_label: Label = $Margin/Rows/Sense

var _weather: Node = null

## The bearing the wind mark was last built at, or [constant NAN] while it is calm.
var _wind_bearing: float = NAN

## The Weather Sense reading the label and the mana marks were last built from.
var _sensed: Object = null


## The strip itself, for the other things that put bearings on it.
##
## The wind is this widget's own business and is set from here; the player's map places and their own marks
## are the map's, and it owns neither. Handing out the strip rather than growing a method per source is what
## [method CompassStrip.set_marks] being a registry is for - each caller replaces its own set and none of
## them has to know the others exist.
func compass() -> CompassStrip:
	return _compass


func _ready() -> void:
	visible = false

	_weather = ConnectionManager.weather
	if _weather == null:
		push_warning("Weather: ConnectionManager has no weather state; only the compass will be shown.")


func _process(_delta: float) -> void:
	# A compass with no weather behind it is still a compass, so this hangs off the heading and not off
	# _weather - the same call clock.gd and environment.gd make when their source is missing.
	visible = _compass.has_heading

	if not visible or _weather == null:
		return

	# Landed in typed locals rather than used where they are read: these cross from C# as Variant, and the
	# analyser cannot see through that - see environment.gd, which does the same.
	var kind: int = _weather.Kind
	var celsius: float = _weather.TemperatureCelsius
	var wind: Vector3 = _weather.Wind
	var speed: float = _weather.ReportedWindSpeed

	_temperature_label.text = "%d°C" % roundi(celsius)
	_sky_label.text = KIND_NAMES[kind] if kind >= 0 and kind < KIND_NAMES.size() else "WEATHER_SKY_UNKNOWN"

	_update_wind(wind, speed)
	_update_sense(_weather.LastReading)


## Names and marks the wind by where it blows *from*, the way a forecast does.
##
## [code]WeatherState.Wind[/code] is the direction the air travels, which is the opposite bearing - a
## north-westerly blows towards the south-east. The flip is here and not in the compass, because a bearing is
## a bearing by the time the strip sees one.
##
## The direction comes off the smoothed vector so a turning wind sweeps its marker, while the speed comes off
## the raw reading so the number is the server's and not a look multiplier's.
func _update_wind(wind: Vector3, speed: float) -> void:
	if speed < _CALM_SPEED:
		_wind_label.text = "WEATHER_WIND_CALM"

		if not is_nan(_wind_bearing):
			_wind_bearing = NAN
			_compass.clear_marks(&"wind")

		return

	var from := wrapf(CompassStrip.bearing_of(wind) + PI, -PI, PI)

	_wind_label.text = "%s %.0f m/s" % [CompassStrip.name_of(from), speed]

	if not is_nan(_wind_bearing) and absf(wrapf(from - _wind_bearing, -PI, PI)) < _WIND_EPSILON:
		return

	_wind_bearing = from
	_compass.set_marks(&"wind", [{"bearing": from, "colour": _WIND_COLOUR, "label": ""}])


## What Weather Sense adds: the coming weather, the mana here, and marks towards stronger and weaker mana. Rebuilt
## only when a new reading arrives, which is at most a few times a minute.
func _update_sense(reading: Object) -> void:
	if reading == _sensed:
		return
	_sensed = reading

	var parts: Array[String] = []
	if reading != null and reading.HasForecast:
		var kind: int = reading.ForecastWeather
		var minutes := ceili(reading.ForecastInSeconds / 60.0)
		parts.append(tr("WEATHER_SENSE_FORECAST") % [tr(KIND_NAMES[kind]) if kind < KIND_NAMES.size() else "?", minutes])
	if reading != null and reading.HasMana:
		parts.append(tr("WEATHER_SENSE_MANA") % roundi(reading.Mana * 100.0))
	_sense_label.text = "  ·  ".join(parts)
	_sense_label.visible = not parts.is_empty()

	var marks: Array = []
	if reading != null and reading.HasStrongerMana:
		marks.append(_mana_mark(reading.StrongerManaDirection, reading.StrongerManaMetres, "+", _STRONGER_MANA_COLOUR))
	if reading != null and reading.HasWeakerMana:
		marks.append(_mana_mark(reading.WeakerManaDirection, reading.WeakerManaMetres, "−", _WEAKER_MANA_COLOUR))
	if marks.is_empty():
		_compass.clear_marks(&"mana")
	else:
		_compass.set_marks(&"mana", marks)


## The server's direction is the wind's convention, so it becomes a vector the way WeatherState builds the wind.
func _mana_mark(direction: float, metres: float, prefix: String, colour: Color) -> Dictionary:
	var towards := Vector3(cos(direction), 0.0, sin(direction))
	var label := "%s%.1fkm" % [prefix, metres / 1000.0]
	return {"bearing": CompassStrip.bearing_of(towards), "colour": colour, "label": label}
