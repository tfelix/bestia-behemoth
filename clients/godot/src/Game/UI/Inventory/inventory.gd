extends PanelContainer
class_name Inventory

signal inventory_updated()

## Item kinds the bag gained since the last snapshot, as [code]{item: ItemResource, amount: int}[/code].
##
## Separate from [signal inventory_updated], which also fires with no snapshot behind it - on the login
## re-emit and from the local mutators - and so cannot say what changed.
signal items_gained(gains: Array[Dictionary])

## The gold coins the controlled entity carries, each time that number changes.
signal gold_changed(amount: int)

## The player asked to sell [param amount] of an item to the open shop, or 0 to be asked how many.
@warning_ignore("unused_signal")
signal sell_requested(item_id: int, amount: int)

## The player asked to swap goods with one of their own entities from outside this window - the world's
## right-click menu - so the window has to come up.
signal exchange_opened()

## The storage the player opened, such as a chest, closed because they walked away from it.
signal storage_left()

## Which of the player's other own entities stand close enough to the driven one to swap goods with, each time
## that set changes. The party panel offers an exchange on exactly these rows.
signal partners_in_reach_changed(entity_ids: Array[int])

## Gold is carried as coins like any other item; items.yml `gold_coin`, the server's shop currency.
const GOLD_COIN_ITEM_ID := 43

## How close another of the player's own entities has to stand to swap goods with the driven one: the server's
## ExchangeReach. It only counts as gone again past [constant _EXCHANGE_LEAVE_METRES], so a bestia pacing
## at the edge does not make the exchange column flicker.
const _EXCHANGE_REACH_METRES := 5.0
const _EXCHANGE_LEAVE_METRES := 6.0
const _EXCHANGE_REACH_HEIGHT := 3.0
## An open storage, such as a chest, closes once the driven entity is more than two tiles from it. The server opens
## one from further off, so it starts out counting from where it was opened and the limit closes in on two tiles as
## the player comes nearer: see [member _storage_leave_metres].
const _STORAGE_LEAVE_METRES := 2.5
## How far past its nearest approach the player may step before an open storage closes, in metres.
const _STORAGE_LEAVE_SLACK := 0.5
const _REACH_POLL_SECONDS := 0.25
## A grouped card row lists where its first copies were found, not all of a hundred.
const _FOUND_NOTES_SHOWN := 5

const _EXCHANGE_ICON := preload("res://Theme/Icons/arrows-exchange.svg")
## What the exchange column calls an open storage, by the proto's StorageKind.
const _STORAGE_NAMES: Array[String] = ["CHEST", "GUILD_STORAGE"]

var InventoryItem = preload("res://Game/UI/Inventory/InventoryItem/InventoryItem.tscn")
var DropAmountDialogScn = preload("res://Game/UI/Inventory/DropAmountDialog/DropAmountDialog.tscn")
var EssenceSocketDialogScn = preload("res://Game/UI/Inventory/EssenceSocketDialog/EssenceSocketDialog.tscn")
var RepairKitDialogScn = preload("res://Game/UI/Inventory/RepairKitDialog/RepairKitDialog.tscn")
var ChartMergeDialogScn = preload("res://Game/UI/Inventory/ChartMergeDialog/ChartMergeDialog.tscn")

## `M_MERGE_CHARTS` in skills.yml: every master knows it, and no Skills window lists it.
const MERGE_CHARTS_SKILL_ID := 170

## This is only for testing. In reality you will receive the items from the server.
@export var preset_items: Array[InventoryItemResource]
@export var selected_entity_id: int

## Assigned at runtime by Game/UI/ui.gd - both live inside WidgetWindows that only instantiate
## their content in _ready(), so neither can be reached through an editor-wired NodePath.
var equipment: Equipment = null
var equipment_window: WidgetWindow = null

@onready var _search: LineEdit = %Search
@onready var _sort: OptionButton = %Sort
@onready var _usable_grid: GridContainer = %UsableGrid
@onready var _equip_grid: GridContainer = %EquipGrid
@onready var _etc_grid: GridContainer = %EtcGrid
@onready var _tabs: TabContainer = %ItemTabs
@onready var _partner_strip: HBoxContainer = %PartnerStrip
@onready var _exchange: ExchangeColumn = %ExchangeColumn
@onready var _detail: ItemDetailColumn = %ItemDetailColumn

var _items: Dictionary[int, Array]

## The orders the sort menu offers, as [code]{label, before: Callable(a, b) -> bool}[/code] over held
## [InventoryItemResource]s, in menu order. A list rather than an enum so another window can add its own.
var _sort_keys: Array[Dictionary] = []

## While a shop is open: what its merchant pays for one of each item they buy, and how many of each the
## basket already holds. Held-back units are not drawn, so they cannot be sold twice or used meanwhile.
var _trading := false
var _sell_prices: Dictionary[int, int] = {}
var _held_back: Dictionary[int, int] = {}
var _reported_gold := 0

## Carry limit per owned entity, as the server last sent it. Only the limit is read: the load is summed off
## the bag itself, which is always the newer of the two.
var _carry_max: Dictionary[int, int]

## The own entity or storage whose bag the exchange column shows, or 0. An own entity is kept while it walks out
## of reach, so the column comes back on its own when it returns.
var _partner_id := 0

