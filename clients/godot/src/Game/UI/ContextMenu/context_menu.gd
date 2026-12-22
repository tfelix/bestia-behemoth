extends PopupMenu
class_name ContextMenu

## Right-click menu for whatever is under the cursor.
##
## Populated per target rather than holding a fixed list: what you can do to another player is not what you
## can do to a crystal, and an entry that is never applicable is worse than no menu at all. A target that
## offers nothing does not open the menu - see [method open_for].

## Ids, not indices: [signal id_pressed] carries the id, and indices shift as the menu is rebuilt per target.
const _ACTION_TRADE: int = 1
const _ACTION_TALK: int = 2
const _ACTION_EXCHANGE: int = 3
const _ACTION_ATTACK: int = 4
const _ACTION_REPAIR: int = 5
const _ACTION_CARD_CHALLENGE: int = 6

var _target_entity_id: int = 0
var _target_name := ""
var _target: Node3D = null


func _ready() -> void:
	id_pressed.connect(_on_id_pressed)


## Fills the menu with what can be done to [param target] and pops it up.
##
## @return false when there is nothing on offer, in which case nothing is shown.
func open_for(target: Node3D, screen_position: Vector2) -> bool:
	_fill(target)
	if item_count == 0:
		return false

	position = Vector2i(screen_position)
	reset_size()
	popup()

	return true


## Whether [method open_for] would open. Not to be asked while the menu is open: it fills the menu to find out.
func offers_anything(target: Node3D) -> bool:
	_fill(target)
	return item_count > 0


func _fill(target: Node3D) -> void:
	clear()
	_target_entity_id = 0
	_target = target

	# One of the player's own bodies, other than the one they drive: swap goods with it.
	var entity_manager := EntityManager.get_instance()
	var own_id: int = target.get_bestia_entity_id() if target.has_method("get_bestia_entity_id") else 0
	if entity_manager != null and entity_manager.is_owned_entity_id(own_id):
		_target_entity_id = own_id
		add_item(tr("CONTEXT_EXCHANGE_ITEMS"), _ACTION_EXCHANGE)

	elif target is MasterVisual:
		_target_entity_id = target.get_bestia_entity_id()
		_target_name = target.get_master_name()
		add_item(tr("CONTEXT_TRADE_WITH") % _target_name, _ACTION_TRADE)
		add_item(tr("CONTEXT_CARD_CHALLENGE").format({"name": _target_name}), _ACTION_CARD_CHALLENGE)

	# Offered on any creature visual, not just a townsperson: the server answers nothing for a target
	# that cannot talk, so the cost of asking a wolf is a wasted message rather than a wrong menu.
	# Only somebody the server has named can be named here; everything else is still just "Talk to".
	elif target is BestiaVisual:
		_target_entity_id = target.get_bestia_entity_id()
		add_item(_talk_label(_target_entity_id), _ACTION_TALK)
		# Only here: a click talks to a townsperson or a temple's priest, and killing one costs honor, so it has to be
		# meant.
		if _can_attack_speaker(_target_entity_id):
			add_item(tr("CONTEXT_ATTACK"), _ACTION_ATTACK)

	# Anything a player builds and clicks to use, and a standing city sign. The server says no to the rest.
	elif target is PropPicker and target.action == &"use":
		_target_entity_id = target.entity_id
		add_item(tr("CONTEXT_REPAIR"), _ACTION_REPAIR)

	elif target is StructureVisual and not target.is_construction_site():
		_target_entity_id = target.get_structure_entity_id()
		add_item(tr("CONTEXT_REPAIR"), _ACTION_REPAIR)


## A creature a click talks to but a blow can kill: a townsperson, or one like a temple's priest.
func _can_attack_speaker(entity_id: int) -> bool:
	var manager := EntityManager.get_instance()
	var entity := manager.get_entity(entity_id) if manager != null else null
	if entity == null or entity.is_warded() or entity.is_dead():
		return false

	var talks_on_click: bool = _target is Visual and _target.default_click_action == Visual.ClickAction.INTERACT
	return entity.is_townsfolk() or (talks_on_click and not entity.is_non_combatant())


func _talk_label(entity_id: int) -> String:
	var manager := EntityManager.get_instance()
	if manager == null:
		return tr("CONTEXT_TALK")

	var entity := manager.get_entity(entity_id)
	if entity == null:
		return tr("CONTEXT_TALK")

	var display_name := entity.get_display_name()
	if display_name.is_empty():
		return tr("CONTEXT_TALK")

	return tr("CONTEXT_TALK_TO") % display_name


func _on_id_pressed(id: int) -> void:
	match id:
		_ACTION_TRADE:
			if _target_entity_id != 0:
				TradeRequests.request_trade(_target_entity_id)
		_ACTION_TALK:
			if _target_entity_id != 0:
				WorldRequests.interact(_target_entity_id)
		_ACTION_ATTACK:
			if _target_entity_id != 0 and is_instance_valid(_target):
				MovementPilot.get_instance().attack(_target, _target_entity_id)
		_ACTION_REPAIR:
			if _target_entity_id != 0:
				WorldRequests.repair_structure(_target_entity_id)
		_ACTION_CARD_CHALLENGE:
			var challenges := get_tree().get_first_node_in_group(CardChallenges.GROUP) as CardChallenges
			if challenges != null and _target_entity_id != 0:
				challenges.challenge(_target_entity_id, _target_name)
		_ACTION_EXCHANGE:
			var inventory = get_tree().get_first_node_in_group("inventory")
			if inventory != null and _target_entity_id != 0:
				inventory.open_exchange_with(_target_entity_id)
