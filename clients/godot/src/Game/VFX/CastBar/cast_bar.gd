extends Sprite3D
class_name CastBar

## White bar above an entity's head that fills up while it channels a skill, flashes when the skill goes off and
## turns red when the cast is broken off.
##
## The bar runs on its own between the server's updates and is full when the end of the cast is due here. An update
## only changes how fast the rest fills, so a bar shown at the key press goes on without a jump.

const _COMPLETED_COLOR := Color(1.0, 0.93, 0.6)
const _INTERRUPTED_COLOR := Color(1.0, 0.35, 0.3)
const _FADE_SECONDS := 0.18

var _progress: float = 0.0
var _remaining_seconds: float = 0.0
var _casting: bool = false
var _fade: Tween = null

@onready var _progress_bar: ProgressBar = $SubViewport/Control/ProgressBar


## The server's word on the cast.
func update_casting(msg: CastingComponentSMSG) -> void:
	if msg.TotalSeconds <= 0.0:
		return
	if not _casting:
		_start(1.0 - msg.RemainingSeconds / msg.TotalSeconds)
	_remaining_seconds = msg.RemainingSeconds


## Shows a cast the server has not confirmed yet, due to end in [param seconds].
func predict_cast(seconds: float) -> void:
	_start(0.0)
	_remaining_seconds = seconds


## The cast ran to its end.
func finish_casting() -> void:
	if _casting:
		_progress = 1.0
		_refresh()
	_end(_COMPLETED_COLOR)


func interrupt_casting() -> void:
	_end(_INTERRUPTED_COLOR)


## Takes the bar down without saying how the cast ended.
func clear_casting() -> void:
	_casting = false
	if _fade != null:
		_fade.kill()
	visible = false


func is_casting() -> bool:
	return _casting


func _start(progress: float) -> void:
	clear_casting()
	_casting = true
	_progress = clampf(progress, 0.0, 1.0)
	modulate = Color.WHITE
	visible = true
	_refresh()


func _end(color: Color) -> void:
	if not _casting:
		return
	_casting = false
	modulate = color
	_fade = create_tween()
	_fade.tween_property(self, "modulate:a", 0.0, _FADE_SECONDS)
	_fade.tween_callback(hide)


func _process(delta: float) -> void:
	if not _casting:
		return

	# Held full once due, until the server says how it ended.
	var share := 1.0 if _remaining_seconds <= delta else delta / _remaining_seconds
	_progress += (1.0 - _progress) * share
	_remaining_seconds = maxf(_remaining_seconds - delta, 0.0)
	_refresh()


func _refresh() -> void:
	if _progress_bar != null:
		_progress_bar.value = _progress


func _ready() -> void:
	visible = false
	_progress_bar.max_value = 1.0
	_progress_bar.step = 0.0
	_progress_bar.value = 0.0
