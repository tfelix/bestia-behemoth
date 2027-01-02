class_name PortraitBackdrop extends ColorRect
## Stands behind a master's portrait, and alone in a slot nobody lives in yet.

## Off for a free slot, which glows grey.
@export var is_lit := true


func _ready() -> void:
	var glow := material as ShaderMaterial
	glow.set_shader_parameter(&"colour", UiStyle.ACCENT if is_lit else GamePalette.current().empty_slot)


func scatter_for(slot_index: int) -> void:
	set_instance_shader_parameter(&"scatter", float(slot_index))
