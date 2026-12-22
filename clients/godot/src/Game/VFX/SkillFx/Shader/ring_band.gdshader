// A ring of light on an open cylinder of radius 1 and height 1, with a trail behind it. Moving it up or down is left to
// the scene.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.5);
uniform vec3 tertiary_color : source_color = vec3(0.1);
uniform float emission = 1.0;
uniform float darkness : hint_range(0.0, 1.0) = 0.0;

group_uniforms Shape;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
// On for a ring that sinks: the edge is at the foot and the trail above it.
uniform bool trails_above = true;
// Share of the height the bright edge takes.
uniform float edge : hint_range(0.01, 1.0) = 0.14;
uniform float trail_opacity : hint_range(0.0, 1.0) = 0.6;
// Streaks in the trail around the ring.
uniform float streaks = 5.0;
uniform float raggedness : hint_range(0.0, 1.0) = 0.7;

group_uniforms Animation;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

varying float up;

void vertex() {
	up = VERTEX.y + 0.5;
}

void fragment() {
	float behind = trails_above ? up : 1.0 - up;
	float noise = texture(noise_texture, vec2(UV.x * streaks, behind * 0.25)).r;
	float line = (1.0 - smoothstep(edge * 0.4, edge, behind)) * smoothstep(0.0, edge * 0.25, behind);
	float reach = mix(1.0, smoothstep(0.25, 0.75, noise), raggedness);
	float trail = pow(max(1.0 - behind / max(reach, 0.05), 0.0), 1.5) * trail_opacity;

	ALBEDO = mix(mix(secondary_color, tertiary_color, darkness), primary_color, line * line) * emission;
	ALPHA = max(line, trail) * fade_amount;
}
