// A camera-facing picture in the colours of the palette, for flakes, embers and glyphs. White in the picture takes the
// brightest colour, black the darkest.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;
uniform sampler2D picture : source_color, repeat_disable, filter_linear_mipmap;
uniform float opacity : hint_range(0.0, 1.0) = 1.0;

void vertex() {
	// Keeps the turn and the size the particle has in its own plane.
	mat4 facing = mat4(INV_VIEW_MATRIX[0], INV_VIEW_MATRIX[1], INV_VIEW_MATRIX[2], MODEL_MATRIX[3]);
	mat3 own = mat3(MODEL_MATRIX);
	float wide = length(own[0]);
	float turned = atan(own[0].y, length(own[0].xz) * sign(own[0].x + own[0].z + 0.0001));
	mat4 spun = mat4(1.0);
	spun[0].xy = vec2(cos(turned), sin(turned)) * wide;
	spun[1].xy = vec2(-sin(turned), cos(turned)) * wide;
	MODELVIEW_MATRIX = VIEW_MATRIX * facing * spun;
}

void fragment() {
	vec4 drawn = texture(picture, UV);
	vec3 colour = mix(mix(tertiary_color, secondary_color, smoothstep(0.0, 0.5, drawn.r)), primary_color, smoothstep(0.5, 1.0, drawn.r));
	ALBEDO = colour * emission;
	ALPHA = drawn.a * COLOR.a * opacity;
}
