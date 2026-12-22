shader_type spatial;
// The side of a pile: the edges of its cards, one over the other.

uniform vec3 paper : source_color = vec3(0.32, 0.27, 0.36);
uniform vec3 gap : source_color = vec3(0.05, 0.04, 0.06);
uniform float card_thickness = 0.012;

varying float v_height;

void vertex() {
	v_height = (MODEL_MATRIX * vec4(VERTEX, 1.0)).y;
}

void fragment() {
	float layer = v_height / card_thickness;
	float uneven = 0.8 + 0.4 * fract(sin(floor(layer) * 12.9898) * 43758.5453);
	ALBEDO = mix(gap, paper * uneven, smoothstep(0.1, 0.4, fract(layer)));
	ROUGHNESS = 0.8;
}
