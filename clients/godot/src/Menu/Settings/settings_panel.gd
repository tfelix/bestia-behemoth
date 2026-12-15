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
	&"Master": "Master",
	&"Music": "Music",
	&"Ambience": "Ambience",
	&"Effects": "Effects",
	&"Interface": "Interface",
}

## The windows a key opens, in the order of the profile's menu buttons. Read from the input map rather than
## written out, so the list cannot fall behind a changed binding.
const _WINDOW_KEYS := [
	["Status", &"toggle_status"],
	["Inventory", &"toggle_inventory"],
	["Equipment", &"toggle_equipment"],
	["Skills", &"toggle_skills"],
	["Party", &"toggle_party"],
	["Guild", &"toggle_guild"],
	["Compendium", &"toggle_compendium"],
	["Order", &"toggle_order"],
	["Emotes", &"toggle_emotes"],
	["Letters", &"toggle_letters"],
	["Crafting", &"toggle_crafting"],
	["Map", &"toggle_map"],
	["Menu", &"ui_cancel"],
]

var _back_button: Button


func _ready() -> void:
	custom_minimum_size = Vector2(680, 0)
	theme_type_variation = &"MenuWindow"

	var column := VBoxContainer.new()
	column.add_theme_constant_override("separation", 18)
	add_child(column)

	var title := Label.new()
	title.text = "Settings"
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
	tabs.add_child(_build_privacy_tab())
	# Hints belong to a master, so the tab only exists in the game.
	var coach := TutorialCoach.get_instance()
	if coach != null:
		tabs.add_child(_build_tutorial_tab(coach))
	column.add_child(tabs)

	_back_button = Button.new()
	_back_button.text = "Back"
	_back_button.custom_minimum_size = Vector2(0, 40)
	_back_button.pressed.connect(_on_back_pressed)
	column.add_child(_back_button)


func focus_back() -> void:
	_back_button.grab_focus()


func _build_audio_tab() -> Control:
	var tab := _tab("Audio")
	var grid := _grid()
	tab.add_child(grid)

	for bus in AudioManager.BUSES:
		grid.add_child(_name_label(_BUS_LABELS.get(bus, String(bus))))
		grid.add_child(_volume_slider(bus, grid))
	return tab


func _volume_slider(bus: StringName, grid: GridContainer) -> Control:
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
	var tab := _tab("Video")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()

	grid.add_child(_name_label("Fullscreen"))
	var fullscreen := _toggle(settings.fullscreen)
	fullscreen.toggled.connect(func(on: bool):
		settings.fullscreen = on
		DisplaySettings.apply()
		SettingsManager.save()
	)
	grid.add_child(fullscreen)

	grid.add_child(_name_label("Vertical sync"))
	var vsync := _toggle(settings.vsync)
	vsync.toggled.connect(func(on: bool):
		settings.vsync = on
		DisplaySettings.apply()
		SettingsManager.save()
	)
	grid.add_child(vsync)
	return tab


func _build_chat_tab() -> Control:
	var tab := _tab("Chat")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()

	grid.add_child(_name_label("Filter bad words"))
	var filter := _toggle(settings.chat_filter_enabled)
	filter.tooltip_text = "Masks bad words in chat, letters and the guild message. Lines already shown stay as they are."
	filter.toggled.connect(func(on: bool):
		settings.chat_filter_enabled = on
		SettingsManager.save()
	)
	grid.add_child(filter)
	return tab


func _build_privacy_tab() -> Control:
	var tab := _tab("Privacy")
	var grid := _grid()
	tab.add_child(grid)

	var settings := SettingsManager.get_instance()

	grid.add_child(_name_label("Send crash reports"))
	var crash_reports := _toggle(settings.send_crash_reports)
	crash_reports.tooltip_text = "Errors, the game's log and technical data about your computer. Nothing that names you."
	crash_reports.toggled.connect(func(on: bool):
		settings.send_crash_reports = on
		SettingsManager.save()
	)
	grid.add_child(crash_reports)
	return tab


func _build_tutorial_tab(coach: TutorialCoach) -> Control:
	var tab := _tab("Tutorial")
	var grid := _grid()
	tab.add_child(grid)

	grid.add_child(_name_label("Show tutorial hints"))
	var hints := _toggle(coach.hints_enabled())
	hints.toggled.connect(coach.set_hints_enabled)
	grid.add_child(hints)
	# The master is not known yet when the menu is built, so the switch reads its state each time it is shown.
	tab.visibility_changed.connect(func() -> void: hints.set_pressed_no_signal(coach.hints_enabled()))

	grid.add_child(_name_label("Seen them all"))
	var reset := Button.new()
	reset.text = "Show all hints again"
	reset.tooltip_text = "Every hint shows again when its moment comes."
	reset.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	reset.pressed.connect(func() -> void:
		coach.reset_hints()
		hints.set_pressed_no_signal(true)
	)
	grid.add_child(reset)
	return tab


## Shown, not rebindable. Two pairs to a row, so the list fits the height the other tabs set.
func _build_keys_tab() -> Control:
	var tab := _tab("Keys")
	var grid := _grid()
	grid.columns = 4
	tab.add_child(grid)

	var rows: Array = _WINDOW_KEYS.map(func(entry: Array) -> Array:
		return [entry[0], Hotkeys.label_of(entry[1])]
	)
	# The chat reads Enter itself rather than through an action.
	rows.append(["Chat", OS.get_keycode_string(KEY_ENTER)])
	rows.append(["Emote bar", "%s - %s" % [Hotkeys.label_of(&"emote_1"), Hotkeys.label_of(&"emote_10")]])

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
