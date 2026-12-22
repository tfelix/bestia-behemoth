class_name GroundMark
extends Node3D

## A picture lying on the ground, always in its own colour whatever the light. A decal follows the terrain without
## painting whoever stands there. What it cannot be projected onto gets a quad: grass, whose upright blades would tear
## the lines into streaks, and whatever covers the ground, which is water or a built floor.

## Keeps the quad clear of the cover it lies on, in metres.
const _ABOVE_COVER := 0.04

## How much of the decal's colour the daylight lights. The rest it glows with, so it is as bright by day as by night.
const _LIT := 0.1

## Drawn in white with a dark rim: the colour tints the white and leaves the rim, which is what shows on pale ground.
@export var picture: Texture2D

var _slope := Vector2.ZERO

@onready var _decal: Decal = $Decal
@onready var _grass_quad: MeshInstance3D = $GrassQuad
@onready var _cover_quad: MeshInstance3D = $CoverQuad


func _ready() -> void:
	_decal.texture_albedo = picture
	_decal.texture_emission = picture
	for quad: MeshInstance3D in [_grass_quad, _cover_quad]:
		_material_of(quad).albedo_texture = picture


## [param slope] is how far the ground rises per metre along x and z. [param cover_top] is the height of what covers
## the ground there, or NAN where it is bare.
func lie_at(ground: Vector3, slope: Vector2, cover_top: float) -> void:
	var is_bare := is_nan(cover_top)
	global_position = ground if is_bare else Vector3(ground.x, cover_top + _ABOVE_COVER, ground.z)
	_slope = slope
	_decal.visible = is_bare
	_grass_quad.visible = is_bare
	_cover_quad.visible = not is_bare


## [param width] is that of the whole picture, in metres.
func paint(width: float, color: Color, opacity: float) -> void:
	visible = opacity > 0.0

	_decal.size = Vector3(width, _decal.size.y, width)
	_decal.modulate = Color((color.srgb_to_linear() * _LIT).linear_to_srgb(), opacity)
	_decal.emission_energy = opacity * (1.0 - _LIT) / _LIT

	# Sheared rather than tilted, so from above it covers the same ground as the decal.
	_grass_quad.basis = Basis(Vector3(1, _slope.x, 0) * width, Vector3.UP, Vector3(0, _slope.y, 1) * width)
	_cover_quad.basis = Basis.from_scale(Vector3(width, 1, width))
	for quad: MeshInstance3D in [_grass_quad, _cover_quad]:
		_material_of(quad).albedo_color = Color(color, opacity)


func _material_of(quad: MeshInstance3D) -> StandardMaterial3D:
	return quad.material_override
