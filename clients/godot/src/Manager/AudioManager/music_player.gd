extends Node
class_name MusicPlayer

## Plays the music: one cue at a time, crossfaded, with a looping combat layer over it and stingers on top.
##
## What plays is decided elsewhere. In the menus it is the scene, see [constant CONTEXT_OF_SCENE]; scenes not
## listed there keep whatever is playing, so the settings and credits screens do not restart the menu music. In
## the world it is the MusicDirector in Game.tscn, which calls [method play_cue].

## A cue played with [constant Repeat.ONCE] reached its end, or had no song to play.
signal cue_ended(cue: StringName)

## What a cue does when its song ends.
enum Repeat {
	## Starts again without a pause.
	LOOP,
	## Stops, and says so with [signal cue_ended].
	ONCE,
}

const MENU := &"menu"
const WORLD := &"world"

const CONTEXT_OF_SCENE := {
	"res://Menu/Main/Main.tscn": MENU,
	"res://Game/Game.tscn": WORLD,
	"res://Intro/IntroGame.tscn": WORLD,
}

const LIBRARY_PATH := "res://Manager/AudioManager/music_library.tres"

const COMBAT_LAYER := &"combat_layer"

## A cue left and taken up again within this long carries on where it was, so a short fight does not restart the
## song it interrupted.
const _RESUME_WITHIN_SECONDS := 90.0
## Too close to its end to be worth resuming.
const _RESUME_TAIL_SECONDS := 10.0

## A looping song starts again this long before its end. The songs close on up to two seconds of near silence,
## which would sound like a pause.
const _LOOP_OVERLAP_SECONDS := 2.0

const _MENU_CROSSFADE_SECONDS := 2.5
const _LAYER_FADE_IN_SECONDS := 1.0
const _LAYER_FADE_OUT_SECONDS := 3.0

## About -8 dB under a stinger.
const _DUCKED := 0.4
const _DUCK_IN_SECONDS := 0.3
const _DUCK_OUT_SECONDS := 1.0

var library: MusicLibrary

var _context: StringName = &""
var _cue: StringName = &""
var _repeat := Repeat.ONCE

# Two players, so the outgoing song can fade while the incoming one rises.
var _current: AudioStreamPlayer
var _fading: AudioStreamPlayer
var _layer: AudioStreamPlayer

## Each player's share of the volume, 0 to 1, before ducking. Tweened by the fades; applied in _process.
var _mix: Dictionary[AudioStreamPlayer, float] = {}
var _duck := 1.0
var _stingers_playing := 0
var _is_layer_on := false

var _fade: Tween
var _layer_fade: Tween
var _duck_tween: Tween

## Where each cue was left: cue -> [playback seconds, Time.get_ticks_msec() when it was left].
var _left_at: Dictionary[StringName, Array] = {}


func _ready() -> void:
	library = load(LIBRARY_PATH) as MusicLibrary
	if library == null:
		push_error("MusicPlayer: could not load %s; playing no music" % LIBRARY_PATH)
		library = MusicLibrary.new()

	_current = _new_player()
	_fading = _new_player()
	_layer = _new_player()

	SceneManager.scene_changed.connect(_on_scene_changed)
	# The main scene is loaded by the engine rather than through SceneManager, so nothing announces it.
	_announce_main_scene.call_deferred()


func _process(_delta: float) -> void:
	for player in _mix:
		player.volume_linear = _mix[player] * _duck

	if _repeat == Repeat.LOOP and _current.playing:
		if _current.get_playback_position() >= _current.stream.get_length() - _LOOP_OVERLAP_SECONDS:
			_start_again()


## Plays [param cue]'s song, crossfading over [param fade_seconds]. The cue already playing is left alone, so a
## caller may ask every time it decides. [code]&""[/code], or a cue whose song is still missing, fades to silence.
func play_cue(cue: StringName, fade_seconds: float, repeat := Repeat.LOOP) -> void:
	_repeat = repeat
	if cue == _cue:
		return

	_remember_where_left()
	_cue = cue

	var stream := _stream_for(cue)
	_crossfade(stream, _resume_point(cue, stream), fade_seconds, fade_seconds)

	if stream == null and repeat == Repeat.ONCE:
		cue_ended.emit.call_deferred(cue)


## The looping combat drums over whatever plays. Asking for what is already so does nothing.
func set_combat_layer(is_on: bool) -> void:
	var stream := library.track(COMBAT_LAYER)
	if stream == null or is_on == _is_layer_on:
		return
	_is_layer_on = is_on

	if _layer_fade != null:
		_layer_fade.kill()
	_layer_fade = create_tween()

	if is_on:
		if not _layer.playing:
			_layer.stream = stream
			_mix[_layer] = 0.0
			_layer.play()
		_layer_fade.tween_method(_set_mix.bind(_layer), _mix[_layer], 1.0, _LAYER_FADE_IN_SECONDS)
	else:
		_layer_fade.tween_method(_set_mix.bind(_layer), _mix[_layer], 0.0, _LAYER_FADE_OUT_SECONDS)
		_layer_fade.tween_callback(_layer.stop)


