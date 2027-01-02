class_name Entity extends Node3D

# Movement prediction
# ===================
# Entities follow server-sent paths client-side with the same integrator as the server's MoveSystem.
# Waypoints arrive when a walk starts or changes (PathComponentSMSG; an empty one means "stopped" and says
# where), plus a resync position every MoveSystem.POSITION_RESYNC_STEPS tiles and a speed in tiles/second.
# A change that continues the walk under way is spliced onto it - see _join_index.
#
# Our own click is walked at once, a trip ahead of the server, and its answer is recognised by the click's number -
# see predict_path. Every other walk is played back a moment late by the server's clock - see _playback_step - so
# that news of a turn or a stop arrives before the body has walked past it.
#
# `position` is _logical_position plus half a tile horizontally (a tile coordinate names its corner,
# see TileSpace) and _ground_offset vertically. Everything else here works in logical space, so use
# get_logical_position() outside this file - rounding `position` back can land a tile away.


var MasterModelScn = preload("res://Game/Entity/Visual/MasterVisual/MasterVisual.tscn")
var TownsfolkModelScn = preload("res://Game/Entity/Visual/TownsfolkVisual/TownsfolkVisual.tscn")
var StructureVisualScn = preload("res://Game/Entity/Visual/StructureVisual/StructureVisual.tscn")
const PropVisualBuilderScript = preload("res://Game/World/PropVisualBuilder.cs")
var Camera = preload("res://Game/SpringArmCamera/SpringArmCamera.tscn")
const _AREA_MARKER_SCENE := preload("res://Game/VFX/AreaMarker/AreaMarker.tscn")

var entity_id: int = 0

# Species id of this entity's body, 0 for anything that is not a bestia. Kept because disposition is
# decided from it - see EntityManager.is_entity_friendly.
var _bestia_id: int = 0

# True once a TownsfolkVisual has arrived. Townsfolk carry no species id, so this is what answers
# is_non_combatant for them - see there.
var _is_townsfolk: bool = false

# True for a body that can be fought: a bestia, a townsperson or a master. A ward stone, an item or an effect
# is none of these - see EntityManager.can_be_harmed.
var _is_creature: bool = false

# This entity's own name, for anything that labels it. Empty for a mob, which has only a species.
var _display_name: String = ""

## Plays effects on this entity's body: a teleport's dissolve, a status effect's tint.
@onready var fx: EntityFx = $Fx
@onready var work: EntityWork = $Work

# Latest state pushed by the server, cached because the window or HUD showing it may be closed.
#
# Buffs and debuffs (BuffListEntry).
var _effects: Array = []

# Skill points (masters only).
var _skill_points: int = 0

# Worn items by EquipmentSlot ordinal.
var _equipment: Dictionary[int, EquippedItem] = {}
var _quiver: Array[int] = []

# Effective base status values: {"strength": int, ...}.
var _status_values: Dictionary = {}

# Unbuffed status values, same keys - the next point's cost is priced off these, not the buffed ones.
var _base_status_values: Dictionary = {}

# What the attributes, level and gear add up to in a fight, resolved by the server (owner only): {"atk": int,
# "weapon_atk": int, "matk", "weapon_matk", "hit", "flee", "crit", "soft_defense", "hard_defense", "aspd"}.
# Empty until the first push.
var _combat_stats: Dictionary = {}

# Status points (masters only).
var _status_points: int = 0
var _honor: int = 0

# Condition pools, null until the first push - a master spawns full, so that may be its only one.
var _health: ConditionPool = null
var _mana: ConditionPool = null
var _stamina: ConditionPool = null

# The last health, mana, worn gear and guild tag pushes, replayed into a visual that was built after they arrived - see
# _seed_visual. The guild tag is null while the entity's master is in no guild.
var _last_health_msg: HealthComponentSMSG = null
var _last_mana_msg: ManaComponentSMSG = null
var _last_worn_gear_msg: WornGearComponentSMSG = null
var _guild_tag: GuildTagComponentSMSG = null
## The Order its master is sworn to, as the wire value; OrderBadgeLine.NONE while unsworn.
var _faction: int = OrderBadgeLine.NONE
## A player bestia's own name and its owner, for its name tag.
var _bestia_tag: BestiaTagComponentSMSG = null
var _item_enchantments: ItemEnchantmentsComponentSMSG = null
var _loot_claim: LootClaimComponentSMSG = null

# A quest board's open levels, kept for a visual that is built after they arrived.
var _last_offer_msg: BlackboardOfferComponentSMSG

# Base level, 0 until the first push. Sent for everything in range, so a stranger's mob shows it on hover too.
var _level: int = 0
var _level_up_fx: LevelUpFx = null

# True while lying dead awaiting respawn (player bodies only; mobs vanish). Gates the walk/idle pose.
var _is_dead: bool = false

# What decides whether a death bleeds, see _bleed. A body that arrives already dead is in its column's ground
# snapshot, so only one seen alive for a frame first adds blood of its own.
var _has_position: bool = false      # the server has said where this is, as opposed to the origin it starts at
var _seen_alive: bool = false
var _bled: bool = false

## Where this entity is, in words. Owner-only on the wire, so null on all but the local master.
var _place: PlaceComponentSMSG = null

## The site this entity is, or null for anything but a construction site. A kit ghost keeps its distance from it.
var _construction: ConstructionComponentSMSG = null

# True while channelling a skill; on the owned entity it also blocks movement input.
var _casting: bool = false
# Whether that bar is a skill's. A craft's is the same bar, and it breaks off when its worker walks.
var _is_cast_a_skill: bool = false
var _cast_ends_msec: int = 0
var _cast_deadline_msec: int = 0    # when a cast shown before the server confirmed it is given up, 0 for none
var _strike_shown_until_msec: int = 0
## Marks the ground the cast is about to hit, null while none is.
var _cast_marker: AreaMarker = null

var _camera: Node3D = null
## Whether the player drives this entity; its body then lets clicks through to the ground behind it.
var _driven := false
var _speed: float = 2.5


# Movement prediction: follow the server's path in metres of ground covered, matching MoveSystem, which
# charges each step the distance it actually spans - 1 for a cardinal step and sqrt(2) for a diagonal.
#
# Metres rather than a count of waypoints, and that is what makes the two agree. Advancing one waypoint per
# 1/speed seconds made diagonals 41% faster in world space; it also meant the partial first segment left by
# every re-anchor cost a whole step's worth of time, so the client ran slower than the server and lived on
# the correction below. See _arc.
var _nodes: Array[Vector3] = []      # [anchor, wp1, wp2, ...]
var _arc: Array[float] = []          # ground distance from _nodes[0] to each node, so _arc[0] is always 0
var _travelled: float = 0.0          # metres along _nodes
var _error: float = 0.0              # outstanding server correction, in metres
var _is_moving: bool = false
var _seg: int = 0                    # cursor into _nodes, so _segment_at need not rescan from zero
# Highest index of _nodes whose tile the ground has been told about, see _emit_footfalls. Node 0 is the anchor the
# walk was joined at, not a step, so it starts there.
var _footfall_node: int = 0

# The way the visual turns to and how fast it is turning, in radians about the vertical axis. The speed carries over
# when the way changes mid-turn, so a new click bends the turn instead of restarting it.
var _yaw_target: float = 0.0
var _yaw_speed: float = 0.0
var _is_turning: bool = false
# A walk this client started on its own click, still waiting for the server to confirm it. Empty on every
# entity but our own, and cleared the moment the server answers. See predict_path.
var _predicted_path: Array[Vector3] = []
var _predicted_click: int = 0        # the number of that click, see MoveEntityCMSG.Click
var _prediction_deadline_msec: int = 0
# Whether that walk set off from standing rather than continuing one, which decides what a position push means
# while it waits - see update_position.
var _predicted_from_standing: bool = false
# The walk a continuing prediction replaced, kept until it is answered so that an unanswered one can go back to
# it. Empty for a prediction from standing, where the server's last position is current and is the way back.
var _unpredicted_nodes: Array[Vector3] = []
var _unpredicted_arc: Array[float] = []
var _unpredicted_was_predicted: bool = false
var _unpredicted_awaiting_arrival: bool = false
var _unpredicted_destination: Vector3 = Vector3.ZERO
var _unpredicted_join: int = 0

# Whether the walk currently running is one we started ourselves, as opposed to one the server handed us for
# somebody else's entity. Outlives _predicted_path, which only covers the wait for confirmation: we stay a
# one-way trip ahead of the server for the whole walk, and update_position has to know that is expected.
var _is_predicted_walk: bool = false

# Where the server was along _nodes at a moment of its own clock, which says where to draw a walk that is not ours
# at any other. The time is 0 while the server has not said.
var _known_arc: float = 0.0
var _known_at: float = 0.0
var _awaiting_start: bool = false     # a walk whose first moment is not due yet

# How far the body is still drawn from where it belongs, faded out after every hard correction.
var _smoothing: Vector3 = Vector3.ZERO
const _SMOOTHING_TIME: float = 0.06   # seconds for it to fall to a third

# Where a walk we predicted is headed, while the server's own account of that walk is still arriving. Every
# position it reports is a trip old, so on a short walk they all land after we have finished it - and
# snapping to one would yank the entity back to a tile it has already left. Cleared by the empty path the
# server sends when it drops the path, which is the end of every walk.
var _awaiting_arrival: bool = false
var _predicted_destination: Vector3 = Vector3.ZERO

# The pose the walk/idle heuristic last asked for, latched so it is asked for once per change rather than
# once per frame. Cleared whenever something else takes the pose - a death, or a server posture being
# dropped - so the heuristic re-asserts rather than staying silent on a stale answer.
var _driven_pose: String = ""

# The server's posture, outranked only by death. "IDLE" means it asserts nothing and the local
# walk/idle heuristic owns the pose. Walk and idle never arrive here - sleeping and the like do.
const _POSTURE_NONE = "IDLE"
# Played once like an emote, but no player asks for it, so EmoteDB does not know it.
const _POSTURE_PICK_UP = "PICK_UP"
const _POSTURE_SLEEP = "SLEEP"
var _posture: String = _POSTURE_NONE
# The message that set _posture, replayed onto a visual that arrives later or a body that gets back up.
var _last_animation_msg: AnimationComponentSMSG = null
var _is_shown_in_bed: bool = false
const _STEP_ASIDE_SECONDS: float = 0.25
var _stepping_aside: Tween = null


