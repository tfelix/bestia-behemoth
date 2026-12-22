// Makes a canvas shader a part of a card face that is printed on foil. The parts share one pattern, because each knows
// where it lies on the card.

#include "res://Game/Cards/Foil/foil_light.gdshaderinc"

// Toward the light, in radians.
instance uniform vec2 lean = vec2(0.0);
instance uniform vec2 card_size = vec2(180.0, 252.0);
// The upper left corner of this part on the card, in pixels.
instance uniform vec2 part_offset = vec2(0.0);
instance uniform float shine = 1.0;
// The card's modulate. COLOR already holds it, and the light of the foil has to dim with the ink.
instance uniform vec3 dimmed = vec3(1.0);
// A number of the card's own: it picks the piece of foil the card is cut from, and when the card sways.
instance uniform float cut = 0.0;

varying vec2 on_card;

void vertex() {
	on_card = (VERTEX + part_offset - card_size * 0.5) / card_size.x;
}

// [colour] holds the card's modulate, as COLOR does.
vec3 printed_on_foil(vec3 colour, float time) {
	vec3 ink = colour / max(dimmed, vec3(0.001));
	return ink_on_foil(ink, foil_light(on_card, lean, cut, time) * shine) * dimmed;
}
