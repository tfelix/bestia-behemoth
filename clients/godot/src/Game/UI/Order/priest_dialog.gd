extends AcceptDialog
class_name PriestDialog

## The priest of the player's own temple. Each button clicks the priest again with an action; the priest answers
## with a fresh offer, which redraws this window. The server checks the purse and the rest every time.

## Mirror net.bestia.zone.faction.temple.PriestScript.
const _BLESS := "bless"
const _FORTIFY := "fortify"
const _BIND := "bind"
const _CLEANSE := "cleanse"
const _HIRE_GUARD := "hire_guard"
const _INSIGHT := "insight"
const _LAST_RITES := "last_rites"
const _STEPS_PER_LEVEL := 5

var _priest_entity_id: int = 0
var _rows: VBoxContainer
var _fortification: Label
var _fortify: Button
var _bind: Button
var _cleanse: Button
var _insight: Button
var _last_rites: Button
var _guards: Label
var _hire_guard: Button


func _ready() -> void:
	title = tr("TEMPLE_PRIEST_TITLE")
	ok_button_text = tr("TEMPLE_PRIEST_CLOSE")
	_rows = VBoxContainer.new()
	add_child(_rows)

	_rows.add_child(_action_button(tr("TEMPLE_PRIEST_BLESS"), _BLESS))
	_insight = _action_button("", _INSIGHT)
	_insight.tooltip_text = tr("STATUS_EFFECT_331")
	_rows.add_child(_insight)
	_last_rites = _action_button("", _LAST_RITES)
	_last_rites.tooltip_text = tr("STATUS_EFFECT_332")
	_rows.add_child(_last_rites)
	_fortification = _text_row()
	_fortify = _action_button(tr("TEMPLE_FORTIFY"), _FORTIFY)
	_rows.add_child(_fortify)
	_bind = _action_button(tr("TEMPLE_PRIEST_BIND"), _BIND)
	_rows.add_child(_bind)
	_cleanse = _action_button("", _CLEANSE)
	_rows.add_child(_cleanse)
	_guards = _text_row()
	_hire_guard = _action_button("", _HIRE_GUARD)
	_rows.add_child(_hire_guard)

	ConnectionManager.temple_priest_offered.connect(_on_offered)


func _on_offered(message: TemplePriestSMSG) -> void:
	_priest_entity_id = message.PriestEntityId
	_show_fortification(message)
	_insight.text = tr("TEMPLE_PRIEST_INSIGHT") % message.InsightCoins
	_last_rites.text = tr("TEMPLE_PRIEST_LAST_RITES") % message.LastRitesCoins
	_bind.disabled = message.BoundHere
	_bind.text = tr("TEMPLE_PRIEST_BOUND") if message.BoundHere else tr("TEMPLE_PRIEST_BIND")
	_cleanse.text = tr("TEMPLE_PRIEST_CLEANSE") % message.CleanseCoins
	_guards.text = tr("TEMPLE_GUARDS_STATE") % [message.Guards, message.GuardCap]
	_hire_guard.text = tr("TEMPLE_GUARDS_HIRE") % message.GuardCoins
	_hire_guard.disabled = message.Guards >= message.GuardCap
	if not visible:
		popup_centered(Vector2i(360, 0))


func _show_fortification(message: TemplePriestSMSG) -> void:
	var maxed := message.FortifyCoins <= 0
	_fortify.disabled = maxed
	if maxed:
		_fortification.text = tr("TEMPLE_FORTIFY_TOP") % message.Level
		_fortify.text = tr("TEMPLE_FORTIFY")
	else:
		_fortification.text = tr("TEMPLE_FORTIFY_STATE") % [message.Level, message.Steps, _STEPS_PER_LEVEL]
		_fortify.text = tr("TEMPLE_FORTIFY_PAY") % message.FortifyCoins


func _text_row() -> Label:
	var label := Label.new()
	label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	label.custom_minimum_size = Vector2(340, 0)
	_rows.add_child(label)
	return label


func _action_button(text: String, action: String) -> Button:
	var button := Button.new()
	button.text = text
	button.pressed.connect(_choose.bind(action))
	return button


func _choose(action: String) -> void:
	var args = ConnectionManager.ScriptArgsCls.new()
	args.SetText(ScriptArgKeys.ACTION, action)
	ConnectionManager.interact_entity(_priest_entity_id, args)
