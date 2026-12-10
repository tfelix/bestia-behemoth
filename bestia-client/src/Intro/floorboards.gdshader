shader_type spatial;

// Boards running east to west, each row offset so the joints do not line up, each board a slightly different brown.

uniform vec3 wood : source_color = vec3(0.56, 0.39, 0.23);
uniform float board_width = 0.25;
uniform float board_length = 1.6;

varying vec3 world_position;

float hash(vec2 p) {
	return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void vertex() {
	world_position = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
}

void fragment() {
	float row = floor(world_position.z / board_width);
	float along = world_position.x / board_length + hash(vec2(row, 3.0));
	float board = floor(along);
	float tint = 0.8 + 0.3 * hash(vec2(row, board));
	float seam = step(0.07, fract(world_position.z / board_width)) * step(0.012, fract(along));
	float grain = 0.93 + 0.07 * sin(world_position.x * 37.0 + hash(vec2(board, row)) * 40.0 + sin(world_position.z * 23.0) * 2.0);
	ALBEDO = wood * tint * grain * mix(0.45, 1.0, seam);
	ROUGHNESS = 0.85;
}
