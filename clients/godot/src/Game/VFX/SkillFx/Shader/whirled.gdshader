// Carries particles around the axis of a whirlwind: flakes, embers, leaves. Its funnel should match the one of
// twister.gdshader.

shader_type particles;

uniform float height = 4.0;
uniform float radius = 1.6;
// Radius from the foot, on the left, to the top.
uniform sampler2D profile : repeat_disable;
uniform float least_beside : hint_range(0.0, 3.0) = 0.9;
uniform float most_beside : hint_range(0.0, 3.0) = 1.5;
// Turns per second.
uniform float turn = 0.8;
// Of the height, over the life of a particle.
uniform float climb : hint_range(-1.0, 2.0) = 0.5;
uniform float least_scale = 0.6;
uniform float most_scale = 1.3;

float random(uint seed) {
	seed = ((seed >> 16u) ^ seed) * 73244475u;
	seed = ((seed >> 16u) ^ seed) * 73244475u;
	return float((seed >> 16u) ^ seed) / 4294967295.0;
}

void start() {
	uint seed = NUMBER * 7u + RANDOM_SEED;
	CUSTOM = vec4(random(seed) * TAU, random(seed + 1u), mix(least_beside, most_beside, random(seed + 2u)), 0.0);
	USERDATA1 = vec4(mix(least_scale, most_scale, random(seed + 3u)), random(seed + 4u) * 2.0 - 1.0, random(seed + 5u) * TAU, 0.0);
}

void process() {
	CUSTOM.w += DELTA / LIFETIME;
	float age = clamp(CUSTOM.w, 0.0, 1.0);
	float up = fract(CUSTOM.y + age * climb);
	float angle = CUSTOM.x + age * LIFETIME * turn * TAU;
	float beside = texture(profile, vec2(up, 0.5)).r * radius * CUSTOM.z;
	float spin = USERDATA1.z + USERDATA1.y * age * 9.0;
	float shown = smoothstep(0.0, 0.15, age) * (1.0 - smoothstep(0.75, 1.0, age)) * smoothstep(1.0, 0.85, up);
	mat4 local = mat4(1.0);
	local[0].xy = vec2(cos(spin), sin(spin)) * USERDATA1.x;
	local[1].xy = vec2(-sin(spin), cos(spin)) * USERDATA1.x;
	local[2].z = USERDATA1.x;
	local[3].xyz = vec3(cos(angle) * beside, up * height, sin(angle) * beside);
	TRANSFORM = EMISSION_TRANSFORM * local;
	COLOR = vec4(1.0, 1.0, 1.0, shown);
}
