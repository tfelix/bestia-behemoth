extends Control
## Master (character) creation screen.
##
## Walks the player through four steps - look, attributes, home and name - and then creates the
## character. The request is sent to the server and the result (success or error) is reported back via
## the ConnectionManager operation signals.

const MASTER_SELECT_SCENE := "res://Menu/MasterSelect/MasterSelect.tscn"
const HOME_CARD_SCENE := preload("res://Menu/CreateNewMaster/HomeCard/HomeCard.tscn")
const DANGER_ICON := preload("res://Theme/Icons/alert-triangle.svg")
const INFO_ICON := preload("res://Theme/Icons/info-circle.svg")

enum Step { LOOK, ATTRIBUTES, HOME, NAME }

## Effort points a new master gets to distribute. Mirrors
## EffortValueCostCalculator.CREATION_EFFORT_POINTS on the server, which refuses any distribution not
## spending exactly this much. Sized as 6 attributes * cumulative_cost(9) = 84, so an even spread at 9
## is affordable.
const EFFORT_POINT_BUDGET := 84

## Every attribute starts here, so the six mandatory first points come out of the budget too - the
## screen therefore opens with 78 of the 84 left rather than the full amount.
const MIN_EFFORT_VALUE := 1

## Ready-made starting builds. A build lists its values in StatusAttribute.Attribute order (STR, AGI, VIT, INT,
## DEX, WIL), and each spends exactly EFFORT_POINT_BUDGET - _ready asserts it - so a beginner can take
## one and go straight on. A preset's name is its chip's translation key.
const PRESETS := {
	"CREATE_MASTER_PRESET_BRAWLER": {
		"build": [13, 8, 11, 6, 7, 7],
		"summary": "CREATE_MASTER_PRESET_BRAWLER_SUMMARY",
	},
	"CREATE_MASTER_PRESET_SCOUT": {
		"build": [6, 12, 12, 4, 9, 8],
		"summary": "CREATE_MASTER_PRESET_SCOUT_SUMMARY",
	},
	"CREATE_MASTER_PRESET_SCHOLAR": {
		"build": [6, 7, 8, 13, 7, 11],
		"summary": "CREATE_MASTER_PRESET_SCHOLAR_SUMMARY",
	},
}
const CUSTOM_PRESET := "CREATE_MASTER_PRESET_CUSTOM"
const CUSTOM_HELP := "CREATE_MASTER_PRESET_CUSTOM_HELP"

## For whoever opens this screen without a slot picked, as the end of the intro does.
const FIRST_FREE_SLOT := -1

## The account slot, counted from 0, the character is created in. Set by the empty slot that opens this
## screen, because SceneManager.goto_scene hands a scene no arguments. The server pins the
## character to it, and refuses one the account does not have or that already holds a character.
static var slot_to_fill := FIRST_FREE_SLOT

# Mirrors the proto OpSuccess / OpError enum values (see operation_success.proto / operation_error.proto).
const OP_SUCCESS_MASTER_CREATED := 0
const OP_ERROR_NAME_ALREADY_TAKEN := 0
const OP_ERROR_MAX_MASTERS_REACHED := 1
const OP_ERROR_INVALID_NAME := 2
const OP_ERROR_GENERAL := 3
const OP_ERROR_INVALID_SPAWN_POINT := 7

# Gender -> list of selectable body types. The body value is the proto BodyType enum int.
const GENDER_BODIES := {
	0: [{"label": "CREATE_MASTER_BODY_TYPE_1", "body": 0}], # Male
	1: [{"label": "CREATE_MASTER_BODY_TYPE_1", "body": 1}], # Female
	2: [{"label": "CREATE_MASTER_GENDER_MALE", "body": 0}, {"label": "CREATE_MASTER_GENDER_FEMALE", "body": 1}], # Diverse
}

## The one proto Face value modelled so far, for every body. The server refuses any other.
const ONLY_FACE := 0

