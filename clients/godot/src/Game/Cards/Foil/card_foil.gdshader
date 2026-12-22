shader_type canvas_item;
// Holographic foil under the ink of a card. It goes on every part of a card face that is printed on foil.

#include "res://Game/Cards/Foil/foil_part.gdshaderinc"

void fragment() {
	COLOR.rgb = printed_on_foil(COLOR.rgb, TIME);
}
