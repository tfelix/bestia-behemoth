class_name BestiaRequests

## The master's bestias: their names, orders, diary, storage and the Compendium.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Names one of our party bestias; an empty [param bestia_name] gives it back its species' name. The new
## name comes back with OwnedBestiasSMSG and on its name tag.
static func rename_bestia(entity_id: int, bestia_name: String) -> void:
	var msg = RenameBestiaCMSG.new()
	msg.EntityId = entity_id
	msg.Name = bestia_name
	ConnectionManager.send(msg)


static func get_bestia_diary() -> void:
	ConnectionManager.send(GetBestiaDiaryCMSG.new())


static func get_bestia_orders(player_bestia_id: int) -> void:
	var msg = GetBestiaOrdersCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	ConnectionManager.send(msg)


## Gives a bestia [param orders]. With a [param preset_id] it follows that preset and keeps only
## [param own_overrides] as its own numbers. Answered by a BestiaAiConfigSMSG, or an OperationError.
static func set_bestia_orders(
	player_bestia_id: int,
	orders: OrderSheet,
	preset_id: int,
	own_overrides: Dictionary,
) -> void:
	var msg = SetBestiaAiConfigCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	msg.Orders = orders
	msg.PresetId = preset_id
	msg.OwnOverrides = own_overrides
	ConnectionManager.send(msg)


static func get_order_book() -> void:
	ConnectionManager.send(GetOrderBookCMSG.new())


## Creates a preset, or with a [param preset_id] changes it for every bestia that follows it. Answered by an
## OrderBookSMSG, or an OperationError.
static func save_order_preset(preset_id: int, preset_name: String, orders: OrderSheet) -> void:
	var msg = SaveOrderPresetCMSG.new()
	msg.PresetId = preset_id
	msg.Name = preset_name
	msg.Orders = orders
	ConnectionManager.send(msg)


static func delete_order_preset(preset_id: int) -> void:
	var msg = DeleteOrderPresetCMSG.new()
	msg.PresetId = preset_id
	ConnectionManager.send(msg)


## Names a work area of [param radius] tiles around where the bestia stands. Answered by an OrderBookSMSG.
static func save_work_area(player_bestia_id: int, area_name: String, radius: int) -> void:
	var msg = SaveWorkAreaCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	msg.Name = area_name
	msg.Radius = radius
	ConnectionManager.send(msg)


## Asks for the selected master's Bestia Compendium; answered with a CompendiumSMSG.
static func request_compendium() -> void:
	ConnectionManager.send(RequestCompendiumCMSG.new())


## Opens the bestia storage with the Bestia Ledger; answered with a BestiaStorageSMSG.
static func open_bestia_storage() -> void:
	ConnectionManager.send(OpenBestiaStorageCMSG.new())


## Brings a stored bestia into a free active slot, next to the master.
static func summon_stored_bestia(player_bestia_id: int) -> void:
	var msg = SummonStoredBestiaCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	ConnectionManager.send(msg)


## Puts the active bestia [param active_entity_id] into storage and the stored one where it stood.
static func swap_stored_bestia(stored_player_bestia_id: int, active_entity_id: int) -> void:
	var msg = SwapStoredBestiaCMSG.new()
	msg.StoredPlayerBestiaId = stored_player_bestia_id
	msg.ActiveEntityId = active_entity_id
	ConnectionManager.send(msg)


## Gives up a stored bestia for good.
static func release_stored_bestia(player_bestia_id: int) -> void:
	var msg = ReleaseStoredBestiaCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	ConnectionManager.send(msg)
