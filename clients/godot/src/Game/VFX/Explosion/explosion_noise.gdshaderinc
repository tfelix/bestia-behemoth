// Noise shared by the explosion shaders. Computed rather than sampled, so the first explosion of a session
// does not wait for a noise texture to be generated.

vec3 explosion_hash33(vec3 p) {
	p = fract(p * vec3(0.1031, 0.1030, 0.0973));
	p += dot(p, p.yxz + 33.33);
	return fract((p.xxy + p.yxx) * p.zyx);
}

float explosion_hash13(vec3 p) {
	p = fract(p * 0.1031);
	p += dot(p, p.zyx + 31.32);
	return fract((p.x + p.y) * p.z);
}

float explosion_value_noise(vec3 p) {
	vec3 i = floor(p);
	vec3 f = fract(p);
	vec3 u = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(
			mix(explosion_hash13(i), explosion_hash13(i + vec3(1.0, 0.0, 0.0)), u.x),
			mix(explosion_hash13(i + vec3(0.0, 1.0, 0.0)), explosion_hash13(i + vec3(1.0, 1.0, 0.0)), u.x), u.y),
		mix(
			mix(explosion_hash13(i + vec3(0.0, 0.0, 1.0)), explosion_hash13(i + vec3(1.0, 0.0, 1.0)), u.x),
			mix(explosion_hash13(i + vec3(0.0, 1.0, 1.0)), explosion_hash13(i + vec3(1.0, 1.0, 1.0)), u.x), u.y),
		u.z);
}

// 0 to 1, centred on 0.5.
float explosion_fbm(vec3 p) {
	return 0.57 * explosion_value_noise(p)
		+ 0.29 * explosion_value_noise(p * 2.03 + 17.1)
		+ 0.14 * explosion_value_noise(p * 4.01 + 5.3);
}

// Round bumps with sharp creases between them: 1 on top of a bump, towards 0 in a crease.
float explosion_billow(vec3 p) {
	vec3 cell = floor(p);
	vec3 inside = fract(p);
	float nearest = 1.0;
	for (int x = -1; x <= 1; x++) {
		for (int y = -1; y <= 1; y++) {
			for (int z = -1; z <= 1; z++) {
				vec3 neighbour = vec3(float(x), float(y), float(z));
				vec3 to_point = neighbour + explosion_hash33(cell + neighbour) - inside;
				nearest = min(nearest, dot(to_point, to_point));
			}
		}
	}
	return 1.0 - nearest;
}
