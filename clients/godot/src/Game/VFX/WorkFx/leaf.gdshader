// A small leaf that tumbles and drifts from side to side as it falls.
//
// Expects a `ParticleProcessMaterial` whose colour's red channel is a random seed per particle.

shader_type spatial;

render_mode cull_disabled, specular_disabled, shadows_disabled;

instance uniform vec3 tint : source_color = vec3(0.34, 0.6, 0.2);

uniform float turns = 1.6;
uniform float drift_metres = 0.35;
// How much darker the darkest leaf is.
uniform float shade_spread : hint_range(0.0, 1.0) = 0.45;
uniform float slimness : hint_range(0.1, 1.0) = 0.55;

varying float v_shade;

mat3 turned(float around_y, float around_x) {
	mat3 yaw = mat3(
			vec3(cos(around_y), 0.0, -sin(around_y)), vec3(0.0, 1.0, 0.0), vec3(sin(around_y), 0.0, cos(around_y)));
	mat3 pitch = mat3(
			vec3(1.0, 0.0, 0.0), vec3(0.0, cos(around_x), sin(around_x)), vec3(0.0, -sin(around_x), cos(around_x)));
	return yaw * pitch;
}

void vertex() {
	float age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
	float seed = COLOR.r;
	float angle = (seed * 7.0 + age * turns) * TAU;
	mat3 turn = turned(angle * 0.6, angle);
	VERTEX = turn * VERTEX * (1.0 - smoothstep(0.85, 1.0, age));
	VERTEX.x += sin(angle) * drift_metres * age;
	VERTEX.z += cos(angle * 0.8) * drift_metres * age;
	NORMAL = turn * NORMAL;
	v_shade = 1.0 - shade_spread * fract(seed * 13.7);
}

void fragment() {
	vec2 at = UV * 2.0 - 1.0;
	float half_width = slimness * (1.0 - at.y * at.y);
	if (abs(at.x) > half_width) {
		discard;
	}
	ALBEDO = tint * v_shade * mix(0.75, 1.0, smoothstep(0.02, 0.08, abs(at.x)));
	ROUGHNESS = 1.0;
	BACKLIGHT = tint * 0.4;
}
