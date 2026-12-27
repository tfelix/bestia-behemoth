class_name LevelUpFx extends VfxScene
## What everybody nearby sees when somebody reaches a new level.

## The body the scene is built around.
const _MASTER_HEIGHT := 1.8
## Below 1, so a giant's wings grow less than the giant and do not fill the screen.
const _GROWTH := 0.7
const _HEAD_BONE := "head"
## The bone sits at the neck, this far below the middle of the head.
const _NECK_TO_MIDDLE := Vector3(0.0, 0.14, 0.02)

## Glows on the body itself for as long as the effect stands.
@export var body_look: EntityFxDef
## Kept turned towards the camera, so the wings can be read from every side.
@export var facing: Node3D
## How far [member facing] also tips back to meet a camera looking down. 1 meets it fully.
@export_range(0.0, 1.0, 0.05) var tips_back := 0.7
## Stays right behind the head as the camera sees it, and moves with it. Hidden on a body without a head bone.
@export var behind_head: Node3D
## From the middle of the head, so the back of it does not stick through.
@export_range(0.0, 1.0, 0.01, "suffix:m") var behind_metres := 0.13

var _skeleton: Skeleton3D
var _head_bone := -1


func _ready() -> void:
	super()
	_find_head()
	_face_camera()


## Fits the effect to the body it is for, before it is added to the tree. [param body_scale] is over a master's size,
## [param body_height] in metres.
func fit(body_scale: float, body_height: float) -> void:
	size = pow(body_scale, _GROWTH)
	# A long low body would else have its wings in the air above it.
	facing.position.y *= body_height / (_MASTER_HEIGHT * size)


func _process(delta: float) -> void:
	super(delta)
	_face_camera()


func _find_head() -> void:
	for skeleton: Skeleton3D in get_parent().find_children("*", "Skeleton3D", true, false):
		_head_bone = skeleton.find_bone(_HEAD_BONE)
		if _head_bone >= 0:
			_skeleton = skeleton
			return
	behind_head.hide()


func _face_camera() -> void:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return
	var seen_from := camera.global_rotation
	facing.global_basis = Basis.from_euler(Vector3(seen_from.x * tips_back, seen_from.y, 0.0)).scaled(Vector3.ONE * size)
	behind_head.global_basis = Basis.from_euler(seen_from).scaled(Vector3.ONE * size)
	# The body may be exchanged while the effect stands.
	if is_instance_valid(_skeleton):
		var head := _skeleton.global_transform * _skeleton.get_bone_global_pose(_head_bone) * _NECK_TO_MIDDLE
		behind_head.global_position = head + camera.global_position.direction_to(head) * behind_metres * size
