class_name WornPiece extends Resource
## One piece of worn gear as it is drawn on one body.

## Holds one mesh, skinned to the body's bones.
@export var model: PackedScene
## White where the piece hides the skin, in the body's own UV layout. Made by tools/client/build_skin_covers.py.
@export var covers: Image