const _CORRECTION_IGNORE: float = 0.4    # metres of desync trusted as latency, not error
const _CORRECTION_TIME: float = 0.25     # seconds to bleed a correction back in
const _CORRECTION_MAX_BOOST: float = 2.5 # cap on extra metres/sec while catching up
const _SNAP_METRES: float = 8.0          # desync this large just snaps; anything under it is bled in
# How much of its own pace a walk gives up to let the server catch up. Stopping dead for the whole error read as
# a stutter, and the server's report of a walk is often just late: a tick that ran long sends a position it
# computed before the stall, which reads as the client being ahead although nothing is wrong with it.
const _CORRECTION_SLOWDOWN: float = 0.5
const _WARN_CORRECTION_METRES: float = 1.0  # a correction this large is logged, see _warn_correction
# When the last path message was handled, by the server's tick and the client's two clocks, so a stop that lands
# far from where we stand says whether the path came late or the walk ran slow - see _path_timing.
const _SERVER_TICK_MSEC: int = 50   # zone-server tick-rate 20
var _path_at_tick: int = -1
var _path_at_msec: int = 0
var _frame_time_since_path: float = 0.0
# Shortest an unconfirmed prediction may be given, whatever the measured round trip says. A local server
# reports well under a millisecond, and letting the grace follow it down would abandon a good prediction
# over one hitched frame.
const _PREDICTION_GRACE_FLOOR_MSEC: int = 600
# How long after a refusal the server's own way to the click may still arrive.
const _REFUSAL_GRACE_MSEC: int = 120
# How quickly a body turns: it is half way round after 1.7 / this and all but there after 4 / this, in seconds.
const _TURN_RATE: float = 14.0
# A walking body faces the point it reaches this much later, so it leans into a corner and does not twitch along a
# diagonal of single tiles. About what the turn itself lags behind.
const _LOOK_AHEAD_SECONDS: float = 0.18
const _VISUAL_NODE_NAME = "Visual"
const _GRASS_MARGIN_METRES := 0.35  # a blade is as wide as this and gives way before the body is on its root
const _LEVEL_UP_SOUND: AudioStream = preload("res://Manager/AudioManager/audio/fx/level_up.wav")
const _LEVEL_UP_FX: PackedScene = preload("res://Game/VFX/LevelUp/LevelUpWings.tscn")
const _WARDED_EFFECT_ID: int = 10  # the server's StatusEffectId.WARDED
const _SPELL_BINDING_GLYPH_EFFECT_ID: int = 18  # the server's SpellBindingGlyphs.GLYPH_VISUAL_ID

# Ground snapping (see _update_ground_offset).
const _GROUND_MAX_RATE: float = 6.0      # metres/second the correction may travel
const _GROUND_MAX_OFFSET: float = 1.0    # metres of correction the terrain is trusted for

# Where the server says this entity is: whole-voxel coordinates in Godot's axis order, lerped
# between two of them while moving. `position` is this plus the drawing corrections.
var _logical_position: Vector3 = Vector3.ZERO

# The last position the server actually stated, as opposed to the one we interpolated towards it. A
# prediction that is never answered has no stop message to land on - see _abandon_prediction.
var _server_position: Vector3 = Vector3.ZERO

# Whether the server has a walk under way for this entity: set by a path, cleared by the empty path that ends
# every walk. Unlike _is_moving it does not follow our interpolation, which runs a trip ahead of the server.
var _server_walking: bool = false

# Height correction that puts the feet on the drawn terrain - see _update_ground_offset.
var _ground_offset: float = 0.0

# The correction last probed, NAN while unknown, and where. The ground can also change under a body that stands
# still, when somebody digs or its chunk arrives, so even then it is probed again every so many seconds. A random
# number of them, so that a crowd does not do it in the same frame.
const _GROUND_RECHECK_SECONDS_MIN: float = 0.1
const _GROUND_RECHECK_SECONDS_MAX: float = 0.2
var _probed_offset: float = NAN
var _probed_position: Vector3 = Vector3.ZERO
var _ground_recheck_in: float = 0.0

## Kind and id of the body built by [method update_visual], so a repeated snapshot can leave it standing.
var _visual_key: String = ""

const _HELD_GROUND_CHECK_SECONDS: float = 0.25
var _since_held_ground_check: float = _HELD_GROUND_CHECK_SECONDS


## The longest frame, in seconds, seen in the last [constant _HITCH_WINDOW_MSEC] and when it happened. Shared by
## every entity: a correction line reads it to say whether this client hitched, as against the server stalling.
## The zone logs its own slow ticks with a wall-clock time, so the two logs can be laid side by side.
const _HITCH_WINDOW_MSEC: int = 3000
static var _worst_frame: float = 0.0
static var _worst_frame_at_msec: int = 0

# One answer per frame for every entity, see _update_clocks.
static var _clocks_frame: int = -1
static var _wall_usec: int = 0
static var _frame_seconds: float = 0.0
static var _playback_time: float = 0.0
# Godot hands out no more than eight physics steps of time per frame, so a longer hitch loses the rest.
const _LOST_TIME_SECONDS: float = 0.05


static func _update_clocks(delta: float) -> void:
	var frame := Engine.get_process_frames()
	if frame == _clocks_frame:
		return

	var now := Time.get_ticks_usec()
	var wall := (now - _wall_usec) / 1000000.0
	var is_next_frame := _clocks_frame == frame - 1
	_frame_seconds = wall if is_next_frame and wall > delta + _LOST_TIME_SECONDS else delta
	_wall_usec = now
	_clocks_frame = frame
	_playback_time = ConnectionManager.playback_time()


func _process(frame_delta: float) -> void:
	_update_clocks(frame_delta)
	var delta := _frame_seconds
	var now_msec := Time.get_ticks_msec()
	if delta >= _worst_frame or now_msec - _worst_frame_at_msec > _HITCH_WINDOW_MSEC:
		_worst_frame = delta
		_worst_frame_at_msec = now_msec
	_frame_time_since_path += delta

	# Where the last frame left the body rather than where this one starts: a network message between frames moves
	# it too, and that is exactly the kind of jump this is looking for.
	var drawn_before := _last_drawn
	var error_before := _error
	var ground_before := _ground_offset

	var was_smoothing := _smoothing != Vector3.ZERO
	_smoothing = Vector3.ZERO if _smoothing.length_squared() < 0.0001 else _smoothing * exp(-delta / _SMOOTHING_TIME)
	_update_movement(delta)
	if was_smoothing:
		_apply_position()
	_update_turn(delta)
	_update_unanswered_cast()
	_update_ground_offset(delta)
	_update_visible_on_drawn_ground(delta)

	_log_jerk(delta, drawn_before, error_before, ground_before)
	_brush_grass(drawn_before)
	_last_drawn = position
	_jerk_cause = ""

	# After a whole frame, so everything an appear snapshot says about a body has been applied by now.
	if _has_position and not _is_dead:
		_seen_alive = true


func _update_movement(delta: float) -> void:
	# A corpse neither walks nor idles - its pose belongs to the visual.
	if _is_dead:
		return

	# An emote or a pickup never survives a step: the server ends it on the move that starts the walk, so the walk
	# is not held back waiting for that to arrive.
	if _is_moving and _posture != _POSTURE_NONE \
			and (_posture == _POSTURE_PICK_UP or EmoteDB.get_instance().get_emote(_posture) != null):
		_posture = _POSTURE_NONE

	# Likewise an asserted posture (asleep, say). Movement still runs, so it slides rather than sits.
	var pose_is_ours := _posture == _POSTURE_NONE

	if not _predicted_path.is_empty() and Time.get_ticks_msec() > _prediction_deadline_msec:
		_abandon_prediction()

	if not _is_moving or _nodes.size() < 2 or _speed <= 0.0:
		if pose_is_ours:
			_drive_pose("IDLE")
		return

	if _is_walk_due():
		_awaiting_start = false
	if pose_is_ours:
		_drive_pose("IDLE" if _awaiting_start else "WALK")
	if _awaiting_start:
		return

	var total := _arc[_arc.size() - 1]

	if not _is_predicted_walk and _known_at > 0.0:
		_error = _playback_arc() - (_travelled + _speed * delta)

	var step := _speed * delta
	var snapping := false
	if absf(_error) > _SNAP_METRES:
		# Way out of sync (teleport, long stall, dropped packets): jump - backwards too, if that is where
		# the server is. The floor below used to apply here as well, which silently threw away every
		# correction that pointed behind us and left an over-run uncorrected for good.
		_warn_correction("snap along path", absf(_error), "error beyond %.1f m" % _SNAP_METRES)
		_note_cause("snap along path")
		step += _error
		_error = 0.0
		snapping = true
	elif absf(_error) > 0.0001:
		# Fold part of the error into this advance, clamped so we never travel backwards.
		var corr := _error * minf(1.0, delta / _CORRECTION_TIME)
		corr = clampf(corr, -_speed * _CORRECTION_SLOWDOWN * delta, _CORRECTION_MAX_BOOST * delta)
		step += corr
		_error -= corr

	# A correction may stall the walk but never reverse it, because a reversal reads as a stutter. A snap is
	# a different thing and is allowed to go wherever the server says.
	if not snapping:
		step = maxf(step, 0.0)
	_travelled = clampf(_travelled + step, 0.0, total)

	# Before the body's own point, which has to be the last one looked up: a new click joins the walk at _seg.
	var ahead := _point_at(minf(_travelled + _speed * _LOOK_AHEAD_SECONDS, total))
	_logical_position = _point_at(_travelled)
	_apply_position()

	_emit_footfalls(_nodes.size() - 1 if _travelled >= total else _segment_at(_travelled))

	_face_direction(ahead - _logical_position)

	# The leftover correction is deliberately dropped rather than waited for: it is under
	# _CORRECTION_IGNORE by now, there is no path left to bleed it along, and holding _is_moving true kept
	# the walk animation running with nothing moving for up to _error/_CORRECTION_MAX_BOOST seconds.
	if _travelled >= total:
		_is_moving = false
		_error = 0.0


## Where along [member _nodes] the server was at the moment drawn now. May lie before the walk or past its end.
func _playback_arc() -> float:
	return _known_arc + _speed * (_playback_time - _known_at) / 1000.0


## Where along [member _nodes] the server should be in the batch being handled.
func _server_arc() -> float:
	# Annotated: the analyser cannot infer through an autoload member, see _prediction_grace_msec.
	var now: float = ConnectionManager.server_time()
	return _known_arc + _speed * (now - _known_at) / 1000.0


## False for a walk of the server's whose first moment still lies ahead of the one drawn now.
func _is_walk_due() -> bool:
	return not _awaiting_start or _is_predicted_walk or _known_at <= 0.0 or _playback_arc() >= _travelled


## Notes that the server is [param arc] metres along the walk in the batch being handled.
func _know_arc(arc: float) -> void:
	_known_arc = arc
	_known_at = ConnectionManager.server_time()


