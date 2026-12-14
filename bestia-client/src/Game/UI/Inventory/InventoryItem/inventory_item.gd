extends Panel

## Emitted when a trade-offer row is dragged out and dropped on nothing, which is how an offer is taken back.
## Only ever fires while [member drag_source] is "trade_offer".
signal dragged_out()

## Asks to hand this item to the other bag of the inventory window's exchange: [param amount] of it, or 0 to
## ask the player how many. Shift-click and the right-click menu send it; whoever lists the row decides
## whether an exchange is open at all.
signal move_requested(amount: int)

## The bestia egg, whose tooltip also says what it hatches into. Must match items.yml.
const _BESTIA_EGG_ITEM_ID := 129

@export var item: ItemResource
@export var amount: int
## How many copies this row stands for. Cards are one copy each, so the bag shows a species as one row; every
## action still takes [member amount], one copy.
@export var grouped_copies: int = 1

## Which list this row belongs to, and therefore what dragging it means. "inventory_item" is a held item on
## its way somewhere; "trade_offer" is a line already inside a trade window, where dragging out retracts it
## and double-clicking must not use it - it is not in the inventory to be used. "exchange_partner" is held by
## the other entity of an exchange, so only the inventory takes it: dropping, using or wearing it would act on
## the entity the player drives.
@export var drag_source: String = "inventory_item"

## Names this offer line for a retraction. Set only for a "trade_offer" row; two rows of the same template
## are separate offers, so the item id could not tell them apart.
@export var offer_slot_id: int = 0

## Id of the backing item instance, or 0 for a plain stackable pile.
@export var unique_id: int = 0

## What every action on this held item names it by - see [member InventoryItemResource.player_item_id].
@export var player_item_id: int = 0

## Who crafted this pile or copy, and in which world, for the tooltip. Empty for an item nobody crafted.
@export var crafted_by: String = ""
## This copy's own name, like a relic's; empty for an item known only by its kind.
@export var title: String = ""
@export var crafted_in: String = ""
## Where a card copy was found, for the tooltip; empty for every other item.
@export var found_note: String = ""

## What one unit of this copy weighs - see [member InventoryItemResource.weight].
@export var weight: int = 0

## Wear on the backing instance. A [member max_durability] of 0 means this item does not wear at all,
## which is the case for every material, every consumable and any gear nobody gave a number to - so the
## bar stays hidden rather than showing a full one, since "cannot break" and "unbroken" are not the same
## thing to a player deciding what to repair.
@export var durability: int = 0
@export var max_durability: int = 0

## While a shop is open: what its merchant pays for one, or -1 for something they do not buy.
@export var trade_price: int = -1

## Sockets of the backing instance. Shown in the tooltip only; nothing can fill one yet.
@export var slots: int = 0

## How often this copy has been improved. Shown as the familiar [code]+N[/code] after the name.
@export var upgrade_level: int = 0

## This copy's level and rolled [ItemStatValue]s, for the tooltip.
@export var item_level: int = 0
@export var rolled_stats: Array = []

## What fills its sockets and what an essence gem holds, as [code]ItemEssence[/code]s.
var essences: Array = []
var held_essence: Variant = null

## The spells bound to this copy, as [code]HeldItemEnchantment[/code]s.
var enchantments: Array = []

## Assigned by Inventory when this node is instantiated - used for the double-click-to-equip
## shortcut, which has to know whether the equipment window is currently open.
## Untyped on purpose: statically typing this as Inventory forces inventory_item.gd to resolve
## the Inventory class while it's parsed, and Inventory in turn preloads InventoryItem.tscn -
## a load cycle that Godot rejects with a "Busy" parse error.
var inventory = null

## The list this row sits in, which takes drops landing on the row as if they landed beside it. A row would
## otherwise swallow the drop, and a full bag has no gap left to aim for. Untyped for the reason above.
var drop_target = null

## What the tooltip says beyond [ItemDetail]'s text, as BBCode: a scroll's spell, an egg's contents, a shop's
## refusal. Kept apart so the inventory's detail column, which lays out the rest itself, can show just these.
var extra_detail: String = ""

## Why the bag's owner cannot wear this armor, such as "Blob cannot wear heavy armor.", or "" when it can. A
## refused row is drawn dimmed and says why.
var armor_refusal: String = ""

