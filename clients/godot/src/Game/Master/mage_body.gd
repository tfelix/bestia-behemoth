class_name MageBody extends MasterBody
## The female body until its own model exists: [MasterParts] on the KayKit Mage's skeleton.

## The Mage's own name for each clip [MasterVisual] and the emotes play. Those not listed here have the same name.
const _MAGE_CLIPS := {
	&"Jog_Fwd": &"Walking_A",
	&"Sword_Attack": &"1H_Melee_Attack_Chop",
	&"Ranged_Bow_Release": &"2H_Ranged_Shoot",
	&"Spell_Simple_Shoot": &"Spellcast_Shoot",
	&"Spell_Simple_Exit": &"Idle",
	&"Death01": &"Death_A",
	&"Cheering": &"Cheer",
	&"Ranged_Magic_Raise": &"Spellcast_Raise",
}

@export var skeleton: Skeleton3D

var _parts := MasterParts.new()


func _ready() -> void:
	skeleton.add_child(_parts)


## The clip names have to be there before the AnimationPlayer enters the tree and starts its autoplay.
func _enter_tree() -> void:
	var library := anim_player.get_animation_library(&"")
	for clip: StringName in _MAGE_CLIPS:
		if not library.has_animation(clip):
			library.add_animation(clip, library.get_animation(_MAGE_CLIPS[clip]))


func show_look(face: int, hair: int, hair_color: Color, skin_color: Color) -> void:
	_parts.show_look(face, hair, hair_color, skin_color)


func wear(parts: Array[String], hide_hair: bool) -> void:
	_parts.wear(parts, hide_hair)


## Its eyes are part of the face mesh and cannot close.
func set_eyes_closed(_closed: bool) -> void:
	pass
