class_name IntroVideo
extends Control
## The video that ends the intro, spoken in English, with its lines in the player's language below it. Black bars fill
## the screen where it is wider or taller than the video.

## Godot plays Ogg Theora only.
@export_file("*.ogv") var video_path := "res://Intro/Video/rebirth.ogv"
@export var subtitles: Array[VideoSubtitle] = []

@export var frame: AspectRatioContainer
@export var player: VideoStreamPlayer
@export var line: Label


func _ready() -> void:
	hide()
	set_process(false)


## False until the video has been made.
func exists() -> bool:
	return ResourceLoader.exists(video_path)


func play() -> void:
	player.stream = load(video_path)
	show()
	player.play()
	var size_in_pixels := player.get_video_texture().get_size()
	if size_in_pixels.y > 0.0:
		frame.ratio = size_in_pixels.x / size_in_pixels.y
	set_process(true)
	await player.finished
	set_process(false)
	line.text = ""


func _process(_delta: float) -> void:
	line.text = _line_at(player.stream_position)


func _line_at(seconds: float) -> String:
	for subtitle in subtitles:
		if seconds >= subtitle.from_sec and seconds < subtitle.to_sec:
			return tr(subtitle.text_key)
	return ""
