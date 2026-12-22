class_name VfxScene extends Node3D
## One effect of a skill. Starts when it enters the tree and frees itself when it is over.
##
## Its [AnimationPlayer] holds either "play", for an effect that is over by itself, or "open" and "close", for one that
## lasts until [method stop]. One that a script moves instead overrides [method _begin] and [method stop]. Every material
## is local to the scene, because the animations and the palette write to it.

signal finished

## Longest a particle may outlive the animation that emitted it.
const _LAST_PARTICLE_SECONDS := 1.5

## None keeps the colours the scene was built with.
@export var palette: VfxPalette
## 1 is as built. Set it before adding the effect to the tree.
@export_range(0.1, 10.0, 0.05) var size := 1.0
@export_range(0.1, 5.0, 0.05) var speed := 1.0
@export var animation: AnimationPlayer
@export var light: OmniLight3D

var _is_stopping := false
var _seconds_left := INF


func _ready() -> void:
	scale = Vector3.ONE * size
	if light != null:
		# A light's range ignores the scale of its node.
		light.omni_range *= size
	for particles: GPUParticles3D in find_children("*", "GPUParticles3D", true, false):
		particles.speed_scale = speed
	_begin()
	if palette != null:
		_paint(palette)


func _process(delta: float) -> void:
	_seconds_left -= delta
	if _seconds_left <= 0.0:
		_seconds_left = INF
		stop()


## Stops it after [param seconds] from now, whatever was said before.
func last(seconds: float) -> void:
	_seconds_left = seconds


func is_stopping() -> bool:
	return _is_stopping


## The height of the ground under [param at], or [param at] itself where no world is loaded.
static func on_ground(at: Vector3) -> Vector3:
	if ConnectionManager.chunk_stream == null:
		return at
	var ground: float = ConnectionManager.chunk_stream.GroundYAt(at.x, at.z, at.y)
	return at if is_nan(ground) else Vector3(at.x, ground, at.z)


func _begin() -> void:
	animation.speed_scale = speed
	if animation.has_animation(&"open"):
		animation.play(&"open")
	else:
		animation.animation_finished.connect(func(_name: StringName) -> void: _end(), CONNECT_ONE_SHOT)
		animation.play(&"play")


## Lets an effect that lasts fade out. One that ends by itself is left to it.
func stop() -> void:
	if _is_stopping or not animation.has_animation(&"open"):
		return
	_is_stopping = true
	if not animation.has_animation(&"close"):
		for mesh: MeshInstance3D in find_children("*", "MeshInstance3D", true, false):
			mesh.hide()
		_end()
		return
	animation.animation_finished.connect(func(_name: StringName) -> void: _end(), CONNECT_ONE_SHOT)
	animation.play(&"close")


func _end() -> void:
	finished.emit()
	var emitting := false
	for particles: GPUParticles3D in find_children("*", "GPUParticles3D", true, false):
		emitting = emitting or particles.emitting
		particles.emitting = false
	if emitting:
		await get_tree().create_timer(_LAST_PARTICLE_SECONDS / speed).timeout
	queue_free()


func _paint(colours: VfxPalette) -> void:
	if light != null:
		light.light_color = colours.light
	for drawn: GeometryInstance3D in find_children("*", "GeometryInstance3D", true, false):
		var material := drawn.material_override as ShaderMaterial
		if material == null:
			continue
		material.set_shader_parameter(&"primary_color", colours.primary)
		material.set_shader_parameter(&"secondary_color", colours.secondary)
		material.set_shader_parameter(&"tertiary_color", colours.tertiary)
		var built_glow: Variant = material.get_shader_parameter(&"emission")
		if built_glow != null:
			material.set_shader_parameter(&"emission", built_glow * colours.glow)
