shader_type spatial;
render_mode cull_disabled, diffuse_lambert_wrap, specular_disabled;
// Plants round the board. They sway at their tips and get darker away from the board, like the ground they stand on.

uniform sampler2D picture : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform vec3 tint : source_color = vec3(1.0);
uniform float cut : hint_range(0.0, 1.0) = 0.35;
// Metres a tip a metre above the ground moves.
uniform float sway = 0.05;
uniform vec2 board = vec2(8.0, 5.0);
uniform float reach = 7.0;

varying float v_shade;

void vertex() {
	vec3 place = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	float gust = sin(TIME * 1.1 + place.x * 0.7 + place.z * 0.5) + 0.4 * sin(TIME * 2.7 + place.x * 2.3);
	VERTEX.x += gust * sway * max(VERTEX.y, 0.0);
	v_shade = mix(1.0, 0.16, smoothstep(0.0, reach, length(max(abs(place.xz) - board, 0.0))));
}

void fragment() {
	vec4 colour = texture(picture, UV);
	ALBEDO = colour.rgb * tint * v_shade;
	ALPHA = colour.a;
	ALPHA_SCISSOR_THRESHOLD = cut;
	BACKLIGHT = ALBEDO * 0.35;
	ROUGHNESS = 1.0;
}
