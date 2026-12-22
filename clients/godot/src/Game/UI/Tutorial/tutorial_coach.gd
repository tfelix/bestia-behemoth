class_name TutorialCoach
extends Control
## Shows tutorial hints one at a time: the card at the side, a ring and a callout on the control the hint is about.
##
## Trigger nodes below it decide when a hint is wanted ([method offer]) and when the player did what it asks
## ([method complete]). A closed hint is remembered in [TutorialProgress] and never offered again.
##
## A master the player never said yes or no for is asked once, before its first hint.

const _GROUP := &"tutorial_coach"

signal target_registered(target_id: StringName, control: Control)

## A non-urgent hint waits this long after the last blow, so it never lands in the middle of a fight.
const _COMBAT_CALM_MSEC := 6000

const _DEFAULT_ICON := preload("res://Theme/Icons/info-circle.svg")

## A key's name in hint text: [code]{key:toggle_character}[/code] reads [code][Alt+T][/code] on a default keyboard.
static var _KEY_PATTERN := RegEx.create_from_string("\\{key:(\\w+)\\}")

@export var hints: Array[TutorialHint] = []

var _hints_by_id: Dictionary[StringName, TutorialHint] = {}
var _targets: Dictionary[StringName, Control] = {}
var _queue: Array[StringName] = []
var _active: TutorialHint = null
var _step := 0
var _calm_at_msec := 0
var _asking := false

@onready var _card: HintCard = %HintCard
@onready var _ring: PulseRing = %PulseRing
@onready var _callout: HintCallout = %HintCallout


## Null outside the game scene.
static func get_instance() -> TutorialCoach:
	var tree := Engine.get_main_loop() as SceneTree
	return tree.get_first_node_in_group(_GROUP) as TutorialCoach if tree != null else null


static func is_on_screen(control: Control) -> bool:
	return is_instance_valid(control) and control.is_visible_in_tree()


## [param control]'s rectangle in the local space of [param canvas_item].
static func rect_in(canvas_item: CanvasItem, control: Control) -> Rect2:
	return canvas_item.get_global_transform().affine_inverse() * control.get_global_rect()


func _enter_tree() -> void:
	add_to_group(_GROUP)


func _ready() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	for hint in hints:
		_hints_by_id[hint.id] = hint
	_card.read_confirmed.connect(_on_card_read)
	_card.dismissed.connect(_on_card_dismissed)
	_card.answered.connect(_on_asked)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	set_process(false)

	for child in get_children():
		if child is TutorialTriggers:
			child.start(self)


## A control a hint step may point at, under a name the hint resources use.
func register_target(target_id: StringName, control: Control) -> void:
	_targets[target_id] = control
	target_registered.emit(target_id, control)
	if _active != null and _active.target_of(_step) == target_id:
		_present()


func offer(hint_id: StringName) -> void:
	if not _hints_by_id.has(hint_id):
		push_warning("TutorialCoach: no hint '%s'" % hint_id)
		return
	if hint_id in _queue or is_active(hint_id):
		return
	_queue.append(hint_id)
	_show_next()


## Moves the shown hint on to its next step, or closes it after its last.
func advance(hint_id: StringName) -> void:
	if not is_active(hint_id):
		return
	_step += 1
	if _step < _active.step_count():
		_present()
	else:
		complete(hint_id)


## The player did what the hint asks. Also closes a hint that is still waiting in the queue.
func complete(hint_id: StringName) -> void:
	_queue.erase(hint_id)
	if _knows_player():
		TutorialProgress.close(_account_key(), _master_key(), hint_id)
	if is_active(hint_id):
		_hide_active()
		_show_next()


func is_active(hint_id: StringName) -> bool:
	return _active != null and _active.id == hint_id


## Which step of [param hint_id] is on screen, or -1.
func step_of(hint_id: StringName) -> int:
	return _step if is_active(hint_id) else -1


func is_closed(hint_id: StringName) -> bool:
	return _knows_player() and TutorialProgress.is_closed(_account_key(), _master_key(), hint_id)


## False until the player has said yes, on the creation screen or when asked.
func hints_enabled() -> bool:
	return _knows_player() and TutorialProgress.is_enabled(_account_key(), _master_key())


func set_hints_enabled(enabled: bool) -> void:
	if not _knows_player():
		return
	TutorialProgress.set_enabled(_account_key(), _master_key(), enabled)
	if not enabled:
		_queue.clear()
		_hide_active()