## Puts the entity on [param logical] while its body closes the gap over the next moments; one too far for that
## jumps.
func _place_at(logical: Vector3) -> void:
	var gap := _logical_position + _smoothing - logical
	_smoothing = gap if _has_position and gap.length() <= _SNAP_METRES else Vector3.ZERO
	_logical_position = logical
	_snap_ground_offset()


## Which segment of [member _nodes] a distance along the chain falls in.
##
## Walks a cursor rather than scanning from zero: this runs once per entity per frame and a path can be
## hundreds of nodes long. The second loop covers the only way [member _travelled] moves backwards, which is
## a negative snap.
func _segment_at(distance: float) -> int:
	var last := _nodes.size() - 2

	while _seg < last and _arc[_seg + 1] <= distance:
		_seg += 1
	while _seg > 0 and _arc[_seg] > distance:
		_seg -= 1

	return _seg


func _point_at(distance: float) -> Vector3:
	var seg := _segment_at(distance)
	var seg_length := _arc[seg + 1] - _arc[seg]
	# A zero-length segment is a duplicate waypoint, which the server tolerates too - draw its start.
	var frac := 0.0 if seg_length <= 0.0 else (distance - _arc[seg]) / seg_length
	return _nodes[seg].lerp(_nodes[seg + 1], frac)


## Tells the ground about every tile node the walk has reached since the last call, one footfall each, so it can
## wear and take a print. Reads the walk and never changes it.
##
## Every node crossed in a frame counts, a forward snap included, because the server stepped on each of them. A
## backward snap reports nothing and leaves the cursor where it was, so no tile is reported twice.
func _emit_footfalls(reached: int) -> void:
	# Our own click is a guess until the server answers: path_calculator.gd ignores terrain, so a print could land
	# in a column the server never touches and nothing would correct it. Confirmation releases them all at once.
	if reached <= _footfall_node or not _predicted_path.is_empty():
		return

	for node in range(_footfall_node + 1, reached + 1):
		_report_footfall(node)

	_footfall_node = reached


## One footfall onto [member _nodes] [param node], from the node before it.
func _report_footfall(node: int) -> void:
	if ConnectionManager.chunk_stream == null:
		return

	# The anchor is wherever the walk was joined, which is between tiles when that was mid-step.
	var stepped_from: Vector3 = _nodes[node - 1].round() if node == 1 else _nodes[node - 1]
	var stepped_to: Vector3 = _nodes[node]

	ConnectionManager.chunk_stream.RecordFootfall(
		entity_id, stepped_from.x, stepped_from.z, stepped_to.x, stepped_to.z, stepped_to.y)


## Lets the grass give way to the body, walking or standing.
func _brush_grass(drawn_before: Vector3) -> void:
	var visual := get_visual()
	if not _is_creature or not visible or visual == null or ConnectionManager.chunk_stream == null:
		return

	ConnectionManager.chunk_stream.BrushGrass(drawn_before, position, visual.ground_radius() + _GRASS_MARGIN_METRES)


## Ground distance between two logical positions, ignoring height - the same measure MoveSystem charges a
## step, so that a metre here is a metre there.
func _ground_distance(from: Vector3, to: Vector3) -> float:
	return Vector2(to.x - from.x, to.z - from.z).length()


## Logs a movement correction big enough to be seen as a snap or a lurch, with the state that explains it.
##
## [param kind] names the code path that corrected, [param metres] is how far it moved or will move the entity.
## Everything else is the walk state at that moment, so a log line alone says whether it was a prediction
## that lost to the server, a path that never joined, or a plain teleport.
func _warn_correction(kind: String, metres: float, detail: String = "") -> void:
	if metres < _WARN_CORRECTION_METRES:
		return

	var total := 0.0 if _arc.is_empty() else _arc[_arc.size() - 1]
	var worst_ms := _worst_frame * 1000.0 if Time.get_ticks_msec() - _worst_frame_at_msec <= _HITCH_WINDOW_MSEC else 0.0
	push_warning(
		"[correction] %s entity %d %s: %.2f m (%s) | speed %.2f, moving %s, predicted walk %s, unanswered prediction %s, awaiting arrival %s, travelled %.2f/%.2f m over %d nodes, server %s, drawn %s | worst client frame %.0f ms in the last %d s" % [
			Time.get_time_string_from_system(), entity_id, kind, metres, detail, _speed, _is_moving, _is_predicted_walk,
			not _predicted_path.is_empty(), _awaiting_arrival, _travelled, total, _nodes.size(),
			_server_position, _logical_position, worst_ms, _HITCH_WINDOW_MSEC / 1000.0])


## Notes when a path message was handled, for [method _path_timing].
func _note_path_arrival() -> void:
	_path_at_tick = ConnectionManager.server_tick()
	_path_at_msec = Time.get_ticks_msec()
	_frame_time_since_path = 0.0


## The time since the last path message by three clocks: the server's ticks between it and the batch being handled
## now, the client's wall clock between handling the two, and the frame deltas the walk was given in between.
##
## Server longer than wall: the path reached us late, or this message early - delivery. Wall and server agree but
## the frames add up to less: the walk was not given the time.
func _path_timing() -> String:
	if _path_at_tick < 0:
		return "no path message seen"

	# Annotated: the analyser cannot infer through an autoload member, see _prediction_grace_msec.
	var ticks: int = ConnectionManager.server_tick() - _path_at_tick
	return "since the path message: server %d ticks (%d ms), client wall %d ms, frames %.0f ms" % [
		ticks, ticks * _SERVER_TICK_MSEC, Time.get_ticks_msec() - _path_at_msec, _frame_time_since_path * 1000.0]


## Logs a frame in which the player's own body moved in a way a steady walk does not: faster than its pace
## plus the catch-up boost, backwards along its path, or up or down by more than the ground offset may ease.
##
## Corrections under [constant _WARN_CORRECTION_METRES] are never logged by [method _warn_correction], and a
## jolt that is not a correction at all - the ground offset, a path rebuilt under the feet - never is either. This
## measures the body as drawn instead, so whatever the eye sees as a snap has a line here with its cause.
const _JERK_HORIZONTAL_SLACK_METRES: float = 0.15
const _JERK_VERTICAL_METRES: float = 0.25
const _WALK_BACK_METRES: float = 6.0   # farther than an unanswered click can have walked; past it, snap
const _ONE_STEP_METRES: float = 1.5   # a diagonal step, sqrt(2), and some slack
var _last_drawn: Vector3 = Vector3.ZERO
# What last rebuilt or moved the walk outside the frame's own advance, for the [jerk] line. Cleared each frame.
var _jerk_cause: String = ""

func _note_cause(cause: String) -> void:
	_jerk_cause = cause if _jerk_cause.is_empty() else _jerk_cause + ", " + cause

func _log_jerk(delta: float, drawn_before: Vector3, error_before: float, ground_before: float) -> void:
	# Zero is the first frame with a position, whose jump in from the origin says nothing.
	if _camera == null or not _has_position or delta <= 0.0 or drawn_before == Vector3.ZERO:
		return

	var moved := position - drawn_before
	var flat := Vector2(moved.x, moved.z).length()
	var allowed := (_speed + _CORRECTION_MAX_BOOST) * delta + _JERK_HORIZONTAL_SLACK_METRES
	var heading := Vector2.ZERO
	if _is_moving and _seg + 1 < _nodes.size():
		var along := _nodes[_seg + 1] - _nodes[_seg]
		heading = Vector2(along.x, along.z).normalized()
	var backwards := heading != Vector2.ZERO and Vector2(moved.x, moved.z).dot(heading) < -_JERK_HORIZONTAL_SLACK_METRES

	if flat <= allowed and absf(moved.y) <= _JERK_VERTICAL_METRES and not backwards:
		return

	print("[jerk] %s entity %d frame %.0f ms: moved %.2f m flat (allowed %.2f), %.2f m up%s | cause: %s | moving %s, predicted %s, error %.2f -> %.2f, ground offset %.2f -> %.2f, travelled %.2f/%.2f m, seg %d/%d, logical %s" % [
		Time.get_time_string_from_system(), entity_id, delta * 1000.0, flat, allowed, moved.y,
		", BACKWARDS" if backwards else "", "walk advance" if _jerk_cause.is_empty() else _jerk_cause, _is_moving, _is_predicted_walk, error_before, _error,
		ground_before, _ground_offset, _travelled, 0.0 if _arc.is_empty() else _arc[_arc.size() - 1],
		_seg, maxi(_nodes.size() - 1, 0), _logical_position])


## Asks the visual for a pose, but only when it is not the one already asked for.
func _drive_pose(pose: String) -> void:
	if _driven_pose == pose:
		return

	# An entity can idle or walk a frame before its visual arrives. Latching the pose now would leave the
	# visual never hearing it, so wait for the visual instead of reporting it missing.
	if get_node_or_null(_VISUAL_NODE_NAME) == null:
		return

	_driven_pose = pose
	if pose == "WALK":
		_put_visual_on(null)
	_update_animation_from_client(pose)


## Where the server thinks this entity is, without the ground correction `position` carries.
func get_logical_position() -> Vector3:
	return _logical_position


## Draws the entity in the middle of its tile, lifted onto the terrain.
func _apply_position() -> void:
	position = _logical_position + _smoothing + TileSpace.CENTRE_OFFSET + Vector3(0.0, _ground_offset, 0.0)


## Sub-voxel height correction, applied to this node so the camera on its spring arm follows too.
## Server heights are whole voxels while the terrain is drawn sub-voxel, so a walk would otherwise
## ramp between whole numbers over curved ground and read as stepping.
func _update_ground_offset(delta: float) -> void:
	_ground_recheck_in -= delta
	if _logical_position != _probed_position or _ground_recheck_in <= 0.0:
		_probe_ground_offset()
	if is_nan(_probed_offset):
		# Terrain not streamed yet, or swimming/falling: hold the last offset rather than dropping.
		return

	# Rate limited rather than smoothed: a filter's lag would put back the soft corner at every
	# waypoint this exists to remove. The limit only bites on a carve underfoot or a chunk arriving.
	var moved := move_toward(_ground_offset, _probed_offset, _GROUND_MAX_RATE * delta)

	# move_toward lands exactly on the target, so equality is safe and a settled entity skips the write.
	if moved == _ground_offset:
		return

	_ground_offset = moved
	_apply_position()


