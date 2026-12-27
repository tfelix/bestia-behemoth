extends PanelContainer
class_name MasterProfile
## The entity the player drives right now: their master, or the bestia they took control of.

const WEIGHT_UNITS_PER_KG := 100.0

## The menu buttons show only an icon, so their tooltips name the key that opens the same window.
const _MENU_HOTKEYS := {
	"Character": "toggle_character",
	"Items": "toggle_inventory",
	"Quests": "toggle_quest_log",
	"Compendium": "toggle_compendium",
}

## The item ids of the social menu in the scene.
enum _Social { PARTY, GUILD, ORDER, LETTERS }

const _SOCIAL_HOTKEYS := {
	_Social.PARTY: "toggle_party",
	_Social.GUILD: "toggle_guild",
	_Social.ORDER: "toggle_order",
	_Social.LETTERS: "toggle_letters",
}

const _SOCIAL_ICON_WIDTH := 16

const _WIDEST_GOLD := 9_999_999

var _master_info: MasterInfo
var _shown_entity_id: int = 0

@onready var _master_name: Label = %MasterName
@onready var _level: Label = %Level
@onready var _health_bar: ProgressBar = %HealthBar
@onready var _hp_value: Label = %HPValue
@onready var _mana_bar: ProgressBar = %ManaBar
@onready var _mana_value: Label = %ManaValue
@onready var _stamina_bar: ProgressBar = %StaminaBar
@onready var _stamina_value: Label = %StaminaValue
@onready var _exp_ring: Range = %ExpRing
## Hovering it shows the exp the ring only draws.
@onready var _portrait: Control = %Portrait
@onready var _weight_label: Label = %WeightLabel
@onready var _gold: Container = %Gold
@onready var _gold_label: Label = %GoldLabel
@onready var _profile_portrait = %ProfileImage
@onready var _menu: Container = %Menu
## Holds what the player opens now and then: party, guild, Order and letters.
@onready var _social: MenuButton = %Social
@onready var _unread_badge: Control = %UnreadBadge
@onready var _unread_count: Label = %UnreadCount

signal inventory_win_toggled
signal character_win_toggled
signal party_win_toggled
signal guild_win_toggled
signal compendium_win_toggled
signal order_win_toggled
signal quest_log_win_toggled
signal letters_win_toggled
signal crafting_win_toggled
signal deck_builder_win_toggled

func _ready() -> void:
	add_to_group("world_blocking_ui")
	_name_hotkeys_in_tooltips()
	_set_up_social_menu()
	_reserve_gold_width()
	# Hovering a name shows all of it, and for a bestia its individual values.
	_master_name.mouse_filter = Control.MOUSE_FILTER_PASS
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	_master_info = ConnectionManager.session.selected_master_info

	# Also fires for the master on the first SelfSMSG.
	var entity_manager := EntityManager.get_instance()
	if entity_manager != null:
		entity_manager.controlled_entity_changed.connect(_on_controlled_entity_changed)

	if _master_info == null:
		printerr("No master info available")
		return

	_show_master_identity()


func _on_controlled_entity_changed(_previous_id: int, entity_id: int) -> void:
	_shown_entity_id = entity_id
	_clear_entity_values()

	var bestia := _owned_bestia(entity_id)
	if bestia == null:
		_show_master_identity()
	else:
		_show_bestia_identity(bestia)

	_seed_from_cache()
	_seed_order()


## The bars of the previous entity must not pass for this one's. The server resends this one's own values
## on every switch, so they are back within a tick.
func _clear_entity_values() -> void:
	for bar in [[_health_bar, _hp_value], [_mana_bar, _mana_value], [_stamina_bar, _stamina_value]]:
		_clear_bar(bar[0], bar[1])
	_clear_bar(_exp_ring, null)
	_portrait.tooltip_text = ""


## A maximum of 0 would draw the bar full.
func _clear_bar(bar: Range, value_label: Label) -> void:
	bar.max_value = 1
	bar.value = 0
	if value_label != null:
		value_label.text = "0 / 0"


func _show_master_identity() -> void:
	_profile_portrait.show_master()
	if _master_info == null:
		return
	_master_name.text = _master_info.Name
	_master_name.tooltip_text = _master_info.Name
	_update_level(_master_info.Level)


func _show_bestia_identity(bestia: BestiaInfo) -> void:
	_profile_portrait.show_bestia(bestia.MobId)
	_master_name.text = OwnedSlots.title_of(bestia)
	_master_name.tooltip_text = BreedingText.bestia_tooltip(bestia)
	_update_level(bestia.Level)


