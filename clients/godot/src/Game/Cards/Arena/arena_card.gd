class_name ArenaCard
extends Node3D

## One card in the arena. It glides to the place [method rest_at] names, and a staged move such as a charge takes over
## for a moment. Its height says what it is doing: it lies on the board, hovers when flying, is lifted when it
## attacks, and comes close to the camera in the hand or on the chain.

## FULL is the whole card with its rules text, FIELD the short one on the board.
enum Look { FULL, FIELD }

const SIZES: Dictionary[int, Vector2] = {Look.FULL: Vector2(1.0, 1.4), Look.FIELD: Vector2(1.3, 1.16)}
## Lies on the board, readable from the player's side.
const LYING := Quaternion(-0.70710678, 0.0, 0.0, 0.70710678)
const FACE_DOWN := Quaternion(0.0, 1.0, 0.0, 0.0)

const _FLYING_HEIGHT := 0.55
const _ATTACKING_HEIGHT := 0.2
const _HOVERED_HEIGHT := 0.14
const _EXHAUSTED_TURN := -0.13
const _PACE := 9.0
const _CHARGE_WIND_UP := 0.24
const _CHARGE_DASH := 0.13
const _CHARGE_RETURN := 0.34

const _GLOW_REACH := 0.22

@export var body: Node3D
@export var slab: MeshInstance3D
@export var glow: MeshInstance3D
@export var strength: Node3D
@export var strength_plate: MeshInstance3D
@export var numbers: Label3D
@export var exhausted_mark: Sprite3D
@export var drowsy_mark: Label3D
@export var venom_mark: Sprite3D
@export var count_mark: Label3D
@export var wind: GPUParticles3D

## The field id on the field, the hand position in the hand, the spell id on the chain.
var id := 0
var rules_id := 0
var seat := 0
var look := Look.FULL
var is_flying := false
var is_hovered := false
var is_attacking := false
## Takes part in no layout any more: it is on its way out.
var is_leaving := false

var _printer: CardPrinter
var _keywords: Array[String] = []
var _home_position := Vector3.ZERO
var _home_rotation := Quaternion.IDENTITY
var _home_scale := 1.0
var _stage: Tween
var _exhausted := 0.0
var _is_exhausted := false
var _glow_strength := 0.0
var _wanted_glow := 0.0
var _phase := randf() * TAU
var _shown_health := 0

static var _glow_materials: Dictionary[int, ShaderMaterial] = {}


## Before the card enters the tree.
func setup(printer: CardPrinter, card_rules_id: int, card_look: Look) -> void:
	_printer = printer
	rules_id = card_rules_id
	look = card_look


func _ready() -> void:
	_dress()


func _process(delta: float) -> void:
	var seconds := Time.get_ticks_msec() / 1000.0 + _phase
	if not is_staged():
		var share := 1.0 - exp(-delta * _PACE)
		position = position.lerp(_home_position, share)
		quaternion = quaternion.slerp(_home_rotation, share).normalized()
		scale = scale.lerp(Vector3.ONE * _home_scale, share)

	var lies := look == Look.FIELD and not is_leaving
	var height := 0.0
	var sway := Vector2.ZERO
	if lies and is_flying:
		height = _FLYING_HEIGHT + 0.07 * sin(seconds * 1.7)
		sway = Vector2(0.05 * sin(seconds * 1.1), 0.045 * cos(seconds * 1.4))
	if lies and is_attacking:
		height += _ATTACKING_HEIGHT
	if lies and is_hovered:
		height += _HOVERED_HEIGHT
	var quick := 1.0 - exp(-delta * 10.0)
	body.position.z = lerpf(body.position.z, height, quick)
	var turned := _EXHAUSTED_TURN if lies and _is_exhausted and not is_attacking else 0.0
	body.rotation = body.rotation.lerp(Vector3(sway.x, sway.y, turned), quick)

	_exhausted = move_toward(_exhausted, 1.0 if _is_exhausted and not is_attacking else 0.0, delta * 4.0)
	slab.set_instance_shader_parameter(&"exhausted", _exhausted)
	exhausted_mark.modulate.a = _exhausted * 0.75
	exhausted_mark.visible = _exhausted > 0.01
	if drowsy_mark.visible:
		drowsy_mark.position.y = 0.36 + 0.05 * sin(seconds * 1.5)
		drowsy_mark.modulate.a = 0.65 + 0.3 * sin(seconds * 1.5 + 0.8)

	_glow_strength = move_toward(_glow_strength, _wanted_glow, delta * 5.0)
	glow.visible = _glow_strength > 0.01
	glow.set_instance_shader_parameter(&"glow", _glow_strength * (0.88 + 0.12 * sin(seconds * 3.0)))


# --- Look -----------------------------------------------------------------------------------------------------------


