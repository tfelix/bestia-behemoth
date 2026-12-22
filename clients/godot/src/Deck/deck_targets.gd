class_name DeckTargets
extends RefCounted

## What the A and X buttons are for right now: the thing near the player that they most likely mean, and the nearest loot.
##
## A thing's use is decided where a click's is, in [method MouseStateDefault.action_for].

## In metres: how far off a thing may be to be offered. Creatures from further away, since they come closer.
const _CREATURE_REACH := 12.0
const _THING_REACH := 6.0
const _LOOK_AT_REACH := 4.0

const _MOST_IN_REACH := 128
const _LOOK_EVERY_SEC := 0.1

## What stands behind the player counts as this much further off, in metres.
const _BEHIND_COST := 5.0
## The one offered already counts as this much nearer, so that two things at the same distance do not take turns.
const _STAYS_BONUS := 1.0
## Likewise by what it is good for: nobody chops a tree with a wolf beside it.
const _KIND_COST: Dictionary[int, float] = {
	DefaultAction.Kind.STRIKE: -20.0,
	DefaultAction.Kind.ATTACK: -4.0,
	DefaultAction.Kind.CHOP: 2.0,
	DefaultAction.Kind.MINE: 2.0,
	DefaultAction.Kind.BREAK: 2.0,
	DefaultAction.Kind.SELECT: 20.0,
}

## Null while nothing is near.
var aimed: Node3D = null
var loot: ItemVisual = null

var _state: MouseStateDefault = null
var _in_reach: Array[Node3D] = []
var _is_held := false
var _held_kind := DefaultAction.Kind.NONE
var _look_in := 0.0


## The [enum DefaultAction.Kind] of [member aimed].
func action() -> int:
	return _state.action_for(aimed) if _state != null and is_instance_valid(aimed) else DefaultAction.Kind.NONE


func update(player: Entity, state: MouseStateDefault, delta: float) -> void:
	_state = state
	if not is_instance_valid(aimed):
		aimed = null
		_is_held = false
	if not is_instance_valid(loot):
		loot = null

	_look_in -= delta
	if _look_in > 0.0:
		return
	_look_in = _LOOK_EVERY_SEC

	_in_reach = _look_around(player)
	loot = _nearest_loot(player)
	if _is_held and aimed in _in_reach and action() == _held_kind:
		return
	_is_held = false
	aimed = _best(player)


## Keeps [member aimed] until it is gone, out of reach or no longer good for the same.
func hold() -> void:
	_is_held = is_instance_valid(aimed)
	_held_kind = action()


func let_go() -> void:
	_is_held = false


## Aims at the next thing to the right on screen, or to the left with [param step] -1, and holds it.
func switch(step: int, camera: Camera3D) -> void:
	var there: Array[Node3D] = _in_reach.filter(func(object: Variant) -> bool: return is_instance_valid(object))
	if there.is_empty():
		return
	there.sort_custom(func(a: Node3D, b: Node3D) -> bool:
		return camera.unproject_position(a.global_position).x < camera.unproject_position(b.global_position).x
	)
	aimed = there[posmod(there.find(aimed) + step, there.size())]
	hold()


func _look_around(player: Entity) -> Array[Node3D]:
	var around := SphereShape3D.new()
	around.radius = _CREATURE_REACH
	var query := PhysicsShapeQueryParameters3D.new()
	query.shape = around
	query.transform.origin = player.global_position
	query.collide_with_areas = true
	query.collide_with_bodies = false

	var found: Array[Node3D] = []
	for hit in player.get_world_3d().direct_space_state.intersect_shape(query, _MOST_IN_REACH):
		var collider := hit["collider"] as CollisionObject3D
		if collider == null or not collider.input_ray_pickable:
			continue
		var object: Node3D = collider if collider is PropPicker or collider is Bobber else MouseManager.visual_of(collider)
		if object != null and object not in found and _is_offered(player, object):
			found.append(object)
	return found


func _is_offered(player: Entity, object: Node3D) -> bool:
	if _state.is_driven(object):
		return false
	var distance := _distance(player, object)
	match _state.action_for(object):
		DefaultAction.Kind.NONE:
			return false
		DefaultAction.Kind.SELECT:
			return distance <= _LOOK_AT_REACH
		DefaultAction.Kind.ATTACK, DefaultAction.Kind.TALK, DefaultAction.Kind.STRIKE:
			return distance <= _CREATURE_REACH
	return distance <= _THING_REACH


func _best(player: Entity) -> Node3D:
	var best: Node3D = null
	var best_cost := INF
	for object in _in_reach:
		var cost := _cost(player, object)
		if cost < best_cost:
			best = object
			best_cost = cost
	# A and X mean the same piece of loot, unless the player switched to another.
	return loot if best is ItemVisual else best


func _cost(player: Entity, object: Node3D) -> float:
	var way := object.global_position - player.global_position
	way.y = 0.0
	var behind := (1.0 - player.facing().dot(way.normalized())) / 2.0
	var bonus := _STAYS_BONUS if object == aimed else 0.0
	return way.length() + behind * _BEHIND_COST + _KIND_COST.get(_state.action_for(object), 0.0) - bonus


func _nearest_loot(player: Entity) -> ItemVisual:
	var nearest: ItemVisual = null
	for object in _in_reach:
		if object is ItemVisual and (nearest == null or _distance(player, object) < _distance(player, nearest)):
			nearest = object
	return nearest


func _distance(player: Entity, object: Node3D) -> float:
	var way := object.global_position - player.global_position
	return Vector2(way.x, way.z).length()
