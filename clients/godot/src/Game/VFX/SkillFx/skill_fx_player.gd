class_name SkillFxPlayer extends Node3D
## Draws every skill the server says took effect, by the [SkillFx] on its [AttackResource], and tells how long the damage
## it does has to wait until it has landed. Purely for show: the server has resolved the skill already.

## A crowded fight drops further effects rather than frames.
const _MOST_EFFECTS := 60
## Up a master's body, where a throw leaves the hand.
const _HAND_HEIGHT_SHARE := 0.65
const _SHORTEST_FLIGHT_SECONDS := 0.05
const _MOST_MISSILES := 12
## What a caster throws and strikes grows slower than its body, and stays within what still reads on screen.
const _CASTER_SCALE_POWER := 0.6
const _SMALLEST_CASTER_SCALE := 0.7
const _LARGEST_CASTER_SCALE := 2.2

## When a skill still in flight lands, in engine milliseconds, by [method _key_of].
var _lands_at: Dictionary[String, int] = {}
## What a skill may ask to stand longer instead of drawing it anew, by [method _standing_key].
var _standing: Dictionary[String, VfxScene] = {}


func _ready() -> void:
	# The scenes come in with the attacks. Loaded here, the first fireball costs no frame.
	AttackDB.initialize()


func play(msg: SkillFxSMSG, source: Entity, target: Entity) -> void:
	var skill := AttackDB.get_instance().get_attack(msg.SkillId)
	if skill == null or skill.fx == null:
		return
	var fx := skill.fx.strike if msg.IsStrike else skill.fx
	if fx == null:
		return

	# A creature aims even a ground skill at somebody, who may have left the spot by now.
	var aimed_at := null if skill.target_type.ends_with("GROUND") else target
	var cast := Cast.new(fx, skill.fx_palette, source, aimed_at, VfxScene.on_ground(TileSpace.tile_centre(msg.At)))
	cast.key = _key_of(msg.EntityId, msg.SkillId)
	for part in fx.cast:
		_show(part, cast)

	if fx.flight == null:
		_land(cast)
		return
	var missiles := mini(fx.flight.missiles_at(msg.SkillLevel), _MOST_MISSILES)
	for index in missiles:
		_send(cast, index)


## Seconds until the skill [param source_id] cast last reaches what it was thrown at, 0 when nothing is in flight.
func seconds_until_landed(source_id: int, skill_id: int) -> float:
	var due: int = _lands_at.get(_key_of(source_id, skill_id), 0)
	return maxf(due - Time.get_ticks_msec(), 0.0) / 1000.0


## The mark a skill leaves on a body it damages or heals, once for each of its [param blows].
func show_hit(skill_id: int, source: Entity, victim: Entity, blows := 1) -> void:
	var skill := AttackDB.get_instance().get_attack(skill_id)
	if skill == null or skill.fx == null or skill.fx.hit.is_empty():
		return
	var cast := Cast.new(skill.fx, skill.fx_palette, source, victim, victim.global_position)
	for index in maxi(blows, 1):
		if index > 0:
			await get_tree().create_timer(DamageTagLayer.BLOW_INTERVAL_SECONDS).timeout
		for part in skill.fx.hit:
			_show(part, cast)


## One missile of a cast, from the moment it starts until it has landed.
func _send(cast: Cast, index: int) -> void:
	var flight := cast.fx.flight
	var aside := _scattered(flight.scatter) if index > 0 else Vector3.ZERO
	if index > 0:
		await get_tree().create_timer(index * flight.seconds_apart).timeout

	var flight_seconds := _launch(cast, aside)
	if flight_seconds > 0.0:
		if index == 0:
			_lands_at[cast.key] = Time.get_ticks_msec() + int(flight_seconds * 1000.0)
		await get_tree().create_timer(flight_seconds).timeout
		# The same skill may have been cast again in the meantime.
		if index == 0 and _lands_at.get(cast.key, 0) <= Time.get_ticks_msec():
			_lands_at.erase(cast.key)
	_land(cast, aside)


func _land(cast: Cast, aside := Vector3.ZERO) -> void:
	for part in cast.fx.landing:
		_show(part, cast, aside)
	if cast.fx.shake != null:
		CameraShaker.shake_at(cast.spot + aside, cast.fx.shake)


