extends Visual
class_name HolyGround

## A small glyph that glows on the ground until the server removes it: a Spell Binding waiting to be tripped.

## How fast and how deep the glow breathes.
@export var pulse_speed := 2.0
@export var pulse_depth := 0.2

@onready var _glow: MeshInstance3D = $Glow

var _elapsed := 0.0
var _base_energy := 0.0


func _ready() -> void:
	_base_energy = _glow.material_override.emission_energy_multiplier


func setup_visual(_msg: VisualComponentSMSG) -> void:
	# Nothing to configure - the id already picked this scene.
	pass


func _process(delta: float) -> void:
	_elapsed += delta
	var pulse := 1.0 + sin(_elapsed * pulse_speed) * pulse_depth
	_glow.material_override.emission_energy_multiplier = _base_energy * pulse
