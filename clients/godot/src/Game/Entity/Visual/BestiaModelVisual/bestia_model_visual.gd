class_name BestiaModelVisual extends BestiaVisual
## A species with a modelled body. The model's own player has the poses and the blows; the scene's player only fades
## the body in and out. Each species inherits BestiaModelVisual.tscn and hangs its model under Body.

## The columns of a species' face atlas, the same in every model.
enum Face { OPEN, CLOSED, HURT, ATTACK }

const _WALK_CLIP := &"Walk"
const _HIT_CLIP := &"Hit"
const _DEATH_CLIP := &"Death"
const _STRIKE_CLIPS := {Strike.BLOW: &"Attack", Strike.SHOT: &"Attack", Strike.SPELL: &"Cast"}
## Every other clip shows the open face, and blinks.
const _CLIP_FACES := {
	&"Sleep": Face.CLOSED,
	&"Death": Face.CLOSED,
	&"Hit": Face.HURT,
	&"Attack": Face.ATTACK,
	&"Cast": Face.ATTACK,
}
const _STRIKE_BLEND_SECONDS := 0.05
const _BLINK_SECONDS := 0.12
const _SHORTEST_BLINK_PAUSE_SECONDS := 2.0
const _LONGEST_BLINK_PAUSE_SECONDS := 6.0

## The mesh with the face atlas in its material. Empty for a species without one.
@export var face_mesh: GeometryInstance3D
## The speed the Walk clip was made for, in m/s: at this speed it plays as it was authored.
@export var walk_clip_speed := 4.0
## How far the body reaches out over the ground, for the grass it pushes aside.
@export var footprint_metres := 0.5
@export var blink_timer: Timer

var _walk_speed := 0.0
var _shown_face := Face.OPEN


func _ready() -> void:
	super()
	clip_player.current_animation_changed.connect(_on_clip_changed)
	clip_player.play(_IDLE_ANIM)
	# A group that came into view together must not breathe in step.
	clip_player.seek(randf() * clip_player.current_animation_length)


func set_walk_speed(metres_per_second: float) -> void:
	_walk_speed = metres_per_second
	if is_node_ready() and clip_player.current_animation == _WALK_CLIP:
		# Playing the running clip again keeps its position and only changes the pace.
		clip_player.play(_WALK_CLIP, 0.0, _pace_of(_WALK_CLIP))


func ground_radius() -> float:
	return footprint_metres


func _pace_of(clip: StringName) -> float:
	return _walk_speed / walk_clip_speed if clip == _WALK_CLIP and _walk_speed > 0.0 else 1.0


## A body on the move keeps walking and only lunges.
func strike(kind: Strike) -> void:
	var clip: StringName = _STRIKE_CLIPS[kind]
	if clip_player.current_animation == _WALK_CLIP or not clip_player.has_animation(clip):
		super(kind)
		return
	_play_once(clip)


func show_damage(msg: DamageEntitySMSG) -> void:
	super(msg)
	var hurts := msg.Type == DamageType.NORMAL or msg.Type == DamageType.CRIT
	# Only out of standing still: a flinch must not eat the body's own blow, its steps or its death.
	if hurts and clip_player.current_animation in [_IDLE_ANIM, _HIT_CLIP] and clip_player.has_animation(_HIT_CLIP):
		_play_once(_HIT_CLIP)


func _play_once(clip: StringName) -> void:
	_emote_clips = null
	clip_player.clear_queue()
	clip_player.stop(true)
	clip_player.play(clip, _STRIKE_BLEND_SECONDS)
	clip_player.queue(_IDLE_ANIM)


## An owned bestia's body stays where it fell, so it only takes the pose and does not fade.
func set_dead(dead: bool) -> void:
	_emote_clips = null
	clip_player.clear_queue()
	clip_player.play(_DEATH_CLIP if dead else _IDLE_ANIM)


func vanish(msg: VanishEntitySMSG) -> void:
	if msg.IsDead():
		clip_player.clear_queue()
		clip_player.play(_DEATH_CLIP)
	super(msg)


func _on_clip_changed(clip: StringName) -> void:
	# Empty once a clip has run out: the body keeps its last pose, and the face with it.
	if clip.is_empty():
		return
	_show_face(_CLIP_FACES.get(clip, Face.OPEN))


func _on_blink_timer_timeout() -> void:
	if _shown_face == Face.OPEN:
		_show_face(Face.CLOSED)
		blink_timer.start(_BLINK_SECONDS)
	else:
		_show_face(Face.OPEN)


func _show_face(face: Face) -> void:
	if face_mesh == null:
		return
	_shown_face = face
	face_mesh.set_instance_shader_parameter(&"eye_cell", Vector2(face, 0))
	if face == Face.OPEN:
		blink_timer.start(randf_range(_SHORTEST_BLINK_PAUSE_SECONDS, _LONGEST_BLINK_PAUSE_SECONDS))
	else:
		blink_timer.stop()