func change_look(new_look: Look) -> void:
	if look == new_look:
		return
	look = new_look
	_dress()


## Turns a card the player could not see into a known one.
func reveal(card_rules_id: int) -> void:
	rules_id = card_rules_id
	_dress()


## A card of the field that goes back to a hand.
func lift_off() -> void:
	is_attacking = false
	is_flying = false
	change_look(Look.FULL)


func set_keywords(keywords: Array[String]) -> void:
	if keywords == _keywords:
		return
	_keywords = keywords
	is_flying = "flying" in keywords
	wind.emitting = is_flying and look == Look.FIELD
	if look == Look.FIELD:
		_dress()


## [param attack] and [param health] as they are now, against the ones printed on the card.
func show_strength(attack: int, health: int) -> void:
	var card := CardCatalog.card(rules_id)
	strength.visible = look == Look.FIELD
	numbers.text = "%d/%d" % [attack, health]
	_shown_health = health
	var printed_attack := int(card.get("attack", 0))
	var printed_health := int(card.get("health", 0))
	if health < printed_health:
		numbers.modulate = Color(1.0, 0.45, 0.38)
	elif attack > printed_attack or health > printed_health:
		numbers.modulate = Color(0.55, 1.0, 0.6)
	else:
		numbers.modulate = Color.WHITE


func shown_health() -> int:
	return _shown_health


func show_state(exhausted: bool, drowsy: bool, venomed: bool) -> void:
	_is_exhausted = exhausted
	drowsy_mark.visible = drowsy
	venom_mark.visible = venomed


## How many like cards lie in this pile, on its top card only. 0 hides it.
func show_count(count: int) -> void:
	count_mark.visible = count > 1
	count_mark.text = "×%d" % count


func set_ring(ring: BoardCard.Ring) -> void:
	_wanted_glow = 0.0 if ring == BoardCard.Ring.NONE else 1.0
	if ring != BoardCard.Ring.NONE:
		glow.set_instance_shader_parameter(&"glow_colour", BoardCard.RING_COLORS[ring])


func is_ringed() -> bool:
	return _wanted_glow > 0.0


## Close to the camera a card would throw its shadow over half the board.
func set_casts_shadow(casts: bool) -> void:
	slab.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON if casts else GeometryInstance3D.SHADOW_CASTING_SETTING_OFF


func element_color() -> Color:
	var element: String = CardCatalog.card(rules_id).get("element", "normal")
	return CardFace.ELEMENT_COLORS.get(element, CardFace.ELEMENT_COLORS["normal"])


func _dress() -> void:
	var size: Vector2 = SIZES[look]
	slab.mesh = CardSlab.of(size)
	var face := _printer.back()
	if rules_id != 0:
		face = _printer.full(rules_id) if look == Look.FULL else _printer.field(rules_id, _keywords)
	slab.set_surface_override_material(CardSlab.Side.FACE, face)
	slab.set_surface_override_material(CardSlab.Side.BACK, _printer.back())
	slab.set_surface_override_material(CardSlab.Side.RIM, _printer.rim())
	(glow.mesh as QuadMesh).size = size + Vector2.ONE * 2.0 * _GLOW_REACH
	glow.material_override = _glow_material(glow.material_override)
	strength.visible = strength.visible and look == Look.FIELD
	if look == Look.FULL:
		show_state(false, false, false)
		show_count(0)
	wind.emitting = is_flying and look == Look.FIELD


func _glow_material(any: ShaderMaterial) -> ShaderMaterial:
	if not _glow_materials.has(look):
		var light: ShaderMaterial = any.duplicate()
		light.set_shader_parameter(&"card_size", SIZES[look])
		light.set_shader_parameter(&"reach", _GLOW_REACH)
		_glow_materials[look] = light
	return _glow_materials[look]


# --- Moving ---------------------------------------------------------------------------------------------------------


func rest_at(place: Vector3, facing: Quaternion, size: float = 1.0) -> void:
	_home_position = place
	_home_rotation = facing
	_home_scale = size


## Where it lies when nothing moves it.
func home() -> Vector3:
	return _home_position


## Puts the card there at once.
func appear_at(place: Vector3, facing: Quaternion, size: float = 1.0) -> void:
	rest_at(place, facing, size)
	position = place
	quaternion = facing
	scale = Vector3.ONE * size


## Jumps to where it was sent.
func settle() -> void:
	appear_at(_home_position, _home_rotation, _home_scale)


## Glides from there to where it was sent.
func start_from(place: Vector3, facing: Quaternion, size: float) -> void:
	position = place
	quaternion = facing
	scale = Vector3.ONE * size


func is_staged() -> bool:
	return _stage != null and _stage.is_running()


