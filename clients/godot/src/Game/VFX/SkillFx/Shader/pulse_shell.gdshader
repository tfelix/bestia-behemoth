// A thin shell around a body, brightest where one looks along it.

shader_type spatial;
render_mode unshaded, blend_mix, cull_back, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.5);
uniform vec3 tertiary_color : source_color = vec3(0.1);
uniform float emission = 1.0;

group_uniforms Shape;
// Higher keeps the light closer to the outline.
uniform float outline : hint_range(0.5, 8.0) = 2.5;
uniform float inside : hint_range(0.0, 1.0) = 0.06;

group_uniforms Animation;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

void fragment() {
	float rim = pow(1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0), outline);
	ALBEDO = mix(secondary_color, primary_color, rim * rim) * emission;
	ALPHA = clamp(inside + rim, 0.0, 1.0) * fade_amount;
}
