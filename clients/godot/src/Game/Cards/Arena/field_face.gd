class_name FieldFace
extends PanelContainer

## The face of a card that lies on the field: its picture as large as it gets, the name above it and its keywords as
## icons. The rules text is left to the large card shown on hover.

const _NAME_HEIGHT := 46
const _ICON := 58

var rules_id := 0
var keywords: Array[String] = []
var picture_frame: Control


func _ready() -> void:
	var card := CardCatalog.card(rules_id)
	var tint: Color = CardFace.ELEMENT_COLORS.get(card.get("element", "normal"), CardFace.ELEMENT_COLORS["normal"])
	add_theme_stylebox_override("panel", _frame(tint))
	var column := UiStyle.vbox(5)
	add_child(column)
	column.add_child(_title(card.get("name", "?")))

	picture_frame = Control.new()
	picture_frame.clip_contents = true
	picture_frame.size_flags_vertical = Control.SIZE_EXPAND_FILL
	column.add_child(picture_frame)
	var frame_size := size - Vector2(26, 26 + _NAME_HEIGHT + 5)
	CardArt.hang(picture_frame, frame_size, rules_id, tint)
	picture_frame.add_child(_keyword_row(tint, frame_size.y))


func _frame(tint: Color) -> StyleBoxFlat:
	var box := UiStyle.flat(tint.darkened(0.62), 16, 13, tint.lerp(Color.BLACK, 0.12), 8)
	box.content_margin_top = 13
	box.content_margin_bottom = 13
	return box


func _title(card_name: String) -> Label:
	var title := UiStyle.label(card_name, 30, UiStyle.TEXT)
	title.custom_minimum_size.y = _NAME_HEIGHT
	title.clip_text = true
	title.add_theme_constant_override("outline_size", 6)
	title.add_theme_color_override("font_outline_color", Color(0, 0, 0, 0.6))
	var font := title.get_theme_font("font")
	var font_size := 30
	while font_size > 19 and font.get_string_size(card_name, HORIZONTAL_ALIGNMENT_LEFT, -1, font_size).x > size.x - 40:
		font_size -= 1
	title.add_theme_font_size_override("font_size", font_size)
	return title


func _keyword_row(tint: Color, picture_height: float) -> Control:
	var row := UiStyle.hbox(5)
	for keyword in keywords:
		var badge := PanelContainer.new()
		badge.add_theme_stylebox_override("panel", UiStyle.flat(Color(0.05, 0.05, 0.06, 0.88), 10, 6, tint.lightened(0.35), 2))
		var icon := TextureRect.new()
		icon.texture = CardKeywords.icon(keyword)
		icon.custom_minimum_size = Vector2.ONE * (_ICON - 10)
		icon.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
		badge.add_child(icon)
		row.add_child(badge)
	row.position = Vector2(6, picture_height - _ICON - 8)
	return row
