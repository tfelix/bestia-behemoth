shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;
// A ring that runs outward over the board and thins out.

instance uniform vec4 colour : source_color = vec4(1.0);
instance uniform float progress = 0.0;

void fragment() {
	float away = length((UV - 0.5) * 2.0);
	float front = mix(0.12, 0.95, progress);
	float inside = front - away;
	float edge = 1.0 - smoothstep(0.0, 0.05, abs(inside));
	float wake = step(0.0, inside) * exp(-inside * 9.0) * 0.55;
	ALBEDO = mix(colour.rgb * 1.4, vec3(1.5), edge * 0.5);
	ALPHA = clamp(edge + wake, 0.0, 1.0) * (1.0 - progress) * (1.0 - progress * 0.4);
}
