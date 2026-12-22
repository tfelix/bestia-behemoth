class_name VfxEruption extends VfxScene
## Things that break out of the ground, stand there and sink back: rock spikes, pillars, ice crystals. What they are is
## [member pieces] and [member material], so another look needs no other scene script.

enum Layout {
	## Around the spot, leaning outwards, the largest in the middle.
	CLUSTER,
	## One after the other from the caster to the target, growing on the way.
	LINE,
	## Spread evenly over the area, all upright.
	FIELD,
}

const _GOLDEN_ANGLE := 2.39996
const _GROUND_SAMPLE_METRES := 0.4
## The dark ring a hole shows around what stands in it, as a share of the piece.
const _HOLE_MARGIN := 1.25

## Built a metre high with its foot at the origin. Several are mixed.
@export var pieces: Array[Mesh] = []
## Drawn with eruption.gdshader, or anything that knows its uniforms.
@export var material: ShaderMaterial
@export var layout := Layout.CLUSTER
@export_range(1, 200) var count := 5
## How far a cluster or a field spreads, and how far a line strays to its sides.
@export_range(0.0, 20.0, 0.05, "suffix:m") var spread := 0.8
@export_range(0.05, 10.0, 0.05, "suffix:m") var smallest := 0.5
@export_range(0.05, 10.0, 0.05, "suffix:m") var largest := 1.6
## How thick a piece is for its height.
@export_range(0.1, 5.0, 0.05) var girth := 1.0
## How far the outermost piece of a cluster, or every piece of a line, tips over. Below 0 a cluster leans inwards.
@export_range(-80.0, 80.0, 1.0, "suffix:°") var lean := 35.0
## The share of [member spread] a cluster leaves free in its middle, for the body it breaks out around.
@export_range(0.0, 1.0, 0.05) var hollow := 0.0

@export_group("Timing")
## From the first piece to the last. [method run] sets it for a line.
@export_range(0.0, 5.0, 0.01, "suffix:s") var spread_seconds := 0.12
@export_range(0.02, 3.0, 0.01, "suffix:s") var rise_seconds := 0.16
@export_range(0.0, 10.0, 0.05, "suffix:s") var stand_seconds := 0.7
@export_range(0.05, 5.0, 0.05, "suffix:s") var sink_seconds := 0.4

@export_group("Around")
## Left in the ground by a piece that sank, and closing again. None leaves the ground whole.
@export var hole_material: ShaderMaterial
@export_range(0.0, 5.0, 0.05, "suffix:s") var hole_seconds := 0.8
## Bursts out where a piece breaks through.
@export var chips: GPUParticles3D
@export_range(0, 20) var chips_per_piece := 4
@export var dust: GPUParticles3D
@export_range(0, 20) var dust_per_piece := 2

var _line_from := Vector3.INF
var _line_to := Vector3.INF
var _elapsed := 0.0
var _light_energy := 0.0
## Where each piece breaks through and when, in order, for its chips and its dust.
var _bursts: Array[Transform3D] = []
var _burst_seconds: PackedFloat32Array = []
var _next_burst := 0
var _turned := randf() * TAU


## Lets a [constant LINE] reach [param to] after [param seconds]. Call it before adding the eruption to the tree.
func run(from: Vector3, to: Vector3, seconds: float) -> void:
	_line_from = from
	_line_to = to
	spread_seconds = maxf(seconds - rise_seconds, 0.0)


func _begin() -> void:
	# Pieces stand in the world, each on its own ground. Size goes into the pieces instead of the node.
	scale = Vector3.ONE
	if layout == Layout.LINE and _line_from != Vector3.INF:
		global_position = _line_from
	if light != null:
		_light_energy = light.light_energy
		if layout == Layout.LINE and _line_from != Vector3.INF:
			light.global_position = _line_to + Vector3.UP
	# Written to while it plays, so no two eruptions may share them.
	material = material.duplicate()
	if hole_material != null:
		hole_material = hole_material.duplicate()
	_grow()
	_advance(0.0)


