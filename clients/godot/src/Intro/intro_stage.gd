extends Control

## Plays the intro story's effects that have no server message, as the story cues them through
## [code]ConnectionManager.session.intro_connector[/code]. See [code]IntroStory.Cues[/code] for their names.

const _BLIND_SHADER := preload("res://Game/UI/BlindVignette/blind_vignette.gdshader")
const _FLOORBOARDS_SHADER := preload("res://Intro/floorboards.gdshader")
const _ENVIRONMENT := preload("res://Game/Environment/environment.gd")

## The vignette's clear circle, in screen heights: nothing clear, and the whole screen clear.
const _CLOSED_RADIUS := -0.2
const _OPEN_RADIUS := 1.2
const _WAKE_UP_HOLD_SEC := 0.8
const _WAKE_UP_CLEAR_SEC := 4.0

const _QUAKE_SEC := 2.5
## How far the view jolts at the quake's start, in metres; it settles from there.
const _QUAKE_METRES := 0.35

## Sounds a cue plays, looked up by name, so a placeholder can be dropped in later without touching code. A cue whose
## file does not exist yet plays silently. The Herald's voice lines are such cues.
const _SOUND_PATH := "res://Intro/Audio/%s.ogg"

## IntroStory.FireballFallSeconds: the grass catches when the zone says the ball has landed.
const _FIREBALL_FALL_SEC := 0.9
## Where a fireball comes from, relative to where it lands: high up and off to the north-west.
const _FIREBALL_FROM := Vector3(-9.0, 26.0, -7.0)
const _FIREBALL_COLOUR := Color(1.0, 0.45, 0.1)
const _LANDING_QUAKE_SEC := 0.5
const _LANDING_QUAKE_METRES := 0.12

## The fall: quickly to black, hold while the zone clears the field (IntroStory.FieldClearsAfterSeconds), then the body
## alone in a circle of light as it dissolves into mana, the player's last words, black again, the video, and out.
const _FALL_TO_BLACK_SEC := 0.35
const _TO_BLACK_SEC := 1.5
## Long enough past the field's clearing for the camera to settle on the body and the body to turn.
const _BLACK_HOLD_SEC := 1.3
## The view on the body: diagonally from above, close.
const _BODY_VIEW_PITCH := deg_to_rad(-45.0)
const _BODY_VIEW_METRES := 12.0
const _VIEW_RETURNS_SEC := 1.2
## The clear circle around the body, in screen heights.
const _BODY_RADIUS := 0.16
const _CALLED_FX := "WORLD_CALLED"
## world_called.tres: how long the body takes to dissolve.
const _DISSOLVE_SEC := 6.0
const _WORDS_AFTER_SEC := 1.5
const _WORDS_FADE_SEC := 1.0
const _LAST_HOLD_SEC := 1.5
const _WORDS_FONT_SIZE := 34
## The cutscene that leads into the new world. Skipped while the file does not exist.
const _VIDEO_PATH := "res://Intro/Video/rebirth.ogv"

## The music under the story: a quiet meadow song at home, silence once the world breaks, the fight's song at the
## circle. Cues of [code]music_library.tres[/code].
const _HOME_MUSIC := &"intro_home"
const _FIGHT_MUSIC := &"battle"
const _MUSIC_IN_SEC := 4.0
const _MUSIC_OUT_SEC := 2.0

var _vignette: ColorRect
var _blackout: ColorRect
var _words: Label


