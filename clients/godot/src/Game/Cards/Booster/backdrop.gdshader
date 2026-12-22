shader_type canvas_item;
// Slow violet smoke behind the show, darkest at the edges of the screen.

#include "emblem.gdshaderinc"

uniform vec4 deep : source_color = vec4(0.018, 0.012, 0.035, 1.0);
uniform vec4 smoke : source_color = vec4(0.24, 0.12, 0.46, 1.0);
uniform vec4 ember : source_color = vec4(0.30, 0.12, 0.10, 1.0);
uniform float opacity = 0.96;

float drifting(vec2 p) {
	float value = 0.0;
	float weight = 0.5;
	for (int i = 0; i < 4; i++) {
		value += weight * noise(p);
		p = p * 2.07 + vec2(17.3, 9.1);
		weight *= 0.5;
	}
	return value;
}

void fragment() {
	vec2 p = (UV - 0.5) * vec2(SCREEN_PIXEL_SIZE.y / SCREEN_PIXEL_SIZE.x, 1.0);
	float warp = drifting(p * 2.2 + vec2(TIME * 0.03, 0.0));
	float cloud = drifting(p * 2.6 + warp * 1.6 - vec2(0.0, TIME * 0.045));
	float glow = 1.0 - smoothstep(0.05, 0.95, length(p));
	vec3 colour = mix(deep.rgb, smoke.rgb, smoothstep(0.28, 0.8, cloud) * glow);
	colour += ember.rgb * smoothstep(0.55, 0.95, warp) * glow * 0.45;
	COLOR = vec4(colour, opacity);
}
