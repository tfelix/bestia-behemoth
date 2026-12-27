class_name LootGlow extends Node3D
## The light a drop gives off. Each tier is a scene inherited from LootGlow.tscn: what all its parts share is set here,
## the rest on the parts themselves.
##
## Only the two highest tiers have a real light: over grass one light costs as much as forty glows.

## The hot middle.
@export var primary_color := Color.WHITE
@export var secondary_color := Color(0.5, 0.5, 0.5)
@export var emission := 2.0
@export_range(0.0, 1.0, 0.01) var hue_variation := 0.01


func _ready() -> void:
	_set_on_parts(&"emission", emission)
	_set_on_parts(&"hue_variation", hue_variation)
	clear_tint()


## Shows [param color] instead of the tier's own colours, until [method clear_tint].
func tint(color: Color) -> void:
	_paint(color.lightened(0.6), color)


func clear_tint() -> void:
	_paint(primary_color, secondary_color)


func _paint(hot: Color, cold: Color) -> void:
	_set_on_parts(&"primary_color", hot)
	_set_on_parts(&"secondary_color", cold)
	for light: OmniLight3D in find_children("*", "OmniLight3D", false):
		light.light_color = cold.lerp(hot, 0.3)


func _set_on_parts(parameter: StringName, value: Variant) -> void:
	for part: GeometryInstance3D in find_children("*", "GeometryInstance3D", false):
		part.set_instance_shader_parameter(parameter, value)
