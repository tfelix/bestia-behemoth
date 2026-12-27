extends Node

## Plays the whole intro without a player and quits with exit code 0 or 1: the part of the intro that the xunit
## tests cannot reach, because it is GDScript running in the engine. Started by `--intro --smoke`;
## `--shot=<file.png>` also saves what the screen shows once the player has woken up, `<file>-opening.png` in the black
## before that, `<file>-overview.png` from above the whole map, `<file>-bed.png` with the player lying in bed, `<file>-house.png` with the chest open, `<file>-gate.png` at the wall across the way out of the home,
## `<file>-pond.png` over the pond and its stream, `<file>-doerthe.png` as Dörthe greets the player, `<file>-gate-open.png` on the same spot once the wall is gone, `<file>-camera.png` with the hint about the camera,
## `<file>-edge.png` at the foot of the cliff, `<file>-forest.png` by a felled tree, `<file>-doom.png` under the
## broken sky, `<file>-note.png` with Dörthe's note, `<file>-arena.png` in the arena's storm, `<file>-herald.png`
## as the Herald speaks, `<file>-asked.png` once the player has asked him for Dörthe, `<file>-fight.png` in the fight,
## `<file>-blade.png` with the Herald's blade over the beaten player, `<file>-dying.png` in the player's last thoughts,
## `<file>-grip.png` with their hands on the blade, `<file>-absorbed.png` with it pushed in, `<file>-risen.png` as the Herald sees them stand again, `<file>-held.png` with
## Mana Eruption on the bar, `<file>-eruption.png` as it goes off, `<file>-video.png` once there is a video, and
## `<file>-praise.png` and `<file>-journey.png` on the way to the next world. The intro then ends in the main menu by itself, because nobody is
## signed in who could create a master.
## `--speed=<n>` runs everything up to the end of the fight n times as fast. Above 10 the walks fail: the zone's answers
## then come too late for them.

const _LOAD_TIMEOUT_SEC := 60.0
## The opening's length, and a little.
const _OPENING_TIMEOUT_SEC := 60.0
## IntroStory.WakeUpThoughtDelaySeconds, and until the view has cleared.
const _THOUGHT_COMES_SEC := 5.5
## Into the opening's first line.
const _INTO_THE_OPENING_SEC := 4.0
const _WALK_SLACK_SEC := 2.0
## IntroMaster.Speed.
const _TILES_PER_SECOND := 4.0
## How far a walk may move away from its goal in one go before it counts as snapped back, in tiles.
const _SNAP_TILES := 0.6

## IntroBags: the hatchet and the dress in the chest, and the apple, by player item id.
const _CHEST_ITEMS := [102, 103]
const _APPLE_ITEM := 101

## In the house, far enough from the bed that a click on it has to walk there.
const _ACROSS_THE_ROOM := Vector2i(210, 203)
## Across the room and through either clip, and a little.
const _BED_TIMEOUT_SEC := 10.0

## Just outside the house's door, which is open once the chest is empty and the apple eaten.
const _OUTSIDE_THE_DOOR := Vector2i(206, 208)
## Two tiles north of Dörthe at the field, close enough to talk.
const _BY_DOERTHE := Vector2i(168, 224)
## IntroDoerthe: the rats, the dream, the wood.
const _DOERTHE_ANSWERS := [1, 2, 4]
## West along the path, past where the way out of the home was closed until Dörthe asked for wood.
const _PAST_THE_HOME_EXIT := Vector2i(130, 205)
## Where a walk west stops while the way out is still closed: one tile short of IntroStory.HomeExit.
const _AT_THE_HOME_EXIT := Vector2i(140, 205)
## IntroBags and its slots: the stone hatchet in the right hand, the novice dress as armour.
const _HATCHET_ITEM := 102
const _RIGHT_HAND := 5
const _DRESS_ITEM := 103
const _ARMOR := 2
## Further than what intro_triggers.gd takes for a try.
const _CAMERA_TURN := deg_to_rad(30.0)
const _CAMERA_NOTCHES := 3.0
## LocalZone.FirstLogEntityId: the first two logs a felled tree drops.
const _FIRST_LOGS := [910000, 910001]
const _FELLING_SEC := 5.0
## How high up a tree a click on it is aimed: into its crown, which is what a player sees from above.
const _CROWN_METRES := 3.0

