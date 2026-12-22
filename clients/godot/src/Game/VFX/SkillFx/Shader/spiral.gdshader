// Ribbons winding up an open cylinder of radius 1 and height 1. Moving head from 0 past 1 lets them climb, the other way
// round lets them sink.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.5);
uniform vec3 tertiary_color : source_color = vec3(0.1);
uniform float emission = 1.0;

group_uniforms Shape;
uniform int strands : hint_range(1, 6) = 2;
// How often a ribbon goes around on its way up.
uniform float turns : hint_range(-6.0, 6.0) = 1.5;
// Share of the space between two ribbons that one fills.
uniform float width : hint_range(0.01, 1.0) = 0.22;
// More than one splits every ribbon into thin lines, five for a stave of music.
uniform int lines : hint_range(1, 9) = 1;
// The radius halfway up and at the top, over that at the foot.
uniform float waist : hint_range(0.1, 3.0) = 1.0;
uniform float flare : hint_range(0.1, 3.0) = 1.0;

group_uniforms Animation;
uniform float head : hint_range(0.0, 2.5) = 1.0;
// Share of the height a ribbon trails behind its head.
uniform float tail : hint_range(0.05, 1.5) = 0.7;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

varying float up;

void vertex() {
	up = VERTEX.y + 0.5;
	float bulge = mix(mix(1.0, waist, smoothstep(0.0, 0.5, up)), flare, smoothstep(0.5, 1.0, up));
	VERTEX.xz *= bulge;
}

void fragment() {
	float behind = (head - up) / tail;
	float taper = smoothstep(0.0, 0.12, behind) * (1.0 - smoothstep(0.25, 1.0, behind));
	float across = abs(fract((UV.x - up * turns) * float(strands)) - 0.5) * 2.0;
	float half_width = max(width * taper, 0.0001);
	float within = across / half_width;

	float ribbon = (1.0 - smoothstep(0.75, 1.0, within)) * step(0.001, taper);
	if (lines > 1) {
		float side = (fract((UV.x - up * turns) * float(strands)) - 0.5) * 2.0 / half_width;
		float to_line = abs(fract((side * 0.5 + 0.5) * float(lines)) - 0.5);
		ribbon *= 1.0 - smoothstep(0.1, 0.2, to_line);
	}
	float glow = pow(max(1.0 - across / max(half_width * 2.6, 0.0001), 0.0), 2.0) * 0.35 * taper;
	float heat = (lines > 1 ? 1.0 : 1.0 - smoothstep(0.0, 0.8, within)) * (1.0 - clamp(behind, 0.0, 1.0));

	// Seen from its edge a ribbon would end in a hard line, and so it would at the rim of the cylinder.
	float soft_edges = smoothstep(0.0, 0.45, abs(dot(NORMAL, VIEW))) * (1.0 - smoothstep(0.85, 1.0, up));

	ALBEDO = mix(secondary_color, primary_color, heat) * emission;
	ALPHA = max(ribbon * mix(0.55, 1.0, taper), glow) * soft_edges * fade_amount;
}
