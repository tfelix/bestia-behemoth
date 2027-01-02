class_name PortraitBackdrop extends ColorRect
## Stands behind a master's portrait, and alone in a slot nobody lives in yet.

## Off for a free slot: the glow is grey and fades out before it reaches the edges.
@export var is_lit := true


func _ready() -> void:
	var glow := material as ShaderMaterial
	glow.set_shader_parameter(&"deep", UiStyle.BAR_BG)
	glow.set_shader_parameter(&"raised", UiStyle.ROW_HOVER_BG)
	glow.set_shader_parameter(&"accent", UiStyle.ACCENT if is_lit else GamePalette.current().empty_slot)
	glow.set_shader_parameter(&"edge_fade", 0.0 if is_lit else 1.0)


func scatter_for(slot_index: int) -> void:
	set_instance_shader_parameter(&"scatter", float(slot_index))