## How many hairstyles are modelled for each proto BodyType, counted from the first proto value. Mirrors BodyType on
## the server, which refuses any other look.
const BODY_HAIRSTYLE_COUNTS := [12, 12]

## One label per proto Hairstyle value.
const HAIRSTYLE_LABELS := [
	"CREATE_MASTER_HAIR_BALD",
	"CREATE_MASTER_HAIR_UNDERCUT",
	"CREATE_MASTER_HAIR_MOHAWK",
	"CREATE_MASTER_HAIR_SLICKBACK",
	"CREATE_MASTER_HAIR_SPIKES",
	"CREATE_MASTER_HAIR_TOPKNOT",
	"CREATE_MASTER_HAIR_BOB",
	"CREATE_MASTER_HAIR_PONYTAIL",
	"CREATE_MASTER_HAIR_PIGTAILS",
	"CREATE_MASTER_HAIR_BRAID",
	"CREATE_MASTER_HAIR_DREADLOCKS",
	"CREATE_MASTER_HAIR_LONG",
]

## Ten to a row, as the grid shows them. The server takes any colour, so a new one only has to be added here.
const HAIR_COLORS: Array[Color] = [
	# Natural: black, browns, reds, three blondes, grey and white.
	Color("1e1a18"), Color("462d1e"), Color("7d4e2d"), Color("8c3723"), Color("cd692d"),
	Color("c08a3e"), Color("e9bd52"), Color("ebcd8c"), Color("96938f"), Color("ebebe8"),
	# Strong, around the colour wheel.
	Color("a5281e"), Color("ff7a1a"), Color("ffe600"), Color("9be022"), Color("22a347"),
	Color("12b5a6"), Color("2ea3ff"), Color("2747d6"), Color("7a35d6"), Color("ff2f92"),
	# Pastel, then three deep ones.
	Color("ff9ec4"), Color("ffb399"), Color("a6f0c0"), Color("98e8f0"), Color("a6c6ff"),
	Color("c6adff"), Color("eba6f2"), Color("174a34"), Color("1c2660"), Color("5c1c4c"),
]
const SKIN_COLORS: Array[Color] = [
	Color("ffe4ce"), Color("fad6b8"), Color("f0c2a0"), Color("e2ac82"), Color("cd9469"),
	Color("b07852"), Color("915f3f"), Color("734a30"), Color("583825"), Color("422a1d"),
]
const SWATCH_SIZE := Vector2(32, 32)

@onready var _gender_button: OptionButton = %GenderButton
@onready var _gender_left: Button = %GenderButtonLeft
@onready var _gender_right: Button = %GenderButtonRight

@onready var _body_button: OptionButton = %BodyButton
@onready var _body_left: Button = %BodyButtonLeft
@onready var _body_right: Button = %BodyButtonRight

@onready var _hair_button: OptionButton = %HairButton
@onready var _hair_left: Button = %HairButtonLeft
@onready var _hair_right: Button = %HairButtonRight

@onready var _preview: CharacterPreview = %CharacterPreview

@onready var _name_edit: LineEdit = %NameEdit
@onready var _name_counter: Label = %NameCounter
@onready var _home_cards: VBoxContainer = %HomeCards
@onready var _home_loading: Label = %HomeLoading
@onready var _hair_color_grid: GridContainer = %HairColorGrid
@onready var _skin_color_grid: GridContainer = %SkinColorGrid

@onready var _step_bar: StepBar = %StepBar
@onready var _pages: Array[Control] = [%LookPage, %AttributesPage, %HomePage, %NamePage]
@onready var _back_button: Button = %BackButton
@onready var _next_button: Button = %NextButton
@onready var _create_button: Button = %CreateButton
@onready var _tutorial_toggle: CheckBox = %TutorialToggle
@onready var _status_box: PanelContainer = %StatusBox
@onready var _status_icon: TextureRect = %StatusIcon
@onready var _status_label: Label = %StatusLabel

