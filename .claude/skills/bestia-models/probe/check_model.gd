extends "res://Dev/PlaceholderHarness/placeholder_harness.gd"
## Checks the wired bodies of species and writes two pictures for each: every clip as a row of moments, and the body from
## 10, 20 and 45 m away. The grey post is as tall as a master. How to run it is in the skill bestia-models.

const _REQUIRED := [&"Idle", &"Death"]
const _LOOPING := [&"Idle", &"Walk", &"Sleep"]
const _CLIPS := [&"Idle", &"Walk", &"Sleep", &"Attack", &"Cast", &"Hit", &"Death"]
const _MOMENTS := 6
const _MASTER_HEIGHT := 1.8
## A dead wild bestia fades from here on.
const _FADE_SECONDS := 1.4

var _fails := 0


func _ready() -> void:
	# The user's mouse may lie over the window.
	get_viewport().physics_object_picking = false
	_build_stage()
	for id in _arg("id").split(","):
		print("CHECK ---- ", id)
		await _check_species(BestiaDB.get_instance().get_bestia(int(id)))
	print("CHECK done, fails=", _fails)
	get_tree().quit(_fails)


func _check_species(species: BestiaResource) -> void:
	get_window().size = Vector2i(1320, 260)
	var bodies: Array[BestiaModelVisual] = []
	var player: AnimationPlayer
	for i in _MOMENTS:
		var body := _body(species)
		if body == null:
			_check("the species has a BestiaModelVisual", false)
			return
		bodies.append(body)
	player = bodies[0].clip_player
	_check_model(bodies[0], player)
	await get_tree().process_frame

	var size := _extent(bodies[0])
	var gap := maxf(size.x, size.z) * 1.4
	for i in _MOMENTS:
		bodies[i].position.x = (i - (_MOMENTS - 1) / 2.0) * gap
		bodies[i].rotation_degrees.y = 25
	var post := _post(Vector3(-(_MOMENTS / 2.0 + 0.35) * gap, 0, 0))
	var camera := get_viewport().get_camera_3d()
	camera.projection = Camera3D.PROJECTION_ORTHOGONAL
	camera.size = maxf((_MOMENTS + 1.6) * gap / 1320 * 260, maxf(size.y, _MASTER_HEIGHT) * 1.35)
	camera.position = Vector3(0, 6, 8)
	camera.look_at(Vector3(0, maxf(size.y, _MASTER_HEIGHT) * 0.45, 0))
	var rows: Array[Image] = []
	for clip: StringName in _CLIPS:
		if not player.has_animation(clip):
			continue
		for i in _MOMENTS:
			bodies[i].clip_player.play(clip, 0)
			bodies[i].clip_player.seek(player.get_animation(clip).length * i / (_MOMENTS - 1) * 0.999, true)
			bodies[i].clip_player.pause()
		rows.append(await _shot())
	_save(rows, "%d_clips" % species.bestia_id)

	for i in range(1, _MOMENTS):
		bodies[i].hide()
	bodies[0].position = Vector3.ZERO
	bodies[0].clip_player.play(&"Idle", 0)
	rows.clear()
	camera.projection = Camera3D.PROJECTION_PERSPECTIVE
	camera.fov = 50
	# A full screen, so the body has as many pixels as in the game.
	get_window().size = Vector2i(1920, 1080)
	for metres: float in [10.0, 20.0, 45.0]:
		camera.position = Vector3(0, 0.7, 0.7).normalized() * metres
		camera.look_at(Vector3(0, size.y / 2, 0))
		rows.append((await _shot()).get_region(Rect2i(760, 400, 400, 280)))
	_save(rows, "%d_far" % species.bestia_id)
	post.free()
	for body in bodies:
		body.free()


func _body(species: BestiaResource) -> BestiaModelVisual:
	var body := species.get_bestia_visual().instantiate() as BestiaModelVisual
	if body != null:
		add_child(body)
		ConnectionManager.weather.ExposeToWeather(body, true)
		body._anim_player.advance(2.0)
	return body


func _check_model(body: BestiaModelVisual, player: AnimationPlayer) -> void:
	print("CHECK clips ", player.get_animation_list(), ", walk made for ", body.walk_clip_speed, " m/s")
	for clip: StringName in _REQUIRED:
		_check("has %s" % clip, player.has_animation(clip))
	for clip: StringName in player.get_animation_list():
		_check("%s is a name the client plays" % clip, clip in _CLIPS)
		_check("%s loops as it should" % clip, (player.get_animation(clip).loop_mode != Animation.LOOP_NONE) == (clip in _LOOPING))
	if player.has_animation(&"Death"):
		_check("Death ends before the body fades", player.get_animation(&"Death").length <= _FADE_SECONDS)
	for mesh: MeshInstance3D in body.body.find_children("*", "MeshInstance3D", true, false):
		var triangles := 0
		for surface in mesh.mesh.get_surface_count():
			triangles += mesh.mesh.surface_get_array_index_len(surface) / 3
		print("CHECK mesh ", mesh.name, ": ", triangles, " triangles")
		_check("one material", mesh.mesh.get_surface_count() == 1)
		var material := mesh.get_active_material(0) as ShaderMaterial
		_check("drawn by entity_uber", material != null and material.shader.resource_path.ends_with("entity_uber.gdshader"))
		if mesh == body.face_mesh and mesh.mesh.surface_get_format(0) & Mesh.ARRAY_FORMAT_TEX_UV2 == 0:
			# Fine for a helmet or a flower. A species with eyes shows them in `<id>_faces.png`.
			print("CHECK no eyes, the face mesh has no UV2")
	if body.face_mesh == null:
		print("CHECK no face_mesh is set")


func _extent(body: BestiaModelVisual) -> Vector3:
	var box := AABB()
	for mesh: MeshInstance3D in body.body.find_children("*", "MeshInstance3D", true, false):
		box = box.merge(mesh.global_transform * mesh.get_aabb())
	print("CHECK size ", box.size.snappedf(0.01), " m, lowest point ", snappedf(box.position.y, 0.01))
	return box.size


func _post(at: Vector3) -> Node3D:
	var post := MeshInstance3D.new()
	var box := BoxMesh.new()
	box.size = Vector3(0.12, _MASTER_HEIGHT, 0.12)
	post.mesh = box
	post.position = at + Vector3(0, _MASTER_HEIGHT / 2, 0)
	add_child(post)
	return post


func _shot() -> Image:
	for i in 3:
		await get_tree().process_frame
	await RenderingServer.frame_post_draw
	return get_viewport().get_texture().get_image()


func _save(rows: Array[Image], name_: String) -> void:
	var part := rows[0].get_size()
	var sheet := Image.create(part.x, part.y * rows.size(), false, rows[0].get_format())
	for i in rows.size():
		sheet.blit_rect(rows[i], Rect2i(Vector2i.ZERO, part), Vector2i(0, part.y * i))
	var path := "%s/%s.png" % [_arg("out"), name_]
	sheet.save_png(path)
	print("CHECK wrote ", path)


func _check(what: String, ok: bool) -> void:
	if not ok:
		_fails += 1
		print("CHECK FAIL ", what)
