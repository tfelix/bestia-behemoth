// A wandering soul: a round head with two hollow eyes and a tail that waves below it. The quad stands upright.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;
uniform float opacity : hint_range(0.0, 1.0) = 0.7;

const vec2 HEAD = vec2(0.0, 0.26);
const float HEAD_RADIUS = 0.2;

varying flat float seed;

void vertex() {
	seed = fract(float(INSTANCE_ID) * 0.61803);
}

void fragment() {
	float below_head = clamp((UV.y - HEAD.y) / (1.0 - HEAD.y), 0.0, 1.0);
	float sway = sin(UV.y * 7.0 - TIME * 4.0 + seed * TAU) * 0.16 * below_head;
	vec2 at = vec2(UV.x - 0.5 - sway, UV.y);

	float half_width = HEAD_RADIUS * pow(1.0 - below_head, 0.8);
	float from_axis = UV.y < HEAD.y ? length(at - HEAD) / HEAD_RADIUS : abs(at.x) / max(half_width, 0.001);
	float shape = 1.0 - smoothstep(0.55, 1.0, from_axis);
	shape *= 1.0 - below_head * below_head;

	vec2 eye = (vec2(abs(at.x), at.y) - HEAD - vec2(0.075, 0.01)) / vec2(0.035, 0.06);
	float is_eye = 1.0 - smoothstep(0.7, 1.1, length(eye));

	ALBEDO = mix(mix(secondary_color, primary_color, shape), tertiary_color * 0.3, is_eye) * emission;
	ALPHA = shape * opacity * COLOR.a;
}
