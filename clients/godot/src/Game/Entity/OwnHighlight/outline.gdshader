// A line around the whole of a body that outline_mask.gdshader has marked: its back faces once more, pushed outwards
// on the screen. Every pixel it draws is marked as well, so overlapping parts do not darken each other.
shader_type spatial;
render_mode unshaded, cull_front, depth_draw_never, shadows_disabled;
stencil_mode read, write, compare_not_equal, 2;

uniform vec3 colour : source_color = vec3(0.1, 0.08, 0.07);
uniform float opacity : hint_range(0.0, 1.0) = 1.0;
// Share of the picture's height, so the line is as wide at every resolution.
uniform float width : hint_range(0.0, 0.01) = 0.0014;
// Metres the line lies in front of the body, or the ground would cover it around the feet.
uniform float in_front : hint_range(0.0, 1.0) = 0.3;

void vertex() {
	vec3 at = (MODELVIEW_MATRIX * vec4(VERTEX, 1.0)).xyz;
	at -= normalize(at) * in_front;
	vec2 outwards = normalize((MODELVIEW_NORMAL_MATRIX * NORMAL).xy + vec2(1e-5));

	POSITION = PROJECTION_MATRIX * vec4(at, 1.0);
	vec2 to_screen = vec2(PROJECTION_MATRIX[0][0], PROJECTION_MATRIX[1][1]) / abs(PROJECTION_MATRIX[1][1]);
	POSITION.xy += outwards * to_screen * 2.0 * width * POSITION.w;
}

void fragment() {
	ALBEDO = colour;
	ALPHA = opacity;
}
