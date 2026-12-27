class_name AreaMark extends AreaPart
## The footprint itself, painted onto the ground: a ring in a faintly glowing square.

const _GRASS_SHADER := preload("res://Game/Entity/Visual/EffectVisual/Effects/Area/area_mark_grass.gdshader")
const _MEASURE_AGAIN_METRES := 0.25

## Paints the same mark where grass hides the ground.
@export var over_grass: GeometryInstance3D

var _measured_at := Vector3.INF


func _ready() -> void:
	# The box it is painted within is two metres wide and high, for slopes of up to 45 degrees.
	drawn.scale = Vector3.ONE * width * 0.5
	var on_grass: ShaderMaterial = (look if look != null else drawn.material_override).duplicate()
	on_grass.shader = _GRASS_SHADER
	over_grass.material_override = on_grass
	super()


## An area may drift, and an entity is put in its place only after its visual is there.
func _process(_delta: float) -> void:
	if global_position.distance_to(_measured_at) < _MEASURE_AGAIN_METRES:
		return
	var slope := _slope()
	# The ground may not have arrived yet.
	if not slope.is_finite():
		return
	_measured_at = global_position
	for mark: GeometryInstance3D in [drawn, over_grass]:
		(mark.material_override as ShaderMaterial).set_shader_parameter(&"slope", slope)


func _slope() -> Vector2:
	var reach := width * 0.5
	return Vector2(
		_rise_towards(Vector3.RIGHT * reach) - _rise_towards(Vector3.LEFT * reach),
		_rise_towards(Vector3.BACK * reach) - _rise_towards(Vector3.FORWARD * reach)
	) / width


func _rise_towards(offset: Vector3) -> float:
	var stream: Node = ConnectionManager.chunk_stream
	if stream == null:
		return 0.0
	var at := global_position + offset
	var ground: float = stream.GroundYAt(at.x, at.z, at.y)
	return ground - at.y
