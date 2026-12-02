class_name TutorialTriggers
extends Node
## Watches the game for the moments one batch of hints is about, and offers or closes them through the coach.

var coach: TutorialCoach


func start(tutorial_coach: TutorialCoach) -> void:
	coach = tutorial_coach
	_on_start()


## Connect to the game here; [member coach] is set.
func _on_start() -> void:
	pass
