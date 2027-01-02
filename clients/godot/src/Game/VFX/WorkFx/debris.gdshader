// A thrown chip or clod: hewn faces in flat shades, tumbling as it flies.
//
// Expects a `ParticleProcessMaterial` whose colour's red channel is a random seed per particle.

shader_type spatial;

render_mode cull_back, specular_disabled;

instance uniform vec3 tint : source_color = vec3(0.45, 0.36, 0.26);

uniform float turns = 1.5;
// How different the faces, and one piece from the next, are in their shade.
uniform float contrast : hint_range(0.0, 1.0) = 0.35;
// Light of its own, as mana crystal has.
uniform float glow : hint_range(0.0, 2.0) = 0.0;

varying vec3 v_local;
varying float v_seed;

void vertex() {
	float age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
	v_seed = COLOR.r;
	v_local = VERTEX;
	float angle = (v_seed * 5.0 + age * turns) * TAU;
	vec3 axis = normalize(vec3(sin(v_seed * 40.0), 0.6, cos(v_seed * 40.0)));
	VERTEX = VERTEX * cos(angle) + cross(axis, VERTEX) * sin(angle) + axis * dot(axis, VERTEX) * (1.0 - cos(angle));
}

void fragment() {
	vec3 face = normalize(cross(dFdx(VERTEX), dFdy(VERTEX)));
	NORMAL = dot(face, VIEW) < 0.0 ? -face : face;
	vec3 hewn = normalize(cross(dFdx(v_local), dFdy(v_local)));
	float shade = fract(sin(dot(floor(hewn * 4.0 + 0.5), vec3(12.99, 78.23, 37.72)) + v_seed * 9.0) * 437.58);
	ALBEDO = tint * (1.0 + (shade - 0.5) * 2.0 * contrast);
	EMISSION = tint * glow;
	ROUGHNESS = 1.0;
}
