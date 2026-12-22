shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;
// A turning ring of light on the ground round a master who can be aimed at.

uniform vec4 tint : source_color = vec4(0.95, 0.4, 0.35, 1.0);

void fragment() {
	vec2 p = (UV - 0.5) * 2.0;
	float radius = length(p);
	float turns = atan(p.y, p.x) / 6.2831853;
	float dashes = smoothstep(0.12, 0.2, abs(fract(turns * 10.0) - 0.5) * 0.9);
	float line = (1.0 - smoothstep(0.0, 0.035, abs(radius - 0.74))) * dashes;
	float halo = pow(clamp(1.0 - abs(radius - 0.74) / 0.24, 0.0, 1.0), 3.0);
	ALBEDO = tint.rgb * 1.8;
	ALPHA = clamp(line + halo * (0.45 + 0.2 * sin(TIME * 5.0)), 0.0, 1.0);
}
