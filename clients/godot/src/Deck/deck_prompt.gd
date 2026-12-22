class_name DeckPrompt
extends PanelContainer

## The buttons over the thing the pad has aimed at, and what each would do. A second pill marks loot that is not itself
## aimed at.

const _ABOVE_PIXELS := 14.0
## Over a thing with no mesh of its own, such as a prop's click box, in metres.
const _DEFAULT_HEIGHT := 1.6
const _MOST_HEIGHT := 3.0

@export var a_hint: DeckHint
@export var y_hint: DeckHint
@export var loot_pill: Control
@export var x_hint: DeckHint

var _shown: Node3D = null
var _height := 0.0


func _ready() -> void:
	clear()


func present(targets: DeckTargets, may_cast: bool) -> void:
	_present_loot(targets)

	if not is_instance_valid(targets.aimed):
		_shown = null
		visible = may_cast
		if may_cast:
			a_hint.present(&"a", "DECK_ACTION_CAST_LINE")
			y_hint.hide()
			_place_over(self, _player_position(), _DEFAULT_HEIGHT * 1.5)
		return

	if targets.aimed != _shown:
		_shown = targets.aimed
		_height = _height_of(_shown)
		y_hint.present(&"y", "DECK_ACTION_MORE")
		y_hint.visible = MouseManager.get_instance().has_context_menu_for(_shown)
	# Loot is named by the button that always picks it up, though A does too.
	a_hint.present(&"x" if targets.aimed == targets.loot else &"a", "DECK_ACTION_" + str(DefaultAction.Kind.find_key(targets.action())))
	visible = _place_over(self, _shown.global_position, _height)


func clear() -> void:
	_shown = null
	hide()
	loot_pill.hide()


func _present_loot(targets: DeckTargets) -> void:
	var loot := targets.loot
	if not is_instance_valid(loot) or loot == targets.aimed:
		loot_pill.hide()
		return
	x_hint.present(&"x", "DECK_ACTION_LOOT")
	loot_pill.visible = _place_over(loot_pill, loot.global_position, 0.4)


## False where the camera does not see it.
func _place_over(pill: Control, ground: Vector3, height: float) -> bool:
	var camera := get_viewport().get_camera_3d()
	var top := ground + Vector3.UP * height
	if camera == null or camera.is_position_behind(top):
		return false

	pill.reset_size()
	var room := get_viewport_rect().size - pill.size
	var point := camera.unproject_position(top)
	pill.position = (point - Vector2(pill.size.x / 2.0, pill.size.y + _ABOVE_PIXELS)).clamp(Vector2.ZERO, room).round()
	return true


func _player_position() -> Vector3:
	return EntityManager.get_instance().get_controlled_entity().global_position


func _height_of(object: Node3D) -> float:
	if object is Visual:
		var bounds := VisualBounds.of_meshes(object)
		if bounds.has_volume():
			return clampf(bounds.end.y - object.global_position.y, 0.4, _MOST_HEIGHT)
	return _DEFAULT_HEIGHT
