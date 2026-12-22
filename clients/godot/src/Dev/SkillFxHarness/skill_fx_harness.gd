extends Node3D
## A stage for tuning [SkillFx] under the game's own sky and light: a master casts at a bestia five metres away, or a bestia
## does, see --caster.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/SkillFxHarness/SkillFxHarness.tscn
## Skills captured at the given seconds, then quit. The fixed frame rate makes the seconds exact:
##   godot --path clients/godot/src --fixed-fps 60 --disable-vsync --resolution 640x400 \
##     res://Dev/SkillFxHarness/SkillFxHarness.tscn -- --out=DIR --skills=4,87 --times=0.1,0.4,0.8 \
##     [--hour=1] [--pitch=-35] [--distance=11] [--level=5] [--bestia=1] [--caster=46] [--grid=1]
## The ground effects an area entity shows work the same way, by effect id: --areas=4,24 instead of --skills. They end
## after _AREA_SECONDS, and the grid shows the tiles.

const EntityScn := preload("res://Game/Entity/Entity.tscn")

const _WARMUP_FRAMES := 90
const _PAUSE_FRAMES := 20
const _LOOP_SECONDS := 2.5
const _LOOK_AT := Vector3(0, 1.0, 0)
const _CASTER_ID := 1
const _TARGET_ID := 2
const _CASTER_TILE := Vector3(-3, 0, 0)
const _TARGET_TILE := Vector3(2, 0, 0)
const _TARGET_BESTIA_ID := 1
const _AREA_ID := 3
const _AREA_TILE := Vector3(0, 0, 0)
const _AREA_SECONDS := 2.0
const _STRIKES := 4
const _SECONDS_BETWEEN_STRIKES := 0.35
## Skills the server lets hit once per level: the bolts, and what a bestia casts like one.
const _HITS_PER_LEVEL: Array[int] = [4, 87, 88, 89, 2028, 2032, 2038, 2047, 2049]

var _caster: Entity
var _target: Entity
var _skills: Array[AttackResource] = []
var _shown: AttackResource
var _next_loop := 0.0

@onready var _environment: Node = $Environment
@onready var _camera: Camera3D = $Camera
@onready var _panel: Control = $Panel
@onready var _player: SkillFxPlayer = $SkillFxPlayer
@onready var _skill: OptionButton = %Skill
@onready var _loop: CheckBox = %Loop
@onready var _hour: HSlider = %Hour
@onready var _speed: HSlider = %Speed
@onready var _pitch: HSlider = %Pitch
@onready var _distance: HSlider = %Distance


func _ready() -> void:
	_caster = _spawn(_CASTER_ID, _CASTER_TILE)
	if _arg("caster", "") == "":
		var look := MasterVisualComponentSMSG.new()
		look.Name = "Harness"
		look.HairColor = Color(0.35, 0.2, 0.1)
		look.SkinColor = Color(0.96, 0.8, 0.68)
		look.Hair = 1
		_caster.update_master_visual(look)
	else:
		_dress_as_bestia(_caster, int(_arg("caster", "")))
	_target = _spawn(_TARGET_ID, _TARGET_TILE)
	_dress_as_bestia(_target, int(_arg("bestia", str(_TARGET_BESTIA_ID))))

	_hour.value = float(_arg("hour", str(_hour.value)))
	_pitch.value = float(_arg("pitch", str(_pitch.value)))
	_distance.value = float(_arg("distance", str(_distance.value)))
	_set_hour(_hour.value)
	_aim_camera()
	for attack in AttackDB.get_instance().all():
		if attack.fx != null:
			_skills.append(attack)
			_skill.add_item("%d %s" % [attack.skill_id, attack.name], attack.skill_id)

	$Grid.visible = _arg("grid", "") != ""
	var skills := _arg("skills", "")
	var areas := _arg("areas", "")
	if areas != "":
		_capture_areas(_arg("out", "user://skill_fx_harness"), areas.split(","), _arg("times", "0.3,1.5,2.4").split_floats(","))
	elif skills != "":
		_capture(_arg("out", "user://skill_fx_harness"), skills.split(","), _arg("times", "0.1,0.4,0.8").split_floats(","))
	elif not _skills.is_empty():
		_shown = _skills[0]


func _process(delta: float) -> void:
	if _shown == null or not _loop.button_pressed:
		return
	_next_loop -= delta
	if _next_loop <= 0.0:
		_next_loop = _LOOP_SECONDS
		_cast(_shown)


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback


func _spawn(id: int, tile: Vector3) -> Entity:
	var entity: Entity = EntityScn.instantiate()
	entity.entity_id = id
	add_child(entity)
	# Nothing here comes from a server, which is what an entity's own process waits for.
	entity.set_process(false)
	entity.position = TileSpace.tile_centre(tile)
	entity.visible = true
	return entity


