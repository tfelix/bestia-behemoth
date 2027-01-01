class_name MovementPilot
extends Node

## Walks the player: to a click, or to something it acts on arrival - a prop to collect, a thing to talk to, a
## target to hit.
##
## The walk is the server's: one [method walk_to] to the goal is a journey it plans and walks however far. What is
## left here is the first few steps, walked at once rather than a round trip later, and for a goal noticing arrival
## and noticing a walk that got nowhere.
##
## [b]One goal at a time.[/b] Setting a goal is what cancels the one before it, and no two can steer the
## player at once. Switching to another entity cancels it too: the goal was that entity's. See [PilotGoal].

const _GROUP := "movement_pilot"

## How much closer a walk has to bring us to count as progress, in tiles.
##
## Not zero: a walk cut short by the server still moves the player a little, and one that ends against a
## wall would otherwise look like progress forever.
const _PROGRESS_TILES := 1.0

## Walks that achieved nothing before the goal is abandoned.
##
## Two rather than one because a single walk can legitimately stall on a step the server refused, and the
## second identical failure is the one that means a wall.
const _MAX_STALLS := 2

## Seconds to wait after sending a walk before looking at it again.
##
## The gap this covers is the round trip: the entity may not be moving from the moment the walk is sent
## until `PathComponentSMSG` comes back, and without a wait every one of those frames would send another.
const _WALK_COOLDOWN := 0.4

## The same for a goal that has moved off since. Shorter, or the body stands still while the creature it is after
## walks on, and still below the server's ten walks a second.
const _CHASE_COOLDOWN := 0.15

## How far inside the goal's reach a walk is aimed, in tiles. Rounding the aim to a whole tile moves it by up
## to half a diagonal, and this keeps it in reach after that.
const _AIM_INSIDE_REACH := 0.75

## The same for a goal on the move: a walk that ends at the edge of its reach has lost it again on arrival.
const _CHASE_INSIDE_REACH := 1.5

## How far a goal has to move, in tiles, before a walk under way is turned after it.
const _RETARGET_TILES := 1.0

## How far ahead [method steer] walks, in tiles, and with how much of that left it walks on. Far enough apart that a
## held stick costs the server a click or two a second, and near enough that a turn never has far to be taken back.
const _STEER_TILES := 6
const _STEER_ON_AT_TILES := 3.0
## A smaller turn of the stick is a thumb's tremble.
const _STEER_TURN := deg_to_rad(10.0)
## Below the server's ten walks a second, see MoveRequestRateLimit there.
const _STEER_PAUSE_MSEC := 130
## How far off straight ahead the stick has to point for the body to slide along what it runs into.
const _STEER_SLIDE_SLANT := 0.35

## [method steer] runs into something it cannot get past; [param tile] is the first one it is kept from.
signal steering_blocked(tile: Vector2i)

## The last click on the ground, until something replaces it. It outlives the walk: whether the body is still on its way
## is the entity's to say. A new object for every click, so two clicks on one tile can be told apart.
var walk_order: WalkOrder = null

var _goal: PilotGoal = null

## Whether the current goal is in reach and has been told so.
var _has_arrived := false

## Where the goal was when the last walk to it was sent.
var _aimed_for := Vector2.ZERO
var _stalls := 0
## Whether the last walk to the goal was aimed at something on the move, and so further in than a body should stand.
var _is_catching_up := false
## Seconds since the last walk to the goal was sent.
var _since_walk := INF

## How many walks have been ordered. The server sends the number back with its answer.
static var _clicks := 0

## The way a held stick is walking, null while nothing steers.
var _steer_line: TileLine = null
var _steer_direction := Vector2.ZERO
var _steer_again_at_msec := 0

## The nearest we have ever been to the goal, in tiles. A walk that fails to beat it walked into
## something - see [constant _MAX_STALLS].
var _closest := INF

## The one in the current scene, or null before [code]Game.tscn[/code] exists, so guard the result.
static func get_instance() -> MovementPilot:
	var loop := Engine.get_main_loop() as SceneTree
	return loop.get_first_node_in_group(_GROUP) as MovementPilot


func _enter_tree() -> void:
	add_to_group(_GROUP)


func _ready() -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager != null:
		entity_manager.controlled_entity_changed.connect(func(_previous: int, _now: int) -> void: cancel())


