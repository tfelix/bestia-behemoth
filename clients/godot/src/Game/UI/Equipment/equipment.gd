extends PanelContainer
class_name Equipment

## The equipment window: what the currently active entity wears, one [EquipSlot] per slot.
##
## Which slots exist at all is [b]static content[/b] and deliberately never sent by the server: the
## master has every slot, a bestia only those its species declares in the client's own [BestiaDB].
## The server enforces the identical mask independently, so a slot greyed out here is also a slot
## the server will refuse - this copy only exists to avoid pointless round trips.

signal equipment_updated()

## Gear the driven entity took off and put on since its last snapshot. Whoever moved it: the player, or a skill
## that strips it off them.
signal gear_changed(taken_off: Array[EquippedItem], put_on: Array[EquippedItem])

## The server's Equipment.QUIVER_SIZE.
const QUIVER_SIZE := 5

@onready var _title: Label = %Title
@onready var _slot_nodes: Array = _collect_slot_nodes()
@onready var _quiver_nodes: Array = find_children("*", "Panel", true, false).filter(func(node): return node is QuiverSlot)

## Where the quiver counts come from: the arrows stay in the bag. Set by the UI root.
var inventory: Inventory:
	set(value):
		inventory = value
		inventory.inventory_updated.connect(_render_quiver)

var _master_entity_id: int = 0
var _selected_entity_id: int = 0
## Bestia template id per entity, cached from VisualComponentSMSG so the slot mask survives the
## window being closed when the component arrives.
var _bestia_id_by_entity: Dictionary = {}

## Worn items of the currently shown entity, by EquipmentSlot ordinal. Built directly from the
## live EquipmentComponentSMSG payload (see _on_entity_received) rather than re-read from
## EntityManager's Entity cache on every render: EntityManager updates that cache from the very
## same signal, and since EntityManager node readies after this one (see Game.tscn - UI is an
## earlier sibling than EntityManager, and Godot fires signal listeners in connection order),
## reading through the cache on the live path meant this window always rendered one equip change
## behind. The cache is still used, but only to seed _worn on first show / entity switch, mirroring
## Skills._seed_skill_points_from_cache / BuffList._on_controlled_entity_changed.
var _worn: Dictionary[int, EquippedItem] = {}

## Ammo item ids of the shown entity, in the order they are shot. Seeded and kept like [member _worn].
var _quiver: Array[int] = []

## What each owned entity wore in its last snapshot, as [EquippedItem]s by unique id - kept for every entity
## rather than just the shown one, so taking control of a bestia does not make its gear read as new.
var _last_worn: Dictionary[int, Dictionary] = {}

## The hand taken off to make room for an equip the server has not answered yet. It goes back on if the server
## refuses that equip for another reason, such as the wearer's level.
var _cleared_hand: EquippedItem = null
## The slot and item of that equip, which tell its success apart in the next snapshots.
var _awaited_slot: int = -1
var _awaited_item_id: int = 0
## Past this, a refusal is too late to belong to that equip, and the hand stays off.
var _awaited_until_msec: int = 0
const _AWAIT_EQUIP_MSEC := 5000


func _ready() -> void:
	ConnectionManager.on(SelfSMSG).connect(_on_self_received)
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(OperationError).connect(_on_operation_error)

	var entity_manager := EntityManager.get_instance()
	if entity_manager != null:
		entity_manager.controlled_entity_changed.connect(_on_controlled_entity_changed)

	for slot_node in _slot_nodes:
		slot_node.equip_requested.connect(_on_equip_requested)
		slot_node.unequip_requested.connect(_on_unequip_requested)

	for quiver_node in _quiver_nodes:
		quiver_node.ammo_dropped.connect(_on_ammo_dropped)
		quiver_node.moved.connect(_on_quiver_moved)
		quiver_node.clear_requested.connect(_on_quiver_clear_requested)

	_render()


func _collect_slot_nodes() -> Array:
	var found: Array = []
	for node in find_children("*", "Panel", true, false):
		if node is EquipSlot:
			found.append(node)
	return found


func _on_self_received(msg: SelfSMSG) -> void:
	_master_entity_id = msg.MasterEntityId


## Seeds from whatever the Entity node already has cached (see entity.gd/entity_manager.gd) so
## this is correct immediately, without waiting for the next live EquipmentComponentSMSG -
## mirrors Skills._seed_skill_points_from_cache / BuffList._on_controlled_entity_changed.
func _on_controlled_entity_changed(_previous_id: int, entity_id: int) -> void:
	_selected_entity_id = entity_id
	_seed_worn_from_cache()
	_render()


