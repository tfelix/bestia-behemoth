shader_type canvas_item;
render_mode blend_add;
// The glow that licks out from behind a rare card.

#include "emblem.gdshaderinc"

uniform vec2 card_share = vec2(0.5);
uniform float card_height = 1.4;
uniform vec4 inner_colour : source_color = vec4(1.0, 0.82, 0.35, 1.0);
uniform vec4 outer_colour : source_color = vec4(1.0, 0.5, 0.15, 1.0);
uniform float strength = 0.0;

void fragment() {
	vec2 p = (UV - 0.5) / card_share * vec2(1.0, card_height);
	float outside = max(rounded_box(p, vec2(0.5, card_height * 0.5), 0.055), 0.0);
	float angle = atan(p.y, p.x);

	// Tongues of light drifting outward; whole multiples of the angle keep them free of a seam.
	float tongues = 0.5 + 0.25 * sin(angle * 9.0 + TIME * 1.1) + 0.25 * sin(angle * 14.0 - TIME * 1.7);
	float smoke = noise(p * 4.0 + vec2(TIME * 0.35, TIME * 1.1));
	float breath = 0.88 + 0.12 * sin(TIME * 2.3);
	float reach = 0.05 + 0.11 * strength * mix(0.55, 1.25, tongues * smoke * 1.6);

	float halo = exp(-outside / reach) * 0.85;
	float rim = exp(-outside / 0.018);
	vec3 colour = mix(outer_colour.rgb, inner_colour.rgb, clamp(halo * 1.3 + 0.25 * sin(angle * 2.0 + TIME), 0.0, 1.0));

	// Nothing may be left at the border of the rect.
	vec2 to_border = min(UV, 1.0 - UV);
	float fade = smoothstep(0.0, 0.12, min(to_border.x, to_border.y));
	COLOR = vec4(colour, (halo + rim * 0.5) * breath * fade * min(strength, 1.0));
}
