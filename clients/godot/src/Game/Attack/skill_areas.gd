class_name SkillAreas
extends RefCounted

## The ground each skill hits, level by level, as the server last listed it.

static var _levels: Dictionary[int, Array] = {}


## A skill listed twice, learned and lent, keeps the longer of its two lists: they say the same level for level.
static func learn(msg: SkillListSMSG) -> void:
	for entry: SkillListEntry in msg.Skills:
		var known: Array = _levels.get(entry.SkillId, [])
		if not entry.LevelCosts.is_empty() and entry.LevelCosts.size() >= known.size():
			_levels[entry.SkillId] = Array(entry.LevelCosts).map(func(cost: SkillLevelCost) -> SkillArea: return cost.Area)


## Null for a skill that hits no area. One the server lists no levels for is all in the Attack DB.
static func area_of(attack: AttackResource, level: int) -> SkillArea:
	var levels: Array = _levels.get(attack.skill_id, [])
	if not levels.is_empty():
		return levels[clampi(level, 1, levels.size()) - 1]
	if attack.target_type != AttackResource.TARGET_TYPE_AOE_GROUND:
		return null

	var area := SkillArea.new()
	area.Tiles = roundi(attack.aoe_radius)
	return area
