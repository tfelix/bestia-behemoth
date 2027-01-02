class_name PropWorkFx extends Node3D
## Shows the work done on a static prop: a struck tree shakes and sheds leaves, a felled one tips over and is gone in
## a puff of smoke, a broken boulder bursts, a picked herb leaves a few bits in the air.

## How long a tree remembers who struck it. A tree that is gone later than that was not felled by the blow.
const _STRUCK_MSEC := 20_000
## What a struck tree loses leaves over, as a share of its height: where the middle of the crown is and how far it reaches.
const _CROWN_MIDDLE := 0.85
const _CROWN_REACH := Vector3(0.28, 0.2, 0.28)
## Where the axe lands, and how far in front of the trunk's middle.
const _CHIPS_METRES := 0.9
const _TRUNK_METRES := 0.4

## Rubble of a built thing, against the chips of one blow: how large per metre of its height, how much, and from where.
const _RUBBLE_SIZE := 0.85
const _RUBBLE_DENSITY := 2.5
const _RUBBLE_REACH := Vector3(0.45, 0.3, 0.45)

## Debris by its name in PropAppearance.PropDebris.
@export var debris: Dictionary[StringName, PackedScene] = {}
@export var leaves: PackedScene
@export var puff: PackedScene
@export var wood_colour := Color(0.72, 0.52, 0.32)

@export_group("Shaking")
## From the start of a swing until it hits.
@export_range(0.0, 1.0, 0.01, "suffix:s") var impact_seconds := 0.27
## How far a prop of [member shake_metres] leans at most. A taller one leans less.
@export_range(0.0, 15.0, 0.1, "suffix:°") var shake_degrees := 3.0
@export_range(0.5, 20.0, 0.5, "suffix:m") var shake_metres := 6.0
@export_range(0.1, 2.0, 0.05, "suffix:s") var shake_seconds := 0.75
@export_range(1.0, 10.0, 0.5) var shake_swings := 3.0

@export_group("Falling")
@export_range(10.0, 90.0, 1.0, "suffix:°") var fall_degrees := 58.0
@export_range(0.2, 3.0, 0.05, "suffix:s") var fall_seconds := 1.0
## When in the fall the smoke bursts, and how long after that it is thick enough to take the tree away in.
@export_range(0.0, 1.0, 0.01) var puff_at := 0.74
@export_range(0.0, 1.0, 0.01, "suffix:s") var hidden_after := 0.16

## Where the props are drawn. Set by the game scene, which builds the renderer.
var props: StaticEntityRenderer:
	set(value):
		props = value
		props.PropGone.connect(_on_prop_gone)

var _struck: Dictionary[int, Struck] = {}


class Struck:
	## As it stood before it was shaken.
	var rest: Transform3D
	## From the one who struck it, along the ground.
	var away: Vector3
	var at_msec: int
	var model: Node3D
	var shaking: Tween


## Whether [param entity_id] is a prop a click can reach, rather than an entity with a body of its own.
func is_prop(entity_id: int) -> bool:
	return props != null and props.PickerOf(entity_id) != null


## Where the prop stands. Only for what [method is_prop] holds true for.
func position_of(entity_id: int) -> Vector3:
	return props.PickerOf(entity_id).global_position


## A blow from [param source] lands on the prop after [param seconds].
func strike(entity_id: int, source: Vector3, seconds: float) -> void:
	var picker: PropPicker = props.PickerOf(entity_id)
	var away := picker.global_position - source
	away.y = 0.0
	var struck: Struck = _struck.get_or_add(entity_id, Struck.new())
	struck.away = away.normalized() if away.length() > 0.01 else Vector3.FORWARD
	struck.at_msec = Time.get_ticks_msec()

	await get_tree().create_timer(seconds, false).timeout
	if not is_instance_valid(picker) or not is_prop(entity_id):
		return
	_throw_debris(picker, picker.global_position - struck.away * _TRUNK_METRES)
	var model: Node3D = props.ModelOf(entity_id)
	if model != null:
		_shake(struck, model, picker.height_metres)
		_shed_leaves(model, picker.height_metres)


func _on_prop_gone(entity_id: int, picker: PropPicker, model: Node3D, is_named: bool) -> void:
	var struck: Struck = _struck.get(entity_id)
	_struck.erase(entity_id)
	var is_broken := struck != null and Time.get_ticks_msec() - struck.at_msec < _STRUCK_MSEC
	if picker.is_built and (is_broken or is_named):
		_demolish(picker)
		return
	if not is_broken:
		if is_named and picker.collectible:
			_throw_debris(picker, picker.global_position)
		return

	if model != null and picker.action == &"chop":
		_fell(struck, model, picker)
	else:
		_throw_debris(picker, picker.global_position)
		_burst_into_smoke(
			Transform3D(Basis.IDENTITY, picker.global_position), picker.height_metres, picker.height_metres * 0.5
		)


