// Raw mana gone hard: dark violet inside, bright along the edges that turn away from the view, and lit from within.

shader_type spatial;
render_mode cull_back, diffuse_burley, specular_schlick_ggx;

uniform vec4 deep_colour : source_color = vec4(0.16, 0.05, 0.36, 1.0);
uniform vec4 glow_colour : source_color = vec4(0.62, 0.34, 1.0, 1.0);
// 1 as the Herald forms it, 0 once all its mana is gone.
uniform float glow : hint_range(0.0, 4.0) = 1.0;

varying float along;

void vertex() {
	along = VERTEX.y;
}

void fragment() {
	float edge = pow(1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0), 1.6);
	float vein = 0.8 + 0.2 * sin(along * 5.0 - TIME * 3.0);

	ALBEDO = mix(deep_colour.rgb, glow_colour.rgb, edge * 0.6);
	ROUGHNESS = 0.18;
	SPECULAR = 0.7;
	EMISSION = glow_colour.rgb * glow * (0.35 + edge * 1.6) * vein;
}
