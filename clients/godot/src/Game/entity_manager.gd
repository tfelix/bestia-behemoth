extends Node
class_name EntityManager
## Keeps track of all entities and their updates. Also removes entities. Its
## up to the scenes to register to this manager to fetch information about entities.
##
## TODO Unclear if this should be globally loaded or if it should be moves as a regular
##   node into the Game node.

var EntityScn = preload("res://Game/Entity/Entity.tscn")
var ArrowTracerScn = preload("res://Game/Entity/Visual/Projectile/ArrowTracer.tscn")
var BobberScn = preload("res://Game/Fishing/Bobber.tscn")

## Above the feet: where an arrow leaves the bow arm and where it lands on a body.
const _SHOT_FROM_HEIGHT := 1.2
const _SHOT_AT_HEIGHT := 0.8

@export var skill_fx: SkillFxPlayer
@export var prop_work: PropWorkFx

# TODO not sure if int is enough here. Sadly we can not seem to be able to use long for
#   entity IDs. Maybe we need to convert into a string.
var _entities: Dictionary[int, Entity] = {}
var _owned_master_id: int = 0
var _owned_master_entity_id: int = 0
## What the player drives right now: the master, or one of [member _owned_bestias] once the server confirmed it.
var _controlled_entity_id: int = 0
## The master's bestia, as the last SelfSMSG or OwnedBestiasSMSG listed them.
var _owned_bestias: Array[BestiaInfo] = []
## How many bestia the master may own, filled or not.
var _bestia_slot_count: int = 0
## The last Health and Mana heard for an entity with no node here - a party member out of view, whose vitals
## the server sends wherever it stands. Kept apart rather than given a node, which would be a visual-less
## Entity sitting at the world origin; replayed onto the node should the entity come into view.
## Keyed by entity id, then "health" / "mana" to the last message of that kind.
var _detached_vitals: Dictionary[int, Dictionary] = {}
## The last beacon of each guild member's master, by entity id. Apart from the nodes for the reason
## [member _detached_vitals] is: most of them stand far out of view.
var _guild_beacons: Dictionary[int, GuildMemberBeaconComponentSMSG] = {}
## The last beacon of each entity of the other party members - their masters and bestias - by entity id. Apart
## from the nodes for the same reason.
var _party_beacons: Dictionary[int, PartyMemberBeaconComponentSMSG] = {}
## The party the player is in, 0 for none, as the last roster said.
var _party_id: int = 0
## Where the player's own entities are travelling, by entity id. Apart from the nodes as well: a bestia sent
## far off has a route on the map and no body in the scene.
var _journeys: Dictionary[int, JourneyComponentSMSG] = {}
## What a Detect skill lets the player's own entities sense, by entity id, while it lasts.
var _detections: Dictionary[int, DetectingComponentSMSG] = {}
## The prey of the player's Hunter's Mark, by the hunter's entity id, while the mark lasts.
var _marked_prey: Dictionary[int, MarkedPreyComponentSMSG] = {}
var _bobbers: Dictionary[int, Bobber] = {}
## The Warp Portal spots the player's master saved, oldest first.
var _warp_marks: Array[Vector3] = []

## The player took control of another of their entities. [param previous_id] is 0 on the first one.
signal controlled_entity_changed(previous_id: int, entity_id: int)
## The list of bestia the master owns, or the number of slots for them, was replaced.
signal owned_bestias_changed(bestias: Array[BestiaInfo])
## A guild member's beacon arrived; see [method get_guild_beacon].
signal guild_beacon_changed(entity_id: int)
## A party member's entity moved, or is gone; see [method get_party_beacons].
signal party_beacons_changed
## One of the player's own entities set off, got on, or ended a journey; see [method get_journey].
signal journey_changed(entity_id: int)
## What one of the player's own entities senses through Detect changed or ran out; see [method get_detections].
signal detection_changed(entity_id: int)
## The prey of a Hunter's Mark moved, or the mark ran out; see [method get_marked_prey].
signal marked_prey_changed(entity_id: int)