## Out of the forest onto the path, under open sky.
const _ON_THE_PATH := Vector2i(80, 205)
## IntroDoerthe.NoteEntityId: the note she leaves where she stood.
const _NOTE := 900003
## Back east along the path, where it opens into the home.
const _INTO_THE_HOME := Vector2i(150, 205)
## The junction of the paths, then north of it, past where the way was closed until the note was read.
const _AT_THE_JUNCTION := Vector2i(127, 205)
const _NORTH_OF_THE_JUNCTION := Vector2i(127, 185)
## In the arena, south of the stone circle, where the storm strikes.
const _IN_THE_ARENA := Vector2i(127, 150)
## The circle's middle: the walk stops at the summoning ring, about 13 tiles short of it.
const _CIRCLE_MIDDLE := Vector2i(127, 103)
const _AT_THE_RING := Vector2i(127, 116)
const _AT_THE_RING_STRAY := 2
## IntroStory.RiftToHeraldSeconds + HeraldToSpeechSeconds, and a little.
const _UNTIL_THE_HERALD_SPEAKS_SEC := 5.0
## IntroHerald: who he is, then where Dörthe is.
const _HERALD_ANSWERS := [11, 12]
const _HERALD := 900010
## IntroFight.FirstCrawlerId, and how many crawlers to look among.
const _FIRST_CRAWLER := 920000
const _CRAWLERS := 8
## IntroFight.FinishingBlowSeconds, and a little.
const _FIGHT_TIMEOUT_SEC := 95.0
## IntroHerald: Dörthe's name, and whose mana it is.
const _GROAN := 13
const _IT_IS_MINE := 14
const _HERALD_TIMEOUT_SEC := 10.0
## rebirth_sequence.gd: from the stab until the first thought is on screen, from there until the hands hold the blade,
## and from there until it is pushed in.
const _UNTIL_THE_FIRST_THOUGHT_SEC := 6.0
const _UNTIL_THE_GRIP_SEC := 12.0
const _UNTIL_THE_PUSH_SEC := 1.4
const _RISING_TIMEOUT_SEC := 20.0
const _UNTIL_THE_WAVE_SEC := 0.55
## From Mana Eruption until the video's first line.
const _INTO_THE_VIDEO_SEC := 5.0
## From Mana Eruption, or the video's end, until the first praise stands on the screen, and from there until the master
## speaks.
const _INTO_THE_JOURNEY_SEC := 10.5
const _UNTIL_THE_MASTER_SPEAKS_SEC := 24.0
## From there until the intro has left for the main menu.
const _UNTIL_THE_END_SEC := 30.0

var _cues: PackedStringArray = []
## In the home, west of the house.
const _OPEN_TILE := Vector2i(180, 210)
## In the cliff north of the home.
const _CLIFF_TILE := Vector2i(180, 172)
## Where the walk towards the cliff has to stop: the home's northern edge, give or take how far the cliff's foot
## strays from it.
const _CLIFF_FOOT_TILE := Vector2i(180, 192)
const _CLIFF_FOOT_STRAY := 3
## Where the pond shot looks from and at, in Godot's axes: from above the meadow north-west of the pond, down the
## stream that leaves it east into the cliff.
const _POND_EYE := Vector3(208.0, 32.0, 218.0)
const _POND_LOOK_AT := Vector3(222.0, 19.5, 232.0)

## IntroMap.TilesAcross: the overview looks down on its middle and takes all of it in.
const _MAP_TILES := 256.0

const _MAIN_MENU := "res://Menu/Main/Main.tscn"

var _failures: PackedStringArray = []


func _ready() -> void:
	_run.call_deferred()


