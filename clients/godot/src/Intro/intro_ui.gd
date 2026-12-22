extends Control
## The intro's small HUD: the game's own windows and hint coach, wired as [code]ui.gd[/code] wires them in the game,
## plus markers that let a hint point at the chest, the apple, Dörthe and a tree in the world.

const _MARKER_SIZE := Vector2(56.0, 56.0)

## A skill of the intro alone, which the server does not know.
const _MANA_ERUPTION: AttackResource = preload("res://Intro/mana_eruption.tres")
const _BAR_APPEARS_SEC := 0.5

@onready var _master_profile: MasterProfile = $TopLeftColumn/MasterProfile
@onready var _inventory_win: WidgetWindow = $InventoryWin
@onready var _equipment_win: WidgetWindow = $EquipmentWin
@onready var _coach: TutorialCoach = $TutorialCoach
@onready var _shortcuts: Shortcuts = $Shortcuts

var _chest_marker := Control.new()
var _apple_marker := Control.new()
var _doerthe_marker := Control.new()
var _tree_marker := Control.new()

var _inventory_opened_by_storage := false


func _ready() -> void:
	var inventory := _inventory_win.get_content() as Inventory
	var equipment := _equipment_win.get_content() as Equipment
	inventory.equipment = equipment
	equipment.inventory = inventory
	inventory.equipment_window = _equipment_win
	equipment.equipment_updated.connect(inventory.refresh)

	# Opening the chest shows it beside the bag, so the bag has to be open too - and goes again with the chest.
	inventory.exchange_opened.connect(_on_exchange_opened)
	inventory.storage_left.connect(func() -> void:
		if _inventory_opened_by_storage:
			_inventory_win.visible = false
	)
	_inventory_win.visibility_changed.connect(func() -> void:
		if not _inventory_win.visible:
			_inventory_opened_by_storage = false
	)
	_master_profile.inventory_win_toggled.connect(func() -> void: _inventory_win.visible = not _inventory_win.visible)
	_master_profile.character_win_toggled.connect(func() -> void: _equipment_win.visible = not _equipment_win.visible)

	for marker: Control in [_chest_marker, _apple_marker, _doerthe_marker, _tree_marker]:
		marker.size = _MARKER_SIZE
		marker.mouse_filter = Control.MOUSE_FILTER_IGNORE
		marker.visible = false
		add_child(marker)

	var targets := _master_profile.tutorial_targets()
	for target_id: StringName in targets:
		_coach.register_target(target_id, targets[target_id])
	_coach.register_target(&"inventory", inventory)
	_coach.register_target(&"inventory_window", _inventory_win)
	_coach.register_target(&"equipment", equipment)
	_coach.register_target(&"intro_chest", _chest_marker)
	_coach.register_target(&"intro_apple", _apple_marker)
	_coach.register_target(&"intro_doerthe", _doerthe_marker)
	_coach.register_target(&"intro_tree", _tree_marker)

	AttackDB.get_instance().add(_MANA_ERUPTION)
	if ConnectionManager.session.intro_connector != null:
		ConnectionManager.session.intro_connector.Cue.connect(_on_cue)

	# The pilot is made by the scene around this one, after its children are ready.
	_connect_pilot.call_deferred()


func _connect_pilot() -> void:
	MovementPilot.get_instance().steering_blocked.connect(func(tile: Vector2i) -> void:
		ConnectionManager.session.intro_connector.WalkInto(tile)
	)


## Nothing but the scene is on screen from the blade on, until the player has something to do again.
func _on_cue(cue_name: String, _at: Vector3) -> void:
	match cue_name:
		"master_beaten":
			for window: Control in [_master_profile, _inventory_win, _equipment_win]:
				window.visible = false
		"eruption_ready":
			_master_profile.visible = true
			_show_mana_eruption()
		"eruption":
			_master_profile.visible = false
			_shortcuts.visible = false


func _show_mana_eruption() -> void:
	_coach.register_target(&"intro_eruption", _shortcuts.put_skill(0, 0, _MANA_ERUPTION.skill_id))
	_shortcuts.modulate.a = 0.0
	_shortcuts.visible = true
	create_tween().tween_property(_shortcuts, "modulate:a", 1.0, _BAR_APPEARS_SEC)


func _process(_delta: float) -> void:
	var intro: RefCounted = ConnectionManager.session.intro_connector
	if intro == null:
		return

	_follow(_chest_marker, _prop_position(intro.ChestEntityId))
	_follow(_tree_marker, _prop_position(intro.HintTreeEntityId))

	var entity_manager := EntityManager.get_instance()
	var apple: Entity = entity_manager.get_entity(intro.AppleEntityId) if entity_manager != null else null
	_follow(_apple_marker, _entity_position(apple))

	var doerthe: Entity = entity_manager.get_entity(intro.DoertheEntityId) if entity_manager != null else null
	_follow(_doerthe_marker, _entity_position(doerthe))
	_make_talkable(doerthe)


func _on_exchange_opened() -> void:
	if not _inventory_win.visible:
		_inventory_win.visible = true
		_inventory_opened_by_storage = true


## Where a prop stands, or null once it is gone, as a felled tree is.
func _prop_position(prop_id: int):
	var props = ConnectionManager.chunk_stream.StaticEntities
	return props.PositionOf(prop_id) if props != null else null


func _entity_position(entity: Entity) -> Variant:
	if entity == null:
		return null
	return entity.global_position


## Dörthe has a master's body, and a click on a master only selects it. Hers starts a talk, as a townsperson's does.
func _make_talkable(entity: Entity) -> void:
	var visual := entity.get_visual() if entity != null else null
	if visual != null:
		visual.default_click_action = Visual.ClickAction.INTERACT


## Keeps a marker over a point of the world, hidden while the point is off screen or gone.
func _follow(marker: Control, world_position) -> void:
	var camera := get_viewport().get_camera_3d()
	if world_position == null or camera == null or camera.is_position_behind(world_position):
		marker.visible = false
		return
	marker.position = camera.unproject_position(world_position) - _MARKER_SIZE / 2.0
	marker.visible = true
