class_name CardSlab

## The body of a card in the arena: a thin plate with round corners that stands upright and looks along +z.

enum Side { FACE, BACK, RIM }

const THICKNESS := 0.024
const CORNER := 0.05

const _CORNER_STEPS := 6

static var _meshes: Dictionary[Vector2, ArrayMesh] = {}


## Its surfaces are the [enum Side]s, without materials.
static func of(size: Vector2) -> ArrayMesh:
	if not _meshes.has(size):
		_meshes[size] = _build(size)
	return _meshes[size]


static func _build(size: Vector2) -> ArrayMesh:
	var outline := _outline(size)
	var mesh := ArrayMesh.new()
	_add_side(mesh, outline, size, 1.0)
	_add_side(mesh, outline, size, -1.0)
	_add_rim(mesh, outline)
	return mesh


## Counterclockwise, seen from the front.
static func _outline(size: Vector2) -> PackedVector2Array:
	var points := PackedVector2Array()
	var inner := size / 2.0 - Vector2.ONE * CORNER
	for quarter in 4:
		var towards := Vector2(1, 1).rotated(quarter * PI / 2.0).sign()
		for step in _CORNER_STEPS + 1:
			var angle := (quarter + float(step) / _CORNER_STEPS) * PI / 2.0
			points.append(towards * inner + Vector2.from_angle(angle) * CORNER)
	return points


static func _add_side(mesh: ArrayMesh, outline: PackedVector2Array, size: Vector2, facing: float) -> void:
	var tool := SurfaceTool.new()
	tool.begin(Mesh.PRIMITIVE_TRIANGLES)
	tool.set_normal(Vector3(0, 0, facing))
	for i in outline.size():
		var next := outline[(i + 1) % outline.size()]
		for point: Vector2 in ([Vector2.ZERO, next, outline[i]] if facing > 0.0 else [Vector2.ZERO, outline[i], next]):
			tool.set_uv(Vector2(point.x * facing / size.x + 0.5, 0.5 - point.y / size.y))
			tool.add_vertex(Vector3(point.x, point.y, facing * THICKNESS / 2.0))
	tool.commit(mesh)


static func _add_rim(mesh: ArrayMesh, outline: PackedVector2Array) -> void:
	var tool := SurfaceTool.new()
	tool.begin(Mesh.PRIMITIVE_TRIANGLES)
	var front := Vector3(0, 0, THICKNESS / 2.0)
	for i in outline.size():
		var here := Vector3(outline[i].x, outline[i].y, 0)
		var there_flat := outline[(i + 1) % outline.size()]
		var there := Vector3(there_flat.x, there_flat.y, 0)
		tool.set_normal((there - here).cross(Vector3.BACK).normalized())
		for corner: Vector3 in [here + front, there + front, there - front, here + front, there - front, here - front]:
			tool.add_vertex(corner)
	tool.commit(mesh)
