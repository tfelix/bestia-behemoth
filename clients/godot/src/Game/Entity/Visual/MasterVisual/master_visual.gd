class_name MasterVisual extends Visual

const CarriedLightScn := preload("res://Game/Entity/Visual/MasterVisual/CarriedLight/CarriedLight.tscn")
## One [MasterBody] scene per proto BodyType.
const _BODY_SCENES: Array[PackedScene] = [
	preload("res://Game/Master/MaleBody/MaleBody.tscn"),
	preload("res://Game/Master/FemaleBody/FemaleBody.tscn"),
]

# TODO implement a failsafe where the client sends out a sync request
#  if it thinks after a certain time not all entities are there e.g. the master.

var _master_entity_id: int = 0
var _master_name: String = ""
var _guild_line: String = ""
var _faction: int = OrderBadgeLine.NONE
var _order_line: Label3D
var _emblem_hash: String = ""
var _emblem: NameTagEmblem = null
var _hovered: bool = false
var _selected: bool = false

## Takes the clicks and hovers.
@export var pick_area: Area3D
## Off for a portrait, which is rendered once and must not catch a blink.
@export var blinks := true
## The item taken in hand to build, whatever is worn there. An id, as a reference from here to an item resource would
## load in a circle.
@export var building_tool_id := 146

@onready var _name_tag = $NameTag
@onready var _health_bar: HealthBar = $HealthBar
@onready var _damage_tag_anchor: Node3D = $DamageTagAnchor

var _look: MasterVisualComponentSMSG = null
var _worn_gear: WornGearComponentSMSG = null
## Made with the first look, and again only when the body type changes, as on the creation screen.
var _body: MasterBody = null
var _body_type := -1
var _anim_player: AnimationPlayer = null
## Made on the first light worn, then kept and only switched, since a torch is put on every evening.
var _carried_light: CarriedLight = null
## A Luminance enchantment's light, made on the first one worn.
var _glow: LuminanceGlow = null
## The emote this body is showing, so IDLE can stand it back up rather than snap.
var _emote_clips: EmoteClips = null
var _work := Work.NONE
## Where the work clip was a frame ago, to notice it pass a blow.
var _work_clip_at := 0.0

const _IDLE_CLIP := &"Idle"
const _WALK_CLIP := &"Jog_Fwd"
const _DEATH_CLIP := &"Death01"
## The clip covers 5.8 m/s and a master walks at 4. Slowed all the way down it would hang in the air.
const _WALK_CLIP_SPEED := 0.8

const _STRIKE_CLIPS := {
	Strike.BLOW: [&"Sword_Attack"],
	Strike.SHOT: [&"Ranged_Bow_Release"],
	Strike.SPELL: [&"Spell_Simple_Shoot", &"Spell_Simple_Exit"],
}
const _STRIKE_BLEND_SECONDS := 0.06
## The clips wind up slowly; a blow has to be seen by the time its number is.
const _STRIKE_SPEED := 1.6

## Looping clips, and the seconds into each at which the tool hits.
const _WORK_CLIPS := {
	Work.DIGGING: &"Digging",
	Work.MINING: &"Pickaxing",
	Work.BUILDING: &"Hammering",
}
const _WORK_BLOWS := {
	Work.DIGGING: [0.45],
	Work.MINING: [0.25, 2.12],
	Work.BUILDING: [0.27, 1.6],
}
const _WORK_SPEED := 1.4
const _WORK_BLEND_SECONDS := 0.2

## From the library bed_clips.tres, which both bodies bring.
static var _BED_CLIPS := _lasting(&"bed/Lie_Down", &"bed/Lie_Idle", &"bed/Lie_StandUp")
## A body that walks off out of bed is still high up and lying.
const _OUT_OF_BED_BLEND_SECONDS := 0.35

## The server's gestures - poses played once like an emote, but no player asks for them, so they are not in [EmoteDB].
static var _GESTURE_CLIPS := {
	"PICK_UP": _once(&"PickUp"),
}


