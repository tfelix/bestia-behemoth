class_name DeckWorld
extends Node

## The pad while the player walks the world: the left stick walks, the right one turns and zooms the camera, and the
## buttons act on what [DeckTargets] has aimed at.

## At full stick: in radians, and in notches of the mouse wheel, a second.
const _TURN_SPEED := 2.6
const _ZOOM_SPEED := 7.0
## In radians a second, on the way behind the player.
const _SWING_SPEED := 9.0

## A stick held about along a tile axis or diagonal means exactly that way: a path stays straight without a steady thumb.
const _SNAP := deg_to_rad(8.0)
const _SNAP_STEP := PI / 4.0

## How far ahead of the player the line is cast, in metres.
const _CAST_FROM := 2
const _CAST_TO := int(Angler.REACH_METRES)

@export var prompt: DeckPrompt

var targets := DeckTargets.new()
var _is_walking := false
var _swing_left := 0.0


func work(delta: float, left: Vector2, right: Vector2) -> void:
	var player := _player()
	if player == null or player.is_dead():
		rest()
		return

	_walk(left)
	_turn_camera(delta, right, player)
	targets.update(player, MouseManager.get_instance().current_state as MouseStateDefault, delta)
	prompt.present(targets, _can_cast(player))


func rest() -> void:
	_swing_left = 0.0
	prompt.clear()
	_stand()


func press(button: JoyButton) -> void:
	var player := _player()
	if player == null or player.is_dead():
		return
	var mouse := MouseManager.get_instance()

	match button:
		JOY_BUTTON_A:
			_act(mouse, player)
		JOY_BUTTON_B:
			targets.let_go()
			MovementPilot.get_instance().halt()
		JOY_BUTTON_X:
			if is_instance_valid(targets.loot):
				(mouse.current_state as MouseStateDefault).act_on(mouse, targets.loot)
		JOY_BUTTON_Y:
			_open_menu(mouse)
		JOY_BUTTON_LEFT_SHOULDER:
			_switch_target(mouse, -1)
		JOY_BUTTON_RIGHT_SHOULDER:
			_switch_target(mouse, 1)
		JOY_BUTTON_LEFT_STICK:
			PlayerRequests.send_emote("SIT")
		JOY_BUTTON_RIGHT_STICK:
			_swing_behind(player)


func _player() -> Entity:
	var entity_manager := EntityManager.get_instance()
	return entity_manager.get_controlled_entity() if entity_manager != null else null


func _walk(stick: Vector2) -> void:
	# The view is on a far spot, so there is no telling which way the stick would walk.
	var scry := ScryView.get_instance()
	var camera := get_viewport().get_camera_3d()
	if stick.is_zero_approx() or camera == null or (scry != null and scry.is_open()):
		_stand()
		return

	_is_walking = true
	var right := Vector2(camera.global_basis.x.x, camera.global_basis.x.z).normalized()
	var angle := (right * stick.x + right.rotated(PI / 2.0) * stick.y).angle()
	var straight := snappedf(angle, _SNAP_STEP)
	MovementPilot.get_instance().steer(
		Vector2.from_angle(straight if absf(angle_difference(angle, straight)) < _SNAP else angle)
	)


func _stand() -> void:
	if not _is_walking:
		return
	_is_walking = false
	var pilot := MovementPilot.get_instance()
	if pilot != null:
		pilot.let_go()


func _turn_camera(delta: float, stick: Vector2, player: Entity) -> void:
	var rig := player.get_camera_rig() as CameraRig
	if rig == null:
		return

	if not stick.is_zero_approx():
		_swing_left = 0.0
		# One thing at a time: a thumb pushing sideways is never quite level.
		if absf(stick.x) > absf(stick.y):
			rig.turn(-stick.x * _TURN_SPEED * delta)
		else:
			rig.zoom(stick.y * _ZOOM_SPEED * delta)
	elif _swing_left != 0.0:
		var step := clampf(_swing_left, -_SWING_SPEED * delta, _SWING_SPEED * delta)
		_swing_left -= step
		rig.turn(step)


func _swing_behind(player: Entity) -> void:
	var rig := player.get_camera_rig() as CameraRig
	var ahead := player.facing()
	if rig != null and not ahead.is_zero_approx():
		_swing_left = angle_difference(rig.rotation.y, atan2(-ahead.x, -ahead.z))


func _act(mouse: MouseManager, player: Entity) -> void:
	if not is_instance_valid(targets.aimed):
		_cast_line(player)
		return
	if targets.action() == DefaultAction.Kind.ATTACK:
		targets.hold()
	(mouse.current_state as MouseStateDefault).act_on(mouse, targets.aimed)


func _open_menu(mouse: MouseManager) -> void:
	if not is_instance_valid(targets.aimed):
		return
	mouse.open_context_menu_for(targets.aimed, prompt.position + prompt.size / 2.0)
	for window in get_viewport().get_embedded_subwindows():
		if window is PopupMenu:
			window.set_focused_item(0)


func _switch_target(mouse: MouseManager, step: int) -> void:
	targets.switch(step, get_viewport().get_camera_3d())
	if targets.aimed is BestiaVisual or targets.aimed is MasterVisual:
		mouse.select_entity(targets.aimed)


func _can_cast(player: Entity) -> bool:
	return Angler.holds_rod(player)


## Onto the nearest water the player faces.
func _cast_line(player: Entity) -> void:
	for metres in range(_CAST_FROM, _CAST_TO + 1):
		if Angler.try_cast(player.global_position + player.facing() * metres):
			return