@onready var _effort_rows: Array = _collect_effort_rows()
@onready var _points_label: Label = %PointsLabel
@onready var _preset_chips: HBoxContainer = %PresetChips
@onready var _preset_help_icon: TextureRect = %PresetHelpIcon
@onready var _preset_help_label: Label = %PresetHelpLabel
@onready var _stat_hint: Label = %StatHint

# Everything the name field refuses: all but letters, digits, spaces and Latin accents. Mirrors
# DisplayName.normalizeWordsOrNull on the server, which refuses the same names. The accent ranges leave out the
# multiplication and division signs (U+00D7, U+00F7) that sit among the accented letters.
var _name_disallowed := RegEx.create_from_string("[^A-Za-z0-9 \\x{C0}-\\x{D6}\\x{D8}-\\x{F6}\\x{F8}-\\x{17E}]")

var _selected_hair_swatch: ColorRect = null
var _selected_skin_swatch: ColorRect = null
var _hair_border: Panel = null
var _skin_border: Panel = null
var _current_step := Step.LOOK
var _furthest_visited_step := Step.LOOK

# The spawn point id of the chosen home card, or null before the server has offered any.
var _selected_spawn_point_id = null

# True between sending a create request and its success/error reply. Without this, any later
# _refresh_navigation() - a keystroke in the name field is enough - would re-enable the button
# mid-flight and let a second character be submitted.
var _create_in_flight: bool = false


func _ready() -> void:
	_setup_color_grid(_hair_color_grid, HAIR_COLORS, true)
	_setup_color_grid(_skin_color_grid, SKIN_COLORS, false)

	_populate_body_for_gender()

	_connect_picker(_gender_left, _gender_button, _gender_right, _populate_body_for_gender)
	_connect_picker(_body_left, _body_button, _body_right, _populate_hair_for_body)
	_connect_picker(_hair_left, _hair_button, _hair_right, _refresh_preview)

	for preset in PRESETS.values():
		assert(_cost_of(preset["build"]) == EFFORT_POINT_BUDGET, "A preset must spend exactly the whole budget")

	var bar_max := _highest_affordable_value()
	for row in _effort_rows:
		row.set_bar_max(bar_max)
		row.value_changed.connect(_on_effort_value_changed)
		row.hovered.connect(_on_effort_row_hovered)

	_offer_tutorial()
	_preset_help_icon.modulate = _preset_help_label.get_theme_color("font_color")
	_build_preset_chips()
	_apply_preset(CUSTOM_PRESET)

	# Next and Create are gated on the steps being complete, so anything that can change that has to
	# re-evaluate them - not just the effort rows.
	_name_edit.text_changed.connect(_on_name_text_changed)
	_refresh_name_counter()
	_refresh_effort_ui()
	_go_to_step(Step.LOOK)

	ConnectionManager.on(OperationSuccess).connect(_on_operation_success)
	ConnectionManager.on(OperationError).connect(_on_operation_error)
	ConnectionManager.on(MasterSMSG).connect(_on_master_info_received)
	MasterRequests.list_bestia_master()


func _exit_tree() -> void:
	slot_to_fill = FIRST_FREE_SLOT
	if ConnectionManager.on(OperationSuccess).is_connected(_on_operation_success):
		ConnectionManager.on(OperationSuccess).disconnect(_on_operation_success)
	if ConnectionManager.on(OperationError).is_connected(_on_operation_error):
		ConnectionManager.on(OperationError).disconnect(_on_operation_error)
	if ConnectionManager.on(MasterSMSG).is_connected(_on_master_info_received):
		ConnectionManager.on(MasterSMSG).disconnect(_on_master_info_received)


