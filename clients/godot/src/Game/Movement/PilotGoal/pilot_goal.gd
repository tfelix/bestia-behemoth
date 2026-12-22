@abstract
class_name PilotGoal
extends RefCounted


## Where [MovementPilot] is steering, and what happens when it arrives.
##
## The pilot holds one at a time, so setting a goal is how the one before it is cancelled - which is
## what keeps two of them from steering the player at once.


## The destination in tile x/z, the plane the pilot reasons in.
@abstract func destination() -> Vector2


## How near counts as arrived, in tiles. At least sqrt(2), which MovementPilot asserts and relies on.
@abstract func arrival_tiles() -> float


## Whether arrival waits for the server to finish the walk and is measured from where it says the body stands.
## For a one-shot action the server checks once against its own position; one sent while our drawing of the walk
## is a trip ahead is refused, and nothing sends it again.
func arrives_on_server_position() -> bool:
	return false


## False once this can no longer be reached at all, whatever the player does.
func is_alive() -> bool:
	return true


## Whether the goal stays set after arrival, to follow what it is about when that moves off.
func follows() -> bool:
	return false


## Whether what it is about is walking right now, so that where it stands is already behind it.
func is_on_the_move() -> bool:
	return false


## Runs once on arrival; for a goal that [method follows], on every arrival after a walk.
func on_arrival() -> void:
	pass
