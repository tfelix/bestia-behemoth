class_name CraftingRequests

## Crafting, recipe discovery and the stations that queue work.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Asks the server to perform one recipe. [param target_unique_id] names the held item instance to work on
## and is 0 for a recipe that makes something instead.
##
## The server may refuse (materials short, station gone, already crafting) with an OperationError, and a
## craft that starts can still fail when it resolves - nothing is applied locally either way. Progress
## arrives as a CastingComponentSMSG, which is deliberately the same bar a spell cast uses.
## [param amount] crafts follow one another until the materials run out; only a producing recipe repeats.
static func craft_item(recipe_id: int, target_unique_id: int = 0, amount: int = 1) -> void:
	var msg = CraftItemCMSG.new()
	msg.RecipeId = recipe_id
	msg.TargetUniqueId = target_unique_id
	msg.Amount = amount
	ConnectionManager.send(msg)


## Opens the crafting window where the player stands. [param skill_id] is shown first, and 0 picks none.
## [param structure_id] keeps a window that is open at a station there. The answer arrives as
## CraftableRecipesSMSG.
static func open_crafting(skill_id: int = 0, structure_id: int = 0) -> void:
	var msg = OpenCraftingCMSG.new()
	msg.SkillId = skill_id
	msg.StructureId = structure_id
	ConnectionManager.send(msg)


## Tries a mix against the blueprints of [param skill_id]. [param materials] maps a held pile's player_item_id to
## the amount to use. The materials are always spent; the answer arrives as a DiscoveryResultSMSG.
static func discover_recipe(skill_id: int, materials: Dictionary) -> void:
	var msg = DiscoverRecipeCMSG.new()
	msg.SkillId = skill_id
	msg.PlayerItemIds = PackedInt64Array(materials.keys())
	msg.Amounts = PackedInt32Array(materials.values())
	ConnectionManager.send(msg)


## Puts a log on the campfire [param structure_id]. The answer is the crafting window again, with the new burn time.
static func add_wood(structure_id: int) -> void:
	var msg = AddWoodCMSG.new()
	msg.StructureId = structure_id
	ConnectionManager.send(msg)


## Queues [param amount] of [param recipe_id] at the station [param structure_id]. The ingredients move into the
## station at once; the answer is a StationStateSMSG.
static func queue_craft(structure_id: int, recipe_id: int, amount: int) -> void:
	var msg = QueueCraftCMSG.new()
	msg.StructureId = structure_id
	msg.RecipeId = recipe_id
	msg.Amount = amount
	ConnectionManager.send(msg)


## Takes entry [param index] off the queue of [param structure_id]; its unused ingredients come back.
static func cancel_queue_entry(structure_id: int, index: int) -> void:
	var msg = CancelQueueEntryCMSG.new()
	msg.StructureId = structure_id
	msg.Index = index
	ConnectionManager.send(msg)


## Sets [param worker_entity_id], one of the player's bestias, to work the station [param structure_id]; 0 sets the
## master. A bestia keeps working while the master is logged out.
static func set_station_worker(structure_id: int, worker_entity_id: int) -> void:
	var msg = SetStationWorkerCMSG.new()
	msg.StructureId = structure_id
	msg.WorkerEntityId = worker_entity_id
	ConnectionManager.send(msg)


## Lets the first idle bestia with the Craft job take the station [param structure_id].
static func set_station_any_free_crafter(structure_id: int) -> void:
	var msg = SetStationWorkerCMSG.new()
	msg.StructureId = structure_id
	msg.AnyFreeCrafter = true
	ConnectionManager.send(msg)