var _is_dragging_self: bool = false

## The panel style as authored, which [method set_selected] puts back.
var _unselected_style: StyleBox

@onready var _count: Label = %Count
@onready var _icon: TextureRect = %Icon
@onready var _wear: WearBar = %Wear


func _ready() -> void:
	_unselected_style = get_theme_stylebox("panel")
	_count.text = str(maxi(amount, grouped_copies))
	_icon.texture = item.get_icon()
	_wear.show_wear(durability, max_durability)
	tooltip_text = ItemDetail.as_bbcode(
		item, upgrade_level, durability, max_durability, slots, item_level, rolled_stats, crafted_by, crafted_in, title,
		essences, held_essence, enchantments
	)
	if item.item_id == SpellScrollBook.ITEM_ID and unique_id != 0:
		SpellScrollBook.ask([unique_id], _show_spell)
	if _is_shopping():
		_show_trade_price()
	if not armor_refusal.is_empty():
		modulate = Color(1, 1, 1, 0.35)
		tooltip_text += "\n" + armor_refusal
		_add_extra_detail(armor_refusal)
	if item.item_id == _BESTIA_EGG_ITEM_ID and unique_id != 0:
		mouse_entered.connect(_inspect_egg, CONNECT_ONE_SHOT)


## Asked on the first hover only: what an egg holds is on the server, and most eggs are never looked at.
func _inspect_egg() -> void:
	if not ConnectionManager.is_ready_to_send():
		return
	ConnectionManager.bestia_egg_received.connect(_on_egg_read)
	ConnectionManager.inspect_egg(unique_id)


func _on_egg_read(message: BestiaEggSMSG) -> void:
	if message.Egg == null or message.Egg.UniqueId != unique_id:
		return
	ConnectionManager.bestia_egg_received.disconnect(_on_egg_read)
	var egg := BreedingText.egg_detail(message.Egg)
	tooltip_text += "\n\n" + egg
	_add_extra_detail(egg)


func _add_extra_detail(bbcode: String) -> void:
	extra_detail = bbcode if extra_detail.is_empty() else extra_detail + "\n" + bbcode
	_retell_detail()


## Outlines the row whose item the inventory's detail column shows.
func set_selected(selected: bool) -> void:
	if not selected:
		add_theme_stylebox_override("panel", _unselected_style)
		return

	var style: StyleBoxFlat = _unselected_style.duplicate()
	style.set_border_width_all(2)
	style.border_color = UiStyle.ACCENT
	add_theme_stylebox_override("panel", style)


## The row learned more after it was drawn; the detail column may be showing the old state.
func _retell_detail() -> void:
	if drag_source == "inventory_item" and inventory != null:
		inventory.retell_detail(self)


## Names the attack under the scroll's title, once the server has said which it is.
func _show_spell() -> void:
	var spell := SpellScrollBook.describe(unique_id)
	if spell.is_empty():
		return

	var title_and_rest := tooltip_text.split("\n", true, 1)
	title_and_rest.insert(1, spell)
	tooltip_text = "\n".join(title_and_rest)
	_add_extra_detail(spell)


func _is_shopping() -> bool:
	return drag_source == "inventory_item" and inventory != null and inventory.is_trading()


func _show_trade_price() -> void:
	if trade_price < 0:
		modulate = Color(1, 1, 1, 0.35)
		tooltip_text += "\n" + tr("SHOP_NOT_BOUGHT_HERE")
		_add_extra_detail(tr("SHOP_NOT_BOUGHT_HERE"))
		return

	var badge := PanelContainer.new()
	badge.add_theme_stylebox_override("panel", UiStyle.flat(Color(0, 0, 0, 0.7), 3, 2))
	badge.position = Vector2(2, 2)
	badge.mouse_filter = Control.MOUSE_FILTER_IGNORE
	badge.add_child(AuctionFormat.price(trade_price, 0))
	add_child(badge)


## The text is BBCode from [ItemDetail], so the default Label-based tooltip would render the markup
## literally - swap in a RichTextLabel.
##
## No empty-text guard: an item always has at least a name.
func _make_custom_tooltip(for_text: String) -> Object:
	var label := RichTextLabel.new()
	label.bbcode_enabled = true
	label.fit_content = true
	label.scroll_active = false
	label.custom_minimum_size = Vector2(320, 0)
	label.text = ItemEnchantmentText.with_time_left(for_text)

	var panel := PanelContainer.new()
	panel.add_child(label)
	return panel


