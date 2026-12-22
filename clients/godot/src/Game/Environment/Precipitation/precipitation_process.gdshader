// Moves the particles of one PrecipitationField. Every particle lives in what the camera sees: it is born on a
// random line of sight at a random depth and is born again when it has crossed the view, so none is spent on
// air nobody looks at and a change of wind turns the whole field at once.
shader_type particles;
// The emitter restarts every particle once a lifetime; they keep flying through it.
render_mode keep_data;

uniform vec3 eye;
uniform vec3 view_right;
uniform vec3 view_up;
uniform vec3 view_forward;
// Half the view's width and height at one metre.
uniform vec2 half_view;
uniform float near_metres;
uniform float far_metres;

// Metres per second, wind included.
uniform vec3 travel;
uniform float life_seconds = 1.0;
// How much of the field is in the air, 0 to 1.
uniform float rate = 0.0;
uniform int count = 1;

// A slow wobble around the path, in metres per second.
uniform float sway_speed = 0.0;
uniform bool splashes = false;

// How far outside the frame a particle may still be, as a share of it.
const float MARGIN = 1.15;
const float LOST = 1.5;

uint scramble(uint x) {
	x = ((x >> 16u) ^ x) * 0x45d9f3bu;
	x = ((x >> 16u) ^ x) * 0x45d9f3bu;
	return (x >> 16u) ^ x;
}

float next_random(inout uint seed) {
	seed = scramble(seed + 0x9e3779b9u);
	return float(seed >> 8u) / 16777216.0;
}

// CUSTOM: x size factor, 0 before it was ever placed; y share of its life lived; z whether it has flown free of
// the ground; w opacity.
void process() {
	uint seed = scramble(uint(INDEX) ^ floatBitsToUint(TIME));
	bool landed = COLLIDED;
	bool first = CUSTOM.x == 0.0;

	if (landed && splashes && CUSTOM.z > 0.5 && CUSTOM.w > 0.0) {
		// Back up to the surface: a drop is up to a frame's fall below it when the collision is noticed.
		mat4 surface = TRANSFORM;
		surface[3].xyz += COLLISION_NORMAL * COLLISION_DEPTH;
		emit_subparticle(surface, vec3(0.0), vec4(1.0), vec4(0.0), FLAG_EMIT_POSITION);
	}

	CUSTOM.y += DELTA / life_seconds;

	// Where it will be halfway through its life, which is what was placed inside the view.
	vec3 middle = TRANSFORM[3].xyz + travel * (0.5 - CUSTOM.y) * life_seconds - eye;
	float depth = dot(middle, view_forward);
	bool lost = depth < 0.0
		|| abs(dot(middle, view_right)) > depth * half_view.x * LOST + 2.0
		|| abs(dot(middle, view_up)) > depth * half_view.y * LOST + 2.0;

	if (first || landed || lost || CUSTOM.y >= 1.0) {
		// Ages are spread out unless it simply reached its end, or a turned camera would show a pulse.
		CUSTOM.y = first || lost ? next_random(seed) : 0.0;
		CUSTOM.x = mix(0.7, 1.3, next_random(seed));

		// The square root moves them away from the lens, where one of them covers a lot of the picture.
		float away = mix(near_metres, far_metres, sqrt(next_random(seed)));
		vec2 at = (vec2(next_random(seed), next_random(seed)) * 2.0 - 1.0) * half_view * MARGIN;
		vec3 seen = eye + (view_forward + view_right * at.x + view_up * at.y) * away;

		TRANSFORM[3].xyz = seen + travel * (CUSTOM.y - 0.5) * life_seconds;
		CUSTOM.z = 0.0;
	} else {
		CUSTOM.z = 1.0;
	}

	float phase = float(INDEX) * 2.399;
	vec3 sway = vec3(sin(TIME * 1.3 + phase), 0.3 * sin(TIME * 2.1 + phase * 1.7), cos(TIME * 1.1 + phase * 1.3));
	VELOCITY = travel + sway * sway_speed;

	float rank = (float(INDEX) + 0.5) / float(count);
	float in_air = clamp((rate - rank) * 12.0 + 0.5, 0.0, 1.0) * step(0.001, rate);
	CUSTOM.w = in_air * smoothstep(0.0, 0.15, CUSTOM.y) * smoothstep(1.0, 0.85, CUSTOM.y);
}
