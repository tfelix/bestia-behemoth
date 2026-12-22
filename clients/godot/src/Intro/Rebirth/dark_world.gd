class_name DarkWorld
extends Node3D
## Black in every direction, with the master in a circle of light: where the intro goes when the blade strikes. It
## takes the place of the world for good, as the intro ends in it.

const _WEATHER := preload("res://Game/Environment/environment.gd")

@export var environment: Environment
@export var circle_of_light: SpotLight3D
@export var rift_light: OmniLight3D


## Stands around [param at]. The world is only hidden: it still carries the bodies, and its storm still has to fade out.
func take_over(at: Vector3) -> void:
	global_position = at
	rift_light.visible = false
	get_viewport().get_camera_3d().environment = environment

	for node in get_tree().current_scene.get_children():
		if node is Node3D and node != self:
			node.visible = false

	# Its script shows and hides these on its own, so they are kept from being drawn, and from lighting anything.
	for visual: VisualInstance3D in _WEATHER.get_instance().find_children("*", "VisualInstance3D", true, false):
		visual.layers = 0
		if visual is Light3D:
			visual.light_cull_mask = 0


func shine_on(point: Vector3) -> void:
	circle_of_light.global_position = Vector3(point.x, circle_of_light.global_position.y, point.z)


## The rift stands open again and lights the dark.
func light_the_rift() -> void:
	rift_light.visible = true
