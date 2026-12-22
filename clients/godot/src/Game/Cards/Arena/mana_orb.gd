class_name ManaOrb
extends Node3D

## The mana of one element that a master has not spent yet.

@export var ball: MeshInstance3D
@export var amount_label: Label3D


func set_color(color: Color) -> void:
	var light: StandardMaterial3D = ball.get_active_material(0).duplicate()
	light.albedo_color = color.lightened(0.15)
	light.emission = color
	ball.set_surface_override_material(0, light)


func show_amount(amount: int) -> void:
	amount_label.text = str(amount)
	amount_label.visible = amount > 1