## EntityManager isn't an autoload (see the TODO above - its lifecycle is tied to the
## Game scene, reset via resync_entities() on zone changes, unlike the true global
## singletons in project.godot), so there's no direct global name for it. This is the
## one place that knows how to find it, so callers don't each duplicate the group lookup.
## Usable from any node's _ready() - see _enter_tree() - but still null before the Game
## scene exists at all, so guard the result.
static func get_instance() -> EntityManager:
	var loop := Engine.get_main_loop() as SceneTree
	return loop.get_first_node_in_group("entity_manager") as EntityManager


## Joins the group here rather than in _ready(), because _ready() is too late for half the
## scene to find us. Godot propagates _enter_tree() across the whole subtree before it runs
## a single _ready(), whereas _ready() runs in tree order - so a sibling declared ahead of
## us in Game.tscn is fully ready while our own _ready() has yet to fire. UI is exactly such
## a sibling: when the group was joined below, it asked get_instance() for the entity manager
## its map views follow, got null, and cached it. Both views then sat on the world origin and
## drew nothing but fog for the rest of the session, with no player marker and no error.
func _enter_tree() -> void:
	add_to_group("entity_manager")


func _ready() -> void:
	ConnectionManager.on(EntitySMSG).connect(_on_entity_message_received)
	ConnectionManager.on(ChatSMSG).connect(_on_chat_message_received)
	ConnectionManager.on(SelfSMSG).connect(_on_self_message_received)
	ConnectionManager.on(OwnedBestiasSMSG).connect(_on_owned_bestias_received)
	ConnectionManager.on(ActiveEntitySMSG).connect(_on_active_entity_received)
	ConnectionManager.on(PartySMSG).connect(_on_party_message)
	ConnectionManager.on(OperationError).connect(_on_refused)
	# Information about ourself; the entities around us arrive with the ground they stand on.
	PlayerRequests.get_self()


## The Entity node the player currently controls - their master or one of their bestia - or null before the
## initial self/entity sync has arrived.
func get_controlled_entity() -> Entity:
	return _entities.get(_controlled_entity_id)


func get_controlled_entity_id() -> int:
	return _controlled_entity_id


## The player's master, whichever entity they are driving.
func get_master_entity() -> Entity:
	return _entities.get(_owned_master_entity_id)


## The master of that name, or null while none is in sight.
func find_master(master_name: String) -> MasterVisual:
	for entity: Entity in _entities.values():
		var visual := entity.get_visual() as MasterVisual
		if visual != null and visual.get_master_name() == master_name:
			return visual
	return null


func get_owned_bestias() -> Array[BestiaInfo]:
	return _owned_bestias


func get_bestia_slot_count() -> int:
	return _bestia_slot_count


## The master first, then its bestia in the server's order. An entity's index here is its slot, see [OwnedSlots].
func get_owned_entity_ids() -> Array[int]:
	var ids: Array[int] = [_owned_master_entity_id]
	for bestia in _owned_bestias:
		ids.append(bestia.EntityId)
	return ids


## True for the master and for every bestia it owns.
func is_owned_entity_id(entity_id: int) -> bool:
	if entity_id == 0:
		return false
	if entity_id == _owned_master_entity_id:
		return true
	for bestia in _owned_bestias:
		if bestia.EntityId == entity_id:
			return true
	return false


## The entity id of the player's own master, or 0 before the initial self sync. Kept accessible so
## the logout flow can recognise its own master's vanish (= logout complete) even after the node is
## already gone from the entity table.
func get_owned_master_entity_id() -> int:
	return _owned_master_entity_id


## The player's own master, by the id the server names a structure's owner with. 0 before the initial self sync.
func get_owned_master_id() -> int:
	return _owned_master_id


## The construction sites within [param radius] tiles of [param tile], as ChunkStreamManager.PlacementRefusal
## takes them: [code]{"tile": Vector3, "owner": int}[/code].
func construction_sites_near(tile: Vector3, radius: float) -> Array:
	var sites := []
	for entity: Entity in _entities.values():
		var site := entity.get_construction()
		if site == null:
			continue
		var at := entity.get_logical_position()
		if Vector2(at.x - tile.x, at.z - tile.z).length() <= radius:
			sites.append({"tile": at, "owner": site.OwnerMasterId})
	return sites


