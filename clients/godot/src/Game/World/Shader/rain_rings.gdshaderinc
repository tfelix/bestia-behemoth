// The rings raindrops draw on standing water, shared by the water and by the puddles on the terrain so that a
// shower looks the same on both.

float rain_ring_hash(vec2 p) {
	vec3 p3 = fract(vec3(p.xyx) * 0.1031);
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.x + p3.y) * p3.z);
}

// xy is the slope the rings add to the surface's normal, z how much of the point a drawn line covers, 0 to 1.
// [param falling] is how hard it rains, 0 to 1, and [param pixel] how many metres of surface a pixel spans.
//
// Each cell takes one drop at a time, at a new spot every time. A ring ends before the edge of its cell, so no
// cell has to look at its neighbours, and the offset layers hide the grid.
vec3 rain_rings(vec2 at, float clock, float falling, float pixel) {
	const float CELL_METRES = 0.95;
	const float DROPS_PER_SECOND = 0.9;
	const float MOST_CELLS = 0.6;

	// Seen from too far away the lines would only flicker.
	float seen = 1.0 - smoothstep(0.045, 0.1, pixel);
	if (seen <= 0.0 || falling < 0.02) {
		return vec3(0.0);
	}

	vec3 rings = vec3(0.0);
	float soft = pixel / CELL_METRES;

	for (int layer = 0; layer < 2; layer++) {
		vec2 p = at / CELL_METRES + float(layer) * vec2(0.37, 0.71);
		vec2 cell = floor(p);
		float turn = clock * DROPS_PER_SECOND + rain_ring_hash(cell + float(layer) * 17.0);
		vec2 drop = cell + mod(floor(turn), 61.0) * vec2(3.0, 7.0) + float(layer) * 31.0;

		if (rain_ring_hash(drop) > falling * MOST_CELLS) {
			continue;
		}

		float age = fract(turn);
		vec2 spot = vec2(rain_ring_hash(drop + 5.0), rain_ring_hash(drop + 11.0)) * 0.36 + 0.32;
		vec2 away = p - cell - spot;
		float reached = length(away);
		vec2 outward = away / max(reached, 0.0001);

		// Quick at first, then slowing, with a second ring following half as far out. The line is thick on one
		// side and runs out on the other, as if drawn with a brush.
		float front = mix(0.14, 0.31, rain_ring_hash(drop + 19.0)) * sqrt(age);
		float brush = 0.55 + 0.45 * dot(outward, vec2(-0.5, -0.86));
		float line = mix(0.022, 0.008, age) * brush;
		float outer = 1.0 - smoothstep(line, line + soft, abs(reached - front));
		float inner = 1.0 - smoothstep(line * 0.5, line * 0.5 + soft, abs(reached - front * 0.5));
		float drawn = max(outer, inner * 0.5) * mix(0.35, 1.0, brush) * (1.0 - smoothstep(0.3, 1.0, age));

		rings.xy += drawn * outward;
		rings.z = max(rings.z, drawn);
	}

	return rings * seen;
}
