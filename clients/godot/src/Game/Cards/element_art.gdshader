shader_type canvas_item;
// A picture for a card that has no painting: drifts of the element's colour with the First Hunt star behind them.

#include "res://Game/Cards/Booster/emblem.gdshaderinc"

uniform vec4 tint : source_color = vec4(0.6, 0.6, 0.65, 1.0);
uniform float variant = 0.0;
uniform float aspect = 1.4;

float drifts(vec2 p) {
	float sum = 0.0;
	float share = 0.55;
	for (int i = 0; i < 4; i++) {
		sum += noise(p) * share;
		p = mat2(vec2(1.6, 1.2), vec2(-1.2, 1.6)) * p + 7.3;
		share *= 0.5;
	}
	return sum;
}

void fragment() {
	vec2 p = (UV - 0.5) * vec2(aspect, 1.0);
	vec2 seed = vec2(fract(variant * 0.618) * 40.0, fract(variant * 0.381) * 40.0);
	float bend = drifts(p * 2.2 + seed);
	float cloud = drifts(p * 3.0 + seed + bend * 2.4);

	vec3 deep = tint.rgb * 0.22;
	vec3 light = mix(tint.rgb, vec3(1.0, 0.96, 0.88), 0.45);
	vec3 colour = mix(deep, tint.rgb, smoothstep(0.25, 0.62, cloud));
	colour = mix(colour, light, smoothstep(0.55, 0.85, cloud + 0.25 * (0.5 - length(p))));

	float star = emblem(p / 0.42);
	colour = mix(colour, light, star * 0.38 * smoothstep(0.75, 0.35, cloud));
	colour *= 1.0 - 0.55 * smoothstep(0.35, 0.95, length(p));
	COLOR = vec4(colour, 1.0);
}
