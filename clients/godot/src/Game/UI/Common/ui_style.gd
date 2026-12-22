class_name UiStyle
extends RefCounted

## Builders for windows made in code rather than in scenes, and the colours they use. Party, guild, auction and
## most other runtime-built windows make their rows here, one per entry, so a scene per row would only be a
## second copy of what these make.
##
## Nothing here owns a colour. The interface tokens are the Palette type of [code]Theme/bestia_theme.tres[/code]
## and the bar fills are its HpBar, ManaBar and ExpBar variations; the colours that mean something in the
## game come from [GamePalette]. Change them there and the windows built here follow.

const _THEME: Theme = preload("res://Theme/bestia_theme.tres")

## The theme variations [method label] picks from: a label whose size and colour match one of these takes the
## variation instead of its own overrides, so editing the variation in the theme restyles it too.
const _LABEL_VARIATIONS: Array[StringName] = [
	&"Caption", &"SmallLabel", &"SmallMutedLabel", &"BodyLabel", &"MenuMutedLabel", &"DangerLabel",
	&"AccentHeading", &"AccentBodyLabel", &"AccentSmallLabel"
]

static var PANEL_BG: Color = _token(&"surface")
static var ROW_BG: Color = _token(&"raised")
static var ROW_HOVER_BG: Color = _token(&"raised_hover")
## The player's own row, so it is found at a glance in a long list.
static var SELF_BORDER: Color = _token(&"accent")
static var BAR_BG: Color = _token(&"deep")
static var TEXT: Color = _token(&"text")
static var MUTED: Color = _token(&"muted")
static var BORDER: Color = _token(&"border")
static var ACCENT: Color = _token(&"accent")
static var DANGER: Color = _token(&"danger")

static var HP_FILL: Color = _bar_fill(&"HpBar")
static var MANA_FILL: Color = _bar_fill(&"ManaBar")
static var EXP_FILL: Color = _bar_fill(&"ExpBar")

## Money, and the owner's and the leader's mark.
static var GOLD: Color = GamePalette.current().gold
static var ONLINE: Color = GamePalette.current().online
static var OFFLINE: Color = GamePalette.current().offline
## Guild chat, and guild members on the map.
static var GUILD: Color = GamePalette.current().guild
## Orange, for an announcement to everyone online: in the chat and on its banner.
static var ANNOUNCEMENT: Color = GamePalette.current().announcement

static var _label_variation_of: Dictionary = _label_variations()


static func _token(name: StringName) -> Color:
	return _THEME.get_color(name, &"Palette")


static func _bar_fill(variation: StringName) -> Color:
	return (_THEME.get_stylebox(&"fill", variation) as StyleBoxFlat).bg_color


static func _label_variations() -> Dictionary:
	var by_look := {}
	for variation in _LABEL_VARIATIONS:
		var size := _THEME.default_font_size
		if _THEME.has_font_size(&"font_size", variation):
			size = _THEME.get_font_size(&"font_size", variation)
		var color := _THEME.get_color(&"font_color", &"Label")
		if _THEME.has_color(&"font_color", variation):
			color = _THEME.get_color(&"font_color", variation)
		by_look[_look(size, color)] = variation
	return by_look


static func _look(font_size: int, color: Color) -> String:
	return "%d %s" % [font_size, color.to_html()]


static func flat(bg: Color, radius: int = 4, padding: int = 6, border_color: Color = Color.TRANSPARENT, border: int = 0) -> StyleBoxFlat:
	var box := StyleBoxFlat.new()
	box.bg_color = bg
	box.set_corner_radius_all(radius)
	box.content_margin_left = padding
	box.content_margin_right = padding
	box.content_margin_top = maxi(padding - 2, 0)
	box.content_margin_bottom = maxi(padding - 2, 0)
	if border > 0:
		box.border_color = border_color
		box.set_border_width_all(border)
	return box