func _owned_bestia(entity_id: int) -> BestiaInfo:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return null
	for bestia in entity_manager.get_owned_bestias():
		if bestia.EntityId == entity_id:
			return bestia
	return null


## Seeds the condition bars from the shown Entity's cache (kept up to date by
## entity_manager.gd/entity.gd), because _on_entity_received below drops everything that
## arrives for another entity, and pools that are full are not pushed again until they change.
## Mirrors StatusPoints._seed_from_cache.
func _seed_from_cache() -> void:
	var entity_manager := EntityManager.get_instance()
	var entity: Entity = entity_manager.get_entity(_shown_entity_id) if entity_manager else null
	if entity == null:
		return

	_seed_bar(_health_bar, _hp_value, entity.get_health())
	_seed_bar(_mana_bar, _mana_value, entity.get_mana())
	_seed_bar(_stamina_bar, _stamina_value, entity.get_stamina())


## Skips pools we have never received: an absent pool is not the same as a pool of zero, and writing
## a 0/0 bar over a value a live update already delivered would be a regression, not a seed.
func _seed_bar(bar: ProgressBar, value_label: Label, pool: ConditionPool) -> void:
	if pool == null:
		return
	_update_bar(bar, value_label, pool.current, pool.maximum)


func _on_entity_received(msg: EntitySMSG) -> void:
	# The master's portrait is kept current while a bestia is shown, so switching back needs no resend.
	if msg is MasterVisualComponentSMSG and msg.EntityId == _owned_master_entity_id():
		_profile_portrait.apply_visual(msg)
		return
	if msg is WornGearComponentSMSG and msg.EntityId == _owned_master_entity_id():
		_profile_portrait.apply_worn_gear(msg)
		return
	if msg is FactionBadgeComponentSMSG and msg.EntityId == _owned_master_entity_id():
		_set_social_available(_Social.ORDER, OrderBadgeLine.of(msg) != OrderBadgeLine.NONE)
		return

	if msg.EntityId != _shown_entity_id:
		return
	if msg is LevelComponentSMSG:
		_update_level(msg.Level)
	if msg is HealthComponentSMSG:
		_update_bar(_health_bar, _hp_value, msg.Current, msg.Max)
	if msg is ManaComponentSMSG:
		_update_bar(_mana_bar, _mana_value, msg.Current, msg.Max)
	if msg is StaminaComponentSMSG:
		_update_bar(_stamina_bar, _stamina_value, msg.Current, msg.Max)
	if msg is ExpComponentSMSG:
		_update_exp(msg.Exp, msg.RequiredExpNextLevel)
	if msg is CarryCapacityComponentSMSG:
		_update_weight(msg.Current, msg.Max)


func _owned_master_entity_id() -> int:
	var entity_manager := EntityManager.get_instance()
	return entity_manager.get_owned_master_entity_id() if entity_manager else 0


func _update_level(level: int) -> void:
	_level.text = tr("PARTY_LEVEL") % level


func _update_bar(bar: ProgressBar, value_label: Label, current: int, max_value: int) -> void:
	bar.max_value = max_value
	bar.value = current
	value_label.text = "%s / %s" % [current, max_value]


## Carry weight arrives in the server's own units - fixed point at 100 per kilogram, see `Item.weight`
## - because that is the scale the weight limit is computed on and nothing on the wire converts it.
## Displayed in kilograms, since the raw units would read "1 / 2275" and mean nothing to a player. One
## decimal is deliberate: a chart weighs 10g and should show as 0.0, while a lump of ore moves the
## number by 3.0.
func _update_weight(current: int, max_weight: int) -> void:
	_weight_label.text = "%.1f/%.1f" % [
		current / WEIGHT_UNITS_PER_KG, max_weight / WEIGHT_UNITS_PER_KG
	]


func show_gold(amount: int) -> void:
	_gold_label.text = _group_digits(amount)


## Keeps the profile from growing as the player gets rich.
func _reserve_gold_width() -> void:
	show_gold(_WIDEST_GOLD)
	_gold.custom_minimum_size.x = _gold.get_combined_minimum_size().x
	show_gold(0)


## English grouping, the only locale the client ships: 1067 reads 1,067.
func _group_digits(amount: int) -> String:
	var digits := str(amount)
	var grouped := ""
	while digits.length() > 3:
		grouped = "," + digits.right(3) + grouped
		digits = digits.left(-3)
	return digits + grouped


func _update_exp(current_exp: int, required_exp_next_level: int) -> void:
	_exp_ring.max_value = required_exp_next_level
	_exp_ring.value = current_exp
	_portrait.tooltip_text = "EXP %s / %s" % [_group_digits(current_exp), _group_digits(required_exp_next_level)]


