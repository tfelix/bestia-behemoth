extends Node

## Drives the sun, the moon, the sky and the fog from the world clock and the weather.
##
## The lights and the WorldEnvironment are children of this same scene, so their shadow settings, angular
## sizes and fog distances stay where a designer would look for them - and so they are reached directly here
## rather than handed over by whatever scene this is dropped into. Only the clock and the weather come from
## outside, and both are allowed to be missing: this is a visual layer, and a client that has not been told
## the time or the sky should still be playable under the light the scene was authored with.
##
## [b]Why the sun's shadow cascades are split where they are.[/b] The camera orbits eight to thirty-six
## metres out, and Godot sizes each PSSM cascade from the bounding sphere of its frustum slice - so the
## split ratios, not the distance, decide the texel size of every shadow the player is looking at. Pushed
## out to 0.05 and 0.17 the whole orbit band falls inside one cascade, eleven to thirty-seven metres, at
## about 2.4 cm a texel. On the defaults the band straddles the first boundary instead, which is both
## coarser and puts the player on the split blend.
##
## [b]Lowering directional_shadow_max_distance does not help, it hurts.[/b] The obvious economy - shadows
## reach 220 m to meet fog_depth_end, the camera sees forty - is a trap, because the ratios are fractions
## of that distance. Cutting it to 140 drags the boundaries inward until the player stands in the third
## cascade, at 4.4 cm a texel rather than 2.4. Reach is nearly free here; the atlas size and the ratios are
## the only things that are not.

## Emitted once per bolt, at the point where it meets the ground, for anything that answers it (thunder).
signal lightning_struck(ground: Vector3)

const _GROUP := "environment"

## How high the sun climbs at its peak, in degrees.
##
## Not 90. A sun directly overhead flattens every slope in the world at midday, which costs exactly the
## relief the terrain's normal maps were added to show.
@export_range(10, 89, 1) var peak_elevation_degrees: float = 68.0

## How close to the horizon either light is allowed to get, in degrees. The arc flattens out here; the
## colour and the energy carry the rest of the sunset.
##
## A shadow is height / tan(elevation) long, so its far end runs away as 1/elevation² while the sun
## itself is still turning at a placid hundredth of a degree per second. Twelve real minutes before
## sunset a ten-metre tree already throws a hundred-metre shadow whose tip is crossing the ground at a
## quarter of a metre per second, and six minutes later that tip is doing walking pace - which reads on
## screen as the shadow's far edge sliding and smearing rather than as the sun going down. The same
## geometry stretches every shadow-map texel by 1/sin(elevation), so the edge going soft and the edge
## going loose arrive together.
@export_range(1, 30, 1) var min_elevation_degrees: float = 9.0

## How far the sun's bearing swings between rising and setting, in degrees, centred on
## base_azimuth_degrees.
##
## Well short of the 180 a real sun sweeps. Shadows that rotate through a half circle over a session read
## as the world spinning rather than as the day passing, because the camera is fixed relative to the
## ground and there is nothing on screen to attribute the motion to.
@export_range(0, 180, 1) var sweep_degrees: float = 120.0

## The bearing the sun crosses at its peak. Shadows point away from this at midday.
@export_range(-180, 180, 1) var base_azimuth_degrees: float = 40.0

@export_range(0, 300, 1) var update_delay_seconds: int = 10

## The clear-day peak. Daylight and cloud scale it down, so only a bright day gets all of it.
@export var sun_energy: float = 1.3

## How bright the moon is. Small, but never zero.
##
## A night lit only by ambient sky is flat - no shape on the terrain and no direction to anything. This
## is what keeps a hillside at midnight readable as a hillside.
@export var moon_energy: float = 0.16

@export var sun_day_colour: Color = Color(1.0, 0.90, 0.76)

## What the sun goes as it nears the horizon, and what dawn and dusk take their cast from.
@export var sun_twilight_colour: Color = Color(1.0, 0.52, 0.26)

@export var moon_colour: Color = Color(0.55, 0.67, 1.0)

## How much of moon_energy is left when the moon is new or below the horizon.
@export_range(0, 1, 0.01) var moonlight_floor: float = 0.4

## How bright the moon's disc is drawn, at night and as a pale shape in the day sky.
@export_range(0, 8, 0.1) var night_moon_disc_energy: float = 1.05
@export_range(0, 8, 0.1) var day_moon_disc_energy: float = 0.35

