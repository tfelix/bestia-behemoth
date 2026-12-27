// A pair of wings made of light that open feather by feather. The mesh says where each feather is hinged (UV2) and how
// far out along the wing it sits (red of the vertex colour), see tools/client/build_level_up_fx.py.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_always, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(1.0, 0.85, 0.5);
uniform vec3 tertiary_color : source_color = vec3(0.8, 0.5, 0.15);
uniform float emission = 1.0;

group_uniforms Shape;
// How far a feather takes the secondary colour towards its tip.
uniform float gilded_tips : hint_range(0.0, 1.0) = 0.6;
// How much the ground shows through the tips.
uniform float sheer_tips : hint_range(0.0, 1.0) = 0.5;
// The line that sets one feather off from the next.
uniform float outline : hint_range(0.0, 1.0) = 0.5;

group_uniforms Animation;
// 0 is folded. Above 1 the wings overshoot, which gives them weight.
uniform float open_amount : hint_range(0.0, 1.5) = 1.0;
// Lifts the wings from the shoulder, in radians.
uniform float beat : hint_range(-1.0, 1.0) = 0.0;
// Where along the wing a gleam is, from the shoulder at 0 to the hand at 1.
uniform float gleam_at : hint_range(-0.5, 1.5) = -0.5;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

const float SHAFT_AT = 0.42;

varying float outwards;
varying float layer;

vec2 rotated(vec2 v, float angle) {
	return mat2(vec2(cos(angle), sin(angle)), vec2(-sin(angle), cos(angle))) * v;
}

void vertex() {
	outwards = COLOR.r;
	layer = COLOR.g;
	vec2 hinge = vec2(UV2.x, 1.0 - UV2.y);
	float side = hinge.x < 0.0 ? 1.0 : -1.0;
	float folded = 1.0 - open_amount;

	vec2 feather = rotated(VERTEX.xy - hinge, side * folded * mix(0.15, 2.3, outwards));
	hinge *= vec2(1.0 - folded * 0.7, 1.0 - folded * 0.35);
	VERTEX.xy = rotated(hinge + feather, -side * beat * smoothstep(0.0, 0.9, abs(hinge.x) + outwards * 0.3));
	VERTEX.z -= beat * 0.35 * outwards;
}

void fragment() {
	float along = 1.0 - UV.y;
	float to_edge = min(UV.x, 1.0 - UV.x) * 2.0;
	float barbs = sin((along * 34.0 + abs(UV.x - SHAFT_AT) * 14.0) * TAU * 0.5) * 0.5 + 0.5;

	vec3 color = mix(primary_color, secondary_color, gilded_tips * smoothstep(0.25, 1.0, along) * (1.0 - layer * 0.5));
	color = mix(color, tertiary_color, outline * (1.0 - smoothstep(0.0, 0.34, to_edge)) * smoothstep(0.05, 0.4, along));
	color = mix(color, secondary_color, barbs * 0.10 * smoothstep(0.1, 0.5, along));
	color = mix(color, primary_color, (1.0 - smoothstep(0.02, 0.07, abs(UV.x - SHAFT_AT))) * 0.7);

	float gleam = exp(-pow((outwards - gleam_at) / 0.13, 2.0));
	ALBEDO = mix(color, primary_color * 1.15, gleam) * emission;
	// The engine's own edge smoothing is too coarse for this many thin tips.
	float smooth_edge = smoothstep(0.0, fwidth(to_edge) * 1.5, to_edge);
	ALPHA = smooth_edge * (1.0 - sheer_tips * smoothstep(0.35, 1.0, along) * (1.0 - layer)) * fade_amount;
}
