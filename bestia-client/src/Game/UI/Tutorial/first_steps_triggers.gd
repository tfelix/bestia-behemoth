extends TutorialTriggers
## The first minutes in the world: the HUD, walking, the first fight, loot, the bag, townsfolk and status effects.

## Far enough that a camera turn or a nudge does not count as having walked.
const _WALKED_METRES := 3.0
const _LOW_HEALTH_SHARE := 0.4
## The weapons that shoot from the quiver.
const _QUIVER_WEAPONS := ["BOW", "CROSSBOW"]

var _move_shown_at := Vector3.INF
## Creatures the master hit, so their death reads as the master's kill.
var _struck: Dictionary[int, bool] = {}
var _potions_held := -1


func _on_start() -> void:
	# All at once: the coach shows them in order and skips whichever this master has closed before.
	coach.offer(&"hud")
	coach.offer(&"move")

	ConnectionManager.entity_received.connect(_on_entity_received)
	ConnectionManager.pickups_received.connect(func(_message) -> void: coach.complete(&"loot"))
	ConnectionManager.conversation_received.connect(func(_message) -> void: coach.complete(&"talk_npc"))
	var mouse := MouseManager.get_instance()
	if mouse != null:
		mouse.entity_selected.connect(_on_entity_selected)


func _on_target_registered(target_id: StringName, control: Control) -> void:
	match target_id:
		&"inventory":
			var inventory := control as Inventory
			inventory.items_gained.connect(func(_gains) -> void: coach.offer(&"inventory"))
			inventory.inventory_updated.connect(_count_potions.bind(inventory))
		&"inventory_window":
			control.visibility_changed.connect(func() -> void:
				if control.visible:
					coach.complete(&"inventory")
			)
		&"equipment":
			(control as Equipment).gear_changed.connect(_on_gear_changed)
		&"buff_list":
			control.child_entered_tree.connect(func(icon: Node) -> void: _on_buff_icon_added.call_deferred(icon))


func _process(_delta: float) -> void:
	if coach == null or not coach.is_active(&"move"):
		_move_shown_at = Vector3.INF
		return
	var master := _master_entity()
	if master == null:
		return
	if _move_shown_at == Vector3.INF:
		_move_shown_at = master.global_position
	elif master.global_position.distance_to(_move_shown_at) >= _WALKED_METRES:
		coach.complete(&"move")


func _on_entity_received(message: EntitySMSG) -> void:
	var entities := EntityManager.get_instance()
	if entities == null:
		return
	var master_id := entities.get_owned_master_entity_id()

	if message is DamageEntitySMSG:
		if message.SourceEntityId == master_id:
			_struck[message.EntityId] = true
			coach.complete(&"first_enemy")
		elif message.EntityId == master_id:
			coach.offer(&"first_enemy")
	elif message is DeadComponentSMSG:
		if not message.Removed and _struck.has(message.EntityId):
			coach.offer(&"loot")
	elif message is HealthComponentSMSG:
		if message.EntityId == master_id and message.Max > 0 and float(message.Current) / message.Max < _LOW_HEALTH_SHARE:
			coach.offer(&"low_hp")


func _on_entity_selected(entity_id: int) -> void:
	var entities := EntityManager.get_instance()
	var entity := entities.get_entity(entity_id) if entities != null else null
	if entity == null:
		return
	if entity.is_non_combatant():
		coach.offer(&"talk_npc")
	elif entities.can_be_harmed(entity):
		coach.offer(&"first_enemy")


func _on_gear_changed(_taken_off: Array[Dictionary], put_on: Array[Dictionary]) -> void:
	for worn in put_on:
		var item := ItemDB.get_instance().get_item(worn["item_id"])
		if item != null and item.weapon_type in _QUIVER_WEAPONS:
			coach.offer(&"bow_quiver")


## A potion stack that shrinks is a potion drunk.
func _count_potions(inventory: Inventory) -> void:
	var entities := EntityManager.get_instance()
	if entities == null or inventory.selected_entity_id != entities.get_owned_master_entity_id():
		return
	var held := inventory.potions_held()
	if _potions_held >= 0 and held < _potions_held:
		coach.complete(&"low_hp")
	_potions_held = held


func _on_buff_icon_added(icon: Node) -> void:
	if not is_instance_valid(icon) or not icon.has_method("is_debuff"):
		return
	var hint_id := &"debuff" if icon.is_debuff() else &"buff"
	coach.register_target(hint_id, icon)
	coach.offer(hint_id)


func _master_entity() -> Node3D:
	var entities := EntityManager.get_instance()
	return entities.get_master_entity() if entities != null else null