@export_group("Clouds")

## The sides of a cloud facing the light. Twilight warms them; night leaves them a dim moonlit grey.
@export var cloud_lit_day: Color = Color(1.0, 0.99, 0.96)
@export var cloud_lit_twilight: Color = Color(1.0, 0.66, 0.46)
@export var cloud_lit_night: Color = Color(0.13, 0.16, 0.26)

## The sides in their own shadow. Blue by day, because what lights them then is the sky.
@export var cloud_shadow_day: Color = Color(0.60, 0.70, 0.84)
@export var cloud_shadow_twilight: Color = Color(0.46, 0.34, 0.44)
@export var cloud_shadow_night: Color = Color(0.04, 0.05, 0.09)

@export_group("")

## How much brighter than white the sun's disc is drawn. Clouds and haze take their share of it.
@export_range(0, 20, 0.1) var sun_disc_energy: float = 6.0

## The warm glow the sky gets around the sun. It spreads along the horizon when the sun is low.
@export_range(0, 4, 0.01) var sun_glow_strength: float = 0.6

## A saturated painted blue rather than a physical one. Ambient light is sampled from this dome, so the blue
## is also what tints every shadow on a clear day.
@export var sky_top_day: Color = Color(0.16, 0.50, 0.90)
@export var sky_top_twilight: Color = Color(0.22, 0.24, 0.50)
@export var sky_top_night: Color = Color(0.020, 0.035, 0.100)

@export var sky_horizon_day: Color = Color(0.58, 0.84, 0.97)
@export var sky_horizon_twilight: Color = Color(0.92, 0.48, 0.26)
@export var sky_horizon_night: Color = Color(0.050, 0.080, 0.180)

## The sky below the horizon. Terrain and fog hide it, but it is the light from below for every surface that faces
## down or away from the sun. A dark day ground leaves the underside of every tree crown in black patches.
@export var ground_day: Color = Color(0.75, 0.75, 0.66)
@export var ground_twilight: Color = Color(0.33, 0.22, 0.20)
@export var ground_night: Color = Color(0.026, 0.030, 0.048)

## Close to the horizon colours, because the sky fades into the fog at the horizon.
@export var fog_day: Color = Color(0.62, 0.80, 0.92)
@export var fog_twilight: Color = Color(0.78, 0.46, 0.32)
@export var fog_night: Color = Color(0.045, 0.060, 0.115)

## How much of the twilight palette the crossover actually gets, in [0, 1].
##
## A full-strength orange at every sunrise and sunset is a postcard the first time and a nuisance by the
## third, and the player will see three in a session. Turn it up to check the palette; leave it here to
## play under it.
@export_range(0, 1, 0.01) var twilight_strength: float = 0.75

@export_group("Mood")

## An artistic grade over the sky and its light, for example the red of a world that is ending. The mana and the
## doomsday where the player stands set it, whichever is felt more strongly.
@export var mood: SkyMood = null

## The violet the sky takes on where the mana is thick, blended in by WeatherState.ManaMoodStrength. A mood
## somebody else set, like the sky harness's doomsday, is left alone while the mana is calm.
@export var mana_mood: SkyMood = preload("res://Game/Environment/Sky/moods/mana.tres")

## The doomsday's look, by the server's name of its kind. A kind not listed takes [member doom_mood].
@export var doom_moods: Dictionary[String, SkyMood] = {
	"VOID_TEAR": preload("res://Game/Environment/Sky/moods/doom_void.tres"),
	"WITHERING": preload("res://Game/Environment/Sky/moods/doom_blight.tres"),
}

## The red of a world that is ending, for every doomsday without a look of its own.
@export var doom_mood: SkyMood = preload("res://Game/Environment/Sky/moods/doomsday.tres")

## How much of the mood is applied, 0 none to 1 full.
@export_range(0, 1, 0.01) var mood_strength: float = 0.0

@export_group("Weather")

## What the daytime sky goes under a full overcast.
##
## Light greys, and that is the whole trick rather than an accident of taste. Ambient light is sampled from
## this sky, so a bright grey dome is what raises the fill light as the sun is dimmed - which is what cloud
## actually does, moving light out of one direction and into every direction. Darkening both together is what
## makes an overcast noon read as dusk.
@export var overcast_sky_top: Color = Color(0.560, 0.600, 0.655)
@export var overcast_sky_horizon: Color = Color(0.690, 0.700, 0.720)
@export var overcast_ground: Color = Color(0.400, 0.410, 0.425)
@export var overcast_fog: Color = Color(0.655, 0.680, 0.710)