func _run() -> void:
	if not await _world_loaded():
		_fail("the world did not finish loading within %d s" % _LOAD_TIMEOUT_SEC)
		_finish()
		return

	if get_tree().root.has_node("DeckControls"):
		_fail("the Steam Deck's controls are on, on a computer that is none")

	var shot := _argument("--shot=")
	_note_the_cues()
	Engine.time_scale = maxf(1.0, _argument("--speed=").to_float())
	await _hear_the_opening(shot.get_basename() if not shot.is_empty() else "")
	await _save_shot(shot)
	if not shot.is_empty():
		await _save_overview(shot.get_basename() + "-overview.png")

	await _lie_in_bed(shot.get_basename() + "-bed.png" if not shot.is_empty() else "")
	await _play_the_house(shot.get_basename() + "-house.png" if not shot.is_empty() else "")
	ItemRequests.equip_item(_HATCHET_ITEM, _RIGHT_HAND)
	ItemRequests.equip_item(_DRESS_ITEM, _ARMOR)
	await _walk_to(_OUTSIDE_THE_DOOR, _OUTSIDE_THE_DOOR)
	await _save_shot(shot.get_basename() + "-outside.png" if not shot.is_empty() else "")
	if not shot.is_empty():
		await _save_pond(shot.get_basename() + "-pond.png")
	await _walk_to(_BY_DOERTHE, _BY_DOERTHE)
	# Before Dörthe asks for wood the walk stops at the way out, without stepping past it and back.
	await _walk_to(_PAST_THE_HOME_EXIT, _AT_THE_HOME_EXIT)
	await _save_shot(shot.get_basename() + "-gate.png" if not shot.is_empty() else "")
	await _walk_to(_BY_DOERTHE, _BY_DOERTHE)
	await _talk_to_doerthe(shot.get_basename() + "-doerthe.png" if not shot.is_empty() else "")
	await _walk_to(_OPEN_TILE, _OPEN_TILE)
	await _walk_to(_CLIFF_TILE, _CLIFF_FOOT_TILE, _CLIFF_FOOT_STRAY)
	await _save_shot(shot.get_basename() + "-edge.png" if not shot.is_empty() else "")
	await _walk_to(_AT_THE_HOME_EXIT, _AT_THE_HOME_EXIT)
	await _save_shot(shot.get_basename() + "-gate-open.png" if not shot.is_empty() else "")
	await _walk_to(_PAST_THE_HOME_EXIT, _PAST_THE_HOME_EXIT)
	await _try_the_camera(shot.get_basename() + "-camera.png" if not shot.is_empty() else "")
	await _chop_firewood(shot.get_basename() + "-forest.png" if not shot.is_empty() else "")
	await _walk_to(_ON_THE_PATH, _ON_THE_PATH)
	await _settle(3.0)
	await _close_dialogs()
	await _save_shot(shot.get_basename() + "-doom.png" if not shot.is_empty() else "")
	await _walk_to(_INTO_THE_HOME, _INTO_THE_HOME)
	await _walk_to(_BY_DOERTHE, _BY_DOERTHE)
	ItemRequests.loot_item(_NOTE)
	await _settle(0.8)
	await _save_shot(shot.get_basename() + "-note.png" if not shot.is_empty() else "")
	await _close_dialogs()
	await _walk_to(_INTO_THE_HOME, _INTO_THE_HOME)
	await _walk_to(_AT_THE_JUNCTION, _AT_THE_JUNCTION)
	await _walk_to(_NORTH_OF_THE_JUNCTION, _NORTH_OF_THE_JUNCTION)
	await _walk_to(_IN_THE_ARENA, _IN_THE_ARENA)
	await _settle(4.0)
	await _close_dialogs()
	_tidy_the_screen()
	await _save_shot(shot.get_basename() + "-arena.png" if not shot.is_empty() else "")
	await _walk_to(_CIRCLE_MIDDLE, _AT_THE_RING, _AT_THE_RING_STRAY)
	await _settle(_UNTIL_THE_HERALD_SPEAKS_SEC)
	await _save_shot(shot.get_basename() + "-herald.png" if not shot.is_empty() else "")
	await _answer_the_herald()
	await _settle(0.6)
	await _save_shot(shot.get_basename() + "-asked.png" if not shot.is_empty() else "")
	await _fight_until_beaten(shot)
	Engine.time_scale = 1.0
	await _die_and_rise(shot)
	await _watch_the_video(shot)
	await _travel(shot)
	await _wait_for_the_main_menu()
	_finish()


## The screen stays black, and the player where they are, until the opening has been spoken.
func _hear_the_opening(shots: String) -> void:
	await _settle(_INTO_THE_OPENING_SEC)
	_snap(shots, "-opening.png")
	if "wake_up" in _cues:
		_fail("the player woke up during the opening")
	await _comes("wake_up", _OPENING_TIMEOUT_SEC)
	await _settle(_THOUGHT_COMES_SEC)


