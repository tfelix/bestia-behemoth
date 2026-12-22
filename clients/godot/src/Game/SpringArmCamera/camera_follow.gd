extends Camera3D

@export var spring_arm_position: Node3D
@export var lerp_power: float = 1.0


func _process(delta: float) -> void:
	# A plain delta * lerp_power overshoots on a frame longer than 1 / lerp_power, and flies off on several of them.
	position = position.lerp(spring_arm_position.position, 1.0 - exp(-lerp_power * delta))
