class_name TimedLine
extends Resource
## One line of a spoken text: when it shows, and its text in [code]dialogs.csv[/code].

## Seconds into the recording.
@export var from_sec := 0.0
@export var to_sec := 0.0
@export var text_key := ""


func is_shown_at(seconds: float) -> bool:
	return seconds >= from_sec and seconds < to_sec


## It fades in as it begins, and out before it ends.
func opacity_at(seconds: float, fade_seconds: float) -> float:
	return clampf(minf(seconds - from_sec, to_sec - seconds) / fade_seconds, 0.0, 1.0)
