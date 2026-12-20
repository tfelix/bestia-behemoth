extends Node3D

## Rain, snow and blown dust, falling around the camera and leaning into the wind.
##
## Three [GPUParticles3D] emitters, of which at most one is ever running - a sky does one thing at a time, and
## [code]WeatherLookTest[/code] holds it to that. A fourth, the mana motes, is not weather falling but light
## drifting where the mana is thick, so it may run beside any of them. They are built here rather than authored into the scene
## because their meshes and textures are generated too, so there would be nothing in the scene to look at.
##
## [b]The emitters follow the camera and are never parented to it.[/b] The camera is a child of the owned
## entity and is freed with it on logout, and [code]camera_follow.gd[/code] lerps it behind its own pivot, so
## anything hanging off it would inherit both the lifetime and the lag. They track
## [method Viewport.get_camera_3d] instead, with [member GPUParticles3D.local_coords] off so that moving the
## emitter does not drag the drops already in the air along with it.
##
## Wind enters in exactly one place: it tilts [member ParticleProcessMaterial.direction] away from straight
## down. Everything else follows - the field drifts because that is where the drops are going, and the rain
## streaks lean because [code]rain_streak.gdshader[/code] is handed the same unit vector and lays every quad
## along it. Snow and dust are round dots and have nothing to lean.
##
## [b]The streaks are not oriented from their own velocity, and that is the point.[/b]
## [constant GPUParticles3D.TRANSFORM_ALIGN_Z_BILLBOARD_Y_TO_VELOCITY] does exactly that and falls apart on a
## steeply pitched camera, where the fall direction and the view direction very nearly coincide - see the
## shader for the arithmetic. Pointing the whole field with one uniform instead is what keeps it leaning with
## the wind from every angle, and what lets a drop coming at the camera foreshorten instead of spin.

## How far above the camera each kind appears, in metres, and how long it then has to live.
##
## [b]Paired, and they have to be read together.[/b] Lifetime times fall speed is how far a particle actually
## gets, so between them these decide whether anything reaches the ground: snow at 1.4 m/s given a rain-sized
## lifetime falls four metres and then hangs in the air above the player forever.
##
## Kept short as well as sufficient. A particle lives in world space, so a long-lived one is still where it
## was when the player walked away from it - and the field thins out ahead of anyone moving.
##
## The lifetimes are a ceiling rather than a setting: [method _drive] shortens them further whenever the wind
## would otherwise carry a particle clean out of the box before it died.
@export_range(2, 60, 1) var rain_spawn_height: float = 20.0
@export_range(-20, 60, 1) var snow_spawn_height: float = 4.0
@export_range(-20, 60, 1) var dust_spawn_height: float = 2.0

@export_range(0.3, 30, 0.1) var rain_lifetime: float = 2.4
@export_range(0.3, 30, 0.1) var snow_lifetime: float = 8.0
@export_range(0.3, 30, 0.1) var dust_lifetime: float = 3.0

## Half-width of the spawn box, in metres.
##
## Wide enough to cover the ground in frame at full zoom-out, and no wider. Every extra metre spreads the
## same particle budget over more volume, and the ones that land outside the view are paid for and never
## seen - which is what a field that looks like drizzle in a downpour turns out to be.
@export_range(10, 120, 1) var spawn_radius: float = 32.0

## Metres per second straight down, before the wind tips it over.
@export_range(1, 40, 0.5) var rain_fall_speed: float = 17.0

@export_range(0.2, 10, 0.1) var snow_fall_speed: float = 2.0

@export_range(0, 5, 0.1) var dust_fall_speed: float = 0.4

## How much of the reported wind each kind actually carries sideways.
##
## Rain is heavy and reaches terminal velocity quickly, so it very nearly goes where the air goes. Snow has
## far more drag per gram and gets carried further than the wind that is pushing it; dust further still,
## which is most of why a sandstorm reads as horizontal.
@export_range(0, 3, 0.05) var rain_wind_factor: float = 0.9

@export_range(0, 4, 0.05) var snow_wind_factor: float = 1.4

@export_range(0, 6, 0.05) var dust_wind_factor: float = 2.2

## Particles in the air at the heaviest of each. Scaled down from here by
## [member GPUParticles3D.amount_ratio], which - unlike [member GPUParticles3D.amount] - does not reallocate
## the buffer and restart the system.
@export_range(100, 8000, 100) var rain_drops: int = 2400

@export_range(100, 8000, 100) var snow_flakes: int = 2200

