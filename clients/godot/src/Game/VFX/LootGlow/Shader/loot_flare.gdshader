// The rays and the ring lying flat under a drop.

shader_type spatial;
render_mode unshaded, blend_mix, shadows_disabled, depth_draw_never;

#include "loot_glow.gdshaderinc"

instance uniform float rays = 16.0;
instance uniform float ring : hint_range(0.0, 1.0) = 0.6;
instance uniform float strength : hint_range(0.0, 1.0) = 0.5;
instance uniform float edge_hardness : hint_range(0.0, 1.0) = 0.0;

void vertex() {
	POSITION = over_the_grass(VERTEX, MODELVIEW_MATRIX, PROJECTION_MATRIX);
}

void fragment() {
	vec2 from_middle = UV - 0.5;
	float radius = length(from_middle) * 2.0;
	float angle = atan(from_middle.y, from_middle.x) / TAU;

	float slow = sin(angle * PI * rays * 0.4 + TIME);
	float fast = -sin(angle * PI * rays - TIME);
	float ray = pow(clamp(slow * fast, 0.0001, 1.0), radius * 2.0);
	ray = smoothstep(0.4 * edge_hardness, mix(1.0, 0.41, edge_hardness), ray);
	ray *= pow(max(sin(radius * PI), 0.0), 8.0) * step(radius, 1.0);

	float band = max(1.0 - abs(radius * 2.0 - 1.0), 0.0);
	band *= band * band * band;

	float glow = (ray + band * ring) * strength;
	ALPHA = clamp(glow * 0.2, 0.0, 1.0);
	ALBEDO = glow_color(glow, texture(noise_texture, UV).r * 2.0 - 1.0);
}