func _ready() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	set_anchors_preset(Control.PRESET_FULL_RECT)

	_vignette = ColorRect.new()
	_vignette.set_anchors_preset(Control.PRESET_FULL_RECT)
	_vignette.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_vignette.material = ShaderMaterial.new()
	_vignette.material.shader = _BLIND_SHADER
	_vignette.visible = false
	add_child(_vignette)

	_blackout = ColorRect.new()
	_blackout.set_anchors_preset(Control.PRESET_FULL_RECT)
	_blackout.color = Color.BLACK
	_blackout.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_blackout.modulate.a = 0.0
	add_child(_blackout)

	_words = Label.new()
	_words.set_anchors_preset(Control.PRESET_FULL_RECT)
	_words.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_words.vertical_alignment = VERTICAL_ALIGNMENT_BOTTOM
	_words.offset_bottom = -140.0
	_words.add_theme_font_size_override("font_size", _WORDS_FONT_SIZE)
	_words.add_theme_constant_override("outline_size", 8)
	_words.add_theme_color_override("font_outline_color", Color.BLACK)
	_words.modulate.a = 0.0
	add_child(_words)

	if ConnectionManager.session.intro_connector != null:
		ConnectionManager.session.intro_connector.Cue.connect(_on_cue)
		_lay_floorboards.call_deferred()


func _on_cue(cue_name: String, at: Vector3) -> void:
	match cue_name:
		"wake_up":
			AudioManager.music.play_cue(_HOME_MUSIC, _MUSIC_IN_SEC, MusicPlayer.Repeat.LOOP)
			_wake_up()
		"quake":
			AudioManager.music.play_cue(&"", _MUSIC_OUT_SEC)
			_quake(_QUAKE_SEC, _QUAKE_METRES)
		"fight_begins":
			AudioManager.music.play_cue(_FIGHT_MUSIC, _MUSIC_OUT_SEC, MusicPlayer.Repeat.LOOP)
			_play_sound(cue_name)
		"lightning":
			var environment := _ENVIRONMENT.get_instance()
			if environment != null:
				environment.strike_at(at)
		"fireball":
			_throw_fireball(at)
		"master_falls":
			AudioManager.music.play_cue(&"", _FALL_TO_BLACK_SEC)
			_fall_and_dissolve()
		_:
			_play_sound(cue_name)


## Boards over the home's earth floor. Only drawn, a hair above the ground: the apple on the floor lies on the
## ground and stays in sight, and clicks still land on the earth below.
func _lay_floorboards() -> void:
	var floor_rect: Rect2 = ConnectionManager.session.intro_connector.HouseFloor
	var mesh := PlaneMesh.new()
	mesh.size = floor_rect.size
	var shader_material := ShaderMaterial.new()
	shader_material.shader = _FLOORBOARDS_SHADER
	mesh.material = shader_material

	var boards := MeshInstance3D.new()
	boards.name = "Floorboards"
	boards.mesh = mesh
	boards.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	get_tree().current_scene.add_child(boards)
	var centre := floor_rect.get_center()
	boards.global_position = Vector3(centre.x, ConnectionManager.session.intro_connector.GroundY + 0.02, centre.y)


## Black at first, then the dark recedes from the middle of the screen like a blindness wearing off.
func _wake_up() -> void:
	_vignette.material.set_shader_parameter("clear_radius", _CLOSED_RADIUS)
	_vignette.visible = true

	if SceneManager.is_loading_screen_up():
		await SceneManager.loading_finished
	await get_tree().create_timer(_WAKE_UP_HOLD_SEC).timeout

	var clearing := create_tween().set_trans(Tween.TRANS_SINE).set_ease(Tween.EASE_IN)
	clearing.tween_property(_vignette.material, "shader_parameter/clear_radius", _OPEN_RADIUS, _WAKE_UP_CLEAR_SEC)
	await clearing.finished
	_vignette.visible = false


## The ground shakes: the view jolts and settles, as the camera's offsets tremble and die away.
func _quake(seconds: float, metres: float) -> void:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return

	var elapsed := 0.0
	while elapsed < seconds:
		var strength := metres * (1.0 - elapsed / seconds)
		camera.h_offset = randf_range(-strength, strength)
		camera.v_offset = randf_range(-strength, strength)
		await get_tree().process_frame
		elapsed += get_process_delta_time()

	camera.h_offset = 0.0
	camera.v_offset = 0.0