## How much cloud deepens the night, in [0, 1] at full cover.
##
## The mirror of the palette above and the reason it needs one: cloud brightens a day and darkens a night,
## because at night there is nothing overhead for it to scatter back down.
@export_range(0, 1, 0.01) var overcast_night_darkening: float = 0.35

## How much of the sun's specular highlight survives a closed deck, as a share of a clear day's.
##
## Dimming the sun leaves its highlight in place, which glares on rain-wet grass and puddles. A sun behind full
## cloud casts no highlight worth the name; the sky's reflection is what wet ground shows instead. Driven from
## WeatherLook.Diffusion, like the energy and the shadow blur.
@export_range(0, 1, 0.01) var overcast_sun_specular: float = 0.15

## Where the fog closes to in a whiteout, in metres. The authored distances are the clear-day end.
##
## Floored well above where a blizzard would put them if visibility alone decided, and the camera is why:
## fog depth is measured from the camera, which orbits out to thirty-six metres, so a fog that begins at six
## would swallow the player's own character before it swallowed anything else. Losing the world in a whiteout
## is the effect; losing the character you are steering is a bug.
@export_range(1, 100, 1) var whiteout_fog_begin: float = 22.0
@export_range(2, 200, 1) var whiteout_fog_end: float = 60.0

## How the fog thickens between the two in a whiteout. The authored curve is the clear-day end; it rises so
## steeply that fog this close would show its beginning as a line on the ground.
@export_range(0.1, 4, 0.05) var whiteout_fog_curve: float = 1.2

## How far up the sky the haze reaches, clear air to a whiteout, as the sine of an elevation.
@export_range(0, 1, 0.01) var clear_haze_height: float = 0.035
@export_range(0, 1, 0.01) var max_haze_height: float = 0.6

## How wet the ground has to be before trees and characters are mirrored in its puddles, on the highest graphics
## quality. Below this there are hardly any, and the reflections cost the same however few there are.
@export_range(0, 1, 0.01) var mirror_from_wetness: float = 0.4

@export_subgroup("Lightning")

## Seconds between bolts. Redrawn after each one.
@export_range(1, 120, 0.5) var lightning_min_gap_seconds: float = 5.0
@export_range(1, 240, 0.5) var lightning_max_gap_seconds: float = 22.0

## How long a stroke takes to fade, in seconds. Short: the eye keeps a flash far longer than the sky does.
@export_range(0.05, 2, 0.01) var lightning_decay_seconds: float = 0.35

@export var lightning_energy: float = 3.2

@export var lightning_colour: Color = Color(0.86, 0.90, 1.0)

## How far from the camera a bolt may land, in metres. Most land out of sight and are only a flash and thunder.
@export_range(50, 5000, 10) var lightning_min_distance: float = 150.0
@export_range(100, 10000, 10) var lightning_max_distance: float = 2000.0

## Beyond this a bolt is a flash in the cloud with no channel drawn.
@export_range(100, 5000, 10) var lightning_visible_distance: float = 1500.0

var _clock: Node = null
var _weather: Node = null

# This will trigger an immediate update after init.
var _last_updated_since: float = float(update_delay_seconds) + 1.0

# The last sky the throttled pass computed. Kept because the lightning runs unthrottled on top of it, and
# fog colour therefore has two writers a frame apart - so the slow one has to leave its answer somewhere the
# fast one can add to rather than overwrite.
var _base_fog_colour: Color = Color.WHITE

# The authored clear-day fog distances, read once. Weather only ever pulls them in from here.
var _clear_fog_begin: float = 0.0
var _clear_fog_end: float = 0.0
var _clear_fog_curve: float = 1.0

# What the last throttled pass was told, so a sky that drifts between passes can force an early one.
var _applied_overcast: float = -1.0
var _applied_visibility: float = -1.0
var _applied_mood: float = -1.0

var _puddles_mirror: bool = false

var _flash: float = 0.0
var _next_strike: float = -1.0
var _strikes_left: int = 0
var _bolt_is_new: bool = false
var _bolt: LightningBolt = null

