extends PanelContainer
class_name SettingsPanel

## The settings window, built in code so the main menu and the in-game ESC menu show the very same one.
##
## Every change applies the moment it is made (so audio can be judged by ear while playing) and is saved
## when the player lets go of a slider or flips a switch. [signal closed] fires for the Back button.
##
## The tabs are sized by the largest of them, hidden ones included, so switching tabs never moves the Back
## button. Its look is the theme's [code]MenuWindow[/code], shared with the main menu and the credits.

signal closed

const _BUS_LABELS := {
	&"Master": "SETTINGS_BUS_MASTER",
	&"Music": "SETTINGS_BUS_MUSIC",
	&"Ambience": "SETTINGS_BUS_AMBIENCE",
	&"Effects": "SETTINGS_BUS_EFFECTS",
	&"Interface": "SETTINGS_BUS_INTERFACE",
}

## The windows a key opens, roughly in the order of the HUD's buttons. Read from the input map rather than
## written out, so the list cannot fall behind a changed binding.
const _WINDOW_KEYS := [
	["SETTINGS_KEY_CHARACTER", &"toggle_character"],
	["SETTINGS_KEY_INVENTORY", &"toggle_inventory"],
	["SETTINGS_KEY_SKILLS", &"toggle_skills"],
	["SETTINGS_KEY_PARTY", &"toggle_party"],
	["SETTINGS_KEY_GUILD", &"toggle_guild"],
	["SETTINGS_KEY_COMPENDIUM", &"toggle_compendium"],
	["SETTINGS_KEY_ORDER", &"toggle_order"],
	["SETTINGS_KEY_EMOTES", &"toggle_emotes"],
	["SETTINGS_KEY_LETTERS", &"toggle_letters"],
	["SETTINGS_KEY_CRAFTING", &"toggle_crafting"],
	["SETTINGS_KEY_MAP", &"toggle_map"],
	["SETTINGS_KEY_MENU", &"ui_cancel"],
]

const _UI_SCALES: Array[float] = [0.8, 0.9, 1.0, 1.1, 1.25, 1.5, 1.75, 2.0]
const _RENDER_SCALES: Array[float] = [0.5, 0.6, 0.7, 0.8, 0.9, 1.0]

const _QUALITY_LABELS := {
	GraphicsSettings.Quality.LOW: "SETTINGS_QUALITY_LOW",
	GraphicsSettings.Quality.MEDIUM: "SETTINGS_QUALITY_MEDIUM",
	GraphicsSettings.Quality.HIGH: "SETTINGS_QUALITY_HIGH",
}

const _OWN_HIGHLIGHT_LABELS := {
	OwnHighlight.Style.RING_AND_OUTLINE: "SETTINGS_OWN_HIGHLIGHT_BOTH",
	OwnHighlight.Style.RING: "SETTINGS_OWN_HIGHLIGHT_RING",
	OwnHighlight.Style.OUTLINE: "SETTINGS_OWN_HIGHLIGHT_OUTLINE",
	OwnHighlight.Style.OFF: "SETTINGS_OWN_HIGHLIGHT_OFF",
}

var _back_button: Button


func _ready() -> void:
	custom_minimum_size = Vector2(680, 0)
	theme_type_variation = &"MenuWindow"

	var column := VBoxContainer.new()
	column.add_theme_constant_override("separation", 18)
	add_child(column)

	var title := Label.new()
	title.text = "SETTINGS_TITLE"
	title.theme_type_variation = &"MenuTitle"
	title.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	column.add_child(title)
	column.add_child(HSeparator.new())

	var tabs := TabContainer.new()
	tabs.custom_minimum_size = Vector2(0, 320)
	tabs.use_hidden_tabs_for_min_size = true
	tabs.size_flags_vertical = Control.SIZE_EXPAND_FILL
	tabs.add_child(_build_audio_tab())
	tabs.add_child(_build_video_tab())
	tabs.add_child(_build_chat_tab())
	tabs.add_child(_build_keys_tab())
	tabs.add_child(_build_language_tab())
	# Crash reports are all there is to it, and only the official server takes any.
	if LoginServer.is_official():
		tabs.add_child(_build_privacy_tab())
	# Hints belong to a master, so the tab only exists in the game.
	var coach := TutorialCoach.get_instance()
	if coach != null:
		tabs.add_child(_build_tutorial_tab(coach))
	column.add_child(tabs)

	_back_button = Button.new()
	_back_button.text = "SETTINGS_BACK"
	_back_button.custom_minimum_size = Vector2(0, 40)
	_back_button.pressed.connect(_on_back_pressed)
	column.add_child(_back_button)


