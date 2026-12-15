extends TutorialTriggers
## The first hour: night and torches, the first level up, Basic Skill and chat, stamina, weight, death, the weather
## and the map.

## Dusk: the light slot lights below half daylight, so this warns a little before.
const _DUSK_DAYLIGHT := 0.6
const _TIRED_SHARE := 0.3
const _HEAVY_SHARE := 0.8
## The master's comfort band, from the server's ExposureConfig.
const _COMFORT_CELSIUS := Vector2(-6.0, 34.0)
const _MAP_AFTER_SECONDS := 600.0
const _CHECK_EVERY_SECONDS := 2.0
## items.yml ids.
const _TORCH_ITEM_ID := 51
## M_BASIC_SKILL in skills.yml.
const _BASIC_SKILL_ID := 1
const _CHAT_BASIC_SKILL_LEVEL := 2

var _inventory: Inventory
var _equipment: Equipment
var _level := 0
var _torches_held := -1
var _played_seconds := 0.0
var _check_countdown := 0.0


func _on_start() -> void:
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(OperationError).connect(_on_operation_error)


func _on_target_registered(target_id: StringName, control: Control) -> void:
	match target_id:
		&"inventory":
			_inventory = control as Inventory
			_inventory.inventory_updated.connect(_on_inventory_updated)
		&"equipment":
			_equipment = control as Equipment
			_equipment.gear_changed.connect(_on_gear_changed)
		&"chat_input":
			(control as LineEdit).text_submitted.connect(func(text: String) -> void:
				if not text.strip_edges().is_empty():
					coach.complete(&"chat_unlocked")
			)


func _process(delta: float) -> void:
	if coach == null:
		return
	_played_seconds += delta
	_check_countdown -= delta
	if _check_countdown > 0.0:
		return
	_check_countdown = _CHECK_EVERY_SECONDS

	if _played_seconds >= _MAP_AFTER_SECONDS:
		coach.offer(&"map")
	_check_dusk()
	_check_weather()


func _check_dusk() -> void:
	var clock = ConnectionManager.world_clock
	if clock == null or _equipment == null:
		return
	var daylight: float = clock.Daylight
	if daylight < _DUSK_DAYLIGHT and not _equipment.wears_light():
		coach.offer(&"night_torch")


func _check_weather() -> void:
	var weather = ConnectionManager.weather
	if weather == null:
		return
	var celsius: float = weather.TemperatureCelsius
	if celsius < _COMFORT_CELSIUS.x or celsius > _COMFORT_CELSIUS.y:
		coach.offer(&"exposure")


func _on_entity_received(message: EntitySMSG) -> void:
	var entities := EntityManager.get_instance()
	if entities == null or message.EntityId != entities.get_owned_master_entity_id():
		return

	if message is LevelComponentSMSG:
		# The first message is the level the master logged in with, not a level up.
		if _level > 0 and message.Level > _level:
			coach.offer(&"level_up")
		_level = message.Level
	elif message is SkillListSMSG:
		_on_skills(message)
	elif message is StaminaComponentSMSG:
		if message.Max > 0 and float(message.Current) / message.Max < _TIRED_SHARE:
			coach.offer(&"stamina_low")
	elif message is DeadComponentSMSG:
		if message.Removed:
			coach.complete(&"death")
		else:
			coach.offer(&"death")


func _on_skills(message: SkillListSMSG) -> void:
	for entry in message.Skills:
		if entry.SkillId == _BASIC_SKILL_ID and not entry.Temporary and entry.Level >= _CHAT_BASIC_SKILL_LEVEL:
			coach.complete(&"chat_locked")
			coach.offer(&"chat_unlocked")


func _on_operation_error(message) -> void:
	match message.CodeName.to_upper():
		"BASIC_SKILL_CHAT_LOCKED", "BASIC_SKILL_EMOTE_LOCKED":
			coach.offer(&"chat_locked")
		"LIGHT_SOURCE_BURNT_OUT":
			if _inventory != null and _inventory.get_item_count(_TORCH_ITEM_ID) == 0:
				coach.offer(&"craft_torch")


func _on_inventory_updated() -> void:
	var entities := EntityManager.get_instance()
	if entities == null or _inventory.selected_entity_id != entities.get_owned_master_entity_id():
		return

	var torches := _inventory.get_item_count(_TORCH_ITEM_ID)
	if _torches_held >= 0 and torches > _torches_held:
		coach.complete(&"craft_torch")
	_torches_held = torches

	var limit := _inventory.carry_limit()
	if limit > 0 and float(_inventory.carried_weight()) / limit > _HEAVY_SHARE:
		coach.offer(&"weight")


func _on_gear_changed(_taken_off: Array[EquippedItem], put_on: Array[EquippedItem]) -> void:
	for worn in put_on:
		var item := ItemDB.get_instance().get_item(worn.ItemId)
		if item != null and item.gives_light():
			coach.complete(&"night_torch")
