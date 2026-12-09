extends TutorialTriggers
## The intro's hints for the house: empty the chest, eat the apple, put the gear on.

## IntroBags: the apple, the stone hatchet and the leather jerkin.
const _APPLE := 1
const _HATCHET := 120
const _JERKIN := 164

var _apple_picked_up := false


func _on_start() -> void:
	coach.offer(&"intro_chest")
	coach.offer(&"intro_apple")
	ConnectionManager.entity_received.connect(_on_entity_received)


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

	if _HATCHET in held and _JERKIN in held:
		coach.complete(&"intro_chest")
		coach.offer(&"intro_equip")

	if _APPLE in held:
		_apple_picked_up = true
	elif _apple_picked_up:
		coach.complete(&"intro_apple")
