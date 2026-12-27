// A four-pointed star, which a tall quad draws as a streak of light.

shader_type spatial;
render_mode unshaded, blend_mix, shadows_disabled, depth_draw_never;

#include "loot_glow.gdshaderinc"

void vertex() {
	VERTEX.y += sin(TIME * 2.0 + float(INSTANCE_ID)) * 0.05;
	POSITION = over_the_grass(VERTEX, MODELVIEW_MATRIX, PROJECTION_MATRIX);
}

void fragment() {
	float from_corner = length(fract(UV - 0.5) * 2.0 - 1.0);
	ALPHA = smoothstep(1.0, 1.2, from_corner) * COLOR.a;
	ALBEDO = primary_color.rgb * emission;
}
