extends TextureButton

## Wraps an effect's description instead of running it out in one long line, which the plain tooltip does.

const _WRAP_WIDTH := 280
## A description this short fits on one line and keeps its own width.
const _ONE_LINE_CHARS := 40


func _make_custom_tooltip(for_text: String) -> Object:
	var label := Label.new()
	label.theme_type_variation = &"TooltipLabel"
	label.text = for_text
	if for_text.length() > _ONE_LINE_CHARS:
		label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
		label.custom_minimum_size = Vector2(_WRAP_WIDTH, 0)
	return label
