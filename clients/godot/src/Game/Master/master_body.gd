class_name MasterBody extends Node3D
## One body type's model, and how a master's look and worn gear are drawn on it. [MasterVisual] picks the scene for
## the body and plays the clips.

## The columns of the eye atlas. Its rows are the faces, in proto Face order.
enum Eyes { OPEN, CLOSED }

## The shape of a boot that goes under wide trousers.
const _SLIM_SHAFT := &"under_trousers"
const _BLINK_SECONDS := 0.12
const _SHORTEST_BLINK_PAUSE_SECONDS := 2.0
const _LONGEST_BLINK_PAUSE_SECONDS := 6.0

## Shared by every master with the same model and colours, so a crowd costs a few materials, not one each.
static var _tinted_materials: Dictionary = {}

@export var anim_player: AnimationPlayer
@export var held_gear: HeldGear
@export var left_hand: Node3D
@export var skeleton: Skeleton3D
## Everything that shows skin: the body with the eyes on it first, and the scalp.
@export var skin_meshes: Array[MeshInstance3D]
## Bald in the model. A hairstyle takes its place.
@export var scalp: MeshInstance3D
## In proto Hairstyle order from the second one on, as the first is bald.
@export var hairstyles: Array[HairstyleModel]
## By [member ItemResource.worn_part].
@export var worn_parts: Dictionary[String, WornPiece]
@export var blink_timer: Timer
## Where a camera with a 50 degree view stands for a picture of the head.
@export var portrait_view: Node3D

## Off for a picture that is rendered once, so it cannot be taken mid-blink.
var blinks := true

var _face_row := 0
var _eyes_closed := false
var _is_mid_blink := false
## A proto Hairstyle value, kept for when a helmet comes off again.
var _hair := 0
var _hair_color := Color.WHITE
var _skin_color := Color.WHITE
var _hair_hidden := false
## By part, the mesh that shows it.
var _worn: Dictionary[String, MeshInstance3D] = {}

@onready var _whole_body := skin_meshes[0].mesh
@onready var _bald_mesh := scalp.mesh
@onready var _bald_skin := scalp.skin


func _ready() -> void:
	_pause_until_next_blink()


## [param face] and [param hair] are proto Face and Hairstyle values.
func show_look(face: int, hair: int, hair_color: Color, skin_color: Color) -> void:
	var painted := _whole_body.surface_get_material(0) as ShaderMaterial
	var face_count := int(painted.get_shader_parameter(&"eye_grid").y)
	if face >= face_count:
		printerr("MasterBody: %s has no face %s, showing the first" % [name, face])
		face = 0
	_face_row = face
	_hair = hair
	_hair_color = hair_color
	_skin_color = skin_color
	_show_skin()
	_show_eyes(Eyes.CLOSED if _eyes_closed else Eyes.OPEN)


## With the hair, which brings the skin of the scalp.
func _show_skin() -> void:
	var pieces: Array[WornPiece] = []
	pieces.assign(_worn.keys().map(func(part: String) -> WornPiece: return worn_parts[part]))
	skin_meshes[0].mesh = VisibleSkin.under(_whole_body, pieces)
	var hairstyle := _hairstyle(_hair) if not _hair_hidden else null
	if hairstyle != null:
		hairstyle.put_on(scalp)
	else:
		scalp.mesh = VisibleSkin.under(_bald_mesh, pieces)
		scalp.skin = _bald_skin
	for mesh in skin_meshes:
		if mesh.mesh == null:
			continue
		# A hairstyle's own scalp comes with the shave painted on.
		var shave_mask := hairstyle.shave_mask if hairstyle != null and mesh != scalp else null
		mesh.set_surface_override_material(0, _tinted(mesh.mesh.surface_get_material(0), shave_mask, _hair_color, _skin_color))


## Null is bald.
func _hairstyle(hair: int) -> HairstyleModel:
	if hair > hairstyles.size():
		printerr("MasterBody: %s has no hairstyle %s, showing it bald" % [name, hair])
		return null
	return hairstyles[hair - 1] if hair > 0 else null


## Whether this body has a model for the part.
func has_part(part: String) -> bool:
	return part in worn_parts


## Shows exactly these parts, less those not modelled for this body yet. Returns whether anything changed.
func wear(parts: Array[String], hide_hair: bool, wide_legs: bool) -> bool:
	var modelled := parts.filter(func(part: String) -> bool: return has_part(part))
	var taken_off := _worn.keys().filter(func(part: String) -> bool: return part not in modelled)
	var put_on := modelled.filter(func(part: String) -> bool: return part not in _worn)
	for part: String in taken_off:
		# Out of the tree at once, so effects bound right after this no longer find it.
		skeleton.remove_child(_worn[part])
		_worn[part].queue_free()
		_worn.erase(part)
	for part: String in put_on:
		_worn[part] = _dress_in(worn_parts[part].model)
	for worn: MeshInstance3D in _worn.values():
		var slim_shaft := worn.find_blend_shape_by_name(_SLIM_SHAFT)
		if slim_shaft >= 0:
			worn.set_blend_shape_value(slim_shaft, 1.0 if wide_legs else 0.0)
	var changed := hide_hair != _hair_hidden or not taken_off.is_empty() or not put_on.is_empty()
	if changed:
		_hair_hidden = hide_hair
		_show_skin()
	return changed


func _dress_in(model: PackedScene) -> MeshInstance3D:
	var scene := model.instantiate()
	var modelled: MeshInstance3D = scene.find_children("*", "MeshInstance3D")[0]
	var worn := MeshInstance3D.new()
	worn.name = modelled.name
	worn.mesh = modelled.mesh
	worn.skin = modelled.skin
	skeleton.add_child(worn)
	worn.skeleton = worn.get_path_to(skeleton)
	scene.free()
	return worn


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


static func _tinted(painted: ShaderMaterial, shave_mask: Texture2D, hair_color: Color, skin_color: Color) -> ShaderMaterial:
	var shave := shave_mask.resource_path if shave_mask != null else ""
	var key := "%s#%s#%s#%s" % [painted.resource_name, shave, hair_color.to_html(false), skin_color.to_html(false)]
	if not _tinted_materials.has(key):
		var tinted := painted.duplicate() as ShaderMaterial
		tinted.set_shader_parameter(&"hair_colour", hair_color)
		tinted.set_shader_parameter(&"skin_colour", skin_color)
		tinted.set_shader_parameter(&"shave_mask", shave_mask)
		_tinted_materials[key] = tinted
	return _tinted_materials[key]