## Returns the Entity node for entity_id, or null if it is not currently known
## (out of range / not yet synced).
## Every master and bestia in view: all that is born of mana. Townsfolk are not.
func get_mana_born_entities() -> Array[Entity]:
	var born: Array[Entity] = []
	for entity: Entity in _entities.values():
		if entity.is_creature() and not entity.is_townsfolk():
			born.append(entity)
	return born


func get_entity(entity_id: int) -> Entity:
	return _entities.get(entity_id)


## Where an entity or a prop that is drawn with the world stands, null for one not in view.
func position_of(entity_id: int) -> Variant:
	if _entities.has(entity_id):
		return _entities[entity_id].global_position
	return prop_work.position_of(entity_id) if prop_work.is_prop(entity_id) else null


## Lays the bodies that sleep in a bed into it, once it is drawn.
func on_beds_drawn() -> void:
	for entity: Entity in _entities.values():
		entity.on_beds_drawn()


## The last health heard for [param entity_id], in view or not, or null before any arrived.
func get_health_of(entity_id: int) -> ConditionPool:
	var entity: Entity = _entities.get(entity_id)
	if entity != null:
		return entity.get_health()
	var msg = _detached_vitals.get(entity_id, {}).get("health")
	return ConditionPool.new(msg.Current, msg.Max) if msg != null else null


## The last mana heard for [param entity_id], in view or not, or null before any arrived.
func get_mana_of(entity_id: int) -> ConditionPool:
	var entity: Entity = _entities.get(entity_id)
	if entity != null:
		return entity.get_mana()
	var msg = _detached_vitals.get(entity_id, {}).get("mana")
	return ConditionPool.new(msg.Current, msg.Max) if msg != null else null


## Client-side friend/enemy heuristic: the local player's own entities, and anything of a species
## nothing may damage - a townsperson is somebody to talk to, not a target to snap onto.
## TODO(party/guild): fold party members in here - the party window knows their master and bestia entity ids.
## This is the ONLY place disposition should be decided - no other code should inline
## its own friend/enemy check.
func is_entity_friendly(entity: Entity) -> bool:
	return is_owned_entity_id(entity.entity_id) or entity.is_non_combatant()


## Whether the local player's harm could land on [param entity], as far as the client can tell - the server's
## damage gate has the last word. Only a living creature that is neither friendly nor warded qualifies.
func can_be_harmed(entity: Entity) -> bool:
	if is_entity_friendly(entity) or entity.is_warded() or entity.is_dead():
		return false

	return entity.is_creature()


## DEPRECATED We need to come up with a better solution this can not work and scale. We need certain
##    mouse over fields that send their position so this then decides what is the closes, best entity.
## Closest Entity to world_position within max_distance whose disposition matches
## filter ("enemy", "enemy_or_enchanted_item", "friendly" or "fallen"), or null if none qualify. Used by
## MouseStateSkillTargeting to snap an entity-target skill onto a nearby valid target.
## Simple O(n) scan over all known entities - matches this codebase's existing style
## (no spatial partitioning exists anywhere) and entity counts are small.
func get_closest_entity(world_position: Vector3, max_distance: float, filter: String) -> Entity:
	var best: Entity = null
	var best_dist_sq: float = max_distance * max_distance
	for value in _entities.values():
		var entity: Entity = value
		if filter == "enemy" and not can_be_harmed(entity):
			continue
		var enchanted := entity.get_item_enchantments() != null or entity.is_spell_binding_glyph()
		if filter == "enemy_or_enchanted_item" and not (can_be_harmed(entity) or enchanted):
			continue
		if filter == "friendly" and not is_entity_friendly(entity):
			continue
		if filter == "fallen" and not entity.is_dead():
			continue
		var entity_pos: Vector3 = entity.global_position
		var d_sq: float = entity_pos.distance_squared_to(world_position)
		if d_sq <= best_dist_sq:
			best_dist_sq = d_sq
			best = entity
	return best


## Attaches the camera and input to the entity we control, once it exists here.
func _check_player_controllable_entity() -> void:
	var entity: Entity = _entities.get(_controlled_entity_id)
	if entity != null:
		entity.select_for_active()


