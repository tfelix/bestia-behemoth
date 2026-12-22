shader_type canvas_item;

#include "res://Game/Cards/element_art.gdshaderinc"
#include "res://Game/Cards/Foil/foil_part.gdshaderinc"

void fragment() {
	COLOR.rgb = printed_on_foil(COLOR.rgb * element_art(UV), TIME);
}
