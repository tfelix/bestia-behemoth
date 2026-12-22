@tool
class_name FrameStyleBox
extends StyleBox
## A filled surface with a one-colour pixel frame on it: a button, or something the player reads in the world, such as
## a dialog or a town sign.

## White lines on transparent ground, drawn at their own pixel size and tinted with [member line].
@export var frame: Texture2D:
	set(value):
		frame = value
		emit_changed()
## How many texture pixels from each edge belong to the corners. Between them the frame is stretched, so leave one
## plain pixel after the ornament or it smears along the edge.
@export var corner := 22:
	set(value):
		corner = value
		emit_changed()
## How far the fill reaches past the frame. It keeps the outer line readable on a world of the same colour.
@export var rim := 1.0:
	set(value):
		rim = value
		emit_changed()
@export var fill := Color.WHITE:
	set(value):
		fill = value
		emit_changed()
@export var line := Color.BLACK:
	set(value):
		line = value
		emit_changed()


func _draw(to_canvas_item: RID, rect: Rect2) -> void:
	RenderingServer.canvas_item_add_rect(to_canvas_item, rect, fill)
	if frame == null:
		return
	RenderingServer.canvas_item_add_nine_patch(
		to_canvas_item,
		rect.grow(-rim),
		Rect2(Vector2.ZERO, frame.get_size()),
		frame.get_rid(),
		Vector2.ONE * corner,
		Vector2.ONE * corner,
		RenderingServer.NINE_PATCH_STRETCH,
		RenderingServer.NINE_PATCH_STRETCH,
		false,
		line
	)
