// The First Hunt emblem on the booster pack and on the back of every card: an eight-pointed star in a ring.

// Coverage of a shape from its [field], which grows outward and reaches [edge] at the outline.
float covered(float field, float edge) {
	float soft = clamp(fwidth(field), 0.0005, 0.08);
	return 1.0 - smoothstep(edge - soft, edge + soft, field);
}

float four_points(vec2 p, float reach, float thickness) {
	vec2 q = pow(abs(p) / reach + 0.0001, vec2(thickness));
	return covered(pow(q.x + q.y, 1.0 / thickness), 1.0);
}

// Centred on 0, the long points end at 1.
float emblem(vec2 p) {
	const float DIAGONAL = 0.70710678;
	vec2 turned = vec2(p.x + p.y, p.y - p.x) * DIAGONAL;
	float ring = covered(abs(length(p) - 0.7), 0.045);
	float star = max(four_points(p, 1.0, 0.52), four_points(turned, 0.6, 0.55));
	float eye = covered(length(p), 0.1);
	return max(ring, star) * (1.0 - eye);
}

vec3 rainbow(float along) {
	return 0.5 + 0.5 * cos(6.2831853 * (along + vec3(0.0, 0.33, 0.67)));
}

float rounded_box(vec2 p, vec2 half_size, float radius) {
	vec2 q = abs(p) - half_size + radius;
	return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

// In integers: with the usual sine, neighbouring cells round differently and the noise shows their borders.
float hash(vec2 cell) {
	uvec2 q = uvec2(ivec2(cell));
	uint h = (q.x * 1597334677u) ^ (q.y * 3812015801u);
	h = (h ^ (h >> 15u)) * 2246822519u;
	h = h ^ (h >> 13u);
	return float(h) / 4294967295.0;
}

float noise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * (3.0 - 2.0 * f);
	return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0)), u.x), u.y);
}
