extends Node
class_name MasterSurroundings

## Where the player's master is, as the music needs it: the region its land belongs to, the size of the
## settlement it stands in, and whether it is on its own guild's Stronghold grounds.
##
## The region is smoothed. Biomes meet in ragged borders and a road can cross a strip of marsh in twenty steps,
## so the land is read over every chunk column near the master, and a new region wins only once it holds most of
## that land and has kept it for a few seconds. Walking a border therefore does not flip the music back and forth.
##
## Settlement and Stronghold need no smoothing: the server sends a place only when it really changes.

signal surroundings_changed

const _GROUP := &"master_surroundings"

const _SAMPLE_SECONDS := 1.0

## Chunk columns within this many metres of the master count, which is the 3x3 block around it.
const _SAMPLE_RADIUS_METRES := 48.0
const _CHUNK_METRES := 32.0
## The column the master stands in counts this many times.
const _OWN_COLUMN_WEIGHT := 2.0

## A new region needs at least this share of the land around the master ...
const _SWITCH_SHARE := 0.6
## ... and has to keep it this long.
const _SWITCH_HOLD_SECONDS := 6.0

## Settlement radii in tiles. Generated settlements have fixed footprints (hamlet 130, village 280, town 610,
## city 1310) and a player's town grows from 150 to 500, so these two lines sort both.
const _CITY_RADIUS := 1000.0
const _TOWN_RADIUS := 450.0

const VILLAGE := &"village"
const TOWN := &"town"
const CITY := &"city"

## The region whose music plays here, as MusicLibrary.region_of_biome names it; empty until the land is known.
var region: StringName = &""
## [constant VILLAGE], [constant TOWN] or [constant CITY]; empty in the open.
var settlement_tier: StringName = &""
var is_own_stronghold := false

var _candidate: StringName = &""
var _candidate_since := 0.0
var _until_sample := 0.0


static func get_instance() -> MasterSurroundings:
	return (Engine.get_main_loop() as SceneTree).get_first_node_in_group(_GROUP) as MasterSurroundings


func _enter_tree() -> void:
	add_to_group(_GROUP)


func _process(delta: float) -> void:
	_until_sample -= delta
	if _until_sample > 0.0:
		return
	_until_sample = _SAMPLE_SECONDS

	var master := _master()
	if master == null:
		return

	var changed := _read_place(master)
	changed = _read_region(master) or changed
	if changed:
		surroundings_changed.emit()


func _master() -> Entity:
	var entities := EntityManager.get_instance()
	if entities == null:
		return null
	return entities.get_entity(entities.get_owned_master_entity_id())


func _read_place(master: Entity) -> bool:
	var place := master.get_place()
	var tier: StringName = &""
	var own_stronghold := false

	if place != null:
		if place.InSettlement:
			tier = _tier_of(place.SettlementRadius)
		var guild := master.get_guild_tag()
		own_stronghold = place.StrongholdGuildId != 0 and guild != null and place.StrongholdGuildId == guild.GuildId

	if tier == settlement_tier and own_stronghold == is_own_stronghold:
		return false

	print("Surroundings: settlement '%s' -> '%s', own stronghold %s -> %s" % [
		settlement_tier, tier, is_own_stronghold, own_stronghold])
	settlement_tier = tier
	is_own_stronghold = own_stronghold
	return true


func _tier_of(radius: float) -> StringName:
	if radius >= _CITY_RADIUS:
		return CITY
	if radius >= _TOWN_RADIUS:
		return TOWN
	return VILLAGE


func _read_region(master: Node3D) -> bool:
	var weights := _region_weights(master.global_position)
	var total := 0.0
	var best: StringName = &""
	for candidate in weights:
		total += weights[candidate]
		if best == &"" or weights[candidate] > weights[best]:
			best = candidate

	# No land known yet, or none any region claims: keep what plays.
	if total <= 0.0 or best == region:
		_candidate = &""
		return false

	var now := Time.get_ticks_msec() / 1000.0

	# The first land after login is taken at once, so the music starts with the world.
	var is_first := region == &""
	if not is_first:
		if weights[best] / total < _SWITCH_SHARE:
			_candidate = &""
			return false
		if best != _candidate:
			_candidate = best
			_candidate_since = now
			return false
		if now - _candidate_since < _SWITCH_HOLD_SECONDS:
			return false

	print("Surroundings: region '%s' -> '%s'" % [region, best])
	region = best
	_candidate = &""
	return true


func _region_weights(at: Vector3) -> Dictionary[StringName, float]:
	var weights: Dictionary[StringName, float] = {}
	var stream = ConnectionManager.chunk_stream
	if stream == null:
		return weights

	var library := AudioManager.music.library
	var reach := int(ceil(_SAMPLE_RADIUS_METRES / _CHUNK_METRES))
	var reach_squared := (_SAMPLE_RADIUS_METRES / _CHUNK_METRES) ** 2

	for dx in range(-reach, reach + 1):
		for dz in range(-reach, reach + 1):
			if dx * dx + dz * dz > reach_squared:
				continue

			var biome: String = stream.BiomeAt(at.x + dx * _CHUNK_METRES, at.z + dz * _CHUNK_METRES)
			var region_here := library.region_of(StringName(biome))
			if region_here == &"":
				continue

			var weight := _OWN_COLUMN_WEIGHT if dx == 0 and dz == 0 else 1.0
			weights[region_here] = weights.get(region_here, 0.0) + weight

	return weights