## What tutorial hints may point at: the vitals, the weight, and each menu button as `menu_<name>`.
func tutorial_targets() -> Dictionary[StringName, Control]:
	var targets: Dictionary[StringName, Control] = {
		&"vitals": _health_bar.get_parent(), &"stamina": _stamina_bar, &"weight": _weight_label,
	}
	for button_name: String in _MENU_HOTKEYS:
		targets[StringName("menu_" + button_name.to_lower())] = _menu.get_node(button_name)
	targets[&"menu_social"] = _social
	targets[&"menu_decks"] = _menu.get_node("Decks")
	return targets


func _name_hotkeys_in_tooltips() -> void:
	for button_name in _MENU_HOTKEYS:
		var hotkey := Hotkeys.label_of(_MENU_HOTKEYS[button_name])
		if hotkey.is_empty():
			continue
		var button: Button = _menu.get_node(button_name)
		button.tooltip_text = "%s (%s)" % [tr(button.tooltip_text), hotkey]


func _set_up_social_menu() -> void:
	var popup := _social.get_popup()
	for index in popup.item_count:
		popup.set_item_icon_max_width(index, _SOCIAL_ICON_WIDTH)
		popup.set_item_text(index, _social_text(popup.get_item_id(index), popup.get_item_text(index)))
	popup.id_pressed.connect(_open_social)


func _social_text(entry: int, text_key: String) -> String:
	var hotkey := Hotkeys.label_of(_SOCIAL_HOTKEYS[entry])
	return tr(text_key) if hotkey.is_empty() else "%s (%s)" % [tr(text_key), hotkey]


func _set_social_available(entry: _Social, available: bool) -> void:
	var popup := _social.get_popup()
	popup.set_item_disabled(popup.get_item_index(entry), not available)


## The one gate for a click in the menu and for the entry's key.
func _open_social(entry: int) -> void:
	var popup := _social.get_popup()
	if popup.is_item_disabled(popup.get_item_index(entry)):
		return
	match entry:
		_Social.PARTY:
			party_win_toggled.emit()
		_Social.GUILD:
			guild_win_toggled.emit()
		_Social.ORDER:
			order_win_toggled.emit()
		_Social.LETTERS:
			letters_win_toggled.emit()


## The badge may have arrived before this client knew which entity is its master.
func _seed_order() -> void:
	var entity_manager := EntityManager.get_instance()
	var master: Entity = entity_manager.get_entity(_owned_master_entity_id()) if entity_manager else null
	if master != null:
		_set_social_available(_Social.ORDER, master.get_faction() != OrderBadgeLine.NONE)


func show_unread_letters(count: int) -> void:
	_unread_badge.visible = count > 0
	_unread_count.text = str(count)
	var popup := _social.get_popup()
	var text := _social_text(_Social.LETTERS, "MASTER_PROFILE_MENU_LETTERS")
	popup.set_item_text(popup.get_item_index(_Social.LETTERS), text if count == 0 else "%s  ·  %d" % [text, count])


func _process(_delta: float) -> void:
	# The global Input state rather than _shortcut_input, so a key works whichever control has the focus.
	if Input.is_action_just_pressed("toggle_inventory"):
		inventory_win_toggled.emit()
	if Input.is_action_just_pressed("toggle_character"):
		character_win_toggled.emit()
	if Input.is_action_just_pressed("toggle_compendium"):
		compendium_win_toggled.emit()
	if Input.is_action_just_pressed("toggle_quest_log"):
		quest_log_win_toggled.emit()
	if Input.is_action_just_pressed("toggle_crafting"):
		crafting_win_toggled.emit()
	for entry: int in _SOCIAL_HOTKEYS:
		if Input.is_action_just_pressed(_SOCIAL_HOTKEYS[entry]):
			_open_social(entry)


## The guild window has nothing to show outside a guild, so its entry is only offered inside one.
func set_guild_available(available: bool) -> void:
	_set_social_available(_Social.GUILD, available)


## Decks are built from the cards the master owns, so the button waits for the first card.
func set_decks_available(available: bool) -> void:
	_menu.get_node("Decks").disabled = not available


func _on_character_pressed() -> void:
	character_win_toggled.emit()


func _on_inventory_pressed() -> void:
	inventory_win_toggled.emit()


func _on_quests_pressed() -> void:
	quest_log_win_toggled.emit()


func _on_compendium_pressed() -> void:
	compendium_win_toggled.emit()


func _on_decks_pressed() -> void:
	deck_builder_win_toggled.emit()
