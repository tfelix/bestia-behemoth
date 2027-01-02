extends Node3D
## A stage for the bursts of Game/VFX/WorkFx under the game's own sky, side by side and over and over.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/WorkFxHarness/WorkFxHarness.tscn
## Captured at the given seconds, then quit. The fixed frame rate makes the seconds exact:
##   godot --path clients/godot/src --fixed-fps 60 --disable-vsync res://Dev/WorkFxHarness/WorkFxHarness.tscn \
##     -- --out=DIR --times=0.1,0.3,0.6 [--hour=13]

const _WARMUP_FRAMES := 60
const _REPEAT_SECONDS := 3.0

## Drawn from left to right.
@export var bursts: Array[PackedScene] = []
## One per burst.
@export var tints: Array[Color] = []
@export var spacing_metres := 2.2

@onready var _environment: Node = $Environment


func _ready() -> void:
	_set_hour(float(_arg("hour", "13")))
	var times := _arg("times", "")
	if times == "":
		while is_inside_tree():
			_play_all()
			await get_tree().create_timer(_REPEAT_SECONDS).timeout
	else:
		_capture(_arg("out", "user://work_fx_harness"), times.split_floats(","))


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback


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


func _play_all() -> void:
	for index in bursts.size():
		var burst: WorkBurst = bursts[index].instantiate()
		burst.tint = tints[index]
		burst.position = Vector3((index - (bursts.size() - 1) * 0.5) * spacing_metres, 1.0, 0.0)
		add_child(burst)


func _capture(out_dir: String, times: PackedFloat64Array) -> void:
	DirAccess.make_dir_recursive_absolute(out_dir)
	for i in _WARMUP_FRAMES:
		await get_tree().process_frame
	_play_all()
	var elapsed := 0.0
	for index in times.size():
		while elapsed < times[index]:
			await get_tree().process_frame
			elapsed += get_process_delta_time()
		await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png(out_dir.path_join("%02d_%.2f.png" % [index, times[index]]))
	get_tree().quit()
