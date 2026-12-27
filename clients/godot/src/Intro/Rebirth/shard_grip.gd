class_name ShardGrip
extends SkeletonModifier3D
## Two hands that close around the Herald's blade, on top of whatever clip the body plays. A clip could not do it: the
## blade sits a little differently in every body. [member influence] is how far the hands have come.

const _SIDES: Array[StringName] = [&"l", &"r"]
## The hands sit one above the other, as on a pole.
const _HANDS_APART_METRES := 0.11
## From the blade's middle to the palm.
const _PALM_METRES := 0.07
## From the wrist to the middle of the palm: up the hand, and out of it.
const _WRIST_TO_PALM := Vector3(0.0, 0.14, -0.034)
const _FINGERS_BENT := deg_to_rad(80.0)
const _HEAD_RAISED := deg_to_rad(22.0)

var blade: ManaBlade
## Along the blade from its tip to the lower hand.
var height := 0.0


## Bones point along their +Y, and a palm looks along the hand's -Z.
func _process_modification_with_delta(_delta: float) -> void:
	var skeleton := get_skeleton()
	var to_blade := skeleton.global_transform.affine_inverse() * blade.global_transform
	var up := to_blade.basis.y.normalized()
	var chest := skeleton.get_bone_global_pose(skeleton.find_bone(&"chest"))

	for index in _SIDES.size():
		var side := _SIDES[index]
		var grip := to_blade.origin + up * (height + index * _HANDS_APART_METRES)
		var shoulder := skeleton.get_bone_global_pose(skeleton.find_bone(&"upperarm." + side)).origin
		var outwards := chest.basis.x * (1.0 if side == &"l" else -1.0)
		_take_hold(skeleton, side, grip, up, shoulder, outwards)

	var head := skeleton.find_bone(&"head")
	skeleton.set_bone_pose_rotation(head, skeleton.get_bone_pose_rotation(head) * Quaternion(Vector3.RIGHT, _HEAD_RAISED))


func _take_hold(skeleton: Skeleton3D, side: StringName, grip: Vector3, up: Vector3, shoulder: Vector3, outwards: Vector3) -> void:
	var into_palm := (outwards - up * outwards.dot(up)).normalized()
	var fingers := up.cross(into_palm) * (1.0 if side == &"l" else -1.0)
	# The hand comes from the shoulder's side of the blade, never from beyond it.
	if fingers.dot(grip - shoulder) < 0.0:
		fingers = -fingers
	var hand := Basis(fingers.cross(into_palm), fingers, into_palm)
	var palm := grip + into_palm * _PALM_METRES
	var wrist := palm - hand * _WRIST_TO_PALM

	var upper := skeleton.find_bone(&"upperarm." + side)
	var lower := skeleton.find_bone(&"lowerarm." + side)
	var wrist_bone := skeleton.find_bone(&"wrist." + side)
	var elbow := _elbow(shoulder, wrist, skeleton.get_bone_rest(lower).origin.length(),
			skeleton.get_bone_rest(wrist_bone).origin.length(), outwards)
	_point(skeleton, upper, elbow - shoulder)
	_point(skeleton, lower, wrist - elbow)
	_turn(skeleton, wrist_bone, hand)
	_turn(skeleton, skeleton.find_bone(&"hand." + side), hand)
	for bone: StringName in [&"fingers.", &"fingertips."]:
		skeleton.set_bone_pose_rotation(skeleton.find_bone(bone + side), Quaternion(Vector3.RIGHT, -_FINGERS_BENT))


## Bends the arm towards [param aside].
static func _elbow(shoulder: Vector3, wrist: Vector3, upper: float, lower: float, aside: Vector3) -> Vector3:
	var reach := wrist - shoulder
	var length := clampf(reach.length(), 0.01, upper + lower - 0.005)
	var along := (upper * upper - lower * lower + length * length) / (2.0 * length)
	var direction := reach.normalized()
	var bend := (aside - direction * aside.dot(direction)).normalized()
	return shoulder + direction * along + bend * sqrt(maxf(upper * upper - along * along, 0.0))


## Turns a bone the short way until it points along [param direction].
static func _point(skeleton: Skeleton3D, bone: int, direction: Vector3) -> void:
	var now := skeleton.get_bone_global_pose(bone).basis.orthonormalized()
	_turn(skeleton, bone, Basis(Quaternion(now.y, direction.normalized())) * now)


static func _turn(skeleton: Skeleton3D, bone: int, to: Basis) -> void:
	var parent := skeleton.get_bone_global_pose(skeleton.get_bone_parent(bone)).basis.orthonormalized()
	skeleton.set_bone_pose_rotation(bone, (parent.inverse() * to.orthonormalized()).get_rotation_quaternion())
