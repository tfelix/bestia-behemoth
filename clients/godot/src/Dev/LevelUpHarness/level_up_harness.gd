extends Node3D
## A stage for tuning the level up effect on a master or a bestia, under the game's own sky and light.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/LevelUpHarness/LevelUpHarness.tscn
## Captured at the given seconds, then quit. The fixed frame rate makes the seconds exact:
##   godot --path clients/godot/src --fixed-fps 60 --disable-vsync --resolution 960x960 \
##     res://Dev/LevelUpHarness/LevelUpHarness.tscn -- --out=DIR --times=0.2,0.5,1.2 \
##     [--hour=1] [--pitch=-40] [--distance=11] [--yaw=0] [--every=2] [--body=1] [--clip=Jog_Fwd]
##     [--bestia=28]
## --every=2 saves every second frame instead of the given times. --body is a proto Body value, --clip what the master
## does meanwhile. --bestia puts that species in the master's place.

const EntityScn := preload("res://Game/Entity/Entity.tscn")

const _EFFECT_SCENE := preload("res://Game/VFX/LevelUp/LevelUpWings.tscn")
const _WARMUP_FRAMES := 30
const _PAUSE_FRAMES := 5
const _LOOP_SECONDS := 4.0
const _LOOK_AT := Vector3(0, 1.5, 0)
const _SHOWN_SECONDS := 3.4
const _REHEARSAL_SPEED := 4.0

var _body: Entity
var _next_loop := 0.0

@onready var _environment: Node = $Environment
@onready var _camera: Camera3D = $Camera
@onready var _panel: Control = $Panel
@onready var _loop: CheckBox = %Loop
@onready var _hour: HSlider = %Hour
@onready var _speed: HSlider = %Speed
@onready var _pitch: HSlider = %Pitch
@onready var _yaw: HSlider = %Yaw
@onready var _distance: HSlider = %Distance


func _ready() -> void:
	# A body under the pointer asks for the game's MouseManager, which is not here.
	get_viewport().physics_object_picking = false
	_body = _spawn_body()
	for slider: HSlider in [_hour, _pitch, _yaw, _distance]:
		slider.value = float(_arg(slider.name.to_lower(), str(slider.value)))
	_set_hour(_hour.value)
	_aim_camera()

	var out_dir := _arg("out", "")
	if out_dir != "":
		_capture(out_dir, _arg("times", "0.2,0.5,1.2").split_floats(","))


func _process(delta: float) -> void:
	if not _loop.button_pressed:
		return
	_next_loop -= delta
	if _next_loop <= 0.0:
		_next_loop = _LOOP_SECONDS
		_play()


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback


func _spawn_body() -> Entity:
	var entity: Entity = EntityScn.instantiate()
	entity.entity_id = 1
	add_child(entity)
	# Nothing here comes from a server, which is what an entity's own process waits for.
	entity.set_process(false)
	entity.visible = true
	var species := int(_arg("bestia", "0"))
	if species > 0:
		_dress_as_bestia(entity, species)
	else:
		_dress_as_master(entity)
	return entity


func _dress_as_bestia(entity: Entity, species: int) -> void:
	var look := VisualComponentSMSG.new()
	look.VisualId = species
	entity.update_visual(look)


func _dress_as_master(entity: Entity) -> void:
	var look := MasterVisualComponentSMSG.new()
	look.Name = "Harness"
	look.HairColor = Color(0.35, 0.2, 0.1)
	look.SkinColor = Color(0.96, 0.8, 0.68)
	look.Hair = 1
	look.Body = int(_arg("body", "0"))
	entity.update_master_visual(look)
	var clip := _arg("clip", "")
	if clip != "":
		var body: MasterBody = entity.find_children("*", "MasterBody", true, false)[0]
		body.anim_player.play(clip)


func _play(speed := 1.0) -> LevelUpFx:
	var effect: LevelUpFx = _EFFECT_SCENE.instantiate()
	effect.speed = speed
	effect.fit(_body.effect_scale(), _body.fx.body_height())
	_body.add_child(effect)
	_body.fx.play(effect.body_look)
	return effect


func _set_hour(hour: float) -> void:
	var info := WorldInfoSMSG.new()
	info.WorldAgeBestiaSeconds = hour * 3600.0
	info.TimeSpeedFactor = 0.0001
	info.HoursPerDay = 24
	info.DaysPerMonth = 30
	info.MonthsPerYear = 4
	info.NightEndHour = 4
	info.DawnEndHour = 6
	info.DuskStartHour = 20
	info.NightStartHour = 22
	ConnectionManager.world_clock.Anchor(info)
	# The environment only re-reads the clock every update_delay_seconds.
	_environment.set("_last_updated_since", 1.0e9)


func _set_speed(speed: float) -> void:
	Engine.time_scale = speed


func _aim_camera() -> void:
	_camera.rotation_degrees = Vector3(_pitch.value, _yaw.value, 0)
	_camera.position = _LOOK_AT + _camera.basis.z * _distance.value


func _capture(out_dir: String, times: PackedFloat64Array) -> void:
	DirAccess.make_dir_recursive_absolute(out_dir)
	_panel.hide()
	_loop.button_pressed = false
	await _wait_frames(_WARMUP_FRAMES)
	# Compiles the shaders, which would tear holes into the captured run.
	await _play(_REHEARSAL_SPEED).tree_exited
	await _wait_frames(_PAUSE_FRAMES)

	seed(1)
	var every := int(_arg("every", "0"))
	var effect := _play()
	var elapsed := 0.0
	var frame := 0
	var next := 0
	while is_instance_valid(effect) and (elapsed < _SHOWN_SECONDS if every > 0 else next < times.size()):
		await RenderingServer.frame_post_draw
		if every > 0 and frame % every == 0:
			_save(out_dir, "f%03d" % (frame / every))
		elif every == 0 and elapsed >= times[next] - 0.001:
			_save(out_dir, "%02d" % next)
			next += 1
		await get_tree().process_frame
		elapsed += get_process_delta_time()
		frame += 1
	get_tree().quit()


func _wait_frames(count: int) -> void:
	for i in count:
		await get_tree().process_frame


func _save(out_dir: String, file: String) -> void:
	get_viewport().get_texture().get_image().save_png(out_dir.path_join(file + ".png"))
