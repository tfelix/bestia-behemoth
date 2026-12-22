class_name SkillCasts
extends RefCounted

## How long the player's casts take, so a cast bar can go up at the key press. The server decides the time - gear and
## buffs shorten it - so the last one it named for a skill and level is the best guess.

## What was asked for last, whose answer names the time.
static var _asked: Dictionary[int, int] = {}
static var _seconds: Dictionary[Vector2i, float] = {}


static func asked(skill_id: int, level: int) -> void:
	_asked[skill_id] = level


static func answered(skill_id: int, seconds: float) -> void:
	if _asked.has(skill_id):
		_seconds[Vector2i(skill_id, _asked[skill_id])] = seconds


## 0 for an instant skill.
static func expected_seconds(skill_id: int, level: int) -> float:
	var attack: AttackResource = AttackDB.get_instance().get_attack(skill_id)
	return _seconds.get(Vector2i(skill_id, level), attack.cast_time if attack != null else 0.0)
