extends OwnHighlight

## [OwnHighlight] around a master on the stage, standing or walking on the spot.

const _MASTER := preload("res://Game/Entity/Visual/MasterVisual/MasterVisual.tscn")
const _ENTITY_FX := preload("res://Game/Entity/Fx/entity_fx.gd")
const _IRON_SWORD_ITEM_ID := 18

## The height of the stage's pond. Ground below it is under water.
var water_level := -INF

var _body: EntityFx = null


func show_master(style: Style) -> void:
	SettingsManager.get_instance().own_highlight = style

	var look := MasterVisualComponentSMSG.new()
	look.Name = "Stage"
	look.Hair = 2
	look.HairColor = Color(0.85, 0.15, 0.45)
	look.SkinColor = Color(0.96, 0.8, 0.68)
	var visual: MasterVisual = _MASTER.instantiate()
	visual.setup_visual(look)
	var host := Node3D.new()
	add_child(host)
	host.add_child(visual)

	var gear := WornGearComponentSMSG.new()
	gear.ItemIds = [_IRON_SWORD_ITEM_ID]
	gear.Slots = [EquipmentSlot.Slot.RIGHT_HAND]
	visual.update_worn_gear(gear)
	visual.update_animation_from_client("idle")
	ConnectionManager.weather.ExposeToWeather(visual, true)

	_body = _ENTITY_FX.new()
	host.add_child(_body)
	_body.bind(visual)


func stand_at(ground: Vector3) -> void:
	(_body.get_parent() as Node3D).global_position = ground


func _own_body() -> EntityFx:
	return _body


func _view_distance() -> float:
	return get_viewport().get_camera_3d().global_position.distance_to((_body.get_parent() as Node3D).global_position)


func _ground_y(at: Vector3) -> float:
	var over := at + Vector3.UP * 50.0
	var query := PhysicsRayQueryParameters3D.create(over, over + Vector3.DOWN * 100.0)
	query.collide_with_areas = false
	var hit := get_world_3d().direct_space_state.intersect_ray(query)
	return hit["position"].y if not hit.is_empty() else at.y


func _cover_top(ground: Vector3) -> float:
	return water_level if ground.y < water_level else NAN
