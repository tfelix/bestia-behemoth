class_name ShardGrip
extends SkeletonModifier3D
## Two hands that close around the edges of the Herald's blade, on top of whatever clip the body plays. A clip could not
## do it: the blade sits a little differently in every body. Bones point along +Y, a palm looks along the hand's -Z.

const _SIDES: Array[StringName] = [&"l", &"r"]
## From the blade's edge out to the palm.
const _PALM_METRES := 0.015
## How far the hands tilt up the blade, so they lie closer to the line of the forearms.
const _HANDS_TILTED := deg_to_rad(40.0)
const _FINGERS_BENT := deg_to_rad(55.0)
const _HEAD_RAISED := deg_to_rad(22.0)
## How much of the hand's roll each part of the forearm takes on. The wrist bone sits in the middle of the forearm and
## only rolls; the joint is the hand bone.
const _FOREARM_ROLL := 0.3
const _WRIST_ROLL := 0.75
## By this share of the way the arms have left the clip's own twist behind.
const _CLIP_LEFT_BY := 0.35

var blade: ManaBlade
## Along the blade from its tip to the hands.
var height := 0.0
## How far the hands have come: 0 is the clip's pose, 1 holds the blade.
var reach := 0.0:
	set(value):
		reach = value
		influence = smoothstep(0.0, _CLIP_LEFT_BY, value)


func _process_modification_with_delta(_delta: float) -> void:
	var skeleton := get_skeleton()
	var to_blade := skeleton.global_transform.affine_inverse() * blade.global_transform
	var up := to_blade.basis.y.normalized()
	var chest := skeleton.get_bone_global_pose(skeleton.find_bone(&"chest")).basis.orthonormalized()

	for side in _SIDES:
		var outwards := chest.x * _thumbwards(side)
		var across := to_blade.basis.x.normalized()
		across *= signf(across.dot(outwards))
		var palm := to_blade.origin + up * height + across * (blade.half_width() + _PALM_METRES)
		var down_the_body := across.cross(up).normalized()
		down_the_body *= signf(down_the_body.dot(-chest.y))
		# Level, or the elbows of a body on its back would sink into the ground.
		var elbow_aside := outwards.slide(Vector3.UP)
		_take_hold(skeleton, side, palm, _hand(across, down_the_body, up), elbow_aside)

	var head := skeleton.find_bone(&"head")
	var raised := Quaternion(Vector3.RIGHT, _HEAD_RAISED * reach)
	skeleton.set_bone_pose_rotation(head, skeleton.get_bone_pose_rotation(head) * raised)


## The palm lies on the edge and the fingers reach around it, onto the side of the blade that faces the feet.
static func _hand(across: Vector3, down_the_body: Vector3, up: Vector3) -> Basis:
	var fingers := down_the_body * cos(_HANDS_TILTED) + up * sin(_HANDS_TILTED)
	return Basis(fingers.cross(across), fingers, across)


func _take_hold(skeleton: Skeleton3D, side: StringName, palm: Vector3, hand: Basis, elbow_aside: Vector3) -> void:
	var upper := skeleton.find_bone(&"upperarm." + side)
	var lower := skeleton.find_bone(&"lowerarm." + side)
	var wrist := skeleton.find_bone(&"wrist." + side)
	var hand_bone := skeleton.find_bone(&"hand." + side)
	var in_palm := skeleton.get_bone_rest(skeleton.find_bone(&"handslot." + side)).origin

	var shoulder := skeleton.get_bone_global_pose(upper).origin
	var clip_elbow := skeleton.get_bone_global_pose(lower).origin
	var clip_hand := skeleton.get_bone_global_pose(hand_bone)
	var joint := clip_hand.origin.lerp(palm - hand * in_palm, reach)
	var turned := clip_hand.basis.orthonormalized().slerp(hand, reach)
	var aside := (clip_elbow - (shoulder + clip_hand.origin) / 2.0).normalized().lerp(elbow_aside.normalized(), reach)

	var upper_length := skeleton.get_bone_rest(lower).origin.length()
	var lower_length := skeleton.get_bone_rest(wrist).origin.length() + skeleton.get_bone_rest(hand_bone).origin.length()
	var elbow := _elbow(shoulder, joint, upper_length, lower_length, aside)
	var upper_arm := (elbow - shoulder).normalized()
	var forearm := (joint - elbow).normalized()
	var hinge := (forearm * _thumbwards(side)).cross(upper_arm).normalized()

	_turn(skeleton, upper, _along(upper_arm, hinge))
	_turn(skeleton, lower, _rolled(forearm, hinge, turned.z, _FOREARM_ROLL))
	_turn(skeleton, wrist, _rolled(forearm, hinge, turned.z, _WRIST_ROLL))
	_turn(skeleton, hand_bone, turned)
	for bone: StringName in [&"fingers.", &"fingertips."]:
		var finger := skeleton.find_bone(bone + side)
		var bent := Quaternion(Vector3.RIGHT, -_FINGERS_BENT)
		skeleton.set_bone_pose_rotation(finger, skeleton.get_bone_pose_rotation(finger).slerp(bent, reach))


## The sign of the arm's X axis that the thumb is on, which is also where the elbow bends to.
static func _thumbwards(side: StringName) -> float:
	return 1.0 if side == &"l" else -1.0


## Bends the arm towards [param aside].
static func _elbow(shoulder: Vector3, hand: Vector3, upper: float, lower: float, aside: Vector3) -> Vector3:
	var way := hand - shoulder
	var length := clampf(way.length(), 0.01, upper + lower - 0.005)
	var along := (upper * upper - lower * lower + length * length) / (2.0 * length)
	var direction := way.normalized()
	var bend := (aside - direction * aside.dot(direction)).normalized()
	return shoulder + direction * along + bend * sqrt(maxf(upper * upper - along * along, 0.0))


## A bone along [param direction] whose +Z comes as close to [param back] as it can.
static func _along(direction: Vector3, back: Vector3) -> Basis:
	var right := direction.cross(back).normalized()
	return Basis(right, direction, right.cross(direction))


## Like [method _along], rolled from [param back] a [param share] of the way to [param to].
static func _rolled(direction: Vector3, back: Vector3, to: Vector3, share: float) -> Basis:
	return _along(direction, back).slerp(_along(direction, to), share)


static func _turn(skeleton: Skeleton3D, bone: int, to: Basis) -> void:
	var parent := skeleton.get_bone_global_pose(skeleton.get_bone_parent(bone)).basis.orthonormalized()
	skeleton.set_bone_pose_rotation(bone, (parent.inverse() * to.orthonormalized()).get_rotation_quaternion())
