class_name CardFace
extends PanelContainer

## The front of one First Hunt card: a frame in its element's colour, name and cost pips, an art box, the kind line
## with the rarity gem, the rules text, and attack and health for a Bestia.
##
## Every size follows [member width], so the large hover preview is the same card drawn bigger, not scaled: scaled
## text would blur.

const ASPECT := 1.4
const BASE_WIDTH := 180.0
const PREVIEW_WIDTH := 300

const ELEMENT_COLORS := {
	"fire": Color(0.86, 0.36, 0.22),
	"water": Color(0.25, 0.52, 0.86),
	"earth": Color(0.55, 0.42, 0.25),
	"wind": Color(0.40, 0.72, 0.52),
	"holy": Color(0.92, 0.80, 0.42),
	"shadow": Color(0.48, 0.32, 0.62),
	"normal": Color(0.62, 0.62, 0.66),
}

const RARITY_COLORS := {
	"COMMON": Color(0.78, 0.78, 0.80),
	"UNCOMMON": Color(0.55, 0.78, 0.92),
	"RARE": Color(1.0, 0.82, 0.35),
	"ULTRA_RARE": Color(0.95, 0.45, 0.85),
}

## The holographic foil of every card that mobs and bosses drop in the world.
const _DROPPED_FOIL := preload("res://Game/Cards/Foil/glitter_foil.tres")
## The foil of any other card, by its rarity.
const _RARITY_FOILS := {
	"RARE": preload("res://Game/Cards/Foil/sheen_foil.tres"),
	"ULTRA_RARE": preload("res://Game/Cards/Foil/streak_foil.tres"),
}

## How far a foil card leans when the mouse is at its edge, in radians.
const _HOVER_LEAN := 0.35
## The dark frame carries the name and the kind line, so its foil is held back.
const _FRAME_SHINE := 0.55

## The card's id in the rules file.
@export var rules_id := 0:
	set(value):
		rules_id = value
		if is_node_ready():
			_build()

@export var width := 180:
	set(value):
		width = value
		if is_node_ready():
			_build()

## Shows a large copy of the card next to the mouse while it hovers.
@export var preview_on_hover := false

## Prints the card on this foil instead of its own.
@export var foil: ShaderMaterial:
	set(value):
		foil = value
		if is_node_ready():
			_build()

## Leaves the foil out, for a card in the arena: there the light plays on the card itself.
var is_plain := false
var picture_frame: Control

## How far the card leans toward the light, in radians. Only a foil shows it.
var lean := Vector2.ZERO:
	set(value):
		lean = value
		for part in _foiled:
			part.set_instance_shader_parameter("lean", value)

## Darkens the card, its foil included, which [member CanvasItem.modulate] alone would leave shining.
var dimmed := Color.WHITE:
	set(value):
		dimmed = value
		modulate = value
		for part in _foiled:
			part.set_instance_shader_parameter("dimmed", Vector3(value.r, value.g, value.b))

var _preview: CardFace
## The parts of the card printed on foil.
var _foiled: Array[Control] = []
var _hovered := false


func _ready() -> void:
	mouse_entered.connect(_set_hovered.bind(true))
	mouse_exited.connect(_set_hovered.bind(false))
	_build()


func _exit_tree() -> void:
	_hide_preview()


func _build() -> void:
	for child in get_children():
		remove_child(child)
		child.queue_free()

	var card := CardCatalog.card(rules_id)
	var element: String = card.get("element", "normal")
	var tint: Color = ELEMENT_COLORS.get(element, ELEMENT_COLORS["normal"])
	custom_minimum_size = Vector2(width, round(width * ASPECT))
	add_theme_stylebox_override("panel", UiStyle.flat(tint.darkened(0.72), _px(10), _px(7), tint, _px(4)))

	var column := UiStyle.vbox(_px(5))
	add_child(column)
	column.add_child(_title_bar(card, tint))
	var paper: ShaderMaterial = null
	if not is_plain:
		paper = foil if foil != null else foil_of(rules_id)
	picture_frame = _art_box(tint)
	var picture := CardArt.hang(picture_frame, Vector2(width - _px(12), picture_frame.custom_minimum_size.y), rules_id, tint, paper)
	column.add_child(picture_frame)
	column.add_child(_kind_line(card, element))
	column.add_child(_rules_box(card))
	if card.get("kind", "") == "bestia":
		column.add_child(_strength(card, tint))

	_print_on_foil(paper, picture)
	column.sort_children.connect(_place_foil.bind(column, picture))


