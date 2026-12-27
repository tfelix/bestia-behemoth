class_name Praise
extends Control
## What the press and the players say about the game, one quote after the other. Each drifts away like smoke once it has
## been read.

## Keys in [code]dialogs.csv[/code]. Who said it stands under the same key with [constant _BY] behind it.
@export var quotes: Array[String] = []
@export var card: CanvasGroup
@export var card_layout: Control
@export var quote: Label
@export var by: Label

const _BY := "_BY"
const _APPEAR_SEC := 0.6
const _READ_SEC := 2.5
const _DRIFT_AWAY_SEC := 1.7
## It comes a little closer all the while.
const _GROWTH := 1.05


func _ready() -> void:
	hide()
	resized.connect(_fit_the_card)
	_fit_the_card()


func seconds() -> float:
	return quotes.size() * (_APPEAR_SEC + _READ_SEC + _DRIFT_AWAY_SEC)


func show_all() -> void:
	show()
	for key in quotes:
		await _show_quote(key)
	hide()


func _show_quote(key: String) -> void:
	quote.text = key
	by.text = key + _BY
	card.self_modulate.a = 0.0
	card.material.set_shader_parameter("smoke", 0.0)
	card_layout.scale = Vector2.ONE

	create_tween().tween_property(card_layout, "scale", Vector2.ONE * _GROWTH, _APPEAR_SEC + _READ_SEC + _DRIFT_AWAY_SEC)
	var life := create_tween()
	life.tween_property(card, "self_modulate:a", 1.0, _APPEAR_SEC)
	life.tween_interval(_READ_SEC)
	life.tween_property(card.material, "shader_parameter/smoke", 1.0, _DRIFT_AWAY_SEC)
	await life.finished


## A CanvasGroup lays out nothing, so anchors below it have no size to go by.
func _fit_the_card() -> void:
	card_layout.size = size
	card_layout.pivot_offset = size / 2.0