func _process(delta: float) -> void:
	super(delta)
	_advance(delta * speed)


## Sinks at once instead of standing any longer.
func stop() -> void:
	if _is_stopping:
		return
	_is_stopping = true
	_elapsed = maxf(_elapsed, spread_seconds + rise_seconds + stand_seconds)


func _advance(delta: float) -> void:
	_elapsed += delta
	material.set_shader_parameter(&"elapsed", _elapsed)
	if hole_material != null:
		hole_material.set_shader_parameter(&"elapsed", _elapsed)
	while _next_burst < _bursts.size() and _burst_seconds[_next_burst] <= _elapsed:
		_burst(_bursts[_next_burst])
		_next_burst += 1

	var gone := spread_seconds + rise_seconds + stand_seconds + sink_seconds
	if light != null:
		light.light_energy = _light_energy * smoothstep(0.0, rise_seconds, _elapsed) * (1.0 - smoothstep(gone - sink_seconds, gone, _elapsed))
	if _elapsed >= gone + (hole_seconds if hole_material != null else 0.0):
		_is_stopping = true
		set_process(false)
		_end()


func _grow() -> void:
	var by_mesh: Dictionary[Mesh, Array] = {}
	var holes: Array[Transform3D] = []
	var delays: PackedFloat32Array = []
	for index in count:
		var share := (index + 0.5) / count
		var stands := _stand_of(index, share)
		var delay := share * spread_seconds
		var mesh: Mesh = pieces.pick_random()
		by_mesh.get_or_add(mesh, []).append([stands, delay])
		_bursts.append(stands)
		_burst_seconds.append(delay)
		if hole_material != null:
			holes.append(_flat_on_ground(stands))
			delays.append(delay)

	for mesh in by_mesh:
		var multimesh := _multimesh(mesh, by_mesh[mesh].size())
		for index in multimesh.instance_count:
			var piece: Array = by_mesh[mesh][index]
			multimesh.set_instance_transform(index, global_transform.affine_inverse() * (piece[0] as Transform3D))
			multimesh.set_instance_custom_data(index, Color(piece[1], randf(), 0.0, 0.0))
		_add_drawn(multimesh, material)
	if hole_material != null:
		_dig(holes, delays)
	for drawn in [material, hole_material]:
		if drawn != null:
			drawn.set_shader_parameter(&"rise_seconds", rise_seconds)
			drawn.set_shader_parameter(&"stand_seconds", stand_seconds)
			drawn.set_shader_parameter(&"sink_seconds", sink_seconds)
			drawn.set_shader_parameter(&"hole_seconds", hole_seconds)


## Where piece [param index] stands, how large it is and which way it leans.
func _stand_of(index: int, share: float) -> Transform3D:
	var at := global_position
	var tips_towards := Vector3.ZERO
	var tall := 1.0
	match layout:
		Layout.LINE:
			var along := _line_to - _line_from if _line_from != Vector3.INF else -global_basis.z * spread
			var forward := Vector3(along.x, 0.0, along.z).normalized()
			# Starts a step away from the caster's feet.
			at = (_line_from if _line_from != Vector3.INF else at).lerp(_line_to if _line_from != Vector3.INF else at + along, lerpf(0.12, 1.0, share))
			at += forward.cross(Vector3.UP) * randf_range(-1.0, 1.0) * spread * size
			tips_towards = forward.rotated(Vector3.UP, randf_range(-0.6, 0.6))
			tall = lerpf(smallest, largest, share) * randf_range(0.8, 1.2)
		Layout.CLUSTER:
			var out := Vector3.FORWARD.rotated(Vector3.UP, _turned + index * _GOLDEN_ANGLE + randf_range(-0.3, 0.3))
			var from_middle := sqrt(float(index) / maxf(count - 1, 1.0))
			var away := lerpf(hollow, 1.0, from_middle)
			at += out * away * spread * size
			tips_towards = out * away
			tall = lerpf(largest, smallest, from_middle) * randf_range(0.85, 1.1)
		Layout.FIELD:
			var out := Vector3.FORWARD.rotated(Vector3.UP, _turned + index * _GOLDEN_ANGLE)
			at += out * sqrt(share) * spread * size
			tall = lerpf(smallest, largest, randf())

	tall *= size
	var turned := Basis(Vector3.UP, randf() * TAU)
	if tips_towards != Vector3.ZERO:
		var tip := deg_to_rad(lean) * tips_towards.length() * randf_range(0.8, 1.15)
		turned = Basis(Vector3.UP.cross(tips_towards).normalized(), tip) * turned
	return Transform3D(turned * Basis.from_scale(Vector3(tall * girth, tall, tall * girth)), on_ground(at))