## The storage the player last opened, such as a chest, until they walk off or it vanishes; 0 for none. Unlike an
## own entity it does not come back by itself: it has to be clicked again.
var _storage_id := 0
var _storage_slots := 0
var _storage_kind := 0
## How far from the open storage the driven entity may go before it closes: the nearest it has come since opening
## it, plus [constant _STORAGE_LEAVE_SLACK], but never under [constant _STORAGE_LEAVE_METRES].
var _storage_leave_metres := INF

## Which own entities, and the open storage, stand within reach of the driven one, with the hysteresis the
## constants describe.
var _in_reach: Dictionary[int, bool]
var _reach_poll := 0.0

## Something changed while the window was closed; it is drawn when the window opens.
var _is_outdated := false

func _ready() -> void:
	# How the world's right-click menu, built long after this window, finds it.
	add_to_group("inventory")
	_tabs.set_tab_title(0, "INVENTORY_TAB_USABLE")
	_tabs.set_tab_title(1, "INVENTORY_TAB_EQUIP")
	_tabs.set_tab_title(2, "INVENTORY_TAB_ETC")
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	ConnectionManager.on(StorageOpenedSMSG).connect(_on_storage_opened)
	ConnectionManager.on(OperationError).connect(_on_operation_error)
	# Every change to a bag, and every switch of the controlled entity, already goes out as this signal.
	inventory_updated.connect(_report_gold_change)
	_exchange.item_dropped.connect(_on_dropped_on_partner)
	_exchange.item_requested.connect(_on_partner_row_requested)
	_exchange.close_requested.connect(_on_exchange_close_requested)
	_detail.closed.connect(_mark_shown_row)
	visibility_changed.connect(_catch_up)
	_search.text_changed.connect(func(_text: String) -> void: _render_items())
	_sort.item_selected.connect(func(_index: int) -> void: _render_items())
	_add_sort_key("INVENTORY_SORT_NAME", _by_name)
	_add_sort_key("INVENTORY_SORT_AMOUNT", func(a, b) -> bool: return a.amount > b.amount)
	_add_sort_key("INVENTORY_SORT_WEIGHT", func(a, b) -> bool: return _weight_of(a) > _weight_of(b))

	var entity_manager := EntityManager.get_instance()
	if entity_manager != null:
		entity_manager.controlled_entity_changed.connect(_on_controlled_entity_changed)
		entity_manager.owned_bestias_changed.connect(func(_bestias) -> void: _rebuild_partner_strip())

	# We usually overlook the first inventory update because we did not yet
	# fully load but the server already send it out. So we request it again to be
	# sure.
	if ConnectionManager.is_ready_to_send():
		ItemRequests.get_inventory()

	_render_items()


## The entity the player drives, which is what every read of this inventory is keyed on. On login that is the
## master, and the moment the items the server already sent become reachable at all.
##
## The order is not a race: the UI subtree readies before EntityManager, so `getInventory` goes out before
## `getSelf` and the zone answers in that order. Until this runs, [member selected_entity_id] is 0 and both
## [method held_instances] and [method get_item_count] read an entity nobody has heard of, so they answer
## "carrying nothing" for an inventory that is sitting right there.
##
## Hence the emit, which is not cosmetic: the only inventory push of a login has already been and gone by
## now, so a listener that concluded "nothing carried" from it is never told otherwise for the rest of the
## session. That is what hid the minimap and made M do nothing while a chart sat in the inventory window,
## and what left the shortcut bar reading zero for items in hand.
func _on_controlled_entity_changed(previous_id: int, entity_id: int) -> void:
	selected_entity_id = entity_id
	# Taking control of the partner turns the exchange around rather than ending it.
	if entity_id == _partner_id:
		_partner_id = previous_id
	_render_items()
	_update_reach()
	inventory_updated.emit()


func _on_entity_received(msg: EntitySMSG) -> void:
	if msg is VanishEntitySMSG and msg.EntityId == _storage_id:
		_close_storage()
		_render_partner()
		return

	if msg is CarryCapacityComponentSMSG:
		_carry_max[msg.EntityId] = msg.Max
		if msg.EntityId == _partner_id:
			_render_partner()
		return

	# Skip when it is not adressing our own entity.
	if msg is InventoryComponentSMSG:
		# A bag arriving for the first time is what the player already owns rather than news, so it seeds and
		# says nothing - the same distinction health_bar.gd draws. _items.has() is that flag already; the only
		# thing that could lie to it is add_item creating the key early, and nothing calls add_item.
		var seeded := _items.has(msg.EntityId)

		# Counted here rather than further down because the rebuild clears this very array in place.
		var held_before := _count_by_item(_items.get(msg.EntityId, []))

		var selected_entity_items = _items.get_or_add(msg.EntityId, [])
		selected_entity_items.clear()
		var item_db = ItemDB.get_instance()
		for itemMsg in msg.Items:
			# Get the ItemResource from the database
			var item_resource = item_db.get_item(itemMsg.ItemId)
			if item_resource == null:
				printerr("Inventory: Item with ID %s not found in ItemDB" % [itemMsg.ItemId])
				continue

			# Create an InventoryItemResource
			var inv_item = InventoryItemResource.new()
			inv_item.item = item_resource
			inv_item.amount = itemMsg.Amount
			inv_item.player_item_id = itemMsg.PlayerItemId
			inv_item.unique_id = itemMsg.UniqueId
			inv_item.crafted_by = itemMsg.CraftedBy
			inv_item.crafted_in = itemMsg.CraftedIn
			inv_item.title = itemMsg.Title
			if itemMsg.HasOrigin:
				inv_item.found_note = tr("ITEM_FOUND_BY").format({
					"finder": itemMsg.FoundBy,
					"world": itemMsg.FoundIn,
					"date": Time.get_date_string_from_unix_time(itemMsg.FoundAtUnix),
				})
			inv_item.weight = itemMsg.Weight if itemMsg.HasWeight else item_resource.weight
			inv_item.equipped = itemMsg.Equipped
			inv_item.durability = itemMsg.Durability
			inv_item.max_durability = itemMsg.MaxDurability
			inv_item.slots = itemMsg.Slots
			inv_item.upgrade_level = itemMsg.UpgradeLevel
			inv_item.item_level = itemMsg.ItemLevel
			inv_item.rolled_stats = Array(itemMsg.RolledStats)
			inv_item.essences = Array(itemMsg.Essences)
			inv_item.held_essence = itemMsg.HeldEssence
			inv_item.enchantments = Array(itemMsg.Enchantments)
			selected_entity_items.append(inv_item)
		_render_items()
		if msg.EntityId == _partner_id:
			_render_partner()
		inventory_updated.emit()

		# Gated on the entity the player drives: every owned entity's bag is synced here, and only that one's
		# gains are something the player just did.
		if seeded and msg.EntityId == selected_entity_id:
			_announce_gains(held_before, _count_by_item(selected_entity_items))


