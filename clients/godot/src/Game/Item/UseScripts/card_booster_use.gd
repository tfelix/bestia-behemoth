extends ItemUse
class_name CardBoosterUse

## Opening a booster is a plain use of the item, which [BoosterOpening] then turns into a show of its cards.


func on_item_used(_item: ItemResource) -> void:
	var opening := BoosterOpening.get_instance()
	if opening != null and ConnectionManager.is_ready_to_send():
		opening.open_pack(player_item_id)
