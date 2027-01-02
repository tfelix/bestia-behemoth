class_name WorkBits extends Resource
## What flies or rises at every blow of one kind of work, and from where.

## Its root is a [WorkBurst].
@export var burst: PackedScene
## Over the station rather than in front of the worker's hands.
@export var over_station := false
## Above the station's ground, or up a body of a master's size.
@export_range(0.0, 4.0, 0.05, "suffix:m") var height := 1.15
@export_range(0.1, 5.0, 0.05) var size := 1.0
@export var tint := Color.WHITE
