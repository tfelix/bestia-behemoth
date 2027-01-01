extends Node
class_name MusicDirector

## Picks the music in the world, and hands it to [MusicPlayer] to play.
##
## Highest first: silence while the master is dead, the battle song in a hard fight, the inn's song while its
## window is open, the old-place song once near a standing stone or a grave, the guild's own Stronghold, the
## settlement by its size, and otherwise the region's song for the time of day. Any fight lays drums over the
## music for a few seconds after the last blow, and a skill learned plays a stinger.
##
## Where the master is comes from [MasterSurroundings], which smooths it; this only decides.

@export var surroundings: MasterSurroundings
## The game UI, for its inn_window_toggled signal.
@export var ui: Control

const _DECIDE_SECONDS := 0.5

## Daylight is a ramp through dawn and dusk. The music changes over once it has clearly crossed the middle, so a
## clock that wobbles around half way does not flip it back and forth.
const _DAY_BEGINS := 0.55
const _NIGHT_BEGINS := 0.45

## The drums stay this long after the last blow.
const _COMBAT_LAYER_SECONDS := 8.0
## A fight is a battle against a foe this many levels above the master ...
const _STRONGER_FOE_LEVELS := 3
## ... or against this many foes at once, counted over [constant _FOES_WINDOW_SECONDS].
const _BATTLE_FOES := 2
const _FOES_WINDOW_SECONDS := 10.0
## The battle song stays this long after the last blow of a battle.
const _BATTLE_SECONDS := 10.0

## An old place this near the master plays its song, once per place and at most this often.
const _OLD_PLACE_METRES := 25.0
const _OLD_PLACE_COOLDOWN_SECONDS := 600.0

const _FADE_REGION := 8.0
const _FADE_PLACE := 4.0
const _FADE_BATTLE := 1.5
const _FADE_SILENCE := 3.0

## Seconds of quiet before a song starts again, a random length between the two: a breath, not a stop.
const _SETTLEMENT_SILENCE := Vector2(2.0, 5.0)
const _REGION_SILENCE := Vector2(4.0, 10.0)

const _OLD_PLACE := &"old_place"

## DamageEntitySMSG.DamageType.Heal; a C# enum reaches GDScript as a plain int.
const _DAMAGE_HEAL := 4

const PropVisualBuilderScript = preload("res://Game/World/PropVisualBuilder.cs")

var _is_day := true
var _is_dead := false
var _is_inn_open := false
var _last_blow := -INF
var _battle_until := -INF
## Foe entity id -> when it last fought the master or one of its bestias.
var _foes: Dictionary[int, float] = {}

## Entity ids of the old places in view.
var _old_places: Dictionary[int, bool] = {}
var _old_places_heard: Dictionary[int, bool] = {}
var _old_place_quiet_until := -INF
var _is_old_place_playing := false

## Skill id -> level, as last heard; empty until the first list, which is not news.
var _skill_levels: Dictionary[int, int] = {}

var _cue: StringName = &""
var _until_decide := 0.0
var _props = PropVisualBuilderScript.new()


func _ready() -> void:
	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	AudioManager.music.cue_ended.connect(_on_cue_ended)
	if surroundings != null:
		surroundings.surroundings_changed.connect(_decide)
	if ui != null and ui.has_signal(&"inn_window_toggled"):
		ui.inn_window_toggled.connect(_on_inn_window_toggled)


## Leaving the world for master select or the menu takes its music with it.
func _exit_tree() -> void:
	AudioManager.music.set_combat_layer(false)
	AudioManager.music.play_cue(&"", _FADE_SILENCE)


func _process(delta: float) -> void:
	_until_decide -= delta
	if _until_decide > 0.0:
		return
	_until_decide = _DECIDE_SECONDS

	_read_daylight()
	_look_for_old_places()
	_decide()


func _now() -> float:
	return Time.get_ticks_msec() / 1000.0


func _decide() -> void:
	var now := _now()
	var music := AudioManager.music
	var cue: StringName = &""

	if _is_dead:
		music.play_cue(&"", _FADE_SILENCE)
	elif now < _battle_until:
		cue = &"battle"
		music.play_cue(cue, _FADE_BATTLE, MusicPlayer.Repeat.LOOP)
	elif _is_inn_open:
		cue = &"inn"
		music.play_cue(cue, _FADE_PLACE, MusicPlayer.Repeat.LOOP)
	elif _is_old_place_playing:
		cue = _OLD_PLACE
		music.play_cue(cue, _FADE_PLACE, MusicPlayer.Repeat.ONCE)
	elif surroundings != null and surroundings.is_own_stronghold:
		cue = &"own_stronghold"
		music.play_cue(cue, _FADE_PLACE, MusicPlayer.Repeat.AFTER_SILENCE, _SETTLEMENT_SILENCE)
	elif surroundings != null and surroundings.settlement_tier != &"":
		cue = StringName("settlement_%s" % surroundings.settlement_tier)
		music.play_cue(cue, _FADE_PLACE, MusicPlayer.Repeat.AFTER_SILENCE, _SETTLEMENT_SILENCE)
	elif surroundings != null and surroundings.region != &"":
		cue = StringName("region_%s_%s" % [surroundings.region, "day" if _is_day else "night"])
		music.play_cue(cue, _FADE_REGION, MusicPlayer.Repeat.AFTER_SILENCE, _REGION_SILENCE)
	else:
		music.play_cue(&"", _FADE_REGION)

	music.set_combat_layer(not _is_dead and cue != &"battle" and now - _last_blow < _COMBAT_LAYER_SECONDS)

	if cue != _cue:
		print("Music: '%s' -> '%s'" % [_cue, cue])
		_cue = cue


