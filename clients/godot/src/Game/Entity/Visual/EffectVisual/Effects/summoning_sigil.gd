extends Visual

## The blood-red sigil carved into the intro's stone circle. A decal, so it lies on the stones like paint. Only its
## lines glow, with a slow double beat, while the sigil turns; no light, so the glow stays on the lines.
## Mist, black wisps, shafts of light and embers rise from it, as if the ground had been torn open.

@export var beat_seconds := 1.8
@export var beat_depth := 0.9
@export var turn_degrees_per_second := 2.0

@onready var _decal: Decal = $Decal

var _elapsed := 0.0
var _base_emission := 0.0


func _ready() -> void:
	_base_emission = _decal.emission_energy


func setup_visual(_msg: VisualComponentSMSG) -> void:
	pass


func _process(delta: float) -> void:
	_elapsed += delta
	_decal.rotate_y(deg_to_rad(turn_degrees_per_second) * delta)
	var swell := 1.0 + _heartbeat(fmod(_elapsed, beat_seconds) / beat_seconds) * beat_depth
	_decal.emission_energy = _base_emission * swell


## A strong beat and a weaker one right after it, then rest: 0 to about 1 over one period.
static func _heartbeat(phase: float) -> float:
	return exp(-pow((phase - 0.06) / 0.05, 2.0)) + 0.6 * exp(-pow((phase - 0.24) / 0.06, 2.0))
