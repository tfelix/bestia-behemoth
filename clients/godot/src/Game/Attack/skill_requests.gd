class_name SkillRequests

## Skills, spells and status points.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].

## A skill pressed this shortly before the player may cast again is sent the moment they may.
const QUEUE_SECONDS := 0.35

## Raised with every skill used, so a newer one replaces the one still waiting.
static var _presses := 0


static func get_skills() -> void:
	var msg = GetSkillsCMSG.new()
	ConnectionManager.send(msg)


## [param args] carries a choice the skill asked for before the cast - an element, an item, a listing. What the
## numbers mean is the skill's own business; the server parses and checks them as user input.
##
## Shows the cast at once, a round trip before the server confirms it.
static func activate_skill(
	attack_id: int,
	skill_level: int,
	target_position: Vector3 = Vector3.ZERO,
	target_entity_id: int = 0,
	args := PackedInt64Array()
) -> void:
	_presses += 1
	var press := _presses
	var entity := _controlled_entity()
	var wait := SkillCooldowns.remaining_seconds(attack_id)
	if entity != null:
		wait = maxf(wait, entity.remaining_cast_seconds())
	if wait > 0.0 and wait <= QUEUE_SECONDS:
		await (Engine.get_main_loop() as SceneTree).create_timer(wait).timeout
		if press != _presses or not ConnectionManager.is_ready_to_send() or entity != _controlled_entity():
			return
		wait = 0.0

	var attack: AttackResource = AttackDB.get_instance().get_attack(attack_id)
	var seconds := SkillCasts.expected_seconds(attack_id, skill_level)
	# Before the skill is ready the server ends a toggle or takes a free choice, and casts nothing.
	var starts_cast := wait <= 0.0 and entity != null and attack != null
	if starts_cast and seconds > 0.0 and _can_pay(entity, attack) and not entity.may_walk_while_casting():
		# Ahead of the skill: once the cast runs the server takes no walk any more, not even this last step.
		_stand_still()

	var msg = ActivateSkillCMSG.new()
	msg.AttackId = attack_id
	msg.SkillLevel = skill_level
	msg.TargetPosition = target_position
	msg.TargetEntityId = target_entity_id
	msg.Args = args
	ConnectionManager.send(msg)

	SkillCasts.asked(attack_id, skill_level)
	if not starts_cast:
		return
	if target_entity_id != 0 or attack.target_type in [AttackResource.TARGET_TYPE_GROUND, AttackResource.TARGET_TYPE_AOE_GROUND]:
		entity.face_position(target_position)
	entity.predict_cast(seconds, SkillAreas.area_of(attack, skill_level), target_position)


## Only a guess, the server prices each level: it keeps a key pressed without mana from ending a walk.
static func _can_pay(entity: Entity, attack: AttackResource) -> bool:
	var mana := entity.get_mana()
	return mana == null or mana.current >= attack.mana_cost


static func _stand_still() -> void:
	var pilot := MovementPilot.get_instance()
	if pilot != null:
		pilot.stand_still()


static func _controlled_entity() -> Entity:
	var entity_manager := EntityManager.get_instance()
	return entity_manager.get_controlled_entity() if entity_manager != null else null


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
