class_name WorkMotion extends Resource
## How a body with hands goes about one kind of work.

@export var clip: StringName
## Seconds into the clip at which the work shows: the hammer hits, the saw is through.
@export var blows: Array[float] = []
@export_range(0.1, 3.0, 0.05) var speed := 1.0
## In hand for the work, in grip space as [HeldGear] says. None leaves the hands empty.
@export var tool: PackedScene
## Works with whatever is equipped, which then is the right tool already.
@export var uses_worn_gear := false
