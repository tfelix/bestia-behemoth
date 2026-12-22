// A camera-facing puff of mist, dust or smoke, torn open by scrolling noise.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;
// Takes the puff from the light colour of the palette to its darkest.
uniform float darkness : hint_range(0.0, 1.0) = 0.0;

group_uniforms Shape;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
uniform vec2 noise_scale = vec2(0.35, 0.35);
uniform vec2 noise_scroll = vec2(0.02, 0.05);
// How much of a puff the noise eats: 0 leaves a round cloud, 1 a few rags.
uniform float raggedness : hint_range(0.0, 1.0) = 0.5;
uniform float opacity : hint_range(0.0, 1.0) = 0.5;
// Metres over which a puff fades where it meets the ground or a body.
uniform float soft_metres : hint_range(0.01, 4.0) = 0.5;

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;

varying flat float seed;

void vertex() {
	seed = fract(float(INSTANCE_ID) * 0.61803);
}

void fragment() {
	float body = 1.0 - smoothstep(0.0, 1.0, length(UV * 2.0 - 1.0));
	vec2 at = UV * noise_scale + vec2(seed * 7.3, seed * 3.1);
	float cloud = mix(
			texture(noise_texture, at + noise_scroll * TIME).r,
			texture(noise_texture, at * 2.7 - noise_scroll * 1.6 * TIME).r, 0.35);
	float torn = raggedness * 0.9;
	float density = smoothstep(0.0, 0.6, body) * smoothstep(torn, torn + 0.4, cloud + body * 0.4);

	float behind = textureLod(depth_texture, SCREEN_UV, 0.0).r;
	vec4 behind_view = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, behind, 1.0);
	float gap = VERTEX.z - behind_view.z / behind_view.w;

	vec3 lit = mix(secondary_color, primary_color, smoothstep(0.2, 0.8, cloud) * (1.0 - 0.7 * UV.y));
	ALBEDO = mix(lit, tertiary_color, darkness) * emission;
	ALPHA = density * opacity * COLOR.a * clamp(gap / soft_metres, 0.0, 1.0);
}
