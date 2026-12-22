class_name CardCatalog

## The First Hunt rules cards, read from the catalog the engine's golden test writes. A card is a Dictionary with
## id, name, kind, element, cost ({element: pips}), x, cost_text, text, and attack and health for a Bestia.
##
## Rarity and where a card comes from are not rules, so they come from the card's item instead.

const _PATH := "res://Game/Cards/first_hunt_cards.json"

static var _cards := {}
static var _items: Dictionary[int, ItemResource] = {}


## Empty for an id the catalog does not know.
static func card(rules_id: int) -> Dictionary:
	_load()
	return _cards.get(rules_id, {})


static func all_ids() -> Array:
	_load()
	return _cards.keys()


## COMMON, UNCOMMON, RARE or ULTRA_RARE; empty for a card without an item.
static func rarity(rules_id: int) -> String:
	var item := _item(rules_id)
	return item.card_rarity if item != null else ""


## Whether the wild mobs of a species drop the card, bosses included. No booster holds such a card.
static func is_dropped_by_mobs(rules_id: int) -> bool:
	var item := _item(rules_id)
	return item != null and item.card_species != ""


static func _item(rules_id: int) -> ItemResource:
	if _items.is_empty():
		for item: ItemResource in ItemDB.get_instance().all_items():
			if item.card_rules_id != 0:
				_items[item.card_rules_id] = item
	return _items.get(rules_id)


static func _load() -> void:
	if not _cards.is_empty():
		return
	var parsed = JSON.parse_string(FileAccess.get_file_as_string(_PATH))
	if parsed == null:
		push_error("CardCatalog: cannot read %s" % _PATH)
		return
	for entry in parsed["cards"]:
		_cards[int(entry["id"])] = entry