@export_range(100, 8000, 100) var dust_motes: int = 3600

## Sizes are set where the emitters are built, and are all generously larger than life - a real snowflake at
## thirty metres is well under a pixel, so a physically sized field renders as an empty sky that the profiler
## nevertheless charges for.
@export var rain_colour: Color = Color(0.70, 0.77, 0.88, 0.40)

@export var snow_colour: Color = Color(0.96, 0.97, 1.0, 0.85)

@export var dust_colour: Color = Color(0.76, 0.63, 0.42, 0.30)

@export_group("Mana motes")

## Motes of light where the mana is thick, see [code]ManaLook[/code]. They rise slowly and glow, so they show
## at night; by day a little of them is left, enough to notice in a mana storm.
@export_range(50, 4000, 50) var mote_count: int = 600
@export var mote_colour: Color = Color(0.72, 0.58, 1.0, 0.9)
@export_range(1, 30, 0.5) var mote_lifetime: float = 9.0
@export_range(-0.5, 2, 0.05) var mote_rise_speed: float = 0.3
@export_range(0, 2, 0.05) var mote_wind_factor: float = 0.3
@export_range(-10, 20, 1) var mote_spawn_height: float = 2.0
## Share of the motes left in full daylight.
@export_range(0, 1, 0.05) var mote_daylight_share: float = 0.25

## Splashes kept alive at once; a drop that lands while all are in use simply vanishes.
@export_range(100, 8000, 100) var rain_splashes: int = 1500

@export var splash_colour: Color = Color(0.80, 0.84, 0.90, 0.45)

## Below this rate an emitter is switched off rather than run at a trickle.
const _CUTOFF := 0.02

## How far the wind has to move before the emitters are retuned. Purely to keep a per-frame uniform write off
## the profile; the visual difference below this is nothing.
const _WIND_BAND := 0.15

## The longest simulation a restart is allowed to run up front, in seconds.
##
## Preprocessing is what makes rain starting look like rain that was already falling rather than a curtain
## descending from twenty metres up, but it is simulated in one go on the frame it happens - so the whole of
## a long lifetime would arrive as a hitch. Past this the field fills in over its first few seconds instead,
## which the rate ramping up hides anyway.
const _MAX_PREPROCESS := 4.0

## The shader that lays a rain quad along the wind - see the note on alignment above.
##
## Preloaded rather than looked up, so a rename that misses this file is a script that will not compile rather
## than a storm with no rain in it. Nothing else here is loaded at all: the meshes and textures are generated.
const _STREAK_SHADER := preload("res://Game/Environment/Precipitation/rain_streak.gdshader")

var _weather: Node = null

var _rain: GPUParticles3D = null
var _snow: GPUParticles3D = null
var _dust: GPUParticles3D = null
var _motes: GPUParticles3D = null
var _clock: Node = null
var _splash: GPUParticles3D = null

## What rain and snow land on: a height map of the ground, roofs and trees, re-rendered from above as the
## camera moves. Shown only while something falls, because rendering it costs a depth pass.
var _ground := GPUParticlesCollisionHeightField3D.new()

## Rain's own material, kept because [method _drive] writes the wind into it.
var _rain_streak: ShaderMaterial = null

var _last_wind := Vector3(9999.0, 0.0, 0.0)