func _on_entity_received(msg: EntitySMSG) -> void:
	if msg is EquipmentComponentSMSG:
		var worn := EquipmentSlot.by_slot(msg.Items)
		if msg.EntityId == _selected_entity_id:
			_worn = worn
			_settle_cleared_hand(worn)
			_quiver.assign(Array(msg.QuiverItemIds))
			_render()
		_announce_gear_change(msg.EntityId, worn)
		equipment_updated.emit()
	elif msg is VisualComponentSMSG and msg.Kind == VisualKind.BESTIA:
		_bestia_id_by_entity[msg.EntityId] = int(msg.VisualId)
		if msg.EntityId == _selected_entity_id:
			_seed_worn_from_cache()
			_render()


## Seeds _worn from whatever EntityManager already has cached for the now-shown entity - used
## on entity selection change, when there is no live EquipmentComponentSMSG payload at hand.
func _seed_worn_from_cache() -> void:
	var entity_manager := EntityManager.get_instance()
	var entity: Entity = entity_manager.get_entity(_selected_entity_id) if entity_manager else null
	if entity == null:
		_worn = {}
		_quiver = []
		return
	_worn = entity.get_equipment()
	_quiver = entity.get_quiver().duplicate()


## Reports what [param entity_id] took off and put on between its last snapshot and [param worn].
##
## Compared by unique id rather than by slot - the server splits even stackable gear into its own instance to
## wear it, so every worn piece has one. That way a resend finds nothing to say: the server answers a refused
## equip with the unchanged set, and resyncs it whenever the entity is seen afresh. The first snapshot of an
## entity is what it already wore, so it only seeds, the way the inventory's first bag does.
func _announce_gear_change(entity_id: int, worn: Dictionary[int, EquippedItem]) -> void:
	var now: Dictionary[int, EquippedItem] = {}
	for equipped in worn.values():
		now[equipped.UniqueId] = equipped

	var seeded := _last_worn.has(entity_id)
	var before: Dictionary[int, EquippedItem] = {}
	if seeded:
		before = _last_worn[entity_id]
	_last_worn[entity_id] = now

	# Only the driven entity's: that is the one the equipment window works on, so its changes are the ones the
	# player just made.
	if not seeded or entity_id != _selected_entity_id:
		return

	var taken_off := _gear_missing_from(before, now)
	var put_on := _gear_missing_from(now, before)
	if not taken_off.is_empty() or not put_on.is_empty():
		gear_changed.emit(taken_off, put_on)


## The pieces in [param worn] that [param other] lacks.
func _gear_missing_from(worn: Dictionary[int, EquippedItem], other: Dictionary[int, EquippedItem]) -> Array[EquippedItem]:
	var missing: Array[EquippedItem] = []
	for unique_id in worn:
		if not other.has(unique_id):
			missing.append(worn[unique_id])
	return missing


## The slot mask of the currently shown entity. A master physically has every slot (whether it may
## actually wear a given item is a server-side rule); a bestia only what its species declares.
func _available_mask() -> int:
	if _selected_entity_id == _master_entity_id:
		return EquipmentSlot.ALL_MASK

	var bestia_id: int = _bestia_id_by_entity.get(_selected_entity_id, 0)
	if bestia_id == 0:
		return 0

	return BestiaDB.get_instance().get_equip_slots(bestia_id)


## The armor types [param entity_id]'s body carries: every one for the master (its profession is a
## server-side rule), only what its species declares for a bestia.
func _armor_mask(entity_id: int) -> int:
	if entity_id == _master_entity_id:
		return EquipmentSlot.ALL_ARMOR_TYPES

	var bestia_id: int = _bestia_id_by_entity.get(entity_id, 0)
	if bestia_id == 0:
		return 0

	return BestiaDB.get_instance().get_armor_types(bestia_id)


## Why the body of [param entity_id], a bestia, cannot carry [param item]'s armor weight, such as "Blob cannot wear
## heavy armor.", or "" when it can or its species is not known yet. The inventory dims such a row and passes its
## own entity, which need not be the one this window has caught up to. Level, profession and the rest stay the
## server's to judge, and say so when asked.
func armor_refusal(item: ItemResource, entity_id: int) -> String:
	var species := BestiaDB.get_instance().get_bestia(_bestia_id_by_entity.get(entity_id, 0))
	if species == null or entity_id == _master_entity_id or EquipmentSlot.wears_armor_type(species.armor_types, item):
		return ""
	if species == null:
		return ""
	return tr("EQUIP_CANNOT_WEAR_ARMOR_TYPE") % [tr(species.name_key), tr("ITEM_ARMOR_TYPE_%d" % item.armor_type).to_lower()]


