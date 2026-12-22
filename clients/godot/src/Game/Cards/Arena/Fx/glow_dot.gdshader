shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;
// A soft point of light that faces the camera: a spark, a flare or the ball of a bolt.

instance uniform vec4 colour : source_color = vec4(1.0);
instance uniform float strength = 1.0;
// How much of it is a white core.
uniform float core : hint_range(0.0, 1.0) = 0.35;
// Rays that reach out of the core, for a flare.
uniform float rays : hint_range(0.0, 1.0) = 0.0;

void vertex() {
	vec3 size = vec3(length(MODEL_MATRIX[0].xyz), length(MODEL_MATRIX[1].xyz), length(MODEL_MATRIX[2].xyz));
	MODELVIEW_MATRIX = VIEW_MATRIX * mat4(INV_VIEW_MATRIX[0] * size.x, INV_VIEW_MATRIX[1] * size.y, INV_VIEW_MATRIX[2] * size.z, MODEL_MATRIX[3]);
	MODELVIEW_NORMAL_MATRIX = mat3(MODELVIEW_MATRIX);
}

void fragment() {
	vec2 p = (UV - 0.5) * 2.0;
	float away = length(p);
	float ball = pow(clamp(1.0 - away, 0.0, 1.0), 2.2);
	float angle = atan(p.y, p.x);
	float ray = pow(abs(cos(angle * 4.0 + 0.7)), 18.0) * pow(clamp(1.0 - away, 0.0, 1.0), 1.4);
	float light = clamp(ball + ray * rays, 0.0, 1.0);
	float white = smoothstep(1.0 - core, 1.0, 1.0 - away);
	ALBEDO = mix(colour.rgb * 1.5, vec3(1.6), white) * COLOR.rgb;
	ALPHA = light * strength * COLOR.a;
}
