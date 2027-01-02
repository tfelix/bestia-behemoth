class_name EntityFx extends Node
## Plays [EntityFxDef]s on an entity's body by driving the fx knobs of its entity uber material.
##
## Effects layer: a teleport can play over a sustained status tint, and each knob shows the strongest of the
## effects driving it. A knob no effect drives is left alone, so a visual's own animation of it - the
## placeholder bestia's death fade - is not overwritten.
##
## The knobs are instance uniforms, written per mesh, so no material is duplicated. Idle costs nothing:
## [method _process] runs only while an effect is moving, which one that pulses always is.

signal finished(def: EntityFxDef)

## The body that effects around a body are built for: how tall a master stands, and how much room its arms take.
const _MASTER_HEIGHT := 1.8
const _MASTER_WIDTH := 1.0

const UBER_SHADER_PATH := "res://Game/Entity/Fx/Shader/entity_uber.gdshader"

## The curves of a def that each drive one amount. The tint has two that belong together.
const _AMOUNT_CURVES: Array[StringName] = [&"silhouette", &"glow", &"dissolve", &"rim", &"flash", &"stone"]
## The default of [code]fx_amounts[/code].
const _AMOUNTS_AT_REST := Vector4(0, 0, 0, 1)

## About what one UV unit covers on every skinned body and hairstyle.
const _SKIN_METRES_PER_UV := 1.2


class Layer:
	var def: EntityFxDef
	var duration: float
	var time := 0.0
	## Set for an effect that lasts until released, such as a status effect's look.
	var sustain_key: Variant = null
	## Held at [member time] rather than advancing, see [method EntityFx.pose].
	var paused := false

	func _init(fx_def: EntityFxDef, seconds: float) -> void:
		def = fx_def
		duration = maxf(seconds, 0.001)

	func is_moving() -> bool:
		return not paused and (time < duration or is_pulsing())

	func is_pulsing() -> bool:
		return def.pulses and sustain_key != null

	func advance(delta: float) -> void:
		time += delta
		if is_pulsing():
			time = fposmod(time, duration)

	func is_over() -> bool:
		return not is_moving() and sustain_key == null and not def.hold_end

	func sample(curve: Curve) -> float:
		var progress := clampf(time / duration, 0.0, 1.0)
		return curve.sample_baked(1.0 - progress if def.reverse else progress)


var _layers: Array[Layer] = []
var _visual: Visual = null
var _meshes: Array[GeometryInstance3D] = []
## The body's bounds in the entity's own space, for where the dissolve sweep starts and how far it runs.
var _body_bounds := AABB(Vector3(-0.5, 0.0, -0.5), Vector3(1.0, 2.0, 1.0))
## What the last mix wrote, so a knob that stops being driven is put back to rest exactly once.
var _driven: Dictionary = {}
var _frozen := false
var _holds_pulses := false

## Visual scenes already warned about, so a crowd of the same model warns once.
static var _warned_visuals: Dictionary = {}


func _ready() -> void:
	set_process(false)


## Points the effects at a freshly built body, and carries any running effect over onto it.
func bind(visual: Visual) -> void:
	_visual = visual
	_meshes.clear()
	_driven.clear()
	_frozen = false

	var bounds := AABB()
	var entity_space := (get_parent() as Node3D).global_transform.affine_inverse()
	for mesh: MeshInstance3D in visual.find_children("*", "MeshInstance3D", true, false):
		if not _draws_with_uber(mesh):
			_warn_not_uber(visual, mesh)
			continue
		_meshes.append(mesh)
		if mesh.skin != null:
			mesh.set_instance_shader_parameter(&"fx_uv_metres", _SKIN_METRES_PER_UV)
		var mesh_bounds: AABB = entity_space * mesh.global_transform * mesh.get_aabb()
		bounds = mesh_bounds if bounds.size == Vector3.ZERO else bounds.merge(mesh_bounds)

	if bounds.size != Vector3.ZERO:
		_body_bounds = bounds
	_apply()