## The theme's button frame in other colours, for a button that stands on parchment or paper.
static func framed(fill: Color, line: Color, padding: int = 8) -> FrameStyleBox:
	var box: FrameStyleBox = _THEME.get_stylebox("normal", "Button").duplicate()
	box.fill = fill
	box.line = line
	box.content_margin_left = padding
	box.content_margin_right = padding
	box.content_margin_top = maxi(padding - 2, 0)
	box.content_margin_bottom = maxi(padding - 2, 0)
	return box


## A thin bar with no number on it; the exact values go in its tooltip, see [method set_bar].
static func bar(fill: Color, height: int) -> ProgressBar:
	var progress := ProgressBar.new()
	progress.show_percentage = false
	progress.custom_minimum_size = Vector2(0, height)
	progress.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	progress.mouse_filter = Control.MOUSE_FILTER_PASS

	var background := flat(BAR_BG, 2, 0)
	var filled := flat(fill, 2, 0)
	progress.add_theme_stylebox_override("background", background)
	progress.add_theme_stylebox_override("fill", filled)
	return progress


## A maximum of 0 would draw the bar full, so an unknown pool reads as empty.
static func set_bar(progress: ProgressBar, current: int, maximum: int) -> void:
	progress.max_value = maxi(maximum, 1)
	progress.value = clampi(current, 0, maxi(maximum, 0))
	progress.tooltip_text = "%d / %d" % [current, maximum]


static func label(text: String = "", font_size: int = 13, color: Color = TEXT) -> Label:
	var lbl := Label.new()
	lbl.text = text
	var variation: StringName = _label_variation_of.get(_look(font_size, color), &"")
	if variation != &"":
		lbl.theme_type_variation = variation
	else:
		lbl.add_theme_font_size_override("font_size", font_size)
		lbl.add_theme_color_override("font_color", color)
	lbl.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	return lbl


## A small round light: online or not.
static func dot(color: Color) -> Panel:
	var light := Panel.new()
	light.custom_minimum_size = Vector2(8, 8)
	light.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	light.mouse_filter = Control.MOUSE_FILTER_PASS
	light.add_theme_stylebox_override("panel", flat(color, 4, 0))
	return light


static func set_dot(light: Panel, color: Color) -> void:
	light.add_theme_stylebox_override("panel", flat(color, 4, 0))


## A flat, square button for a single glyph, such as the kick cross: the theme's GlyphButton, drawn in
## [param color] when that is not the variation's own.
static func glyph_button(glyph: String, tooltip: String, color: Color = MUTED) -> Button:
	var button := Button.new()
	button.text = glyph
	button.flat = true
	button.tooltip_text = tooltip
	button.custom_minimum_size = Vector2(20, 20)
	button.focus_mode = Control.FOCUS_NONE
	button.theme_type_variation = &"GlyphButton"
	if color != MUTED:
		button.add_theme_color_override("font_color", color)
	return button


static func margin(child: Control, left: int, top: int, right: int, bottom: int) -> MarginContainer:
	var container := MarginContainer.new()
	container.add_theme_constant_override("margin_left", left)
	container.add_theme_constant_override("margin_top", top)
	container.add_theme_constant_override("margin_right", right)
	container.add_theme_constant_override("margin_bottom", bottom)
	container.add_child(child)
	return container


static func hbox(separation: int = 6) -> HBoxContainer:
	var box := HBoxContainer.new()
	box.add_theme_constant_override("separation", separation)
	return box


static func vbox(separation: int = 6) -> VBoxContainer:
	var box := VBoxContainer.new()
	box.add_theme_constant_override("separation", separation)
	return box


static func spacer() -> Control:
	var space := Control.new()
	space.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	space.mouse_filter = Control.MOUSE_FILTER_IGNORE
	return space


## English grouping, the only locale the client ships: 1067 reads 1,067.
static func group_digits(amount: int) -> String:
	var digits := str(amount)
	var grouped := ""
	while digits.length() > 3:
		grouped = "," + digits.right(3) + grouped
		digits = digits.left(-3)
	return digits + grouped