## A short piece over the music, which ducks while it plays.
func play_stinger(cue: StringName) -> void:
	var stream := library.track(cue)
	if stream == null:
		return

	var stinger := AudioStreamPlayer.new()
	stinger.bus = AudioManager.MUSIC
	stinger.stream = stream
	stinger.finished.connect(_on_stinger_finished.bind(stinger))
	add_child(stinger)
	stinger.play()

	_stingers_playing += 1
	_duck_to(_DUCKED, _DUCK_IN_SECONDS)


func play_context(context: StringName) -> void:
	if context == _context:
		return

	_context = context
	set_combat_layer(false)
	# The world starts silent; its director picks the first cue as soon as it knows where the player is.
	play_cue(MENU if context == MENU else &"", _MENU_CROSSFADE_SECONDS)


func _announce_main_scene() -> void:
	var scene := get_tree().current_scene
	if scene != null:
		_on_scene_changed(scene.scene_file_path)


func _on_scene_changed(path: String) -> void:
	if CONTEXT_OF_SCENE.has(path):
		play_context(CONTEXT_OF_SCENE[path])


func _stream_for(cue: StringName) -> AudioStream:
	if cue == MENU:
		return _pick(library.menu_tracks)
	if cue == &"":
		return null
	return library.track(cue)


func _remember_where_left() -> void:
	if _cue != &"" and _current.playing:
		_left_at[_cue] = [_current.get_playback_position(), Time.get_ticks_msec()]


func _resume_point(cue: StringName, stream: AudioStream) -> float:
	var left: Array = _left_at.get(cue, [])
	_left_at.erase(cue)
	if stream == null or left.is_empty():
		return 0.0

	var seconds_away := (Time.get_ticks_msec() - int(left[1])) / 1000.0
	var position: float = left[0]
	if seconds_away > _RESUME_WITHIN_SECONDS or position > stream.get_length() - _RESUME_TAIL_SECONDS:
		return 0.0
	return position


## The song's next round, at full volume at once: it opens as the song was written, over the fading tail.
func _start_again() -> void:
	_crossfade(_stream_for(_cue), 0.0, _LOOP_OVERLAP_SECONDS, 0.0)


func _crossfade(
	stream: AudioStream, from_seconds: float, fade_out_seconds: float, fade_in_seconds: float
) -> void:
	var outgoing := _current
	_current = _fading
	_fading = outgoing

	if _fade != null:
		_fade.kill()
	_fade = create_tween().set_parallel()
	_fade.tween_method(_set_mix.bind(_fading), _mix[_fading], 0.0, fade_out_seconds)
	_fade.tween_callback(_fading.stop).set_delay(fade_out_seconds)

	_current.stop()
	if stream == null:
		return

	_current.stream = stream
	_mix[_current] = 0.0
	_current.play(from_seconds)
	_fade.tween_method(_set_mix.bind(_current), 0.0, 1.0, fade_in_seconds)


func _set_mix(value: float, player: AudioStreamPlayer) -> void:
	_mix[player] = value


func _duck_to(level: float, seconds: float) -> void:
	if _duck_tween != null:
		_duck_tween.kill()
	_duck_tween = create_tween()
	_duck_tween.tween_property(self, "_duck", level, seconds)


## A random track, but not the one that just played when there is a choice.
func _pick(tracks: Array[AudioStream]) -> AudioStream:
	if tracks.is_empty():
		return null

	var candidates := tracks.filter(func(track): return track != _fading.stream)
	if candidates.is_empty():
		candidates = tracks

	return candidates.pick_random()


func _new_player() -> AudioStreamPlayer:
	var player := AudioStreamPlayer.new()
	player.bus = AudioManager.MUSIC
	player.finished.connect(_on_track_finished.bind(player))
	add_child(player)
	_mix[player] = 0.0
	return player


func _on_track_finished(player: AudioStreamPlayer) -> void:
	if player == _layer:
		_layer.play()
		return
	if player != _current:
		return

	match _repeat:
		Repeat.LOOP:
			_start_again()
		Repeat.ONCE:
			cue_ended.emit(_cue)


func _on_stinger_finished(stinger: AudioStreamPlayer) -> void:
	stinger.queue_free()
	_stingers_playing -= 1
	if _stingers_playing == 0:
		_duck_to(1.0, _DUCK_OUT_SECONDS)