## Collects [param picker], walking to it first if it is out of reach.
func collect(picker: PropPicker) -> void:
	_start(CollectGoal.new(picker))


## Interacts with [param target], walking to it first if it is out of reach. [param entity_id] is the live
## server id of the thing, which the node itself does not always carry.
func interact(target: Node3D, entity_id: int) -> void:
	_start(InteractGoal.new(target, entity_id))


## Swings at [param target], walking to it first if it is out of reach. One message is sent on arrival and the
## server keeps swinging from there, so the goal is done the moment it lands. A held bow stops the walk at its
## range rather than at the target's side.
func attack(target: Node3D, entity_id: int) -> void:
	_start(AttackGoal.new(target, entity_id, _controlled_attack_range()))


## 1 until the server has sent combat stats, which is the reach of a swing.
func _controlled_attack_range() -> int:
	var entity_manager := EntityManager.get_instance()
	var entity: Entity = entity_manager.get_controlled_entity() if entity_manager else null
	if entity == null:
		return 1

	return entity.get_combat_stats().get("attack_range", 1)


## Picks up the item [param target] shows, walking to it first if it is out of reach.
func loot(target: Node3D, entity_id: int) -> void:
	_start(LootGoal.new(target, entity_id))


## Walks the controlled entity to [param destination], a ground position it can see, as the player's own order: it
## replaces whatever goal was being steered towards.
func walk_to(destination: Vector3) -> void:
	cancel()
	if _walk(destination):
		walk_order = WalkOrder.new(TileSpace.world_to_tile(destination))


## Walks on in [param direction] of the ground plane, x east and y south, for as long as it is called: every frame a
## stick is held. Replaces whatever goal was being steered towards, as [method walk_to] does.
func steer(direction: Vector2) -> void:
	cancel()
	var now := Time.get_ticks_msec()
	if now < _steer_again_at_msec:
		return

	var has_turned := _steer_line == null or absf(_steer_direction.angle_to(direction)) > _STEER_TURN
	var entity := _walker()
	if entity == null or entity.is_dead():
		return
	if not has_turned and entity.remaining_path_steps() > _STEER_ON_AT_TILES:
		return

	_steer_again_at_msec = now + _STEER_PAUSE_MSEC
	var join: Vector3 = entity.joining_tile()
	var walking := join.is_finite()
	var start: Vector3 = join if walking else entity.get_logical_position().round()
	var here := _horizontal(start)

	_steer_line = null if has_turned else _steer_line.starting_at(here)
	if _steer_line == null:
		_steer_line = TileLine.new(here, direction)
		_steer_direction = direction

	var path := _steered_path(start)
	if path.is_empty():
		_steer_line = null
		if not entity.is_moving():
			entity.turn_towards(Vector3(direction.x, 0.0, direction.y))
			steering_blocked.emit(Vector2i(TileLine.new(here, direction).tile(1)))
			return

	var end := path[-1] if not path.is_empty() else start
	if entity.is_moving() and _horizontal(end) == _horizontal(entity.path_end()):
		return
	if walking:
		path.push_front(join)
	_send_path(entity, end, path)


## Ends a [method steer] on the tile being stepped onto. Not [method MoveRequests.stop], which stands the body on the
## last tile it reached and so pulls it back.
func let_go() -> void:
	if _steer_line == null:
		return
	_steer_line = null

	var entity := _walker()
	if entity != null and entity.is_moving():
		_finish_step(entity)


## Stands the body still for a cast, on the tile being stepped onto. A goal is only held up: the walk to it goes on
## once the cast is over.
func stand_still() -> void:
	_steer_line = null
	walk_order = null
	var entity := _owned_entity()
	if entity != null and entity.is_moving():
		_finish_step(entity)


## Calls off whatever the controlled entity is doing: its walk, its swings or its cast.
func halt() -> void:
	_steer_line = null
	cancel()
	var entity := _owned_entity()
	if entity == null or not ConnectionManager.is_ready_to_send():
		return
	if entity.is_moving():
		_finish_step(entity)
	else:
		MoveRequests.stop(entity.entity_id)


## Ends the walk under way on the tile being stepped onto. False if it ends there anyway.
func _finish_step(entity: Entity) -> bool:
	var next: Vector3 = entity.joining_tile()
	if _horizontal(next) == _horizontal(entity.path_end()):
		return false

	_send_path(entity, next, [next])
	return true


