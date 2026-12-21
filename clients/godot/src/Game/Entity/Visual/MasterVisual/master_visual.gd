class_name MasterVisual extends Visual

const CarriedLightScn := preload("res://Game/Entity/Visual/MasterVisual/CarriedLight/CarriedLight.tscn")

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
@export var held_gear: HeldGear

@onready var _anim_player: AnimationPlayer = $Mage/AnimationPlayer
@onready var _cast_bar: CastBar = $CastBar
@onready var _name_tag = $NameTag
@onready var _health_bar: HealthBar = $HealthBar
@onready var _damage_tag_anchor: Node3D = $DamageTagAnchor
@onready var _skeleton: Skeleton3D = $Mage/Rig/Skeleton3D
@onready var _left_hand: Node3D = $Mage/Rig/Skeleton3D/handslot_l

var _look: MasterVisualComponentSMSG = null
var _worn_gear: WornGearComponentSMSG = null
var _parts: MasterParts = null
## Made on the first light worn, then kept and only switched, since a torch is put on every evening.
var _carried_light: CarriedLight = null
## A Luminance enchantment's light, made on the first one worn.
var _glow: LuminanceGlow = null
## The emote this body is showing, so IDLE can stand it back up rather than snap.
var _emote_clips: EmoteClips = null

const _IDLE_CLIP := &"Idle"

const _STRIKE_CLIPS := {
	Strike.BLOW: &"1H_Melee_Attack_Chop",
	Strike.SHOT: &"2H_Ranged_Shoot",
	Strike.SPELL: &"Spellcast_Shoot",
}
const _STRIKE_BLEND_SECONDS := 0.06
## The clips wind up slowly; a blow has to be seen by the time its number is.
const _STRIKE_SPEED := 1.6

## The server's gestures - poses played once like an emote, but no player asks for them, so they are not in [EmoteDB].
static var _GESTURE_CLIPS := {
	"PICK_UP": _once(&"PickUp"),
}


static func _once(clip: StringName) -> EmoteClips:
	var clips := EmoteClips.new()
	clips.enter = clip
	return clips


## Every body type is a set of parts on the Mage's rig, so the Mage's skeleton and animations serve all.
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
	_apply_name_tag()
	_apply_look()


## The Mage's own meshes are hidden in the scene; these parts replace them.
func _apply_look() -> void:
	if _look == null or _skeleton == null:
		return
	if _parts == null:
		_parts = MasterParts.new()
		_skeleton.add_child(_parts)
	_parts.show_look(_look.Body, _look.Face, _look.Hair, _look.HairColor, _look.SkinColor)
	_apply_worn_gear()


func update_worn_gear(msg: WornGearComponentSMSG) -> void:
	_worn_gear = msg
	_apply_worn_gear()


## Gear whose item names no part is not drawn yet, but it can still hide the hair.
func _apply_worn_gear() -> void:
	if _worn_gear == null or _parts == null:
		return
	var parts: Array[String] = []
	var hide_hair := false
	var light: ItemResource = null
	var in_hand := {}
	for i in _worn_gear.ItemIds.size():
		var item := ItemDB.get_instance().get_item(_worn_gear.ItemIds[i])
		if item == null:
			continue
		if item.worn_part != "":
			parts.append(item.worn_part)
		hide_hair = hide_hair or item.hides_hair
		if EquipmentSlot.from_item_value(item.equip_slot) == EquipmentSlot.Slot.LIGHT_SOURCE:
			light = item
		# By the slot it is worn in, not the item's own: a second sword goes into the left hand.
		in_hand[_worn_gear.Slots[i]] = item
	_parts.wear(parts, hide_hair)
	if held_gear.hold(in_hand.get(EquipmentSlot.Slot.RIGHT_HAND), in_hand.get(EquipmentSlot.Slot.LEFT_HAND)):
		meshes_changed.emit()
	_carry_light(light)
	_glow = LuminanceGlow.shown_on(self, _glow, _worn_gear.GlowMetres)


func _carry_light(light: ItemResource) -> void:
	if _carried_light == null:
		if light == null:
			return
		_carried_light = CarriedLightScn.instantiate()
		add_child(_carried_light)
		_carried_light.follow(_left_hand)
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
	_cast_bar.update_casting(msg)


func predict_cast(seconds: float) -> void:
	_cast_bar.predict_cast(seconds)


func finish_casting() -> void:
	_cast_bar.finish_casting()


func interrupt_casting() -> void:
	_cast_bar.interrupt_casting()


func clear_casting() -> void:
	_cast_bar.clear_casting()


## Played over standing only: a body on the move keeps its legs.
func strike(kind: Strike) -> void:
	if _anim_player.current_animation == &"Walking_A":
		return
	_anim_player.clear_queue()
	_anim_player.stop(true)
	_anim_player.play(_STRIKE_CLIPS[kind], _STRIKE_BLEND_SECONDS, _STRIKE_SPEED)
	_anim_player.queue(_IDLE_CLIP)


## Death is entity state, not one of the server's AnimationKinds, so it bypasses
## [method _map_animation_name] entirely. Death_A plays through once and Death_A_Pose holds the body
## on the ground; [Entity] stops feeding walk/idle in the meantime.
func set_dead(dead: bool) -> void:
	_emote_clips = null
	_health_bar.set_suppressed(dead)
	if not dead:
		if _anim_player.has_animation("Idle"):
			_anim_player.play("Idle")
		return

	if _anim_player.has_animation("Death_A"):
		_anim_player.play("Death_A")
		if _anim_player.has_animation("Death_A_Pose"):
			_anim_player.queue("Death_A_Pose")


## A master's server poses are emotes and gestures like a pickup; IDLE ends the one showing, through its way back
## up, and lets a once clip still playing finish.
func update_animation(msg: AnimationComponentSMSG) -> void:
	var emote := EmoteDB.get_instance().get_emote(msg.Kind)
	var clips: EmoteClips = emote.clips_for(self) if emote != null else _GESTURE_CLIPS.get(msg.Kind.to_upper())
	if clips != null:
		_emote_clips = clips
		clips.start_on(_anim_player)
		return

	if _emote_clips != null:
		_emote_clips.end_on(_anim_player, _IDLE_CLIP)
		_emote_clips = null
		return

	var mapped_animation = _map_animation_name(msg.Kind)

	if _anim_player.has_animation(mapped_animation):
		_anim_player.play(mapped_animation)


## Called by [Entity] only when the pose changes, never per frame: Walking_A is told once at the first step,
## so it is set to loop in Mage.glb's import settings, or it would play one stride and freeze on the last frame.
func update_animation_from_client(animation_name: String) -> void:
	# The heuristic only speaks once no pose is asserted, so whatever emote was showing is over.
	_emote_clips = null
	var mapped_animation = _map_animation_name(animation_name)
	if _anim_player.current_animation == mapped_animation:
		return

	# A walk that cuts a pickup short must not stand back up into the Idle queued behind it.
	_anim_player.clear_queue()
	if _anim_player.has_animation(mapped_animation):
		_anim_player.play(mapped_animation)


func _map_animation_name(server_anim_kind: String) -> String:
	var aninmation := server_anim_kind.to_upper()
	if aninmation == "WALK":
		return "Walking_A"
	elif aninmation == "IDLE":
		return "Idle"
	else:
		printerr("MasterVisual: Unknown server animation: %s" % [server_anim_kind])
		return "Idle"


## A body with no name - the intro's, before the player has named theirs - has no tag to show.
func _shows_name_tag() -> bool:
	return (_selected or _hovered) and not _master_name.is_empty()
