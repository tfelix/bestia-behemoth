class_name TutorialTriggers
extends Node
## Watches the game for the moments one batch of hints is about, and offers or closes them through the coach.

var coach: TutorialCoach


func start(tutorial_coach: TutorialCoach) -> void:
	coach = tutorial_coach
	coach.target_registered.connect(_on_target_registered)
	_on_start()


## Connect to the game here; [member coach] is set.
func _on_start() -> void:
	pass


## The UI hands the tutorial its windows and panels as targets, so this is where triggers connect to them.
func _on_target_registered(_target_id: StringName, _control: Control) -> void:
	pass
