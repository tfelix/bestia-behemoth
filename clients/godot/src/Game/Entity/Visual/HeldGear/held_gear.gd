class_name HeldGear extends Node
## Shows what a body holds in its hands: each item's own scene, made on equip and fixed to a grip under a bone
## attachment. Held gear is rigid, so it is not skinned, and a body carries only what it holds right now.
##
## A held scene is modelled in grip space: the grip at the origin, the blade or shaft along +Y. A grip node
## turns that into its hand, so a new body only has to place its own grips.

@export var right_grip: Node3D
@export var left_grip: Node3D

## By grip, the scene it shows now.
var _held_scenes: Dictionary = {}


## Pass null for an empty hand. Returns whether any hand changed what it shows.
func hold(right: ItemResource, left: ItemResource) -> bool:
	return _hold_scenes(
		right.get_held_scene() if right != null else null, left.get_held_scene() if left != null else null)


## Puts [param tool] into the right hand and nothing into the left. Null for two empty hands. Returns as [method hold].
func hold_tool(tool: PackedScene) -> bool:
	return _hold_scenes(tool, null)


func _hold_scenes(right: PackedScene, left: PackedScene) -> bool:
	var right_changed := _hold_in(right_grip, right)
	var left_changed := _hold_in(left_grip, left)
	return right_changed or left_changed


func _hold_in(grip: Node3D, scene: PackedScene) -> bool:
	if grip == null or _held_scenes.get(grip) == scene:
		return false

	for shown in grip.get_children():
		# Out of the tree at once, so effects bound right after this no longer find its meshes.
		grip.remove_child(shown)
		shown.queue_free()
	_held_scenes[grip] = scene
	if scene != null:
		grip.add_child(scene.instantiate())
	return true