## Clicks on the bed to lie down, clicks again to get up, then lies down once more and walks straight out of it.
func _lie_in_bed(shot: String) -> void:
	var bed := Bed.find(ConnectionManager.session.intro_connector.BedEntityId)
	if bed == null:
		_fail("the bed is not drawn")
		return

	var bedside := bed.lie_spot.global_position

	await _walk_to(_ACROSS_THE_ROOM, _ACROSS_THE_ROOM)
	_click_bed(bed)
	await _wait_for_pose(&"bed/Lie_Idle", bedside)
	await _save_shot(shot)

	_click_bed(bed)
	await _wait_for_pose(&"Idle", bedside)

	_click_bed(bed)
	await _wait_for_pose(&"bed/Lie_Idle", bedside)
	await _walk_to(_ACROSS_THE_ROOM, _ACROSS_THE_ROOM)
	await _wait_for_pose(&"Idle", _player().global_position)


## Waits until the player's body shows [param clip] at [param at].
func _wait_for_pose(clip: StringName, at: Vector3) -> void:
	var body := _player().get_visual()
	var waited := 0.0
	while body._anim_player.current_animation != clip or body.global_position.distance_to(at) > 0.1:
		await get_tree().process_frame
		waited += get_process_delta_time()
		if waited > _BED_TIMEOUT_SEC:
			_fail("the player plays %s at %s instead of %s at %s"
					% [body._anim_player.current_animation, body.global_position, clip, at])
			return
	print("[smoke] the player plays %s" % clip)


func _click_bed(bed: Bed) -> void:
	var picker := _picker_under_ray_to(bed.mattress.global_position)
	if picker == null or picker.get_parent() != bed:
		_fail("a click on the bed does not land on the bed")
		return
	_click(picker, bed.global_position)


func _click(target: Node3D, at: Vector3) -> void:
	var click := InputEventMouseButton.new()
	click.button_index = MOUSE_BUTTON_LEFT
	click.pressed = true
	MouseManager.get_instance().object_clicked(target, click, at)


func _note_the_cues() -> void:
	ConnectionManager.session.intro_connector.Cue.connect(func(cue_name: String, _at: Vector3) -> void: _cues.append(cue_name))


## Empties the chest and eats the apple, as the player would by clicking, which opens the door.
func _play_the_house(shot: String) -> void:
	var intro: RefCounted = ConnectionManager.session.intro_connector
	var master_id := EntityManager.get_instance().get_owned_master_entity_id()

	WorldRequests.interact_entity(intro.ChestEntityId)
	await _settle(0.5)
	for item: int in _CHEST_ITEMS:
		ItemRequests.transfer_item(intro.ChestEntityId, master_id, item, 1)
	await _save_shot(shot)

	ItemRequests.loot_item(intro.AppleEntityId)
	await _settle(0.3)
	ItemRequests.use_item(_APPLE_ITEM)
	await _settle(1.0)


## Talks to Dörthe and answers her in the dialog window, as the player would, until she asks for wood: that opens
## the way out of the home.
func _talk_to_doerthe(shot: String) -> void:
	await _close_dialogs()
	WorldRequests.interact_entity(ConnectionManager.session.intro_connector.DoertheEntityId)
	await _settle(0.5)
	await _save_shot(shot)

	for topic: int in _DOERTHE_ANSWERS:
		if not DialogManager.is_showing():
			_fail("Dörthe stopped talking before answer %d" % topic)
			return
		_dialog()._on_option_pressed(topic)
		await _settle(0.4)
	await _close_dialogs()


## Turns the view and zooms, as the hint on the way west asks for, and back again.
func _try_the_camera(shot: String) -> void:
	var coach := TutorialCoach.get_instance()
	var rig := _player().get_camera_rig() as CameraRig
	await _close_dialogs()
	await _settle(0.5)
	await _save_shot(shot)
	if not coach.is_active(&"intro_camera"):
		_fail("the hint about the camera does not show on the way west")

	rig.turn(_CAMERA_TURN)
	rig.zoom(_CAMERA_NOTCHES)
	await _settle(0.2)
	if coach.is_active(&"intro_camera"):
		_fail("the hint about the camera stays after the player has turned the view and zoomed")
	rig.turn(-_CAMERA_TURN)
	rig.zoom(-_CAMERA_NOTCHES)