## How many of each item kind are held, worn or not.
##
## Worn gear counts. The server keeps it in this same list and only flags it, so leaving it out would make
## taking a piece off read as finding one. [method _render_items] skips it for an unrelated reason - so the
## same physical item cannot be dragged out of two windows.
##
## Summed per kind rather than per instance, which is what makes a second sword - its own row, its own
## [member InventoryItemResource.player_item_id] - come out as one more sword.
func _count_by_item(items: Array) -> Dictionary[int, int]:
	var counts: Dictionary[int, int] = {}
	for inv_item in items:
		var item_id: int = inv_item.item.item_id
		counts[item_id] = counts.get(item_id, 0) + inv_item.amount

	return counts


## Reports what the bag gained between two snapshots.
##
## Gains only: a bag that lost something lost it to the player spending, dropping or trading it, which they
## do not need telling. Equipping changes neither side, since worn items are counted.
func _announce_gains(before: Dictionary[int, int], after: Dictionary[int, int]) -> void:
	var item_db = ItemDB.get_instance()
	var gains: Array[Dictionary] = []

	for item_id in after:
		var gained: int = after[item_id] - before.get(item_id, 0)
		if gained > 0:
			# Certain to resolve: an item the catalogue does not carry never got into the list to be counted.
			gains.append({"item": item_db.get_item(item_id), "amount": gained})

	if not gains.is_empty():
		_show_tab_of(gains.back().item)
		items_gained.emit(gains)


## Turns to the tab [param item] is sorted into, so what just came into the bag is in view.
func _show_tab_of(item: ItemResource) -> void:
	_tabs.current_tab = _tabs.get_tab_idx_from_control(_grid_of(item).get_parent())


func _grid_of(item: ItemResource) -> GridContainer:
	match item.type:
		ItemResource.ItemType.USABLE:
			return _usable_grid
		ItemResource.ItemType.EQUIP, ItemResource.ItemType.AMMO:
			return _equip_grid
	return _etc_grid


## Re-renders from the last known server state. Also connected to Equipment.equipment_updated, since
## putting an item on takes it out of this list without the inventory itself changing.
func refresh() -> void:
	_render_items()


func _catch_up() -> void:
	if _is_outdated and is_visible_in_tree():
		_is_outdated = false
		_render_items()
		_render_partner()


func _render_items() -> void:
	if not is_visible_in_tree():
		_is_outdated = true
		return

	var old_tiles: Dictionary[int, Control] = {}
	for tile in _live_rows():
		if old_tiles.has(tile.player_item_id):
			tile.queue_free()
		else:
			old_tiles[tile.player_item_id] = tile

	# An entity whose bag has not arrived yet shows none, rather than the previous one's.
	if _items.has(selected_entity_id):
		_place_tiles(old_tiles)
	for tile in old_tiles.values():
		tile.queue_free()

	_follow_shown_item()


## Fills the grids. A tile of [param old_tiles] that would look the same is taken out of there and used again.
func _place_tiles(old_tiles: Dictionary[int, Control]) -> void:
	var still_held_back := _held_back.duplicate()
	var rows: Array[Dictionary] = []
	for item in _shown_items():
		var held_back: int = mini(item.amount, still_held_back.get(item.item.item_id, 0))
		still_held_back[item.item.item_id] = still_held_back.get(item.item.item_id, 0) - held_back
		if held_back < item.amount:
			rows.append({"item": item, "amount": item.amount - held_back})

	var card_copies := _card_copies_by_item(rows)
	var placed: Dictionary[GridContainer, int] = {}
	for row in rows:
		var item = row.item
		var copies: Array = card_copies.get(item.item.item_id, [])
		if not copies.is_empty() and copies[0] != item:
			continue

		var shown := _tile_properties(item, row.amount, copies)
		var drawn_from := _by_value(shown)
		var grid := _grid_of(item.item)
		var tile: Control = old_tiles.get(item.player_item_id)
		if tile != null and tile.drawn_from == drawn_from:
			old_tiles.erase(item.player_item_id)
		else:
			tile = InventoryItem.instantiate()
			for property: String in shown:
				tile.set(property, shown[property])
			tile.drawn_from = drawn_from
			tile.inventory = self
			tile.drop_target = self
			tile.move_requested.connect(_on_own_row_requested.bind(tile))
			grid.add_child(tile)
		grid.move_child(tile, placed.get(grid, 0))
		placed[grid] = placed.get(grid, 0) + 1


