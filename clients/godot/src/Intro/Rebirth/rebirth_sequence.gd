class_name RebirthSequence
extends Node

## The end of the intro, as the story cues it: the Herald's blade, the last thoughts of the master it strikes, who
## absorbs its mana and gets up again, Mana Eruption, and the video that leads into the new world.

@export var stage: IntroStage
@export var video: IntroVideo

@export var blade_scene: PackedScene
@export var dark_world_scene: PackedScene
@export var arcs_scene: PackedScene
@export var eruption_scene: PackedScene
## The look of a body that fills with mana.
@export var filled_fx: EntityFxDef

@export_group("Texts")
## The master's last thoughts, one after the other. The blade is gone with the last one.
@export var thoughts: Array[String] = []
@export var thought_seconds := 3.2

const _THOUGHT_FADE_SEC := 0.7

## The Herald over the beaten master, seen from the side.
const _BLADE_VIEW_PITCH := deg_to_rad(-22.0)
const _BLADE_VIEW_METRES := 9.0
const _BLADE_VIEW_SEC := 2.0
const _BLADE_FORMS_SEC := 1.3
## How steeply the blade comes down on the master, and how far short of the chest it takes shape.
const _BLADE_PITCH := deg_to_rad(-64.0)
const _BLADE_HOVERS_METRES := 1.0
## IntroStory.StabToBodySeconds has to be longer: the body falls behind the black.
const _THRUST_SEC := 0.16
const _BLACK := Color.BLACK
const _BLACK_SEC := 0.06
## Long enough for the body to have fallen and turned.
const _BLACK_HOLD_SEC := 2.6

## The body in the dark: diagonally from above, close.
const _BODY_VIEW_PITCH := deg_to_rad(-48.0)
const _BODY_VIEW_METRES := 5.0
const _BODY_APPEARS_SEC := 2.0
## How deep the blade's tip sits in the chest.
const _WOUND_METRES := 0.18
const _FILLED_FX := &"mana_filled"

## Behind the risen master and a little to the side, looking up to the Herald and the rift behind him in the north.
const _RISEN_VIEW_PITCH := deg_to_rad(-9.0)
const _RISEN_VIEW_METRES := 9.0
const _RISEN_VIEW_YAW := deg_to_rad(20.0)
const _RISEN_VIEW_SEC := 2.4
const _FLASH := Color(0.86, 0.8, 1.0)
const _FLASH_SEC := 0.7

const _WHITEOUT_AFTER_SEC := 0.75
const _WHITEOUT_SEC := 0.45
const _WHITE_HOLD_SEC := 0.8
const _OUT_SEC := 1.5

var _blade: ManaBlade
var _dark_world: DarkWorld
var _arcs: ManaArcs
## The player may move the last thoughts on.
var _is_thinking := false
var _next_thought := false


func _ready() -> void:
	if ConnectionManager.session.intro_connector != null:
		ConnectionManager.session.intro_connector.Cue.connect(_on_cue)


func _on_cue(cue_name: String, _at: Vector3) -> void:
	match cue_name:
		"master_beaten":
			_watch_the_herald_come()
		"blade_forms":
			_form_the_blade()
		"stab":
			_stab()
		"master_rises":
			_rise()
		"mana_holds":
			_hold_the_herald()
		"eruption":
			_erupt()


func _input(event: InputEvent) -> void:
	if not _is_thinking:
		return
	var click := event as InputEventMouseButton
	if event.is_action_pressed(&"ui_accept") or (click != null and click.pressed and click.button_index == MOUSE_BUTTON_LEFT):
		_next_thought = true
		get_viewport().set_input_as_handled()


func _watch_the_herald_come() -> void:
	var to_herald := _herald().global_position - _master().global_position
	var rig := _rig()
	# Of the two views from the side, the one nearer to where the player looks from.
	var side := atan2(to_herald.x, to_herald.z) + PI / 2.0
	if absf(angle_difference(rig.rotation.y, side)) > PI / 2.0:
		side += PI
	rig.frame(_BLADE_VIEW_PITCH, _BLADE_VIEW_METRES, side, _BLADE_VIEW_SEC)