## Walks up to the tree the hint points at, fells it and picks up two logs.
func _chop_firewood(shot: String) -> void:
	var tree_id: int = ConnectionManager.session.intro_connector.HintTreeEntityId
	var tree = ConnectionManager.chunk_stream.StaticEntities.PositionOf(tree_id)
	if tree == null:
		_fail("the tree the hint points at is not drawn")
		return

	var beside := Vector2i(floori(tree.x) + 3, floori(tree.z))
	await _walk_to(beside, beside)

	# As a player chops it: a click on its crown, which walks into reach and swings from there.
	var picker := _picker_under_ray_to(tree + Vector3(0.0, _CROWN_METRES, 0.0))
	if picker == null or picker.entity_id != tree_id:
		_fail("a click on the tree's crown does not land on the tree")
		return
	_click(picker, tree)
	await _settle(_FELLING_SEC + 1.0)
	await _close_dialogs()
	await _save_shot(shot)

	if ConnectionManager.chunk_stream.StaticEntities.PositionOf(tree_id) != null:
		_fail("the tree still stands after %d s of chopping" % _FELLING_SEC)
	for log_id: int in _FIRST_LOGS:
		ItemRequests.loot_item(log_id)
	await _settle(0.5)
	print("[smoke] felled the tree and picked up two logs")


## The click target a ray from the camera through [param point] meets first, or null if it meets none.
func _picker_under_ray_to(point: Vector3) -> PropPicker:
	var camera := get_viewport().get_camera_3d()
	var query := PhysicsRayQueryParameters3D.create(camera.global_position, point + (point - camera.global_position) * 0.2)
	query.collide_with_areas = true
	query.collide_with_bodies = false
	var hit := camera.get_world_3d().direct_space_state.intersect_ray(query)
	return hit.get("collider") as PropPicker if not hit.is_empty() else null


## Answers the Herald in the dialog window until the player asks for Dörthe, which begins the fight.
func _answer_the_herald() -> void:
	var herald := EntityManager.get_instance().get_entity(_HERALD)
	if herald == null:
		_fail("the Herald never stepped out of the rift")
		return
	print("[smoke] the Herald stands at %s" % herald.global_position)

	for topic: int in _HERALD_ANSWERS:
		if not DialogManager.is_showing():
			_fail("the Herald stopped talking before answer %d" % topic)
			return
		_dialog()._on_option_pressed(topic)
		await _settle(0.4)
	print("[smoke] asked the Herald for Dörthe")


## Fights the nearest crawler until the master is beaten, which always happens: the Herald cannot be harmed.
func _fight_until_beaten(shot: String) -> void:
	var attacked := false
	var waited := 0.0
	while not "master_beaten" in _cues and waited < _FIGHT_TIMEOUT_SEC:
		await _settle(0.5)
		waited += 0.5
		var crawler := _nearest_crawler()
		if crawler != null and not attacked and crawler.global_position.distance_to(_player().global_position) < 2.0:
			attacked = true
			await _attack(crawler)
			await _settle(1.5)
			await _save_shot(shot.get_basename() + "-fight.png" if not shot.is_empty() else "")

	if not "master_beaten" in _cues:
		_fail("the master still fights after %d s" % _FIGHT_TIMEOUT_SEC)
		return
	print("[smoke] the master was beaten after %d s of the fight" % waited)