## Shows a card per home on offer and pre-selects one at random, marked as suggested, so a player who
## does not care where they start can just go on.
func _on_master_info_received(message: MasterSMSG) -> void:
	if slot_to_fill == FIRST_FREE_SLOT:
		slot_to_fill = _first_free_slot(message)
		if slot_to_fill == FIRST_FREE_SLOT:
			SceneManager.goto_scene(MASTER_SELECT_SCENE)
			return

	for card in _home_cards.get_children():
		_home_cards.remove_child(card)
		card.queue_free()
	_selected_spawn_point_id = null

	var candidates: Array = message.SpawnPoints
	var suggested := randi() % candidates.size() if candidates.size() > 0 else -1
	for i in candidates.size():
		var card: HomeCard = HOME_CARD_SCENE.instantiate()
		_home_cards.add_child(card)
		card.show_candidate(candidates[i], i == suggested)
		card.chosen.connect(_select_home)
		if i == suggested:
			_select_home(card)

	_home_loading.visible = candidates.is_empty()
	_refresh_navigation()


## [constant FIRST_FREE_SLOT] again if every slot holds a character.
func _first_free_slot(message: MasterSMSG) -> int:
	var taken: Array = message.Masters.map(func(master: MasterInfo) -> int: return int(master.Slot))
	for slot in int(message.MaxAvailableMasterSlots):
		if slot not in taken:
			return slot
	return FIRST_FREE_SLOT


func _select_home(chosen: HomeCard) -> void:
	for card in _home_cards.get_children():
		card.set_selected(card == chosen)
	_selected_spawn_point_id = chosen.spawn_point_id
	_refresh_navigation()


func _collect_effort_rows() -> Array:
	var found: Array = []
	for node in %Rows.get_children():
		if node is EffortValueRow:
			found.append(node)
	return found


## Effort points consumed by the current distribution, counted from 0 - so the six mandatory starting
## 1s are included, exactly as the server counts them.
func _spent_effort_points() -> int:
	return _cost_of(_effort_rows.map(func(row): return row.value))


func _cost_of(values: Array) -> int:
	var total := 0
	for value in values:
		total += StatusAttribute.cumulative_cost(value)
	return total


## The highest value one attribute can reach when every other one stays at the minimum. It is what a
## full stat bar stands for.
func _highest_affordable_value() -> int:
	var others_cost := (_effort_rows.size() - 1) * StatusAttribute.cumulative_cost(MIN_EFFORT_VALUE)
	var value := MIN_EFFORT_VALUE
	while others_cost + StatusAttribute.cumulative_cost(value + 1) <= EFFORT_POINT_BUDGET:
		value += 1
	return value


func _remaining_effort_points() -> int:
	return EFFORT_POINT_BUDGET - _spent_effort_points()


## A hand-made change turns the chosen preset into the player's own build.
func _on_effort_value_changed(_row) -> void:
	_show_preset(CUSTOM_PRESET)
	_refresh_effort_ui()


func _on_effort_row_hovered(row) -> void:
	_stat_hint.text = "%s: %s" % [StatusAttribute.short_code(row.attribute), StatusAttribute.summary(row.attribute)]


func _build_preset_chips() -> void:
	for preset_name in PRESETS.keys() + [CUSTOM_PRESET]:
		var chip := Button.new()
		chip.text = preset_name
		chip.toggle_mode = true
		chip.focus_mode = Control.FOCUS_NONE
		chip.theme_type_variation = "ChipButton"
		chip.pressed.connect(_apply_preset.bind(preset_name))
		_preset_chips.add_child(chip)


## Custom starts every attribute at the minimum, so the player spends the whole budget by hand.
func _apply_preset(preset_name: String) -> void:
	var is_custom := not PRESETS.has(preset_name)
	for row in _effort_rows:
		row.set_value(MIN_EFFORT_VALUE if is_custom else PRESETS[preset_name]["build"][row.attribute])
	_show_preset(preset_name)
	_refresh_effort_ui()


## Marks the chip and explains the choice. Pressing is synced by hand rather than with a ButtonGroup:
## a second click on the pressed chip must re-apply the preset, not un-press it.
func _show_preset(preset_name: String) -> void:
	for chip in _preset_chips.get_children():
		chip.set_pressed_no_signal(chip.text == preset_name)

	if PRESETS.has(preset_name):
		_preset_help_label.text = PRESETS[preset_name]["summary"]
	else:
		_preset_help_label.text = CUSTOM_HELP


