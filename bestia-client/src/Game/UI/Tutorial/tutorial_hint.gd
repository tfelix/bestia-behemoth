class_name TutorialHint
extends Resource
## One tutorial hint: its steps and the on-screen control each step points at.
##
## The words live in [code]tutorial.csv[/code], keyed by [member id] - see [method title_key] and [method text_key].

@export var id: StringName

## One target per step, as registered with [method TutorialCoach.register_target]. Empty for a step that
## points at nothing.
@export var step_targets: Array[StringName] = [&""]

## A step moves on by itself once its next step's target is on screen: a step that asks to open a window ends
## when the window opens.
@export var advance_when_next_shows := false

## Shown even in the middle of a fight, for a hint about surviving that fight.
@export var urgent := false

## The player closes it by reading it. Otherwise only doing what it asks closes it, or the [code]x[/code].
@export var closes_on_read := false

@export var icon: Texture2D


func step_count() -> int:
	return step_targets.size()


func target_of(step: int) -> StringName:
	return step_targets[step]


func title_key() -> String:
	return "TUTORIAL_%s_TITLE" % _key_stem()


## Counted from 0 here and from 1 in the csv, where translators read it.
func text_key(step: int) -> String:
	return "TUTORIAL_%s_TEXT_%d" % [_key_stem(), step + 1]


## The short label beside the target. Optional: without a row the target only gets the ring.
func callout_key(step: int) -> String:
	return "TUTORIAL_%s_CALLOUT_%d" % [_key_stem(), step + 1]


func _key_stem() -> String:
	return String(id).to_upper()
