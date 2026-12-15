class_name ItemRequests

## The bag and what is worn.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


static func get_inventory() -> void:
	var msg = GetInventoryCMSG.new()
	ConnectionManager.send(msg)


## [param args] carries whatever a scripted item gathered first - a placement position, a facing. Null for
## the ordinary case, where using the item is the whole request. Build one with ScriptArgsCls.new() and the
## keys in ScriptArgKeys.
static func use_item(player_item_id: int, args = null) -> void:
	var msg = UseItemCMSG.new()
	msg.PlayerItemId = player_item_id
	msg.Args = args
	ConnectionManager.send(msg)


## [param player_item_id] names the held pile or copy to drop from, as InventoryItem.player_item_id does.
static func drop_item(player_item_id: int, amount: int) -> void:
	var msg = DropItemCMSG.new()
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	ConnectionManager.send(msg)


## Hands a held item from one of the player's own entities to another standing next to it - the master and
## its bestias, any way round. [param player_item_id] names the item in [param from_entity_id]'s bag. The
## server may refuse (out of reach, too heavy) with an OperationError; both bags arrive fresh either way,
## so nothing is applied locally.
static func transfer_item(from_entity_id: int, to_entity_id: int, player_item_id: int, amount: int) -> void:
	var msg = TransferItemCMSG.new()
	msg.FromEntityId = from_entity_id
	msg.ToEntityId = to_entity_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	ConnectionManager.send(msg)


static func loot_item(entity_id: int) -> void:
	var msg = LootItemCMSG.new()
	msg.EntityId = entity_id
	ConnectionManager.send(msg)


## Asks the server to wear a held item. [param slot] is an EquipmentSlot ordinal (see
## Game/Item/equipment_slot.gd). [param player_item_id] names the held copy, as InventoryItem.player_item_id
## does. The server may refuse: it answers with an OperationError plus a fresh EquipmentComponentSMSG, so
## never assume success locally.
static func equip_item(player_item_id: int, slot: int) -> void:
	var msg = EquipItemCMSG.new()
	msg.PlayerItemId = player_item_id
	msg.Slot = slot
	ConnectionManager.send(msg)


static func unequip_item(slot: int) -> void:
	var msg = UnequipItemCMSG.new()
	msg.Slot = slot
	ConnectionManager.send(msg)


## Points the quiver at [param item_ids], shot in this order. The server answers with a fresh
## EquipmentComponentSMSG either way.
static func set_quiver(item_ids: Array[int]) -> void:
	var msg = SetQuiverCMSG.new()
	for item_id in item_ids:
		msg.ItemIds.append(item_id)
	ConnectionManager.send(msg)


## Answered by a BestiaEggSMSG.
static func inspect_egg(unique_id: int) -> void:
	var msg = InspectEggCMSG.new()
	msg.UniqueId = unique_id
	ConnectionManager.send(msg)