func focus_back() -> void:
	_back_button.grab_focus()


func _build_audio_tab() -> Control:
	var tab := _tab("SETTINGS_TAB_AUDIO")
	var grid := _grid()
	tab.add_child(grid)

	for bus in AudioManager.BUSES:
		grid.add_child(_name_label(_BUS_LABELS.get(bus, String(bus))))
		grid.add_child(_volume_slider(bus))
	return tab


func _volume_slider(bus: StringName) -> Control:
	var row := HBoxContainer.new()
	row.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	row.add_theme_constant_override("separation", 12)

	var slider := HSlider.new()
	slider.min_value = 0.0
	slider.max_value = 1.0
	slider.step = 0.01
	slider.value = AudioManager.volume_of(bus)
	slider.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	slider.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	row.add_child(slider)

	var readout := Label.new()
	readout.custom_minimum_size = Vector2(48, 0)
	readout.horizontal_alignment = HORIZONTAL_ALIGNMENT_RIGHT
	readout.text = _percent(slider.value)
	row.add_child(readout)

	slider.value_changed.connect(func(value: float):
		AudioManager.set_volume(bus, value)
		readout.text = _percent(value)
	)
	# A click on the track moves the slider without a drag to end, so both signals can save.
	slider.drag_ended.connect(func(_changed: bool): SettingsManager.save())
	slider.gui_input.connect(func(event: InputEvent):
		if event is InputEventMouseButton and not event.pressed:
			SettingsManager.save()
	)
	return row


func _build_video_tab() -> Control:
	var tab := _tab("SETTINGS_TAB_VIDEO")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()

	grid.add_child(_name_label("SETTINGS_FULLSCREEN"))
	var fullscreen := _toggle(settings.fullscreen)
	fullscreen.toggled.connect(func(on: bool):
		settings.fullscreen = on
		DisplaySettings.apply()
		SettingsManager.save()
	)
	grid.add_child(fullscreen)

	grid.add_child(_name_label("SETTINGS_VSYNC"))
	var vsync := _toggle(settings.vsync)
	vsync.toggled.connect(func(on: bool):
		settings.vsync = on
		DisplaySettings.apply()
		SettingsManager.save()
	)
	grid.add_child(vsync)

	grid.add_child(_name_label("SETTINGS_UI_SCALE"))
	var ui_scale := _scale_picker(_UI_SCALES, settings.ui_scale, func(scale: float) -> void:
		settings.ui_scale = scale
		DisplaySettings.apply_ui_scale()
	)
	ui_scale.tooltip_text = "SETTINGS_UI_SCALE_TIP"
	grid.add_child(ui_scale)

	grid.add_child(_name_label("SETTINGS_QUALITY"))
	var quality := _picker()
	for level in _QUALITY_LABELS:
		quality.add_item(_QUALITY_LABELS[level], level)
	quality.select(quality.get_item_index(GraphicsSettings.quality()))
	quality.item_selected.connect(func(index: int) -> void:
		settings.graphics_quality = quality.get_item_id(index)
		GraphicsSettings.apply()
		SettingsManager.save()
	)
	grid.add_child(quality)

	grid.add_child(_name_label("SETTINGS_RENDER_SCALE"))
	var render_scale := _scale_picker(_RENDER_SCALES, settings.render_scale, func(scale: float) -> void:
		settings.render_scale = scale
		GraphicsSettings.apply()
	)
	render_scale.tooltip_text = "SETTINGS_RENDER_SCALE_TIP"
	grid.add_child(render_scale)

	grid.add_child(_name_label("SETTINGS_CAMERA_SHAKE"))
	var camera_shake := _toggle(settings.camera_shake)
	camera_shake.tooltip_text = "SETTINGS_CAMERA_SHAKE_TIP"
	camera_shake.toggled.connect(func(on: bool):
		settings.camera_shake = on
		SettingsManager.save()
	)
	grid.add_child(camera_shake)

	grid.add_child(_name_label("SETTINGS_INDOOR_ZOOM"))
	var indoor_zoom := _toggle(settings.indoor_zoom)
	indoor_zoom.tooltip_text = "SETTINGS_INDOOR_ZOOM_TIP"
	indoor_zoom.toggled.connect(func(on: bool):
		settings.indoor_zoom = on
		SettingsManager.save()
	)
	grid.add_child(indoor_zoom)

	grid.add_child(_name_label("SETTINGS_MARKER_COLOR"))
	grid.add_child(_marker_color_picker(settings))

	grid.add_child(_name_label("SETTINGS_OWN_HIGHLIGHT"))
	var own_highlight := _picker()
	own_highlight.tooltip_text = "SETTINGS_OWN_HIGHLIGHT_TIP"
	for style in _OWN_HIGHLIGHT_LABELS:
		own_highlight.add_item(_OWN_HIGHLIGHT_LABELS[style], style)
	own_highlight.select(own_highlight.get_item_index(settings.own_highlight))
	own_highlight.item_selected.connect(func(index: int) -> void:
		settings.own_highlight = own_highlight.get_item_id(index)
		SettingsManager.save()
	)
	grid.add_child(own_highlight)
	return tab


