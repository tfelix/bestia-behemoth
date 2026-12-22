class_name DeckWindows
extends Node

## Which panels are open over the world, in the order they opened. The ones that are always there - the HUD - are not
## among them: the player walks on while they show.

const _PANEL_GROUP := &"world_blocking_ui"

signal opened(window: Control)

var _open: Array[Control] = []


func refresh() -> void:
	var now: Array[Control] = []
	for node in get_tree().get_nodes_in_group(_PANEL_GROUP):
		var panel := node as Control
		if panel != null and panel.is_visible_in_tree() and not _is_hud(panel):
			now.append(panel)
	var question := Notices.open_question()
	if question != null:
		now.append(question)

	_open.assign(_open.filter(func(panel: Variant) -> bool: return is_instance_valid(panel) and panel in now))
	for panel in now:
		if panel not in _open:
			_open.append(panel)
			opened.emit(panel)


func is_any_open() -> bool:
	return not _open.is_empty()


func all() -> Array[Control]:
	return _open


## The HUD's own panels that show right now, the row of window buttons first.
func hud() -> Control:
	return get_tree().get_nodes_in_group(_PANEL_GROUP).filter(
		func(node: Node) -> bool: return node is MasterProfile and node.is_visible_in_tree()
	).front()


func is_game_menu_open() -> bool:
	return _open.any(func(panel: Control) -> bool: return panel.get_parent() is GameMenu)


## Closes the window opened last. False for one that has its own idea of what stepping back means, such as a dialog.
func close_top() -> bool:
	var window := _open.back() as WidgetWindow
	if window == null:
		return false
	window.hide()
	return true


func _is_hud(panel: Control) -> bool:
	return panel is MasterProfile or panel is BestiaParty or panel is Chat or panel is Minimap or panel is Shortcuts \
			or panel is InvitationTray or (panel is Button and panel.get_parent() is BugReport)
