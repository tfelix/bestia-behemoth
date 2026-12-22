class_name CameraShake extends Resource
## How hard and how long a blow shakes the view, and how far away it is still felt. See [CameraShaker].

## How far the picture moves at its hardest, as a share of the screen's height, so it looks the same at every zoom.
@export_range(0.0, 0.1, 0.001) var strength := 0.01
@export_range(0.0, 5.0, 0.05, "suffix:°") var roll_degrees := 0.3
@export_range(0.05, 5.0, 0.05, "suffix:s") var seconds := 0.6
@export_range(1.0, 30.0, 0.5, "suffix:Hz") var frequency := 12.0
## Felt in full up to this far from the blow.
@export_range(0.0, 200.0, 0.5, "suffix:m") var full_metres := 6.0
## No longer felt this far from it.
@export_range(0.0, 200.0, 0.5, "suffix:m") var reach_metres := 35.0


## The share of the shake that arrives [param metres] away from a blow [param size] times as big as usual.
func felt_at(metres: float, size: float) -> float:
	return size * (1.0 - smoothstep(full_metres * size, reach_metres * size, metres))
