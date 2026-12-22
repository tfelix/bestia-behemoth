shader_type canvas_item;
render_mode blend_add;
// The sheen that runs over the face of a rare card now and then.

#include "emblem.gdshaderinc"

uniform float card_height = 1.4;
uniform vec4 tint : source_color = vec4(1.0, 0.85, 0.5, 1.0);
// 0 is a sheen in one colour, 1 a rainbow.
uniform float iridescence : hint_range(0.0, 1.0) = 0.0;
uniform float seconds = 3.6;

void fragment() {
	vec2 p = (UV - 0.5) * vec2(1.0, card_height);
	float along = p.x + p.y * 0.45;
	float sweep = mix(-1.3, 2.6, fract(TIME / seconds));
	float band = exp(-pow((along - sweep) * 5.0, 2.0)) + 0.4 * exp(-pow((along - sweep + 0.32) * 12.0, 2.0));
	vec3 hues = rainbow(along * 1.2 - TIME * 0.12);
	vec3 colour = mix(tint.rgb, hues, iridescence);
	float glimmer = band * 0.42 + iridescence * 0.10;
	COLOR = vec4(colour, glimmer * covered(rounded_box(p, vec2(0.5, card_height * 0.5), 0.055), 0.0));
}
