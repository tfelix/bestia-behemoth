class_name CardArt

## The picture on a card. A species card shows the species' painting from the compendium; any other card has none yet
## and gets a mood in its element's colours instead.

const _ELEMENT_SHADER := preload("res://Game/Cards/element_art.gdshader")
const _ELEMENT_ON_FOIL_SHADER := preload("res://Game/Cards/element_art_on_foil.gdshader")
## The paintings fade out into white paper, so a card shows only their middle.
const _PAINTED_WIDTH := 0.74
const _PAINTED_CENTRE := Vector2(0.5, 0.49)

static var _species: Dictionary[int, BestiaResource] = {}
static var _are_species_known := false


## Null for a card without a painting.
static func painting(rules_id: int) -> Texture2D:
	_learn_species()
	var species: BestiaResource = _species.get(rules_id)
	return species.portrait if species != null else null


## Fills [param frame], whose size does not change afterwards, with the card's picture, which is printed on
## [param foil] unless that is null.
static func hang(frame: Control, frame_size: Vector2, rules_id: int, tint: Color, foil: ShaderMaterial = null) -> Control:
	var painted := painting(rules_id)
	var picture: Control
	if painted != null:
		var part := AtlasTexture.new()
		part.atlas = painted
		var width := painted.get_width() * _PAINTED_WIDTH
		var region := Vector2(width, width * frame_size.y / frame_size.x)
		part.region = Rect2(painted.get_size() * _PAINTED_CENTRE - region / 2.0, region)
		part.filter_clip = true
		var shown := TextureRect.new()
		shown.texture = part
		shown.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
		shown.texture_filter = CanvasItem.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS
		shown.material = foil
		picture = shown
	else:
		var mood := ColorRect.new()
		var paint := ShaderMaterial.new()
		paint.shader = _ELEMENT_SHADER if foil == null else _ELEMENT_ON_FOIL_SHADER
		if foil != null:
			copy_foil(foil, paint)
		paint.set_shader_parameter("tint", tint)
		paint.set_shader_parameter("variant", float(rules_id))
		paint.set_shader_parameter("aspect", frame_size.x / frame_size.y)
		mood.material = paint
		picture = mood
	picture.mouse_filter = Control.MOUSE_FILTER_IGNORE
	picture.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	frame.add_child(picture)
	return picture


## A second shader on the same foil, as a node has only one material.
static func copy_foil(foil: ShaderMaterial, onto: ShaderMaterial) -> void:
	for uniform in foil.shader.get_shader_uniform_list():
		var value: Variant = foil.get_shader_parameter(uniform.name)
		if value != null:
			onto.set_shader_parameter(uniform.name, value)


static func _learn_species() -> void:
	if _are_species_known:
		return
	_are_species_known = true
	var by_name_key := {}
	for species: BestiaResource in BestiaDB.get_instance().all_bestias():
		by_name_key[species.name_key] = species
	for item in ItemDB.get_instance().all_items():
		var species: BestiaResource = by_name_key.get("BESTIA_" + item.card_species.to_upper())
		if species != null and species.portrait != null:
			_species[item.card_rules_id] = species
