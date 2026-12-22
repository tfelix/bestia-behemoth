class_name AreaMarker
extends Node3D

## Marks the tiles something is about to hit: a square line around them, since the server hits squares, a dashed one as
## far as a stray strike may land, and for a skill a magic circle turning inside. It snaps to the tile this node is on.
##
## A mesh with the ground's own heights rather than a decal, so it lies on water and floors too and paints nobody.

const _APPEAR_SECONDS := 0.12
const _FADE_SECONDS := 0.18

## The triangles of a mesh by its points per side, shared by every marker of that size.
static var _triangles: Dictionary[int, PackedInt32Array] = {}

var color := Color.WHITE:
	set(value):
		color = value
		_dress()

var _tiles := 0
var _stray_tiles := 0
var _is_skill := false

var _fade: Tween = null
var _opacity := 1.0:
	set(value):
		_opacity = value
		_patch.set_instance_shader_parameter("opacity", value)

## The tile the mesh was made for. Its height is rounded, or a cursor sliding down a slope would remake it every frame.
var _laid_at := Vector3.INF

@onready var _patch: MeshInstance3D = $Patch


func _ready() -> void:
	_dress()


func _process(_delta: float) -> void:
	if not is_visible_in_tree():
		return

	var centre := TileSpace.tile_centre(TileSpace.world_to_tile(global_position))
	var spot := Vector3(centre.x, roundf(centre.y), centre.z)
	if spot != _laid_at:
		_laid_at = spot
		_lay(centre)


## Marks [param tiles] in every direction from the middle one, for a tool that is no skill.
func mark_tiles(tiles: int) -> void:
	_mark(tiles, 0, false)


## Marks the ground a skill hits, or its one tile when it hits none, null being such a skill's area.
func mark_area(area: SkillArea) -> void:
	if area == null:
		mark_tiles(0)
	else:
		_mark(area.Tiles, area.StrayTiles, true)


func appear() -> void:
	_opacity = 0.0
	_fade_to(1.0, _APPEAR_SECONDS)


## Fades quickly and is gone.
func fade_out() -> void:
	_fade_to(0.0, _FADE_SECONDS)
	_fade.tween_callback(queue_free)


func _mark(tiles: int, stray_tiles: int, is_skill: bool) -> void:
	if tiles + stray_tiles != _tiles + _stray_tiles:
		_laid_at = Vector3.INF
	_tiles = tiles
	_stray_tiles = stray_tiles
	_is_skill = is_skill
	_dress()


func _dress() -> void:
	if not is_node_ready():
		return
	_patch.set_instance_shader_parameter("tint", color)
	_patch.set_instance_shader_parameter("reach", _tiles + 0.5)
	_patch.set_instance_shader_parameter("stray_reach", _tiles + _stray_tiles + 0.5)
	_patch.set_instance_shader_parameter("has_circle", _is_skill)


func _fade_to(opacity: float, seconds: float) -> void:
	if _fade != null:
		_fade.kill()
	_fade = create_tween()
	_fade.tween_property(self, "_opacity", opacity, seconds)


func _lay(centre: Vector3) -> void:
	# A point on every tile corner, which is as fine as the ground itself. One tile more on every side leaves room for
	# the edge's rim.
	var per_side := 2 * (_tiles + _stray_tiles) + 4
	var half := (per_side - 1) / 2.0
	var heights := _corner_heights(centre - Vector3(half, 0, half), per_side)

	var points := PackedVector3Array()
	points.resize(per_side * per_side)
	for i in points.size():
		@warning_ignore("integer_division")
		var row := i / per_side
		points[i] = Vector3(i % per_side - half, heights[i] - centre.y, row - half)

	var surface := []
	surface.resize(Mesh.ARRAY_MAX)
	surface[Mesh.ARRAY_VERTEX] = points
	surface[Mesh.ARRAY_INDEX] = _triangles_of(per_side)
	var mesh := ArrayMesh.new()
	mesh.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, surface)
	_patch.mesh = mesh
	_patch.global_transform = Transform3D(Basis.IDENTITY, centre)


static func _triangles_of(per_side: int) -> PackedInt32Array:
	if not _triangles.has(per_side):
		var indices := PackedInt32Array()
		for row in per_side - 1:
			for column in per_side - 1:
				var at := row * per_side + column
				indices.append_array([at, at + 1, at + per_side, at + 1, at + per_side + 1, at + per_side])
		_triangles[per_side] = indices
	return _triangles[per_side]


## The height of the ground, or of what covers it, at each tile corner of a square: row by row along x.
func _corner_heights(corner: Vector3, per_side: int) -> PackedFloat32Array:
	var stream: Node = ConnectionManager.chunk_stream
	if stream != null:
		return stream.CornerHeights(corner, per_side)

	var level := PackedFloat32Array()
	level.resize(per_side * per_side)
	level.fill(corner.y)
	return level