static func _once(clip: StringName) -> EmoteClips:
	var clips := EmoteClips.new()
	clips.enter = clip
	return clips


static func _lasting(enter: StringName, loop: StringName, exit: StringName) -> EmoteClips:
	var clips := _once(enter)
	clips.loop = loop
	clips.exit = exit
	return clips


func setup_visual(msg: MasterVisualComponentSMSG) -> void:
	_master_entity_id = msg.EntityId
	_master_name = msg.Name
	_look = msg
	_apply_name_tag()
	_apply_look()


## [Entity] calls setup_visual on a freshly instantiated visual, before it is added to the tree - so
## the @onready children are still null there. The name and look are kept and applied again from here,
## the first moment their nodes exist.
func _ready() -> void:
	set_process(false)
	_apply_name_tag()
	_apply_look()


## Only runs while the body works.
func _process(_delta: float) -> void:
	if _anim_player.current_animation != _WORK_CLIPS[_work]:
		return
	var at := _anim_player.current_animation_position
	for blow: float in _WORK_BLOWS[_work]:
		if _work_clip_at < blow and blow <= at:
			work_struck.emit()
	_work_clip_at = at


func _apply_look() -> void:
	if _look == null or not is_node_ready():
		return
	if _body_type != _look.Body:
		_change_body(_look.Body)
	_body.show_look(_look.Face, _look.Hair, _look.HairColor, _look.SkinColor)
	_apply_worn_gear()


func _change_body(body_type: int) -> void:
	if _body != null:
		remove_child(_body)
		_body.queue_free()
	_body_type = body_type
	_body = _BODY_SCENES[body_type].instantiate()
	_body.blinks = blinks
	add_child(_body)
	_anim_player = _body.anim_player
	if _carried_light != null:
		_carried_light.follow(_body.left_hand)
	meshes_changed.emit()


## Where a camera stands for a picture of the head, seen from this node.
func portrait_view() -> Transform3D:
	return _body.portrait_view.transform


func update_worn_gear(msg: WornGearComponentSMSG) -> void:
	_worn_gear = msg
	_apply_worn_gear()


## Gear without a model for this body is not drawn yet, and hides no hair either.
func _apply_worn_gear() -> void:
	if _body == null:
		return
	if _worn_gear == null:
		_hold({})
		return
	var parts: Array[String] = []
	var hide_hair := false
	var wide_legs := false
	var light: ItemResource = null
	var in_hand := {}
	for i in _worn_gear.ItemIds.size():
		var item := ItemDB.get_instance().get_item(_worn_gear.ItemIds[i])
		if item == null:
			continue
		if item.worn_part != "":
			parts.append(item.worn_part)
		hide_hair = hide_hair or item.hides_hair and _body.has_part(item.worn_part)
		wide_legs = wide_legs or item.wide_legs
		if EquipmentSlot.from_item_value(item.equip_slot) == EquipmentSlot.Slot.LIGHT_SOURCE:
			light = item
		# By the slot it is worn in, not the item's own: a second sword goes into the left hand.
		in_hand[_worn_gear.Slots[i]] = item
	var parts_changed := _body.wear(parts, hide_hair, wide_legs)
	if not _hold(in_hand) and parts_changed:
		meshes_changed.emit()
	_carry_light(light)
	_glow = LuminanceGlow.shown_on(self, _glow, _worn_gear.GlowMetres)


## Returns whether any hand changed what it shows.
func _hold(in_hand: Dictionary) -> bool:
	if _work == Work.BUILDING:
		in_hand = {EquipmentSlot.Slot.RIGHT_HAND: ItemDB.get_instance().get_item(building_tool_id)}
	var changed := _body.held_gear.hold(
		in_hand.get(EquipmentSlot.Slot.RIGHT_HAND), in_hand.get(EquipmentSlot.Slot.LEFT_HAND))
	if changed:
		meshes_changed.emit()
	return changed