## What the tile of [param item] is given to show, by the tile's own property names.
func _tile_properties(item: InventoryItemResource, amount: int, copies: Array) -> Dictionary:
	var refusal := ""
	if equipment != null and item.item.type == ItemResource.ItemType.EQUIP:
		refusal = equipment.armor_refusal(item.item, selected_entity_id)

	return {
		"amount": amount,
		"grouped_copies": maxi(copies.size(), 1),
		"trade_price": _sell_prices.get(item.item.item_id, -1) if _trading else -1,
		"item": item.item,
		"unique_id": item.unique_id,
		"player_item_id": item.player_item_id,
		"crafted_by": item.crafted_by,
		"title": item.title,
		"found_note": item.found_note if copies.size() <= 1 else _found_notes(copies),
		"weight": item.weight,
		"crafted_in": item.crafted_in,
		"durability": item.durability,
		"max_durability": item.max_durability,
		"slots": item.slots,
		"upgrade_level": item.upgrade_level,
		"item_level": item.item_level,
		"rolled_stats": item.rolled_stats,
		"essences": item.essences,
		"held_essence": item.held_essence,
		"enchantments": item.enchantments,
		"armor_refusal": refusal,
	}


## [param shown] in a form that compares equal while the tile would look the same: with the values of the objects,
## which every bag from the server brings anew, and with what a tile looks up for itself.
func _by_value(shown: Dictionary) -> Dictionary:
	var values := shown.duplicate()
	var essence_values := func(essence) -> Array: return [essence.BestiaId, essence.Tier] if essence != null else []
	values["rolled_stats"] = shown.rolled_stats.map(func(stat) -> Array: return [stat.Stat, stat.Value])
	values["essences"] = shown.essences.map(essence_values)
	values["held_essence"] = essence_values.call(shown.held_essence)
	values["enchantments"] = shown.enchantments.map(func(enchantment) -> Array:
		return [enchantment.EnchantmentId, enchantment.EndsAtMsec, enchantment.Element, enchantment.Points]
	)
	values["trading"] = _trading
	values["material_axes"] = CraftAxes.of(shown.item.item_id)
	values["locale"] = TranslationServer.get_locale()
	return values


## The copies of each card among [param rows], oldest first. Each copy is its own item, so without this a
## hunter's bag would fill with rows of the same card.
func _card_copies_by_item(rows: Array[Dictionary]) -> Dictionary:
	var by_item := {}
	for row in rows:
		var item = row.item
		if item.item.card_rules_id == 0:
			continue
		if not by_item.has(item.item.item_id):
			by_item[item.item.item_id] = []
		by_item[item.item.item_id].append(item)
	# Ids are handed out in order, so the lowest is the copy found first.
	for copies in by_item.values():
		copies.sort_custom(func(a, b) -> bool: return a.unique_id < b.unique_id)

	return by_item


func _found_notes(copies: Array) -> String:
	var notes: Array[String] = []
	for copy in copies.slice(0, _FOUND_NOTES_SHOWN):
		notes.append(copy.found_note if not copy.found_note.is_empty() else tr("CARD_ALBUM_ORIGIN_UNKNOWN"))
	if copies.size() > _FOUND_NOTES_SHOWN:
		notes.append(tr("CARD_MORE_COPIES").format({"count": copies.size() - _FOUND_NOTES_SHOWN}))

	return "\n".join(notes)


## The held items the grids show: matching the search, in the chosen order.
##
## A worn item is still held (the server keeps it in the same container, only flagged), but showing it here as
## well would let the player drag the same physical item twice.
func _shown_items() -> Array:
	var query := _search.text.strip_edges().to_lower()
	var shown := _items[selected_entity_id].filter(
		func(item) -> bool: return not item.equipped and (query.is_empty() or _name_of_item(item).to_lower().contains(query))
	)

	var key: Dictionary = _sort_keys[_sort.selected] if _sort.selected >= 0 else _sort_keys[0]
	var before: Callable = key.before
	# Ties fall back to the name, so equal piles do not swap places on every redraw.
	shown.sort_custom(func(a, b) -> bool: return before.call(a, b) or (not before.call(b, a) and _by_name(a, b)))

	return shown


func _add_sort_key(label: String, before: Callable) -> void:
	_sort_keys.append({"label": label, "before": before})
	_sort.add_item(tr(label))


func _by_name(a, b) -> bool:
	return _name_of_item(a).naturalnocasecmp_to(_name_of_item(b)) < 0


func _name_of_item(held) -> String:
	return held.title if not held.title.is_empty() else tr(held.item.name_key)


func _weight_of(held) -> int:
	return held.weight * held.amount


# ------------------------------------------------------------------ shop

## Opens the bag to a shop: [param sell_prices] is item id to the merchant's price for one. Items it has no
## price for are drawn faded, and a sort by what the merchant pays becomes available.
func start_trading(sell_prices: Dictionary[int, int]) -> void:
	if not _trading:
		_add_sort_key("INVENTORY_SORT_SHOP_VALUE", func(a, b) -> bool: return _shop_value_of(a) > _shop_value_of(b))
	_trading = true
	_sell_prices = sell_prices
	_render_items()


func stop_trading() -> void:
	if not _trading:
		return

	_trading = false
	_sell_prices = {}
	_held_back = {}
	_remove_sort_key("INVENTORY_SORT_SHOP_VALUE")
	_render_items()


