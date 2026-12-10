extends ItemUse
class_name CardAlbumUse

## Opening an album asks the server what it holds; the answer opens the album window. The album stays in the bag:
## the GDScript half of net.bestia.zone.cards.CardAlbumScript, which refuses a plain use.


func on_item_used(_item: ItemResource) -> void:
	if ConnectionManager.is_ready_to_send():
		ConnectionManager.open_card_album(player_item_id)
