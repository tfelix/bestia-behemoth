extends ItemUse
class_name ChartUse

## Using a chart opens the merge window, where a second chart is joined with it.
##
## The GDScript half of net.bestia.zone.cartography.chart.MergeCharts.


func on_item_used(_item: ItemResource) -> void:
	var inventory := (Engine.get_main_loop() as SceneTree).get_first_node_in_group("inventory") as Inventory
	if inventory == null:
		printerr("ChartUse: no inventory to pick the second chart from")
		return

	inventory.ask_to_merge_chart(player_item_id)
