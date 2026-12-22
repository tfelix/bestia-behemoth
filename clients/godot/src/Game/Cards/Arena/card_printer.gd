class_name CardPrinter
extends Node

## Prints card faces onto textures, as an interface node cannot lie on a table. A print has mipmaps, so small and
## tilted text does not flicker. Each face is printed once and shared by every copy of the card.

const _CARD_SHADER := preload("res://Game/Cards/Arena/Shader/card.gdshader")
const _BACK_SHADER := preload("res://Game/Cards/Booster/card_turn.gdshader")
const _FULL_WIDTH := 460
const _FIELD_WIDTH := 400
const _BACK_WIDTH := 320
const _RIM := Color(0.05, 0.045, 0.06)
## A container has laid out its children after this many frames.
const _LAYOUT_FRAMES := 2

var _materials: Dictionary[String, ShaderMaterial] = {}


## The whole card as it is held in the hand.
func full(rules_id: int) -> ShaderMaterial:
	return _printed("full %d" % rules_id, rules_id, func() -> Control:
		var face := CardFace.new()
		face.rules_id = rules_id
		face.width = _FULL_WIDTH
		face.is_plain = true
		face.size = Vector2(_FULL_WIDTH, roundf(_FULL_WIDTH * CardFace.ASPECT))
		return face)


## The short version that lies on the field.
func field(rules_id: int, keywords: Array[String]) -> ShaderMaterial:
	return _printed("field %d %s" % [rules_id, ",".join(keywords)], rules_id, func() -> Control:
		var face := FieldFace.new()
		face.rules_id = rules_id
		face.keywords = keywords
		var shape: Vector2 = ArenaCard.SIZES[ArenaCard.Look.FIELD]
		face.size = Vector2(_FIELD_WIDTH, roundf(_FIELD_WIDTH * shape.y / shape.x))
		return face)


func back() -> ShaderMaterial:
	return _printed("back", 0, func() -> Control:
		var paint := ShaderMaterial.new()
		paint.shader = _BACK_SHADER
		paint.set_shader_parameter("card_share", Vector2.ONE)
		paint.set_shader_parameter("shadow_strength", 0.0)
		var rect := ColorRect.new()
		rect.material = paint
		rect.size = Vector2(_BACK_WIDTH, roundf(_BACK_WIDTH * CardFace.ASPECT))
		return rect)


func rim() -> ShaderMaterial:
	if not _materials.has("rim"):
		_materials["rim"] = _material(_RIM)
	return _materials["rim"]


## Shows the card's plain colour until the print is done, a few frames later.
func _printed(key: String, rules_id: int, make_face: Callable) -> ShaderMaterial:
	if not _materials.has(key):
		var element: String = CardCatalog.card(rules_id).get("element", "normal")
		_materials[key] = _material(CardFace.ELEMENT_COLORS.get(element, CardFace.ELEMENT_COLORS["normal"]).darkened(0.6))
		_print(make_face.call(), _materials[key])
		var foil := CardFace.foil_of(rules_id)
		if rules_id != 0 and foil != null:
			CardArt.copy_foil(foil, _materials[key])
			_materials[key].set_shader_parameter("is_foil", true)
			_materials[key].set_shader_parameter("cut", float(rules_id))
	return _materials[key]


func _material(tint: Color) -> ShaderMaterial:
	var paint := ShaderMaterial.new()
	paint.shader = _CARD_SHADER
	paint.set_shader_parameter("paper_tint", tint)
	return paint


func _print(face: Control, onto: ShaderMaterial) -> void:
	var press := SubViewport.new()
	press.size = Vector2i(face.size)
	press.transparent_bg = true
	press.disable_3d = true
	press.gui_disable_input = true
	press.render_target_update_mode = SubViewport.UPDATE_ALWAYS
	press.add_child(face)
	add_child(press)
	for frame in _LAYOUT_FRAMES:
		await get_tree().process_frame
	await RenderingServer.frame_post_draw
	var picture := press.get_texture().get_image()
	if "picture_frame" in face:
		var frame: Control = face.picture_frame
		var corner := frame.global_position / face.size
		var end := corner + frame.size / face.size
		onto.set_shader_parameter("foil_from", corner)
		onto.set_shader_parameter("foil_to", end)
		onto.set_shader_parameter("aspect", face.size.y / face.size.x)
	press.queue_free()
	# Without a renderer, as in a headless run, there is no picture.
	if picture == null or picture.is_empty():
		return
	picture.generate_mipmaps()
	onto.set_shader_parameter("face", ImageTexture.create_from_image(picture))
	onto.set_shader_parameter("paper_tint", Color.WHITE)