## Re-totals the budget and re-gates every row's arrows. A row can only go up while the budget still
## covers its next (escalating) point, and only down while it is above the floor.
func _refresh_effort_ui() -> void:
	var remaining := _remaining_effort_points()
	var starting_budget := EFFORT_POINT_BUDGET - 6
	_points_label.text = tr("CREATE_MASTER_POINTS_LEFT") % [remaining, starting_budget]

	for row in _effort_rows:
		var can_increase: bool = remaining >= StatusAttribute.step_cost(row.next_value())
		var can_decrease: bool = row.value > MIN_EFFORT_VALUE
		row.set_steppable(can_increase, can_decrease)

	_refresh_navigation()


func _go_to_step(step: Step) -> void:
	_current_step = step
	_furthest_visited_step = maxi(_furthest_visited_step, step) as Step
	for i in _pages.size():
		_pages[i].visible = i == step
	_refresh_navigation()


## The server refuses a partly spent budget or a missing home, so there is no point letting the
## player past a step that is not complete: Next is gated per step, Create on the whole form, the way
## DeleteMasterDialog gates its confirm button.
func _refresh_navigation() -> void:
	var is_last_step := _current_step == Step.NAME
	_back_button.text = "CREATE_MASTER_CANCEL" if _current_step == Step.LOOK else "CREATE_MASTER_BACK"
	_next_button.visible = not is_last_step
	_next_button.disabled = not _is_step_complete(_current_step)
	_create_button.visible = is_last_step
	_create_button.disabled = not _is_form_complete()
	_step_bar.show_progress(_current_step, _furthest_reachable_step())


## Drops what a name may not contain as it is typed or pasted, so the player never holds a name the server
## would refuse, and the caret stays where it was in the text that is left.
##
## A name is at most two words, so a leading space and every space after the first are dropped too. The space
## after the first word is kept while it is the last thing typed: it is how the second word gets started.
func _on_name_text_changed(text: String) -> void:
	var cleaned := _name_disallowed.sub(text, "", true).lstrip(" ")
	var first_space := cleaned.find(" ")
	if first_space >= 0:
		cleaned = cleaned.substr(0, first_space + 1) + cleaned.substr(first_space + 1).replace(" ", "")
	if cleaned != text:
		var caret := _name_edit.caret_column - (text.length() - cleaned.length())
		_name_edit.text = cleaned
		_name_edit.caret_column = maxi(caret, 0)
	_refresh_name_counter()
	_refresh_navigation()


## "typed/allowed", so the player sees how many letters are left. The allowed number is the field's own limit.
func _refresh_name_counter() -> void:
	_name_counter.text = "%d/%d" % [_name_edit.text.length(), _name_edit.max_length]


func _is_step_complete(step: Step) -> bool:
	match step:
		Step.ATTRIBUTES:
			return _remaining_effort_points() == 0
		Step.HOME:
			return _selected_spawn_point_id != null
		Step.NAME:
			return not _name_edit.text.strip_edges().is_empty()
		_:
			return true


## The first step that is not complete yet, but never more than one past the furthest step opened. Home
## arrives pre-selected, so without the second limit it would count as done before the player ever saw it.
## Every step after it stays locked, so going back and un-spending points re-locks the later steps too.
func _furthest_reachable_step() -> Step:
	var next_unseen := mini(_furthest_visited_step + 1, Step.NAME)
	for step in Step.values():
		if step >= next_unseen or not _is_step_complete(step):
			return step as Step
	return Step.NAME


func _is_form_complete() -> bool:
	if _create_in_flight:
		return false
	return Step.values().all(_is_step_complete)


## The effort value per attribute, keyed the way the server's EffortValues message expects.
func _collect_effort_values() -> Dictionary:
	var values := {}
	for row in _effort_rows:
		values[StatusAttribute.field_key(row.attribute)] = row.value
	return values


