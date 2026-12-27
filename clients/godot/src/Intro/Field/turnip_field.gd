class_name TurnipField
extends Node3D
## The field Dörthe works on: rows of turnips, some of them already pulled out, and some of those bitten.
## Only looked at, so nothing here can be clicked or walked into.

const _TURNIPS := preload("res://Intro/Field/turnips.glb")
const _MATERIAL := preload("res://Intro/Field/turnip.tres")
## The same field on every run.
const _SEED := 7
const _ROW_METRES := 1.5
const _PLANT_METRES := 1.15
const _EDGE_METRES := 0.6
const _CROOKED_METRES := 0.09

## Of all spots; the rest are still in the ground.
const _BITTEN := 0.09
const _PULLED := 0.10
const _EMPTY := 0.05

## A bulb lies on its side this high, next to the hole it came from.
const _LYING_METRES := 0.13
const _BESIDE_METRES := 0.32


## Plants [param area], in x and z, at the height [param ground_y].
func plant(area: Rect2, ground_y: float) -> void:
	var rng := RandomNumberGenerator.new()
	rng.seed = _SEED
	var planted: Array[Transform3D] = []
	var pulled: Array[Transform3D] = []
	var bitten: Array[Transform3D] = []

	var soil := area.grow(-_EDGE_METRES)
	var z := soil.position.y
	while z <= soil.end.y:
		var x := soil.position.x
		while x <= soil.end.x:
			var spot := Vector3(x, ground_y, z)
			spot += Vector3(rng.randf_range(-1.0, 1.0), 0.0, rng.randf_range(-1.0, 1.0)) * _CROOKED_METRES
			var fate := rng.randf()
			if fate < _BITTEN:
				bitten.append(_lying(spot, rng))
			elif fate < _BITTEN + _PULLED:
				pulled.append(_lying(spot, rng))
			elif fate > _BITTEN + _PULLED + _EMPTY:
				planted.append(_standing(spot, rng))
			x += _PLANT_METRES
		z += _ROW_METRES

	var models := _TURNIPS.instantiate()
	_scatter(models.get_node("Planted"), planted)
	_scatter(models.get_node("Pulled"), pulled)
	_scatter(models.get_node("Bitten"), bitten)
	models.free()


func _standing(spot: Vector3, rng: RandomNumberGenerator) -> Transform3D:
	var turned := Basis(Vector3.UP, rng.randf() * TAU)
	return Transform3D(turned.scaled(Vector3.ONE * rng.randf_range(0.8, 1.2)), spot)


## On its side, with what is bitten off showing upwards.
func _lying(spot: Vector3, rng: RandomNumberGenerator) -> Transform3D:
	var tipped := Basis(Vector3.BACK, deg_to_rad(rng.randf_range(72.0, 84.0)))
	var turned := Basis(Vector3.UP, rng.randf() * TAU) * tipped
	var beside := Vector3(0.0, _LYING_METRES, 0.0) + Vector3.RIGHT.rotated(Vector3.UP, rng.randf() * TAU) * _BESIDE_METRES
	return Transform3D(turned, spot + beside)


func _scatter(model: MeshInstance3D, places: Array[Transform3D]) -> void:
	var plants := MultiMesh.new()
	plants.transform_format = MultiMesh.TRANSFORM_3D
	plants.mesh = model.mesh
	plants.instance_count = places.size()
	for i in places.size():
		plants.set_instance_transform(i, places[i])

	var instance := MultiMeshInstance3D.new()
	instance.name = model.name
	instance.multimesh = plants
	instance.material_override = _MATERIAL
	add_child(instance)