@onready var _sun: DirectionalLight3D = $Sun
@onready var _moon: DirectionalLight3D = $Moon
@onready var _flash_light: DirectionalLight3D = $Flash
@onready var _precipitation: Precipitation = $Precipitation
@onready var _haze: Haze = $Haze
@onready var _environment: Environment = ($WorldEnvironment as WorldEnvironment).environment

# The sky material is reached through the Environment rather than exported separately, because the two have
# to be the *same* sky - the one the background draws and the one ambient light is sampled from.
@onready var _sky: ShaderMaterial = _environment.sky.sky_material as ShaderMaterial

## How far overcast or visibility has to drift before the throttled pass is brought forward.
##
## The clock is what update_delay_seconds was chosen for: ten seconds of a sun that crosses the sky in eight
## real hours is nothing. Weather is not on that scale - a shower arriving would step the whole sky in one
## jump at the next pass, ten seconds after it started.
const _WEATHER_BAND := 0.02


static func get_instance() -> Node:
	return (Engine.get_main_loop() as SceneTree).get_first_node_in_group(_GROUP)


func _enter_tree() -> void:
	add_to_group(_GROUP)


func _ready() -> void:
	_clock = ConnectionManager.world_clock
	if _clock == null:
		push_warning("[daynight] no WorldClock; the scene's authored lighting will not change.")

	_weather = ConnectionManager.weather
	if _weather == null:
		push_warning("[daynight] no WeatherState; the sky will stay clear.")

	# Never casts shadows, and that is a decision rather than an oversight: a second shadow-casting
	# directional light doubles the shadow pass for a fill that is a sixth of the sun's brightness. The
	# sun is hidden outright at night, so nothing is paying for a shadow map nobody can see.
	_moon.shadow_enabled = false
	_moon.light_color = moon_colour

	# A third one, and the same reasoning applies twice over: it is on for a tenth of a second at a time.
	_flash_light.shadow_enabled = false
	_flash_light.light_color = lightning_colour
	_flash_light.visible = false

	_bolt = LightningBolt.new()
	_bolt.name = "Bolt"
	_bolt.colour = lightning_colour
	add_child(_bolt)

	_clear_fog_begin = _environment.fog_depth_begin
	_clear_fog_end = _environment.fog_depth_end
	_clear_fog_curve = _environment.fog_depth_curve
	apply_graphics_quality()


## Called on the group by [GraphicsSettings] when the player changes the level.
func apply_graphics_quality() -> void:
	var level := GraphicsSettings.quality()
	_environment.ssao_enabled = level >= GraphicsSettings.Quality.MEDIUM
	_puddles_mirror = level >= GraphicsSettings.Quality.HIGH


func _process(delta: float) -> void:
	if _clock == null or not _clock.IsAnchored():
		return

	var overcast := _overcast()
	var visibility := _visibility()
	_follow_moods()
	_environment.ssr_enabled = _puddles_mirror and _wetness() >= mirror_from_wetness

	_last_updated_since += delta

	if _last_updated_since >= float(update_delay_seconds) \
			or absf(overcast - _applied_overcast) > _WEATHER_BAND \
			or absf(visibility - _applied_visibility) > _WEATHER_BAND \
			or absf(mood_strength - _applied_mood) > _WEATHER_BAND:
		_last_updated_since = 0.0
		_applied_overcast = overcast
		_applied_visibility = visibility
		_applied_mood = mood_strength

		var daylight: float = _clock.Daylight

		# Peaks at 1 exactly where daylight crosses a half - which is the middle of each ramp, and so the
		# moment the sun is on the horizon. One scalar gives both the blend and the sun's own warm cast.
		var twilight: float = (1.0 - absf(2.0 * daylight - 1.0)) * twilight_strength * _twilight_scale()

		_apply_lights(daylight, twilight)
		_apply_sky(daylight, twilight, overcast, visibility)

	# Unthrottled, unlike the rest of the sky: stars are points, and a ten-second step of their turn is a
	# visible jump of a pixel or two.
	_sky.set_shader_parameter("star_rotation", TAU * _clock.HourOfDay / float(_clock.HoursPerDay))

	# Unthrottled for the same reason, scaled up by the horizon: near sunset a ten-second step moves a long
	# shadow's tip by most of a metre and re-lays the shadow map's stretched texels under every edge at once.
	# The shadow map is redrawn every frame either way, so turning the light costs nothing.
	var progress: float = _solar_progress(_clock.HourOfDay)
	_sun.rotation = _light_rotation(_arc_elevation(progress), _arc_azimuth(progress))

	# Unthrottled, and it has to be: a stroke is shorter than one throttled pass, so a flash applied on that
	# beat would be on screen for ten seconds or missed entirely.
	_tick_lightning(delta)