## Reads the correction the terrain wants right now into [member _probed_offset]. Clamped, because an
## honest answer is never much more than half a voxel.
func _probe_ground_offset() -> void:
	_probed_position = _logical_position
	_probed_offset = NAN
	_ground_recheck_in = randf_range(_GROUND_RECHECK_SECONDS_MIN, _GROUND_RECHECK_SECONDS_MAX)
	if ConnectionManager.chunk_stream == null:
		return

	# Probed under the model, where the feet are, and off the logical height - feeding the corrected
	# one back would make the offset measure itself.
	var ground: float = ConnectionManager.chunk_stream.GroundYAt(
		_logical_position.x + TileSpace.CENTRE_OFFSET.x,
		_logical_position.z + TileSpace.CENTRE_OFFSET.z,
		_logical_position.y)
	if not is_nan(ground):
		_probed_offset = clampf(ground - _logical_position.y, -_GROUND_MAX_OFFSET, _GROUND_MAX_OFFSET)


## The player's own entities are still sent beyond the streamed terrain, so the map can show them. There the body
## would float over empty ground, and its billboards would draw through nearer hills. A body upstairs would float as
## well while the player stands below: that storey is not drawn.
func _update_visible_on_drawn_ground(delta: float) -> void:
	_since_held_ground_check += delta
	if _since_held_ground_check < _HELD_GROUND_CHECK_SECONDS:
		return
	_since_held_ground_check = 0.0

	var stream = ConnectionManager.chunk_stream
	if stream == null or _camera != null:
		visible = true
		return

	var feet: Vector3 = _logical_position + TileSpace.CENTRE_OFFSET
	visible = stream.HoldsGroundAt(feet.x, feet.z) and not stream.IsOnCutAwayFloor(feet)


## Puts the entity on the ground this frame instead of easing onto it - for teleports.
func _snap_ground_offset() -> void:
	_probe_ground_offset()
	if not is_nan(_probed_offset):
		_ground_offset = _probed_offset

	_apply_position()


## Which way the model faces, flat and unit length, or [constant Vector3.ZERO] when there is no
## visual - read off the Visual, since this node never turns and the model's front is +Z.
func facing() -> Vector3:
	var visual := get_node_or_null(_VISUAL_NODE_NAME) as Node3D
	if visual == null:
		return Vector3.ZERO

	var forward := visual.global_transform.basis.z

	# normalized() of a zero vector is zero in Godot 4, so a degenerate basis also reads as nowhere.
	return Vector3(forward.x, 0.0, forward.z).normalized()


## Turns the model towards [param direction], as a walk does; a body lying dead turns with it.
func turn_towards(direction: Vector3) -> void:
	_face_direction(direction)


## Yaw only, so the model does not pitch on sloped segments.
func _face_direction(direction: Vector3) -> void:
	if Vector2(direction.x, direction.z).length_squared() < 0.0001:
		return
	# The model's front is +Z.
	_yaw_target = atan2(direction.x, direction.z)
	_is_turning = true


## A critically damped spring, solved exactly so that a long frame cannot make it overshoot.
func _update_turn(delta: float) -> void:
	if not _is_turning:
		return
	var visual := get_node_or_null(_VISUAL_NODE_NAME) as Node3D
	if visual == null:
		return

	var offset := angle_difference(_yaw_target, visual.rotation.y)
	if absf(offset) < 0.001 and absf(_yaw_speed) < 0.01:
		visual.rotation.y = _yaw_target
		_yaw_speed = 0.0
		_is_turning = false
		return

	var decay := exp(-_TURN_RATE * delta)
	var push := (_yaw_speed + _TURN_RATE * offset) * delta
	_yaw_speed = (_yaw_speed - _TURN_RATE * push) * decay
	visual.rotation.y = _yaw_target + (offset + push) * decay


func show_chat(msg: ChatSMSG) -> void:
	var visual = _get_visual_for_method("show_chat")
	if visual != null:
		visual.show_chat(msg)
	else:
		printerr("Entity %s has no show_chat visual", [entity_id])


## Builds the visual from a kind plus a catalogue id. Masters go through update_master_visual.
func update_visual(msg: VisualComponentSMSG) -> void:
	_bestia_id = msg.VisualId if msg.Kind == VisualKind.BESTIA else 0
	_is_creature = msg.Kind == VisualKind.BESTIA

	# An owned entity coming back into view is snapshotted again; rebuilding would replay its fade-in.
	var key := "%s:%s" % [msg.Kind, msg.VisualId]
	if key == _visual_key and has_node(_VISUAL_NODE_NAME):
		return

	var scene: PackedScene = _visual_scene_for(msg)
	if scene == null:
		return

	_release_visual()
	_visual_key = key

	# Untyped on purpose: each kind's visual declares its own setup_visual, taking its own message.
	var visual = scene.instantiate()
	visual.setup_visual(msg)
	visual.name = _VISUAL_NODE_NAME
	add_child(visual)
	_seed_visual(visual)


## True when a click on this entity means talking rather than fighting - a townsperson, or a species the
## server makes unhittable. Anything that is not a bestia answers false: a master is not a non-combatant,
## it is simply not one of these.
##
## Townsfolk are answered from the flag rather than the bestia DB because they send no species id at
## all. A townsperson can be killed, but a click means talking to them: attacking one is a deliberate
## choice in the right-click menu, because it costs honor.
func is_non_combatant() -> bool:
	if _is_townsfolk:
		return true

	var bestia := BestiaDB.get_instance().get_bestia(_bestia_id)
	return bestia != null and bestia.non_combatant


func is_creature() -> bool:
	return _is_creature


func is_townsfolk() -> bool:
	return _is_townsfolk


## Whether a ward stone keeps other players from harming this entity right now.
func is_warded() -> bool:
	return _effects.any(func(effect): return effect.EffectId == _WARDED_EFFECT_ID)


func _visual_scene_for(msg: VisualComponentSMSG) -> PackedScene:
	match msg.Kind:
		VisualKind.BESTIA:
			var bestia_resource = BestiaDB.get_instance().get_bestia(msg.VisualId)
			# An unknown id is a real desync; a known species without a body gets the placeholder instead.
			if bestia_resource == null:
				printerr("Entity %s: no bestia %s in the BestiaDB" % [entity_id, msg.VisualId])
				return null
			return bestia_resource.get_bestia_visual()
		VisualKind.ITEM:
			var item_resource = ItemDB.get_instance().get_item(msg.VisualId)
			# An unknown id is a real desync; a known item without a mesh gets a placeholder instead.
			if item_resource == null:
				printerr("Entity %s: no item %s in the ItemDB" % [entity_id, msg.VisualId])
				return null
			return item_resource.get_item_visual()
		VisualKind.STRUCTURE:
			# Mostly one scene for every structure, unlike the two above: the kind picks a mesh inside it, because
			# the art comes from PropAppearance. A kind a designer dressed brings a scene inherited from it.
			var own_scene: String = PropVisualBuilderScript.new().VisualScenePath(msg.VisualId)
			return StructureVisualScn if own_scene.is_empty() else load(own_scene)
		VisualKind.EFFECT:
			var effect_resource = EffectDB.get_instance().get_effect(msg.VisualId)
			if effect_resource == null or effect_resource.effect_visual == null:
				printerr("Entity %s: no effect_visual PackedScene for effect %s" % [entity_id, msg.VisualId])
				return null
			return effect_resource.effect_visual
		_:
			printerr("Entity %s: unknown visual kind %s" % [entity_id, msg.Kind])
			return null


func update_master_visual(msg: MasterVisualComponentSMSG) -> void:
	_display_name = msg.Name
	_is_creature = true

	_release_visual()
	var visual = MasterModelScn.instantiate() as MasterVisual
	visual.setup_visual(msg)
	visual.name = _VISUAL_NODE_NAME
	add_child(visual)
	_seed_visual(visual)


## Townsfolk arrive here instead of through update_visual: one commoner archetype stands in for a whole
## town, so a species id could only say "a townsperson" - which is what they all used to be labelled.
func update_townsfolk_visual(msg: TownsfolkVisualComponentSMSG) -> void:
	_is_townsfolk = true
	_is_creature = true
	_display_name = msg.Name

	_release_visual()
	var visual = TownsfolkModelScn.instantiate() as TownsfolkVisual
	visual.setup_townsfolk(msg)
	visual.name = _VISUAL_NODE_NAME
	add_child(visual)
	_seed_visual(visual)


## Empty for anything the server has not named individually, which is every mob.
func get_display_name() -> String:
	return _display_name


## The species of a bestia, or null for anything else.
func get_bestia() -> BestiaResource:
	return BestiaDB.get_instance().get_bestia(_bestia_id) if _bestia_id != 0 else null


## How many times larger than a master an effect around this entity is drawn.
func effect_scale() -> float:
	var bestia := get_bestia()
	return fx.body_scale() * (bestia.fx_scale if bestia != null else 1.0)


## Frees the attached visual, giving up its name first.
##
## queue_free is deferred to the end of the frame, so a replacement added in the same frame would find the
## name still taken - Godot renames the newcomer, and _VISUAL_NODE_NAME then resolves to the node that is
## about to disappear, and to null after that.
func _release_visual() -> void:
	_visual_key = ""
	var existing = get_node_or_null(_VISUAL_NODE_NAME)
	if existing == null:
		return

	existing.name = "VisualOutgoing"
	existing.queue_free()


## Pushes state that arrived before this visual existed into it.
func _seed_visual(visual: Node) -> void:
	if _driven and visual is Visual:
		visual.set_pickable(false)
	# A body that comes into view sitting, or asleep, has to show it; the posture is not sent again.
	if _posture != _POSTURE_NONE and not _is_dead and _last_animation_msg != null and visual.has_method("update_animation"):
		_show_posture(visual)
	if ConnectionManager.weather != null:
		# Buildings keep a cap of snow; anything that moves only frosts over.
		ConnectionManager.weather.ExposeToWeather(visual, not visual is StructureVisual)
	if _last_health_msg != null and visual.has_method("update_health"):
		visual.update_health(_last_health_msg)
	if _last_mana_msg != null and _is_owned() and visual.has_method("update_mana"):
		visual.update_mana(_last_mana_msg)
	if _last_worn_gear_msg != null and visual.has_method("update_worn_gear"):
		visual.update_worn_gear(_last_worn_gear_msg)
	if _guild_tag != null and visual.has_method("set_guild_tag"):
		visual.set_guild_tag(_guild_tag)
	if _faction != OrderBadgeLine.NONE and visual.has_method("set_faction"):
		visual.set_faction(_faction)
	if _bestia_tag != null and visual.has_method("set_bestia_tag"):
		visual.set_bestia_tag(_bestia_tag)
	if _last_offer_msg != null and visual.has_method("set_offer"):
		visual.set_offer(_last_offer_msg.LevelsLow, _last_offer_msg.LevelsHigh)
	if _item_enchantments != null and visual.has_method("set_item_enchantments"):
		visual.set_item_enchantments(_item_enchantments)
	if _loot_claim != null and visual.has_method("set_loot_claim"):
		visual.set_loot_claim(_loot_claim)
	if _level > 0 and visual.has_method("set_level"):
		visual.set_level(_level)
	if visual is Visual:
		visual.set_walk_speed(_speed)
		fx.bind(visual)
		visual.meshes_changed.connect(fx.bind.bind(visual))


