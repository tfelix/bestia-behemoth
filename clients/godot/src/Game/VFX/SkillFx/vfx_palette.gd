class_name VfxPalette extends Resource
## The colours one [VfxScene] is drawn in, so a single scene serves every element.

## The hottest part, the middle of a flash.
@export var primary := Color.WHITE
@export var secondary := Color(0.5, 0.5, 0.5)
## The darkest part, where the effect fades out.
@export var tertiary := Color(0.1, 0.1, 0.1)
## Multiplies the glow the scene was built with.
@export_range(0.0, 4.0, 0.05) var glow := 1.0
@export var light := Color.WHITE
