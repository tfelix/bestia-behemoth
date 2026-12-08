extends Control
## Lists CREDITS.txt as a grid of [CreditEntry] cards, as many columns as the window is wide enough for.

## The card each entry is shown on.
@export var entry_scene: PackedScene
## The narrowest a card may get before the grid drops a column.
@export var min_card_width := 380.0

@onready var _entries: GridContainer = %Entries


func _ready() -> void:
	var text := FileAccess.get_file_as_string("res://CREDITS.txt")
	var entries := _parse_credits(text)
	if entries.is_empty():
		entries.append({"Title": "No credits found."})

	for fields in entries:
		var card := entry_scene.instantiate() as CreditEntry
		_entries.add_child(card)
		card.show_fields(fields)
	%BackButton.grab_focus.call_deferred()


func _unhandled_input(event: InputEvent) -> void:
	if event.is_action_pressed("ui_cancel"):
		_on_back_button_pressed()
		get_viewport().set_input_as_handled()


func _on_back_button_pressed() -> void:
	SceneManager.goto_scene("res://Menu/Main/Main.tscn")


func _fit_columns() -> void:
	var width: float = _entries.get_parent_control().size.x
	_entries.columns = maxi(1, floori((width + 14.0) / (min_card_width + 14.0)))


## Entries are separated by blank lines; each line is "Key: value". A CRLF file is read the same as an LF one.
func _parse_credits(text: String) -> Array[Dictionary]:
	var entries: Array[Dictionary] = []
	var entry := {}

	for raw_line in text.replace("\r", "").split("\n"):
		var line: String = raw_line.strip_edges()
		if line.is_empty():
			if not entry.is_empty():
				entries.append(entry)
				entry = {}
			continue
		var colon := line.find(":")
		if colon > 0:
			entry[line.left(colon).strip_edges()] = line.substr(colon + 1).strip_edges()

	if not entry.is_empty():
		entries.append(entry)
	return entries