func _get_or_create_entity(entity_id: int) -> Entity:
	if not _entities.has(entity_id):
		var new_entity = EntityScn.instantiate() as Entity
		_entities[entity_id] = new_entity
		new_entity.entity_id = entity_id
		add_child(new_entity)
		_replay_detached_vitals(new_entity)
		_check_player_controllable_entity()

	return _entities[entity_id]


## What arrived for the entity while it was out of view, so its bars are right the moment it is in it. Older
## than anything the spawn batch brings, so a value from that batch, applied after, still wins.
func _replay_detached_vitals(entity: Entity) -> void:
	var vitals: Dictionary = _detached_vitals.get(entity.entity_id, {})
	_detached_vitals.erase(entity.entity_id)
	if vitals.has("health"):
		entity.update_health(vitals["health"])
	if vitals.has("mana"):
		entity.update_mana(vitals["mana"])


## True when [param msg] is a vital for an entity with no node, or that entity's vanish, and was dealt with
## without making one.
func _keep_detached(msg: EntitySMSG) -> bool:
	if _entities.has(msg.EntityId):
		return false

	if msg is HealthComponentSMSG:
		_detached_vitals.get_or_add(msg.EntityId, {})["health"] = msg
		return true
	if msg is ManaComponentSMSG:
		_detached_vitals.get_or_add(msg.EntityId, {})["mana"] = msg
		return true
	if msg is VanishEntitySMSG:
		# The vanish of an entity never in view: nothing to remove but what was kept for it.
		_detached_vitals.erase(msg.EntityId)
		return true
	return false


# Returns information who currently is the controllable player and which bestia we control.
# This is important for book keeping.
func _on_self_message_received(msg: SelfSMSG) -> void:
	_owned_master_entity_id = msg.MasterEntityId
	_owned_master_id = msg.MasterId
	# A fresh self message means a fresh session, which the server always starts on the master.
	_set_controlled_entity(msg.MasterEntityId)
	_replace_owned_bestias(msg.AvailableBestias, msg.BestiaSlotCount)


func _on_owned_bestias_received(msg: OwnedBestiasSMSG) -> void:
	_replace_owned_bestias(msg.Bestias, msg.BestiaSlotCount)


func _on_active_entity_received(msg: ActiveEntitySMSG) -> void:
	_set_controlled_entity(msg.EntityId)


func _replace_owned_bestias(bestias: Array[BestiaInfo], slot_count: int) -> void:
	_owned_bestias = bestias.duplicate()
	_bestia_slot_count = slot_count
	owned_bestias_changed.emit(_owned_bestias)


func _set_controlled_entity(entity_id: int) -> void:
	var previous_id := _controlled_entity_id
	if previous_id == entity_id:
		_check_player_controllable_entity()
		return

	var previous: Entity = _entities.get(previous_id)
	if previous != null:
		previous.remove_as_active()

	_controlled_entity_id = entity_id
	_check_player_controllable_entity()
	controlled_entity_changed.emit(previous_id, entity_id)