func _scattered(metres: float) -> Vector3:
	return Vector3.FORWARD.rotated(Vector3.UP, randf() * TAU) * sqrt(randf()) * metres


func _key_of(source_id: int, skill_id: int) -> String:
	return "%d:%d" % [source_id, skill_id]


## Returns the seconds until it is there.
func _launch(cast: Cast, aside: Vector3) -> float:
	var flight := cast.fx.flight
	if flight.path != SkillFxFlight.Path.FALLING and cast.source_point() == Vector3.INF:
		return 0.0

	var from := cast.source_point()
	var to := cast.landing_point() + aside
	match flight.path:
		SkillFxFlight.Path.BEAM:
			_span_beam(cast, from, to)
			return 0.0
		SkillFxFlight.Path.RUNNING:
			return _run_along_ground(cast)
		SkillFxFlight.Path.FALLING:
			from = to + flight.falls_from

	var seconds := maxf(from.distance_to(to) / flight.speed, _SHORTEST_FLIGHT_SECONDS)
	_throw(cast, from, to, seconds)
	return seconds


func _throw(cast: Cast, from: Vector3, to: Vector3, seconds: float) -> void:
	var flight := cast.fx.flight
	var missile := _spawn(flight.scene, cast.colours_of(flight.palette), flight.size * cast.caster_scale, 1.0)
	if missile == null:
		return

	var rise := from.distance_to(to) * flight.arc
	var fly := func(progress: float) -> void:
		var at := _on_arc(from, to, rise, progress)
		missile.look_at_from_position(at, _on_arc(from, to, rise, progress + 0.05), _up_along(to - from))
	add_child(missile)
	fly.call(0.0)
	var tween := missile.create_tween()
	var course := tween.tween_method(fly, 0.0, 1.0, seconds)
	if flight.eases_in:
		course.set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_IN)
	tween.tween_callback(missile.stop)


func _on_arc(from: Vector3, to: Vector3, rise: float, progress: float) -> Vector3:
	return from.lerp(to, progress) + Vector3.UP * 4.0 * progress * (1.0 - progress) * rise


func _span_beam(cast: Cast, from: Vector3, to: Vector3) -> void:
	var flight := cast.fx.flight
	var beam := _spawn(flight.scene, cast.colours_of(flight.palette), flight.size * cast.caster_scale, 1.0) as VfxBeam
	if beam == null:
		return
	beam.span(from, to)
	add_child(beam)
	beam.last(flight.seconds)


func _run_along_ground(cast: Cast) -> float:
	var flight := cast.fx.flight
	var eruption := _spawn(flight.scene, cast.colours_of(flight.palette), flight.size * cast.caster_scale, 1.0) as VfxEruption
	if eruption == null:
		return 0.0
	eruption.run(cast.source_ground(), cast.landing_ground(), flight.seconds)
	add_child(eruption)
	return flight.seconds


## [param aside] is where a scattered missile came down, seen from the spot.
func _show(part: SkillFxPart, cast: Cast, aside := Vector3.ZERO) -> void:
	if part.delay > 0.0:
		await get_tree().create_timer(part.delay).timeout
	var body := cast.body_of(part)
	if part.look != null and body != null:
		body.fx.play(part.look, part.seconds if part.seconds > 0.0 else -1.0)
	if part.scene == null or _has_renewed(part, cast):
		return
	var at := cast.point_of(part)
	if at == Vector3.INF:
		return

	var effect := _spawn(part.scene, cast.colours_of(part.palette), part.size * cast.scale_of(part), part.speed)
	if effect == null:
		return
	var heading := cast.heading()
	var beside := aside if part.at == SkillFxPart.At.SPOT else heading * part.ahead
	if part.in_front and body != null:
		beside += _to_skin(body, at)
	var place := func() -> void:
		effect.global_position = at + beside
		if part.faces_target and heading != Vector3.ZERO:
			effect.look_at(effect.global_position + heading)
	effect.tree_entered.connect(place, CONNECT_ONE_SHOT)
	(body if part.follows and body != null else self).add_child(effect)
	if part.seconds > 0.0:
		effect.last(part.seconds)
	if part.renews:
		_standing[_standing_key(part, cast)] = effect
		effect.finished.connect(func() -> void: _standing.erase(_standing_key(part, cast)), CONNECT_ONE_SHOT)


