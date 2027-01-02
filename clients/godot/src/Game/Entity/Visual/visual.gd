extends Node3D
class_name Visual


## What a left click on this visual is for. MouseStateDefault may still change it with what the client knows of
## the entity right now, e.g. a warded creature is only selected and a friendly one is talked to.
enum ClickAction { NONE, SELECT, INTERACT, ATTACK }

## How a body acts on another, see [method strike].
enum Strike { BLOW, SHOT, SPELL }

## What a body does over a while, see [method set_work].
enum Work {
	NONE, DIGGING, MINING, BUILDING, SMITHING, FIRING, SAWING, COOKING, BREWING, CUTTING, ENCHANTING, HANDIWORK
}

## The body's meshes changed after it was built, such as a weapon drawn into a hand.
signal meshes_changed

## The work under way lands a blow: now bits may fly.
signal work_struck

var ChatText = preload("res://Game/Entity/ChatText/ChatText.tscn")

const _CAST_BAR := preload("res://Game/VFX/CastBar/CastBar.tscn")
const _CHAT_NODE_NAME = "ChatText"
const _LUNGE_METRES := 0.25
const _WORK_BLOW_EVERY_SECONDS := 1.1
## At a station, where the same body may stand for hours.
const _CRAFT_BLOW_EVERY_SECONDS := 2.6
## From the start of a strike until it hits.
const _WORK_BLOW_LANDS_SECONDS := 0.2

var _lunge: Tween = null
## Repeats the blows of a body that has no clip for its work, null while it does none.
var _work_blows: Tween = null
## Null until [method _make_cast_bar].
var _cast_bar: CastBar = null

## Set by whoever designs the scene, so how a thing reacts under the cursor lives next to how it looks.
@export var default_click_action: ClickAction = ClickAction.NONE

## The face shown beside this one's lines in the dialog box. None hides the box.
@export var dialog_portrait: Texture2D


func show_damage(_msg: DamageEntitySMSG) -> void:
	pass


func update_health(_msg: HealthComponentSMSG) -> void:
	pass


## Only for the player's own entities: [Entity] keeps everyone else's mana off their bar.
func update_mana(_msg: ManaComponentSMSG) -> void:
	pass


## One of the player's own entities struck or was struck at, so its bar should show.
func enter_combat() -> void:
	pass


func update_animation(_msg: AnimationComponentSMSG) -> void:
	pass


## Client-side animation state, driven by [Entity] every frame it moves or comes to rest.
func update_animation_from_client(_animation_name: String) -> void:
	pass


## How fast this entity walks right now, told again whenever it changes, mid-walk included.
func set_walk_speed(_metres_per_second: float) -> void:
	pass


## Drops this entity into its death pose, or picks it back up. Only player-owned entities are ever
## told this - a wild mob is destroyed on death and gets [method vanish] instead.
func set_dead(_dead: bool) -> void:
	pass


## Puts the bar where the scene has a placeholder for it. Most bodies never cast, and a bar has a viewport of its own.
func _make_cast_bar() -> CastBar:
	if _cast_bar == null:
		_cast_bar = ($CastBar as InstancePlaceholder).create_instance(true, _CAST_BAR)
	return _cast_bar


## Shows/updates the cast bar while this entity channels a skill.
func update_casting(_msg: CastingComponentSMSG) -> void:
	pass


## Shows the bar of a cast the server has not confirmed yet, due to end in [param seconds].
func predict_cast(_seconds: float) -> void:
	pass


## The cast went off.
func finish_casting() -> void:
	pass


## The cast was broken off.
func interrupt_casting() -> void:
	pass


## Hides the cast bar without saying how the cast ended.
func clear_casting() -> void:
	pass


## One blow, shot or spell let go. A body with no clip for it lunges at what it faces.
func strike(_kind: Strike) -> void:
	if _lunge != null and _lunge.is_running():
		return
	var rest := position
	var forward := (basis.z * Vector3(1, 0, 1)).normalized() * _LUNGE_METRES
	_lunge = create_tween()
	_lunge.tween_property(self, "position", rest + forward, 0.07).set_ease(Tween.EASE_OUT)
	_lunge.tween_property(self, "position", rest, 0.13).set_ease(Tween.EASE_IN)


## Goes through the motion of [param work] until told [constant Work.NONE], sending [signal work_struck] with each blow.
## A body with no clip for it strikes over and over.
func set_work(work: Work) -> void:
	if _work_blows != null:
		_work_blows.kill()
		_work_blows = null
	if work == Work.NONE:
		return
	var seconds := _CRAFT_BLOW_EVERY_SECONDS if work >= Work.SMITHING else _WORK_BLOW_EVERY_SECONDS
	_work_blows = create_tween().set_loops()
	_work_blows.tween_callback(strike.bind(Strike.BLOW))
	_work_blows.tween_interval(_WORK_BLOW_LANDS_SECONDS)
	_work_blows.tween_callback(work_struck.emit)
	_work_blows.tween_interval(seconds - _WORK_BLOW_LANDS_SECONDS)


## Shows how far along a construction site is. Only StructureVisual does anything with this.
func update_construction(_msg: ConstructionComponentSMSG) -> void:
	pass


func set_selected(_selected: bool) -> void:
	pass


## Whether the mouse can point at this body. Off for the one the player drives: a click on it is meant for the
## ground behind it.
func set_pickable(_pickable: bool) -> void:
	pass


## How far the body reaches out over the ground it stands on, in metres.
func ground_radius() -> float:
	return 0.4


## Holds the body still while an [EntityFx] effect plays, so it dissolves in one pose.
func set_frozen(frozen: bool) -> void:
	for player: AnimationPlayer in find_children("*", "AnimationPlayer", true, false):
		player.speed_scale = 0.0 if frozen else 1.0


## How far an [EntityFx] effect has dissolved the body, 0 to 1, for what the uber material does not draw.
func set_effect_fade(amount: float) -> void:
	for child in get_children():
		if child is CarriedLight:
			child.set_effect_fade(amount)


func show_chat(msg: ChatSMSG) -> void:
	var chat_anchor = get_node("ChatAnchor")

	if chat_anchor == null:
		printerr("Visual %s received chat but has not ChatAnchor set." % [name])
		return

	for x in chat_anchor.get_children():
		x.queue_free()
	var chat_text = ChatText.instantiate()
	chat_text.chat_msg = msg
	chat_text.name = _CHAT_NODE_NAME
	chat_anchor.add_child(chat_text)
