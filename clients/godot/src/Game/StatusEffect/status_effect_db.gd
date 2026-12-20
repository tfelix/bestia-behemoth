class_name StatusEffectDB

## Loads every [StatusEffectResource] under DB/ once and keys them by effect id - the same singleton +
## directory-scan shape as [EmoteDB].

## Drawn for an effect the client has no resource or no icon for, so a new effect is still visible.
const MISSING_ICON: Texture2D = preload("res://Game/StatusEffect/missing_icon.png")

static var _instance: StatusEffectDB = null
var _effects := {}
const _status_effect_db_dir = "res://Game/StatusEffect/DB/"


static func get_instance() -> StatusEffectDB:
	if _instance == null:
		_instance = StatusEffectDB.new()
		_instance._load_effects()
	return _instance


static func clear_instance() -> void:
	_instance = null


func _load_effects() -> void:
	var dir := DirAccess.open(_status_effect_db_dir)
	if dir:
		dir.list_dir_begin()
		var file_name := dir.get_next()
		while file_name != "":
			if file_name.ends_with(".tres"):
				var effect = load(_status_effect_db_dir + file_name)
				if effect is StatusEffectResource:
					_effects[effect.effect_id] = effect
			file_name = dir.get_next()
		dir.list_dir_end()
	print("StatusEffectDB: Loaded %s status effects" % [_effects.size()])


## The icon of effect [param effect_id], or [constant MISSING_ICON] when the client has none for it.
func get_icon(effect_id: int) -> Texture2D:
	var effect: StatusEffectResource = _effects.get(effect_id, null)
	return effect.icon if effect != null and effect.icon != null else MISSING_ICON


## The polarity of effect [param effect_id] (BUFF, DEBUFF or NEUTRAL), or an empty string when the client does not
## know the effect.
func get_polarity(effect_id: int) -> String:
	var effect: StatusEffectResource = _effects.get(effect_id, null)
	return effect.polarity if effect != null else ""