func set_selected(is_selected: bool) -> void:
	print("Entity: set_selected: %s" % [is_selected])


## Called by mouse_manager when this entity is clicked; may delegate to the visual.
func on_interact() -> void:
	print("Entity: on_interact")


func update_position(msg: PositionComponent) -> void:
	var new_position: Vector3 = msg.Position
	var had_position := _has_position
	_server_position = new_position

	# A walk set off on from standing is refused by this push: a standing entity sends no other. The server's own way
	# to the click may be in the same batch or the next, so it is given that long before the body turns back.
	if _predicted_from_standing and not _predicted_path.is_empty():
		_prediction_deadline_msec = mini(_prediction_deadline_msec, Time.get_ticks_msec() + _REFUSAL_GRACE_MSEC)
		return

	# While a click is unanswered this is a report from the walk before it.
	if not _predicted_path.is_empty():
		return

	if not _is_moving:
		# Mid-way reports of a walk we predicted and have already finished. They are a trip old, so they
		# describe tiles this entity has left; snapping to one walks it backwards and then forwards again.
		# Only the destination is worth hearing, and the path's removal ends the wait either way.
		if _awaiting_arrival:
			if _ground_distance(new_position, _predicted_destination) <= 0.001:
				_awaiting_arrival = false
			return

		# Nothing to reconcile against. The first position is not a correction: measured from the origin
		# it read as a snap of tens of kilometres for every entity coming into view.
		if had_position:
			_warn_correction("snap while standing", _ground_distance(_logical_position, new_position),
				"position push with no walk to reconcile against")
		_note_cause("snap while standing")
		_place_at(new_position)
		_has_position = true
		_error = 0.0
		return

	# The path came first: now the tile it sets off from is known too.
	if not had_position:
		_has_position = true
		_logical_position = new_position
		_follow_path(_nodes.slice(1))
		_apply_position()
		return

	var idx := _index_of_node(new_position)
	if idx < 0:
		# Server is off our predicted path (new route/teleport): go there and stop. Whatever we were predicting
		# is settled by this - the server has stated a position that is not on the path at all.
		_warn_correction("snap off path", _ground_distance(_logical_position, new_position),
			"server position not on the walk we are following")
		_note_cause("snap off path")
		_place_at(new_position)
		_stand()
		return

	if not _is_predicted_walk and _known_at > 0.0:
		# The report names the last tile reached, and the server may be most of a tick past it.
		var expected := _server_arc()
		if absf(_arc[idx] - expected) > _CORRECTION_IGNORE:
			_know_arc(_arc[idx])
		return

	# Reconcile in metres: the server has just reached node idx, which is _arc[idx] along the chain, so the
	# gap to how far we believe we have come is an error we bleed into the movement rate.
	var e := _arc[idx] - _travelled

	# We walk our own click a trip ahead of the server, so its reports always read as behind us; correcting for
	# that would put the latency back. Only a shortfall is made up for, or a gap no latency explains.
	if e <= _CORRECTION_IGNORE and absf(e) <= _SNAP_METRES:
		return

	# e is where the server is minus where we are, so a negative one has us past it.
	_warn_correction("catch-up", absf(e), "server node %d, we are %s it; %s" % [
		idx, "ahead of" if e < 0.0 else "behind", _path_timing()])
	_note_cause("catch-up")
	_error = e


## A walk, or - with an empty path - the end of one. Sent when a walk starts and whenever the server changes it
## (a leg appended, a route picked mid-walk), not per tile step.
func update_path(msg: PathComponentSMSG) -> void:
	# Sent before the server had heard our newest click: it is about the walk that click has already replaced.
	if not _predicted_path.is_empty() and msg.Click < _predicted_click:
		_server_walking = not msg.Path.is_empty()
		if msg.HasStopPosition:
			_server_position = msg.StopPosition
		return

	if msg.Path.is_empty():
		_stop_at(msg)
		return

	_server_walking = true
	_note_path_arrival()

	# A path can come in before the first position does - an entity introduced mid-walk. Anchored where it has no
	# position yet, at the origin, its first segment was 47 km long and the next report snapped it across all of
	# them. The path's own first tile is next to where the entity stands, which is all the anchor needs to be.
	if not _has_position:
		_note_cause("path before any position")
		_logical_position = msg.Path[0]
		_server_position = msg.Path[0]

	var answers_click := not _predicted_path.is_empty()
	_predicted_path.clear()

	if _is_predicted_walk:
		_adopt_answer(msg, answers_click)
	else:
		_play_back(msg)


## Takes on the server's account of a walk we are ahead on: our click confirmed, a leg appended, a way round
## something we did not know of.
##
## Deliberately not conditional on still being under way: a short click on a slow connection finishes before its own
## echo arrives, and re-anchoring then would walk the path a second time from the far end of it.
func _adopt_answer(msg: PathComponentSMSG, answers_click: bool) -> void:
	var at := _join_index(msg.Path)
	if at >= 0:
		_note_cause("server path joined")
		_continue_from(_joining_node(), msg.Path, at)
		if _awaiting_arrival:
			_predicted_destination = _nodes[_nodes.size() - 1]

		# A walk that finished while it waited has no frames left to report its footfalls in.
		if not _is_moving:
			_emit_footfalls(_nodes.size() - 1)
		return

	# Another way than the one we took. It is joined where it passes us rather than at its start, which lies behind.
	var nearest := _nearest_waypoint(msg.Path)
	if _ground_distance(_logical_position, msg.Path[nearest]) > _SNAP_METRES:
		_note_cause("server path re-anchored")
		_follow_path(msg.Path, msg.StartOffset)
		return

	_note_cause("server path met")
	_follow_path(msg.Path.slice(nearest))
	_is_predicted_walk = true
	_awaiting_arrival = answers_click or _awaiting_arrival
	_predicted_destination = msg.Path[msg.Path.size() - 1]


## The waypoint nearest to where we stand; of several about as near, the one furthest along. None on another storey: a way
## up the stairs may end right over where it begins.
func _nearest_waypoint(waypoints: Array[Vector3]) -> int:
	var best := 0
	var best_distance := INF
	for i in waypoints.size():
		if TileSpace.is_storey_apart(_logical_position.y, waypoints[i].y):
			continue
		var distance := _ground_distance(_logical_position, waypoints[i])
		if distance <= best_distance + (0.5 if i == best + 1 else 0.0):
			best = i
			best_distance = minf(distance, best_distance)

	return best


## Takes on a walk drawn by the server's clock. What we have not drawn yet of the walk before it comes first: the
## server turned where it was, which is ahead of where the body is.
func _play_back(msg: PathComponentSMSG) -> void:
	var node := _node_before(msg.Path[0]) if _is_moving else -1
	if node < 0:
		_note_cause("walk")
		_follow_path(msg.Path, msg.StartOffset)
		return

	_note_cause("walk continued")
	_nodes.resize(node + 1)
	_arc.resize(node + 1)
	for waypoint in msg.Path:
		_arc.append(_arc[-1] + _ground_distance(_nodes[-1], waypoint))
		_nodes.append(waypoint)
	_know_arc(lerpf(_arc[node], _arc[node + 1], clampf(msg.StartOffset, 0.0, 1.0)))


## The node of the walk the server stepped from towards [param next], judged by where it should be by now, or -1 when
## the walk does not lead there. None before the segment being drawn: that one is walked to its end.
func _node_before(next: Vector3) -> int:
	var expected := _server_arc()
	var best := -1
	var best_gap := INF
	for i in range(_seg, _nodes.size()):
		# The body has left node _seg already unless it stands right on it.
		if i == _seg and _travelled > _arc[_seg] + 0.001 and not _same_column(_nodes[_seg + 1], next):
			continue
		var distance := _ground_distance(_nodes[i], next)
		if distance <= 0.001 or distance > _ONE_STEP_METRES:
			continue
		var gap := absf(_arc[i] - expected)
		if gap < best_gap:
			best_gap = gap
			best = i

	return best


## Walks a path this client asked for, before the server has confirmed it.
##
## The server stays the authority and will answer: with the same path if it accepted it, with a shorter one
## if it cut the walk at something `path_calculator.gd` walked into - that file ignores terrain, so clicking
## past a rock is routine rather than hostile - and with nothing at all if it refused the first step
## outright. [method update_path] knows the answer by [param click] and takes on whatever way it goes; an answer that
## never comes expires, see [method _prediction_grace_msec].
##
## A path that starts on [method joining_tile] continues the walk under way from there, as the server does.
func predict_path(waypoints: Array[Vector3], click: int) -> void:
	var previous_answered := _predicted_path.is_empty()
	_predicted_path = waypoints.duplicate()
	_predicted_click = click
	_prediction_deadline_msec = Time.get_ticks_msec() + _prediction_grace_msec()

	var node := _joining_node()
	_predicted_from_standing = node < 0 or not _same_column(_nodes[node], waypoints[0])
	if _predicted_from_standing:
		_unpredicted_nodes.clear()
		_unpredicted_arc.clear()
		_note_cause("click from standing")
		_follow_path(waypoints)
	else:
		# A click on top of a click still unanswered keeps whatever the first of them kept: the walk from before
		# both, which is the last one the server is known to be on, or nothing if that one set off from standing.
		if previous_answered:
			_unpredicted_nodes = _nodes.duplicate()
			_unpredicted_arc = _arc.duplicate()
			_unpredicted_was_predicted = _is_predicted_walk
			_unpredicted_awaiting_arrival = _awaiting_arrival
			_unpredicted_destination = _predicted_destination
			_unpredicted_join = node
		_note_cause("click continues walk")
		_continue_from(node, waypoints, 0)

	_is_predicted_walk = true
	_awaiting_arrival = true
	_predicted_destination = waypoints[waypoints.size() - 1]


## Where a route picked now has to start for the server to join it onto the walk under way - the tile this entity
## is stepping onto - or [constant Vector3.INF] when there is no walk, and a route starts where it stands.
##
## A route drawn from the nearest tile instead got clicks refused mid-walk: by the middle of every step that tile
## is two from the last one the server reached, which is all it measures from. See ClientLeg on the server.
func joining_tile() -> Vector3:
	var node := _joining_node()
	return Vector3.INF if node < 0 else _nodes[node]


## The node of [member _nodes] a route continues from: the one being walked towards, or the last of a walk that
## finished here while the server, a trip behind, may still be on it. -1 when there is no walk to continue.
##
## Measured on [member _travelled] rather than [member _is_moving], which a speed of zero also clears mid-step.
func _joining_node() -> int:
	if _nodes.size() < 2:
		return -1
	if _travelled < _arc[_arc.size() - 1]:
		return _seg + 1
	return _nodes.size() - 1


