class_name OwnHighlight
extends GroundMarker

## Keeps the body the player drives easy to find when zoomed out: a ring on the ground under it and a dark outline
## around it. Both come in with the distance, and the player picks them with [member ClientSettings.own_highlight].
##
## It runs after everything else has moved this frame, like [MoveMarker], so the ring does not trail the body.

## Bit flags, so a style is asked for its parts.
enum Style { OFF = 0, RING = 1, OUTLINE = 2, RING_AND_OUTLINE = 3 }

## Nothing shows nearer than the first distance, and all of it from the second one on.
const _STARTS_METRES := 18.0
const _FULL_METRES := 30.0

const _RING_METRES := 1.2
const _RING_GROWTH := 0.4
## How far the ring clears a body too wide for it.
const _RING_MARGIN_METRES := 0.2

## Goes over every mesh of the body. Its next pass draws the line. Both come before the water, which covers them.
@export var outline: ShaderMaterial

var _outlined: Array[GeometryInstance3D] = []

@onready var _ring: GroundMark = $Ring


func _ready() -> void:
	process_priority = 1000


func _exit_tree() -> void:
	_draw_outline(null, 0.0)


func _process(_delta: float) -> void:
	var body := _own_body()
	var is_seen := body != null and body.visual() != null and body.visual().is_visible_in_tree()
	var strength := smoothstep(_STARTS_METRES, _FULL_METRES, _view_distance()) if is_seen else 0.0
	var style := SettingsManager.get_instance().own_highlight

	_draw_ring(body, strength if style & Style.RING else 0.0)
	_draw_outline(body, strength if style & Style.OUTLINE else 0.0)


func _draw_ring(body: EntityFx, strength: float) -> void:
	_ring.visible = strength > 0.0
	if not _ring.visible:
		return

	var ground := _on_ground((body.get_parent() as Node3D).global_position)
	_ring.lie_at(ground, _slope_at(ground), _cover_top(ground))
	var around_body := 2.0 * (body.visual().ground_radius() + _RING_MARGIN_METRES)
	var width := maxf(_RING_METRES * _growth(_ring, _RING_GROWTH), around_body)
	_ring.paint(width, GamePalette.current().own_ring, strength)


func _draw_outline(body: EntityFx, strength: float) -> void:
	# A body that is dissolved, as in hiding, has holes the outline would show through.
	var is_drawn := strength > 0.0 and not body.is_dissolved()
	var meshes: Array[GeometryInstance3D] = body.meshes() if is_drawn else ([] as Array[GeometryInstance3D])

	for mesh in _outlined:
		if is_instance_valid(mesh) and mesh not in meshes:
			mesh.material_overlay = null
	for mesh in meshes:
		if mesh not in _outlined:
			mesh.material_overlay = outline
	_outlined = meshes

	(outline.next_pass as ShaderMaterial).set_shader_parameter(&"opacity", strength)


func _own_body() -> EntityFx:
	var entity_manager := EntityManager.get_instance()
	var entity := entity_manager.get_controlled_entity() if entity_manager != null else null
	return entity.fx if entity != null else null


## 0 for a camera that does not follow the player, as in a card match.
func _view_distance() -> float:
	var camera := get_viewport().get_camera_3d()
	return ViewFocus.distance(camera, 0.0) if camera != null else 0.0