func _demolish(picker: PropPicker) -> void:
	var height := picker.height_metres
	throw_rubble(picker.debris, picker.debris_colour, picker.global_position, height)
	_burst_into_smoke(Transform3D(Basis.IDENTITY, picker.global_position), height, height * 0.5)


## The remains of something [param height] tall that came down at [param at].
func throw_rubble(kind: StringName, colour: Color, at: Vector3, height: float) -> void:
	var scene: PackedScene = debris.get(kind)
	if scene == null:
		return
	var burst: WorkBurst = scene.instantiate()
	burst.size = clampf(_RUBBLE_SIZE * height, 0.7, 2.5)
	burst.density = _RUBBLE_DENSITY
	burst.reach = _RUBBLE_REACH * height / burst.size
	burst.tint = colour
	burst.position = at + Vector3.UP * height * 0.5
	add_child(burst)


func _shake(struck: Struck, model: Node3D, height: float) -> void:
	if struck.model != model:
		struck.model = model
		struck.rest = model.transform
	if struck.shaking != null:
		struck.shaking.kill()
	var degrees := shake_degrees * clampf(shake_metres / height, 0.4, 2.0)
	struck.shaking = model.create_tween()
	struck.shaking.tween_method(
		func(share: float) -> void:
			var fading := (1.0 - share) * (1.0 - share)
			_lean(model, struck, degrees * fading * sin(share * shake_swings * TAU)),
		0.0, 1.0, shake_seconds
	)


func _lean(model: Node3D, struck: Struck, degrees: float) -> void:
	model.transform = Transform3D(_tipped(struck, degrees) * struck.rest.basis, struck.rest.origin)


func _tipped(struck: Struck, degrees: float) -> Basis:
	return Basis(Vector3.UP.cross(struck.away).normalized(), deg_to_rad(degrees))


func _shed_leaves(model: Node3D, height: float) -> void:
	var colour: Variant = _leaf_colour(model)
	if colour == null:
		return
	var burst: WorkBurst = leaves.instantiate()
	burst.size = clampf(height / shake_metres, 0.6, 1.5)
	burst.reach = _CROWN_REACH * height / burst.size
	burst.tint = colour
	burst.position = model.global_position + Vector3.UP * height * _CROWN_MIDDLE
	add_child(burst)


## Null for a tree without leaves.
func _leaf_colour(model: Node3D) -> Variant:
	for mesh: MeshInstance3D in model.find_children("*", "MeshInstance3D", true, false):
		for surface in mesh.get_surface_override_material_count():
			var material := mesh.get_active_material(surface) as ShaderMaterial
			var colour: Variant = material.get_shader_parameter(&"colour_high") if material != null else null
			if colour != null:
				return colour
	return null


func _throw_debris(picker: PropPicker, at: Vector3) -> void:
	var scene: PackedScene = debris.get(picker.debris)
	if scene == null:
		return
	var burst: WorkBurst = scene.instantiate()
	burst.tint = wood_colour if picker.action == &"chop" else picker.debris_colour
	burst.position = at + Vector3.UP * minf(_CHIPS_METRES, picker.height_metres * 0.5)
	add_child(burst)


func _fell(struck: Struck, model: Node3D, picker: PropPicker) -> void:
	if struck.model != model:
		struck.rest = model.transform
	if struck.shaking != null:
		struck.shaking.kill()
	model.reparent(self)
	var height := picker.height_metres
	picker.queue_free()
	_shed_leaves(model, height)

	var fall := model.create_tween()
	fall.tween_method(
		func(share: float) -> void: _lean(model, struck, fall_degrees * share * share * share), 0.0, 1.0, fall_seconds
	)
	var smoke := model.create_tween()
	smoke.tween_interval(fall_seconds * puff_at)
	smoke.tween_callback(func() -> void:
		_shed_leaves(model, height)
		# Where the tree will be when the smoke has covered it.
		var share := minf(puff_at + hidden_after / fall_seconds, 1.0)
		var lying := _tipped(struck, fall_degrees * share * share * share)
		_burst_into_smoke(Transform3D(lying, struck.rest.origin), height * 1.2, height * 0.2)
	)
	smoke.tween_interval(hidden_after)
	smoke.tween_callback(model.queue_free)


## Smoke over something that stands on [param foot] and is [param length] long along its up axis.
func _burst_into_smoke(foot: Transform3D, length: float, width: float) -> void:
	var burst: WorkBurst = puff.instantiate()
	burst.size = clampf(length * 0.25, 0.9, 2.6)
	burst.density = 1.6
	burst.reach = Vector3(width, length * 0.45, width) / burst.size
	burst.transform = foot.translated_local(Vector3.UP * length * 0.5)
	add_child(burst)