func is_trading() -> bool:
	return _trading


## How many of each item the shop basket is selling, so they are not drawn as still in the bag.
func hold_back(amounts: Dictionary[int, int]) -> void:
	_held_back = amounts
	_render_items()


## What the driven entity carries and can carry. A limit of 0 means it has not arrived yet.
func carried_weight() -> int:
	return _bag_weight(selected_entity_id)


func carry_limit() -> int:
	return _carry_max.get(selected_entity_id, 0)


func _remove_sort_key(label: String) -> void:
	var index := _sort_keys.find_custom(func(key: Dictionary) -> bool: return key.label == label)
	if index < 0:
		return

	var was_selected := _sort.selected == index
	_sort_keys.remove_at(index)
	_sort.remove_item(index)
	if was_selected:
		_sort.select(0)


## Unpriced items sort last: -1 per unit is below any price.
func _shop_value_of(held) -> int:
	return _sell_prices.get(held.item.item_id, -1) * held.amount


## Double-clicking an equipment item while the equipment window is open equips it into the slot the
## item itself declares, and ammo into the quiver, instead of falling through to "use". Returns false when that didn't apply,
## so the caller can do the normal use-item thing.
func try_quick_equip(item: ItemResource, player_item_id: int) -> bool:
	if equipment == null or equipment_window == null or not equipment_window.visible:
		return false
	if item.type == ItemResource.ItemType.AMMO:
		return equipment.add_to_quiver(item.item_id)
	if item.type != ItemResource.ItemType.EQUIP:
		return false

	return equipment.equip_to_own_slot(item.item_id, player_item_id)


# ------------------------------------------------------------------ item detail

## Opens the detail column on [param row], an own row that was clicked. Clicking the row already shown keeps it
## open: the first click of a double-click and the press that starts a drag are clicks too.
func show_detail(row) -> void:
	_detail.show_row(row)
	_mark_shown_row()


## [param row] learned more about its item after it was drawn, like a scroll's spell; the column re-reads it if
## that is the item it shows.
func retell_detail(row) -> void:
	if row.player_item_id == _detail.shown_player_item_id:
		_detail.show_row(row)


## After a re-render the shown item's row may be a new one, which carries the item's new state (wear, upgrades).
## Once the item is no longer held at all - used up, dropped, handed over, or a switch to another entity - the
## column closes. Merely being filtered out by the search does not count: it is still in the bag.
func _follow_shown_item() -> void:
	var shown_id := _detail.shown_player_item_id
	if shown_id == 0:
		return

	var row = _shown_row()
	if row != null:
		_detail.show_row(row)
	elif not _items.get(selected_entity_id, []).any(func(held) -> bool: return held.player_item_id == shown_id and not held.equipped):
		_detail.close()

	_mark_shown_row()


func _shown_row():
	for row in _live_rows():
		if row.player_item_id == _detail.shown_player_item_id:
			return row
	return null


## The rows of the three grids, minus the ones a re-render already queued for deletion.
func _live_rows() -> Array:
	var rows := []
	for grid in [_usable_grid, _equip_grid, _etc_grid]:
		rows.append_array(grid.get_children().filter(func(row) -> bool: return not row.is_queued_for_deletion()))
	return rows


func _mark_shown_row() -> void:
	for row in _live_rows():
		row.set_selected(_detail.shown_player_item_id != 0 and row.player_item_id == _detail.shown_player_item_id)


# ------------------------------------------------------------------ exchange

## True while the exchange column shows another own entity's bag to swap goods with.
func is_exchanging() -> bool:
	return _partner_id != 0 and _in_reach.get(_partner_id, false)


## Opens the exchange with [param entity_id], one of the player's own entities - from the partner strip, or
## from right-clicking it in the world. The same partner again closes it.
func exchange_with(entity_id: int) -> void:
	_partner_id = 0 if entity_id == _partner_id else entity_id
	_update_reach()
	_rebuild_partner_strip()
	_render_partner()


## [method exchange_with], but always opening, and bringing the window up with it.
func open_exchange_with(entity_id: int) -> void:
	if entity_id != _partner_id:
		exchange_with(entity_id)
	exchange_opened.emit()


## Polled while the window is closed too: the party panel shows who is in reach from the same answer.
func _process(delta: float) -> void:
	_reach_poll -= delta
	if _reach_poll > 0.0:
		return

	_reach_poll = _REACH_POLL_SECONDS
	_update_reach()


## Re-reads who stands within reach of the driven entity, and redraws the strip and the column when that changed.
## An own entity out of view counts as out of reach: the client has no position for it.
func _update_reach() -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return

	var driven := entity_manager.get_entity(selected_entity_id)
	var reach: Dictionary[int, bool] = {}
	for entity_id in entity_manager.get_owned_entity_ids():
		if entity_id == selected_entity_id or entity_id == 0:
			continue

		var other := entity_manager.get_entity(entity_id)
		var was_near: bool = _in_reach.get(entity_id, false)
		reach[entity_id] = (
			driven != null and other != null
			and _within_reach(driven.get_logical_position(), other.get_logical_position(), was_near)
		)

	if _storage_id != 0:
		if driven != null and _storage_in_reach(driven.get_logical_position()):
			reach[_storage_id] = true
		else:
			_close_storage()
			storage_left.emit()

	if reach == _in_reach:
		return

	_in_reach = reach
	_rebuild_partner_strip()
	_render_partner()
	partners_in_reach_changed.emit(partners_in_reach())