func _carry_light(light: ItemResource) -> void:
	if _carried_light == null:
		if light == null:
			return
		_carried_light = CarriedLightScn.instantiate()
		add_child(_carried_light)
		_carried_light.follow(_body.left_hand)
	_carried_light.show_light(light, _worn_gear.LightLit)


func set_guild_tag(tag: GuildTagComponentSMSG) -> void:
	_guild_line = GuildTagLine.of(tag)
	_emblem_hash = tag.EmblemHash if tag != null else ""
	_apply_name_tag()


func set_faction(faction: int) -> void:
	_faction = faction
	_apply_name_tag()


func _apply_name_tag() -> void:
	if _name_tag == null:
		return
	_name_tag.text = GuildTagLine.under(_master_name, _guild_line)
	_emblem = GuildTagLine.show_emblem(_name_tag, _emblem, _emblem_hash)
	_order_line = OrderBadgeLine.show_above(_name_tag, _order_line, _faction)


## Named for the method [MouseManager] duck-types across every clickable visual, not for bestias - a master
## answers it too, or it could not be selected or traded with.
func get_bestia_entity_id() -> int:
	return _master_entity_id


func get_master_name() -> String:
	return _master_name


## Null until the server has sent it.
func look() -> MasterVisualComponentSMSG:
	return _look


## What the right and the left hand hold, null for an empty one.
func held_items() -> Array[ItemResource]:
	var held: Array[ItemResource] = [null, null]
	if _worn_gear == null:
		return held
	for i in _worn_gear.ItemIds.size():
		match _worn_gear.Slots[i]:
			EquipmentSlot.Slot.RIGHT_HAND:
				held[0] = ItemDB.get_instance().get_item(_worn_gear.ItemIds[i])
			EquipmentSlot.Slot.LEFT_HAND:
				held[1] = ItemDB.get_instance().get_item(_worn_gear.ItemIds[i])
	return held


func set_selected(selected: bool) -> void:
	_selected = selected
	_name_tag.visible = _shows_name_tag()


func set_pickable(pickable: bool) -> void:
	pick_area.input_ray_pickable = pickable


func _on_area_3d_input_event(_camera: Node, event: InputEvent, event_position: Vector3, _normal: Vector3, _shape_idx: int) -> void:
	if not MouseManager.is_click_event(event):
		return

	MouseManager.get_instance().object_clicked(self, event, event_position)


func _on_area_3d_mouse_entered() -> void:
	_hovered = true
	_name_tag.visible = _shows_name_tag()
	MouseManager.get_instance().on_object_hover(self, true)


func _on_area_3d_mouse_exited() -> void:
	_hovered = false
	_name_tag.visible = _shows_name_tag()
	MouseManager.get_instance().on_object_hover(self, false)


func show_damage(msg: DamageEntitySMSG) -> void:
	var layer := DamageTagLayer.get_instance()
	if layer != null:
		layer.show_damage_over(msg, _damage_tag_anchor)


func update_health(msg: HealthComponentSMSG) -> void:
	_health_bar.update_health(msg)


func update_mana(msg: ManaComponentSMSG) -> void:
	_health_bar.update_mana(msg)


func enter_combat() -> void:
	_health_bar.enter_combat()


func update_casting(msg: CastingComponentSMSG) -> void:
	_make_cast_bar().update_casting(msg)


func predict_cast(seconds: float) -> void:
	_make_cast_bar().predict_cast(seconds)


func finish_casting() -> void:
	if _cast_bar != null:
		_cast_bar.finish_casting()


func interrupt_casting() -> void:
	if _cast_bar != null:
		_cast_bar.interrupt_casting()


func clear_casting() -> void:
	if _cast_bar != null:
		_cast_bar.clear_casting()


