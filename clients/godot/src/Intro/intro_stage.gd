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

const _RIFT_VIEW_PITCH := deg_to_rad(-35.0)
const _RIFT_VIEW_METRES := 28.0
const _RIFT_VIEW_SEC := 2.0

const _WORDS_FONT_SIZE := 34
## How far above the bottom of the screen words stand that go with a picture.
const _WORDS_MARGIN := 140.0
const _NARRATION_FADE_SEC := 0.6

## The music under the story: a quiet meadow song at home, silence once the world breaks, the fight's song at the
## circle. Cues of [code]music_library.tres[/code].
const _HOME_MUSIC := &"intro_home"
const _FIGHT_MUSIC := &"battle"
const _MUSIC_IN_SEC := 4.0
const _MUSIC_OUT_SEC := 2.0

## Spoken over the black screen, before the player wakes up.
@export var opening: Narration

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
		"opening":
			_play_the_opening()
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
	ConnectionManager.weather.KeepDry(furniture)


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


## Black, with nothing to click behind it, until the last word is spoken.
func _play_the_opening() -> void:
	_cover.color = Color.BLACK
	_cover.mouse_filter = Control.MOUSE_FILTER_STOP
	if SceneManager.is_loading_screen_up():
		await SceneManager.loading_finished

	await narrate(opening)
	_cover.mouse_filter = Control.MOUSE_FILTER_IGNORE
	ConnectionManager.session.intro_connector.OpeningPlayed()


## The dark recedes from the middle of the screen like a blindness wearing off.
func _wake_up() -> void:
	_vignette.material.set_shader_parameter("clear_radius", _CLOSED_RADIUS)
	_vignette.visible = true
	_cover.color.a = 0.0
	await get_tree().create_timer(_WAKE_UP_HOLD_SEC).timeout

	var clearing := create_tween().set_trans(Tween.TRANS_SINE).set_ease(Tween.EASE_IN)
	clearing.tween_property(_vignette.material, "shader_parameter/clear_radius", _OPEN_RADIUS, _WAKE_UP_CLEAR_SEC)
	await clearing.finished
	_vignette.visible = false


func _play_sound(sound_name: String) -> void:
	var path := _SOUND_PATH % sound_name
	if ResourceLoader.exists(path):
		var player := _play(load(path))
		player.finished.connect(player.queue_free)


func _play(sound: AudioStream) -> AudioStreamPlayer:
	var player := AudioStreamPlayer.new()
	player.bus = AudioManager.EFFECTS
	player.stream = sound
	add_child(player)
	player.play()
	return player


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


## Speaks [param narration] and shows its lines, until all of it is over.
func narrate(narration: Narration) -> void:
	var voice := _play(narration.voice()) if narration.voice() != null else null
	var length := narration.seconds()
	var clock := 0.0
	while clock < length:
		var line := narration.line_at(clock)
		_words.modulate.a = line.opacity_at(clock, _NARRATION_FADE_SEC) if line != null else 0.0
		if line != null:
			_put_words(tr(line.text_key))
		await get_tree().process_frame
		clock = voice.get_playback_position() if voice != null and voice.playing else clock + get_process_delta_time()
	_words.modulate.a = 0.0
	if voice != null:
		voice.queue_free()


## Shows a line until [method fall_silent].
func say(line: String, seconds: float) -> void:
	_put_words(line)
	await _fade_words(1.0, seconds)


func fall_silent(seconds: float) -> void:
	await _fade_words(0.0, seconds)


## In the middle of a covered screen, and below what there is to see on an open one.
func _put_words(line: String) -> void:
	var is_covered := is_equal_approx(_cover.color.a, 1.0)
	_words.vertical_alignment = VERTICAL_ALIGNMENT_CENTER if is_covered else VERTICAL_ALIGNMENT_BOTTOM
	_words.offset_bottom = 0.0 if is_covered else -_WORDS_MARGIN
	_words.text = line


func _fade_words(alpha: float, seconds: float) -> void:
	var fade := create_tween()
	fade.tween_property(_words, "modulate:a", alpha, seconds)
	await fade.finished
