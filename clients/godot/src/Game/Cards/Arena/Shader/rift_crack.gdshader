shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;
// A hairline crack in the board that banished cards fall through. Hardly there until `open` rises.

#include "res://Game/Cards/Booster/emblem.gdshaderinc"

uniform vec4 inner : source_color = vec4(0.86, 0.66, 1.0, 1.0);
uniform vec4 outer : source_color = vec4(0.38, 0.12, 0.85, 1.0);
instance uniform float open = 0.0;
// How much of the crack still shows while it is shut.
instance uniform float trace = 0.0;

void fragment() {
	vec2 p = (UV - 0.5) * 2.0;
	float jag = (noise(vec2(p.x * 3.5 + 9.0, 2.0)) - 0.5) * 0.55 + (noise(vec2(p.x * 11.0, 5.0)) - 0.5) * 0.18;
	float taper = 1.0 - smoothstep(0.35, 0.95, abs(p.x));
	float away = abs(p.y - jag * taper);

	float width = (0.012 + 0.16 * open) * taper;
	float core = (1.0 - smoothstep(width * 0.5, width + 0.02, away)) * taper;
	float drift = noise(p * 4.0 + vec2(TIME * 0.35, -TIME * 0.22));
	float halo = exp(-away * mix(11.0, 3.2, open)) * taper * (0.45 + 0.75 * drift);

	ALBEDO = mix(outer.rgb, inner.rgb, core) * (1.0 + open);
	ALPHA = clamp(core * (trace + open) + halo * (trace * 0.5 + open * 0.95), 0.0, 1.0) * (1.0 - smoothstep(0.75, 1.0, length(p)));
}