func _ready() -> void:
	_weather = ConnectionManager.weather
	if _weather == null:
		push_warning("[precipitation] no WeatherState; nothing will fall.")

	_clock = ConnectionManager.world_clock

	var soft_dot := _build_dot_texture()

	# The box heights are what separate the two shapes of weather, and the camera pitch is why.
	#
	# Rain falls seventeen metres a second, so a thin sheet twenty metres up sweeps the whole downward-looking
	# view cone within its life. Snow and dust do not: at two metres a second a flake born overhead is still
	# level with the camera when it dies, and the camera looks *down* - so the entire field lives above the
	# frame. Both get a tall box centred near the camera instead, and are in the view from the moment they
	# exist rather than having to fall into it.
	#
	# Rain is also the one kind whose transform is left alone - `TRANSFORM_ALIGN_DISABLED` - because its
	# shader builds the whole orientation itself and wants a particle basis that is nothing but a uniform
	# scale to build it on.
	_rain_streak = _build_streak_material(rain_colour)

	_rain = _build_emitter("Rain", rain_drops, rain_lifetime, _rain_streak,
		Vector2(0.035, 0.7), 2.0, GPUParticles3D.TRANSFORM_ALIGN_DISABLED)

	_snow = _build_emitter("Snow", snow_flakes, snow_lifetime, _build_dot_material(snow_colour, soft_dot),
		Vector2(0.26, 0.26), 30.0, GPUParticles3D.TRANSFORM_ALIGN_Z_BILLBOARD)

	_dust = _build_emitter("Dust", dust_motes, dust_lifetime, _build_dot_material(dust_colour, soft_dot),
		Vector2(0.38, 0.38), 16.0, GPUParticles3D.TRANSFORM_ALIGN_Z_BILLBOARD)

	# Snow tumbles as it comes down; rain does not, and dust is too small to read as anything but a haze.
	var snow_process := _snow.process_material as ParticleProcessMaterial
	snow_process.angle_min = -180.0
	snow_process.angle_max = 180.0
	snow_process.angular_velocity_min = -40.0
	snow_process.angular_velocity_max = 40.0
	_turbulence(snow_process, 1.6, 0.18)

	_turbulence(_dust.process_material as ParticleProcessMaterial, 4.0, 0.30)

	var mote_material := _build_dot_material(mote_colour, soft_dot)
	# Added onto what is behind them, so they read as light and not as specks.
	mote_material.blend_mode = BaseMaterial3D.BLEND_MODE_ADD
	_motes = _build_emitter("Motes", mote_count, mote_lifetime, mote_material,
		Vector2(0.12, 0.12), 12.0, GPUParticles3D.TRANSFORM_ALIGN_Z_BILLBOARD)
	_turbulence(_motes.process_material as ParticleProcessMaterial, 0.8, 0.12)

	# Dust blows through anything; rain and snow stop where they land, so neither falls through a roof.
	_ground.size = Vector3(spawn_radius * 2.0, 120.0, spawn_radius * 2.0)
	_ground.resolution = GPUParticlesCollisionHeightField3D.RESOLUTION_512
	_ground.update_mode = GPUParticlesCollisionHeightField3D.UPDATE_MODE_WHEN_MOVED
	_ground.follow_camera_enabled = true
	_ground.visible = false
	add_child(_ground)

	(_snow.process_material as ParticleProcessMaterial).collision_mode = \
		ParticleProcessMaterial.COLLISION_HIDE_ON_CONTACT

	_splash = _build_splash_emitter(soft_dot)
	var rain_process := _rain.process_material as ParticleProcessMaterial
	rain_process.collision_mode = ParticleProcessMaterial.COLLISION_HIDE_ON_CONTACT
	rain_process.sub_emitter_mode = ParticleProcessMaterial.SUB_EMITTER_AT_COLLISION
	rain_process.sub_emitter_amount_at_collision = 1
	_rain.sub_emitter = _rain.get_path_to(_splash)


func _process(_delta: float) -> void:
	if _weather == null:
		return

	var camera := get_viewport().get_camera_3d()
	if camera == null:
		_rain.emitting = false
		_snow.emitting = false
		_dust.emitting = false
		_motes.emitting = false
		return

	var wind: Vector3 = _weather.Wind
	var retune := wind.distance_to(_last_wind) > _WIND_BAND
	if retune:
		_last_wind = wind

	# Landed in typed locals first: a C# property crosses into GDScript as a Variant, and passing one
	# straight into a typed parameter hides its type from the analyser at the call site.
	var rain_rate: float = _weather.RainRate
	var snow_rate: float = _weather.SnowRate
	var dust_rate: float = _weather.DustRate

	_drive(_rain, rain_rate, wind, rain_fall_speed, rain_wind_factor, rain_spawn_height, rain_lifetime,
		camera, retune, _rain_streak)
	_drive(_snow, snow_rate, wind, snow_fall_speed, snow_wind_factor, snow_spawn_height, snow_lifetime,
		camera, retune)
	_drive(_dust, dust_rate, wind, dust_fall_speed, dust_wind_factor, dust_spawn_height, dust_lifetime,
		camera, retune)

	var mote_rate: float = _weather.MoteRate
	_drive(_motes, mote_rate * _darkness(), wind, -mote_rise_speed, mote_wind_factor, mote_spawn_height,
		mote_lifetime, camera, retune)

	_ground.visible = _rain.emitting or _snow.emitting
	# Its particles live in world space, but its culling box goes with the node.
	_splash.global_position = camera.global_position


## 1 at night, [member mote_daylight_share] in full daylight, eased through dusk and dawn.
func _darkness() -> float:
	if _clock == null:
		return 1.0
	var daylight: float = _clock.Daylight
	return lerpf(1.0, mote_daylight_share, daylight)


