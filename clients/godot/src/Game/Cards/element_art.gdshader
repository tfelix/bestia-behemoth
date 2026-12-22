shader_type canvas_item;

#include "res://Game/Cards/element_art.gdshaderinc"

void fragment() {
	COLOR.rgb *= element_art(UV);
}
