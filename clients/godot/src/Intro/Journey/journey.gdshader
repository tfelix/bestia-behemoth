shader_type canvas_item;
render_mode unshaded;
// Out of the dark a spark bursts into a young universe, which streams past faster and faster as the walls of a
// wormhole, until the light at its end fills the screen.

// Seconds on the way.
uniform float elapsed = 0.0;
// 0 while the end is out of sight, 1 is all white.
uniform float arrival : hint_range(0.0, 1.0) = 0.0;

uniform vec3 deep : source_color = vec3(0.05, 0.02, 0.16);
uniform vec3 violet : source_color = vec3(0.46, 0.2, 0.95);
uniform vec3 blue : source_color = vec3(0.1, 0.42, 0.95);
uniform vec3 ember : source_color = vec3(1.0, 0.5, 0.24);
uniform vec3 spark : source_color = vec3(1.0, 0.94, 0.86);

// When the spark bursts, and when the wormhole has formed, in seconds.
const float BURST = 2.8;
const float WORMHOLE = 9.0;

float hash(vec3 p) {
	p = fract(p * 0.3183099 + 0.1);
	p *= 17.0;
	return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 p) {
	vec3 i = floor(p);
	vec3 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(mix(hash(i), hash(i + vec3(1.0, 0.0, 0.0)), f.x),
			mix(hash(i + vec3(0.0, 1.0, 0.0)), hash(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
		mix(mix(hash(i + vec3(0.0, 0.0, 1.0)), hash(i + vec3(1.0, 0.0, 1.0)), f.x),
			mix(hash(i + vec3(0.0, 1.0, 1.0)), hash(i + vec3(1.0)), f.x), f.y), f.z);
}

float clouds(vec3 p) {
	float sum = 0.0;
	float weight = 0.5;
	for (int octave = 0; octave < 5; octave++) {
		sum += noise(p) * weight;
		p = p * 2.03 + 11.7;
		weight *= 0.5;
	}
	return sum;
}

// Stars in rings around the way, drawn out along it by speed.
float stars(float angle, float depth, float around, float along, float stretch) {
	vec2 at = vec2((angle / TAU + 0.5) * around, depth * along);
	vec2 cell = floor(at);
	float chance = hash(vec3(mod(cell.x, around), cell.y, around));
	vec2 from_star = fract(at) - vec2(0.5, 0.5);
	float glow = smoothstep(0.32, 0.0, length(from_star * vec2(1.0, 1.0 / stretch)));
	return glow * glow * step(0.86, chance) * (0.4 + 0.6 * fract(chance * 57.0));
}

void fragment() {
	vec2 aspect = vec2(SCREEN_PIXEL_SIZE.y / SCREEN_PIXEL_SIZE.x, 1.0);
	vec2 p = (UV - 0.5) * aspect;

	float born = smoothstep(BURST, WORMHOLE, elapsed);
	// The way winds, so the far end wanders over the screen, and straightens before the light.
	vec2 bend = vec2(sin(elapsed * 0.6), cos(elapsed * 0.43)) * 0.1 * born * (1.0 - arrival);
	float radius = length(p);
	p -= bend * smoothstep(0.7, 0.0, radius);
	radius = max(length(p), 0.0005);
	float angle = atan(p.y, p.x);

	// Distance flown, ever faster.
	float flown = elapsed * 0.23 + born * elapsed * elapsed * 0.022;
	float depth = 0.32 / radius;
	float along = depth + flown;
	float twist = angle + depth * 0.35 * born + elapsed * 0.2;

	// Read from a cylinder, so the clouds have no seam where the angle wraps.
	vec3 wall = vec3(cos(twist) * 1.7, sin(twist) * 1.7, along * 0.8);
	float cloud = clouds(wall + clouds(wall * 1.3) * 1.4);
	float filaments = pow(1.0 - abs(cloud * 2.0 - 1.0), 7.0);
	float hue = clouds(wall * 0.55 + 31.0);

	vec3 nebula = mix(blue, violet, smoothstep(0.36, 0.56, hue));
	nebula = mix(nebula, ember, smoothstep(0.55, 0.7, hue));
	vec3 colour = deep * 0.35;
	colour += nebula * smoothstep(0.38, 0.82, cloud) * 1.5;
	colour += mix(nebula, spark, 0.45) * filaments * 0.55;
	float stretch = mix(1.0, 3.2, born);
	colour += spark * stars(angle, along, 46.0, 2.4, stretch) * 1.5;
	colour += spark * stars(angle + 1.3, along, 90.0, 4.2, stretch) * 0.8;
	// Far away all of it drowns in the dark, until the end is in sight.
	colour *= smoothstep(0.0, 0.32, radius);

	// The burst: a front that runs over the screen, with nothing beyond it yet.
	float has_burst = step(BURST, elapsed);
	float since = max(elapsed - BURST, 0.0);
	float front = since * 0.42 + sqrt(since) * 0.11 + 0.0001;
	float ragged = radius + (clouds(vec3(cos(angle) * 2.0, sin(angle) * 2.0, elapsed * 0.42)) - 0.5) * 0.35 * front;
	colour *= (1.0 - smoothstep(front * 0.72, front, ragged)) * has_burst;
	float shock = exp(-pow((ragged - front) * 9.0, 2.0)) * exp(-since * 1.2) * has_burst;
	colour += mix(spark, ember, clamp(since * 0.56, 0.0, 1.0)) * shock * 1.6;

	// The spark, trembling before it bursts, and its afterglow.
	float waiting = smoothstep(0.3, BURST, elapsed);
	float size = mix(0.002, 0.012, waiting) * (1.0 + 0.25 * sin(elapsed * 23.0) * waiting) + since * 0.012;
	float strength = waiting * exp(-since * 0.75);
	colour += spark * strength * (size / radius);

	// The light at the end.
	float gate = arrival * arrival;
	colour += mix(violet, spark, 0.7) * gate * 0.22 / radius;
	colour = mix(colour, vec3(1.0), smoothstep(0.3, 1.0, gate));

	COLOR = vec4(colour, 1.0);
}
