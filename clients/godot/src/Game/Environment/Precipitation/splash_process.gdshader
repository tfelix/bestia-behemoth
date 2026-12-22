// A splash stays where the drop landed. Spawned only by the rain's collisions.
shader_type particles;

void start() {
	CUSTOM = vec4(fract(sin(float(INDEX) * 12.9898) * 43758.5453), 0.0, 0.0, 0.0);
	TRANSFORM[3].y += 0.06;
}

void process() {
	CUSTOM.y += DELTA / LIFETIME;
	// A sub-emitter's particles are only free for the next splash once they are switched off.
	ACTIVE = CUSTOM.y < 1.0;
}
