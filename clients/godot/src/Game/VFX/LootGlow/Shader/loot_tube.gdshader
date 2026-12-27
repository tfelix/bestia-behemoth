// The rings around a drop and the pillars of light above it.

shader_type spatial;
render_mode unshaded, cull_disabled, blend_add, shadows_disabled, depth_draw_never;

#include "loot_glow.gdshaderinc"

// Which way the brightness travels, and whether the shine runs along or around the tube.
uniform vec2 direction = vec2(1.0, 0.0);
uniform float scroll = 1.0;
uniform bool shine_along = false;

instance uniform vec2 shine_direction = vec2(0.0, 1.0);
instance uniform float density : hint_range(0.0, 1.0) = 0.6;
instance uniform float edge_hardness : hint_range(0.0, 1.0) = 0.0;

const float WAVES = 2.0;
const float STREAKS = 8.0;

float zigzag(float x) {
	return abs(mod(x, 2.0) - 1.0);
}

float overlay(float base, float blend) {
	return mix(2.0 * base * blend, 1.0 - 2.0 * (1.0 - base) * (1.0 - blend), step(0.5, base));
}

void vertex() {
	VERTEX.y += sin(TIME * 2.0) * 0.05;
	POSITION = over_the_grass(VERTEX, MODELVIEW_MATRIX, PROJECTION_MATRIX);
}

void fragment() {
	float wave = 1.0 - zigzag((dot(UV, direction) - 0.5) * WAVES * 2.0 + TIME * scroll);
	float facing = max(dot(VIEW, NORMAL), 0.0);
	facing *= facing * facing;

	float shine = zigzag((dot(shine_along ? UV.yx : UV, shine_direction) - 0.5) * STREAKS + TIME);
	float glow = wave * wave * facing * (sqrt(shine) * 2.0 - (2.0 - density));
	glow = smoothstep(0.03 * edge_hardness, mix(0.4, 0.03, edge_hardness), glow);

	float noise = texture(noise_texture, UV).r;
	ALPHA = clamp(overlay(glow, noise), 0.0, 1.0);
	ALBEDO = glow_color(facing, noise * 2.0 - 1.0) * 0.5;
}