## The own entities other than the driven one that stand within reach of it, in slot order.
func partners_in_reach() -> Array[int]:
	var near: Array[int] = []
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return near

	for entity_id in entity_manager.get_owned_entity_ids():
		if _in_reach.get(entity_id, false):
			near.append(entity_id)

	return near


func _within_reach(a: Vector3, b: Vector3, was_near: bool) -> bool:
	var limit := _EXCHANGE_LEAVE_METRES if was_near else _EXCHANGE_REACH_METRES

	return Vector2(a.x - b.x, a.z - b.z).length() <= limit and absf(a.y - b.y) <= _EXCHANGE_REACH_HEIGHT


## A storage whose chunk was dropped has no position and counts as out of reach.
func _storage_in_reach(driven_at: Vector3) -> bool:
	var storage_at = _storage_position()
	if storage_at == null:
		return false

	var distance := Vector2(driven_at.x - storage_at.x, driven_at.z - storage_at.z).length()
	_storage_leave_metres = maxf(_STORAGE_LEAVE_METRES, minf(_storage_leave_metres, distance + _STORAGE_LEAVE_SLACK))
	return distance <= _storage_leave_metres and absf(driven_at.y - storage_at.y) <= _EXCHANGE_REACH_HEIGHT


## A chest is a prop; other storages are kept by an entity.
func _storage_position() -> Variant:
	var props: Node3D = ConnectionManager.chunk_stream.StaticEntities if ConnectionManager.chunk_stream != null else null
	var prop_at = props.PositionOf(_storage_id) if props != null else null
	if prop_at != null:
		return prop_at

	var entity_manager := EntityManager.get_instance()
	var keeper := entity_manager.get_entity(_storage_id) if entity_manager != null else null
	if keeper == null:
		return null
	return keeper.get_logical_position()


func _on_storage_opened(msg: StorageOpenedSMSG) -> void:
	_storage_id = msg.EntityId
	_storage_slots = msg.Slots
	_storage_kind = msg.Kind
	_storage_leave_metres = INF
	open_exchange_with(_storage_id)


## A storage is put away; an own entity's bag is only hidden, and its icon in the strip brings it back.
func _on_exchange_close_requested() -> void:
	if _partner_id == _storage_id:
		_close_storage()
	_partner_id = 0
	_rebuild_partner_strip()
	_render_partner()


func _close_storage() -> void:
	if _partner_id == _storage_id:
		_partner_id = 0
	_items.erase(_storage_id)
	_storage_id = 0


## A storage has no weight limit, so a full one is only found out by the server.
func _on_operation_error(msg: OperationError) -> void:
	if msg.CodeName in ["chest_full", "storage_full"] and _partner_id == _storage_id and is_exchanging():
		_exchange.flash_refusal()


## One icon per own entity standing within reach, coloured by its slot and named in its tooltip; none for one
## too far away, so the strip is empty - and hidden - once the player walks off.
func _rebuild_partner_strip() -> void:
	for child in _partner_strip.get_children():
		_partner_strip.remove_child(child)
		child.queue_free()

	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return

	var owned := entity_manager.get_owned_entity_ids()
	for slot in owned.size():
		var entity_id: int = owned[slot]
		if entity_id == selected_entity_id or entity_id == 0 or not _in_reach.get(entity_id, false):
			continue

		var button := Button.new()
		button.icon = _EXCHANGE_ICON
		button.icon_alignment = HORIZONTAL_ALIGNMENT_CENTER
		button.theme_type_variation = &"IconButton"
		OwnedSlots.tint_icon(button, OwnedSlots.color_of(slot))
		button.toggle_mode = true
		button.button_pressed = entity_id == _partner_id
		button.tooltip_text = "%s\n%s" % [tr("EXCHANGE_WITH") % _name_of(entity_id), tr("EXCHANGE_HINT")]
		button.pressed.connect(exchange_with.bind(entity_id))
		_partner_strip.add_child(button)

	_partner_strip.visible = _partner_strip.get_child_count() > 0


func _render_partner() -> void:
	if not is_visible_in_tree():
		_is_outdated = true
		return

	_exchange.visible = is_exchanging()
	if not _exchange.visible:
		return

	_exchange.show_bag(_name_of(_partner_id), _items.get(_partner_id, []), _capacity_of(_partner_id))


func _capacity_of(entity_id: int) -> String:
	if entity_id == _storage_id:
		return tr("STORAGE_SLOTS") % [_items.get(entity_id, []).size(), _storage_slots]

	var limit: int = _carry_max.get(entity_id, 0)
	return tr("EXCHANGE_WEIGHT") % [_bag_weight(entity_id) / 100.0, limit / 100.0] if limit > 0 else ""


func _name_of(entity_id: int) -> String:
	if entity_id == _storage_id:
		return tr(_STORAGE_NAMES[_storage_kind])

	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return "?"

	if entity_id == entity_manager.get_owned_master_entity_id():
		return ConnectionManager.session.selected_master_info.Name if ConnectionManager.session.selected_master_info != null else tr("BESTIA_PARTY_MASTER")

	for bestia in entity_manager.get_owned_bestias():
		if bestia.EntityId == entity_id:
			return OwnedSlots.name_of(bestia)

	return "?"


func _bag_weight(entity_id: int) -> int:
	var total := 0
	for inv_item in _items.get(entity_id, []):
		total += inv_item.amount * inv_item.weight

	return total