## Played over standing only: a body on the move keeps its legs.
func strike(kind: Strike) -> void:
	if _anim_player.current_animation == _WALK_CLIP:
		return
	_anim_player.clear_queue()
	_anim_player.stop(true)
	_anim_player.play(_STRIKE_CLIPS[kind][0], _STRIKE_BLEND_SECONDS, _STRIKE_SPEED)
	for clip: StringName in _STRIKE_CLIPS[kind].slice(1) + [_resting_clip()]:
		_anim_player.queue(clip)


func set_work(work: Work) -> void:
	var was_resting := _anim_player.current_animation == _resting_clip()
	_work = work
	_work_clip_at = 0.0
	set_process(work != Work.NONE)
	_apply_worn_gear()
	if was_resting:
		_play_pose(_resting_clip(), _WORK_BLEND_SECONDS)


## What a body does that is not told anything else.
func _resting_clip() -> StringName:
	return _WORK_CLIPS.get(_work, _IDLE_CLIP)


## Death is entity state, not one of the server's AnimationKinds, so it bypasses
## [method _map_animation_name] entirely. The clip plays through once and its last frame holds the body on the
## ground; [Entity] stops feeding walk/idle in the meantime.
func set_dead(dead: bool) -> void:
	_emote_clips = null
	_health_bar.set_suppressed(dead)
	_body.set_eyes_closed(dead)
	_anim_player.clear_queue()
	_anim_player.play(_DEATH_CLIP if dead else _IDLE_CLIP)


## Until it is dead anew. For a body that still lies there, but not for long.
func open_eyes() -> void:
	_body.set_eyes_closed(false)


## A master's server poses are emotes and gestures like a pickup; IDLE ends the one showing, through its way back
## up, and lets a once clip still playing finish.
func update_animation(msg: AnimationComponentSMSG) -> void:
	var emote := EmoteDB.get_instance().get_emote(msg.Kind)
	var clips: EmoteClips = emote.clips_for(self) if emote != null else _GESTURE_CLIPS.get(msg.Kind.to_upper())
	if Bed.find(msg.OnEntityId) != null:
		clips = _BED_CLIPS
	if clips != null:
		_emote_clips = clips
		clips.start_on(_anim_player)
		return

	if _emote_clips != null:
		_emote_clips.end_on(_anim_player, _resting_clip())
		_emote_clips = null
		return

	_play_pose(_map_animation_name(msg.Kind))


## Called by [Entity] only when the pose changes, never per frame, so walking and standing have to be looping clips.
func update_animation_from_client(animation_name: String) -> void:
	# The heuristic only speaks once no pose is asserted, so whatever emote was showing is over.
	var blend := _OUT_OF_BED_BLEND_SECONDS if _emote_clips == _BED_CLIPS else -1.0
	_emote_clips = null
	var mapped_animation := _map_animation_name(animation_name)
	if _anim_player.current_animation == mapped_animation:
		return

	# A walk that cuts a pickup short must not stand back up into the Idle queued behind it.
	_anim_player.clear_queue()
	_play_pose(mapped_animation, blend)


func _play_pose(clip: StringName, blend_seconds := -1.0) -> void:
	var speed := 1.0
	if clip == _WALK_CLIP:
		speed = _WALK_CLIP_SPEED
	elif clip == _WORK_CLIPS.get(_work):
		speed = _WORK_SPEED
	_anim_player.play(clip, blend_seconds, speed)


func _map_animation_name(server_anim_kind: String) -> StringName:
	var aninmation := server_anim_kind.to_upper()
	if aninmation == "WALK":
		return _WALK_CLIP
	elif aninmation == "IDLE":
		return _resting_clip()
	else:
		printerr("MasterVisual: Unknown server animation: %s" % [server_anim_kind])
		return _IDLE_CLIP


## A body with no name - the intro's, before the player has named theirs - has no tag to show.
func _shows_name_tag() -> bool:
	return (_selected or _hovered) and not _master_name.is_empty()
