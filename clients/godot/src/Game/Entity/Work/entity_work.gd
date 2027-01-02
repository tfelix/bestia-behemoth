class_name EntityWork extends Node
## The work an entity does over a while - digging, mining, building: its body goes through the motion, and bits fly
## from every blow. What the work is for comes from the server, see [CastingComponentSMSG] and [BuilderComponentSMSG].

const _KINDS: Dictionary[String, Visual.Work] = {
	"digging": Visual.Work.DIGGING,
	"mining": Visual.Work.MINING,
}
## A dig is one component per metre. The body keeps at it over the gap between two of them.
const _LINGER_SECONDS := 0.35
## Where a hammer hits, seen from a worker of a master's size.
const _HAMMER_REACH := 0.85
const _HAMMER_HEIGHT := 1.15
## How much larger the burst is when the ground gives way.
const _DONE_SIZE := 1.4

@export var sparks: PackedScene
@export var soil: PackedScene
@export var rock: PackedScene

var _kind := Visual.Work.NONE
## The voxel being dug or mined.
var _spot := Vector3.ZERO
var _spot_colour := Color.GRAY
## The site or structure being built or mended, 0 for none.
var _target_id := 0
## Counts down to the end of the work once the server has ended it, INF while it goes on.
var _seconds_left := INF
var _shown_kind := Visual.Work.NONE
var _shown_on: Visual = null

@onready var _entity: Entity = get_parent()


func _ready() -> void:
	set_process(false)


func update_casting(msg: CastingComponentSMSG) -> void:
	var kind: Visual.Work = _KINDS.get(msg.Work, Visual.Work.NONE)
	if kind == Visual.Work.NONE:
		return
	if msg.Removed:
		if msg.Completed and _kind == kind:
			_throw_from_spot(_DONE_SIZE)
		_seconds_left = _LINGER_SECONDS
		return
	_spot = msg.TargetPosition
	# What lies under the sward flies, not the grass.
	var block := _spot + Vector3.DOWN if kind == Visual.Work.DIGGING else _spot
	_spot_colour = ConnectionManager.chunk_stream.BlockColourAt(block) if ConnectionManager.chunk_stream != null else Color.GRAY
	_begin(kind, 0)


func update_building(msg: BuilderComponentSMSG) -> void:
	if not msg.Removed:
		_begin(Visual.Work.BUILDING, msg.TargetEntityId)
	elif msg.TargetEntityId == _target_id:
		_seconds_left = 0.0


func _begin(kind: Visual.Work, target_id: int) -> void:
	_kind = kind
	_target_id = target_id
	_seconds_left = INF
	set_process(true)


func _process(delta: float) -> void:
	_seconds_left -= delta
	if _seconds_left <= 0.0:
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
	if _kind != Visual.Work.BUILDING:
		_entity.face_position(_spot)
		return
	var at: Variant = EntityManager.get_instance().position_of(_target_id)
	if at != null:
		_entity.face_position(at - TileSpace.CENTRE_OFFSET)


func _on_work_struck() -> void:
	match _shown_kind:
		Visual.Work.BUILDING:
			var ahead := _shown_on.global_basis.z.normalized()
			var scale := _entity.effect_scale()
			_throw(sparks, _entity.global_position + (ahead * _HAMMER_REACH + Vector3.UP * _HAMMER_HEIGHT) * scale, 1.0)
		Visual.Work.DIGGING, Visual.Work.MINING:
			_throw_from_spot(1.0)


func _throw_from_spot(size: float) -> void:
	var at := TileSpace.tile_centre(_spot)
	if _kind == Visual.Work.MINING:
		# Out of the face that is hit, not from within the rock.
		at += Vector3.UP * 0.5
		at += at.direction_to(_entity.global_position + Vector3.UP * _HAMMER_HEIGHT) * 0.6
		_throw(rock, at, size)
	else:
		_throw(soil, VfxScene.on_ground(at + Vector3.UP), size)


func _throw(scene: PackedScene, at: Vector3, size: float) -> void:
	var burst: WorkBurst = scene.instantiate()
	burst.size = size
	burst.tint = _spot_colour
	burst.position = at
	EntityManager.get_instance().add_child(burst)
