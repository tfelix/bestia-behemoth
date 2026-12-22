class_name BoosterCard
extends Control

## One card out of a booster pack: it lies face down until [method turn_over] swings it round, and
## [method settle] then leaves a plain [CardFace] in its place.

signal pressed(card: BoosterCard)

## Room around the card for its glow and for the corners that swing out, in card widths.
const _MARGIN := 0.55
const _SPARKS := {"UNCOMMON": 70, "RARE": 190, "ULTRA_RARE": 300}
const _COMMON_SPARKS := 26
## The stone in the back of a card that is not a foil.
const _PLAIN_GEM := Color(0.55, 0.35, 1.0)
## The colour the glow fades out into; its inner colour is [constant CardFace.RARITY_COLORS].
const _OUTER_GLOW := {
	"UNCOMMON": Color(0.25, 0.5, 0.95),
	"RARE": Color(1.0, 0.45, 0.1),
	"ULTRA_RARE": Color(0.3, 0.55, 1.0),
}
## How much a card swings with the mouse, and how much it sways on its own, in radians.
const _HOVER_TILT := 0.5
const _SWAY := 0.05

var rules_id := 0
var rarity := ""
var is_revealed := false
## Where the middle of the card belongs once it is dealt.
var home := Vector2.ZERO

var turn := PI:
	set(value):
		turn = value
		_turn_material.set_shader_parameter("turn", value)
		_turn_material.set_shader_parameter("face_shown", absf(value) < PI * 0.75)

var glow := 0.0:
	set(value):
		glow = value
		_aura.visible = value > 0.0
		(_aura.material as ShaderMaterial).set_shader_parameter("strength", value)
		_turn_material.set_shader_parameter("shadow_strength", 0.6 * clampf(1.0 - value, 0.0, 1.0))

var center: Vector2:
	get:
		return position + size / 2.0
	set(value):
		position = value - size / 2.0

## Whether the card leaves glitter behind it.
var is_flying := false:
	set(value):
		is_flying = value
		_trail.emitting = value

## Whether light streams into the card.
var is_gathering := false:
	set(value):
		is_gathering = value
		_gather.emitting = value

var _tilt := Vector2.ZERO
var _sway_offset := randf() * TAU
var _hovered := false
var _face: CardFace
## The face the turning card shows, drawn into [member _face_view].
var _turning_face: CardFace
var _face_view: SubViewport

@onready var _aura: ColorRect = $Aura
@onready var _sparks: CPUParticles2D = $Sparks
@onready var _trail: CPUParticles2D = $Trail
@onready var _embers: CPUParticles2D = $Embers
@onready var _gather: CPUParticles2D = $Gather
@onready var _twinkle: CPUParticles2D = $Twinkle
@onready var _turning: ColorRect = $Turning
@onready var _turn_material: ShaderMaterial = _turning.material


func _ready() -> void:
	mouse_entered.connect(_set_hovered.bind(true))
	mouse_exited.connect(_set_hovered.bind(false))


## Call once the card is in the tree.
func setup(card_rules_id: int, card_width: int) -> void:
	rules_id = card_rules_id
	rarity = CardCatalog.rarity(rules_id)
	turn = PI
	glow = 0.0

	var color: Color = CardFace.RARITY_COLORS.get(rarity, Color.WHITE)
	var aura := _aura.material as ShaderMaterial
	aura.set_shader_parameter("inner_colour", color)
	aura.set_shader_parameter("outer_colour", _OUTER_GLOW.get(rarity, color))
	_sparks.amount = _SPARKS.get(rarity, _COMMON_SPARKS)
	for emitter: CPUParticles2D in [_sparks, _embers, _gather]:
		emitter.color = color
	_twinkle.color = color.lightened(0.6)
	_turn_material.set_shader_parameter("gem", color if is_foil() else _PLAIN_GEM)
	_turn_material.set_shader_parameter("gem_light", 1.0 if is_foil() else 0.45)
	fit(card_width)