## Stops steering. Safe to call when idle, which is what lets every manual order call it without
## asking first.
##
## Deliberately does not send a stop: the player's own click is already on its way and would be
## overwritten by one. Cancelling here means "stop steering", not "stand still".
func cancel() -> void:
	_goal = null
	walk_order = null


## [method cancel], but only if [param entity_id] is the body being steered: the player has just sent it elsewhere.
static func cancel_for(entity_id: int) -> void:
	var pilot := get_instance()
	if pilot == null:
		return

	var entity := pilot._owned_entity()
	if entity != null and entity.entity_id == entity_id:
		pilot.cancel()


func is_steering() -> bool:
	return _goal != null


func _process(delta: float) -> void:
	if _goal == null:
		return

	if not _goal.is_alive():
		cancel()
		return

	var entity := _owned_entity()
	if entity == null or entity.is_dead():
		cancel()
		return

	_since_walk += delta

	# Both the walk and the arrival action are refused without it. A socket dropped mid-goal is a frame or two ahead
	# of the scene change.
	if not ConnectionManager.is_ready_to_send():
		return

	var here := _horizontal(entity.get_logical_position())
	var gap := here.distance_to(_goal.destination())

	if _goal.arrives_on_server_position():
		# Nothing before the server is done walking: until then it stands somewhere behind the drawn body, and
		# a walk sent on top of its own would only replace it.
		if not entity.is_server_walk_over():
			return
		gap = _horizontal(entity.get_server_position()).distance_to(_goal.destination())

	# Tested before the cast hold below, so a prop already in reach is collected while channelling
	# rather than waiting out the cast.
	if gap <= _goal.arrival_tiles():
		var cut_short := _is_catching_up and _is_close_enough(entity) and _finish_step(entity)
		if cut_short or not _has_arrived:
			_arrive()
		return
	_has_arrived = false

	# The server lets no caster walk, so _walk is swallowed for as long as the bar runs.
	# Holding is the difference between a walk that waits the cast out and one that counts its own
	# swallowed walks as walking into a wall.
	if entity.is_held_by_cast():
		return

	var has_moved_off := _aimed_for.distance_to(_goal.destination()) >= _RETARGET_TILES
	if _since_walk < (_CHASE_COOLDOWN if has_moved_off else _WALK_COOLDOWN):
		return

	# The server is still walking it there, unless what it walks to has moved on.
	if entity.is_moving() and not has_moved_off:
		return
	# Coming no closer to something that walks away is no wall.
	if has_moved_off or _goal.is_on_the_move():
		_stalls = 0
		_closest = INF

	# A walk that got no closer walked into something. Measured against the best we have ever managed
	# rather than against where this walk began, so one that slides along a wall counts as the failure
	# it is.
	if gap > _closest - _PROGRESS_TILES:
		_stalls += 1
		if _stalls >= _MAX_STALLS:
			cancel()
			return
	else:
		_stalls = 0
	_closest = minf(_closest, gap)

	_send_walk(entity)


## Whether a walk after something on the move should end with the step being taken: it has stopped, or the step after
## this one would be into it.
func _is_close_enough(entity: Entity) -> bool:
	if not entity.is_moving():
		return false

	var apart := (_goal.destination() - _horizontal(entity.joining_tile())).abs()
	return not _goal.is_on_the_move() or maxf(apart.x, apart.y) <= 1.0


func _start(goal: PilotGoal) -> void:
	# A walk is only ever sent when the gap is larger than this, so at least one of its axes spans a
	# whole tile. That is what makes PathCalculator's empty-path case unreachable from _send_walk, and it
	# is worth an assert rather than a paragraph.
	assert(goal.arrival_tiles() >= sqrt(2))

	_goal = goal
	walk_order = null
	_stalls = 0
	_since_walk = INF
	_closest = INF
	_has_arrived = false
	_is_catching_up = false
	_aimed_for = goal.destination()


func _arrive() -> void:
	var goal := _goal
	_has_arrived = true
	_stalls = 0
	_closest = INF
	if not goal.follows():
		_goal = null
	goal.on_arrival()


