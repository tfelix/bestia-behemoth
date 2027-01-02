class_name PortraitBackdrop extends ColorRect
## Stands behind a master's portrait, and alone in a slot nobody lives in yet.


func _ready() -> void:
	var glow := material as ShaderMaterial
	glow.set_shader_parameter(&"deep", UiStyle.BAR_BG)
	glow.set_shader_parameter(&"raised", UiStyle.ROW_HOVER_BG)
	glow.set_shader_parameter(&"accent", UiStyle.ACCENT)


func scatter_for(slot_index: int) -> void:
	set_instance_shader_parameter(&"scatter", float(slot_index))
