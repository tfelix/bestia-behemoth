// Bends what is behind it, as a ball of glass does. Drawn on a quad that faces the camera.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

uniform sampler2D screen_texture : hint_screen_texture, repeat_disable, filter_linear;
// How far the middle ring shifts the picture, over the size of the quad. Below 0 pulls it inwards.
uniform float strength : hint_range(-1.0, 1.0) = 0.35;
// Splits the colours at the edge.
uniform float fringe : hint_range(0.0, 1.0) = 0.25;
// Shivers like hot air.
uniform float shimmer : hint_range(0.0, 1.0) = 0.15;
uniform vec3 tint : source_color = vec3(1.0);

varying flat vec2 half_on_screen;

void vertex() {
	float wide = length(MODEL_MATRIX[0].xyz);
	MODELVIEW_MATRIX = VIEW_MATRIX * mat4(INV_VIEW_MATRIX[0] * wide, INV_VIEW_MATRIX[1] * wide, INV_VIEW_MATRIX[2] * wide, MODEL_MATRIX[3]);
	vec4 middle = PROJECTION_MATRIX * MODELVIEW_MATRIX * vec4(0.0, 0.0, 0.0, 1.0);
	vec4 corner = PROJECTION_MATRIX * MODELVIEW_MATRIX * vec4(0.5, -0.5, 0.0, 1.0);
	half_on_screen = abs(corner.xy / corner.w - middle.xy / middle.w) * 0.5;
}

void fragment() {
	vec2 at = UV * 2.0 - 1.0;
	float away = length(at);
	// Nothing at the edge, so the lens has no seam.
	float bend = sin(clamp(away, 0.0, 1.0) * PI) * strength;
	bend *= 1.0 + shimmer * sin(away * 26.0 - TIME * 14.0);
	vec2 shift = normalize(at + vec2(0.00001)) * bend * half_on_screen;
	vec3 seen;
	seen.r = textureLod(screen_texture, SCREEN_UV - shift * (1.0 + fringe), 0.0).r;
	seen.g = textureLod(screen_texture, SCREEN_UV - shift, 0.0).g;
	seen.b = textureLod(screen_texture, SCREEN_UV - shift * (1.0 - fringe), 0.0).b;
	ALBEDO = seen * mix(vec3(1.0), tint, pow(1.0 - clamp(away, 0.0, 1.0), 2.0));
	ALPHA = 1.0 - smoothstep(0.96, 1.0, away);
}
