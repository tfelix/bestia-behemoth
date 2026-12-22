class_name DeckHint
extends HBoxContainer

## One button and what it does.

@export var icon: Label
@export var caption: Label


func present(button: StringName, text_key: String) -> void:
	icon.text = DeckIcons.of(button)
	caption.text = tr(text_key)
	show()
