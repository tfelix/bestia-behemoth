class_name CardPileBrowser
extends Control

## Shows the cards of a grave or the banished cards over the board, the newest first. A click beside them closes it.

const _CARD_WIDTH := 168

@export var title: Label
@export var row: HFlowContainer
@export var empty_label: Label
@export var close_button: Button


func _ready() -> void:
	close_button.pressed.connect(hide)


## [param rules_ids] has the oldest card first.
func open(heading: String, rules_ids: Array) -> void:
	title.text = "%s (%d)" % [heading, rules_ids.size()]
	for child in row.get_children():
		row.remove_child(child)
		child.queue_free()
	for i in range(rules_ids.size() - 1, -1, -1):
		var face := CardFace.new()
		face.rules_id = rules_ids[i]
		face.width = _CARD_WIDTH
		face.preview_on_hover = true
		row.add_child(face)
	empty_label.visible = rules_ids.is_empty()
	show()


func _gui_input(event: InputEvent) -> void:
	var click := event as InputEventMouseButton
	if click != null and click.pressed:
		accept_event()
		hide()
