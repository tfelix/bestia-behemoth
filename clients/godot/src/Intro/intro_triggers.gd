extends TutorialTriggers
## The intro's hints: empty the chest, eat the apple, put the gear on, talk to Dörthe, move the camera, chop firewood, and
## at the end use Mana Eruption.

## IntroBags: the apple, the stone hatchet and the novice dress.
const _APPLE := 1
const _HATCHET := 120
const _DRESS := 1234
const _LOG := 59

## The player has clearly tried the camera once the view is this far from where it was.
const _TURNED := deg_to_rad(15.0)
const _ZOOMED_METRES := 1.5

var _apple_picked_up := false
var _chest_emptied := false
var _apple_eaten := false

var _yaw_before := 0.0
var _metres_before := 0.0
var _has_turned := false
var _has_zoomed := false


func _on_start() -> void:
	set_process(false)
	# Not before the player has read the thought they wake up with: the chest would light up behind it.
	DialogManager.all_dialogs_closed.connect(_offer_first_hints, CONNECT_ONE_SHOT)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(ConversationSMSG).connect(_on_conversation_received)
	ConnectionManager.session.intro_connector.Cue.connect(_on_cue)


func _offer_first_hints() -> void:
	coach.offer(&"intro_chest")
	coach.offer(&"intro_apple")


func _on_cue(cue_name: String, _at: Vector3) -> void:
	match cue_name:
		"way_west":
			coach.offer(&"intro_camera")
			coach.offer(&"intro_chop")
			_watch_the_camera()
		"eruption_ready":
			coach.offer(&"intro_eruption")
		"eruption":
			coach.complete(&"intro_eruption")


func _watch_the_camera() -> void:
	var rig := _camera_rig()
	_yaw_before = rig.rotation.y
	_metres_before = rig.spring_arm.spring_length
	set_process(true)


## Only runs while the camera hint waits for the player to turn the view and to zoom.
func _process(_delta: float) -> void:
	var rig := _camera_rig()
	_has_turned = _has_turned or absf(angle_difference(_yaw_before, rig.rotation.y)) > _TURNED
	_has_zoomed = _has_zoomed or absf(rig.spring_arm.spring_length - _metres_before) > _ZOOMED_METRES
	if _has_turned and _has_zoomed:
		_finish_the_camera_hint()


func _finish_the_camera_hint() -> void:
	set_process(false)
	coach.complete(&"intro_camera")


func _camera_rig() -> CameraRig:
	return EntityManager.get_instance().get_controlled_entity().get_camera_rig() as CameraRig


func _on_entity_received(message: EntitySMSG) -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null or message.EntityId != entity_manager.get_owned_master_entity_id():
		return

	if message is InventoryComponentSMSG:
		_on_master_bag_changed(message)
	elif message is EquipmentComponentSMSG and message.Items.size() >= 2:
		coach.complete(&"intro_equip")


func _on_master_bag_changed(bag: InventoryComponentSMSG) -> void:
	var held := Array(bag.Items).map(func(item) -> int: return item.ItemId)

	if _HATCHET in held and _DRESS in held and not _chest_emptied:
		_chest_emptied = true
		coach.complete(&"intro_chest")
		coach.offer(&"intro_equip")

	if _APPLE in held:
		_apple_picked_up = true
	elif _apple_picked_up and not _apple_eaten:
		_apple_eaten = true
		coach.complete(&"intro_apple")

	# The door opens on these two, and Dörthe waits outside it.
	if _chest_emptied and _apple_eaten:
		coach.offer(&"intro_talk")

	if _LOG in held:
		_finish_the_camera_hint()
		coach.complete(&"intro_chop")


func _on_conversation_received(message) -> void:
	if message.SpeakerEntityId == ConnectionManager.session.intro_connector.DoertheEntityId:
		coach.complete(&"intro_talk")