## Flies to a place in an arc of [param arc] metres above the straight way.
func fly(place: Vector3, facing: Quaternion, size: float, seconds: float, arc: float) -> Tween:
	var from := position
	var from_facing := quaternion
	var from_size := scale.x
	rest_at(place, facing, size)
	var stage := _new_stage()
	stage.tween_method(func(t: float) -> void:
		position = from.lerp(place, t) + Vector3.UP * arc * 4.0 * t * (1.0 - t)
		quaternion = from_facing.slerp(facing, t).normalized()
		scale = Vector3.ONE * lerpf(from_size, size, t), 0.0, 1.0, seconds)\
			.set_trans(Tween.TRANS_SINE).set_ease(Tween.EASE_IN_OUT)
	return stage


## [method fly] to where [method rest_at] has sent it last.
func fly_home(seconds: float, arc: float) -> Tween:
	return fly(_home_position, _home_rotation, _home_scale, seconds, arc)


## Draws back, rams [param target] and comes home. [param on_hit] runs at the moment of the blow.
func charge(target: Vector3, on_hit: Callable, speed: float = 1.0) -> Tween:
	var from := position
	var way := target - from
	way.y = 0.0
	var towards := way.normalized()
	var raised := from - towards * 0.45 + Vector3.UP * 0.75
	# The card stops where its front edge meets the target.
	var struck := target - towards * minf(way.length() * 0.4, 0.75) + Vector3.UP * 0.28
	var tip := towards.cross(Vector3.UP).normalized()
	var nose_up := Quaternion(tip, 0.5) * LYING
	var nose_down := Quaternion(tip, -0.35) * LYING
	var stage := _new_stage()
	stage.set_speed_scale(speed)
	stage.tween_property(self, "position", raised, _CHARGE_WIND_UP).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)
	stage.parallel().tween_property(self, "quaternion", nose_up, _CHARGE_WIND_UP).set_ease(Tween.EASE_OUT)
	stage.tween_property(self, "position", struck, _CHARGE_DASH).set_trans(Tween.TRANS_QUAD).set_ease(Tween.EASE_IN)
	stage.parallel().tween_property(self, "quaternion", nose_down, _CHARGE_DASH)
	stage.tween_callback(on_hit)
	stage.tween_interval(0.05)
	stage.tween_property(self, "position", from, _CHARGE_RETURN).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_OUT)
	stage.parallel().tween_property(self, "quaternion", LYING, _CHARGE_RETURN).set_ease(Tween.EASE_OUT)
	return stage


## Knocked away from [param blow_from], with a white flash.
func flinch(blow_from: Vector3) -> void:
	flash(Color(1, 1, 1), 0.7)
	var away := position - blow_from
	away.y = 0.0
	var knocked := create_tween()
	var tip := away.normalized().cross(Vector3.UP).normalized()
	var facing := quaternion
	knocked.tween_property(self, "quaternion", Quaternion(tip, 0.3) * facing, 0.06)
	knocked.tween_property(self, "quaternion", facing, 0.25).set_trans(Tween.TRANS_BACK).set_ease(Tween.EASE_OUT)


func flash(color: Color, strength_share: float) -> void:
	var lit := create_tween()
	lit.tween_method(func(a: float) -> void: slab.set_instance_shader_parameter(&"flash_colour", Color(color, a)), strength_share, 0.0, 0.35)


## Burns to nothing where it is, then frees itself.
func burn_away(color: Color, seconds: float) -> Tween:
	leave()
	slab.set_instance_shader_parameter(&"burn_colour", color)
	var burning := create_tween()
	burning.tween_method(func(t: float) -> void: slab.set_instance_shader_parameter(&"dissolve", t), 0.0, 1.0, seconds)
	burning.tween_callback(queue_free)
	return burning


## Takes everything off the card but its face, for its last moves.
func leave() -> void:
	is_leaving = true
	is_hovered = false
	set_ring(BoardCard.Ring.NONE)
	strength.visible = false
	drowsy_mark.visible = false
	venom_mark.visible = false
	count_mark.visible = false
	wind.emitting = false


func _new_stage() -> Tween:
	if _stage != null:
		_stage.kill()
	_stage = create_tween()
	return _stage


# --- Picking --------------------------------------------------------------------------------------------------------


## How far along the ray the card's face is hit; INF where the ray misses it.
func hit_distance(from: Vector3, direction: Vector3) -> float:
	return plate_hit(body.global_transform, SIZES[look], from, direction)


## The same for a card of [param size] standing at [param at].
static func plate_hit(at: Transform3D, size: Vector2, from: Vector3, direction: Vector3) -> float:
	var hit = Plane(at.basis.z.normalized(), at.origin).intersects_ray(from, direction)
	if hit == null:
		return INF
	var local: Vector3 = at.affine_inverse() * (hit as Vector3)
	if absf(local.x) > size.x / 2.0 or absf(local.y) > size.y / 2.0:
		return INF
	return from.distance_to(hit)
