extends ConfirmationDialog
class_name AtonementDialog

## Offers atonement at a Shrine of Atonement: the coins it costs and a list of the bestias strong enough to give up.
## Confirming clicks the shrine again with the "atone" action and the chosen bestia; the server checks everything
## once more.

## Mirrors net.bestia.zone.atonement.AtonementShrineScript.ATONE.
const _ATONE := "atone"

@export var cost_label: Label
@export var bestia_list: ItemList

var _shrine_entity_id: int = 0
var _bestia_ids: Array[int] = []


func _ready() -> void:
	title = tr("ATONEMENT_TITLE")
	ok_button_text = tr("ATONEMENT_CONFIRM")
	confirmed.connect(_on_confirmed)
	bestia_list.item_selected.connect(func(_index: int) -> void: get_ok_button().disabled = false)
	ConnectionManager.atonement_offered.connect(_on_offered)


func _on_offered(message: AtonementOfferSMSG) -> void:
	_shrine_entity_id = message.ShrineEntityId
	_bestia_ids.clear()
	bestia_list.clear()
	for bestia in message.Bestias:
		_bestia_ids.append(bestia.PlayerBestiaId)
		bestia_list.add_item(_label_of(bestia))

	if _bestia_ids.is_empty():
		cost_label.text = tr("ATONEMENT_NO_BESTIA") % [message.Coins, message.BestiaLevel]
	else:
		cost_label.text = tr("ATONEMENT_TEXT") % [message.Coins, message.BestiaLevel]
	get_ok_button().disabled = true
	popup_centered(Vector2i(380, 320))


func _label_of(bestia: AtonementBestiaInfo) -> String:
	var species := BreedingText.species_name(bestia.MobId)
	var name := species if bestia.Name.is_empty() else "%s (%s)" % [bestia.Name, species]
	var where := tr("ATONEMENT_STORED") if bestia.Stored else tr("ATONEMENT_OUT")
	return "%s · %s · %s" % [name, tr("BESTIA_STORAGE_LEVEL") % bestia.Level, where]


func _on_confirmed() -> void:
	var selected := bestia_list.get_selected_items()
	if selected.is_empty():
		return
	var args = ConnectionManager.ScriptArgsCls.new()
	args.SetText(ScriptArgKeys.ACTION, _ATONE)
	args.SetInt(ScriptArgKeys.PLAYER_BESTIA_ID, _bestia_ids[selected[0]])
	ConnectionManager.interact_entity(_shrine_entity_id, args)