## Sends the player walking to the goal, through the ordinary move path so the walk gets the same cast
## check and the same prediction as a click.
##
## Handed over as a world position, because that is what _walk takes: it floors its argument into a tile,
## so a raw tile coordinate would aim up to a whole tile short. The height is the player's own; the server
## puts each step on the ground anyway.
func _send_walk(entity: Entity) -> void:
	_since_walk = 0.0
	_aimed_for = _goal.destination()
	_is_catching_up = _goal.is_on_the_move()
	var at: Vector3 = entity.get_logical_position()
	var aim := _walk_aim(_horizontal(at))
	_walk(TileSpace.tile_centre(Vector3(aim.x, at.y, aim.y)))


## The tile a walk is sent to: on our side of the goal and just inside its reach, so the body stops where the
## action reaches from rather than walking on into the person it came to talk to. The goal's own tile once a walk
## has stalled, in case the tile in front of it is one the server will not walk onto, or when a swing has to catch up
## with something that walks away.
func _walk_aim(here: Vector2) -> Vector2:
	var goal := _goal.destination()
	var away := here - goal
	if _stalls > 0 or away.is_zero_approx():
		return goal

	var reach := _goal.arrival_tiles()
	var short_by := reach - (_CHASE_INSIDE_REACH if _is_catching_up else _AIM_INSIDE_REACH)
	while short_by > 0.0:
		var aim := (goal + away.normalized() * short_by).round()
		if aim.distance_to(goal) <= reach:
			return aim
		short_by -= 0.5

	return goal


## The controlled entity if it may walk right now, else null.
func _walker() -> Entity:
	if not ConnectionManager.is_ready_to_send():
		return null

	var entity := _owned_entity()
	if entity == null:
		printerr("MovementPilot: cannot move, no owned entity yet")
		return null

	# A cast holds its caster in place, and a craft would break off. MoveRequests.stop, which cancelling a logout
	# sends, is deliberately unaffected.
	if entity.is_held_by_cast():
		return null

	# Rooted: the server refuses the walk, so a predicted one would only snap back.
	if entity.speed() <= 0.0:
		return null

	return entity


## Moves the controlled entity to [param destination], walking the first tiles at once. False if no walk was sent.
func _walk(destination: Vector3) -> bool:
	var entity := _walker()
	if entity == null:
		return false

	# Mid-walk the route starts on the tile being stepped onto, and goes out with that tile in front so the server
	# joins it onto the walk there - see Entity.joining_tile. Otherwise from the logical position, not the rendered
	# one: the path is rounded to whole tiles on the way out (Vec3Convert), and the rendered position carries a
	# sub-voxel ground correction that can round the starting tile to the wrong side of a boundary.
	var join: Vector3 = entity.joining_tile()
	var walking := join.is_finite()
	var start: Vector3 = join if walking else entity.get_logical_position()
	var goal := TileSpace.world_to_tile(destination)
	var stream: Node = ConnectionManager.chunk_stream
	var changes_storey: bool = stream != null and stream.IsOnOtherStorey(start, goal)
	var drawn := PathCalculator.calculate_tile_path(start, destination)
	if drawn.is_empty() and not changes_storey:
		return false

	# Only as far as the server will walk it. Predicting a step it refuses - into a slope, out over deep water - had
	# the body walk on and then be pulled back to where the server stopped. The click still goes out whole: the
	# destination is the server's to plan a way round to, and its path takes over from where this one stops.
	var path := _walkable_prefix(start, drawn)
	# Straight at a room upstairs leads to the spot under it, away from the stairs: the server knows the way.
	if changes_storey and (path.is_empty() or not _is_same_floor_tile(path[-1], goal)):
		path.clear()
	if walking:
		path.push_front(join)

	# The tile the path was drawn to, not the raw click: the path floors it into a tile and the wire rounds it, so
	# every click in the upper half of a tile named the neighbour as the destination. The server then saw a leg that
	# stopped one short of its goal, planned its own over it, and the client - not recognising that answer as its own
	# click - waited it out and snapped back.
	_send_path(entity, goal, path)
	return true


func _is_same_floor_tile(tile: Vector3, other: Vector3) -> bool:
	return _horizontal(tile) == _horizontal(other) and not TileSpace.is_storey_apart(tile.y, other.y)


