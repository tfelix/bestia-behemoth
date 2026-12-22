shader_type spatial;
render_mode diffuse_burley, specular_disabled;
// The meadow the board stands in. It gets darker away from the board, so that the eye stays on the cards.

uniform sampler2D grass : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D grain : filter_linear_mipmap, repeat_enable;
uniform vec3 tint : source_color = vec3(0.34, 0.42, 0.3);
uniform float tiles_per_metre = 0.28;
// Half the board, and how far from its edge the light reaches.
uniform vec2 board = vec2(8.0, 5.0);
uniform float reach = 7.0;

varying vec2 v_place;

void vertex() {
	v_place = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xz;
}

void fragment() {
	float patches = texture(grain, v_place * 0.05).r;
	vec3 colour = texture(grass, v_place * tiles_per_metre).rgb * tint * mix(0.6, 1.25, patches);
	float away = length(max(abs(v_place) - board, 0.0));
	float shade = mix(1.0, 0.12, smoothstep(0.0, reach, away));
	// The ground right under the frame gets less light.
	shade *= mix(0.45, 1.0, smoothstep(0.0, 0.7, away));
	ALBEDO = colour * shade;
	ROUGHNESS = 1.0;
}