## Where [param waypoints], the server's account of a walk, reaches the node we continue from (see
## [method _joining_node]), or -1 when it is not the walk under way.
##
## It is when it runs through that tile and, up to there, retraces the tiles we walked to get there: the server
## is behind us on the same walk, and everything after that tile is what it has decided since.
func _join_index(waypoints: Array[Vector3]) -> int:
	var node := _joining_node()
	if node < 0:
		return -1

	for at in waypoints.size():
		var is_there := _same_column(waypoints[at], _nodes[node]) \
				and not TileSpace.is_storey_apart(waypoints[at].y, _nodes[node].y)
		if is_there and _retraces(waypoints, at, node):
			return at

	return -1


## Whether [param waypoints] up to [param at] are the walk's own tiles up to [param node], read backwards. Node 0
## is not one of them - it is wherever the walk was joined - so a path that began before it matches as far as the
## walk goes back.
func _retraces(waypoints: Array[Vector3], at: int, node: int) -> bool:
	for back in range(1, at + 1):
		if node - back < 1:
			return true
		if not _same_column(waypoints[at - back], _nodes[node - back]):
			return false

	return true


## Keeps the walk up to [param node] and goes on along [param waypoints] after [param at], the waypoint on the same
## tile. What has been walked stays walked: [member _travelled] and the cursor are left alone.
func _continue_from(node: int, waypoints: Array[Vector3], at: int) -> void:
	# The server's heights for the tiles both have, which footfalls are reported on rather than the ones
	# path_calculator.gd interpolated. The columns already agree, so no distance along the chain changes.
	for back in range(0, at + 1):
		if node - back < 1:
			break
		_nodes[node - back] = waypoints[at - back]

	_nodes.resize(node + 1)
	_arc.resize(node + 1)
	for i in range(at + 1, waypoints.size()):
		var from: Vector3 = _nodes[_nodes.size() - 1]
		_nodes.append(waypoints[i])
		_arc.append(_arc[_arc.size() - 1] + _ground_distance(from, waypoints[i]))

	# A walk that had finished resumes, one that is cut short at the tile ahead still reaches it.
	_is_moving = _travelled < _arc[_arc.size() - 1]


## Whether two logical positions are on the same tile. Horizontal, because the height is the one thing the server
## changes - it replaces every waypoint's with the ground's, see Path.resolveGround.
func _same_column(a: Vector3, b: Vector3) -> bool:
	return _ground_distance(a, b) <= 0.001


## How long to keep walking a path the server has not answered for.
##
## Long enough that a server which was going to answer has answered, and no longer: past that the walk is
## running on nothing. Two round trips plus a tick's worth of slack, off the measured latency rather than a
## guess - which is what measuring it is for.
func _prediction_grace_msec() -> int:
	if ConnectionManager.latency_msec < 0.0:
		return _PREDICTION_GRACE_FLOOR_MSEC

	# Annotated rather than inferred: connection_manager.gd has no class_name, so the analyser sees an
	# autoload member as Variant and cannot infer a type through the arithmetic.
	var budget: float = 2.0 * (ConnectionManager.latency_msec + ConnectionManager.latency_jitter_msec) + 100.0

	return maxi(_PREDICTION_GRACE_FLOOR_MSEC, int(budget))


## Gives up on an unconfirmed prediction and returns to where the server last said we were.
##
## A prediction that continued a walk goes back to that walk instead. The server only reports a walking body
## every few steps, so the last position it stated is metres behind, and snapping there threw the body back
## along its own path and then let the next report pull it forward again. The server is still walking the walk
## it had, so that is the one to keep walking.
func _abandon_prediction() -> void:
	if not _unpredicted_nodes.is_empty() and _server_walking:
		_resume_unpredicted()
		return

	_predicted_path.clear()

	# Walked back rather than put back, when it is near: a click refused from standing has taken the body at most a
	# grace period's walk from where the server holds it, and a teleport of a couple of metres reads as a snap where
	# turning round does not. The server's own route, if it plans one, takes over from wherever this has got to.
	if _ground_distance(_logical_position, _server_position) <= _WALK_BACK_METRES:
		_note_cause("abandon click, walk back to server position")
		_follow_path([_server_position])
		_known_at = 0.0   # nothing the server walks
		return

	_note_cause("abandon click, back to server position")
	_place_at(_server_position)
	_stand()


## Goes back to the walk a continuing prediction replaced, from wherever the prediction has taken us.
##
## Not by putting the old chain back as it was: past the node the click joined at, the same distance along the old
## chain is somewhere else entirely, and the body jumped there. Instead the walk heads from here to the old walk's
## next tile and on along it, which turns rather than jumps; the server's next report bleeds in what is left.
func _resume_unpredicted() -> void:
	var rest: Array[Vector3] = []
	var from := mini(_unpredicted_join, _unpredicted_nodes.size() - 1)
	for i in range(from, _unpredicted_nodes.size()):
		# The join node itself only if we have not reached it yet; otherwise heading back to it is a reversal.
		if i == from and _travelled >= _arc[mini(_unpredicted_join, _arc.size() - 1)]:
			continue
		rest.append(_unpredicted_nodes[i])

	var was_predicted := _unpredicted_was_predicted
	var awaiting := _unpredicted_awaiting_arrival
	var destination := _unpredicted_destination
	_unpredicted_nodes = []
	_unpredicted_arc = []
	_predicted_path.clear()

	_note_cause("resume walk after unanswered click")
	if rest.is_empty():
		_is_moving = false
		_error = 0.0
	else:
		_follow_path(rest)
		_known_at = 0.0   # from wherever the click took us, which the server's clock says nothing about

	_is_predicted_walk = was_predicted
	_awaiting_arrival = awaiting
	_predicted_destination = destination


## Anchors a chain of waypoints where the entity currently is and starts walking it.
##
## [param start_offset] is the share of the first segment already covered, for a path the server is
## reporting mid-walk; our own click starts from where we stand and passes nothing.
func _follow_path(waypoints: Array[Vector3], start_offset: float = 0.0) -> void:
	# Anchored on the logical position rather than the rendered one: the waypoints behind it are the
	# server's whole voxels, and anchoring the chain on a height that has been nudged onto the terrain
	# would feed the correction into the path and then correct it a second time.
	_nodes.clear()
	_nodes.append(_logical_position)
	for vec3 in waypoints:
		_nodes.append(vec3)

	# Cumulative ground distance, which is what the walk is paced by. The first segment is usually a part
	# tile, because the anchor is wherever we had got to rather than a waypoint - measuring it means it costs
	# the time it deserves instead of a whole step's worth.
	_arc.clear()
	_arc.resize(_nodes.size())
	_arc[0] = 0.0
	for i in range(1, _nodes.size()):
		_arc[i] = _arc[i - 1] + _ground_distance(_nodes[i - 1], _nodes[i])

	_seg = 0
	_footfall_node = 0

	# The server may be telling us about a walk already under way: then it is that share of a step past the tile it
	# last reached. The body still sets off from where it stands, when the playback gets there.
	#
	# Anchored somewhere else - a path that did not join the walk we were drawing - the first segment runs from
	# wherever we are to the server's next tile, and the server is on the last step of it.
	var share := clampf(start_offset, 0.0, 1.0)
	var is_own_step := _arc[1] <= _ONE_STEP_METRES
	_know_arc(share * _arc[1] if is_own_step else _arc[1] - (1.0 - share))
	_travelled = _known_arc if is_own_step and _known_at <= 0.0 else 0.0
	_error = 0.0
	_is_moving = _nodes.size() >= 2
	_is_predicted_walk = false
	_awaiting_arrival = false
	_awaiting_start = true


## Ends the walk where the entity stands, without a word about where that is.
func _stand() -> void:
	_is_moving = false
	_is_predicted_walk = false
	_awaiting_arrival = false
	_awaiting_start = false
	_predicted_path.clear()
	_travelled = 0.0
	_error = 0.0
	_seg = 0
	_footfall_node = 0
	_nodes = [_logical_position]
	_arc.clear()
	_arc.append(0.0)


## The walk is over - finished, or cut short by combat, sleep, death, a stop or a teleport. Only the
## first leaves us where the server is, hence the stop position; snapped, since _error is dropped.
func _stop_at(msg: PathComponentSMSG) -> void:
	_server_walking = false

	# What the server last said, as much as a position push is. Left behind, an abandoned click afterwards went
	# back to where the entity had stood before this walk - metres from where it now is.
	if msg.HasStopPosition:
		_server_position = msg.StopPosition
		if _walk_out_to(msg.StopPosition):
			return

		# Before the state is cleared, which is the context the warning is for. A stop that is the first position
		# heard is not a correction, as in update_position.
		if _has_position:
			_warn_correction("snap to stop", _ground_distance(_logical_position, msg.StopPosition),
				"stop position differs from where we stand; %s" % _path_timing())
		_note_cause("stop")
		_place_at(msg.StopPosition)
		_has_position = true

	_stand()


## Lets a walk drawn by the server's clock run on to [param stop], which the body has not reached yet. False when it
## does not lie ahead.
func _walk_out_to(stop: Vector3) -> bool:
	if not _is_moving or _is_predicted_walk or _is_dead or _known_at <= 0.0:
		return false

	var node := _index_of_node(stop)
	if node < 1 or _arc[node] < _travelled:
		return false

	_nodes.resize(node + 1)
	_arc.resize(node + 1)
	return true


func update_speed(msg: SpeedComponentSMSG) -> void:
	if _is_moving and not _is_predicted_walk and _known_at > 0.0:
		_know_arc(_server_arc())
	_speed = msg.Speed
	if _speed <= 0.0:
		_is_moving = false
	var visual := get_visual()
	if visual != null:
		visual.set_walk_speed(_speed)


## Lying dead, or back on its feet. Also stops the local walk/idle heuristic in _update_movement.
func update_dead(msg: DeadComponentSMSG) -> void:
	_is_dead = not msg.Removed
	fx.hold_pulses(_is_dead)

	# Going down interrupts the walk: the body stays where it fell, so a leftover path would drag it.
	if _is_dead:
		# The server's walk ended ahead of the drawn one, and the body has to lie where it can be looted.
		if _is_moving and not _server_walking and _has_position:
			_place_at(_server_position)
		_is_moving = false
		_driven_pose = ""

		# Only a fall that was watched. A body that arrives dead is already part of its column's blood.
		if _seen_alive:
			_bleed()
	else:
		# Back on its feet, so the next death is a new one.
		_bled = false

	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null and visual.has_method("set_dead"):
		visual.set_dead(_is_dead)

	if _is_dead:
		_put_visual_on(null)
	# Back up, into whatever posture was asserted while it lay there.
	elif _posture != _POSTURE_NONE and _last_animation_msg != null and visual != null:
		_show_posture(visual)