func _has_renewed(part: SkillFxPart, cast: Cast) -> bool:
	if not part.renews:
		return false
	var standing: VfxScene = _standing.get(_standing_key(part, cast))
	if standing == null or standing.is_stopping():
		return false
	standing.last(part.seconds)
	return true


func _standing_key(part: SkillFxPart, cast: Cast) -> String:
	return "%s:%s" % [cast.key, part.scene.resource_path]


## From the middle of the body to the point of it nearest to the camera.
func _to_skin(body: Entity, middle: Vector3) -> Vector3:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return Vector3.ZERO
	var towards := middle.direction_to(camera.global_position)
	return towards * body.fx.body_reach(towards)


## Null when too much is on screen already.
func _spawn(scene: PackedScene, palette: VfxPalette, size: float, speed: float) -> VfxScene:
	if scene == null or get_child_count() >= _MOST_EFFECTS:
		return null
	var effect: VfxScene = scene.instantiate()
	if palette != null:
		effect.palette = palette
	effect.size = size
	effect.speed = speed
	return effect


## [method Node3D.look_at] needs an up that is not the way it looks.
static func _up_along(direction: Vector3) -> Vector3:
	return Vector3.FORWARD if absf(direction.normalized().y) > 0.98 else Vector3.UP


## Who and where one skill is about. Remembers the places, since a body may be gone before its effect is due.
class Cast:
	var key := ""
	var fx: SkillFx
	var palette: VfxPalette
	var source: Entity
	var target: Entity
	## On the ground.
	var spot: Vector3
	var caster_scale := 1.0
	var _source_ground := Vector3.INF
	var _source_height := 0.0
	var _target_ground := Vector3.INF
	var _target_height := 0.0

	func _init(shape: SkillFx, colours: VfxPalette, from: Entity, onto: Entity, at: Vector3) -> void:
		fx = shape
		palette = colours
		source = from
		target = onto
		spot = at
		if source != null:
			_source_ground = source.global_position
			_source_height = source.fx.body_height()
			caster_scale = clampf(pow(source.effect_scale(), _CASTER_SCALE_POWER), _SMALLEST_CASTER_SCALE, _LARGEST_CASTER_SCALE)
		if target != null:
			_target_ground = target.global_position
			_target_height = target.fx.body_height()

	func colours_of(own: VfxPalette) -> VfxPalette:
		return own if own != null else palette

	func body_of(part: SkillFxPart) -> Entity:
		var body := source if part.at == SkillFxPart.At.CASTER else target if part.at == SkillFxPart.At.TARGET else null
		return body if is_instance_valid(body) else null

	func scale_of(part: SkillFxPart) -> float:
		if part.sized == SkillFxPart.Sized.BY_CASTER:
			return caster_scale
		var body := body_of(part)
		return body.effect_scale() if part.sized == SkillFxPart.Sized.BY_BODY and body != null else 1.0

	## Where it is thrown from, or [constant Vector3.INF] when the caster is out of view.
	func source_point() -> Vector3:
		return _source_ground + Vector3.UP * _source_height * _HAND_HEIGHT_SHARE if _source_ground != Vector3.INF else Vector3.INF

	func source_ground() -> Vector3:
		return _source_ground

	func landing_ground() -> Vector3:
		return _target_ground if _target_ground != Vector3.INF else spot

	## The middle of the body it is thrown at, or the ground it is aimed at.
	func landing_point() -> Vector3:
		return landing_ground() + Vector3.UP * _target_height * 0.5

	## Flat, from the caster to where the skill lands. Zero for a skill cast on oneself.
	func heading() -> Vector3:
		if _source_ground == Vector3.INF:
			return Vector3.ZERO
		var towards := landing_ground() - _source_ground
		return Vector3(towards.x, 0.0, towards.z).normalized()

	## [constant Vector3.INF] when there is no such body.
	func point_of(part: SkillFxPart) -> Vector3:
		if part.at == SkillFxPart.At.SPOT:
			return spot
		var body := body_of(part)
		var ground := _source_ground if part.at == SkillFxPart.At.CASTER else _target_ground
		if body != null:
			ground = body.global_position
		if ground == Vector3.INF:
			return Vector3.INF
		var body_height := body.fx.body_height() if body != null else _target_height
		match part.height:
			SkillFxPart.Height.BODY:
				return ground + Vector3.UP * body_height * 0.5
			SkillFxPart.Height.HEAD:
				return ground + Vector3.UP * body_height
		return ground