func _apply_lights(daylight: float, twilight: float) -> void:
	var progress: float = _solar_progress(_clock.HourOfDay)

	# The arc the sun would follow if the horizon were not in the way, which both lights are placed off:
	# the moon runs the same arc some hours behind, so deriving it from the raw angle rather than from the
	# sun's own floored rotation is what lets the moon rise while the sun is pinned above the skyline.
	#
	# The arc is pinned to the twilight ramps rather than to the full-day band: the sun crosses zero at
	# the *midpoint* of each ramp, so sunrise happens when the light is half up. That is what makes the
	# orange land at the same moment the sun is on the skyline instead of an hour off it.
	#
	# Elevation straight from the light level would hold the sun at its peak for the whole fourteen-hour
	# day, and a sun that does not move casts shadows that do not move. This is its own curve.
	var elevation: float = _arc_elevation(progress)
	var azimuth: float = _arc_azimuth(progress)

	# Both of these come off one curve - see WeatherLook.Diffusion. A broken deck leaves the sun where it was;
	# only a deck that has closed over dims it, and it softens its shadows in the same breath.
	var dimming := _sun_energy_scale()

	_sun.light_energy = sun_energy * daylight * dimming
	_sun.light_specular = lerpf(1.0, overcast_sun_specular, _diffusion())
	_sun.light_color = _graded(sun_day_colour.lerp(sun_twilight_colour, twilight), &"light_tint")
	_sun.shadow_blur = _sun_shadow_blur()

	# Hidden rather than merely dark. A DirectionalLight3D at zero energy still renders its shadow map,
	# and the whole of full night would be paying for a pass that contributes nothing.
	_sun.visible = daylight > 0.002

	_apply_sun_disc(elevation, azimuth, twilight, dimming)
	_apply_moon(progress, daylight, dimming)


## Places the moon on the sun's arc, trailing it by its phase: beside the sun at new moon, a whole night behind
## it at full moon, so a full moon rises as the sun sets.
##
## Cloud is between the player and both lights, so `dimming` takes the same cut out of each. A moon still
## picking out every hillside through a blizzard is the tell that the weather stopped at the sun.
func _apply_moon(sun_progress: float, daylight: float, dimming: float) -> void:
	var phase: float = _clock.MoonPhase
	var illumination: float = _clock.MoonIllumination

	# Two units of progress are one whole day, see _solar_progress.
	var progress := fposmod(sun_progress - 2.0 * phase, 2.0)
	var elevation: float = _arc_elevation(progress)
	var azimuth: float = _arc_azimuth(progress)

	# Never below the floor, whatever the phase or wherever the moon is: a night lit only by ambient sky is
	# flat (see moon_energy). Above it, a full moon high in the sky is what makes a bright night.
	var above_horizon := smoothstep(-0.1, 0.15, sin(elevation))
	var strength := maxf(moonlight_floor, illumination * above_horizon)

	_moon.rotation = _light_rotation(elevation, azimuth)
	_moon.light_color = _graded(moon_colour, &"light_tint")
	_moon.light_energy = moon_energy * strength * (1.0 - daylight) * dimming
	_moon.visible = daylight < 0.998

	var toward_moon := Basis.from_euler(Vector3(-elevation, azimuth, 0.0)).z
	_sky.set_shader_parameter("moon_direction", toward_moon)

	# A switch rather than a blend: at dusk a full moon is opposite the sun, and halfway between the two is no
	# direction at all. The clouds are dim by then, so the jump does not show.
	if daylight < 0.25:
		_sky.set_shader_parameter("cloud_light_direction", toward_moon)
	else:
		_sky.set_shader_parameter("cloud_light_direction", _sky.get_shader_parameter("sun_direction"))
	_sky.set_shader_parameter("moon_phase", phase)
	_sky.set_shader_parameter("moon_energy", lerpf(night_moon_disc_energy, day_moon_disc_energy, daylight))


