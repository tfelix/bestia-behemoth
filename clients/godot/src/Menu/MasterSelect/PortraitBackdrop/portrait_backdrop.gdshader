shader_type canvas_item;
// Light behind a portrait: a glow at the chest and under the feet, and motes rising slowly. It fades out before the
// edges of the rect, so no frame shows.

uniform vec4 colour : source_color = vec4(1.0);
// Gives every slot its own motes.
instance uniform float scatter = 0.0;

const int MOTES = 24;
const vec2 CHEST = vec2(0.5, 0.42);
const vec2 FEET = vec2(0.5, 0.88);

float hash(vec2 p) {
	vec3 q = fract(vec3(p.xyx) * 0.1031);
	q += dot(q, q.yzx + 33.33);
	return fract((q.x + q.y) * q.z);
}

float motes(vec2 uv, vec2 square) {
	float light = 0.0;
	for (int i = 0; i < MOTES; i++) {
		vec2 id = vec2(float(i) + 1.0, scatter * 17.0 + 1.0);
		float size = hash(id + 5.3);
		float rise = fract(hash(id + 9.1) - TIME * mix(0.006, 0.018, size));
		float away = length((uv - vec2(hash(id), rise)) * square);
		float core = 1.0 - smoothstep(0.0, mix(0.005, 0.012, size), away);
		float halo = exp(-away * away * 2500.0) * 0.25;
		light += (core + halo) * mix(0.3, 1.0, size) * sin(rise * PI);
	}
	return light;
}

void fragment() {
	// Height over width of the rect, so circles stay round in a slot of any shape.
	vec2 square = vec2(1.0, dFdx(UV.x) / dFdy(UV.y));
	vec2 from_chest = (UV - CHEST) * square;
	vec2 from_feet = (UV - FEET) * vec2(1.0, 7.0);

	float glow = exp(-dot(from_chest, from_chest) * 10.0) * 0.5 + exp(-dot(from_feet, from_feet) * 11.0) * 0.42;
	vec2 inwards = smoothstep(vec2(0.0), vec2(0.25, 0.12), min(UV, 1.0 - UV));
	COLOR = vec4(colour.rgb, (glow + motes(UV, square)) * inwards.x * inwards.y);
}