## Rebuilds the body option list based on the currently selected gender.
func _populate_body_for_gender() -> void:
	var gender_id := _gender_button.get_selected_id()
	var bodies: Array = GENDER_BODIES.get(gender_id, GENDER_BODIES[0])
	_body_button.clear()
	for i in bodies.size():
		_body_button.add_item(bodies[i]["label"], i)
		_body_button.set_item_metadata(i, bodies[i]["body"])
	if bodies.size() > 0:
		_body_button.select(0)
	_enable_arrows(_body_left, _body_button, _body_right)
	_populate_hair_for_body()


## Rebuilds the hair options, because each body has its own.
func _populate_hair_for_body() -> void:
	var body := _selected_body()
	_hair_button.clear()
	for hair in BODY_HAIRSTYLE_COUNTS[body]:
		_hair_button.add_item(HAIRSTYLE_LABELS[hair], hair)
	# A body that has hair starts with some. Bald is the first option.
	_hair_button.select(mini(1, _hair_button.item_count - 1))
	_enable_arrows(_hair_left, _hair_button, _hair_right)
	_refresh_preview()


## [param on_change] runs when the player picks another option, from the list or with an arrow.
func _connect_picker(left: Button, option: OptionButton, right: Button, on_change: Callable) -> void:
	option.item_selected.connect(on_change.unbind(1))
	left.pressed.connect(_step_option.bind(option, -1, on_change))
	right.pressed.connect(_step_option.bind(option, 1, on_change))


func _enable_arrows(left: Button, option: OptionButton, right: Button) -> void:
	left.disabled = option.item_count <= 1
	right.disabled = left.disabled


func _step_option(option: OptionButton, direction: int, on_change: Callable) -> void:
	option.select(posmod(option.selected + direction, option.item_count))
	on_change.call()


func _setup_color_grid(grid: GridContainer, colors: Array[Color], is_hair: bool) -> void:
	if is_hair:
		_hair_border = _make_border()
	else:
		_skin_border = _make_border()

	for color in colors:
		var swatch := ColorRect.new()
		swatch.color = color
		swatch.custom_minimum_size = SWATCH_SIZE
		swatch.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		swatch.gui_input.connect(_on_swatch_input.bind(swatch, is_hair))
		grid.add_child(swatch)

	_select_swatch(grid.get_child(0), is_hair)


func _on_swatch_input(event: InputEvent, swatch: ColorRect, is_hair: bool) -> void:
	if event is InputEventMouseButton and event.button_index == MOUSE_BUTTON_LEFT and event.pressed:
		_select_swatch(swatch, is_hair)


func _select_swatch(swatch: ColorRect, is_hair: bool) -> void:
	var border := _hair_border if is_hair else _skin_border
	if border.get_parent() != null:
		border.get_parent().remove_child(border)
	swatch.add_child(border)

	if is_hair:
		_selected_hair_swatch = swatch
	else:
		_selected_skin_swatch = swatch
	_refresh_preview()


func _refresh_preview() -> void:
	_preview.show_look(
		_selected_body(),
		ONLY_FACE,
		_hair_button.get_selected_id(),
		_swatch_color(_selected_hair_swatch),
		_swatch_color(_selected_skin_swatch)
	)


func _selected_body() -> int:
	var body = _body_button.get_selected_metadata()
	return int(body) if body != null else 0


func _swatch_color(swatch: ColorRect) -> Color:
	return swatch.color if swatch != null else Color.BLACK