## Worn items of the currently shown entity, by EquipmentSlot ordinal.
func _worn_by_slot() -> Dictionary[int, EquippedItem]:
	return _worn


func _render() -> void:
	_render_title()
	_render_quiver()

	var mask := _available_mask()
	var armor_mask := _armor_mask(_selected_entity_id)
	var by_slot := _worn_by_slot()
	var item_db = ItemDB.get_instance()

	for slot_node in _slot_nodes:
		slot_node.set_available(EquipmentSlot.has_slot(mask, slot_node.slot))
		slot_node.armor_mask = armor_mask

		var equipped: EquippedItem = by_slot.get(slot_node.slot)
		if equipped == null:
			slot_node.set_item(null, 0)
			continue

		var item_resource = item_db.get_item(equipped.ItemId)
		if item_resource == null:
			printerr("Equipment: Item with ID %s not found in ItemDB" % [equipped.ItemId])
			slot_node.set_item(null, 0)
			continue

		var detail := ItemDetail.as_bbcode(
			item_resource,
			equipped.UpgradeLevel,
			equipped.Durability,
			equipped.MaxDurability,
			equipped.Slots,
			equipped.ItemLevel,
			equipped.RolledStats,
			equipped.CraftedBy,
			equipped.CraftedIn,
			"",
			equipped.Essences,
			null,
			equipped.Enchantments
		)
		slot_node.set_item(
			item_resource,
			equipped.UniqueId,
			detail,
			equipped.Durability,
			equipped.MaxDurability
		)


## A driven bestia's gear stands beside the master's values, so it carries the bestia's name.
func _render_title() -> void:
	var entity_manager := EntityManager.get_instance()
	var driven := entity_manager.get_owned_bestias().filter(
		func(bestia: BestiaInfo) -> bool: return bestia.EntityId == _selected_entity_id
	) if entity_manager != null else []
	_title.text = tr("EQUIPMENT_TITLE") if driven.is_empty() else OwnedSlots.name_of(driven[0])


func _render_quiver() -> void:
	var item_db = ItemDB.get_instance()
	for quiver_node in _quiver_nodes:
		var item_id: int = _quiver[quiver_node.index] if quiver_node.index < _quiver.size() else 0
		var held := inventory.get_item_count(item_id) if inventory != null and item_id != 0 else 0
		quiver_node.set_ammo(item_db.get_item(item_id) if item_id != 0 else null, held)


## Puts [param item_id] at [param index], moving it there if it is already in the quiver. A full quiver
## pushes its last entry out.
func _on_ammo_dropped(item_id: int, index: int) -> void:
	var changed := _quiver.duplicate()
	changed.erase(item_id)
	changed.insert(mini(index, changed.size()), item_id)
	_send_quiver(changed.slice(0, QUIVER_SIZE))


func _on_quiver_moved(from_index: int, to_index: int) -> void:
	if from_index >= _quiver.size():
		return

	var changed := _quiver.duplicate()
	var item_id: int = changed.pop_at(from_index)
	changed.insert(mini(to_index, changed.size()), item_id)
	_send_quiver(changed)


func _on_quiver_clear_requested(index: int) -> void:
	if index >= _quiver.size():
		return

	var changed := _quiver.duplicate()
	changed.remove_at(index)
	_send_quiver(changed)


## Puts [param item_id] in the first free quiver entry; the inventory's double click. False when the quiver is
## full or already holds it.
func add_to_quiver(item_id: int) -> bool:
	if _quiver.has(item_id) or _quiver.size() >= QUIVER_SIZE:
		return false

	var changed := _quiver.duplicate()
	changed.append(item_id)
	_send_quiver(changed)
	return true


func _send_quiver(item_ids: Array[int]) -> void:
	if ConnectionManager.is_ready_to_send():
		ItemRequests.set_quiver(item_ids)


