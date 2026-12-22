shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;
// The light round the edge of a card that can be used, picked or hit.

uniform vec2 card_size = vec2(1.0, 1.4);
// How far the light reaches past the card. The quad is larger than the card by twice this.
uniform float reach = 0.22;
uniform float corner = 0.06;

instance uniform vec4 glow_colour : source_color = vec4(1.0);
instance uniform float glow = 0.0;

float rounded_box(vec2 p, vec2 half_size, float radius) {
	vec2 q = abs(p) - half_size + radius;
	return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

void fragment() {
	vec2 p = (UV - 0.5) * (card_size + 2.0 * reach);
	float edge = rounded_box(p, card_size * 0.5, corner);
	// Two slow waves run round the card in opposite directions.
	float angle = atan(p.y, p.x);
	float waves = 0.5 + 0.25 * sin(angle * 3.0 + TIME * 2.2) + 0.25 * sin(angle * 5.0 - TIME * 1.7);
	float line = 1.0 - smoothstep(0.0, 0.035, abs(edge - 0.012));
	float halo = pow(clamp(1.0 - edge / reach, 0.0, 1.0), 2.6) * step(-0.02, edge);
	float strength = line * 1.1 + halo * mix(0.45, 0.95, waves);
	ALBEDO = mix(glow_colour.rgb, vec3(1.0), line * 0.45) * 1.5;
	ALPHA = clamp(strength * glow, 0.0, 1.0);
}