func _get_drag_data(_at_position: Vector2) -> Variant:
	var preview: TextureRect = TextureRect.new()
	preview.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	preview.size = Vector2(50, 50)
	preview.pivot_offset = preview.size / 2.0
	preview.rotation_degrees = 10
	set_drag_preview(preview)
	preview.texture = _icon.texture
	_is_dragging_self = true
	return {
		"type": "item",
		"id": item.item_id,
		"unique_id": unique_id,
		"player_item_id": player_item_id,
		"amount": amount,
		"source": drag_source,
		"offer_slot_id": offer_slot_id,
	}


## NOTIFICATION_DRAG_END reaches every control in the viewport, so only the row that started the drag reacts.
## A trade offer dropped on nothing is a retraction - the same "dragged out of its slot means take it out"
## gesture the shortcut bar uses.
func _notification(what: int) -> void:
	if what == NOTIFICATION_DRAG_END and _is_dragging_self:
		_is_dragging_self = false
		if drag_source == "trade_offer" and not get_viewport().gui_is_drag_successful():
			dragged_out.emit()


func _can_drop_data(at_position: Vector2, data: Variant) -> bool:
	return drop_target != null and drop_target._can_drop_data(at_position, data)


func _drop_data(at_position: Vector2, data: Variant) -> void:
	drop_target._drop_data(at_position, data)


func _gui_input(event: InputEvent) -> void:
	if event is InputEventMouseButton:
		if _is_shopping() and trade_price >= 0 and _sells_on(event):
			# Shift asks how many, a double-click sells the whole pile; the shop's basket can still take it back.
			inventory.sell_requested.emit(item.item_id, 0 if event.shift_pressed else amount)
			accept_event()
		elif event.button_index == MOUSE_BUTTON_LEFT and event.pressed and event.shift_pressed:
			if drag_source != "trade_offer":
				move_requested.emit(amount)
			accept_event()
		elif event.button_index == MOUSE_BUTTON_LEFT and event.double_click:
			# With the equipment window open, double clicking a piece of gear puts it on, even beside an open chest.
			if drag_source == "inventory_item" and inventory != null and inventory.try_quick_equip(item, player_item_id):
				return
			# With a chest or a partner's bag open beside it, a double-click carries the whole pile across.
			if _can_move():
				move_requested.emit(amount)
				accept_event()
				return
			# An item sitting in a trade window is not held any more - there is nothing here to wear or eat.
			if drag_source != "inventory_item":
				return
			item.use_item(player_item_id)
		elif event.button_index == MOUSE_BUTTON_LEFT and event.pressed:
			# A plain click reads the item in the inventory's detail column. Only an own held row: the other
			# lists have no column beside them.
			if drag_source == "inventory_item" and inventory != null:
				inventory.show_detail(self)
		elif event.button_index == MOUSE_BUTTON_RIGHT and event.pressed:
			if _can_move():
				_open_move_menu()
				accept_event()


func _sells_on(event: InputEventMouseButton) -> bool:
	return event.button_index == MOUSE_BUTTON_LEFT and event.pressed and (event.shift_pressed or event.double_click)


## A partner's row always sits in an open exchange; an inventory row only while one is open.
func _can_move() -> bool:
	if drag_source == "exchange_partner":
		return true

	return drag_source == "inventory_item" and inventory != null and inventory.is_exchanging()


func _open_move_menu() -> void:
	var menu := PopupMenu.new()
	menu.add_item(tr("EXCHANGE_MOVE_ALL"), 0)
	if amount > 1:
		menu.add_item(tr("EXCHANGE_MOVE_ONE"), 1)
		menu.add_item(tr("EXCHANGE_MOVE_AMOUNT"), 2)
	menu.id_pressed.connect(func(id: int) -> void:
		match id:
			0: move_requested.emit(amount)
			1: move_requested.emit(1)
			2: move_requested.emit(0)
	)
	menu.popup_hide.connect(menu.queue_free)
	add_child(menu)
	menu.popup(Rect2i(Vector2i(get_global_mouse_position()), Vector2i.ZERO))