func _flat_on_ground(stands: Transform3D) -> Transform3D:
	var at := stands.origin
	var step := _GROUND_SAMPLE_METRES
	var across := on_ground(at + Vector3.RIGHT * step) - on_ground(at + Vector3.LEFT * step)
	var along := on_ground(at + Vector3.BACK * step) - on_ground(at + Vector3.FORWARD * step)
	var up := along.cross(across).normalized()
	var right := up.cross(Vector3.BACK).normalized().rotated(up, stands.basis.get_euler().y)
	var wide := stands.basis.x.length() * _HOLE_MARGIN
	return Transform3D(Basis(right, up, right.cross(up)).scaled(Vector3.ONE * wide), at + up * 0.03)


func _dig(holes: Array[Transform3D], delays: PackedFloat32Array) -> void:
	var quad := PlaneMesh.new()
	quad.size = Vector2.ONE
	var multimesh := _multimesh(quad, holes.size())
	for index in holes.size():
		multimesh.set_instance_transform(index, global_transform.affine_inverse() * holes[index])
		multimesh.set_instance_custom_data(index, Color(delays[index], randf(), 0.0, 0.0))
	_add_drawn(multimesh, hole_material)


func _multimesh(mesh: Mesh, instances: int) -> MultiMesh:
	var multimesh := MultiMesh.new()
	multimesh.transform_format = MultiMesh.TRANSFORM_3D
	multimesh.use_custom_data = true
	multimesh.mesh = mesh
	multimesh.instance_count = instances
	return multimesh


func _add_drawn(multimesh: MultiMesh, drawn_with: Material) -> void:
	var drawn := MultiMeshInstance3D.new()
	drawn.multimesh = multimesh
	drawn.material_override = drawn_with
	add_child(drawn)


func _burst(stands: Transform3D) -> void:
	var up := stands.basis.y.normalized()
	var tall := stands.basis.y.length()
	for index in chips_per_piece if chips != null else 0:
		_emit(chips, stands.origin, (up + _any_way() * 0.7) * randf_range(1.5, 3.5) * sqrt(tall), tall * randf_range(0.6, 1.2))
	for index in dust_per_piece if dust != null else 0:
		_emit(dust, stands.origin, _any_way() * randf_range(0.4, 1.2), tall * randf_range(0.7, 1.2))


func _emit(particles: GPUParticles3D, at: Vector3, velocity: Vector3, scaled: float) -> void:
	var flags := GPUParticles3D.EMIT_FLAG_POSITION | GPUParticles3D.EMIT_FLAG_ROTATION_SCALE | GPUParticles3D.EMIT_FLAG_VELOCITY
	particles.emit_particle(Transform3D(Basis.from_euler(_any_way() * PI).scaled(Vector3.ONE * scaled), at), velocity, Color.WHITE, Color.WHITE, flags)


func _any_way() -> Vector3:
	return Vector3(randf_range(-1.0, 1.0), randf_range(0.0, 1.0), randf_range(-1.0, 1.0))