func _read_daylight() -> void:
	var clock := ConnectionManager.world_clock
	if clock == null:
		return

	var daylight: float = clock.Daylight
	if daylight >= _DAY_BEGINS:
		_is_day = true
	elif daylight <= _NIGHT_BEGINS:
		_is_day = false


func _on_entity_received(msg: EntitySMSG) -> void:
	var entities := EntityManager.get_instance()
	if entities == null:
		return
	var master_id := entities.get_owned_master_entity_id()

	if msg is DamageEntitySMSG:
		_on_damage(msg, entities, master_id)
	elif msg is DeadComponentSMSG and msg.EntityId == master_id:
		_is_dead = not msg.Removed
		if _is_dead:
			_battle_until = -INF
			_last_blow = -INF
			_foes.clear()
		_decide()
	elif msg is SkillListSMSG and msg.EntityId == master_id:
		_on_skill_list(msg)
	elif msg is VisualComponentSMSG and msg.Kind == VisualKind.STRUCTURE:
		if _props.IsPointOfInterest(msg.VisualId):
			_old_places[msg.EntityId] = true
	elif msg is VanishEntitySMSG:
		_old_places.erase(msg.EntityId)


## Heals are not a fight. A blow struck or taken by the master or one of its bestias is.
func _on_damage(msg: DamageEntitySMSG, entities: EntityManager, master_id: int) -> void:
	if msg.Type == _DAMAGE_HEAL:
		return

	var foe := 0
	if entities.is_owned_entity_id(msg.EntityId) and not entities.is_owned_entity_id(msg.SourceEntityId):
		foe = msg.SourceEntityId
	elif entities.is_owned_entity_id(msg.SourceEntityId) and not entities.is_owned_entity_id(msg.EntityId):
		foe = msg.EntityId
	if foe == 0:
		return

	var now := _now()
	_last_blow = now
	_foes[foe] = now
	for id in _foes.keys():
		if now - _foes[id] > _FOES_WINDOW_SECONDS:
			_foes.erase(id)

	var is_battle := now < _battle_until or _foes.size() >= _BATTLE_FOES
	var foe_entity := entities.get_entity(foe)
	var master := entities.get_entity(master_id)
	if foe_entity != null and master != null:
		is_battle = is_battle or foe_entity.get_level() >= master.get_level() + _STRONGER_FOE_LEVELS

	if is_battle:
		_battle_until = now + _BATTLE_SECONDS
	_decide()


func _on_skill_list(msg: SkillListSMSG) -> void:
	var levels: Dictionary[int, int] = {}
	var is_news := false
	for entry in msg.Skills:
		if entry.Temporary:
			continue
		levels[entry.SkillId] = entry.Level
		if not _skill_levels.is_empty() and entry.Level > _skill_levels.get(entry.SkillId, 0):
			is_news = true

	_skill_levels = levels
	if is_news:
		AudioManager.music.play_stinger(&"skill_learned")


func _on_inn_window_toggled(is_open: bool) -> void:
	_is_inn_open = is_open
	_decide()


func _look_for_old_places() -> void:
	if _old_places.is_empty() or _is_old_place_playing or _now() < _old_place_quiet_until:
		return

	var entities := EntityManager.get_instance()
	var master := entities.get_entity(entities.get_owned_master_entity_id()) if entities != null else null
	if master == null:
		return

	var here := Vector2(master.global_position.x, master.global_position.z)
	for id in _old_places.keys():
		var place := entities.get_entity(id)
		if place == null:
			_old_places.erase(id)
			continue
		if _old_places_heard.has(id):
			continue
		if here.distance_to(Vector2(place.global_position.x, place.global_position.z)) > _OLD_PLACE_METRES:
			continue

		_old_places_heard[id] = true
		_old_place_quiet_until = _now() + _OLD_PLACE_COOLDOWN_SECONDS
		_is_old_place_playing = true
		return


func _on_cue_ended(cue: StringName) -> void:
	if cue == _OLD_PLACE:
		_is_old_place_playing = false
		_decide()
