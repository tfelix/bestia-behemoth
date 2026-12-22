// A needle of light along the quad's Y: the spikes of the first flash and the flying sparks.

shader_type spatial;

render_mode unshaded, blend_mix, depth_draw_never, cull_disabled, shadows_disabled, fog_disabled;

uniform vec3 core_colour : source_color = vec3(1.0, 0.97, 0.8);
uniform vec3 edge_colour : source_color = vec3(1.0, 0.55, 0.1);
uniform vec3 cold_colour : source_color = vec3(0.9, 0.16, 0.03);
uniform float energy : hint_range(0.0, 8.0) = 1.6;
// Where along the needle it is widest, 0 at its base.
uniform float belly : hint_range(0.01, 0.99) = 0.15;
// The share of the life over which it cools and thins out.
uniform float fade_from : hint_range(0.0, 0.99) = 0.3;

varying float v_age;

void vertex() {
	v_age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
}

void fragment() {
	float along = 1.0 - UV.y;
	float across = abs(UV.x * 2.0 - 1.0);
	float left = 1.0 - smoothstep(fade_from, 1.0, v_age);

	float width = along < belly ? along / belly : (1.0 - along) / (1.0 - belly);
	width *= mix(0.15, 1.0, left);

	float inside = width - across;
	float soft = max(fwidth(inside), 0.02);
	float heat = smoothstep(0.15, 0.75, inside / max(width, 0.001));

	vec3 hot = mix(edge_colour, core_colour, heat);
	ALBEDO = mix(cold_colour, hot, smoothstep(0.0, 0.7, left)) * energy;
	ALPHA = smoothstep(0.0, soft, inside) * smoothstep(0.0, 0.15, left);
}
