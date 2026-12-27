class_name ArrivalLight
extends CanvasLayer
## The white the journey ends in. It outlives the intro's scene and fades over whatever the player arrives at, with the
## sign-in hidden behind it. A child of SceneManager, as the loading screen is.

## Above the loading screen.
const _LAYER := 129
const _FADE_SEC := 2.0

var _light := ColorRect.new()


func _ready() -> void:
	layer = _LAYER
	_light.set_anchors_preset(Control.PRESET_FULL_RECT)
	_light.color = Color.WHITE
	add_child(_light)
	SceneManager.scene_changed.connect(_fade_over_the_new_scene, CONNECT_ONE_SHOT)


func _fade_over_the_new_scene(_path: String) -> void:
	while SceneManager.is_changing_scene():
		await get_tree().process_frame
	_light.mouse_filter = Control.MOUSE_FILTER_IGNORE
	var fade := create_tween()
	fade.tween_property(_light, "color:a", 0.0, _FADE_SEC)
	await fade.finished
	queue_free()
