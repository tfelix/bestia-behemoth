class_name AreaPart extends VfxScene
## One thing drawn over the ground of a [LingeringArea].

## Edge of the footprint, in tiles.
@export_range(0.5, 13.0, 0.5) var width := 3.0
## None keeps the material the scene was built with. Keep it local to its scene: the palette writes to it.
@export var look: ShaderMaterial
@export var drawn: GeometryInstance3D


func _ready() -> void:
	if look != null:
		drawn.material_override = look
	super()
