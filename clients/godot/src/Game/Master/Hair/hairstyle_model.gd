class_name HairstyleModel extends Resource
## One hairstyle as it is drawn on one body, where it takes the place of the bald scalp.

## Holds one mesh with its own material. It ends at the same cut line as the bald scalp.
@export var model: PackedScene
## Where the hair is shaved short below the cut line, in the body's own UV layout.
@export var shave_mask: Texture2D


func put_on(scalp: MeshInstance3D) -> void:
	var scene := model.instantiate()
	var hair: MeshInstance3D = scene.find_children("*", "MeshInstance3D")[0]
	scalp.mesh = hair.mesh
	scalp.skin = hair.skin
	scene.free()