func _on_entity_message_received(msg: EntitySMSG) -> void:
	# The logout countdown is the Options window's, which subscribes to it; no entity draws it.
	if msg is LogoutIntentComponentSMSG:
		return

	if msg is GuildMemberBeaconComponentSMSG:
		_guild_beacons[msg.EntityId] = msg
		guild_beacon_changed.emit(msg.EntityId)
		return

	if msg is PartyMemberBeaconComponentSMSG:
		_party_beacons[msg.EntityId] = msg
		party_beacons_changed.emit()
		return

	# Before the detached check: the entity of a party member far away has no node here, only its beacon.
	if msg is VanishEntitySMSG and _party_beacons.erase(msg.EntityId):
		party_beacons_changed.emit()

	if msg is JourneyComponentSMSG:
		if msg.Removed:
			_journeys.erase(msg.EntityId)
		else:
			_journeys[msg.EntityId] = msg
		journey_changed.emit(msg.EntityId)
		return

	if msg is FishingComponentSMSG:
		_show_fishing_line(msg)

	if msg is WarpMarksComponentSMSG:
		_warp_marks.assign(msg.Spots)
		return

	if msg is DetectingComponentSMSG:
		if msg.Removed:
			_detections.erase(msg.EntityId)
		else:
			_detections[msg.EntityId] = msg
		detection_changed.emit(msg.EntityId)
		return

	if msg is MarkedPreyComponentSMSG:
		if msg.Marked:
			_marked_prey[msg.EntityId] = msg
		else:
			_marked_prey.erase(msg.EntityId)
		marked_prey_changed.emit(msg.EntityId)
		return

	if _keep_detached(msg):
		return

	if msg is SkillFxSMSG:
		skill_fx.play(msg, _entities.get(int(msg.EntityId)), _entities.get(int(msg.TargetEntityId)))
		return

	if msg is DamageEntitySMSG and prop_work.is_prop(msg.EntityId):
		_strike_prop(msg)
		return

	# Something that happened to an entity out of view, not news of one coming into it.
	if msg is DamageEntitySMSG and not _entities.has(msg.EntityId):
		return

	var entity = _get_or_create_entity(msg.EntityId)
	
	if msg is PositionComponent:
		entity.update_position(msg)
	elif msg is VisualComponentSMSG:
		entity.update_visual(msg)
	elif msg is MasterVisualComponentSMSG:
		entity.update_master_visual(msg)
	elif msg is TownsfolkVisualComponentSMSG:
		entity.update_townsfolk_visual(msg)
	elif msg is PathComponentSMSG:
		entity.update_path(msg)
	elif msg is SpeedComponentSMSG:
		entity.update_speed(msg)
	elif msg is AnimationComponentSMSG:
		entity.update_animation(msg)
	elif msg is EntityFxComponentSMSG:
		entity.fx.play(EntityFxDB.get_instance().get_fx(msg.Kind), msg.DurationMs / 1000.0)
	elif msg is VanishEntitySMSG:
		entity.vanish(msg)
		_entities.erase(msg.EntityId)
	elif msg is LevelComponentSMSG:
		entity.update_level(msg)
	elif msg is ExpComponentSMSG:
		# no handling so far
		pass
	elif msg is HonorComponentSMSG:
		entity.update_honor(msg)
	elif msg is DeadComponentSMSG:
		entity.update_dead(msg)
	elif msg is HealthComponentSMSG:
		entity.update_health(msg)
	elif msg is ManaComponentSMSG:
		# Cached on the entity rather than only handled by MasterProfile (which listens to
		# EntitySMSG itself): the HUD may not exist yet when this arrives,
		# and it seeds itself from the cache once it learns its master entity id.
		entity.update_mana(msg)
	elif msg is StaminaComponentSMSG:
		entity.update_stamina(msg)
	elif msg is PlaceComponentSMSG:
		# Owner-only on the wire, so this only ever arrives for the local master. Cached on the entity for
		# the reason update_mana states: the location panel may not exist yet when the first one lands.
		entity.update_place(msg)
	elif msg is BlackboardOfferComponentSMSG:
		entity.update_blackboard_offer(msg)
	elif msg is AreaNameComponentSMSG:
		# No handling yet. A label over a town gate needs a visual that can carry one, which
		# StaticEntityRenderer deliberately does not - see its note on nameplates.
		pass
	elif msg is CarryCapacityComponentSMSG:
		# no handling so far. The local player's carry capacity is handled directly by
		# MasterProfile, same as InventoryComponentSMSG below.
		pass
	elif msg is CastingComponentSMSG:
		entity.work.update_casting(msg)
		if msg.Removed:
			entity.end_casting(msg)
		else:
			entity.update_casting(msg)
	elif msg is BuilderComponentSMSG:
		entity.work.update_building(msg)
	elif msg is StationWorkComponentSMSG:
		entity.work.update_station(msg)
	elif msg is ConstructionComponentSMSG:
		# No branch on Removed, unlike the cast above: a site that finishes or is destroyed is destroyed as an
		# entity too, so VanishEntitySMSG is what ends it.
		entity.update_construction(msg)
	elif msg is BuffListSMSG:
		entity.update_effects(msg)
	elif msg is DamageEntitySMSG:
		_enter_combat(msg.EntityId)
		_enter_combat(msg.SourceEntityId)
		_show_strike(entity, msg)
		if msg.ProjectileItemId != 0:
			_shoot_then_show(entity, msg)
		else:
			_land_then_show(entity, msg)
	elif msg is InventoryComponentSMSG:
		# no handling so far. The inventory of our entity is handled via a own handler
		# directly in the inventory node. On an per entity level it is not handled.
		pass
	elif msg is SkillListSMSG:
		# The entity itself keeps none of it, and the Skills window listens on its own.
		SkillAreas.learn(msg)
	elif msg is SkillCooldownSMSG:
		# Counted down by SkillCooldowns, which the hotbar reads; nothing on the entity shows it.
		SkillCooldowns.start(msg.SkillId, msg.RemainingMs, msg.EntityId)
	elif msg is SkillPointsComponentSMSG:
		entity.update_skill_points(msg)
	elif msg is EquipmentComponentSMSG:
		entity.update_equipment(msg)
	elif msg is WornGearComponentSMSG:
		entity.update_worn_gear(msg)
	elif msg is StatusValuesComponentSMSG:
		entity.update_status_values(msg)
	elif msg is BaseStatusValuesComponentSMSG:
		entity.update_base_status_values(msg)
	elif msg is CombatStatsComponentSMSG:
		entity.update_combat_stats(msg)
	elif msg is StatusPointsComponentSMSG:
		entity.update_status_points(msg)
	elif msg is GuildTagComponentSMSG:
		entity.update_guild_tag(msg)
	elif msg is FactionBadgeComponentSMSG:
		entity.update_faction_badge(msg)
	elif msg is BestiaTagComponentSMSG:
		entity.update_bestia_tag(msg)
	elif msg is ItemEnchantmentsComponentSMSG:
		entity.update_item_enchantments(msg)
	elif msg is LootClaimComponentSMSG:
		entity.update_loot_claim(msg)
	else:
		printerr("EntityManager: An EntitySMSG type %s for entity %s was not handled" % [msg.GetMessageName(), msg.EntityId])
	# Server sends vanish information -> remove the node + potentially buffered stuff
	# Server sends damage -> lookup entity node and attach damage scn to entity node
	# server sends chat -> lookup entity node and attach chat scn to entity


