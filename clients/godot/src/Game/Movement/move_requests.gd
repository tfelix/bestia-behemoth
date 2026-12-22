class_name MoveRequests

## Sending the player's own entities somewhere. Which way the controlled entity walks to a click, and its prediction,
## are [MovementPilot]'s.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Walks [param entity_id] to [param destination], a tile. [param first_leg] is the client's own path for the first
## steps, which the server walks as sent where they are valid and joins its own plan onto. The walk that answers
## carries [param click].
static func walk(entity_id: int, destination: Vector3, first_leg: Array[Vector3], click: int) -> void:
	var waypoints: Array[Vector3] = [destination]
	var msg := MoveEntityCMSG.new()
	msg.EntityId = entity_id
	msg.Waypoints = waypoints
	msg.FirstLeg = first_leg
	msg.Click = click
	ConnectionManager.send(msg)


## Stops [param entity_id] where it stands: a move with an empty path. The server also counts it as player activity,
## which is what cancels a pending logout.
static func stop(entity_id: int) -> void:
	var msg := MoveEntityCMSG.new()
	msg.EntityId = entity_id
	ConnectionManager.send(msg)


## Sends one of the player's own entities through [param waypoints], however far: the server plans the way and
## keeps walking it while the player looks elsewhere. [param append] adds them to the journey under way;
## [param journey_name] and [param route_key] say which saved route it follows, if any.
static func send_on_journey(
	entity_id: int, waypoints: Array[Vector3], append: bool = false, journey_name: String = "", route_key: String = ""
) -> void:
	var msg := MoveEntityCMSG.new()
	msg.EntityId = entity_id
	msg.Waypoints = waypoints
	msg.Append = append
	msg.Name = journey_name
	msg.RouteKey = route_key
	ConnectionManager.send(msg)
