extends FadingBanner
## The level the player's master has just reached. It stands below the town banner, so both can show at once.

@onready var _title: Label = %Title

var _master_entity_id: int = 0

## 0 until the server has sent the level the master logged in with.
var _level: int = 0


func _ready() -> void:
	super()
	ConnectionManager.on(SelfSMSG).connect(_on_self_received)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)


func _on_self_received(msg: SelfSMSG) -> void:
	_master_entity_id = msg.MasterEntityId

	var entity_manager := EntityManager.get_instance()
	var entity: Entity = entity_manager.get_entity(_master_entity_id) if entity_manager else null
	_level = entity.get_level() if entity != null else 0


func _on_entity_received(msg: EntitySMSG) -> void:
	if msg.EntityId != _master_entity_id or not msg is LevelComponentSMSG:
		return

	var is_level_up: bool = _level > 0 and msg.Level > _level
	_level = msg.Level
	if is_level_up:
		announce(_level)


func announce(level: int) -> void:
	_title.text = tr("LEVEL_UP_BANNER_LEVEL") % level
	appear()
