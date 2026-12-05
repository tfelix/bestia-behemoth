class_name CopyChartUse
extends PickerCastUse

## Copy Chart asks which held chart to copy before it is cast; the chart goes to the server as the cast's only arg.

## `chart` in items.yml.
const _CHART_ITEM_ID := 20


func _open_picker(attack: AttackResource, level: int) -> void:
	var inventory := (Engine.get_main_loop() as SceneTree).get_first_node_in_group("inventory") as Inventory
	var charts := inventory.held_instances().filter(
		func(held) -> bool: return held.item != null and held.item.item_id == _CHART_ITEM_ID
	) if inventory != null else []

	var menu := PopupMenu.new()
	if charts.is_empty():
		menu.add_item(tr("CHART_COPY_NONE"))
		menu.set_item_disabled(0, true)
	for chart in charts:
		menu.add_item("%s  #%d" % [tr(chart.item.name_key), chart.unique_id])
		menu.set_item_metadata(menu.item_count - 1, chart.unique_id)

	menu.index_pressed.connect(func(index: int) -> void:
		var unique_id = menu.get_item_metadata(index)
		if unique_id != null:
			_picked(attack, level, PackedInt64Array([unique_id]))
	)
	_show_menu(menu)


func _casts_on_self() -> bool:
	return true
