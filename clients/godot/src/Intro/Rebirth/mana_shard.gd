class_name ManaShard
## The low-poly shape of raw mana gone hard: a six-sided crystal, pointed below and broken off above. The Herald's blade
## and the crystals of Mana Eruption are cut from it.

## Along the shard from its tip, and how wide it is there as a share of the full width.
const _RINGS: Array[Vector2] = [Vector2(0.26, 1.0), Vector2(0.8, 0.82)]
const _SIDES := 6
## How far up each corner of the broken end reaches, and how far in.
const _BREAK := [1.0, 0.9, 0.97, 0.86, 0.94, 0.88]
const _BREAK_WIDTH := 0.6


## The tip lies at the origin and the shard rises along +Y.
static func mesh(length: float, width: float, thickness: float) -> ArrayMesh:
	var rings: Array[PackedVector3Array] = []
	for ring in _RINGS:
		rings.append(_ring(ring.x * length, ring.y, width, thickness))
	var broken := _ring(length, _BREAK_WIDTH, width, thickness)
	for corner in _SIDES:
		broken[corner].y = length * _BREAK[corner]
	rings.append(broken)

	var surface := SurfaceTool.new()
	surface.begin(Mesh.PRIMITIVE_TRIANGLES)
	# One normal per face, so every facet catches the light on its own.
	surface.set_smooth_group(-1)
	for corner in _SIDES:
		var next := (corner + 1) % _SIDES
		_face(surface, [Vector3.ZERO, rings[0][corner], rings[0][next]])
		for ring in rings.size() - 1:
			_face(surface, [rings[ring][corner], rings[ring + 1][corner], rings[ring + 1][next]])
			_face(surface, [rings[ring][corner], rings[ring + 1][next], rings[ring][next]])
		_face(surface, [broken[corner], Vector3(0.0, length * 0.9, 0.0), broken[next]])
	surface.generate_normals()
	return surface.commit()


static func _ring(height: float, share: float, width: float, thickness: float) -> PackedVector3Array:
	var corners := PackedVector3Array()
	for corner in _SIDES:
		var angle := TAU * corner / _SIDES
		corners.append(Vector3(cos(angle) * width, 0.0, sin(angle) * thickness) * share * 0.5 + Vector3.UP * height)
	return corners


static func _face(surface: SurfaceTool, corners: Array) -> void:
	for corner: Vector3 in corners:
		surface.add_vertex(corner)