## The journey [param entity_id] is on, or null when it is on none.
func get_journey(entity_id: int) -> JourneyComponentSMSG:
	return _journeys.get(entity_id)


func get_journeys() -> Dictionary[int, JourneyComponentSMSG]:
	return _journeys


func get_detections() -> Dictionary[int, DetectingComponentSMSG]:
	return _detections


func get_marked_prey() -> Dictionary[int, MarkedPreyComponentSMSG]:
	return _marked_prey


func get_warp_marks() -> Array[Vector3]:
	return _warp_marks


## The name the player knows one of its own bestias by: its own or its species'. Empty for anything else.
func owned_name_of(entity_id: int) -> String:
	for bestia in _owned_bestias:
		if bestia.EntityId == entity_id:
			return OwnedSlots.name_of(bestia)
	return ""


func get_guild_beacon(entity_id: int) -> GuildMemberBeaconComponentSMSG:
	return _guild_beacons.get(entity_id)


func get_guild_beacons() -> Dictionary[int, GuildMemberBeaconComponentSMSG]:
	return _guild_beacons


func get_party_beacons() -> Dictionary[int, PartyMemberBeaconComponentSMSG]:
	return _party_beacons


## Keeps the beacons of the masters still in the party and online. The server tells nobody else when a member
## leaves or logs out far away, but the roster that says so reaches everyone.
func _on_party_message(message: PartySMSG) -> void:
	var kept: Array[int] = []
	if message is PartyInfoSMSG:
		_party_id = message.PartyId
		for member in message.Members:
			if member.IsOnline:
				kept.append(member.MasterId)
	elif not (message is DisbandPartySMSG and message.PartyId == _party_id):
		return

	for entity_id in _party_beacons.keys():
		if _party_beacons[entity_id].MasterId not in kept:
			_party_beacons.erase(entity_id)
	party_beacons_changed.emit()


## Drops the beacons of every master but [param entity_ids]. The guild window calls it with the members being
## played: the server sends no beacon for a member who leaves or logs out far away.
func keep_guild_beacons(entity_ids: Array[int]) -> void:
	for entity_id in _guild_beacons.keys():
		if entity_id not in entity_ids:
			_guild_beacons.erase(entity_id)


