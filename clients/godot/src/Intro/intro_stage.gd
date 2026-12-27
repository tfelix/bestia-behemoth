class_name IntroStage
extends Control

## Plays the intro story's effects that have no server message, as the story cues them through
## [code]ConnectionManager.session.intro_connector[/code]. See [code]IntroStory.Cues[/code] for their names. What
## happens from the Herald's blade on is [RebirthSequence]'s.

const _BLIND_SHADER := preload("res://Game/UI/BlindVignette/blind_vignette.gdshader")
const _FLOORBOARDS_SHADER := preload("res://Intro/floorboards.gdshader")
const _HOUSE_FURNITURE := preload("res://Intro/HouseFurniture.tscn")
const _ENVIRONMENT := preload("res://Game/Environment/environment.gd")

## The vignette's clear circle, in screen heights: nothing clear, and the whole screen clear.
const _CLOSED_RADIUS := -0.2
const _OPEN_RADIUS := 1.2
const _WAKE_UP_HOLD_SEC := 0.8
const _WAKE_UP_CLEAR_SEC := 4.0

const _QUAKE_SHAKE: CameraShake = preload("res://Intro/quake_shake.tres")

## Sounds a cue plays, looked up by name, so a placeholder can be dropped in later without touching code. A cue whose
## file does not exist yet plays silently. The Herald's voice lines are such cues.
const _SOUND_PATH := "res://Intro/Audio/%s.ogg"

## IntroStory.FireballFallSeconds: the grass catches when the zone says the ball has landed.
const _FIREBALL_FALL_SEC := 0.9
## Where a fireball comes from, relative to where it lands: high up and off to the north-west.
const _FIREBALL_FROM := Vector3(-9.0, 26.0, -7.0)
const _FIREBALL_COLOUR := Color(1.0, 0.45, 0.1)
const _FIREBALL_SHAKE: CameraShake = preload("res://Intro/fireball_shake.tres")

const _RIFT_VIEW_PITCH := deg_to_rad(-35.0)
const _RIFT_VIEW_METRES := 28.0
const _RIFT_VIEW_SEC := 2.0

const _WORDS_FONT_SIZE := 34

## The music under the story: a quiet meadow song at home, silence once the world breaks, the fight's song at the
## circle. Cues of [code]music_library.tres[/code].
const _HOME_MUSIC := &"intro_home"
const _FIGHT_MUSIC := &"battle"
const _MUSIC_IN_SEC := 4.0
const _MUSIC_OUT_SEC := 2.0

var _vignette: ColorRect
var _cover: ColorRect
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

	_cover = ColorRect.new()
	_cover.set_anchors_preset(Control.PRESET_FULL_RECT)
	_cover.color = Color(Color.BLACK, 0.0)
	_cover.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(_cover)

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
		_furnish_the_house.call_deferred()
		_plant_the_field.call_deferred()


func _on_cue(cue_name: String, at: Vector3) -> void:
	match cue_name:
		"wake_up":
			AudioManager.music.play_cue(_HOME_MUSIC, _MUSIC_IN_SEC, MusicPlayer.Repeat.LOOP)
			_wake_up()
		"quake":
			AudioManager.music.play_cue(&"", _MUSIC_OUT_SEC)
			CameraShaker.shake_everywhere(_QUAKE_SHAKE)
		"rift_opens":
			_show_the_rift()
			_play_sound(cue_name)
		"fight_begins":
			AudioManager.music.play_cue(_FIGHT_MUSIC, _MUSIC_OUT_SEC, MusicPlayer.Repeat.LOOP)
			_play_sound(cue_name)
		"lightning":
			var environment := _ENVIRONMENT.get_instance()
			if environment != null:
				environment.strike_at(at)
		"fireball":
			_throw_fireball(at)
		"master_beaten":
			AudioManager.music.play_cue(&"", _MUSIC_OUT_SEC)
		_:
			_play_sound(cue_name)


## The home's floor and furniture, which are only looked at. The bed and the chest come from the zone.
func _furnish_the_house() -> void:
	var intro: RefCounted = ConnectionManager.session.intro_connector
	var floor_rect: Rect2 = intro.HouseFloor
	_lay_floorboards(floor_rect, intro.GroundY)

	var furniture: Node3D = _HOUSE_FURNITURE.instantiate()
	get_tree().current_scene.add_child(furniture)
	furniture.global_position = Vector3(floor_rect.position.x, intro.GroundY, floor_rect.position.y)


## A hair above the ground: the apple on the floor lies on the ground and stays in sight, and clicks still land on the
## earth below.
func _lay_floorboards(floor_rect: Rect2, ground_y: float) -> void:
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
	boards.global_position = Vector3(centre.x, ground_y + 0.02, centre.y)


func _plant_the_field() -> void:
	var intro: RefCounted = ConnectionManager.session.intro_connector
	var field := TurnipField.new()
	field.name = "TurnipField"
	get_tree().current_scene.add_child(field)
	field.plant(intro.TurnipField, intro.GroundY)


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
	CameraShaker.shake_at(target, _FIREBALL_SHAKE)


## The great rift is taller than the usual view.
func _show_the_rift() -> void:
	var master := EntityManager.get_instance().get_controlled_entity()
	var rig := master.get_camera_rig() as CameraRig if master != null else null
	if rig != null:
		rig.pull_back(_RIFT_VIEW_PITCH, _RIFT_VIEW_METRES, _RIFT_VIEW_SEC)


## Covers the screen with [param colour], or uncovers it again.
func cover(colour: Color, seconds: float) -> void:
	_cover.color = Color(colour, _cover.color.a)
	var fade := create_tween()
	fade.tween_property(_cover, "color:a", colour.a, seconds)
	await fade.finished


## Shows a line at the bottom of the screen.
func say(line: String, seconds: float) -> void:
	_words.text = line
	await _fade_words(1.0, seconds)


func fall_silent(seconds: float) -> void:
	await _fade_words(0.0, seconds)


func _fade_words(alpha: float, seconds: float) -> void:
	var fade := create_tween()
	fade.tween_property(_words, "modulate:a", alpha, seconds)
	await fade.finished