## How many of [param wanted] the receiver can still carry. An entity whose limit has not arrived yet is not
## second-guessed: the server checks every move anyway, this only spares the player a refusal.
func _fitting(entity_id: int, unit_weight: int, wanted: int) -> int:
	var limit: int = _carry_max.get(entity_id, 0)
	if limit <= 0 or unit_weight <= 0:
		return wanted

	@warning_ignore("integer_division")
	return clampi((limit - _bag_weight(entity_id)) / unit_weight, 0, wanted)


func _unit_weight(entity_id: int, player_item_id: int, item: ItemResource) -> int:
	for held in _items.get(entity_id, []):
		if held.player_item_id == player_item_id:
			return held.weight

	return item.weight


func _can_drop_data(_at_position: Vector2, data: Variant) -> bool:
	return is_exchanging() and typeof(data) == TYPE_DICTIONARY and data.get("source") == "exchange_partner"


## A partner's item dragged into the inventory comes over. Holding Ctrl on the drop asks how many.
func _drop_data(_at_position: Vector2, data: Variant) -> void:
	var amount: int = 0 if Input.is_key_pressed(KEY_CTRL) else data.get("amount", 0)
	_move(_partner_id, selected_entity_id, data.get("player_item_id", 0), data.get("id"), data.get("amount", 0), amount)


func _on_dropped_on_partner(data: Dictionary) -> void:
	var amount: int = 0 if Input.is_key_pressed(KEY_CTRL) else data.get("amount", 0)
	_move(selected_entity_id, _partner_id, data.get("player_item_id", 0), data.get("id"), data.get("amount", 0), amount)


func _on_own_row_requested(amount: int, row: Control) -> void:
	if is_exchanging():
		_move(selected_entity_id, _partner_id, row.player_item_id, row.item.item_id, row.amount, amount)


func _on_partner_row_requested(row: Control, amount: int) -> void:
	_move(_partner_id, selected_entity_id, row.player_item_id, row.item.item_id, row.amount, amount)


## Sends one move of up to [param amount] of the [param held] in the giver's bag, never more than the receiver
## can carry. [param amount] 0 asks the player first, offering at most what fits.
func _move(from_id: int, to_id: int, player_item_id: int, item_id: int, held: int, amount: int) -> void:
	if not is_exchanging() or held <= 0:
		return

	var item: ItemResource = ItemDB.get_instance().get_item(item_id)
	var fits := _fitting(to_id, _unit_weight(from_id, player_item_id, item), held)
	if fits <= 0:
		_exchange.flash_refusal()
		return

	if amount > 0 or fits == 1:
		ItemRequests.transfer_item(from_id, to_id, player_item_id, mini(maxi(amount, 1), fits))
		return

	var dialog = DropAmountDialogScn.instantiate() as DropAmountDialog
	add_child(dialog)
	dialog.amount_confirmed.connect(
		func(_id: int, picked: int) -> void: ItemRequests.transfer_item(from_id, to_id, player_item_id, picked)
	)
	dialog.confirmed.connect(dialog.queue_free)
	dialog.canceled.connect(dialog.queue_free)
	dialog.open_for(item, fits, tr("EXCHANGE_MOVE_HOW_MANY"))


func is_initialized_for_current_entity() -> bool:
	return _items.has(selected_entity_id)


## Held items that carry per-instance state and are not being worn - what the crafting window offers as a
## target for a repair, an upgrade or a rune slot.
##
## Worn gear is excluded because the server refuses it: you take a piece off to work on it, the same rule the
## item container applies to dropping and consuming. A plain stack is excluded because it has no instance at
## all, so there is nothing per-item to change. A partly burnt torch is excluded because the server refuses
## it too: its wear is burn time, and no craft gives that back.
func held_instances(entity_id: int = selected_entity_id) -> Array:
	if not _items.has(entity_id):
		return []

	return _items[entity_id].filter(
		func(item): return item.unique_id != 0 and not item.equipped and not (item.item != null and item.item.gives_light())
	)


## Held piles and copies that are not worn and not coins: what may be put up for sale.
func sellable_held() -> Array:
	return _items.get(selected_entity_id, []).filter(
		func(item): return not item.equipped and item.item != null and item.item.item_id != GOLD_COIN_ITEM_ID
	)


## What can be put up at an auction: every pile and copy held and not worn, coins aside.
func sellable_piles() -> Array:
	return _items.get(selected_entity_id, []).filter(
		func(held) -> bool: return not held.equipped and held.item != null and held.item.item_id != GOLD_COIN_ITEM_ID
	)


## Asks which held or worn copy the essence in the gem [param gem_player_item_id] goes into, then uses the gem on it.
func ask_to_socket(gem_player_item_id: int) -> void:
	var held: Array = _items.get(selected_entity_id, [])
	var gems := held.filter(func(item) -> bool: return item.player_item_id == gem_player_item_id)
	if gems.is_empty() or gems[0].held_essence == null:
		return

	var dialog = EssenceSocketDialogScn.instantiate() as EssenceSocketDialog
	add_child(dialog)
	dialog.item_picked.connect(_use_on.bind(gem_player_item_id))
	dialog.open_for(gems[0], held.filter(func(item) -> bool: return item.unique_id != 0))


