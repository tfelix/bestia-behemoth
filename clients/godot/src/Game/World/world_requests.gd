class_name WorldRequests

## Doing something to the world around the player: a prop, a townsperson, a structure, water, ground.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Asks the server to take a static prop (a mana crystal, an aetherite shard) straight into the
## inventory. [param entity_id] comes off a ChunkStaticEntitiesSMSG entry and is only valid while the
## client holds that chunk - a stale one is simply refused, so there is nothing to check here.
##
## The server may refuse (out of range, already taken, not a collectible kind) with an OperationError.
## Nothing is applied locally either way: the prop disappears when StaticEntityRemovedSMSG arrives.
static func collect_prop(entity_id: int) -> void:
	var msg = CollectPropCMSG.new()
	msg.EntityId = entity_id
	ConnectionManager.send(msg)


## Casts the active master's fishing line onto [param target], a water tile whose height is the water's top.
## A refusal comes back as an OperationError; the bobber arrives as a FishingComponentSMSG.
static func cast_line(target: Vector3) -> void:
	var msg = CastLineCMSG.new()
	msg.Target = target
	ConnectionManager.send(msg)


## Pulls the fishing line in. A catch arrives as an inventory gain.
static func strike_line() -> void:
	ConnectionManager.send(StrikeLineCMSG.new())


## Digs at a ground tile with the tool in the right hand. The server keeps going while a cache lies below.
static func dig(tile: Vector3) -> void:
	var msg = DigCMSG.new()
	msg.Position = tile
	ConnectionManager.send(msg)


## Clicking on something in the world. What it means is decided by the server from what the target is, so
## this one call covers starting to build, stopping again, and whatever a prop offers later.
##
## [param args] carries anything the interaction needed the player to choose first - see ScriptArgKeys.
static func interact_entity(entity_id: int, args = null) -> void:
	var msg = InteractEntityCMSG.new()
	msg.EntityId = entity_id
	msg.Args = args
	ConnectionManager.send(msg)


## Asks the server to deal with [param target_entity_id]. What that means is the server's decision -
## talking to a townsperson today. Answered with a ConversationSMSG, or with nothing at all when the
## target is not somebody who can be dealt with.
static func interact(target_entity_id: int) -> void:
	var msg = InteractCMSG.new()
	msg.EntityId = target_entity_id
	ConnectionManager.send(msg)


## Picks one of the options a ConversationSMSG offered. Send the option's TopicId, never its position -
## the server keeps no conversation and cannot resolve "the second one".
static func answer_conversation(target_entity_id: int, topic_id: int) -> void:
	var msg = ConversationChoiceCMSG.new()
	msg.EntityId = target_entity_id
	msg.TopicId = topic_id
	ConnectionManager.send(msg)


## Tells the server that the player is done talking to [param target_entity_id], who stood still for it.
static func end_conversation(target_entity_id: int) -> void:
	var msg = ConversationEndCMSG.new()
	msg.EntityId = target_entity_id
	ConnectionManager.send(msg)


## Starts or stops repairing [param entity_id]. A refusal comes back as an OperationError.
static func repair_structure(entity_id: int) -> void:
	var msg = RepairStructureCMSG.new()
	msg.EntityId = entity_id
	ConnectionManager.send(msg)