## The sun as the sky draws it.
##
## From the arc itself rather than from the light, which stops at min_elevation_degrees: the disc has to set
## even though the shadows must not keep lengthening.
func _apply_sun_disc(elevation: float, azimuth: float, twilight: float, dimming: float) -> void:
	var toward_sun := Basis.from_euler(Vector3(-elevation, azimuth, 0.0)).z

	_sky.set_shader_parameter("sun_direction", toward_sun)
	_sky.set_shader_parameter("sun_colour", _sun.light_color)
	_sky.set_shader_parameter("glow_colour",
		_graded(sun_day_colour.lerp(sun_twilight_colour, maxf(twilight, 0.35)), &"light_tint"))
	_sky.set_shader_parameter("sun_disc_energy", sun_disc_energy * dimming)
	_sky.set_shader_parameter("glow_strength", sun_glow_strength * dimming)


## The elevation of the arc both lights run on, in radians, at a [method _solar_progress] value.
func _arc_elevation(progress: float) -> float:
	return deg_to_rad(peak_elevation_degrees) * sin(PI * progress)


## The bearing of the arc both lights run on, in radians, at a [method _solar_progress] value.
func _arc_azimuth(progress: float) -> float:
	return deg_to_rad(base_azimuth_degrees + (progress - 0.5) * sweep_degrees)


## A bearing and an elevation as an Euler rotation for a light pointing along its own -Z, with the
## elevation held at or above min_elevation_degrees.
##
## The floor is applied here rather than to the arc so that the arc stays the honest astronomy and this
## stays the one place either light is placed. A light whose turn is past the floor simply stops
## descending; nothing else about the hour it represents changes.
func _light_rotation(elevation: float, azimuth: float) -> Vector3:
	return Vector3(-maxf(elevation, deg_to_rad(min_elevation_degrees)), azimuth, 0.0)


## How far through its arc the sun is: 0 at sunrise, 0.5 at solar noon, 1 at sunset, and on to 2 at the
## next sunrise.
##
## Two arcs and not one, which is the whole subtlety here. The day is fourteen hours between the horizon
## crossings and the night is ten, so running the night on the day's scale leaves the sun at its nadir at
## the moment it should be rising - and then snapping to the horizon as the branch changes. Each half
## therefore gets its own denominator, which makes the sine continuous across both crossings.
##
## Past 1 the sine is negative, putting the sun below the horizon, which is where the moon's mirrored
## rotation wants it.
func _solar_progress(hour_of_day: float) -> float:
	var sunrise: float = _clock.SunriseHour
	var sunset: float = _clock.SunsetHour
	var hours_per_day: float = _clock.HoursPerDay

	if hour_of_day >= sunrise and hour_of_day < sunset:
		return (hour_of_day - sunrise) / (sunset - sunrise)

	# Before sunrise is the tail of the previous night, so it counts on from that night's sunset rather
	# than restarting - otherwise the moon would cross the sky twice between dusk and dawn.
	var hour: float = hour_of_day + hours_per_day if hour_of_day < sunrise else hour_of_day
	var night_hours: float = hours_per_day - (sunset - sunrise)

	return 1.0 + (hour - sunset) / night_hours