func _marker_color_picker(settings: ClientSettings) -> OptionButton:
	var picker := _picker()
	picker.tooltip_text = "SETTINGS_MARKER_COLOR_TIP"
	var colors := GamePalette.current().move_marker_colors
	var names := colors.keys()
	for color_name: String in names:
		picker.add_icon_item(_swatch(colors[color_name]), "SETTINGS_MARKER_" + color_name.to_upper())
	picker.select(names.find(settings.move_marker_color))
	picker.item_selected.connect(func(index: int) -> void:
		settings.move_marker_color = names[index]
		SettingsManager.save()
	)
	return picker


func _swatch(color: Color) -> Texture2D:
	var image := Image.create(14, 14, false, Image.FORMAT_RGBA8)
	image.fill(color)
	return ImageTexture.create_from_image(image)


## A list of percentages with the one nearest to [param current] chosen. [param choose] takes the picked scale,
## which is saved after it.
func _scale_picker(scales: Array[float], current: float, choose: Callable) -> OptionButton:
	var picker := _picker()
	var nearest := 0
	for index in scales.size():
		picker.add_item(_percent(scales[index]))
		if absf(scales[index] - current) < absf(scales[nearest] - current):
			nearest = index
	picker.select(nearest)
	picker.item_selected.connect(func(index: int) -> void:
		choose.call(scales[index])
		SettingsManager.save()
	)
	return picker


func _picker() -> OptionButton:
	var picker := OptionButton.new()
	picker.custom_minimum_size = Vector2(160, 0)
	picker.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	return picker


func _build_chat_tab() -> Control:
	var tab := _tab("SETTINGS_TAB_CHAT")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()

	grid.add_child(_name_label("SETTINGS_CHAT_FILTER"))
	var filter := _toggle(settings.chat_filter_enabled)
	filter.tooltip_text = "SETTINGS_CHAT_FILTER_TIP"
	filter.toggled.connect(func(on: bool):
		settings.chat_filter_enabled = on
		SettingsManager.save()
	)
	grid.add_child(filter)
	return tab


## The chosen language applies at once to what reads it from now on, such as this window; windows that already
## wrote their text keep it until they are built again.
func _build_language_tab() -> Control:
	var tab := _tab("SETTINGS_TAB_LANGUAGE")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()
	var languages := LanguageSettings.available()

	grid.add_child(_name_label("SETTINGS_LANGUAGE"))
	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 12)
	var picker := OptionButton.new()
	picker.auto_translate_mode = Node.AUTO_TRANSLATE_MODE_DISABLED
	picker.custom_minimum_size = Vector2(160, 0)
	for language in languages:
		picker.add_item(LanguageSettings.native_name(language))
	row.add_child(picker)
	var system := Button.new()
	system.text = "SETTINGS_LANGUAGE_SYSTEM"
	system.tooltip_text = "SETTINGS_LANGUAGE_SYSTEM_TIP"
	row.add_child(system)
	grid.add_child(row)

	grid.add_child(Control.new())
	var note := Label.new()
	grid.add_child(note)

	var show_choice := func() -> void:
		picker.select(languages.find(LanguageSettings.effective()))
		system.disabled = settings.language.is_empty()
		note.text = "SETTINGS_LANGUAGE_FOLLOWS_SYSTEM" if settings.language.is_empty() else "SETTINGS_LANGUAGE_RESTART"
	var choose := func(language: String) -> void:
		settings.language = language
		LanguageSettings.apply()
		SettingsManager.save()
		show_choice.call()
	picker.item_selected.connect(func(index: int) -> void: choose.call(languages[index]))
	system.pressed.connect(func() -> void: choose.call(""))
	show_choice.call()
	return tab


