extends Node3D
## Two masters, one digging and one mining, and a master and a bestia that build a workbench, fed the messages the
## server sends. The workbench is done and the digging over at [constant _DONE_AFTER] seconds.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/WorkFxHarness/WorkPosesHarness.tscn
## Captured at the given seconds, then quit:
##   godot --path clients/godot/src --fixed-fps 60 --disable-vsync res://Dev/WorkFxHarness/WorkPosesHarness.tscn \
##     -- --out=DIR --times=0.5,1.0,6.2

const _DIGGER := 1
const _MINER := 2
const _BUILDER := 3
const _BESTIA := 4
const _SITE := 5
const _FELLER := 6

const _PICKAXE := 73
const _HATCHET := 74
const _SHOVEL := 121
const _BLOB := 1
const _WORKBENCH := 7
const _DONE_AFTER := 6.0

@export var entities: EntityManager


func _ready() -> void:
	# No world is streamed here, and without one a body stands on nothing that is drawn.
	ConnectionManager.chunk_stream = null
	_add_master(_DIGGER, Vector3(-5, 0, 0), _SHOVEL)
	_add_master(_MINER, Vector3(-2, 0, 0), _PICKAXE)
	_add_master(_BUILDER, Vector3(2, 0, 1), 0)
	_add_master(_FELLER, Vector3(8, 0, 0), _HATCHET)
	_add(_BESTIA, Vector3(6, 0, 1), VisualKind.BESTIA, _BLOB)
	_add(_SITE, Vector3(4, 0, 1), VisualKind.STRUCTURE, _WORKBENCH)

	_cast(_DIGGER, "digging", Vector3(-4, 0, 1), false)
	_cast(_MINER, "mining", Vector3(-1, 0, 1), false)
	var site := ConstructionComponentSMSG.new()
	site.EntityId = _SITE
	site.TotalSeconds = _DONE_AFTER
	site.RemainingSeconds = _DONE_AFTER
	site.Active = true
	_send(site)
	for builder in [_BUILDER, _BESTIA]:
		_build(builder, false)

	get_tree().create_timer(_DONE_AFTER).timeout.connect(_finish)
	var times := _arg("times", "")
	if times != "":
		_capture(_arg("out", "user://work_poses_harness"), times.split_floats(","))


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback


func _send(msg: EntitySMSG) -> void:
	entities._on_entity_message_received(msg)


func _place(entity_id: int, tile: Vector3) -> void:
	var position_msg := PositionComponent.new()
	position_msg.EntityId = entity_id
	position_msg.Position = tile
	_send(position_msg)


func _add(entity_id: int, tile: Vector3, kind: int, visual_id: int) -> void:
	_place(entity_id, tile)
	var visual := VisualComponentSMSG.new()
	visual.EntityId = entity_id
	visual.Kind = kind
	visual.VisualId = visual_id
	_send(visual)


func _add_master(entity_id: int, tile: Vector3, tool_id: int) -> void:
	_place(entity_id, tile)
	var look := MasterVisualComponentSMSG.new()
	look.EntityId = entity_id
	look.HairColor = Color(0.35, 0.2, 0.1)
	look.SkinColor = Color(0.96, 0.8, 0.68)
	look.Hair = 1
	look.Body = entity_id % 2
	_send(look)
	if tool_id != 0:
		var gear := WornGearComponentSMSG.new()
		gear.EntityId = entity_id
		gear.ItemIds = [tool_id]
		gear.Slots = [EquipmentSlot.Slot.RIGHT_HAND]
		_send(gear)


func _cast(entity_id: int, work: String, spot: Vector3, is_over: bool) -> void:
	var cast := CastingComponentSMSG.new()
	cast.EntityId = entity_id
	cast.TotalSeconds = _DONE_AFTER
	cast.RemainingSeconds = _DONE_AFTER
	cast.Work = work
	cast.TargetPosition = spot
	cast.HasTarget = true
	cast.Removed = is_over
	cast.Completed = is_over
	_send(cast)


func _build(entity_id: int, is_over: bool) -> void:
	var building := BuilderComponentSMSG.new()
	building.EntityId = entity_id
	building.TargetEntityId = _SITE
	building.Removed = is_over
	_send(building)


func _finish() -> void:
	_cast(_DIGGER, "digging", Vector3(-4, 0, 1), true)
	_cast(_MINER, "mining", Vector3(-1, 0, 1), true)
	for builder in [_BUILDER, _BESTIA]:
		_build(builder, true)
	var vanish := VanishEntitySMSG.new()
	vanish.EntityId = _SITE
	_send(vanish)


func _capture(out_dir: String, times: PackedFloat64Array) -> void:
	DirAccess.make_dir_recursive_absolute(out_dir)
	var elapsed := 0.0
	for index in times.size():
		while elapsed < times[index]:
			await get_tree().process_frame
			elapsed += get_process_delta_time()
		await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png(out_dir.path_join("%02d_%.2f.png" % [index, times[index]]))
	get_tree().quit()
