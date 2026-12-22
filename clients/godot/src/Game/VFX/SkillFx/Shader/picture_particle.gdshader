// A particle drawn from a picture: white in the picture takes the primary colour, black the secondary.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.5);
uniform vec3 tertiary_color : source_color = vec3(0.1);
uniform float emission = 1.0;
// Takes the secondary colour towards the tertiary, for something heavy and dark.
uniform float darkness : hint_range(0.0, 1.0) = 0.0;
uniform float opacity : hint_range(0.0, 1.0) = 1.0;

group_uniforms Shape;
uniform sampler2D picture : source_color, repeat_disable, filter_linear_mipmap;
// How far it swings to each side, in radians.
uniform float swing : hint_range(0.0, 3.2) = 0.0;
uniform float swing_speed : hint_range(0.0, 20.0) = 3.0;
// Turns it around its own upright axis while it swings, as a falling leaf does.
uniform bool flips = false;

void vertex() {
	float phase = fract(float(INSTANCE_ID) * 0.618) * TAU;
	float angle = sin(TIME * swing_speed + phase) * swing;
	VERTEX.xy = mat2(vec2(cos(angle), sin(angle)), vec2(-sin(angle), cos(angle))) * VERTEX.xy;
	if (flips) {
		VERTEX.x *= mix(0.55, 1.0, abs(cos(TIME * swing_speed * 0.7 + phase)));
	}
}

void fragment() {
	vec4 drawn = texture(picture, UV);
	vec3 dark = mix(secondary_color, tertiary_color, darkness);
	ALBEDO = mix(dark, primary_color, drawn.r) * emission;
	ALPHA = drawn.a * opacity * COLOR.a;
}