## Points one emitter at the wind, positions it over the camera, and sets how much of it is running.
##
## [param streak] is the material to point along with it, for the kind that shows which way it is going.
func _drive(emitter: GPUParticles3D, rate: float, wind: Vector3, fall_speed: float, wind_factor: float,
		spawn_height: float, base_lifetime: float, camera: Camera3D, retune: bool,
		streak: ShaderMaterial = null) -> void:
	if rate < _CUTOFF:
		emitter.emitting = false
		return

	var travel := Vector3(wind.x * wind_factor, -fall_speed, wind.z * wind_factor)
	var speed := travel.length()

	# Cut the life short once a particle would outlive the box it was born in. In a gale a mote of dust does
	# fifty metres a second, so an authored three seconds carries it a hundred and fifty - and the field
	# becomes a long thin streak that the camera is somewhere in the middle of, if it is in it at all.
	var span := spawn_radius * 2.0 + absf(spawn_height)
	var lifetime := clampf(span / speed, 0.4, base_lifetime)

	emitter.lifetime = lifetime

	# Upwind of the camera by half of what a particle covers in its life, so the field ends up centred on the
	# player rather than blowing off downwind of them. Straight overhead when there is no wind, which falls
	# out of the same sum rather than needing a case of its own.
	#
	# Capped even so. The two together are what keep the box over the player: the shortened lifetime stops it
	# wanting to be far away, and this stops it getting there when the sum still says it should.
	var lead := Vector3(travel.x, 0.0, travel.z) * lifetime * 0.5
	lead = lead.limit_length(spawn_radius * 0.8)

	emitter.global_position = camera.global_position + Vector3(0.0, spawn_height, 0.0) - lead

	if retune or not emitter.emitting:
		var heading := travel / speed

		var process := emitter.process_material as ParticleProcessMaterial
		process.direction = heading
		process.initial_velocity_min = speed
		process.initial_velocity_max = speed

		# Written in the same breath as the direction above, and out of the same local, so the streak cannot
		# end up pointing anywhere but where the drop is actually going.
		if streak != null:
			streak.set_shader_parameter("rain_direction", heading)

	# amount_ratio and not amount: the latter reallocates the buffer and restarts the system, which would
	# empty the sky and refill it from the top every time a WeatherSMSG arrived.
	emitter.amount_ratio = clampf(rate, 0.0, 1.0)

	# Assigning emitting = true restarts the system, so it is only ever assigned when it was false. Without
	# the guard the field would reset every frame and nothing would appear to fall at all.
	if not emitter.emitting:
		emitter.emitting = true


func _build_emitter(node_name: String, amount: int, lifetime: float, material: Material,
		quad: Vector2, box_height: float, align: GPUParticles3D.TransformAlign) -> GPUParticles3D:
	var mesh := QuadMesh.new()
	mesh.size = quad

	var process := ParticleProcessMaterial.new()
	process.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_BOX
	process.emission_box_extents = Vector3(spawn_radius, box_height * 0.5, spawn_radius)

	# Straight-line travel at terminal velocity, so gravity has nothing left to do. Acceleration would make
	# each streak steepen over its own length, which is not what falling rain looks like - and it is also
	# what would stop the velocity alignment below producing one consistent angle across the field.
	process.gravity = Vector3.ZERO
	process.spread = 3.0
	process.scale_min = 0.7
	process.scale_max = 1.3
	process.color_ramp = _build_fade_ramp()

	var emitter := GPUParticles3D.new()
	emitter.name = node_name
	emitter.amount = amount
	emitter.lifetime = lifetime
	emitter.transform_align = align
	emitter.draw_pass_1 = mesh
	emitter.material_override = material
	emitter.process_material = process
	emitter.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	emitter.emitting = false

	# World space: the emitter chases the camera every frame, and without this every drop already falling
	# would be dragged along with it.
	emitter.local_coords = false

	emitter.preprocess = minf(lifetime * 0.9, _MAX_PREPROCESS)

	# At the frame rate rather than the default thirty: rain crosses the screen fast enough for a fixed step
	# to read as strobing.
	emitter.fixed_fps = 0

	# Culling is against this box, in the emitter's own space - and with local_coords off the particles have
	# left that space entirely. The default would fit a box to an emitter that never moves relative to
	# itself, and cull the whole field the moment the camera looked away from its centre.
	emitter.visibility_aabb = AABB(
		Vector3(-spawn_radius * 2.0, -lifetime * 40.0, -spawn_radius * 2.0),
		Vector3(spawn_radius * 4.0, lifetime * 80.0, spawn_radius * 4.0))

	add_child(emitter)

	return emitter


