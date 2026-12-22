extends Node3D
## Bodies to blow apart, to tune the styles in Game/Entity/Gore/DB. Click or press Space for the next violent death;
## the bodies stand up again once all are gone.
##
## Interactive, with any species by their ids:
##   godot --path clients/godot/src res://Dev/GoreHarness/GoreHarness.tscn -- --ids=1,40,46

## One of each style, among them both that have a body of their own.
const _DEFAULT_IDS := "1,40,5,46,42,114"
const _GAP_METRES := 3.0
## The catalogue has no machine yet, so this one is dressed up as one.
const _MACHINE_ID := 114

@export var stand: Node3D

var _standing: Array[Node3D] = []


func _ready() -> void:
	_line_up()


func _unhandled_input(event: InputEvent) -> void:
	if event.is_action_pressed("ui_accept") or MouseManager.is_click_event(event):
		blow_up_next()


## Blows the next body up as a violent death in the game does.
func blow_up_next() -> void:
	if _standing.is_empty():
		_line_up()
		return
	var body: Node3D = _standing.pop_front()
	var species: BestiaResource = body.get_meta(&"species")
	var gore := get_tree().get_first_node_in_group(&"gore_layer") as GoreLayer
	var style := "MACHINE" if species.bestia_id == _MACHINE_ID else species.gore
	if gore.Burst(body.body, style, species.gore_colour, Vector3.FORWARD.rotated(Vector3.UP, randf_range(-0.6, 0.6))):
		get_tree().create_timer(1.0).timeout.connect(body.queue_free)
	else:
		print("[gore-harness] %s never comes apart" % species.name_key)


func _line_up() -> void:
	var ids := _arg("ids", _DEFAULT_IDS).split(",")
	for i in ids.size():
		var species := BestiaDB.get_instance().get_bestia(ids[i].to_int())
		var visual: Node3D = species.get_bestia_visual().instantiate()
		visual.apply_placeholder(species)
		visual.set_meta(&"species", species)
		visual.position.x = (i - (ids.size() - 1) * 0.5) * _GAP_METRES
		stand.add_child(visual)
		_standing.append(visual)


func _arg(key: String, fallback: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return fallback