## From the Herald's blade to Mana Eruption, answering him as the player would.
func _die_and_rise(shot: String) -> void:
	var shots := shot.get_basename() if not shot.is_empty() else ""

	if not await _herald_waits_for(_GROAN):
		return
	_snap(shots, "-blade.png")
	await _choose(_GROAN)

	await _settle(_UNTIL_THE_FIRST_THOUGHT_SEC)
	_snap(shots, "-dying.png")
	await _settle(_UNTIL_THE_GRIP_SEC)
	_snap(shots, "-grip.png")
	await _settle(_UNTIL_THE_PUSH_SEC)
	_snap(shots, "-absorbed.png")
	if not await _comes("master_rises", _RISING_TIMEOUT_SEC):
		return

	if not await _herald_waits_for(_IT_IS_MINE):
		return
	_snap(shots, "-risen.png")
	await _choose(_IT_IS_MINE)
	if not await _comes("eruption_ready", _HERALD_TIMEOUT_SEC):
		return
	await _settle(1.5)
	_snap(shots, "-held.png")

	await _use_mana_eruption()
	await _settle(_UNTIL_THE_WAVE_SEC)
	_snap(shots, "-eruption.png")
	if not "eruption" in _cues:
		_fail("the first slot did not use Mana Eruption")


func _choose(topic: int) -> void:
	_dialog()._on_option_pressed(topic)


## With the key of the first slot.
func _use_mana_eruption() -> void:
	var key: InputEventKey = InputMap.action_get_events(&"shortcut_0_0")[0].duplicate()
	key.pressed = true
	Input.parse_input_event(key)


## True once the Herald has said the line that [param topic] answers.
func _herald_waits_for(topic: int) -> bool:
	var waited := 0.0
	while not DialogManager.is_showing() and waited < _HERALD_TIMEOUT_SEC:
		await _settle(0.1)
		waited += 0.1
	if not DialogManager.is_showing():
		_fail("the Herald never spoke the line that answer %d belongs to" % topic)
		return false
	await _settle(0.8)
	return true


func _comes(cue_name: String, seconds: float) -> bool:
	var waited := 0.0
	while not cue_name in _cues and waited < seconds:
		await _settle(0.1)
		waited += 0.1
	if not cue_name in _cues:
		_fail("the story did not come to '%s' within %d s" % [cue_name, seconds])
	return cue_name in _cues


func _attack(crawler: Entity) -> void:
	PlayerRequests.send_attack_entity(crawler.entity_id)


func _nearest_crawler() -> Entity:
	var entities := EntityManager.get_instance()
	var nearest: Entity = null
	for id in range(_FIRST_CRAWLER, _FIRST_CRAWLER + _CRAWLERS):
		var crawler := entities.get_entity(id)
		if crawler == null:
			continue
		if nearest == null or crawler.global_position.distance_to(_player().global_position) \
				< nearest.global_position.distance_to(_player().global_position):
			nearest = crawler
	return nearest


## Closes the bag and the note, as a player would before looking around.
func _tidy_the_screen() -> void:
	for window_name: String in ["InventoryWin", "ReadableSheet"]:
		var window: Control = get_tree().current_scene.find_child(window_name, true, false)
		if window != null:
			window.visible = false


## Clicks away every thought still on screen or waiting, as the player would.
func _close_dialogs() -> void:
	while DialogManager.is_showing():
		_dialog().confirmed.emit()
		await _settle(0.2)


func _dialog() -> MessageDialog:
	return get_tree().current_scene.find_child("MessageDialog", true, false)


func _world_loaded() -> bool:
	var waited := 0.0
	while waited < _LOAD_TIMEOUT_SEC:
		if SceneManager.is_loading_screen_up() == false and _player() != null:
			return true
		await get_tree().process_frame
		waited += get_process_delta_time()
	return false


## Clicks [param click] and checks the walk ends within [param stray] tiles of [param expected] without ever turning
## back.
func _walk_to(click: Vector2i, expected: Vector2i, stray := 0) -> void:
	var player := _player()
	var start := _tile_of(player)
	MovementPilot.get_instance().walk_to(Vector3(click.x, player.get_logical_position().y, click.y))

	var budget := Vector2(expected - start).length() / _TILES_PER_SECOND + _WALK_SLACK_SEC
	var closest := INF
	var waited := 0.0
	while waited < budget:
		await get_tree().process_frame
		waited += get_process_delta_time()

		var left := _flat(player.get_logical_position()).distance_to(Vector2(expected))
		if left > closest + _SNAP_TILES and left > stray:
			_fail("walking to %s the player turned back at %s" % [expected, _tile_of(player)])
			return
		closest = minf(closest, left)

	var reached := _tile_of(player)
	if absi(reached.x - expected.x) > stray or absi(reached.y - expected.y) > stray:
		_fail("clicked %s, expected to stop on %s, stopped on %s" % [click, expected, reached])
	else:
		print("[smoke] clicked %s, stopped on %s" % [click, reached])