func _on_equip_requested(item_id: int, player_item_id: int, slot: int) -> void:
	if not ConnectionManager.is_ready_to_send():
		return

	_cleared_hand = null
	var blocking_hand := _hand_in_the_way(ItemDB.get_instance().get_item(item_id), slot)
	if blocking_hand >= 0:
		# The server refuses rather than take off a hand the player did not touch. An account's messages are
		# handled in order, so the equip finds the hand empty.
		_cleared_hand = _worn_by_slot()[blocking_hand]
		_awaited_slot = slot
		_awaited_item_id = item_id
		_awaited_until_msec = Time.get_ticks_msec() + _AWAIT_EQUIP_MSEC
		ItemRequests.unequip_item(blocking_hand)
	ItemRequests.equip_item(player_item_id, slot)


## The equip that made room for itself has gone on, so the hand it cleared stays off.
func _settle_cleared_hand(worn: Dictionary[int, EquippedItem]) -> void:
	if _cleared_hand != null and worn.has(_awaited_slot) and worn[_awaited_slot].ItemId == _awaited_item_id:
		_cleared_hand = null


## The hand to put back on because the server refused the equip it was taken off for, or null. Its unique id names
## it in the bag: no hand gear stacks, so it never folds back into a pile.
func _hand_to_put_back(error: OperationError) -> EquippedItem:
	if _cleared_hand == null or not error.CodeName.begins_with("equip_"):
		return null

	var hand := _cleared_hand
	_cleared_hand = null
	return hand if Time.get_ticks_msec() <= _awaited_until_msec else null


func _on_operation_error(error: OperationError) -> void:
	var hand := _hand_to_put_back(error)
	if hand != null and ConnectionManager.is_ready_to_send():
		ItemRequests.equip_item(hand.UniqueId, hand.Slot)


## The worn hand that leaves no room for [param item] in [param slot], or -1. A two-handed weapon needs the left
## hand empty; anything in the left hand needs the right free of a two-handed weapon. Mirrors
## EquipmentService.wouldOverfillHands.
func _hand_in_the_way(item: ItemResource, slot: int) -> int:
	var worn := _worn_by_slot()
	if slot == EquipmentSlot.Slot.RIGHT_HAND and EquipmentSlot.is_two_handed(item) \
			and worn.has(EquipmentSlot.Slot.LEFT_HAND):
		return EquipmentSlot.Slot.LEFT_HAND

	if slot == EquipmentSlot.Slot.LEFT_HAND and worn.has(EquipmentSlot.Slot.RIGHT_HAND) \
			and EquipmentSlot.is_two_handed(ItemDB.get_instance().get_item(worn[EquipmentSlot.Slot.RIGHT_HAND].ItemId)):
		return EquipmentSlot.Slot.RIGHT_HAND

	return -1


func _on_unequip_requested(slot: int) -> void:
	if ConnectionManager.is_ready_to_send():
		ItemRequests.unequip_item(slot)


func wears_light() -> bool:
	for equipped in _worn_by_slot().values():
		var item := ItemDB.get_instance().get_item(equipped.ItemId)
		if item != null and item.gives_light():
			return true
	return false


func tutorial_targets() -> Dictionary[StringName, Control]:
	return {
		&"equipment_quiver": $MarginContainer/Layout/Quiver,
		&"equipment_light": $MarginContainer/Layout/Columns/Center/LightSource,
	}


## True if [param unique_id] is currently worn by the shown entity - used by [Inventory] so a worn
## item is not also listed as a loose inventory stack.
func is_worn(unique_id: int) -> bool:
	if unique_id == 0:
		return false
	for equipped in _worn_by_slot().values():
		if equipped.UniqueId == unique_id:
			return true
	return false


## Equips [param item_id] into whichever slot the item itself declares. Used by the inventory's
## double-click-to-equip shortcut. Returns false when the item is not equipment at all.
func equip_to_own_slot(item_id: int, player_item_id: int) -> bool:
	var item_resource = ItemDB.get_instance().get_item(item_id)
	if item_resource == null:
		return false

	var slot := EquipmentSlot.from_item_value(item_resource.equip_slot)
	# A second ring goes beside the first rather than replacing it.
	if slot == EquipmentSlot.Slot.ACCESSORY_1 and _worn_by_slot().has(slot) \
			and not _worn_by_slot().has(EquipmentSlot.Slot.ACCESSORY_2):
		slot = EquipmentSlot.Slot.ACCESSORY_2
	if slot < 0 or not EquipmentSlot.has_slot(_available_mask(), slot) \
			or not EquipmentSlot.wears_armor_type(_armor_mask(_selected_entity_id), item_resource):
		return false

	_on_equip_requested(item_id, player_item_id, slot)
	return true
