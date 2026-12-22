extends Node3D
## A stage for tuning [ExplosionFx] under the game's own sky and light, with a master beside it for scale.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/ExplosionHarness/ExplosionHarness.tscn
## One explosion captured at the given seconds, then quit. The fixed frame rate makes the seconds exact:
##   godot --path clients/godot/src --fixed-fps 60 --disable-vsync res://Dev/ExplosionHarness/ExplosionHarness.tscn \
##     -- --out=DIR --times=0.03,0.12,0.3 [--hour=1] [--pitch=-35] [--distance=20] [--size=2] [--speed=0.25] [--seed=7]

const ExplosionScn := preload("res://Game/VFX/Explosion/ExplosionFx.tscn")
const MasterVisualScn := preload("res://Game/Entity/Visual/MasterVisual/MasterVisual.tscn")

const _WARMUP_FRAMES := 60
const _LOOP_PAUSE_SECONDS := 0.5
const _LOOK_AT := Vector3(0, 1.3, 0)

var _burning := 0

@onready var _environment: Node = $Environment
@onready var _camera: Camera3D = $Camera
@onready var _panel: Control = $Panel
@onready var _loop: CheckBox = %Loop
@onready var _hour: HSlider = %Hour
@onready var _size: HSlider = %Size
@onready var _speed: HSlider = %Speed
@onready var _pitch: HSlider = %Pitch
@onready var _distance: HSlider = %Distance


func _ready() -> void:
	_spawn_body()
	_hour.value = float(_arg("hour", str(_hour.value)))
	_pitch.value = float(_arg("pitch", str(_pitch.value)))
	_distance.value = float(_arg("distance", str(_distance.value)))
	_size.value = float(_arg("size", str(_size.value)))
	_speed.value = float(_arg("speed", str(_speed.value)))
	_set_hour(_hour.value)
	_aim_camera()

	var times := _arg("times", "")
	if times == "":
		_detonate()
	else:
		_capture(_arg("out", "user://explosion_harness"), times.split_floats(","))


func _unhandled_key_input(event: InputEvent) -> void:
	if event.is_action_pressed("ui_accept"):
		_detonate()


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback


func _spawn_body() -> void:
	var look := MasterVisualComponentSMSG.new()
	look.Name = "Harness"
	look.HairColor = Color(0.35, 0.2, 0.1)
	look.SkinColor = Color(0.96, 0.8, 0.68)
	look.Hair = 1
	var visual: MasterVisual = MasterVisualScn.instantiate()
	visual.setup_visual(look)
	$Body.add_child(visual)
	visual.update_animation_from_client("idle")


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
	_camera.rotation_degrees = Vector3(_pitch.value, 0, 0)
	_camera.position = _LOOK_AT + _camera.basis.z * _distance.value


func _detonate() -> void:
	var explosion: ExplosionFx = ExplosionScn.instantiate()
	explosion.size = _size.value
	explosion.tree_exited.connect(_on_burnt_out)
	add_child(explosion)
	_burning += 1


func _on_burnt_out() -> void:
	_burning -= 1
	if not is_inside_tree() or not _loop.button_pressed:
		return
	await get_tree().create_timer(_LOOP_PAUSE_SECONDS).timeout
	if _burning == 0:
		_detonate()


func _capture(out_dir: String, times: PackedFloat64Array) -> void:
	DirAccess.make_dir_recursive_absolute(out_dir)
	_panel.hide()
	_loop.button_pressed = false
	for i in _WARMUP_FRAMES:
		await get_tree().process_frame

	seed(int(_arg("seed", "1")))
	_detonate()
	var elapsed := 0.0
	for index in times.size():
		while elapsed < times[index]:
			await get_tree().process_frame
			elapsed += get_process_delta_time()
		await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png(out_dir.path_join("%02d_%.2f.png" % [index, times[index]]))
	get_tree().quit()
