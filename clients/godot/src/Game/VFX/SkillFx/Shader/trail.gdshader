// The streak behind a missile, drawn on a TubeTrailMesh or RibbonTrailMesh and fading towards its end.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled, particle_trails;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;

group_uniforms Shape;
uniform float opacity : hint_range(0.0, 1.0) = 0.8;
// How long it stays at full strength before it fades, 0 to 1.
uniform float full_until : hint_range(0.0, 1.0) = 0.1;

varying float along;

void vertex() {
	along = UV.y;
}

void fragment() {
	float left = 1.0 - smoothstep(full_until, 1.0, along);
	float middle = clamp(abs(dot(normalize(NORMAL), VIEW)), 0.0, 1.0);
	ALBEDO = mix(secondary_color, primary_color, middle * left) * emission;
	ALPHA = left * left * opacity * smoothstep(0.0, 0.7, middle);
}
