class_name MasterBody extends Node3D
## One body type's model, and how a master's look and worn gear are drawn on it. [MasterVisual] picks the scene for
## the body and plays the clips.

## The columns of the eye atlas. Its rows are the faces, in proto Face order.
enum Eyes { OPEN, CLOSED }

const _BLINK_SECONDS := 0.12
const _SHORTEST_BLINK_PAUSE_SECONDS := 2.0
const _LONGEST_BLINK_PAUSE_SECONDS := 6.0

## Shared by every master with the same model and colours, so a crowd costs a few materials, not one each.
static var _tinted_materials: Dictionary = {}

@export var anim_player: AnimationPlayer
@export var held_gear: HeldGear
@export var left_hand: Node3D
## The meshes painted with the model's one material, the eyes among them.
@export var skin_meshes: Array[MeshInstance3D]
@export var blink_timer: Timer
## Where a camera with a 50 degree view stands for a picture of the head.
@export var portrait_view: Node3D

## Off for a picture that is rendered once, so it cannot be taken mid-blink.
var blinks := true

var _face_row := 0
var _eyes_closed := false
var _is_mid_blink := false


func _ready() -> void:
	_pause_until_next_blink()


## [param face] and [param _hair] are proto Face and Hairstyle values. Bald is the only hairstyle modelled so far.
func show_look(face: int, _hair: int, hair_color: Color, skin_color: Color) -> void:
	var painted := skin_meshes[0].mesh.surface_get_material(0) as ShaderMaterial
	var face_count := int(painted.get_shader_parameter(&"eye_grid").y)
	if face >= face_count:
		printerr("MasterBody: %s has no face %s, showing the first" % [name, face])
		face = 0
	_face_row = face
	for mesh in skin_meshes:
		mesh.set_surface_override_material(0, _tinted(painted, hair_color, skin_color))
	_show_eyes(Eyes.CLOSED if _eyes_closed else Eyes.OPEN)


## [param _parts] are the parts of the worn items. No armour is modelled for the bodies yet.
func wear(_parts: Array[String], _hide_hair: bool) -> void:
	pass


## Keeps the eyes shut, as on a dead body, until they are opened again.
func set_eyes_closed(closed: bool) -> void:
	_eyes_closed = closed
	if closed:
		blink_timer.stop()
		_show_eyes(Eyes.CLOSED)
	else:
		_pause_until_next_blink()


func _on_blink_timer_timeout() -> void:
	if _is_mid_blink:
		_pause_until_next_blink()
		return
	_is_mid_blink = true
	_show_eyes(Eyes.CLOSED)
	blink_timer.start(_BLINK_SECONDS)


func _pause_until_next_blink() -> void:
	_is_mid_blink = false
	_show_eyes(Eyes.OPEN)
	if blinks:
		blink_timer.start(randf_range(_SHORTEST_BLINK_PAUSE_SECONDS, _LONGEST_BLINK_PAUSE_SECONDS))


func _show_eyes(eyes: Eyes) -> void:
	for mesh in skin_meshes:
		mesh.set_instance_shader_parameter(&"eye_cell", Vector2(eyes, _face_row))


static func _tinted(painted: ShaderMaterial, hair_color: Color, skin_color: Color) -> ShaderMaterial:
	var key := "%s#%s#%s" % [painted.resource_name, hair_color.to_html(false), skin_color.to_html(false)]
	if not _tinted_materials.has(key):
		var tinted := painted.duplicate() as ShaderMaterial
		tinted.set_shader_parameter(&"hair_colour", hair_color)
		tinted.set_shader_parameter(&"skin_colour", skin_color)
		_tinted_materials[key] = tinted
	return _tinted_materials[key]
