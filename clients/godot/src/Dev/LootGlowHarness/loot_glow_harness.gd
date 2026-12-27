extends Node3D
## A stage for the glow of drops under the game's own sky: one drop per item tier in front, and behind them an
## enchanted one, one held for this player and one held for others.
##
## Interactive:
##   godot --path clients/godot/src res://Dev/LootGlowHarness/LootGlowHarness.tscn
## One picture, then quit:
##   godot --path clients/godot/src --resolution 1280x640 res://Dev/LootGlowHarness/LootGlowHarness.tscn -- \
##     --out=FILE [--hour=12] [--pitch=-35] [--distance=10]

const EntityScn := preload("res://Game/Entity/Entity.tscn")

const _LEVEL_PER_TIER: Array[int] = [1, 30, 60, 90, 110]
const _ITEM_PER_TIER: Array[int] = [1, 18, 20, 51, 100]
const _GAP := 1.8
const _BACK_ROW := Vector3(0, 0, -2.6)
const _WARMUP_FRAMES := 120
const _MY_ACCOUNT_ID := 1
const _OTHER_ACCOUNT_ID := 2

@onready var _environment: Node = $Environment
@onready var _camera: Camera3D = $Camera


func _ready() -> void:
	# A drop under the cursor asks for the MouseManager, which only the game has.
	get_viewport().physics_object_picking = false
	_set_hour(float(_arg("hour", "12")))
	_camera.rotation_degrees = Vector3(float(_arg("pitch", "-35")), 0, 0)
	_camera.position = _BACK_ROW / 2.0 + Vector3(0, 0.6, 0) + _camera.basis.z * float(_arg("distance", "10"))

	for tier in _LEVEL_PER_TIER.size():
		_drop(_ITEM_PER_TIER[tier], _LEVEL_PER_TIER[tier], Vector3((tier - 2) * _GAP, 0, 0))

	var enchantments := ItemEnchantmentsComponentSMSG.new()
	enchantments.EnchantmentIds = [1]
	enchantments.RemainingSeconds = [20.0]
	enchantments.TotalSeconds = [30.0]
	_drop(18, 30, _BACK_ROW + Vector3(-_GAP, 0, 0)).update_item_enchantments(enchantments)

	ConnectionManager.session.account_id = _MY_ACCOUNT_ID
	_drop(20, 60, _BACK_ROW).update_loot_claim(_claim_of(_MY_ACCOUNT_ID))
	_drop(20, 60, _BACK_ROW + Vector3(_GAP, 0, 0)).update_loot_claim(_claim_of(_OTHER_ACCOUNT_ID))

	var out := _arg("out", "")
	if out != "":
		_capture(out)


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback


func _drop(item_id: int, item_level: int, at: Vector3) -> Entity:
	var drop: Entity = EntityScn.instantiate()
	add_child(drop)
	# Nothing here comes from a server, which is what an entity's own process waits for.
	drop.set_process(false)
	drop.position = at
	drop.visible = true

	var look := VisualComponentSMSG.new()
	look.Kind = VisualKind.ITEM
	look.VisualId = item_id
	look.ItemLevel = item_level
	drop.update_visual(look)
	return drop


func _claim_of(account_id: int) -> LootClaimComponentSMSG:
	var claim := LootClaimComponentSMSG.new()
	claim.HolderAccountIds = [account_id]
	return claim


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


func _capture(file: String) -> void:
	for i in _WARMUP_FRAMES:
		await get_tree().process_frame
	await RenderingServer.frame_post_draw
	get_viewport().get_texture().get_image().save_png(file)
	get_tree().quit()