func _apply_sky(daylight: float, twilight: float, overcast: float, visibility: float) -> void:
	_sky.set_shader_parameter("zenith_colour", _graded(_weathered(
		sky_top_night, sky_top_day, sky_top_twilight, overcast_sky_top, overcast, daylight, twilight),
		&"sky_tint"))
	_sky.set_shader_parameter("horizon_colour", _graded(_weathered(
		sky_horizon_night, sky_horizon_day, sky_horizon_twilight, overcast_sky_horizon,
		overcast, daylight, twilight), &"horizon_tint"))
	_sky.set_shader_parameter("ground_colour", _graded(_weathered(
		ground_night, ground_day, ground_twilight, overcast_ground, overcast, daylight, twilight),
		&"fog_tint"))

	# Fog is the loudest of the three. It is drawn over everything at distance, so a fog still lit for
	# midday is a pale band along the horizon of a night scene - which reads as the night not having
	# applied rather than as one setting having been missed.
	# Kinds whose air has a colour of its own tint the fog on top of the hour and the cloud. Applied last so
	# it survives them both: a sandstorm at dusk is sand-coloured, not orange, because what is between the
	# player and the horizon is sand rather than sky.
	_base_fog_colour = _graded(_weathered(
		fog_night, fog_day, fog_twilight, overcast_fog, overcast, daylight, twilight).lerp(
			_haze_colour(), _haze_tint()), &"fog_tint")
	_colour_air(_base_fog_colour)

	# The fog does not reach the sky (fog_sky_affect is 0), so the sky draws its own haze band in the same
	# colour. Thicker air hides more of the sky as well as more of the ground.
	_sky.set_shader_parameter("haze_colour", _base_fog_colour)
	_sky.set_shader_parameter("haze_height", lerpf(max_haze_height, clear_haze_height, visibility))
	_sky.set_shader_parameter("star_visibility", pow(1.0 - daylight, 2.0) * (1.0 - overcast))

	# The clouds take their colours from the same day/night/twilight blend as the sky, so a sunset reaches the
	# clouds and a night leaves them dim. Weather does not enter here: how heavy they are is cloud_thickness.
	_sky.set_shader_parameter("cloud_lit_colour", _graded(
		cloud_lit_night.lerp(cloud_lit_day, daylight).lerp(cloud_lit_twilight, twilight), &"cloud_tint"))
	_sky.set_shader_parameter("cloud_shadow_colour", _graded(
		cloud_shadow_night.lerp(cloud_shadow_day, daylight).lerp(cloud_shadow_twilight, twilight), &"cloud_tint"))

	# Rain, fog and snow are all things in the air between the player and the horizon, so they are the same
	# effect at different strengths and all of them belong here rather than in a per-kind branch.
	_environment.fog_depth_begin = lerpf(whiteout_fog_begin, _clear_fog_begin, visibility)
	_environment.fog_depth_end = lerpf(whiteout_fog_end, _clear_fog_end, visibility)
	_environment.fog_depth_curve = lerpf(whiteout_fog_curve, _clear_fog_curve, visibility)


## Lights everything that hangs in the air: the fog, the haze and what falls.
func _colour_air(colour: Color) -> void:
	_environment.fog_light_color = colour
	_precipitation.air_colour = colour
	_haze.air_colour = colour


## Takes the stronger of the mana's and the doomsday's moods here, and lets go of both once neither is felt. A mood
## somebody else set is left alone while neither is.
func _follow_moods() -> void:
	if _weather == null or mana_mood == null:
		return

	var mana: float = _weather.ManaMoodStrength
	var doom: float = _weather.DoomMoodStrength
	var kind: String = _weather.DoomKind
	if doom > mana and kind != "":
		mood = doom_moods.get(kind, doom_mood)
		mood_strength = doom
	elif mana > 0.001 or mood == mana_mood or _is_doom_mood(mood):
		mood = mana_mood
		mood_strength = mana


func _is_doom_mood(candidate: SkyMood) -> bool:
	return candidate == doom_mood or doom_moods.values().has(candidate)


## A colour with the mood's grade applied, using the mood's tint of that name.
##
## Applied last, after weather and hour, because the mood is art direction over the whole sky rather than
## another kind of weather.
func _graded(colour: Color, tint: StringName) -> Color:
	if mood == null or mood_strength <= 0.0:
		return colour

	return mood.grade(colour, mood.get(tint), mood_strength)


## The palette entry for one surface: weather first, then the hour.
##
## The order is the point. Weather acts on the *ends* of the day/night blend - it greys the day and deepens
## the night - and only then does the hour choose between them. Blending toward a grey after the hour had
## chosen would put a midday grey over midnight, which is a sky lit from nowhere.
func _weathered(night: Color, day: Color, twilight: Color, overcast_colour: Color, overcast: float,
		daylight: float, twilight_weight: float) -> Color:
	var clouded_day := day.lerp(overcast_colour, overcast)
	var clouded_night := night.darkened(overcast_night_darkening * overcast)

	return clouded_night.lerp(clouded_day, daylight).lerp(twilight, twilight_weight)


func _tick_lightning(delta: float) -> void:
	if not _is_storming():
		if _flash > 0.0:
			_flash = 0.0
			_show_flash()

		_next_strike = -1.0
		_strikes_left = 0

		return

	if _next_strike < 0.0:
		_schedule_strike()

	_next_strike -= delta
	if _next_strike <= 0.0:
		_strike()

	if _flash > 0.0:
		_flash = maxf(_flash - delta / lightning_decay_seconds, 0.0)
		_show_flash()


