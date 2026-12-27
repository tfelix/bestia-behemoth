// The soft ball of light a drop sits in.

shader_type spatial;
render_mode unshaded, blend_add, shadows_disabled, depth_draw_never;

#include "loot_glow.gdshaderinc"

// How far the middle goes towards the primary colour. Any hotter and every tier looks white from the game's camera.
const float MIDDLE_HEAT = 0.4;

void vertex() {
	POSITION = over_the_grass(VERTEX, MODELVIEW_MATRIX, PROJECTION_MATRIX);
}

void fragment() {
	float facing = max(dot(VIEW, NORMAL), 0.0);
	float glow = smoothstep(0.0, 1.0, facing * facing * facing * facing);

	float towards_poles = min(UV.y, 1.0 - UV.y) * 2.0;
	ALPHA = glow;
	ALBEDO = glow_color(glow * MIDDLE_HEAT, (texture(noise_texture, UV).r * 2.0 - 1.0) * towards_poles);
}