## Whether this entity is a body waiting to respawn.
func is_dead() -> bool:
	return _is_dead


## The body drawn for this entity, or null before its visual component has arrived.
func get_visual() -> Visual:
	return get_node_or_null(_VISUAL_NODE_NAME) as Visual


## Whether the server soaks the ground at this death too. It does not for a townsperson.
func _leaves_blood() -> bool:
	if _bestia_id == 0:
		return _is_creature and not _is_townsfolk
	var species := BestiaDB.get_instance().get_bestia(_bestia_id)
	return species != null and species.leaves_blood()


## Soaks the blood of this entity's death into the ground under it, once per death.
##
## Only a creature bleeds - props and structures also vanish on death - and only where it was really seen: an
## entity made for an id the server never announced sits at the origin.
func _bleed() -> void:
	if _bled or not _leaves_blood() or not _has_position or ConnectionManager.chunk_stream == null:
		return

	_bled = true

	var tile := _logical_position.round()
	ConnectionManager.chunk_stream.RecordDeath(tile.x, tile.z, tile.y)


## A posture from the server: a pose no observer could work out for itself - sleep, or an emote. Walk
## and idle are not among them. "IDLE" drops the claim and hands the pose back to the local heuristic.
func update_animation(msg: AnimationComponentSMSG) -> void:
	var previous := _posture
	_posture = msg.Kind.to_upper()
	_last_animation_msg = msg

	# The death pose outranks every posture, and one may still be in flight from the tick it died.
	if _is_dead:
		return

	# Nothing was asserted to end: the emote this closes was dropped on the first step of a walk already.
	if _posture == _POSTURE_NONE and previous == _POSTURE_NONE:
		return

	var visual = _get_visual_for_method("update_animation")
	if visual != null:
		_show_posture(visual)

	if _posture == _POSTURE_NONE:
		# The visual has just played its way back to idle - standing up, or letting a cheer finish - so the
		# heuristic takes over latched on IDLE rather than cutting that short. A walk still takes over at once,
		# being a different pose. With no visual yet there is nothing to cut short, and nothing to latch.
		_driven_pose = "IDLE" if visual != null else ""


## Shows the posture the server asserted last, on what it is struck on.
func _show_posture(visual: Visual) -> void:
	var bed := _bed_lain_in()
	_is_shown_in_bed = bed != null
	if bed != null and _posture == _POSTURE_SLEEP:
		_put_visual_on(bed.mattress)
	elif bed != null:
		_put_visual_on(bed.lie_spot)
		turn_towards(bed.lie_spot.global_basis.z)
	visual.update_animation(_last_animation_msg)


func _bed_lain_in() -> Bed:
	return Bed.under(self) if _posture == _POSTURE_SLEEP else Bed.find(_last_animation_msg.OnEntityId)


## Beds were drawn, which may be after the body that lies in one came into view.
func on_beds_drawn() -> void:
	var visual := get_visual()
	if visual == null or _is_dead or _is_shown_in_bed or _posture == _POSTURE_NONE:
		return
	if _bed_lain_in() != null:
		_show_posture(visual)


## Draws the body on [param spot] while the entity stays on its tile. Null brings it back.
func _put_visual_on(spot: Node3D) -> void:
	var visual := get_visual()
	var place := to_local(spot.global_position) if spot != null else Vector3.ZERO
	if visual == null or visual.position.is_equal_approx(place):
		return
	if _stepping_aside != null:
		_stepping_aside.kill()
	_stepping_aside = create_tween()
	_stepping_aside.tween_property(visual, "position", place, _STEP_ASIDE_SECONDS)


# Called from client code, not the server, when an action implies the animation (e.g. a new path).
func _update_animation_from_client(animation_name: String) -> void:
	var visual = _get_visual_for_method("update_animation_from_client")
	if visual != null:
		visual.update_animation_from_client(animation_name)


func _index_of_node(p: Vector3) -> int:
	# A walk extended by click after click doubles back over its own tiles, so one tile can be several nodes. The
	# first of them was taken before, and a report from the far end of a zig-zag then read as the server being
	# tens of metres behind us - which snapped the body back to where the walk had passed through a minute ago.
	# The node meant is the one nearest to how far we have come.
	var best := -1
	var best_gap := INF
	for i in _nodes.size():
		var d := Vector2(_nodes[i].x - p.x, _nodes[i].z - p.z).length()
		if d >= 0.5:   # must land within half a tile to count as "this node"
			continue
		var gap := absf(_arc[i] - _travelled)
		if gap < best_gap:
			best_gap = gap
			best = i
	return best


func show_damage(msg: DamageEntitySMSG) -> void:
	var visual = _get_visual_for_method("show_damage")
	if visual != null:
		visual.show_damage(msg)


func update_health(msg: HealthComponentSMSG) -> void:
	_health = ConditionPool.new(msg.Current, msg.Max)
	_last_health_msg = msg
	# Arriving before the visual exists is the normal race, not an error - _seed_visual replays it.
	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null and visual.has_method("update_health"):
		visual.update_health(msg)


## The player's own entities show their mana under them, beneath their health. Cached for the owner's HUD too.
func update_mana(msg: ManaComponentSMSG) -> void:
	_mana = ConditionPool.new(msg.Current, msg.Max)
	_last_mana_msg = msg
	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null and _is_owned() and visual.has_method("update_mana"):
		visual.update_mana(msg)


func update_level(msg: LevelComponentSMSG) -> void:
	# The first level after a spawn is not news, only a rise from a known one.
	if _level > 0 and msg.Level > _level:
		_play_level_up_fx()
		if _is_owned_master():
			_play_level_up_sound()
	_level = msg.Level
	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null and visual.has_method("set_level"):
		visual.set_level(_level)


## 0 until the server has sent it.
func get_level() -> int:
	return _level


func _is_owned_master() -> bool:
	var entities := EntityManager.get_instance()
	return entities != null and entities.get_owned_master_entity_id() == entity_id


## Everybody nearby sees it. Several levels in a row share one, or their light would add up.
func _play_level_up_fx() -> void:
	if is_instance_valid(_level_up_fx):
		return
	_level_up_fx = _LEVEL_UP_FX.instantiate()
	_level_up_fx.fit(effect_scale(), fx.body_height())
	add_child(_level_up_fx)
	fx.play(_level_up_fx.body_look)


## A one-shot on the Effects bus that frees itself, like the weather's thunder.
func _play_level_up_sound() -> void:
	var player := AudioStreamPlayer.new()
	player.bus = AudioManager.EFFECTS
	player.stream = _LEVEL_UP_SOUND
	player.finished.connect(player.queue_free)
	add_child(player)
	player.play()


## This entity, one of the player's own, struck or was struck at.
func enter_combat() -> void:
	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null and visual.has_method("enter_combat"):
		visual.enter_combat()


func _is_owned() -> bool:
	var entities := EntityManager.get_instance()
	return entities != null and entities.is_owned_entity_id(entity_id)


## Stamina has no visual of its own; cached only so the owner's HUD can seed itself.
func update_stamina(msg: StaminaComponentSMSG) -> void:
	_stamina = ConditionPool.new(msg.Current, msg.Max)


## Cached like mana: pushed on spawn and then only on a border crossing, so a late HUD needs it.
func update_place(msg: PlaceComponentSMSG) -> void:
	_place = msg


func get_place() -> PlaceComponentSMSG:
	return _place


func get_construction() -> ConstructionComponentSMSG:
	return _construction


## Null until the server has pushed this pool at least once - a missing pool is not 0/0.
func get_health() -> ConditionPool:
	return _health


func get_mana() -> ConditionPool:
	return _mana


func get_stamina() -> ConditionPool:
	return _stamina


func update_casting(msg: CastingComponentSMSG) -> void:
	_casting = true
	_is_cast_a_skill = msg.SkillId != 0
	_cast_deadline_msec = 0
	_cast_ends_msec = Time.get_ticks_msec() + int(msg.RemainingSeconds * 1000.0)
	if _driven:
		SkillCasts.answered(msg.SkillId, msg.TotalSeconds)
	_mark_cast_area(msg.Area, msg.TargetPosition)
	var visual = _get_visual_for_method("update_casting")
	if visual != null:
		visual.update_casting(msg)


## The Casting component was removed: the cast went off or was broken off. A bar that was no skill, like a craft's,
## just ends.
func end_casting(msg: CastingComponentSMSG) -> void:
	_casting = false
	_cast_deadline_msec = 0
	_drop_cast_marker()
	var visual := get_visual()
	if visual == null:
		return

	if msg.SkillId == 0:
		visual.clear_casting()
	elif msg.Completed:
		visual.finish_casting()
		visual.strike(Visual.Strike.SPELL)
	else:
		visual.interrupt_casting()


## Marks the ground [param area] covers, null for a cast that hits none. [param aimed_at] is a tile, unused for an area
## around the caster, which goes where the caster is pushed.
func _mark_cast_area(area: SkillArea, aimed_at: Vector3) -> void:
	if area == null:
		_drop_cast_marker()
		return

	if _cast_marker == null:
		_cast_marker = _AREA_MARKER_SCENE.instantiate()
		add_child(_cast_marker)
		# Our own takes over from the marker it was aimed with, on the same tiles.
		if not _driven:
			_cast_marker.appear()

	var palette := GamePalette.current()
	var entities := EntityManager.get_instance()
	var is_own := entities != null and entities.is_owned_entity_id(entity_id)
	_cast_marker.color = palette.harmful_cast if area.HarmsPlayers and not is_own else palette.harmless_cast
	_cast_marker.mark_area(area)
	_cast_marker.top_level = not area.AroundCaster
	if area.AroundCaster:
		_cast_marker.position = Vector3.ZERO
	else:
		_cast_marker.global_position = TileSpace.tile_centre(aimed_at)


func _drop_cast_marker() -> void:
	if _cast_marker != null:
		_cast_marker.fade_out()
		_cast_marker = null


## Shows a cast of our own at the key press. The server's word on it follows a round trip later; without one the bar
## comes down again, see [method _update_unanswered_cast].
func predict_cast(seconds: float, area: SkillArea = null, aimed_at: Vector3 = Vector3.ZERO) -> void:
	if _is_dead:
		return
	if seconds <= 0.0:
		strike(Visual.Strike.SPELL)
		return

	var due := seconds + maxf(ConnectionManager.latency_msec, 0.0) / 1000.0
	_casting = true
	_is_cast_a_skill = true
	_cast_ends_msec = Time.get_ticks_msec() + int(due * 1000.0)
	_cast_deadline_msec = Time.get_ticks_msec() + _prediction_grace_msec()
	_mark_cast_area(area, aimed_at)
	var visual := get_visual()
	if visual != null:
		visual.predict_cast(due)


