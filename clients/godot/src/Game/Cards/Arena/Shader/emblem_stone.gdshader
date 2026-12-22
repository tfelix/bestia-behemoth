shader_type spatial;
render_mode blend_mix, depth_draw_never, shadows_disabled, unshaded;
// The First Hunt star cut into the middle stone. The half that looks at the master whose turn it is glows.

#include "res://Game/Cards/Booster/emblem.gdshaderinc"

uniform vec4 groove : source_color = vec4(0.03, 0.035, 0.04, 1.0);
uniform vec4 light : source_color = vec4(0.36, 0.8, 0.65, 1.0);
// 1 is the player's side, -1 the opponent's.
uniform float turn_side = 1.0;
uniform float shine = 0.55;

void fragment() {
	vec2 p = (UV - 0.5) * 2.0;
	float cut = emblem(p / 0.9);
	float side = smoothstep(-0.45, 0.45, p.y * turn_side);
	float breath = 0.8 + 0.2 * sin(TIME * 1.3 - length(p) * 4.0);
	ALBEDO = mix(groove.rgb, light.rgb * (0.35 + 0.95 * breath), side * shine);
	ALPHA = cut * mix(0.62, 0.95, side);
}