## A spray of droplets where a raindrop lands. Spawned only by the rain's collisions, never on its own.
func _build_splash_emitter(dot: Texture2D) -> GPUParticles3D:
	var mesh := QuadMesh.new()
	mesh.size = Vector2(0.05, 0.05)

	var process := ParticleProcessMaterial.new()
	process.direction = Vector3.UP
	process.spread = 55.0
	process.initial_velocity_min = 0.8
	process.initial_velocity_max = 1.8
	process.gravity = Vector3(0.0, -9.8, 0.0)
	process.scale_min = 0.6
	process.scale_max = 1.4
	process.color_ramp = _build_fade_ramp()

	var splash := GPUParticles3D.new()
	splash.name = "Splash"
	splash.amount = rain_splashes
	splash.lifetime = 0.3
	splash.transform_align = GPUParticles3D.TRANSFORM_ALIGN_Z_BILLBOARD
	splash.draw_pass_1 = mesh
	splash.material_override = _build_dot_material(splash_colour, dot)
	splash.process_material = process
	splash.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	splash.local_coords = false

	# Spawned only by the rain's collisions. Left at the default it would emit on its own, from the camera
	# (it is pinned there every frame), as a wash of unshaded dots right against the lens in any weather.
	splash.emitting = false
	splash.fixed_fps = 0
	splash.visibility_aabb = AABB(Vector3(-spawn_radius * 2.0, -60.0, -spawn_radius * 2.0),
		Vector3(spawn_radius * 4.0, 120.0, spawn_radius * 4.0))
	add_child(splash)

	return splash


## A flat camera-facing dot, for the kinds that have no direction to show.
func _build_dot_material(colour: Color, texture: Texture2D) -> StandardMaterial3D:
	var material := StandardMaterial3D.new()
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	material.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	material.albedo_color = colour
	material.albedo_texture = texture
	material.cull_mode = BaseMaterial3D.CULL_DISABLED
	material.vertex_color_use_as_albedo = true
	material.disable_receive_shadows = true

	return material


## Rain's streak material, which orients itself - see [code]rain_streak.gdshader[/code].
func _build_streak_material(colour: Color) -> ShaderMaterial:
	var material := ShaderMaterial.new()
	material.shader = _STREAK_SHADER
	material.set_shader_parameter("tint", colour)

	return material


func _turbulence(process: ParticleProcessMaterial, strength: float, noise_scale: float) -> void:
	process.turbulence_enabled = true
	process.turbulence_noise_strength = strength
	process.turbulence_noise_scale = noise_scale
	process.turbulence_noise_speed = Vector3(0.3, 0.2, 0.3)


## Fades a particle out over the last of its life.
##
## Doing the work of ground collision without any: nothing stops a drop at the terrain, so without this they
## would sink through it at full opacity and be visible from underneath. Fading means the ones that get that
## far are already gone.
func _build_fade_ramp() -> GradientTexture1D:
	var gradient := Gradient.new()
	gradient.offsets = PackedFloat32Array([0.0, 0.08, 0.72, 1.0])
	gradient.colors = PackedColorArray([
		Color(1.0, 1.0, 1.0, 0.0),
		Color(1.0, 1.0, 1.0, 1.0),
		Color(1.0, 1.0, 1.0, 1.0),
		Color(1.0, 1.0, 1.0, 0.0)])

	var ramp := GradientTexture1D.new()
	ramp.gradient = gradient

	return ramp


## A soft round dot, so a flake is a flake and not a square.
func _build_dot_texture() -> GradientTexture2D:
	var gradient := Gradient.new()
	gradient.offsets = PackedFloat32Array([0.0, 0.55, 1.0])
	gradient.colors = PackedColorArray([
		Color(1.0, 1.0, 1.0, 1.0),
		Color(1.0, 1.0, 1.0, 0.9),
		Color(1.0, 1.0, 1.0, 0.0)])

	var texture := GradientTexture2D.new()
	texture.gradient = gradient
	texture.fill = GradientTexture2D.FILL_RADIAL
	texture.fill_from = Vector2(0.5, 0.5)
	texture.fill_to = Vector2(1.0, 0.5)
	texture.width = 64
	texture.height = 64

	return texture