func _build_privacy_tab() -> Control:
	var tab := _tab("SETTINGS_TAB_PRIVACY")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()

	grid.add_child(_name_label("SETTINGS_CRASH_REPORTS"))
	var crash_reports := _toggle(settings.send_crash_reports)
	crash_reports.tooltip_text = "SETTINGS_CRASH_REPORTS_TIP"
	crash_reports.toggled.connect(func(on: bool):
		settings.send_crash_reports = on
		SettingsManager.save()
	)
	grid.add_child(crash_reports)
	return tab


func _build_tutorial_tab(coach: TutorialCoach) -> Control:
	var tab := _tab("SETTINGS_TAB_TUTORIAL")
	var grid := _grid()
	tab.add_child(grid)

	grid.add_child(_name_label("SETTINGS_TUTORIAL_HINTS"))
	var hints := _toggle(coach.hints_enabled())
	hints.toggled.connect(coach.set_hints_enabled)
	grid.add_child(hints)
	# The master is not known yet when the menu is built, so the switch reads its state each time it is shown.
	tab.visibility_changed.connect(func() -> void: hints.set_pressed_no_signal(coach.hints_enabled()))

	grid.add_child(_name_label("SETTINGS_TUTORIAL_SEEN"))
	var reset := Button.new()
	reset.text = "SETTINGS_TUTORIAL_RESET"
	reset.tooltip_text = "SETTINGS_TUTORIAL_RESET_TIP"
	reset.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	reset.pressed.connect(func() -> void:
		coach.reset_hints()
		hints.set_pressed_no_signal(true)
	)
	grid.add_child(reset)
	return tab


## Shown, not rebindable. Two pairs to a row, so the list fits the height the other tabs set.
func _build_keys_tab() -> Control:
	var tab := _tab("SETTINGS_TAB_KEYS")
	var grid := _grid()
	grid.columns = 4
	tab.add_child(grid)

	var rows: Array = _WINDOW_KEYS.map(func(entry: Array) -> Array:
		return [entry[0], Hotkeys.label_of(entry[1])]
	)
	# The chat reads Enter itself rather than through an action.
	rows.append(["SETTINGS_KEY_CHAT", OS.get_keycode_string(KEY_ENTER)])
	rows.append(["SETTINGS_KEY_EMOTE_BAR", "%s - %s" % [Hotkeys.label_of(&"emote_1"), Hotkeys.label_of(&"emote_10")]])

	for row in rows:
		var name_label := _name_label(row[0])
		name_label.custom_minimum_size = Vector2(100, 0)
		grid.add_child(name_label)
		grid.add_child(_key_label(row[1]))
	return tab


func _key_label(text: String) -> Label:
	var label := Label.new()
	label.text = text if not text.is_empty() else "-"
	label.custom_minimum_size = Vector2(80, 0)
	label.theme_type_variation = &"MenuAccentLabel"
	return label


func _tab(tab_name: String) -> MarginContainer:
	var tab := MarginContainer.new()
	tab.name = tab_name
	tab.add_theme_constant_override("margin_top", 20)
	tab.add_theme_constant_override("margin_left", 8)
	tab.add_theme_constant_override("margin_right", 8)
	return tab


func _grid() -> GridContainer:
	var grid := GridContainer.new()
	grid.columns = 2
	grid.add_theme_constant_override("h_separation", 24)
	grid.add_theme_constant_override("v_separation", 18)
	return grid


func _name_label(text: String) -> Label:
	var label := Label.new()
	label.text = text
	label.custom_minimum_size = Vector2(130, 0)
	return label


func _toggle(initial: bool) -> CheckButton:
	var toggle := CheckButton.new()
	toggle.button_pressed = initial
	toggle.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	return toggle


func _percent(linear: float) -> String:
	return "%d%%" % roundi(linear * 100.0)


func _on_back_pressed() -> void:
	SettingsManager.save()
	closed.emit()
