class_name AreaWhirl extends AreaPart
## Streaks circling round the middle, on an open cylinder one can see through.

@export_range(0.2, 10.0, 0.1, "suffix:m") var height := 2.0


func _ready() -> void:
	# The cylinder has a radius and a height of 1.
	drawn.scale = Vector3(width * 0.5, height, width * 0.5)
	super()