## Null for a card that is printed on plain paper.
static func foil_of(card_rules_id: int) -> ShaderMaterial:
	if CardCatalog.is_dropped_by_mobs(card_rules_id):
		return _DROPPED_FOIL
	return _RARITY_FOILS.get(CardCatalog.rarity(card_rules_id))


func _print_on_foil(foil_material: ShaderMaterial, picture: Control) -> void:
	material = foil_material
	_foiled.clear()
	if foil_material != null:
		_foiled = [self, picture]
		set_instance_shader_parameter("shine", _FRAME_SHINE)
	for part in _foiled:
		part.set_instance_shader_parameter("cut", float(rules_id))
		part.set_instance_shader_parameter("lean", lean)
		part.set_instance_shader_parameter("dimmed", Vector3(dimmed.r, dimmed.g, dimmed.b))
	set_process(not _foiled.is_empty())


## Tells every part where it lies on the card, so the pattern runs across all of them.
func _place_foil(column: Control, picture: Control) -> void:
	for part in _foiled:
		part.set_instance_shader_parameter("card_size", size)
	picture.set_instance_shader_parameter("part_offset", column.position + picture_frame.position)


func _title_bar(card: Dictionary, tint: Color) -> Control:
	var bar := UiStyle.hbox(_px(4))
	# Fixed, so a shrunk name does not move the art box up.
	bar.custom_minimum_size.y = _px(20)
	var pips := UiStyle.hbox(_px(2))
	if card.get("x", false):
		pips.add_child(_pip(ELEMENT_COLORS["normal"], "X"))
	# Colourless pips first, as the cost text reads.
	var cost: Dictionary = card.get("cost", {})
	for pip_element in cost.keys():
		if pip_element == "normal":
			pips.add_child(_pip(ELEMENT_COLORS["normal"], str(int(cost[pip_element]))))
	for pip_element in cost.keys():
		if pip_element != "normal":
			for i in int(cost[pip_element]):
				pips.add_child(_pip(ELEMENT_COLORS.get(pip_element, tint), ""))
	pips.tooltip_text = card.get("cost_text", "")

	var card_name: String = card.get("name", "?")
	var pips_width := pips.get_child_count() * (_px(14) + _px(2))
	var title := UiStyle.label(card_name, _fitting_size(card_name, width - _px(22) - pips_width), UiStyle.TEXT)
	title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	title.clip_text = true
	title.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	title.size_flags_vertical = Control.SIZE_FILL
	bar.add_child(title)
	bar.add_child(pips)
	return bar


## The largest name size up to 14 that fits [param room], so a long name shrinks instead of losing its end.
func _fitting_size(text: String, room: float) -> int:
	var font := ThemeDB.fallback_font
	var font_size := _px(14)
	while font_size > _px(9) and font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, font_size).x > room:
		font_size -= 1
	return font_size


## A mana pip. Colourless mana is one grey pip with its count, as "3 any" reads better than three grey dots.
func _pip(color: Color, glyph: String) -> Control:
	var pip := PanelContainer.new()
	pip.custom_minimum_size = Vector2(_px(14), _px(14))
	pip.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	pip.mouse_filter = Control.MOUSE_FILTER_PASS
	pip.add_theme_stylebox_override("panel", UiStyle.flat(color, _px(7), 0, color.lightened(0.4), max(1, _px(1))))
	if glyph != "":
		var label := UiStyle.label(glyph, _px(10), Color(0.08, 0.08, 0.1))
		label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
		label.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
		pip.add_child(label)
	return pip


func _art_box(tint: Color) -> Control:
	var art := Panel.new()
	art.custom_minimum_size = Vector2(0, round(width * 0.62))
	art.mouse_filter = Control.MOUSE_FILTER_PASS
	art.add_theme_stylebox_override("panel", UiStyle.flat(tint.darkened(0.45), _px(4), 0, tint.darkened(0.2), max(1, _px(1))))
	art.clip_contents = true
	return art


