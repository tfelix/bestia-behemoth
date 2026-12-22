// The dark mist that seeps out of the summoning sigil: a camera-facing puff torn open by scrolling noise.
// Ragged and nearly black, with the sigil's red caught in it while a puff is young and low.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

uniform sampler2D noise : repeat_enable, filter_linear_mipmap;
uniform sampler2D depth_texture : hint_depth_texture, filter_nearest;

uniform vec4 dark : source_color = vec4(0.03, 0.0, 0.015, 1.0);
uniform vec4 lit : source_color = vec4(0.55, 0.03, 0.05, 1.0);
uniform float opacity : hint_range(0.0, 1.0) = 0.7;
// How much of a puff the noise eats: 0 leaves a round cloud, 1 a few rags.
uniform float raggedness : hint_range(0.0, 1.0) = 0.55;
uniform vec2 noise_scale = vec2(0.5, 0.5);
uniform vec2 scroll = vec2(0.02, 0.06);
// Metres over which a puff fades where it meets the ground.
uniform float ground_fade : hint_range(0.01, 4.0) = 0.8;
// How far up a puff the sigil's light reaches: 1 lights all of it, near 0 only its foot.
uniform float light_reach : hint_range(0.01, 1.0) = 0.6;
// How far it turns over its life, in radians. 0 keeps it upright.
uniform float turn : hint_range(-3.2, 3.2) = 0.0;

varying float age;
varying float seed;

void vertex() {
	age = INSTANCE_CUSTOM.y;
	seed = fract(float(INSTANCE_ID) * 0.61803);

	vec3 size = vec3(length(MODEL_MATRIX[0].xyz), length(MODEL_MATRIX[1].xyz), 1.0);
	float angle = turn * (seed * 2.0 - 1.0) * (1.0 + age);
	mat4 facing = mat4(INV_VIEW_MATRIX[0], INV_VIEW_MATRIX[1], INV_VIEW_MATRIX[2], MODEL_MATRIX[3]);
	mat4 turned = mat4(
		vec4(cos(angle) * size.x, sin(angle) * size.x, 0.0, 0.0),
		vec4(-sin(angle) * size.y, cos(angle) * size.y, 0.0, 0.0),
		vec4(0.0, 0.0, 1.0, 0.0),
		vec4(0.0, 0.0, 0.0, 1.0));
	MODELVIEW_MATRIX = VIEW_MATRIX * facing * turned;
}

void fragment() {
	vec2 from_middle = UV * 2.0 - 1.0;
	float body = 1.0 - smoothstep(0.0, 1.0, length(from_middle));

	vec2 at = UV * noise_scale + vec2(seed * 7.3, seed * 3.1);
	float coarse = texture(noise, at + scroll * TIME).r;
	float fine = texture(noise, at * 2.7 - scroll * 1.6 * TIME).r;
	float cloud = mix(coarse, fine, 0.35);
	// An older puff is torn further open, so it dissolves instead of only fading.
	float torn = raggedness * mix(0.8, 1.25, age);
	float density = smoothstep(0.0, 0.5, body) * smoothstep(torn, torn + 0.35, cloud + body * 0.4);

	float behind = texture(depth_texture, SCREEN_UV).r;
	vec4 behind_view = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, behind, 1.0);
	float gap = VERTEX.z - behind_view.z / behind_view.w;

	// Lit from the sigil below it, less the higher it has climbed.
	float glow = (1.0 - 0.7 * age) * (0.3 + 0.9 * fine) * smoothstep(1.0 - 2.0 * light_reach, 1.0, from_middle.y);
	ALBEDO = mix(dark.rgb, lit.rgb, glow) * COLOR.rgb;
	ALPHA = density * opacity * COLOR.a * clamp(gap / ground_fade, 0.0, 1.0);
}