## Plays [param def] once. [param seconds] overrides its duration, for an effect the server times.
## An effect of the server's ends every one held at its end state, since that was waiting for exactly this.
func play(def: EntityFxDef, seconds := -1.0) -> void:
	if def == null:
		return
	if def.kind != "":
		_layers = _layers.filter(func(held: Layer) -> bool: return held.sustain_key != null or held.is_moving())
	var layer := Layer.new(def, seconds if seconds > 0.0 else def.duration)
	_layers.append(layer)
	if def.particles_at == EntityFxDef.ParticlesAt.START:
		_spawn_particles(def, layer.duration)
	_resume()


## Plays [param def] and keeps its end state, or its pulse, until [method release] with the same [param key].
func sustain(key: Variant, def: EntityFxDef) -> void:
	release(key)
	var layer := Layer.new(def, def.duration)
	layer.sustain_key = key
	layer.paused = _holds_pulses and def.pulses
	_layers.append(layer)
	if def.particles_at == EntityFxDef.ParticlesAt.START:
		_spawn_particles(def, layer.duration)
	_resume()


func release(key: Variant) -> void:
	_layers = _layers.filter(func(layer: Layer) -> bool: return layer.sustain_key != key)
	_resume()


## Stops every pulse where it is, for a dead body: its death clip may drive the same knobs.
func hold_pulses(hold: bool) -> void:
	_holds_pulses = hold
	for layer in _layers:
		if layer.is_pulsing():
			layer.paused = hold
	_resume()


## Ends every effect at once, leaving the body as it is drawn without any.
func clear() -> void:
	_layers.clear()
	_resume()


## Shows [param def] frozen at [param progress], 0 to 1, in place of every other effect. For scrubbing
## through an effect while tuning it.
func pose(def: EntityFxDef, progress: float) -> void:
	_layers.clear()
	var layer := Layer.new(def, def.duration)
	layer.time = clampf(progress, 0.0, 1.0) * layer.duration
	layer.sustain_key = &"pose"
	layer.paused = true
	_layers.append(layer)
	_resume()


## How tall the body stands, in metres.
func body_height() -> float:
	return _body_bounds.size.y


## Metres from the middle of the body to its skin, going in [param direction].
func body_reach(direction: Vector3) -> float:
	var half := (_body_bounds.size * 0.5).max(Vector3.ONE * 0.05)
	return 1.0 / (direction.normalized() / half).length()


## How many times larger than a master the body is, so that what surrounds a master surrounds it as well.
func body_scale() -> float:
	var size := _body_bounds.size
	return maxf(size.y / _MASTER_HEIGHT, maxf(size.x, size.z) / _MASTER_WIDTH)


## Null until a body is bound, and once it is gone.
func visual() -> Visual:
	return _visual if is_instance_valid(_visual) else null


## The meshes the effects are drawn on, which is the whole body with its hair and gear.
func meshes() -> Array[GeometryInstance3D]:
	return _meshes.filter(is_instance_valid)


func is_dissolved() -> bool:
	return _driven.get(&"fx_dissolve", 0.0) > 0.0


func is_playing() -> bool:
	return not _layers.is_empty()


func _resume() -> void:
	_apply()
	set_process(_layers.any(func(layer: Layer) -> bool: return layer.is_moving()))


func _process(delta: float) -> void:
	for layer in _layers.duplicate():
		if not layer.is_moving():
			continue
		layer.advance(delta)
		if layer.is_moving():
			continue
		if layer.def.particles_at == EntityFxDef.ParticlesAt.END:
			_spawn_particles(layer.def, layer.duration)
		finished.emit(layer.def)

	_layers = _layers.filter(func(layer: Layer) -> bool: return not layer.is_over())
	_resume()