## Resizes the card, for a window that changed its size.
func fit(card_width: int) -> void:
	size = Vector2(card_width, roundf(card_width * CardFace.ASPECT))
	pivot_offset = size / 2.0
	var room := Vector2.ONE * card_width * _MARGIN
	for rect: ColorRect in [_aura, _turning]:
		rect.position = -room
		rect.size = size + room * 2.0
		(rect.material as ShaderMaterial).set_shader_parameter("card_share", size / rect.size)
	for emitter: CPUParticles2D in [_sparks, _trail, _embers, _gather, _twinkle]:
		emitter.position = size / 2.0
		emitter.emission_rect_extents = size * 0.46
	_gather.emission_sphere_radius = size.y * 1.15
	if _face != null:
		_face.width = card_width


func is_foil() -> bool:
	return CardFace.foil_of(rules_id) != null


func is_settled() -> bool:
	return _face != null


## Swings the card face up over [param half_turns], an odd number. The face is drawn [param face_width] wide, so it
## stays sharp on a card shown larger than it is.
func turn_over(half_turns: int, seconds: float, face_width: int) -> Tween:
	is_revealed = true
	_hovered = false
	_draw_face(face_width)
	turn = PI * half_turns
	var tween := create_tween()
	tween.tween_property(self, "turn", 0.0, seconds).set_trans(Tween.TRANS_CUBIC)\
			.set_ease(Tween.EASE_IN_OUT if half_turns == 1 else Tween.EASE_OUT)
	return tween


func burst() -> void:
	_sparks.restart()


## A foil card's own lights, which stay on once it is dealt.
func kindle() -> void:
	_embers.emitting = is_foil()
	_twinkle.emitting = is_foil()


## Swaps the turned picture for a real card face, whose text is drawn for its size.
func settle() -> void:
	if _face != null:
		return
	_face = CardFace.new()
	_face.rules_id = rules_id
	_face.width = int(size.x)
	_face.mouse_filter = Control.MOUSE_FILTER_PASS
	add_child(_face)
	move_child(_face, _twinkle.get_index())
	_face.lean = _tilt
	_turn_material.set_shader_parameter("shadow_only", true)
	if _face_view != null:
		_face_view.queue_free()
		_face_view = null
		_turning_face = null


## Hovering then shows the card larger. Left off while cards are still being turned, as the preview would cover them.
func allow_preview() -> void:
	if _face != null:
		_face.preview_on_hover = true


func _process(delta: float) -> void:
	if is_settled():
		return
	var seconds := Time.get_ticks_msec() / 1000.0 + _sway_offset
	var wanted := Vector2(sin(seconds * 1.3), cos(seconds * 0.9)) * _SWAY
	if _hovered:
		wanted = (get_local_mouse_position() / size - Vector2(0.5, 0.5)) * Vector2(_HOVER_TILT, -_HOVER_TILT)
	_tilt = _tilt.lerp(wanted, 1.0 - exp(-delta * 10.0))
	_turn_material.set_shader_parameter("tilt", _tilt)
	if _turning_face != null:
		_turning_face.lean = Vector2(turn, 0.0) + _tilt


func _gui_input(event: InputEvent) -> void:
	var click := event as InputEventMouseButton
	if click != null and click.pressed and click.button_index == MOUSE_BUTTON_LEFT:
		accept_event()
		pressed.emit(self)


func _draw_face(face_width: int) -> void:
	_face_view = SubViewport.new()
	_face_view.size = Vector2i(face_width, roundi(face_width * CardFace.ASPECT))
	_face_view.transparent_bg = true
	_face_view.disable_3d = true
	_face_view.gui_disable_input = true
	_face_view.render_target_update_mode = SubViewport.UPDATE_ALWAYS
	_turning_face = CardFace.new()
	_turning_face.rules_id = rules_id
	_turning_face.width = face_width
	_face_view.add_child(_turning_face)
	add_child(_face_view)
	# It leans with the turning card, not on its own.
	_turning_face.set_process(false)
	_turn_material.set_shader_parameter("face", _face_view.get_texture())


func _set_hovered(hovered: bool) -> void:
	_hovered = hovered and not is_revealed
