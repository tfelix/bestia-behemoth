@tool
class_name FrameStyleBox
extends StyleBox
## A filled surface with a one-colour pixel frame on it, for what the player reads in the world rather than in the
## game's own interface: a dialog, a noticeboard, a town sign. The colours say what it is made of.

## Keeps the outer line readable on a world of the same colour.
const _RIM := 1.0

## White lines on transparent ground, drawn at their own pixel size and tinted with [member line].
@export var frame: Texture2D:
	set(value):
		frame = value
		emit_changed()
## How many texture pixels from each edge belong to the corners. Between them the frame is stretched.
@export var corner := 22:
	set(value):
		corner = value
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
		rect.grow(-_RIM),
		Rect2(Vector2.ZERO, frame.get_size()),
		frame.get_rid(),
		Vector2.ONE * corner,
		Vector2.ONE * corner,
		RenderingServer.NINE_PATCH_STRETCH,
		RenderingServer.NINE_PATCH_STRETCH,
		false,
		line
	)