func _dress_as_bestia(entity: Entity, bestia_id: int) -> void:
	var body := VisualComponentSMSG.new()
	body.EntityId = entity.entity_id
	body.Kind = VisualKind.BESTIA
	body.VisualId = bestia_id
	entity.update_visual(body)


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


func _pick(index: int) -> void:
	_shown = AttackDB.get_instance().get_attack(_skill.get_item_id(index))
	_next_loop = 0.0


## Everything the server would send for one cast that hits.
func _cast(attack: AttackResource) -> void:
	var is_on_self := attack.target_type == "FRIENDLY" and attack.skill_range <= 0
	var landed_on := _caster if is_on_self else _target
	var is_aimed_at_ground := attack.target_type.ends_with("GROUND")
	_player.play(_message(attack, landed_on, is_aimed_at_ground, _tile_of(landed_on)), _caster, null if is_aimed_at_ground else landed_on)

	var seconds := _player.seconds_until_landed(_CASTER_ID, attack.skill_id)
	if seconds > 0.0:
		await get_tree().create_timer(seconds).timeout
	_player.show_hit(attack.skill_id, _caster, landed_on, _blows_of(attack))
	if attack.fx.strike == null:
		return
	for strike in _STRIKES:
		var beside := Vector3(randi_range(-2, 2), 0, randi_range(-1, 1)) if strike > 0 else Vector3.ZERO
		_player.play(_message(attack, landed_on, true, _tile_of(landed_on) + beside, true), _caster, landed_on)
		await get_tree().create_timer(_SECONDS_BETWEEN_STRIKES).timeout


func _blows_of(attack: AttackResource) -> int:
	return int(_arg("level", "5")) if attack.skill_id in _HITS_PER_LEVEL else 1


func _tile_of(entity: Entity) -> Vector3:
	return _CASTER_TILE if entity == _caster else _TARGET_TILE


func _message(attack: AttackResource, onto: Entity, is_place: bool, at: Vector3, is_strike := false) -> SkillFxSMSG:
	var msg := SkillFxSMSG.new()
	msg.EntityId = _CASTER_ID
	msg.SkillId = attack.skill_id
	msg.TargetEntityId = 0 if is_place else onto.entity_id
	msg.At = at
	msg.IsStrike = is_strike
	msg.SkillLevel = int(_arg("level", "5"))
	return msg


func _capture(out_dir: String, skills: PackedStringArray, times: PackedFloat64Array) -> void:
	DirAccess.make_dir_recursive_absolute(out_dir)
	_panel.hide()
	_loop.button_pressed = false
	for i in _WARMUP_FRAMES:
		await get_tree().process_frame

	for id in skills:
		seed(1)
		_cast(AttackDB.get_instance().get_attack(int(id)))
		var elapsed := 0.0
		for index in times.size():
			while elapsed < times[index]:
				await get_tree().process_frame
				elapsed += get_process_delta_time()
			await RenderingServer.frame_post_draw
			get_viewport().get_texture().get_image().save_png(out_dir.path_join("%s_%02d.png" % [id, index]))
		while _player.get_child_count() > 0:
			await get_tree().process_frame
		for i in _PAUSE_FRAMES:
			await get_tree().process_frame
	get_tree().quit()


func _capture_areas(out_dir: String, areas: PackedStringArray, times: PackedFloat64Array) -> void:
	DirAccess.make_dir_recursive_absolute(out_dir)
	_panel.hide()
	_loop.button_pressed = false
	_target.hide()
	$Grid.show()
	for i in _WARMUP_FRAMES:
		await get_tree().process_frame

	for id in areas:
		seed(1)
		var area := _spawn(_AREA_ID, _AREA_TILE)
		var look := VisualComponentSMSG.new()
		look.EntityId = _AREA_ID
		look.Kind = VisualKind.EFFECT
		look.VisualId = int(id)
		area.update_visual(look)
		var elapsed := 0.0
		for index in times.size():
			while elapsed < times[index]:
				await get_tree().process_frame
				elapsed += get_process_delta_time()
				if elapsed >= _AREA_SECONDS and is_instance_valid(area) and area.name != &"Gone":
					area.name = &"Gone"
					area.vanish(VanishEntitySMSG.new())
			await RenderingServer.frame_post_draw
			get_viewport().get_texture().get_image().save_png(out_dir.path_join("area%s_%02d.png" % [id, index]))
		if is_instance_valid(area):
			area.queue_free()
		for i in _PAUSE_FRAMES:
			await get_tree().process_frame
	get_tree().quit()