## Every guard here is also enforced by _refresh_navigation() disabling the button - kept as a
## re-check because `ui_accept` can fire a disabled button.
func _on_create_button_pressed() -> void:
	if _create_in_flight:
		return

	var character_name := _name_edit.text.strip_edges()
	if character_name.is_empty():
		_show_status("CREATE_MASTER_ERROR_NO_NAME", true)
		return

	var body := _selected_body()
	var hair := _hair_button.get_selected_id()
	var hair_color := _swatch_color(_selected_hair_swatch)
	var skin_color := _swatch_color(_selected_skin_swatch)
	# A spawn point is mandatory server-side, so stop here instead of sending a request that can only
	# come back as an error.
	if _selected_spawn_point_id == null:
		_show_status("CREATE_MASTER_ERROR_NO_HOME", true)
		return
	var spawn_point_id := int(_selected_spawn_point_id)

	var remaining := _remaining_effort_points()
	if remaining != 0:
		_show_status(tr("CREATE_MASTER_ERROR_POINTS_LEFT") % [EFFORT_POINT_BUDGET, remaining], true)
		return

	_create_in_flight = true
	_refresh_navigation()
	_show_status("CREATE_MASTER_CREATING", false)
	TutorialProgress.choose_for_slot(ConnectionManager.session.login_account_key(), slot_to_fill, _tutorial_toggle.button_pressed)
	MasterRequests.create_master(
		character_name, body, ONLY_FACE, hair, hair_color, skin_color, spawn_point_id, slot_to_fill, _collect_effort_values()
	)


## A player who has seen the hints on another master is asked whether they want them again, and the answer
## defaults to no.
func _offer_tutorial() -> void:
	if TutorialProgress.played_before(ConnectionManager.session.login_account_key()):
		_tutorial_toggle.text = "CREATE_MASTER_TUTORIAL_AGAIN"
		_tutorial_toggle.button_pressed = false


func _on_back_button_pressed() -> void:
	if _current_step == Step.LOOK:
		_goto_master_selection()
	else:
		_go_to_step((_current_step - 1) as Step)


func _on_next_button_pressed() -> void:
	if _is_step_complete(_current_step):
		_go_to_step((_current_step + 1) as Step)


func _on_step_bar_step_pressed(index: int) -> void:
	if index <= _furthest_reachable_step():
		_go_to_step(index as Step)


func _on_operation_success(message) -> void:
	if message.Code == OP_SUCCESS_MASTER_CREATED:
		_goto_master_selection()


func _on_operation_error(message) -> void:
	_create_in_flight = false
	_refresh_navigation()
	match message.Code:
		OP_ERROR_NAME_ALREADY_TAKEN:
			_show_status("CREATE_MASTER_ERROR_NAME_TAKEN", true)
		OP_ERROR_MAX_MASTERS_REACHED:
			_show_status("CREATE_MASTER_ERROR_MAX_MASTERS", true)
		OP_ERROR_INVALID_NAME:
			_show_status("CREATE_MASTER_ERROR_INVALID_NAME", true)
		OP_ERROR_INVALID_SPAWN_POINT:
			_go_to_step(Step.HOME)
			_show_status("CREATE_MASTER_ERROR_HOME_GONE", true)
		_:
			_show_status("CREATE_MASTER_ERROR_GENERAL", true)


func _goto_master_selection() -> void:
	SceneManager.goto_scene(MASTER_SELECT_SCENE)


func _show_status(text: String, is_error: bool) -> void:
	var alert := "DangerAlert" if is_error else "InfoAlert"
	_status_box.theme_type_variation = alert
	_status_label.theme_type_variation = alert + "Label"
	_status_label.text = text
	_status_icon.texture = DANGER_ICON if is_error else INFO_ICON
	_status_icon.modulate = _status_label.get_theme_color("font_color")
	_status_box.visible = true


## Creates a reusable selection outline shown around the currently selected color swatch. The gap keeps it visible
## on a swatch of nearly the same color.
func _make_border() -> Panel:
	var panel := Panel.new()
	panel.mouse_filter = Control.MOUSE_FILTER_IGNORE
	panel.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	var style := StyleBoxFlat.new()
	style.bg_color = Color(0, 0, 0, 0)
	style.set_border_width_all(2)
	style.set_expand_margin_all(4)
	style.border_color = Color("#5dcaa5")
	panel.add_theme_stylebox_override("panel", style)
	return panel
