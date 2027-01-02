extends "res://Dev/WorkFxHarness/work_poses_harness.gd"
## A master at every kind of station, a bestia at the last one, an angler with a bite, and a digger who finds a treasure.
##
## Started like WorkPosesHarness. The fish bites after [constant _BITES_AFTER] seconds and is pulled in, and the
## treasure comes up, after [constant _CAUGHT_AFTER].

const _FORGE := 24
const _BENCH := 22
## By the kind of work, the StaticEntityKind it is done at.
const _STATIONS := {
	"smithing": _FORGE, "firing": 23, "sawing": _BENCH, "cooking": 55,
	"brewing": 86, "cutting": 87, "enchanting": 111, "handiwork": 76,
}
const _FIRST_CRAFTER := 20
const _FIRST_STATION := 40
const _ANGLER := 60
const _SEEKER := 61
const _BESTIA_SMITH := 62
const _COLUMNS := 5
const _BITES_AFTER := 1.5
const _CAUGHT_AFTER := 2.5


func _ready() -> void:
	ConnectionManager.chunk_stream = null
	var index := 0
	for work: String in _STATIONS:
		var at := _place_of(index)
		_add_master(_FIRST_CRAFTER + index, at, _SHOVEL)
		_add(_FIRST_STATION + index, at + Vector3(1, 0, 1), VisualKind.STRUCTURE, _STATIONS[work])
		_work_at(_FIRST_CRAFTER + index, work, at + Vector3(1, 0, 1))
		index += 1

	var smith_at := _place_of(index) + Vector3(2, 0, 1)
	_add(_BESTIA_SMITH, smith_at, VisualKind.BESTIA, _BLOB)
	_work_at(_BESTIA_SMITH, "smithing", smith_at + Vector3(-1, 0, 0))
	_add_master(_SEEKER, _place_of(index), _SHOVEL)
	_cast(_SEEKER, "digging", _place_of(index) + Vector3(1, 0, 1), false)
	_add_master(_ANGLER, _place_of(index + 1), 0)
	_fish(false, false)

	get_tree().create_timer(_BITES_AFTER).timeout.connect(_fish.bind(true, false))
	get_tree().create_timer(_CAUGHT_AFTER).timeout.connect(_finish)
	var times := _arg("times", "")
	if times != "":
		_capture(_arg("out", "user://craft_harness"), times.split_floats(","))


func _place_of(index: int) -> Vector3:
	return Vector3((index % _COLUMNS) * 4 - 7, 0, floori(float(index) / _COLUMNS) * 4 - 2)


func _work_at(entity_id: int, work: String, station: Vector3) -> void:
	var msg := StationWorkComponentSMSG.new()
	msg.EntityId = entity_id
	msg.Work = work
	msg.Station = station
	_send(msg)


func _fish(is_biting: bool, is_over: bool) -> void:
	var line := FishingComponentSMSG.new()
	line.EntityId = _ANGLER
	line.Bobber = _place_of(_STATIONS.size() + 1) + Vector3(-1, 0, 2)
	line.Biting = is_biting
	line.Removed = is_over
	_send(line)


func _finish() -> void:
	_fish(true, true)
	var found := CastingComponentSMSG.new()
	found.EntityId = _SEEKER
	found.Work = "digging"
	found.Removed = true
	found.Completed = true
	found.FoundTreasure = true
	_send(found)
