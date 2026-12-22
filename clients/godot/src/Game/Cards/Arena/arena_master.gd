class_name ArenaMaster
extends Node3D

## A master as a figure on a plinth, with the health in front of it and its mana as lights around it.

const _BODIES: Array[PackedScene] = [
	preload("res://Game/Master/MaleBody/MaleBody.tscn"),
	preload("res://Game/Master/FemaleBody/FemaleBody.tscn"),
]
const _ORB := preload("res://Game/Cards/Arena/ManaOrb.tscn")
const _MANA_ORDER := ["fire", "water", "earth", "wind", "holy", "shadow", "normal"]
const _IDLE := &"Idle"
const _STRIKE := &"Sword_Attack"
const _CAST := &"Ranged_Magic_Raise"
const _HURT := &"Hit_Chest"
const _FALL := &"Death01"
const _CHEER := &"Cheering"
const _BLEND := 0.12
const _FIGURE_SCALE := 1.12

const _QUIET := Color(0.30, 0.34, 0.38)
const _LOW_HEALTH := 5

@export var figure: Node3D
@export var ring: MeshInstance3D
@export var medallion: Node3D
@export var health_label: Label3D
@export var orbs: Node3D
@export var target_light: MeshInstance3D
## The player looks over the shoulder of the own master.
@export var is_seen_from_behind := false
## What the mouse has to be over to mean this master, around this node.
@export var pick_box := AABB(Vector3(-0.7, 0.0, -0.6), Vector3(1.4, 1.8, 1.7))

var health := 0

var _body: MasterBody
var _ring_material: StandardMaterial3D
var _is_active := false
var _light := 0.0
var _orb_of: Dictionary[String, Node3D] = {}
var _has_fallen := false


func _ready() -> void:
	_ring_material = ring.get_active_material(0).duplicate()
	ring.set_surface_override_material(0, _ring_material)
	target_light.visible = false
	figure.rotation.y = PI if is_seen_from_behind else 0.0


func _process(delta: float) -> void:
	var seconds := Time.get_ticks_msec() / 1000.0
	_light = move_toward(_light, 1.0 if _is_active else 0.0, delta * 2.0)
	var pulse := 0.8 + 0.2 * sin(seconds * 2.4)
	_ring_material.albedo_color = _QUIET.lerp(UiStyle.ACCENT, _light)
	_ring_material.emission = UiStyle.ACCENT
	_ring_material.emission_energy_multiplier = _light * 2.2 * pulse
	target_light.rotation.y = seconds * 0.8

	# Beside the figure, right and left in turn and each pair further back: clear of the health and of the body.
	var i := 0
	for element in _orb_of:
		var back := floorf(i / 2.0) * 0.55
		var side := 1.0 if i % 2 == 0 else -1.0
		_orb_of[element].position = Vector3(side * cos(back) * 0.82, 0.42 + 0.07 * sin(seconds * 1.6 + i * 1.9), -sin(back) * 0.75)
		i += 1


## [param look] is how the master stands in the world; null shows a master nobody has seen.
func show_look(look: MasterVisualComponentSMSG, gear: Array[ItemResource]) -> void:
	if _body != null:
		_body.queue_free()
	_body = _BODIES[look.Body if look != null else 0].instantiate()
	_body.scale = Vector3.ONE * _FIGURE_SCALE
	figure.add_child(_body)
	if look != null:
		_body.show_look(look.Face, look.Hair, look.HairColor, look.SkinColor)
	else:
		_body.show_look(0, 1, Color(0.35, 0.22, 0.14), Color(0.87, 0.68, 0.55))
	if gear.size() == 2:
		_body.held_gear.hold(gear[0], gear[1])
	_has_fallen = false
	_body.anim_player.play(_IDLE)
	_body.anim_player.seek(randf() * 2.0)


func set_active(active: bool) -> void:
	_is_active = active


func set_targeted(targeted: bool) -> void:
	target_light.visible = targeted


## The number alone; [method take_change] also plays what it means.
func show_health(value: int) -> void:
	health = value
	health_label.text = str(value)
	health_label.modulate = Color(1.0, 0.5, 0.42) if value <= _LOW_HEALTH else Color.WHITE


func take_change(value: int) -> void:
	var is_hurt := value < health
	show_health(value)
	var pop := create_tween()
	pop.tween_property(medallion, "scale", Vector3.ONE * 1.45, 0.08)
	pop.tween_property(medallion, "scale", Vector3.ONE, 0.3).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	if is_hurt:
		_play(_HURT, 1.3)


func show_mana(pool: Dictionary) -> void:
	for element in _orb_of.keys():
		if pool.get(element, 0) <= 0:
			_orb_of[element].queue_free()
			_orb_of.erase(element)
	for element: String in _MANA_ORDER:
		var amount: int = pool.get(element, 0)
		if amount <= 0:
			continue
		if not _orb_of.has(element):
			var orb: ManaOrb = _ORB.instantiate()
			orbs.add_child(orb)
			orb.set_color(CardFace.ELEMENT_COLORS.get(element, CardFace.ELEMENT_COLORS["normal"]))
			_orb_of[element] = orb
		(_orb_of[element] as ManaOrb).show_amount(amount)


func strike() -> void:
	_play(_STRIKE, 1.5)


func cast() -> void:
	_play(_CAST, 1.6)


func fall() -> void:
	_has_fallen = true
	_body.anim_player.clear_queue()
	_body.anim_player.play(_FALL, _BLEND)
	_body.set_eyes_closed(true)


func cheer() -> void:
	_play(_CHEER, 1.0)


func _play(clip: StringName, speed: float) -> void:
	if _body == null or _has_fallen:
		return
	var player := _body.anim_player
	player.clear_queue()
	player.stop(true)
	player.play(clip, _BLEND, speed)
	player.queue(_IDLE)


## Where a blow lands, and where an arrow points.
func heart() -> Vector3:
	return global_position + Vector3(0, 0.75, 0)


func hit_distance(from: Vector3, direction: Vector3) -> float:
	var hit = (global_transform * pick_box).intersects_ray(from, direction)
	return from.distance_to(hit) if hit != null else INF
