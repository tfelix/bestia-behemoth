class_name SkillRequests

## Skills, spells and status points.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


static func get_skills() -> void:
	var msg = GetSkillsCMSG.new()
	ConnectionManager.send(msg)


## [param args] carries a choice the skill asked for before the cast - an element, an item, a listing. What the
## numbers mean is the skill's own business; the server parses and checks them as user input.
static func activate_skill(
	attack_id: int,
	skill_level: int,
	target_position: Vector3 = Vector3.ZERO,
	target_entity_id: int = 0,
	args := PackedInt64Array()
) -> void:
	var msg = ActivateSkillCMSG.new()
	msg.AttackId = attack_id
	msg.SkillLevel = skill_level
	msg.TargetPosition = target_position
	msg.TargetEntityId = target_entity_id
	msg.Args = args
	ConnectionManager.send(msg)


## Drops a buff from the controlled entity. The server decides whether it is the bearer's to end.
static func cancel_status_effect(effect_id: int) -> void:
	var msg = CancelStatusEffectCMSG.new()
	msg.EffectId = effect_id
	ConnectionManager.send(msg)


## The player's stops in a survey's needle game, one per round, in milliseconds since that round began.
static func send_survey_stops(structure_id: int, stops_ms: PackedInt64Array) -> void:
	var msg = SurveyStopsCMSG.new()
	msg.StructureId = structure_id
	msg.StopsMs = stops_ms
	ConnectionManager.send(msg)


## Spends one or more skill points across one or more skill tree nodes in a single batch.
## [param investments] is an Array of {"attack_id": int, "amount": int} dictionaries.
static func invest_skill_points(investments: Array) -> void:
	var msg = InvestSkillPointCMSG.new()
	var points: Array = []
	for investment in investments:
		points.append({"attack_id": investment["attack_id"], "amount": investment["amount"]})
	msg.InvestedPoints = points
	ConnectionManager.send(msg)


## Spends one or more status points across one or more base status attributes in a single batch.
## [param investments] is an Array of {"attribute": StatusAttribute ordinal, "amount": int}
## dictionaries (see Game/UI/StatusPoints/status_attribute.gd for the ordinal values).
static func invest_status_points(investments: Array) -> void:
	var msg = InvestStatusPointCMSG.new()
	var points: Array = []
	for investment in investments:
		points.append({"attribute": investment["attribute"], "amount": investment["amount"]})
	msg.InvestedPoints = points
	ConnectionManager.send(msg)


## Asks which attack each spell scroll holds. Answered by a SpellScrollsSMSG.
static func request_spell_scrolls(unique_ids: Array[int]) -> void:
	var msg = SpellScrollsCMSG.new()
	msg.UniqueIds.assign(unique_ids)
	ConnectionManager.send(msg)


## Asks what Spell Inscription could copy off the master's bestias. Answered by an InscriptionOptionsSMSG.
static func request_inscription_options() -> void:
	ConnectionManager.send(InscriptionOptionsCMSG.new())


## Asks for the played master's own Spell Bindings. Answered by a SpellBindingsSMSG.
static func request_spell_bindings() -> void:
	ConnectionManager.send(SpellBindingsCMSG.new())