func _form_the_blade() -> void:
	var master := _master()
	var to_herald := _herald().global_position - master.global_position
	master.turn_towards(to_herald)

	_blade = blade_scene.instantiate()
	get_tree().current_scene.add_child(_blade)
	var level := Vector3(-to_herald.x, 0.0, -to_herald.z).normalized()
	var strike := level * cos(_BLADE_PITCH) + Vector3.UP * sin(_BLADE_PITCH)
	_blade.form(_chest_of(master), strike, _BLADE_HOVERS_METRES, _BLADE_FORMS_SEC)


func _stab() -> void:
	await _blade.thrust(_chest_of(_master()), _THRUST_SEC)
	await stage.cover(_BLACK, _BLACK_SEC)
	await _wait(_BLACK_HOLD_SEC)

	var master := _master()
	_dark_world = dark_world_scene.instantiate()
	get_tree().current_scene.add_child(_dark_world)
	_dark_world.take_over(master.global_position)

	var rig := _rig()
	rig.frame(_BODY_VIEW_PITCH, _BODY_VIEW_METRES)
	# The death clip lays a master on its back with its feet where it faced. The camera reaches out along the rig's +Z.
	master.turn_towards(rig.global_transform.basis.z)
	await _wait(1.0)

	_blade.reparent(_dark_world)
	_blade.visible = true
	var into_the_chest := (Vector3.DOWN + rig.global_transform.basis.x * 0.25).normalized()
	var chest := _chest_of(master)
	_blade.stick_in(chest + into_the_chest * _WOUND_METRES, into_the_chest)
	_dark_world.shine_on(chest)
	await stage.cover(Color(_BLACK, 0.0), _BODY_APPEARS_SEC)

	await _think()
	_blade.queue_free()
	ConnectionManager.session.intro_connector.BladeAbsorbed()


## With every thought the blade sinks deeper into the chest and more of its mana is the master's.
func _think() -> void:
	_master().fx.sustain(_FILLED_FX, filled_fx)
	_is_thinking = true
	for i in thoughts.size():
		_next_thought = false
		_blade.be_absorbed(1.0 - float(i + 1) / thoughts.size(), thought_seconds)
		await stage.say(tr(thoughts[i]), _THOUGHT_FADE_SEC)
		await _wait_for_the_reader(thought_seconds)
		await stage.fall_silent(_THOUGHT_FADE_SEC)
	_is_thinking = false


func _wait_for_the_reader(seconds: float) -> void:
	var waited := 0.0
	while waited < seconds and not _next_thought:
		await get_tree().process_frame
		waited += get_process_delta_time()


func _rise() -> void:
	stage.cover(_FLASH, 0.05)
	await _wait(0.1)
	_dark_world.light_the_rift()
	_master().turn_towards(Vector3.FORWARD)
	_rig().frame(_RISEN_VIEW_PITCH, _RISEN_VIEW_METRES, _RISEN_VIEW_YAW, _RISEN_VIEW_SEC)
	await stage.cover(Color(_FLASH, 0.0), _FLASH_SEC)


func _hold_the_herald() -> void:
	_arcs = arcs_scene.instantiate()
	_arcs.from = _master()
	_arcs.held = _herald()
	_dark_world.add_child(_arcs)


func _erupt() -> void:
	_arcs.queue_free()
	var eruption: Node3D = eruption_scene.instantiate()
	_dark_world.add_child(eruption)
	eruption.global_position = _master().global_position

	await _wait(_WHITEOUT_AFTER_SEC)
	await stage.cover(_FLASH, _WHITEOUT_SEC)
	await _wait(_WHITE_HOLD_SEC)

	if video.exists():
		stage.cover(Color(_FLASH, 0.0), _OUT_SEC)
		await video.play()
	await stage.cover(_BLACK, _OUT_SEC)
	ConnectionManager.session.disconnect_to_main_menu()


func _master() -> Entity:
	return EntityManager.get_instance().get_controlled_entity()


func _herald() -> Entity:
	return EntityManager.get_instance().get_entity(ConnectionManager.session.intro_connector.HeraldEntityId)


func _rig() -> CameraRig:
	return _master().get_camera_rig() as CameraRig


## Where it is right now, so it also holds for a body on the ground.
func _chest_of(master: Entity) -> Vector3:
	for skeleton: Skeleton3D in master.get_visual().find_children("*", "Skeleton3D", true, false):
		var chest := skeleton.find_bone("chest")
		if chest >= 0:
			return skeleton.global_transform * skeleton.get_bone_global_pose(chest).origin
	return master.global_position + Vector3.UP


func _wait(seconds: float) -> void:
	await get_tree().create_timer(seconds).timeout
