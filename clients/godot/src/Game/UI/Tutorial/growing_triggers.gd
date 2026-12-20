extends TutorialTriggers
## The first days: the skill trees beyond Novice, gathering and crafting, shops, quests, fishing, the compendium,
## letters, invitations, bestias, Bestiarium cards and the auction house.

## skills.yml ids.
const _BASIC_SKILL_ID := 1
const _TRAPPING_SKILL_ID := 29
const _ALL_TREES_BASIC_SKILL_LEVEL := 5
const _NOVICE_TREE := "NOVICE"
## items.yml ids of what gathering yields first: log, stick, resin, flint, clay and the common ores.
const _GATHERED_ITEM_IDS: Array[int] = [59, 118, 142, 117, 11, 8, 203, 205]
const _COMPENDIUM_AFTER_SPECIES := 5


func _on_start() -> void:
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(LetterArrivedSMSG).connect(func(_message) -> void: coach.offer(&"letters"))
	ConnectionManager.on(CompendiumSMSG).connect(func(message) -> void:
		if message.Entries.size() >= _COMPENDIUM_AFTER_SPECIES:
			coach.offer(&"compendium")
	)
	var entities := EntityManager.get_instance()
	if entities != null:
		entities.owned_bestias_changed.connect(func(bestias: Array[BestiaInfo]) -> void:
			if not bestias.is_empty():
				coach.offer(&"first_bestia")
		)


func _on_target_registered(target_id: StringName, control: Control) -> void:
	match target_id:
		&"inventory":
			(control as Inventory).items_gained.connect(_on_items_gained)
		&"equipment":
			(control as Equipment).gear_changed.connect(_on_gear_changed)
		&"crafting_window":
			_when_shown(control, func() -> void:
				coach.complete(&"gathering")
				coach.offer(&"crafting")
			)
		&"shop":
			(control as Shop).shop_opened.connect(func() -> void: coach.offer(&"shop"))
		&"auction":
			(control as AuctionHousePanel).auction_opened.connect(func() -> void: coach.offer(&"auction"))
		&"quest_tracker":
			_when_shown(control, func() -> void: coach.offer(&"quests"))
		&"compendium_window":
			_when_shown(control, func() -> void: coach.complete(&"compendium"))
		&"letters_window":
			_when_shown(control, func() -> void: coach.complete(&"letters"))
		&"invitations":
			control.child_entered_tree.connect(func(_prompt: Node) -> void: coach.offer(&"invitation"))
		&"deck_builder_window":
			_when_shown(control, func() -> void: coach.complete(&"first_card"))
		&"orders_window":
			_when_shown(control, func() -> void: coach.complete(&"first_bestia"))


func _when_shown(control: Control, then: Callable) -> void:
	control.visibility_changed.connect(func() -> void:
		if control.visible:
			then.call()
	)


func _on_entity_received(message: EntitySMSG) -> void:
	var entities := EntityManager.get_instance()
	if entities == null or message.EntityId != entities.get_owned_master_entity_id():
		return

	if message is SkillListSMSG:
		_on_skills(message)
	elif message is FishingComponentSMSG and not message.Removed:
		coach.complete(&"fishing")


func _on_skills(message: SkillListSMSG) -> void:
	for entry in message.Skills:
		if entry.Temporary or entry.FromEssence or entry.FromOrder or entry.Level == 0:
			continue
		if entry.SkillId == _BASIC_SKILL_ID and entry.Level >= _ALL_TREES_BASIC_SKILL_LEVEL:
			coach.offer(&"trees_open")
		elif entry.SkillId == _TRAPPING_SKILL_ID:
			coach.offer(&"trapping")
		var attack := AttackDB.get_instance().get_attack(entry.SkillId)
		if attack != null and not attack.tree.is_empty() and attack.tree != _NOVICE_TREE:
			coach.offer(&"profession")


func _on_items_gained(gains: Array[Dictionary]) -> void:
	for gain in gains:
		var item: ItemResource = gain["item"]
		if item != null and item.card_rules_id > 0:
			coach.offer(&"first_card")
		if item != null and item.item_id in _GATHERED_ITEM_IDS:
			coach.offer(&"gathering")


func _on_gear_changed(_taken_off: Array[EquippedItem], put_on: Array[EquippedItem]) -> void:
	for worn in put_on:
		var item := ItemDB.get_instance().get_item(worn.ItemId)
		if item != null and item.tool_kind == "FISHING":
			coach.offer(&"fishing")