## Asks which held or worn copy the repair kit [param kit_player_item_id] mends, then uses the kit on it.
func ask_to_repair(kit_player_item_id: int) -> void:
	var held: Array = _items.get(selected_entity_id, [])
	var kits := held.filter(func(item) -> bool: return item.player_item_id == kit_player_item_id)
	if kits.is_empty():
		return

	var dialog = RepairKitDialogScn.instantiate() as RepairKitDialog
	add_child(dialog)
	dialog.item_picked.connect(_use_on.bind(kit_player_item_id))
	dialog.open_for(kits[0].item.item_id, held.filter(func(item) -> bool: return item.unique_id != 0), _worn_durability())


## Opens the merge window for the chart [param chart_player_item_id], offering the other charts held.
func ask_to_merge_chart(chart_player_item_id: int) -> void:
	var held: Array = _items.get(selected_entity_id, [])
	var used: Array = held.filter(func(item) -> bool: return item.player_item_id == chart_player_item_id)
	if used.is_empty():
		return

	var chart_item_id: int = used[0].item.item_id
	var others := held.filter(func(item) -> bool:
		return item.item != null and item.item.item_id == chart_item_id and item.unique_id != used[0].unique_id
	)
	var dialog = ChartMergeDialogScn.instantiate() as ChartMergeDialog
	add_child(dialog)
	dialog.merge_picked.connect(_merge_charts)
	dialog.open_for(used[0], others)


func _merge_charts(first_unique_id: int, second_unique_id: int) -> void:
	if not ConnectionManager.is_ready_to_send():
		return
	SkillRequests.activate_skill(
		MERGE_CHARTS_SKILL_ID, 1, Vector3.ZERO, 0, PackedInt64Array([first_unique_id, second_unique_id])
	)


## Durability by unique id of what the shown entity wears.
func _worn_durability() -> Dictionary:
	var entity_manager := EntityManager.get_instance()
	var entity: Entity = entity_manager.get_entity(selected_entity_id) if entity_manager else null
	var by_unique_id := {}
	if entity != null:
		for worn in entity.get_equipment().values():
			by_unique_id[worn.UniqueId] = worn.Durability
	return by_unique_id


func _use_on(target_player_item_id: int, used_player_item_id: int) -> void:
	if not ConnectionManager.is_ready_to_send():
		return

	var args = ScriptArgs.new()
	args.SetInt(ScriptArgKeys.TARGET_ITEM, target_player_item_id)
	ItemRequests.use_item(used_player_item_id, args)


func gold() -> int:
	return _count_by_item(_items.get(selected_entity_id, [])).get(GOLD_COIN_ITEM_ID, 0)


func _report_gold_change() -> void:
	var amount := gold()
	if amount == _reported_gold:
		return

	_reported_gold = amount
	gold_changed.emit(amount)


## The pile or copy of [param item_id] a shortcut uses: the first one held and not worn, or 0 for none.
func first_held(item_id: int) -> int:
	for inv_item in _items.get(selected_entity_id, []):
		if inv_item.item.item_id == item_id and not inv_item.equipped:
			return inv_item.player_item_id

	return 0


## The worn copy of [param item_id], or 0 when none is worn. A tool's shortcut falls back to it.
func first_worn(item_id: int) -> int:
	for inv_item in _items.get(selected_entity_id, []):
		if inv_item.item.item_id == item_id and inv_item.equipped:
			return inv_item.player_item_id

	return 0


## The player item ids of the Bestiarium cards [param entity_id] carries.
func cards_held(entity_id: int) -> Array[int]:
	var cards: Array[int] = []
	for inv_item in _items.get(entity_id, []):
		if not inv_item.equipped and inv_item.item != null and inv_item.item.card_rules_id > 0:
			cards.append(inv_item.player_item_id)

	return cards


func is_worn(player_item_id: int) -> bool:
	for inv_item in _items.get(selected_entity_id, []):
		if inv_item.player_item_id == player_item_id:
			return inv_item.equipped

	return false


## Piles and copies [param entity_id] holds and does not wear, of any of [param item_ids]: what a device can be
## loaded with.
func held_of(entity_id: int, item_ids: Array) -> Array:
	return _items.get(entity_id, []).filter(
		func(held) -> bool: return not held.equipped and held.item != null and item_ids.has(held.item.item_id)
	)


func potions_held() -> int:
	var count := 0
	for inv_item in _items.get(selected_entity_id, []):
		if inv_item.item != null and inv_item.item.is_potion:
			count += inv_item.amount
	return count


## Summed over every pile, since copies made by different crafters do not merge.
func get_item_count(item_id: int) -> int:
	var count := 0
	for inv_item in _items.get(selected_entity_id, []):
		if inv_item.item.item_id == item_id:
			count += inv_item.amount

	return count


func add_item(item_resource: ItemResource, amount: int) -> void:
	var selected_entity_items = _items.get_or_add(selected_entity_id, [])

	# Check if item already exists
	for inv_item in selected_entity_items:
		if inv_item.item.item_id == item_resource.item_id:
			inv_item.amount += amount
			inventory_updated.emit()
			return

	# Add new item
	var new_inv_item = InventoryItemResource.new()
	new_inv_item.item = item_resource
	new_inv_item.amount = amount
	new_inv_item.weight = item_resource.weight
	selected_entity_items.append(new_inv_item)
	inventory_updated.emit()


func remove_item(item_id: int, amount: int) -> bool:
	var selected_entity_items = _items[selected_entity_id]

	if selected_entity_items == null:
		return false

	for inv_item in selected_entity_items:
		if inv_item.item.item_id == item_id:
			if inv_item.amount >= amount:
				inv_item.amount -= amount
				if inv_item.amount <= 0:
					selected_entity_items.erase(inv_item)
				inventory_updated.emit()
				return true
			return false
	return false