## The server refused what we asked for: a cast shown ahead of its answer is none.
func refuse_predicted_cast() -> void:
	if _cast_deadline_msec > 0:
		clear_casting()


func _update_unanswered_cast() -> void:
	if _cast_deadline_msec > 0 and Time.get_ticks_msec() > _cast_deadline_msec:
		clear_casting()


## Seconds until the cast under way is due to end, 0 when there is none.
func remaining_cast_seconds() -> float:
	return maxf(_cast_ends_msec - Time.get_ticks_msec(), 0.0) / 1000.0 if _casting else 0.0


## Lets the body be seen to strike. Our own blows are shown at the order, so the first one the server reports for it
## is not shown again.
func strike(kind: Visual.Strike, is_ordered: bool = false) -> void:
	var now := Time.get_ticks_msec()
	if not is_ordered and now < _strike_shown_until_msec:
		_strike_shown_until_msec = 0
		return
	if is_ordered:
		# Clicking faster does not swing faster.
		if now < _strike_shown_until_msec:
			return
		_strike_shown_until_msec = now + _prediction_grace_msec()
	var visual := get_visual()
	if visual != null and not _is_dead:
		visual.strike(kind)


## Turns a standing body towards [param logical]; one on its way keeps facing where it walks, and a sleeper lies still.
func face_position(logical: Vector3) -> void:
	if not _is_moving and not _is_dead and _posture != _POSTURE_SLEEP:
		_face_direction(logical - _logical_position)


func clear_casting() -> void:
	_casting = false
	_cast_deadline_msec = 0
	_drop_cast_marker()
	var visual = _get_visual_for_method("clear_casting")
	if visual != null:
		visual.clear_casting()


## Progress on a construction site. Its removal - finished, or knocked down - arrives the same way, and
## needs nothing here: the entity is destroyed either way, so the visual goes with it.
## Only a quest board carries this. The board marks itself when an open quest fits the played master.
func update_blackboard_offer(msg: BlackboardOfferComponentSMSG) -> void:
	_last_offer_msg = msg
	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null and visual.has_method("set_offer"):
		visual.set_offer(msg.LevelsLow, msg.LevelsHigh)


func update_construction(msg: ConstructionComponentSMSG) -> void:
	_construction = msg
	var visual = _get_visual_for_method("update_construction")
	if visual != null:
		visual.update_construction(msg)


## Whether a cast or a craft keeps the body from walking - see MovementPilot.walk_to.
func is_held_by_cast() -> bool:
	return _casting and not (_is_cast_a_skill and may_walk_while_casting())


## Free Cast lets its bearer walk on through a cast. Known for our own bodies only.
func may_walk_while_casting() -> bool:
	return _combat_stats.get("cast_move_percent", 0) > 0


## Whether the predicted walk is still running. Good for spotting one that stopped short, no good
## for detecting arrival - measure the distance for that.
func is_moving() -> bool:
	return _is_moving


## Whether the server has finished walking this entity: no walk of its own under way, and no click of ours
## still waiting for its answer. [method is_moving] turns false a trip earlier, when our drawing of the walk
## ends, which is too soon for anything the server checks against where the body stands.
func is_server_walk_over() -> bool:
	return not _server_walking and _predicted_path.is_empty()


## The last position the server stated, rather than the one drawn towards it.
func get_server_position() -> Vector3:
	return _server_position


## The last tile of the walk, or where the entity stands when it is not walking.
func path_end() -> Vector3:
	return _nodes[-1] if _is_moving else _logical_position


## Tile steps left until the predicted walk ends.
func remaining_path_steps() -> float:
	return _arc[_arc.size() - 1] - _travelled if _is_moving else 0.0


## Tile steps per second.
func speed() -> float:
	return _speed


func update_effects(msg: BuffListSMSG) -> void:
	_show_status_looks(msg.Effects)
	_effects = msg.Effects


## A status effect with a look keeps it on the body for as long as it lasts.
func _show_status_looks(effects: Array) -> void:
	var before := _effects.map(func(effect): return effect.EffectId)
	var now := effects.map(func(effect): return effect.EffectId)
	for effect_id in before:
		if effect_id not in now:
			fx.release("status:%d" % effect_id)
	for effect_id in now:
		var look := EntityFxDB.get_instance().for_status(effect_id)
		if effect_id not in before and look != null:
			fx.sustain("status:%d" % effect_id, look)


func get_effects() -> Array:
	return _effects


func update_skill_points(msg: SkillPointsComponentSMSG) -> void:
	_skill_points = msg.Points


func get_skill_points() -> int:
	return _skill_points


func update_equipment(msg: EquipmentComponentSMSG) -> void:
	_equipment = EquipmentSlot.by_slot(msg.Items)
	_quiver.assign(Array(msg.QuiverItemIds))


func get_equipment() -> Dictionary[int, EquippedItem]:
	return _equipment


func get_quiver() -> Array[int]:
	return _quiver


func update_worn_gear(msg: WornGearComponentSMSG) -> void:
	_last_worn_gear_msg = msg
	var visual = _get_visual_for_method("update_worn_gear")
	if visual != null:
		visual.update_worn_gear(msg)


func update_item_enchantments(msg: ItemEnchantmentsComponentSMSG) -> void:
	_item_enchantments = null if msg.Removed else msg
	var visual = _get_visual_for_method("set_item_enchantments")
	if visual != null:
		visual.set_item_enchantments(_item_enchantments)


func update_loot_claim(msg: LootClaimComponentSMSG) -> void:
	_loot_claim = null if msg.Removed else msg
	var visual = _get_visual_for_method("set_loot_claim")
	if visual != null:
		visual.set_loot_claim(_loot_claim)


## Null unless this is an item on the ground that carries an enchantment.
func get_item_enchantments() -> ItemEnchantmentsComponentSMSG:
	return _item_enchantments


## A Spell Binding's glyph: shown to its binder, or to a party whose Magic Sense found it. Dispel can aim at it.
func is_spell_binding_glyph() -> bool:
	return _visual_key == "%s:%s" % [VisualKind.EFFECT, _SPELL_BINDING_GLYPH_EFFECT_ID]


func update_guild_tag(msg: GuildTagComponentSMSG) -> void:
	_guild_tag = null if msg.Removed else msg
	var visual = _get_visual_for_method("set_guild_tag")
	if visual != null:
		visual.set_guild_tag(_guild_tag)


func get_guild_tag() -> GuildTagComponentSMSG:
	return _guild_tag


func update_faction_badge(msg: FactionBadgeComponentSMSG) -> void:
	_faction = OrderBadgeLine.of(msg)
	var visual = _get_visual_for_method("set_faction")
	if visual != null:
		visual.set_faction(_faction)


func get_faction() -> int:
	return _faction


func update_bestia_tag(msg: BestiaTagComponentSMSG) -> void:
	_bestia_tag = msg
	var visual = _get_visual_for_method("set_bestia_tag")
	if visual != null:
		visual.set_bestia_tag(msg)


func update_status_values(msg: StatusValuesComponentSMSG) -> void:
	_status_values = {
		"strength": msg.Strength,
		"vitality": msg.Vitality,
		"intelligence": msg.Intelligence,
		"dexterity": msg.Dexterity,
		"willpower": msg.Willpower,
		"agility": msg.Agility,
	}


func get_status_values() -> Dictionary:
	return _status_values


func update_base_status_values(msg: BaseStatusValuesComponentSMSG) -> void:
	_base_status_values = {
		"strength": msg.Strength,
		"vitality": msg.Vitality,
		"intelligence": msg.Intelligence,
		"dexterity": msg.Dexterity,
		"willpower": msg.Willpower,
		"agility": msg.Agility,
	}


func get_base_status_values() -> Dictionary:
	return _base_status_values


## The wire message as the dictionary this entity caches. Static so the status window, which is handed the
## message straight off the socket, reads the very same keys.
static func combat_stats_of(msg: CombatStatsComponentSMSG) -> Dictionary:
	return {
		"atk": msg.Atk,
		"weapon_atk": msg.WeaponAtk,
		"matk": msg.Matk,
		"weapon_matk": msg.WeaponMatk,
		"hit": msg.Hit,
		"flee": msg.Flee,
		"crit": msg.Crit,
		"soft_defense": msg.SoftDefense,
		"hard_defense": msg.HardDefense,
		"soft_magic_defense": msg.SoftMagicDefense,
		"hard_magic_defense": msg.HardMagicDefense,
		"aspd": msg.Aspd,
		"attack_range": msg.AttackRange,
		"cast_move_percent": msg.CastMovePercent,
	}


func update_combat_stats(msg: CombatStatsComponentSMSG) -> void:
	_combat_stats = combat_stats_of(msg)


func get_combat_stats() -> Dictionary:
	return _combat_stats


func update_status_points(msg: StatusPointsComponentSMSG) -> void:
	_status_points = msg.Points


func get_status_points() -> int:
	return _status_points


func update_honor(msg: HonorComponentSMSG) -> void:
	_honor = msg.GlobalHonor


func get_honor() -> int:
	return _honor


## Safe to repeat: EntityManager re-asks whenever an entity arrives.
func select_for_active() -> void:
	_set_driven(true)
	if _camera != null:
		return
	_camera = Camera.instantiate()
	add_child(_camera)


func _get_visual_for_method(method_name: String) -> Visual:
	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null && visual.has_method(method_name):
		return visual
	else:
		printerr("Entity %s visual method %s handler missing" % [entity_id, method_name])
		return null


func vanish(msg: VanishEntitySMSG) -> void:
	# A body already dead has either bled when it fell or arrived in its column's blood. Only a mob dying as it
	# vanishes still has a death to add.
	if msg.IsDead() and not _is_dead:
		_bleed()
	_drop_cast_marker()

	var visual = get_node_or_null(_VISUAL_NODE_NAME)
	if visual != null && visual.has_method("vanish"):
		visual.vanish(msg)
	else:
		print("Entity: Entity %s no vanish handler, simply remove it" % [entity_id])
		queue_free()


## The camera rig this entity carries while it is driven, or null. A Scry borrows it while the sight is away.
func get_camera_rig() -> Node3D:
	return _camera


func remove_as_active() -> void:
	_set_driven(false)
	if _camera != null:
		_camera.queue_free()
		_camera = null


func _set_driven(driven: bool) -> void:
	_driven = driven
	var visual := get_visual()
	if visual != null:
		visual.set_pickable(not driven)
