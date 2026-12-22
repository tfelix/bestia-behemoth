extends FadingBanner
## The name of the settlement the player just walked into, large across the upper screen for a few seconds.
##
## Reads the master's PlaceComponentSMSG, as location_panel.gd does. A step into a settlement, or from one into
## another, shows the banner. The first place after login only says where the player already is, and a town that
## grows around them keeps its name, so neither shows it.

@onready var _title: Label = %Title
@onready var _subtitle: Label = %Subtitle

var _master_entity_id: int = 0

## The settlement the player stands in, "" outside any. Null until the first place after login is known.
var _settlement = null


func _ready() -> void:
	super()
	ConnectionManager.on(SelfSMSG).connect(_on_self_received)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)


func _on_self_received(msg: SelfSMSG) -> void:
	_master_entity_id = msg.MasterEntityId
	_settlement = null

	var entity_manager := EntityManager.get_instance()
	var entity: Entity = entity_manager.get_entity(_master_entity_id) if entity_manager else null
	if entity != null and entity.get_place() != null:
		_settlement = _settlement_of(entity.get_place())


func _on_entity_received(msg: EntitySMSG) -> void:
	if msg.EntityId != _master_entity_id or not msg is PlaceComponentSMSG:
		return

	var settlement := _settlement_of(msg)
	var is_first_place: bool = _settlement == null
	var is_new_settlement: bool = settlement != _settlement
	_settlement = settlement

	if not is_first_place and is_new_settlement and settlement != "":
		announce(settlement)


func announce(settlement_name: String) -> void:
	_title.text = settlement_name
	_subtitle.text = tr("TOWN_BANNER_ENTERING")
	appear()


func _settlement_of(place: PlaceComponentSMSG) -> String:
	return place.Name if place.InSettlement else ""
