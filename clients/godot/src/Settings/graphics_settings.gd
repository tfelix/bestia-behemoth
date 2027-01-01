class_name GraphicsSettings

## Applies the graphics settings of [ClientSettings]: the quality level and the resolution of the 3D picture.
##
## The project settings and the environment scene are authored as [constant Quality.HIGH]; the lower levels take
## away from that.

## Stored by number in the player's settings, so a new level goes at the end.
enum Quality { LOW, MEDIUM, HIGH }

## The group of the grass field, whose triangle budget follows the quality level.
const GRASS_GROUP := "grass_field"

## Fewer triangles leave more bare ground between the tufts, which shows most when zoomed out.
const _GRASS_TRIANGLES := {
	Quality.LOW: 800_000,
	Quality.MEDIUM: 1_200_000,
	Quality.HIGH: 2_000_000,
}

const _WATER_PATH := "res://Game/World/Shader/water.tres"
## The two searches through the depth buffer the water does per pixel, by the parameter that turns each off at 0.
const _WATER_SEARCHES: Array[StringName] = [&"reflection_strength", &"shore_search_metres"]

## Held so the terrain loads this same material, with the level applied, in every world.
static var _water: ShaderMaterial = null
static var _authored_water: Dictionary[StringName, Variant] = {}


static func quality() -> Quality:
	return clampi(SettingsManager.get_instance().graphics_quality, Quality.LOW, Quality.HIGH) as Quality


## What a client without saved settings starts on. Graphics built into the processor are several times slower than a
## card.
static func quality_for(adapter: RenderingDevice.DeviceType) -> Quality:
	match adapter:
		RenderingDevice.DEVICE_TYPE_INTEGRATED_GPU, RenderingDevice.DEVICE_TYPE_CPU:
			return Quality.LOW
		_:
			return Quality.HIGH


static func apply() -> void:
	var tree := Engine.get_main_loop() as SceneTree
	var level := quality()
	_apply_viewport(tree.root, level)
	_apply_shadows(level)
	_apply_water(level)
	# There is only one in the game, not in the menus.
	tree.call_group("environment", "apply_graphics_quality")
	tree.set_group(GRASS_GROUP, "MaxVisibleTriangles", grass_triangles())


static func grass_triangles() -> int:
	return _GRASS_TRIANGLES[quality()]


static func _apply_viewport(viewport: Viewport, level: Quality) -> void:
	match level:
		Quality.LOW:
			viewport.msaa_3d = Viewport.MSAA_DISABLED
			viewport.screen_space_aa = Viewport.SCREEN_SPACE_AA_SMAA
		_:
			viewport.screen_space_aa = Viewport.SCREEN_SPACE_AA_DISABLED
			viewport.msaa_3d = ProjectSettings.get_setting("rendering/anti_aliasing/quality/msaa_3d")

	var scale := clampf(SettingsManager.get_instance().render_scale, 0.5, 1.0)
	viewport.scaling_3d_scale = scale
	# FSR sharpens what it enlarges, but costs a pass that full resolution has no use for.
	viewport.scaling_3d_mode = Viewport.SCALING_3D_MODE_FSR if scale < 1.0 else Viewport.SCALING_3D_MODE_BILINEAR


static func _apply_shadows(level: Quality) -> void:
	var size: int = ProjectSettings.get_setting("rendering/lights_and_shadows/directional_shadow/size")
	var filter: int = ProjectSettings.get_setting(
		"rendering/lights_and_shadows/directional_shadow/soft_shadow_filter_quality"
	)
	if level == Quality.LOW:
		size /= 2
		filter = RenderingServer.SHADOW_QUALITY_SOFT_VERY_LOW

	var is_16_bit: bool = ProjectSettings.get_setting("rendering/lights_and_shadows/directional_shadow/16_bits")
	RenderingServer.directional_shadow_atlas_set_size(size, is_16_bit)
	RenderingServer.directional_soft_shadow_filter_set_quality(filter)


static func _apply_water(level: Quality) -> void:
	if _water == null:
		_water = load(_WATER_PATH)
		for parameter in _WATER_SEARCHES:
			_authored_water[parameter] = _water.get_shader_parameter(parameter)
	for parameter in _WATER_SEARCHES:
		_water.set_shader_parameter(parameter, 0.0 if level == Quality.LOW else _authored_water[parameter])
