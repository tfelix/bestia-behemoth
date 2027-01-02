// A four-pointed star that faces the camera and twinkles.
//
// Expects a `ParticleProcessMaterial` whose colour's red channel is a random seed per particle.

shader_type spatial;

render_mode unshaded, cull_disabled, shadows_disabled, depth_draw_never;

instance uniform vec3 tint : source_color = vec3(1.0, 0.84, 0.4);

uniform float energy : hint_range(0.0, 8.0) = 1.8;
uniform float twinkles = 2.0;

varying float v_size;

void vertex() {
	float age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
	float twinkle = 0.55 + 0.45 * sin((age * twinkles + COLOR.r * 3.0) * TAU);
	v_size = twinkle * smoothstep(0.0, 0.15, age) * (1.0 - smoothstep(0.7, 1.0, age));
	float scale = length(MODEL_MATRIX[0].xyz);
	MODELVIEW_MATRIX = VIEW_MATRIX * mat4(INV_VIEW_MATRIX[0], INV_VIEW_MATRIX[1], INV_VIEW_MATRIX[2], MODEL_MATRIX[3]);
	VERTEX *= scale * v_size;
}

void fragment() {
	vec2 at = abs(UV * 2.0 - 1.0);
	// The curve of a star with hollow sides.
	float star = sqrt(at.x) + sqrt(at.y);
	if (star > 1.0) {
		discard;
	}
	ALBEDO = mix(vec3(1.0), tint, smoothstep(0.3, 0.8, star)) * energy;
}