func _kind_line(card: Dictionary, element: String) -> Control:
	var line := UiStyle.hbox(_px(4))
	var element_key := "CARD_COLORLESS" if element == "normal" else "ELEMENT_" + element.to_upper()
	var kind := "%s · %s" % [tr("CARD_KIND_" + str(card.get("kind", "")).to_upper()), tr(element_key)]
	var label := UiStyle.label(kind, _px(11), UiStyle.MUTED)
	label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	line.add_child(label)

	var rarity := CardCatalog.rarity(rules_id)
	if rarity != "":
		line.add_child(_gem(rarity))
	return line


## A small diamond in the rarity's colour.
func _gem(rarity: String) -> Control:
	var holder := Control.new()
	holder.custom_minimum_size = Vector2(_px(12), _px(12))
	holder.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	holder.tooltip_text = tr("CARD_RARITY_" + rarity)
	holder.mouse_filter = Control.MOUSE_FILTER_PASS

	var gem := Panel.new()
	gem.size = Vector2(_px(8), _px(8))
	gem.position = Vector2(_px(2), _px(2))
	gem.pivot_offset = gem.size / 2.0
	gem.rotation_degrees = 45.0
	gem.mouse_filter = Control.MOUSE_FILTER_IGNORE
	var color: Color = RARITY_COLORS.get(rarity, UiStyle.MUTED)
	gem.add_theme_stylebox_override("panel", UiStyle.flat(color, 0, 0, color.lightened(0.5), max(1, _px(1))))
	holder.add_child(gem)
	return holder


func _rules_box(card: Dictionary) -> Control:
	var box := PanelContainer.new()
	box.size_flags_vertical = Control.SIZE_EXPAND_FILL
	box.mouse_filter = Control.MOUSE_FILTER_PASS
	box.add_theme_stylebox_override("panel", UiStyle.flat(Color(0.9, 0.87, 0.8), _px(4), _px(6)))
	var text := UiStyle.label(card.get("text", ""), _px(11), Color(0.12, 0.11, 0.1))
	text.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	text.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	box.add_child(text)
	return box


func _strength(card: Dictionary, tint: Color) -> Control:
	var line := UiStyle.hbox(0)
	line.alignment = BoxContainer.ALIGNMENT_END
	var badge := PanelContainer.new()
	badge.add_theme_stylebox_override("panel", UiStyle.flat(tint.darkened(0.3), _px(4), _px(4), tint, max(1, _px(1))))
	badge.add_child(UiStyle.label("%d / %d" % [int(card.get("attack", 0)), int(card.get("health", 0))], _px(13)))
	line.add_child(badge)
	return line


func _px(base: float) -> int:
	return int(round(base * width / BASE_WIDTH))


## A hovered card leans after the mouse, and its preview with it.
func _process(delta: float) -> void:
	var wanted := Vector2.ZERO
	if _hovered:
		wanted = (get_local_mouse_position() / size - Vector2(0.5, 0.5)) * 2.0 * _HOVER_LEAN
	if lean.is_equal_approx(wanted):
		return
	lean = lean.lerp(wanted, 1.0 - exp(-delta * 8.0))
	if _preview != null:
		_preview.lean = lean


func _set_hovered(hovered: bool) -> void:
	_hovered = hovered
	if hovered:
		_show_preview()
	else:
		_hide_preview()


func _show_preview() -> void:
	if not preview_on_hover or _preview != null:
		return
	_preview = CardFace.new()
	_preview.rules_id = rules_id
	_preview.width = PREVIEW_WIDTH
	_preview.foil = foil
	_preview.top_level = true
	_preview.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(_preview)
	# It leans with this card, not on its own.
	_preview.set_process(false)
	_preview.global_position = _preview_spot()


## Beside the card, on whichever side the screen has room for the preview.
func _preview_spot() -> Vector2:
	var screen := get_viewport_rect().size
	var preview_size := Vector2(PREVIEW_WIDTH, round(PREVIEW_WIDTH * ASPECT))
	var rect := get_global_rect()
	var x := rect.end.x + 12.0
	if x + preview_size.x > screen.x:
		x = rect.position.x - 12.0 - preview_size.x
	var y := clampf(rect.position.y, 0.0, max(0.0, screen.y - preview_size.y))
	return Vector2(x, y)


func _hide_preview() -> void:
	if _preview != null:
		_preview.queue_free()
		_preview = null
