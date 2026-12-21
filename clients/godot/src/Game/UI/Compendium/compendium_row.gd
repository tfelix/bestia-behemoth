class_name CompendiumRow
extends PanelContainer

## One seen species in the compendium list: its painting, number and name, and below them the levels it spawns
## at and its kind. A caught species carries a mark.

signal picked(species_id: int)

const _PORTRAIT_SIZE := 64

var species_id: int = 0

var _portrait: TextureRect
var _number: Label
var _name: Label
var _levels: PanelContainer
var _kind: Label
var _caught: Label
var _selected := false
var _hovered := false


func _init() -> void:
	mouse_filter = Control.MOUSE_FILTER_STOP
	mouse_default_cursor_shape = Control.CURSOR_POINTING_HAND

	var line := UiStyle.hbox(10)
	add_child(line)

	_portrait = TextureRect.new()
	_portrait.custom_minimum_size = Vector2(_PORTRAIT_SIZE, _PORTRAIT_SIZE)
	_portrait.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	_portrait.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
	# A painting shrinks to an eighth of its size here; mipmaps keep it from aliasing. The detail portrait
	# stays without them, since trilinear filtering blurs it at its milder shrink.
	_portrait.texture_filter = CanvasItem.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS
	_portrait.mouse_filter = Control.MOUSE_FILTER_IGNORE
	line.add_child(CompendiumPanel.parchment_frame(_portrait, 2))

	var text := UiStyle.vbox(6)
	text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	text.alignment = BoxContainer.ALIGNMENT_CENTER
	line.add_child(text)

	var title := UiStyle.hbox(6)
	text.add_child(title)
	_number = UiStyle.label("", 11, UiStyle.MUTED)
	title.add_child(_number)
	_name = UiStyle.label("", 15)
	_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_name.clip_text = true
	_name.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	title.add_child(_name)

	var facts := UiStyle.hbox(8)
	text.add_child(facts)
	_levels = CompendiumPanel.chip("", UiStyle.GOLD)
	facts.add_child(_levels)
	_kind = UiStyle.label("", 11, UiStyle.MUTED)
	facts.add_child(_kind)

	_caught = UiStyle.label("◆", 13, UiStyle.ACCENT)
	_caught.tooltip_text = tr("COMPENDIUM_CAUGHT")
	_caught.mouse_filter = Control.MOUSE_FILTER_PASS
	line.add_child(UiStyle.margin(_caught, 0, 0, 4, 0))

	mouse_entered.connect(func() -> void: _set_hovered(true))
	mouse_exited.connect(func() -> void: _set_hovered(false))
	_restyle()


func show_species(species: BestiaResource, number_label: String, caught: bool) -> void:
	species_id = species.bestia_id
	_portrait.texture = species.get_portrait()
	_number.text = number_label
	_name.text = tr(species.name_key)
	CompendiumPanel.set_chip(_levels, CompendiumPanel.levels_text(species), UiStyle.GOLD)
	_kind.text = tr("BESTIA_KIND_" + species.kind)
	_caught.visible = caught


func set_selected(selected: bool) -> void:
	_selected = selected
	_restyle()


func _gui_input(event: InputEvent) -> void:
	var click := event as InputEventMouseButton
	if click != null and click.pressed and click.button_index == MOUSE_BUTTON_LEFT:
		picked.emit(species_id)
		accept_event()


func _set_hovered(hovered: bool) -> void:
	_hovered = hovered
	_restyle()


## The selected row is outlined and carries a bar on its left edge, so it is found at a glance in a long list.
func _restyle() -> void:
	var background := UiStyle.ROW_HOVER_BG if _hovered or _selected else UiStyle.ROW_BG
	var box := UiStyle.flat(background, 6, 5, UiStyle.ACCENT, 1 if _selected else 0)
	box.content_margin_top = 5
	box.content_margin_bottom = 5
	if _selected:
		box.border_width_left = 3
	add_theme_stylebox_override("panel", box)
