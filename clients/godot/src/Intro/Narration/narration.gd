class_name Narration
extends Resource
## A spoken text of the intro. Its lines follow the recording, or a clock of their own while there is none.

## The file may still be missing: the lines then show without a voice. With a recording in place, set their times to it.
@export_file("*.ogg", "*.wav", "*.mp3") var voice_path := ""
@export var lines: Array[TimedLine] = []


func voice() -> AudioStream:
	return load(voice_path) if ResourceLoader.exists(voice_path) else null


## Until the last word is spoken and the last line is gone.
func seconds() -> float:
	var recording := voice()
	return maxf(recording.get_length() if recording != null else 0.0, lines[-1].to_sec)


func line_at(at_seconds: float) -> TimedLine:
	for line in lines:
		if line.is_shown_at(at_seconds):
			return line
	return null
