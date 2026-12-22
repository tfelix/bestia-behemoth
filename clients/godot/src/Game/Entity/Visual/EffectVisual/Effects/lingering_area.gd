class_name LingeringArea extends Visual
## Ground a skill keeps hold of. The server owns where it lies, how long it lasts and whom it touches; the
## [VfxScene]s placed below this node only draw it.
##
## The server sends an id and no size, so a skill whose area grows by level has a scene per level.

const _CLOSING_SECONDS := 1.0


func setup_visual(_msg: VisualComponentSMSG) -> void:
	pass


func vanish(msg: VanishEntitySMSG) -> void:
	if msg.IsOutOfSight():
		get_parent().queue_free()
		return

	for child in get_children():
		if child is VfxScene:
			child.stop()
	var closing := create_tween()
	closing.tween_interval(_CLOSING_SECONDS)
	closing.tween_callback(get_parent().queue_free)
