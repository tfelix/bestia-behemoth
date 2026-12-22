// Moves the one particle of a trail with its emitter, so that the trail draws the way a missile took.

shader_type particles;
render_mode disable_velocity;

void start() {
	TRANSFORM = EMISSION_TRANSFORM;
}

void process() {
	TRANSFORM = EMISSION_TRANSFORM;
}