## Until its end; returns at once while there is none.
func _watch_the_video(shot: String) -> void:
	var video: IntroVideo = get_tree().current_scene.find_child("IntroVideo", true, false)
	if not video.exists():
		return
	await _settle(_INTO_THE_VIDEO_SEC)
	_snap(shot.get_basename() if not shot.is_empty() else "", "-video.png")
	await video.player.finished


func _travel(shot: String) -> void:
	await _settle(_INTO_THE_JOURNEY_SEC)
	_snap(shot.get_basename() if not shot.is_empty() else "", "-praise.png")
	await _settle(_UNTIL_THE_MASTER_SPEAKS_SEC)
	_snap(shot.get_basename() if not shot.is_empty() else "", "-journey.png")
	var journey: Journey = get_tree().current_scene.find_child("Journey", true, false)
	if not journey.visible:
		_fail("the journey to the next world did not begin")


func _wait_for_the_main_menu() -> void:
	var waited := 0.0
	while waited < _UNTIL_THE_END_SEC:
		await get_tree().process_frame
		waited += get_process_delta_time()
		var scene := get_tree().current_scene
		if scene != null and scene.scene_file_path == _MAIN_MENU:
			print("[smoke] the intro ended in the main menu")
			return
	_fail("the intro did not end in the main menu within %d s of the journey" % _UNTIL_THE_END_SEC)


func _player() -> Entity:
	var entity_manager := EntityManager.get_instance()
	return entity_manager.get_controlled_entity() if entity_manager != null else null


func _tile_of(entity: Entity) -> Vector2i:
	var logical := entity.get_logical_position()
	return Vector2i(roundi(logical.x), roundi(logical.z))


func _flat(logical: Vector3) -> Vector2:
	return Vector2(logical.x, logical.z)


## What the screen shows this moment.
func _snap(shots: String, suffix: String) -> void:
	if not shots.is_empty():
		get_viewport().get_texture().get_image().save_png(shots + suffix)
		print("[smoke] saved ", shots + suffix)


func _save_shot(path: String) -> void:
	if path.is_empty():
		return
	await _settle(1.5)
	get_viewport().get_texture().get_image().save_png(path)
	print("[smoke] saved ", path)


## Looks straight down on the whole map from a camera of its own, then hands the view back to the player's.
func _save_overview(path: String) -> void:
	var player_camera := get_viewport().get_camera_3d()
	var overview := Camera3D.new()
	overview.projection = Camera3D.PROJECTION_ORTHOGONAL
	overview.size = _MAP_TILES
	overview.far = 1000.0
	get_tree().current_scene.add_child(overview)
	# Looking down with north at the top of the picture, as on the map sketch.
	overview.global_position = Vector3(_MAP_TILES / 2.0, 130.0, _MAP_TILES / 2.0)
	overview.rotation_degrees = Vector3(-90.0, 0.0, 0.0)
	overview.make_current()

	await _save_shot(path)

	overview.queue_free()
	if player_camera != null:
		player_camera.make_current()


## Looks down the stream from a camera of its own, then hands the view back to the player's.
func _save_pond(path: String) -> void:
	var player_camera := get_viewport().get_camera_3d()
	var view := Camera3D.new()
	get_tree().current_scene.add_child(view)
	view.global_transform = Transform3D(Basis.looking_at(_POND_LOOK_AT - _POND_EYE, Vector3.UP), _POND_EYE)
	view.make_current()

	await _save_shot(path)

	view.queue_free()
	if player_camera != null:
		player_camera.make_current()


func _settle(seconds: float) -> void:
	await get_tree().create_timer(seconds).timeout


func _argument(prefix: String) -> String:
	for argument in OS.get_cmdline_user_args():
		if argument.begins_with(prefix):
			return argument.substr(prefix.length())
	return ""


func _fail(reason: String) -> void:
	_failures.append(reason)
	printerr("[smoke] FAIL ", reason)


func _finish() -> void:
	print("[smoke] %s" % ("passed" if _failures.is_empty() else "failed: %d" % _failures.size()))
	get_tree().quit(0 if _failures.is_empty() else 1)
