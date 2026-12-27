class_name Journey
extends ColorRect
## The way to the next world: a universe is born, and a wormhole leads through it into the light. The praise passes by
## first, then the master speaks, which is the caller's to play.

@export var narration: Narration
@export var praise: Praise

## The universe is born before anything is to be read.
const _BIRTH_SEC := 5.0
## The light at the end comes up under the last words.
const _ARRIVAL_SEC := 6.0


func _ready() -> void:
	hide()


## Ends when the master is to speak. The journey goes on under it, and is over with [member narration].
func set_out() -> void:
	show()
	var length := _BIRTH_SEC + praise.seconds() + narration.seconds()
	create_tween().tween_property(material, "shader_parameter/elapsed", length, length).from(0.0)
	create_tween().tween_property(material, "shader_parameter/arrival", 1.0, _ARRIVAL_SEC).set_delay(length - _ARRIVAL_SEC)

	await get_tree().create_timer(_BIRTH_SEC).timeout
	await praise.show_all()
