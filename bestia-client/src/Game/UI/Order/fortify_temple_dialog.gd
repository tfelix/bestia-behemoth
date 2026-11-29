extends ConfirmationDialog
class_name FortifyTempleDialog

## Asks a member at its Order's temple whether to pay the next step of fortification. Confirming clicks the temple
## again with the "fortify" action; the server checks the purse once more.

## Mirrors net.bestia.zone.faction.temple.TempleInteraction.FORTIFY.
const _FORTIFY := "fortify"
const _STEPS_PER_LEVEL := 5

var _temple_entity_id: int = 0


func _ready() -> void:
	title = tr("TEMPLE_FORTIFY_TITLE")
	ok_button_text = tr("TEMPLE_FORTIFY")
	dialog_autowrap = true
	confirmed.connect(_on_confirmed)
	ConnectionManager.temple_fortify_offered.connect(_on_offered)


func _on_offered(message: TempleFortifyOfferSMSG) -> void:
	_temple_entity_id = message.TempleEntityId
	get_ok_button().disabled = message.Coins <= 0
	if message.Coins <= 0:
		dialog_text = tr("TEMPLE_FORTIFY_TOP") % message.Level
	else:
		dialog_text = tr("TEMPLE_FORTIFY_TEXT") % [message.Level, message.Steps, _STEPS_PER_LEVEL, message.Coins]
	popup_centered(Vector2i(340, 0))


func _on_confirmed() -> void:
	var args = ConnectionManager.ScriptArgsCls.new()
	args.SetText(ScriptArgKeys.ACTION, _FORTIFY)
	ConnectionManager.interact_entity(_temple_entity_id, args)