func _strike() -> void:
	_flash = 1.0
	_strikes_left -= 1

	# The return stroke lights the channel the first stroke already cut, so only a new bolt moves.
	if _bolt_is_new:
		_bolt_is_new = false
		_place_bolt()

	if _strikes_left > 0:
		# The second stroke of the same bolt, close enough behind to read as one flicker rather than two
		# separate bolts. Nearly every real flash does this and its absence is what makes a single clean
		# pulse look like a light switch.
		_next_strike = randf_range(0.05, 0.15)
	else:
		_schedule_strike()


func _schedule_strike() -> void:
	_next_strike = randf_range(lightning_min_gap_seconds, lightning_max_gap_seconds)
	_strikes_left = 2 if randf() < 0.55 else 1
	_bolt_is_new = true


## A bolt that lands on [param ground], for a story that needs the lightning to strike where it says. Flashes at once,
## whether or not a storm is scheduling bolts of its own.
func strike_at(ground: Vector3) -> void:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return

	_flash = 1.0
	_show_flash()
	var eye := camera.global_position
	ground.y = _ground_y_at(ground, eye.y)
	_bolt_at(ground, eye, true)


## Picks where the next bolt lands, aims the flash from it, and draws its channel when it is close enough to see.
func _place_bolt() -> void:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		_flash_light.rotation = Vector3(deg_to_rad(randf_range(-80.0, -40.0)), randf_range(-PI, PI), 0.0)
		return

	var eye := camera.global_position
	var bearing := randf_range(-PI, PI)
	var distance := randf_range(lightning_min_distance, lightning_max_distance)
	var ground := eye + Vector3(cos(bearing), 0.0, sin(bearing)) * distance
	ground.y = _ground_y_at(ground, eye.y)
	_bolt_at(ground, eye, distance <= lightning_visible_distance)


func _bolt_at(ground: Vector3, eye: Vector3, drawn: bool) -> void:
	var top := ground + Vector3.UP * _bolt.cloud_base_metres
	_flash_light.global_basis = Basis.looking_at(eye - top)

	if drawn:
		_bolt.build(ground, eye)
	else:
		_bolt.clear()

	lightning_struck.emit(ground)


## The terrain height under a strike, or the camera's own height where that ground has not been streamed in.
func _ground_y_at(point: Vector3, fallback: float) -> float:
	var stream: Node = ConnectionManager.chunk_stream
	if stream == null:
		return fallback

	var ground: float = stream.GroundYAt(point.x, point.z, fallback)
	return fallback if is_nan(ground) else ground


func _show_flash() -> void:
	# Squared, so the fall is fast at the top and lingers at the bottom. A linear fade reads as a lamp being
	# turned down rather than as a discharge.
	var energy := _flash * _flash

	_flash_light.visible = energy > 0.002
	_flash_light.light_energy = lightning_energy * energy
	_bolt.set_energy(energy)
	_sky.set_shader_parameter("flash", energy)

	# The air lights up as well as the ground. Without this the flash stops at whatever the fog is drawn
	# over, and a storm at distance flickers only in the near field.
	_colour_air(_base_fog_colour.lerp(lightning_colour, energy * 0.75))


## The weather readings, each with the value that means "no weather" when there is nobody to ask.
##
## Landed in a typed local rather than returned straight out of the ternary: a C# property crosses into
## GDScript as a Variant, and the analyser cannot see that the branch types agree.
func _diffusion() -> float:
	if _weather == null:
		return 0.0

	var value: float = _weather.Diffusion

	return value


func _overcast() -> float:
	if _weather == null:
		return 0.0

	var value: float = _weather.Overcast

	return value


func _visibility() -> float:
	if _weather == null:
		return 1.0

	var value: float = _weather.Visibility

	return value


func _wetness() -> float:
	if _weather == null:
		return 0.0

	var value: float = _weather.Wetness

	return value


func _sun_energy_scale() -> float:
	if _weather == null:
		return 1.0

	var value: float = _weather.SunEnergyScale

	return value


func _sun_shadow_blur() -> float:
	if _weather == null:
		return 1.0

	var value: float = _weather.SunShadowBlur

	return value


func _twilight_scale() -> float:
	if _weather == null:
		return 1.0

	var value: float = _weather.TwilightScale

	return value


func _haze_colour() -> Color:
	if _weather == null:
		return Color.WHITE

	var value: Color = _weather.HazeColour

	return value


func _haze_tint() -> float:
	if _weather == null:
		return 0.0

	var value: float = _weather.HazeTint

	return value


func _is_storming() -> bool:
	if _weather == null:
		return false

	var storming: bool = _weather.HasLightning

	return storming
