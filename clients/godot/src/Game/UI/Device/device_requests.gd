class_name DeviceRequests

## The player's devices and Breeding Farms.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Sends the pair to the farm with one Nesting Bundle. Answered by a BreedingFarmSMSG, or an OperationError.
static func start_breeding(structure_id: int, mother_entity_id: int, father_entity_id: int) -> void:
	var msg = StartBreedingCMSG.new()
	msg.StructureId = structure_id
	msg.MotherEntityId = mother_entity_id
	msg.FatherEntityId = father_entity_id
	ConnectionManager.send(msg)


static func release_breeding_pair(structure_id: int) -> void:
	var msg = ReleaseBreedingPairCMSG.new()
	msg.StructureId = structure_id
	ConnectionManager.send(msg)


## From a Breeding Farm. An Incubator's egg comes out through [method device_take_input].
static func take_egg(structure_id: int) -> void:
	var msg = TakeEggCMSG.new()
	msg.StructureId = structure_id
	ConnectionManager.send(msg)


## Puts [param amount] of [param item_id] from the master's bag into [param input] of their device, or the one
## instance [param unique_id] when it is not 0. Answered by a DeviceStateSMSG.
static func device_load(structure_id: int, input: int, item_id: int, amount: int, unique_id: int = 0) -> void:
	var msg = DeviceLoadCMSG.new()
	msg.StructureId = structure_id
	msg.Input = input
	msg.ItemId = item_id
	msg.Amount = amount
	msg.UniqueId = unique_id
	ConnectionManager.send(msg)


## One stack of a device's output into the master's bag, or every stack that fits when [param stack] is -1.
static func device_take_output(structure_id: int, stack: int = -1) -> void:
	var msg = DeviceTakeCMSG.new()
	msg.StructureId = structure_id
	msg.AllOutput = stack < 0
	msg.Output = stack
	ConnectionManager.send(msg)


## What is in [param input] of a device back into the master's bag, if the device lets it go.
static func device_take_input(structure_id: int, input: int) -> void:
	var msg = DeviceTakeCMSG.new()
	msg.StructureId = structure_id
	msg.Input = input
	ConnectionManager.send(msg)
