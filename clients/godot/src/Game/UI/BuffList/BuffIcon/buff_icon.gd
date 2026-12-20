extends VBoxContainer
## A single buff/debuff icon. Ticks its own remaining duration down between server
## updates (the server only re-syncs the buff list when it changes, not every
## tick - see StatusEffects.kt/StatusEffectDurationSystem.kt), and reflects it in DurationLabel
## the way WoW does under its buffs: hours ("2 h") or minutes ("13 min") rounded up, then
## seconds ("42 s") once under a minute, slowly pulsing to warn the buff is about to expire.

const _FADE_MIN_ALPHA: float = 0.3
const _FADE_HALF_PERIOD_SECONDS: float = 0.9
## The server's SATISFIED: a meal's buff, whose amount is the item id of the meal behind it.
const _SATISFIED: int = 311
## The frame's tint for each polarity. The frame is drawn light grey so these come through as they are.
const _FRAME_COLOURS := {
	"BUFF": Color(0.5, 0.85, 0.45),
	"DEBUFF": Color(0.95, 0.35, 0.3),
	"NEUTRAL": Color(0.75, 0.75, 0.75),
}

@onready var _button: TextureButton = %BuffIconButton
@onready var _frame: TextureRect = %Frame
@onready var _duration_label: Label = $DurationLabel

var _remaining_seconds: float = 0.0
var _fade_tween: Tween = null
var _effect_id: int = 0
var _is_debuff: bool = false


func _ready() -> void:
	_button.gui_input.connect(_on_button_input)


func is_debuff() -> bool:
	return _is_debuff


func effect_id() -> int:
	return _effect_id


func setup(entry: StatusEffectListEntry) -> void:
	_effect_id = entry.EffectId
	_is_debuff = entry.Debuff
	var effects := StatusEffectDB.get_instance()
	var icon := effects.get_icon(entry.EffectId)
	_button.texture_normal = icon
	_button.texture_pressed = icon
	# An effect the client does not know yet still gets the server's buff or debuff colour.
	var polarity := effects.get_polarity(entry.EffectId)
	if polarity.is_empty():
		polarity = "DEBUFF" if entry.Debuff else "BUFF"
	_frame.modulate = _FRAME_COLOURS[polarity]
	_button.tooltip_text = _meal_description_of(entry.Amount) if entry.EffectId == _SATISFIED else _description_of(entry.EffectId)
	_remaining_seconds = entry.RemainingSeconds

	# Infinite for an effect held until the server takes it away, such as a ward: there is no clock to show.
	_duration_label.visible = not is_inf(_remaining_seconds)
	if _duration_label.visible:
		_refresh()


func _process(delta: float) -> void:
	if _remaining_seconds <= 0.0 or is_inf(_remaining_seconds):
		return
	_remaining_seconds = maxf(_remaining_seconds - delta, 0.0)
	_refresh()


func _refresh() -> void:
	_duration_label.text = DurationText.short(_remaining_seconds)
	_set_fading(_remaining_seconds <= DurationText.MINUTE_SECONDS)


## A right-click drops a buff, the way a toggle skill's recast does. A debuff is not the player's to end, so the
## click does nothing there; the server checks the same and also refuses buffs that must run their course.
func _on_button_input(event: InputEvent) -> void:
	var click := event as InputEventMouseButton
	if click == null or not click.pressed or click.button_index != MOUSE_BUTTON_RIGHT or _is_debuff:
		return
	accept_event()
	if ConnectionManager.is_ready_to_send():
		SkillRequests.cancel_status_effect(_effect_id)


## Empty for an effect with no description yet, so the icon shows no tooltip rather than a raw key.
func _description_of(effect_id: int) -> String:
	var key := "STATUS_EFFECT_%d" % effect_id
	var text := tr(key)
	return "" if text == key else text


## SATISFIED names its meal, and the meal's description says what it grants. A meal this client does not know falls
## back to the plain effect text.
func _meal_description_of(meal_item_id: int) -> String:
	var meal := ItemDB.get_instance().get_item(meal_item_id)
	if meal == null:
		return _description_of(_SATISFIED)
	return tr("STATUS_EFFECT_311_MEAL") % [tr(meal.name_key), tr(meal.description_key)]


func _set_fading(should_fade: bool) -> void:
	if should_fade == (_fade_tween != null):
		return

	if should_fade:
		_fade_tween = create_tween().set_loops()
		_fade_tween.tween_property(_duration_label, "modulate:a", _FADE_MIN_ALPHA, _FADE_HALF_PERIOD_SECONDS).set_trans(Tween.TRANS_SINE)
		_fade_tween.tween_property(_duration_label, "modulate:a", 1.0, _FADE_HALF_PERIOD_SECONDS).set_trans(Tween.TRANS_SINE)
	else:
		_fade_tween.kill()
		_fade_tween = null
		_duration_label.modulate.a = 1.0
