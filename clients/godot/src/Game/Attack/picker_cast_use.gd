class_name PickerCastUse
extends AttackUse

## A skill that asks for a choice before it is aimed: an element, an item from the bag, a listing. A subclass opens
## its picker in [method _open_picker] and hands the choice to [method _picked] as numbers the skill's server script
## knows how to read. Closing the picker without a choice casts nothing.


## The level the wheel may raise the aimed cast to, kept here rather than handed through every subclass's picker.
var _max_level: int = 0


func on_skill_activated(attack: AttackResource, level: int, max_level: int = 0) -> void:
	if SkillCooldowns.remaining_seconds(attack.skill_id) > SkillRequests.QUEUE_SECONDS:
		return
	_max_level = max_level
	_open_picker(attack, level)


@warning_ignore("unused_parameter")
func _open_picker(attack: AttackResource, level: int) -> void:
	push_error("PickerCastUse: %s opens no picker" % attack.name)


## Aims the skill as its target type says, carrying [param args]. A skill that always lands on its caster
## overrides [method _casts_on_self] and is sent at once.
func _picked(attack: AttackResource, level: int, args: PackedInt64Array) -> void:
	if _casts_on_self():
		SkillRequests.activate_skill(attack.skill_id, level, Vector3.ZERO, 0, args)
	else:
		MouseManager.get_instance().enter_skill_targeting(attack, level, null, args, Callable(), _max_level)


func _casts_on_self() -> bool:
	return false


## Opens [param menu] at the mouse; it frees itself once closed.
func _show_menu(menu: PopupMenu) -> void:
	menu.popup_hide.connect(menu.queue_free)

	var tree := Engine.get_main_loop() as SceneTree
	tree.root.add_child(menu)
	menu.popup(Rect2i(Vector2i(tree.root.get_mouse_position()), Vector2i.ZERO))
