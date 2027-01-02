class_name VisibleSkin
## The skin of a body without what its clothes hide, so it is not drawn and cannot poke through them.

const _MERGE_NORMALS_BELOW_DEGREES := 25.0
const _SPLIT_NORMALS_ABOVE_DEGREES := 60.0

## Shared by every master in the same clothes.
static var _cut: Dictionary[String, Mesh] = {}


## [param skin] has one surface. Null if nothing of it can be seen.
static func under(skin: Mesh, pieces: Array[WornPiece]) -> Mesh:
	var covering := pieces.filter(func(piece: WornPiece) -> bool: return piece.covers != null)
	if covering.is_empty():
		return skin
	var paths := covering.map(func(piece: WornPiece) -> String: return piece.resource_path)
	paths.sort()
	var key := "%s#%s" % [skin.get_rid().get_id(), "#".join(paths)]
	if not _cut.has(key):
		_cut[key] = _without(skin, covering.map(func(piece: WornPiece) -> Image: return piece.covers))
	return _cut[key]


static func _without(skin: Mesh, covers: Array) -> Mesh:
	var surface := skin.surface_get_arrays(0)
	var corners: PackedInt32Array = surface[Mesh.ARRAY_INDEX]
	var uvs: PackedVector2Array = surface[Mesh.ARRAY_TEX_UV]
	var seen := PackedInt32Array()
	for i in range(0, corners.size(), 3):
		var middle := (uvs[corners[i]] + uvs[corners[i + 1]] + uvs[corners[i + 2]]) / 3.0
		if not covers.any(func(cover: Image) -> bool: return _is_white(cover, middle)):
			seen.append_array(corners.slice(i, i + 3))
	if seen.is_empty():
		return null
	surface[Mesh.ARRAY_INDEX] = seen
	var cut := ImporterMesh.new()
	cut.add_surface(Mesh.PRIMITIVE_TRIANGLES, surface, [], {}, skin.surface_get_material(0))
	cut.generate_lods(_MERGE_NORMALS_BELOW_DEGREES, _SPLIT_NORMALS_ABOVE_DEGREES, [])
	return cut.get_mesh()


static func _is_white(cover: Image, uv: Vector2) -> bool:
	var size := cover.get_size()
	return cover.get_pixel(posmod(int(uv.x * size.x), size.x), posmod(int(uv.y * size.y), size.y)).r > 0.5