func _on_chat_message_received(msg: ChatSMSG) -> void:
	# A speaker out of view has no body to show it over; the chat window still has the line.
	var speaker: Entity = _entities.get(int(msg.SenderEntityId))
	if msg.IsPublic() and speaker != null:
		speaker.show_chat(msg)


func _on_refused(error: OperationError) -> void:
	var entity := get_controlled_entity()
	if entity != null and error.CodeName.begins_with("skill_"):
		entity.refuse_predicted_cast()


func resync_entities() -> void:
	_entities.clear()
	_detached_vitals.clear()
	for child in get_children():
		child.queue_free()


## The player's own entities show their health and mana while they fight, whether they strike or are struck.
func _enter_combat(entity_id: int) -> void:
	if not is_owned_entity_id(entity_id):
		return
	var entity: Entity = _entities.get(entity_id)
	if entity != null:
		entity.enter_combat()


## The body that dealt a basic attack turns to its target and strikes. A skill's caster was seen to cast it.
func _show_strike(target: Entity, msg: DamageEntitySMSG) -> void:
	var source: Entity = _entities.get(int(msg.SourceEntityId))
	if source == null or source == target or msg.AttackId != 0:
		return
	source.face_position(target.get_logical_position())
	source.strike(Visual.Strike.SHOT if msg.ProjectileItemId != 0 else Visual.Strike.BLOW)


## A tree or a boulder is drawn with the world and has no [Entity] here.
func _strike_prop(msg: DamageEntitySMSG) -> void:
	var source: Entity = _entities.get(int(msg.SourceEntityId))
	if source == null or msg.Type == DamageType.MISS:
		return
	var at := prop_work.position_of(msg.EntityId)
	var seconds := prop_work.impact_seconds
	if msg.AttackId != 0:
		seconds = skill_fx.seconds_until_landed(msg.SourceEntityId, msg.AttackId)
	else:
		source.face_position(at - TileSpace.CENTRE_OFFSET)
		source.strike(Visual.Strike.SHOT if msg.ProjectileItemId != 0 else Visual.Strike.BLOW)
	prop_work.strike(msg.EntityId, source.global_position, seconds)


## One bobber per angler, kept until the line is pulled in.
func _show_fishing_line(msg: FishingComponentSMSG) -> void:
	var angler_id := int(msg.EntityId)
	var bobber: Bobber = _bobbers.get(angler_id)

	if msg.Removed:
		if bobber != null:
			bobber.pull_in()
			_bobbers.erase(angler_id)
		return

	if bobber == null:
		bobber = BobberScn.instantiate()
		add_child(bobber)
		_bobbers[angler_id] = bobber
	bobber.show_line(msg)


## Draws the arrow first and the damage tag once it lands. A shooter this client does not see still lands
## its hit, only without the flight.
func _shoot_then_show(target: Entity, msg: DamageEntitySMSG) -> void:
	var shooter: Entity = _entities.get(int(msg.SourceEntityId))
	if shooter == null:
		target.show_damage(msg)
		return

	var arrow: ArrowTracer = ArrowTracerScn.instantiate()
	add_child(arrow)
	arrow.fly(
		shooter.global_position + Vector3.UP * _SHOT_FROM_HEIGHT,
		target.global_position + Vector3.UP * _SHOT_AT_HEIGHT
	)
	arrow.arrived.connect(func() -> void:
		if is_instance_valid(target):
			_show_blow(target, msg)
	)


## Damage of a skill still in flight shows once it has arrived.
func _land_then_show(target: Entity, msg: DamageEntitySMSG) -> void:
	var seconds := skill_fx.seconds_until_landed(msg.SourceEntityId, msg.AttackId) if msg.AttackId != 0 else 0.0
	if seconds > 0.0:
		await get_tree().create_timer(seconds).timeout
	if is_instance_valid(target):
		_show_blow(target, msg)


func _show_blow(target: Entity, msg: DamageEntitySMSG) -> void:
	target.show_damage(msg)
	if msg.AttackId != 0 and msg.Type in [DamageType.NORMAL, DamageType.CRIT, DamageType.HEAL]:
		skill_fx.show_hit(msg.AttackId, _entities.get(int(msg.SourceEntityId)), target, msg.Div)
