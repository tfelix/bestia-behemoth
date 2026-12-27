// A crown of loose sun rays that opens like a fan, from the top down to both sides. The rays stand around the origin,
// UV.y runs from their feet to their tips.

shader_type spatial;
render_mode unshaded, blend_mix, cull_back, depth_draw_always, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
// Of its own and not from the palette: pale gold would be lost before the white wings.
uniform vec3 gold : source_color = vec3(0.95, 0.74, 0.16);
uniform vec3 gold_shade : source_color = vec3(0.56, 0.36, 0.03);
uniform float emission = 1.0;

group_uniforms Shape;
// How far a ray turns from gold to white light towards its tip.
uniform float hot_tips : hint_range(0.0, 1.0) = 0.15;
// The shade along the edges.
uniform float outline : hint_range(0.0, 1.0) = 0.6;

group_uniforms Animation;
// 0 has all rays on top of each other, above 1 the fan overshoots.
uniform float open_amount : hint_range(0.0, 1.3) = 1.0;
// How long the rays are, over their built length.
uniform float ray_length : hint_range(0.0, 2.0) = 1.0;
// Where on the rays a gleam is, from the feet at 0 to the tips at 1.
uniform float gleam_at : hint_range(-0.5, 1.5) = -0.5;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

// CROWN_FOOT in tools/client/build_level_up_fx.py.
const float FOOT = 0.72;
const vec3 LIGHT_FROM = vec3(-0.45, 0.75, 0.48);

void vertex() {
	float built_at = atan(VERTEX.x, VERTEX.y);
	float away = length(VERTEX.xy);
	float at = built_at * open_amount;
	float turned = built_at - at;
	away = FOOT + (away - FOOT) * ray_length;
	VERTEX.xy = vec2(sin(at), cos(at)) * away;
	NORMAL.xy = mat2(vec2(cos(turned), sin(turned)), vec2(-sin(turned), cos(turned))) * NORMAL.xy;
}

void fragment() {
	float lit = dot(NORMAL, normalize(LIGHT_FROM));
	float edge = 1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0);
	vec3 color = mix(gold_shade, gold, smoothstep(-0.5, 0.6, lit) * (1.0 - outline * edge * edge));
	color = mix(color, primary_color, smoothstep(0.82, 1.0, lit) * 0.7);
	color = mix(color, primary_color, hot_tips * smoothstep(0.25, 1.0, UV.y));
	float gleam = exp(-pow((UV.y - gleam_at) / 0.16, 2.0));
	// Not white, or the rays look cut in two before the white wings.
	vec3 gleaming = mix(gold, vec3(1.0, 0.95, 0.45), 0.8);
	ALBEDO = mix(color, gleaming, gleam) * emission;
	ALPHA = fade_amount;
}
