class_name EntityWork extends Node
## The work an entity does over a while - digging, building, crafting: its body goes through the motion, and bits fly
## from every blow. What the work is for comes from the server, see [CastingComponentSMSG], [BuilderComponentSMSG] and
## [StationWorkComponentSMSG].

## A dig is one component per metre. The body keeps at it over the gap between two of them.
const _LINGER_SECONDS := 0.35
## How far in front of a worker of a master's size its hands are.
const _HAND_REACH := 0.85
## Where a worker at the rock face hits it.
const _FACE_HEIGHT := 1.15
## How much larger the burst is when the ground gives way.
const _DONE_SIZE := 1.4

## Without one for its work, nothing flies.
@export var bits: Dictionary[Visual.Work, WorkBits] = {}
@export var soil: PackedScene
@export var rock: PackedScene
## Over a treasure that has just been dug up.
@export var glitter: PackedScene

var _kind := Visual.Work.NONE
## The voxel being dug or mined, or the tile of the station worked at. INF for work that has no place.
var _spot := Vector3.INF
var _spot_colour := Color.GRAY
## The site or structure being built or mended, 0 for none.
var _target_id := 0
## The queue this entity works through, null for none. It goes on below any work of its own.
var _station_work: StationWorkComponentSMSG = null
## Counts down to the end of the work once the server has ended it, INF while it goes on.
var _seconds_left := INF
var _shown_kind := Visual.Work.NONE
var _shown_on: Visual = null

@onready var _entity: Entity = get_parent()


func _ready() -> void:
	set_process(false)


func update_casting(msg: CastingComponentSMSG) -> void:
	var kind := _kind_of(msg.Work)
	if kind == Visual.Work.NONE:
		return
	if msg.Removed:
		if msg.Completed and _kind == kind and _is_in_ground(kind):
			_throw_from_spot(_DONE_SIZE)
		if msg.FoundTreasure:
			_throw(glitter, VfxScene.on_ground(TileSpace.tile_centre(_spot) + Vector3.UP), 1.0, Color(1.0, 0.84, 0.4))
		_seconds_left = _LINGER_SECONDS
		return
	_begin(kind, msg.TargetPosition if msg.HasTarget else Vector3.INF)
	if _is_in_ground(kind) and ConnectionManager.chunk_stream != null:
		# What lies under the sward flies, not the grass.
		var block := _spot + Vector3.DOWN if kind == Visual.Work.DIGGING else _spot
		_spot_colour = ConnectionManager.chunk_stream.BlockColourAt(block)


func update_building(msg: BuilderComponentSMSG) -> void:
	if not msg.Removed:
		_begin(Visual.Work.BUILDING, Vector3.INF, msg.TargetEntityId)
	elif msg.TargetEntityId == _target_id:
		_seconds_left = 0.0


func update_station(msg: StationWorkComponentSMSG) -> void:
	if msg.Removed:
		if _station_work != null and _is_at_station():
			_seconds_left = 0.0
		_station_work = null
		return
	var takes_over := _kind == Visual.Work.NONE or _is_at_station()
	_station_work = msg
	if takes_over:
		_begin_station_work()


func _begin_station_work() -> void:
	_begin(_kind_of(_station_work.Work), _station_work.Station)


## Whether the work under way is that on the station's queue.
func _is_at_station() -> bool:
	return _station_work != null and _spot == _station_work.Station and _kind == _kind_of(_station_work.Work)


func _begin(kind: Visual.Work, spot: Vector3, target_id := 0) -> void:
	_kind = kind
	_spot = spot
	_target_id = target_id
	_seconds_left = INF
	set_process(true)


func _process(delta: float) -> void:
	_seconds_left -= delta
	if _seconds_left <= 0.0:
		if _station_work != null and not _is_at_station():
			_begin_station_work()
		else:
			_kind = Visual.Work.NONE
			_target_id = 0
			set_process(false)
	_show(_kind if _is_at_it() else Visual.Work.NONE)


func _is_at_it() -> bool:
	if _entity.is_moving() or _entity.is_dead():
		return false
	# The site says so when it waits for something, such as the town's next delivery.
	var site := EntityManager.get_instance().get_entity(_target_id)
	var construction := site.get_construction() if site != null else null
	return construction == null or construction.Active


func _show(kind: Visual.Work) -> void:
	var visual := _entity.get_visual()
	if kind == _shown_kind and visual == _shown_on:
		return
	if is_instance_valid(_shown_on) and _shown_on != visual:
		_shown_on.work_struck.disconnect(_on_work_struck)
	if visual != null and not visual.work_struck.is_connected(_on_work_struck):
		visual.work_struck.connect(_on_work_struck)
	_shown_on = visual
	_shown_kind = kind
	if visual == null:
		return
	if kind != Visual.Work.NONE:
		_face_work()
	visual.set_work(kind)


func _face_work() -> void:
	if _spot != Vector3.INF:
		_entity.face_position(_spot)
		return
	var at: Variant = EntityManager.get_instance().position_of(_target_id)
	if at != null:
		_entity.face_position(at - TileSpace.CENTRE_OFFSET)


func _on_work_struck() -> void:
	if _is_in_ground(_shown_kind):
		_throw_from_spot(1.0)
		return
	var thrown: WorkBits = bits.get(_shown_kind)
	if thrown == null:
		return
	if thrown.over_station and _spot != Vector3.INF:
		_throw(thrown.burst, TileSpace.tile_centre(_spot) + Vector3.UP * thrown.height, thrown.size, thrown.tint)
		return
	var ahead := _shown_on.global_basis.z.normalized() * _HAND_REACH + Vector3.UP * thrown.height
	_throw(thrown.burst, _entity.global_position + ahead * _entity.effect_scale(), thrown.size, thrown.tint)


func _throw_from_spot(size: float) -> void:
	var at := TileSpace.tile_centre(_spot)
	if _kind == Visual.Work.MINING:
		# Out of the face that is hit, not from within the rock.
		at += Vector3.UP * 0.5
		at += at.direction_to(_entity.global_position + Vector3.UP * _FACE_HEIGHT) * 0.6
		_throw(rock, at, size, _spot_colour)
	else:
		_throw(soil, VfxScene.on_ground(at + Vector3.UP), size, _spot_colour)


func _throw(scene: PackedScene, at: Vector3, size: float, tint: Color) -> void:
	var burst: WorkBurst = scene.instantiate()
	burst.size = size
	burst.tint = tint
	burst.position = at
	EntityManager.get_instance().add_child(burst)


static func _kind_of(work: String) -> Visual.Work:
	return Visual.Work.get(work.to_upper(), Visual.Work.NONE)


static func _is_in_ground(kind: Visual.Work) -> bool:
	return kind == Visual.Work.DIGGING or kind == Visual.Work.MINING
