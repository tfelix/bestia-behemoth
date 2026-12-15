class_name PlayerRequests

## What the player asks of the zone about the entities it drives: itself, the body it controls, its logout.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


static func get_self() -> void:
	var msg = GetSelfCMSG.new()
	ConnectionManager.send(msg)


## Asks to drive another of our own entities. Nothing changes here until an ActiveEntitySMSG arrives.
static func select_active_entity(entity_id: int) -> void:
	var msg = SelectActiveEntityCMSG.new()
	msg.EntityId = entity_id
	ConnectionManager.send(msg)


## Swings the active entity's basic attack at [param entity_id]. A basic attack carries no attack id and
## no level - it has no entry in the Attack DB at all. Casting a skill is [method SkillRequests.activate_skill].
static func send_attack_entity(entity_id: int) -> void:
	var msg = AttackEntityCMSG.new()
	msg.EntityId = entity_id
	ConnectionManager.send(msg)


## Asks for an emote on the entity we control, by its AnimationKind name ("CHEER"). Seen as its Animation component.
static func send_emote(kind: String) -> void:
	if not ConnectionManager.is_ready_to_send():
		return
	var msg = EmoteCMSG.new()
	msg.Kind = kind
	ConnectionManager.send(msg)


## Asks the server to revive the active entity at its save point. Only meaningful while that entity
## is dead; the server refuses it silently otherwise. Confirmation is its DeadComponentSMSG arriving
## with Removed = true.
static func request_respawn() -> void:
	ConnectionManager.send(RespawnCMSG.new())


## Requests the delayed logout countdown to start for the active master. Progress arrives via
## LogoutIntentComponentSMSG; completion is the master vanishing; abort is the same message, removed.
static func request_logout() -> void:
	ConnectionManager.send(RequestLogoutCMSG.new())


## Asks how the master and the three Orders stand; answered with a FactionStandingSMSG.
static func request_faction_standing() -> void:
	ConnectionManager.send(RequestFactionStandingCMSG.new())
