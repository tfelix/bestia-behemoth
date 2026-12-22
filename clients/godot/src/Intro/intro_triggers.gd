extends TutorialTriggers
## The intro's hints: empty the chest, eat the apple, put the gear on, talk to Dörthe, chop firewood, and at the end use
## Mana Eruption.

## IntroBags: the apple, the stone hatchet and the leather jerkin.
const _APPLE := 1
const _HATCHET := 120
const _JERKIN := 164
const _LOG := 59

var _apple_picked_up := false
var _chest_emptied := false
var _apple_eaten := false


func _on_start() -> void:
	# Not before the player has read the thought they wake up with: the chest would light up behind it.
	DialogManager.all_dialogs_closed.connect(_offer_first_hints, CONNECT_ONE_SHOT)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(ConversationSMSG).connect(_on_conversation_received)
	ConnectionManager.session.intro_connector.Cue.connect(_on_cue)


func _offer_first_hints() -> void:
	coach.offer(&"intro_chest")
	coach.offer(&"intro_apple")


func _on_cue(cue_name: String, _at: Vector3) -> void:
	match cue_name:
		"eruption_ready":
			coach.offer(&"intro_eruption")
		"eruption":
			coach.complete(&"intro_eruption")


func _on_entity_received(message: EntitySMSG) -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null or message.EntityId != entity_manager.get_owned_master_entity_id():
		return

	if message is InventoryComponentSMSG:
		_on_master_bag_changed(message)
	elif message is EquipmentComponentSMSG and message.Items.size() >= 2:
		coach.complete(&"intro_equip")


func _on_master_bag_changed(bag: InventoryComponentSMSG) -> void:
	var held := Array(bag.Items).map(func(item) -> int: return item.ItemId)

	if _HATCHET in held and _JERKIN in held and not _chest_emptied:
		_chest_emptied = true
		coach.complete(&"intro_chest")
		coach.offer(&"intro_equip")

	if _APPLE in held:
		_apple_picked_up = true
	elif _apple_picked_up and not _apple_eaten:
		_apple_eaten = true
		coach.complete(&"intro_apple")

	# The door opens on these two, and Dörthe waits outside it.
	if _chest_emptied and _apple_eaten:
		coach.offer(&"intro_talk")

	if _LOG in held:
		coach.complete(&"intro_chop")


func _on_conversation_received(message) -> void:
	if message.SpeakerEntityId != ConnectionManager.session.intro_connector.DoertheEntityId:
		return

	coach.complete(&"intro_talk")
	# Once she has asked for the wood (IntroDoerthe's lines).
	if message.Speech.Key.begins_with("INTRO_DOERTHE_WOOD") or message.Speech.Key == "INTRO_DOERTHE_REMINDER":
		coach.offer(&"intro_chop")