## Orders the walk to [param destination], a tile, and starts along [param path], its first steps.
func _send_path(entity: Entity, destination: Vector3, path: Array[Vector3]) -> void:
	_clicks += 1
	MoveRequests.walk(entity.entity_id, destination, path, _clicks)

	# Walk it now rather than a round trip from now. Waiting for the server's own PathComponentSMSG before moving put
	# the whole round trip between the click and the first step, which is what made movement feel unresponsive
	# however well the interpolation behaved. The server walks these steps as sent when they are valid - see
	# Entity.predict_path for what happens when it disagrees, or does not answer.
	if not path.is_empty():
		entity.predict_path(path, _clicks)


## The steps of [param path] the server would take from [param start], stopping before the first it would refuse -
## the same cut its ClientLeg makes. Each step lands on the floor the server would put it on; where the terrain is not
## streamed the step is taken on trust, as the server takes it.
func _walkable_prefix(start: Vector3, path: Array[Vector3]) -> Array[Vector3]:
	var stream: Node = ConnectionManager.chunk_stream
	if stream == null:
		return path

	var walkable: Array[Vector3] = []
	var from := start
	for step in path:
		var landing: float = stream.StepLanding(from.x, from.y, from.z, step.x, step.z)
		if is_nan(landing):
			break
		var landed := Vector3(step.x, roundf(landing) if is_finite(landing) else step.y, step.z)
		walkable.append(landed)
		from = landed

	return walkable


## The next steps of [member _steer_line] from [param start], up to the first the server would refuse. Where already the
## very first is refused, the steps along what is in the way.
func _steered_path(start: Vector3) -> Array[Vector3]:
	var ahead: Array[Vector3] = []
	for index in range(1, _STEER_TILES + 1):
		var tile := _steer_line.tile(index)
		ahead.append(Vector3(tile.x, start.y, tile.y))
	var path := _walkable_prefix(start, ahead)
	if not path.is_empty():
		return path

	var slant := _steer_direction / maxf(absf(_steer_direction.x), absf(_steer_direction.y))
	var along_x := Vector2(signf(slant.x), 0.0) if absf(slant.x) > _STEER_SLIDE_SLANT else Vector2.ZERO
	var along_z := Vector2(0.0, signf(slant.y)) if absf(slant.y) > _STEER_SLIDE_SLANT else Vector2.ZERO
	var ways: Array[Vector2] = [along_x, along_z]
	if absf(slant.y) > absf(slant.x):
		ways.reverse()
	for way in ways:
		# Straight at the wall is no way along it, and it was just refused.
		if way.is_zero_approx() or way == _steer_line.tile(1) - _horizontal(start):
			continue
		path = _slide(start, way)
		if not path.is_empty():
			return path

	if along_x != Vector2.ZERO and along_z != Vector2.ZERO:
		return path
	return _step_aside(start, slant)


## One step to the side where that clears the way ahead, as for a door the body stands half beside.
func _step_aside(start: Vector3, slant: Vector2) -> Array[Vector3]:
	var ahead := Vector3(roundf(slant.x), 0.0, roundf(slant.y))
	var lean := Vector3(slant.x, 0.0, slant.y) - ahead
	var aside := Vector3(absf(ahead.z), 0.0, absf(ahead.x))
	if lean.dot(aside) < 0.0:
		aside = -aside
	for side: Vector3 in [aside, -aside]:
		var path := _walkable_prefix(start, [start + side, start + side + ahead])
		if path.size() == 2:
			return path
	return []


## Steps from [param start] in the direction of [param way], until the wanted direction is free again.
func _slide(start: Vector3, way: Vector2) -> Array[Vector3]:
	var path: Array[Vector3] = []
	var from := start
	for _i in _STEER_TILES:
		var step := _walkable_prefix(from, [from + Vector3(way.x, 0.0, way.y)])
		if step.is_empty():
			break
		from = step[0]
		path.append(from)
		var wanted := TileLine.new(_horizontal(from), _steer_direction).tile(1)
		if not _walkable_prefix(from, [Vector3(wanted.x, from.y, wanted.y)]).is_empty():
			break
	return path


## The x and z of a logical position, as the plane everything here reasons in. Godot is Y-up, so the
## northing is z - the same swap [code]MapView.player_metres[/code] performs.
func _horizontal(logical: Vector3) -> Vector2:
	return Vector2(logical.x, logical.z)


func _owned_entity() -> Entity:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return null
	var entity = entity_manager.get_controlled_entity()
	return entity if is_instance_valid(entity) else null
