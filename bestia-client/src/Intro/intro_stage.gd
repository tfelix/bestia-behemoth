extends Control

## Plays the intro story's effects that have no server message, as the story cues them through
## [code]ConnectionManager.intro_connector[/code]. See [code]IntroStory.Cues[/code] for their names.

const _BLIND_SHADER := preload("res://Game/UI/BlindVignette/blind_vignette.gdshader")

## The vignette's clear circle, in screen heights: nothing clear, and the whole screen clear.
const _CLOSED_RADIUS := -0.2
const _OPEN_RADIUS := 1.2
const _WAKE_UP_HOLD_SEC := 0.8
const _WAKE_UP_CLEAR_SEC := 4.0

const _QUAKE_SEC := 2.5
## How far the view jolts at the quake's start, in metres; it settles from there.
const _QUAKE_METRES := 0.35

## Sounds a cue plays, looked up by name, so a placeholder can be dropped in later without touching code. A cue whose
## file does not exist yet plays silently.
const _SOUND_PATH := "res://Intro/Audio/%s.ogg"

var _vignette: ColorRect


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

	if ConnectionManager.intro_connector != null:
		ConnectionManager.intro_connector.Cue.connect(_on_cue)


func _on_cue(cue_name: String) -> void:
	match cue_name:
		"wake_up":
			_wake_up()
		"quake":
			_quake()
		"scream":
			_play_sound("scream")
		_:
			push_warning("IntroStage: no effect for cue '%s'" % cue_name)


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
func _quake() -> void:
	var camera := get_viewport().get_camera_3d()
	if camera == null:
		return

	var elapsed := 0.0
	while elapsed < _QUAKE_SEC:
		var strength := _QUAKE_METRES * (1.0 - elapsed / _QUAKE_SEC)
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