func _play_sound(sound_name: String) -> void:
	var path := _SOUND_PATH % sound_name
	if not ResourceLoader.exists(path):
		return

	var player := AudioStreamPlayer.new()
	player.bus = AudioManager.EFFECTS
	player.stream = load(path)
	player.finished.connect(player.queue_free)
	add_child(player)
	player.play()


## A glowing ball that falls on [param target] and shakes the ground a little where it lands.
func _throw_fireball(target: Vector3) -> void:
	var ball := MeshInstance3D.new()
	var mesh := SphereMesh.new()
	mesh.radius = 0.45
	mesh.height = 0.9
	var glow := StandardMaterial3D.new()
	glow.albedo_color = _FIREBALL_COLOUR
	glow.emission_enabled = true
	glow.emission = _FIREBALL_COLOUR
	glow.emission_energy_multiplier = 6.0
	glow.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mesh.material = glow
	ball.mesh = mesh

	var light := OmniLight3D.new()
	light.light_color = _FIREBALL_COLOUR
	light.light_energy = 4.0
	light.omni_range = 9.0
	ball.add_child(light)

	get_tree().current_scene.add_child(ball)
	ball.global_position = target + _FIREBALL_FROM

	var fall := ball.create_tween()
	fall.tween_property(ball, "global_position", target, _FIREBALL_FALL_SEC).set_ease(Tween.EASE_IN)
	await fall.finished
	ball.queue_free()
	_quake(_LANDING_QUAKE_SEC, _LANDING_QUAKE_METRES)


## The master has fallen: the screen goes black, the body dissolves into mana in a circle of light, the player wonders
## whether they are dead, and the intro ends.
func _fall_and_dissolve() -> void:
	# Nothing is left for the player to do; the black swallows every click from here on.
	_blackout.mouse_filter = Control.MOUSE_FILTER_STOP
	await _fade(_blackout, 1.0, _FALL_TO_BLACK_SEC)

	var master := EntityManager.get_instance().get_controlled_entity()
	_frame_the_body(master)
	await get_tree().create_timer(_BLACK_HOLD_SEC).timeout

	_vignette.material.set_shader_parameter("clear_radius", _BODY_RADIUS)
	_vignette.visible = true
	await _fade(_blackout, 0.0, _VIEW_RETURNS_SEC)

	if master != null:
		master.fx.sustain(_CALLED_FX, EntityFxDB.get_instance().get_fx(_CALLED_FX))

	await get_tree().create_timer(_WORDS_AFTER_SEC).timeout
	_words.text = tr("INTRO_DEATH_WORDS")
	await _fade(_words, 1.0, _WORDS_FADE_SEC)
	await get_tree().create_timer(_DISSOLVE_SEC - _WORDS_AFTER_SEC - _WORDS_FADE_SEC + _LAST_HOLD_SEC).timeout

	_fade(_words, 0.0, _TO_BLACK_SEC)
	await _fade(_blackout, 1.0, _TO_BLACK_SEC)
	await _play_video()
	ConnectionManager.session.disconnect_to_main_menu()


## Behind the black: the camera looks down on the body diagonally, and the body lies feet first towards it. The
## death clip lays a master on its back with its feet where it faced, so facing the camera is enough.
func _frame_the_body(master: Entity) -> void:
	if master == null:
		return

	var rig := master.get_camera_rig() as CameraRig
	if rig == null:
		return

	rig.frame(_BODY_VIEW_PITCH, _BODY_VIEW_METRES)
	# The spring arm, and the camera at its end, reach out along the rig's +Z.
	master.turn_towards(rig.global_transform.basis.z)


func _fade(control: Control, alpha: float, seconds: float) -> void:
	var fade := create_tween()
	fade.tween_property(control, "modulate:a", alpha, seconds)
	await fade.finished


func _play_video() -> void:
	if not ResourceLoader.exists(_VIDEO_PATH):
		return

	var video := VideoStreamPlayer.new()
	video.set_anchors_preset(Control.PRESET_FULL_RECT)
	video.expand = true
	video.stream = load(_VIDEO_PATH)
	add_child(video)
	video.play()
	await video.finished
	video.queue_free()