## Mixes every layer into knob values and writes those that changed.
func _apply() -> void:
	var amounts := {}
	var strongest := {}
	var tint := Color(0, 0, 0, -1)
	var tint_reach := 1.0
	for layer in _layers:
		for amount in _AMOUNT_CURVES:
			var curve: Curve = layer.def.get(amount)
			if curve == null:
				continue
			var value := layer.sample(curve)
			if not amounts.has(amount) or value > amounts[amount]:
				amounts[amount] = value
				strongest[amount] = layer.def
		if layer.def.tint_strength != null:
			var strength := layer.sample(layer.def.tint_strength)
			if strength > tint.a:
				tint = Color(layer.def.tint_colour, strength)
				tint_reach = layer.sample(layer.def.tint_reach) if layer.def.tint_reach != null else 1.0

	var is_tinted := tint.a >= 0.0
	var knobs := _pack(amounts, strongest, tint_reach)
	if is_tinted:
		knobs[&"fx_tint"] = tint
	if amounts.has(&"dissolve"):
		_add_sweep(knobs, strongest[&"dissolve"].dissolve_direction)
	elif amounts.has(&"stone") or is_tinted:
		_add_sweep(knobs, Vector3.UP)

	for knob in _driven:
		if not knobs.has(knob):
			_write(knob, null)
	for knob in knobs:
		if _driven.get(knob) != knobs[knob]:
			_write(knob, knobs[knob])
	_driven = knobs

	var frozen := _layers.any(func(layer: Layer) -> bool: return layer.def.freeze)
	if _visual != null and is_instance_valid(_visual):
		_visual.set_effect_fade(amounts.get(&"dissolve", 0.0))
		if frozen != _frozen:
			_visual.set_frozen(frozen)
	_frozen = frozen


## The amounts as the shader's knobs, several to one where nothing but this writes them.
func _pack(amounts: Dictionary, strongest: Dictionary, tint_reach: float) -> Dictionary:
	var knobs := {}
	if amounts.has(&"dissolve"):
		knobs[&"fx_dissolve"] = amounts[&"dissolve"]
	if amounts.has(&"rim"):
		knobs[&"fx_rim"] = Color(strongest[&"rim"].rim_colour, amounts[&"rim"])

	for amount: StringName in [&"glow", &"silhouette", &"dissolve"]:
		if strongest.has(amount):
			knobs[&"fx_glow"] = Color(strongest[amount].glow_colour, amounts.get(&"glow", 0.0))
			break

	var shared := Vector4(
		amounts.get(&"flash", 0.0), amounts.get(&"silhouette", 0.0), amounts.get(&"stone", 0.0), tint_reach)
	if shared != _AMOUNTS_AT_REST:
		knobs[&"fx_amounts"] = shared
	return knobs


## Where an edge starts and how far it travels: across the body, along [param direction].
func _add_sweep(knobs: Dictionary, direction: Vector3) -> void:
	var entity := get_parent() as Node3D
	var world_direction := direction.normalized()
	var middle := entity.global_transform * _body_bounds.get_center()
	var extent := world_direction.abs().dot(_body_bounds.size)
	knobs[&"fx_dissolve_dir"] = world_direction
	knobs[&"fx_sweep"] = Vector4(middle.x, middle.y, middle.z, extent)


## Null puts the knob back to the shader's own default.
func _write(knob: StringName, value: Variant) -> void:
	for mesh in _meshes:
		if is_instance_valid(mesh):
			mesh.set_instance_shader_parameter(knob, value)


func _spawn_particles(def: EntityFxDef, seconds: float) -> void:
	if def.particles == null:
		return
	var entity := get_parent() as Node3D
	var particles := def.particles.instantiate()
	entity.add_child(particles)
	# Left where the body was, so the streaks rise from the spot it vanished from even if it moves on.
	particles.top_level = true
	particles.global_position = entity.global_transform * _body_bounds.get_center()
	if particles.has_method("burst"):
		particles.burst(def.glow_colour, _body_bounds.size, seconds)


func _draws_with_uber(mesh: MeshInstance3D) -> bool:
	if mesh.mesh == null or mesh.mesh.get_surface_count() == 0:
		return false
	var material := mesh.get_active_material(0)
	return material is ShaderMaterial and material.shader != null and material.shader.resource_path == UBER_SHADER_PATH


## A visual drawn with another material cannot show effects. Said once per visual, in debug builds only, so a
## new model says why it does not dissolve instead of silently not doing it. A carried light fades on its own.
func _warn_not_uber(visual: Visual, mesh: MeshInstance3D) -> void:
	if not OS.is_debug_build() or not mesh.visible or _warned_visuals.has(visual.scene_file_path):
		return
	var ancestor := mesh.get_parent()
	while ancestor != visual:
		if ancestor is CarriedLight:
			return
		ancestor = ancestor.get_parent()
	_warned_visuals[visual.scene_file_path] = true
	push_warning("EntityFx: %s draws %s without the entity uber material, so effects skip it" % [visual.scene_file_path, mesh.name])
