class_name MasterRequests

## The account's masters, as the master select screen and master creation ask for them.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


static func list_bestia_master() -> void:
	var msg = GetMasterCMSG.new()
	ConnectionManager.send(msg)


## Requests the server to create a new master (character) for the current account.
## The result arrives as an OperationSuccess or an OperationError.
## [param body], [param face] and [param hair] are the proto enum values. [param spawn_point_id] is
## the id of a MasterSpawnPointCandidate from a MasterSMSG's SpawnPoints and is
## mandatory - there is no world-default spawn, the server refuses a request that names none.
## [param slot] is the account slot, counted from 0, the master is pinned to for good - the empty slot the
## player clicked. The server refuses one the account does not have or that already holds a master.
## [param effort_values] is the starting status value per attribute, keyed by
## StatusAttribute.field_key(). It must spend the creation budget exactly, or the server refuses the
## request - CreateNewMaster keeps its Create button disabled until it does.
static func create_master(
	character_name: String,
	body: int,
	face: int,
	hair: int,
	hair_color: Color,
	skin_color: Color,
	spawn_point_id: int,
	slot: int,
	effort_values: Dictionary,
) -> void:
	var msg = CreateMasterCMSG.new()
	msg.Name = character_name
	msg.Body = body
	msg.Face = face
	msg.Hair = hair
	msg.HairColor = hair_color
	msg.SkinColor = skin_color
	msg.SpawnPointId = spawn_point_id
	msg.Slot = slot
	msg.Strength = effort_values.get("strength", 0)
	msg.Agility = effort_values.get("agility", 0)
	msg.Vitality = effort_values.get("vitality", 0)
	msg.Intelligence = effort_values.get("intelligence", 0)
	msg.Dexterity = effort_values.get("dexterity", 0)
	msg.Willpower = effort_values.get("willpower", 0)
	ConnectionManager.send(msg)


## Requests permanent deletion of one of the account's masters. This cannot be undone - the character,
## its bestias, its items and its skills are gone.
## [param confirmation_name] is the name the player typed into the confirmation prompt, not the name read
## back from the master data: the server compares the two and refuses the deletion if they differ, which
## is what stops a stray click from costing a character.
## The result arrives as an OperationSuccess or an OperationError.
static func delete_master(master_id: int, confirmation_name: String) -> void:
	var msg = DeleteMasterCMSG.new()
	msg.MasterId = master_id
	msg.ConfirmationName = confirmation_name
	ConnectionManager.send(msg)
