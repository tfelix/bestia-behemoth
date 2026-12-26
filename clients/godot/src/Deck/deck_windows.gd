class_name DeckWindows
extends Node

## Which panels are open over the world, in the order they opened, and the question over them. The ones that are always
## there - the HUD - are not among them: the player walks on while they show.

const _PANEL_GROUP := &"world_blocking_ui"
## Covers the whole screen until it is answered, and so lies over panels that open while it waits.
const _QUESTION_GROUP := &"screen_question"

## [param window] is on top now: it just opened, or the question over it was answered. Null if that left none.
signal came_up(window: Control)

var _panels: Array[Control] = []
var _question_id := 0


func refresh() -> void:
	var now := _showing(_PANEL_GROUP).filter(func(panel: Control) -> bool: return not _is_hud(panel))
	_panels.assign(_panels.filter(func(panel: Variant) -> bool: return is_instance_valid(panel) and panel in now))
	var added := now.filter(func(panel: Control) -> bool: return panel not in _panels)
	_panels.append_array(added)

	var asked := question()
	var asked_id := asked.get_instance_id() if asked != null else 0
	var is_other_question := asked_id != _question_id
	_question_id = asked_id
	if is_other_question or (asked == null and not added.is_empty()):
		came_up.emit(_last(all()))


func is_any_open() -> bool:
	return not all().is_empty()


func all() -> Array[Control]:
	var asked := question()
	return _panels if asked == null else _panels + ([asked] as Array[Control])


## The one that waits for an answer, or null.
func question() -> Control:
	return _last(_showing(_QUESTION_GROUP))


## The row of window buttons, or null while it is hidden.
func hud() -> Control:
	return _last(_showing(_PANEL_GROUP).filter(func(panel: Control) -> bool: return panel is MasterProfile))


func is_game_menu_open() -> bool:
	return _panels.any(func(panel: Control) -> bool: return panel.get_parent() is GameMenu)


## Closes the window opened last. False for one that has its own idea of what stepping back means, such as a dialog.
func close_top() -> bool:
	var window := _last(all()) as WidgetWindow
	if window == null:
		return false
	window.hide()
	return true


func _showing(group: StringName) -> Array[Control]:
	var there: Array[Control] = []
	for node in get_tree().get_nodes_in_group(group):
		var window := node as Control
		if window != null and window.is_visible_in_tree():
			there.append(window)
	return there


## Null where there is none, which [method Array.back] would log as an error.
func _last(panels: Array) -> Control:
	return null if panels.is_empty() else panels.back()


func _is_hud(panel: Control) -> bool:
	return panel is MasterProfile or panel is BestiaParty or panel is Chat or panel is Minimap or panel is Shortcuts \
			or panel is InvitationTray or (panel is Button and panel.get_parent() is BugReport)