## Every hint shows again when its moment comes.
func reset_hints() -> void:
	if not _knows_player():
		return
	TutorialProgress.reset(_account_key(), _master_key())
	set_hints_enabled(true)


func _process(_delta: float) -> void:
	if _active != null:
		_advance_once_next_target_shows()
	else:
		_show_next()


func _advance_once_next_target_shows() -> void:
	var next_step := _step + 1
	if next_step < _active.step_count() and is_on_screen(_targets.get(_active.target_of(next_step))):
		advance(_active.id)


func _show_next() -> void:
	if _active != null:
		return
	if _asking or _queue.is_empty():
		set_process(false)
		return
	# Polls until the player is known and nothing else holds the player's attention.
	if not _is_screen_free():
		set_process(true)
		return
	if not TutorialProgress.has_choice(_account_key(), _master_key()) and not _adopt_creation_choice():
		_ask_whether_wanted()
		return
	if not hints_enabled():
		_queue.clear()
		set_process(false)
		return

	_queue = _queue.filter(func(hint_id: StringName) -> bool: return not is_closed(hint_id))
	var next := _next_calm_hint()
	# Polls until the fight is over.
	set_process(next == null and not _queue.is_empty())
	if next == null:
		return

	_queue.erase(next.id)
	_active = next
	_step = 0
	_present()


func _is_screen_free() -> bool:
	return (_knows_player() and not SceneManager.is_loading_screen_up() and not DialogManager.is_showing()
			and not BoosterOpening.is_playing())


func _next_calm_hint() -> TutorialHint:
	var in_calm := Time.get_ticks_msec() >= _calm_at_msec
	for hint_id in _queue:
		var hint := _hints_by_id[hint_id]
		if hint.urgent or in_calm:
			return hint
	return null


## The choice made on the creation screen, for the slot this master was created in.
func _adopt_creation_choice() -> bool:
	var choice = TutorialProgress.take_slot_choice(_account_key(), ConnectionManager.session.selected_master_info.Slot)
	if choice == null:
		return false
	TutorialProgress.set_enabled(_account_key(), _master_key(), choice)
	return true


func _ask_whether_wanted() -> void:
	_asking = true
	_card.ask(tr("TUTORIAL_ASK_TITLE"), tr("TUTORIAL_ASK_TEXT"))


func _on_asked(yes: bool) -> void:
	_asking = false
	_card.hide()
	set_hints_enabled(yes)
	_show_next()


func _present() -> void:
	_card.present(tr(_active.title_key()), _with_keys(tr(DeckIcons.key_for(_active.text_key(_step)))), _icon_of(_active), _step,
			_active.step_count(), _active.closes_on_read)

	var target: Control = _targets.get(_active.target_of(_step))
	_ring.follow(target)
	_callout.point_at(target, _optional_text(DeckIcons.key_for(_active.callout_key(_step))))
	set_process(_active.advance_when_next_shows)


func _hide_active() -> void:
	_active = null
	set_process(false)
	_card.hide()
	_ring.follow(null)
	_callout.point_at(null, "")


func _on_card_read() -> void:
	if _active != null:
		advance(_active.id)


## The player does not want this one; it is not offered again.
func _on_card_dismissed() -> void:
	if _active != null:
		complete(_active.id)


func _on_entity_received(message: EntitySMSG) -> void:
	var damage := message as DamageEntitySMSG
	if damage == null:
		return
	var entities := EntityManager.get_instance()
	if entities != null and (entities.is_owned_entity_id(damage.EntityId) or entities.is_owned_entity_id(damage.SourceEntityId)):
		_calm_at_msec = Time.get_ticks_msec() + _COMBAT_CALM_MSEC


func _knows_player() -> bool:
	return not _account_key().is_empty() and not _master_key().is_empty()


func _account_key() -> String:
	return ConnectionManager.session.login_account_key()


func _master_key() -> String:
	return ConnectionManager.session.current_master_key()


func _icon_of(hint: TutorialHint) -> Texture2D:
	return hint.icon if hint.icon != null else _DEFAULT_ICON


func _optional_text(key: String) -> String:
	var text := tr(key)
	return "" if text == key else _with_keys(text)


func _with_keys(text: String) -> String:
	var worded := text
	for found in _KEY_PATTERN.search_all(text):
		worded = worded.replace(found.get_string(), "[%s]" % Hotkeys.label_of(found.get_string(1)))
	return DeckIcons.in_text(worded)
